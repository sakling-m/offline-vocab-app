package com.personal.offlinevocab.feature.lookup.data

/**
 * 解释正文中简单标记的扫描统计（只统计，不改写正文）。
 *
 * 口径（A11a，已对照灵格斯官方格式说明与真实样本校准）：
 * - 受支持标记集合 [LingoesMarkupAnalyzer.SUPPORTED_TAGS] = br / b / i / u / sup / sub / font / ref，
 *   即灵格斯官方 `dict_format` 文档列出的全部格式化标记；这些标记连同属性（如 `color="#c00"`）
 *   与自闭合写法（`<br />`、`<br/>`、`<br>`）一律原样保留在 definition 中；
 * - 未知标记（如 `<span>`，以及真实样本中来自 Babylon 转换的 `<div>`、`<ol>`、`<li>`、`<a>`）
 *   同样原样保留，不删除、不改写，只计入 [unsupportedTagCount] / [unsupportedTags]；
 * - 形如 `<name` 但在下一个 `<` 或文本结尾前没有 `>` 的片段计为畸形标记
 *   （[malformedTagCount]，最多保留 [MAX_MALFORMED_SAMPLES] 条样例）；
 * - 非标签的 `<`（如 `a < b`、`<3`）按普通文本处理，不计数；
 * - 受支持的非空标记（除 br 外）开闭不匹配计为 [unbalancedTagCount]；
 *   br 为换行空标记，不参与配对（孤立的 `</br>` 计为不匹配）。
 */
data class LingoesMarkupSummary(
    val supportedTagCount: Int = 0,
    val unsupportedTagCount: Int = 0,
    val unsupportedTags: Map<String, Int> = emptyMap(),
    val malformedTagCount: Int = 0,
    val unbalancedTagCount: Int = 0,
    val malformedSamples: List<String> = emptyList(),
) {
    /** 合并两条统计（用于汇总整部词典）。 */
    fun merge(other: LingoesMarkupSummary): LingoesMarkupSummary {
        if (other == EMPTY) return this
        if (this == EMPTY) return other
        val mergedTags = LinkedHashMap<String, Int>(unsupportedTags.size + other.unsupportedTags.size)
        mergedTags.putAll(unsupportedTags)
        for ((tag, count) in other.unsupportedTags) {
            mergedTags[tag] = (mergedTags[tag] ?: 0) + count
        }
        val mergedSamples = ArrayList<String>(MAX_MALFORMED_SAMPLES)
        for (s in malformedSamples + other.malformedSamples) {
            if (mergedSamples.size >= MAX_MALFORMED_SAMPLES) break
            mergedSamples.add(s)
        }
        return LingoesMarkupSummary(
            supportedTagCount = supportedTagCount + other.supportedTagCount,
            unsupportedTagCount = unsupportedTagCount + other.unsupportedTagCount,
            unsupportedTags = mergedTags,
            malformedTagCount = malformedTagCount + other.malformedTagCount,
            unbalancedTagCount = unbalancedTagCount + other.unbalancedTagCount,
            malformedSamples = mergedSamples,
        )
    }

    companion object {
        const val MAX_MALFORMED_SAMPLES: Int = 5
        val EMPTY: LingoesMarkupSummary = LingoesMarkupSummary()
    }
}

/** 解释正文简单标记的纯 Kotlin 扫描器（只读分析，不改写原文）。 */
object LingoesMarkupAnalyzer {
    /** 受支持的简单标记（小写）；与灵格斯官方 dict_format 文档列出的格式化标记一致。 */
    val SUPPORTED_TAGS: Set<String> = setOf("br", "b", "i", "u", "sup", "sub", "font", "ref")

    private const val SAMPLE_MAX_CHARS = 32

    fun analyze(definition: String): LingoesMarkupSummary {
        var supported = 0
        var unsupported = 0
        var malformed = 0
        var unbalanced = 0
        val unsupportedTags = LinkedHashMap<String, Int>()
        val malformedSamples = ArrayList<String>(LingoesMarkupSummary.MAX_MALFORMED_SAMPLES)
        val openStack = ArrayDeque<String>()
        val n = definition.length
        var i = 0
        while (i < n) {
            if (definition[i] != '<') {
                i++
                continue
            }
            var j = i + 1
            var closing = false
            if (j < n && definition[j] == '/') {
                closing = true
                j++
            }
            if (j >= n || !definition[j].isAsciiLetter()) {
                // 不是标签起始（如 "a < b"、"<3"、末尾的 "<"），按普通文本处理。
                i++
                continue
            }
            val nameStart = j
            while (j < n && (definition[j].isAsciiLetterOrDigit() || definition[j] == '-' || definition[j] == '_')) {
                j++
            }
            val name = definition.substring(nameStart, j).lowercase()
            var k = j
            while (k < n && definition[k] != '>' && definition[k] != '<') k++
            if (k >= n || definition[k] != '>') {
                // 形如 "<b ..." 且缺少 '>' 的畸形标记片段。
                malformed++
                if (malformedSamples.size < LingoesMarkupSummary.MAX_MALFORMED_SAMPLES) {
                    val end = minOf(n, i + SAMPLE_MAX_CHARS)
                    malformedSamples.add(definition.substring(i, end))
                }
                i++
                continue
            }
            val selfClosing = definition.substring(j, k).trimEnd().endsWith("/")
            if (name in SUPPORTED_TAGS) {
                supported++
                when {
                    name == "br" -> if (closing) unbalanced++
                    closing -> {
                        if (openStack.isNotEmpty() && openStack.last() == name) {
                            openStack.removeLast()
                        } else {
                            unbalanced++
                        }
                    }
                    selfClosing -> Unit
                    else -> openStack.addLast(name)
                }
            } else {
                unsupported++
                unsupportedTags[name] = (unsupportedTags[name] ?: 0) + 1
            }
            i = k + 1
        }
        unbalanced += openStack.size
        return LingoesMarkupSummary(
            supportedTagCount = supported,
            unsupportedTagCount = unsupported,
            unsupportedTags = unsupportedTags,
            malformedTagCount = malformed,
            unbalancedTagCount = unbalanced,
            malformedSamples = malformedSamples,
        )
    }

    private fun Char.isAsciiLetter(): Boolean = this in 'a'..'z' || this in 'A'..'Z'

    private fun Char.isAsciiLetterOrDigit(): Boolean = isAsciiLetter() || this in '0'..'9'
}
