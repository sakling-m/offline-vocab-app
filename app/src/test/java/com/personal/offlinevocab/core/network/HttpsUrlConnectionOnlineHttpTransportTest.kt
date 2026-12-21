package com.personal.offlinevocab.core.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.net.URL
import java.security.cert.Certificate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

/**
 * A12：[HttpsUrlConnectionOnlineHttpTransport] 纯 JVM 测试（注入假 HttpsURLConnection，不访问公网）。
 */
class HttpsUrlConnectionOnlineHttpTransportTest {

    private class FakeHttpsUrlConnection(url: URL) : HttpsURLConnection(url) {
        var statusCode: Int = 200
        var body: String = ""
        var errorBody: String? = null
        var responseCodeAction: (() -> Int)? = null
        var onDisconnect: (() -> Unit)? = null
        var disconnectCount: Int = 0
        var connectCount: Int = 0

        override fun connect() {
            connectCount++
        }

        override fun disconnect() {
            disconnectCount++
            onDisconnect?.invoke()
        }

        override fun usingProxy(): Boolean = false

        override fun getCipherSuite(): String = "TLS_AES_128_GCM_SHA256"

        override fun getLocalCertificates(): Array<Certificate>? = null

        override fun getServerCertificates(): Array<Certificate>? = null

        override fun getResponseCode(): Int = responseCodeAction?.invoke() ?: statusCode

        override fun getInputStream(): InputStream = ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))

        override fun getErrorStream(): InputStream? =
            errorBody?.let { ByteArrayInputStream(it.toByteArray(Charsets.UTF_8)) }
    }

    private fun request(
        url: String = "https://dict.example.test/api/v2/entries/en/hello",
        headers: Map<String, String> = mapOf("Accept" to "application/json"),
        connectTimeoutMs: Int = 3_000,
        readTimeoutMs: Int = 3_000,
    ): OnlineHttpRequest = OnlineHttpRequest(
        url = url,
        method = "GET",
        headers = headers,
        connectTimeoutMs = connectTimeoutMs,
        readTimeoutMs = readTimeoutMs,
    )

    @Test
    fun httpsGet_returnsStatusAndBody_andSetsOnlyExpectedOptions() = runBlocking {
        val fake = FakeHttpsUrlConnection(URL("https://dict.example.test/api/v2/entries/en/hello")).apply {
            statusCode = 200
            body = """[{"word":"hello"}]"""
        }
        var openedUrl: URL? = null
        val transport = HttpsUrlConnectionOnlineHttpTransport(
            ioDispatcher = Dispatchers.IO,
            connectionFactory = { url ->
                openedUrl = url
                fake
            },
        )
        val response = transport.execute(request(headers = mapOf("Accept" to "application/json")))

        assertEquals(200, response.statusCode)
        assertEquals("""[{"word":"hello"}]""", response.body)
        assertEquals("https", openedUrl?.protocol)
        assertEquals("dict.example.test", openedUrl?.host)
        assertEquals("GET", fake.requestMethod)
        assertEquals(3_000, fake.connectTimeout)
        assertEquals(3_000, fake.readTimeout)
        assertFalse(fake.instanceFollowRedirects)
        assertFalse(fake.useCaches)
        assertTrue(fake.doInput)
        assertFalse(fake.doOutput)
        assertEquals("application/json", fake.getRequestProperty("Accept"))
        assertNull(fake.getRequestProperty("Authorization"))
        assertNull(fake.getRequestProperty("Cookie"))
        assertTrue(fake.disconnectCount >= 1)
    }

    @Test
    fun nonHttpsUrl_isRejectedBeforeOpeningConnection() {
        var factoryCalls = 0
        val transport = HttpsUrlConnectionOnlineHttpTransport(
            connectionFactory = {
                factoryCalls++
                error("should not open connection")
            },
        )
        assertThrows(OnlineLookupNetworkException::class.java) {
            runBlocking { transport.execute(request(url = "http://dict.example.test/en/hello")) }
        }
        assertThrows(OnlineLookupNetworkException::class.java) {
            runBlocking { transport.execute(request(url = "ftp://dict.example.test/en/hello")) }
        }
        assertEquals(0, factoryCalls)
    }

    @Test
    fun malformedUrl_mapsToNetworkException() {
        val transport = HttpsUrlConnectionOnlineHttpTransport(connectionFactory = { error("unused") })
        assertThrows(OnlineLookupNetworkException::class.java) {
            runBlocking { transport.execute(request(url = "not a url")) }
        }
    }

    @Test
    fun non2xxResponse_returnsStatusAndErrorBodyWithoutThrowing() = runBlocking {
        val fake = FakeHttpsUrlConnection(URL("https://dict.example.test/en/zzz")).apply {
            statusCode = 500
            errorBody = "server error"
        }
        val transport = HttpsUrlConnectionOnlineHttpTransport(connectionFactory = { fake })
        val response = transport.execute(request(url = "https://dict.example.test/en/zzz"))
        assertEquals(500, response.statusCode)
        assertEquals("server error", response.body)
        assertTrue(fake.disconnectCount >= 1)
    }

    @Test
    fun socketTimeout_mapsToOnlineLookupTimeoutException() {
        val fake = FakeHttpsUrlConnection(URL("https://dict.example.test/en/hello")).apply {
            responseCodeAction = { throw SocketTimeoutException("read timed out") }
        }
        val transport = HttpsUrlConnectionOnlineHttpTransport(connectionFactory = { fake })
        assertThrows(OnlineLookupTimeoutException::class.java) {
            runBlocking { transport.execute(request()) }
        }
        assertTrue(fake.disconnectCount >= 1)
    }

    @Test
    fun ioException_mapsToOnlineLookupNetworkException() {
        val fake = FakeHttpsUrlConnection(URL("https://dict.example.test/en/hello")).apply {
            responseCodeAction = { throw IOException("connection reset") }
        }
        val transport = HttpsUrlConnectionOnlineHttpTransport(connectionFactory = { fake })
        assertThrows(OnlineLookupNetworkException::class.java) {
            runBlocking { transport.execute(request()) }
        }
        assertTrue(fake.disconnectCount >= 1)
    }

    @Test
    fun cancellation_disconnectsBlockingConnection_andPropagatesCancellation() = runBlocking {
        val started = CountDownLatch(1)
        val disconnected = CountDownLatch(1)
        val fake = FakeHttpsUrlConnection(URL("https://dict.example.test/en/hello")).apply {
            responseCodeAction = {
                started.countDown()
                disconnected.await(30, TimeUnit.SECONDS)
                throw IOException("disconnected")
            }
            onDisconnect = { disconnected.countDown() }
        }
        val transport = HttpsUrlConnectionOnlineHttpTransport(
            ioDispatcher = Dispatchers.IO,
            connectionFactory = { fake },
        )
        var cancelled = false
        val job = launch(Dispatchers.Default) {
            try {
                transport.execute(request())
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            }
        }
        assertTrue("request should start", started.await(5, TimeUnit.SECONDS))
        // 取消必须立即 disconnect 并结束协程（不能等待 30 秒的假连接阻塞）。
        withTimeout(2_000) { job.cancelAndJoin() }
        assertTrue(job.isCancelled)
        assertTrue(cancelled)
        assertTrue("disconnect should be called on cancel", fake.disconnectCount >= 1)
        assertTrue(disconnected.await(1, TimeUnit.SECONDS))
    }
}
