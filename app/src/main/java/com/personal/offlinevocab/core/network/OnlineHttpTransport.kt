package com.personal.offlinevocab.core.network

/**
 * 一次在线查词 HTTP 请求（A12 内部传输层；只发 GET，不带请求体）。
 * 调用方只把单词文本拼进 HTTPS URL，[headers] 仅用于 Accept 等静态协议头，不得携带设备/用户/学习数据。
 */
data class OnlineHttpRequest(
    val url: String,
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val connectTimeoutMs: Int = OnlineLookupConfig.DEFAULT_TIMEOUT_MS,
    val readTimeoutMs: Int = OnlineLookupConfig.DEFAULT_TIMEOUT_MS,
)

/** HTTP 响应（状态码 + 已读取的响应体文本）。 */
data class OnlineHttpResponse(
    val statusCode: Int,
    val body: String,
)

/**
 * 可注入的 HTTP 传输接口（A12 测试可注入桩，不依赖真实公网）。
 * 非 2xx 以普通 [OnlineHttpResponse] 返回（不抛异常）；超时抛 [OnlineLookupTimeoutException]；
 * 网络/协议错误抛 [OnlineLookupNetworkException]；外部取消以 CancellationException 传播。
 */
interface OnlineHttpTransport {
    suspend fun execute(request: OnlineHttpRequest): OnlineHttpResponse
}
