package com.personal.offlinevocab.feature.library.importer

import com.personal.offlinevocab.core.model.CustomBookEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 自定义词书文本解析器纯 JVM 测试（六种行格式、CSV 引号/序号/表头/注释、无效与重复保留）。 */
class CustomBookImportParserTest {

    @Test
    fun parsesSixLineFormats_withPriorityAndThirdColumnIgnored() {
        val text = listOf(
            "apple\t苹果",
            "apply|v. 申请|Apply now.",
            "book,b. 书",
            "cat = 猫",
            "dog:狗",
            "egg：蛋",
            "fish    鱼",
            "go 走",
        ).joinToString("\n")

        val parsed = CustomBookImportParser.parse(text, ImportSource.PASTE)
        assertEquals(0, parsed.skippedLines)
        assertEquals(8, parsed.recordCount)
        assertEquals(
            listOf(
                CustomBookEntry("apple", "苹果"),
                CustomBookEntry("apply", "v. 申请"),
                CustomBookEntry("book", "b. 书"),
                CustomBookEntry("cat", "猫"),
                CustomBookEntry("dog", "狗"),
                CustomBookEntry("egg", "蛋"),
                CustomBookEntry("fish", "鱼"),
                CustomBookEntry("go", "走"),
            ),
            parsed.entries,
        )
    }

    @Test
    fun csvParsesHeaderIndexColumnQuotesAndMultilineField() {
        val text = buildString {
            append("index,word,interpret\r\n")
            append("1,\"apple\",\"n. 苹果\"\r\n")
            append("2,\"banana\",\"n. 香蕉, 香蕉树\"\r\n")
            append("3,\"give up\",\"v. 放弃\"\r\n")
            append("4,\"zealous\",\"a. 热心的\n热情的\"\r\n")
            append("# 注释行\r\n")
            append("\r\n")
        }
        val parsed = CustomBookImportParser.parse(text, ImportSource.CSV)
        assertEquals(3, parsed.skippedLines) // 表头 + 注释 + 空行
        assertEquals(
            listOf(
                CustomBookEntry("apple", "n. 苹果"),
                CustomBookEntry("banana", "n. 香蕉, 香蕉树"),
                CustomBookEntry("give up", "v. 放弃"),
                CustomBookEntry("zealous", "a. 热心的\n热情的"),
            ),
            parsed.entries,
        )
    }

    @Test
    fun csvQuotedEscapedQuoteAndChineseMeaningWithComma() {
        val text = "word,definition\n\"can't\",\"不能；\"\"不可以\"\"\"\n"
        val parsed = CustomBookImportParser.parse(text, ImportSource.CSV)
        assertEquals(1, parsed.skippedLines)
        assertEquals(listOf(CustomBookEntry("can't", "不能；\"不可以\"")), parsed.entries)
    }

    @Test
    fun tsvParsesIndexColumnAndSkipsCommentsBlanks() {
        val text = "1\tabandon\tv. 放弃\textra\napple\t苹果\n# comment\n\nzealous\t热心的"
        val parsed = CustomBookImportParser.parse(text, ImportSource.TSV)
        assertEquals(2, parsed.skippedLines)
        assertEquals(
            listOf(
                CustomBookEntry("abandon", "v. 放弃"),
                CustomBookEntry("apple", "苹果"),
                CustomBookEntry("zealous", "热心的"),
            ),
            parsed.entries,
        )
    }

    @Test
    fun keepsDuplicatesAndWordOnlyLinesForRepositoryPreview() {
        val text = "Apple,苹果\napple,苹果树\n\nghost\n"
        val parsed = CustomBookImportParser.parse(text, ImportSource.PASTE)
        assertEquals(1, parsed.skippedLines)
        assertEquals(
            listOf(
                CustomBookEntry("Apple", "苹果"),
                CustomBookEntry("apple", "苹果树"),
                CustomBookEntry("ghost", ""),
            ),
            parsed.entries,
        )
    }

    @Test
    fun headerOnlySkippedWhenItLooksLikeHeader() {
        val withHeader = CustomBookImportParser.parse("word\tmeaning\napple\t苹果", ImportSource.TXT)
        assertEquals(1, withHeader.skippedLines)
        assertEquals(listOf(CustomBookEntry("apple", "苹果")), withHeader.entries)

        // 首行是真实单词 "word" 而非表头（"n. 单词" 不是表头释义词）
        val wordAsData = CustomBookImportParser.parse("word\tn. 单词\napple\t苹果", ImportSource.TXT)
        assertEquals(0, wordAsData.skippedLines)
        assertEquals(
            listOf(CustomBookEntry("word", "n. 单词"), CustomBookEntry("apple", "苹果")),
            wordAsData.entries,
        )
    }

    @Test
    fun delimiterHeuristic_doesNotBreakChineseCommaInsideMeaning() {
        val parsed = CustomBookImportParser.parse("apple adv. 很, 非常\nbanana，香蕉，香蕉树", ImportSource.PASTE)
        assertEquals(
            listOf(
                CustomBookEntry("apple", "adv. 很, 非常"),
                CustomBookEntry("banana", "香蕉，香蕉树"),
            ),
            parsed.entries,
        )
    }

    @Test
    fun quotedFieldsAndFullWidthQuotesAreStripped() {
        val text = "'apple'\t'苹果'\n“banana”：“香蕉”\n\"cat\",\"猫\""
        val parsed = CustomBookImportParser.parse(text, ImportSource.PASTE)
        assertEquals(
            listOf(
                CustomBookEntry("apple", "苹果"),
                CustomBookEntry("banana", "香蕉"),
                CustomBookEntry("cat", "猫"),
            ),
            parsed.entries,
        )
    }

    @Test
    fun pasteWithIndexCsvPrefixAndBomCrLf() {
        val text = "\uFEFF1,\"apple\",\"n. 苹果, 苹果树\"\r\n2,banana,香蕉\r\n"
        val parsed = CustomBookImportParser.parse(text, ImportSource.PASTE)
        assertEquals(0, parsed.skippedLines)
        assertEquals(
            listOf(
                CustomBookEntry("apple", "n. 苹果, 苹果树"),
                CustomBookEntry("banana", "香蕉"),
            ),
            parsed.entries,
        )
    }

    @Test
    fun blankTextReturnsNoEntries() {
        val parsed = CustomBookImportParser.parse("  \n\n ", ImportSource.TXT)
        assertEquals(0, parsed.recordCount)
        assertEquals(0, parsed.skippedLines)
        assertTrue(parsed.entries.isEmpty())
    }
}
