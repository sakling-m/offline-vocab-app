package com.personal.offlinevocab.feature.review

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.database.AppDatabase
import com.personal.offlinevocab.core.database.BookEntity
import com.personal.offlinevocab.core.database.BookWordEntity
import com.personal.offlinevocab.core.database.StudyStateEntity
import com.personal.offlinevocab.core.database.WordEntity
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.HomeOverview
import com.personal.offlinevocab.core.model.LearnOutcome
import com.personal.offlinevocab.core.model.MasteredBy
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.SessionType
import com.personal.offlinevocab.core.model.SpellVerdict
import com.personal.offlinevocab.core.model.UnitRange
import com.personal.offlinevocab.core.model.WordFilter
import com.personal.offlinevocab.core.model.WordListQuery
import com.personal.offlinevocab.core.practice.Proficiency
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.core.repository.impl.BookRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.SettingsRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.StudyRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.WordRepositoryImpl
import com.personal.offlinevocab.core.scheduler.FsrsScheduler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

private const val INT_DAY_MS = 86_400_000L

private val SHANGHAI: ZoneId = ZoneId.of("Asia/Shanghai")

/** 2026-12-19 10:00:00 +08:00（“昨日”学习时刻）。 */
private val T_LEARN: Long = ZonedDateTime.of(2026, 12, 19, 10, 0, 0, 0, SHANGHAI).toInstant().toEpochMilli()

/** 2026-12-20 10:30:00 +08:00（次日复习时刻；距昨日学习 24.5 小时 → FSRS 长期间隔分支）。 */
private val T_REVIEW: Long = T_LEARN + INT_DAY_MS + 30 * 60_000L

private class ReviewFakeClock(
    var current: Long = T_LEARN,
    private val zone: ZoneId = SHANGHAI,
) : AppClock {
    override fun now(): Long = current
    override fun zoneId(): ZoneId = zone
}

/** 集成测试图：内存 Room + A04 真实 RepositoryImpl + A05 真实 FsrsScheduler。 */
private class ReviewGraph(
    context: Context,
    zone: ZoneId = SHANGHAI,
    startNow: Long = T_LEARN,
) {
    val clock = ReviewFakeClock(startNow, zone)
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

private val TWELVE_WORDS: List<Pair<String, String>> = listOf(
    "apple" to "n. 苹果",
    "apply" to "v. 申请",
    "banana" to "n. 香蕉",
    "cat" to "n. 猫",
    "dog" to "n. 狗",
    "egg" to "n. 鸡蛋",
    "fish" to "n. 鱼",
    "gate" to "n. 大门",
    "hand" to "n. 手",
    "idea" to "n. 想法",
    "jump" to "v. 跳",
    "kind" to "a. 善良的",
)

private fun seedGraph(g: ReviewGraph, wordCount: Int = 12) {
    runBlocking {
        val words = (1..wordCount).map { id ->
            val (spelling, translation) = TWELVE_WORDS[id - 1]
            WordEntity(
                id = id.toLong(),
                spelling = spelling,
                sw = spelling,
                phonetic = "/$spelling/",
                definition = "def of $spelling",
                translation = translation,
                pos = "n:50",
            )
        }
        g.db.wordDao().insertWords(words)
        g.db.bookDao().insertBooks(
            listOf(BookEntity(1, "cet4", "四级", wordCount, false, "ecdict", null)),
        )
        g.db.bookDao().insertBookWords((1..wordCount).map { BookWordEntity(1, it.toLong(), it) })
    }
}

/**
 * 用 A04 真实 commitLearnSession 造出“昨日学习状态”：HARD 评级新词的 FSRS 初值稳定度 1.29 天 →
 * dueAt = 当日次日零点（2026-12-20 00:00 +08），因此今日（12-19）未到期、次日（12-20）到期。
 */
private suspend fun seedYesterdayLearned(g: ReviewGraph, wordCount: Int, durationMs: Long = 1000L) {
    g.books.setActiveBook(1L)
    val commit = g.study.commitLearnSession(
        bookId = 1L,
        outcomes = (1..wordCount).map { LearnOutcome(it.toLong(), Rating.HARD, 1, mastered = true) },
        durationMs = durationMs,
        cursorPosition = null,
    )
    assertEquals(wordCount, commit.committedCount)
}

private suspend fun ReviewEngine.revealAndRate(rating: Rating): RatingSubmitResult {
    assertTrue(revealAnswer())
    return submitRating(rating)
}

/**
 * A09 集成测试（Robolectric + 内存 Room + A04 真实 RepositoryImpl + A05 真实 FsrsScheduler）：
 * 昨日学习 → 次日到期 → 四档 applyReview 落库 → 模糊/忘记验证卡只记 REVIEW_VERIFY →
 * 标熟 / 恢复学习 / MASTERED 不可 applyReview / 到期边界与时区 / dailyReviewLimit 与全局到期口径。
 */
@RunWith(RobolectricTestRunner::class)
class ReviewIntegrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: ReviewGraph

    @Before
    fun setUp() {
        g = ReviewGraph(context)
        seedGraph(g)
    }

    @After
    fun tearDown() {
        g.close()
    }

    // ------------------------------------------------------------------ 主闭环

    @Test
    fun yesterdayLearn_nextDayDue_fourRatings_verifyCards_updateStateLogDailyStat() = runBlocking {
        seedYesterdayLearned(g, wordCount = 4)

        // 昨日（12-19）学习后：dueAt = 12-20 00:00（= startOfNextLocalDay(12-19 10:00)），今天未到期。
        val dueAtTomorrow = g.clock.startOfNextLocalDay(T_LEARN)
        assertEquals(Instant.parse("2026-12-19T16:00:00Z").toEpochMilli(), dueAtTomorrow)
        for (id in 1L..4L) {
            val st = g.study.getStudyState(id)!!
            assertEquals(CardStatus.LEARNING, st.status)
            assertEquals(dueAtTomorrow, st.dueAt)
            assertEquals(1, st.reps)
            assertEquals(0, st.lapses)
        }
        assertTrue(g.study.getDueWords(10).isEmpty())
        assertEquals(0, g.study.observeDueCount().first())
        val statYesterday = g.study.getDailyStat("2026-12-19")!!
        assertEquals(4, statYesterday.newLearned)
        assertEquals(0, statYesterday.reviews)
        assertEquals(0, statYesterday.againCount)
        assertEquals(1000L, statYesterday.durationMs)

        // 推进假时钟到次日 12-20 10:30：4 个词全部到期。
        g.clock.current = T_REVIEW
        val due = g.study.getDueWords(10)
        assertEquals(listOf(1L, 2L, 3L, 4L), due.map { it.word.id })
        assertEquals(listOf("apple", "apply", "banana", "cat"), due.map { it.word.spelling })
        assertEquals(4, g.study.observeDueCount().first())
        assertTrue(due.all { it.state.status != CardStatus.MASTERED && it.state.dueAt < g.clock.startOfNextLocalDay(T_REVIEW) })

        val before = (1L..4L).associateWith { g.study.getStudyState(it)!! }
        val engine = ReviewEngine(dueWords = due, studyRepository = g.study, clock = g.clock)

        // 1) apple = 认识 GOOD(3)，用时 1200ms → status REVIEW。
        g.clock.current = T_REVIEW + 1_200L
        val r1 = engine.revealAndRate(Rating.GOOD) as RatingSubmitResult.Rated
        assertEquals(Rating.GOOD, r1.outcome.rating)
        assertEquals(1_200L, r1.outcome.durationMs)
        assertEquals(CardStatus.REVIEW, r1.outcome.resultState.status)
        val st1 = g.study.getStudyState(1L)!!
        assertEquals(st1, r1.outcome.resultState)
        assertEquals(CardStatus.REVIEW, st1.status)
        assertEquals(2, st1.reps)
        assertEquals(0, st1.lapses)
        assertTrue(st1.stability != before.getValue(1L).stability)
        assertTrue(st1.difficulty != before.getValue(1L).difficulty)
        assertTrue(st1.dueAt > before.getValue(1L).dueAt)
        assertEquals(T_REVIEW + 1_200L, st1.lastReviewAt)
        assertNull(st1.masteredAt)
        assertNull(st1.masteredBy)
        // 认识不追加验证卡：队列下一张是 banana? 不，剩余到期词 apply(2)。
        assertEquals(ReviewCardKind.RECALL, engine.current!!.kind)
        assertEquals(2L, engine.current!!.wordId)
        assertEquals(0, engine.pendingVerifyCount)

        // 2) apply = 模糊 HARD(2)，用时 2300ms → REVIEW，队尾追加验证卡。
        g.clock.current = T_REVIEW + 3_500L
        val r2 = engine.revealAndRate(Rating.HARD) as RatingSubmitResult.Rated
        assertEquals(Rating.HARD, r2.outcome.rating)
        assertEquals(2_300L, r2.outcome.durationMs)
        val st2 = g.study.getStudyState(2L)!!
        assertEquals(CardStatus.REVIEW, st2.status)
        assertEquals(2, st2.reps)
        assertEquals(0, st2.lapses)
        assertEquals(1, engine.pendingVerifyCount)
        // 剩余到期词在前：当前是 banana(3) 的回想卡。
        assertEquals(ReviewCardKind.RECALL, engine.current!!.kind)
        assertEquals(3L, engine.current!!.wordId)

        // 3) banana = 忘记了 AGAIN(1)，用时 800ms → RELEARNING，lapses 1，队尾再追加验证卡。
        g.clock.current = T_REVIEW + 4_300L
        val r3 = engine.revealAndRate(Rating.AGAIN) as RatingSubmitResult.Rated
        assertEquals(Rating.AGAIN, r3.outcome.rating)
        assertEquals(800L, r3.outcome.durationMs)
        val st3 = g.study.getStudyState(3L)!!
        assertEquals(CardStatus.RELEARNING, st3.status)
        assertEquals(2, st3.reps)
        assertEquals(1, st3.lapses)
        assertEquals(2, engine.pendingVerifyCount)
        assertEquals(ReviewCardKind.RECALL, engine.current!!.kind)
        assertEquals(4L, engine.current!!.wordId)

        // 4) cat = 很简单 EASY(4)，用时 500ms → REVIEW，不追加验证卡。
        g.clock.current = T_REVIEW + 4_800L
        val r4 = engine.revealAndRate(Rating.EASY) as RatingSubmitResult.Rated
        assertEquals(Rating.EASY, r4.outcome.rating)
        assertEquals(500L, r4.outcome.durationMs)
        val st4 = g.study.getStudyState(4L)!!
        assertEquals(CardStatus.REVIEW, st4.status)
        assertEquals(2, st4.reps)
        assertEquals(0, st4.lapses)

        // 已评分的 4 个词：review_log 各 1 条 REVIEW，评级按顺序 3/2/1/4；daily_stat reviews=4。
        val logsAfterRatings = g.db.reviewLogDao().getAll()
        val reviewLogs = logsAfterRatings.filter { it.sessionType == SessionType.REVIEW.dbValue }
        assertEquals(4, reviewLogs.size)
        assertEquals(listOf(1L, 2L, 3L, 4L), reviewLogs.map { it.wordId })
        assertEquals(listOf(3, 2, 1, 4), reviewLogs.map { it.rating })
        assertEquals(
            (T_REVIEW + 1_200L - T_LEARN) / 86_400_000.0,
            reviewLogs.first().elapsedDays,
            1e-9,
        )
        assertTrue(reviewLogs.all { it.reviewedAt >= T_REVIEW && it.scheduledDays >= 1.0 })
        val statMid = g.study.getDailyStat("2026-12-20")!!
        assertEquals(0, statMid.newLearned)
        assertEquals(4, statMid.reviews)
        assertEquals(1, statMid.againCount)
        assertEquals(4_800L, statMid.durationMs)

        // 队尾验证卡按追加顺序：apply(2) 再 banana(3)。
        assertEquals(ReviewCardKind.VERIFY, engine.current!!.kind)
        assertEquals(2L, engine.current!!.wordId)
        assertEquals(1, engine.current!!.verifyOrdinal)
        assertEquals(2, engine.pendingVerifyCount)
        assertEquals(0, engine.pendingRecallCount)
        assertEquals(2, engine.remainingCount)

        // 验证 1：apply 输入 appl → Close(1) 算对；只写 REVIEW_VERIFY，不改 study_state / daily_stat。
        g.clock.current = T_REVIEW + 5_100L
        val v1 = engine.submitVerify("appl")
        assertEquals(SpellVerdict.Close(1), v1.verdict)
        assertTrue(v1.correct)
        assertEquals(300L, v1.durationMs)
        assertEquals(st2, g.study.getStudyState(2L))
        assertEquals(statMid, g.study.getDailyStat("2026-12-20"))
        assertTrue(engine.continueAfterVerify())

        // 验证 2：banana 输入 zzz… → Wrong；REVIEW_VERIFY(AGAIN)，不改状态与统计，不再追加验证卡。
        assertEquals(ReviewCardKind.VERIFY, engine.current!!.kind)
        assertEquals(3L, engine.current!!.wordId)
        assertEquals(2, engine.current!!.verifyOrdinal)
        g.clock.current = T_REVIEW + 5_500L
        val v2 = engine.submitVerify("zzzzz")
        assertTrue(v2.verdict is SpellVerdict.Wrong)
        assertFalse(v2.correct)
        assertEquals(400L, v2.durationMs)
        assertEquals(st3, g.study.getStudyState(3L))
        assertEquals(statMid, g.study.getDailyStat("2026-12-20"))
        assertTrue(engine.continueAfterVerify())
        assertNull(engine.current)
        assertTrue(engine.isComplete)
        assertEquals(2, engine.totalVerifyCount)
        assertEquals(2, engine.verifyTotal)
        assertEquals(0, engine.pendingVerifyCount)

        // review_log 最终：4 条 REVIEW + 2 条 REVIEW_VERIFY（GOOD/AGAIN、elapsed=0、scheduled=0）。
        val logs = g.db.reviewLogDao().getAll()
        val verifyLogs = logs.filter { it.sessionType == SessionType.REVIEW_VERIFY.dbValue }
        assertEquals(2, verifyLogs.size)
        assertEquals(listOf(2L, 3L), verifyLogs.map { it.wordId })
        assertEquals(listOf(3, 1), verifyLogs.map { it.rating })
        assertTrue(verifyLogs.all { it.elapsedDays == 0.0 && it.scheduledDays == 0.0 })
        assertEquals(listOf(T_REVIEW + 5_100L, T_REVIEW + 5_500L), verifyLogs.map { it.reviewedAt })
        // 每个词只被 REVIEW 计分一次（applyReview 各 1 条）。
        for (id in 1L..4L) {
            assertEquals(1, logs.count { it.wordId == id && it.sessionType == SessionType.REVIEW.dbValue })
        }
        assertEquals(1, logs.count { it.wordId == 2L && it.sessionType == SessionType.REVIEW_VERIFY.dbValue })
        assertEquals(1, logs.count { it.wordId == 3L && it.sessionType == SessionType.REVIEW_VERIFY.dbValue })
        assertEquals(4, logs.count { it.sessionType == SessionType.LEARN.dbValue }) // 昨日学习日志保留

        // 验证卡用时不计入 daily_stat.durationMs；最终统计仍为 reviews=4, againCount=1（仅 REVIEW AGAIN）, durationMs=4800。
        val statFinal = g.study.getDailyStat("2026-12-20")!!
        assertEquals(0, statFinal.newLearned)
        assertEquals(4, statFinal.reviews)
        assertEquals(1, statFinal.againCount)
        assertEquals(4_800L, statFinal.durationMs)

        // 复习后 4 词均已排到未来：今日不再到期。
        assertTrue(g.study.getDueWords(10).isEmpty())
        assertEquals(0, g.study.observeDueCount().first())

        val summary = engine.summary
        assertEquals(4, summary.totalWords)
        assertEquals(4, summary.reviewedCount)
        assertEquals(0, summary.masteredCount)
        assertEquals(2, summary.verifyTotal)
        assertEquals(1, summary.verifyCorrect)
        assertEquals(1, summary.verifyWrong)
        assertEquals(0, summary.skippedMasteredCount)
        assertEquals(5_500L, summary.durationMs)
        assertEquals(listOf(1L, 2L, 3L, 4L), summary.outcomes.map { it.wordId })
        assertEquals(listOf(Rating.GOOD, Rating.HARD, Rating.AGAIN, Rating.EASY), summary.outcomes.map { it.rating })
        assertEquals(listOf(2L, 3L), summary.verifyOutcomes.map { it.wordId })
    }

    // ------------------------------------------------------------------ 标熟 / 恢复学习

    @Test
    fun markMastered_removesFromDueCountsMastered_resumeLearningReturnsDue() = runBlocking {
        seedYesterdayLearned(g, wordCount = 3)
        g.clock.current = T_REVIEW
        assertEquals(listOf(1L, 2L, 3L), g.study.getDueWords(10).map { it.word.id })
        assertEquals(3, g.study.observeDueCount().first())
        val homeBefore: HomeOverview = g.study.observeHomeOverview().first()
        assertEquals(3, homeBefore.dueReviewCount)
        assertEquals(0, homeBefore.masteredCount)
        assertEquals(0, g.books.getActiveBookPlan()!!.masteredCount)
        val learnLastReviewAt = g.study.getStudyState(1L)!!.lastReviewAt
        assertEquals(T_LEARN, learnLastReviewAt)
        val stateBeforeMaster: com.personal.offlinevocab.core.model.StudyState = g.study.getStudyState(1L)!!

        val engine = ReviewEngine(g.study.getDueWords(10), g.study, g.clock)
        val mastered = engine.markMastered(1L)!!
        assertEquals(CardStatus.MASTERED, mastered.state.status)
        assertEquals(MasteredBy.MANUAL, mastered.state.masteredBy)
        assertEquals(T_REVIEW, mastered.state.masteredAt)
        val st1 = g.study.getStudyState(1L)!!
        assertEquals(CardStatus.MASTERED, st1.status)
        assertEquals(MasteredBy.MANUAL, st1.masteredBy)
        assertEquals(T_REVIEW, st1.masteredAt)
        assertEquals(stateBeforeMaster.stability, st1.stability, 0.0)
        assertEquals(stateBeforeMaster.reps, st1.reps)
        // 标熟后：从到期查询 / 到期数 / 首页已掌握 + 词书计划即时反映。
        assertEquals(listOf(2L, 3L), g.study.getDueWords(10).map { it.word.id })
        assertEquals(2, g.study.observeDueCount().first())
        val homeAfterMaster = g.study.observeHomeOverview().first()
        assertEquals(1, homeAfterMaster.masteredCount)
        assertEquals(2, homeAfterMaster.dueReviewCount)
        assertEquals(1, g.books.getActiveBookPlan()!!.masteredCount)

        // 继续复习剩余两词（不产生 apple 的 REVIEW 日志）。
        g.clock.current = T_REVIEW + 500L
        engine.revealAndRate(Rating.GOOD)
        g.clock.current = T_REVIEW + 1_200L
        engine.revealAndRate(Rating.EASY)
        assertTrue(engine.isComplete)
        val summary = engine.summary
        assertEquals(3, summary.totalWords)
        assertEquals(2, summary.reviewedCount)
        assertEquals(1, summary.masteredCount)
        assertEquals(1, summary.manualMasteredCount)
        assertEquals(0, summary.verifyTotal)
        assertEquals(listOf(2L, 3L), summary.outcomes.map { it.wordId })
        val logs = g.db.reviewLogDao().getAll()
        assertEquals(0, logs.count { it.wordId == 1L && it.sessionType == SessionType.REVIEW.dbValue })
        assertEquals(2, logs.count { it.sessionType == SessionType.REVIEW.dbValue })
        val stat = g.study.getDailyStat("2026-12-20")!!
        assertEquals(2, stat.reviews)
        assertEquals(1_200L, stat.durationMs)
        assertTrue(g.study.getDueWords(10).isEmpty())
        assertEquals(0, g.study.observeDueCount().first())

        // 恢复学习：仅 MASTERED 生效 → REVIEW、dueAt=now、清空 mastered 字段、lastReviewAt 保留。
        g.clock.current = T_REVIEW + 2_000L
        val resumed = g.study.resumeLearning(1L)!!
        assertEquals(CardStatus.REVIEW, resumed.status)
        assertEquals(T_REVIEW + 2_000L, resumed.dueAt)
        assertNull(resumed.masteredAt)
        assertNull(resumed.masteredBy)
        assertEquals(learnLastReviewAt, resumed.lastReviewAt)
        assertEquals(stateBeforeMaster.stability, resumed.stability, 0.0)
        assertEquals(stateBeforeMaster.reps, resumed.reps)
        // 重新进入到期查询与首页统计。
        assertEquals(listOf(1L), g.study.getDueWords(10).map { it.word.id })
        assertEquals(1, g.study.observeDueCount().first())
        val homeAfterResume = g.study.observeHomeOverview().first()
        assertEquals(0, homeAfterResume.masteredCount)
        assertEquals(1, homeAfterResume.dueReviewCount)
        assertEquals(0, g.books.getActiveBookPlan()!!.masteredCount)

        // 非 MASTERED 词调用 resumeLearning 返回 null 且不改数据。
        val st2Before = g.study.getStudyState(2L)!!
        assertNull(g.study.resumeLearning(2L))
        assertEquals(st2Before, g.study.getStudyState(2L))
        assertNull(g.study.resumeLearning(999L))

        // 从未学习过的词也可标熟（新建 MASTERED 行），恢复学习时 lastReviewAt 置 now。
        val neverState = g.study.markMastered(6L)
        assertEquals(CardStatus.MASTERED, neverState.status)
        assertEquals(MasteredBy.MANUAL, neverState.masteredBy)
        assertEquals(0, neverState.reps)
        assertEquals(1, g.study.observeHomeOverview().first().masteredCount)
        val neverResumed = g.study.resumeLearning(6L)!!
        assertEquals(CardStatus.REVIEW, neverResumed.status)
        assertEquals(g.clock.now(), neverResumed.dueAt)
        assertEquals(g.clock.now(), neverResumed.lastReviewAt)
        assertNull(neverResumed.masteredAt)
        assertNull(neverResumed.masteredBy)
        // 到期队列包含刚恢复的词（apple dueAt 更早，其次 egg）。
        assertEquals(listOf(1L, 6L), g.study.getDueWords(10).map { it.word.id })
        assertEquals(2, g.study.observeDueCount().first())
    }

    @Test
    fun graduatedMasteredState_isExcludedFromDue_showsL7_andResumes() = runBlocking {
        g.books.setActiveBook(1L)
        // 模拟自动毕业（masteredBy=GRADUATED）状态：即使 dueAt 已过也不进入到期查询。
        val pastDue = g.clock.startOfLocalDay(T_LEARN) + 1_000L
        g.db.studyDao().upsertState(
            StudyStateEntity(
                wordId = 5L,
                status = CardStatus.MASTERED.dbValue,
                stability = 45.0,
                difficulty = 5.5,
                dueAt = pastDue,
                lastReviewAt = pastDue,
                reps = 6,
                lapses = 0,
                masteredAt = pastDue,
                masteredBy = MasteredBy.GRADUATED.dbValue,
            ),
        )
        assertTrue(g.study.getDueWords(10).isEmpty())
        assertEquals(0, g.study.observeDueCount().first())
        assertEquals(1, g.study.observeHomeOverview().first().masteredCount)
        assertEquals(1, g.books.getActiveBookPlan()!!.masteredCount)

        val state = g.study.getStudyState(5L)!!
        assertEquals(CardStatus.MASTERED, state.status)
        assertEquals(MasteredBy.GRADUATED, state.masteredBy)
        assertEquals(7, Proficiency.dotLevel(state)) // MASTERED → L7

        // 词书词表带 studyState（A09 已掌握列表的兜底数据源 + A10/A14 复用）。
        val bookItem = g.books.getBookWords(1L).first { it.word.id == 5L }
        assertEquals(MasteredBy.GRADUATED, bookItem.studyState?.masteredBy)
        assertEquals(7, Proficiency.dotLevel(bookItem.studyState))

        // WordRepository.observeWordList(filter=MASTERED) 可作全局已掌握列表数据源（ReviewRoute 可选 wordRepository）。
        val masteredList = g.words.observeWordList(WordListQuery(filter = WordFilter.MASTERED)).first()
        assertEquals(listOf(5L), masteredList.map { it.word.id })
        assertEquals(MasteredBy.GRADUATED, masteredList.single().studyState?.masteredBy)

        // 恢复学习后重新到期。
        val resumed = g.study.resumeLearning(5L)!!
        assertEquals(CardStatus.REVIEW, resumed.status)
        assertEquals(g.clock.now(), resumed.dueAt)
        assertNull(resumed.masteredAt)
        assertNull(resumed.masteredBy)
        assertEquals(pastDue, resumed.lastReviewAt) // 已复习过的词保留 lastReviewAt
        assertEquals(listOf(5L), g.study.getDueWords(10).map { it.word.id })
        assertEquals(1, g.study.observeDueCount().first())
        assertEquals(0, g.study.observeHomeOverview().first().masteredCount)
    }

    // ------------------------------------------------------------------ MASTERED 不可 applyReview

    @Test
    fun applyReview_onMasteredWord_throws_andEngineSkipsWithoutCallingApplyReview() = runBlocking {
        seedYesterdayLearned(g, wordCount = 2)
        g.clock.current = T_REVIEW
        val due = g.study.getDueWords(10)
        assertEquals(listOf(1L, 2L), due.map { it.word.id })

        // 构造引擎后、评价 banana 前，被外部标熟。
        val engine = ReviewEngine(due, g.study, g.clock)
        g.clock.current = T_REVIEW + 100L
        val r1 = engine.revealAndRate(Rating.GOOD) as RatingSubmitResult.Rated
        assertEquals(1L, r1.outcome.wordId)
        assertEquals(ReviewCardKind.RECALL, engine.current!!.kind)
        assertEquals(2L, engine.current!!.wordId)

        val mastered2 = g.study.markMastered(2L)
        assertEquals(CardStatus.MASTERED, mastered2.status)
        val logsBefore = g.db.reviewLogDao().getAll()
        val statBefore = g.study.getDailyStat("2026-12-20")!!

        // 引擎评价 banana 前读取持久化状态 → MASTERED → 安全跳过：不调用 applyReview、不抛异常。
        assertTrue(engine.revealAnswer())
        val result = engine.submitRating(Rating.GOOD)
        assertTrue(result is RatingSubmitResult.SkippedMastered)
        assertEquals(2L, (result as RatingSubmitResult.SkippedMastered).wordId)
        assertNull(engine.current)
        assertTrue(engine.isComplete)
        assertEquals(g.db.reviewLogDao().getAll(), logsBefore)
        assertEquals(statBefore, g.study.getDailyStat("2026-12-20"))
        assertEquals(CardStatus.MASTERED, g.study.getStudyState(2L)!!.status)
        assertEquals(MasteredBy.MANUAL, g.study.getStudyState(2L)!!.masteredBy)
        val summary = engine.summary
        assertEquals(2, summary.totalWords)
        assertEquals(1, summary.reviewedCount)
        assertEquals(1, summary.skippedMasteredCount)
        assertEquals(listOf(1L), summary.outcomes.map { it.wordId })
        assertTrue(g.study.getDueWords(10).isEmpty())
        assertEquals(0, g.study.observeDueCount().first())

        // 直接调用 applyReview(MASTERED) → A04 抛 IllegalStateException。
        try {
            g.study.applyReview(2L, Rating.GOOD)
            fail("applyReview must reject MASTERED words")
        } catch (_: IllegalStateException) {
        }

        // 队列中遇到状态为 MASTERED 的 DueWord（防御）→ 构造时过滤，绝不调用 applyReview。
        val fakeMasteredDue = due.first { it.word.id == 2L }.let {
            it.copy(
                state = it.state.copy(
                    status = CardStatus.MASTERED,
                    masteredAt = T_REVIEW,
                    masteredBy = MasteredBy.GRADUATED,
                ),
            )
        }
        val engine2 = ReviewEngine(listOf(fakeMasteredDue), g.study, g.clock)
        assertTrue(engine2.isComplete)
        assertEquals(0, engine2.totalWords)
        assertEquals(1, engine2.skippedMasteredCount)
        assertTrue(engine2.summary.outcomes.isEmpty())
        // 仓库日志与状态仍未被二次修改。
        assertEquals(logsBefore, g.db.reviewLogDao().getAll())
        assertEquals(CardStatus.MASTERED, g.study.getStudyState(2L)!!.status)
    }

    // ------------------------------------------------------------------ 到期边界 / 时区（A04 真实实现）

    @Test
    fun dueBoundary_exactNextMidnightNotDue_oneMsBeforeDue_acrossTimeZones_andCrossDayAdvance() = runBlocking {
        val zones = listOf(
            Triple(ZoneId.of("Asia/Shanghai"), "2026-12-20T16:00:00Z", "2026-12-21T00:00:00+08:00"),
            Triple(ZoneId.of("UTC"), "2026-12-21T00:00:00Z", "2026-12-21T00:00:00Z"),
            Triple(ZoneId.of("America/New_York"), "2026-12-21T05:00:00Z", "2026-12-21T00:00:00-05:00"),
        )
        for ((zone, expectedBoundaryIso, expectedLocalMidnightIso) in zones) {
            val now = ZonedDateTime.of(2026, 12, 20, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
            val graph = ReviewGraph(context, zone = zone, startNow = now)
            try {
                seedGraph(graph, wordCount = 6)
                val boundary = graph.clock.startOfNextLocalDay(now)
                assertEquals("boundary for $zone", Instant.parse(expectedBoundaryIso).toEpochMilli(), boundary)
                assertEquals(Instant.parse(expectedLocalMidnightIso).toEpochMilli(), boundary)
                assertEquals(boundary - 1, graph.clock.endOfLocalDay(now))

                // 通过 DAO 种子构造精确边界状态（A04 仓库测试的常规做法）：
                // w1=dueAt 前 1000ms(REVIEW)、w2=前 500ms(LEARNING)、w3=前 1ms(RELEARNING) → 到期；
                // w4=恰好次日零点(REVIEW)、w5=后 1ms(REVIEW)、w6=前 1ms 但 MASTERED → 不到期。
                graph.db.studyDao().upsertStates(
                    listOf(
                        stateEntity(1, CardStatus.REVIEW, boundary - 1_000L),
                        stateEntity(2, CardStatus.LEARNING, boundary - 500L),
                        stateEntity(3, CardStatus.RELEARNING, boundary - 1L),
                        stateEntity(4, CardStatus.REVIEW, boundary),
                        stateEntity(5, CardStatus.REVIEW, boundary + 1L),
                        stateEntity(6, CardStatus.MASTERED, boundary - 1L, masteredBy = MasteredBy.MANUAL),
                    ),
                )

                assertEquals("due ids for $zone", listOf(1L, 2L, 3L), graph.study.getDueWords(10).map { it.word.id })
                assertEquals(3, graph.study.observeDueCount().first())
                assertEquals(listOf(1L, 2L), graph.study.getDueWords(2).map { it.word.id })
                assertTrue(graph.study.getDueWords(0).isEmpty())
                // 恰好等于次日零点的 w4 不算到期。
                assertTrue(graph.study.getDueWords(10).none { it.word.id == 4L })
                assertTrue(graph.study.getDueWords(10).none { it.word.id == 6L })

                // 跨天时钟推进到“次日零点”（本地 2026-12-21 00:00:00）：旧的边界时刻变为今天到期。
                graph.clock.current = boundary
                val newBoundary = graph.clock.startOfNextLocalDay(boundary)
                assertEquals(boundary + INT_DAY_MS, newBoundary) // 12 月均为 24 小时日
                val dueAfterMidnight = graph.study.getDueWords(10).map { it.word.id }
                assertEquals("due after cross-day advance for $zone", listOf(1L, 2L, 3L, 4L, 5L), dueAfterMidnight)
                assertEquals(5, graph.study.observeDueCount().first())
                assertEquals(listOf(1L, 2L, 3L, 4L, 5L), graph.study.getDueWords(10).map { it.word.id })
                // 仍排除 MASTERED。
                assertTrue(graph.study.getDueWords(10).none { it.word.id == 6L })
            } finally {
                graph.close()
            }
        }
    }

    private fun stateEntity(
        wordId: Long,
        status: CardStatus,
        dueAt: Long,
        masteredBy: MasteredBy? = null,
    ): StudyStateEntity = StudyStateEntity(
        wordId = wordId,
        status = status.dbValue,
        stability = 2.0,
        difficulty = 5.0,
        dueAt = dueAt,
        lastReviewAt = dueAt - INT_DAY_MS,
        reps = 1,
        lapses = 0,
        masteredAt = if (masteredBy != null) dueAt - 1_000L else null,
        masteredBy = masteredBy?.dbValue,
    )

    // ------------------------------------------------------------------ dailyReviewLimit / 单元范围

    @Test
    fun dailyReviewLimit_truncatesBatchAndDueCount_butNotGlobalDue_andUnitRangeDoesNotFilterReview() = runBlocking {
        val boundary = g.clock.startOfNextLocalDay(g.clock.now())
        // 12 个到期词：dueAt 依次递增（w1 最早）。
        g.db.studyDao().upsertStates(
            (1L..12L).map { id ->
                stateEntity(id, CardStatus.REVIEW, dueAt = boundary - 2_000L + id * 10)
            },
        )
        g.settings.setDailyReviewLimit(10) // 下限 10
        val settings = g.settings.getSettings()
        assertEquals(10, settings.dailyReviewLimit)
        assertEquals(12, g.study.getDueWords(20).size) // 全局到期总数不受设置影响
        assertEquals(listOf(1L, 2L, 3L), g.study.getDueWords(3).map { it.word.id })
        assertEquals(10, g.study.getDueWords(settings.dailyReviewLimit).size)
        assertEquals((1L..10L).toList(), g.study.getDueWords(settings.dailyReviewLimit).map { it.word.id })
        assertEquals(10, g.study.observeDueCount().first()) // min(12, 10)
        assertEquals(10, loadReviewDueWords(g.study, settings).size)

        // 单元范围只影响新词学习，不影响全局到期复习口径（A04 实现）。
        g.books.setUnitRange(1L, UnitRange(1, 2))
        assertEquals(12, g.study.getDueWords(20).size)
        assertEquals(10, g.study.observeDueCount().first())
        assertEquals((1L..10L).toList(), loadReviewDueWords(g.study, g.settings.getSettings()).map { it.word.id })
        g.books.setUnitRange(1L, null)

        // 用复习引擎跑完第一轮 10 词（全部认识 GOOD，无验证卡）：每词只排期一次，10 条 REVIEW。
        val batch = loadReviewDueWords(g.study, settings)
        val engine = ReviewEngine(batch, g.study, g.clock)
        assertEquals(10, engine.totalWords)
        var i = 0
        while (engine.current != null) {
            i += 1
            g.clock.current += 200L
            engine.revealAndRate(Rating.GOOD)
        }
        assertEquals(10, i)
        assertTrue(engine.isComplete)
        assertEquals(10, engine.summary.reviewedCount)
        assertEquals(0, engine.summary.verifyTotal)
        val reviewLogs = g.db.reviewLogDao().getAll().filter { it.sessionType == SessionType.REVIEW.dbValue }
        assertEquals(10, reviewLogs.size)
        assertEquals((1L..10L).toList(), reviewLogs.map { it.wordId })
        assertTrue(reviewLogs.all { it.rating == Rating.GOOD.value })
        val stat = g.study.getDailyStat(g.clock.localDayString(g.clock.now()))!!
        assertEquals(10, stat.reviews)
        assertEquals(0, stat.againCount)
        assertEquals(2_000L, stat.durationMs) // 10 × 200ms

        // 超上限剩余的 2 个词仍在全局到期集合中：再次加载只得到这 2 个（新的批次）。
        assertEquals(listOf(11L, 12L), g.study.getDueWords(20).map { it.word.id })
        assertEquals(2, g.study.observeDueCount().first()) // min(2, 10)
        assertEquals(listOf(11L, 12L), loadReviewDueWords(g.study, g.settings.getSettings()).map { it.word.id })
        assertEquals(2, g.study.getDueWords(12).size) // 已复习的 10 词已排到未来，仅剩 2 词到期
    }
}
