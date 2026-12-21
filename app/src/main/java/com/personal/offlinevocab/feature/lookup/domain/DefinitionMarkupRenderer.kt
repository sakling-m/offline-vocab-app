package com.personal.offlinevocab.feature.lookup.domain

import java.util.Locale

/**
 * 释义中一段同样式文本（纯数据，颜色为 0xAARRGGBB；null 表示使用主题默认文字色）。
 * [reference] 表示来自灵格斯 `<ref>` 或 Babylon `<a href="bword://…">` 交叉引用。
 */
data class DefinitionSpan(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val superscript: Boolean = false,
    val subscript: Boolean = false,
    val colorArgb: Long? = null,
    val reference: Boolean = false,
)

/** 释义中的一行（由 `<br>` 与块级标记切分）。 */
data class DefinitionLine(val spans: List<DefinitionSpan>) {
    val text: String get() = spans.joinToString("") { it.text }
}

/** 渲染后的释义（只含纯数据与样式标记，UI 用 Compose Text/AnnotatedString 绘制，不执行任意 HTML）。 */
data class RenderedDefinition(val lines: List<DefinitionLine>) {
    val isEmpty: Boolean get() = lines.isEmpty()

    /** 降级纯文本：各行以 `\n` 连接。 */
    fun plainText(): String = lines.joinToString("\n") { it.text }
}

/**
 * 灵格斯释义简单标记渲染/降级器（纯 Kotlin，无 Android 依赖，可纯 JVM 单测）。
 *
 * 只读取并解释标记，不修改存储原文；输出结构化 [RenderedDefinition] 供 Compose 用 AnnotatedString 绘制，
 * 不使用 WebView / Html.fromHtml，不执行任何脚本或外部资源（避免在 UI 中执行任意 HTML）。
 *
 * 支持：
 * - 换行：`<br>` / `<br/>` / `<br />`（大小写不敏感）；
 * - 行内样式：`<b>` `<i>` `<u>` `<sup>` `<sub>` `<ref>`；`<font color="…">`（支持 `#RRGGBB`、`#RGB`、
 *   `#AARRGGBB` 与常见 CSS 颜色名，忽略其它属性；非法颜色忽略不报错）；
 * - 实体反转义（展示时单遍处理，不递归）：`&lt;` `&gt;` `&amp;` `&quot;` `&apos;` `&nbsp;` 与数字实体；
 *   未知实体原样保留；`&amp;lt;` → 文本 `&lt;`；
 * - 非官方/未知标记降级为可读文本（不丢失内文）：
 *   - `<div>` / `<p>` 作为块边界（有内容时换行）；
 *   - `<ol>` 内 `<li>` 生成 `1. `、`2. ` 编号行，其它 `<li>` 生成 `• ` 项目行；
 *   - `<a href="bword://…">` 内文保留并标记为 [DefinitionSpan.reference]（其它链接仅保留内文）；
 *   - 其它未知标记（`span`、`k` 等）丢弃标签、保留内文；
 * - 容错：缺少 `>` 或下一个 `<` 之前未闭合的畸形片段按字面文本输出；未闭合的样式标记延续到结尾；
 *   不匹配的闭合标记忽略；非标签 `<`（`a < b`、`<3`、末尾 `<`）按普通文本输出。
 */
object DefinitionMarkupRenderer {
    private const val BWORD_SCHEME = "bword://"

    private val COLOR_ATTR = Regex(
        "(?i)(?:^|\\s)color\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'<>/]+))",
    )
    private val HREF_ATTR = Regex(
        "(?i)(?:^|\\s)href\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'<>]+))",
    )

    private val NAMED_COLORS: Map<String, Long> = mapOf(
        "black" to 0xFF000000L,
        "white" to 0xFFFFFFFFL,
        "red" to 0xFFFF0000L,
        "green" to 0xFF008000L,
        "blue" to 0xFF0000FFL,
        "yellow" to 0xFFFFFF00L,
        "gray" to 0xFF808080L,
        "grey" to 0xFF808080L,
        "orange" to 0xFFFFA500L,
        "purple" to 0xFF800080L,
        "pink" to 0xFFFFC0CBL,
        "brown" to 0xFFA52A2AL,
        "cyan" to 0xFF00FFFFL,
        "aqua" to 0xFF00FFFFL,
        "magenta" to 0xFFFF00FFL,
        "fuchsia" to 0xFFFF00FFL,
        "navy" to 0xFF000080L,
        "teal" to 0xFF008080L,
        "olive" to 0xFF808000L,
        "maroon" to 0xFF800000L,
        "lime" to 0xFF00FF00L,
        "silver" to 0xFFC0C0C0L,
    )

    private class StyleFrame(
        val name: String,
        val colorArgb: Long? = null,
        val reference: Boolean = false,
    )

    fun render(definition: String): RenderedDefinition {
        if (definition.isEmpty()) return RenderedDefinition(emptyList())
        val lines = mutableListOf<DefinitionLine>()
        var current = mutableListOf<DefinitionSpan>()
        val stack = ArrayList<StyleFrame>()
        val listCounters = ArrayList<Int>() // 每层 <ol> 的当前项计数

        fun currentStyle(): DefinitionSpan {
            var bold = false
            var italic = false
            var underline = false
            var superscript = false
            var subscript = false
            var color: Long? = null
            var reference = false
            for (frame in stack) {
                when (frame.name) {
                    "b" -> bold = true
                    "i" -> italic = true
                    "u" -> underline = true
                    "sup" -> {
                        superscript = true
                        subscript = false
                    }
                    "sub" -> {
                        subscript = true
                        superscript = false
                    }
                    "font" -> if (frame.colorArgb != null) color = frame.colorArgb
                    "ref" -> reference = true
                    "a" -> if (frame.reference) reference = true
                }
            }
            return DefinitionSpan(
                text = "",
                bold = bold,
                italic = italic,
                underline = underline,
                superscript = superscript,
                subscript = subscript,
                colorArgb = color,
                reference = reference,
            )
        }

        fun appendSpan(text: String, style: DefinitionSpan) {
            if (text.isEmpty()) return
            val last = current.lastOrNull()
            if (last != null && last.copy(text = "") == style) {
                current[current.lastIndex] = last.copy(text = last.text + text)
            } else {
                current.add(style.copy(text = text))
            }
        }

        fun appendText(text: String) {
            if (text.isEmpty()) return
            val unescaped = unescapeEntities(text)
            appendSpan(unescaped, currentStyle())
        }

        fun flushLine() {
            if (current.isNotEmpty()) {
                lines.add(DefinitionLine(current.toList()))
                current = mutableListOf()
            }
        }

        fun breakLine() {
            lines.add(DefinitionLine(current.toList()))
            current = mutableListOf()
        }

        val n = definition.length
        var i = 0
        while (i < n) {
            val ch = definition[i]
            if (ch != '<') {
                val next = definition.indexOf('<', i).let { if (it < 0) n else it }
                appendText(definition.substring(i, next))
                i = next
                continue
            }
            // 尝试解析标签：<name ...> 或 </name>；<name 必须以 ASCII 字母开头才视为标签。
            var j = i + 1
            var closing = false
            if (j < n && definition[j] == '/') {
                closing = true
                j++
            }
            if (j >= n || !definition[j].isAsciiLetter()) {
                appendText("<")
                i++
                continue
            }
            val nameStart = j
            while (j < n && (definition[j].isAsciiLetterOrDigit() || definition[j] == '-' || definition[j] == '_')) j++
            val name = definition.substring(nameStart, j).lowercase(Locale.ROOT)
            var k = j
            while (k < n && definition[k] != '>' && definition[k] != '<') k++
            if (k >= n || definition[k] != '>') {
                // 畸形片段（缺少 '>'）：'<' 按字面文本输出，其余内容继续按普通文本解析。
                appendText("<")
                i++
                continue
            }
            val rawAttrs = definition.substring(j, k)
            val selfClosing = !closing && rawAttrs.trimEnd().endsWith("/")
            val attrs = if (selfClosing) rawAttrs.trimEnd().dropLast(1) else rawAttrs
            i = k + 1

            if (closing) {
                handleClosingTag(name, stack, listCounters, ::flushLine)
                continue
            }
            when (name) {
                "br" -> breakLine()
                "b", "i", "u", "sup", "sub", "ref" -> {
                    if (!selfClosing) stack.add(StyleFrame(name))
                }
                "font" -> {
                    if (!selfClosing) {
                        val color = parseColor(extractAttribute(COLOR_ATTR, attrs))
                        stack.add(StyleFrame(name, colorArgb = color))
                    }
                }
                "a" -> {
                    if (!selfClosing) {
                        val href = extractAttribute(HREF_ATTR, attrs)?.trim().orEmpty()
                        val isBword = href.startsWith(BWORD_SCHEME, ignoreCase = true)
                        stack.add(StyleFrame(name, reference = isBword))
                    }
                }
                "div", "p" -> flushLine()
                "ol" -> {
                    flushLine()
                    if (!selfClosing) listCounters.add(0)
                }
                "ul" -> {
                    flushLine()
                    if (!selfClosing) listCounters.add(-1) // -1 表示无序列表
                }
                "li" -> {
                    flushLine()
                    val prefix = if (listCounters.isNotEmpty() && listCounters.last() >= 0) {
                        val next = listCounters[listCounters.lastIndex] + 1
                        listCounters[listCounters.lastIndex] = next
                        "$next. "
                    } else {
                        "• "
                    }
                    appendText(prefix)
                }
                else -> Unit // 未知标记：丢弃标签、保留内文
            }
        }

        flushLine()
        // 去掉首尾空行（如开头/结尾多余的 <br>），保留中间的空白行（<br><br/>）。
        var start = 0
        var end = lines.size
        while (start < end && lines[start].text.isBlank()) start++
        while (end > start && lines[end - 1].text.isBlank()) end--
        return RenderedDefinition(if (start == 0 && end == lines.size) lines.toList() else lines.subList(start, end).toList())
    }

    /** 渲染为降级纯文本（行以 `\n` 连接）。 */
    fun toPlainText(definition: String): String = render(definition).plainText()

    private fun handleClosingTag(
        name: String,
        stack: ArrayList<StyleFrame>,
        listCounters: ArrayList<Int>,
        flushLine: () -> Unit,
    ) {
        when (name) {
            "br" -> Unit // 孤立 </br> 忽略
            "div", "p", "li" -> flushLine()
            "ol", "ul" -> {
                flushLine()
                if (listCounters.isNotEmpty()) listCounters.removeAt(listCounters.lastIndex)
            }
            else -> {
                val idx = stack.indexOfLast { it.name == name }
                if (idx >= 0) {
                    while (stack.size > idx) stack.removeAt(stack.size - 1)
                }
            }
        }
    }

    /** 解析 `<font color>` 值：`#RRGGBB`、`#RGB`、`#AARRGGBB` 或命名颜色；无效返回 null。 */
    fun parseColor(raw: String?): Long? {
        val text = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (text.isEmpty()) return null
        if (text.startsWith("#")) {
            val hex = text.substring(1)
            return when (hex.length) {
                3 -> {
                    if (!hex.all { it in "0123456789abcdef" }) return null
                    val expanded = buildString {
                        for (c in hex) {
                            append(c)
                            append(c)
                        }
                    }
                    hexToArgb(expanded)
                }
                6 -> hexToArgb(hex)
                8 -> hexToArgb(hex)
                else -> null
            }
        }
        return NAMED_COLORS[text]
    }

    private fun hexToArgb(hex: String): Long? {
        if (hex.length != 6 && hex.length != 8) return null
        val value = hex.toLongOrNull(16) ?: return null
        return if (hex.length == 6) 0xFF000000L or value else value
    }

    private fun extractAttribute(regex: Regex, attrs: String): String? {
        val match = regex.find(attrs) ?: return null
        val g1 = match.groups[1]?.value
        val g2 = match.groups[2]?.value
        val g3 = match.groups[3]?.value
        return g1 ?: g2 ?: g3
    }

    /**
     * 单遍反转义 HTML 实体（不递归）：`&lt; &gt; &amp; &quot; &apos; &nbsp;` 与十进制/十六进制数字实体；
     * 未知实体原样保留。
     */
    fun unescapeEntities(text: String): String {
        if ('&' !in text) return text
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (ch != '&') {
                sb.append(ch)
                i++
                continue
            }
            val semi = text.indexOf(';', i + 1)
            if (semi < 0 || semi - i > 12) {
                sb.append(ch)
                i++
                continue
            }
            val entity = text.substring(i + 1, semi)
            val replacement: String? = when (entity.lowercase(Locale.ROOT)) {
                "lt" -> "<"
                "gt" -> ">"
                "amp" -> "&"
                "quot" -> "\""
                "apos" -> "'"
                "nbsp" -> " "
                else -> when {
                    entity.startsWith("#x") || entity.startsWith("#X") ->
                        entity.substring(2).toIntOrNull(16)?.let(::codePointText)
                    entity.startsWith("#") ->
                        entity.substring(1).toIntOrNull()?.let(::codePointText)
                    else -> null
                }
            }
            if (replacement != null) {
                sb.append(replacement)
                i = semi + 1
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }

    private fun codePointText(codePoint: Int): String? {
        if (codePoint <= 0 || !Character.isValidCodePoint(codePoint)) return null
        if (codePoint in 0xD800..0xDFFF) return null
        return String(Character.toChars(codePoint))
    }

    private fun Char.isAsciiLetter(): Boolean = this in 'a'..'z' || this in 'A'..'Z'

    private fun Char.isAsciiLetterOrDigit(): Boolean = isAsciiLetter() || this in '0'..'9'
}
