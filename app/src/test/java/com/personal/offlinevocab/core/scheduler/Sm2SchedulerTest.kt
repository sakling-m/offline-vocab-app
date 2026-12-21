package com.personal.offlinevocab.core.scheduler

import com.personal.offlinevocab.core.model.CardState
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.Rating
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class Sm2SchedulerTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val scheduler = Sm2Scheduler(zone)
    private val dayMs = 86_400_000L
    private val day0 = 1_797_732_000_000L // 2026-12-20 10:00 +08:00

    @Test
    fun easeFactorFormula_matchesSuperMemo2WithLowerBound() {
        assertEquals(2.6, Sm2Scheduler.updateEaseFactor(2.5, 5), 1e-12) // q=5: +0.1
        assertEquals(2.5, Sm2Scheduler.updateEaseFactor(2.5, 4), 1e-12) // q=4: +0.0
        assertEquals(2.36, Sm2Scheduler.updateEaseFactor(2.5, 3), 1e-12) // q=3: -0.14
        assertEquals(1.96, Sm2Scheduler.updateEaseFactor(2.5, 1), 1e-12) // q=1: -0.54
        assertEquals(1.3, Sm2Scheduler.updateEaseFactor(1.3, 1), 1e-12) // 下限 1.3
        assertEquals(1.3, Sm2Scheduler.updateEaseFactor(1.5, 1), 1e-12)
        assertEquals(1, Sm2Scheduler.quality(Rating.AGAIN))
        assertEquals(3, Sm2Scheduler.quality(Rating.HARD))
        assertEquals(4, Sm2Scheduler.quality(Rating.GOOD))
        assertEquals(5, Sm2Scheduler.quality(Rating.EASY))
    }

    @Test
    fun first_passAndFail() {
        val good = scheduler.first(1, Rating.GOOD, day0)
        assertEquals(CardStatus.LEARNING, good.card.status)
        assertEquals(1.0, good.scheduledDays, 0.0)
        assertEquals(1.0, good.card.stability, 0.0)
        assertEquals(2.5, good.card.difficulty, 1e-12)
        assertEquals(1, good.card.reps)
        assertEquals(0, good.card.lapses)
        assertEquals(day0 - 10 * 3_600_000L + dayMs, good.card.dueAt) // 次日本地零点
        assertEquals(0.0, good.elapsedDays, 0.0)

        val again = scheduler.first(2, Rating.AGAIN, day0)
        assertEquals(CardStatus.RELEARNING, again.card.status)
        assertEquals(1.0, again.scheduledDays, 0.0)
        assertEquals(1.96, again.card.difficulty, 1e-12)
        assertEquals(0, again.card.reps)
        assertEquals(1, again.card.lapses)
        assertEquals(day0 - 10 * 3_600_000L + dayMs, again.card.dueAt)

        val easy = scheduler.first(3, Rating.EASY, day0)
        assertEquals(2.6, easy.card.difficulty, 1e-12)
        assertEquals(1.0, easy.scheduledDays, 0.0)
    }

    @Test
    fun intervalsProgression_1Then6ThenMultiplyByEaseFactor() {
        val first = scheduler.first(1, Rating.GOOD, day0).card // reps=1, interval=1, ef=2.5
        val now1 = day0 + dayMs
        val second = scheduler.review(first, Rating.GOOD, now1) // reps=2 → 6 天
        assertEquals(2, second.card.reps)
        assertEquals(6.0, second.scheduledDays, 0.0)
        assertEquals(6.0, second.card.stability, 0.0)
        assertEquals(2.5, second.card.difficulty, 1e-12)
        assertEquals(CardStatus.REVIEW, second.card.status)
        assertEquals(1.0, second.elapsedDays, 0.0)

        val now2 = now1 + 6 * dayMs
        val third = scheduler.review(second.card, Rating.GOOD, now2) // reps=3 → 6 * 2.5 = 15 天
        assertEquals(3, third.card.reps)
        assertEquals(15.0, third.scheduledDays, 1e-12)
        assertEquals(6.0, third.elapsedDays, 0.0)
        val expectedDue = java.time.Instant.ofEpochMilli(now2).atZone(zone).toLocalDate()
            .plusDays(15).atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals(expectedDue, third.card.dueAt)

        val fourth = scheduler.review(third.card, Rating.EASY, now2 + 15 * dayMs) // reps=4 → 15 * 2.5 = 37.5 → 38 天
        assertEquals(4, fourth.card.reps)
        assertEquals(37.5, fourth.scheduledDays, 1e-12)
        assertEquals(2.6, fourth.card.difficulty, 1e-12)
        val due4 = java.time.Instant.ofEpochMilli(now2 + 15 * dayMs).atZone(zone).toLocalDate()
            .plusDays(38).atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals(due4, fourth.card.dueAt)
    }

    @Test
    fun lapse_resetsRepsToOneDayAndKeepsEaseFactorLowerBound() {
        val state = CardState(
            wordId = 5,
            status = CardStatus.REVIEW,
            stability = 15.0,
            difficulty = 2.5,
            dueAt = day0,
            lastReviewAt = day0 - 15 * dayMs,
            reps = 3,
            lapses = 1,
        )
        val lapsed = scheduler.review(state, Rating.AGAIN, day0)
        assertEquals(CardStatus.RELEARNING, lapsed.card.status)
        assertEquals(0, lapsed.card.reps)
        assertEquals(2, lapsed.card.lapses)
        assertEquals(1.0, lapsed.scheduledDays, 0.0)
        assertEquals(1.96, lapsed.card.difficulty, 1e-12)
        assertEquals(day0 - 10 * 3_600_000L + dayMs, lapsed.card.dueAt)
        assertEquals(15.0, lapsed.elapsedDays, 0.0)

        // 重来后再次通过：第 1 次 1 天、第 2 次 6 天、第 3 次 6*1.96=11.76 天
        val pass1 = scheduler.review(lapsed.card, Rating.GOOD, day0 + dayMs)
        assertEquals(1, pass1.card.reps)
        assertEquals(1.0, pass1.scheduledDays, 0.0)
        assertEquals(1.96, pass1.card.difficulty, 1e-12)
        val pass2 = scheduler.review(pass1.card, Rating.GOOD, day0 + 2 * dayMs)
        assertEquals(2, pass2.card.reps)
        assertEquals(6.0, pass2.scheduledDays, 0.0)
        val t3 = day0 + 8 * dayMs
        val pass3 = scheduler.review(pass2.card, Rating.GOOD, t3)
        assertEquals(3, pass3.card.reps)
        assertEquals(11.76, pass3.scheduledDays, 1e-9)
        val due3 = java.time.Instant.ofEpochMilli(t3).atZone(zone).toLocalDate()
            .plusDays(12).atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals(due3, pass3.card.dueAt)
    }

    @Test
    fun ratingMonotonicity_againEarlierOrEqualThanPassingRatings() {
        val state = CardState(
            wordId = 9,
            status = CardStatus.REVIEW,
            stability = 6.0,
            difficulty = 2.5,
            dueAt = day0,
            lastReviewAt = day0 - 6 * dayMs,
            reps = 2,
            lapses = 0,
        )
        val again = scheduler.review(state, Rating.AGAIN, day0)
        val hard = scheduler.review(state, Rating.HARD, day0)
        val good = scheduler.review(state, Rating.GOOD, day0)
        val easy = scheduler.review(state, Rating.EASY, day0)
        assertTrue(again.card.dueAt < hard.card.dueAt)
        assertTrue(hard.card.dueAt == good.card.dueAt)
        assertTrue(good.card.dueAt == easy.card.dueAt)
        // 同一间隔下 EF/难度仍体现 EASY > GOOD > HARD
        assertTrue(easy.card.difficulty > good.card.difficulty)
        assertTrue(good.card.difficulty > hard.card.difficulty)
        assertTrue(hard.card.difficulty > again.card.difficulty)
    }
}
