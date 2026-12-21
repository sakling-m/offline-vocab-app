package com.personal.offlinevocab.feature.lookup.domain

/**
 * A11c 英文文本切分后的 token：覆盖原文连续区间 [start, endExclusive)。
 * [word] 非空表示可点词的英文单词；为 null 表示空白/标点/数字等非单词片段。
 */
data class EnglishTextToken(
    val text: String,
    val start: Int,
    val endExclusive: Int,
    val word: String?,
)

/**
 * A11c App 内点词辅助（纯 Kotlin，无 Android 依赖）：
 * - [tokenize] 把文本完整切成「单词 token」与「非单词 token」，所有 token 拼接即原文；
 *   单词由 Unicode 字母组成（如 café、波斯语字母），允许词内直/弯单引号或连字符
 *   （仅当两侧都是字母时，如 don't / well-known 属于同一个单词）；
 * - [extractWordAt] 按下标取所在单词（配合 TextLayoutResult.getOffsetForPosition 使用），非单词字符返回 null；
 * - [words] 按顺序返回文本中的全部单词。
 */
object WordTokenExtractor {

    fun tokenize(text: String): List<EnglishTextToken> {
        if (text.isEmpty()) return emptyList()
        val tokens = ArrayList<EnglishTextToken>()
        val n = text.length
        var i = 0
        while (i < n) {
            val start = i
            if (text[i].isLetter()) {
                i++
                while (i < n) {
                    val c = text[i]
                    if (c.isLetter()) {
                        i++
                    } else if ((c == '\'' || c == '’' || c == '-') && i + 1 < n && text[i + 1].isLetter()) {
                        i++
                    } else {
                        break
                    }
                }
                val word = text.substring(start, i)
                tokens.add(EnglishTextToken(text = word, start = start, endExclusive = i, word = word))
            } else {
                i++
                while (i < n && !text[i].isLetter()) i++
                tokens.add(EnglishTextToken(text = text.substring(start, i), start = start, endExclusive = i, word = null))
            }
        }
        return tokens
    }

    fun words(text: String): List<String> = tokenize(text).mapNotNull { it.word }

    /**
     * 取 [offset] 所在单词；[offset] 等于文本长度时按最后一个字符处理；
     * 空文本或 [offset] 越界（< 0 或 > text.length）返回 null；点在非单词字符上返回 null。
     */
    fun extractWordAt(text: String, offset: Int): String? {
        if (text.isEmpty() || offset < 0 || offset > text.length) return null
        val index = if (offset == text.length) text.length - 1 else offset
        val token = tokenize(text).firstOrNull { index >= it.start && index < it.endExclusive }
        return token?.word
    }
}
