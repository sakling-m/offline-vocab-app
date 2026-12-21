package com.personal.offlinevocab.core.network

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** A12：在线查词配置（只允许 HTTPS、3 秒超时上限、可配置端点、默认禁用）纯 JVM 测试。 */
class OnlineLookupConfigTest {

    @Test
    fun defaultFreeDictionaryApiConfig_isHttpsButDisabledWithThreeSecondTimeout() {
        val config = OnlineLookupConfig.freeDictionaryApiDefault()
        assertFalse(config.enabled)
        assertEquals(3_000, config.timeoutMs)
        assertEquals("Free Dictionary API", config.sourceName)
        assertTrue(config.endpointTemplate.startsWith("https://"))
        assertTrue(config.isValidEndpoint())
        assertEquals(
            "https://api.dictionaryapi.dev/api/v2/entries/en/hello",
            config.buildUrl("hello"),
        )
    }

    @Test
    fun freeDictionaryApi_explicitEnabledFlag_isRespected() {
        assertTrue(OnlineLookupConfig.freeDictionaryApi(enabled = true).enabled)
        assertFalse(OnlineLookupConfig.freeDictionaryApi(enabled = false).enabled)
    }

    @Test
    fun isValidHttpsTemplate_rejectsNonHttpsAndBadTemplates() {
        val invalid = listOf(
            "",
            "   ",
            "http://api.example.test/en/{word}",
            "ftp://api.example.test/en/{word}",
            "//api.example.test/en/{word}",
            "https://api.example.test/en/word",
            "https:///en/{word}",
            "https://user:pass@api.example.test/en/{word}",
            "not a url {word}",
            "https://api.example.test/en/{word} extra",
        )
        for (template in invalid) {
            assertFalse("expected invalid: <$template>", OnlineLookupConfig.isValidHttpsTemplate(template))
        }
        val valid = listOf(
            "https://api.example.test/en/{word}",
            "HTTPS://API.EXAMPLE.TEST/en/{word}",
            "  https://api.example.test/en/{word}  ",
        )
        for (template in valid) {
            assertTrue("expected valid: <$template>", OnlineLookupConfig.isValidHttpsTemplate(template))
        }
    }

    @Test
    fun buildUrl_encodesOnlyWordAsPathSegment() {
        val config = OnlineLookupConfig(
            endpointTemplate = "https://dict.example.test/api/v1/lookup/{word}",
            sourceName = "示例词典",
            enabled = true,
        )
        assertEquals("https://dict.example.test/api/v1/lookup/hello", config.buildUrl("hello"))
        assertEquals("https://dict.example.test/api/v1/lookup/ice%20cream", config.buildUrl("ice cream"))
        assertEquals("https://dict.example.test/api/v1/lookup/a%2Fo", config.buildUrl("a/o"))
        assertEquals("https://dict.example.test/api/v1/lookup/x%3Fy%23z%26w%3D1", config.buildUrl("x?y#z&w=1"))
        assertEquals("https://dict.example.test/api/v1/lookup/caf%C3%A9", config.buildUrl("café"))
        assertEquals("https://dict.example.test/api/v1/lookup/hello", config.buildUrl("  hello  "))
    }

    @Test
    fun buildUrl_rejectsNonHttpsOrMissingPlaceholder() {
        val http = OnlineLookupConfig(endpointTemplate = "http://dict.example.test/{word}", enabled = true)
        try {
            http.buildUrl("hello")
            fail("expected IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            // expected
        }
        val noPlaceholder = OnlineLookupConfig(endpointTemplate = "https://dict.example.test/fixed", enabled = true)
        try {
            noPlaceholder.buildUrl("hello")
            fail("expected IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun timeout_mustBeWithinOneToThreeThousandMillis() {
        try {
            OnlineLookupConfig(endpointTemplate = "https://x.test/{word}", timeoutMs = 0)
            fail("expected IllegalArgumentException for 0")
        } catch (e: IllegalArgumentException) {
            // expected
        }
        try {
            OnlineLookupConfig(endpointTemplate = "https://x.test/{word}", timeoutMs = 3_001)
            fail("expected IllegalArgumentException for > 3000")
        } catch (e: IllegalArgumentException) {
            // expected
        }
        assertEquals(3_000, OnlineLookupConfig(endpointTemplate = "https://x.test/{word}", timeoutMs = 3_000).timeoutMs)
    }

    @Test
    fun factory_disabledOrInvalidConfig_returnsUnavailableSourceWithoutNetwork() = runBlocking {
        val defaultSource = OnlineLookupDataSourceFactory.createDefault()
        assertFalse(defaultSource.isAvailable)
        val outcome = defaultSource.lookup("hello")
        assertTrue(outcome is OnlineLookupOutcome.Failure)
        assertEquals(
            OnlineLookupFailureKind.UNAVAILABLE,
            (outcome as OnlineLookupOutcome.Failure).failure.kind,
        )

        val httpConfig = OnlineLookupConfig(
            endpointTemplate = "http://dict.example.test/{word}",
            sourceName = "HTTP 源",
            enabled = true,
        )
        val httpSource = OnlineLookupDataSourceFactory.create(httpConfig)
        assertFalse(httpSource.isAvailable)
        val httpOutcome = httpSource.lookup("hello")
        assertTrue(httpOutcome is OnlineLookupOutcome.Failure)
        assertEquals(
            OnlineLookupFailureKind.UNAVAILABLE,
            (httpOutcome as OnlineLookupOutcome.Failure).failure.kind,
        )
    }

    @Test
    fun factory_enabledHttpsConfig_returnsAvailableHttpSourceWithConfiguredName() {
        val config = OnlineLookupConfig(
            endpointTemplate = "https://dict.example.test/api/{word}",
            sourceName = "自定义在线词典",
            enabled = true,
        )
        val source = OnlineLookupDataSourceFactory.create(config)
        assertTrue(source.isAvailable)
        assertEquals("自定义在线词典", source.sourceName)
        assertTrue(source is HttpOnlineLookupDataSource)
    }
}
