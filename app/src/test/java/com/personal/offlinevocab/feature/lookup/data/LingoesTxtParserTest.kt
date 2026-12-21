package com.personal.offlinevocab.feature.lookup.data

import com.personal.offlinevocab.core.model.DictEntryDraft
import com.personal.offlinevocab.core.model.DictSourceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A11a 纯 JVM 单测：灵格斯 TXT 文件头、词条、坏行、统计与标记口径（合成样本）。 */
class LingoesTxtParserTest {

    private fun resourceBytes(path: String): ByteArray =
        checkNotNull(javaClass.getResourceAsStream(path)) { "missing test resource $path" }.use { it.readBytes() }

    private fun bom(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

    private val cleanDefinition =
        "adj. 好的；优良的<br /><b>n.</b> 好处，利益<br /><i>adv.</i> <font color=\"#CC0000\">well</font> 好地"

    @Test
    fun parse_syntheticCleanResourceSample() {
        val result = LingoesTxtParser.parse(resourceBytes("/feature/lookup/synthetic_lingoes_sample.txt"))

        assertEquals("合成样例词典", result.meta.title)
        assertEquals("A11a 合成样本（自撰内容，非真实词典）", result.meta.description)
        assertEquals("A11a Test Author", result.meta.author)
        assertEquals("sample@example.invalid", result.meta.email)
        assertEquals("https://example.invalid/sample", result.meta.website)
        assertEquals("Synthetic sample for tests only", result.meta.copyright)
        assertEquals(DictSourceKind.LINGOES_TXT, result.meta.kind)

        assertEquals(
            listOf(
                DictEntryDraft("good", listOf("well", "best"), cleanDefinition),
                DictEntryDraft("apple", listOf("apples"), "n. 苹果（合成释义）<br />a round fruit"),
                DictEntryDraft("cancel", emptyList(), "v. 取消；撤销<br /><b>cancel</b> a plan"),
            ),
            result.entries,
        )
        assertTrue(result.failures.isEmpty())

        val stats = result.stats
        assertEquals(21, stats.totalLines)
        assertEquals(13, stats.headerLineCount)
        assertEquals(8, stats.bodyLineCount)
        assertEquals(3, stats.parsedEntryCount)
        assertEquals(0, stats.failureCount)
        assertEquals(0, stats.skippedLineCount)
        assertEquals(3, stats.aliasCount)
        assertEquals(2, stats.entriesWithAliases)
        assertEquals(0, stats.duplicateHeadwordCount)
        assertEquals(12, stats.markup.supportedTagCount)
        assertEquals(0, stats.markup.unsupportedTagCount)
        assertEquals(0, stats.markup.malformedTagCount)
        assertEquals(0, stats.markup.unbalancedTagCount)
        assertTrue(stats.markup.unsupportedTags.isEmpty())

        val decoding = result.decoding
        assertNotNull(decoding)
        assertEquals(TextEncoding.UTF_8, decoding!!.encoding)
        assertFalse(decoding.hadBom)
        assertEquals(0, decoding.malformedByteCount)
        assertTrue(result.isImportable)
    }

    @Test
    fun parse_syntheticBadLinesResourceSample() {
        val result = LingoesTxtParser.parse(resourceBytes("/feature/lookup/synthetic_bad_lines_sample.txt"))

        assertEquals("坏行样例词典", result.meta.title)
        assertEquals("A11a", result.meta.author)
        assertEquals(
            listOf(
                DictEntryDraft("good", listOf("well"), "adj. 好的（有效词条）"),
                DictEntryDraft("cancel", emptyList(), "v. 取消（合成）"),
            ),
            result.entries,
        )
        assertEquals(2, result.failures.size)
        val first = result.failures[0]
        assertEquals(9, first.lineNumber)
        assertEquals(LingoesFailureCode.EMPTY_HEADWORD, first.code)
        assertEquals("|orphan-alias", first.linePreview)
        assertEquals(13, first.lineLength)
        assertTrue(first.reason.contains("主词"))
        val second = result.failures[1]
        assertEquals(12, second.lineNumber)
        assertEquals(LingoesFailureCode.EMPTY_DEFINITION, second.code)
        assertEquals("missing-def", second.linePreview)
        assertEquals(11, second.lineLength)
        assertTrue(second.reason.contains("解释"))

        val stats = result.stats
        assertEquals(15, stats.totalLines)
        assertEquals(5, stats.headerLineCount)
        assertEquals(10, stats.bodyLineCount)
        assertEquals(2, stats.parsedEntryCount)
        assertEquals(2, stats.failureCount)
        assertEquals(3, stats.skippedLineCount)
        assertEquals(1, stats.aliasCount)
        assertEquals(1, stats.entriesWithAliases)
        assertEquals(0, stats.duplicateHeadwordCount)
        assertEquals(LingoesMarkupSummary.EMPTY, stats.markup)
        assertTrue(result.isImportable)
    }

    @Test
    fun parse_emptyInput_returnsEmptyResultWithoutCrashing() {
        val fromText = LingoesTxtParser.parseText("")
        assertEquals("", fromText.meta.title)
        assertTrue(fromText.entries.isEmpty())
        assertTrue(fromText.failures.isEmpty())
        assertEquals(0, fromText.stats.totalLines)
        assertEquals(0, fromText.stats.headerLineCount)
        assertEquals(0, fromText.stats.bodyLineCount)
        assertEquals(0, fromText.stats.parsedEntryCount)
        assertNull(fromText.decoding)
        assertFalse(fromText.isImportable)

        val fromBytes = LingoesTxtParser.parse(ByteArray(0))
        assertEquals("", fromBytes.meta.title)
        assertTrue(fromBytes.entries.isEmpty())
        assertEquals(TextEncoding.UTF_8, fromBytes.decoding!!.encoding)
        assertFalse(fromBytes.isImportable)
    }

    @Test
    fun parse_headerOnlyFile_hasMetaButNoEntries() {
        val result = LingoesTxtParser.parseText("###Title\n只有文件头\n###Author\nMe\n")
        assertEquals("只有文件头", result.meta.title)
        assertEquals("Me", result.meta.author)
        assertTrue(result.entries.isEmpty())
        assertTrue(result.failures.isEmpty())
        assertEquals(4, result.stats.totalLines)
        assertEquals(4, result.stats.headerLineCount)
        assertEquals(0, result.stats.bodyLineCount)
        assertEquals(0, result.stats.parsedEntryCount)
        assertFalse(result.isImportable)
    }

    @Test
    fun parse_bodyWithoutHeader_parsesEntriesWithEmptyTitle() {
        val result = LingoesTxtParser.parseText("apple\n苹果\n")
        assertEquals("", result.meta.title)
        assertEquals(listOf(DictEntryDraft("apple", emptyList(), "苹果")), result.entries)
        assertEquals(0, result.stats.headerLineCount)
        assertEquals(2, result.stats.totalLines)
        assertEquals(2, result.stats.bodyLineCount)
        assertFalse(result.isImportable)
    }

    @Test
    fun parse_headerVariants_inlineUnknownAndMissingValuesTolerated() {
        val text = buildString {
            append("\n") // 第 1 行：前导空行
            append("###Title=行内标题\n") // 2
            append("###Description：全角冒号说明\n") // 3
            append("###Author\n") // 4：下一行是 ###Email → 作者为空
            append("###Email\n") // 5
            append("a@b.c\n") // 6
            append("###Website\n") // 7：下一行是 ###Copyright → 网站为空
            append("###Copyright\n") // 8
            append("MIT\n") // 9
            append("###Version\n") // 10：未知键
            append("1.2\n") // 11：作为未知键的值被消费，不泄漏进正文
            append("###Title\n") // 12：重复键，后者覆盖
            append("最终标题\n") // 13
            append("\n") // 14
            append("word\n") // 15
            append("def\n") // 16
        }
        val result = LingoesTxtParser.parseText(text)
        assertEquals("最终标题", result.meta.title)
        assertEquals("全角冒号说明", result.meta.description)
        assertEquals("", result.meta.author)
        assertEquals("a@b.c", result.meta.email)
        assertEquals("", result.meta.website)
        assertEquals("MIT", result.meta.copyright)
        assertEquals(listOf(DictEntryDraft("word", emptyList(), "def")), result.entries)
        assertEquals(16, result.stats.totalLines)
        assertEquals(14, result.stats.headerLineCount)
        assertEquals(2, result.stats.bodyLineCount)
        assertEquals(1, result.stats.parsedEntryCount)
        assertTrue(result.failures.isEmpty())
    }

    @Test
    fun parse_headerSpacingAndInlineSeparators() {
        val result = LingoesTxtParser.parseText(
            "### Title \n  Spaced Title  \n###Author :  Someone  \n###Website ＝ https://example.invalid\n" +
                "\nw\nd\n"
        )
        assertEquals("Spaced Title", result.meta.title)
        assertEquals("Someone", result.meta.author)
        assertEquals("https://example.invalid", result.meta.website)
        assertEquals("", result.meta.description)
        assertEquals(listOf(DictEntryDraft("w", emptyList(), "d")), result.entries)
        assertEquals(5, result.stats.headerLineCount)
    }

    @Test
    fun parse_mixedLineEndings_lfCrlfCrProduceSameResult() {
        val logical = listOf(
            "###Title", "换行测试", "###Author", "A11a", "",
            "good|well", "adj. 好的", "",
            "|bad", "坏词头", "",
            "cancel", "v. 取消",
        )
        fun build(eol: (Int) -> String): String = buildString {
            logical.forEachIndexed { index, line ->
                append(line)
                if (index < logical.lastIndex) append(eol(index))
            }
        }
        val lf = LingoesTxtParser.parseText(build { "\n" })
        val crlf = LingoesTxtParser.parseText(build { "\r\n" })
        val cr = LingoesTxtParser.parseText(build { "\r" })
        val mixed = LingoesTxtParser.parseText(
            build { if (it % 2 == 0) "\r\n" else "\r" }
        )
        for (result in listOf(lf, crlf, cr, mixed)) {
            assertEquals("换行测试", result.meta.title)
            assertEquals("A11a", result.meta.author)
            assertEquals(
                listOf(
                    DictEntryDraft("good", listOf("well"), "adj. 好的"),
                    DictEntryDraft("cancel", emptyList(), "v. 取消"),
                ),
                result.entries,
            )
            assertEquals(1, result.failures.size)
            assertEquals(9, result.failures.single().lineNumber)
            assertEquals(LingoesFailureCode.EMPTY_HEADWORD, result.failures.single().code)
            assertEquals(13, result.stats.totalLines)
            assertEquals(2, result.stats.skippedLineCount)
        }
        assertEquals(lf, crlf)
        assertEquals(lf, cr)
        assertEquals(lf, mixed)
    }

    @Test
    fun splitPhysicalLines_handlesTrailingNewlinesAndEmptyLines() {
        assertEquals(emptyList<String>(), LingoesTxtParser.splitPhysicalLines(""))
        assertEquals(listOf("a"), LingoesTxtParser.splitPhysicalLines("a\n"))
        assertEquals(listOf("a", ""), LingoesTxtParser.splitPhysicalLines("a\n\n"))
        assertEquals(listOf("a", "b", "c", "d"), LingoesTxtParser.splitPhysicalLines("a\r\nb\rc\nd"))
        assertEquals(listOf("", "a"), LingoesTxtParser.splitPhysicalLines("\na"))
        assertEquals(listOf("a", "b"), LingoesTxtParser.splitPhysicalLines("a\r\nb\r\n"))
    }

    @Test
    fun parse_headwordAndAliasRules() {
        val text = buildString {
            append("###Title\n别名规则\n\n")
            append(" good | well | | well | best \n释义 good\n\n")
            append("solo|\n释义 solo\n\n")
            append("solo2||\n释义 solo2\n\n")
            append("ice cream|icecream\nn. 冰淇淋（合成）\n\n")
            append("c++|cplusplus\nn. C++（合成）\n")
        }
        val result = LingoesTxtParser.parseText(text)
        assertEquals(
            listOf(
                DictEntryDraft("good", listOf("well", "best"), "释义 good"),
                DictEntryDraft("solo", emptyList(), "释义 solo"),
                DictEntryDraft("solo2", emptyList(), "释义 solo2"),
                DictEntryDraft("ice cream", listOf("icecream"), "n. 冰淇淋（合成）"),
                DictEntryDraft("c++", listOf("cplusplus"), "n. C++（合成）"),
            ),
            result.entries,
        )
        assertEquals(4, result.stats.aliasCount)
        assertEquals(3, result.stats.entriesWithAliases)
        assertTrue(result.failures.isEmpty())
    }

    @Test
    fun parse_definitionPreservesMarkupAndPipeVerbatim() {
        val rawDef = "  <b>粗体</b> | <i>斜体</i><br />第二行 <font color=\"red\">红</font>  "
        val result = LingoesTxtParser.parseText("###Title\n标记\n\nword\n$rawDef\n")
        assertEquals(
            listOf(DictEntryDraft("word", emptyList(), "<b>粗体</b> | <i>斜体</i><br />第二行 <font color=\"red\">红</font>")),
            result.entries,
        )
        // 受支持标记原样保留，只统计不改写。
        assertEquals(7, result.stats.markup.supportedTagCount)
        assertEquals(0, result.stats.markup.unsupportedTagCount)
        assertEquals(0, result.stats.markup.unbalancedTagCount)
    }

    @Test
    fun parse_missingBlankSeparatorsAndExtraBlanksAreRecovered() {
        val compact = LingoesTxtParser.parseText("###Title\n紧凑\n\na\nA\nb\nB\nc\nC\n")
        assertEquals(
            listOf(
                DictEntryDraft("a", emptyList(), "A"),
                DictEntryDraft("b", emptyList(), "B"),
                DictEntryDraft("c", emptyList(), "C"),
            ),
            compact.entries,
        )
        assertTrue(compact.failures.isEmpty())
        assertEquals(3, compact.stats.parsedEntryCount)

        val spaced = LingoesTxtParser.parseText("###Title\n多空行\n\na\nA\n\n\nb\nB\n\n\n")
        assertEquals(
            listOf(DictEntryDraft("a", emptyList(), "A"), DictEntryDraft("b", emptyList(), "B")),
            spaced.entries,
        )
        assertTrue(spaced.failures.isEmpty())
    }

    @Test
    fun parse_badLinesSkippedWithAccurateFailureReport() {
        val text = buildString {
            append("###Title\n坏行测试\n\n") // 1-3
            append("ok1\n释义一\n") // 4-5
            append("|x|y\n坏定义\n") // 6-7：空词头
            append("ok2\n释义二\n") // 8-9
            append("\n") // 10
            append("only-head\n") // 11：空解释（下一行为空）
            append("\n") // 12
            append("ws-def-head\n") // 13：空解释（下一行为空白行）
            append("   \n") // 14
            append("ok3\n释义三\n") // 15-16
            append("tail-head") // 17：文件末尾缺少解释行
        }
        val result = LingoesTxtParser.parseText(text)
        assertEquals(
            listOf(
                DictEntryDraft("ok1", emptyList(), "释义一"),
                DictEntryDraft("ok2", emptyList(), "释义二"),
                DictEntryDraft("ok3", emptyList(), "释义三"),
            ),
            result.entries,
        )
        assertEquals(
            listOf(
                Triple(6, LingoesFailureCode.EMPTY_HEADWORD, "|x|y"),
                Triple(11, LingoesFailureCode.EMPTY_DEFINITION, "only-head"),
                Triple(13, LingoesFailureCode.EMPTY_DEFINITION, "ws-def-head"),
                Triple(17, LingoesFailureCode.EMPTY_DEFINITION, "tail-head"),
            ),
            result.failures.map { Triple(it.lineNumber, it.code, it.linePreview) },
        )
        assertEquals(listOf(4, 9, 11, 9), result.failures.map { it.lineLength })
        assertTrue(result.failures.all { it.reason.isNotBlank() })
        assertEquals(17, result.stats.totalLines)
        assertEquals(3, result.stats.headerLineCount)
        assertEquals(14, result.stats.bodyLineCount)
        assertEquals(3, result.stats.parsedEntryCount)
        assertEquals(4, result.stats.failureCount)
        assertEquals(5, result.stats.skippedLineCount)
        assertTrue(result.isImportable)
    }

    @Test
    fun parse_allBadLines_returnsEmptyEntriesAndAllFailures() {
        val result = LingoesTxtParser.parseText("###Title\n全坏\n\n|a\n解释\n\n|b| |\n解释\n\nno-def")
        assertEquals("全坏", result.meta.title)
        assertTrue(result.entries.isEmpty())
        assertEquals(3, result.failures.size)
        assertEquals(
            listOf(LingoesFailureCode.EMPTY_HEADWORD, LingoesFailureCode.EMPTY_HEADWORD, LingoesFailureCode.EMPTY_DEFINITION),
            result.failures.map { it.code },
        )
        assertEquals(0, result.stats.parsedEntryCount)
        assertEquals(5, result.stats.skippedLineCount)
        assertFalse(result.isImportable)
    }

    @Test
    fun parse_failurePreviewTruncatesHugeLine() {
        val hugeHeadwordLine = "|" + "x".repeat(5000)
        val result = LingoesTxtParser.parseText("###Title\n巨大坏行\n\n$hugeHeadwordLine")
        val failure = result.failures.single()
        assertEquals(4, failure.lineNumber)
        assertEquals(LingoesFailureCode.EMPTY_HEADWORD, failure.code)
        assertEquals(5001, failure.lineLength)
        assertEquals(81, failure.linePreview.length)
        assertEquals(hugeHeadwordLine.take(80) + "…", failure.linePreview)
        assertTrue(result.entries.isEmpty())
    }

    @Test
    fun parse_duplicateHeadwordsKeptAndCounted() {
        val result = LingoesTxtParser.parseText(
            "###Title\n重复词头\n\nWord\n释义一\n\nword\n释义二\n\nWORD\n释义三\n"
        )
        assertEquals(
            listOf(
                DictEntryDraft("Word", emptyList(), "释义一"),
                DictEntryDraft("word", emptyList(), "释义二"),
                DictEntryDraft("WORD", emptyList(), "释义三"),
            ),
            result.entries,
        )
        assertEquals(2, result.stats.duplicateHeadwordCount)
        assertEquals(3, result.stats.parsedEntryCount)
    }

    @Test
    fun parse_markupDiagnosticsAccumulatedAcrossEntries() {
        val text = buildString {
            append("###Title\n标记诊断\n\n")
            append("m1\na<br>b<br/>c<BR />d<b>bold</b><i>it</i><font color=\"#00f\">blue</font>\n\n")
            append("m2\n<u>下划线</u><span>x</span>\n\n")
            append("m3\na < b and <3 and x < y\n\n")
            append("m4\nopen <b not closed\n\n")
            append("m5\n<b>bold</b></i>\n\n")
            append("m6\n<i>unclosed\n")
        }
        val result = LingoesTxtParser.parseText(text)
        assertEquals(6, result.entries.size)
        assertEquals(
            listOf(
                "a<br>b<br/>c<BR />d<b>bold</b><i>it</i><font color=\"#00f\">blue</font>",
                "<u>下划线</u><span>x</span>",
                "a < b and <3 and x < y",
                "open <b not closed",
                "<b>bold</b></i>",
                "<i>unclosed",
            ),
            result.entries.map { it.definition },
        )
        val markup = result.stats.markup
        assertEquals(15, markup.supportedTagCount)
        assertEquals(2, markup.unsupportedTagCount)
        assertEquals(mapOf("span" to 2), markup.unsupportedTags)
        assertEquals(1, markup.malformedTagCount)
        assertEquals(listOf("<b not closed"), markup.malformedSamples)
        assertEquals(2, markup.unbalancedTagCount)
        assertTrue(result.failures.isEmpty())
    }

    @Test
    fun parse_bytesEncodings_produceEquivalentResultsWithDecodingInfo() {
        val text = "###Title\n编码等价测试\n###Author\nA11a\n\n" +
            "good|well|best\nadj. 好的<br /><b>n.</b> 好处\n\ncancel\nv. 取消\n"
        val utf8Bom = bom(0xEF, 0xBB, 0xBF) + text.toByteArray(Charsets.UTF_8)
        val utf16leBom = bom(0xFF, 0xFE) + text.toByteArray(Charsets.UTF_16LE)
        val utf16beBom = bom(0xFE, 0xFF) + text.toByteArray(Charsets.UTF_16BE)
        val utf16leNoBom = text.toByteArray(Charsets.UTF_16LE)
        val utf16beNoBom = text.toByteArray(Charsets.UTF_16BE)

        val cases = listOf(
            utf8Bom to TextEncoding.UTF_8_BOM,
            utf16leBom to TextEncoding.UTF_16_LE_BOM,
            utf16beBom to TextEncoding.UTF_16_BE_BOM,
            utf16leNoBom to TextEncoding.UTF_16_LE,
            utf16beNoBom to TextEncoding.UTF_16_BE,
        )
        val baseline = LingoesTxtParser.parseText(text)
        assertEquals(2, baseline.entries.size)
        assertEquals(2, baseline.stats.aliasCount)
        assertEquals(3, baseline.stats.markup.supportedTagCount)
        for ((bytes, expectedEncoding) in cases) {
            val result = LingoesTxtParser.parse(bytes)
            assertEquals(expectedEncoding, result.decoding!!.encoding)
            assertEquals(expectedEncoding.hasBom, result.decoding!!.hadBom)
            assertEquals(0, result.decoding!!.malformedByteCount)
            assertEquals(baseline.meta, result.meta)
            assertEquals(baseline.entries, result.entries)
            assertEquals(baseline.failures, result.failures)
            assertEquals(baseline.stats, result.stats)
        }
    }

    @Test
    fun parse_bytesMalformedTolerated_keepsValidEntriesAndCountsReplacement() {
        val prefix = "###Title\n容错\n\nword\nadj. 好".toByteArray(Charsets.UTF_8)
        val bytes = prefix + byteArrayOf(0xFF.toByte()) + "的\n".toByteArray(Charsets.UTF_8)
        val result = LingoesTxtParser.parse(bytes)
        assertEquals("容错", result.meta.title)
        assertEquals("adj. 好\uFFFD的", result.entries.single().definition)
        assertEquals(1, result.decoding!!.malformedByteCount)
        assertTrue(result.decoding!!.hadMalformedBytes)
        assertEquals(TextEncoding.UTF_8, result.decoding!!.encoding)
    }

    @Test
    fun parse_inlineHeaderWithEmptyValues_doesNotSwallowBodyFirstLine() {
        // 真实样本 004-bar / 100-en-fa / myaamia 的形态：文件头是行内 `###Key: value`，
        // 末项值为空（"###Copyright: " 行尾仅有分隔冒号）且文件头后没有空行，正文首行紧跟其后。
        val text = "###Title: 行内空值\n###Description: \n###Author: \n###Email: \n###Website: \n###Copyright: \n" +
            "first\n释义一\n\nsecond|alias\n释义二\n"
        val result = LingoesTxtParser.parseText(text)
        assertEquals("行内空值", result.meta.title)
        assertEquals("", result.meta.description)
        assertEquals("", result.meta.copyright)
        assertEquals(
            listOf(
                DictEntryDraft("first", emptyList(), "释义一"),
                DictEntryDraft("second", listOf("alias"), "释义二"),
            ),
            result.entries,
        )
        assertTrue(result.failures.isEmpty())
        assertEquals(6, result.stats.headerLineCount)
        assertEquals(5, result.stats.bodyLineCount)
        assertEquals(2, result.stats.parsedEntryCount)
        assertEquals(0, result.stats.skippedLineCount)
    }

    @Test
    fun parse_inlineHeaderValueKeepsColonsAndMarkup() {
        val text = "###Title: Sample: Aryanpour (2021) (en-fa, fa-en)\n" +
            "###Copyright: Licensed under <a href=\"https://example.invalid\">CC BY-SA 3.0</a>\n" +
            "\nw\nd\n"
        val result = LingoesTxtParser.parseText(text)
        // 只按第一个冒号切分：值内部的冒号、括号与标记原样保留。
        assertEquals("Sample: Aryanpour (2021) (en-fa, fa-en)", result.meta.title)
        assertEquals("Licensed under <a href=\"https://example.invalid\">CC BY-SA 3.0</a>", result.meta.copyright)
        assertEquals(listOf(DictEntryDraft("w", emptyList(), "d")), result.entries)
    }

    @Test
    fun parse_headwordEscapes_unescapeBarAndBackslash() {
        // 与真实样本 004-bar 一致的 pyglossary 转义约定：`\|` → `|`、`\\` → `\`；
        // 其它反斜杠组合与末尾孤立 `\` 原样保留。
        val text = "###Title: 转义\n\na\\|b|c\npos1\n\na\\\\\\|a|b|c\npos2\n\nx\\y|z\\\npos3\n"
        val result = LingoesTxtParser.parseText(text)
        assertEquals(
            listOf(
                DictEntryDraft("a|b", listOf("c"), "pos1"),
                DictEntryDraft("a\\|a", listOf("b", "c"), "pos2"),
                DictEntryDraft("x\\y", listOf("z\\"), "pos3"),
            ),
            result.entries,
        )
        assertTrue(result.failures.isEmpty())
        assertEquals(4, result.stats.aliasCount)
        assertEquals(3, result.stats.entriesWithAliases)
    }

    @Test
    fun parse_forcedEncoding_appliedAndReported() {
        val text = "###Title\n强制\n\nword\ndef\n"
        val utf16leBom = bom(0xFF, 0xFE) + text.toByteArray(Charsets.UTF_16LE)
        val result = LingoesTxtParser.parse(utf16leBom, forcedEncoding = TextEncoding.UTF_16_LE)
        assertEquals("强制", result.meta.title)
        assertEquals("word", result.entries.single().headword)
        assertEquals(TextEncoding.UTF_16_LE_BOM, result.decoding!!.encoding)
        assertTrue(result.decoding!!.hadBom)
    }
}
