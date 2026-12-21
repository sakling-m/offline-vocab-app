package com.personal.offlinevocab.core.network

import com.personal.offlinevocab.core.model.OnlineLookupResult
import com.personal.offlinevocab.core.model.OnlineMeaning
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * `OnlineLookupResult` 的 JSON 编解码（A12；写入 `online_lookup_cache.result_json` 的格式，使用 Android 自带 org.json）。
 *
 * 格式（字段顺序不保证，解析按 key）：
 * ```json
 * {
 *   "query": "hello",
 *   "phonetic": "/həˈləʊ/",
 *   "meanings": [
 *     { "partOfSpeech": "noun", "definitions": ["A greeting."] }
 *   ],
 *   "sourceName": "Free Dictionary API",
 *   "fetchedAt": 1797732000000
 * }
 * ```
 * 解码遇到空串、非法 JSON、缺少 query 或 meanings 为空时返回 null（调用方按缓存未命中处理）。
 */
object OnlineLookupJson {
    const val KEY_QUERY = "query"
    const val KEY_PHONETIC = "phonetic"
    const val KEY_MEANINGS = "meanings"
    const val KEY_PART_OF_SPEECH = "partOfSpeech"
    const val KEY_DEFINITIONS = "definitions"
    const val KEY_SOURCE_NAME = "sourceName"
    const val KEY_FETCHED_AT = "fetchedAt"

    /** 序列化 OnlineLookupResult（包含所有字段与 fetchedAt）。 */
    fun encode(result: OnlineLookupResult): String {
        val root = JSONObject()
        root.put(KEY_QUERY, result.query)
        root.put(KEY_PHONETIC, result.phonetic)
        val meaningsArray = JSONArray()
        for (meaning in result.meanings) {
            val meaningObj = JSONObject()
            meaningObj.put(KEY_PART_OF_SPEECH, meaning.partOfSpeech)
            val definitionsArray = JSONArray()
            for (definition in meaning.definitions) {
                definitionsArray.put(definition)
            }
            meaningObj.put(KEY_DEFINITIONS, definitionsArray)
            meaningsArray.put(meaningObj)
        }
        root.put(KEY_MEANINGS, meaningsArray)
        root.put(KEY_SOURCE_NAME, result.sourceName)
        root.put(KEY_FETCHED_AT, result.fetchedAt)
        return root.toString()
    }

    /** 反序列化；格式不合法或缺少必需内容时返回 null（视为缓存未命中/损坏）。 */
    fun decode(json: String?): OnlineLookupResult? {
        if (json.isNullOrBlank()) return null
        return try {
            val root = JSONObject(json)
            val query = root.optString(KEY_QUERY, "").trim()
            if (query.isEmpty()) return null
            val meaningsArray = root.optJSONArray(KEY_MEANINGS) ?: return null
            val meanings = ArrayList<OnlineMeaning>(meaningsArray.length())
            for (i in 0 until meaningsArray.length()) {
                val meaningObj = meaningsArray.optJSONObject(i) ?: continue
                val partOfSpeech = meaningObj.optString(KEY_PART_OF_SPEECH, "")
                val definitions = ArrayList<String>()
                val definitionsArray = meaningObj.optJSONArray(KEY_DEFINITIONS)
                if (definitionsArray != null) {
                    for (j in 0 until definitionsArray.length()) {
                        val raw = definitionsArray.opt(j)
                        if (raw != null && raw != JSONObject.NULL) {
                            val value = raw as? String ?: raw.toString()
                            if (value.isNotEmpty()) definitions.add(value)
                        }
                    }
                }
                meanings.add(OnlineMeaning(partOfSpeech = partOfSpeech, definitions = definitions))
            }
            if (meanings.isEmpty()) return null
            OnlineLookupResult(
                query = query,
                phonetic = root.optString(KEY_PHONETIC, ""),
                meanings = meanings,
                sourceName = root.optString(KEY_SOURCE_NAME, ""),
                fetchedAt = root.optLong(KEY_FETCHED_AT, 0L),
            )
        } catch (e: JSONException) {
            null
        } catch (e: RuntimeException) {
            null
        }
    }
}
