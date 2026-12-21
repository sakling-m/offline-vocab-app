package com.personal.offlinevocab.feature.library.domain

import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.BookPlan
import com.personal.offlinevocab.core.model.BookSource
import com.personal.offlinevocab.core.model.BookType
import com.personal.offlinevocab.core.model.DailyStat
import com.personal.offlinevocab.core.model.UnitRange
import kotlin.math.ceil
import kotlin.math.roundToInt

/** 单元范围输入校验错误。 */
enum class UnitRangeInputError {
    BOOK_EMPTY,
    EMPTY_INPUT,
    NOT_A_NUMBER,
    START_TOO_SMALL,
    END_EXCEEDS_TOTAL,
    START_AFTER_END,
}

data class UnitRangeValidation(
    val range: UnitRange? = null,
    val error: UnitRangeInputError? = null,
) {
    val isValid: Boolean get() = range != null && error == null
}

/**
 * 词书学习计划的纯计算结果（A07 计划页/选书页展示用；不访问仓库，便于 JVM 单测）。
 *
 * 口径说明：
 * - 词书进度/范围/新词数全部来自 A01 [BookPlan]（`observeBookPlan` / `getActiveBookPlan`）；
 * - 每日目标来自 [AppSettings.dailyNew]（每日新词）与 [AppSettings.dailyReviewLimit]（每日复习上限）；
 * - 今日已学新词来自 `daily_stat[今天].newLearned`（`StudyRepository.observeTodayStat`）；
 * - 今日可学新词 = min(范围内剩余新词, 今日剩余额度)，与 A05 DailyPlanner 的 quota 语义一致；
 * - 预计完成天数 = ceil(范围内剩余新词 / 每日新词目标)，剩余为 0 时为 null（已完成）。
 */
data class PlanSummary(
    val bookId: Long,
    val bookName: String,
    val bookType: BookType,
    val bookSource: BookSource,
    val isActive: Boolean,
    val isNotebook: Boolean,
    val totalWords: Int,
    val learnedCount: Int,
    val masteredCount: Int,
    val remainingNewCount: Int,
    val progressPercent: Int,
    val unitRange: UnitRange?,
    val unitRangeNewCount: Int,
    val dailyNewTarget: Int,
    val todayNewLearned: Int,
    val todayNewRemaining: Int,
    val newWordsAvailableToday: Int,
    val dailyReviewLimit: Int,
    val todayReviewsDone: Int,
    val estimatedDays: Int?,
    val isFinished: Boolean,
    val canStartLearning: Boolean,
)

object LibraryPlanCalculator {

    fun summarize(
        plan: BookPlan,
        settings: AppSettings,
        todayStat: DailyStat?,
        isActive: Boolean,
    ): PlanSummary {
        val todayNewLearned = todayStat?.newLearned ?: 0
        val todayNewRemaining = (settings.dailyNew - todayNewLearned).coerceAtLeast(0)
        val scopeNew = plan.unitRangeNewCount.coerceAtLeast(0)
        val estimatedDays = if (scopeNew <= 0) {
            null
        } else {
            ceil(scopeNew.toDouble() / settings.dailyNew.coerceAtLeast(1).toDouble()).toInt()
        }
        val book = plan.book
        return PlanSummary(
            bookId = book.id,
            bookName = book.name,
            bookType = book.type,
            bookSource = book.source,
            isActive = isActive,
            isNotebook = book.isNotebook,
            totalWords = book.total,
            learnedCount = plan.learnedCount,
            masteredCount = plan.masteredCount,
            remainingNewCount = plan.remainingNewCount,
            progressPercent = (plan.progress * 100f).roundToInt().coerceIn(0, 100),
            unitRange = plan.unitRange,
            unitRangeNewCount = scopeNew,
            dailyNewTarget = settings.dailyNew,
            todayNewLearned = todayNewLearned,
            todayNewRemaining = todayNewRemaining,
            newWordsAvailableToday = minOf(scopeNew, todayNewRemaining),
            dailyReviewLimit = settings.dailyReviewLimit,
            todayReviewsDone = todayStat?.reviews ?: 0,
            estimatedDays = estimatedDays,
            isFinished = book.total > 0 && scopeNew == 0,
            canStartLearning = book.total > 0,
        )
    }

    fun validateRangeInput(startText: String, endText: String, totalWords: Int): UnitRangeValidation {
        if (totalWords <= 0) return UnitRangeValidation(error = UnitRangeInputError.BOOK_EMPTY)
        val startRaw = startText.trim()
        val endRaw = endText.trim()
        if (startRaw.isEmpty() || endRaw.isEmpty()) {
            return UnitRangeValidation(error = UnitRangeInputError.EMPTY_INPUT)
        }
        val start = startRaw.toIntOrNull()
        val end = endRaw.toIntOrNull()
        if (start == null || end == null) {
            return UnitRangeValidation(error = UnitRangeInputError.NOT_A_NUMBER)
        }
        if (start < 1) return UnitRangeValidation(error = UnitRangeInputError.START_TOO_SMALL)
        if (end > totalWords) return UnitRangeValidation(error = UnitRangeInputError.END_EXCEEDS_TOTAL)
        if (start > end) return UnitRangeValidation(error = UnitRangeInputError.START_AFTER_END)
        return UnitRangeValidation(range = UnitRange(start, end))
    }

    fun rangeErrorMessage(error: UnitRangeInputError, totalWords: Int): String = when (error) {
        UnitRangeInputError.BOOK_EMPTY -> "词书暂无单词，无法设置学习范围"
        UnitRangeInputError.EMPTY_INPUT -> "请输入起始与结束位置"
        UnitRangeInputError.NOT_A_NUMBER -> "位置必须是数字"
        UnitRangeInputError.START_TOO_SMALL -> "起始位置不能小于 1"
        UnitRangeInputError.END_EXCEEDS_TOTAL -> "结束位置不能超过词书总词数 $totalWords"
        UnitRangeInputError.START_AFTER_END -> "起始位置不能大于结束位置"
    }
}
