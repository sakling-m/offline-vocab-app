package com.personal.offlinevocab.core.network

import com.personal.offlinevocab.core.model.OnlineMeaning
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/** 在线查词响应解析器接口（A12；不同在线接口可实现各自的解析器并由数据源注入）。 */
fun interface OnlineLookupResponseParser {
    /** 解析 200 响应体：成功返回 [OnlineLookupOutcome.Success]，无词条返回 NoEntry，结构错误返回 Failure(PARSE)。 */
    fun parse(body: String): OnlineLookupOutcome
}

/**
 * Free Dictionary API（`/api/v2/entries/en/{word}`）响应解析器（A12；使用 Android 自带 org.json）。
 *
 * 响应为 JSON 数组，每个元素可包含 `phonetic`、`phonetics[].text`、`meanings[].partOfSpeech`、
 * `meanings[].definitions[].definition` 等字段（其余字段忽略，不保存 license/sourceUrls）。
 * - 音标：优先顶层 `phonetic`，为空时取 `phonetics[].text` 首个非空值；
 * - 释义：按 partOfSpeech 合并且保持首次出现顺序，过滤空白定义并去重；
 * - 顶层空数组、没有任何有效定义 → [OnlineLookupOutcome.NoEntry]（空结果，不缓存）；
 * - 空响应体、非 JSON、顶层不是数组、数组内没有任何对象 → [OnlineLookupOutcome.Failure]（PARSE）。
 */
object FreeDictionaryApiResponseParser : OnlineLookupResponseParser {

    override fun parse(body: String): OnlineLookupOutcome {
        val text = body.trim()
        if (text.isEmpty()) return parseFailure()
        return try {
            val root = JSONTokener(text).nextValue()
            if (root !is JSONArray) return parseFailure()
            if (root.length() == 0) return OnlineLookupOutcome.NoEntry

            var objectCount = 0
            var phonetic = ""
            val grouped = LinkedHashMap<String, MutableList<String>>()
            for (i in 0 until root.length()) {
                val entry = root.optJSONObject(i) ?: continue
                objectCount++
                if (phonetic.isEmpty()) {
                    phonetic = extractPhonetic(entry)
                }
                val meaningsArray = entry.optJSONArray(KEY_MEANINGS) ?: continue
                for (j in 0 until meaningsArray.length()) {
                    val meaningObj = meaningsArray.optJSONObject(j) ?: continue
                    val partOfSpeech = meaningObj.optString(KEY_PART_OF_SPEECH, "").trim()
                    val definitionsArray = meaningObj.optJSONArray(KEY_DEFINITIONS) ?: continue
                    val definitions = grouped.getOrPut(partOfSpeech) { ArrayList() }
                    for (k in 0 until definitionsArray.length()) {
                        val definitionObj = definitionsArray.optJSONObject(k) ?: continue
                        val definition = definitionObj.optString(KEY_DEFINITION, "").trim()
                        if (definition.isNotEmpty() && definition !in definitions) {
                            definitions.add(definition)
                        }
                    }
                }
            }
            if (objectCount == 0) return parseFailure()
            val meanings = grouped.entries
                .filter { it.value.isNotEmpty() }
                .map { OnlineMeaning(partOfSpeech = it.key, definitions = it.value) }
            if (meanings.isEmpty()) return OnlineLookupOutcome.NoEntry
            OnlineLookupOutcome.Success(phonetic = phonetic, meanings = meanings)
        } catch (e: JSONException) {
            parseFailure()
        } catch (e: RuntimeException) {
            parseFailure()
        }
    }

    private fun extractPhonetic(entry: JSONObject): String {
        val direct = entry.optString(KEY_PHONETIC, "").trim()
        if (direct.isNotEmpty()) return direct
        val phonetics = entry.optJSONArray(KEY_PHONETICS) ?: return ""
        for (i in 0 until phonetics.length()) {
            val item = phonetics.optJSONObject(i) ?: continue
            val text = item.optString(KEY_TEXT, "").trim()
            if (text.isNotEmpty()) return text
        }
        return ""
    }

    private fun parseFailure(): OnlineLookupOutcome =
        OnlineLookupOutcome.Failure(OnlineLookupFailure(OnlineLookupFailureKind.PARSE))

    private const val KEY_MEANINGS = "meanings"
    private const val KEY_PART_OF_SPEECH = "partOfSpeech"
    private const val KEY_DEFINITIONS = "definitions"
    private const val KEY_DEFINITION = "definition"
    private const val KEY_PHONETIC = "phonetic"
    private const val KEY_PHONETICS = "phonetics"
    private const val KEY_TEXT = "text"
}
