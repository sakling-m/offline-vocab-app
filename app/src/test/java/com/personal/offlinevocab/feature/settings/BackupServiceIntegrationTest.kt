package com.personal.offlinevocab.feature.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.database.BookEntity
import com.personal.offlinevocab.core.database.BookProgressEntity
import com.personal.offlinevocab.core.database.BookUnitRangeEntity
import com.personal.offlinevocab.core.database.BookWordEntity
import com.personal.offlinevocab.core.database.DailyStatEntity
import com.personal.offlinevocab.core.database.DictEntryEntity
import com.personal.offlinevocab.core.database.DictSourceEntity
import com.personal.offlinevocab.core.database.LookupFavoriteEntity
import com.personal.offlinevocab.core.database.LookupHistoryEntity
import com.personal.offlinevocab.core.database.NoteEntity
import com.personal.offlinevocab.core.database.NotebookItemEntity
import com.personal.offlinevocab.core.database.ReviewLogEntity
import com.personal.offlinevocab.core.database.SettingEntity
import com.personal.offlinevocab.core.database.StudyStateEntity
import com.personal.offlinevocab.core.database.WordEntity
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.BackupCounts
import com.personal.offlinevocab.core.model.BackupImportMode
import com.personal.offlinevocab.core.model.BookSource
import com.personal.offlinevocab.core.model.CustomBookEntry
import com.personal.offlinevocab.core.model.CustomBookImportRequest
import com.personal.offlinevocab.core.model.DictEntryDraft
import com.personal.offlinevocab.core.model.DictSourceKind
import com.personal.offlinevocab.core.model.DictSourceMeta
import com.personal.offlinevocab.core.model.LookupFavorite
import com.personal.offlinevocab.core.model.LookupHistoryItem
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.model.UnitRange
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.time.ZoneId

/**
 * A14b 备份 JSON v3 集成测试（Robolectric + 内存 Room + A04 真实 RepositoryImpl + A05 真实 FsrsScheduler +
 * 真实 BackupServiceImpl）：导出内容/计数/排除项、REPLACE/MERGE 往返、冲突口径、预检与导入失败零改动、
 * 单事务回滚、includeLookupHistory 语义。
 */
@RunWith(RobolectricTestRunner::class)
class BackupServiceIntegrationTest {

    private lateinit var context: Context
    private val opened = mutableListOf<SettingsGraph>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        opened.forEach { runCatching { it.close() } }
        opened.clear()
    }

    private fun newGraph(zone: ZoneId = ZoneId.of("Asia/Shanghai")): SettingsGraph =
        SettingsGraph(context, zone).also { opened += it }

    private val expectedCounts = BackupCounts(
        studyStates = 4,
        reviewLogs = 5,
        dailyStats = 2,
        notebookItems = 2,
        notes = 3,
        settings = 19,
        customBooks = 1,
        customBookWords = 2,
        bookProgress = 2,
        dictSources = 2,
        lookupHistory = 2,
        lookupFavorites = 2,
    )

    // ---------------------------------------------------------------- 快照/比较辅助

    private data class FullDbSnapshot(
        val words: List<WordEntity>,
        val books: List<BookEntity>,
        val bookWords: List<BookWordEntity>,
        val progress: List<BookProgressEntity>,
        val unitRanges: List<BookUnitRangeEntity>,
        val studyStates: List<StudyStateEntity>,
        val reviewLogs: List<ReviewLogEntity>,
        val dailyStats: List<DailyStatEntity>,
        val notebookItems: List<NotebookItemEntity>,
        val notes: List<NoteEntity>,
        val settings: List<SettingEntity>,
        val dictSources: List<DictSourceEntity>,
        val dictEntries: List<DictEntryEntity>,
        val history: List<LookupHistoryEntity>,
        val favorites: List<LookupFavoriteEntity>,
        val onlineCacheCount: Int,
        val onlineCacheMarker: String?,
    )

    private fun snapshot(g: SettingsGraph): FullDbSnapshot = runBlocking {
        val sources = g.db.dictDao().getAllSources()
        val entries = sources.flatMap { source -> g.db.dictDao().getEntries(source.id, 10_000, 0) }
        FullDbSnapshot(
            words = g.db.wordDao().getAllWords().sortedBy { it.id },
            books = g.db.bookDao().getAllBooks().sortedBy { it.id },
            bookWords = g.db.bookDao().getAllBookWordRows().sortedWith(compareBy({ it.bookId }, { it.position }, { it.wordId })),
            progress = g.db.bookDao().getAllProgress().sortedBy { it.bookId },
            unitRanges = g.db.bookDao().getAllUnitRanges().sortedBy { it.bookId },
            studyStates = g.db.studyDao().getAllStates().sortedBy { it.wordId },
            reviewLogs = g.db.reviewLogDao().getAll().sortedBy { it.id },
            dailyStats = g.db.dailyStatDao().getAll().sortedBy { it.day },
            notebookItems = g.db.notebookDao().getAll().sortedBy { it.wordId },
            notes = g.db.noteDao().getAll().sortedBy { it.id },
            settings = g.db.settingDao().getAll().sortedBy { it.key },
            dictSources = sources.sortedBy { it.id },
            dictEntries = entries.sortedBy { it.id },
            history = g.db.lookupHistoryDao().getAll().sortedWith(compareBy({ it.lookedAt }, { it.query })),
            favorites = g.db.lookupFavoriteDao().getAll().sortedBy { it.query },
            onlineCacheCount = g.db.onlineCacheDao().count(),
            onlineCacheMarker = g.db.onlineCacheDao().get("zzzquery")?.result,
        )
    }

    private data class StateTuple(
        val spelling: String,
        val status: String,
        val stability: Double,
        val difficulty: Double,
        val dueAt: Long,
        val lastReviewAt: Long,
        val reps: Int,
        val lapses: Int,
        val masteredAt: Long?,
        val masteredBy: String?,
    )

    private fun statesBySpelling(g: SettingsGraph): Map<String, StateTuple> = runBlocking {
        val words = g.db.wordDao().getAllWords().associateBy { it.id }
        g.db.studyDao().getAllStates().associate { state ->
            val word = words.getValue(state.wordId)
            word.spelling to StateTuple(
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
        }
    }

    private data class LogTuple(
        val spelling: String,
        val sessionType: String,
        val rating: Int,
        val elapsedDays: Double,
        val scheduledDays: Double,
        val reviewedAt: Long,
    )

    private fun reviewLogs(g: SettingsGraph): List<LogTuple> = runBlocking {
        val words = g.db.wordDao().getAllWords().associateBy { it.id }
        g.db.reviewLogDao().getAll().sortedBy { it.id }.map { log ->
            LogTuple(
                spelling = words.getValue(log.wordId).spelling,
                sessionType = log.sessionType,
                rating = log.rating,
                elapsedDays = log.elapsedDays,
                scheduledDays = log.scheduledDays,
                reviewedAt = log.reviewedAt,
            )
        }
    }

    private data class NoteTuple(val spelling: String, val content: String, val createdAt: Long, val updatedAt: Long)

    private fun notes(g: SettingsGraph): List<NoteTuple> = runBlocking {
        val words = g.db.wordDao().getAllWords().associateBy { it.id }
        g.db.noteDao().getAll().sortedBy { it.id }.map { note ->
            NoteTuple(
                spelling = words.getValue(note.wordId).spelling,
                content = note.content,
                createdAt = note.createdAt,
                updatedAt = note.updatedAt,
            )
        }
    }

    private data class NotebookTuple(val spelling: String, val addedAt: Long)

    private fun notebookItems(g: SettingsGraph): List<NotebookTuple> = runBlocking {
        val words = g.db.wordDao().getAllWords().associateBy { it.id }
        g.db.notebookDao().getAll().map { item ->
            NotebookTuple(spelling = words.getValue(item.wordId).spelling, addedAt = item.addedAt)
        }.sortedBy { it.spelling }
    }

    private fun history(g: SettingsGraph): List<LookupHistoryItem> = runBlocking {
        g.db.lookupHistoryDao().getAll().map { LookupHistoryItem(it.query, it.lookedAt) }
    }

    private fun favorites(g: SettingsGraph): List<LookupFavorite> = runBlocking {
        g.db.lookupFavoriteDao().getAll().map { LookupFavorite(it.query, it.addedAt) }
    }

    private fun wordId(g: SettingsGraph, spelling: String): Long = runBlocking {
        g.words.findWordBySpelling(spelling)?.id ?: error("word $spelling not found")
    }

    private fun exportedCounts(g: SettingsGraph): BackupCounts = runBlocking { g.backup.export().counts }

    // ---------------------------------------------------------------- 导出

    @Test
    fun export_producesSchemaV3WithAllUserData_andExcludesDictEntriesAndOnlineCache() {
        val g = newGraph()
        val seed = seedRichGraph(g)
        val before = snapshot(g)

        val export = runBlocking { g.backup.export() }
        assertEquals(3, export.schemaVersion)
        assertEquals(SETTINGS_T0, export.exportedAt)
        assertEquals("offline-vocab-backup-20261220-1000.json", export.fileName)
        assertEquals(expectedCounts, export.counts)
        assertEquals(seed.customBookId, 3L)

        val json = export.json
        assertFalse(json.contains("dict_entry"))
        assertFalse(json.contains("online_lookup_cache"))
        assertFalse(json.contains(RICH_DICT_ENTRY_GOOD_TEXT))
        assertFalse(json.contains("v. 取消（词典正文标记）"))
        assertFalse(json.contains(RICH_ONLINE_CACHE_MARKER))

        val root = JSONObject(json)
        assertEquals(3, root.getInt("schema_version"))
        assertEquals(SETTINGS_T0, root.getLong("exported_at"))
        assertEquals("0.1.0", root.getString("app_version"))
        assertTrue(root.getBoolean("include_lookup_history"))
        assertEquals("custom-3", root.getString("active_book_code"))
        val settings = root.getJSONObject("settings")
        assertEquals(18, settings.length())
        assertEquals("35", settings.getString("daily_new"))
        assertEquals("dark", settings.getString("theme_mode"))
        assertEquals("serif", settings.getString("font_family"))
        assertEquals("false", settings.getString("online_lookup_enabled"))
        assertEquals("true", settings.getString("online_lookup_auto"))
        assertFalse(settings.has("active_book_id"))

        val words = root.getJSONArray("words")
        assertEquals(1, words.length())
        assertEquals(RICH_IMPORT_SPELLING, words.getJSONObject(0).getString("spelling"))
        assertEquals("自定义新词释义", words.getJSONObject(0).getString("translation"))
        assertEquals("import", words.getJSONObject(0).getString("source"))

        val books = root.getJSONArray("books")
        assertEquals(1, books.length())
        val bookObj = books.getJSONObject(0)
        assertEquals("custom-3", bookObj.getString("code"))
        assertEquals("我的词书", bookObj.getString("name"))
        val bookWords = bookObj.getJSONArray("words")
        assertEquals(2, bookWords.length())
        assertEquals("apple", bookWords.getJSONObject(0).getString("spelling"))
        assertEquals(1, bookWords.getJSONObject(0).getInt("position"))
        assertEquals(RICH_IMPORT_SPELLING, bookWords.getJSONObject(1).getString("spelling"))
        assertEquals("自定义新词释义", bookWords.getJSONObject(1).getString("translation"))
        assertEquals(2, bookWords.getJSONObject(1).getInt("position"))

        val states = root.getJSONArray("study_states")
        assertEquals(4, states.length())
        val masteredBy = (0 until states.length()).map { states.getJSONObject(it) }
            .filter { it.getString("status") == "MASTERED" }
            .associate { it.getString("spelling") to it.getString("mastered_by") }
        assertEquals(mapOf("banana" to "MANUAL", "dog" to "GRADUATED"), masteredBy)
        val graduate = (0 until states.length()).map { states.getJSONObject(it) }
            .first { it.getString("spelling") == "dog" }
        assertEquals(SETTINGS_T0 - SETTINGS_HOUR_MS, graduate.getLong("mastered_at"))
        assertEquals(45.0, graduate.getDouble("stability"), 0.0)

        // dict_source 按 sort_order 升序导出：第二词典(sort=0, disabled) 在前，我的词典(sort=1) 在后。
        val dictSources = root.getJSONArray("dict_sources")
        assertEquals(2, dictSources.length())
        val firstSource = dictSources.getJSONObject(0)
        assertEquals("第二词典", firstSource.getString("title"))
        assertTrue(firstSource.isNull("description"))
        assertEquals(false, firstSource.getBoolean("enabled"))
        assertEquals(0, firstSource.getInt("sort_order"))
        val secondSource = dictSources.getJSONObject(1)
        assertEquals("我的词典", secondSource.getString("title"))
        assertEquals("示例描述", secondSource.getString("description"))
        assertEquals("示例作者", secondSource.getString("author"))
        assertEquals("Copyright 示例作者", secondSource.getString("copyright"))
        assertEquals(true, secondSource.getBoolean("enabled"))
        assertEquals(1, secondSource.getInt("sort_order"))
        assertEquals(2, root.getJSONArray("lookup_history").length())
        assertEquals(2, root.getJSONArray("lookup_favorites").length())
        assertEquals(2, root.getJSONArray("book_progress").length())
        assertEquals(2, root.getJSONArray("book_unit_ranges").length())
        assertEquals(2, root.getJSONArray("daily_stats").length())
        assertEquals(2, root.getJSONArray("notebook_items").length())
        assertEquals(3, root.getJSONArray("notes").length())
        assertEquals(5, root.getJSONArray("review_logs").length())

        // precheck 不修改任何数据，并返回版本/时间/应用版本/计数/警告。
        val precheck = runBlocking { g.backup.precheck(json) }
        assertTrue(precheck.valid)
        assertEquals(3, precheck.schemaVersion)
        assertEquals(SETTINGS_T0, precheck.exportedAt)
        assertEquals("0.1.0", precheck.appVersion)
        assertEquals(export.counts, precheck.counts)
        assertTrue(precheck.errors.isEmpty())
        assertTrue(precheck.warnings.any { it.contains("扩展词典元数据") && it.contains("不包含词条正文") })
        assertEquals(before, snapshot(g))
    }

    @Test
    fun export_withoutLookupHistory_omitsHistory_keepsFavoritesAndDictMetadata() {
        val g = newGraph()
        seedRichGraph(g)
        val export = runBlocking { g.backup.export(includeLookupHistory = false) }
        assertEquals(0, export.counts.lookupHistory)
        assertEquals(2, export.counts.lookupFavorites)
        assertEquals(2, export.counts.dictSources)
        assertEquals(expectedCounts.copy(lookupHistory = 0), export.counts)
        val root = JSONObject(export.json)
        assertFalse(root.getBoolean("include_lookup_history"))
        assertEquals(0, root.getJSONArray("lookup_history").length())
        assertEquals(2, root.getJSONArray("lookup_favorites").length())
        assertEquals(2, root.getJSONArray("dict_sources").length())
        val precheck = runBlocking { g.backup.precheck(export.json) }
        assertTrue(precheck.valid)
        assertEquals(0, precheck.counts.lookupHistory)
        assertTrue(precheck.warnings.any { it.contains("不包含查词历史") })
    }

    @Test
    fun export_fileNameUsesInjectedClockZone() {
        val g = newGraph()
        seedSettingsBase(g)
        g.clock.zone = ZoneId.of("UTC")
        val export = runBlocking { g.backup.export() }
        assertEquals("offline-vocab-backup-20261220-0200.json", export.fileName)
        assertEquals(SETTINGS_T0, export.exportedAt)
    }

    // ---------------------------------------------------------------- REPLACE

    @Test
    fun importReplace_intoFreshDatabase_restoresFullRoundTrip() {
        val source = newGraph()
        seedRichGraph(source)

        val target = newGraph()
        seedSettingsBase(target)

        val json = runBlocking { source.backup.export().json }
        val report = runBlocking { target.backup.import(json, BackupImportMode.REPLACE) }
        assertTrue(report.errors.toString(), report.success)
        assertEquals(BackupImportMode.REPLACE, report.mode)
        assertEquals(expectedCounts, report.imported)
        assertTrue(report.errors.isEmpty())
        assertTrue(report.warnings.any { it.contains("扩展词典元数据") })

        // 设置全字段 + 当前词书映射到恢复后的自定义词书 id。
        val restoredCustom = runBlocking { target.books.getBookByCode("custom-3") }
        assertNotNull(restoredCustom)
        assertEquals("我的词书", restoredCustom!!.name)
        assertEquals(BookSource.IMPORT, restoredCustom.source)
        assertTrue(restoredCustom.isCustom)
        assertEquals(2, restoredCustom.total)
        val restoredSettings = runBlocking { target.settings.getSettings() }
        assertEquals(
            AppSettings(
                activeBookId = restoredCustom.id,
                dailyNew = 35,
                dailyReviewLimit = 300,
                autoPronounce = false,
                speechRate = 1.25f,
                showEnglishDefinition = true,
                themeMode = ThemeMode.DARK,
                fontScale = 1.15f,
                fontFamily = "serif",
                passStreak = 4,
                autoGraduateThresholdDays = 45,
                onboardingDone = true,
                onlineLookupEnabled = false,
                onlineLookupAuto = true,
                listenIntervalSeconds = 4,
                listenKeepScreenOn = false,
                simpleMode = true,
                reminderEnabled = true,
                reminderMinutes = 905,
            ),
            restoredSettings,
        )
        assertEquals("我的词书", runBlocking { target.books.getActiveBookPlan() }!!.book.name)

        // 自定义词书词表：apple 复用 ECDICT，zzznew 为 IMPORT 词并保留导入释义。
        val bookWords = runBlocking { target.books.getBookWords(restoredCustom.id) }
        assertEquals(2, bookWords.size)
        assertEquals("apple", bookWords[0].word.spelling)
        assertEquals("ecdict", bookWords[0].word.source.dbValue)
        assertEquals(1, bookWords[0].position)
        assertEquals(RICH_IMPORT_SPELLING, bookWords[1].word.spelling)
        assertEquals("自定义新词释义", bookWords[1].word.translation)
        assertEquals("import", bookWords[1].word.source.dbValue)
        assertEquals(2, bookWords[1].position)
        val wordsById = runBlocking { target.db.wordDao().getAllWords().associateBy { it.id } }
        assertEquals("apple", wordsById.getValue(bookWords[0].word.id).spelling)
        assertEquals("ecdict", wordsById.getValue(bookWords[0].word.id).source)

        // 学习状态逐项一致（含 MASTERED MANUAL / GRADUATED 与 IMPORT 词状态）。
        val sourceStates = statesBySpelling(source)
        val targetStates = statesBySpelling(target)
        assertEquals(sourceStates.keys, targetStates.keys)
        assertEquals(sourceStates, targetStates)
        assertEquals("MANUAL", targetStates.getValue("banana").masteredBy)
        assertEquals("GRADUATED", targetStates.getValue("dog").masteredBy)
        assertEquals(SETTINGS_T0 - SETTINGS_HOUR_MS, targetStates.getValue("dog").masteredAt)
        assertEquals(45.0, targetStates.getValue("dog").stability, 0.0)
        assertTrue(targetStates.containsKey(RICH_IMPORT_SPELLING))

        // 复习日志/每日统计/笔记/生词本/查词历史收藏一致。
        assertEquals(reviewLogs(source), reviewLogs(target))
        assertEquals(5, reviewLogs(target).size)
        val sourceStats = runBlocking { source.db.dailyStatDao().getAll() }
        val targetStats = runBlocking { target.db.dailyStatDao().getAll() }
        assertEquals(sourceStats, targetStats)
        assertEquals(notes(source), notes(target))
        assertEquals(notebookItems(source), notebookItems(target))
        assertEquals(history(source), history(target))
        assertEquals(favorites(source), favorites(target))

        // 词书进度与单元范围（内置 cet4 与自定义词书）。
        val cet4Plan = runBlocking { target.books.observeBookPlan(1L).first() }
        assertNotNull(cet4Plan)
        assertEquals(1, cet4Plan!!.cursor)
        assertEquals(SETTINGS_T0 - SETTINGS_DAY_MS, cet4Plan.startedAt)
        assertEquals(UnitRange(2, 4), runBlocking { target.books.getUnitRange(1L) })
        assertEquals(UnitRange(1, 2), runBlocking { target.books.getUnitRange(restoredCustom.id) })
        val sourceCet4 = runBlocking { source.books.getBook(1L)!! }
        assertEquals("四级", sourceCet4.name)
        val progressRows = runBlocking { target.db.bookDao().getAllProgress() }.associateBy { it.bookId }
        val sourceProgress = runBlocking { source.db.bookDao().getAllProgress() }
            .associateBy { it.bookId }
        assertEquals(2, progressRows.size)
        assertEquals(1, progressRows.getValue(1L).cursor)
        assertEquals(SETTINGS_T0 - SETTINGS_DAY_MS, progressRows.getValue(1L).startedAt)
        assertEquals(2, progressRows.getValue(restoredCustom.id).cursor)
        assertEquals(SETTINGS_T0, progressRows.getValue(restoredCustom.id).startedAt)
        assertEquals(2, sourceProgress.size)

        // 生词本虚拟词书同步：total 与 book_word 行数一致。
        val notebookBook = runBlocking { target.db.bookDao().getByCode("notebook") }
        assertNotNull(notebookBook)
        assertEquals(2, notebookBook!!.total)
        val notebookRows = runBlocking { target.db.bookDao().getBookWordRows(notebookBook.id) }
        assertEquals(listOf(1, 2), notebookRows.map { it.position })
        assertEquals(2, notebookRows.size)

        // 扩展词典元数据恢复（正文不恢复）、在线缓存不导入。
        val sourceSources = runBlocking { source.db.dictDao().getAllSources() }.sortedBy { it.id }
        val targetSources = runBlocking { target.db.dictDao().getAllSources() }.sortedBy { it.id }
        assertEquals(sourceSources, targetSources)
        assertEquals("我的词典", targetSources[0].title)
        assertEquals("示例描述", targetSources[0].description)
        assertEquals("示例作者", targetSources[0].author)
        assertEquals("author@example.invalid", targetSources[0].email)
        assertEquals("https://example.invalid/dict", targetSources[0].website)
        assertEquals("Copyright 示例作者", targetSources[0].copyright)
        assertEquals(DictSourceKind.LINGOES_TXT.dbValue, targetSources[0].kind)
        assertTrue(targetSources[0].enabled)
        assertEquals(1, targetSources[0].sortOrder)
        assertEquals(SETTINGS_T0 - 20_000, targetSources[0].createdAt)
        assertEquals("第二词典", targetSources[1].title)
        assertNull(targetSources[1].description)
        assertFalse(targetSources[1].enabled)
        assertEquals(0, targetSources[1].sortOrder)
        assertEquals(SETTINGS_T0 - 10_000, targetSources[1].createdAt)
        assertEquals(0, runBlocking { target.db.dictDao().countAllEntries() })
        assertTrue(runBlocking { target.lookup.queryExtensionDicts("well") }.isEmpty())
        assertEquals(0, runBlocking { target.db.onlineCacheDao().count() })

        // 内置词书与 book_word 未被破坏。
        assertEquals(6, runBlocking { target.db.bookDao().countBookWords(1L) })
        assertEquals(4, runBlocking { target.db.bookDao().countBookWords(2L) })
        val builtinBooks = runBlocking { target.db.bookDao().getAllBooks() }.filter { !it.isCustom && it.code != "notebook" }
        assertEquals(listOf("cet4", "zk"), builtinBooks.map { it.code })
        assertEquals(listOf("四级", "中考"), builtinBooks.map { it.name })
    }

    @Test
    fun importReplace_onSameDatabase_replacesUserData_andPreservesDictEntriesOnlineCacheAndBuiltinBooks() {
        val g = newGraph()
        seedRichGraph(g)
        val originalJson = runBlocking { g.backup.export().json }
        val originalCounts = expectedCounts

        // 追加额外用户数据，稍后 REPLACE 应全部还原到备份状态。
        runBlocking {
            g.books.importCustomBook(
                CustomBookImportRequest(
                    name = "临时词书",
                    entries = listOf(CustomBookEntry("cat", "猫")),
                    source = BookSource.IMPORT,
                ),
            )
            g.notebook.addToNotebook(7L)
            g.notebook.addNote(7L, "临时笔记")
            g.study.markMastered(8L)
            g.clock.current = SETTINGS_T0 - 300_000
            g.lookup.recordLookup("extra")
            g.lookup.addFavorite("extra")
            g.clock.current = SETTINGS_T0
            g.settings.setDailyNew(99)
            g.settings.setThemeMode(ThemeMode.LIGHT)
            g.books.setActiveBook(1L)
            g.lookup.importDictSource(
                DictSourceMeta(title = "临时词典"),
                listOf(DictEntryDraft(headword = "temp", definition = "临时释义")),
            )
            g.lookup.importDictSource(DictSourceMeta(title = "空词典"), emptyList())
        }
        val entriesBefore = runBlocking { g.db.dictDao().countAllEntries() }
        assertEquals(3, entriesBefore)

        val report = runBlocking { g.backup.import(originalJson, BackupImportMode.REPLACE) }
        assertTrue(report.errors.toString(), report.success)
        assertEquals(originalCounts, report.imported)
        assertTrue(report.warnings.any { it.contains("已保留本机扩展词典") && it.contains("临时词典") })
        assertFalse(report.warnings.any { it.contains("空词典") })

        // 额外数据清除/还原。
        val books = runBlocking { g.db.bookDao().getAllBooks() }
        assertTrue(books.none { it.name == "临时词书" })
        assertTrue(books.any { it.name == "我的词书" })
        assertEquals(4, books.size) // cet4, zk, custom-3(我的词书), notebook
        val settings = runBlocking { g.settings.getSettings() }
        assertEquals(35, settings.dailyNew)
        assertEquals(ThemeMode.DARK, settings.themeMode)
        val activeBook = runBlocking { g.books.getActiveBookPlan() }!!.book
        assertEquals("我的词书", activeBook.name)
        assertEquals("custom-3", activeBook.code)
        assertEquals(activeBook.id, settings.activeBookId)
        assertEquals(2, runBlocking { g.db.notebookDao().count() })
        assertFalse(runBlocking { g.notebook.isInNotebook(7L) })
        assertEquals(3, runBlocking { g.db.noteDao().count() })
        assertNull(runBlocking { g.study.getStudyState(8L) })
        assertEquals(2, runBlocking { g.db.lookupHistoryDao().count() })
        assertEquals(2, runBlocking { g.db.lookupFavoriteDao().count() })
        assertTrue(history(g).none { it.query == "extra" })
        assertTrue(favorites(g).none { it.query == "extra" })

        // 扩展词典正文（dict_entry）保留；备份中有元数据的两部词典更新，空词典元数据删除，含正文的本机词典保留。
        val sources = runBlocking { g.db.dictDao().getAllSources() }.sortedBy { it.id }
        assertEquals(listOf(1L, 2L, 3L), sources.map { it.id })
        assertEquals("我的词典", sources[0].title)
        assertEquals("第二词典", sources[1].title)
        assertEquals("临时词典", sources[2].title)
        assertEquals(2, runBlocking { g.db.dictDao().countEntries(1L) })
        assertEquals(0, runBlocking { g.db.dictDao().countEntries(2L) })
        assertEquals(1, runBlocking { g.db.dictDao().countEntries(3L) })
        assertEquals(3, runBlocking { g.db.dictDao().countAllEntries() })
        val hit = runBlocking { g.lookup.queryExtensionDicts("well") }
        assertEquals(1, hit.size)
        assertEquals("good", hit[0].entry.headword)

        // 在线缓存不被 REPLACE 清空。
        val cached = runBlocking { g.lookup.getOnlineCache("zzzquery") }
        assertNotNull(cached)
        assertTrue(cached!!.resultJson.contains(RICH_ONLINE_CACHE_MARKER))
        assertEquals(1, runBlocking { g.db.onlineCacheDao().count() })

        // 内置词书与 book_word 未被修改。
        val cet4Words = runBlocking { g.db.bookDao().getBookWordRows(1L) }
        assertEquals(6, cet4Words.size)
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L), cet4Words.map { it.wordId })
        assertEquals(4, runBlocking { g.db.bookDao().countBookWords(2L) })
    }

    // ---------------------------------------------------------------- MERGE

    @Test
    fun importMerge_keepsExistingData_andBackupWinsConflicts() {
        val source = newGraph()
        seedRichGraph(source)
        val json = runBlocking { source.backup.export().json }

        val target = newGraph()
        seedSettingsBase(target)
        runBlocking {
            // 既有学习状态：word1 冲突（备份应覆盖）；word5 仅本机（应保留）
            target.db.studyDao().upsertState(
                StudyStateEntity(
                    wordId = 1L,
                    status = "REVIEW",
                    stability = 9.0,
                    difficulty = 4.0,
                    dueAt = 111L,
                    lastReviewAt = 100L,
                    reps = 9,
                    lapses = 2,
                ),
            )
            target.study.markMastered(5L)
            // 既有每日统计：2026-12-20 冲突；2026-12-18 仅本机
            target.db.dailyStatDao().upsert(DailyStatEntity("2026-12-20", 77, 7, 3, 7000))
            target.db.dailyStatDao().upsert(DailyStatEntity("2026-12-18", 2, 1, 0, 1000))
            // 既有自定义词书：「本机专有词书」保留；「我的词书」与备份同名冲突（备份内容为准）
            target.books.importCustomBook(
                CustomBookImportRequest(
                    name = "本机专有词书",
                    entries = listOf(CustomBookEntry("dog", "狗")),
                    source = BookSource.IMPORT,
                ),
            )
            target.books.importCustomBook(
                CustomBookImportRequest(
                    name = "我的词书",
                    entries = listOf(CustomBookEntry("cat", "猫")),
                    source = BookSource.IMPORT,
                ),
            )
            // 既有生词本/笔记
            target.notebook.addToNotebook(5L)
            target.clock.current = SETTINGS_T0 - 5000
            target.notebook.addNote(5L, "word5 note")
            target.clock.current = SETTINGS_T0
            target.notebook.addNote(2L, "旧笔记内容")
            // 既有查词历史/收藏：apple 冲突（自然键，备份为准）；localonly 仅本机
            target.clock.current = SETTINGS_T0 - 999_999
            target.lookup.recordLookup("apple")
            target.lookup.addFavorite("apple")
            target.clock.current = SETTINGS_T0 - 500_000
            target.lookup.recordLookup("localonly")
            target.lookup.addFavorite("localonly")
            // 既有扩展词典：id1、id2 与备份 id 冲突（备份元数据覆盖，本机词条正文保留）；id3 仅本机保留
            target.lookup.importDictSource(
                DictSourceMeta(title = "旧词典"),
                listOf(DictEntryDraft(headword = "old", definition = "旧释义")),
            )
            target.lookup.importDictSource(
                DictSourceMeta(title = "本机专有词典"),
                listOf(DictEntryDraft(headword = "mine", definition = "本机释义")),
            )
            target.lookup.importDictSource(
                DictSourceMeta(title = "本机专有词典2"),
                listOf(DictEntryDraft(headword = "keep", definition = "保留释义")),
            )
            target.clock.current = SETTINGS_T0
            // 既有设置（冲突项备份为准）
            target.settings.setDailyNew(77)
            target.settings.setDailyReviewLimit(50)
            target.settings.setThemeMode(ThemeMode.LIGHT)
            target.settings.setFontScale(1.3f)
            target.settings.setFontFamily("monospace")
            target.settings.setSpeechRate(0.5f)
            target.settings.setOnlineLookupEnabled(true)
            target.books.setActiveBook(4L) // 指向 B 的「我的词书」
        }

        val expectedActiveBookId = target.let { g -> runBlocking { g.books.getBookByCode("custom-4")!!.id } }
        assertEquals(4L, expectedActiveBookId)

        val report = runBlocking { target.backup.import(json, BackupImportMode.MERGE) }
        assertTrue(report.errors.toString(), report.success)
        assertEquals(BackupImportMode.MERGE, report.mode)
        assertEquals(expectedCounts, report.imported)

        // 冲突项以备份为准（word1=abandon 在备份中存在状态，覆盖本机旧状态 REVIEW/9.0 等）。
        val sourceStates = statesBySpelling(source)
        val targetStates = statesBySpelling(target)
        assertEquals(sourceStates.getValue("abandon"), targetStates.getValue("abandon"))
        assertEquals(sourceStates.getValue("banana"), targetStates.getValue("banana"))
        assertEquals(sourceStates.getValue("dog"), targetStates.getValue("dog"))
        assertEquals(sourceStates.getValue(RICH_IMPORT_SPELLING), targetStates.getValue(RICH_IMPORT_SPELLING))
        // 备份未出现的既有状态保留（word5=cat 本机标熟）。
        assertEquals("MASTERED", targetStates.getValue("cat").status)
        assertEquals("MANUAL", targetStates.getValue("cat").masteredBy)

        val stats = runBlocking { target.db.dailyStatDao().getAll() }.associateBy { it.day }
        val sourceStats = runBlocking { source.db.dailyStatDao().getAll() }.associateBy { it.day }
        assertEquals(sourceStats.getValue("2026-12-20"), stats.getValue("2026-12-20"))
        assertEquals(DailyStatEntity("2026-12-18", 2, 1, 0, 1000), stats.getValue("2026-12-18"))

        val settings = runBlocking { target.settings.getSettings() }
        assertEquals(35, settings.dailyNew)
        assertEquals(300, settings.dailyReviewLimit)
        assertEquals(ThemeMode.DARK, settings.themeMode)
        assertEquals(1.15f, settings.fontScale, 0.0001f)
        assertEquals("serif", settings.fontFamily)
        assertEquals(1.25f, settings.speechRate, 0.0001f)
        assertFalse(settings.onlineLookupEnabled)
        assertEquals(4L, settings.activeBookId)
        assertEquals("我的词书", runBlocking { target.books.getActiveBookPlan() }!!.book.name)

        // 自定义词书：同名冲突以备份内容为准（保留本机 id/code），本机专有词书保留。
        val booksByName = runBlocking { target.db.bookDao().getCustomBooks() }.associateBy { it.name }
        assertEquals(setOf("本机专有词书", "我的词书"), booksByName.keys)
        val mergedBook = booksByName.getValue("我的词书")
        assertEquals(4L, mergedBook.id)
        assertEquals("custom-4", mergedBook.code)
        assertEquals(2, mergedBook.total)
        val mergedWords = runBlocking { target.books.getBookWords(mergedBook.id) }
        assertEquals(listOf("apple", RICH_IMPORT_SPELLING), mergedWords.map { it.word.spelling })
        val ownBook = booksByName.getValue("本机专有词书")
        assertEquals(listOf("dog"), runBlocking { target.books.getBookWords(ownBook.id) }.map { it.word.spelling })

        // 生词本：既有 word5 保留 + 备份 2 条；笔记：word2 冲突以备份为准、word5 笔记保留。
        assertEquals(3, runBlocking { target.db.notebookDao().count() })
        assertTrue(runBlocking { target.notebook.isInNotebook(5L) })
        assertTrue(runBlocking { target.notebook.isInNotebook(wordId(target, "apple")) })
        assertTrue(runBlocking { target.notebook.isInNotebook(wordId(target, RICH_IMPORT_SPELLING)) })
        val notebookBook = runBlocking { target.db.bookDao().getByCode("notebook") }!!
        assertEquals(3, notebookBook.total)
        assertEquals(3, runBlocking { target.db.bookDao().getBookWordRows(notebookBook.id) }.size)
        val targetNotes = notes(target)
        assertEquals(4, targetNotes.size)
        assertEquals(2, targetNotes.count { it.spelling == "apple" })
        assertTrue(targetNotes.any { it.spelling == "apple" && it.content == "苹果笔记一" })
        assertTrue(targetNotes.any { it.spelling == "apple" && it.content == "苹果笔记二" })
        assertTrue(targetNotes.any { it.spelling == RICH_IMPORT_SPELLING && it.content == "自定义词笔记" })
        assertTrue(targetNotes.any { it.spelling == "cat" && it.content == "word5 note" })
        assertFalse(targetNotes.any { it.content == "旧笔记内容" })

        // 查词历史/收藏：冲突自然键备份为准，本机独有保留。
        val targetHistory = history(target).associateBy { it.query }
        assertEquals(3, targetHistory.size)
        assertEquals(SETTINGS_T0 - 120_000, targetHistory.getValue("apple").lookedAt)
        assertEquals(SETTINGS_T0 - 60_000, targetHistory.getValue("cancel").lookedAt)
        assertEquals(SETTINGS_T0 - 500_000, targetHistory.getValue("localonly").lookedAt)
        val targetFavorites = favorites(target).associateBy { it.query }
        assertEquals(3, targetFavorites.size)
        assertEquals(SETTINGS_T0 - 120_000, targetFavorites.getValue("apple").addedAt)
        assertEquals(SETTINGS_T0 - 60_000, targetFavorites.getValue("good").addedAt)
        assertEquals(SETTINGS_T0 - 500_000, targetFavorites.getValue("localonly").addedAt)

        // 扩展词典：id1/id2 冲突以备份元数据为准（本机词条保留），id3 本机专有保留。
        val sources = runBlocking { target.db.dictDao().getAllSources() }.sortedBy { it.id }
        assertEquals(3, sources.size)
        assertEquals("我的词典", sources[0].title)
        assertEquals("示例描述", sources[0].description)
        assertTrue(sources[0].enabled)
        assertEquals(1, sources[0].sortOrder)
        assertEquals("第二词典", sources[1].title)
        assertFalse(sources[1].enabled)
        assertEquals(0, sources[1].sortOrder)
        assertNull(sources[1].description)
        assertEquals("本机专有词典2", sources[2].title)
        assertEquals(1, runBlocking { target.db.dictDao().countEntries(1L) })
        assertEquals(1, runBlocking { target.db.dictDao().countEntries(2L) })
        assertEquals(1, runBlocking { target.db.dictDao().countEntries(3L) })
        assertEquals(3, runBlocking { target.db.dictDao().countAllEntries() })

        // 第二次 MERGE 同一备份：复习日志按自然键不重复、笔记不重复、数据保持稳定。
        val second = runBlocking { target.backup.import(json, BackupImportMode.MERGE) }
        assertTrue(second.errors.toString(), second.success)
        assertEquals(0, second.imported.reviewLogs)
        assertEquals(5, runBlocking { target.db.reviewLogDao().count() })
        assertEquals(4, runBlocking { target.db.noteDao().count() })
        assertEquals(3, runBlocking { target.db.notebookDao().count() })
        assertEquals(3, runBlocking { target.db.lookupHistoryDao().count() })
        assertEquals(3, runBlocking { target.db.lookupFavoriteDao().count() })
        assertEquals(3, runBlocking { target.db.dictDao().getAllSources().size })
        assertEquals(3, runBlocking { target.db.dictDao().countAllEntries() })
        assertEquals(2, runBlocking { target.db.bookDao().getCustomBooks().size })
        assertEquals(5, runBlocking { target.db.bookDao().getAllBooks().size })
    }

    // ---------------------------------------------------------------- 校验失败/版本/畸形 JSON 零改动

    @Test
    fun precheckAndImport_rejectMalformedOldFutureAndInvalidBackups_withoutChangingAnyData() {
        val g = newGraph()
        seedRichGraph(g)
        val before = snapshot(g)
        val validJson = runBlocking { g.backup.export().json }

        fun assertRejected(json: String, expectedErrorPart: String) {
            val precheck = runBlocking { g.backup.precheck(json) }
            assertFalse("precheck should reject: $expectedErrorPart", precheck.valid)
            assertTrue(precheck.errors.toString(), precheck.errors.any { it.contains(expectedErrorPart) })
            assertEquals(before, snapshot(g))
            listOf(BackupImportMode.REPLACE, BackupImportMode.MERGE).forEach { mode ->
                val report = runBlocking { g.backup.import(json, mode) }
                assertFalse(report.success)
                assertEquals(mode, report.mode)
                assertEquals(BackupCounts(), report.imported)
                assertTrue(report.errors.toString(), report.errors.any { it.contains(expectedErrorPart) })
                assertEquals(before, snapshot(g))
            }
        }

        assertRejected("", "为空")
        assertRejected("   ", "为空")
        assertRejected("{not-valid-json", "不是有效的 JSON")
        assertRejected("[]", "根节点必须是 JSON 对象")

        val oldVersion = JSONObject(validJson).apply { put("schema_version", 2) }
        val oldPrecheck = runBlocking { g.backup.precheck(oldVersion.toString()) }
        assertFalse(oldPrecheck.valid)
        assertEquals(2, oldPrecheck.schemaVersion)
        assertEquals(SETTINGS_T0, oldPrecheck.exportedAt)
        assertTrue(oldPrecheck.errors.single().contains("旧版本"))
        assertRejected(oldVersion.toString(), "旧版本")

        val futureVersion = JSONObject(validJson).apply { put("schema_version", 4) }
        val futurePrecheck = runBlocking { g.backup.precheck(futureVersion.toString()) }
        assertFalse(futurePrecheck.valid)
        assertEquals(4, futurePrecheck.schemaVersion)
        assertTrue(futurePrecheck.errors.single().contains("未来版本"))
        assertRejected(futureVersion.toString(), "未来版本")

        val missingSection = JSONObject(validJson).apply { remove("study_states") }
        assertRejected(missingSection.toString(), "study_states")

        val badStatus = JSONObject(validJson).apply {
            getJSONArray("study_states").getJSONObject(0).put("status", "BROKEN")
        }
        assertRejected(badStatus.toString(), "status")

        val badRating = JSONObject(validJson).apply {
            getJSONArray("review_logs").getJSONObject(0).put("rating", 9)
        }
        assertRejected(badRating.toString(), "rating")

        val unknownSetting = JSONObject(validJson).apply {
            getJSONObject("settings").put("mystery_key", "1")
        }
        assertRejected(unknownSetting.toString(), "未知设置项")

        // 结构合法但引用了本机不存在且备份未提供释义的单词：导入校验失败且零改动。
        val unresolvedWord = JSONObject(validJson).apply {
            getJSONArray("study_states").getJSONObject(0).put("spelling", "word_not_in_db_or_backup")
        }.toString()
        val unresolvedPrecheck = runBlocking { g.backup.precheck(unresolvedWord) }
        assertTrue(unresolvedPrecheck.valid)
        assertEquals(before, snapshot(g))
        val unresolvedReport = runBlocking { g.backup.import(unresolvedWord, BackupImportMode.REPLACE) }
        assertFalse(unresolvedReport.success)
        assertEquals(BackupCounts(), unresolvedReport.imported)
        assertTrue(unresolvedReport.errors.toString(), unresolvedReport.errors.any { it.contains("无法解析的单词") })
        assertEquals(before, snapshot(g))
    }

    @Test
    fun importReplace_rollsBackSingleTransaction_onWriteFailure() {
        val g = newGraph()
        seedRichGraph(g)
        val json = JSONObject(runBlocking { g.backup.export().json })
        // 修改设置并追加一条会触发 SQLite 触发器失败的收藏，验证此前所有写入（词书/状态/设置/词典/历史等）整体回滚。
        json.getJSONObject("settings").put("daily_new", "41")
        json.getJSONArray("lookup_favorites").put(
            JSONObject().put("query", "BOOM_FAV").put("added_at", 1L),
        )
        runBlocking {
            g.db.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER fail_fav_insert BEFORE INSERT ON lookup_favorite " +
                    "WHEN NEW.query = 'BOOM_FAV' BEGIN SELECT RAISE(ABORT, 'injected favorite failure'); END",
            )
        }
        val before = snapshot(g)
        val report = runBlocking { g.backup.import(json.toString(), BackupImportMode.REPLACE) }
        assertFalse(report.success)
        assertEquals(BackupImportMode.REPLACE, report.mode)
        assertEquals(BackupCounts(), report.imported)
        assertTrue(report.errors.toString(), report.errors.any { it.contains("导入失败") })
        assertTrue(report.errors.toString(), report.errors.any { it.contains("injected favorite failure", ignoreCase = true) })
        // 全部数据（含同一事务中先前已写入的设置/词典/历史等）已回滚到导入前状态。
        assertEquals(before, snapshot(g))
        assertEquals(35, runBlocking { g.settings.getSettings().dailyNew })
        assertEquals(2, runBlocking { g.db.lookupFavoriteDao().count() })
        assertEquals(2, runBlocking { g.db.lookupHistoryDao().count() })
        assertEquals(2, runBlocking { g.db.dictDao().countEntries(1L) })
    }

    // ---------------------------------------------------------------- includeLookupHistory=false 语义

    @Test
    fun includeLookupHistoryFalse_onReplaceClearsHistory_onMergeKeepsExistingHistory() {
        val g = newGraph()
        seedRichGraph(g)
        val jsonNoHistory = runBlocking { g.backup.export(includeLookupHistory = false).json }

        // REPLACE：备份用户区数据替换本机，备份不含历史 → 历史清空；收藏/扩展词典正文/在线缓存保留。
        val replaceReport = runBlocking { g.backup.import(jsonNoHistory, BackupImportMode.REPLACE) }
        assertTrue(replaceReport.errors.toString(), replaceReport.success)
        assertEquals(0, replaceReport.imported.lookupHistory)
        assertEquals(2, replaceReport.imported.lookupFavorites)
        assertEquals(0, runBlocking { g.db.lookupHistoryDao().count() })
        assertEquals(2, runBlocking { g.db.lookupFavoriteDao().count() })
        assertEquals(2, runBlocking { g.db.dictDao().countEntries(1L) })
        assertNotNull(runBlocking { g.lookup.getOnlineCache("zzzquery") })

        // MERGE：备份不含历史时不删除本机现有历史。
        val target = newGraph()
        seedSettingsBase(target)
        runBlocking {
            target.clock.current = SETTINGS_T0 - 777
            target.lookup.recordLookup("keepme")
            target.lookup.addFavorite("keepme")
            target.clock.current = SETTINGS_T0
        }
        val mergeReport = runBlocking { target.backup.import(jsonNoHistory, BackupImportMode.MERGE) }
        assertTrue(mergeReport.errors.toString(), mergeReport.success)
        assertEquals(0, mergeReport.imported.lookupHistory)
        val mergedHistory = history(target)
        assertEquals(1, mergedHistory.size)
        assertEquals("keepme", mergedHistory[0].query)
        assertEquals(SETTINGS_T0 - 777, mergedHistory[0].lookedAt)
        val mergedFavorites = favorites(target).map { it.query }.toSet()
        assertEquals(setOf("keepme", "apple", "good"), mergedFavorites)
        assertTrue(runBlocking { target.db.bookDao().getCustomBooks() }.any { it.name == "我的词书" })
    }

    // ---------------------------------------------------------------- 备份文件网关与 SAF IO 无关校验

    @Test
    fun backupService_exportedJson_isAcceptedByFreshServicePrecheck() {
        val source = newGraph()
        seedRichGraph(source)
        val json = runBlocking { source.backup.export().json }
        val target = newGraph()
        seedSettingsBase(target)
        val pre = runBlocking { target.backup.precheck(json) }
        assertTrue(pre.valid)
        assertEquals(expectedCounts, pre.counts)
    }
}
