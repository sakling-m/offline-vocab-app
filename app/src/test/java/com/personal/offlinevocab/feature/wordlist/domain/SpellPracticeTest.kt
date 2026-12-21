package com.personal.offlinevocab.feature.wordlist.domain

import com.personal.offlinevocab.core.model.RandomSource
import com.personal.offlinevocab.core.model.SpellVerdict
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.practice.SeededRandomSource
import com.personal.offlinevocab.core.practice.SpellJudge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A13 纯 JVM：拼写顺序（固定随机种子）、结果统计、与 A05 SpellJudge 的 Exact/Close/Wrong 口径。 */
class SpellPracticeTest {

    private val words = listOf(
        Word(1, "apple", translation = "n. 苹果"),
        Word(2, "abandon", translation = "v. 放弃"),
        Word(3, "cat", translation = "n. 猫"),
        Word(4, "banana", translation = "n. 香蕉"),
        Word(5, "dog", translation = "n. 狗"),
    )

    @Test
    fun spellOrder_sequentialKeepsInputOrder() {
        val random = SeededRandomSource(1)
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), spellOrder(words, randomOrder = false, random = random).map { it.id })
        assertEquals(words, spellOrder(words, randomOrder = false, random = random))
    }

    @Test
    fun spellOrder_randomDeterministicWithFixedSeed_andPermutation() {
        val a = spellOrder(words, randomOrder = true, random = SeededRandomSource(2026L))
        val b = spellOrder(words, randomOrder = true, random = SeededRandomSource(2026L))
        assertEquals(a.map { it.id }, b.map { it.id })
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), a.map { it.id }.sorted())
        assertNotEquals(listOf(1L, 2L, 3L, 4L, 5L), a.map { it.id })
        val c = spellOrder(words, randomOrder = true, random = SeededRandomSource(7L))
        assertNotEquals(a.map { it.id }, c.map { it.id })
        // 单元素/空列表保持原样且不消耗随机数。
        assertEquals(words.take(1), spellOrder(words.take(1), randomOrder = true, random = ThrowingRandom()))
        assertEquals(emptyList<Word>(), spellOrder(emptyList(), randomOrder = true, random = ThrowingRandom()))
    }

    @Test
    fun spellJudgeIntegration_exactAndCloseCorrect_wrongIncorrect() {
        val apple = words[0]
        val exact = SpellRecord(apple, "apple", SpellJudge.judge(apple.spelling, "apple"))
        val closeCase = SpellRecord(apple, "applf", SpellJudge.judge(apple.spelling, "applf"))
        val wrong = SpellRecord(apple, "apx", SpellJudge.judge(apple.spelling, "apx"))
        assertEquals(SpellVerdict.Exact, exact.verdict)
        assertTrue(exact.correct)
        assertTrue(closeCase.verdict is SpellVerdict.Close)
        assertEquals(1, (closeCase.verdict as SpellVerdict.Close).distance)
        assertTrue(closeCase.correct)
        assertTrue(wrong.verdict is SpellVerdict.Wrong)
        assertFalse(wrong.correct)
        // 大小写/空白归一化后仍算 Exact。
        val normalized = SpellRecord(apple, "  APPLE ", SpellJudge.judge(apple.spelling, "  APPLE "))
        assertEquals(SpellVerdict.Exact, normalized.verdict)
        // 短词（长度 <= 3）零容错：cat vs cot 判 Wrong。
        val cat = words[2]
        val shortWrong = SpellRecord(cat, "cot", SpellJudge.judge(cat.spelling, "cot"))
        assertTrue(shortWrong.verdict is SpellVerdict.Wrong)
        assertFalse(shortWrong.correct)
        // 9 字母容错 2：abandoned vs abandond 为 Close(1)。
        val abandoned = Word(9, "abandoned", translation = "a. 被抛弃的")
        val longClose = SpellRecord(abandoned, "abandond", SpellJudge.judge(abandoned.spelling, "abandond"))
        assertTrue(longClose.verdict is SpellVerdict.Close)
        assertTrue(longClose.correct)
    }

    @Test
    fun spellStats_countsExactCloseWrong_andAccuracyRounds() {
        val emptyStats = spellStats(4, emptyList())
        assertEquals(4, emptyStats.total)
        assertEquals(0, emptyStats.answered)
        assertEquals(0, emptyStats.correctCount)
        assertEquals(0, emptyStats.accuracyPercent)

        val w1 = words[0]
        val w2 = words[1]
        val w3 = words[2]
        val records = listOf(
            SpellRecord(w1, "apple", SpellJudge.judge(w1.spelling, "apple")),
            SpellRecord(w2, "abandn", SpellJudge.judge(w2.spelling, "abandn")),
            SpellRecord(w3, "cot", SpellJudge.judge(w3.spelling, "cot")),
        )
        assertEquals(SpellVerdict.Exact, records[0].verdict)
        assertTrue(records[1].verdict is SpellVerdict.Close)
        assertTrue(records[2].verdict is SpellVerdict.Wrong)
        val stats = spellStats(4, records)
        assertEquals(4, stats.total)
        assertEquals(3, stats.answered)
        assertEquals(1, stats.exactCount)
        assertEquals(1, stats.closeCount)
        assertEquals(1, stats.wrongCount)
        assertEquals(2, stats.correctCount)
        assertEquals(67, stats.accuracyPercent) // 2/3 已答 = 66.67 → 67

        val mixed = listOf(
            SpellRecord(w1, "apple", SpellVerdict.Exact),
            SpellRecord(w2, "abandon", SpellVerdict.Close(1)),
            SpellRecord(w3, "cat", SpellVerdict.Exact),
            SpellRecord(words[3], "bananna", SpellVerdict.Close(1)),
            SpellRecord(words[4], "dag", SpellVerdict.Wrong(1)),
            SpellRecord(words[0], "x", SpellVerdict.Wrong(5)),
        )
        val mixedStats = spellStats(6, mixed)
        assertEquals(2, mixedStats.exactCount)
        assertEquals(2, mixedStats.closeCount)
        assertEquals(2, mixedStats.wrongCount)
        assertEquals(4, mixedStats.correctCount)
        assertEquals(67, mixedStats.accuracyPercent) // 66.67 → 67
    }

    @Test
    fun isSpellVerdictCorrect_matchesFeedbackRule() {
        assertTrue(isSpellVerdictCorrect(SpellVerdict.Exact))
        assertTrue(isSpellVerdictCorrect(SpellVerdict.Close(0)))
        assertTrue(isSpellVerdictCorrect(SpellVerdict.Close(2)))
        assertFalse(isSpellVerdictCorrect(SpellVerdict.Wrong(1)))
    }

    private class ThrowingRandom : RandomSource {
        override fun nextInt(bound: Int): Int = error("random should not be used")
        override fun nextInt(from: Int, until: Int): Int = error("random should not be used")
        override fun nextLong(): Long = error("random should not be used")
        override fun nextDouble(): Double = error("random should not be used")
        override fun fork(seed: Long): RandomSource = error("random should not be used")
    }
}
