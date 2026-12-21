package com.personal.offlinevocab.feature.library.importer

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.charset.Charset

/** 导入文本解码纯 JVM 测试：BOM / 无 BOM UTF-16 / UTF-8 / GBK 回退。 */
class ImportTextDecoderTest {

    private val sample = "apple\t苹果\nabandon, v. 放弃"

    @Test
    fun utf8PlainAndWithBom() {
        val plain = ImportTextDecoder.decode(sample.toByteArray(Charsets.UTF_8))
        assertEquals(sample, plain.text)
        assertEquals("UTF-8", plain.charsetLabel)

        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + sample.toByteArray(Charsets.UTF_8)
        val decoded = ImportTextDecoder.decode(bom)
        assertEquals(sample, decoded.text)
        assertEquals("UTF-8 (BOM)", decoded.charsetLabel)
    }

    @Test
    fun utf16WithBomLittleAndBigEndian() {
        val le = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + sample.toByteArray(Charsets.UTF_16LE)
        val leDecoded = ImportTextDecoder.decode(le)
        assertEquals(sample, leDecoded.text)
        assertEquals("UTF-16LE", leDecoded.charsetLabel)

        val be = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + sample.toByteArray(Charsets.UTF_16BE)
        val beDecoded = ImportTextDecoder.decode(be)
        assertEquals(sample, beDecoded.text)
        assertEquals("UTF-16BE", beDecoded.charsetLabel)
    }

    @Test
    fun utf16WithoutBomDetectedByZeroBytePattern() {
        val ascii = "apple\tapple\napple\tapple\n"
        val le = ImportTextDecoder.decode(ascii.toByteArray(Charsets.UTF_16LE))
        assertEquals(ascii, le.text)
        assertEquals("UTF-16LE", le.charsetLabel)

        val be = ImportTextDecoder.decode(ascii.toByteArray(Charsets.UTF_16BE))
        assertEquals(ascii, be.text)
        assertEquals("UTF-16BE", be.charsetLabel)
    }

    @Test
    fun gbkEncodedTakeoutCsvFallsBackToGb18030() {
        val bytes = sample.toByteArray(Charset.forName("GBK"))
        val decoded = ImportTextDecoder.decode(bytes)
        assertEquals(sample, decoded.text)
        assertEquals("GB18030", decoded.charsetLabel)
    }

    @Test
    fun emptyAndStreamEntryPoints() {
        assertEquals("", ImportTextDecoder.decode(ByteArray(0)).text)
        val decoded = ImportTextDecoder.decode(ByteArrayInputStream(sample.toByteArray(Charsets.UTF_8)))
        assertEquals(sample, decoded.text)
    }
}
