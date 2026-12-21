package com.personal.offlinevocab.core.practice

import com.personal.offlinevocab.core.model.RandomSource
import com.personal.offlinevocab.core.model.SessionOption
import com.personal.offlinevocab.core.model.Word
import kotlin.math.abs

/**
 * 选项生成器（A05，供 A08 的 CHOICE_MEANING / LISTEN_CHOICE 关卡使用；纯 Kotlin，随机源注入）。
 *
 * - 看词选义：正确项 + (optionCount-1) 个干扰项，干扰项文本 = 候选词释义第一行；
 *   排除与正确项相同拼写/相同 id 的词，以及第一行释义与正确项相同的词；干扰项文本也去重；
 *   优先同词性（[primaryPos] 解析 word.pos），不足再取其它词性。
 * - 听音选词：干扰项为英文拼写；优先同首字母且长度差 <= 3 的词，不足再取其它词。
 * - 候选不足时返回实际可用的选项（可能少于 optionCount），绝不编造虚假释义/单词。
 * - 选项 id = 单词 id 字符串，wordId = 单词 id；正确项可通过 `option.wordId == correct.id` 识别。
 * - 最终选项顺序用 rng 洗牌；固定种子（见 [seedFor]）输出可完全复现。
 */
object OptionPicker {
    const val DEFAULT_OPTION_COUNT = 4
    const val SPELLING_MAX_LENGTH_DIFF = 3

    /** 蓝图 §7.3：种子 = wordId * 31 + stepIndex。 */
    fun seedFor(wordId: Long, stepIndex: Int): Long = wordId * 31L + stepIndex

    /** 解析 word.pos（如 "n:46/v:54"）中权重最高的词性标签；无有效 pos 返回 null。 */
    fun primaryPos(word: Word): String? {
        val raw = word.pos.trim()
        if (raw.isEmpty()) return null
        var bestTag: String? = null
        var bestWeight = -1.0
        for (part in raw.split('/')) {
            val pieces = part.trim().split(':', limit = 2)
            val tag = pieces[0].trim().lowercase()
            if (tag.isEmpty()) continue
            val weight = pieces.getOrNull(1)?.trim()?.toDoubleOrNull() ?: 0.0
            if (weight > bestWeight) {
                bestWeight = weight
                bestTag = tag
            }
        }
        return bestTag
    }

    fun pickMeaningOptions(
        correct: Word,
        candidates: List<Word>,
        optionCount: Int = DEFAULT_OPTION_COUNT,
        rng: RandomSource,
    ): List<SessionOption> {
        val correctText = correct.firstTranslationLine()
        val correctOption = SessionOption(id = correct.id.toString(), text = correctText, wordId = correct.id)
        val need = optionCount - 1
        if (need <= 0) return listOf(correctOption)

        val correctPos = primaryPos(correct)
        val seenTexts = HashSet<String>().apply { add(correctText) }
        val samePos = ArrayList<Word>()
        val otherPos = ArrayList<Word>()

        for (word in candidates.shuffledWith(rng)) {
            if (word.id == correct.id || word.spelling.equals(correct.spelling, ignoreCase = true)) continue
            val text = word.firstTranslationLine()
            if (text.isBlank() || !seenTexts.add(text)) continue
            if (correctPos != null && primaryPos(word) == correctPos) samePos.add(word) else otherPos.add(word)
        }

        val fromSamePos = samePos.take(need)
        val fromOtherPos = otherPos.take(need - fromSamePos.size)
        val distractors = fromSamePos + fromOtherPos
        val options = ArrayList<SessionOption>(1 + distractors.size)
        options.add(correctOption)
        distractors.forEach { w ->
            options.add(SessionOption(id = w.id.toString(), text = w.firstTranslationLine(), wordId = w.id))
        }
        return options.shuffledWith(rng)
    }

    fun pickSpellingOptions(
        correct: Word,
        candidates: List<Word>,
        optionCount: Int = DEFAULT_OPTION_COUNT,
        rng: RandomSource,
    ): List<SessionOption> {
        val correctOption = SessionOption(id = correct.id.toString(), text = correct.spelling, wordId = correct.id)
        val need = optionCount - 1
        if (need <= 0) return listOf(correctOption)

        val correctFirst = correct.spelling.firstOrNull()?.lowercaseChar()
        val seenSpellings = HashSet<String>().apply { add(correct.spelling.lowercase()) }
        val preferred = ArrayList<Word>()
        val others = ArrayList<Word>()

        for (word in candidates.shuffledWith(rng)) {
            if (word.id == correct.id || word.spelling.equals(correct.spelling, ignoreCase = true)) continue
            if (!seenSpellings.add(word.spelling.lowercase())) continue
            val sameFirst = correctFirst != null && word.spelling.firstOrNull()?.lowercaseChar() == correctFirst
            val closeLength = abs(word.spelling.length - correct.spelling.length) <= SPELLING_MAX_LENGTH_DIFF
            if (sameFirst && closeLength) preferred.add(word) else others.add(word)
        }

        val chosen = ArrayList<Word>(need)
        for (w in preferred) {
            if (chosen.size >= need) break
            chosen.add(w)
        }
        for (w in others) {
            if (chosen.size >= need) break
            chosen.add(w)
        }
        val options = ArrayList<SessionOption>(1 + chosen.size)
        options.add(correctOption)
        chosen.forEach { w -> options.add(SessionOption(id = w.id.toString(), text = w.spelling, wordId = w.id)) }
        return options.shuffledWith(rng)
    }

    /** Fisher–Yates 洗牌（rng 注入，固定种子可复现）。 */
    private fun <T> List<T>.shuffledWith(rng: RandomSource): List<T> {
        val arr = toMutableList()
        for (i in arr.size - 1 downTo 1) {
            val j = rng.nextInt(i + 1)
            val tmp = arr[i]
            arr[i] = arr[j]
            arr[j] = tmp
        }
        return arr
    }
}
