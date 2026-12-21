package com.personal.offlinevocab.feature.review.ui

import android.content.Context
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.room.Room
import com.personal.offlinevocab.core.audio.SpeechPlayer
import com.personal.offlinevocab.core.audio.TtsStatus
import com.personal.offlinevocab.core.database.AppDatabase
import com.personal.offlinevocab.core.database.BookEntity
import com.personal.offlinevocab.core.database.BookWordEntity
import com.personal.offlinevocab.core.database.WordEntity
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.LearnOutcome
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.core.repository.impl.BookRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.SettingsRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.StudyRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.WordRepositoryImpl
import com.personal.offlinevocab.core.scheduler.FsrsScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import java.time.ZoneId

internal const val REVIEW_UI_T0 = 1797732000000L // 2026-12-20 10:00:00 +08:00
internal const val REVIEW_UI_DAY_MS = 86_400_000L
internal const val REVIEW_UI_YESTERDAY = REVIEW_UI_T0 - REVIEW_UI_DAY_MS // 2026-12-19 10:00:00 +08:00

internal class ReviewUiFakeClock(
    var current: Long = REVIEW_UI_T0,
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai"),
) : AppClock {
    override fun now(): Long = current
    override fun zoneId(): ZoneId = zone
}

/** SpeechPlayer 测试替身：记录朗读/语速/停止/释放调用；status 可随时切换。 */
internal class FakeSpeechPlayer(initialStatus: TtsStatus = TtsStatus.READY) : SpeechPlayer {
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

internal data class ReviewKnownWord(
    val id: Long,
    val spelling: String,
    val translationLine: String,
    val definition: String,
)

internal val REVIEW_KNOWN_WORDS: List<ReviewKnownWord> = listOf(
    ReviewKnownWord(1, "apple", "n. 苹果", "a round fruit"),
    ReviewKnownWord(2, "apply", "v. 申请", "make a formal request"),
    ReviewKnownWord(3, "banana", "n. 香蕉", "a yellow fruit"),
    ReviewKnownWord(4, "cat", "n. 猫", "a small animal"),
    ReviewKnownWord(5, "dog", "n. 狗", "a loyal animal"),
    ReviewKnownWord(6, "egg", "n. 鸡蛋", "an oval food"),
    ReviewKnownWord(7, "fish", "n. 鱼", "an animal in water"),
    ReviewKnownWord(8, "gate", "n. 大门", "an entrance"),
    ReviewKnownWord(9, "hand", "n. 手", "part of the arm"),
    ReviewKnownWord(10, "idea", "n. 想法", "a plan or thought"),
    ReviewKnownWord(11, "jump", "v. 跳", "push off the ground"),
    ReviewKnownWord(12, "kind", "a. 善良的", "caring and nice"),
)

/** A09 复习页测试图：内存 Room + A04 真实 RepositoryImpl + A05 真实 FsrsScheduler。 */
internal class ReviewUiGraph(context: Context) {
    val clock = ReviewUiFakeClock(REVIEW_UI_YESTERDAY)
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

    fun close() = db.close()
}

internal fun seedReviewUiGraph(g: ReviewUiGraph) {
    runBlocking {
        g.db.wordDao().insertWords(
            REVIEW_KNOWN_WORDS.map { w ->
                WordEntity(
                    id = w.id,
                    spelling = w.spelling,
                    sw = w.spelling,
                    phonetic = "/${w.spelling}/",
                    definition = w.definition,
                    translation = w.translationLine,
                    pos = "n:50",
                )
            },
        )
        g.db.bookDao().insertBooks(
            listOf(BookEntity(1, "cet4", "四级", REVIEW_KNOWN_WORDS.size, false, "ecdict", null)),
        )
        g.db.bookDao().insertBookWords(
            REVIEW_KNOWN_WORDS.map { BookWordEntity(1, it.id, it.id.toInt()) },
        )
        g.books.setActiveBook(1L)
    }
}

/**
 * 用 A04 真实 commitLearnSession 在“昨日 10:00”学习前 [count] 个词（默认 HARD → 次日零点到期），
 * 然后把假时钟推进到今日 10:00：这些词全部进入今日到期队列。
 */
internal fun seedDueWordsForReview(
    g: ReviewUiGraph,
    count: Int,
    rating: Rating = Rating.HARD,
) {
    runBlocking {
        g.clock.current = REVIEW_UI_YESTERDAY
        val commit = g.study.commitLearnSession(
            bookId = 1L,
            outcomes = REVIEW_KNOWN_WORDS.take(count).map { LearnOutcome(it.id, rating, 1, mastered = true) },
            durationMs = 1000L,
            cursorPosition = null,
        )
        check(commit.committedCount == count)
        g.clock.current = REVIEW_UI_T0
    }
}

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

/** 等待 Room/ViewModel 协程结果写回：每轮先 waitForIdle 驱动主线程 Looper 与 Compose。 */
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
