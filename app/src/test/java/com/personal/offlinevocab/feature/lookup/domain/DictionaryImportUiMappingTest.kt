package com.personal.offlinevocab.feature.lookup.domain

import com.personal.offlinevocab.core.model.DictSource
import com.personal.offlinevocab.core.model.DuplicateDictPolicy
import com.personal.offlinevocab.feature.lookup.data.DuplicateImportDecision
import com.personal.offlinevocab.feature.lookup.data.ExtensionDictImportOutcome
import com.personal.offlinevocab.feature.lookup.data.ExtensionDictionaryPreview
import com.personal.offlinevocab.feature.lookup.data.ExtensionImportRejection
import com.personal.offlinevocab.feature.lookup.data.ExtensionImportStatus
import com.personal.offlinevocab.feature.lookup.data.LingoesMarkupSummary
import com.personal.offlinevocab.feature.lookup.data.LingoesParseStats
import com.personal.offlinevocab.feature.lookup.data.LingoesTxtParser
import com.personal.offlinevocab.feature.lookup.data.TextEncoding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** A11b 纯 JVM 单测：导入预览/结果/重复导入决策的 UI 状态映射。 */
class DictionaryImportUiMappingTest {

    private val shanghai = ZoneId.of("Asia/Shanghai")
    private val utc = ZoneId.of("UTC")

    private fun previewOf(
        text: String,
        duplicate: DictSource? = null,
        rejectionOverride: ExtensionImportRejection? = null,
        at: Long = LOOKUP_T0,
    ): ExtensionDictionaryPreview {
        val parse = LingoesTxtParser.parseText(text)
        val rejection = rejectionOverride ?: when {
            parse.meta.title.trim().isEmpty() -> ExtensionImportRejection.MISSING_TITLE
            parse.entries.isEmpty() -> ExtensionImportRejection.NO_VALID_ENTRIES
            else -> null
        }
        return ExtensionDictionaryPreview(parse = parse, duplicateOf = duplicate, rejection = rejection, previewedAt = at)
    }

    private fun previewOfBytes(bytes: ByteArray, forcedEncoding: TextEncoding? = null, at: Long = LOOKUP_T0): ExtensionDictionaryPreview {
        val parse = LingoesTxtParser.parse(bytes, forcedEncoding)
        val rejection = when {
            parse.meta.title.trim().isEmpty() -> ExtensionImportRejection.MISSING_TITLE
            parse.entries.isEmpty() -> ExtensionImportRejection.NO_VALID_ENTRIES
            else -> null
        }
        return ExtensionDictionaryPreview(parse, null, rejection, at)
    }

    @Test
    fun describeDuplicateDecision_coversAllThreeDecisions() {
        assertEquals("将作为新词典导入", describeDuplicateDecision(DuplicateImportDecision.IMPORT_NEW))
        assertEquals("将作为新词典导入", describeDuplicateDecision(DuplicateImportDecision.IMPORT_NEW, "词典", 3))
        assertEquals(
            "将跳过导入，保留现有词典《词典》（现有 3 条词条）",
            describeDuplicateDecision(DuplicateImportDecision.SKIP_EXISTING, "词典", 3),
        )
        assertEquals(
            "将跳过导入，保留现有词典",
            describeDuplicateDecision(DuplicateImportDecision.SKIP_EXISTING, null, null),
        )
        assertEquals(
            "将覆盖同名旧词典《词典》（现有 3 条词条）：删除旧词典及其词条后重新导入",
            describeDuplicateDecision(DuplicateImportDecision.OVERWRITE_EXISTING, "词典", 3),
        )
        assertEquals(
            "将覆盖同名旧词典：删除旧词典及其词条后重新导入",
            describeDuplicateDecision(DuplicateImportDecision.OVERWRITE_EXISTING),
        )
    }

    @Test
    fun mapPreview_textPreview_mapsMetaFailuresStatsAndDecisionLabels() {
        val text = buildString {
            append("###Title: 测试词典\n")
            append("###Description: <b>描述</b>内容\n")
            append("###Author: 作者甲\n")
            append("###Email: a@example.invalid\n")
            append("###Website: https://example.invalid\n")
            append("###Copyright: 见 <a href=\"https://example.invalid/license\">许可链接</a>。\n")
            append("\n")
            append("good|well\n")
            append("adj. 好的<br/><b>n.</b> 好处\n")
            append("\n")
            append("|orphan\n")
            append("空词头行\n")
            append("\n")
            append("apple\n")
            append("n. 苹果\n")
        }
        val ui = mapDictionaryImportPreview(previewOf(text), shanghai)

        assertEquals("测试词典", ui.title)
        assertEquals("描述内容", ui.description)
        assertEquals("作者甲", ui.author)
        assertEquals("a@example.invalid", ui.email)
        assertEquals("https://example.invalid", ui.website)
        assertEquals("见 许可链接。", ui.copyright)
        assertFalse(ui.copyright.contains("<"))
        assertEquals(2, ui.entryCount)
        assertEquals(1, ui.failureCount)
        assertEquals(1, ui.failures.size)
        val failure = ui.failures.single()
        assertEquals(11, failure.lineNumber)
        assertEquals("空词头", failure.codeLabel)
        assertTrue(failure.reason.isNotBlank())
        assertEquals("|orphan", failure.linePreview)
        assertEquals(7, failure.lineLength)
        assertTrue(failure.summary.startsWith("第11行 · 空词头 · "))
        assertTrue(failure.summary.endsWith("· |orphan（长度 7）"))

        assertEquals(2, ui.stats.parsedEntryCount)
        assertEquals(1, ui.stats.failureCount)
        assertEquals(2, ui.stats.skippedLineCount)
        assertEquals(1, ui.stats.aliasCount)
        assertEquals(1, ui.stats.entriesWithAliases)
        assertTrue(ui.stats.displayLines.any { it.startsWith("总行数：") })
        assertTrue(ui.stats.displayLines.any { it.contains("有效词条：2") })
        assertFalse(ui.hasDecodingInfo)
        assertEquals("未检测（文本预览）", ui.encodingLabel)
        assertEquals(0, ui.malformedByteCount)
        assertFalse(ui.hadMalformedBytes)

        assertNull(ui.duplicateTitle)
        assertFalse(ui.hasDuplicateTitle)
        assertNull(ui.rejectionMessage)
        assertTrue(ui.importable)
        assertEquals("将作为新词典导入", ui.decisionSkipLabel)
        assertEquals("将作为新词典导入", ui.decisionOverwriteLabel)
        assertEquals("将作为新词典导入", ui.decisionLabel(DuplicateDictPolicy.SKIP))
        assertEquals("将作为新词典导入", ui.decisionLabel(DuplicateDictPolicy.OVERWRITE))
        assertEquals("2026-12-20 10:00", ui.previewedAtLabel)

        val utcUi = mapDictionaryImportPreview(previewOf(text), utc)
        assertEquals("2026-12-20 02:00", utcUi.previewedAtLabel)
    }

    @Test
    fun mapPreview_bytesPreview_includesDecodingStatsAndMarkupSummary() {
        val ui = mapDictionaryImportPreview(previewOfBytes(syntheticSampleBytes()), shanghai)
        assertEquals("合成样例词典", ui.title)
        assertEquals("A11a 合成样本（自撰内容，非真实词典）", ui.description)
        assertEquals("A11a Test Author", ui.author)
        assertEquals("sample@example.invalid", ui.email)
        assertEquals("https://example.invalid/sample", ui.website)
        assertEquals("Synthetic sample for tests only", ui.copyright)
        assertEquals(3, ui.entryCount)
        assertEquals(0, ui.failureCount)
        assertTrue(ui.hasDecodingInfo)
        assertEquals("UTF-8", ui.encodingLabel)
        assertFalse(ui.hadBom)
        assertEquals(0, ui.malformedByteCount)
        assertEquals(3, ui.stats.parsedEntryCount)
        assertEquals(3, ui.stats.aliasCount)
        assertEquals(2, ui.stats.entriesWithAliases)
        assertTrue(ui.stats.markupSupportedTagCount > 0)
        assertTrue(ui.stats.displayLines.any { it.startsWith("标记：受支持 ") })
    }

    @Test
    fun mapPreview_malformedBytes_areCountedAndExposed() {
        val header = "###Title: 坏字节\n\nword\nA".toByteArray(Charsets.UTF_8)
        val tail = "B\n".toByteArray(Charsets.UTF_8)
        val bytes = header + byteArrayOf(0xFF.toByte()) + tail
        val ui = mapDictionaryImportPreview(previewOfBytes(bytes), shanghai)
        assertTrue(ui.hasDecodingInfo)
        assertEquals("UTF-8", ui.encodingLabel)
        assertEquals(1, ui.malformedByteCount)
        assertTrue(ui.hadMalformedBytes)
        assertTrue(ui.importable)
        val decodingLine = ui.let { p ->
            // 与 UI 展示一致的编码说明片段（异常字节计数）。
            "${p.encodingLabel} · ${p.malformedByteCount}"
        }
        assertEquals("UTF-8 · 1", decodingLine)
    }

    @Test
    fun mapPreview_utf16BomBytes_reportBomEncoding() {
        val ui = mapDictionaryImportPreview(previewOfBytes(officialDemoUtf16LeBomBytes()), shanghai)
        assertEquals("Lingoes English Dictionary", ui.title)
        assertEquals(4, ui.entryCount)
        assertEquals("UTF-16LE (BOM)", ui.encodingLabel)
        assertTrue(ui.hadBom)
        assertEquals(0, ui.malformedByteCount)
    }

    @Test
    fun mapPreview_duplicateTitle_exposesSkipAndOverwriteDecisionLabels() {
        val duplicate = DictSource(
            id = 7L,
            title = "合成样例词典",
            entryCount = 9,
            copyright = "<i>旧版权</i>",
        )
        val text = String(syntheticSampleBytes(), Charsets.UTF_8)
        val ui = mapDictionaryImportPreview(previewOf(text, duplicate = duplicate), shanghai)
        assertTrue(ui.hasDuplicateTitle)
        assertEquals("合成样例词典", ui.duplicateTitle)
        assertEquals(9, ui.duplicateEntryCount)
        assertEquals("旧版权", ui.duplicateCopyright)
        assertTrue(ui.importable)
        assertTrue(ui.decisionSkipLabel.contains("将跳过导入"))
        assertTrue(ui.decisionSkipLabel.contains("旧词典") || ui.decisionSkipLabel.contains("合成样例词典"))
        assertTrue(ui.decisionSkipLabel.contains("9 条词条"))
        assertTrue(ui.decisionOverwriteLabel.contains("将覆盖同名旧词典《合成样例词典》"))
        assertTrue(ui.decisionOverwriteLabel.contains("删除旧词典及其词条后重新导入"))
        assertEquals(ui.decisionSkipLabel, ui.decisionLabel(DuplicateDictPolicy.SKIP))
        assertEquals(ui.decisionOverwriteLabel, ui.decisionLabel(DuplicateDictPolicy.OVERWRITE))
    }

    @Test
    fun mapPreview_rejections_missingTitleAndNoValidEntries() {
        val empty = mapDictionaryImportPreview(previewOf(""), shanghai)
        assertFalse(empty.importable)
        assertEquals(ExtensionImportRejection.MISSING_TITLE.message, empty.rejectionMessage)
        assertEquals("", empty.title)
        assertEquals(0, empty.entryCount)

        val headerOnly = mapDictionaryImportPreview(previewOf("###Title: 只有标题\n###Author: 某\n\n"), shanghai)
        assertFalse(headerOnly.importable)
        assertEquals(ExtensionImportRejection.NO_VALID_ENTRIES.message, headerOnly.rejectionMessage)
        assertEquals("只有标题", headerOnly.title)
        assertEquals(0, headerOnly.entryCount)

        val allBad = mapDictionaryImportPreview(previewOf("###Title: 全坏\n\n|a\n释义\n\nmissing\n"), shanghai)
        assertFalse(allBad.importable)
        assertEquals(ExtensionImportRejection.NO_VALID_ENTRIES.message, allBad.rejectionMessage)
        assertEquals(0, allBad.entryCount)
        assertEquals(2, allBad.failureCount)
        assertEquals(2, allBad.failures.size)
    }

    @Test
    fun mapStats_formatsUnsupportedTagSummary() {
        val stats = LingoesParseStats(
            totalLines = 10,
            headerLineCount = 2,
            bodyLineCount = 8,
            parsedEntryCount = 3,
            failureCount = 1,
            skippedLineCount = 2,
            aliasCount = 4,
            entriesWithAliases = 2,
            duplicateHeadwordCount = 1,
            markup = LingoesMarkupSummary(
                supportedTagCount = 5,
                unsupportedTagCount = 7,
                unsupportedTags = linkedMapOf("div" to 2, "li" to 5),
                malformedTagCount = 1,
                unbalancedTagCount = 1,
                malformedSamples = listOf("<b"),
            ),
        )
        val ui = mapImportStats(stats)
        assertEquals("div×2, li×5", ui.markupUnsupportedTagsLabel)
        assertEquals(3, ui.parsedEntryCount)
        assertEquals(
            "标记：受支持 5 / 未支持 7 / 畸形 1 / 不配对 1",
            ui.displayLines.first { it.startsWith("标记：") },
        )
        assertEquals("未支持标记：div×2, li×5", ui.displayLines.last())
        assertEquals(7, ui.displayLines.size)
    }

    @Test
    fun mapOutcome_importedNew_mapsMessageCountsAndTime() {
        val parse = LingoesTxtParser.parseText("###Title: 新词典\n\nword\n释义\n\nword2\n释义2\n")
        val outcome = ExtensionDictImportOutcome(
            status = ExtensionImportStatus.IMPORTED,
            title = "新词典",
            sourceId = 1L,
            entryCount = 2,
            parse = parse,
            finishedAt = LOOKUP_T0,
        )
        val ui = mapDictionaryImportOutcome(outcome, shanghai)
        assertTrue(ui.imported)
        assertFalse(ui.skipped)
        assertFalse(ui.rejected)
        assertEquals("导入成功", ui.statusLabel)
        assertTrue(ui.message.contains("已导入《新词典》"))
        assertTrue(ui.message.contains("共 2 条词条"))
        assertFalse(ui.message.contains("跳过"))
        assertEquals(2, ui.entryCount)
        assertNull(ui.replacedEntryCount)
        assertEquals(0, ui.failureCount)
        assertNull(ui.reason)
        assertTrue(ui.failures.isEmpty())
        assertEquals("2026-12-20 10:00", ui.finishedAtLabel)
        assertEquals("2026-12-20 02:00", mapDictionaryImportOutcome(outcome, utc).finishedAtLabel)
    }

    @Test
    fun mapOutcome_importedOverwriteWithFailures_mentionsReplacedAndSkippedLines() {
        val parse = LingoesTxtParser.parse(badLinesSampleBytes())
        val outcome = ExtensionDictImportOutcome(
            status = ExtensionImportStatus.IMPORTED,
            title = "坏行样例词典",
            sourceId = 8L,
            entryCount = 2,
            duplicatePolicy = DuplicateDictPolicy.OVERWRITE,
            replacedEntryCount = 5,
            parse = parse,
            finishedAt = LOOKUP_T0,
        )
        val ui = mapDictionaryImportOutcome(outcome, shanghai)
        assertEquals("导入成功", ui.statusLabel)
        assertTrue(ui.message.contains("已覆盖导入《坏行样例词典》"))
        assertTrue(ui.message.contains("写入 2 条词条"))
        assertTrue(ui.message.contains("替换旧词典 5 条词条"))
        assertTrue(ui.message.contains("跳过 2 行无法解析的内容"))
        assertEquals(5, ui.replacedEntryCount)
        assertEquals(2, ui.failureCount)
        assertEquals(2, ui.failures.size)
        assertEquals(9, ui.failures[0].lineNumber)
        assertEquals(12, ui.failures[1].lineNumber)
    }

    @Test
    fun mapOutcome_skippedDuplicate_keepsExistingCountsAndReason() {
        val parse = LingoesTxtParser.parse(syntheticSampleBytes())
        val outcome = ExtensionDictImportOutcome(
            status = ExtensionImportStatus.SKIPPED_DUPLICATE,
            title = "合成样例词典",
            sourceId = 3L,
            entryCount = 3,
            duplicatePolicy = DuplicateDictPolicy.SKIP,
            reason = "同名词典已存在，已跳过",
            parse = parse,
            finishedAt = LOOKUP_T0,
        )
        val ui = mapDictionaryImportOutcome(outcome, shanghai)
        assertTrue(ui.skipped)
        assertEquals("已跳过（同名）", ui.statusLabel)
        assertEquals("已跳过同名《合成样例词典》：保留现有词典（3 条词条）；同名词典已存在，已跳过", ui.message)
        assertEquals(3, ui.entryCount)
        assertNull(ui.replacedEntryCount)
        assertEquals("同名词典已存在，已跳过", ui.reason)
    }

    @Test
    fun mapOutcome_rejected_usesRejectionMessageOrReason() {
        val parse = LingoesTxtParser.parseText("")
        val rejected = ExtensionDictImportOutcome(
            status = ExtensionImportStatus.REJECTED,
            title = "",
            rejection = ExtensionImportRejection.MISSING_TITLE,
            reason = ExtensionImportRejection.MISSING_TITLE.message,
            parse = parse,
            finishedAt = LOOKUP_T0,
        )
        val ui = mapDictionaryImportOutcome(rejected, shanghai)
        assertTrue(ui.rejected)
        assertEquals("未导入（已拒绝）", ui.statusLabel)
        assertEquals(ExtensionImportRejection.MISSING_TITLE.message, ui.message)
        assertEquals(0, ui.entryCount)
        assertNull(ui.replacedEntryCount)

        val fallbackReason = ExtensionDictImportOutcome(
            status = ExtensionImportStatus.REJECTED,
            title = "T",
            reason = "仓库拒绝原因",
            parse = parse,
            finishedAt = LOOKUP_T0,
        )
        assertEquals("仓库拒绝原因", mapDictionaryImportOutcome(fallbackReason, shanghai).message)
        val bare = ExtensionDictImportOutcome(
            status = ExtensionImportStatus.REJECTED,
            title = "T",
            parse = parse,
            finishedAt = LOOKUP_T0,
        )
        assertEquals("导入未写入", mapDictionaryImportOutcome(bare, shanghai).message)
    }
}
