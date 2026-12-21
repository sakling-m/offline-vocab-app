package com.personal.offlinevocab.core.practice

import com.personal.offlinevocab.core.model.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OptionPickerTest {

    private fun word(
        id: Long,
        spelling: String,
        translation: String,
        pos: String = "",
    ) = Word(id = id, spelling = spelling, translation = translation, pos = pos)

    private val correct = word(1, "abandon", "v. 放弃；抛弃\nn. 放纵", "v:100")

    private val candidates = listOf(
        correct,
        word(2, "abandoned", "v. 放弃；抛弃\nv. 放弃", "v:100"), // 与正确项第一行释义相同 → 必须排除
        word(3, "abandonment", "v. 放弃；抛弃", "n:100"),        // 第一行释义文本相同（异词性）→ 排除
        word(4, "desert", "v. 抛弃；遗弃", "v:90"),       // 同词性
        word(5, "discard", "v. 丢弃", "v:80"),            // 同词性
        word(6, "quit", "v. 离开；辞职", "v:70"),         // 同词性
        word(7, "forsake", "v. 遗弃", "v:60"),            // 同词性
        word(8, "apple", "n. 苹果", "n:100"),             // 异词性
        word(9, "banana", "n. 香蕉", "n:100"),            // 异词性
        word(10, "empty", "   ", "v:100"),                // 空释义 → 排除
        word(11, "ABANDON", "v. 大写重复", "v:100"),       // 拼写大小写重复 → 排除
    )

    @Test
    fun primaryPos_parsesWeightedPosTags() {
        assertEquals("v", OptionPicker.primaryPos(word(1, "a", "x", "n:46/v:54")))
        assertEquals("n", OptionPicker.primaryPos(word(1, "a", "x", "n:100")))
        assertEquals("a", OptionPicker.primaryPos(word(1, "a", "x", " a:100 ")))
        assertEquals("adj", OptionPicker.primaryPos(word(1, "a", "x", "adj:50/adv:20/v:30")))
        assertNull(OptionPicker.primaryPos(word(1, "a", "x", "")))
        assertNull(OptionPicker.primaryPos(word(1, "a", "x", "   ")))
    }

    @Test
    fun pickMeaningOptions_excludesSameFirstLineDuplicatesAndCorrectWord() {
        val options = OptionPicker.pickMeaningOptions(correct, candidates, 4, SeededRandomSource(42))
        assertEquals(4, options.size)
        assertTrue(options.all { it.text.isNotBlank() })
        assertEquals(4, options.map { it.id }.toSet().size)
        assertEquals(4, options.map { it.text }.toSet().size)
        val texts = options.map { it.text }
        assertEquals(1, texts.count { it == "v. 放弃；抛弃" }) // 仅正确项
        assertTrue("v. 放弃；抛弃" in texts)
        assertTrue(texts.any { it in setOf("v. 抛弃；遗弃", "v. 丢弃", "v. 离开；辞职", "v. 遗弃") })
        val ids = options.map { it.wordId }.toSet()
        assertTrue(1L in ids)
        assertFalse(2L in ids)  // 首行相同
        assertFalse(3L in ids)  // 首行文本相同
        assertFalse(10L in ids) // 空释义
        assertFalse(11L in ids) // 拼写大小写重复
        assertFalse("empty" in options.map { it.text })
        // 正确项 id 约定
        val correctOption = options.single { it.wordId == correct.id }
        assertEquals("1", correctOption.id)
        assertEquals("v. 放弃；抛弃", correctOption.text)
    }

    @Test
    fun pickMeaningOptions_prefersSamePartOfSpeechThenFallsBack() {
        // 同词性干扰项有 4 个（id 4,5,6,7），取 3 个时全部来自同词性
        val samePosOnly = OptionPicker.pickMeaningOptions(correct, candidates, 4, SeededRandomSource(7))
        val distractorIds = samePosOnly.filter { it.wordId != correct.id }.map { it.wordId!! }.toSet()
        assertTrue(distractorIds.all { it in setOf(4L, 5L, 6L, 7L) })

        // 同词性只给 1 个，不足部分从其它词性补齐
        val mixed = OptionPicker.pickMeaningOptions(
            correct,
            listOf(correct, word(4, "desert", "v. 抛弃；遗弃", "v:90"), word(8, "apple", "n. 苹果", "n:100"), word(9, "banana", "n. 香蕉", "n:100")),
            4,
            SeededRandomSource(7),
        )
        assertEquals(4, mixed.size)
        val mixedIds = mixed.filter { it.wordId != correct.id }.map { it.wordId!! }.toSet()
        assertEquals(setOf(4L, 8L, 9L), mixedIds)
    }

    @Test
    fun pickMeaningOptions_handlesInsufficientCandidatesWithoutFabrication() {
        val options = OptionPicker.pickMeaningOptions(
            correct,
            listOf(correct, word(2, "other", "n. 其它", "n:100"), word(3, "same", "v. 放弃；抛弃", "v:100"), word(4, "blank", "")),
            4,
            SeededRandomSource(1),
        )
        assertEquals(2, options.size)
        assertEquals(setOf("v. 放弃；抛弃", "n. 其它"), options.map { it.text }.toSet())

        val onlyCorrect = OptionPicker.pickMeaningOptions(correct, listOf(correct), 4, SeededRandomSource(1))
        assertEquals(listOf(correct.id.toString()), onlyCorrect.map { it.id })
    }

    @Test
    fun pickSpellingOptions_prefersSameFirstLetterAndCloseLength() {
        val correctWord = word(100, "apple", "n. 苹果")
        val pool = listOf(
            correctWord,
            word(101, "Apple", "n. 大写重复"),   // 大小写重复 → 排除
            word(102, "apply", "v. 应用"),       // 同首字母且长度差 0 → 优先
            word(103, "april", "n. 四月"),       // 同首字母且长度差 0 → 优先
            word(104, "angle", "n. 角度"),       // 同首字母且长度差 0 → 优先
            word(105, "ape", "n. 猿"),           // 同首字母，长度差 2 <= 3 → 优先
            word(106, "adequate", "a. 足够的"),   // 同首字母但长度差 3? |8-5|=3 → 优先
            word(107, "banana", "n. 香蕉"),      // 异首字母
            word(108, "grape", "n. 葡萄"),       // 异首字母
        )
        val options = OptionPicker.pickSpellingOptions(correctWord, pool, 4, SeededRandomSource(99))
        assertEquals(4, options.size)
        assertEquals(4, options.map { it.text.lowercase() }.toSet().size)
        assertTrue(options.any { it.wordId == 100L && it.text == "apple" })
        assertFalse(options.any { it.wordId == 101L })
        val preferredIds = setOf(102L, 103L, 104L, 105L, 106L)
        val distractorIds = options.filter { it.wordId != 100L }.map { it.wordId!! }.toSet()
        assertEquals(3, distractorIds.size)
        assertTrue("expected all distractors from preferred set, got $distractorIds", preferredIds.containsAll(distractorIds))
    }

    @Test
    fun pickSpellingOptions_fallsBackWhenPreferredInsufficient() {
        val correctWord = word(100, "apple", "n. 苹果")
        val pool = listOf(
            correctWord,
            word(102, "apply", "v. 应用"),     // 优先
            word(107, "banana", "n. 香蕉"),    // 其它
            word(108, "grape", "n. 葡萄"),     // 其它
            word(109, "table", "n. 桌子"),     // 其它
        )
        val options = OptionPicker.pickSpellingOptions(correctWord, pool, 4, SeededRandomSource(5))
        assertEquals(4, options.size)
        val distractorIds = options.filter { it.wordId != 100L }.map { it.wordId!! }.toSet()
        assertEquals(3, distractorIds.size)
        assertTrue(102L in distractorIds)

        // 候选不足
        val few = OptionPicker.pickSpellingOptions(correctWord, listOf(correctWord, word(102, "apply", "v. 应用")), 4, SeededRandomSource(5))
        assertEquals(setOf("apple", "apply"), few.map { it.text }.toSet())
        assertEquals(2, few.size)
    }

    @Test
    fun fixedSeed_isReproducibleAcrossCalls() {
        val seed = OptionPicker.seedFor(correct.id, 1)
        assertEquals(1L * 31 + 1, seed)
        val a = OptionPicker.pickMeaningOptions(correct, candidates, 4, SeededRandomSource(seed))
        val b = OptionPicker.pickMeaningOptions(correct, candidates, 4, SeededRandomSource(seed))
        assertEquals(a, b)
        val c = OptionPicker.pickSpellingOptions(correct, candidates, 4, SeededRandomSource(seed))
        val d = OptionPicker.pickSpellingOptions(correct, candidates, 4, SeededRandomSource(seed))
        assertEquals(c, d)
        // 同一 rng 被 fork 后同样可复现
        val r1 = SeededRandomSource(seed).fork(seed)
        val r2 = SeededRandomSource(seed).fork(seed)
        assertEquals(
            OptionPicker.pickMeaningOptions(correct, candidates, 4, r1),
            OptionPicker.pickMeaningOptions(correct, candidates, 4, r2),
        )
    }

    @Test
    fun options_shuffleOrderWithRandomSourceAndOptionCountEdgeCases() {
        val one = OptionPicker.pickMeaningOptions(correct, candidates, 1, SeededRandomSource(3))
        assertEquals(1, one.size)
        assertEquals(correct.id.toString(), one.single().id)
        val spellingOne = OptionPicker.pickSpellingOptions(correct, candidates, 1, SeededRandomSource(3))
        assertEquals(1, spellingOne.size)

        // 选项顺序不是固定的“正确项总在第一个”
        val orders = (1L..20L).map { s ->
            OptionPicker.pickSpellingOptions(correct, candidates, 4, SeededRandomSource(s)).indexOfFirst { it.wordId == correct.id }
        }.toSet()
        assertTrue("expected shuffled positions, got $orders", orders.size >= 2)
    }
}
