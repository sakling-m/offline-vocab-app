package com.personal.offlinevocab.feature.lookup.data

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/** 解码实际使用的字符集（UTF-8 / UTF-16LE / UTF-16BE）。 */
enum class TextCharset(val label: String) {
    UTF_8("UTF-8"),
    UTF_16_LE("UTF-16LE"),
    UTF_16_BE("UTF-16BE"),
}

/**
 * 文本编码判定结果：字符集 + 是否存在（并已剥离）BOM。
 * 支持 UTF-8（含/不含 BOM）、UTF-16LE/BE（含/不含 BOM）。UTF-32 不支持。
 */
enum class TextEncoding(val charset: TextCharset, val hasBom: Boolean) {
    UTF_8(TextCharset.UTF_8, false),
    UTF_8_BOM(TextCharset.UTF_8, true),
    UTF_16_LE(TextCharset.UTF_16_LE, false),
    UTF_16_LE_BOM(TextCharset.UTF_16_LE, true),
    UTF_16_BE(TextCharset.UTF_16_BE, false),
    UTF_16_BE_BOM(TextCharset.UTF_16_BE, true);

    val displayName: String get() = if (hasBom) "${charset.label} (BOM)" else charset.label

    companion object {
        /** 按字符集取带 BOM 的编码变体。 */
        fun withBom(charset: TextCharset): TextEncoding = when (charset) {
            TextCharset.UTF_8 -> UTF_8_BOM
            TextCharset.UTF_16_LE -> UTF_16_LE_BOM
            TextCharset.UTF_16_BE -> UTF_16_BE_BOM
        }

        /** 按字符集取不带 BOM 的编码变体。 */
        fun withoutBom(charset: TextCharset): TextEncoding = when (charset) {
            TextCharset.UTF_8 -> UTF_8
            TextCharset.UTF_16_LE -> UTF_16_LE
            TextCharset.UTF_16_BE -> UTF_16_BE
        }
    }
}

/**
 * 解码结果。
 * - [text]：已剥离 BOM 的解码文本（换行符保持原样，由解析器按 LF/CRLF/CR 切分）；
 * - [encoding]：最终采用的编码（含/不含 BOM 变体）；
 * - [malformedByteCount]：非法/损坏字节被替换为 U+FFFD 的序列数（0 表示输入完全合法）。
 */
data class DecodedText(
    val text: String,
    val encoding: TextEncoding,
    val malformedByteCount: Int,
) {
    val hadBom: Boolean get() = encoding.hasBom
    val hadMalformedBytes: Boolean get() = malformedByteCount > 0
}

/**
 * 词典 TXT 文本编码检测与解码（纯 Kotlin，不依赖 Android）。
 *
 * 检测顺序：
 * 1. BOM：EF BB BF → UTF-8；FF FE → UTF-16LE；FE FF → UTF-16BE（BOM 在解码前剥离）；
 * 2. 无 BOM 的 UTF-16 启发式：取前 4096 字节（偶数长度）统计偶/奇位置 0x00 字节数；
 *    ASCII 为主的 UTF-16LE 在高字节（奇数位置）频繁出现 0x00，UTF-16BE 则相反。
 *    当某一侧 0 字节数 >= [NO_BOM_UTF16_MIN_NUL_EVIDENCE] 且 >= 另一侧的
 *    [NO_BOM_UTF16_ASYMMETRY_RATIO] 倍时判定为该端序；
 * 3. 其余一律按 UTF-8 处理。
 *
 * 局限（无真实样本核实，见 A11a 报告）：完全没有 ASCII 字符且无 BOM 的纯 CJK UTF-16
 * 文本不含足够的 0x00 证据，会回退为 UTF-8；此类文件必须带 BOM 或使用
 * [decode] 的 `forcedEncoding` 明确指定。
 *
 * 容错：非法字节序列不会抛异常，而是按“一个非法序列 → 一个 U+FFFD”替换并继续解码，
 * 与 `String(bytes, charset)` 的替换行为一致；替换次数计入 [DecodedText.malformedByteCount]。
 */
object LingoesTxtDecoder {
    /** 无 BOM UTF-16 启发式最多检查的字节数（向下取偶数）。 */
    const val NO_BOM_UTF16_SAMPLE_BYTES: Int = 4096

    /** 判定 UTF-16 所需的最少单侧 0x00 字节数。 */
    const val NO_BOM_UTF16_MIN_NUL_EVIDENCE: Int = 2

    /** 单侧 0x00 字节数相对另一侧的最小倍数。 */
    const val NO_BOM_UTF16_ASYMMETRY_RATIO: Int = 4

    private const val REPLACEMENT_CHAR = '\uFFFD'
    private val UTF8_BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
    private val UTF16LE_BOM = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
    private val UTF16BE_BOM = byteArrayOf(0xFE.toByte(), 0xFF.toByte())

    /** 检测编码（不修改输入）。 */
    fun detect(bytes: ByteArray): TextEncoding = detectBom(bytes) ?: detectNoBom(bytes)

    /**
     * 解码字节数组。
     * @param forcedEncoding 非空时跳过自动检测，仅按指定字符集解码；若输入开头存在与该字符集
     *   匹配的 BOM 仍会被剥离并反映在返回的 [DecodedText.encoding] 中。
     */
    fun decode(bytes: ByteArray, forcedEncoding: TextEncoding? = null): DecodedText {
        val bomHit = detectBom(bytes)
        val encoding: TextEncoding
        val offset: Int
        if (forcedEncoding != null) {
            val bomMatchesForced = bomHit != null && bomHit.charset == forcedEncoding.charset
            encoding = if (bomMatchesForced) {
                TextEncoding.withBom(forcedEncoding.charset)
            } else {
                TextEncoding.withoutBom(forcedEncoding.charset)
            }
            offset = if (bomMatchesForced) bomBytes(forcedEncoding.charset).size else 0
        } else {
            val detected = bomHit ?: detectNoBom(bytes)
            encoding = detected
            offset = if (detected.hasBom) bomBytes(detected.charset).size else 0
        }
        if (offset >= bytes.size) {
            return DecodedText(text = "", encoding = encoding, malformedByteCount = 0)
        }
        val charset = charsetOf(encoding.charset)
        val (text, malformed) = decodeWithReplacement(bytes, offset, charset)
        return DecodedText(text = text, encoding = encoding, malformedByteCount = malformed)
    }

    /** 读取整个输入流后按 [decode] 解码（调用方负责在 IO 线程调用并关闭流）。 */
    fun decode(input: InputStream, forcedEncoding: TextEncoding? = null): DecodedText =
        decode(input.readBytes(), forcedEncoding)

    private fun detectBom(bytes: ByteArray): TextEncoding? = when {
        startsWith(bytes, UTF8_BOM) -> TextEncoding.UTF_8_BOM
        startsWith(bytes, UTF16LE_BOM) -> TextEncoding.UTF_16_LE_BOM
        startsWith(bytes, UTF16BE_BOM) -> TextEncoding.UTF_16_BE_BOM
        else -> null
    }

    private fun detectNoBom(bytes: ByteArray): TextEncoding {
        // 只检查偶数个字节，避免把半个 UTF-16 码元算进位置统计。
        val sampleLen = minOf(bytes.size, NO_BOM_UTF16_SAMPLE_BYTES) and 1.inv()
        if (sampleLen < 2) return TextEncoding.UTF_8
        var evenZeros = 0
        var oddZeros = 0
        for (i in 0 until sampleLen) {
            if (bytes[i].toInt() == 0) {
                if (i and 1 == 0) evenZeros++ else oddZeros++
            }
        }
        val looksLikeLe = oddZeros >= NO_BOM_UTF16_MIN_NUL_EVIDENCE &&
            oddZeros >= evenZeros * NO_BOM_UTF16_ASYMMETRY_RATIO
        val looksLikeBe = evenZeros >= NO_BOM_UTF16_MIN_NUL_EVIDENCE &&
            evenZeros >= oddZeros * NO_BOM_UTF16_ASYMMETRY_RATIO
        return when {
            looksLikeLe -> TextEncoding.UTF_16_LE
            looksLikeBe -> TextEncoding.UTF_16_BE
            else -> TextEncoding.UTF_8
        }
    }

    private fun bomBytes(charset: TextCharset): ByteArray = when (charset) {
        TextCharset.UTF_8 -> UTF8_BOM
        TextCharset.UTF_16_LE -> UTF16LE_BOM
        TextCharset.UTF_16_BE -> UTF16BE_BOM
    }

    private fun charsetOf(charset: TextCharset): Charset = when (charset) {
        TextCharset.UTF_8 -> StandardCharsets.UTF_8
        TextCharset.UTF_16_LE -> StandardCharsets.UTF_16LE
        TextCharset.UTF_16_BE -> StandardCharsets.UTF_16BE
    }

    private fun startsWith(bytes: ByteArray, prefix: ByteArray): Boolean {
        if (bytes.size < prefix.size) return false
        for (i in prefix.indices) {
            if (bytes[i] != prefix[i]) return false
        }
        return true
    }

    /**
     * 以 REPORT 模式驱动解码器，遇到非法/不可映射序列时手工跳过该序列并追加 U+FFFD，
     * 从而在不抛异常的前提下精确统计损坏序列数。
     */
    private fun decodeWithReplacement(bytes: ByteArray, offset: Int, charset: Charset): Pair<String, Int> {
        val decoder = charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val input = ByteBuffer.wrap(bytes, offset, bytes.size - offset)
        val out = CharBuffer.allocate(8192)
        val sb = StringBuilder(bytes.size - offset)
        var malformed = 0
        var eof = false
        while (!eof) {
            val result = decoder.decode(input, out, true)
            drain(out, sb)
            when {
                result.isUnderflow -> eof = true
                result.isOverflow -> Unit
                else -> {
                    // isMalformed / isUnmappable：跳过非法字节序列并替换为一个 U+FFFD。
                    val skip = result.length().let { if (it > 0) it else 1 }
                    input.position(minOf(input.limit(), input.position() + skip))
                    sb.append(REPLACEMENT_CHAR)
                    malformed++
                    decoder.reset()
                }
            }
        }
        while (true) {
            val result = decoder.flush(out)
            drain(out, sb)
            when {
                result.isUnderflow -> break
                result.isOverflow -> continue
                else -> {
                    sb.append(REPLACEMENT_CHAR)
                    malformed++
                    break
                }
            }
        }
        return sb.toString() to malformed
    }

    private fun drain(out: CharBuffer, sb: StringBuilder) {
        out.flip()
        if (out.hasRemaining()) sb.append(out)
        out.clear()
    }
}
