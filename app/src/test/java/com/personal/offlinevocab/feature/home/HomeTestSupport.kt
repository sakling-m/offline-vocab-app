package com.personal.offlinevocab.feature.home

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
import com.personal.offlinevocab.core.database.WordEntity
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.Book
import com.personal.offlinevocab.core.model.BookPlan
import com.personal.offlinevocab.core.model.HomeOverview
import com.personal.offlinevocab.core.model.LearnOutcome
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.NotebookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.core.repository.impl.BookRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.NotebookRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.SettingsRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.StudyRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.WordRepositoryImpl
import com.personal.offlinevocab.core.scheduler.FsrsScheduler
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.robolectric.Shadows
import java.io.IOException
import java.time.ZoneId

internal const val HOME_T0 = 1797732000000L // 2026-12-20 10:00:00 +08:00 = 2026-12-20T02:00:00Z
internal const val HOME_DAY_MS = 86_400_000L
internal const val HOME_HOUR_MS = 3_600_000L

internal class HomeFakeClock(
    var current: Long = HOME_T0,
    var zone: ZoneId = ZoneId.of("Asia/Shanghai"),
) : AppClock {
    override fun now(): Long = current
    override fun zoneId(): ZoneId = zone
}

/** A14a 测试图：内存 Room + A04 真实 RepositoryImpl + A05 真实 FsrsScheduler。 */
internal class HomeGraph(context: Context, zone: ZoneId = ZoneId.of("Asia/Shanghai")) {
    val clock = HomeFakeClock(HOME_T0, zone)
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

    fun close() = db.close()
}

internal val HOME_SPELLINGS: List<Pair<Long, String>> = listOf(
    1L to "abandon",
    2L to "abandoned",
    3L to "apple",
    4L to "apply",
    5L to "banana",
    6L to "cat",
    7L to "dog",
    8L to "egg",
    9L to "fish",
    10L to "grape",
    11L to "house",
    12L to "ice",
    13L to "jump",
    14L to "kite",
    15L to "lemon",
    16L to "mouse",
)

/**
 * 基础种子：16 个词（ids 1..16）、4 本词书、activeBook=1：
 * - cet4(1)「四级」6 词 [1..6]；zk(2)「中考」4 词 [1,3,7,8]（与 cet4 共享 1/3）；
 * - cet6(3)「六级」12 词 [5..16]（与 cet4 共享 5/6、与 zk 共享 7/8）；
 * - empty(4)「空词书」0 词；生词本系统书未预置（由 ViewModel/测试触发创建）。
 * 因此 cet4 中 2/4 为独占词，1/3 为共有词（供 resetBookProgress 口径测试）。
 */
internal fun seedHomeGraph(g: HomeGraph) {
    runBlocking {
        g.db.wordDao().insertWords(
            HOME_SPELLINGS.map { (id, spelling) ->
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
                BookEntity(3, "cet6", "六级", 12, false, "ecdict", null),
                BookEntity(4, "empty", "空词书", 0, false, "ecdict", null),
            ),
        )
        val rows = ArrayList<BookWordEntity>()
        listOf(1L to 1, 2L to 2, 3L to 3, 4L to 4, 5L to 5, 6L to 6).forEach { (wordId, pos) ->
            rows += BookWordEntity(1, wordId, pos)
        }
        listOf(1L, 3L, 7L, 8L).forEachIndexed { index, wordId ->
            rows += BookWordEntity(2, wordId, index + 1)
        }
        (5L..16L).forEachIndexed { index, wordId ->
            rows += BookWordEntity(3, wordId, index + 1)
        }
        g.db.bookDao().insertBookWords(rows)
        g.books.setActiveBook(1L)
    }
}

/** 昨日（HOME_T0 - 1 天）完成一组学习结算；HARD 初值间隔 1 天 → 今日到期；今日已学统计不受影响。 */
internal fun seedLearnedYesterday(
    g: HomeGraph,
    bookId: Long,
    wordIds: List<Long>,
    rating: Rating = Rating.HARD,
) {
    runBlocking {
        val saved = g.clock.current
        g.clock.current = HOME_T0 - HOME_DAY_MS
        g.study.commitLearnSession(
            bookId = bookId,
            outcomes = wordIds.map { LearnOutcome(wordId = it, rating = rating, errors = 0, mastered = true) },
            durationMs = 0,
        )
        g.clock.current = saved
    }
}

/** 今日（当前时钟）完成一组学习结算。 */
internal fun learnToday(
    g: HomeGraph,
    bookId: Long,
    wordIds: List<Long>,
    rating: Rating = Rating.GOOD,
    durationMs: Long = 0,
) {
    runBlocking {
        g.study.commitLearnSession(
            bookId = bookId,
            outcomes = wordIds.map { LearnOutcome(wordId = it, rating = rating, errors = 0, mastered = true) },
            durationMs = durationMs,
        )
    }
}

/**
 * StudyRepository 测试替身（Kotlin 委托到真实实现）：
 * - [gate] 非空时首页数据流先挂起等待（用于稳定断言 LOADING）；
 * - [failOverview] 为 true 时 observeHomeOverview 抛 IOException（用于 ERROR 与重试）。
 */
internal class ControllableStudyRepository(private val delegate: StudyRepository) : StudyRepository by delegate {
    var failOverview: Boolean = false
    var gate: CompletableDeferred<Unit>? = null

    override fun observeHomeOverview(): Flow<HomeOverview> = flow {
        gate?.await()
        if (failOverview) throw IOException("首页数据加载失败")
        emitAll(delegate.observeHomeOverview())
    }
}

/**
 * BookRepository 测试替身（委托到真实实现）：记录 setActiveBook/getNotebookBook 调用与执行线程，
 * 可模拟 setActiveBook 失败（用于学习前准备失败 / 切换失败反馈）。
 */
internal class ControllableBookRepository(private val delegate: BookRepository) : BookRepository by delegate {
    val events = mutableListOf<String>()
    val setActiveThreads = mutableListOf<String>()
    val notebookBookThreads = mutableListOf<String>()
    var failSetActive: Boolean = false
    var failBooks: Boolean = false

    override fun observeBooks(): Flow<List<BookPlan>> = flow {
        if (failBooks) throw IOException("词书加载失败")
        emitAll(delegate.observeBooks())
    }

    override suspend fun getNotebookBook(): Book {
        notebookBookThreads += Thread.currentThread().name
        return delegate.getNotebookBook()
    }

    override suspend fun setActiveBook(bookId: Long) {
        events += "setActiveBook:$bookId"
        setActiveThreads += Thread.currentThread().name
        if (failSetActive) throw IOException("写入当前词书失败")
        delegate.setActiveBook(bookId)
    }
}

// ---------------------------------------------------------------- Robolectric 主线程驱动

internal fun idleMainLooper() {
    Shadows.shadowOf(Looper.getMainLooper()).idle()
}

/** 非 Compose 的 Robolectric 测试：循环驱动主 Looper 直到条件满足（Room 查询在后台线程）。 */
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

/** 等待某 testTag 节点的文本等于（或包含）期望值（每轮先驱动主线程 Looper 与 Compose）。 */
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
