package com.personal.offlinevocab.core.practice

import com.personal.offlinevocab.core.model.SpellVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpellJudgeTest {

    @Test
    fun levenshtein_knownDistancesAndBounds() {
        assertEquals(0, Levenshtein.distance("", ""))
        assertEquals(3, Levenshtein.distance("kitten", "sitting"))
        assertEquals(2, Levenshtein.distance("flaw", "lawn"))
        assertEquals(3, Levenshtein.distance("", "abc"))
        assertEquals(3, Levenshtein.distance("abc", ""))
        assertEquals(0, Levenshtein.distance("same", "same"))

        assertEquals(3, Levenshtein.distanceBounded("kitten", "sitting", 5))
        assertEquals(3, Levenshtein.distanceBounded("kitten", "sitting", 3))
        assertEquals(3, Levenshtein.distanceBounded("kitten", "sitting", 2)) // 超过上限 → max+1 = 3
        assertEquals(1, Levenshtein.distanceBounded("apple", "aple", 1))
        assertEquals(2, Levenshtein.distanceBounded("abc", "xyz", 1))
        assertEquals(1, Levenshtein.distanceBounded("ab", "abc", 0))
    }

    @Test
    fun normalize_handlesCaseWhitespaceQuotesDashesAndNbsp() {
        assertEquals("hello world", SpellJudge.normalize("  Hello   World  "))
        assertEquals("don't", SpellJudge.normalize("Don’t"))
        assertEquals("'quote'", SpellJudge.normalize("‘quote’"))
        assertEquals("'a'", SpellJudge.normalize("`a`"))
        assertEquals("well-known", SpellJudge.normalize("well−known")) // U+2212
        assertEquals("a b", SpellJudge.normalize("a\u00A0b")) // 不间断空格
        assertEquals("a b", SpellJudge.normalize("\u00A0 a \t\n b \u00A0"))
        assertEquals("", SpellJudge.normalize("   "))
    }

    @Test
    fun tolerance_byNormalizedLength() {
        assertEquals(0, SpellJudge.tolerance(""))
        assertEquals(0, SpellJudge.tolerance("cat"))
        assertEquals(0, SpellJudge.tolerance("  CAT  "))
        assertEquals(1, SpellJudge.tolerance("well"))
        assertEquals(1, SpellJudge.tolerance("banana"))
        assertEquals(1, SpellJudge.tolerance("don’t")) // normalize 后长度 5
        assertEquals(2, SpellJudge.tolerance("beautiful")) // 9
        assertEquals(2, SpellJudge.tolerance("well-known")) // 10
    }

    @Test
    fun judge_exactAndCaseOrPunctuationNormalized() {
        assertEquals(SpellVerdict.Exact, SpellJudge.judge("Apple", "  apple "))
        assertEquals(SpellVerdict.Exact, SpellJudge.judge("don’t", "DON'T"))
        assertEquals(SpellVerdict.Exact, SpellJudge.judge("well−known", "well-known"))
        assertEquals(SpellVerdict.Exact, SpellJudge.judge("a\u00A0b", "a b"))
        assertEquals(SpellVerdict.Exact, SpellJudge.judge("cat", "cat"))
    }

    @Test
    fun judge_shortWordsNoTolerance() {
        assertEquals(SpellVerdict.Wrong(1), SpellJudge.judge("cat", "cut"))
        assertEquals(SpellVerdict.Wrong(1), SpellJudge.judge("cat", "cats"))
        assertEquals(SpellVerdict.Wrong(3), SpellJudge.judge("cat", "dog"))
        assertEquals(SpellVerdict.Wrong(1), SpellJudge.judge("go", "do"))
        assertEquals(SpellVerdict.Wrong(1), SpellJudge.judge("a", "b"))
    }

    @Test
    fun judge_mediumWordsToleranceOne() {
        assertEquals(SpellVerdict.Close(1), SpellJudge.judge("apple", "aple"))
        assertEquals(SpellVerdict.Close(1), SpellJudge.judge("apple", "apply"))
        assertEquals(SpellVerdict.Close(1), SpellJudge.judge("well", "wall"))
        assertEquals(SpellVerdict.Close(1), SpellJudge.judge("banana", "banan"))
        assertEquals(SpellVerdict.Close(1), SpellJudge.judge("banana", "bananna"))
        // 交换相邻字母按 Levenshtein 是 2（不是 Damerau），超过 4–8 长度容错 1
        assertEquals(SpellVerdict.Wrong(2), SpellJudge.judge("apple", "appel"))
        assertEquals(SpellVerdict.Wrong(2), SpellJudge.judge("banana", "boxana"))
    }

    @Test
    fun judge_longWordsToleranceTwo() {
        assertEquals(SpellVerdict.Close(1), SpellJudge.judge("beautiful", "beautifull"))
        assertEquals(SpellVerdict.Close(1), SpellJudge.judge("beautiful", "beutiful"))
        assertEquals(SpellVerdict.Close(2), SpellJudge.judge("beautiful", "beautifly")) // ul → ly 2 处替换
        assertEquals(SpellVerdict.Close(2), SpellJudge.judge("wonderful", "wondrfl"))
        assertEquals(SpellVerdict.Wrong(3), SpellJudge.judge("wonderful", "wonder"))
        assertEquals(SpellVerdict.Wrong(4), SpellJudge.judge("wonderful", "wander"))
    }

    @Test
    fun judge_hyphenAndApostropheCountAsDistance() {
        // 连字符与撇号参与比较
        assertEquals(SpellVerdict.Close(1), SpellJudge.judge("well-known", "wellknown"))
        assertEquals(SpellVerdict.Close(1), SpellJudge.judge("don't", "dont"))
        assertEquals(SpellVerdict.Close(1), SpellJudge.judge("can't", "cant"))
        val v = SpellJudge.judge("don't", "dont")
        assertTrue(v is SpellVerdict.Close && v.distance == 1)
    }
}
