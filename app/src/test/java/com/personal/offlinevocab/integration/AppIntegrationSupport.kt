package com.personal.offlinevocab.integration

import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.audio.SpeechPlayer
import com.personal.offlinevocab.core.audio.TtsStatus
import com.personal.offlinevocab.core.database.AppDatabase
import com.personal.offlinevocab.core.database.BookEntity
import com.personal.offlinevocab.core.database.BookWordEntity
import com.personal.offlinevocab.core.database.WordEntity
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.BookSource
import com.personal.offlinevocab.core.model.CustomBookEntry
import com.personal.offlinevocab.core.model.CustomBookImportRequest
import com.personal.offlinevocab.core.model.DictEntryDraft
import com.personal.offlinevocab.core.model.DictSourceMeta
import com.personal.offlinevocab.core.model.LearnOutcome
import com.personal.offlinevocab.core.model.OnlineCacheEntry
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.model.UnitRange
import com.personal.offlinevocab.core.network.DisabledOnlineLookupDataSource
import com.personal.offlinevocab.core.network.NetworkStatusProvider
import com.personal.offlinevocab.core.network.OnlineLookupConfig
import com.personal.offlinevocab.core.network.OnlineLookupDataSource
import com.personal.offlinevocab.core.network.OnlineLookupOutcome
import com.personal.offlinevocab.di.AppContainer
import com.personal.offlinevocab.feature.lookup.online.OnlineLookupDependencies
import com.personal.offlinevocab.feature.settings.backup.BackupFileGateway
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.time.ZoneId

internal const val INTEGRATION_T0 = 1797732000000L // 2026-12-20 10:00:00 +08:00
internal const val INTEGRATION_DAY_MS = 86_400_000L

internal class IntegrationFakeClock(
    var current: Long = INTEGRATION_T0,
    var zone: ZoneId = ZoneId.of("Asia/Shanghai"),
) : AppClock {
    override fun now(): Long = current
    override fun zoneId(): ZoneId = zone
}

/** 测试用 SpeechPlayer：记录朗读/停止/释放与语速同步，状态可控。 */
internal class RecordingSpeechPlayer(initialStatus: TtsStatus = TtsStatus.READY) : SpeechPlayer {
    private val statusFlow = MutableStateFlow(initialStatus)
    override val status: StateFlow<TtsStatus> = statusFlow.asStateFlow()

    private var currentRate: Float = 1.0f
    override val rate: Float get() = currentRate

    val rateHistory = mutableListOf<Float>()
    val spoken = mutableListOf<Pair<String, Boolean>>()
    var stopCount = 0
    var releaseCount = 0

    override fun setRate(rate: Float) {
        currentRate = rate.coerceIn(0.5f, 1.5f)
        rateHistory += currentRate
    }

    override fun speak(text: String, interrupt: Boolean): Boolean {
        if (statusFlow.value != TtsStatus.READY) return false
        if (text.isBlank()) return false
        spoken += text to interrupt
        return true
    }

    override fun stop() {
        stopCount++
    }

    override fun release() {
        releaseCount++
        statusFlow.value = TtsStatus.UNAVAILABLE
    }

    fun countSpoken(text: String): Int = spoken.count { it.first == text }
}

/** 记录 lookup 调用次数；默认委托给禁用数据源（不联网）。 */
internal class CountingOnlineDataSource(
    private val delegate: OnlineLookupDataSource = DisabledOnlineLookupDataSource(),
) : OnlineLookupDataSource {
    override val sourceName: String get() = delegate.sourceName
    override val isAvailable: Boolean get() = delegate.isAvailable
    var calls = 0
        private set

    override suspend fun lookup(word: String): OnlineLookupOutcome {
        calls++
        return delegate.lookup(word)
    }
}

internal class FixedNetworkStatusProvider(private val online: Boolean) : NetworkStatusProvider {
    override fun isOnline(): Boolean = online
    override fun observeOnline(): Flow<Boolean> = flowOf(online)
}

/** 内存备份文件网关（替代生产 SAF 选择器；同一实例上导出/导入往返）。 */
internal class InMemoryBackupFileGateway : BackupFileGateway {
    val files = mutableMapOf<String, String>()
    var exportPick: String? = "content://test/export.json"
    var importPick: String? = "content://test/import.json"
    val written = mutableListOf<Pair<String, String>>()
    val pickExportNames = mutableListOf<String>()

    override suspend fun pickExportTarget(suggestedFileName: String): String? {
        pickExportNames += suggestedFileName
        return exportPick
    }

    override suspend fun pickImportSource(): String? = importPick

    override suspend fun writeText(handle: String, text: String) {
        written += handle to text
        files[handle] = text
    }

    override suspend fun readText(handle: String): String =
        files[handle] ?: throw IOException("missing test file: $handle")

    override fun displayName(handle: String): String? = handle.substringAfterLast('/')
}

/**
 * 集成回归测试图：真实 [AppContainer]（全部 A04 仓库 + A05 真实 FsrsScheduler + A14b BackupServiceImpl +
 * A11a 扩展词典服务）但注入内存 Room、固定时钟、测试 SpeechPlayer 与受控在线依赖；
 * `startDictionaryImport = false` → 词典门卫直接就绪（测试自行种子数据）。
 */
internal class IntegrationGraph private constructor(
    val app: Application,
    val clock: IntegrationFakeClock,
    val speechPlayer: RecordingSpeechPlayer,
    val db: AppDatabase,
    val onlineDataSource: CountingOnlineDataSource,
    val container: AppContainer,
) {
    fun close() {
        try {
            container.release()
        } catch (_: Throwable) {
        }
        db.close()
    }

    companion object {
        fun create(
            onlineDelegate: OnlineLookupDataSource = DisabledOnlineLookupDataSource(),
            networkOnline: Boolean = false,
            speechStatus: TtsStatus = TtsStatus.READY,
        ): IntegrationGraph {
            val app = ApplicationProvider.getApplicationContext<Application>()
            val clock = IntegrationFakeClock()
            val speech = RecordingSpeechPlayer(speechStatus)
            val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
            val counting = CountingOnlineDataSource(onlineDelegate)
            val onlineDeps = OnlineLookupDependencies(
                dataSource = counting,
                networkStatusProvider = FixedNetworkStatusProvider(networkOnline),
                config = OnlineLookupConfig.freeDictionaryApiDefault(),
            )
            val container = AppContainer(
                app = app,
                clock = clock,
                db = db,
                speechPlayer = speech,
                onlineLookupDependencies = onlineDeps,
                startDictionaryImport = false,
            )
            return IntegrationGraph(app, clock, speech, db, counting, container)
        }
    }
}

internal val INTEGRATION_WORDS: List<Pair<Long, String>> = listOf(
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
 * 基础词典种子（12 词 / 2 本内置书：四级 6 词 [1..6]、中考 4 词 [1,3,7,8]）。
 * withUserData = true 时再通过仓库写入：当前词书=四级；昨日学第 1 词（HARD → 今日到期）；
 * 生词本加入 apple(2) 并写一条笔记。
 */
internal fun seedIntegrationBase(g: IntegrationGraph, withUserData: Boolean = true) {
    runBlocking {
        g.db.wordDao().insertWords(
            INTEGRATION_WORDS.map { (id, spelling) ->
                WordEntity(
                    id = id,
                    spelling = spelling,
                    sw = spelling,
                    phonetic = "/$spelling/",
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
        val c = g.container
        c.bookRepository.setActiveBook(1L)
        if (withUserData) {
            g.clock.current = INTEGRATION_T0 - INTEGRATION_DAY_MS
            c.studyRepository.commitLearnSession(
                bookId = 1L,
                outcomes = listOf(LearnOutcome(wordId = 1L, rating = Rating.HARD, errors = 0, mastered = true)),
                durationMs = 0,
            )
            g.clock.current = INTEGRATION_T0
            c.notebookRepository.addToNotebook(2L)
            c.notebookRepository.addNote(2L, "苹果笔记一")
        }
    }
}

internal data class RichIntegrationSeed(
    val customBookId: Long,
    val importWordId: Long,
)

/** 丰富用户数据（备份往返覆盖：自定义词书含 ECDICT 未收录词、MASTERED、笔记、生词本、词典元数据+正文、历史/收藏、在线缓存、设置）。 */
internal fun seedRichIntegrationData(g: IntegrationGraph): RichIntegrationSeed {
    seedIntegrationBase(g, withUserData = false)
    lateinit var result: RichIntegrationSeed
    runBlocking {
        val c = g.container
        g.clock.current = INTEGRATION_T0 - INTEGRATION_DAY_MS
        c.studyRepository.commitLearnSession(
            bookId = 1L,
            outcomes = listOf(LearnOutcome(wordId = 1L, rating = Rating.GOOD, errors = 0, mastered = true)),
            durationMs = 5000,
        )
        g.clock.current = INTEGRATION_T0
        c.studyRepository.applyReview(wordId = 1L, rating = Rating.AGAIN, durationMs = 2000)
        c.studyRepository.logReviewVerify(wordId = 1L, correct = false, durationMs = 500)
        c.studyRepository.markMastered(4L)

        val imported = c.bookRepository.importCustomBook(
            CustomBookImportRequest(
                name = "我的词书",
                entries = listOf(
                    CustomBookEntry("apple", "苹果（自定义）"),
                    CustomBookEntry("zzznew", "自定义新词释义"),
                ),
                source = BookSource.IMPORT,
            ),
        )
        val customId = imported.book.id
        val zzzId = c.wordRepository.findWordBySpelling("zzznew")!!.id

        c.bookRepository.setUnitRange(1L, UnitRange(2, 4))
        c.bookRepository.setActiveBook(customId)

        c.notebookRepository.addToNotebook(2L)
        c.notebookRepository.addToNotebook(zzzId)
        c.notebookRepository.addNote(2L, "苹果笔记一")
        c.notebookRepository.addNote(2L, "苹果笔记二")
        c.notebookRepository.addNote(zzzId, "自定义词笔记")

        c.lookupRepository.importDictSource(
            meta = DictSourceMeta(
                title = "我的词典",
                description = "desc",
                author = "作者",
                email = "author@example.invalid",
                website = "https://example.invalid",
                copyright = "© 测试词典",
            ),
            entries = listOf(
                DictEntryDraft(headword = "good", aliases = listOf("well", "best"), definition = "adj. 好的（词典正文标记）<br/>"),
            ),
        )
        c.lookupRepository.recordLookup("apple")
        c.lookupRepository.recordLookup("good")
        c.lookupRepository.addFavorite("apple")
        c.lookupRepository.addFavorite("good")
        c.lookupRepository.putOnlineCache(
            OnlineCacheEntry(
                queryLc = "online-cache-marker",
                resultJson = "{\"query\":\"online-cache-marker\"}",
                fetchedAt = g.clock.now(),
            ),
        )

        c.settingsRepository.setDailyNew(35)
        c.settingsRepository.setDailyReviewLimit(300)
        c.settingsRepository.setThemeMode(ThemeMode.DARK)
        c.settingsRepository.setFontScale(1.15f)
        c.settingsRepository.setFontFamily("serif")
        c.settingsRepository.setSpeechRate(1.25f)
        c.settingsRepository.setListenIntervalSeconds(6)
        c.settingsRepository.setOnlineLookupAuto(true)
        c.settingsRepository.setActiveBookId(customId)

        result = RichIntegrationSeed(customBookId = customId, importWordId = zzzId)
    }
    return result
}

// ---------------------------------------------------------------- Compose 测试等待/交互助手

internal fun ComposeContentTestRule.waitForTag(tag: String, timeoutMillis: Long = 15_000) {
    waitUntil(timeoutMillis) {
        waitForIdle()
        onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    }
}

internal fun ComposeContentTestRule.waitForCondition(timeoutMillis: Long = 15_000, condition: () -> Boolean) {
    waitUntil(timeoutMillis) {
        waitForIdle()
        condition()
    }
}

internal fun ComposeContentTestRule.existsTag(tag: String): Boolean =
    onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

internal fun ComposeContentTestRule.clickTag(tag: String, scroll: Boolean = false) {
    val node = onNodeWithTag(tag)
    if (scroll) node.performScrollTo()
    node.performClick()
}

/** 直接触发语义 OnClick（不经坐标注入，避免字体缩放/滚动后布局位移造成的点击丢失）。 */
internal fun ComposeContentTestRule.clickTagSemantics(tag: String, scroll: Boolean = false) {
    val node = onNodeWithTag(tag)
    if (scroll) node.performScrollTo()
    node.performSemanticsAction(SemanticsActions.OnClick)
}
