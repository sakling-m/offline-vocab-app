package com.personal.offlinevocab.feature.lookup.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A11b 纯 JVM 单测：查询规范化与输入校验（trim / 小写 / 去首尾标点 / 空白 / 空/过长/非单词）。 */
class LookupQueryNormalizerTest {

    private fun valid(raw: String): String {
        val result = LookupQueryNormalizer.parse(raw)
        assertTrue("expected valid for [$raw] but was $result", result is LookupQueryInput.Valid)
        return (result as LookupQueryInput.Valid).normalized
    }

    private fun invalid(raw: String, expected: LookupQueryError) {
        val result = LookupQueryNormalizer.parse(raw)
        assertTrue("expected invalid for [$raw] but was $result", result is LookupQueryInput.Invalid)
        result as LookupQueryInput.Invalid
        assertEquals(expected, result.error)
        assertEquals(expected.message, result.message)
    }

    @Test
    fun validQuery_trimsLowercasesAndStripsEdgePunctuation() {
        assertEquals("cancel", valid("  Cancel!  "))
        assertEquals("cancel", valid("CANCEL."))
        assertEquals("cancel", valid("\"cancel\""))
        assertEquals("cancel", valid("(cancel)"))
        assertEquals("cancel", valid("'cancel'"))
        assertEquals("cancel", valid("—cancel—"))
        assertEquals("cancel", valid("“Cancel”"))
        assertEquals("cancelled", valid("cancelled?"))
        assertEquals("cancel", valid("!!!cancel???"))
        assertEquals("cancel", valid("…cancel…"))
        assertEquals("cancel", valid("cancel ,"))
    }

    @Test
    fun normalize_preservesWordInternalPunctuationAndSymbols() {
        assertEquals("don't", valid("Don’t"))
        assertEquals("don't", valid("DON'T"))
        assertEquals("t-shirt", valid("T-Shirt"))
        assertEquals("a/o", valid("A/O"))
        assertEquals("c++", valid("C++"))
        // '#' 属于 Unicode 标点，位于末尾会被“去首尾标点”剥离（与规格一致）；字母 a 仍在。
        assertEquals("c", valid("C#"))
        assertEquals("a#b", valid("A#B"))
        assertEquals("semi-colon", valid("semi-colon"))
        assertEquals("a.b", valid("a.b"))
        assertEquals("r&d", valid("R&D"))
        assertEquals("snake_case", valid("snake_case"))
    }

    @Test
    fun normalize_collapsesWhitespaceAndNormalizesSpecialSpaces() {
        assertEquals("give up", valid("  Give   Up!  "))
        assertEquals("give up", valid("give\u00A0\u00A0up"))
        assertEquals("give up", valid("give\u3000up"))
        assertEquals("give up", valid("give\n\tup ?"))
        assertEquals("a cappella", valid("A cappella."))
    }

    @Test
    fun normalize_lowercasesNonAsciiLettersWithoutDroppingThem() {
        assertEquals("über", valid("Über!"))
        assertEquals("café", valid("Café"))
        assertEquals("صفت", valid("صفت"))
        assertEquals("naïve", valid("Naïve"))
    }

    @Test
    fun normalize_replacesCurlyQuotesAndUnicodeMinusAndBacktick() {
        assertEquals("don't", LookupQueryNormalizer.normalize("don‘t"))
        assertEquals("don't", LookupQueryNormalizer.normalize("don`t"))
        assertEquals("well-known", LookupQueryNormalizer.normalize("well\u2212known"))
    }

    @Test
    fun parse_emptyAndWhitespaceAndPunctuationOnly_areEmptyError() {
        invalid("", LookupQueryError.EMPTY)
        invalid("   ", LookupQueryError.EMPTY)
        invalid("\t\n", LookupQueryError.EMPTY)
        invalid("!!!", LookupQueryError.EMPTY)
        invalid("…—()", LookupQueryError.EMPTY)
        invalid("\u00A0\u3000", LookupQueryError.EMPTY)
        assertEquals("", LookupQueryNormalizer.normalize("  !!!  "))
    }

    @Test
    fun parse_pureDigitsAndSymbolsOrDisallowedChars_areNotAWord() {
        invalid("12345", LookupQueryError.NOT_A_WORD)
        invalid("42", LookupQueryError.NOT_A_WORD)
        invalid("hello@world", LookupQueryError.NOT_A_WORD)
        invalid("a=b", LookupQueryError.NOT_A_WORD)
        invalid("a<b", LookupQueryError.NOT_A_WORD)
        invalid("http://example.com/path", LookupQueryError.NOT_A_WORD)
        invalid("word\u0000", LookupQueryError.NOT_A_WORD)
    }

    @Test
    fun parse_wordWithDigits_isValid() {
        assertEquals("3d", valid("3D"))
        // COVID-19 内部连字符保留，规范化结果为 covid-19。
        assertEquals("covid-19", valid("COVID-19?"))
        assertEquals("mp3", valid("mp3"))
    }

    @Test
    fun parse_lengthBoundaries_areEnforced() {
        val max64 = "a".repeat(LookupQueryNormalizer.MAX_QUERY_LENGTH)
        assertEquals(max64, valid(max64))
        invalid("a".repeat(LookupQueryNormalizer.MAX_QUERY_LENGTH + 1), LookupQueryError.TOO_LONG)

        val exactlyRaw = "a".repeat(LookupQueryNormalizer.MAX_RAW_LENGTH)
        invalid(exactlyRaw, LookupQueryError.TOO_LONG)
        val overRaw = "cancel" + " ".repeat(LookupQueryNormalizer.MAX_RAW_LENGTH)
        invalid(overRaw, LookupQueryError.TOO_LONG)
        // 超长但纯空白 → EMPTY。
        invalid(" ".repeat(LookupQueryNormalizer.MAX_RAW_LENGTH + 50), LookupQueryError.EMPTY)
        // 首尾标点在规范化时被剥离，规范化长度 6 合法。
        assertEquals("cancel", valid("cancel" + ".".repeat(70)))
    }

    @Test
    fun parse_validResultCarriesStableMessagesForInvalidKinds() {
        assertEquals("请输入要查询的单词", LookupQueryError.EMPTY.message)
        assertEquals("请输入有效的英文单词或短语", LookupQueryError.NOT_A_WORD.message)
        assertTrue(LookupQueryError.TOO_LONG.message.contains("64"))
    }

    @Test
    fun isWordLike_matchesParseRules() {
        assertTrue(LookupQueryNormalizer.isWordLike("cancel"))
        assertTrue(LookupQueryNormalizer.isWordLike("give up"))
        assertTrue(LookupQueryNormalizer.isWordLike("a/o"))
        assertFalse(LookupQueryNormalizer.isWordLike(""))
        assertFalse(LookupQueryNormalizer.isWordLike("123"))
        assertFalse(LookupQueryNormalizer.isWordLike("cancel!"))
        assertFalse(LookupQueryNormalizer.isWordLike("cancel@home"))
    }

    @Test
    fun normalize_isIdempotent() {
        val raws = listOf("  CANCEL!!! ", "Don’t", "“Give   Up?”", "c++", "A/O", "Über.")
        for (raw in raws) {
            val once = LookupQueryNormalizer.normalize(raw)
            assertEquals(once, LookupQueryNormalizer.normalize(once))
        }
    }
}
