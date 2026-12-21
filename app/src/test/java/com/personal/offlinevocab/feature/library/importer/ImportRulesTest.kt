package com.personal.offlinevocab.feature.library.importer

import com.personal.offlinevocab.core.model.CustomBookImportPreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 导入校验规则、识别率百分比与默认词书名纯 JVM 测试。 */
class ImportRulesTest {

    private fun preview(valid: Int) = CustomBookImportPreview(
        totalInput = valid,
        validUniqueCount = valid,
        matchedEcdictCount = 0,
        newWordCount = valid,
        duplicateCount = 0,
        invalidCount = 0,
    )

    @Test
    fun validate_ordersContentErrorsBeforeName() {
        assertEquals(ImportValidationError.NO_INPUT, ImportRules.validate("书", null))
        assertEquals(ImportValidationError.NO_VALID_WORDS, ImportRules.validate("", preview(0)))
        assertEquals(ImportValidationError.EXCEEDS_LIMIT, ImportRules.validate("", preview(5001)))
        assertEquals(ImportValidationError.NAME_BLANK, ImportRules.validate("   ", preview(10)))
        assertNull(ImportRules.validate("我的词书", preview(10)))
        assertNull(ImportRules.validate("我的词书", preview(ImportRules.MAX_WORDS)))
    }

    @Test
    fun limitsAndMessages() {
        assertEquals(5000, ImportRules.MAX_WORDS)
        assertTrue(ImportRules.message(ImportValidationError.EXCEEDS_LIMIT, 5001).contains("5000"))
        assertTrue(ImportRules.message(ImportValidationError.NAME_BLANK).contains("名称"))
        assertTrue(ImportRules.message(ImportValidationError.NO_VALID_WORDS).contains("有效"))
        assertTrue(ImportRules.message(ImportValidationError.NO_INPUT).contains("选择文件"))
    }

    @Test
    fun recognizedPercentRoundsAndClamps() {
        assertEquals(50, ImportRules.recognizedPercent(0.5f))
        assertEquals(33, ImportRules.recognizedPercent(1f / 3f))
        assertEquals(100, ImportRules.recognizedPercent(1f))
        assertEquals(0, ImportRules.recognizedPercent(0f))
    }

    @Test
    fun suggestBookNameFromFileName() {
        assertEquals("words-2026_12_20-default", ImportRules.suggestBookName("words-2026_12_20-default.csv"))
        assertEquals("不背单词生词本", ImportRules.suggestBookName("C:\\Users\\me\\不背单词生词本.txt"))
        assertEquals("b", ImportRules.suggestBookName("C:/a/b.tsv"))
        assertEquals("archive.tar", ImportRules.suggestBookName("archive.tar.gz"))
        assertEquals("我的词书", ImportRules.suggestBookName(""))
        assertEquals("我的词书", ImportRules.suggestBookName("   .txt"))
        assertEquals(40, ImportRules.suggestBookName("x".repeat(80) + ".txt").length)
    }

    @Test
    fun importSourceFromFileNameAndNames() {
        assertEquals(ImportSource.CSV, ImportSource.fromFileName("a.CSV"))
        assertEquals(ImportSource.TSV, ImportSource.fromFileName("a.tsv"))
        assertEquals(ImportSource.TSV, ImportSource.fromFileName("a.tab"))
        assertEquals(ImportSource.TXT, ImportSource.fromFileName("a.txt"))
        assertEquals(ImportSource.TXT, ImportSource.fromFileName("noext"))
        assertEquals(ImportSource.PASTE, ImportSource.fromName("PASTE"))
        assertNull(ImportSource.fromName("XLSX"))
        assertTrue(ImportSource.PASTE == ImportSource.entries.first { !it.isFileSource })
    }
}
