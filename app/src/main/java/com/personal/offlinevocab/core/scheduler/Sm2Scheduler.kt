package com.personal.offlinevocab.core.scheduler

import com.personal.offlinevocab.core.model.CardState
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.SchedulingResult
import java.time.Instant
import java.time.ZoneId
import kotlin.math.ceil

/**
 * SM-2 降级排期（蓝图 §7.6，仅在 FSRS 移植受阻时通过 AppContainer 切换启用，其余代码不动）。
 *
 * 字段映射（复用 study_state 列）：`stability` = 当前间隔（天），`difficulty` = 难度系数 EF（初始 2.5，下限 1.3）。
 * 评分 q：不认识(AGAIN)=1、模糊(HARD)=3、认识(GOOD)=4、很简单(EASY)=5。
 * 间隔：I(1)=1 天、I(2)=6 天、I(n)=I(n-1)*EF；EF' = EF + (0.1 - (5-q)*(0.08 + (5-q)*0.02))，下限 1.3。
 * q < 3：reps 归零（lapses+1），次日重来（间隔 1 天）；否则 reps+1，前两次 1/6 天，其后按 EF 递增。
 * dueAt 规则同 v2.2：startOfLocalDay(now + ceil(intervalDays) 天)。
 */
class Sm2Scheduler(private val zoneId: ZoneId = ZoneId.systemDefault()) : Scheduler {

    override fun first(wordId: Long, rating: Rating, now: Long): SchedulingResult {
        val q = quality(rating)
        val ef = updateEaseFactor(INITIAL_EF, q)
        return if (q < 3) {
            val interval = 1.0
            val card = CardState(
                wordId = wordId,
                status = CardStatus.RELEARNING,
                stability = interval,
                difficulty = ef,
                dueAt = dueAt(now, interval),
                lastReviewAt = now,
                reps = 0,
                lapses = 1,
            )
            SchedulingResult(card, 0.0, interval)
        } else {
            val interval = 1.0
            val card = CardState(
                wordId = wordId,
                status = CardStatus.LEARNING,
                stability = interval,
                difficulty = ef,
                dueAt = dueAt(now, interval),
                lastReviewAt = now,
                reps = 1,
                lapses = 0,
            )
            SchedulingResult(card, 0.0, interval)
        }
    }

    override fun review(state: CardState, rating: Rating, now: Long): SchedulingResult {
        val q = quality(rating)
        val elapsedDays = (now - state.lastReviewAt).toDouble() / DAY_MS
        val previousEf = state.difficulty.coerceAtLeast(MIN_EF)
        val newEf = updateEaseFactor(previousEf, q)
        if (q < 3) {
            val interval = 1.0
            val card = state.copy(
                status = CardStatus.RELEARNING,
                stability = interval,
                difficulty = newEf,
                dueAt = dueAt(now, interval),
                lastReviewAt = now,
                reps = 0,
                lapses = state.lapses + 1,
            )
            return SchedulingResult(card, elapsedDays, interval)
        }
        val newReps = state.reps + 1
        val interval = when (newReps) {
            1 -> 1.0
            2 -> 6.0
            else -> state.stability * previousEf
        }
        val card = state.copy(
            status = CardStatus.REVIEW,
            stability = interval,
            difficulty = newEf,
            dueAt = dueAt(now, interval),
            lastReviewAt = now,
            reps = newReps,
        )
        return SchedulingResult(card, elapsedDays, interval)
    }

    private fun dueAt(nowMs: Long, intervalDays: Double): Long {
        val days = ceil(intervalDays).toLong().coerceAtLeast(1L)
        val date = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate().plusDays(days)
        return date.atStartOfDay(zoneId).toInstant().toEpochMilli()
    }

    companion object {
        const val INITIAL_EF = 2.5
        const val MIN_EF = 1.3
        private const val DAY_MS = 86_400_000L

        /** Rating → SM-2 q 值：不认识=1，模糊=3，认识=4，很简单=5。 */
        fun quality(rating: Rating): Int = when (rating) {
            Rating.AGAIN -> 1
            Rating.HARD -> 3
            Rating.GOOD -> 4
            Rating.EASY -> 5
        }

        /** EF' = EF + (0.1 - (5-q)*(0.08 + (5-q)*0.02))，下限 1.3。 */
        fun updateEaseFactor(ef: Double, q: Int): Double {
            val diff = 5 - q
            return (ef + (0.1 - diff * (0.08 + diff * 0.02))).coerceAtLeast(MIN_EF)
        }
    }
}
