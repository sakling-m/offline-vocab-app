package com.personal.offlinevocab.feature.lookup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A11a 纯 JVM 单测：解释正文简单标记扫描器（只统计、不改写）。 */
class LingoesMarkupAnalyzerTest {

    @Test
    fun analyze_emptyOrPlainText_yieldsEmptySummary() {
        assertEquals(LingoesMarkupSummary.EMPTY, LingoesMarkupAnalyzer.analyze(""))
        assertEquals(LingoesMarkupSummary.EMPTY, LingoesMarkupAnalyzer.analyze("n. 普通的释义，没有标记。"))
        // 非标签的 '<'（数学比较、数字、孤立 '<'）不计入任何统计。
        assertEquals(LingoesMarkupSummary.EMPTY, LingoesMarkupAnalyzer.analyze("a < b, <3, x <"))
    }

    @Test
    fun analyze_supportedTagVariants_countedAndBalanced() {
        val def = "<br>l1<br/>l2<br />l3<BR>l4<b>粗</b><i>斜</i><font color=\"red\" size=3>红</font>" +
            "<u>下划线</u><sup>上标</sup><sub>下标</sub><ref>参考词</ref>"
        val s = LingoesMarkupAnalyzer.analyze(def)
        assertEquals(18, s.supportedTagCount)
        assertEquals(0, s.unbalancedTagCount)
        assertEquals(0, s.unsupportedTagCount)
        assertEquals(0, s.malformedTagCount)
        assertTrue(s.unsupportedTags.isEmpty())
        assertTrue(s.malformedSamples.isEmpty())
    }

    @Test
    fun analyze_unknownTags_recordedButNotAltered() {
        // 大小写不敏感；未知标记（非官方 dict_format 列出的标记）只登记不改写。
        val def = "<span class=\"x\">文</span><k>键</k><SPAN>大写</SPAN>"
        val s = LingoesMarkupAnalyzer.analyze(def)
        assertEquals(6, s.unsupportedTagCount)
        assertEquals(mapOf("span" to 4, "k" to 2), s.unsupportedTags)
        assertEquals(0, s.supportedTagCount)
        assertEquals(0, s.unbalancedTagCount)
        assertEquals(0, s.malformedTagCount)
    }

    @Test
    fun analyze_malformedAndUnbalancedTags_countedWithCappedSamples() {
        val malformed = LingoesMarkupAnalyzer.analyze("open <b not closed")
        assertEquals(1, malformed.malformedTagCount)
        assertEquals(listOf("<b not closed"), malformed.malformedSamples)
        assertEquals(0, malformed.supportedTagCount)
        assertEquals(0, malformed.unbalancedTagCount)

        val unbalanced = LingoesMarkupAnalyzer.analyze("<b>粗</b></i><i>未闭合")
        assertEquals(4, unbalanced.supportedTagCount)
        assertEquals(2, unbalanced.unbalancedTagCount)

        val many = LingoesMarkupAnalyzer.analyze("<a <b <c <d <e <f <g")
        assertEquals(7, many.malformedTagCount)
        assertEquals(LingoesMarkupSummary.MAX_MALFORMED_SAMPLES, many.malformedSamples.size)
        assertTrue(many.malformedSamples.first().startsWith("<a"))

        val selfClosingBold = LingoesMarkupAnalyzer.analyze("<b/>")
        assertEquals(1, selfClosingBold.supportedTagCount)
        assertEquals(0, selfClosingBold.unbalancedTagCount)

        val closingBr = LingoesMarkupAnalyzer.analyze("</br>")
        assertEquals(1, closingBr.supportedTagCount)
        assertEquals(1, closingBr.unbalancedTagCount)
    }

    @Test
    fun merge_sumsCountersAndCapsSamples() {
        val merged = LingoesMarkupAnalyzer.analyze("<b>x</b>")
            .merge(LingoesMarkupAnalyzer.analyze("<span>y</span><i>"))
            .merge(LingoesMarkupSummary.EMPTY)
        assertEquals(3, merged.supportedTagCount)
        assertEquals(2, merged.unsupportedTagCount)
        assertEquals(mapOf("span" to 2), merged.unsupportedTags)
        assertEquals(1, merged.unbalancedTagCount)

        val a = LingoesMarkupAnalyzer.analyze("<a <b <c")
        val b = LingoesMarkupAnalyzer.analyze("<d <e")
        val combined = a.merge(b)
        assertEquals(5, combined.malformedTagCount)
        assertEquals(5, combined.malformedSamples.size)
        assertEquals(combined, LingoesMarkupSummary.EMPTY.merge(combined))
    }
}
