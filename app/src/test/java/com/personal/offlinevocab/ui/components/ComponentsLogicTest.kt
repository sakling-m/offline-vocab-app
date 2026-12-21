package com.personal.offlinevocab.ui.components

import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.SpellVerdict
import com.personal.offlinevocab.core.practice.Proficiency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComponentsLogicTest {

    @Test
    fun progressDots_levelIsClampedToZeroThroughSeven() {
        assertEquals(8, ProgressDotsDefaults.DOT_COUNT)
        assertEquals(8, Proficiency.MAX_LEVEL + 1)
        assertEquals(0, normalizeDotLevel(-5))
        assertEquals(0, normalizeDotLevel(0))
        assertEquals(3, normalizeDotLevel(3))
        assertEquals(7, normalizeDotLevel(7))
        assertEquals(7, normalizeDotLevel(99))
        assertEquals(0, filledDotCount(-1))
        assertEquals(4, filledDotCount(4))
        assertEquals(7, filledDotCount(42))
    }

    @Test
    fun formatPhonetic_wrapsWhenMissingDelimiters() {
        assertNull(formatPhonetic(null))
        assertNull(formatPhonetic(""))
        assertNull(formatPhonetic("   "))
        assertEquals("/ˈæpl/", formatPhonetic("ˈæpl"))
        assertEquals("/ˈæpl/", formatPhonetic("  ˈæpl  "))
        assertEquals("/ˈæpl/", formatPhonetic("/ˈæpl/"))
        assertEquals("[ˈæpl]", formatPhonetic("[ˈæpl]"))
        assertEquals("/", formatPhonetic("/"))
    }

    @Test
    fun ratingButtons_haveFixedLabelsOrderAndTags() {
        assertEquals(3, PRIMARY_RATING_BUTTONS.size)
        assertEquals(listOf(Rating.AGAIN, Rating.HARD, Rating.GOOD), PRIMARY_RATING_BUTTONS.map { it.rating })
        assertEquals(listOf("忘记了", "模糊", "认识"), PRIMARY_RATING_BUTTONS.map { it.label })
        assertEquals(
            listOf(VocabTestTags.RATING_AGAIN, VocabTestTags.RATING_HARD, VocabTestTags.RATING_GOOD),
            PRIMARY_RATING_BUTTONS.map { it.testTag },
        )
        assertEquals(3, PRIMARY_RATING_BUTTONS.map { it.testTag }.toSet().size)
        assertEquals("很简单", EASY_RATING_LABEL)
        assertEquals(Rating.EASY.value, 4)
    }

    @Test
    fun spellingFeedback_exactAndCloseCountAsCorrect_wrongIsError() {
        assertTrue(SpellingFeedback.isCorrect(SpellVerdict.Exact))
        assertTrue(SpellingFeedback.isCorrect(SpellVerdict.Close(1)))
        assertTrue(SpellingFeedback.isCorrect(SpellVerdict.Close(2)))
        assertFalse(SpellingFeedback.isCorrect(SpellVerdict.Wrong(1)))
        assertFalse(SpellingFeedback.isCorrect(null))

        assertFalse(SpellingFeedback.isError(SpellVerdict.Exact))
        assertFalse(SpellingFeedback.isError(SpellVerdict.Close(1)))
        assertTrue(SpellingFeedback.isError(SpellVerdict.Wrong(3)))
        assertFalse(SpellingFeedback.isError(null))

        assertNull(SpellingFeedback.message(null))
        assertEquals("拼写正确", SpellingFeedback.message(SpellVerdict.Exact))
        assertEquals("拼写正确（与正确拼写相差 1 个字母）", SpellingFeedback.message(SpellVerdict.Close(1)))
        assertEquals("拼写错误", SpellingFeedback.message(SpellVerdict.Wrong(2)))
    }

    @Test
    fun spellingDiff_identicalAndCaseInsensitiveHaveNoMismatch() {
        assertEquals(SpellingDiff.Result(emptySet(), emptySet()), SpellingDiff.diff("apple", "apple"))
        assertEquals(SpellingDiff.Result(emptySet(), emptySet()), SpellingDiff.diff("apple", "ApPlE"))
    }

    @Test
    fun spellingDiff_marksSubstitutionOnBothSides() {
        val result = SpellingDiff.diff("apple", "applf")
        assertEquals(setOf(4), result.expectedMismatch)
        assertEquals(setOf(4), result.inputMismatch)

        val middle = SpellingDiff.diff("hello", "hallo")
        assertEquals(setOf(1), middle.expectedMismatch)
        assertEquals(setOf(1), middle.inputMismatch)
    }

    @Test
    fun spellingDiff_marksMissingExpectedCharAndExtraInputChar() {
        // 输入少了一个 p
        val missing = SpellingDiff.diff("apple", "aple")
        assertEquals(1, missing.expectedMismatch.size)
        assertTrue(missing.expectedMismatch.single() in 1..2)
        assertTrue(missing.inputMismatch.isEmpty())

        // 输入多了一个 p
        val extra = SpellingDiff.diff("apple", "appple")
        assertTrue(extra.expectedMismatch.isEmpty())
        assertEquals(setOf(1), extra.inputMismatch)
    }

    @Test
    fun spellingDiff_transpositionMarksBothCharacters() {
        val result = SpellingDiff.diff("receive", "recieve")
        assertEquals(setOf(3, 4), result.expectedMismatch)
        assertEquals(setOf(3, 4), result.inputMismatch)
    }

    @Test
    fun spellingDiff_emptyInputOrExpected() {
        val emptyInput = SpellingDiff.diff("apple", "")
        assertEquals(setOf(0, 1, 2, 3, 4), emptyInput.expectedMismatch)
        assertTrue(emptyInput.inputMismatch.isEmpty())

        val emptyExpected = SpellingDiff.diff("", "aple")
        assertTrue(emptyExpected.expectedMismatch.isEmpty())
        assertEquals(setOf(0, 1, 2, 3), emptyExpected.inputMismatch)
    }
}
