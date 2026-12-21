package com.personal.offlinevocab.feature.lookup.data

import com.personal.offlinevocab.core.model.DictEntryDraft
import com.personal.offlinevocab.core.model.DictSourceKind
import com.personal.offlinevocab.core.model.DictSourceMeta
import java.util.Locale

/** 失败行（词条）原因码。 */
enum class LingoesFailureCode(val label: String) {
    /** 词头行 `主词|候选...` 中 `|` 之前的主词为空。 */
    EMPTY_HEADWORD("空词头"),

    /** 词头行之后没有非空解释行（下一行为空、仅空白或文件结束）。 */
    EMPTY_DEFINITION("空解释"),
}

/**
 * 失败行报告（单个坏词条，整库导入不因此中断）。
 * - [lineNumber]：1 起始的物理行号；空词头指向词头行，空解释指向词头行（缺少/空白解释行）；
 * - [linePreview]：出错行折叠空白后的摘要，超过 [LingoesTxtParser.FAILURE_PREVIEW_MAX_CHARS]
 *   字符时截断并追加 `…`（不会把整段巨大正文写入日志）；
 * - [lineLength]：出错行折叠前的原始字符数。
 */
data class LingoesParseFailure(
    val lineNumber: Int,
    val code: LingoesFailureCode,
    val reason: String,
    val linePreview: String,
    val lineLength: Int,
)

/** 解析统计。 */
data class LingoesParseStats(
    /** 解码文本的物理总行数（含文件头行与空行）。 */
    val totalLines: Int = 0,
    /** 文件头区域占用的行数（第一个正文行之前的全部行，含空行）。 */
    val headerLineCount: Int = 0,
    /** 正文行数（= totalLines - headerLineCount）。 */
    val bodyLineCount: Int = 0,
    /** 成功解析的词条数（= entries.size）。 */
    val parsedEntryCount: Int = 0,
    /** 失败词条数（= failures.size）。 */
    val failureCount: Int = 0,
    /** 因失败被跳过且未导入的非空物理行数。 */
    val skippedLineCount: Int = 0,
    /** 全部成功词条的候选词（aliases）总数（去重、去空后）。 */
    val aliasCount: Int = 0,
    /** 含至少一个候选词的词条数。 */
    val entriesWithAliases: Int = 0,
    /** 主词小写后与更早词条重复的词条数（重复词条仍保留，不丢弃）。 */
    val duplicateHeadwordCount: Int = 0,
    /** 解释正文简单标记的扫描统计（只统计，不改写正文）。 */
    val markup: LingoesMarkupSummary = LingoesMarkupSummary.EMPTY,
)

/** 解码信息（从字节解析时存在；从已解码文本解析时为 null）。 */
data class DecodingInfo(
    val encoding: TextEncoding,
    val malformedByteCount: Int,
) {
    val hadBom: Boolean get() = encoding.hasBom
    val hadMalformedBytes: Boolean get() = malformedByteCount > 0
}

/**
 * 灵格斯 TXT 词典解析结果。
 * [entries] 可直接交给 `LookupRepository.importDictSource(meta, entries, policy)`。
 */
data class LingoesParseResult(
    val meta: DictSourceMeta,
    val entries: List<DictEntryDraft>,
    val failures: List<LingoesParseFailure>,
    val stats: LingoesParseStats,
    val decoding: DecodingInfo? = null,
) {
    /** 是否具备导入条件：标题非空且至少有一条有效词条。 */
    val isImportable: Boolean
        get() = meta.title.trim().isNotEmpty() && entries.isNotEmpty()
}

/**
 * 灵格斯（Lingoes）词典「源文件 TXT」格式解析器（纯 Kotlin）。
 *
 * 口径已用真实样本核实（见 `docs/agent-progress/A11a.md` §5 与
 * `app/src/test/resources/feature/lookup/real/README.md`）：
 *
 * 1. 文件头：真实样本统一为行内单行写法 `###Key: value`（冒号分隔，值可为空；
 *    值本身可再含冒号，如 `###Title: Sample: Aryanpour (2021) (en-fa, fa-en)`，只按第一个冒号切分；
 *    值可含 HTML 标记，如 `###Copyright: Licensed under the <a href="...">...</a> license`）。
 *    键不区分大小写：Title / Description / Author / Email / Website / Copyright，映射到
 *    [DictSourceMeta]（去首尾空白；重复键后者覆盖前者）。未知 `###Key` 整行忽略。
 *    兼容容错：`###Key=value`、`###Key：value`、`###Key value`，以及旧的两行式（`###Key` 独占一行、下一行为值）。
 *    行内写法的值为空时（如 `###Copyright: `）**不会**把下一行当作值消费——真实样本中文件头后
 *    可以没有空行、正文首行紧跟在空的 `###Copyright: ` 之后。文件头区域在第一个非空且不以 `###`
 *    开头的行处结束（前导/中间空行跳过）。
 * 2. 词条：正文按「词头行 / 解释行」逐物理行成对解析；空行（含仅空白行）可任意多行作为分隔，
 *    文件头与正文之间不要求有空行（004-bar / 100-en-fa / myaamia 真实样本均无）。
 *    - 词头行：`主词|候选1|候选2`，按未转义的 ASCII `|` 切分，`\|` 解码为字面 `|`、`\\` 解码为字面 `\`
 *      （pyglossary 转义约定，真实样本 `pyglossary-004-bar-escapes.ldf` 核实）；主词、候选词均 trim；
 *      空候选词丢弃，重复候选词按原文去重；主词为空 → 该词条失败（[LingoesFailureCode.EMPTY_HEADWORD]）；
 *    - 解释行：紧随词头行的下一物理行，trim 首尾空白后保留其余原文（含 `<br/>`、`<br>`、`<b>`、`<i>`、
 *      `<u>`、`<sup>`、`<sub>`、`<font>`、`<ref>` 及真实样本中出现的 `<div>`、`<ol>`、`<li>`、`<a>` 等
 *      一切标记与 `|`）；解释行缺失、为空或仅空白 → 该词条失败
 *      （[LingoesFailureCode.EMPTY_DEFINITION]）。官方规范明确「解释内容必须写成一行，不允许物理换行」，
 *      真实样本 0 例多行解释，因此不支持物理多行解释；
 *    - 容错：不要求词条之间必须有空行——期望空行处遇到非空行时，直接作为下一词条词头行；
 *    - 坏词条跳过并计入 [failures]，不中断后续词条解析。
 * 3. 换行：LF / CRLF / CR 混合均可，行号按物理行 1 起始计数（真实样本均为 LF；CRLF/CR 由合成样本验证）。
 */
object LingoesTxtParser {
    /** 失败行预览的最大字符数（超出部分以 `…` 代替）。 */
    const val FAILURE_PREVIEW_MAX_CHARS: Int = 80

    private const val HEADER_PREFIX = "###"
    private const val ALIAS_SEPARATOR = '|'
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val HEADER_LINE_REGEX = Regex("^([A-Za-z]+)(.*)$")

    /** 解析字节数组（先经 [LingoesTxtDecoder] 检测/解码，结果携带解码信息）。 */
    fun parse(bytes: ByteArray, forcedEncoding: TextEncoding? = null): LingoesParseResult {
        val decoded = LingoesTxtDecoder.decode(bytes, forcedEncoding)
        return parse(decoded)
    }

    /** 解析已解码文本（保留解码判定信息）。 */
    fun parse(decoded: DecodedText): LingoesParseResult =
        parseInternal(decoded.text, DecodingInfo(decoded.encoding, decoded.malformedByteCount))

    /** 解析已解码的纯文本（不携带编码信息，[LingoesParseResult.decoding] 为 null）。 */
    fun parseText(text: String): LingoesParseResult = parseInternal(text, null)

    /**
     * 按 LF / CRLF / CR 切分为物理行。空文本返回空列表；结尾换行不产生额外空行；
     * 中间空行保留为空字符串。
     */
    internal fun splitPhysicalLines(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val lines = ArrayList<String>()
        val sb = StringBuilder()
        var i = 0
        while (i < text.length) {
            when (val c = text[i]) {
                '\r' -> {
                    lines.add(sb.toString())
                    sb.setLength(0)
                    if (i + 1 < text.length && text[i + 1] == '\n') i++
                }
                '\n' -> {
                    lines.add(sb.toString())
                    sb.setLength(0)
                }
                else -> sb.append(c)
            }
            i++
        }
        if (sb.isNotEmpty()) lines.add(sb.toString())
        return lines
    }

    private fun parseInternal(text: String, decoding: DecodingInfo?): LingoesParseResult {
        val lines = splitPhysicalLines(text)
        val header = parseHeader(lines)
        val body = parseBody(lines, header.bodyStartIndex)
        val stats = LingoesParseStats(
            totalLines = lines.size,
            headerLineCount = header.bodyStartIndex,
            bodyLineCount = lines.size - header.bodyStartIndex,
            parsedEntryCount = body.entries.size,
            failureCount = body.failures.size,
            skippedLineCount = body.skippedLineCount,
            aliasCount = body.aliasCount,
            entriesWithAliases = body.entriesWithAliases,
            duplicateHeadwordCount = body.duplicateHeadwordCount,
            markup = body.markup,
        )
        val headerValues = header.values
        val meta = DictSourceMeta(
            title = headerValues.title,
            description = headerValues.description,
            author = headerValues.author,
            email = headerValues.email,
            website = headerValues.website,
            copyright = headerValues.copyright,
            kind = DictSourceKind.LINGOES_TXT,
        )
        return LingoesParseResult(
            meta = meta,
            entries = body.entries,
            failures = body.failures,
            stats = stats,
            decoding = decoding,
        )
    }

    // ---- 文件头 ----

    private class HeaderValues {
        var title = ""
        var description = ""
        var author = ""
        var email = ""
        var website = ""
        var copyright = ""

        fun set(key: String, value: String) {
            when (key.lowercase(Locale.ROOT)) {
                "title" -> title = value
                "description" -> description = value
                "author" -> author = value
                "email" -> email = value
                "website" -> website = value
                "copyright" -> copyright = value
            }
        }
    }

    private class HeaderResult(val values: HeaderValues, val bodyStartIndex: Int)

    private fun parseHeader(lines: List<String>): HeaderResult {
        val values = HeaderValues()
        var i = 0
        while (i < lines.size) {
            val trimmed = lines[i].trim()
            if (trimmed.isEmpty()) {
                i++
                continue
            }
            if (!trimmed.startsWith(HEADER_PREFIX)) break
            val afterHashes = trimmed.substring(HEADER_PREFIX.length).trimStart()
            val match = if (afterHashes.isEmpty()) null else HEADER_LINE_REGEX.matchEntire(afterHashes)
            val key = match?.groupValues?.get(1)
            val remainder = match?.groupValues?.get(2)?.trim() ?: ""
            val value: String
            i++
            if (remainder.isNotEmpty()) {
                // 行内写法（真实样本统一形态）：键后同行还有内容，即使值为空（如 "###Copyright:"）
                // 也按行内空值处理，绝不把下一行（可能是正文首行）误当成值消费。
                value = extractInlineValue(remainder)
            } else {
                // 兼容两行式：`###Key` 独占一行、下一行是值；下一行是另一个 ### 键或文件结束 → 空值。
                value = if (i < lines.size && !lines[i].trim().startsWith(HEADER_PREFIX)) {
                    lines[i].trim().also { i++ }
                } else {
                    ""
                }
            }
            if (key != null) values.set(key, value)
            // 未知键（或仅 "###" 行）忽略，不会泄漏进正文。
        }
        return HeaderResult(values, i)
    }

    private fun extractInlineValue(remainder: String): String {
        var r = remainder.trim()
        if (r.isNotEmpty() && (r[0] == ':' || r[0] == '：' || r[0] == '=' || r[0] == '＝')) {
            r = r.substring(1).trim()
        }
        return r
    }

    // ---- 正文 ----

    private class BodyResult(
        val entries: List<DictEntryDraft>,
        val failures: List<LingoesParseFailure>,
        val skippedLineCount: Int,
        val aliasCount: Int,
        val entriesWithAliases: Int,
        val duplicateHeadwordCount: Int,
        val markup: LingoesMarkupSummary,
    )

    private class ParsedHeadwordLine(val headword: String, val aliases: List<String>)

    private fun parseBody(lines: List<String>, startIndex: Int): BodyResult {
        val entries = ArrayList<DictEntryDraft>()
        val failures = ArrayList<LingoesParseFailure>()
        val seenHeadwords = HashSet<String>()
        var skippedLineCount = 0
        var aliasCount = 0
        var entriesWithAliases = 0
        var duplicateHeadwordCount = 0
        var markup = LingoesMarkupSummary.EMPTY
        var i = startIndex
        while (i < lines.size) {
            val rawHeadLine = lines[i]
            if (rawHeadLine.isBlank()) {
                i++
                continue
            }
            val headLineNumber = i + 1
            val hasNext = i + 1 < lines.size
            val rawDefLine = if (hasNext) lines[i + 1] else null
            val hasNonBlankDef = rawDefLine != null && rawDefLine.isNotBlank()

            val parsedHead = parseHeadwordLine(rawHeadLine)
            if (parsedHead.headword.isEmpty()) {
                failures.add(
                    makeFailure(
                        lineNumber = headLineNumber,
                        code = LingoesFailureCode.EMPTY_HEADWORD,
                        reason = "词头行缺少主词（'|' 前为空）",
                        rawLine = rawHeadLine,
                    )
                )
                skippedLineCount += 1
                if (hasNonBlankDef) skippedLineCount += 1
                i += if (hasNext) 2 else 1
                continue
            }
            if (!hasNonBlankDef) {
                failures.add(
                    makeFailure(
                        lineNumber = headLineNumber,
                        code = LingoesFailureCode.EMPTY_DEFINITION,
                        reason = "词条缺少解释行（下一行为空或文件结束）",
                        rawLine = rawHeadLine,
                    )
                )
                skippedLineCount += 1
                i += if (hasNext) 2 else 1
                continue
            }
            val definition = rawDefLine.trim()
            val aliases = parsedHead.aliases
            entries.add(
                DictEntryDraft(
                    headword = parsedHead.headword,
                    aliases = aliases,
                    definition = definition,
                )
            )
            if (aliases.isNotEmpty()) {
                entriesWithAliases++
                aliasCount += aliases.size
            }
            if (!seenHeadwords.add(parsedHead.headword.lowercase(Locale.ROOT))) {
                duplicateHeadwordCount++
            }
            markup = markup.merge(LingoesMarkupAnalyzer.analyze(definition))
            i += 2
        }
        return BodyResult(
            entries = entries,
            failures = failures,
            skippedLineCount = skippedLineCount,
            aliasCount = aliasCount,
            entriesWithAliases = entriesWithAliases,
            duplicateHeadwordCount = duplicateHeadwordCount,
            markup = markup,
        )
    }

    private fun parseHeadwordLine(raw: String): ParsedHeadwordLine {
        val parts = splitHeadwordLine(raw)
        val headword = parts[0].trim()
        if (parts.size == 1) return ParsedHeadwordLine(headword, emptyList())
        val aliases = ArrayList<String>(parts.size - 1)
        val seen = HashSet<String>()
        for (k in 1 until parts.size) {
            val alias = parts[k].trim()
            if (alias.isNotEmpty() && seen.add(alias)) aliases.add(alias)
        }
        return ParsedHeadwordLine(headword, aliases)
    }

    /**
     * 按未转义的 ASCII `|` 切分词头行，同时解码 `\|` → `|`、`\\` → `\`
     * （pyglossary 的转义约定，真实样本 004-bar 核实）。其它反斜杠组合与末尾孤立 `\` 原样保留。
     */
    private fun splitHeadwordLine(raw: String): List<String> {
        val parts = ArrayList<String>()
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && i + 1 < raw.length) {
                val next = raw[i + 1]
                if (next == '\\' || next == ALIAS_SEPARATOR) {
                    sb.append(next)
                    i += 2
                    continue
                }
            }
            if (c == ALIAS_SEPARATOR) {
                parts.add(sb.toString())
                sb.setLength(0)
            } else {
                sb.append(c)
            }
            i++
        }
        parts.add(sb.toString())
        return parts
    }

    private fun makeFailure(
        lineNumber: Int,
        code: LingoesFailureCode,
        reason: String,
        rawLine: String,
    ): LingoesParseFailure {
        val collapsed = rawLine.replace(WHITESPACE_REGEX, " ").trim()
        val preview = if (collapsed.length <= FAILURE_PREVIEW_MAX_CHARS) {
            collapsed
        } else {
            collapsed.substring(0, FAILURE_PREVIEW_MAX_CHARS) + "…"
        }
        return LingoesParseFailure(
            lineNumber = lineNumber,
            code = code,
            reason = reason,
            linePreview = preview,
            lineLength = rawLine.length,
        )
    }
}
