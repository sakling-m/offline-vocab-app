package com.personal.offlinevocab.core.practice

import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.DailyStat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class DailyPlannerTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = 1_797_732_000_000L // 2026-12-20 10:00 +08:00
    private val clock = object : AppClock {
        override fun now(): Long = now
        override fun zoneId(): ZoneId = zone
    }
    private val settings = AppSettings(dailyNew = 20, dailyReviewLimit = 200)
    private val nextNew = (1L..25L).toList()
    private val due = (101L..350L).toList() // 250 个

    @Test
    fun freshDay_takesDailyNewAndCapsReviewsAtLimit() {
        val plan = DailyPlanner.plan(clock, now, settings, null, nextNew, due)
        assertEquals("2026-12-20", plan.day)
        assertEquals((1L..20L).toList(), plan.newWordIds)
        assertEquals(20, plan.remainingNewQuota)
        assertEquals(200, plan.reviewWordIds.size)
        assertEquals(101L, plan.reviewWordIds.first())
        assertEquals(300L, plan.reviewWordIds.last())
        assertEquals(250, plan.dueCount)
        assertEquals(20, plan.dailyNewTarget)
        assertEquals(200, plan.dailyReviewLimit)
        assertEquals(0, plan.todayNewLearned)
        assertFalse(plan.newTargetReached)
        assertFalse(plan.extraNewApplied)
        assertTrue(plan.hasNewWords && plan.hasReviewWords)
    }

    @Test
    fun partialDay_subtractsTodayLearnedNewFromQuota() {
        val stat = DailyStat(day = "2026-12-20", newLearned = 15)
        val plan = DailyPlanner.plan(clock, now, settings, stat, nextNew, due.take(3))
        assertEquals(5, plan.remainingNewQuota)
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), plan.newWordIds)
        assertEquals(15, plan.todayNewLearned)
        assertFalse(plan.newTargetReached)
        assertEquals(listOf(101L, 102L, 103L), plan.reviewWordIds)
        assertEquals(3, plan.dueCount)
    }

    @Test
    fun targetReached_buttonDoneAndLongPressAllowsExtraNew() {
        val stat = DailyStat(day = "2026-12-20", newLearned = 20)
        val normal = DailyPlanner.plan(clock, now, settings, stat, nextNew, emptyList())
        assertTrue(normal.newTargetReached)
        assertEquals(0, normal.remainingNewQuota)
        assertTrue(normal.newWordIds.isEmpty())
        assertFalse(normal.extraNewApplied)
        assertFalse(normal.hasNewWords)

        val extra = DailyPlanner.plan(clock, now, settings, stat, nextNew, emptyList(), allowExtraNew = true)
        assertTrue(extra.newTargetReached)
        assertTrue(extra.extraNewApplied)
        assertEquals(20, extra.remainingNewQuota)
        assertEquals((1L..20L).toList(), extra.newWordIds)

        // 已超额（例如之前长按加学过）：长按再放开 20 个
        val over = DailyPlanner.plan(clock, now, settings, DailyStat(day = "2026-12-20", newLearned = 25), nextNew, emptyList(), allowExtraNew = true)
        assertEquals(20, over.remainingNewQuota)
        assertEquals((1L..20L).toList(), over.newWordIds)
        val overNormal = DailyPlanner.plan(clock, now, settings, DailyStat(day = "2026-12-20", newLearned = 25), nextNew, emptyList())
        assertEquals(0, overNormal.remainingNewQuota)
        assertTrue(overNormal.newWordIds.isEmpty())
    }

    @Test
    fun allowExtraNewOnlyAppliesWhenTargetReached() {
        val stat = DailyStat(day = "2026-12-20", newLearned = 15)
        val plan = DailyPlanner.plan(clock, now, settings, stat, nextNew, emptyList(), allowExtraNew = true)
        assertFalse(plan.newTargetReached)
        assertFalse(plan.extraNewApplied)
        assertEquals(5, plan.remainingNewQuota)
        assertEquals(5, plan.newWordIds.size)
    }

    @Test
    fun remainingBookWordsLimitNewWordsAndCustomSettingsApply() {
        val custom = AppSettings(dailyNew = 5, dailyReviewLimit = 10)
        val plan = DailyPlanner.plan(clock, now, custom, null, listOf(7L, 8L, 9L), (1L..30L).toList())
        assertEquals(listOf(7L, 8L, 9L), plan.newWordIds) // 词书只剩 3 个
        assertEquals(5, plan.remainingNewQuota)
        assertEquals((1L..10L).toList(), plan.reviewWordIds)
        assertEquals(30, plan.dueCount)
        assertEquals(10, plan.dailyReviewLimit)
        assertEquals(5, plan.dailyNewTarget)
    }

    @Test
    fun orderOfInputsIsPreservedAndClockDayBoundaryRespected() {
        // 本地 2026-12-20 23:59:59 仍算 20 日；跨到 21 日 00:00:00 后 day 变化
        val late = 1_797_782_399_000L
        val planLate = DailyPlanner.plan(clock, late, settings, DailyStat(day = "2026-12-21", newLearned = 0), listOf(9L, 3L, 5L), listOf(8L, 2L))
        assertEquals("2026-12-20", planLate.day)
        assertEquals(listOf(9L, 3L, 5L), planLate.newWordIds)
        assertEquals(listOf(8L, 2L), planLate.reviewWordIds)

        val nextDay = 1_797_782_400_000L
        val planNext = DailyPlanner.plan(clock, nextDay, settings, null, emptyList(), emptyList())
        assertEquals("2026-12-21", planNext.day)
        assertFalse(planNext.hasNewWords)
        assertFalse(planNext.hasReviewWords)
    }
}
