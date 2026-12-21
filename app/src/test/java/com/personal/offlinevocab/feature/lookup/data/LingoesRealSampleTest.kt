package com.personal.offlinevocab.feature.lookup.data

import com.personal.offlinevocab.core.model.DictEntryDraft
import com.personal.offlinevocab.core.model.DictSourceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

/**
 * A11a 纯 JVM 单测：用真实灵格斯 LDF/TXT 源格式样本复验解析器。
 *
 * 样本来源、许可证、大小与 SHA-256 登记在
 * `app/src/test/resources/feature/lookup/real/README.md`；样本仅作测试资源，不进 APK。
 * 其中 4 份为仓库原始文件（UTF-8 无 BOM、LF）；`real/derived/` 下 3 份为对原始样本做
 * 编码/换行转码得到的衍生样本（仅用于核实 UTF-16/UTF-8 BOM/CRLF 解码路径，不是野外原件）。
 */
class LingoesRealSampleTest {

    private fun resourceBytes(path: String): ByteArray =
        checkNotNull(javaClass.getResourceAsStream(path)) { "missing test resource $path" }.use { it.readBytes() }

    private fun parse(path: String): LingoesParseResult = LingoesTxtParser.parse(resourceBytes(path))

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private val registry = mapOf(
        "/feature/lookup/real/lingoes-official-demo.ldf" to "0284b24ff8b9c6264c0e6e3bada6c53ca4cd669124cbf384ce20e4cd4ddcbed0",
        "/feature/lookup/real/pyglossary-004-bar-escapes.ldf" to "f8a49a20fe755b95fdfd177adcb3779b2a636ea0855b97618c5f30091df7d7f2",
        "/feature/lookup/real/myaamia-dictionary.ldf" to "eb7feab0fa3e921b12d82d10ac54669aab8d713d2e0046e3d59c4448b1f98668",
        "/feature/lookup/real/pyglossary-100-en-fa.ldf" to "6eb10ee2ee7029619195bee468a0804ea7c73721cd5544720d07d50f02e087e6",
        "/feature/lookup/real/derived/lingoes-official-demo.utf16le-bom.ldf" to "8f7a0e6cf709d727e47019f7f089d5f474b976ef50e83eb327315fccd820ddb2",
        "/feature/lookup/real/derived/lingoes-official-demo.utf8-bom-crlf.ldf" to "b3234a319b1b8c65e459400f7e41ebe9ce32a6d9ed81ae30a7a77d1d4d917161",
        "/feature/lookup/real/derived/pyglossary-100-en-fa.utf16be-bom.ldf" to "2bb7021e947727e2ab84ceb074aa6adcfaba4d188cf4ae535ed468f3d2095aa9",
    )

    @Test
    fun realSampleFiles_matchRegisteredSha256() {
        for ((path, expected) in registry) {
            assertEquals("SHA-256 mismatch for $path", expected, sha256(resourceBytes(path)))
        }
    }

    @Test
    fun parse_officialDemo_inlineHeaderAndCandidateHeadword() {
        val result = parse("/feature/lookup/real/lingoes-official-demo.ldf")

        // 真实文件头是行内单行 `###Key: value`（不是两行式）。
        assertEquals("Lingoes English Dictionary", result.meta.title)
        assertEquals(
            "Lingoes English Dictionary provides common English words, phrases, idioms, abbreviations and professional terms.",
            result.meta.description,
        )
        assertEquals("Kevin", result.meta.author)
        assertEquals("kevin-yau@msn.com", result.meta.email)
        assertEquals("http://www.lingoes.cn/", result.meta.website)
        assertEquals("Copyright © 2007 Lingoes Project", result.meta.copyright)
        assertEquals(DictSourceKind.LINGOES_TXT, result.meta.kind)

        // 解释用 `<br/>`（无空格写法），候选词 `good|well|best` 与官方文档示例一致。
        assertEquals(
            listOf(
                DictEntryDraft(
                    "bevel",
                    emptyList(),
                    "n. bevel, cant, chamfer (two surfaces meeting at an angle different from 90 degrees)",
                ),
                DictEntryDraft(
                    "welcome",
                    emptyList(),
                    "n. the state of being welcome<br/>v. accept gladly<br/>" +
                        "adj. giving pleasure or satisfaction or received with pleasure or freely granted",
                ),
                DictEntryDraft(
                    "best",
                    emptyList(),
                    "n. the supreme effort one can make; topper (the person who is most outstanding or excellent)",
                ),
                DictEntryDraft(
                    "good",
                    listOf("well", "best"),
                    "n. benefit; goodness<br/>adj. estimable, honorable, respectable (deserving of esteem and respect)",
                ),
            ),
            result.entries,
        )
        assertTrue(result.failures.isEmpty())

        val stats = result.stats
        assertEquals(18, stats.totalLines)
        assertEquals(7, stats.headerLineCount) // 6 个文件头行 + 文件头与正文之间的 1 个空行
        assertEquals(11, stats.bodyLineCount)
        assertEquals(4, stats.parsedEntryCount)
        assertEquals(0, stats.failureCount)
        assertEquals(0, stats.skippedLineCount)
        assertEquals(2, stats.aliasCount)
        assertEquals(1, stats.entriesWithAliases)
        assertEquals(0, stats.duplicateHeadwordCount)
        assertEquals(3, stats.markup.supportedTagCount)
        assertEquals(0, stats.markup.unsupportedTagCount)
        assertEquals(0, stats.markup.malformedTagCount)
        assertEquals(0, stats.markup.unbalancedTagCount)

        val decoding = result.decoding
        assertNotNull(decoding)
        assertEquals(TextEncoding.UTF_8, decoding!!.encoding)
        assertFalse(decoding.hadBom)
        assertEquals(0, decoding.malformedByteCount)
        assertTrue(result.isImportable)
    }

    @Test
    fun parse_pyglossaryEscapes_headerInlineEmptyValuesAndEscapedPipes() {
        val result = parse("/feature/lookup/real/pyglossary-004-bar-escapes.ldf")

        // 文件头行内写法，值为空；文件头后没有空行，正文首行 `a` 紧跟空的 `###Copyright: ` 之后。
        assertEquals("004-bar.txt", result.meta.title)
        assertEquals("", result.meta.description)
        assertEquals("", result.meta.author)
        assertEquals("", result.meta.email)
        assertEquals("", result.meta.website)
        assertEquals("", result.meta.copyright) // 不能把正文首行 `a` 误当版权值

        // `\|` → 字面 `|`，`\\` → 字面 `\`；未转义的 `|` 才是候选词分隔符。
        assertEquals(
            listOf(
                DictEntryDraft("a", emptyList(), "neg1"),
                DictEntryDraft("a", listOf("b"), "neg2"),
                DictEntryDraft("a|b", listOf("c"), "pos1"),
                DictEntryDraft("a\\|a", listOf("b", "c"), "pos2"),
            ),
            result.entries,
        )
        assertTrue(result.failures.isEmpty())

        val stats = result.stats
        assertEquals(18, stats.totalLines)
        assertEquals(6, stats.headerLineCount)
        assertEquals(12, stats.bodyLineCount)
        assertEquals(4, stats.parsedEntryCount)
        assertEquals(0, stats.failureCount)
        assertEquals(0, stats.skippedLineCount)
        assertEquals(4, stats.aliasCount)
        assertEquals(3, stats.entriesWithAliases)
        assertEquals(1, stats.duplicateHeadwordCount) // 第 2 条主词 `a` 与第 1 条重复（仍保留）
        assertEquals(LingoesMarkupSummary.EMPTY, stats.markup)
        assertEquals(TextEncoding.UTF_8, result.decoding!!.encoding)
        assertFalse(result.decoding!!.hadBom)
        assertEquals(0, result.decoding!!.malformedByteCount)
    }

    @Test
    fun parse_myaamiaDictionary_114EntriesNoFailures() {
        val result = parse("/feature/lookup/real/myaamia-dictionary.ldf")

        assertEquals("Myaamia-lda-dictionary.tmx", result.meta.title)
        assertEquals("", result.meta.description)
        assertEquals("", result.meta.author)
        assertEquals("", result.meta.email)
        assertEquals("", result.meta.website)
        assertEquals("", result.meta.copyright)
        assertEquals(114, result.entries.size)
        assertEquals(DictEntryDraft("ašiihkionam-", emptyList(), "ašiihkionam-"), result.entries.first())
        assertTrue(result.failures.isEmpty())

        val stats = result.stats
        assertEquals(348, stats.totalLines)
        assertEquals(6, stats.headerLineCount)
        assertEquals(342, stats.bodyLineCount)
        assertEquals(114, stats.parsedEntryCount)
        assertEquals(0, stats.failureCount)
        assertEquals(0, stats.skippedLineCount)
        assertEquals(0, stats.aliasCount)
        assertEquals(0, stats.entriesWithAliases)
        assertEquals(60, stats.duplicateHeadwordCount) // 20 组词头各重复出现 4 次（大小写不敏感）
        assertEquals(LingoesMarkupSummary.EMPTY, stats.markup)
        assertEquals(TextEncoding.UTF_8, result.decoding!!.encoding)
        assertFalse(result.decoding!!.hadBom)
        assertEquals(0, result.decoding!!.malformedByteCount)
    }

    @Test
    fun parse_pyglossary100EnFa_realDictionaryWithRichMarkup() {
        val result = parse("/feature/lookup/real/pyglossary-100-en-fa.ldf")

        // 标题值内部含冒号：只按第一个冒号切分。
        assertEquals("Sample: Aryanpour (2021) (en-fa, fa-en)", result.meta.title)
        assertEquals("", result.meta.description)
        assertEquals("Saeed Rasooli", result.meta.author)
        assertEquals("", result.meta.email)
        assertEquals("", result.meta.website)
        assertEquals(
            "Licensed under the <a href=\"https://creativecommons.org/licenses/by-sa/3.0/legalcode\">" +
                "Creative Commons Attribution-ShareAlike 3.0 Unported</a> license",
            result.meta.copyright,
        )
        assertTrue(result.failures.isEmpty())
        assertEquals(100, result.entries.size)

        // 首条为重复词头 `a` 之一：定义原样保留 `<div>`/`<font>`/`<br>`/`<br/>` 等标记。
        val first = result.entries.first()
        assertEquals("a", first.headword)
        assertTrue(first.aliases.isEmpty())
        assertTrue(
            first.definition.startsWith(
                "<div>/<font color=\"gray\">ǝ</font>/<br><br/><div dir=\"rtl\">" +
                    "<font color=\"green\">صفت،  indefinite article</font><br><ol><li>"
            )
        )
        // `<a href="bword://...">` 这类真实世界链接标记原样保留。
        val entryA = result.entries[1]
        assertEquals("A", entryA.headword)
        assertTrue(entryA.definition.contains("<a href=\"bword://ABO system\">ABO system</a>"))
        // 候选词（真实词条）：含多候选、含斜杠。
        assertEquals(listOf("aarrgh", "aarrghh"), result.entries.first { it.headword == "aargh" }.aliases)
        assertEquals(listOf("a/o"), result.entries.first { it.headword == "A/o" }.aliases)

        val stats = result.stats
        assertEquals(306, stats.totalLines)
        assertEquals(6, stats.headerLineCount)
        assertEquals(300, stats.bodyLineCount)
        assertEquals(100, stats.parsedEntryCount)
        assertEquals(0, stats.failureCount)
        assertEquals(0, stats.skippedLineCount)
        assertEquals(7, stats.aliasCount)
        assertEquals(6, stats.entriesWithAliases)
        assertEquals(3, stats.duplicateHeadwordCount) // 主词 `a` / `A` / `a` / `a|A` 四条，大小写不敏感重复 3 次

        // 标记统计：官方受支持集合 br/b/i/u/sup/sub/font/ref（本样本只出现 br、font）；
        // 其余 div/ol/li/a 为 Babylon 转换带入的真实世界标记，归入 unsupportedTags 但正文原样保留。
        val markup = stats.markup
        assertEquals(566, markup.supportedTagCount)
        assertEquals(752, markup.unsupportedTagCount)
        assertEquals(mapOf("div" to 400, "ol" to 90, "li" to 256, "a" to 6), markup.unsupportedTags)
        assertEquals(0, markup.malformedTagCount)
        assertEquals(0, markup.unbalancedTagCount)
        assertTrue(markup.malformedSamples.isEmpty())

        assertEquals(TextEncoding.UTF_8, result.decoding!!.encoding)
        assertFalse(result.decoding!!.hadBom)
        assertEquals(0, result.decoding!!.malformedByteCount)
    }

    @Test
    fun parse_derivedEncodingVariants_areEquivalentToOriginals() {
        val baselineDemo = parse("/feature/lookup/real/lingoes-official-demo.ldf")
        val utf16LeBom = parse("/feature/lookup/real/derived/lingoes-official-demo.utf16le-bom.ldf")
        val utf8BomCrlf = parse("/feature/lookup/real/derived/lingoes-official-demo.utf8-bom-crlf.ldf")

        assertEquals(TextEncoding.UTF_16_LE_BOM, utf16LeBom.decoding!!.encoding)
        assertTrue(utf16LeBom.decoding!!.hadBom)
        assertEquals(0, utf16LeBom.decoding!!.malformedByteCount)
        assertEquals(baselineDemo.meta, utf16LeBom.meta)
        assertEquals(baselineDemo.entries, utf16LeBom.entries)
        assertEquals(baselineDemo.failures, utf16LeBom.failures)
        assertEquals(baselineDemo.stats, utf16LeBom.stats)

        assertEquals(TextEncoding.UTF_8_BOM, utf8BomCrlf.decoding!!.encoding)
        assertTrue(utf8BomCrlf.decoding!!.hadBom)
        assertEquals(0, utf8BomCrlf.decoding!!.malformedByteCount)
        assertEquals(baselineDemo.meta, utf8BomCrlf.meta)
        assertEquals(baselineDemo.entries, utf8BomCrlf.entries)
        assertEquals(baselineDemo.failures, utf8BomCrlf.failures)
        assertEquals(baselineDemo.stats, utf8BomCrlf.stats)

        val baseline100 = parse("/feature/lookup/real/pyglossary-100-en-fa.ldf")
        val utf16BeBom = parse("/feature/lookup/real/derived/pyglossary-100-en-fa.utf16be-bom.ldf")
        assertEquals(TextEncoding.UTF_16_BE_BOM, utf16BeBom.decoding!!.encoding)
        assertTrue(utf16BeBom.decoding!!.hadBom)
        assertEquals(0, utf16BeBom.decoding!!.malformedByteCount)
        assertEquals(baseline100.meta, utf16BeBom.meta)
        assertEquals(baseline100.entries, utf16BeBom.entries)
        assertEquals(baseline100.failures, utf16BeBom.failures)
        assertEquals(baseline100.stats, utf16BeBom.stats)
    }
}