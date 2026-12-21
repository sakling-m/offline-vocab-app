package com.personal.offlinevocab.feature.settings.backup

import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.BACKUP_SCHEMA_VERSION
import com.personal.offlinevocab.core.model.BackupCounts
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.MasteredBy
import com.personal.offlinevocab.core.model.SessionType
import com.personal.offlinevocab.core.model.ThemeMode
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** 解码结果：Valid 携带载荷与可展示的警告（如设置值越界将按仓库规则夹取）；Invalid 携带错误列表与可提取的版本号。 */
sealed interface BackupDecodeResult {
    data class Valid(
        val payload: BackupPayload,
        val warnings: List<String> = emptyList(),
    ) : BackupDecodeResult

    data class Invalid(
        val errors: List<String>,
        val schemaVersion: Int? = null,
        val exportedAt: Long? = null,
    ) : BackupDecodeResult
}

/**
 * A14b 备份 JSON v3 编解码与结构校验（纯 Kotlin + org.json，可纯 JVM 单测）。
 *
 * JSON v3 结构（字段名均为 snake_case）：
 * - 顶层：schema_version, exported_at, app_version, include_lookup_history, active_book_code,
 *   settings, words, books, book_progress, book_unit_ranges, study_states, review_logs,
 *   daily_stats, notebook_items, notes, dict_sources, lookup_history, lookup_favorites。
 * - settings 为 18 个已知设置键（不含 active_book_id；当前词书用 active_book_code 表示）到字符串值的映射。
 * - words 仅包含用户导入创建的 source=import 单词（不导出内置 ECDICT 词表）。
 * - books 仅包含自定义词书及其 book_word（按 spelling/释义/position 存储，不存 id）。
 * - dict_sources 仅元数据（不含 dict_entry 正文）；不包含 online_lookup_cache。
 *
 * 版本策略：schema_version 必须等于 [BACKUP_SCHEMA_VERSION]；旧版本或未来版本明确报错并拒绝导入。
 */
object BackupJsonCodec {

    const val KEY_SCHEMA_VERSION = "schema_version"
    const val KEY_EXPORTED_AT = "exported_at"
    const val KEY_APP_VERSION = "app_version"
    const val KEY_INCLUDE_LOOKUP_HISTORY = "include_lookup_history"
    const val KEY_ACTIVE_BOOK_CODE = "active_book_code"
    const val KEY_SETTINGS = "settings"
    const val KEY_WORDS = "words"
    const val KEY_BOOKS = "books"
    const val KEY_BOOK_PROGRESS = "book_progress"
    const val KEY_BOOK_UNIT_RANGES = "book_unit_ranges"
    const val KEY_STUDY_STATES = "study_states"
    const val KEY_REVIEW_LOGS = "review_logs"
    const val KEY_DAILY_STATS = "daily_stats"
    const val KEY_NOTEBOOK_ITEMS = "notebook_items"
    const val KEY_NOTES = "notes"
    const val KEY_DICT_SOURCES = "dict_sources"
    const val KEY_LOOKUP_HISTORY = "lookup_history"
    const val KEY_LOOKUP_FAVORITES = "lookup_favorites"

    private val SUPPORTED_WORD_SOURCES = setOf("import")
    private val SUPPORTED_CUSTOM_BOOK_SOURCES = setOf("import", "bbdc_export")
    private val SUPPORTED_STATUSES = CardStatus.entries.map { it.dbValue }.toSet()
    private val SUPPORTED_MASTERED_BY = MasteredBy.entries.map { it.dbValue }.toSet()
    private val SUPPORTED_SESSION_TYPES = SessionType.entries.map { it.dbValue }.toSet()
    private val SUPPORTED_THEME_MODES = ThemeMode.entries.map { it.dbValue }.toSet()

    /** 不支持版本时的明确错误文案（旧版本/未来版本区分）。 */
    fun unsupportedVersionMessage(version: Int): String =
        if (version < BACKUP_SCHEMA_VERSION) {
            "不支持的旧版本备份：schema_version=$version，当前仅支持版本 $BACKUP_SCHEMA_VERSION；" +
                "旧版本不兼容，导入已拒绝且未改动任何数据"
        } else {
            "不支持的未来版本备份：schema_version=$version，当前仅支持版本 $BACKUP_SCHEMA_VERSION；" +
                "请升级应用后再导入，导入已拒绝且未改动任何数据"
        }

    /** 按导出顺序计算计数（含 active_book_code 计为 1 项设置）。 */
    fun countsOf(payload: BackupPayload): BackupCounts = BackupCounts(
        studyStates = payload.studyStates.size,
        reviewLogs = payload.reviewLogs.size,
        dailyStats = payload.dailyStats.size,
        notebookItems = payload.notebookItems.size,
        notes = payload.notes.size,
        settings = payload.settings.size + if (payload.activeBookCode != null) 1 else 0,
        customBooks = payload.books.size,
        customBookWords = payload.books.sumOf { it.words.size },
        bookProgress = payload.bookProgress.size,
        dictSources = payload.dictSources.size,
        lookupHistory = payload.lookupHistory.size,
        lookupFavorites = payload.lookupFavorites.size,
    )

    // ---------------------------------------------------------------- 编码

    fun encode(payload: BackupPayload): String {
        val root = JSONObject()
        root.put(KEY_SCHEMA_VERSION, payload.schemaVersion)
        root.put(KEY_EXPORTED_AT, payload.exportedAt)
        root.put(KEY_APP_VERSION, payload.appVersion)
        root.put(KEY_INCLUDE_LOOKUP_HISTORY, payload.includeLookupHistory)
        root.putNullable(KEY_ACTIVE_BOOK_CODE, payload.activeBookCode)

        root.put(KEY_SETTINGS, encodeSettings(payload.settings))
        root.put(KEY_WORDS, JSONArray().also { arr -> payload.words.forEach { arr.put(encodeWord(it)) } })
        root.put(KEY_BOOKS, JSONArray().also { arr -> payload.books.forEach { arr.put(encodeBook(it)) } })
        root.put(KEY_BOOK_PROGRESS, JSONArray().also { arr -> payload.bookProgress.forEach { arr.put(encodeBookProgress(it)) } })
        root.put(KEY_BOOK_UNIT_RANGES, JSONArray().also { arr -> payload.bookUnitRanges.forEach { arr.put(encodeBookUnitRange(it)) } })
        root.put(KEY_STUDY_STATES, JSONArray().also { arr -> payload.studyStates.forEach { arr.put(encodeStudyState(it)) } })
        root.put(KEY_REVIEW_LOGS, JSONArray().also { arr -> payload.reviewLogs.forEach { arr.put(encodeReviewLog(it)) } })
        root.put(KEY_DAILY_STATS, JSONArray().also { arr -> payload.dailyStats.forEach { arr.put(encodeDailyStat(it)) } })
        root.put(KEY_NOTEBOOK_ITEMS, JSONArray().also { arr -> payload.notebookItems.forEach { arr.put(encodeNotebookItem(it)) } })
        root.put(KEY_NOTES, JSONArray().also { arr -> payload.notes.forEach { arr.put(encodeNote(it)) } })
        root.put(KEY_DICT_SOURCES, JSONArray().also { arr -> payload.dictSources.forEach { arr.put(encodeDictSource(it)) } })
        root.put(KEY_LOOKUP_HISTORY, JSONArray().also { arr -> payload.lookupHistory.forEach { arr.put(encodeLookupHistory(it)) } })
        root.put(KEY_LOOKUP_FAVORITES, JSONArray().also { arr -> payload.lookupFavorites.forEach { arr.put(encodeLookupFavorite(it)) } })
        return root.toString()
    }

    private fun encodeSettings(settings: Map<String, String>): JSONObject {
        val obj = JSONObject()
        val ordered = BackupSettingKeys.ORDERED.filter { settings.containsKey(it) } +
            settings.keys.filter { it !in BackupSettingKeys.ALL }.sorted()
        ordered.forEach { key -> settings[key]?.let { obj.put(key, it) } }
        return obj
    }

    private fun encodeWord(w: BackupWordRecord): JSONObject = JSONObject().apply {
        put("spelling", w.spelling)
        put("translation", w.translation)
        put("sw", w.sw)
        put("phonetic", w.phonetic)
        put("definition", w.definition)
        put("pos", w.pos)
        put("collins", w.collins)
        put("oxford", w.oxford)
        putNullable("bnc", w.bnc)
        putNullable("frq", w.frq)
        put("tag", w.tag)
        put("source", w.source)
    }

    private fun encodeBook(book: BackupBookRecord): JSONObject = JSONObject().apply {
        put("code", book.code)
        put("name", book.name)
        put("source", book.source)
        putNullable("created_at", book.createdAt)
        put("words", JSONArray().also { arr ->
            book.words.forEach { w ->
                arr.put(
                    JSONObject().apply {
                        put("spelling", w.spelling)
                        put("translation", w.translation)
                        put("position", w.position)
                    },
                )
            }
        })
    }

    private fun encodeBookProgress(p: BackupBookProgressRecord): JSONObject = JSONObject().apply {
        put("book_code", p.bookCode)
        put("cursor", p.cursor)
        putNullable("started_at", p.startedAt)
    }

    private fun encodeBookUnitRange(r: BackupBookUnitRangeRecord): JSONObject = JSONObject().apply {
        put("book_code", r.bookCode)
        put("start_pos", r.startPos)
        put("end_pos", r.endPos)
    }

    private fun encodeStudyState(s: BackupStudyStateRecord): JSONObject = JSONObject().apply {
        put("spelling", s.spelling)
        put("status", s.status)
        put("stability", finite(s.stability))
        put("difficulty", finite(s.difficulty))
        put("due_at", s.dueAt)
        put("last_review_at", s.lastReviewAt)
        put("reps", s.reps)
        put("lapses", s.lapses)
        putNullable("mastered_at", s.masteredAt)
        putNullable("mastered_by", s.masteredBy)
    }

    private fun encodeReviewLog(l: BackupReviewLogRecord): JSONObject = JSONObject().apply {
        put("spelling", l.spelling)
        put("session_type", l.sessionType)
        put("rating", l.rating)
        put("elapsed_days", finite(l.elapsedDays))
        put("scheduled_days", finite(l.scheduledDays))
        put("reviewed_at", l.reviewedAt)
    }

    private fun encodeDailyStat(s: BackupDailyStatRecord): JSONObject = JSONObject().apply {
        put("day", s.day)
        put("new_learned", s.newLearned)
        put("reviews", s.reviews)
        put("again_count", s.againCount)
        put("duration_ms", s.durationMs)
    }

    private fun encodeNotebookItem(n: BackupNotebookItemRecord): JSONObject = JSONObject().apply {
        put("spelling", n.spelling)
        put("added_at", n.addedAt)
    }

    private fun encodeNote(n: BackupNoteRecord): JSONObject = JSONObject().apply {
        put("spelling", n.spelling)
        put("content", n.content)
        put("created_at", n.createdAt)
        put("updated_at", n.updatedAt)
    }

    private fun encodeDictSource(d: BackupDictSourceRecord): JSONObject = JSONObject().apply {
        put("id", d.id)
        put("title", d.title)
        putNullable("description", d.description)
        putNullable("author", d.author)
        putNullable("email", d.email)
        putNullable("website", d.website)
        putNullable("copyright", d.copyright)
        put("kind", d.kind)
        put("enabled", d.enabled)
        put("sort_order", d.sortOrder)
        putNullable("created_at", d.createdAt)
    }

    private fun encodeLookupHistory(h: BackupLookupHistoryRecord): JSONObject = JSONObject().apply {
        put("query", h.query)
        put("looked_at", h.lookedAt)
    }

    private fun encodeLookupFavorite(f: BackupLookupFavoriteRecord): JSONObject = JSONObject().apply {
        put("query", f.query)
        put("added_at", f.addedAt)
    }

    private fun JSONObject.putNullable(key: String, value: Any?) {
        put(key, value ?: JSONObject.NULL)
    }

    private fun finite(value: Double): Double = if (value.isFinite()) value else 0.0

    // ---------------------------------------------------------------- 解码

    fun decode(json: String): BackupDecodeResult {
        val text = json.trim().trimStart('\uFEFF').trim()
        if (text.isEmpty()) {
            return BackupDecodeResult.Invalid(listOf("备份内容为空"))
        }
        val rootAny: Any? = try {
            JSONTokener(text).nextValue()
        } catch (e: Exception) {
            return BackupDecodeResult.Invalid(
                listOf("备份文件不是有效的 JSON 或已损坏：${e.message?.take(160)?.takeIf { it.isNotBlank() } ?: "解析失败"}"),
            )
        }
        if (rootAny !is JSONObject) {
            return BackupDecodeResult.Invalid(listOf("备份文件格式错误：根节点必须是 JSON 对象"))
        }
        val root = rootAny
        val rawVersion = root.opt(KEY_SCHEMA_VERSION)
        val versionNumber: Long? = when (rawVersion) {
            is Int -> rawVersion.toLong()
            is Long -> rawVersion
            else -> null
        }
        if (versionNumber == null) {
            return BackupDecodeResult.Invalid(listOf("缺少 schema_version 字段或类型错误（必须为整数）"))
        }
        if (versionNumber != BACKUP_SCHEMA_VERSION.toLong()) {
            val exportedAt = (root.opt(KEY_EXPORTED_AT) as? Number)?.toLong()
            val message = if (versionNumber in Int.MIN_VALUE..Int.MAX_VALUE) {
                unsupportedVersionMessage(versionNumber.toInt())
            } else if (versionNumber < BACKUP_SCHEMA_VERSION) {
                "不支持的旧版本备份：schema_version=$versionNumber，当前仅支持版本 $BACKUP_SCHEMA_VERSION；" +
                    "旧版本不兼容，导入已拒绝且未改动任何数据"
            } else {
                "不支持的未来版本备份：schema_version=$versionNumber，当前仅支持版本 $BACKUP_SCHEMA_VERSION；" +
                    "请升级应用后再导入，导入已拒绝且未改动任何数据"
            }
            return BackupDecodeResult.Invalid(
                errors = listOf(message),
                schemaVersion = versionNumber.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt(),
                exportedAt = exportedAt,
            )
        }
        val decoder = Decoder()
        val payload = decoder.decodePayload(root)
        return if (decoder.errors.isEmpty()) {
            BackupDecodeResult.Valid(payload, decoder.warnings.toList())
        } else {
            BackupDecodeResult.Invalid(
                errors = decoder.errors.toList(),
                schemaVersion = BACKUP_SCHEMA_VERSION,
                exportedAt = decoder.parsedExportedAt,
            )
        }
    }

    private class Decoder {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        var parsedExportedAt: Long? = null

        fun decodePayload(root: JSONObject): BackupPayload {
            val exportedAt = reqLong(root, "顶层", KEY_EXPORTED_AT) ?: 0L
            parsedExportedAt = if (root.has(KEY_EXPORTED_AT)) exportedAt else null
            val appVersion = reqNonBlankString(root, "顶层", KEY_APP_VERSION) ?: ""
            val includeLookupHistory = if (!root.has(KEY_INCLUDE_LOOKUP_HISTORY)) {
                true
            } else {
                reqBoolean(root, "顶层", KEY_INCLUDE_LOOKUP_HISTORY) ?: true
            }
            val activeBookCode = optNullableString(root, "顶层", KEY_ACTIVE_BOOK_CODE)?.let { raw ->
                val trimmed = raw.trim()
                if (trimmed.isEmpty()) {
                    errors += "顶层.active_book_code 不能为空白字符串（无当前词书请使用 null）"
                    null
                } else {
                    trimmed
                }
            }
            val settings = decodeSettings(root)
            val words = decodeWords(root)
            val books = decodeBooks(root)
            val progress = decodeBookProgress(root)
            val ranges = decodeBookUnitRanges(root)
            val states = decodeStudyStates(root)
            val logs = decodeReviewLogs(root)
            val stats = decodeDailyStats(root)
            val notebook = decodeNotebookItems(root)
            val notes = decodeNotes(root)
            val dictSources = decodeDictSources(root)
            val history = decodeLookupHistory(root)
            val favorites = decodeLookupFavorites(root)
            return BackupPayload(
                schemaVersion = BACKUP_SCHEMA_VERSION,
                exportedAt = exportedAt,
                appVersion = appVersion,
                includeLookupHistory = includeLookupHistory,
                activeBookCode = activeBookCode,
                settings = settings,
                words = words,
                books = books,
                bookProgress = progress,
                bookUnitRanges = ranges,
                studyStates = states,
                reviewLogs = logs,
                dailyStats = stats,
                notebookItems = notebook,
                notes = notes,
                dictSources = dictSources,
                lookupHistory = history,
                lookupFavorites = favorites,
            )
        }

        // ---------- 基础读取（严格类型；错误累积）

        fun reqArray(parent: JSONObject, parentPath: String, key: String): JSONArray {
            if (!parent.has(key) || parent.isNull(key)) {
                errors += "$parentPath.$key 缺失或为 null（应为数组）"
                return JSONArray()
            }
            val value = parent.opt(key)
            if (value !is JSONArray) {
                errors += "$parentPath.$key 必须是数组"
                return JSONArray()
            }
            return value
        }

        fun reqObject(parent: JSONObject, parentPath: String, key: String): JSONObject {
            if (!parent.has(key) || parent.isNull(key)) {
                errors += "$parentPath.$key 缺失或为 null（应为对象）"
                return JSONObject()
            }
            val value = parent.opt(key)
            if (value !is JSONObject) {
                errors += "$parentPath.$key 必须是对象"
                return JSONObject()
            }
            return value
        }

        fun arrayObject(path: String, array: JSONArray, index: Int): JSONObject? {
            val value = array.opt(index)
            if (value !is JSONObject) {
                errors += "$path[$index] 必须是对象"
                return null
            }
            return value
        }

        fun reqString(obj: JSONObject, path: String, key: String): String? {
            if (!obj.has(key) || obj.isNull(key)) {
                errors += "$path.$key 缺失或为 null（应为字符串）"
                return null
            }
            val value = obj.opt(key)
            if (value !is String) {
                errors += "$path.$key 必须是字符串"
                return null
            }
            return value
        }

        fun reqNonBlankString(obj: JSONObject, path: String, key: String): String? {
            val raw = reqString(obj, path, key) ?: return null
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) {
                errors += "$path.$key 不能为空"
                return null
            }
            return trimmed
        }

        fun optStringField(obj: JSONObject, path: String, key: String): String {
            if (!obj.has(key) || obj.isNull(key)) return ""
            val value = obj.opt(key)
            if (value !is String) {
                errors += "$path.$key 必须是字符串"
                return ""
            }
            return value
        }

        fun optNullableString(obj: JSONObject, path: String, key: String): String? {
            if (!obj.has(key) || obj.isNull(key)) return null
            val value = obj.opt(key)
            if (value !is String) {
                errors += "$path.$key 必须是字符串或 null"
                return null
            }
            return value
        }

        fun reqLong(obj: JSONObject, path: String, key: String): Long? {
            if (!obj.has(key) || obj.isNull(key)) {
                errors += "$path.$key 缺失或为 null（应为整数）"
                return null
            }
            val value = obj.opt(key)
            return when (value) {
                is Int -> value.toLong()
                is Long -> value
                is Number -> {
                    errors += "$path.$key 必须是整数"
                    null
                }
                else -> {
                    errors += "$path.$key 必须是整数"
                    null
                }
            }
        }

        fun reqInt(obj: JSONObject, path: String, key: String): Int? {
            if (!obj.has(key) || obj.isNull(key)) {
                errors += "$path.$key 缺失或为 null（应为整数）"
                return null
            }
            val value = obj.opt(key)
            val long: Long? = when (value) {
                is Int -> value.toLong()
                is Long -> value
                else -> null
            }
            if (long == null || long !in Int.MIN_VALUE..Int.MAX_VALUE) {
                errors += "$path.$key 必须是整数"
                return null
            }
            return long.toInt()
        }

        fun optNullableInt(obj: JSONObject, path: String, key: String): Int? {
            if (!obj.has(key) || obj.isNull(key)) return null
            return reqInt(obj, path, key)
        }

        fun optNullableLong(obj: JSONObject, path: String, key: String): Long? {
            if (!obj.has(key) || obj.isNull(key)) return null
            return reqLong(obj, path, key)
        }

        fun reqDouble(obj: JSONObject, path: String, key: String): Double? {
            if (!obj.has(key) || obj.isNull(key)) {
                errors += "$path.$key 缺失或为 null（应为数字）"
                return null
            }
            val value = obj.opt(key)
            if (value !is Number) {
                errors += "$path.$key 必须是数字"
                return null
            }
            val d = value.toDouble()
            if (!d.isFinite()) {
                errors += "$path.$key 必须是有限数字"
                return null
            }
            return d
        }

        fun reqBoolean(obj: JSONObject, path: String, key: String): Boolean? {
            if (!obj.has(key) || obj.isNull(key)) {
                errors += "$path.$key 缺失或为 null（应为布尔值）"
                return null
            }
            val value = obj.opt(key)
            if (value !is Boolean) {
                errors += "$path.$key 必须是布尔值"
                return null
            }
            return value
        }

        // ---------- 各分区解码

        private fun decodeSettings(root: JSONObject): Map<String, String> {
            val obj = reqObject(root, "顶层", KEY_SETTINGS)
            val result = LinkedHashMap<String, String>()
            if (obj.length() == 0 && errors.isNotEmpty()) return result
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = obj.opt(key)
                if (key !in BackupSettingKeys.ALL) {
                    errors += "settings 包含未知设置项：$key"
                    continue
                }
                if (value !is String) {
                    errors += "settings.$key 必须是字符串"
                    continue
                }
                result[key] = value
                validateSettingValue(key, value)
            }
            return result
        }

        private fun validateSettingValue(key: String, value: String) {
            val path = "settings.$key"
            fun parseIntOrError(): Int? = value.trim().toIntOrNull() ?: run {
                errors += "$path 必须是整数（当前值：$value）"
                null
            }
            fun parseFloatOrError(): Float? {
                val f = value.trim().toFloatOrNull()
                if (f == null || !f.isFinite()) {
                    errors += "$path 必须是数字（当前值：$value）"
                    return null
                }
                return f
            }
            fun parseBoolOrError() {
                if (value.toBooleanStrictOrNull() == null) {
                    errors += "$path 必须是 true 或 false（当前值：$value）"
                }
            }
            when (key) {
                BackupSettingKeys.DAILY_NEW -> parseIntOrError()?.let {
                    if (it !in AppSettings.DAILY_NEW_MIN..AppSettings.DAILY_NEW_MAX) {
                        warnings += "$path 值 $it 超出范围 ${AppSettings.DAILY_NEW_MIN}–${AppSettings.DAILY_NEW_MAX}，导入时将夹取"
                    }
                }
                BackupSettingKeys.DAILY_REVIEW_LIMIT -> parseIntOrError()?.let {
                    if (it !in AppSettings.DAILY_REVIEW_LIMIT_MIN..AppSettings.DAILY_REVIEW_LIMIT_MAX) {
                        warnings += "$path 值 $it 超出范围 ${AppSettings.DAILY_REVIEW_LIMIT_MIN}–${AppSettings.DAILY_REVIEW_LIMIT_MAX}，导入时将夹取"
                    }
                }
                BackupSettingKeys.AUTO_PRONOUNCE,
                BackupSettingKeys.SHOW_ENGLISH_DEFINITION,
                BackupSettingKeys.ONBOARDING_DONE,
                BackupSettingKeys.ONLINE_LOOKUP_ENABLED,
                BackupSettingKeys.ONLINE_LOOKUP_AUTO,
                BackupSettingKeys.LISTEN_KEEP_SCREEN_ON,
                BackupSettingKeys.SIMPLE_MODE,
                BackupSettingKeys.REMINDER_ENABLED,
                -> parseBoolOrError()
                BackupSettingKeys.SPEECH_RATE -> parseFloatOrError()?.let {
                    if (it !in AppSettings.SPEECH_RATE_MIN..AppSettings.SPEECH_RATE_MAX) {
                        warnings += "$path 值 $value 超出范围 ${AppSettings.SPEECH_RATE_MIN}–${AppSettings.SPEECH_RATE_MAX}，导入时将夹取"
                    }
                }
                BackupSettingKeys.FONT_SCALE -> parseFloatOrError()?.let {
                    if (it !in AppSettings.FONT_SCALE_MIN..AppSettings.FONT_SCALE_MAX) {
                        warnings += "$path 值 $value 超出范围 ${AppSettings.FONT_SCALE_MIN}–${AppSettings.FONT_SCALE_MAX}，导入时将夹取"
                    }
                }
                BackupSettingKeys.THEME_MODE -> if (value !in SUPPORTED_THEME_MODES) {
                    errors += "$path 非法（合法值：system、light、dark；当前值：$value）"
                }
                BackupSettingKeys.FONT_FAMILY -> if (value.isBlank()) {
                    warnings += "$path 为空，导入时将回退为系统默认字体"
                }
                BackupSettingKeys.PASS_STREAK -> parseIntOrError()?.let {
                    if (it != 3 && it != 4) warnings += "$path 值 $it 不是 3/4，导入时将回退为 3"
                }
                BackupSettingKeys.AUTO_GRADUATE_THRESHOLD_DAYS -> parseIntOrError()?.let {
                    if (it < 0) {
                        warnings += "$path 值 $it 为负数，导入时将回退为 0（关闭）"
                    } else if (it in 1..29) {
                        warnings += "$path 值 $it 小于 30，导入时将按仓库规则调整为 30"
                    }
                }
                BackupSettingKeys.LISTEN_INTERVAL_SECONDS -> parseIntOrError()?.let {
                    if (it !in AppSettings.LISTEN_INTERVALS) {
                        warnings += "$path 值 $it 不是 2/4/6，导入时将回退为 2"
                    }
                }
                BackupSettingKeys.REMINDER_MINUTES -> parseIntOrError()?.let {
                    if (it !in 0..1439) warnings += "$path 值 $it 超出 0–1439，导入时将夹取"
                }
            }
        }

        private fun decodeWords(root: JSONObject): List<BackupWordRecord> {
            val arr = reqArray(root, "顶层", KEY_WORDS)
            val list = ArrayList<BackupWordRecord>(arr.length())
            val seen = HashSet<String>()
            for (i in 0 until arr.length()) {
                val obj = arrayObject(KEY_WORDS, arr, i) ?: continue
                val path = "${KEY_WORDS}[$i]"
                val spelling = reqNonBlankString(obj, path, "spelling")
                if (spelling != null && !seen.add(spelling.lowercase())) {
                    errors += "$path.spelling 重复：$spelling"
                }
                val translation = reqNonBlankString(obj, path, "translation")
                val source = reqNonBlankString(obj, path, "source")
                if (source != null && source !in SUPPORTED_WORD_SOURCES) {
                    errors += "$path.source 仅支持 import（当前值：$source）"
                }
                val collins = reqInt(obj, path, "collins") ?: 0
                if (collins < 0) errors += "$path.collins 不能为负数"
                val oxford = reqInt(obj, path, "oxford") ?: 0
                if (oxford < 0) errors += "$path.oxford 不能为负数"
                list += BackupWordRecord(
                    spelling = spelling ?: "",
                    translation = translation ?: "",
                    sw = optStringField(obj, path, "sw"),
                    phonetic = optStringField(obj, path, "phonetic"),
                    definition = optStringField(obj, path, "definition"),
                    pos = optStringField(obj, path, "pos"),
                    collins = collins,
                    oxford = oxford,
                    bnc = optNullableInt(obj, path, "bnc"),
                    frq = optNullableInt(obj, path, "frq"),
                    tag = optStringField(obj, path, "tag"),
                    source = source ?: "import",
                )
            }
            return list
        }

        private fun decodeBooks(root: JSONObject): List<BackupBookRecord> {
            val arr = reqArray(root, "顶层", KEY_BOOKS)
            val list = ArrayList<BackupBookRecord>(arr.length())
            val seenCodes = HashSet<String>()
            val seenNames = HashSet<String>()
            for (i in 0 until arr.length()) {
                val obj = arrayObject(KEY_BOOKS, arr, i) ?: continue
                val path = "${KEY_BOOKS}[$i]"
                val code = reqNonBlankString(obj, path, "code")
                if (code != null && !seenCodes.add(code)) errors += "$path.code 重复：$code"
                val name = reqNonBlankString(obj, path, "name")
                if (name != null && !seenNames.add(name)) errors += "$path.name 重复：$name"
                val source = reqNonBlankString(obj, path, "source")
                if (source != null && source !in SUPPORTED_CUSTOM_BOOK_SOURCES) {
                    errors += "$path.source 仅支持 import 或 bbdc_export（当前值：$source）"
                }
                val createdAt = optNullableLong(obj, path, "created_at")
                val wordsArr = reqArray(obj, path, "words")
                val words = ArrayList<BackupBookWordRecord>(wordsArr.length())
                val seenSpellings = HashSet<String>()
                val seenPositions = HashSet<Int>()
                for (j in 0 until wordsArr.length()) {
                    val wObj = arrayObject("$path.words", wordsArr, j) ?: continue
                    val wPath = "$path.words[$j]"
                    val spelling = reqNonBlankString(wObj, wPath, "spelling")
                    if (spelling != null && !seenSpellings.add(spelling.lowercase())) {
                        errors += "$wPath.spelling 在词书内重复：$spelling"
                    }
                    val translation = reqNonBlankString(wObj, wPath, "translation")
                    val position = reqInt(wObj, wPath, "position") ?: 0
                    if (position < 1) {
                        errors += "$wPath.position 必须 >= 1"
                    } else if (!seenPositions.add(position)) {
                        errors += "$wPath.position 在词书内重复：$position"
                    }
                    words += BackupBookWordRecord(
                        spelling = spelling ?: "",
                        translation = translation ?: "",
                        position = position,
                    )
                }
                list += BackupBookRecord(
                    code = code ?: "",
                    name = name ?: "",
                    source = source ?: "import",
                    createdAt = createdAt,
                    words = words,
                )
            }
            return list
        }

        private fun decodeBookProgress(root: JSONObject): List<BackupBookProgressRecord> {
            val arr = reqArray(root, "顶层", KEY_BOOK_PROGRESS)
            val list = ArrayList<BackupBookProgressRecord>(arr.length())
            val seen = HashSet<String>()
            for (i in 0 until arr.length()) {
                val obj = arrayObject(KEY_BOOK_PROGRESS, arr, i) ?: continue
                val path = "${KEY_BOOK_PROGRESS}[$i]"
                val code = reqNonBlankString(obj, path, "book_code")
                if (code != null && !seen.add(code)) errors += "$path.book_code 重复：$code"
                val cursor = reqInt(obj, path, "cursor") ?: 0
                if (cursor < 0) errors += "$path.cursor 不能为负数"
                list += BackupBookProgressRecord(
                    bookCode = code ?: "",
                    cursor = cursor,
                    startedAt = optNullableLong(obj, path, "started_at"),
                )
            }
            return list
        }

        private fun decodeBookUnitRanges(root: JSONObject): List<BackupBookUnitRangeRecord> {
            val arr = reqArray(root, "顶层", KEY_BOOK_UNIT_RANGES)
            val list = ArrayList<BackupBookUnitRangeRecord>(arr.length())
            val seen = HashSet<String>()
            for (i in 0 until arr.length()) {
                val obj = arrayObject(KEY_BOOK_UNIT_RANGES, arr, i) ?: continue
                val path = "${KEY_BOOK_UNIT_RANGES}[$i]"
                val code = reqNonBlankString(obj, path, "book_code")
                if (code != null && !seen.add(code)) errors += "$path.book_code 重复：$code"
                val start = reqInt(obj, path, "start_pos") ?: 0
                val end = reqInt(obj, path, "end_pos") ?: 0
                if (start < 1) errors += "$path.start_pos 必须 >= 1"
                if (end < start) errors += "$path.end_pos 必须 >= start_pos"
                list += BackupBookUnitRangeRecord(
                    bookCode = code ?: "",
                    startPos = start,
                    endPos = end,
                )
            }
            return list
        }

        private fun decodeStudyStates(root: JSONObject): List<BackupStudyStateRecord> {
            val arr = reqArray(root, "顶层", KEY_STUDY_STATES)
            val list = ArrayList<BackupStudyStateRecord>(arr.length())
            val seen = HashSet<String>()
            for (i in 0 until arr.length()) {
                val obj = arrayObject(KEY_STUDY_STATES, arr, i) ?: continue
                val path = "${KEY_STUDY_STATES}[$i]"
                val spelling = reqNonBlankString(obj, path, "spelling")
                if (spelling != null && !seen.add(spelling.lowercase())) {
                    errors += "$path.spelling 重复：$spelling"
                }
                val status = reqNonBlankString(obj, path, "status")
                if (status != null && status !in SUPPORTED_STATUSES) {
                    errors += "$path.status 非法：$status"
                }
                val stability = reqDouble(obj, path, "stability") ?: 0.0
                val difficulty = reqDouble(obj, path, "difficulty") ?: 0.0
                val dueAt = reqLong(obj, path, "due_at") ?: 0L
                val lastReviewAt = reqLong(obj, path, "last_review_at") ?: 0L
                val reps = reqInt(obj, path, "reps") ?: 0
                if (reps < 0) errors += "$path.reps 不能为负数"
                val lapses = reqInt(obj, path, "lapses") ?: 0
                if (lapses < 0) errors += "$path.lapses 不能为负数"
                val masteredAt = optNullableLong(obj, path, "mastered_at")
                val masteredBy = optNullableString(obj, path, "mastered_by")
                if (masteredBy != null && masteredBy !in SUPPORTED_MASTERED_BY) {
                    errors += "$path.mastered_by 非法：$masteredBy"
                }
                list += BackupStudyStateRecord(
                    spelling = spelling ?: "",
                    status = status ?: "",
                    stability = stability,
                    difficulty = difficulty,
                    dueAt = dueAt,
                    lastReviewAt = lastReviewAt,
                    reps = reps,
                    lapses = lapses,
                    masteredAt = masteredAt,
                    masteredBy = masteredBy,
                )
            }
            return list
        }

        private fun decodeReviewLogs(root: JSONObject): List<BackupReviewLogRecord> {
            val arr = reqArray(root, "顶层", KEY_REVIEW_LOGS)
            val list = ArrayList<BackupReviewLogRecord>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arrayObject(KEY_REVIEW_LOGS, arr, i) ?: continue
                val path = "${KEY_REVIEW_LOGS}[$i]"
                val spelling = reqNonBlankString(obj, path, "spelling")
                val sessionType = reqNonBlankString(obj, path, "session_type")
                if (sessionType != null && sessionType !in SUPPORTED_SESSION_TYPES) {
                    errors += "$path.session_type 非法：$sessionType"
                }
                val rating = reqInt(obj, path, "rating") ?: 0
                if (rating !in 1..4) errors += "$path.rating 必须在 1..4 之间"
                val elapsed = reqDouble(obj, path, "elapsed_days") ?: 0.0
                val scheduled = reqDouble(obj, path, "scheduled_days") ?: 0.0
                val reviewedAt = reqLong(obj, path, "reviewed_at") ?: 0L
                list += BackupReviewLogRecord(
                    spelling = spelling ?: "",
                    sessionType = sessionType ?: "",
                    rating = rating,
                    elapsedDays = elapsed,
                    scheduledDays = scheduled,
                    reviewedAt = reviewedAt,
                )
            }
            return list
        }

        private fun decodeDailyStats(root: JSONObject): List<BackupDailyStatRecord> {
            val arr = reqArray(root, "顶层", KEY_DAILY_STATS)
            val list = ArrayList<BackupDailyStatRecord>(arr.length())
            val seenDays = HashSet<String>()
            for (i in 0 until arr.length()) {
                val obj = arrayObject(KEY_DAILY_STATS, arr, i) ?: continue
                val path = "${KEY_DAILY_STATS}[$i]"
                val day = reqNonBlankString(obj, path, "day")
                if (day != null && !seenDays.add(day)) errors += "$path.day 重复：$day"
                val newLearned = reqInt(obj, path, "new_learned") ?: 0
                if (newLearned < 0) errors += "$path.new_learned 不能为负数"
                val reviews = reqInt(obj, path, "reviews") ?: 0
                if (reviews < 0) errors += "$path.reviews 不能为负数"
                val again = reqInt(obj, path, "again_count") ?: 0
                if (again < 0) errors += "$path.again_count 不能为负数"
                val duration = reqLong(obj, path, "duration_ms") ?: 0L
                if (duration < 0) errors += "$path.duration_ms 不能为负数"
                list += BackupDailyStatRecord(
                    day = day ?: "",
                    newLearned = newLearned,
                    reviews = reviews,
                    againCount = again,
                    durationMs = duration,
                )
            }
            return list
        }

        private fun decodeNotebookItems(root: JSONObject): List<BackupNotebookItemRecord> {
            val arr = reqArray(root, "顶层", KEY_NOTEBOOK_ITEMS)
            val list = ArrayList<BackupNotebookItemRecord>(arr.length())
            val seen = HashSet<String>()
            for (i in 0 until arr.length()) {
                val obj = arrayObject(KEY_NOTEBOOK_ITEMS, arr, i) ?: continue
                val path = "${KEY_NOTEBOOK_ITEMS}[$i]"
                val spelling = reqNonBlankString(obj, path, "spelling")
                if (spelling != null && !seen.add(spelling.lowercase())) {
                    errors += "$path.spelling 重复：$spelling"
                }
                val addedAt = reqLong(obj, path, "added_at") ?: 0L
                list += BackupNotebookItemRecord(spelling = spelling ?: "", addedAt = addedAt)
            }
            return list
        }

        private fun decodeNotes(root: JSONObject): List<BackupNoteRecord> {
            val arr = reqArray(root, "顶层", KEY_NOTES)
            val list = ArrayList<BackupNoteRecord>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arrayObject(KEY_NOTES, arr, i) ?: continue
                val path = "${KEY_NOTES}[$i]"
                val spelling = reqNonBlankString(obj, path, "spelling")
                val content = reqNonBlankString(obj, path, "content")
                val createdAt = reqLong(obj, path, "created_at") ?: 0L
                val updatedAt = reqLong(obj, path, "updated_at") ?: 0L
                list += BackupNoteRecord(
                    spelling = spelling ?: "",
                    content = content ?: "",
                    createdAt = createdAt,
                    updatedAt = updatedAt,
                )
            }
            return list
        }

        private fun decodeDictSources(root: JSONObject): List<BackupDictSourceRecord> {
            val arr = reqArray(root, "顶层", KEY_DICT_SOURCES)
            val list = ArrayList<BackupDictSourceRecord>(arr.length())
            val seenIds = HashSet<Long>()
            for (i in 0 until arr.length()) {
                val obj = arrayObject(KEY_DICT_SOURCES, arr, i) ?: continue
                val path = "${KEY_DICT_SOURCES}[$i]"
                val id = reqLong(obj, path, "id") ?: 0L
                if (id < 1) {
                    errors += "$path.id 必须 >= 1"
                } else if (!seenIds.add(id)) {
                    errors += "$path.id 重复：$id"
                }
                val title = reqNonBlankString(obj, path, "title")
                val kind = reqNonBlankString(obj, path, "kind")
                val enabled = reqBoolean(obj, path, "enabled") ?: true
                val sortOrder = reqInt(obj, path, "sort_order") ?: 0
                list += BackupDictSourceRecord(
                    id = id,
                    title = title ?: "",
                    description = optNullableString(obj, path, "description"),
                    author = optNullableString(obj, path, "author"),
                    email = optNullableString(obj, path, "email"),
                    website = optNullableString(obj, path, "website"),
                    copyright = optNullableString(obj, path, "copyright"),
                    kind = kind ?: "lingoes_txt",
                    enabled = enabled,
                    sortOrder = sortOrder,
                    createdAt = optNullableLong(obj, path, "created_at"),
                )
            }
            return list
        }

        private fun decodeLookupHistory(root: JSONObject): List<BackupLookupHistoryRecord> {
            val arr = reqArray(root, "顶层", KEY_LOOKUP_HISTORY)
            val list = ArrayList<BackupLookupHistoryRecord>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arrayObject(KEY_LOOKUP_HISTORY, arr, i) ?: continue
                val path = "${KEY_LOOKUP_HISTORY}[$i]"
                val query = reqNonBlankString(obj, path, "query")
                val lookedAt = reqLong(obj, path, "looked_at") ?: 0L
                list += BackupLookupHistoryRecord(query = query ?: "", lookedAt = lookedAt)
            }
            return list
        }

        private fun decodeLookupFavorites(root: JSONObject): List<BackupLookupFavoriteRecord> {
            val arr = reqArray(root, "顶层", KEY_LOOKUP_FAVORITES)
            val list = ArrayList<BackupLookupFavoriteRecord>(arr.length())
            val seen = HashSet<String>()
            for (i in 0 until arr.length()) {
                val obj = arrayObject(KEY_LOOKUP_FAVORITES, arr, i) ?: continue
                val path = "${KEY_LOOKUP_FAVORITES}[$i]"
                val query = reqNonBlankString(obj, path, "query")
                if (query != null && !seen.add(query)) errors += "$path.query 重复：$query"
                val addedAt = reqLong(obj, path, "added_at") ?: 0L
                list += BackupLookupFavoriteRecord(query = query ?: "", addedAt = addedAt)
            }
            return list
        }
    }
}
