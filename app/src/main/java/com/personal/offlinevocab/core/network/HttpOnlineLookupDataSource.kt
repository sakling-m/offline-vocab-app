package com.personal.offlinevocab.core.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.IOException

/**
 * 基于可注入 [OnlineHttpTransport] 与 [OnlineLookupResponseParser] 的在线查词数据源（A12）。
 *
 * - 端点地址、来源名、超时来自 [OnlineLookupConfig]（可替换，不写死服务）；
 * - 单词经路径段编码后拼入端点，请求仅 GET、仅带 `Accept: application/json`，不发送设备/用户/学习数据；
 * - 单次请求整体超时由 `withTimeout(config.timeoutMs)` 保证（默认 3 秒），同时连接/读取超时也设为同一值；
 * - 404 映射为 [OnlineLookupOutcome.NoEntry]（空结果）；其它非 2xx 映射为 HTTP 失败；
 * - 200 响应为空/解析失败映射为 PARSE 失败；超时映射为 TIMEOUT；网络异常映射为 NETWORK；
 * - 外部取消（CancellationException）原样传播，不会被当作失败吞掉；
 * - 配置未启用或端点非 HTTPS 时 [isAvailable] = false，lookup 返回 UNAVAILABLE 且不发任何请求。
 */
class HttpOnlineLookupDataSource(
    private val config: OnlineLookupConfig,
    private val transport: OnlineHttpTransport = HttpsUrlConnectionOnlineHttpTransport(),
    private val parser: OnlineLookupResponseParser = FreeDictionaryApiResponseParser,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : OnlineLookupDataSource {

    override val sourceName: String
        get() = config.sourceName.trim().ifEmpty { OnlineLookupConfig.DEFAULT_SOURCE_NAME }

    override val isAvailable: Boolean
        get() = config.enabled && config.isValidEndpoint()

    override suspend fun lookup(word: String): OnlineLookupOutcome = withContext(ioDispatcher) {
        if (!isAvailable) {
            return@withContext OnlineLookupOutcome.Failure(
                OnlineLookupFailure(OnlineLookupFailureKind.UNAVAILABLE),
            )
        }
        val query = word.trim()
        if (query.isEmpty()) {
            return@withContext OnlineLookupOutcome.NoEntry
        }
        val url = try {
            config.buildUrl(query)
        } catch (e: IllegalArgumentException) {
            return@withContext OnlineLookupOutcome.Failure(
                OnlineLookupFailure(OnlineLookupFailureKind.UNAVAILABLE),
            )
        }
        val request = OnlineHttpRequest(
            url = url,
            method = "GET",
            headers = mapOf("Accept" to "application/json"),
            connectTimeoutMs = config.timeoutMs,
            readTimeoutMs = config.timeoutMs,
        )
        val timeoutMs = config.timeoutMs.toLong()
        try {
            val response = withTimeout(timeoutMs) { transport.execute(request) }
            when {
                response.statusCode in 200..299 -> {
                    if (response.body.isBlank()) {
                        OnlineLookupOutcome.Failure(
                            OnlineLookupFailure(OnlineLookupFailureKind.PARSE),
                        )
                    } else {
                        try {
                            parser.parse(response.body)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            OnlineLookupOutcome.Failure(
                                OnlineLookupFailure(OnlineLookupFailureKind.PARSE),
                            )
                        }
                    }
                }
                response.statusCode == 404 -> OnlineLookupOutcome.NoEntry
                else -> OnlineLookupOutcome.Failure(
                    OnlineLookupFailure(
                        kind = OnlineLookupFailureKind.HTTP,
                        httpStatus = response.statusCode,
                    ),
                )
            }
        } catch (e: TimeoutCancellationException) {
            if (!currentCoroutineContext().isActive) throw e
            OnlineLookupOutcome.Failure(OnlineLookupFailure(OnlineLookupFailureKind.TIMEOUT))
        } catch (e: OnlineLookupTimeoutException) {
            OnlineLookupOutcome.Failure(OnlineLookupFailure(OnlineLookupFailureKind.TIMEOUT))
        } catch (e: CancellationException) {
            throw e
        } catch (e: OnlineLookupNetworkException) {
            OnlineLookupOutcome.Failure(OnlineLookupFailure(OnlineLookupFailureKind.NETWORK))
        } catch (e: IOException) {
            OnlineLookupOutcome.Failure(OnlineLookupFailure(OnlineLookupFailureKind.NETWORK))
        } catch (e: Exception) {
            OnlineLookupOutcome.Failure(OnlineLookupFailure(OnlineLookupFailureKind.UNKNOWN))
        }
    }
}

/** 数据源不可用（未启用/端点未批准）时的占位实现：不发起任何网络请求，界面据此隐藏在线入口。 */
class DisabledOnlineLookupDataSource(
    override val sourceName: String = OnlineLookupConfig.DEFAULT_SOURCE_NAME,
) : OnlineLookupDataSource {
    override val isAvailable: Boolean get() = false

    override suspend fun lookup(word: String): OnlineLookupOutcome =
        OnlineLookupOutcome.Failure(OnlineLookupFailure(OnlineLookupFailureKind.UNAVAILABLE))
}

/** 在线查词数据源工厂：按配置决定返回真实 HTTPS 数据源或默认禁用的占位数据源。 */
object OnlineLookupDataSourceFactory {
    fun create(
        config: OnlineLookupConfig,
        transport: OnlineHttpTransport? = null,
        parser: OnlineLookupResponseParser = FreeDictionaryApiResponseParser,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): OnlineLookupDataSource {
        if (!config.enabled || !config.isValidEndpoint()) {
            return DisabledOnlineLookupDataSource(config.sourceName.trim().ifEmpty { OnlineLookupConfig.DEFAULT_SOURCE_NAME })
        }
        return HttpOnlineLookupDataSource(
            config = config,
            transport = transport ?: HttpsUrlConnectionOnlineHttpTransport(ioDispatcher = ioDispatcher),
            parser = parser,
            ioDispatcher = ioDispatcher,
        )
    }

    /** 默认数据源：Free Dictionary API 适配器配置但保持禁用（不联网、在线入口隐藏）。 */
    fun createDefault(): OnlineLookupDataSource = create(OnlineLookupConfig.freeDictionaryApiDefault())
}
