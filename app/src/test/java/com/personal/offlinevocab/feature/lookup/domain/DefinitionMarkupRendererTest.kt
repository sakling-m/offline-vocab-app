package com.personal.offlinevocab.feature.lookup.domain

import com.personal.offlinevocab.feature.lookup.data.LingoesTxtParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A11b 纯 JVM 单测：灵格斯释义标记渲染/降级（含真实样本 100-en-fa 与实体/畸形容错）。 */
class DefinitionMarkupRendererTest {

    private fun render(text: String): RenderedDefinition = DefinitionMarkupRenderer.render(text)

    @Test
    fun plainText_staysSingleLine() {
        val r = render("n. a plain definition")
        assertEquals(1, r.lines.size)
        assertEquals("n. a plain definition", r.plainText())
        assertEquals("n. a plain definition", r.lines.single().spans.single().text)
    }

    @Test
    fun brVariants_allBecomeLineBreaks() {
        val r = render("a<br>b<br/>c<br />d<BR>e<br />")
        assertEquals(listOf("a", "b", "c", "d", "e"), r.lines.map { it.text })
        assertEquals("a\nb\nc\nd\ne", r.plainText())
    }

    @Test
    fun doubleBr_keepsInteriorBlankLine_butTrimsEdges() {
        assertEquals("a\n\nb", DefinitionMarkupRenderer.toPlainText("<br>a<br><br>b<br>"))
        assertEquals(emptyList<String>(), render("<br><br/>").lines.map { it.text })
    }

    @Test
    fun simpleStyleTags_setSpanStyleFlags() {
        val r = render("<b>bold</b> <i>italic</i> <u>under</u> <sup>2</sup> <sub>x</sub> <ref>ref text</ref>")
        val spans = r.lines.single().spans
        assertEquals("bold italic under 2 x ref text", r.plainText())

        fun spanOf(text: String): DefinitionSpan = spans.first { text in it.text }
        assertTrue(spanOf("bold").bold)
        assertFalse(spanOf("bold").italic)
        assertTrue(spanOf("italic").italic)
        assertTrue(spanOf("under").underline)
        assertTrue(spanOf("2").superscript)
        assertTrue(spanOf("x").subscript)
        assertTrue(spanOf("ref text").reference)
    }

    @Test
    fun nestedStyles_mergeIntoOneSpan() {
        val r = render("<b><i>both</i></b> plain")
        val spans = r.lines.single().spans
        assertEquals("both plain", r.plainText())
        val both = spans.first { it.text == "both" }
        assertTrue(both.bold)
        assertTrue(both.italic)
        val plain = spans.first { it.text.contains("plain") }
        assertFalse(plain.bold)
        assertFalse(plain.italic)
    }

    @Test
    fun fontColor_supportsHexShortHexAlphaAndNamedColors() {
        assertEquals(0xFFCC0000L, render("<font color=\"#CC0000\">red</font>").lines.single().spans.single().colorArgb)
        assertEquals(0xFFFF0000L, render("<font color=\"#f00\">red</font>").lines.single().spans.single().colorArgb)
        assertEquals(0x80FF0000L, render("<font color=\"#80FF0000\">red</font>").lines.single().spans.single().colorArgb)
        assertEquals(0xFF008000L, render("<font color=\"green\">g</font>").lines.single().spans.single().colorArgb)
        assertEquals(0xFF808080L, render("<FONT COLOR='GRAY'>g</FONT>").lines.single().spans.single().colorArgb)
        assertEquals(0xFFFF0000L, render("<font color=red>r</font>").lines.single().spans.single().colorArgb)
        assertEquals("x", render("<font face=\"Arial\" size=\"5\">x</font>").plainText())
        assertNull(render("<font face=\"Arial\" size=\"5\">x</font>").lines.single().spans.single().colorArgb)
        assertNull(render("<font color=\"notacolor\">x</font>").lines.single().spans.single().colorArgb)
        assertEquals(
            0xFF00FF00L,
            render("<font size=12 color=\"#00ff00\" face=serif>y</font>").lines.single().spans.single().colorArgb,
        )
    }

    @Test
    fun entities_areUnescapedSinglePassAndUnknownKept() {
        assertEquals(
            "<b> & \"q\" 'a'  end A B &unknown;",
            DefinitionMarkupRenderer.toPlainText(
                "&lt;b&gt; &amp; &quot;q&quot; &apos;a&apos; &nbsp;end &#65; &#x42; &unknown;",
            ),
        )
        assertEquals("&lt;b&gt;", DefinitionMarkupRenderer.toPlainText("&amp;lt;b&amp;gt;"))
        assertEquals("a & b", DefinitionMarkupRenderer.toPlainText("a & b"))
        assertEquals("", DefinitionMarkupRenderer.toPlainText("&amp;".repeat(0)))
        assertEquals("&amp;", DefinitionMarkupRenderer.toPlainText("&amp;amp;"))
    }

    @Test
    fun escapedTags_stayLiteralText_notParsedAsMarkup() {
        val r = render("&lt;b&gt;not bold&lt;/b&gt;")
        assertEquals("<b>not bold</b>", r.plainText())
        val span = r.lines.single().spans.single()
        assertFalse(span.bold)
    }

    @Test
    fun literalAngleBrackets_areKeptAsText() {
        assertEquals("a < b and 3 < 5", DefinitionMarkupRenderer.toPlainText("a < b and 3 < 5"))
        assertEquals("<3", DefinitionMarkupRenderer.toPlainText("<3"))
        assertEquals("end <", DefinitionMarkupRenderer.toPlainText("end <"))
    }

    @Test
    fun babylonDivOlLiAndBwordLink_degradeToReadableLines() {
        val raw = "<div>head</div><div>body<br>line2</div>" +
            "<ol><li>one</li><li>two <b>bold</b></li></ol>" +
            "<ul><li>u1</li></ul>" +
            "<a href=\"bword://ABO system\">ABO system</a>"
        val r = render(raw)
        val lines = r.lines.map { it.text }
        assertTrue(lines.contains("head"))
        assertTrue(lines.contains("body"))
        assertTrue(lines.contains("line2"))
        assertTrue(lines.contains("1. one"))
        assertTrue(lines.contains("2. two bold"))
        assertTrue(lines.contains("• u1"))
        assertEquals("ABO system", lines.last())
        val text = r.plainText()
        assertFalse(text.contains("<"))
        assertFalse(text.contains("href"))
        assertFalse(text.contains("bword"))

        // bword:// 链接内文标记为引用；普通 http 链接仅保留内文不标记引用。
        val bwordSpan = r.lines.last().spans.first { it.text == "ABO system" }
        assertTrue(bwordSpan.reference)
        val http = render("<a href=\"https://example.com\">site</a>")
        assertEquals("site", http.plainText())
        assertFalse(http.lines.single().spans.single().reference)
    }

    @Test
    fun unknownTags_areDroppedButInnerTextKept() {
        assertEquals("keepktext", DefinitionMarkupRenderer.toPlainText("<span class=\"x\">keep</span><k>ktext</k>"))
        assertEquals("code", DefinitionMarkupRenderer.toPlainText("<code/>code"))
    }

    @Test
    fun malformedAndUnbalancedTags_degradeGracefully() {
        assertEquals("<b unclosed", DefinitionMarkupRenderer.toPlainText("<b unclosed"))
        assertEquals("<b x< i>", DefinitionMarkupRenderer.toPlainText("<b x< i>"))
        assertEquals("<font color=#fff", DefinitionMarkupRenderer.toPlainText("<font color=#fff"))
        val unclosed = render("<b>bold to end")
        assertTrue(unclosed.lines.single().spans.single().bold)
        assertEquals("a", render("<b>a</b></b>").plainText())
        assertEquals("plain", render("</i>plain").plainText())
        // font 未闭合时内部 b 也随 </font> 一起弹出（按最内层同名帧收口）。
        val mixed = render("<font color=\"red\">a<b>b</font>c")
        assertEquals("abc", mixed.plainText())
        assertEquals("c", mixed.lines.single().spans.last().text)
        assertNull(mixed.lines.single().spans.last().colorArgb)
        assertFalse(mixed.lines.single().spans.last().bold)
    }

    @Test
    fun emptyAndBlankDefinitions_renderEmpty() {
        assertTrue(render("").isEmpty)
        assertEquals("", render("").plainText())
        assertTrue(render("   ").isEmpty)
        assertEquals("", DefinitionMarkupRenderer.toPlainText(""))
    }

    @Test
    fun parseColor_handlesValidAndInvalidInputs() {
        assertEquals(0xFF000000L, DefinitionMarkupRenderer.parseColor("#000000"))
        assertEquals(0xFFFFFFFFL, DefinitionMarkupRenderer.parseColor("#fff"))
        assertEquals(0xFF112233L, DefinitionMarkupRenderer.parseColor(" #112233 "))
        assertEquals(0xAA112233L, DefinitionMarkupRenderer.parseColor("#AA112233"))
        assertEquals(0xFF0000FFL, DefinitionMarkupRenderer.parseColor("blue"))
        assertNull(DefinitionMarkupRenderer.parseColor(null))
        assertNull(DefinitionMarkupRenderer.parseColor(""))
        assertNull(DefinitionMarkupRenderer.parseColor("#12"))
        assertNull(DefinitionMarkupRenderer.parseColor("#GGGGGG"))
        assertNull(DefinitionMarkupRenderer.parseColor("not-a-color"))
    }

    @Test
    fun realSample100EnFa_entryA_rendersRichMarkupWithoutTagsOrTextLoss() {
        val parse = LingoesTxtParser.parse(real100EnFaBytes())
        val entryA = parse.entries.first { it.headword == "A" }
        assertTrue(entryA.definition.contains("<a href=\"bword://ABO system\">ABO system</a>"))
        assertTrue(entryA.definition.contains("<div"))

        val rendered = render(entryA.definition)
        val plain = rendered.plainText()
        assertFalse(plain.contains("<"))
        assertFalse(plain.contains("font"))
        assertFalse(plain.contains("href"))
        assertFalse(plain.contains("bword"))
        assertTrue(plain.contains("گروه خونی آ"))
        assertTrue(plain.contains("ABO system"))
        assertTrue(plain.contains("(موسیقی) نت ششم در گام لا ماژور C"))
        val lines = rendered.lines.map { it.text }
        assertTrue(lines.any { it.startsWith("1. ") })
        assertTrue(lines.any { it.startsWith("2. ") })
        assertTrue(lines.any { it.startsWith("3. ") })
        assertTrue(lines.any { it.startsWith("4. ") })

        val spans = rendered.lines.flatMap { it.spans }
        assertTrue(spans.any { it.colorArgb == 0xFF808080L && it.text.contains("ā") })
        assertTrue(spans.any { it.colorArgb == 0xFF008000L && it.text.contains("اسم") })
        assertTrue(spans.any { it.reference && it.text == "ABO system" })
        // 渲染器只读：不修改存储原文（原文仍含全部标记）。
        assertTrue(entryA.definition.contains("<ol>"))
        assertTrue(entryA.definition.contains("<li>"))
    }

    @Test
    fun realSample100EnFa_entryLowerA_keepsPhoneticLineAndIndefiniteArticle() {
        val parse = LingoesTxtParser.parse(real100EnFaBytes())
        val entry = parse.entries.first { it.headword == "a" && it.definition.contains("indefinite article") }
        val rendered = render(entry.definition)
        val plain = rendered.plainText()
        assertTrue(plain.contains("/ǝ/"))
        assertTrue(plain.contains("صفت،  indefinite article"))
        assertTrue(plain.contains("indefinite article"))
        assertFalse(plain.contains("<"))
        // /ǝ/ 行使用灰色 font 标记。
        val firstLine = rendered.lines.first { it.text == "/ǝ/" }
        assertTrue(firstLine.spans.any { it.colorArgb == 0xFF808080L && it.text == "ǝ" })
    }

    @Test
    fun realSample100EnFa_allEntries_containNoRawMarkupAfterRendering() {
        val parse = LingoesTxtParser.parse(real100EnFaBytes())
        assertEquals(100, parse.entries.size)
        for (entry in parse.entries) {
            val plain = DefinitionMarkupRenderer.toPlainText(entry.definition)
            assertTrue("empty render for ${entry.headword}", plain.isNotBlank())
            assertFalse("raw div for ${entry.headword}", plain.contains("<div"))
            assertFalse("raw font for ${entry.headword}", plain.contains("<font"))
            assertFalse("raw br for ${entry.headword}", plain.contains("<br"))
            assertFalse("raw ol for ${entry.headword}", plain.contains("<ol"))
            assertFalse("raw li for ${entry.headword}", plain.contains("<li"))
            assertFalse("raw close tag for ${entry.headword}", plain.contains("</"))
        }
    }

    @Test
    fun officialDemoDefinitions_renderLineBreaks() {
        val parse = LingoesTxtParser.parse(officialDemoBytes())
        val good = parse.entries.first { it.headword == "good" }
        val rendered = render(good.definition)
        assertEquals(listOf("n. benefit; goodness", "adj. estimable, honorable, respectable (deserving of esteem and respect)"), rendered.lines.map { it.text })
        val welcome = parse.entries.first { it.headword == "welcome" }
        assertEquals(3, render(welcome.definition).lines.size)
    }
}
