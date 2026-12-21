package com.personal.offlinevocab.feature.settings.backup

import androidx.room.withTransaction
import com.personal.offlinevocab.core.database.AppDatabase
import com.personal.offlinevocab.core.database.BookEntity
import com.personal.offlinevocab.core.database.BookProgressEntity
import com.personal.offlinevocab.core.database.BookUnitRangeEntity
import com.personal.offlinevocab.core.database.BookWordEntity
import com.personal.offlinevocab.core.database.DailyStatEntity
import com.personal.offlinevocab.core.database.DictSourceEntity
import com.personal.offlinevocab.core.database.LookupFavoriteEntity
import com.personal.offlinevocab.core.database.LookupHistoryEntity
import com.personal.offlinevocab.core.database.NoteEntity
import com.personal.offlinevocab.core.database.NotebookItemEntity
import com.personal.offlinevocab.core.database.ReviewLogEntity
import com.personal.offlinevocab.core.database.StudyStateEntity
import com.personal.offlinevocab.core.database.WordEntity
import com.personal.offlinevocab.core.database.WordSpellingRow
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.BACKUP_SCHEMA_VERSION
import com.personal.offlinevocab.core.model.BookSource
import com.personal.offlinevocab.core.model.BackupCounts
import com.personal.offlinevocab.core.model.BackupExportResult
import com.personal.offlinevocab.core.model.BackupImportMode
import com.personal.offlinevocab.core.model.BackupImportReport
import com.personal.offlinevocab.core.model.BackupPrecheck
import com.personal.offlinevocab.core.model.NOTEBOOK_BOOK_CODE
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.model.WordSource
import com.personal.offlinevocab.core.repository.BackupService
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.feature.settings.domain.AboutInfo
import com.personal.offlinevocab.feature.settings.domain.formatBackupFileName
import kotlinx.coroutines.CancellationException

/**
 * A14b 备份 JSON v3 服务实现（core.repository.BackupService）。
 *
 * 构造依赖：
 * - [db]：Room AppDatabase（通过 DAO 的 getAll/insertAll/clear/upsert 系列读取与恢复用户区数据；
 *   不新增 SQL，不修改 core 包；settings 通过 [settingsRepository] 读写）。
 * - [settingsRepository]：SettingsRepository（设置导出使用 getSettings；导入使用各 setXxx 与 resetToDefaults）。
 * - [clock]：AppClock（exportedAt/文件名/默认生词本创建时间，不直接使用系统时钟）。
 * - [appVersion]：写入备份 app_version 字段；默认 [AboutInfo.FALLBACK_VERSION_NAME]，A15 可传真实版本名。
 *
 * 语义（与 BackupService/BackupModels KDoc 一致）：
 * - 导出：用户区数据 + 自定义词书（按 spelling/释义/position）+ IMPORT 词 + dict_source 元数据 +
 *   查词历史（includeLookupHistory=false 时省略）/收藏 + 设置；不包含 dict_entry 正文与 online_lookup_cache。
 * - precheck：只解析并校验 JSON，不修改任何数据；旧版本/未来版本/畸形 JSON 明确报错。
 * - import：先做与 precheck 相同校验与数据库可解析性校验，失败返回 success=false 且不改动任何数据；
 *   写入在单个 db.withTransaction 中完成，失败整体回滚。
 *   REPLACE：替换用户区数据（自定义词书/进度/单元范围/学习状态/日志/统计/生词本/笔记/设置/查词历史收藏/
 *   扩展词典元数据），不删除或覆盖扩展词典正文（dict_entry）、在线缓存、内置词库与内置词书。
 *   MERGE：按主键/自然键合并，冲突项以备份为准，不删除备份中未出现的现有数据。
 */
class BackupServiceImpl(
    private val db: AppDatabase,
    private val settingsRepository: SettingsRepository,
    private val clock: AppClock = SystemAppClock(),
    private val appVersion: String = AboutInfo.FALLBACK_VERSION_NAME,
) : BackupService {

    override suspend fun export(includeLookupHistory: Boolean): BackupExportResult {
        val now = clock.now()
        val settings = settingsRepository.getSettings()
        val settingsMap = settingsToBackupMap(settings)

        val allWords = db.wordDao().getAllWords()
        val wordById = allWords.associateBy { it.id }

        val activeBookCode = settings.activeBookId?.let { id -> db.bookDao().getById(id)?.code }

        val importWords = allWords
            .filter { it.source == WordSource.IMPORT.dbValue }
            .map { word ->
                BackupWordRecord(
                    spelling = word.spelling,
                    translation = word.translation,
                    sw = word.sw,
                    phonetic = word.phonetic,
                    definition = word.definition,
                    pos = word.pos,
                    collins = word.collins,
                    oxford = word.oxford,
                    bnc = word.bnc,
                    frq = word.frq,
                    tag = word.tag,
                    source = WordSource.IMPORT.dbValue,
                )
            }

        val customBooks = db.bookDao().getCustomBooks().map { book ->
            val rows = db.bookDao().getBookWordRows(book.id)
            val words = rows.mapNotNull { row ->
                val word = wordById[row.wordId] ?: return@mapNotNull null
                BackupBookWordRecord(
                    spelling = word.spelling,
                    translation = word.translation,
                    position = row.position,
                )
            }
            BackupBookRecord(
                code = book.code,
                name = book.name,
                source = if (BookSource.fromDbValue(book.source).isCustom) book.source else BookSource.IMPORT.dbValue,
                createdAt = book.createdAt,
                words = words,
            )
        }

        val allBooks = db.bookDao().getAllBooks()
        val bookById = allBooks.associateBy { it.id }

        val progress = db.bookDao().getAllProgress().mapNotNull { row ->
            val code = bookById[row.bookId]?.code ?: return@mapNotNull null
            BackupBookProgressRecord(bookCode = code, cursor = row.cursor, startedAt = row.startedAt)
        }
        val unitRanges = db.bookDao().getAllUnitRanges().mapNotNull { row ->
            val code = bookById[row.bookId]?.code ?: return@mapNotNull null
            BackupBookUnitRangeRecord(bookCode = code, startPos = row.startPos, endPos = row.endPos)
        }

        val studyStates = db.studyDao().getAllStates().mapNotNull { state ->
            val word = wordById[state.wordId] ?: return@mapNotNull null
            BackupStudyStateRecord(
                spelling = word.spelling,
                status = state.status,
                stability = state.stability,
                difficulty = state.difficulty,
                dueAt = state.dueAt,
                lastReviewAt = state.lastReviewAt,
                reps = state.reps,
                lapses = state.lapses,
                masteredAt = state.masteredAt,
                masteredBy = state.masteredBy,
            )
        }.sortedBy { it.spelling.lowercase() }

        val reviewLogs = db.reviewLogDao().getAll().mapNotNull { log ->
            val word = wordById[log.wordId] ?: return@mapNotNull null
            BackupReviewLogRecord(
                spelling = word.spelling,
                sessionType = log.sessionType,
                rating = log.rating,
                elapsedDays = log.elapsedDays,
                scheduledDays = log.scheduledDays,
                reviewedAt = log.reviewedAt,
            )
        }

        val dailyStats = db.dailyStatDao().getAll().map { stat ->
            BackupDailyStatRecord(
                day = stat.day,
                newLearned = stat.newLearned,
                reviews = stat.reviews,
                againCount = stat.againCount,
                durationMs = stat.durationMs,
            )
        }

        val notebookItems = db.notebookDao().getAll().mapNotNull { item ->
            val word = wordById[item.wordId] ?: return@mapNotNull null
            BackupNotebookItemRecord(spelling = word.spelling, addedAt = item.addedAt)
        }

        val notes = db.noteDao().getAll().mapNotNull { note ->
            val word = wordById[note.wordId] ?: return@mapNotNull null
            BackupNoteRecord(
                spelling = word.spelling,
                content = note.content,
                createdAt = note.createdAt,
                updatedAt = note.updatedAt,
            )
        }

        val dictSources = db.dictDao().getAllSources().map { source ->
            BackupDictSourceRecord(
                id = source.id,
                title = source.title,
                description = source.description,
                author = source.author,
                email = source.email,
                website = source.website,
                copyright = source.copyright,
                kind = source.kind,
                enabled = source.enabled,
                sortOrder = source.sortOrder,
                createdAt = source.createdAt,
            )
        }

        val history = if (includeLookupHistory) {
            db.lookupHistoryDao().getAll().map { BackupLookupHistoryRecord(query = it.query, lookedAt = it.lookedAt) }
        } else {
            emptyList()
        }
        val favorites = db.lookupFavoriteDao().getAll().map {
            BackupLookupFavoriteRecord(query = it.query, addedAt = it.addedAt)
        }

        val payload = BackupPayload(
            schemaVersion = BACKUP_SCHEMA_VERSION,
            exportedAt = now,
            appVersion = appVersion,
            includeLookupHistory = includeLookupHistory,
            activeBookCode = activeBookCode,
            settings = settingsMap,
            words = importWords,
            books = customBooks,
            bookProgress = progress,
            bookUnitRanges = unitRanges,
            studyStates = studyStates,
            reviewLogs = reviewLogs,
            dailyStats = dailyStats,
            notebookItems = notebookItems,
            notes = notes,
            dictSources = dictSources,
            lookupHistory = history,
            lookupFavorites = favorites,
        )
        val json = BackupJsonCodec.encode(payload)
        return BackupExportResult(
            fileName = formatBackupFileName(now, clock.zoneId()),
            json = json,
            schemaVersion = BACKUP_SCHEMA_VERSION,
            exportedAt = now,
            counts = BackupJsonCodec.countsOf(payload),
        )
    }

    override suspend fun precheck(json: String): BackupPrecheck {
        return when (val decoded = BackupJsonCodec.decode(json)) {
            is BackupDecodeResult.Invalid -> BackupPrecheck(
                valid = false,
                schemaVersion = decoded.schemaVersion,
                exportedAt = decoded.exportedAt,
                errors = decoded.errors,
                warnings = emptyList(),
            )
            is BackupDecodeResult.Valid -> {
                val payload = decoded.payload
                BackupPrecheck(
                    valid = true,
                    schemaVersion = payload.schemaVersion,
                    exportedAt = payload.exportedAt,
                    appVersion = payload.appVersion,
                    counts = BackupJsonCodec.countsOf(payload),
                    errors = emptyList(),
                    warnings = decoded.warnings + extraWarnings(payload),
                )
            }
        }
    }

    override suspend fun import(json: String, mode: BackupImportMode): BackupImportReport {
        val decoded = BackupJsonCodec.decode(json)
        if (decoded is BackupDecodeResult.Invalid) {
            return BackupImportReport(success = false, mode = mode, errors = decoded.errors)
        }
        val valid = decoded as BackupDecodeResult.Valid
        val payload = valid.payload
        val warnings = decoded.warnings.toMutableList()

        val databaseErrors = validateAgainstDatabase(payload)
        if (databaseErrors.isNotEmpty()) {
            return BackupImportReport(
                success = false,
                mode = mode,
                errors = databaseErrors,
                warnings = warnings,
            )
        }
        return try {
            val imported = db.withTransaction { applyImport(payload, mode, warnings) }
            BackupImportReport(
                success = true,
                mode = mode,
                imported = imported,
                warnings = (warnings + extraWarnings(payload)).distinct(),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            BackupImportReport(
                success = false,
                mode = mode,
                errors = listOf("导入失败，已回滚，现有数据未改动：${e.message ?: e.javaClass.simpleName}"),
                warnings = warnings,
            )
        }
    }

    // ---------------------------------------------------------------- 导出辅助

    private fun settingsToBackupMap(settings: AppSettings): Map<String, String> = linkedMapOf(
        BackupSettingKeys.DAILY_NEW to settings.dailyNew.toString(),
        BackupSettingKeys.DAILY_REVIEW_LIMIT to settings.dailyReviewLimit.toString(),
        BackupSettingKeys.AUTO_PRONOUNCE to settings.autoPronounce.toString(),
        BackupSettingKeys.SPEECH_RATE to settings.speechRate.toString(),
        BackupSettingKeys.SHOW_ENGLISH_DEFINITION to settings.showEnglishDefinition.toString(),
        BackupSettingKeys.THEME_MODE to settings.themeMode.dbValue,
        BackupSettingKeys.FONT_SCALE to settings.fontScale.toString(),
        BackupSettingKeys.FONT_FAMILY to settings.fontFamily,
        BackupSettingKeys.PASS_STREAK to settings.passStreak.toString(),
        BackupSettingKeys.AUTO_GRADUATE_THRESHOLD_DAYS to settings.autoGraduateThresholdDays.toString(),
        BackupSettingKeys.ONBOARDING_DONE to settings.onboardingDone.toString(),
        BackupSettingKeys.ONLINE_LOOKUP_ENABLED to settings.onlineLookupEnabled.toString(),
        BackupSettingKeys.ONLINE_LOOKUP_AUTO to settings.onlineLookupAuto.toString(),
        BackupSettingKeys.LISTEN_INTERVAL_SECONDS to settings.listenIntervalSeconds.toString(),
        BackupSettingKeys.LISTEN_KEEP_SCREEN_ON to settings.listenKeepScreenOn.toString(),
        BackupSettingKeys.SIMPLE_MODE to settings.simpleMode.toString(),
        BackupSettingKeys.REMINDER_ENABLED to settings.reminderEnabled.toString(),
        BackupSettingKeys.REMINDER_MINUTES to settings.reminderMinutes.toString(),
    )

    private fun extraWarnings(payload: BackupPayload): List<String> = buildList {
        if (payload.dictSources.isNotEmpty()) {
            add("备份仅包含扩展词典元数据，不包含词条正文；导入后如需查词请在词典管理中重新导入原始词典文件")
        }
        if (!payload.includeLookupHistory) {
            add("此备份不包含查词历史（导出时已选择不含历史）")
        }
    }

    // ---------------------------------------------------------------- 导入前数据库校验（只读，不改数据）

    private suspend fun validateAgainstDatabase(payload: BackupPayload): List<String> {
        val existingSpellings: List<WordSpellingRow> = db.wordDao().getAllWordSpellings()
        val existing = existingSpellings.mapTo(HashSet()) { it.spelling.lowercase() }
        val payloadWords = HashMap<String, BackupWordRecord>()
        payload.words.forEach { payloadWords.putIfAbsent(it.spelling.trim().lowercase(), it) }
        val bookWordTranslations = HashMap<String, String>()
        payload.books.forEach { book ->
            book.words.forEach { word ->
                bookWordTranslations.putIfAbsent(word.spelling.trim().lowercase(), word.translation)
            }
        }
        val missing = LinkedHashSet<String>()
        fun check(spelling: String, context: String) {
            val key = spelling.trim().lowercase()
            if (key in existing) return
            if (payloadWords.containsKey(key)) return
            if (!bookWordTranslations[key].isNullOrBlank()) return
            missing += "$context 引用了无法解析的单词「$spelling」：本机词库不存在且备份未提供释义"
        }
        payload.studyStates.forEach { check(it.spelling, "study_states") }
        payload.reviewLogs.forEach { check(it.spelling, "review_logs") }
        payload.notebookItems.forEach { check(it.spelling, "notebook_items") }
        payload.notes.forEach { check(it.spelling, "notes") }
        payload.books.forEach { book ->
            book.words.forEach { word -> check(word.spelling, "books.${book.name}") }
        }
        if (missing.size <= MAX_VALIDATION_ERRORS) return missing.toList()
        val head = missing.take(MAX_VALIDATION_ERRORS).toList()
        return head + "另有 ${missing.size - MAX_VALIDATION_ERRORS} 项无法解析的单词引用未列出"
    }

    // ---------------------------------------------------------------- 事务写入

    private suspend fun applyImport(
        payload: BackupPayload,
        mode: BackupImportMode,
        warnings: MutableList<String>,
    ): BackupCounts {
        val replace = mode == BackupImportMode.REPLACE

        // ---------- 1) 单词引用解析（按 spelling 小写；缺失的 IMPORT 词按备份记录创建/更新） ----------
        val allWords = db.wordDao().getAllWords()
        val wordBySpelling = HashMap<String, WordEntity>()
        allWords.forEach { word -> wordBySpelling.putIfAbsent(word.spelling.lowercase(), word) }
        var nextWordId = (allWords.maxOfOrNull { it.id } ?: 0L) + 1

        val payloadWords = HashMap<String, BackupWordRecord>()
        payload.words.forEach { payloadWords.putIfAbsent(it.spelling.trim().lowercase(), it) }

        suspend fun ensureBackupWord(record: BackupWordRecord): Long {
            val key = record.spelling.trim().lowercase()
            val existing = wordBySpelling[key]
            if (existing != null) {
                if (existing.source == WordSource.IMPORT.dbValue) {
                    val updated = existing.copy(
                        sw = record.sw,
                        phonetic = record.phonetic,
                        definition = record.definition,
                        translation = record.translation,
                        pos = record.pos,
                        collins = record.collins,
                        oxford = record.oxford,
                        bnc = record.bnc,
                        frq = record.frq,
                        tag = record.tag,
                    )
                    if (updated != existing) {
                        db.wordDao().upsertWord(updated)
                        wordBySpelling[key] = updated
                    }
                }
                return existing.id
            }
            val id = nextWordId++
            val entity = WordEntity(
                id = id,
                spelling = record.spelling.trim(),
                sw = record.sw,
                phonetic = record.phonetic,
                definition = record.definition,
                translation = record.translation,
                pos = record.pos,
                collins = record.collins,
                oxford = record.oxford,
                bnc = record.bnc,
                frq = record.frq,
                tag = record.tag,
                source = WordSource.IMPORT.dbValue,
            )
            db.wordDao().upsertWord(entity)
            wordBySpelling[key] = entity
            return id
        }

        payload.words.forEach { ensureBackupWord(it) }

        suspend fun resolveWordId(spelling: String, bookTranslation: String? = null): Long {
            val key = spelling.trim().lowercase()
            wordBySpelling[key]?.let { return it.id }
            val record = payloadWords[key]
            if (record != null) return ensureBackupWord(record)
            if (!bookTranslation.isNullOrBlank()) {
                val id = nextWordId++
                val entity = WordEntity(
                    id = id,
                    spelling = spelling.trim(),
                    sw = stripWord(spelling),
                    translation = bookTranslation.trim(),
                    source = WordSource.IMPORT.dbValue,
                )
                db.wordDao().upsertWord(entity)
                wordBySpelling[key] = entity
                return id
            }
            error("无法解析单词引用：$spelling")
        }

        // ---------- 2) 自定义词书与 book_word ----------
        if (replace) {
            val existingCustom = db.bookDao().getCustomBooks()
            for (book in existingCustom) {
                db.bookDao().deleteBookWords(book.id)
                db.bookDao().deleteProgress(book.id)
                db.bookDao().deleteUnitRange(book.id)
                db.bookDao().deleteBook(book.id)
            }
        }
        val booksNow = db.bookDao().getAllBooks()
        val bookByCode = booksNow.associateBy { it.code }.toMutableMap()
        val usedCodes = bookByCode.keys.toMutableSet()
        val customPool = if (replace) mutableListOf() else db.bookDao().getCustomBooks().toMutableList()
        val codeToBookId = HashMap<String, Long>()
        var customBooksWritten = 0
        var customBookWordsWritten = 0

        suspend fun allocateBookId(): Long =
            (db.bookDao().getAllBooks().maxOfOrNull { it.id } ?: 0L) + 1L

        suspend fun ensureNotebookBook(): Long {
            val existing = db.bookDao().getByCode(NOTEBOOK_BOOK_CODE)
            if (existing != null) {
                bookByCode[NOTEBOOK_BOOK_CODE] = existing
                usedCodes += existing.code
                return existing.id
            }
            val id = allocateBookId()
            val entity = BookEntity(
                id = id,
                code = NOTEBOOK_BOOK_CODE,
                name = "生词本",
                total = 0,
                isCustom = false,
                source = BookSource.NOTEBOOK.dbValue,
                createdAt = clock.now(),
            )
            db.bookDao().upsertBook(entity)
            bookByCode[NOTEBOOK_BOOK_CODE] = entity
            usedCodes += NOTEBOOK_BOOK_CODE
            return id
        }

        for (record in payload.books) {
            // MERGE 自然键优先按词书名（code 为本地自增 id 派生的 custom-N，跨设备可能碰撞到无关词书）。
            val matchIndex = if (replace) {
                -1
            } else {
                val byName = customPool.indexOfFirst { it.name == record.name.trim() }
                if (byName >= 0) byName else customPool.indexOfFirst { it.code == record.code.trim() }
            }
            val matched = if (matchIndex >= 0) customPool.removeAt(matchIndex) else null

            val bookId: Long
            val bookCode: String
            val entity: BookEntity
            if (matched != null) {
                bookId = matched.id
                bookCode = matched.code
                entity = matched.copy(
                    name = record.name.trim(),
                    total = 0,
                    isCustom = true,
                    source = record.source,
                    createdAt = record.createdAt ?: matched.createdAt,
                )
                db.bookDao().upsertBook(entity)
                db.bookDao().deleteBookWords(bookId)
                bookByCode[bookCode] = entity
            } else {
                bookId = allocateBookId()
                val desired = record.code.trim()
                bookCode = if (desired !in usedCodes) {
                    desired
                } else {
                    var candidate = "custom-$bookId"
                    var suffix = 1
                    while (candidate in usedCodes) {
                        suffix++
                        candidate = "custom-$bookId-$suffix"
                    }
                    candidate
                }
                entity = BookEntity(
                    id = bookId,
                    code = bookCode,
                    name = record.name.trim(),
                    total = 0,
                    isCustom = true,
                    source = record.source,
                    createdAt = record.createdAt,
                )
                db.bookDao().upsertBook(entity)
                bookByCode[bookCode] = entity
                usedCodes += bookCode
            }
            codeToBookId[record.code.trim()] = bookId

            val rows = ArrayList<BookWordEntity>(record.words.size)
            for (word in record.words) {
                val wordId = resolveWordId(word.spelling, word.translation)
                rows += BookWordEntity(bookId = bookId, wordId = wordId, position = word.position)
            }
            if (rows.isNotEmpty()) db.bookDao().insertBookWords(rows)
            db.bookDao().updateTotal(bookId, rows.size)
            customBooksWritten++
            customBookWordsWritten += rows.size
        }

        // ---------- 3) 词书进度与单元范围 ----------
        if (replace) {
            db.bookDao().clearProgress()
            db.bookDao().clearUnitRanges()
        }
        val notebookNeeded = payload.notebookItems.isNotEmpty() ||
            payload.bookProgress.any { it.bookCode == NOTEBOOK_BOOK_CODE } ||
            payload.bookUnitRanges.any { it.bookCode == NOTEBOOK_BOOK_CODE }
        if (notebookNeeded) ensureNotebookBook()

        suspend fun resolveBookId(code: String): Long? {
            codeToBookId[code]?.let { return it }
            bookByCode[code]?.let { return it.id }
            val found = db.bookDao().getByCode(code)
            if (found != null) {
                bookByCode[found.code] = found
                usedCodes += found.code
                return found.id
            }
            return null
        }

        var progressApplied = 0
        for (progress in payload.bookProgress) {
            val bookId = resolveBookId(progress.bookCode)
            if (bookId == null) {
                warnings += "跳过无法解析的词书进度：${progress.bookCode}"
                continue
            }
            db.bookDao().upsertProgress(
                BookProgressEntity(bookId = bookId, cursor = progress.cursor, startedAt = progress.startedAt),
            )
            progressApplied++
        }
        for (range in payload.bookUnitRanges) {
            val bookId = resolveBookId(range.bookCode)
            if (bookId == null) {
                warnings += "跳过无法解析的词书单元范围：${range.bookCode}"
                continue
            }
            db.bookDao().upsertUnitRange(
                BookUnitRangeEntity(bookId = bookId, startPos = range.startPos, endPos = range.endPos),
            )
        }

        // ---------- 4) 学习状态 ----------
        if (replace) db.studyDao().clearStates()
        val stateEntities = payload.studyStates.map { state ->
            StudyStateEntity(
                wordId = resolveWordId(state.spelling),
                status = state.status,
                stability = state.stability,
                difficulty = state.difficulty,
                dueAt = state.dueAt,
                lastReviewAt = state.lastReviewAt,
                reps = state.reps,
                lapses = state.lapses,
                masteredAt = state.masteredAt,
                masteredBy = state.masteredBy,
            )
        }
        if (stateEntities.isNotEmpty()) {
            if (replace) db.studyDao().insertStates(stateEntities) else db.studyDao().upsertStates(stateEntities)
        }

        // ---------- 5) 复习日志（MERGE 按自然键保留一份，避免重复导入累加） ----------
        var reviewLogsWritten = 0
        if (replace) {
            db.reviewLogDao().clear()
            val logEntities = payload.reviewLogs.map { log ->
                ReviewLogEntity(
                    wordId = resolveWordId(log.spelling),
                    sessionType = log.sessionType,
                    rating = log.rating,
                    elapsedDays = log.elapsedDays,
                    scheduledDays = log.scheduledDays,
                    reviewedAt = log.reviewedAt,
                )
            }
            if (logEntities.isNotEmpty()) {
                db.reviewLogDao().insertAll(logEntities)
            }
            reviewLogsWritten = logEntities.size
        } else {
            val existingKeys = HashSet<ReviewLogKey>()
            db.reviewLogDao().getAll().forEach { row ->
                existingKeys += ReviewLogKey(
                    wordId = row.wordId,
                    sessionType = row.sessionType,
                    rating = row.rating,
                    elapsedDays = row.elapsedDays,
                    scheduledDays = row.scheduledDays,
                    reviewedAt = row.reviewedAt,
                )
            }
            val toInsert = ArrayList<ReviewLogEntity>()
            for (log in payload.reviewLogs) {
                val wordId = resolveWordId(log.spelling)
                val key = ReviewLogKey(
                    wordId = wordId,
                    sessionType = log.sessionType,
                    rating = log.rating,
                    elapsedDays = log.elapsedDays,
                    scheduledDays = log.scheduledDays,
                    reviewedAt = log.reviewedAt,
                )
                if (existingKeys.add(key)) {
                    toInsert += ReviewLogEntity(
                        wordId = wordId,
                        sessionType = log.sessionType,
                        rating = log.rating,
                        elapsedDays = log.elapsedDays,
                        scheduledDays = log.scheduledDays,
                        reviewedAt = log.reviewedAt,
                    )
                }
            }
            if (toInsert.isNotEmpty()) {
                db.reviewLogDao().insertAll(toInsert)
            }
            reviewLogsWritten = toInsert.size
        }

        // ---------- 6) 每日统计 ----------
        if (replace) db.dailyStatDao().clear()
        val statEntities = payload.dailyStats.map { stat ->
            DailyStatEntity(
                day = stat.day,
                newLearned = stat.newLearned,
                reviews = stat.reviews,
                againCount = stat.againCount,
                durationMs = stat.durationMs,
            )
        }
        if (statEntities.isNotEmpty()) db.dailyStatDao().insertAll(statEntities)

        // ---------- 7) 生词本与生词本虚拟词书同步 ----------
        if (replace) db.notebookDao().clear()
        val notebookEntities = payload.notebookItems.map { item ->
            NotebookItemEntity(wordId = resolveWordId(item.spelling), addedAt = item.addedAt)
        }
        if (notebookEntities.isNotEmpty()) db.notebookDao().insertAll(notebookEntities)
        run {
            val items = db.notebookDao().getAll()
            val existingBook = db.bookDao().getByCode(NOTEBOOK_BOOK_CODE)
            if (existingBook != null || items.isNotEmpty()) {
                val bookId = existingBook?.id ?: ensureNotebookBook()
                db.bookDao().deleteBookWords(bookId)
                val ordered = items.sortedWith(compareBy<NotebookItemEntity> { it.addedAt }.thenBy { it.wordId })
                val rows = ordered.mapIndexed { index, item ->
                    BookWordEntity(bookId = bookId, wordId = item.wordId, position = index + 1)
                }
                if (rows.isNotEmpty()) db.bookDao().insertBookWords(rows)
                db.bookDao().updateTotal(bookId, rows.size)
            }
        }

        // ---------- 8) 笔记 ----------
        if (replace) {
            db.noteDao().clear()
            val noteEntities = payload.notes.map { note ->
                NoteEntity(
                    wordId = resolveWordId(note.spelling),
                    content = note.content,
                    createdAt = note.createdAt,
                    updatedAt = note.updatedAt,
                )
            }
            if (noteEntities.isNotEmpty()) db.noteDao().insertAll(noteEntities)
        } else if (payload.notes.isNotEmpty()) {
            val queues = HashMap<Pair<Long, Long>, ArrayDeque<NoteEntity>>()
            db.noteDao().getAll().forEach { existing ->
                queues.getOrPut(existing.wordId to existing.createdAt) { ArrayDeque() }.addLast(existing)
            }
            for (note in payload.notes) {
                val wordId = resolveWordId(note.spelling)
                val queue = queues[wordId to note.createdAt]
                val existing = if (queue != null && queue.isNotEmpty()) queue.removeFirst() else null
                if (existing != null) {
                    if (existing.content != note.content || existing.updatedAt != note.updatedAt) {
                        db.noteDao().updateContent(existing.id, note.content, note.updatedAt)
                    }
                } else {
                    db.noteDao().insert(
                        NoteEntity(
                            wordId = wordId,
                            content = note.content,
                            createdAt = note.createdAt,
                            updatedAt = note.updatedAt,
                        ),
                    )
                }
            }
        }

        // ---------- 9) 设置（经 SettingsRepository；active_book_id 按 code 重新映射） ----------
        val settingsApplied = applySettings(payload, replace, warnings) { code -> resolveBookId(code) }

        // ---------- 10) 扩展词典元数据（绝不删除/覆盖 dict_entry 正文） ----------
        val dictApplied = applyDictSources(payload, replace, warnings)

        // ---------- 11) 查词历史与收藏 ----------
        var historyWritten = 0
        if (replace) {
            db.lookupHistoryDao().clear()
            if (payload.lookupHistory.isNotEmpty()) {
                db.lookupHistoryDao().insertAll(
                    payload.lookupHistory.map { LookupHistoryEntity(query = it.query, lookedAt = it.lookedAt) },
                )
            }
            historyWritten = payload.lookupHistory.size
        } else {
            for (item in payload.lookupHistory) {
                db.lookupHistoryDao().deleteByQuery(item.query)
                db.lookupHistoryDao().insert(LookupHistoryEntity(query = item.query, lookedAt = item.lookedAt))
            }
            historyWritten = payload.lookupHistory.size
        }

        if (replace) db.lookupFavoriteDao().clear()
        val favoriteEntities = payload.lookupFavorites.map {
            LookupFavoriteEntity(query = it.query, addedAt = it.addedAt)
        }
        if (favoriteEntities.isNotEmpty()) db.lookupFavoriteDao().insertAll(favoriteEntities)

        return BackupCounts(
            studyStates = stateEntities.size,
            reviewLogs = reviewLogsWritten,
            dailyStats = statEntities.size,
            notebookItems = notebookEntities.size,
            notes = payload.notes.size,
            settings = settingsApplied,
            customBooks = customBooksWritten,
            customBookWords = customBookWordsWritten,
            bookProgress = progressApplied,
            dictSources = dictApplied,
            lookupHistory = historyWritten,
            lookupFavorites = favoriteEntities.size,
        )
    }

    private suspend fun applySettings(
        payload: BackupPayload,
        replace: Boolean,
        warnings: MutableList<String>,
        resolveBook: suspend (String) -> Long?,
    ): Int {
        var applied = 0
        if (replace) settingsRepository.resetToDefaults()
        val values = payload.settings
        values[BackupSettingKeys.DAILY_NEW]?.toIntOrNull()?.let {
            settingsRepository.setDailyNew(it)
            applied++
        }
        values[BackupSettingKeys.DAILY_REVIEW_LIMIT]?.toIntOrNull()?.let {
            settingsRepository.setDailyReviewLimit(it)
            applied++
        }
        values[BackupSettingKeys.AUTO_PRONOUNCE]?.toBooleanStrictOrNull()?.let {
            settingsRepository.setAutoPronounce(it)
            applied++
        }
        values[BackupSettingKeys.SPEECH_RATE]?.toFloatOrNull()?.let {
            settingsRepository.setSpeechRate(it)
            applied++
        }
        values[BackupSettingKeys.SHOW_ENGLISH_DEFINITION]?.toBooleanStrictOrNull()?.let {
            settingsRepository.setShowEnglishDefinition(it)
            applied++
        }
        values[BackupSettingKeys.THEME_MODE]?.let {
            settingsRepository.setThemeMode(ThemeMode.fromDbValue(it))
            applied++
        }
        values[BackupSettingKeys.FONT_SCALE]?.toFloatOrNull()?.let {
            settingsRepository.setFontScale(it)
            applied++
        }
        values[BackupSettingKeys.FONT_FAMILY]?.let {
            settingsRepository.setFontFamily(it)
            applied++
        }
        values[BackupSettingKeys.PASS_STREAK]?.toIntOrNull()?.let {
            settingsRepository.setPassStreak(it)
            applied++
        }
        values[BackupSettingKeys.AUTO_GRADUATE_THRESHOLD_DAYS]?.toIntOrNull()?.let {
            settingsRepository.setAutoGraduateThresholdDays(it)
            applied++
        }
        values[BackupSettingKeys.ONBOARDING_DONE]?.toBooleanStrictOrNull()?.let {
            settingsRepository.setOnboardingDone(it)
            applied++
        }
        values[BackupSettingKeys.ONLINE_LOOKUP_ENABLED]?.toBooleanStrictOrNull()?.let {
            settingsRepository.setOnlineLookupEnabled(it)
            applied++
        }
        values[BackupSettingKeys.ONLINE_LOOKUP_AUTO]?.toBooleanStrictOrNull()?.let {
            settingsRepository.setOnlineLookupAuto(it)
            applied++
        }
        values[BackupSettingKeys.LISTEN_INTERVAL_SECONDS]?.toIntOrNull()?.let {
            settingsRepository.setListenIntervalSeconds(it)
            applied++
        }
        values[BackupSettingKeys.LISTEN_KEEP_SCREEN_ON]?.toBooleanStrictOrNull()?.let {
            settingsRepository.setListenKeepScreenOn(it)
            applied++
        }
        values[BackupSettingKeys.SIMPLE_MODE]?.toBooleanStrictOrNull()?.let {
            settingsRepository.setSimpleMode(it)
            applied++
        }
        values[BackupSettingKeys.REMINDER_ENABLED]?.toBooleanStrictOrNull()?.let {
            settingsRepository.setReminderEnabled(it)
            applied++
        }
        values[BackupSettingKeys.REMINDER_MINUTES]?.toIntOrNull()?.let {
            settingsRepository.setReminderMinutes(it)
            applied++
        }
        payload.activeBookCode?.let { code ->
            val bookId = resolveBook(code)
            if (bookId != null) {
                settingsRepository.setActiveBookId(bookId)
                applied++
            } else {
                warnings += if (replace) {
                    "未找到备份中的当前词书（code=$code），当前词书已清空"
                } else {
                    "未找到备份中的当前词书（code=$code），保留本机当前词书"
                }
            }
        }
        return applied
    }

    private suspend fun applyDictSources(
        payload: BackupPayload,
        replace: Boolean,
        warnings: MutableList<String>,
    ): Int {
        val initialSources = db.dictDao().getAllSources()
        val initialById = initialSources.associateBy { it.id }
        val usedTargetIds = HashSet<Long>()
        val insertedIds = HashSet<Long>()
        var nextId = (initialSources.maxOfOrNull { it.id } ?: 0L) + 1L
        var applied = 0
        for (record in payload.dictSources) {
            val byId = initialById[record.id]?.takeIf { it.id !in usedTargetIds }
            val byTitle = if (byId == null) {
                initialSources.firstOrNull { it.id !in usedTargetIds && it.title == record.title }
            } else {
                null
            }
            val existing = byId ?: byTitle
            if (existing != null) {
                val updated = DictSourceEntity(
                    id = existing.id,
                    title = record.title,
                    description = record.description,
                    author = record.author,
                    email = record.email,
                    website = record.website,
                    copyright = record.copyright,
                    kind = record.kind,
                    enabled = record.enabled,
                    sortOrder = record.sortOrder,
                    createdAt = record.createdAt,
                )
                db.dictDao().updateSource(updated)
                usedTargetIds += existing.id
            } else {
                val desiredId = record.id
                val targetId = if (desiredId !in initialById.keys && desiredId !in insertedIds && desiredId !in usedTargetIds) {
                    desiredId
                } else {
                    var candidate = nextId
                    while (candidate in initialById.keys || candidate in insertedIds || candidate in usedTargetIds) {
                        candidate++
                    }
                    nextId = candidate + 1
                    candidate
                }
                val entity = DictSourceEntity(
                    id = targetId,
                    title = record.title,
                    description = record.description,
                    author = record.author,
                    email = record.email,
                    website = record.website,
                    copyright = record.copyright,
                    kind = record.kind,
                    enabled = record.enabled,
                    sortOrder = record.sortOrder,
                    createdAt = record.createdAt,
                )
                db.dictDao().insertSource(entity)
                insertedIds += targetId
                usedTargetIds += targetId
            }
            applied++
        }
        if (replace) {
            for (existing in db.dictDao().getAllSources()) {
                if (existing.id !in usedTargetIds && existing.id !in insertedIds) {
                    if (db.dictDao().countEntries(existing.id) == 0) {
                        db.dictDao().deleteSource(existing.id)
                    } else {
                        warnings += "已保留本机扩展词典「${existing.title}」及其词条（备份不包含扩展词典正文）"
                    }
                }
            }
        } else {
            // MERGE 绝不删现有元数据（usedTargetIds 仅用于说明；保留未匹配的本机扩展词典）。
        }
        return applied
    }

    private fun stripWord(spelling: String): String =
        spelling.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }

    private data class ReviewLogKey(
        val wordId: Long,
        val sessionType: String,
        val rating: Int,
        val elapsedDays: Double,
        val scheduledDays: Double,
        val reviewedAt: Long,
    )

    companion object {
        private const val MAX_VALIDATION_ERRORS = 20
    }
}
