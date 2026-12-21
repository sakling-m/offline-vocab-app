package com.personal.offlinevocab.core.network

import java.net.URI
import java.net.URLEncoder

/**
 * 在线查词配置（A12）。
 *
 * - [endpointTemplate] 为可配置的 HTTPS 地址模板，必须包含 `{word}` 占位符；
 *   业务层不写死任何在线服务，仅通过 [OnlineLookupDataSource] 接口交互；
 * - [timeoutMs] 为单次请求整体超时，默认 3000ms（上限 3000ms，不符合"单次请求超时 3 秒"的配置会被拒绝）；
 * - [enabled] 默认 false：Free Dictionary API 仅完成了电脑端 curl 连通性/响应/许可探测，
 *   服务条款未完全核实，按停止条件保持默认禁用；接线方确认条款与署名后再显式开启或换用其它端点。
 */
data class OnlineLookupConfig(
    val endpointTemplate: String,
    val sourceName: String = DEFAULT_SOURCE_NAME,
    val enabled: Boolean = false,
    val timeoutMs: Int = DEFAULT_TIMEOUT_MS,
) {
    init {
        require(timeoutMs in 1..MAX_TIMEOUT_MS) { "timeoutMs must be in 1..$MAX_TIMEOUT_MS" }
    }

    /** 端点模板是否为 HTTPS 且包含 `{word}` 占位符（且不带用户信息）。 */
    fun isValidEndpoint(): Boolean = isValidHttpsTemplate(endpointTemplate)

    /**
     * 把单词文本填入端点模板并做路径段 URL 编码（只发送被查单词文本，不带任何其它参数）。
     * 端点非法时抛 IllegalArgumentException（上层数据源会转为 UNAVAILABLE 失败）。
     */
    fun buildUrl(word: String): String {
        require(isValidEndpoint()) { "在线查词接口必须是 HTTPS 地址且包含 $WORD_PLACEHOLDER 占位符" }
        return endpointTemplate.trim().replace(WORD_PLACEHOLDER, encodePathSegment(word.trim()))
    }

    companion object {
        /** 单次请求整体超时（毫秒）。 */
        const val DEFAULT_TIMEOUT_MS: Int = 3_000

        /** 允许配置的超时上限（毫秒）：不可超过 3 秒。 */
        const val MAX_TIMEOUT_MS: Int = 3_000

        /** 端点模板中的单词占位符。 */
        const val WORD_PLACEHOLDER: String = "{word}"

        /** Free Dictionary API 的默认来源名（响应数据来源为 Wiktionary，CC BY-SA 3.0）。 */
        const val DEFAULT_SOURCE_NAME: String = "Free Dictionary API"

        /** 已探测的公开接口地址模板（仅作为可替换的配置项，不是业务硬编码）。 */
        const val FREE_DICTIONARY_API_TEMPLATE: String =
            "https://api.dictionaryapi.dev/api/v2/entries/en/{word}"

        /**
         * 默认配置：指向已探测的 Free Dictionary API 地址，但 **默认禁用**（enabled = false）。
         * 见 A12 报告：接口可用性与国内电脑直连已实测，服务条款未正式核实，保持默认禁用。
         */
        fun freeDictionaryApiDefault(): OnlineLookupConfig = OnlineLookupConfig(
            endpointTemplate = FREE_DICTIONARY_API_TEMPLATE,
            sourceName = DEFAULT_SOURCE_NAME,
            enabled = false,
            timeoutMs = DEFAULT_TIMEOUT_MS,
        )

        /** 显式构造 Free Dictionary API 配置（enabled 由调用方在确认条款/署名后决定）。 */
        fun freeDictionaryApi(
            enabled: Boolean,
            timeoutMs: Int = DEFAULT_TIMEOUT_MS,
        ): OnlineLookupConfig = OnlineLookupConfig(
            endpointTemplate = FREE_DICTIONARY_API_TEMPLATE,
            sourceName = DEFAULT_SOURCE_NAME,
            enabled = enabled,
            timeoutMs = timeoutMs,
        )

        /** 校验 HTTPS 模板：scheme=https、host 非空、不带 userInfo、包含 `{word}` 占位符。 */
        fun isValidHttpsTemplate(template: String): Boolean {
            val trimmed = template.trim()
            if (trimmed.isEmpty() || !trimmed.contains(WORD_PLACEHOLDER)) return false
            return try {
                val probe = trimmed.replace(WORD_PLACEHOLDER, "word")
                val uri = URI(probe)
                uri.scheme.equals("https", ignoreCase = true) &&
                    !uri.host.isNullOrBlank() &&
                    uri.userInfo == null
            } catch (e: Exception) {
                false
            }
        }

        /** 路径段编码：空格编码为 %20（而非 +），其它保留字符按 UTF-8 百分号编码。 */
        fun encodePathSegment(word: String): String =
            URLEncoder.encode(word, Charsets.UTF_8.name()).replace("+", "%20")
    }
}
