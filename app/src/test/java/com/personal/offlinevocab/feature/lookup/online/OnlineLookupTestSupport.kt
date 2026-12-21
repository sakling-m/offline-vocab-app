package com.personal.offlinevocab.feature.lookup.online

import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.DictEntryDraft
import com.personal.offlinevocab.core.model.DictHit
import com.personal.offlinevocab.core.model.DictImportResult
import com.personal.offlinevocab.core.model.DictSource
import com.personal.offlinevocab.core.model.DictSourceMeta
import com.personal.offlinevocab.core.model.DuplicateDictPolicy
import com.personal.offlinevocab.core.model.LookupFavorite
import com.personal.offlinevocab.core.model.LookupHistoryItem
import com.personal.offlinevocab.core.model.OnlineCacheEntry
import com.personal.offlinevocab.core.model.OnlineLookupResult
import com.personal.offlinevocab.core.model.OnlineMeaning
import com.personal.offlinevocab.core.network.NetworkStatusProvider
import com.personal.offlinevocab.core.network.OnlineLookupDataSource
import com.personal.offlinevocab.core.network.OnlineLookupOutcome
import com.personal.offlinevocab.core.repository.LookupRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

internal const val ONLINE_T0 = 1_797_732_000_000L // 2026-12-20 10:00:00 +08:00

/** 固定/可调时钟（A12 测试；生产与测试代码一律通过注入的 AppClock 取时间）。 */
internal class OnlineFakeClock(
    var current: Long = ONLINE_T0,
    var zone: ZoneId = ZoneId.of("Asia/Shanghai"),
) : AppClock {
    override fun now(): Long = current
    override fun zoneId(): ZoneId = zone
}

/**
 * 只实现在线缓存相关方法的 LookupRepository 替身（纯 JVM）：
 * 记录 get/put/clear 调用、可模拟缓存读写/清空异常；其余方法仅返回空值（A12 不使用）。
 */
internal class FakeOnlineLookupRepository : LookupRepository {
    val cache = LinkedHashMap<String, OnlineCacheEntry>()
    val getCalls = mutableListOf<String>()
    val putCalls = mutableListOf<OnlineCacheEntry>()
    var clearCalls = 0
    var throwOnGet = false
    var throwOnPut = false
    var throwOnClear = false

    override suspend fun getOnlineCache(queryLc: String): OnlineCacheEntry? {
        getCalls += queryLc
        if (throwOnGet) throw IllegalStateException("getOnlineCache failed")
        return cache[queryLc.trim().lowercase(Locale.ROOT)]
    }

    override suspend fun putOnlineCache(entry: OnlineCacheEntry) {
        putCalls += entry
        if (throwOnPut) throw IllegalStateException("putOnlineCache failed")
        cache[entry.queryLc.trim().lowercase(Locale.ROOT)] = entry
    }

    override suspend fun clearOnlineCache() {
        clearCalls++
        if (throwOnClear) throw IllegalStateException("clearOnlineCache failed")
        cache.clear()
    }

    override fun observeDictSources(): Flow<List<DictSource>> = flowOf(emptyList())

    override suspend fun getDictSource(sourceId: Long): DictSource? = null

    override suspend fun findDictSourceByTitle(title: String): DictSource? = null

    override suspend fun importDictSource(
        meta: DictSourceMeta,
        entries: List<DictEntryDraft>,
        onDuplicateTitle: DuplicateDictPolicy,
    ): DictImportResult = error("unused in A12 tests")

    override suspend fun setDictSourceEnabled(sourceId: Long, enabled: Boolean) = Unit

    override suspend fun reorderDictSources(orderedIds: List<Long>) = Unit

    override suspend fun deleteDictSource(sourceId: Long) = Unit

    override suspend fun queryExtensionDicts(queryLc: String): List<DictHit> = emptyList()

    override suspend fun queryExtensionPrefix(prefixLc: String, limit: Int): List<String> = emptyList()

    override fun observeHistory(limit: Int): Flow<List<LookupHistoryItem>> = flowOf(emptyList())

    override suspend fun recordLookup(query: String) = Unit

    override suspend fun deleteHistory(query: String) = Unit

    override suspend fun clearHistory() = Unit

    override fun observeFavorites(): Flow<List<LookupFavorite>> = flowOf(emptyList())

    override suspend fun addFavorite(query: String): Boolean = false

    override suspend fun removeFavorite(query: String): Boolean = false

    override suspend fun toggleFavorite(query: String): Boolean = false

    override fun observeIsFavorite(query: String): Flow<Boolean> = flowOf(false)
}

/** 可替换在线数据源测试替身：记录调用词、可挂起/取消、可返回任意结果或抛异常。 */
internal class OnlineFakeDataSource(
    override val sourceName: String = "测试在线词典",
    override val isAvailable: Boolean = true,
    var responder: suspend (String) -> OnlineLookupOutcome = { OnlineLookupOutcome.NoEntry },
) : OnlineLookupDataSource {
    val calls: MutableList<String> = CopyOnWriteArrayList()
    private val cancelled = AtomicInteger(0)
    val cancelledCount: Int get() = cancelled.get()

    override suspend fun lookup(word: String): OnlineLookupOutcome {
        calls += word
        return try {
            responder(word)
        } catch (e: CancellationException) {
            cancelled.incrementAndGet()
            throw e
        }
    }
}

/** 可控网络状态提供者（测试替身）。 */
internal class OnlineFakeNetworkStatusProvider(initialOnline: Boolean = true) : NetworkStatusProvider {
    val onlineFlow = MutableStateFlow(initialOnline)

    override fun isOnline(): Boolean = onlineFlow.value

    override fun observeOnline(): Flow<Boolean> = onlineFlow

    fun setOnline(value: Boolean) {
        onlineFlow.value = value
    }
}

internal fun onlineSuccessOutcome(
    phonetic: String = "həˈləʊ",
    meanings: List<OnlineMeaning> = listOf(OnlineMeaning("noun", listOf("A greeting."))),
): OnlineLookupOutcome = OnlineLookupOutcome.Success(phonetic = phonetic, meanings = meanings)

internal fun sampleOnlineResult(
    query: String = "hello",
    sourceName: String = "测试在线词典",
    fetchedAt: Long = ONLINE_T0,
): OnlineLookupResult = OnlineLookupResult(
    query = query,
    phonetic = "həˈləʊ",
    meanings = listOf(
        OnlineMeaning(partOfSpeech = "noun", definitions = listOf("A greeting.")),
        OnlineMeaning(partOfSpeech = "verb", definitions = listOf("To greet.")),
    ),
    sourceName = sourceName,
    fetchedAt = fetchedAt,
)
