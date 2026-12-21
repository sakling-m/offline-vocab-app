package com.personal.offlinevocab.feature.library.importer

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * 导入文本解码（TXT / CSV / TSV 文件或粘贴文本的原始字节 → String）。
 *
 * 解码顺序（纯 Kotlin/JVM，可单独单测）：
 * 1. BOM：UTF-8 (EF BB BF)、UTF-16LE (FF FE)、UTF-16BE (FE FF)；
 * 2. 无 BOM 时按字节分布启发式识别 UTF-16LE/BE（ASCII 为主且零字节成对出现）；
 * 3. 严格 UTF-8 解码成功 → UTF-8；否则回退 GB18030（兼容中文 Windows 上导出的 GBK/GB2312 文件，
 *    例如不背单词 takeout 在中文 Windows 上写出的 `mbcs` CSV）。
 */
object ImportTextDecoder {

    data class Decoded(val text: String, val charsetLabel: String)

    fun decode(bytes: ByteArray): Decoded {
        if (bytes.isEmpty()) return Decoded("", "UTF-8")
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return Decoded(decodeStrict(bytes, 3, bytes.size - 3, Charsets.UTF_8), "UTF-8 (BOM)")
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return Decoded(String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE), "UTF-16LE")
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return Decoded(String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE), "UTF-16BE")
        }
        val heuristic = detectBomlessUtf16(bytes)
        if (heuristic != null) return heuristic

        return try {
            Decoded(decodeStrict(bytes, 0, bytes.size, Charsets.UTF_8), "UTF-8")
        } catch (_: CharacterCodingException) {
            val gb = Charset.forName("GB18030")
            Decoded(String(bytes, gb), "GB18030")
        }
    }

    fun decode(input: InputStream): Decoded = decode(input.use { it.readBytes() })

    private fun decodeStrict(bytes: ByteArray, offset: Int, length: Int, charset: Charset): String {
        val decoder = charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return decoder.decode(ByteBuffer.wrap(bytes, offset, length)).toString()
    }

    /** 无 BOM 的 UTF-16 文本通常以 ASCII 为主：每隔一个字节为 0x00，且字节数为偶数。 */
    private fun detectBomlessUtf16(bytes: ByteArray): Decoded? {
        if (bytes.size < 4 || bytes.size % 2 != 0) return null
        val sample = minOf(bytes.size, 512)
        var evenZeros = 0
        var oddZeros = 0
        var pairs = 0
        var i = 0
        while (i + 1 < sample) {
            if (bytes[i] == 0.toByte()) evenZeros++
            if (bytes[i + 1] == 0.toByte()) oddZeros++
            pairs++
            i += 2
        }
        if (pairs == 0) return null
        val threshold = pairs / 3
        return when {
            oddZeros >= threshold && evenZeros == 0 -> Decoded(String(bytes, Charsets.UTF_16LE), "UTF-16LE")
            evenZeros >= threshold && oddZeros == 0 -> Decoded(String(bytes, Charsets.UTF_16BE), "UTF-16BE")
            else -> null
        }
    }
}
