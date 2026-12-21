package com.personal.offlinevocab.feature.wordlist.domain

import com.personal.offlinevocab.core.model.RandomSource
import com.personal.offlinevocab.core.model.SpellVerdict
import com.personal.offlinevocab.core.model.Word
import kotlin.math.roundToInt

/** 拼写练习单题记录（A13 拼写模式；判定结果来自 A05 SpellJudge）。 */
data class SpellRecord(
    val word: Word,
    val input: String,
    val verdict: SpellVerdict,
) {
    /** Exact 与 Close 均算答对（与 A05 SpellJudge / A06 SpellingFeedback 口径一致）。 */
    val correct: Boolean
        get() = isSpellVerdictCorrect(verdict)
}

/** Exact / Close 均算对。 */
fun isSpellVerdictCorrect(verdict: SpellVerdict): Boolean =
    verdict is SpellVerdict.Exact || verdict is SpellVerdict.Close

/** 拼写练习结果统计（纯数据）。 */
data class SpellStats(
    val total: Int,
    val answered: Int,
    val exactCount: Int,
    val closeCount: Int,
    val wrongCount: Int,
) {
    val correctCount: Int get() = exactCount + closeCount

    /** 正确率（按已答题数；Result 阶段已答 = 总词数）。 */
    val accuracyPercent: Int
        get() = if (answered <= 0) 0 else ((correctCount * 100.0) / answered).roundToInt()
}

/** 统计拼写结果（total 为本次练习总词数，records 为已提交的记录）。 */
fun spellStats(total: Int, records: List<SpellRecord>): SpellStats = SpellStats(
    total = total.coerceAtLeast(0),
    answered = records.size,
    exactCount = records.count { it.verdict is SpellVerdict.Exact },
    closeCount = records.count { it.verdict is SpellVerdict.Close },
    wrongCount = records.count { it.verdict is SpellVerdict.Wrong },
)

/**
 * 拼写练习顺序：顺序模式保持词表原顺序；随机模式用注入 [RandomSource] 做 Fisher–Yates 洗牌（固定种子可复现）。
 */
fun spellOrder(words: List<Word>, randomOrder: Boolean, random: RandomSource): List<Word> {
    if (!randomOrder || words.size <= 1) return words
    val arr = words.toMutableList()
    for (i in arr.size - 1 downTo 1) {
        val j = random.nextInt(i + 1)
        val tmp = arr[i]
        arr[i] = arr[j]
        arr[j] = tmp
    }
    return arr
}
