package com.personal.offlinevocab.feature.learn

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.database.AppDatabase
import com.personal.offlinevocab.core.database.BookEntity
import com.personal.offlinevocab.core.database.BookWordEntity
import com.personal.offlinevocab.core.database.WordEntity
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.Gate
import com.personal.offlinevocab.core.model.LearnOutcome
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.SessionAnswer
import com.personal.offlinevocab.core.model.SessionConfig
import com.personal.offlinevocab.core.model.UnitRange
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.NotebookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.impl.BookRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.NotebookRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.SettingsRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.StudyRepositoryImpl
import com.personal.offlinevocab.core.scheduler.FsrsScheduler
import com.personal.offlinevocab.feature.library.LearningEntryContract
import com.personal.offlinevocab.ui.nav.Routes
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneId

private const val LEARN_T0 = 1797732000000L // 2026-12-20 10:00:00 +08:00

private class LearnFakeClock(
    var current: Long = LEARN_T0,
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai"),
) : AppClock {
    override fun now(): Long = current
    override fun zoneId(): ZoneId = zone
}

/** A08 集成测试图：内存 Room + A04 真实 RepositoryImpl + A05 真实 FsrsScheduler。 */
private class LearnGraph(context: Context) {
    val clock = LearnFakeClock()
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
    val notebook: NotebookRepository = NotebookRepositoryImpl(
        db, db.notebookDao(), db.noteDao(), db.wordDao(), db.studyDao(), db.bookDao(), db.reviewLogDao(), clock,
    )

    fun close() = db.close()
}

private fun seedSixWordBook(g: LearnGraph) {
    runBlocking {
        g.db.wordDao().insertWords(
            listOf(
                WordEntity(1, "apple", "apple", phonetic = "ˈæpl", translation = "n. 苹果", pos = "n:60"),
                WordEntity(2, "apply", "apply", phonetic = "əˈplaɪ", translation = "v. 申请", pos = "v:50"),
                WordEntity(3, "banana", "banana", phonetic = "bəˈnɑːnə", translation = "n. 香蕉", pos = "n:55"),
                WordEntity(4, "cat", "cat", phonetic = "kæt", translation = "n. 猫", pos = "n:40"),
                WordEntity(5, "dog", "dog", phonetic = "dɒɡ", translation = "n. 狗", pos = "n:45"),
                WordEntity(6, "egg", "egg", phonetic = "eɡ", translation = "n. 鸡蛋", pos = "n:30"),
            )
        )
        g.db.bookDao().insertBooks(
            listOf(BookEntity(1, "cet4", "四级", 6, false, "ecdict", null))
        )
        g.db.bookDao().insertBookWords((1..6).map { BookWordEntity(1, it.toLong(), it) })
    }
}

private fun playCorrectAnswers(engine: SessionEngine, introRating: Rating = Rating.GOOD) {
    var steps = 0
    while (true) {
        val task = engine.currentTask ?: break
        check(steps++ < 500) { "engine did not finish" }
        val answer = when (task.gate) {
            Gate.INTRO -> SessionAnswer.SelfRating(introRating)
            Gate.CHOICE_MEANING, Gate.LISTEN_CHOICE ->
                SessionAnswer.Choice(task.options.first { it.wordId == task.wordId }.id)
            Gate.SPELL, Gate.SPELL_HINT -> SessionAnswer.Spelling(task.word.spelling)
        }
        engine.submit(answer)
    }
}

/**
 * A08 集成测试（Robolectric + 内存 Room + A04 真实仓库 + A05 真实 FSRS）：
 * 当前词书 / 生词本虚拟词书 → LearningEntryContract 入口 → getNextNewWords → SessionEngine →
 * commitLearnSession 单事务落库 → 词书 cursor / learnedCount、study_state、review_log、daily_stat 更新。
 */
@RunWith(RobolectricTestRunner::class)
class LearnIntegrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: LearnGraph

    @Before
    fun setUp() {
        g = LearnGraph(context)
        seedSixWordBook(g)
    }

    @After
    fun tearDown() {
        g.close()
    }

    @Test
    fun learningEntryContract_activeBook_toEngine_toCommit_updatesAllRepositories() {
        runBlocking {
            // 未选书：A08 读不到当前词书。
            assertNull(g.books.getActiveBookPlan())
            // A07 学习入口契约：先 setActiveBook(bookId)，再导航 Routes.LEARN（无参数）。
            assertEquals(Routes.LEARN, LearningEntryContract.LEARN_ROUTE)
            LearningEntryContract.prepareLearning(g.books, 1L)

            val active = g.books.getActiveBookPlan()!!
            assertEquals(1L, active.book.id)
            assertEquals("四级", active.book.name)
            assertEquals(1L, g.settings.getSettings().activeBookId)
            assertEquals(0, active.cursor)
            assertEquals(0, active.learnedCount)
            assertEquals(6, active.remainingNewCount)

            val words = g.study.getNextNewWords(1L, 4)
            assertEquals(listOf("apple", "apply", "banana", "cat"), words.map { it.spelling })

            val settings = g.settings.getSettings()
            val engine = SessionEngine(
                words = words,
                config = SessionConfig(passStreak = settings.passStreak, ttsAvailable = true, seed = 7L),
            )
            playCorrectAnswers(engine, introRating = Rating.GOOD)
            val summary = engine.summary
            assertEquals(4, summary.totalWords)
            assertEquals(4, summary.masteredCount)
            assertEquals(0, summary.unmasteredCount)
            assertEquals(0, summary.totalErrors)
            assertTrue(summary.results.all { it.rating == Rating.GOOD })

            val now = g.clock.now()
            val commit = g.study.commitLearnSession(
                bookId = 1L,
                outcomes = summary.results.map { it.toLearnOutcome() },
                durationMs = 12_345L,
                cursorPosition = null,
            )
            assertEquals(4, commit.committedCount)
            assertEquals(4, commit.newCursor)
            assertEquals(4, commit.states.size)
            assertEquals(setOf(1L, 2L, 3L, 4L), commit.states.map { it.wordId }.toSet())

            // 词书 cursor / learnedCount / startedAt。
            val after = g.books.getActiveBookPlan()!!
            assertEquals(4, after.cursor)
            assertEquals(now, after.startedAt)
            assertEquals(4, after.learnedCount)
            assertEquals(0, after.masteredCount)
            assertEquals(2, after.remainingNewCount)

            // study_state：LEARNING、dueAt 不早于次日零点、reps=1、lastReviewAt=now。
            val nextDayStart = g.clock.startOfNextLocalDay(now)
            for (id in 1L..4L) {
                val state = g.study.getStudyState(id)!!
                assertEquals(CardStatus.LEARNING, state.status)
                assertTrue("dueAt=${state.dueAt} should be >= $nextDayStart", state.dueAt >= nextDayStart)
                assertEquals(now, state.lastReviewAt)
                assertEquals(1, state.reps)
                assertEquals(0, state.lapses)
                assertNull(state.masteredAt)
                assertNull(state.masteredBy)
            }

            // review_log：4 条 LEARN × GOOD。
            val logs = g.db.reviewLogDao().getAll()
            assertEquals(4, logs.size)
            assertEquals(setOf(1L, 2L, 3L, 4L), logs.map { it.wordId }.toSet())
            assertTrue(logs.all {
                it.sessionType == "LEARN" && it.rating == Rating.GOOD.value && it.reviewedAt == now
            })

            // daily_stat：newLearned 4、againCount 0、reviews 0、durationMs 累加。
            val stat = g.study.getDailyStat(g.clock.localDayString(now))!!
            assertEquals(4, stat.newLearned)
            assertEquals(0, stat.againCount)
            assertEquals(0, stat.reviews)
            assertEquals(12_345L, stat.durationMs)

            // 下一批新词只剩后 2 个。
            assertEquals(listOf("dog", "egg"), g.study.getNextNewWords(1L, 4).map { it.spelling })
        }
    }

    @Test
    fun mixedOutcomes_goodHardAgain_mapToSchedulerLogsDailyStatAndCursor() {
        runBlocking {
            LearningEntryContract.prepareLearning(g.books, 1L)
            val words = g.study.getNextNewWords(1L, 4)
            assertEquals(4, words.size)
            val config = SessionConfig(passStreak = 3, ttsAvailable = true, seed = 3L)

            // w1：全对 → GOOD
            val e1 = SessionEngine(listOf(words[0]), config)
            playCorrectAnswers(e1)

            // w2：看词选义答错一次后全对 → HARD（errors=1）
            val e2 = SessionEngine(listOf(words[1]), config)
            e2.submit(SessionAnswer.SelfRating(Rating.GOOD))
            assertEquals(Gate.CHOICE_MEANING, e2.currentTask!!.gate)
            val wrong2 = e2.submit(SessionAnswer.Choice("__wrong__"))
            assertFalse(wrong2.correct)
            assertEquals("答对次数已清零", wrong2.message)
            playCorrectAnswers(e2)
            val r2 = e2.summary.results.single()
            assertEquals(Rating.HARD, r2.rating)
            assertEquals(1, r2.errors)
            assertTrue(r2.mastered)

            // w3：连错 8 次 → 未掌握 AGAIN
            val e3 = SessionEngine(listOf(words[2]), config)
            e3.submit(SessionAnswer.SelfRating(Rating.GOOD))
            repeat(8) { i ->
                assertEquals(Gate.CHOICE_MEANING, e3.currentTask!!.gate)
                val fb = e3.submit(SessionAnswer.Choice("__wrong__"))
                assertEquals(i + 1, fb.errors)
            }
            val r3 = e3.summary.results.single()
            assertEquals(Rating.AGAIN, r3.rating)
            assertEquals(8, r3.errors)
            assertFalse(r3.mastered)
            assertTrue(r3.finished)
            assertNull(e3.currentTask)

            // w4：首现「看答案」按 AGAIN 处理，之后全对 → errors=0 → GOOD
            val e4 = SessionEngine(listOf(words[3]), config)
            assertEquals(Gate.INTRO, e4.currentTask!!.gate)
            e4.submit(SessionAnswer.SelfRating(Rating.GOOD, revealed = true))
            playCorrectAnswers(e4)
            val r4 = e4.summary.results.single()
            assertEquals(Rating.GOOD, r4.rating)
            assertEquals(0, r4.errors)

            val outcomes = listOf(e1, e2, e3, e4).flatMap { eng ->
                eng.summary.results.map { it.toLearnOutcome() }
            }
            val commit = g.study.commitLearnSession(
                bookId = 1L,
                outcomes = outcomes,
                durationMs = 1000L,
                cursorPosition = null,
            )
            assertEquals(4, commit.committedCount)
            assertEquals(4, commit.newCursor)

            // review_log 评级映射：GOOD / HARD / AGAIN / GOOD；未掌握词也写入且计入 cursor/newLearned。
            val logs = g.db.reviewLogDao().getAll()
            assertEquals(4, logs.size)
            val ratingByWord = logs.associate { it.wordId to it.rating }
            assertEquals(
                mapOf(1L to Rating.GOOD.value, 2L to Rating.HARD.value, 3L to Rating.AGAIN.value, 4L to Rating.GOOD.value),
                ratingByWord,
            )
            assertTrue(logs.all { it.sessionType == "LEARN" })

            // study_state：GOOD/HARD → LEARNING；AGAIN → RELEARNING（lapses=1）。
            assertEquals(CardStatus.LEARNING, g.study.getStudyState(1L)!!.status)
            assertEquals(CardStatus.LEARNING, g.study.getStudyState(2L)!!.status)
            val st3 = g.study.getStudyState(3L)!!
            assertEquals(CardStatus.RELEARNING, st3.status)
            assertEquals(1, st3.lapses)
            assertEquals(CardStatus.LEARNING, g.study.getStudyState(4L)!!.status)

            // daily_stat：newLearned 4、againCount 只统计 AGAIN（1）、durationMs 1000。
            val stat = g.study.getDailyStat(g.clock.localDayString(g.clock.now()))!!
            assertEquals(4, stat.newLearned)
            assertEquals(1, stat.againCount)
            assertEquals(0, stat.reviews)
            assertEquals(1000L, stat.durationMs)

            // 词书进度：4 词均算已学（含未掌握词）。
            val plan = g.books.getActiveBookPlan()!!
            assertEquals(4, plan.cursor)
            assertEquals(4, plan.learnedCount)
            assertEquals(2, plan.remainingNewCount)
        }
    }

    @Test
    fun notebookVirtualBook_flowThroughLearningEntryContractCommitAndProgress() {
        runBlocking {
            assertTrue(g.notebook.addToNotebook(2L)) // apply
            assertTrue(g.notebook.addToNotebook(4L)) // cat
            val notebookBook = g.books.getNotebookBook()
            assertTrue(notebookBook.isNotebook)
            assertEquals(2, notebookBook.total)
            assertNull(g.books.getActiveBookPlan()) // 加入生词不会自动切换当前词书

            LearningEntryContract.prepareLearning(g.books, notebookBook.id)
            val plan = g.books.getActiveBookPlan()!!
            assertEquals(notebookBook.id, plan.book.id)
            assertTrue(plan.book.isNotebook)
            assertEquals(2, plan.remainingNewCount)

            val next = g.study.getNextNewWords(notebookBook.id, 4)
            assertEquals(2, next.size)
            assertEquals(setOf("apply", "cat"), next.map { it.spelling }.toSet())

            val engine = SessionEngine(
                words = next,
                config = SessionConfig(passStreak = 3, ttsAvailable = true, seed = 9L),
            )
            playCorrectAnswers(engine)
            val commit = g.study.commitLearnSession(
                bookId = notebookBook.id,
                outcomes = engine.summary.results.map { it.toLearnOutcome() },
                durationMs = 500L,
                cursorPosition = null,
            )
            assertEquals(2, commit.committedCount)
            assertEquals(2, commit.newCursor)

            val after = g.books.getActiveBookPlan()!!
            assertEquals(notebookBook.id, after.book.id)
            assertEquals(2, after.cursor)
            assertEquals(2, after.learnedCount)
            assertEquals(0, after.remainingNewCount)
            assertEquals(2, after.book.total)
            assertTrue(g.study.getNextNewWords(notebookBook.id, 4).isEmpty())

            assertEquals(CardStatus.LEARNING, g.study.getStudyState(2L)!!.status)
            assertEquals(CardStatus.LEARNING, g.study.getStudyState(4L)!!.status)
            val logs = g.db.reviewLogDao().getAll()
            assertEquals(2, logs.size)
            assertTrue(logs.all { it.sessionType == "LEARN" && it.rating == Rating.GOOD.value })
            val stat = g.study.getDailyStat(g.clock.localDayString(g.clock.now()))!!
            assertEquals(2, stat.newLearned)
            assertEquals(500L, stat.durationMs)
        }
    }

    @Test
    fun unitRange_andCursor_constrainNextNewWordsAndAdvanceAfterCommit() {
        runBlocking {
            LearningEntryContract.prepareLearning(g.books, 1L)
            g.books.setUnitRange(1L, UnitRange(3, 5))
            val plan = g.books.getActiveBookPlan()!!
            assertEquals(UnitRange(3, 5), plan.unitRange)
            assertEquals(3, plan.unitRangeNewCount)

            val next = g.study.getNextNewWords(1L, 10)
            assertEquals(listOf("banana", "cat", "dog"), next.map { it.spelling })

            val engine = SessionEngine(
                words = next,
                config = SessionConfig(passStreak = 3, ttsAvailable = true, seed = 5L),
            )
            playCorrectAnswers(engine)
            val commit = g.study.commitLearnSession(
                bookId = 1L,
                outcomes = engine.summary.results.map { it.toLearnOutcome() },
                durationMs = 2000L,
                cursorPosition = null,
            )
            assertEquals(5, commit.newCursor)

            val after = g.books.getActiveBookPlan()!!
            assertEquals(5, after.cursor)
            assertEquals(3, after.learnedCount)
            assertEquals(3, after.remainingNewCount) // position 1、2、6 未学（范围外）
            assertEquals(0, after.unitRangeNewCount)
            assertTrue(g.study.getNextNewWords(1L, 10).isEmpty())

            // 清除范围后，仅 cursor 之后（position 6）的新词可学；1、2 在游标之前不会返回。
            g.books.setUnitRange(1L, null)
            assertEquals(listOf("egg"), g.study.getNextNewWords(1L, 10).map { it.spelling })
        }
    }

    @Test
    fun noActiveBook_emptyBook_andAllLearnedBook_returnNoNextNewWords() {
        runBlocking {
            assertNull(g.books.getActiveBookPlan())

            // 无词词书设为当前 → 新词为空。
            g.db.bookDao().insertBooks(listOf(BookEntity(2, "empty", "空词书", 0, false, "ecdict", null)))
            g.books.setActiveBook(2L)
            val emptyPlan = g.books.getActiveBookPlan()!!
            assertEquals(2L, emptyPlan.book.id)
            assertEquals(0, emptyPlan.remainingNewCount)
            assertTrue(g.study.getNextNewWords(2L, 4).isEmpty())

            // 当前词书全部学完后 → 新词为空、remainingNewCount=0。
            LearningEntryContract.prepareLearning(g.books, 1L)
            val all = g.study.getNextNewWords(1L, 10)
            assertEquals(6, all.size)
            g.study.commitLearnSession(
                bookId = 1L,
                outcomes = all.map { LearnOutcome(it.id, Rating.GOOD, 0, mastered = true) },
                durationMs = 100L,
                cursorPosition = null,
            )
            assertTrue(g.study.getNextNewWords(1L, 4).isEmpty())
            val done = g.books.getActiveBookPlan()!!
            assertEquals(6, done.learnedCount)
            assertEquals(6, done.cursor)
            assertEquals(0, done.remainingNewCount)
        }
    }
}
