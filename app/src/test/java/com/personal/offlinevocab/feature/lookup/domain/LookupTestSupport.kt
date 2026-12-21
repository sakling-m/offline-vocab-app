package com.personal.offlinevocab.feature.lookup.domain

import android.content.Context
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.room.Room
import com.personal.offlinevocab.core.audio.SpeechPlayer
import com.personal.offlinevocab.core.audio.TtsStatus
import com.personal.offlinevocab.core.database.AppDatabase
import com.personal.offlinevocab.core.database.WordEntity
import com.personal.offlinevocab.core.database.WordFormEntity
import com.personal.offlinevocab.core.database.WordRootEntity
import com.personal.offlinevocab.core.database.WordRootRelEntity
import com.personal.offlinevocab.core.model.AppClock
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
import com.personal.offlinevocab.feature.lookup.data.ExtensionDictImportOutcome
import com.personal.offlinevocab.feature.lookup.data.ExtensionDictionaryImportService
import com.personal.offlinevocab.feature.word.WordActions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import java.time.ZoneId

internal const val LOOKUP_T0 = 1797732000000L // 2026-12-20 10:00:00 +08:00
internal const val LOOKUP_HOUR_MS = 3_600_000L
internal const val LOOKUP_DAY_MS = 86_400_000L

internal const val LOOKUP_CANCEL_ID = 1L
internal const val LOOKUP_GOOD_ID = 2L
internal const val LOOKUP_ABANDON_ID = 3L
internal const val LOOKUP_ABANDONED_ID = 4L
internal const val LOOKUP_CANCELLATION_ID = 10L

internal const val SYNTHETIC_SAMPLE_TITLE = "合成样例词典"
internal const val OFFICIAL_DEMO_TITLE = "Lingoes English Dictionary"

/** 可切换时间与时区的测试时钟（A11b：固定 AppClock + 可切换时区）。 */
internal class LookupFakeClock(
    var current: Long = LOOKUP_T0,
    var zone: ZoneId = ZoneId.of("Asia/Shanghai"),
) : AppClock {
    override fun now(): Long = current
    override fun zoneId(): ZoneId = zone
}

/** SpeechPlayer 测试替身：记录朗读/语速/停止/释放调用；status 可随时切换。 */
internal class LookupFakeSpeechPlayer(initialStatus: TtsStatus = TtsStatus.READY) : SpeechPlayer {
    val statusFlow = MutableStateFlow(initialStatus)
    override val status: StateFlow<TtsStatus> = statusFlow

    private var currentRate: Float = 1.0f
    override val rate: Float get() = currentRate

    val rateHistory = mutableListOf<Float>()
    val spoken = mutableListOf<String>()
    val spokeWithInterrupt = mutableListOf<Boolean>()
    var stopCount = 0
    var releaseCount = 0

    override fun setRate(rate: Float) {
        currentRate = rate
        rateHistory += rate
    }

    override fun speak(text: String, interrupt: Boolean): Boolean {
        if (statusFlow.value != TtsStatus.READY) return false
        if (text.isBlank()) return false
        spoken += text
        spokeWithInterrupt += interrupt
        return true
    }

    override fun stop() {
        stopCount++
    }

    override fun release() {
        releaseCount++
        statusFlow.value = TtsStatus.UNAVAILABLE
    }
}

/**
 * A11b 测试图：内存 Room + A04 真实 RepositoryImpl + A05 真实 FsrsScheduler + A11a 真实
 * [ExtensionDictionaryImportService] + A11b 真实 [LocalLookupService] / [WordActions]。
 */
internal class LookupTestGraph(context: Context) {
    val clock = LookupFakeClock(LOOKUP_T0)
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
    val importService = ExtensionDictionaryImportService(lookup, clock)
    val lookupService = LocalLookupService(words, lookup)
    val actions = WordActions(notebook, study)

    fun newLookupRepository(): LookupRepository = LookupRepositoryImpl(
        db, db.dictDao(), db.lookupHistoryDao(), db.lookupFavoriteDao(), db.onlineCacheDao(), clock,
    )

    fun close() = db.close()
}

/**
 * ECDICT 种子（测试夹具，自撰内容）：
 * - cancel(1)：音标/多行释义/英文释义/词性 v:100/n:50；词形 cancelled/cancelling/cancels；词根 canc- 与同根词 cancellation(10)；
 * - good(2)、abandon(3，词形 abandoned/abandoning)、abandoned(4，同根词 ab- 与 abandon)、can(5)、cancer(6)、candle(7)、
 *   candy(8)、canoe(9)、cancellation(10)。
 */
internal fun seedLookupEcdict(g: LookupTestGraph) {
    runBlocking {
        g.db.wordDao().insertWords(
            listOf(
                WordEntity(
                    id = 1, spelling = "cancel", sw = "cancel", phonetic = "ˈkænsəl",
                    definition = "to decide that something will not happen",
                    translation = "v. 取消；撤销\nn. 取消", pos = "v:100/n:50", tag = "cet4",
                ),
                WordEntity(
                    id = 2, spelling = "good", sw = "good", phonetic = "ɡʊd",
                    definition = "of high quality",
                    translation = "adj. 好的；优良的\nn. 好处", pos = "a:100/n:50", tag = "zk cet4",
                ),
                WordEntity(
                    id = 3, spelling = "abandon", sw = "abandon", phonetic = "əˈbændən",
                    definition = "to leave someone or something behind",
                    translation = "v. 放弃；抛弃", pos = "v:100", tag = "cet4 zk",
                ),
                WordEntity(
                    id = 4, spelling = "abandoned", sw = "abandoned", phonetic = "əˈbændənd",
                    definition = "left empty or no longer cared for",
                    translation = "a. 被抛弃的；废弃的", pos = "a:80", tag = "cet4",
                ),
                WordEntity(
                    id = 5, spelling = "can", sw = "can", phonetic = "kæn",
                    definition = "be able to",
                    translation = "v. 能；可以", pos = "v:100", tag = "zk",
                ),
                WordEntity(
                    id = 6, spelling = "cancer", sw = "cancer", phonetic = "ˈkænsə",
                    definition = "a serious disease",
                    translation = "n. 癌症", pos = "n:100", tag = "cet4",
                ),
                WordEntity(
                    id = 7, spelling = "candle", sw = "candle", phonetic = "ˈkændl",
                    definition = "a stick of wax with a wick",
                    translation = "n. 蜡烛", pos = "n:100", tag = "zk",
                ),
                WordEntity(
                    id = 8, spelling = "candy", sw = "candy", phonetic = "ˈkændi",
                    definition = "a sweet food made with sugar",
                    translation = "n. 糖果", pos = "n:100", tag = "zk",
                ),
                WordEntity(
                    id = 9, spelling = "canoe", sw = "canoe", phonetic = "kəˈnuː",
                    definition = "a light narrow boat",
                    translation = "n. 独木舟", pos = "n:100", tag = "cet4",
                ),
                WordEntity(
                    id = 10, spelling = "cancellation", sw = "cancellation", phonetic = "ˌkænsəˈleɪʃn",
                    definition = "the act of cancelling something",
                    translation = "n. 取消；撤销；取消的事", pos = "n:100", tag = "cet4",
                ),
            ),
        )
        g.db.wordDao().insertWordForms(
            listOf(
                WordFormEntity(1, 1, "p", "cancelled"),
                WordFormEntity(2, 1, "i", "cancelling"),
                WordFormEntity(3, 1, "s", "cancels"),
                WordFormEntity(4, 3, "p", "abandoned"),
                WordFormEntity(5, 3, "d", "abandoned"),
                WordFormEntity(6, 3, "i", "abandoning"),
            ),
        )
        g.db.wordDao().insertWordRoots(
            listOf(
                WordRootEntity(1, "ab-", "away", "prefix", "Latin", "", "", "[\"abandon\",\"abandoned\"]"),
                WordRootEntity(2, "canc-", "cross out / cancel", "root", "Latin", "", "", "[\"cancel\",\"cancellation\"]"),
            ),
        )
        g.db.wordDao().insertWordRootRels(
            listOf(
                WordRootRelEntity(3, 1),
                WordRootRelEntity(4, 1),
                WordRootRelEntity(1, 2),
                WordRootRelEntity(10, 2),
            ),
        )
    }
}

/** 读取测试资源（路径以 `/` 开头，相对 test resources 根）。 */
internal fun lookupResourceBytes(path: String): ByteArray =
    checkNotNull(LookupTestResources::class.java.getResourceAsStream(path)) {
        "missing test resource $path"
    }.use { it.readBytes() }

private object LookupTestResources

internal fun syntheticSampleBytes(): ByteArray = lookupResourceBytes("/feature/lookup/synthetic_lingoes_sample.txt")
internal fun badLinesSampleBytes(): ByteArray = lookupResourceBytes("/feature/lookup/synthetic_bad_lines_sample.txt")
internal fun officialDemoBytes(): ByteArray = lookupResourceBytes("/feature/lookup/real/lingoes-official-demo.ldf")
internal fun real100EnFaBytes(): ByteArray = lookupResourceBytes("/feature/lookup/real/pyglossary-100-en-fa.ldf")
internal fun officialDemoUtf16LeBomBytes(): ByteArray =
    lookupResourceBytes("/feature/lookup/real/derived/lingoes-official-demo.utf16le-bom.ldf")
internal fun officialDemoUtf16LeNoBomBytes(): ByteArray = officialDemoUtf16LeBomBytes().let { bytes ->
    // 去掉 BOM（FF FE）得到无 BOM UTF-16LE 字节，用于验证手动编码切换。
    if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) bytes.copyOfRange(2, bytes.size) else bytes
}

/** 用真实 A11a 服务预览并导入合成样本（测试助手）。 */
internal suspend fun LookupTestGraph.importSyntheticSample(): ExtensionDictImportOutcome =
    importService.importFromPreview(importService.preview(syntheticSampleBytes()))

/** 用真实 A11a 服务预览并导入灵格斯官方示例样本（测试助手）。 */
internal suspend fun LookupTestGraph.importOfficialDemo(): ExtensionDictImportOutcome =
    importService.importFromPreview(importService.preview(officialDemoBytes()))

// ---------- Compose 测试等待辅助（与 A10 WordUiTestSupport 同一模式，独立命名空间） ----------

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
