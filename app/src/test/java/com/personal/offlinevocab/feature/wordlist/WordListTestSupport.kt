package com.personal.offlinevocab.feature.wordlist

import android.content.Context
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.room.Room
import com.personal.offlinevocab.core.audio.SpeechPlayer
import com.personal.offlinevocab.core.audio.TtsStatus
import com.personal.offlinevocab.core.database.AppDatabase
import com.personal.offlinevocab.core.database.BookEntity
import com.personal.offlinevocab.core.database.BookWordEntity
import com.personal.offlinevocab.core.database.ReviewLogEntity
import com.personal.offlinevocab.core.database.StudyStateEntity
import com.personal.offlinevocab.core.database.WordEntity
import com.personal.offlinevocab.core.database.WordFormEntity
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.CardStatus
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
import com.personal.offlinevocab.feature.wordlist.domain.ListenDelay
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.robolectric.Shadows
import java.time.ZoneId

internal const val WL_T0 = 1797732000000L // 2026-12-20 10:00:00 +08:00
internal const val WL_DAY_MS = 86_400_000L
internal const val WL_HOUR_MS = 3_600_000L

internal class WordListFakeClock(
    var current: Long = WL_T0,
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai"),
) : AppClock {
    override fun now(): Long = current
    override fun zoneId(): ZoneId = zone
}

/** SpeechPlayer 测试替身：记录 speak/rate/stop/release 调用；status 可随时切换。 */
internal class TestSpeechPlayer(initialStatus: TtsStatus = TtsStatus.READY) : SpeechPlayer {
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

/** 可注入的听音等待：记录请求的毫秒数，测试通过 [completeNext] 推进下一次等待。 */
internal class ManualListenDelay : ListenDelay {
    private val pending = ArrayDeque<CompletableDeferred<Unit>>()
    val requestedMillis = mutableListOf<Long>()

    val pendingCount: Int get() = pending.size

    override suspend fun delayMillis(millis: Long) {
        requestedMillis += millis
        val slot = CompletableDeferred<Unit>()
        pending.addLast(slot)
        try {
            slot.await()
        } finally {
            pending.remove(slot)
        }
    }

    fun completeNext(): Boolean {
        val slot = pending.removeFirstOrNull() ?: return false
        slot.complete(Unit)
        return true
    }

    fun clear() {
        while (true) {
            val slot = pending.removeFirstOrNull() ?: break
            slot.cancel()
        }
    }
}

/** A13 测试图：内存 Room + A04 真实 RepositoryImpl + A05 真实 FsrsScheduler。 */
internal class WordListGraph(context: Context) {
    val clock = WordListFakeClock(WL_T0)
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

    fun close() = db.close()
}

internal val WORDLIST_SPELLINGS: List<Pair<Long, String>> = listOf(
    1L to "abandon",
    2L to "abandoned",
    3L to "apple",
    4L to "apply",
    5L to "banana",
    6L to "cat",
    7L to "dog",
    8L to "egg",
    9L to "fish",
)

/**
 * 基础种子（无学习状态/日志/生词本）：
 * 9 词（ids 1..9）；cet4(1) 4 词 [1,2,4,5]、zk(2) 7 词 [1,3,5,6,7,8,9]、empty(3) 空词书；activeBook=1。
 */
internal fun seedWordListGraph(g: WordListGraph) {
    runBlocking {
        g.db.wordDao().insertWords(
            listOf(
                WordEntity(
                    id = 1, spelling = "abandon", sw = "abandon", phonetic = "əˈbændən",
                    definition = "to leave someone or something behind",
                    translation = "v. 放弃；抛弃\nn. 放任", pos = "v:100", tag = "cet4 zk",
                ),
                WordEntity(
                    id = 2, spelling = "abandoned", sw = "abandoned", phonetic = "əˈbændənd",
                    definition = "left empty or no longer cared for",
                    translation = "a. 被抛弃的；废弃的", pos = "a:80", tag = "cet4",
                ),
                WordEntity(
                    id = 3, spelling = "apple", sw = "apple", phonetic = "ˈæpl",
                    definition = "a round fruit with red or green skin",
                    translation = "n. 苹果", pos = "n:100", tag = "zk",
                ),
                WordEntity(
                    id = 4, spelling = "apply", sw = "apply", phonetic = "əˈplaɪ",
                    definition = "make a formal request",
                    translation = "v. 申请；应用", pos = "v:90", tag = "cet4",
                ),
                WordEntity(
                    id = 5, spelling = "banana", sw = "banana", phonetic = "bəˈnɑːnə",
                    definition = "a long curved yellow fruit",
                    translation = "n. 香蕉", pos = "n:100", tag = "cet4 zk",
                ),
                WordEntity(
                    id = 6, spelling = "cat", sw = "cat", phonetic = "kæt",
                    definition = "a small furry animal",
                    translation = "n. 猫", pos = "n:100", tag = "zk",
                ),
                WordEntity(
                    id = 7, spelling = "dog", sw = "dog", phonetic = "dɒɡ",
                    definition = "a loyal animal",
                    translation = "n. 狗", pos = "n:100", tag = "zk",
                ),
                WordEntity(
                    id = 8, spelling = "egg", sw = "egg", phonetic = "eɡ",
                    definition = "an oval food laid by birds",
                    translation = "n. 鸡蛋", pos = "n:100", tag = "zk",
                ),
                WordEntity(
                    id = 9, spelling = "fish", sw = "fish", phonetic = "fɪʃ",
                    definition = "an animal that lives in water",
                    translation = "n. 鱼", pos = "n:100", tag = "zk",
                ),
            ),
        )
        g.db.wordDao().insertWordForms(
            listOf(
                WordFormEntity(1, 1, "p", "abandoned"),
                WordFormEntity(2, 1, "d", "abandoned"),
                WordFormEntity(3, 1, "i", "abandoning"),
                WordFormEntity(4, 4, "s", "applies"),
            ),
        )
        g.db.bookDao().insertBooks(
            listOf(
                BookEntity(1, "cet4", "四级", 4, false, "ecdict", null),
                BookEntity(2, "zk", "中考", 7, false, "ecdict", null),
                BookEntity(3, "empty", "空词书", 0, false, "ecdict", null),
            ),
        )
        g.db.bookDao().insertBookWords(
            listOf(
                BookWordEntity(1, 1, 1),
                BookWordEntity(1, 2, 2),
                BookWordEntity(1, 4, 3),
                BookWordEntity(1, 5, 4),
                BookWordEntity(2, 1, 1),
                BookWordEntity(2, 3, 2),
                BookWordEntity(2, 5, 3),
                BookWordEntity(2, 6, 4),
                BookWordEntity(2, 7, 5),
                BookWordEntity(2, 8, 6),
                BookWordEntity(2, 9, 7),
            ),
        )
        g.books.setActiveBook(1L)
    }
}

/**
 * 筛选场景种子：在 [seedWordListGraph] 基础上追加：
 * - 学习状态：abandon(1)=LEARNING、abandoned(2)=MASTERED(MANUAL)、apple(3)=REVIEW、apply(4)=RELEARNING、
 *   banana(5)=MASTERED(GRADUATED)；cat/dog/egg/fish 无状态（NEW）；
 * - 生词本：apple(3)、banana(5)、dog(7)；
 * - review_log：banana(5) 2 次 AGAIN（T0-1h、T0-2d）、cat(6) 1 次 AGAIN（T0-3h）、fish(9) 1 次 AGAIN（T0-40d，
 *   窗口外）、apply(4) 1 次 GOOD；故错词为 {banana, cat}。
 */
internal fun seedFilterScenario(g: WordListGraph) {
    seedWordListGraph(g)
    runBlocking {
        g.db.studyDao().upsertStates(
            listOf(
                StudyStateEntity(
                    wordId = 1, status = CardStatus.LEARNING.dbValue, stability = 1.0, difficulty = 5.0,
                    dueAt = WL_T0 + WL_DAY_MS, lastReviewAt = WL_T0 - WL_HOUR_MS, reps = 1, lapses = 0,
                ),
                StudyStateEntity(
                    wordId = 2, status = CardStatus.MASTERED.dbValue, stability = 10.0, difficulty = 5.0,
                    dueAt = WL_T0, lastReviewAt = WL_T0, reps = 1, lapses = 0,
                    masteredAt = WL_T0, masteredBy = "MANUAL",
                ),
                StudyStateEntity(
                    wordId = 3, status = CardStatus.REVIEW.dbValue, stability = 6.5, difficulty = 5.0,
                    dueAt = WL_T0, lastReviewAt = WL_T0 - WL_DAY_MS, reps = 3, lapses = 0,
                ),
                StudyStateEntity(
                    wordId = 4, status = CardStatus.RELEARNING.dbValue, stability = 0.5, difficulty = 5.0,
                    dueAt = WL_T0, lastReviewAt = WL_T0, reps = 2, lapses = 1,
                ),
                StudyStateEntity(
                    wordId = 5, status = CardStatus.MASTERED.dbValue, stability = 20.0, difficulty = 5.0,
                    dueAt = WL_T0, lastReviewAt = WL_T0, reps = 4, lapses = 0,
                    masteredAt = WL_T0, masteredBy = "GRADUATED",
                ),
            ),
        )
        g.db.reviewLogDao().insertAll(
            listOf(
                ReviewLogEntity(wordId = 5, sessionType = "REVIEW", rating = 1, elapsedDays = 0.0, scheduledDays = 0.0, reviewedAt = WL_T0 - WL_HOUR_MS),
                ReviewLogEntity(wordId = 5, sessionType = "REVIEW", rating = 1, elapsedDays = 0.0, scheduledDays = 0.0, reviewedAt = WL_T0 - 2 * WL_DAY_MS),
                ReviewLogEntity(wordId = 6, sessionType = "REVIEW", rating = 1, elapsedDays = 0.0, scheduledDays = 0.0, reviewedAt = WL_T0 - 3 * WL_HOUR_MS),
                ReviewLogEntity(wordId = 9, sessionType = "REVIEW", rating = 1, elapsedDays = 0.0, scheduledDays = 0.0, reviewedAt = WL_T0 - 40 * WL_DAY_MS),
                ReviewLogEntity(wordId = 4, sessionType = "REVIEW", rating = 4, elapsedDays = 0.0, scheduledDays = 0.0, reviewedAt = WL_T0 - 4 * WL_HOUR_MS),
            ),
        )
        g.notebook.addToNotebook(3)
        g.notebook.addToNotebook(5)
        g.notebook.addToNotebook(7)
    }
}

// ---------------------------------------------------------------- Robolectric 主线程驱动

internal fun idleMainLooper() {
    Shadows.shadowOf(Looper.getMainLooper()).idle()
}

/** 非 Compose 的 Robolectric ViewModel 测试：循环驱动主 Looper 直到条件满足（Room 查询在后台线程）。 */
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

/**
 * 非 Compose 的 Robolectric 测试用：在独立 [ViewModelStore] 中创建 ViewModel，
 * 测试结束时可通过 `store.clear()` 触发 `onCleared()` 验证清理逻辑。
 */
internal inline fun <reified T : ViewModel> createTestViewModel(noinline create: () -> T): Pair<T, ViewModelStore> {
    val store = ViewModelStore()
    val factory: ViewModelProvider.Factory = viewModelFactory {
        initializer<T> { create() }
    }
    val vm = ViewModelProvider(store, factory)[T::class.java]
    return vm to store
}

/** 读取节点的 selected 语义（WordListChip 选中态）。 */
internal fun SemanticsNodeInteraction.isSelectedSemantics(): Boolean =
    fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected) == true
