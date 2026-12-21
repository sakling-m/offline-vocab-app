package com.personal.offlinevocab.core.network

import com.personal.offlinevocab.core.model.OnlineMeaning
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * A12：[HttpOnlineLookupDataSource] 纯 JVM 测试（注入传输桩与解析器，不依赖真实公网）。
 * 覆盖：成功解析、只发送单词文本、HTTPS URL/GET/超时参数、404/非 2xx、超时（传输异常 + 整体 3 秒上限）、
 * 网络异常、坏 JSON/空响应/空结果、外部取消、禁用配置。
 */
class HttpOnlineLookupDataSourceTest {

    private class RecordingTransport(
        var responder: suspend (OnlineHttpRequest) -> OnlineHttpResponse = { OnlineHttpResponse(200, "[]") },
    ) : OnlineHttpTransport {
        val requests = mutableListOf<OnlineHttpRequest>()
        var cancelledCount = 0

        override suspend fun execute(request: OnlineHttpRequest): OnlineHttpResponse {
            requests += request
            return try {
                responder(request)
            } catch (e: CancellationException) {
                cancelledCount++
                throw e
            }
        }
    }

    private fun config(
        endpointTemplate: String = "https://dict.example.test/api/v1/lookup/{word}",
        sourceName: String = "示例在线词典",
        enabled: Boolean = true,
        timeoutMs: Int = 3_000,
    ): OnlineLookupConfig = OnlineLookupConfig(
        endpointTemplate = endpointTemplate,
        sourceName = sourceName,
        enabled = enabled,
        timeoutMs = timeoutMs,
    )

    private fun dataSource(
        transport: OnlineHttpTransport,
        config: OnlineLookupConfig = config(),
        parser: OnlineLookupResponseParser = FreeDictionaryApiResponseParser,
    ): HttpOnlineLookupDataSource = HttpOnlineLookupDataSource(
        config = config,
        transport = transport,
        parser = parser,
        ioDispatcher = Dispatchers.IO,
    )

    private val validBody = """
        [{"word":"serendipity","phonetic":"ˌserənˈdɪpəti",
          "meanings":[{"partOfSpeech":"noun","definitions":[{"definition":"The occurrence of happy events by chance."}]}]}]
    """.trimIndent()

    @Test
    fun success_sendsOnlyWordOverHttpsGet_andMapsResult() = runBlocking {
        val transport = RecordingTransport { OnlineHttpResponse(200, validBody) }
        val source = dataSource(transport)
        val outcome = source.lookup("serendipity")

        assertTrue(outcome is OnlineLookupOutcome.Success)
        val success = outcome as OnlineLookupOutcome.Success
        assertEquals("ˌserənˈdɪpəti", success.phonetic)
        assertEquals(
            listOf(OnlineMeaning("noun", listOf("The occurrence of happy events by chance."))),
            success.meanings,
        )
        assertEquals("示例在线词典", source.sourceName)
        assertEquals(1, transport.requests.size)
        val request = transport.requests.single()
        assertEquals("https://dict.example.test/api/v1/lookup/serendipity", request.url)
        assertEquals("GET", request.method)
        assertEquals(mapOf("Accept" to "application/json"), request.headers)
        assertEquals(3_000, request.connectTimeoutMs)
        assertEquals(3_000, request.readTimeoutMs)
        // 只发送被查单词文本：URL 只有端点 + 路径段单词，不带查询串/设备/用户/学习参数；头部无身份信息。
        assertFalse(request.url.contains("?"))
        assertFalse(request.url.contains("device", ignoreCase = true))
        assertFalse(request.url.contains("user", ignoreCase = true))
        assertFalse(request.url.contains("token", ignoreCase = true))
        assertTrue(request.headers.keys.all { it == "Accept" })
    }

    @Test
    fun wordEncoding_usesPathSegmentEscaping_onlyWordInUrl() = runBlocking {
        val transport = RecordingTransport { OnlineHttpResponse(200, validBody) }
        val source = dataSource(transport)
        source.lookup("ice cream")
        source.lookup("a/o?x=1")
        assertEquals(
            listOf(
                "https://dict.example.test/api/v1/lookup/ice%20cream",
                "https://dict.example.test/api/v1/lookup/a%2Fo%3Fx%3D1",
            ),
            transport.requests.map { it.url },
        )
        assertTrue(transport.requests.all { it.method == "GET" && it.headers.size == 1 })
    }

    @Test
    fun configuredEndpointAndSourceName_areUsedInRequest() = runBlocking {
        val transport = RecordingTransport { OnlineHttpResponse(200, validBody) }
        val custom = config(
            endpointTemplate = "https://other.example.org/define/{word}",
            sourceName = "另一个在线词典",
        )
        val source = dataSource(transport, custom)
        assertEquals("另一个在线词典", source.sourceName)
        source.lookup("hello")
        assertEquals("https://other.example.org/define/hello", transport.requests.single().url)
    }

    @Test
    fun http404_mapsToNoEntry() = runBlocking {
        val transport = RecordingTransport { OnlineHttpResponse(404, "{\"title\":\"No Definitions Found\"}") }
        val outcome = dataSource(transport).lookup("zzzzqqqxx")
        assertEquals(OnlineLookupOutcome.NoEntry, outcome)
    }

    @Test
    fun non2xx_mapsToHttpFailureWithStatus() = runBlocking {
        for (status in listOf(301, 302, 400, 429, 500, 503)) {
            val transport = RecordingTransport { OnlineHttpResponse(status, "err") }
            val outcome = dataSource(transport).lookup("hello")
            assertTrue("status=$status", outcome is OnlineLookupOutcome.Failure)
            val failure = (outcome as OnlineLookupOutcome.Failure).failure
            assertEquals(OnlineLookupFailureKind.HTTP, failure.kind)
            assertEquals(status, failure.httpStatus)
            assertEquals(1, transport.requests.size)
        }
    }

    @Test
    fun transportTimeoutException_mapsToTimeoutFailure() = runBlocking {
        val transport = RecordingTransport { throw OnlineLookupTimeoutException("timeout") }
        val outcome = dataSource(transport).lookup("hello")
        assertTrue(outcome is OnlineLookupOutcome.Failure)
        assertEquals(
            OnlineLookupFailureKind.TIMEOUT,
            (outcome as OnlineLookupOutcome.Failure).failure.kind,
        )
    }

    @Test
    fun overallTimeout_cancelsTransport_andMapsToTimeoutFailure() = runBlocking {
        var cancelled = false
        val transport = RecordingTransport {
            try {
                awaitCancellation()
            } finally {
                cancelled = true
            }
        }
        val source = dataSource(transport, config(timeoutMs = 80))
        val outcome = withTimeout(2_000) { source.lookup("hello") }
        assertTrue(outcome is OnlineLookupOutcome.Failure)
        assertEquals(
            OnlineLookupFailureKind.TIMEOUT,
            (outcome as OnlineLookupOutcome.Failure).failure.kind,
        )
        assertTrue("transport coroutine should be cancelled on timeout", cancelled)
        assertEquals(1, transport.cancelledCount)
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun networkExceptionAndIOException_mapToNetworkFailure() = runBlocking {
        val throwsNetwork = RecordingTransport { throw OnlineLookupNetworkException("reset") }
        val o1 = dataSource(throwsNetwork).lookup("hello")
        assertEquals(
            OnlineLookupFailureKind.NETWORK,
            (o1 as OnlineLookupOutcome.Failure).failure.kind,
        )
        val throwsIo = RecordingTransport { throw IOException("io") }
        val o2 = dataSource(throwsIo).lookup("hello")
        assertEquals(
            OnlineLookupFailureKind.NETWORK,
            (o2 as OnlineLookupOutcome.Failure).failure.kind,
        )
        val throwsOther = RecordingTransport { throw IllegalStateException("boom") }
        val o3 = dataSource(throwsOther).lookup("hello")
        assertEquals(
            OnlineLookupFailureKind.UNKNOWN,
            (o3 as OnlineLookupOutcome.Failure).failure.kind,
        )
    }

    @Test
    fun emptyBodyBadJsonAndParserException_mapToParseFailure() = runBlocking {
        val bodies = listOf("", "   ", "not json", "[{", "{}", "<html>bad</html>", "[]")
        for (body in bodies) {
            val transport = RecordingTransport { OnlineHttpResponse(200, body) }
            val outcome = dataSource(transport).lookup("hello")
            if (body == "[]") {
                assertEquals("expected NoEntry for empty array", OnlineLookupOutcome.NoEntry, outcome)
            } else {
                assertTrue("body=<$body> was $outcome", outcome is OnlineLookupOutcome.Failure)
                assertEquals(
                    OnlineLookupFailureKind.PARSE,
                    (outcome as OnlineLookupOutcome.Failure).failure.kind,
                )
            }
        }
        val throwingParser = OnlineLookupResponseParser { throw IllegalStateException("parser bug") }
        val transport = RecordingTransport { OnlineHttpResponse(200, validBody) }
        val outcome = dataSource(transport, parser = throwingParser).lookup("hello")
        assertEquals(
            OnlineLookupFailureKind.PARSE,
            (outcome as OnlineLookupOutcome.Failure).failure.kind,
        )
    }

    @Test
    fun externalCancellation_propagates_andCancelsTransport() = runBlocking {
        val started = CompletableDeferred<Unit>()
        var transportCancelled = false
        val transport = RecordingTransport {
            started.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                transportCancelled = true
            }
        }
        val source = dataSource(transport)
        var completed = false
        var caughtCancel = false
        val job = launch(Dispatchers.Default) {
            try {
                source.lookup("hello")
                completed = true
            } catch (e: CancellationException) {
                caughtCancel = true
                throw e
            }
        }
        withTimeout(2_000) { started.await() }
        withTimeout(2_000) { job.cancelAndJoin() }
        assertTrue(caughtCancel)
        assertFalse(completed)
        assertTrue(transportCancelled)
        assertEquals(1, transport.cancelledCount)
    }

    @Test
    fun disabledConfig_isUnavailable_andNeverCallsTransport() = runBlocking {
        val transport = RecordingTransport { OnlineHttpResponse(200, validBody) }
        val source = dataSource(transport, config(enabled = false))
        assertFalse(source.isAvailable)
        val outcome = source.lookup("hello")
        assertEquals(
            OnlineLookupFailureKind.UNAVAILABLE,
            (outcome as OnlineLookupOutcome.Failure).failure.kind,
        )
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun blankWord_returnsNoEntryWithoutRequest() = runBlocking {
        val transport = RecordingTransport { OnlineHttpResponse(200, validBody) }
        val source = dataSource(transport)
        assertEquals(OnlineLookupOutcome.NoEntry, source.lookup("   "))
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun factoryWithInjectedTransport_keepsSourceReplaceable() = runBlocking {
        val transport = RecordingTransport { OnlineHttpResponse(200, validBody) }
        val source = OnlineLookupDataSourceFactory.create(
            config = config(),
            transport = transport,
            ioDispatcher = Dispatchers.IO,
        )
        assertTrue(source.isAvailable)
        val outcome = source.lookup("hello")
        assertTrue(outcome is OnlineLookupOutcome.Success)
        assertEquals("https://dict.example.test/api/v1/lookup/hello", transport.requests.single().url)
    }
}
