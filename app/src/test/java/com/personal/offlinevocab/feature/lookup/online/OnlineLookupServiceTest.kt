package com.personal.offlinevocab.feature.lookup.online

import com.personal.offlinevocab.core.model.OnlineCacheEntry
import com.personal.offlinevocab.core.model.OnlineLookupResult
import com.personal.offlinevocab.core.model.OnlineMeaning
import com.personal.offlinevocab.core.network.OnlineLookupFailure
import com.personal.offlinevocab.core.network.OnlineLookupFailureKind
import com.personal.offlinevocab.core.network.OnlineLookupJson
import com.personal.offlinevocab.core.network.OnlineLookupOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * A12：[OnlineLookupService] 纯 JVM 测试（替身缓存仓库 + 替身数据源 + 注入时钟）。
 * 覆盖：成功映射/缓存写入、缓存命中不重复请求、坏缓存按未命中、空结果不缓存、各类失败不缓存不重试、
 * 异常/取消处理、数据源不可用、缓存读写异常降级、清空缓存、fetchedAt 使用注入 AppClock。
 */
class OnlineLookupServiceTest {

    private fun service(
        repo: FakeOnlineLookupRepository = FakeOnlineLookupRepository(),
        dataSource: OnlineFakeDataSource = OnlineFakeDataSource(),
        clock: OnlineFakeClock = OnlineFakeClock(),
    ): Triple<OnlineLookupService, FakeOnlineLookupRepository, OnlineFakeDataSource> {
        return Triple(OnlineLookupService(repo, dataSource, clock), repo, dataSource)
    }

    @Test
    fun cacheMiss_fetchesMapsToOnlineLookupResult_writesJsonCacheWithClockTimestamp() = runBlocking {
        val clock = OnlineFakeClock(ONLINE_T0)
        val repo = FakeOnlineLookupRepository()
        val source = OnlineFakeDataSource(
            sourceName = "测试在线词典",
            responder = {
                OnlineLookupOutcome.Success(
                    phonetic = " həˈləʊ ",
                    meanings = listOf(
                        OnlineMeaning("noun", listOf("A greeting.")),
                        OnlineMeaning("verb", listOf("To greet.")),
                    ),
                )
            },
        )
        val svc = OnlineLookupService(repo, source, clock)
        val result = svc.lookup("  Hello ")

        assertTrue(result is OnlineLookupFetchResult.Success)
        val success = result as OnlineLookupFetchResult.Success
        assertEquals(false, success.fromCache)
        assertEquals("hello", success.result.query)
        assertEquals("həˈləʊ", success.result.phonetic)
        assertEquals("测试在线词典", success.result.sourceName)
        assertEquals(ONLINE_T0, success.result.fetchedAt)
        assertEquals(
            listOf(
                OnlineMeaning("noun", listOf("A greeting.")),
                OnlineMeaning("verb", listOf("To greet.")),
            ),
            success.result.meanings,
        )
        // 数据源只收到规范化后的 queryLc。
        assertEquals(listOf("hello"), source.calls)
        // 缓存写入：queryLc 小写、resultJson 为该结果 JSON、fetchedAt 用注入时钟。
        assertEquals(1, repo.putCalls.size)
        val entry = repo.putCalls.single()
        assertEquals("hello", entry.queryLc)
        assertEquals(ONLINE_T0, entry.fetchedAt)
        assertEquals(success.result, OnlineLookupJson.decode(entry.resultJson))
        assertEquals(entry, repo.cache["hello"])
    }

    @Test
    fun cacheHit_returnsStoredResultWithoutCallingDataSourceOrRewritingCache() = runBlocking {
        val clock = OnlineFakeClock(ONLINE_T0 + 5_000L)
        val repo = FakeOnlineLookupRepository()
        val stored = sampleOnlineResult(query = "serendipity", fetchedAt = ONLINE_T0)
        repo.cache["serendipity"] = OnlineCacheEntry(
            queryLc = "serendipity",
            resultJson = OnlineLookupJson.encode(stored),
            fetchedAt = stored.fetchedAt,
        )
        val source = OnlineFakeDataSource(responder = { error("must not call data source on cache hit") })
        val svc = OnlineLookupService(repo, source, clock)

        val result = svc.lookup("Serendipity")
        assertTrue(result is OnlineLookupFetchResult.Success)
        val success = result as OnlineLookupFetchResult.Success
        assertTrue(success.fromCache)
        assertEquals(stored, success.result)
        assertEquals(listOf("serendipity"), repo.getCalls)
        assertTrue(source.calls.isEmpty())
        assertTrue(repo.putCalls.isEmpty())
    }

    @Test
    fun repeatedLookupOfSameWord_usesCache_noDuplicateRequest() = runBlocking {
        val repo = FakeOnlineLookupRepository()
        val source = OnlineFakeDataSource(responder = { onlineSuccessOutcome() })
        val svc = OnlineLookupService(repo, source, OnlineFakeClock())

        val first = svc.lookup("hello") as OnlineLookupFetchResult.Success
        assertEquals(false, first.fromCache)
        val second = svc.lookup("HELLO") as OnlineLookupFetchResult.Success
        assertTrue(second.fromCache)
        assertEquals(first.result, second.result)
        assertEquals(listOf("hello"), source.calls)
        assertEquals(1, repo.putCalls.size)
    }

    @Test
    fun corruptCacheJson_isTreatedAsMiss_refetchesAndOverwrites() = runBlocking {
        val repo = FakeOnlineLookupRepository()
        repo.cache["hello"] = OnlineCacheEntry(queryLc = "hello", resultJson = "{bad json", fetchedAt = 1L)
        val source = OnlineFakeDataSource(responder = { onlineSuccessOutcome() })
        val svc = OnlineLookupService(repo, source, OnlineFakeClock())

        val result = svc.lookup("hello") as OnlineLookupFetchResult.Success
        assertEquals(false, result.fromCache)
        assertEquals(listOf("hello"), source.calls)
        assertEquals(1, repo.putCalls.size)
        assertNotNull(OnlineLookupJson.decode(repo.cache["hello"]?.resultJson))
    }

    @Test
    fun noEntry_isReturnedAndNotCached() = runBlocking {
        val repo = FakeOnlineLookupRepository()
        val source = OnlineFakeDataSource(responder = { OnlineLookupOutcome.NoEntry })
        val svc = OnlineLookupService(repo, source, OnlineFakeClock())

        assertEquals(OnlineLookupFetchResult.NoEntry, svc.lookup("zzzzqqqxx"))
        assertTrue(repo.putCalls.isEmpty())
        assertTrue(repo.cache.isEmpty())
        // 空结果不缓存：再次查询仍会发起一次请求（手动触发，不是自动重试循环）。
        assertEquals(OnlineLookupFetchResult.NoEntry, svc.lookup("zzzzqqqxx"))
        assertEquals(listOf("zzzzqqqxx", "zzzzqqqxx"), source.calls)
    }

    @Test
    fun failureKinds_arePropagatedWithNoCacheAndNoRetry() = runBlocking {
        val cases = listOf(
            OnlineLookupFailure(OnlineLookupFailureKind.TIMEOUT),
            OnlineLookupFailure(OnlineLookupFailureKind.NETWORK),
            OnlineLookupFailure(OnlineLookupFailureKind.HTTP, httpStatus = 503),
            OnlineLookupFailure(OnlineLookupFailureKind.PARSE),
            OnlineLookupFailure(OnlineLookupFailureKind.UNAVAILABLE),
        )
        for (failure in cases) {
            val repo = FakeOnlineLookupRepository()
            val source = OnlineFakeDataSource(responder = { OnlineLookupOutcome.Failure(failure) })
            val svc = OnlineLookupService(repo, source, OnlineFakeClock())
            val result = svc.lookup("hello")
            assertTrue(result is OnlineLookupFetchResult.Failure)
            assertEquals(failure, (result as OnlineLookupFetchResult.Failure).failure)
            assertEquals("no retry loop for $failure", 1, source.calls.size)
            assertTrue(repo.putCalls.isEmpty())
        }
    }

    @Test
    fun dataSourceThrowsUnexpectedException_mapsToUnknownFailure() = runBlocking {
        val repo = FakeOnlineLookupRepository()
        val source = OnlineFakeDataSource(responder = { throw IllegalStateException("boom") })
        val svc = OnlineLookupService(repo, source, OnlineFakeClock())
        val result = svc.lookup("hello")
        assertTrue(result is OnlineLookupFetchResult.Failure)
        assertEquals(
            OnlineLookupFailureKind.UNKNOWN,
            (result as OnlineLookupFetchResult.Failure).failure.kind,
        )
        assertEquals(1, source.calls.size)
        assertTrue(repo.putCalls.isEmpty())
    }

    @Test
    fun cancellation_propagatesWithoutCacheWrite() = runBlocking {
        val repo = FakeOnlineLookupRepository()
        val source = OnlineFakeDataSource(responder = { throw CancellationException("cancelled") })
        val svc = OnlineLookupService(repo, source, OnlineFakeClock())
        try {
            svc.lookup("hello")
            fail("expected CancellationException")
        } catch (e: CancellationException) {
            // expected
        }
        assertTrue(repo.putCalls.isEmpty())
    }

    @Test
    fun unavailableSource_returnsUnavailableWithoutRequest_butCacheHitStillWorks() = runBlocking {
        val repo = FakeOnlineLookupRepository()
        val source = OnlineFakeDataSource(isAvailable = false, responder = { error("must not call") })
        val svc = OnlineLookupService(repo, source, OnlineFakeClock())
        val result = svc.lookup("hello")
        assertEquals(
            OnlineLookupFailureKind.UNAVAILABLE,
            (result as OnlineLookupFetchResult.Failure).failure.kind,
        )
        assertTrue(source.calls.isEmpty())

        val cached = sampleOnlineResult(query = "cached")
        repo.cache["cached"] = OnlineCacheEntry("cached", OnlineLookupJson.encode(cached), cached.fetchedAt)
        val hit = svc.lookup("cached") as OnlineLookupFetchResult.Success
        assertTrue(hit.fromCache)
        assertEquals(cached, hit.result)
        assertTrue(source.calls.isEmpty())
    }

    @Test
    fun cacheReadFailure_fallsBackToOnlineFetch() = runBlocking {
        val repo = FakeOnlineLookupRepository().apply { throwOnGet = true }
        val source = OnlineFakeDataSource(responder = { onlineSuccessOutcome() })
        val svc = OnlineLookupService(repo, source, OnlineFakeClock())
        val result = svc.lookup("hello") as OnlineLookupFetchResult.Success
        assertEquals(false, result.fromCache)
        assertEquals(listOf("hello"), source.calls)
    }

    @Test
    fun cacheWriteFailure_stillReturnsSuccessfulResult() = runBlocking {
        val repo = FakeOnlineLookupRepository().apply { throwOnPut = true }
        val source = OnlineFakeDataSource(responder = { onlineSuccessOutcome() })
        val svc = OnlineLookupService(repo, source, OnlineFakeClock())
        val result = svc.lookup("hello") as OnlineLookupFetchResult.Success
        assertEquals(false, result.fromCache)
        assertEquals("hello", result.result.query)
        assertEquals(1, repo.putCalls.size)
        assertTrue(repo.cache.isEmpty())
    }

    @Test
    fun emptyMeaningsInSuccess_treatedAsNoEntry_notCached() = runBlocking {
        val repo = FakeOnlineLookupRepository()
        val source = OnlineFakeDataSource(
            responder = { OnlineLookupOutcome.Success("", listOf(OnlineMeaning("noun", emptyList()))) },
        )
        val svc = OnlineLookupService(repo, source, OnlineFakeClock())
        assertEquals(OnlineLookupFetchResult.NoEntry, svc.lookup("hello"))
        assertTrue(repo.putCalls.isEmpty())
    }

    @Test
    fun blankSourceName_fallsBackToDefaultName() = runBlocking {
        val repo = FakeOnlineLookupRepository()
        val source = OnlineFakeDataSource(sourceName = "   ", responder = { onlineSuccessOutcome() })
        val svc = OnlineLookupService(repo, source, OnlineFakeClock())
        val result = svc.lookup("hello") as OnlineLookupFetchResult.Success
        assertEquals(OnlineLookupService.DEFAULT_SOURCE_NAME, result.result.sourceName)
    }

    @Test
    fun fetchedAt_comesFromInjectedClock_eachFetchUsesCurrentClockValue() = runBlocking {
        val clock = OnlineFakeClock(1_000L)
        val repo = FakeOnlineLookupRepository()
        val source = OnlineFakeDataSource(responder = { onlineSuccessOutcome() })
        val svc = OnlineLookupService(repo, source, clock)

        val first = svc.lookup("hello") as OnlineLookupFetchResult.Success
        assertEquals(1_000L, first.result.fetchedAt)
        assertEquals(1_000L, repo.putCalls.single().fetchedAt)

        clock.current = 9_999L
        val second = svc.lookup("world") as OnlineLookupFetchResult.Success
        assertEquals(9_999L, second.result.fetchedAt)
        assertEquals(9_999L, repo.putCalls.last().fetchedAt)
        // 缓存 JSON 中的 fetchedAt 与结果一致。
        val decoded = OnlineLookupJson.decode(repo.cache["world"]?.resultJson)
        assertEquals(9_999L, decoded?.fetchedAt)
    }

    @Test
    fun blankQuery_returnsNoEntryWithoutCacheOrRequest() = runBlocking {
        val repo = FakeOnlineLookupRepository()
        val source = OnlineFakeDataSource(responder = { error("must not call") })
        val svc = OnlineLookupService(repo, source, OnlineFakeClock())
        assertEquals(OnlineLookupFetchResult.NoEntry, svc.lookup("   "))
        assertTrue(repo.getCalls.isEmpty())
        assertTrue(source.calls.isEmpty())
    }

    @Test
    fun clearCache_delegatesToLookupRepository() = runBlocking {
        val repo = FakeOnlineLookupRepository()
        repo.cache["hello"] = OnlineCacheEntry("hello", OnlineLookupJson.encode(sampleOnlineResult()), ONLINE_T0)
        val svc = OnlineLookupService(repo, OnlineFakeDataSource(), OnlineFakeClock())
        svc.clearCache()
        assertEquals(1, repo.clearCalls)
        assertTrue(repo.cache.isEmpty())
        assertNull(repo.cache["hello"])
    }

    @Test
    fun storedResultJson_hasExpectedStructure() = runBlocking {
        val repo = FakeOnlineLookupRepository()
        val source = OnlineFakeDataSource(responder = { onlineSuccessOutcome() })
        val svc = OnlineLookupService(repo, source, OnlineFakeClock(ONLINE_T0))
        val success = svc.lookup("hello") as OnlineLookupFetchResult.Success
        val decoded = OnlineLookupJson.decode(repo.cache["hello"]?.resultJson)
        val expected = OnlineLookupResult(
            query = "hello",
            phonetic = "həˈləʊ",
            meanings = listOf(OnlineMeaning("noun", listOf("A greeting."))),
            sourceName = "测试在线词典",
            fetchedAt = ONLINE_T0,
        )
        assertEquals(expected, success.result)
        assertEquals(expected, decoded)
    }
}
