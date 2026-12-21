package com.personal.offlinevocab.core.network

import com.personal.offlinevocab.core.model.OnlineMeaning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A12：Free Dictionary API 响应解析器纯 JVM 测试（使用合成 JSON 夹具，不访问公网）。 */
class FreeDictionaryApiResponseParserTest {

    @Test
    fun parse_validArray_mapsPhoneticAndMeaningsFilteringBlankDefinitions() {
        val body = """
            [
              {
                "word": "hello",
                "phonetic": "həˈləʊ",
                "phonetics": [{"text": "/həˈləʊ/"}, {"text": ""}],
                "meanings": [
                  {
                    "partOfSpeech": "noun",
                    "definitions": [
                      {"definition": "A greeting."},
                      {"definition": "   "},
                      {"definition": "An utterance used to greet."}
                    ]
                  },
                  {
                    "partOfSpeech": "verb",
                    "definitions": [{"definition": "To greet with hello."}]
                  }
                ],
                "license": {"name": "CC BY-SA 3.0", "url": "https://creativecommons.org/licenses/by-sa/3.0"},
                "sourceUrls": ["https://en.wiktionary.org/wiki/hello"]
              }
            ]
        """.trimIndent()
        val outcome = FreeDictionaryApiResponseParser.parse(body)
        assertTrue(outcome is OnlineLookupOutcome.Success)
        val success = outcome as OnlineLookupOutcome.Success
        assertEquals("həˈləʊ", success.phonetic)
        assertEquals(
            listOf(
                OnlineMeaning(partOfSpeech = "noun", definitions = listOf("A greeting.", "An utterance used to greet.")),
                OnlineMeaning(partOfSpeech = "verb", definitions = listOf("To greet with hello.")),
            ),
            success.meanings,
        )
    }

    @Test
    fun parse_fallsBackToFirstNonBlankPhoneticsText() {
        val body = """
            [{"word":"hi","phonetics":[{"audio":"x.mp3"},{"text":"  "},{"text":"/haɪ/"}],
              "meanings":[{"partOfSpeech":"interjection","definitions":[{"definition":"A greeting."}]}]}]
        """.trimIndent()
        val success = FreeDictionaryApiResponseParser.parse(body) as OnlineLookupOutcome.Success
        assertEquals("/haɪ/", success.phonetic)
    }

    @Test
    fun parse_missingPhonetic_returnsEmptyString() {
        val body = """
            [{"word":"hi","meanings":[{"partOfSpeech":"n","definitions":[{"definition":"x"}]}]}]
        """.trimIndent()
        val success = FreeDictionaryApiResponseParser.parse(body) as OnlineLookupOutcome.Success
        assertEquals("", success.phonetic)
    }

    @Test
    fun parse_multipleEntries_mergesSamePartOfSpeechInOrderAndDeduplicatesDefinitions() {
        val body = """
            [
              {"word":"run","meanings":[{"partOfSpeech":"verb","definitions":[{"definition":"To move fast."},{"definition":"To operate."}]}]},
              {"word":"run","meanings":[
                {"partOfSpeech":"noun","definitions":[{"definition":"An act of running."}]},
                {"partOfSpeech":"verb","definitions":[{"definition":"To operate."},{"definition":"To flow."}]}
              ]}
            ]
        """.trimIndent()
        val success = FreeDictionaryApiResponseParser.parse(body) as OnlineLookupOutcome.Success
        assertEquals(
            listOf(
                OnlineMeaning("verb", listOf("To move fast.", "To operate.", "To flow.")),
                OnlineMeaning("noun", listOf("An act of running.")),
            ),
            success.meanings,
        )
    }

    @Test
    fun parse_emptyCollection_orNoUsableDefinitions_returnsNoEntry() {
        assertTrue(FreeDictionaryApiResponseParser.parse("[]") == OnlineLookupOutcome.NoEntry)
        assertTrue(
            FreeDictionaryApiResponseParser.parse("""[{"word":"x","meanings":[]}]""") == OnlineLookupOutcome.NoEntry,
        )
        assertTrue(
            FreeDictionaryApiResponseParser.parse(
                """[{"word":"x","meanings":[{"partOfSpeech":"n","definitions":[{"definition":"  "}]}]}]""",
            ) == OnlineLookupOutcome.NoEntry,
        )
        assertTrue(
            FreeDictionaryApiResponseParser.parse("""[{"word":"x"}]""") == OnlineLookupOutcome.NoEntry,
        )
    }

    @Test
    fun parse_malformedOrWrongShape_returnsParseFailure() {
        val badBodies = listOf(
            "",
            "   ",
            "not json",
            "[{",
            "{}",
            """{"title":"No Definitions Found","message":"Sorry pal"}""",
            "null",
            "123",
            "\"hello\"",
            "[1,2,3]",
            "[null]",
            "<html>error</html>",
        )
        for (body in badBodies) {
            val outcome = FreeDictionaryApiResponseParser.parse(body)
            assertTrue(
                "expected PARSE failure for <$body> but was $outcome",
                outcome is OnlineLookupOutcome.Failure &&
                    outcome.failure.kind == OnlineLookupFailureKind.PARSE,
            )
        }
    }
}
