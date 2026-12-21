package com.personal.offlinevocab.feature.lookup.domain

import java.util.Locale

/** 查询输入校验失败的原因与稳定提示文案。 */
enum class LookupQueryError(val message: String) {
    /** 空输入、纯空白或去除首尾标点后为空。 */
    EMPTY("请输入要查询的单词"),

    /** 查询内容过长（原始长度 > [LookupQueryNormalizer.MAX_RAW_LENGTH] 或规范化后 > [LookupQueryNormalizer.MAX_QUERY_LENGTH]）。 */
    TOO_LONG("查询内容过长（最多 64 个字符）"),

    /** 规范化后不含任何字母，或包含非单词字符（如 @、= 等）。 */
    NOT_A_WORD("请输入有效的英文单词或短语"),
}

/** 查询规范化结果：合法输入携带规范化后的查询串；非法输入携带原因与提示文案。 */
sealed interface LookupQueryInput {
    data class Valid(val normalized: String) : LookupQueryInput
    data class Invalid(val error: LookupQueryError, val message: String) : LookupQueryInput
}

/**
 * 本地查词查询规范化（纯 Kotlin，参考 SpellJudge.normalize 与 MASTER_PLAN_v2 §7 第 3 步口径自行实现）：
 *
 * 1. 不间断空格（U+00A0）/全角空格（U+3000）转普通空格，连续空白折叠为单空格并去首尾空白；
 * 2. 弯引号 `’`/`‘`/`` ` `` 统一为直单引号 `'`，Unicode 减号 `−` 统一为 `-`；
 * 3. 去首尾标点：反复剥离首尾的空白与 Unicode 标点（`!`、`.`、`,`、`?`、`"`、`(`、`)`、`…`、`“”` 等
 *    标点类字符）；词内标点与符号（`don't`、`T-shirt`、`a/o`、`c++`、`C#`、`semi-colon`）保留；
 * 4. 小写化（Locale.ROOT，非 ASCII 字母如 `Über`、波斯语保持完整）；
 * 5. 校验：空 → [LookupQueryError.EMPTY]；过长 → [LookupQueryError.TOO_LONG]；
 *    至少包含一个字母，且仅允许字母、数字、空白与词内标点 `'-/+.#_&`，否则 → [LookupQueryError.NOT_A_WORD]。
 */
object LookupQueryNormalizer {
    /** 规范化后查询串的最大长度（字符数）。 */
    const val MAX_QUERY_LENGTH: Int = 64

    /** 原始输入长度上限（防止超长文本进入规范化/查询）；超过且非纯空白直接判为过长。 */
    const val MAX_RAW_LENGTH: Int = 256

    private val WHITESPACE = Regex("\\s+")
    private const val WORD_INTERNAL_PUNCTUATION = "'-/+#._&"

    /**
     * 规范化查询串；不校验合法性（空输入返回空串）。
     * 先做空白/引号归一化与去首尾标点，再小写化并再次去首尾标点（保证结果稳定）。
     */
    fun normalize(raw: String): String {
        val spaced = raw
            .replace('\u00A0', ' ')
            .replace('\u3000', ' ')
            .replace('\u2019', '\'')
            .replace('\u2018', '\'')
            .replace('`', '\'')
            .replace('\u2212', '-')
        var text = WHITESPACE.replace(spaced, " ").trim()
        text = stripEdgePunctuation(text)
        text = text.lowercase(Locale.ROOT)
        text = stripEdgePunctuation(text)
        return text
    }

    /** 校验并规范化查询输入。 */
    fun parse(raw: String): LookupQueryInput {
        if (raw.length > MAX_RAW_LENGTH) {
            return if (raw.isBlank()) {
                LookupQueryInput.Invalid(LookupQueryError.EMPTY, LookupQueryError.EMPTY.message)
            } else {
                LookupQueryInput.Invalid(LookupQueryError.TOO_LONG, LookupQueryError.TOO_LONG.message)
            }
        }
        val normalized = normalize(raw)
        if (normalized.isEmpty()) {
            return LookupQueryInput.Invalid(LookupQueryError.EMPTY, LookupQueryError.EMPTY.message)
        }
        if (normalized.length > MAX_QUERY_LENGTH) {
            return LookupQueryInput.Invalid(LookupQueryError.TOO_LONG, LookupQueryError.TOO_LONG.message)
        }
        if (!isWordLike(normalized)) {
            return LookupQueryInput.Invalid(LookupQueryError.NOT_A_WORD, LookupQueryError.NOT_A_WORD.message)
        }
        return LookupQueryInput.Valid(normalized)
    }

    /** 规范化后的查询串是否像单词/短语：至少一个字母，且只含字母、数字、空白与词内标点。 */
    fun isWordLike(normalized: String): Boolean {
        if (normalized.isEmpty()) return false
        var hasLetter = false
        for (ch in normalized) {
            when {
                ch.isLetter() -> hasLetter = true
                ch.isDigit() || ch.isWhitespace() -> Unit
                ch in WORD_INTERNAL_PUNCTUATION -> Unit
                else -> return false
            }
        }
        return hasLetter
    }

    private fun stripEdgePunctuation(input: String): String {
        var start = 0
        var end = input.length
        while (start < end && isEdgeStrippable(input[start])) start++
        while (end > start && isEdgeStrippable(input[end - 1])) end--
        return input.substring(start, end).trim()
    }

    private fun isEdgeStrippable(ch: Char): Boolean {
        if (ch.isWhitespace()) return true
        return when (Character.getType(ch)) {
            Character.CONNECTOR_PUNCTUATION.toInt(),
            Character.DASH_PUNCTUATION.toInt(),
            Character.START_PUNCTUATION.toInt(),
            Character.END_PUNCTUATION.toInt(),
            Character.INITIAL_QUOTE_PUNCTUATION.toInt(),
            Character.FINAL_QUOTE_PUNCTUATION.toInt(),
            Character.OTHER_PUNCTUATION.toInt(),
            -> true
            else -> false
        }
    }
}
