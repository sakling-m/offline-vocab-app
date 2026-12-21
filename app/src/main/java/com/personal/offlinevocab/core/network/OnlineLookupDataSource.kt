package com.personal.offlinevocab.core.network

import com.personal.offlinevocab.core.model.OnlineMeaning

/** 在线查词失败分类（A12）。 */
enum class OnlineLookupFailureKind {
    /** 单次请求超过 3 秒（含连接/读取/整体超时）。 */
    TIMEOUT,

    /** 网络不可达、TLS 失败、连接被取消或 IO 异常。 */
    NETWORK,

    /** HTTP 响应状态不是 2xx（404 单独映射为空结果，不算失败）。 */
    HTTP,

    /** 响应体为空、不是合法 JSON 或结构不符合预期。 */
    PARSE,

    /** 数据源未启用/未配置或在当前版本默认禁用。 */
    UNAVAILABLE,

    /** 其它未预期异常。 */
    UNKNOWN,
}

/** 一次在线查词失败的分类信息；[httpStatus] 仅在 [OnlineLookupFailureKind.HTTP] 时有值。 */
data class OnlineLookupFailure(
    val kind: OnlineLookupFailureKind,
    val httpStatus: Int? = null,
)

/** 在线查词数据源调用结果（A12；纯数据，不含时间，由上层用注入时钟填充 fetchedAt）。 */
sealed interface OnlineLookupOutcome {
    /** 成功取得词条：phonetic 可为空串，meanings 至少包含一条定义。 */
    data class Success(
        val phonetic: String,
        val meanings: List<OnlineMeaning>,
    ) : OnlineLookupOutcome

    /** 服务正常响应但没有该词释义（如 HTTP 404 或空数组），不写入缓存。 */
    data object NoEntry : OnlineLookupOutcome

    /** 超时 / 网络 / HTTP 非 2xx / 解析失败 / 数据源不可用等失败。 */
    data class Failure(val failure: OnlineLookupFailure) : OnlineLookupOutcome
}

/**
 * 可替换的在线查词数据源接口（A12；仅 `core/network` 与 `feature/lookup/online` 使用）。
 *
 * 实现约定：
 * - 只走 HTTPS，只发送被查单词文本（不带设备/用户/学习数据），不登录、不上传、不做重试循环；
 * - 单次请求整体超时 3 秒，外部取消以 CancellationException 传播（不得吞掉取消）；
 * - 所有失败以 [OnlineLookupOutcome.Failure] 返回，不向调用方抛业务异常；
 * - 默认生产配置（Free Dictionary API 适配器）因条款未完全核实保持禁用（[isAvailable] = false），
 *   界面据此隐藏在线入口；测试与后续接线可注入替身或显式启用的实现。
 */
interface OnlineLookupDataSource {
    /** 数据来源名称（写入 OnlineLookupResult.sourceName 并在界面标注）。 */
    val sourceName: String

    /** 数据源是否可用/已启用；默认 true，禁用实现返回 false。 */
    val isAvailable: Boolean get() = true

    /** 查询在线词典；[word] 为规范化后的查询串。 */
    suspend fun lookup(word: String): OnlineLookupOutcome
}

/** 在线查词超时错误类型（连接/读取/整体超时统一映射）。 */
class OnlineLookupTimeoutException(
    message: String = "在线查词超时",
    cause: Throwable? = null,
) : Exception(message, cause)

/** 在线查词网络错误类型（非 HTTPS、连接/TLS/IO 异常等）。 */
class OnlineLookupNetworkException(
    message: String = "在线查词网络错误",
    cause: Throwable? = null,
) : Exception(message, cause)
