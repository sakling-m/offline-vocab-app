package com.personal.offlinevocab.core.scheduler

import com.personal.offlinevocab.core.model.CardState
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.SchedulingResult
import java.time.Instant
import java.time.ZoneId
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round

/**
 * FSRS-6 排期实现（纯 Kotlin，逐公式移植 py-fsrs 6.3.4，见 [FsrsParams]）。
 *
 * 与官方 Scheduler(enable_fuzzing=False, learning_steps=(), relearning_steps=()) 等价；
 * 应用层差异仅在 dueAt：`dueAt = startOfLocalDay(now + ceil(intervalDays) 天)`（v2.2 §5.4），
 * 最早为次日本地零点；`elapsedDays` 按真实流逝时间 `(now - lastReviewAt) / 86400000.0` 计算。
 * 状态映射：first() 返回 LEARNING（AGAIN 为 RELEARNING）；review() 返回 REVIEW（AGAIN 为 RELEARNING）。
 */
class FsrsScheduler(
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val parameters: List<Double> = FsrsParams.PARAMETERS,
) : Scheduler {

    private val w: DoubleArray = parameters.toDoubleArray()

    /** py-fsrs: _DECAY = -w20；_FACTOR = 0.9 ** (1 / _DECAY) - 1 */
    private val decay: Double = -w[20]
    private val factor: Double = FsrsParams.DESIRED_RETENTION.pow(1.0 / decay) - 1.0
    private val desiredRetentionTerm: Double = FsrsParams.DESIRED_RETENTION.pow(1.0 / decay) - 1.0

    init {
        require(w.size == 21) { "FSRS-6 requires 21 parameters, got ${w.size}" }
    }

    override fun first(wordId: Long, rating: Rating, now: Long): SchedulingResult {
        val stability = clampStability(w[rating.value - 1])
        val difficulty = clampDifficulty(initialDifficultyRaw(rating))
        val intervalDays = nextInterval(stability)
        val card = CardState(
            wordId = wordId,
            status = if (rating == Rating.AGAIN) CardStatus.RELEARNING else CardStatus.LEARNING,
            stability = stability,
            difficulty = difficulty,
            dueAt = startOfLocalDayPlusDays(now, intervalDays),
            lastReviewAt = now,
            reps = 1,
            lapses = if (rating == Rating.AGAIN) 1 else 0,
        )
        return SchedulingResult(card = card, elapsedDays = 0.0, scheduledDays = intervalDays.toDouble())
    }

    override fun review(state: CardState, rating: Rating, now: Long): SchedulingResult {
        val elapsedRealDays = (now - state.lastReviewAt).toDouble() / DAY_MS
        // py-fsrs: days_since_last_review = (review_datetime - card.last_review).days（整数天，向下取整）
        val daysSinceLastReview = floor((now - state.lastReviewAt).toDouble() / DAY_MS).toLong()

        val newStability: Double = if (daysSinceLastReview < 1L) {
            shortTermStability(state.stability, rating)
        } else {
            val retrievability = retrievability(
                stability = state.stability,
                elapsedDays = max(0L, daysSinceLastReview).toDouble(),
            )
            nextStability(
                difficulty = state.difficulty,
                stability = state.stability,
                retrievability = retrievability,
                rating = rating,
            )
        }
        val newDifficulty = nextDifficulty(state.difficulty, rating)
        val intervalDays = nextInterval(newStability)

        val card = CardState(
            wordId = state.wordId,
            status = if (rating == Rating.AGAIN) CardStatus.RELEARNING else CardStatus.REVIEW,
            stability = newStability,
            difficulty = newDifficulty,
            dueAt = startOfLocalDayPlusDays(now, intervalDays),
            lastReviewAt = now,
            reps = state.reps + 1,
            lapses = state.lapses + if (rating == Rating.AGAIN) 1 else 0,
        )
        return SchedulingResult(card = card, elapsedDays = elapsedRealDays, scheduledDays = intervalDays.toDouble())
    }

    /** R(t, S) = (1 + FACTOR * t / S) ^ DECAY；t 为经过的整天数（>=0）。 */
    fun retrievability(stability: Double, elapsedDays: Double): Double {
        if (stability <= 0.0) return 0.0
        return (1.0 + factor * elapsedDays / stability).pow(decay)
    }

    /** 到期日：startOfLocalDay(now + days 天)，按 [zoneId] 本地零点。 */
    fun startOfLocalDayPlusDays(nowMs: Long, days: Int): Long {
        val date = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate().plusDays(days.toLong())
        return date.atStartOfDay(zoneId).toInstant().toEpochMilli()
    }

    private fun initialDifficultyRaw(rating: Rating): Double =
        w[4] - exp(w[5] * (rating.value - 1)) + 1.0

    private fun nextInterval(stability: Double): Int {
        val raw = (stability / factor) * desiredRetentionTerm
        val rounded = round(raw).toLong()
        return rounded.coerceAtLeast(1L).coerceAtMost(FsrsParams.MAXIMUM_INTERVAL_DAYS.toLong()).toInt()
    }

    private fun shortTermStability(stability: Double, rating: Rating): Double {
        val increase = exp(w[17] * (rating.value - 3 + w[18])) * stability.pow(-w[19])
        val effectiveIncrease = if (rating == Rating.HARD || rating == Rating.GOOD || rating == Rating.EASY) {
            max(increase, 1.0)
        } else {
            increase
        }
        return clampStability(stability * effectiveIncrease)
    }

    private fun nextDifficulty(difficulty: Double, rating: Rating): Double {
        val arg1 = initialDifficultyRaw(Rating.EASY)
        val deltaDifficulty = -(w[6] * (rating.value - 3))
        val arg2 = difficulty + (10.0 - difficulty) * deltaDifficulty / 9.0
        val next = w[7] * arg1 + (1.0 - w[7]) * arg2
        return clampDifficulty(next)
    }

    private fun nextStability(difficulty: Double, stability: Double, retrievability: Double, rating: Rating): Double {
        val next = if (rating == Rating.AGAIN) {
            nextForgetStability(difficulty, stability, retrievability)
        } else {
            nextRecallStability(difficulty, stability, retrievability, rating)
        }
        return clampStability(next)
    }

    private fun nextForgetStability(difficulty: Double, stability: Double, retrievability: Double): Double {
        val longTerm = w[11] *
            difficulty.pow(-w[12]) *
            ((stability + 1.0).pow(w[13]) - 1.0) *
            exp((1.0 - retrievability) * w[14])
        val shortTerm = stability / exp(w[17] * w[18])
        return min(longTerm, shortTerm)
    }

    private fun nextRecallStability(difficulty: Double, stability: Double, retrievability: Double, rating: Rating): Double {
        val hardPenalty = if (rating == Rating.HARD) w[15] else 1.0
        val easyBonus = if (rating == Rating.EASY) w[16] else 1.0
        return stability * (
            1.0 +
                exp(w[8]) *
                (11.0 - difficulty) *
                stability.pow(-w[9]) *
                (exp((1.0 - retrievability) * w[10]) - 1.0) *
                hardPenalty *
                easyBonus
            )
    }

    private fun clampStability(stability: Double): Double = max(stability, FsrsParams.STABILITY_MIN)

    private fun clampDifficulty(difficulty: Double): Double =
        min(max(difficulty, FsrsParams.MIN_DIFFICULTY), FsrsParams.MAX_DIFFICULTY)

    companion object {
        private const val DAY_MS = 86_400_000L
    }
}
