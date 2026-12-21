package com.personal.offlinevocab.core.network

import com.personal.offlinevocab.core.model.OnlineLookupResult
import com.personal.offlinevocab.core.model.OnlineMeaning
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A12：OnlineLookupResult 的 JSON 编解码（online_lookup_cache.result_json 格式）纯 JVM 测试。 */
class OnlineLookupJsonTest {

    private val sample = OnlineLookupResult(
        query = "hello",
        phonetic = "həˈləʊ",
        meanings = listOf(
            OnlineMeaning(partOfSpeech = "noun", definitions = listOf("A greeting.", "An utterance used to greet.")),
            OnlineMeaning(partOfSpeech = "verb", definitions = listOf("To greet with \"hello\".")),
        ),
        sourceName = "Free Dictionary API",
        fetchedAt = 1_797_732_000_000L,
    )

    @Test
    fun encode_producesExpectedKeysAndValues() {
        val json = OnlineLookupJson.encode(sample)
        val root = JSONObject(json)
        assertEquals("hello", root.getString("query"))
        assertEquals("həˈləʊ", root.getString("phonetic"))
        assertEquals("Free Dictionary API", root.getString("sourceName"))
        assertEquals(1_797_732_000_000L, root.getLong("fetchedAt"))
        val meanings = root.getJSONArray("meanings")
        assertEquals(2, meanings.length())
        assertEquals("noun", meanings.getJSONObject(0).getString("partOfSpeech"))
        assertEquals("A greeting.", meanings.getJSONObject(0).getJSONArray("definitions").getString(0))
        assertEquals("verb", meanings.getJSONObject(1).getString("partOfSpeech"))
    }

    @Test
    fun encodeDecode_roundTrip_preservesAllFields() {
        val encoded = OnlineLookupJson.encode(sample)
        val decoded = OnlineLookupJson.decode(encoded)
        assertEquals(sample, decoded)
    }

    @Test
    fun encodeDecode_roundTrip_withEmptyOptionalFieldsAndUnicode() {
        val result = OnlineLookupResult(
            query = "café",
            phonetic = "",
            meanings = listOf(
                OnlineMeaning(partOfSpeech = "", definitions = listOf("n. 咖啡馆\n第二行", "含引号 \"x\" 与反斜杠 \\")),
            ),
            sourceName = "测试来源",
            fetchedAt = 42L,
        )
        val decoded = OnlineLookupJson.decode(OnlineLookupJson.encode(result))
        assertEquals(result, decoded)
    }

    @Test
    fun decode_ignoresUnknownFields() {
        val json = """
            {"query":"hi","phonetic":"","meanings":[{"partOfSpeech":"n","definitions":["x"],"extra":1}],
             "sourceName":"S","fetchedAt":7,"license":{"name":"CC"},"unknown":[1,2]}
        """.trimIndent()
        val decoded = OnlineLookupJson.decode(json)
        assertNotNull(decoded)
        val result = decoded ?: error("expected non-null decode result")
        assertEquals("hi", result.query)
        assertEquals(7L, result.fetchedAt)
    }

    @Test
    fun decode_malformedOrMissingRequiredFields_returnsNull() {
        val invalid = listOf(
            null,
            "",
            "   ",
            "not json",
            "{",
            "[]",
            "{}",
            "{\"query\":\"hi\"}",
            "{\"query\":\"\",\"meanings\":[{\"partOfSpeech\":\"n\",\"definitions\":[\"x\"]}]}",
            "{\"query\":\"hi\",\"meanings\":[]}",
            "{\"query\":\"hi\",\"meanings\":\"bad\"}",
            "null",
        )
        for (json in invalid) {
            assertNull("expected null for <$json>", OnlineLookupJson.decode(json))
        }
    }

    @Test
    fun decode_handlesNonStringDefinitionByIgnoringNullAndConvertingNumbers() {
        val json = """
            {"query":"hi","meanings":[{"partOfSpeech":"n","definitions":["a",null,2,""]}],
             "sourceName":"S","fetchedAt":1}
        """.trimIndent()
        val decoded = OnlineLookupJson.decode(json)
        assertNotNull(decoded)
        assertEquals(listOf("a", "2"), decoded!!.meanings.single().definitions)
    }

    @Test
    fun encode_containsNoRawNewlinesInStringValues() {
        val encoded = OnlineLookupJson.encode(sample)
        assertTrue(encoded.contains("\"query\":\"hello\""))
        assertTrue(encoded.isNotBlank())
        assertEquals(0, encoded.lines().size - 1)
    }
}
