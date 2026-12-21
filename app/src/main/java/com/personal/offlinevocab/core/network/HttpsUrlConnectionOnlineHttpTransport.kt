package com.personal.offlinevocab.core.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.net.MalformedURLException
import java.net.SocketTimeoutException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.coroutineContext

/**
 * 系统自带 [HttpsURLConnection] 实现的在线查词传输（A12；不引入任何第三方网络库）。
 *
 * - 仅允许 https URL（其它协议在打开连接前拒绝）；
 * - 不跟随重定向（instanceFollowRedirects = false），3xx 作为非成功状态返回；
 * - 连接/读取超时由调用方传入（3 秒）；整体 3 秒超时由数据源 `withTimeout` 保证；
 * - 取消：协程被取消时由同作用域的取消监听协程立即主动 `disconnect()`，阻塞读取随之退出并抛出取消；
 * - 响应体按 UTF-8 读取，超过 [MAX_RESPONSE_CHARS] 字符时按网络错误处理，避免异常大响应拖垮内存。
 *
 * @param connectionFactory 可注入连接工厂（默认 `url.openConnection() as HttpsURLConnection`），测试可替换为假连接。
 */
class HttpsUrlConnectionOnlineHttpTransport(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val connectionFactory: (URL) -> HttpsURLConnection = { url ->
        url.openConnection() as HttpsURLConnection
    },
) : OnlineHttpTransport {

    override suspend fun execute(request: OnlineHttpRequest): OnlineHttpResponse = withContext(ioDispatcher) {
        val url = try {
            URL(request.url)
        } catch (e: MalformedURLException) {
            throw OnlineLookupNetworkException("在线查词地址无效", e)
        }
        if (!url.protocol.equals("https", ignoreCase = true)) {
            throw OnlineLookupNetworkException("仅允许 HTTPS 请求")
        }
        val connection = try {
            connectionFactory(url)
        } catch (e: Exception) {
            throw OnlineLookupNetworkException("无法建立 HTTPS 连接：${e.message ?: e.javaClass.simpleName}", e)
        }
        val cancelWatcher = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                try {
                    connection.disconnect()
                } catch (ignored: Exception) {
                    // 取消时尽量断开连接，忽略底层异常
                }
            }
        }
        try {
            connection.requestMethod = request.method
            connection.connectTimeout = request.connectTimeoutMs
            connection.readTimeout = request.readTimeoutMs
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.doInput = true
            connection.doOutput = false
            for ((name, value) in request.headers) {
                connection.setRequestProperty(name, value)
            }
            val status = connection.responseCode
            val stream: InputStream? = if (status in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            val body = stream?.use { readBodyLimited(it) }.orEmpty()
            OnlineHttpResponse(statusCode = status, body = body)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            coroutineContext.ensureActive()
            throw OnlineLookupTimeoutException("在线查词超时", e)
        } catch (e: IOException) {
            coroutineContext.ensureActive()
            throw OnlineLookupNetworkException("在线查词网络错误：${e.message ?: e.javaClass.simpleName}", e)
        } catch (e: Exception) {
            coroutineContext.ensureActive()
            throw OnlineLookupNetworkException("在线查词网络错误：${e.message ?: e.javaClass.simpleName}", e)
        } finally {
            cancelWatcher.cancel()
            try {
                connection.disconnect()
            } catch (ignored: Exception) {
                // 忽略断开连接时的底层异常
            }
        }
    }

    private fun readBodyLimited(input: InputStream): String {
        val reader = input.bufferedReader(Charsets.UTF_8)
        val builder = StringBuilder()
        val chunk = CharArray(READ_CHUNK_CHARS)
        while (true) {
            val read = reader.read(chunk)
            if (read < 0) break
            if (builder.length + read > MAX_RESPONSE_CHARS) {
                throw IOException("在线查词响应过大")
            }
            builder.append(chunk, 0, read)
        }
        return builder.toString()
    }

    companion object {
        /** 单次响应体字符上限（约 256K 字符）。 */
        const val MAX_RESPONSE_CHARS: Int = 256 * 1024
        private const val READ_CHUNK_CHARS: Int = 4096
    }
}
