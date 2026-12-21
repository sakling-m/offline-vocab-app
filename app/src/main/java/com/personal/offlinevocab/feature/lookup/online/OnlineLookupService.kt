package com.personal.offlinevocab.feature.lookup.online

import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.OnlineCacheEntry
import com.personal.offlinevocab.core.model.OnlineLookupResult
import com.personal.offlinevocab.core.network.OnlineLookupDataSource
import com.personal.offlinevocab.core.network.OnlineLookupFailure
import com.personal.offlinevocab.core.network.OnlineLookupFailureKind
import com.personal.offlinevocab.core.network.OnlineLookupJson
import com.personal.offlinevocab.core.network.OnlineLookupOutcome
import com.personal.offlinevocab.core.repository.LookupRepository
import kotlinx.coroutines.CancellationException
import java.util.Locale

/** 在线查词编排结果（A12）：成功（含是否来自本地缓存）、空结果或失败。 */
sealed interface OnlineLookupFetchResult {
    /** 成功得到在线结果；[fromCache] = true 表示命中 `online_lookup_cache`，未发起网络请求。 */
    data class Success(
        val result: OnlineLookupResult,
        val fromCache: Boolean,
    ) : OnlineLookupFetchResult

    /** 在线词典正常响应但没有该词释义（不写缓存）。 */
    data object NoEntry : OnlineLookupFetchResult

    /** 超时 / 网络 / HTTP 状态 / 解析 / 数据源不可用等失败（不写缓存、不自动重试）。 */
    data class Failure(val failure: OnlineLookupFailure) : OnlineLookupFetchResult
}

/**
 * A12 在线查词编排服务（纯 Kotlin，仅依赖 Repository 接口、可替换数据源与注入时钟）。
 *
 * 流程：
 * 1. `queryLc = normalizedQuery.trim().lowercase()`；
 * 2. 先读本地缓存 `LookupRepository.getOnlineCache(queryLc)`：命中且 resultJson 可解码时直接返回
 *    [OnlineLookupFetchResult.Success]（fromCache = true，不调用数据源、不发重复请求）；
 *    缓存 JSON 损坏时按未命中处理并继续在线查询（成功后覆盖缓存）；
 * 3. 数据源不可用（isAvailable = false）→ Failure(UNAVAILABLE)，不发请求；
 * 4. 调用 `OnlineLookupDataSource.lookup(queryLc)`（单次请求，不重试）：
 *    - Success → 用注入 [AppClock] 的 now 生成 fetchedAt，映射为
 *      `OnlineLookupResult(query = queryLc, phonetic, meanings, sourceName = dataSource.sourceName, fetchedAt)`，
 *      并把该结果的 JSON 序列化写入 `putOnlineCache(OnlineCacheEntry(queryLc, resultJson, fetchedAt))`
 *      （缓存写入失败不影响本次结果展示）；
 *    - NoEntry → 不写缓存；
 *    - Failure → 原样返回失败分类；
 * 5. 数据源抛出的非取消异常映射为 UNKNOWN；取消（CancellationException）原样传播。
 */
class OnlineLookupService(
    private val lookupRepository: LookupRepository,
    private val dataSource: OnlineLookupDataSource,
    private val clock: AppClock,
) {

    suspend fun lookup(normalizedQuery: String): OnlineLookupFetchResult {
        val queryLc = normalizedQuery.trim().lowercase(Locale.ROOT)
        if (queryLc.isEmpty()) return OnlineLookupFetchResult.NoEntry

        val cached = try {
            lookupRepository.getOnlineCache(queryLc)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (cached != null) {
            val decoded = OnlineLookupJson.decode(cached.resultJson)
            if (decoded != null) {
                return OnlineLookupFetchResult.Success(decoded, fromCache = true)
            }
        }

        if (!dataSource.isAvailable) {
            return OnlineLookupFetchResult.Failure(
                OnlineLookupFailure(OnlineLookupFailureKind.UNAVAILABLE),
            )
        }

        val outcome = try {
            dataSource.lookup(queryLc)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            OnlineLookupOutcome.Failure(OnlineLookupFailure(OnlineLookupFailureKind.UNKNOWN))
        }

        return when (outcome) {
            is OnlineLookupOutcome.Success -> {
                val meanings = outcome.meanings.filter { it.definitions.isNotEmpty() }
                if (meanings.isEmpty()) {
                    OnlineLookupFetchResult.NoEntry
                } else {
                    val fetchedAt = clock.now()
                    val sourceName = dataSource.sourceName.trim().ifEmpty { DEFAULT_SOURCE_NAME }
                    val result = OnlineLookupResult(
                        query = queryLc,
                        phonetic = outcome.phonetic.trim(),
                        meanings = meanings,
                        sourceName = sourceName,
                        fetchedAt = fetchedAt,
                    )
                    try {
                        lookupRepository.putOnlineCache(
                            OnlineCacheEntry(
                                queryLc = queryLc,
                                resultJson = OnlineLookupJson.encode(result),
                                fetchedAt = fetchedAt,
                            ),
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // 缓存写入失败（磁盘/数据库异常）不影响本次在线结果展示与本地查词。
                    }
                    OnlineLookupFetchResult.Success(result, fromCache = false)
                }
            }

            OnlineLookupOutcome.NoEntry -> OnlineLookupFetchResult.NoEntry

            is OnlineLookupOutcome.Failure -> OnlineLookupFetchResult.Failure(outcome.failure)
        }
    }

    /** 清空在线查词缓存（调用 [LookupRepository.clearOnlineCache]）。 */
    suspend fun clearCache() {
        lookupRepository.clearOnlineCache()
    }

    companion object {
        const val DEFAULT_SOURCE_NAME: String = "在线词典"
    }
}
