package com.personal.offlinevocab.feature.lookup.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

/** A11a 纯 JVM 单测：文本编码检测与容错解码（不依赖 Android/Robolectric）。 */
class LingoesTxtDecoderTest {

    private fun bom(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

    private fun utf8BomBytes(text: String): ByteArray = bom(0xEF, 0xBB, 0xBF) + text.toByteArray(Charsets.UTF_8)
    private fun utf16leBomBytes(text: String): ByteArray = bom(0xFF, 0xFE) + text.toByteArray(Charsets.UTF_16LE)
    private fun utf16beBomBytes(text: String): ByteArray = bom(0xFE, 0xFF) + text.toByteArray(Charsets.UTF_16BE)

    @Test
    fun detect_recognizesBomVariants() {
        assertEquals(TextEncoding.UTF_8_BOM, LingoesTxtDecoder.detect(utf8BomBytes("abc")))
        assertEquals(TextEncoding.UTF_16_LE_BOM, LingoesTxtDecoder.detect(utf16leBomBytes("abc")))
        assertEquals(TextEncoding.UTF_16_BE_BOM, LingoesTxtDecoder.detect(utf16beBomBytes("abc")))
        assertEquals(TextEncoding.UTF_8, LingoesTxtDecoder.detect("abc".toByteArray(Charsets.UTF_8)))
        assertEquals(TextEncoding.UTF_8, LingoesTxtDecoder.detect(ByteArray(0)))
    }

    @Test
    fun decode_utf8NoBom_roundTripsChineseAsciiAndEmoji() {
        val text = "###Title\n合成词典\n\nword\nadj. 好的 <b>bold</b>\uD83D\uDCD6\n"
        val decoded = LingoesTxtDecoder.decode(text.toByteArray(Charsets.UTF_8))
        assertEquals(text, decoded.text)
        assertEquals(TextEncoding.UTF_8, decoded.encoding)
        assertFalse(decoded.hadBom)
        assertFalse(decoded.hadMalformedBytes)
        assertEquals(0, decoded.malformedByteCount)
    }

    @Test
    fun decode_utf8WithBom_stripsBom() {
        val text = "###Title\n带 BOM 的 UTF-8\n"
        val bytes = utf8BomBytes(text)
        val decoded = LingoesTxtDecoder.decode(bytes)
        assertEquals(text, decoded.text)
        assertEquals(TextEncoding.UTF_8_BOM, decoded.encoding)
        assertTrue(decoded.hadBom)
        assertFalse(decoded.text.startsWith("\uFEFF"))
        assertEquals(0, decoded.malformedByteCount)
    }

    @Test
    fun decode_utf16leWithBom_stripsBom() {
        val text = "###Title\nUTF-16LE 词典\n\nhello\n你好世界\n"
        val decoded = LingoesTxtDecoder.decode(utf16leBomBytes(text))
        assertEquals(text, decoded.text)
        assertEquals(TextEncoding.UTF_16_LE_BOM, decoded.encoding)
        assertTrue(decoded.hadBom)
        assertFalse(decoded.text.startsWith("\uFEFF"))
        assertEquals(0, decoded.malformedByteCount)
    }

    @Test
    fun decode_utf16beWithBom_stripsBom() {
        val text = "###Title\nUTF-16BE 词典\n\nhello\n你好世界\n"
        val decoded = LingoesTxtDecoder.decode(utf16beBomBytes(text))
        assertEquals(text, decoded.text)
        assertEquals(TextEncoding.UTF_16_BE_BOM, decoded.encoding)
        assertTrue(decoded.hadBom)
        assertEquals(0, decoded.malformedByteCount)
    }

    @Test
    fun detectAndDecode_utf16leWithoutBom_byHeuristic() {
        val text = "###Title\n无 BOM 的 UTF-16LE\n###Author\nA11a\n\nword\ndefinition\n"
        val bytes = text.toByteArray(Charsets.UTF_16LE)
        assertEquals(TextEncoding.UTF_16_LE, LingoesTxtDecoder.detect(bytes))
        val decoded = LingoesTxtDecoder.decode(bytes)
        assertEquals(text, decoded.text)
        assertEquals(TextEncoding.UTF_16_LE, decoded.encoding)
        assertFalse(decoded.hadBom)
        assertEquals(0, decoded.malformedByteCount)
    }

    @Test
    fun detectAndDecode_utf16beWithoutBom_byHeuristic() {
        val text = "###Title\n无 BOM 的 UTF-16BE\n###Author\nA11a\n\nword\ndefinition\n"
        val bytes = text.toByteArray(Charsets.UTF_16BE)
        assertEquals(TextEncoding.UTF_16_BE, LingoesTxtDecoder.detect(bytes))
        val decoded = LingoesTxtDecoder.decode(bytes)
        assertEquals(text, decoded.text)
        assertEquals(TextEncoding.UTF_16_BE, decoded.encoding)
        assertFalse(decoded.hadBom)
        assertEquals(0, decoded.malformedByteCount)
    }

    @Test
    fun detect_utf16leNoBom_toleratesCjkCharWithZeroLowByte() {
        // U+4E00「一」在 UTF-16LE 中为 00 4E（偶位置 0x00），不能因此误判为 BE。
        val text = "###Title\n一一一一一二三四五六\n###Author\nA11a\n"
        val bytes = text.toByteArray(Charsets.UTF_16LE)
        assertEquals(TextEncoding.UTF_16_LE, LingoesTxtDecoder.detect(bytes))
        assertEquals(text, LingoesTxtDecoder.decode(bytes).text)
    }

    @Test
    fun detect_pureCjkUtf16WithoutBom_fallsBackToUtf8_documentedLimitation() {
        // 文档化的局限：无 BOM、无任何 ASCII 的纯 CJK UTF-16 缺乏 0x00 证据，回退 UTF-8。
        val bytes = "词典测试".toByteArray(Charsets.UTF_16LE)
        assertTrue(bytes.none { it == 0.toByte() })
        assertEquals(TextEncoding.UTF_8, LingoesTxtDecoder.detect(bytes))
        val decoded = LingoesTxtDecoder.decode(bytes)
        assertEquals(TextEncoding.UTF_8, decoded.encoding)
        assertNotEquals("词典测试", decoded.text)
    }

    @Test
    fun decode_mixedLineEndings_preservedForParser() {
        val text = "a\r\nb\rc\nd\r\n\r\ne"
        val decoded = LingoesTxtDecoder.decode(text.toByteArray(Charsets.UTF_8))
        assertEquals(text, decoded.text)
        assertEquals(listOf("a", "b", "c", "d", "", "e"), LingoesTxtParser.splitPhysicalLines(decoded.text))
    }

    @Test
    fun decode_malformedUtf8Bytes_replacesAndContinuesWithoutThrowing() {
        val valid1 = "前缀".toByteArray(Charsets.UTF_8)
        val valid2 = "后缀".toByteArray(Charsets.UTF_8)
        // 0xFF 非法；E6 B5 是被截断的 3 字节序列。
        val bytes = valid1 + byteArrayOf(0xFF.toByte()) + "mid".toByteArray(Charsets.UTF_8) +
            byteArrayOf(0xE6.toByte(), 0xB5.toByte()) + valid2
        val decoded = LingoesTxtDecoder.decode(bytes)
        assertTrue(decoded.hadMalformedBytes)
        assertTrue(decoded.malformedByteCount >= 2)
        // 与标准库替换策略一致（每个非法序列一个 U+FFFD），且有效内容保留。
        assertEquals(String(bytes, Charsets.UTF_8), decoded.text)
        assertTrue(decoded.text.startsWith("前缀"))
        assertTrue(decoded.text.endsWith("后缀"))
        assertEquals(2, decoded.malformedByteCount)
        assertEquals('\uFFFD', decoded.text["前缀".length])
        assertTrue(decoded.text.contains("mid"))
    }

    @Test
    fun decode_malformedUtf16le_oddTrailingByteAndUnpairedSurrogate() {
        // 情形 1：孤立高代理（后跟普通字符 'C'）。
        val loneSurrogate = "AB".toByteArray(Charsets.UTF_16LE) +
            byteArrayOf(0x00, 0xD8.toByte()) +
            "C".toByteArray(Charsets.UTF_16LE)
        val decodedSurrogate = LingoesTxtDecoder.decode(utf16leBomBytes("") + loneSurrogate)
        assertEquals(TextEncoding.UTF_16_LE_BOM, decodedSurrogate.encoding)
        assertTrue(decodedSurrogate.hadMalformedBytes)
        assertEquals(1, decodedSurrogate.malformedByteCount)
        // 与 Java UTF_16LE 解码器的 REPLACE 行为一致：高代理后跟普通码元按一个长度为 4 的
        // 非法序列处理（输出一个 U+FFFD），不会抛异常。
        assertEquals(String(loneSurrogate, Charsets.UTF_16LE), decodedSurrogate.text)
        assertEquals("AB\uFFFD", decodedSurrogate.text)

        // 情形 2：UTF-16LE 末尾多出的单个字节。
        val oddTrailing = "AB".toByteArray(Charsets.UTF_16LE) + byteArrayOf(0x43)
        val decodedTrailing = LingoesTxtDecoder.decode(utf16leBomBytes("") + oddTrailing)
        assertEquals(TextEncoding.UTF_16_LE_BOM, decodedTrailing.encoding)
        assertTrue(decodedTrailing.hadMalformedBytes)
        assertEquals(1, decodedTrailing.malformedByteCount)
        assertEquals(String(oddTrailing, Charsets.UTF_16LE), decodedTrailing.text)
        assertEquals("AB\uFFFD", decodedTrailing.text)

        // 情形 3：孤立代理后直接跟文件末尾的半字节，截断为一个替换符，不抛异常。
        val surrogateThenHalfByte = "AB".toByteArray(Charsets.UTF_16LE) +
            byteArrayOf(0x00, 0xD8.toByte()) +
            byteArrayOf(0x43)
        val decodedMixed = LingoesTxtDecoder.decode(utf16leBomBytes("") + surrogateThenHalfByte)
        assertTrue(decodedMixed.hadMalformedBytes)
        assertEquals(1, decodedMixed.malformedByteCount)
        assertEquals(String(surrogateThenHalfByte, Charsets.UTF_16LE), decodedMixed.text)
        assertTrue(decodedMixed.text.startsWith("AB"))
        assertTrue(decodedMixed.text.contains('\uFFFD'))
    }

    @Test
    fun decode_emptyAndBomOnlyInputs() {
        val empty = LingoesTxtDecoder.decode(ByteArray(0))
        assertEquals("", empty.text)
        assertEquals(TextEncoding.UTF_8, empty.encoding)
        assertEquals(0, empty.malformedByteCount)

        val utf8BomOnly = LingoesTxtDecoder.decode(bom(0xEF, 0xBB, 0xBF))
        assertEquals("", utf8BomOnly.text)
        assertEquals(TextEncoding.UTF_8_BOM, utf8BomOnly.encoding)
        assertTrue(utf8BomOnly.hadBom)

        val utf16BomOnly = LingoesTxtDecoder.decode(bom(0xFF, 0xFE))
        assertEquals("", utf16BomOnly.text)
        assertEquals(TextEncoding.UTF_16_LE_BOM, utf16BomOnly.encoding)
    }

    @Test
    fun decode_forcedEncoding_overridesDetectionAndStripsMatchingBom() {
        val text = "###Title\n强制编码\n"
        val leBomBytes = utf16leBomBytes(text)

        val forcedLe = LingoesTxtDecoder.decode(leBomBytes, forcedEncoding = TextEncoding.UTF_16_LE)
        assertEquals(text, forcedLe.text)
        assertEquals(TextEncoding.UTF_16_LE_BOM, forcedLe.encoding)
        assertTrue(forcedLe.hadBom)
        assertEquals(0, forcedLe.malformedByteCount)

        val forcedUtf8 = LingoesTxtDecoder.decode(leBomBytes, forcedEncoding = TextEncoding.UTF_8)
        assertEquals(TextEncoding.UTF_8, forcedUtf8.encoding)
        assertFalse(forcedUtf8.hadBom)
        assertNotEquals(text, forcedUtf8.text)
        assertTrue(forcedUtf8.hadMalformedBytes)

        val plain = LingoesTxtDecoder.decode(
            "abc".toByteArray(Charsets.UTF_8),
            forcedEncoding = TextEncoding.UTF_8_BOM,
        )
        assertEquals("abc", plain.text)
        assertEquals(TextEncoding.UTF_8, plain.encoding)
        assertFalse(plain.hadBom)
    }

    @Test
    fun decode_inputStream_matchesByteArray() {
        val text = "###Title\n流式读取\n\nword\n释义\n"
        val bytes = utf16beBomBytes(text)
        val fromBytes = LingoesTxtDecoder.decode(bytes)
        val fromStream = LingoesTxtDecoder.decode(ByteArrayInputStream(bytes))
        assertEquals(fromBytes, fromStream)
        assertEquals(text, fromStream.text)
    }

    @Test
    fun decode_longText_crossesInternalCharBufferBoundary() {
        val sb = StringBuilder()
        repeat(6000) { i -> sb.append("第").append(i % 10).append("行 abc\n") }
        val text = sb.toString()
        val utf8 = LingoesTxtDecoder.decode(text.toByteArray(Charsets.UTF_8))
        assertEquals(text, utf8.text)
        assertEquals(0, utf8.malformedByteCount)
        val utf16 = LingoesTxtDecoder.decode(utf16leBomBytes(text))
        assertEquals(text, utf16.text)
        assertEquals(0, utf16.malformedByteCount)
    }

    @Test
    fun textEncoding_displayNamesAndBomHelpers() {
        assertEquals("UTF-8", TextEncoding.UTF_8.displayName)
        assertEquals("UTF-8 (BOM)", TextEncoding.UTF_8_BOM.displayName)
        assertEquals("UTF-16LE (BOM)", TextEncoding.UTF_16_LE_BOM.displayName)
        assertEquals("UTF-16BE", TextEncoding.UTF_16_BE.displayName)
        for (charset in TextCharset.entries) {
            val withBom = TextEncoding.withBom(charset)
            val withoutBom = TextEncoding.withoutBom(charset)
            assertTrue(withBom.hasBom)
            assertFalse(withoutBom.hasBom)
            assertEquals(charset, withBom.charset)
            assertEquals(charset, withoutBom.charset)
        }
        assertArrayEquals(bom(0xEF, 0xBB, 0xBF), bom(0xEF, 0xBB, 0xBF))
    }
}
