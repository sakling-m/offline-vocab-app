package com.personal.offlinevocab.feature.settings

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.room.Room
import com.personal.offlinevocab.core.database.AppDatabase
import com.personal.offlinevocab.core.database.BookEntity
import com.personal.offlinevocab.core.database.BookWordEntity
import com.personal.offlinevocab.core.database.StudyStateEntity
import com.personal.offlinevocab.core.database.WordEntity
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.BackupExportResult
import com.personal.offlinevocab.core.model.BackupImportMode
import com.personal.offlinevocab.core.model.BackupImportReport
import com.personal.offlinevocab.core.model.BackupPrecheck
import com.personal.offlinevocab.core.model.BookSource
import com.personal.offlinevocab.core.model.CustomBookEntry
import com.personal.offlinevocab.core.model.CustomBookImportRequest
import com.personal.offlinevocab.core.model.DictEntryDraft
import com.personal.offlinevocab.core.model.DictSourceMeta
import com.personal.offlinevocab.core.model.DictSourceKind
import com.personal.offlinevocab.core.model.LearnOutcome
import com.personal.offlinevocab.core.model.OnlineCacheEntry
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.model.UnitRange
import com.personal.offlinevocab.core.repository.BackupService
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.LookupRepository
import com.personal.offlinevocab.core.repository.NotebookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.core.repository.impl.BookRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.LookupRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.NotebookRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.SettingsRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.StudyRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.WordRepositoryImpl
import com.personal.offlinevocab.core.scheduler.FsrsScheduler
import com.personal.offlinevocab.feature.settings.backup.BackupFileGateway
import com.personal.offlinevocab.feature.settings.backup.BackupServiceImpl
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.robolectric.Shadows
import java.io.IOException
import java.time.ZoneId

internal const val SETTINGS_T0 = 1797732000000L // 2026-12-20 10:00:00 +08:00 = 2026-12-20T02:00:00Z
internal const val SETTINGS_DAY_MS = 86_400_000L
internal const val SETTINGS_HOUR_MS = 3_600_000L

internal class SettingsFakeClock(
    var current: Long = SETTINGS_T0,
    var zone: ZoneId = ZoneId.of("Asia/Shanghai"),
) : AppClock {
    override fun now(): Long = current
    override fun zoneId(): ZoneId = zone
}

/** A14b 测试图：内存 Room + A04 真实 RepositoryImpl + A05 真实 FsrsScheduler + A14b BackupServiceImpl。 */
internal class SettingsGraph(context: Context, zone: ZoneId = ZoneId.of("Asia/Shanghai")) {
    val clock = SettingsFakeClock(SETTINGS_T0, zone)
    val db: AppDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    val scheduler = FsrsScheduler(clock.zoneId())
    val settings: SettingsRepository = SettingsRepositoryImpl(db.settingDao())
    val books: BookRepository = BookRepositoryImpl(
        db, db.bookDao(), db.studyDao(), db.wordDao(), db.notebookDao(), settings, clock,
    )
    val study: StudyRepository = StudyRepositoryImpl(
        db, db.studyDao(), db.reviewLogDao(), db.dailyStatDao(), db.bookDao(), db.metaDao(),
        settings, books, scheduler, clock,
    )
    val words: WordRepository = WordRepositoryImpl(
        db.wordDao(), db.bookDao(), db.studyDao(), db.notebookDao(), db.noteDao(), db.reviewLogDao(), clock,
    )
    val notebook: NotebookRepository = NotebookRepositoryImpl(
        db, db.notebookDao(), db.noteDao(), db.wordDao(), db.studyDao(), db.bookDao(), db.reviewLogDao(), clock,
    )
    val lookup: LookupRepository = LookupRepositoryImpl(
        db, db.dictDao(), db.lookupHistoryDao(), db.lookupFavoriteDao(), db.onlineCacheDao(), clock,
    )
    val backup: BackupService = BackupServiceImpl(
        db = db,
        settingsRepository = settings,
        clock = clock,
        appVersion = "0.1.0",
    )

    fun close() = db.close()
}

internal val SETTINGS_BASE_WORDS: List<Pair<Long, String>> = listOf(
    1L to "abandon",
    2L to "apple",
    3L to "apply",
    4L to "banana",
    5L to "cat",
    6L to "dog",
    7L to "egg",
    8L to "fish",
    9L to "grape",
    10L to "house",
    11L to "ice",
    12L to "jump",
)

/**
 * 基础词典种子：12 个 ECDICT 词（id 1..12）+ 两本内置词书：
 * - cet4(id=1)「四级」6 词 [1..6]；zk(id=2)「中考」4 词 [1,3,7,8]。
 * 生词本/自定义词书/用户数据不预置。
 */
internal fun seedSettingsBase(g: SettingsGraph) {
    runBlocking {
        g.db.wordDao().insertWords(
            SETTINGS_BASE_WORDS.map { (id, spelling) ->
                WordEntity(
                    id = id,
                    spelling = spelling,
                    sw = spelling,
                    translation = "释义 $spelling",
                    tag = "cet4 zk",
                )
            },
        )
        g.db.bookDao().insertBooks(
            listOf(
                BookEntity(1, "cet4", "四级", 6, false, "ecdict", null),
                BookEntity(2, "zk", "中考", 4, false, "ecdict", null),
            ),
        )
        val rows = ArrayList<BookWordEntity>()
        (1L..6L).forEachIndexed { index, wordId -> rows += BookWordEntity(1, wordId, index + 1) }
        listOf(1L, 3L, 7L, 8L).forEachIndexed { index, wordId -> rows += BookWordEntity(2, wordId, index + 1) }
        g.db.bookDao().insertBookWords(rows)
    }
}

/** 丰富种子返回的稳定标识（id 由仓库分配，测试可按返回值断言）。 */
internal data class RichSeedResult(
    val customBookId: Long,
    val importWordId: Long,
    val importWordSpelling: String,
    val firstDictSourceId: Long,
    val secondDictSourceId: Long,
)

internal val RICH_IMPORT_SPELLING = "zzznew"
internal val RICH_DICT_ENTRY_GOOD_TEXT = "adj. 好的（词典正文标记）<br/>"
internal val RICH_ONLINE_CACHE_MARKER = "online-cache-marker"

/**
 * 丰富用户数据（覆盖备份 v3 全部往返项）：
 * - 设置：全部 18 键非默认值 + 当前词书（自定义词书）；
 * - 学习：cet4 昨日学习→今日复习 AGAIN→验证日志；markMastered(MANUAL)；直接写入 GRADUATED 状态；
 *   自定义词书学习（IMPORT 词）；daily_stat 两天；book_progress（cet4 与自定义书）；unit_range（cet4 2..4、自定义书 1..2）；
 * - 自定义词书「我的词书」：apple（复用 ECDICT）+ zzznew（新建 IMPORT 词，导入释义）；
 * - 生词本（apple、zzznew）与生词本虚拟词书同步；3 条笔记；
 * - 扩展词典 2 部（一部含词条正文与完整元数据、一部仅标题且禁用），排序 [2,1]；
 * - 查词历史 2 条、收藏 2 条、在线缓存 1 条（不应进入备份）。
 *
 * 预期计数：studyStates=4, reviewLogs=5, dailyStats=2, notebookItems=2, notes=3,
 * settings=19(18+active), customBooks=1, customBookWords=2, bookProgress=2,
 * dictSources=2, lookupHistory=2, lookupFavorites=2。
 */
internal fun seedRichSettingsData(g: SettingsGraph): RichSeedResult {
    lateinit var seed: RichSeedResult
    runBlocking {
        val day = SETTINGS_DAY_MS
        // 昨日学习 cet4 第 1 词
        g.clock.current = SETTINGS_T0 - day
        g.study.commitLearnSession(
            bookId = 1L,
            outcomes = listOf(LearnOutcome(wordId = 1L, rating = Rating.GOOD, errors = 0, mastered = true)),
            durationMs = 5000,
        )
        g.clock.current = SETTINGS_T0
        // 今日复习第 1 词（AGAIN）与验证日志
        g.study.applyReview(wordId = 1L, rating = Rating.AGAIN, durationMs = 2000)
        g.study.logReviewVerify(wordId = 1L, correct = false, durationMs = 500)
        g.study.logReviewVerify(wordId = 6L, correct = true, durationMs = 0)
        // 标熟（MANUAL）
        g.study.markMastered(4L)
        // 自动毕业（GRADUATED）直接写库模拟自动毕业结果
        g.db.studyDao().upsertState(
            StudyStateEntity(
                wordId = 6L,
                status = "MASTERED",
                stability = 45.0,
                difficulty = 5.5,
                dueAt = Long.MAX_VALUE,
                lastReviewAt = SETTINGS_T0 - SETTINGS_HOUR_MS,
                reps = 6,
                lapses = 1,
                masteredAt = SETTINGS_T0 - SETTINGS_HOUR_MS,
                masteredBy = "GRADUATED",
            ),
        )

        // 自定义词书：1 个 ECDICT 词 + 1 个未收录 IMPORT 词
        val importResult = g.books.importCustomBook(
            CustomBookImportRequest(
                name = "我的词书",
                entries = listOf(
                    CustomBookEntry("apple", "苹果"),
                    CustomBookEntry(RICH_IMPORT_SPELLING, "自定义新词释义"),
                ),
                source = BookSource.IMPORT,
                replaceExisting = false,
            ),
        )
        val customBookId = importResult.book.id
        val importWord = g.words.findWordBySpelling(RICH_IMPORT_SPELLING)!!
        // 自定义词书学习 1 词（IMPORT 词），推进 cursor=2
        g.study.commitLearnSession(
            bookId = customBookId,
            outcomes = listOf(LearnOutcome(wordId = importWord.id, rating = Rating.GOOD, errors = 0, mastered = true)),
            durationMs = 3000,
        )
        // 单元范围
        g.books.setUnitRange(1L, UnitRange(2, 4))
        g.books.setUnitRange(customBookId, UnitRange(1, 2))

        // 生词本与笔记
        g.notebook.addToNotebook(2L)
        g.notebook.addToNotebook(importWord.id)
        g.notebook.addNote(2L, "苹果笔记一")
        g.notebook.addNote(2L, "苹果笔记二")
        g.notebook.addNote(importWord.id, "自定义词笔记")

        // 扩展词典元数据 + 正文
        g.clock.current = SETTINGS_T0 - 20_000
        val first = g.lookup.importDictSource(
            meta = DictSourceMeta(
                title = "我的词典",
                description = "示例描述",
                author = "示例作者",
                email = "author@example.invalid",
                website = "https://example.invalid/dict",
                copyright = "Copyright 示例作者",
                kind = DictSourceKind.LINGOES_TXT,
            ),
            entries = listOf(
                DictEntryDraft(headword = "good", aliases = listOf("well", "best"), definition = RICH_DICT_ENTRY_GOOD_TEXT),
                DictEntryDraft(headword = "cancel", definition = "v. 取消（词典正文标记）"),
            ),
        )
        g.clock.current = SETTINGS_T0 - 10_000
        val second = g.lookup.importDictSource(
            meta = DictSourceMeta(title = "第二词典"),
            entries = emptyList(),
        )
        g.lookup.setDictSourceEnabled(second.sourceId!!, false)
        g.lookup.reorderDictSources(listOf(second.sourceId!!, first.sourceId!!))

        // 查词历史/收藏/在线缓存
        g.clock.current = SETTINGS_T0 - 120_000
        g.lookup.recordLookup("apple")
        g.lookup.addFavorite("apple")
        g.clock.current = SETTINGS_T0 - 60_000
        g.lookup.recordLookup("cancel")
        g.lookup.addFavorite("good")
        g.lookup.putOnlineCache(
            OnlineCacheEntry(
                queryLc = "zzzquery",
                resultJson = "{\"marker\":\"$RICH_ONLINE_CACHE_MARKER\"}",
                fetchedAt = SETTINGS_T0,
            ),
        )
        g.clock.current = SETTINGS_T0

        // 设置：全部非默认
        g.settings.setDailyNew(35)
        g.settings.setDailyReviewLimit(300)
        g.settings.setAutoPronounce(false)
        g.settings.setSpeechRate(1.25f)
        g.settings.setShowEnglishDefinition(true)
        g.settings.setThemeMode(ThemeMode.DARK)
        g.settings.setFontScale(1.15f)
        g.settings.setFontFamily("serif")
        g.settings.setPassStreak(4)
        g.settings.setAutoGraduateThresholdDays(45)
        g.settings.setOnboardingDone(true)
        g.settings.setOnlineLookupEnabled(false)
        g.settings.setOnlineLookupAuto(true)
        g.settings.setListenIntervalSeconds(4)
        g.settings.setListenKeepScreenOn(false)
        g.settings.setSimpleMode(true)
        g.settings.setReminderEnabled(true)
        g.settings.setReminderMinutes(905)
        g.books.setActiveBook(customBookId)

        seed = RichSeedResult(
            customBookId = customBookId,
            importWordId = importWord.id,
            importWordSpelling = importWord.spelling,
            firstDictSourceId = first.sourceId!!,
            secondDictSourceId = second.sourceId!!,
        )
    }
    return seed
}

internal fun seedRichGraph(g: SettingsGraph): RichSeedResult {
    seedSettingsBase(g)
    return seedRichSettingsData(g)
}

/** 设置仓库测试替身（委托真实实现）：可挂起 observeSettings（LOADING 断言）与抛出加载异常（ERROR/重试）。 */
internal class ControllableSettingsRepository(private val delegate: SettingsRepository) :
    SettingsRepository by delegate {
    var failLoad: Boolean = false
    var gate: CompletableDeferred<Unit>? = null
    var failSave: Boolean = false

    override fun observeSettings(): Flow<AppSettings> = flow {
        gate?.await()
        if (failLoad) throw IOException("设置读取异常")
        emitAll(delegate.observeSettings())
    }

    override suspend fun setDailyNew(count: Int) {
        if (failSave) throw IOException("写入设置失败")
        delegate.setDailyNew(count)
    }
}

/** 记录实际执行线程的设置仓库替身（委托真实实现），用于验证 ViewModel 在注入 ioDispatcher 上访问仓库。 */
internal class RecordingSettingsRepository(private val delegate: SettingsRepository) :
    SettingsRepository by delegate {
    val workerThreads = mutableListOf<String>()

    private fun record() {
        synchronized(workerThreads) { workerThreads += Thread.currentThread().name }
    }

    override fun observeSettings(): Flow<AppSettings> = flow {
        record()
        emitAll(delegate.observeSettings())
    }

    override suspend fun setDailyNew(count: Int) {
        record()
        delegate.setDailyNew(count)
    }

    override suspend fun setThemeMode(mode: ThemeMode) {
        record()
        delegate.setThemeMode(mode)
    }

    override suspend fun setFontScale(scale: Float) {
        record()
        delegate.setFontScale(scale)
    }

    override suspend fun setFontFamily(fontFamily: String) {
        record()
        delegate.setFontFamily(fontFamily)
    }

    override suspend fun setOnlineLookupEnabled(enabled: Boolean) {
        record()
        delegate.setOnlineLookupEnabled(enabled)
    }
}

/** 记录实际执行线程的备份服务替身（委托真实实现），用于验证导出/预检/导入在注入 ioDispatcher 执行。 */
internal class RecordingBackupService(private val delegate: BackupService) : BackupService {
    val workerThreads = mutableListOf<String>()

    private fun record() {
        synchronized(workerThreads) { workerThreads += Thread.currentThread().name }
    }

    override suspend fun export(includeLookupHistory: Boolean): BackupExportResult {
        record()
        return delegate.export(includeLookupHistory)
    }

    override suspend fun precheck(json: String): BackupPrecheck {
        record()
        return delegate.precheck(json)
    }

    override suspend fun import(json: String, mode: BackupImportMode): BackupImportReport {
        record()
        return delegate.import(json, mode)
    }
}

/** 清空在线缓存必失败的查词仓库替身（委托真实实现）。 */
internal class FailingClearLookupRepository(private val delegate: LookupRepository) :
    LookupRepository by delegate {
    override suspend fun clearOnlineCache() {
        throw IOException("缓存清理失败")
    }
}

/** 内存 Fake 备份文件网关：脚本化选择取消、文件名、读写失败。 */
internal class FakeBackupFileGateway : BackupFileGateway {
    var exportPick: String? = "content://fake/export"
    var importPick: String? = "content://fake/import"
    val files = mutableMapOf<String, String>()
    val names = mutableMapOf<String, String>()
    var writeError: Exception? = null
    var readError: Exception? = null
    val written = mutableListOf<Pair<String, String>>()
    val pickExportNames = mutableListOf<String>()

    override suspend fun pickExportTarget(suggestedFileName: String): String? {
        pickExportNames += suggestedFileName
        return exportPick
    }

    override suspend fun pickImportSource(): String? = importPick

    override suspend fun writeText(handle: String, text: String) {
        writeError?.let { throw it }
        files[handle] = text
        written += handle to text
    }

    override suspend fun readText(handle: String): String {
        readError?.let { throw it }
        return files[handle] ?: throw IOException("备份文件不存在：$handle")
    }

    override fun displayName(handle: String): String? = names[handle] ?: handle.substringAfterLast('/')
}

// ---------------------------------------------------------------- Robolectric 主线程驱动

internal fun idleMainLooper() {
    Shadows.shadowOf(Looper.getMainLooper()).idle()
}

internal fun waitUntilMain(timeoutMillis: Long = 10_000, condition: () -> Boolean) {
    val deadline = System.nanoTime() + timeoutMillis * 1_000_000L
    while (System.nanoTime() < deadline) {
        idleMainLooper()
        if (condition()) return
        Thread.sleep(5)
    }
    idleMainLooper()
    if (!condition()) throw AssertionError("condition not met within ${timeoutMillis}ms")
}

// ---------------------------------------------------------------- Compose 测试辅助

internal fun ComposeContentTestRule.waitForTag(tag: String, timeoutMillis: Long = 10_000) {
    waitUntil(timeoutMillis) { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
}

internal fun ComposeContentTestRule.waitForText(
    text: String,
    substring: Boolean = false,
    timeoutMillis: Long = 10_000,
) {
    waitUntil(timeoutMillis) {
        onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()
    }
}

internal fun ComposeContentTestRule.waitForTagText(
    tag: String,
    expectedText: String,
    substring: Boolean = false,
    timeoutMillis: Long = 10_000,
) {
    waitUntil(timeoutMillis) {
        waitForIdle()
        val selfMatch = onAllNodes(
            hasTestTag(tag) and hasText(expectedText, substring = substring),
            useUnmergedTree = true,
        ).fetchSemanticsNodes().isNotEmpty()
        val childMatch = onAllNodes(
            hasTestTag(tag) and hasAnyDescendant(hasText(expectedText, substring = substring)),
            useUnmergedTree = true,
        ).fetchSemanticsNodes().isNotEmpty()
        selfMatch || childMatch
    }
}

internal fun ComposeContentTestRule.waitUntilIdle(
    timeoutMillis: Long = 10_000,
    condition: () -> Boolean,
) {
    waitUntil(timeoutMillis) {
        waitForIdle()
        condition()
    }
}

internal fun ComposeContentTestRule.existsTag(tag: String): Boolean =
    onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

internal fun ComposeContentTestRule.existsText(text: String, substring: Boolean = false): Boolean =
    onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

/** 读取当前仓库设置（测试断言辅助）。 */
internal fun SettingsRepository.current(): AppSettings = runBlocking { getSettings() }

/** 读取首次发射设置（测试断言辅助）。 */
internal fun SettingsRepository.firstSettings(): AppSettings = runBlocking { observeSettings().first() }
