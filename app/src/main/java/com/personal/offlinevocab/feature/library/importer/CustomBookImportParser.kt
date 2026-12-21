package com.personal.offlinevocab.feature.library.importer

import com.personal.offlinevocab.core.model.CustomBookEntry

/**
 * 解析结果：entries 保持输入顺序（包括重复行与无效行），交给
 * `BookRepository.previewCustomBook` 统一计算去重/无效/识别率，避免两处口径不一致。
 *
 * skippedLines：被忽略的非数据行（空行、`#` 注释行、表头行）。
 */
data class ParsedImport(
    val source: ImportSource,
    val entries: List<CustomBookEntry>,
    val skippedLines: Int,
) {
    val recordCount: Int get() = entries.size
}

/**
 * 自定义词书文本解析器（纯 Kotlin/JVM，无 Android 依赖）。
 *
 * 支持 6 种行格式（按优先级识别）：
 * 1. `单词<Tab>释义`（TSV；第 3 列及以后忽略，与 CSV 首列序号兼容：`序号<Tab>单词<Tab>释义`）
 * 2. `单词|释义[|例句]`（`|` 分隔；第三列英文例句忽略）
 * 3. `单词,释义`（CSV，支持 RFC 4180 引号/引号内换行/转义 `""`；不背单词 takeout 的
 *    `序号,单词,释义` 三列格式自动识别首列序号）
 * 4. `单词=释义`
 * 5. `单词:释义` / `单词：释义`
 * 6. `单词    释义`（两个及以上空格）
 * 另外兼容 `单词 释义`（单个空格，且首个词为纯英文单词/短语）与仅含单词的行
 * （后者释义为空，会计入 preview 的 invalidCount）。
 *
 * 约定：以 `#` 开头的行与空行忽略；首个非忽略行若为表头（如 `word,meaning`、`index,word,interpret`
 * 或 `单词<Tab>释义`）则跳过；自动去首尾空白与成对引号；不在此处去重（由仓库统一按大小写不敏感去重）。
 */
object CustomBookImportParser {

    private val TWO_SPACES = Regex(" {2,}")
    private val INDEX_COLUMN = Regex("^\\d+$")
    private val ID_COMMA_LINE = Regex("^\\s*\\d+\\s*,")
    private val ID_CN_COMMA_LINE = Regex("^\\s*\\d+\\s*，")
    private val SPELLING_CHARS = Regex("^[A-Za-z][A-Za-z'’\\-.]*(?: [A-Za-z][A-Za-z'’\\-.]*)*$")
    private val SINGLE_TOKEN = Regex("^[A-Za-z][A-Za-z'’\\-.]*$")

    private val HEADER_WORDS = setOf("word", "word.", "spelling", "english", "单词", "英文", "词汇")
    private val HEADER_MEANINGS = setOf("meaning", "translation", "interpret", "definition", "释义", "中文", "中文释义", "词义", "解释")
    private val HEADER_INDEXES = setOf("index", "no", "no.", "id", "序号", "#")

    fun parse(text: String, source: ImportSource): ParsedImport = when (source) {
        ImportSource.CSV -> parseDelimited(text, ',', source)
        ImportSource.TSV -> parseDelimited(text, '\t', source)
        ImportSource.TXT, ImportSource.PASTE -> parseAuto(text, source)
    }

    private fun stripBom(text: String): String = text.removePrefix("\uFEFF")

    // ---------------------------------------------------------------- 分隔符文件（CSV / TSV）

    private fun parseDelimited(text: String, delimiter: Char, source: ImportSource): ParsedImport {
        val records = readRecords(stripBom(text), delimiter)
        val entries = ArrayList<CustomBookEntry>(records.size)
        var skipped = 0
        var firstDataSeen = false
        for (record in records) {
            val trimmedCells = record.map { it.trim() }
            if (trimmedCells.all { it.isEmpty() }) {
                skipped++
                continue
            }
            if (trimmedCells.first().startsWith("#")) {
                skipped++
                continue
            }
            if (!firstDataSeen) {
                firstDataSeen = true
                if (isHeaderFields(record)) {
                    skipped++
                    continue
                }
            }
            entries.add(entryFromFields(record))
        }
        return ParsedImport(source, entries, skipped)
    }

    /** RFC 4180 风格记录读取：引号字段可包含分隔符、换行与 `""` 转义。 */
    private fun readRecords(text: String, delimiter: Char): List<List<String>> {
        val records = ArrayList<List<String>>()
        var fields = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var fieldQuoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        field.append('"')
                        i += 2
                        continue
                    }
                    inQuotes = false
                    i++
                    continue
                }
                field.append(c)
                i++
                continue
            }
            when {
                c == '"' && field.isEmpty() && !fieldQuoted -> {
                    inQuotes = true
                    fieldQuoted = true
                    i++
                }
                c == delimiter -> {
                    fields.add(field.toString())
                    field.setLength(0)
                    fieldQuoted = false
                    i++
                }
                c == '\r' || c == '\n' -> {
                    fields.add(field.toString())
                    field.setLength(0)
                    fieldQuoted = false
                    records.add(fields)
                    fields = ArrayList()
                    if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i += 2 else i++
                }
                else -> {
                    field.append(c)
                    i++
                }
            }
        }
        if (field.isNotEmpty() || fields.isNotEmpty()) {
            fields.add(field.toString())
            records.add(fields)
        }
        return records
    }

    // ---------------------------------------------------------------- TXT / 粘贴（逐行自动识别）

    private fun parseAuto(text: String, source: ImportSource): ParsedImport {
        val normalized = stripBom(text)
        if (normalized.isBlank()) return ParsedImport(source, emptyList(), 0)
        val lines = normalized.trimEnd('\r', '\n').split("\r\n", "\n", "\r")
        val entries = ArrayList<CustomBookEntry>(lines.size)
        var skipped = 0
        var firstDataSeen = false
        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) {
                skipped++
                continue
            }
            val fields = splitAutoLine(line)
            if (!firstDataSeen) {
                firstDataSeen = true
                if (isHeaderFields(fields)) {
                    skipped++
                    continue
                }
            }
            entries.add(entryFromFields(fields))
        }
        return ParsedImport(source, entries, skipped)
    }

    private fun splitAutoLine(line: String): List<String> {
        // 序号前缀的逗号 CSV（如 takeout 粘贴：1,"apple","n. 苹果, 苹果树"）
        if (ID_COMMA_LINE.containsMatchIn(line)) {
            val record = readRecords(line, ',')
            if (record.isNotEmpty()) {
                val cells = record[0].map { it.trim() }
                if (cells.size >= 3 && INDEX_COLUMN.matches(cells[0]) && looksLikeSpelling(stripOuterQuotes(cells[1]))) {
                    return record[0]
                }
            }
        }
        if (ID_CN_COMMA_LINE.containsMatchIn(line)) {
            val parts = line.split('，', limit = 3)
            if (parts.size == 3 && INDEX_COLUMN.matches(parts[0].trim()) && looksLikeSpelling(stripOuterQuotes(parts[1].trim()))) {
                return parts
            }
        }
        if (line.startsWith("\"")) {
            val delimiter = if (line.contains('\t')) '\t' else ','
            val record = readRecords(line, delimiter)
            if (record.isNotEmpty() && record[0].size >= 2) return record[0]
        }
        if (line.contains('\t')) return line.split('\t')

        for (separator in listOf("|", ",", "，", "=", ":", "：")) {
            val index = line.indexOf(separator)
            if (index <= 0) continue
            val left = stripOuterQuotes(line.substring(0, index).trim())
            val right = line.substring(index + separator.length).trim()
            if (!looksLikeSpelling(left) || right.isEmpty()) continue
            return if (separator == "|") line.split('|') else listOf(left, right)
        }

        val multiSpace = TWO_SPACES.find(line)
        if (multiSpace != null && multiSpace.range.first > 0) {
            val left = stripOuterQuotes(line.substring(0, multiSpace.range.first).trim())
            val right = line.substring(multiSpace.range.last + 1).trim()
            if (looksLikeSpelling(left) && right.isNotEmpty()) return listOf(left, right)
        }

        val space = line.indexOf(' ')
        if (space > 0) {
            val left = stripOuterQuotes(line.substring(0, space).trim())
            val right = line.substring(space + 1).trim()
            if (SINGLE_TOKEN.matches(left) && right.isNotEmpty()) return listOf(left, right)
        }

        return listOf(stripOuterQuotes(line))
    }

    // ---------------------------------------------------------------- 公共字段处理

    private fun entryFromFields(fields: List<String>): CustomBookEntry {
        val cells = fields.map { stripOuterQuotes(it.trim()) }
        val spelling: String
        val translation: String
        when {
            cells.size >= 3 && INDEX_COLUMN.matches(cells[0]) && looksLikeSpelling(cells[1]) -> {
                spelling = cells[1]
                translation = cells[2]
            }
            cells.size >= 2 -> {
                spelling = cells[0]
                translation = cells[1]
            }
            else -> {
                spelling = cells.firstOrNull().orEmpty()
                translation = ""
            }
        }
        return CustomBookEntry(spelling.trim(), cleanTranslation(translation))
    }

    private fun cleanTranslation(raw: String): String {
        val trimmed = stripOuterQuotes(raw)
        if (trimmed.isEmpty()) return ""
        return trimmed.replace("\r\n", "\n").replace('\r', '\n')
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    private fun looksLikeSpelling(value: String): Boolean =
        value.length in 1..64 && SPELLING_CHARS.matches(value)

    private fun stripOuterQuotes(raw: String): String {
        var s = raw.trim()
        while (s.length >= 2) {
            val first = s.first()
            val last = s.last()
            val paired = (first == '"' && last == '"') ||
                (first == '\'' && last == '\'') ||
                (first == '“' && last == '”') ||
                (first == '‘' && last == '’') ||
                (first == '「' && last == '」')
            if (!paired) break
            s = s.substring(1, s.length - 1).trim()
        }
        return s
    }

    private fun isHeaderFields(fields: List<String>): Boolean {
        if (fields.isEmpty()) return false
        val cells = fields.map { stripOuterQuotes(it.trim()).lowercase() }
        if (cells[0] in HEADER_WORDS && cells.getOrNull(1) in HEADER_MEANINGS) return true
        if (cells[0] in HEADER_INDEXES && cells.getOrNull(1) in HEADER_WORDS) return true
        return false
    }
}
