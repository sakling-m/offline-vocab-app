package com.personal.offlinevocab.feature.settings.backup

import com.personal.offlinevocab.core.model.BACKUP_SCHEMA_VERSION
import com.personal.offlinevocab.core.model.BackupCounts
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A14b 备份 JSON v3 编解码/版本/校验/计数纯 JVM 单测。 */
class BackupJsonCodecTest {

    private fun fullSettings(): Map<String, String> = linkedMapOf(
        BackupSettingKeys.DAILY_NEW to "35",
        BackupSettingKeys.DAILY_REVIEW_LIMIT to "300",
        BackupSettingKeys.AUTO_PRONOUNCE to "false",
        BackupSettingKeys.SPEECH_RATE to "1.25",
        BackupSettingKeys.SHOW_ENGLISH_DEFINITION to "true",
        BackupSettingKeys.THEME_MODE to "dark",
        BackupSettingKeys.FONT_SCALE to "1.15",
        BackupSettingKeys.FONT_FAMILY to "serif",
        BackupSettingKeys.PASS_STREAK to "4",
        BackupSettingKeys.AUTO_GRADUATE_THRESHOLD_DAYS to "45",
        BackupSettingKeys.ONBOARDING_DONE to "true",
        BackupSettingKeys.ONLINE_LOOKUP_ENABLED to "false",
        BackupSettingKeys.ONLINE_LOOKUP_AUTO to "true",
        BackupSettingKeys.LISTEN_INTERVAL_SECONDS to "4",
        BackupSettingKeys.LISTEN_KEEP_SCREEN_ON to "false",
        BackupSettingKeys.SIMPLE_MODE to "true",
        BackupSettingKeys.REMINDER_ENABLED to "true",
        BackupSettingKeys.REMINDER_MINUTES to "905",
    )

    private fun samplePayload(includeLookupHistory: Boolean = true): BackupPayload = BackupPayload(
        schemaVersion = BACKUP_SCHEMA_VERSION,
        exportedAt = 1797732000000L,
        appVersion = "0.1.0",
        includeLookupHistory = includeLookupHistory,
        activeBookCode = "custom-3",
        settings = fullSettings(),
        words = listOf(
            BackupWordRecord(
                spelling = "zzznew",
                translation = "自定义新词释义",
                sw = "zzznew",
                phonetic = "",
                definition = "",
                pos = "",
                collins = 0,
                oxford = 0,
                bnc = null,
                frq = 12,
                tag = "",
                source = "import",
            ),
        ),
        books = listOf(
            BackupBookRecord(
                code = "custom-3",
                name = "我的词书",
                source = "import",
                createdAt = 1797731000000L,
                words = listOf(
                    BackupBookWordRecord("apple", "苹果", 1),
                    BackupBookWordRecord("zzznew", "自定义新词释义", 2),
                ),
            ),
        ),
        bookProgress = listOf(
            BackupBookProgressRecord(bookCode = "cet4", cursor = 1, startedAt = 1797645600000L),
            BackupBookProgressRecord(bookCode = "custom-3", cursor = 2, startedAt = 1797732000000L),
        ),
        bookUnitRanges = listOf(
            BackupBookUnitRangeRecord(bookCode = "cet4", startPos = 2, endPos = 4),
            BackupBookUnitRangeRecord(bookCode = "custom-3", startPos = 1, endPos = 2),
        ),
        studyStates = listOf(
            BackupStudyStateRecord(
                spelling = "apple",
                status = "REVIEW",
                stability = 1.5,
                difficulty = 5.25,
                dueAt = 1797732000000L,
                lastReviewAt = 1797731000000L,
                reps = 2,
                lapses = 1,
                masteredAt = null,
                masteredBy = null,
            ),
            BackupStudyStateRecord(
                spelling = "banana",
                status = "MASTERED",
                stability = 0.0,
                difficulty = 5.0,
                dueAt = Long.MAX_VALUE,
                lastReviewAt = 1797732000000L,
                reps = 0,
                lapses = 0,
                masteredAt = 1797732000000L,
                masteredBy = "MANUAL",
            ),
        ),
        reviewLogs = listOf(
            BackupReviewLogRecord("apple", "LEARN", 3, 0.0, 1.0, 1797645600000L),
            BackupReviewLogRecord("apple", "REVIEW", 1, 1.0, 2.0, 1797732000000L),
            BackupReviewLogRecord("apple", "REVIEW_VERIFY", 1, 0.0, 0.0, 1797732000000L),
        ),
        dailyStats = listOf(
            BackupDailyStatRecord("2026-12-19", 1, 0, 0, 5000),
            BackupDailyStatRecord("2026-12-20", 1, 1, 1, 5000),
        ),
        notebookItems = listOf(
            BackupNotebookItemRecord("apple", 1797732000000L),
            BackupNotebookItemRecord("zzznew", 1797732000000L),
        ),
        notes = listOf(
            BackupNoteRecord("apple", "苹果笔记一", 1797732000000L, 1797732000000L),
            BackupNoteRecord("zzznew", "自定义词笔记", 1797732000000L, 1797732000000L),
        ),
        dictSources = listOf(
            BackupDictSourceRecord(
                id = 1,
                title = "我的词典",
                description = "示例描述",
                author = "示例作者",
                email = "a@example.invalid",
                website = "https://example.invalid",
                copyright = "Copyright 示例",
                kind = "lingoes_txt",
                enabled = true,
                sortOrder = 1,
                createdAt = 1797731980000L,
            ),
            BackupDictSourceRecord(
                id = 2,
                title = "第二词典",
                description = null,
                author = null,
                email = null,
                website = null,
                copyright = null,
                kind = "lingoes_txt",
                enabled = false,
                sortOrder = 0,
                createdAt = 1797731990000L,
            ),
        ),
        lookupHistory = if (includeLookupHistory) {
            listOf(
                BackupLookupHistoryRecord("apple", 1797731880000L),
                BackupLookupHistoryRecord("cancel", 1797731940000L),
            )
        } else {
            emptyList()
        },
        lookupFavorites = listOf(
            BackupLookupFavoriteRecord("apple", 1797731880000L),
            BackupLookupFavoriteRecord("good", 1797731940000L),
        ),
    )

    private fun decodeValid(json: String): BackupDecodeResult.Valid {
        val result = BackupJsonCodec.decode(json)
        assertTrue("expected Valid but was $result", result is BackupDecodeResult.Valid)
        return result as BackupDecodeResult.Valid
    }

    private fun decodeInvalid(json: String): BackupDecodeResult.Invalid {
        val result = BackupJsonCodec.decode(json)
        assertTrue("expected Invalid but was $result", result is BackupDecodeResult.Invalid)
        return result as BackupDecodeResult.Invalid
    }

    @Test
    fun encodeThenDecode_roundTripsAllSections_andCountsMatch() {
        val payload = samplePayload()
        val json = BackupJsonCodec.encode(payload)
        val decoded = decodeValid(json)
        assertEquals(payload, decoded.payload)
        assertTrue(decoded.warnings.isEmpty())
        assertEquals(
            BackupCounts(
                studyStates = 2,
                reviewLogs = 3,
                dailyStats = 2,
                notebookItems = 2,
                notes = 2,
                settings = 19,
                customBooks = 1,
                customBookWords = 2,
                bookProgress = 2,
                dictSources = 2,
                lookupHistory = 2,
                lookupFavorites = 2,
            ),
            BackupJsonCodec.countsOf(payload),
        )
        assertEquals(BackupJsonCodec.countsOf(payload), BackupJsonCodec.countsOf(decoded.payload))
    }

    @Test
    fun encodedJson_isSchemaV3WithAllSections_andNoDictEntryOrOnlineCache() {
        val json = BackupJsonCodec.encode(samplePayload())
        val root = JSONObject(json)
        assertEquals(3, root.getInt("schema_version"))
        assertEquals(1797732000000L, root.getLong("exported_at"))
        assertEquals("0.1.0", root.getString("app_version"))
        assertTrue(root.getBoolean("include_lookup_history"))
        assertEquals("custom-3", root.getString("active_book_code"))
        assertEquals(18, root.getJSONObject("settings").length())
        assertFalse(root.getJSONObject("settings").has("active_book_id"))
        listOf(
            "words", "books", "book_progress", "book_unit_ranges", "study_states", "review_logs",
            "daily_stats", "notebook_items", "notes", "dict_sources", "lookup_history", "lookup_favorites",
        ).forEach { key -> assertTrue("missing $key", root.has(key)) }
        assertFalse(json.contains("dict_entry"))
        assertFalse(json.contains("online_lookup_cache"))
        assertFalse(json.contains("online_cache"))
        assertFalse(root.has("dict_entries"))
        // 单词按 spelling 存、词书按 code 存，不存 word id / book id。
        val stateObj = root.getJSONArray("study_states").getJSONObject(0)
        assertTrue(stateObj.has("spelling"))
        assertFalse(stateObj.has("word_id"))
        val bookObj = root.getJSONArray("books").getJSONObject(0)
        assertTrue(bookObj.has("code"))
        assertFalse(bookObj.has("id"))
        val progressObj = root.getJSONArray("book_progress").getJSONObject(0)
        assertTrue(progressObj.has("book_code"))
        assertFalse(progressObj.has("book_id"))
        // 空值字段显式输出为 JSON null。
        val state1 = root.getJSONArray("study_states").getJSONObject(0)
        assertTrue(state1.has("mastered_at") && state1.isNull("mastered_at"))
    }

    @Test
    fun encodeIncludeLookupHistoryFalse_omitsHistoryButKeepsFavoritesAndDictMetadata() {
        val payload = samplePayload(includeLookupHistory = false)
        val json = BackupJsonCodec.encode(payload)
        val root = JSONObject(json)
        assertFalse(root.getBoolean("include_lookup_history"))
        assertEquals(0, root.getJSONArray("lookup_history").length())
        assertEquals(2, root.getJSONArray("lookup_favorites").length())
        assertEquals(2, root.getJSONArray("dict_sources").length())
        val counts = BackupJsonCodec.countsOf(payload)
        assertEquals(0, counts.lookupHistory)
        assertEquals(2, counts.lookupFavorites)
        assertEquals(2, counts.dictSources)
        val decoded = decodeValid(json)
        assertFalse(decoded.payload.includeLookupHistory)
        assertTrue(decoded.payload.lookupHistory.isEmpty())
    }

    @Test
    fun unsupportedOldFutureAndHugeVersions_reportClearErrors() {
        val base = JSONObject(BackupJsonCodec.encode(samplePayload()))
        val v2 = JSONObject(base.toString()).put("schema_version", 2).toString()
        val old = decodeInvalid(v2)
        assertEquals(2, old.schemaVersion)
        assertTrue(old.errors.single().contains("旧版本"))
        assertTrue(old.errors.single().contains("schema_version=2"))
        assertTrue(old.errors.single().contains("未改动任何数据"))

        val v4 = JSONObject(base.toString()).put("schema_version", 4).toString()
        val future = decodeInvalid(v4)
        assertEquals(4, future.schemaVersion)
        assertTrue(future.errors.single().contains("未来版本"))
        assertTrue(future.errors.single().contains("schema_version=4"))

        val huge = JSONObject(base.toString()).put("schema_version", 9_000_000_000L).toString()
        val hugeResult = decodeInvalid(huge)
        assertTrue(hugeResult.errors.single().contains("未来版本"))
        assertTrue(BackupJsonCodec.unsupportedVersionMessage(1).contains("旧版本"))
        assertTrue(BackupJsonCodec.unsupportedVersionMessage(3).contains("未来版本"))
    }

    @Test
    fun malformedBlankNonObjectOrNonIntegerVersion_isInvalid() {
        assertTrue(decodeInvalid("").errors.single().contains("为空"))
        assertTrue(decodeInvalid("   \n\t ").errors.single().contains("为空"))
        assertTrue(decodeInvalid("{not-json").errors.single().contains("不是有效的 JSON"))
        assertTrue(decodeInvalid("[]").errors.single().contains("根节点必须是 JSON 对象"))
        assertTrue(decodeInvalid("\"text\"").errors.single().contains("根节点必须是 JSON 对象"))
        assertTrue(decodeInvalid("{}").errors.single().contains("schema_version"))
        assertTrue(decodeInvalid("{\"schema_version\":\"3\"}").errors.single().contains("schema_version"))
        assertTrue(decodeInvalid("{\"schema_version\":3.0}").errors.single().contains("schema_version"))
        // 带 UTF-8 BOM 的合法 JSON 仍可解码。
        val bom = "\uFEFF" + BackupJsonCodec.encode(samplePayload())
        assertEquals(samplePayload(), decodeValid(bom).payload)
    }

    @Test
    fun structuralErrors_missingSectionsWrongTypesInvalidEnumsAndUnknownSettingsKey() {
        val base = JSONObject(BackupJsonCodec.encode(samplePayload()))

        val missing = JSONObject(base.toString()).apply { remove("study_states") }
        assertTrue(decodeInvalid(missing.toString()).errors.any { it.contains("study_states") })

        val wrongSettingType = JSONObject(base.toString()).apply {
            getJSONObject("settings").put("daily_new", 30)
        }
        assertTrue(decodeInvalid(wrongSettingType.toString()).errors.any { it.contains("settings.daily_new") })

        val unknownSetting = JSONObject(base.toString()).apply {
            getJSONObject("settings").put("evil_key", "1")
        }
        assertTrue(decodeInvalid(unknownSetting.toString()).errors.any { it.contains("未知设置项") && it.contains("evil_key") })

        val badStatus = JSONObject(base.toString()).apply {
            getJSONArray("study_states").getJSONObject(0).put("status", "WEIRD")
        }
        assertTrue(decodeInvalid(badStatus.toString()).errors.any { it.contains("status") })

        val badMasteredBy = JSONObject(base.toString()).apply {
            getJSONArray("study_states").getJSONObject(1).put("mastered_by", "OTHER")
        }
        assertTrue(decodeInvalid(badMasteredBy.toString()).errors.any { it.contains("mastered_by") })

        val badRating = JSONObject(base.toString()).apply {
            getJSONArray("review_logs").getJSONObject(0).put("rating", 9)
        }
        assertTrue(decodeInvalid(badRating.toString()).errors.any { it.contains("rating") })

        val badSession = JSONObject(base.toString()).apply {
            getJSONArray("review_logs").getJSONObject(0).put("session_type", "UNKNOWN")
        }
        assertTrue(decodeInvalid(badSession.toString()).errors.any { it.contains("session_type") })

        val badTheme = JSONObject(base.toString()).apply {
            getJSONObject("settings").put("theme_mode", "blue")
        }
        assertTrue(decodeInvalid(badTheme.toString()).errors.any { it.contains("theme_mode") })

        val badBookSource = JSONObject(base.toString()).apply {
            getJSONArray("books").getJSONObject(0).put("source", "ecdict")
        }
        assertTrue(decodeInvalid(badBookSource.toString()).errors.any { it.contains("books[0].source") })

        val badWordSource = JSONObject(base.toString()).apply {
            getJSONArray("words").getJSONObject(0).put("source", "ecdict")
        }
        assertTrue(decodeInvalid(badWordSource.toString()).errors.any { it.contains("words[0].source") })

        val badPosition = JSONObject(base.toString()).apply {
            getJSONArray("books").getJSONObject(0).getJSONArray("words").getJSONObject(0).put("position", 0)
        }
        assertTrue(decodeInvalid(badPosition.toString()).errors.any { it.contains("position") })

        val badRange = JSONObject(base.toString()).apply {
            getJSONArray("book_unit_ranges").getJSONObject(0).put("start_pos", 5).put("end_pos", 2)
        }
        assertTrue(decodeInvalid(badRange.toString()).errors.any { it.contains("end_pos") })

        val badDictId = JSONObject(base.toString()).apply {
            getJSONArray("dict_sources").getJSONObject(0).put("id", 0)
        }
        assertTrue(decodeInvalid(badDictId.toString()).errors.any { it.contains("id") })

        val badNumber = JSONObject(base.toString()).apply {
            getJSONArray("study_states").getJSONObject(0).put("stability", "NaN?")
        }
        assertTrue(decodeInvalid(badNumber.toString()).errors.any { it.contains("stability") })
    }

    @Test
    fun duplicateKeysAndPositions_areRejected() {
        val base = JSONObject(BackupJsonCodec.encode(samplePayload()))

        val dupState = JSONObject(base.toString()).apply {
            val states = getJSONArray("study_states")
            states.put(JSONObject(states.getJSONObject(0).toString()).put("spelling", "APPLE"))
        }
        assertTrue(decodeInvalid(dupState.toString()).errors.any { it.contains("study_states[2].spelling") })

        val dupNotebook = JSONObject(base.toString()).apply {
            val arr = getJSONArray("notebook_items")
            arr.put(JSONObject(arr.getJSONObject(0).toString()).put("spelling", "Apple"))
        }
        assertTrue(decodeInvalid(dupNotebook.toString()).errors.any { it.contains("notebook_items[2].spelling") })

        val dupDay = JSONObject(base.toString()).apply {
            val arr = getJSONArray("daily_stats")
            arr.put(JSONObject(arr.getJSONObject(0).toString()))
        }
        assertTrue(decodeInvalid(dupDay.toString()).errors.any { it.contains("daily_stats[2].day") })

        val dupFavorite = JSONObject(base.toString()).apply {
            val arr = getJSONArray("lookup_favorites")
            arr.put(JSONObject(arr.getJSONObject(0).toString()))
        }
        assertTrue(decodeInvalid(dupFavorite.toString()).errors.any { it.contains("lookup_favorites[2].query") })

        val dupDictId = JSONObject(base.toString()).apply {
            val arr = getJSONArray("dict_sources")
            arr.put(JSONObject(arr.getJSONObject(0).toString()).put("title", "另一部"))
        }
        assertTrue(decodeInvalid(dupDictId.toString()).errors.any { it.contains("dict_sources[2].id") })

        val dupBookWordPosition = JSONObject(base.toString()).apply {
            getJSONArray("books").getJSONObject(0).getJSONArray("words").getJSONObject(1).put("position", 1)
        }
        assertTrue(decodeInvalid(dupBookWordPosition.toString()).errors.any { it.contains("position") })

        val dupBookName = JSONObject(base.toString()).apply {
            val arr = getJSONArray("books")
            arr.put(JSONObject(arr.getJSONObject(0).toString()).put("code", "custom-99"))
        }
        assertTrue(decodeInvalid(dupBookName.toString()).errors.any { it.contains("books[1].name") })
    }

    @Test
    fun outOfRangeSettingsValues_areWarningsNotErrors_andMissingNullableFieldsDefaultNull() {
        val base = JSONObject(BackupJsonCodec.encode(samplePayload()))
        val settings = base.getJSONObject("settings")
        settings.put(BackupSettingKeys.DAILY_NEW, "999")
        settings.put(BackupSettingKeys.DAILY_REVIEW_LIMIT, "1")
        settings.put(BackupSettingKeys.SPEECH_RATE, "9")
        settings.put(BackupSettingKeys.FONT_SCALE, "0.1")
        settings.put(BackupSettingKeys.PASS_STREAK, "5")
        settings.put(BackupSettingKeys.LISTEN_INTERVAL_SECONDS, "3")
        settings.put(BackupSettingKeys.AUTO_GRADUATE_THRESHOLD_DAYS, "10")
        settings.put(BackupSettingKeys.REMINDER_MINUTES, "2000")
        settings.put(BackupSettingKeys.FONT_FAMILY, "   ")
        // 省略可选可空字段
        base.getJSONArray("study_states").getJSONObject(0).remove("mastered_at")
        base.getJSONArray("study_states").getJSONObject(0).remove("mastered_by")
        base.getJSONArray("books").getJSONObject(0).remove("created_at")
        base.getJSONArray("dict_sources").getJSONObject(1).remove("description")
        base.getJSONArray("book_progress").getJSONObject(0).remove("started_at")
        base.remove("active_book_code")

        val decoded = decodeValid(base.toString())
        val warnings = decoded.warnings
        assertTrue(warnings.any { it.contains("daily_new") })
        assertTrue(warnings.any { it.contains("daily_review_limit") })
        assertTrue(warnings.any { it.contains("speech_rate") })
        assertTrue(warnings.any { it.contains("font_scale") })
        assertTrue(warnings.any { it.contains("pass_streak") })
        assertTrue(warnings.any { it.contains("listen_interval_seconds") })
        assertTrue(warnings.any { it.contains("auto_graduate_threshold_days") })
        assertTrue(warnings.any { it.contains("reminder_minutes") })
        assertTrue(warnings.any { it.contains("font_family") })

        val payload = decoded.payload
        assertNull(payload.activeBookCode)
        assertNull(payload.studyStates[0].masteredAt)
        assertNull(payload.studyStates[0].masteredBy)
        assertNull(payload.books[0].createdAt)
        assertNull(payload.dictSources[1].description)
        assertNull(payload.bookProgress[0].startedAt)
        // 缺省 active_book_code 时计数为 18 项设置。
        assertEquals(18, BackupJsonCodec.countsOf(payload).settings)
    }

    @Test
    fun partialSettingsMap_isAllowedAndCountedCorrectly() {
        val payload = samplePayload().copy(
            activeBookCode = null,
            settings = mapOf(BackupSettingKeys.DAILY_NEW to "25", BackupSettingKeys.THEME_MODE to "light"),
        )
        val json = BackupJsonCodec.encode(payload)
        val decoded = decodeValid(json)
        assertEquals(mapOf(BackupSettingKeys.DAILY_NEW to "25", BackupSettingKeys.THEME_MODE to "light"), decoded.payload.settings)
        assertEquals(2, BackupJsonCodec.countsOf(decoded.payload).settings)
        assertNull(JSONObject(json).opt("active_book_code").takeUnless { it == JSONObject.NULL })
    }

    @Test
    fun unknownTopLevelKeys_areIgnored() {
        val base = JSONObject(BackupJsonCodec.encode(samplePayload())).put("future_field", "ignored")
        val decoded = decodeValid(base.toString())
        assertEquals(2, decoded.payload.studyStates.size)
        assertNotNull(decoded.payload.books.firstOrNull())
    }
}
