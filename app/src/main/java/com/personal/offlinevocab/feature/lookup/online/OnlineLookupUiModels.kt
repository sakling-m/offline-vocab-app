package com.personal.offlinevocab.feature.lookup.online

import com.personal.offlinevocab.core.model.OnlineLookupResult
import com.personal.offlinevocab.core.network.OnlineLookupFailure
import com.personal.offlinevocab.core.network.OnlineLookupFailureKind

/** 在线查词界面固定文案常量（A12）。 */
const val ONLINE_LOOKUP_DISCLAIMER: String = "在线释义，仅供参考"
const val ONLINE_LOOKUP_BUTTON_LABEL: String = "在线查询"
const val ONLINE_LOOKUP_CANCEL_LABEL: String = "取消"
const val ONLINE_LOOKUP_CLEAR_CACHE_LABEL: String = "清空在线缓存"
const val ONLINE_LOOKUP_EMPTY_RESULT_PREFIX: String = "在线词典未找到"

/** 在线查词区域阶段（HIDDEN 表示本地命中/设置关闭/断网/数据源不可用，组件不渲染任何内容）。 */
enum class OnlineLookupPhase {
    HIDDEN,
    IDLE,
    LOADING,
    RESULT,
    NO_ENTRY,
    ERROR,
}

/**
 * 在线查词 UI 状态（A12；只追加在本地查词结果之后的附加区域，不替换任何本地卡片/空态）。
 *
 * - [visible] = 本地全部未命中 && onlineLookupEnabled && 联网 && 数据源可用；
 * - [autoMode] 对应设置 onlineLookupAuto（true 时本地未命中自动发起一次查询；false 只显示「在线查询」按钮）；
 * - [result] 仅在 [OnlineLookupPhase.RESULT] 时非空；[fromCache] 表示命中本地 `online_lookup_cache`；
 * - [errorMessage] 为失败提示（保留本地结果/空态，不重试轰炸）。
 */
data class OnlineLookupUiState(
    val visible: Boolean = false,
    val autoMode: Boolean = false,
    val phase: OnlineLookupPhase = OnlineLookupPhase.HIDDEN,
    val query: String? = null,
    val result: OnlineLookupResult? = null,
    val fromCache: Boolean = false,
    val errorMessage: String? = null,
    val notice: String? = null,
) {
    /** 是否显示「在线查询」按钮（手动模式空闲或失败后手动重试）。 */
    val showQueryButton: Boolean
        get() = visible && (phase == OnlineLookupPhase.IDLE || phase == OnlineLookupPhase.ERROR)

    val loading: Boolean
        get() = visible && phase == OnlineLookupPhase.LOADING

    val hasResult: Boolean
        get() = visible && phase == OnlineLookupPhase.RESULT && result != null
}

/** 把在线查词失败分类映射为稳定的中文提示（均说明已保留本地结果/空态）。 */
fun onlineLookupErrorMessage(failure: OnlineLookupFailure): String = when (failure.kind) {
    OnlineLookupFailureKind.TIMEOUT -> "在线查询超时（3 秒），已保留本地结果"
    OnlineLookupFailureKind.NETWORK -> "网络异常，在线查询失败，已保留本地结果"
    OnlineLookupFailureKind.HTTP -> "在线词典服务异常（HTTP ${failure.httpStatus ?: "未知"}），已保留本地结果"
    OnlineLookupFailureKind.PARSE -> "在线词典返回格式异常，已保留本地结果"
    OnlineLookupFailureKind.UNAVAILABLE -> "在线查词暂不可用，已保留本地结果"
    OnlineLookupFailureKind.UNKNOWN -> "在线查询失败，已保留本地结果"
}
