package com.personal.offlinevocab.core.practice

import com.personal.offlinevocab.core.model.SpellVerdict

/**
 * 拼写判定（v2.2 §5.6 / 蓝图 §7.7）。
 * normalize 后比较：长度 <=3 不容错，4–8 容错 1，>=9 容错 2（大小写不敏感）。
 * Exact 与 Close 均算答对；Close 会在反馈中高亮错位。
 */
object SpellJudge {
    private val WHITESPACE = Regex("\\s+")

    /** 去首尾空格、小写、弯引号→直引号、Unicode 减号→'-'、不间断空格→空格、连续空白折叠为单空格。 */
    fun normalize(s: String): String =
        s.lowercase()
            .replace('\u2019', '\'') // ’
            .replace('\u2018', '\'') // ‘
            .replace('`', '\'')
            .replace('\u2212', '-')  // −
            .replace('\u00A0', ' ')  // 不间断空格
            .replace(WHITESPACE, " ")
            .trim()

    /** 容错阈值：先 normalize 再按长度判断。 */
    fun tolerance(expectedRaw: String): Int = toleranceOfNormalized(normalize(expectedRaw))

    internal fun toleranceOfNormalized(expected: String): Int = when (expected.length) {
        in 0..3 -> 0
        in 4..8 -> 1
        else -> 2
    }

    fun judge(expectedRaw: String, inputRaw: String): SpellVerdict {
        val expected = normalize(expectedRaw)
        val input = normalize(inputRaw)
        if (expected == input) return SpellVerdict.Exact
        val distance = Levenshtein.distance(expected, input)
        return if (distance <= toleranceOfNormalized(expected)) {
            SpellVerdict.Close(distance)
        } else {
            SpellVerdict.Wrong(distance)
        }
    }
}
