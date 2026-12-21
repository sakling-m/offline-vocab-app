package com.personal.offlinevocab.feature.review

import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.DailyStat
import com.personal.offlinevocab.core.model.DueWord
import com.personal.offlinevocab.core.model.HomeOverview
import com.personal.offlinevocab.core.model.LearnCommitResult
import com.personal.offlinevocab.core.model.LearnOutcome
import com.personal.offlinevocab.core.model.MasteredBy
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.ReviewApplyResult
import com.personal.offlinevocab.core.model.ReviewLog
import com.personal.offlinevocab.core.model.SessionSnapshot
import com.personal.offlinevocab.core.model.SessionType
import com.personal.offlinevocab.core.model.SpellVerdict
import com.personal.offlinevocab.core.model.StudyState
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.scheduler.FsrsScheduler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.ZoneId

private const val DAY_MS = 86_400_000L
private const val ENGINE_T0 = 1797732000000L // 2026-12-20 10:00:00 +08:00

private class FakeClock(
    var current: Long = ENGINE_T0,
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai"),
) : AppClock {
    override fun now(): Long = current
    override fun zoneId(): ZoneId = zone
}

private data class ApplyCall(val wordId: Long, val rating: Rating, val durationMs: Long, val now: Long)

private data class VerifyCall(val wordId: Long, val correct: Boolean, val durationMs: Long, val now: Long)

/**
 * 复习引擎测试用可替换仓库（纯 Kotlin，无 Room/Android）：
 * 用 A05 真实 [FsrsScheduler] 产生排期结果；记录每次 applyReview / logReviewVerify / markMastered 调用；
 * 可通过 [autoGraduateThreshold] 模拟 applyReview 自动毕业，通过直接修改 [states] 模拟外部标熟。
 */
private class FakeStudyRepository(private val clock: FakeClock) : StudyRepository {
    val scheduler = FsrsScheduler(clock.zoneId())
    val states = LinkedHashMap<Long, StudyState>()
    val applyCalls = mutableListOf<ApplyCall>()
    val verifyCalls = mutableListOf<VerifyCall>()
    val markMasteredCalls = mutableListOf<Long>()
    val logs = mutableListOf<ReviewLog>()
    private var nextLogId = 1L

    /** > 0 时模拟 applyReview 后稳定性达到阈值 → MASTERED/GRADUATED（默认关闭）。 */
    var autoGraduateThreshold = 0.0

    override suspend fun getStudyState(wordId: Long): StudyState? = states[wordId]

    override suspend fun applyReview(wordId: Long, rating: Rating, durationMs: Long): ReviewApplyResult {
        val now = clock.now()
        val existing = states[wordId]
        check(existing?.status != CardStatus.MASTERED) {
            "MASTERED study state cannot be modified by applyReview (wordId=$wordId)"
        }
        val result = if (existing != null) {
            scheduler.review(existing.toCardState(), rating, now)
        } else {
            scheduler.first(wordId, rating, now)
        }
        var state = StudyState.fromCardState(result.card)
        if (autoGraduateThreshold > 0.0 && state.stability >= autoGraduateThreshold) {
            state = state.copy(
                status = CardStatus.MASTERED,
                masteredAt = now,
                masteredBy = MasteredBy.GRADUATED,
            )
        }
        states[wordId] = state
        applyCalls += ApplyCall(wordId, rating, durationMs, now)
        val log = ReviewLog(
            id = nextLogId++,
            wordId = wordId,
            sessionType = SessionType.REVIEW,
            rating = rating,
            elapsedDays = result.elapsedDays,
            scheduledDays = result.scheduledDays,
            reviewedAt = now,
        )
        logs += log
        return ReviewApplyResult(state = state, log = log)
    }

    override suspend fun logReviewVerify(wordId: Long, correct: Boolean, durationMs: Long) {
        val now = clock.now()
        verifyCalls += VerifyCall(wordId, correct, durationMs, now)
        logs += ReviewLog(
            id = nextLogId++,
            wordId = wordId,
            sessionType = SessionType.REVIEW_VERIFY,
            rating = if (correct) Rating.GOOD else Rating.AGAIN,
            elapsedDays = 0.0,
            scheduledDays = 0.0,
            reviewedAt = now,
        )
    }

    override suspend fun markMastered(wordId: Long): StudyState {
        val now = clock.now()
        markMasteredCalls += wordId
        val existing = states[wordId]
        val updated = if (existing != null) {
            if (existing.status == CardStatus.MASTERED) return existing
            existing.copy(
                status = CardStatus.MASTERED,
                masteredAt = now,
                masteredBy = MasteredBy.MANUAL,
            )
        } else {
            StudyState(
                wordId = wordId,
                status = CardStatus.MASTERED,
                stability = 0.0,
                difficulty = 5.0,
                dueAt = Long.MAX_VALUE,
                lastReviewAt = now,
                reps = 0,
                lapses = 0,
                masteredAt = now,
                masteredBy = MasteredBy.MANUAL,
            )
        }
        states[wordId] = updated
        return updated
    }

    override suspend fun resumeLearning(wordId: Long): StudyState? {
        val now = clock.now()
        val existing = states[wordId] ?: return null
        if (existing.status != CardStatus.MASTERED) return null
        val neverReviewed = existing.reps == 0 && existing.stability == 0.0
        val updated = existing.copy(
            status = CardStatus.REVIEW,
            dueAt = now,
            masteredAt = null,
            masteredBy = null,
            lastReviewAt = if (neverReviewed) now else existing.lastReviewAt,
        )
        states[wordId] = updated
        return updated
    }

    override fun observeStudyState(wordId: Long): Flow<StudyState?> = emptyFlow()
    override suspend fun getDueWords(limit: Int): List<DueWord> = emptyList()
    override fun observeDueCount(): Flow<Int> = emptyFlow()
    override suspend fun getNextNewWords(bookId: Long, limit: Int): List<Word> = emptyList()
    override suspend fun countTodayLearnedNew(): Int = 0
    override suspend fun commitLearnSession(
        bookId: Long,
        outcomes: List<LearnOutcome>,
        durationMs: Long,
        cursorPosition: Int?,
    ): LearnCommitResult = error("not used in ReviewEngineTest")
    override fun observeHomeOverview(): Flow<HomeOverview> = emptyFlow()
    override fun observeTodayStat(): Flow<DailyStat?> = emptyFlow()
    override suspend fun getDailyStat(day: String): DailyStat? = null
    override suspend fun saveSessionSnapshot(snapshot: SessionSnapshot) = Unit
    override suspend fun loadSessionSnapshot(): SessionSnapshot? = null
    override suspend fun clearSessionSnapshot() = Unit
}

private fun dueWord(
    id: Long,
    spelling: String,
    translation: String = "n. $spelling",
    status: CardStatus = CardStatus.LEARNING,
    stability: Double = 2.0,
    difficulty: Double = 5.0,
    dueAt: Long = ENGINE_T0 - 10 * 3_600_000L,
    lastReviewAt: Long = ENGINE_T0 - DAY_MS,
    reps: Int = 1,
    lapses: Int = 0,
    masteredAt: Long? = null,
    masteredBy: MasteredBy? = null,
): DueWord {
    val word = Word(id = id, spelling = spelling, phonetic = "test", translation = translation)
    val state = StudyState(
        wordId = id,
        status = status,
        stability = stability,
        difficulty = difficulty,
        dueAt = dueAt,
        lastReviewAt = lastReviewAt,
        reps = reps,
        lapses = lapses,
        masteredAt = masteredAt,
        masteredBy = masteredBy,
    )
    return DueWord(word = word, state = state)
}

/** 构造引擎并把到期词的初始状态同步进 FakeStudyRepository（模拟 A04 已存在的 study_state）。 */
private fun engineWith(
    clock: FakeClock,
    repo: FakeStudyRepository,
    vararg due: DueWord,
): ReviewEngine {
    due.forEach { repo.states[it.word.id] = it.state }
    return ReviewEngine(due.toList(), repo, clock)
}

private suspend fun ReviewEngine.rate(clock: FakeClock, rating: Rating, advanceMs: Long = 0L): RatingSubmitResult {
    revealAnswer()
    clock.current += advanceMs
    return submitRating(rating)
}

/**
 * A09 复习引擎纯 JVM 单元测试（JUnit4，无 Android/Robolectric）：
 * 四档映射、队列顺序、模糊/忘记追加验证卡且只计分一次、验证卡只记验证、标熟移除、
 * 外部 MASTERED 跳过、重复/幂等边界、每词时长传递、自动毕业计数等。
 */
class ReviewEngineTest {

    // ------------------------------------------------------------------ 映射与空队列

    @Test
    fun ratingMapping_fourChoices_matchV22LabelsAndVerifyRules() {
        assertEquals(Rating.AGAIN, ReviewRating.AGAIN.rating)
        assertEquals(Rating.HARD, ReviewRating.HARD.rating)
        assertEquals(Rating.GOOD, ReviewRating.GOOD.rating)
        assertEquals(Rating.EASY, ReviewRating.EASY.rating)
        assertEquals(listOf(1, 2, 3, 4), ReviewRating.entries.map { it.rating.value })
        assertEquals(listOf("忘记了", "模糊", "认识", "很简单"), ReviewRating.entries.map { it.label })
        assertTrue(ReviewRating.AGAIN.requiresVerify)
        assertTrue(ReviewRating.HARD.requiresVerify)
        assertFalse(ReviewRating.GOOD.requiresVerify)
        assertFalse(ReviewRating.EASY.requiresVerify)
        assertEquals(ReviewRating.EASY, ReviewRating.fromRating(Rating.EASY))
        assertTrue(ReviewRating.requiresVerify(Rating.AGAIN))
        assertTrue(ReviewRating.requiresVerify(Rating.HARD))
        assertFalse(ReviewRating.requiresVerify(Rating.GOOD))
        assertFalse(ReviewRating.requiresVerify(Rating.EASY))
        assertEquals("很简单", ReviewRating.label(Rating.EASY))
    }

    @Test
    fun emptyDueWords_completesImmediately_withZeroSummaryAndGuards() = runBlocking {
        val clock = FakeClock()
        val repo = FakeStudyRepository(clock)
        val engine = ReviewEngine(emptyList(), repo, clock)
        assertNull(engine.current)
        assertTrue(engine.isComplete)
        assertEquals(0, engine.totalWords)
        assertNull(engine.currentState)
        assertFalse(engine.revealAnswer())
        assertFalse(engine.continueAfterVerify())
        assertNull(engine.markMastered(1L))
        val summary = engine.summary
        assertEquals(0, summary.totalWords)
        assertEquals(0, summary.reviewedCount)
        assertEquals(0, summary.masteredCount)
        assertEquals(0, summary.verifyTotal)
        assertEquals(0, summary.skippedMasteredCount)
        assertTrue(summary.outcomes.isEmpty())
        assertTrue(summary.verifyOutcomes.isEmpty())
        assertTrue(summary.masteredWords.isEmpty())

        try {
            engine.submitRating(Rating.GOOD)
            fail("expected IllegalStateException on empty queue")
        } catch (_: IllegalStateException) {
        }
        try {
            engine.submitVerify("apple")
            fail("expected IllegalStateException on empty queue")
        } catch (_: IllegalStateException) {
        }
        assertTrue(repo.applyCalls.isEmpty())
        assertTrue(repo.verifyCalls.isEmpty())
        assertTrue(repo.markMasteredCalls.isEmpty())
    }

    // ------------------------------------------------------------------ 回想卡与四档评价

    @Test
    fun singleWord_hideRevealRateGood_commitsOnceWithDuration_noVerify() = runBlocking {
        val clock = FakeClock()
        val repo = FakeStudyRepository(clock)
        val engine = engineWith(clock, repo, dueWord(1, "apple"))
        val item = engine.current!!
        assertEquals(ReviewCardKind.RECALL, item.kind)
        assertEquals(1L, item.wordId)
        assertEquals("apple", item.word.spelling)
        assertFalse(engine.isAnswerRevealed)
        val before = repo.states[1L]!!

        try {
            engine.submitRating(Rating.GOOD)
            fail("expected IllegalStateException when rating before reveal")
        } catch (_: IllegalStateException) {
        }
        assertTrue(repo.applyCalls.isEmpty())

        assertTrue(engine.revealAnswer())
        assertFalse("revealAnswer must be idempotent", engine.revealAnswer())
        assertTrue(engine.isAnswerRevealed)

        clock.current = ENGINE_T0 + 1_500L
        val result = engine.submitRating(Rating.GOOD)
        assertTrue(result is RatingSubmitResult.Rated)
        val outcome = (result as RatingSubmitResult.Rated).outcome
        assertEquals(1L, outcome.wordId)
        assertEquals(Rating.GOOD, outcome.rating)
        assertEquals(1_500L, outcome.durationMs)
        assertEquals(SessionType.REVIEW, outcome.log.sessionType)
        assertEquals(Rating.GOOD, outcome.log.rating)
        assertEquals(1, repo.applyCalls.size)
        assertEquals(ApplyCall(1L, Rating.GOOD, 1_500L, ENGINE_T0 + 1_500L), repo.applyCalls.single())
        assertEquals(1, repo.logs.size)
        assertEquals(SessionType.REVIEW, repo.logs.single().sessionType)

        val after = repo.states[1L]!!
        assertEquals(CardStatus.REVIEW, after.status)
        assertEquals(after, outcome.resultState)
        assertTrue(
            "real FSRS review should update stability/difficulty",
            after.stability != before.stability || after.difficulty != before.difficulty,
        )
        assertEquals(before.reps + 1, after.reps)
        assertEquals(before.lapses, after.lapses)
        assertTrue(after.dueAt > before.dueAt)

        assertNull(engine.current)
        assertTrue(engine.isComplete)
        assertEquals(0, repo.verifyCalls.size)
        assertTrue(repo.markMasteredCalls.isEmpty())

        val summary = engine.summary
        assertEquals(1, summary.totalWords)
        assertEquals(1, summary.reviewedCount)
        assertEquals(0, summary.masteredCount)
        assertEquals(0, summary.verifyTotal)
        assertEquals(0, summary.skippedMasteredCount)
        assertEquals(1_500L, summary.durationMs)
        assertEquals(listOf(1L), summary.outcomes.map { it.wordId })
    }

    @Test
    fun fourRatings_mapToApplyReview_andQueueOrderIsRemainingRecallsThenVerifiesInAppendOrder() = runBlocking {
        val clock = FakeClock()
        val repo = FakeStudyRepository(clock)
        val engine = engineWith(
            clock,
            repo,
            dueWord(1, "apple"),
            dueWord(2, "banana"),
            dueWord(3, "cat"),
            dueWord(4, "dog"),
        )

        // 1=认识(GOOD)，2=模糊(HARD)，3=忘记了(AGAIN)，4=很简单(EASY)
        val r1 = engine.rate(clock, Rating.GOOD, advanceMs = 100)
        assertTrue(r1 is RatingSubmitResult.Rated)
        assertEquals(ReviewCardKind.RECALL, engine.current!!.kind)
        assertEquals(2L, engine.current!!.wordId)
        assertEquals(0, engine.pendingVerifyCount)

        engine.rate(clock, Rating.HARD, advanceMs = 100)
        // 剩余到期词在前：当前仍是回想卡 banana? 已评 banana，下一张是 cat 的回想卡，验证卡在队尾。
        assertEquals(ReviewCardKind.RECALL, engine.current!!.kind)
        assertEquals(3L, engine.current!!.wordId)
        assertEquals(1, engine.pendingVerifyCount)
        assertEquals(2, engine.pendingRecallCount)

        engine.rate(clock, Rating.AGAIN, advanceMs = 100)
        assertEquals(ReviewCardKind.RECALL, engine.current!!.kind)
        assertEquals(4L, engine.current!!.wordId)
        assertEquals(2, engine.pendingVerifyCount)
        assertEquals(1, engine.pendingRecallCount)

        engine.rate(clock, Rating.EASY, advanceMs = 100)
        // 全部到期词评完 → 队尾验证卡按追加顺序出现：先 banana(2)，再 cat(3)；apple/dog 不追加。
        assertEquals(
            listOf(1L to Rating.GOOD, 2L to Rating.HARD, 3L to Rating.AGAIN, 4L to Rating.EASY),
            repo.applyCalls.map { it.wordId to it.rating },
        )
        assertEquals(4, repo.applyCalls.size)
        val firstVerify = engine.current!!
        assertEquals(ReviewCardKind.VERIFY, firstVerify.kind)
        assertEquals(2L, firstVerify.wordId)
        assertEquals(1, firstVerify.verifyOrdinal)
        assertEquals(0, engine.pendingRecallCount)
        assertEquals(2, engine.pendingVerifyCount)
        assertEquals(2, engine.remainingCount)

        val v1 = engine.submitVerify("banana")
        assertTrue(v1.correct)
        assertEquals(SpellVerdict.Exact, v1.verdict)
        assertTrue(engine.continueAfterVerify())
        val secondVerify = engine.current!!
        assertEquals(ReviewCardKind.VERIFY, secondVerify.kind)
        assertEquals(3L, secondVerify.wordId)
        assertEquals(2, secondVerify.verifyOrdinal)
        val v2 = engine.submitVerify("zzzzz")
        assertFalse(v2.correct)
        assertEquals(SpellVerdict.Wrong(5), v2.verdict)
        assertTrue(engine.continueAfterVerify())
        assertNull(engine.current)
        assertTrue(engine.isComplete)

        // 验证卡只调用 logReviewVerify，绝不再调用 applyReview / 不再追加验证卡。
        assertEquals(4, repo.applyCalls.size)
        assertEquals(listOf(2L to true, 3L to false), repo.verifyCalls.map { it.wordId to it.correct })
        assertEquals(4, repo.logs.count { it.sessionType == SessionType.REVIEW })
        assertEquals(2, repo.logs.count { it.sessionType == SessionType.REVIEW_VERIFY })

        val summary = engine.summary
        assertEquals(4, summary.totalWords)
        assertEquals(4, summary.reviewedCount)
        assertEquals(0, summary.masteredCount)
        assertEquals(2, summary.verifyTotal)
        assertEquals(1, summary.verifyCorrect)
        assertEquals(1, summary.verifyWrong)
        assertEquals(listOf(1L, 2L, 3L, 4L), summary.outcomes.map { it.wordId })
        assertEquals(listOf(Rating.GOOD, Rating.HARD, Rating.AGAIN, Rating.EASY), summary.outcomes.map { it.rating })
        assertEquals(listOf(2L, 3L), summary.verifyOutcomes.map { it.wordId })
    }

    @Test
    fun goodAndEasy_neverAppendVerifyCards() = runBlocking {
        val clock = FakeClock()
        val repo = FakeStudyRepository(clock)
        val engine = engineWith(clock, repo, dueWord(1, "apple"), dueWord(2, "banana"))
        engine.rate(clock, Rating.EASY)
        assertEquals(2L, engine.current!!.wordId)
        assertEquals(ReviewCardKind.RECALL, engine.current!!.kind)
        engine.rate(clock, Rating.GOOD)
        assertNull(engine.current)
        assertTrue(engine.isComplete)
        assertEquals(0, engine.pendingVerifyCount)
        assertEquals(0, engine.totalVerifyCount)
        assertEquals(2, repo.applyCalls.size)
        assertTrue(repo.verifyCalls.isEmpty())
        assertEquals(0, engine.summary.verifyTotal)
    }

    @Test
    fun revealAnswer_guardAndResetsForNextRecallCard() = runBlocking {
        val clock = FakeClock()
        val repo = FakeStudyRepository(clock)
        val engine = engineWith(clock, repo, dueWord(1, "apple"), dueWord(2, "banana"))
        assertTrue(engine.revealAnswer())
        assertFalse(engine.revealAnswer())
        engine.submitRating(Rating.GOOD)
        val next = engine.current!!
        assertEquals(ReviewCardKind.RECALL, next.kind)
        assertEquals(2L, next.wordId)
        assertFalse(engine.isAnswerRevealed)
        try {
            engine.submitRating(Rating.GOOD)
            fail("next card must be revealed before rating")
        } catch (_: IllegalStateException) {
        }
        assertEquals(1, repo.applyCalls.size)
    }

    // ------------------------------------------------------------------ 验证卡

    @Test
    fun verifyExactCloseWrong_usesSpellJudge_logsOnlyVerifyWithDuration_stateUnchanged() = runBlocking {
        val clock = FakeClock()
        val repo = FakeStudyRepository(clock)
        val engine = engineWith(
            clock,
            repo,
            dueWord(1, "apple"),
            dueWord(2, "banana"),
            dueWord(3, "dog"),
        )
        // 令三词都追加验证卡：apple=模糊，banana=模糊，dog=忘记了。
        engine.rate(clock, Rating.HARD, advanceMs = 100)
        engine.rate(clock, Rating.HARD, advanceMs = 100)
        engine.rate(clock, Rating.AGAIN, advanceMs = 100)
        assertEquals(3, repo.applyCalls.size)
        val statesAfterRating = repo.states.toMap()

        // 验证 1：apple 输入 appl → Close(1)，长度 5 容错 1 → 算对。
        val verify1 = engine.current!!
        assertEquals(ReviewCardKind.VERIFY, verify1.kind)
        assertEquals(1L, verify1.wordId)
        clock.current += 600
        val outcome1 = engine.submitVerify("appl")
        assertEquals(SpellVerdict.Close(1), outcome1.verdict)
        assertTrue(outcome1.correct)
        assertEquals(600L, outcome1.durationMs)
        assertEquals(VerifyCall(1L, true, 600L, clock.current), repo.verifyCalls.last())
        // 提交后停留在验证卡展示反馈，不自动推进；不改状态。
        assertEquals(ReviewCardKind.VERIFY, engine.current!!.kind)
        assertEquals(1L, engine.current!!.wordId)
        val fb1 = engine.verifyFeedbackOrNull!!
        assertEquals("apple", fb1.spelling)
        assertEquals("appl", fb1.input)
        assertEquals(SpellVerdict.Close(1), fb1.verdict)
        assertTrue(fb1.correct)
        assertEquals(statesAfterRating, repo.states)
        assertTrue(engine.continueAfterVerify())
        assertEquals(2L, engine.current!!.wordId)

        // 验证 2：banana 输入 zzz… → Wrong；长度 6 容错 1，编辑距离远超。
        clock.current += 450
        val outcome2 = engine.submitVerify("zzzzz")
        assertTrue(outcome2.verdict is SpellVerdict.Wrong)
        assertFalse(outcome2.correct)
        assertEquals(450L, outcome2.durationMs)
        assertEquals(VerifyCall(2L, false, 450L, clock.current), repo.verifyCalls.last())
        assertTrue(engine.continueAfterVerify())
        assertEquals(3L, engine.current!!.wordId)

        // 验证 3：dog 输入 dog → Exact 算对（长度 3 不容错）。
        val outcome3 = engine.submitVerify("dog")
        assertEquals(SpellVerdict.Exact, outcome3.verdict)
        assertTrue(outcome3.correct)
        assertTrue(engine.continueAfterVerify())
        assertNull(engine.current)
        assertTrue(engine.isComplete)

        // 验证卡绝不修改 study_state / 不追加写入 / 不再调用 applyReview。
        assertEquals(statesAfterRating, repo.states)
        assertEquals(3, repo.applyCalls.size)
        assertEquals(3, repo.verifyCalls.size)
        assertEquals(3, repo.logs.count { it.sessionType == SessionType.REVIEW })
        assertEquals(3, repo.logs.count { it.sessionType == SessionType.REVIEW_VERIFY })
        assertTrue(repo.logs.filter { it.sessionType == SessionType.REVIEW_VERIFY }.all {
            it.elapsedDays == 0.0 && it.scheduledDays == 0.0
        })
        assertEquals(listOf(Rating.GOOD, Rating.AGAIN, Rating.GOOD), repo.logs.filter { it.sessionType == SessionType.REVIEW_VERIFY }.map { it.rating })
        val summary = engine.summary
        assertEquals(3, summary.verifyTotal)
        assertEquals(2, summary.verifyCorrect)
        assertEquals(1, summary.verifyWrong)
        assertEquals(0, engine.pendingVerifyCount)
        assertEquals(3, summary.reviewedCount)
    }

    @Test
    fun verifyRepeatSubmit_isIdempotent_andDoesNotDuplicateLog() = runBlocking {
        val clock = FakeClock()
        val repo = FakeStudyRepository(clock)
        val engine = engineWith(clock, repo, dueWord(1, "apple"))
        engine.rate(clock, Rating.HARD)
        assertEquals(ReviewCardKind.VERIFY, engine.current!!.kind)
        val first = engine.submitVerify("appl")
        assertEquals(1, repo.verifyCalls.size)
        val second = engine.submitVerify("wrong")
        assertEquals(first, second)
        assertEquals(1, repo.verifyCalls.size)
        assertEquals(1, engine.verifyTotal)
        assertEquals(1, engine.totalVerifyCount)
        assertTrue(engine.continueAfterVerify())
        assertFalse(engine.continueAfterVerify())
        assertNull(engine.current)
        assertEquals(1, repo.applyCalls.size)
        assertEquals(1, repo.verifyCalls.size)
    }

    @Test
    fun phaseGuards_rejectWrongCardAndBlankInput() = runBlocking {
        val clock = FakeClock()
        val repo = FakeStudyRepository(clock)
        val single = engineWith(clock, repo, dueWord(1, "apple"))
        try {
            single.submitVerify("apple")
            fail("submitVerify must reject a recall card")
        } catch (_: IllegalStateException) {
        }
        assertTrue(repo.verifyCalls.isEmpty())
        assertFalse(single.continueAfterVerify())

        single.rate(clock, Rating.AGAIN)
        assertEquals(ReviewCardKind.VERIFY, single.current!!.kind)
        assertFalse(single.revealAnswer())
        try {
            single.submitRating(Rating.GOOD)
            fail("submitRating must reject a verification card")
        } catch (_: IllegalStateException) {
        }
        assertEquals(1, repo.applyCalls.size)

        try {
            single.submitVerify("   ")
            fail("blank spelling must be rejected")
        } catch (_: IllegalArgumentException) {
        }
        assertTrue(repo.verifyCalls.isEmpty())
        assertNull(single.verifyFeedbackOrNull)
    }

    // ------------------------------------------------------------------ 重复 / 幂等安全边界

    @Test
    fun doubleRating_neverScoresSameWordTwice() = runBlocking {
        val clock = FakeClock()
        val repo = FakeStudyRepository(clock)
        val engine = engineWith(clock, repo, dueWord(1, "apple"), dueWord(2, "banana"))
        engine.rate(clock, Rating.GOOD)
        assertEquals(1, repo.applyCalls.size)
        // 第二次提交：下一张回想卡尚未显示答案 → 拒绝，不会给 next word 计分。
        try {
            engine.submitRating(Rating.GOOD)
            fail("expected IllegalStateException")
        } catch (_: IllegalStateException) {
        }
        assertEquals(1, repo.applyCalls.size)
        assertEquals(1L, repo.applyCalls.single().wordId)

        engine.rate(clock, Rating.GOOD)
        assertTrue(engine.isComplete)
        assertEquals(2, repo.applyCalls.size)
        try {
            engine.submitRating(Rating.GOOD)
            fail("expected IllegalStateException after complete")
        } catch (_: IllegalStateException) {
        }
        assertEquals(2, repo.applyCalls.size)
        assertEquals(listOf(1L, 2L), repo.applyCalls.map { it.wordId })
    }

    @Test
    fun duplicateWordIdsInInput_areDeduplicated_firstWinsAndRatedOnce() = runBlocking {
        val clock = FakeClock()
        val repo = FakeStudyRepository(clock)
        val first = dueWord(1, "apple", dueAt = ENGINE_T0 - 20 * 3_600_000L)
        val duplicate = dueWord(1, "apple", dueAt = ENGINE_T0 - 10 * 3_600_000L)
        val other = dueWord(2, "banana")
        val engine = engineWith(clock, repo, first, duplicate, other)
        assertEquals(2, engine.totalWords)
        assertEquals(1, engine.duplicateIgnoredCount)
        assertEquals(1L, engine.current!!.wordId)
        assertEquals(first.state.dueAt, engine.current!!.dueWord.state.dueAt)
        engine.rate(clock, Rating.GOOD)
        assertEquals(2L, engine.current!!.wordId)
        engine.rate(clock, Rating.GOOD)
        assertNull(engine.current)
        assertEquals(listOf(1L, 2L), repo.applyCalls.map { it.wordId })
        assertEquals(2, engine.summary.reviewedCount)
        assertEquals(2, engine.summary.totalWords)
        assertEquals(1, engine.summary.duplicateIgnoredCount)
    }

    // ------------------------------------------------------------------ 标熟

    @Test
    fun markMasteredOnCurrentRecall_removesWordWithoutApplyReview_andCountsMastered() = runBlocking {
        val clock = FakeClock()
        val repo = FakeStudyRepository(clock)
        val engine = engineWith(clock, repo, dueWord(1, "apple"), dueWord(2, "banana"))
        assertEquals(1L, engine.current!!.wordId)
        val mastered = engine.markMastered(1L)!!
        assertEquals("apple", mastered.word.spelling)
        assertEquals(CardStatus.MASTERED, mastered.state.status)
        assertEquals(MasteredBy.MANUAL, mastered.state.masteredBy)
        assertEquals(MasteredBy.MANUAL, mastered.source)
        assertEquals(listOf(1L), repo.markMasteredCalls)
        assertTrue(repo.applyCalls.isEmpty())
        assertEquals(2L, engine.current!!.wordId)
        assertEquals(ReviewCardKind.RECALL, engine.current!!.kind)

        engine.rate(clock, Rating.GOOD)
        assertTrue(engine.isComplete)
        assertEquals(listOf(2L), repo.applyCalls.map { it.wordId })
        val summary = engine.summary
        assertEquals(2, summary.totalWords)
        assertEquals(1, summary.reviewedCount)
        assertEquals(1, summary.masteredCount)
        assertEquals(1, summary.manualMasteredCount)
        assertEquals(0, summary.graduatedCount)
        assertEquals(listOf(2L), summary.outcomes.map { it.wordId })
        assertEquals(1, summary.masteredWords.size)
        assertEquals("apple", summary.masteredWords.single().word.spelling)
        assertEquals(MasteredBy.MANUAL, summary.masteredWords.single().source)
    }

    @Test
    fun markMasteredOnVerifyCard_removesPendingVerify_noVerifyLogged() = runBlocking {
        val clock = FakeClock()
        val repo = FakeStudyRepository(clock)
        val engine = engineWith(clock, repo, dueWord(1, "apple"))
        engine.rate(clock, Rating.AGAIN)
        assertEquals(ReviewCardKind.VERIFY, engine.current!!.kind)
        assertEquals(1L, engine.current!!.wordId)
        assertTrue(repo.applyCalls.size == 1)

        val mastered = engine.markMastered(1L)!!
        assertEquals(MasteredBy.MANUAL, mastered.source)
        assertNull(engine.current)
        assertTrue(engine.isComplete)
        assertTrue(repo.verifyCalls.isEmpty())
        assertEquals(1, repo.applyCalls.size) // 已评分的 AGAIN 立即生效，不回滚
        val summary = engine.summary
        assertEquals(1, summary.reviewedCount)
        assertEquals(1, summary.masteredCount)
        assertEquals(1, summary.manualMasteredCount)
        assertEquals(0, summary.verifyTotal)
        assertEquals(0, engine.totalVerifyCount)
        assertEquals(0, engine.pendingVerifyCount)
        assertFalse(engine.continueAfterVerify())
        assertEquals(CardStatus.MASTERED, repo.states[1L]!!.status)
    }

    @Test
    fun markMasteredOnQueuedWord_removesItsRecallAndKeepsOtherPendingVerify() = runBlocking {
        val clock = FakeClock()
        val repo = FakeStudyRepository(clock)
        val engine = engineWith(clock, repo, dueWord(1, "apple"), dueWord(2, "banana"))
        engine.rate(clock, Rating.HARD) // queue: [banana recall, verify apple]
        assertEquals(ReviewCardKind.RECALL, engine.current!!.kind)
        assertEquals(2L, engine.current!!.wordId)
        assertEquals(1, engine.pendingVerifyCount)

        val mastered = engine.markMastered(2L)!!
        assertEquals(2L, mastered.word.id)
        assertEquals(ReviewCardKind.VERIFY, engine.current!!.kind)
        assertEquals(1L, engine.current!!.wordId)
        assertEquals(1, engine.pendingVerifyCount)
        assertEquals(0, engine.pendingRecallCount)
        assertEquals(1, repo.applyCalls.size)

        val v = engine.submitVerify("apple")
        assertTrue(v.correct)
        assertTrue(engine.continueAfterVerify())
        assertNull(engine.current)
        val summary = engine.summary
        assertEquals(1, summary.reviewedCount)
        assertEquals(1, summary.masteredCount)
        assertEquals(1, summary.manualMasteredCount)
        assertEquals(1, summary.verifyTotal)
        assertEquals(1, summary.verifyCorrect)
        assertEquals(listOf(2L), summary.masteredWords.map { it.word.id })
    }

    @Test
    fun markMastered_unknownOrAlreadyRemovedWord_returnsNullWithoutRepoCall() = runBlocking {
        val clock = FakeClock()
        val repo = FakeStudyRepository(clock)
        val engine = engineWith(clock, repo, dueWord(1, "apple"))
        assertNull(engine.markMastered(999L))
        assertTrue(repo.markMasteredCalls.isEmpty())
        assertEquals(1L, engine.current!!.wordId)

        engine.rate(clock, Rating.GOOD)
        assertNull(engine.current)
        assertNull(engine.markMastered(1L))
        assertTrue(repo.markMasteredCalls.isEmpty())
        assertEquals(0, engine.summary.masteredCount)
    }

    // ------------------------------------------------------------------ 外部 MASTERED / 初始过滤

    @Test
    fun initialMasteredDueWord_isFilteredNeverRated_andCountedSkipped() = runBlocking {
        val clock = FakeClock()
        val repo = FakeStudyRepository(clock)
        val masteredState = dueWord(
            id = 2,
            spelling = "banana",
            status = CardStatus.MASTERED,
            masteredAt = ENGINE_T0 - 1000,
            masteredBy = MasteredBy.MANUAL,
        )
        val engine = engineWith(clock, repo, dueWord(1, "apple"), masteredState)
        assertEquals(1, engine.totalWords)
        assertEquals(1, engine.skippedMasteredCount)
        assertEquals(1L, engine.current!!.wordId)
        engine.rate(clock, Rating.GOOD)
        assertNull(engine.current)
        assertEquals(listOf(1L), repo.applyCalls.map { it.wordId })
        assertEquals(0, repo.verifyCalls.size)
        val summary = engine.summary
        assertEquals(1, summary.totalWords)
        assertEquals(1, summary.reviewedCount)
        assertEquals(1, summary.skippedMasteredCount)
    }

    @Test
    fun allDueWordsAlreadyMastered_completesImmediately() = runBlocking {
        val clock = FakeClock()
        val repo = FakeStudyRepository(clock)
        val engine = engineWith(
            clock,
            repo,
            dueWord(1, "apple", status = CardStatus.MASTERED, masteredAt = ENGINE_T0, masteredBy = MasteredBy.MANUAL),
            dueWord(2, "banana", status = CardStatus.MASTERED, masteredAt = ENGINE_T0, masteredBy = MasteredBy.GRADUATED),
        )
        assertTrue(engine.isComplete)
        assertNull(engine.current)
        assertEquals(0, engine.totalWords)
        assertEquals(2, engine.skippedMasteredCount)
        assertEquals(2, engine.summary.skippedMasteredCount)
        assertEquals(0, engine.summary.reviewedCount)
        assertTrue(repo.applyCalls.isEmpty())
    }

    @Test
    fun externalMasteredBeforeRating_isSkippedWithoutApplyReview() = runBlocking {
        val clock = FakeClock()
        val repo = FakeStudyRepository(clock)
        val engine = engineWith(clock, repo, dueWord(1, "apple"), dueWord(2, "banana"))
        engine.rate(clock, Rating.GOOD)
        assertEquals(2L, engine.current!!.wordId)
        // 在 banana 展示后、评价前被外部（例如 A10 详情页）标熟。
        val mastered = repo.markMastered(2L)
        assertEquals(CardStatus.MASTERED, mastered.status)
        repo.markMasteredCalls.clear()

        val result = engine.rate(clock, Rating.AGAIN)
        assertTrue(result is RatingSubmitResult.SkippedMastered)
        val skipped = result as RatingSubmitResult.SkippedMastered
        assertEquals(2L, skipped.wordId)
        assertEquals(CardStatus.MASTERED, skipped.state.status)
        assertEquals(listOf(1L), repo.applyCalls.map { it.wordId })
        assertTrue(repo.verifyCalls.isEmpty())
        assertNull(engine.current)
        assertTrue(engine.isComplete)
        assertEquals(1, engine.skippedMasteredCount)
        val summary = engine.summary
        assertEquals(2, summary.totalWords)
        assertEquals(1, summary.reviewedCount)
        assertEquals(1, summary.skippedMasteredCount)
        assertEquals(0, summary.verifyTotal)
        assertEquals(CardStatus.MASTERED, repo.states[2L]!!.status)
    }

    @Test
    fun skipMasteredWord_removesQueuedRecallAndPendingVerify_butNotDoubleCounts() = runBlocking {
        val clock = FakeClock()
        val repo = FakeStudyRepository(clock)
        val engine = engineWith(clock, repo, dueWord(1, "apple"), dueWord(2, "banana"), dueWord(3, "cat"))
        engine.rate(clock, Rating.HARD) // queue: [banana recall, cat recall, verify apple]
        val masteredApple = repo.markMastered(1L)
        assertEquals(ReviewCardKind.RECALL, engine.current!!.kind)
        assertEquals(2L, engine.current!!.wordId)
        assertTrue(engine.skipMasteredWord(1L, masteredApple))
        // 未完成的 apple 验证卡被移除；重复 skip 不重复计数。
        assertFalse(engine.skipMasteredWord(1L, masteredApple))
        assertEquals(0, engine.pendingVerifyCount)
        assertEquals(2, engine.pendingRecallCount)
        assertEquals(1, engine.skippedMasteredCount)

        // 跳过排在后面的 cat（队列中第二张回想卡）。
        val masteredCat = repo.markMastered(3L)
        assertTrue(engine.skipMasteredWord(3L, masteredCat))
        assertEquals(1, engine.pendingRecallCount)
        assertEquals(2, engine.skippedMasteredCount)

        engine.rate(clock, Rating.GOOD)
        assertNull(engine.current)
        assertEquals(listOf(1L, 2L), repo.applyCalls.map { it.wordId })
        val summary = engine.summary
        assertEquals(3, summary.totalWords)
        assertEquals(2, summary.reviewedCount)
        assertEquals(2, summary.skippedMasteredCount)
        assertEquals(0, summary.verifyTotal)
    }

    // ------------------------------------------------------------------ 时长 / 自动毕业

    @Test
    fun perWordDuration_isPassedToApplyReviewAndVerify_andSummaryDurationIsSessionSpan() = runBlocking {
        val clock = FakeClock()
        val repo = FakeStudyRepository(clock)
        val engine = engineWith(clock, repo, dueWord(1, "apple"), dueWord(2, "banana"))
        // apple 展示期间 1200ms 后评价 GOOD。
        clock.current = ENGINE_T0 + 1_200L
        engine.rate(clock, Rating.GOOD, advanceMs = 0L)
        // banana 在 T0+1200 展示，2300ms 后评价 HARD（追加验证卡）。
        clock.current = ENGINE_T0 + 1_200L + 2_300L
        engine.rate(clock, Rating.HARD, advanceMs = 0L)
        // 验证卡 banana 在 T0+3500 展示，450ms 后提交 Close。
        clock.current += 450L
        val verify = engine.submitVerify("banan")
        assertTrue(verify.correct)
        assertEquals(SpellVerdict.Close(1), verify.verdict)
        assertTrue(engine.continueAfterVerify())
        clock.current += 50L

        assertEquals(
            listOf(
                ApplyCall(1L, Rating.GOOD, 1_200L, ENGINE_T0 + 1_200L),
                ApplyCall(2L, Rating.HARD, 2_300L, ENGINE_T0 + 3_500L),
            ),
            repo.applyCalls,
        )
        assertEquals(
            listOf(VerifyCall(2L, true, 450L, ENGINE_T0 + 3_950L)),
            repo.verifyCalls,
        )
        val summary = engine.summary
        assertEquals(4_000L, summary.durationMs)
        assertEquals(listOf(1_200L, 2_300L), summary.outcomes.map { it.durationMs })
        assertEquals(450L, summary.verifyOutcomes.single().durationMs)
    }

    @Test
    fun autoGraduatedByApplyReview_countedAsGraduated_noVerifyAppended() = runBlocking {
        val clock = FakeClock()
        val repo = FakeStudyRepository(clock)
        repo.autoGraduateThreshold = 0.001
        val engine = engineWith(clock, repo, dueWord(1, "apple", stability = 5.0))
        val result = engine.rate(clock, Rating.HARD)
        assertTrue(result is RatingSubmitResult.Rated)
        val outcome = (result as RatingSubmitResult.Rated).outcome
        assertEquals(CardStatus.MASTERED, outcome.resultState.status)
        assertEquals(MasteredBy.GRADUATED, outcome.resultState.masteredBy)
        assertNull(engine.current)
        assertTrue(engine.isComplete)
        assertEquals(0, engine.pendingVerifyCount)
        assertEquals(0, engine.totalVerifyCount)
        val summary = engine.summary
        assertEquals(1, summary.reviewedCount)
        assertEquals(1, summary.masteredCount)
        assertEquals(0, summary.manualMasteredCount)
        assertEquals(1, summary.graduatedCount)
        assertEquals(0, summary.verifyTotal)
        assertEquals(MasteredBy.GRADUATED, summary.masteredWords.single().source)
        assertEquals(1, repo.applyCalls.size)
        assertTrue(repo.verifyCalls.isEmpty())
    }
}
