package com.personal.offlinevocab.core.practice

import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.DailyStat

/**
 * 今日计划结果（蓝图 §7.2）。
 * newWordIds / reviewWordIds 保持传入顺序（新词按词书 position、到期词按 dueAt 升序由调用方准备好）。
 */
data class DailyPlan(
    val day: String,
    /** 今日剩余额度内可选的新词（受 dailyNew - 今日已学新词数 限制）。 */
    val newWordIds: List<Long>,
    /** 今日可复习的到期词（按 dailyReviewLimit 截断）。 */
    val reviewWordIds: List<Long>,
    val dailyNewTarget: Int,
    val todayNewLearned: Int,
    /** 今日剩余新词额度（allowExtraNew=false 时的上限，>=0）。 */
    val remainingNewQuota: Int,
    val dailyReviewLimit: Int,
    /** 调用方传入的到期词总数（截断前）。 */
    val dueCount: Int,
    /** 今日新词目标是否已达成（UI 按钮变为“今日已完成”，但允许长按继续加学）。 */
    val newTargetReached: Boolean,
    /** 长按“继续加学”是否已生效（生效时额外放开一个 dailyNew 额度）。 */
    val extraNewApplied: Boolean,
) {
    val hasReviewWords: Boolean get() = reviewWordIds.isNotEmpty()
    val hasNewWords: Boolean get() = newWordIds.isNotEmpty()
}

/**
 * 每日计划（纯算法，不访问数据库；时间、设置与候选 id 全部由调用方注入）。
 *
 * 规则（蓝图 §7.2）：
 * - 新词数量 = min(daily_new, 词书剩余未学词数)，并扣除今天已学新词数（daily_stat.newLearned）；
 * - 今天已学新词数达到 daily_new 时按钮变为“今日已完成”，但长按继续加学（allowExtraNew=true）
 *   额外放开 daily_new 个额度；
 * - 复习：due_at <= 今天本地 24:00 的词按 dueAt 升序（由调用方排序），最多 daily_review_limit 个。
 */
object DailyPlanner {
    fun plan(
        clock: AppClock,
        now: Long,
        settings: AppSettings,
        todayStat: DailyStat?,
        nextNewWordIds: List<Long>,
        dueWordIds: List<Long>,
        allowExtraNew: Boolean = false,
    ): DailyPlan {
        val todayLearned = todayStat?.newLearned ?: 0
        val baseRemaining = (settings.dailyNew - todayLearned).coerceAtLeast(0)
        val reached = todayLearned >= settings.dailyNew
        val extraApplied = allowExtraNew && reached
        val quota = if (extraApplied) baseRemaining + settings.dailyNew else baseRemaining
        return DailyPlan(
            day = clock.localDayString(now),
            newWordIds = nextNewWordIds.take(quota),
            reviewWordIds = dueWordIds.take(settings.dailyReviewLimit.coerceAtLeast(0)),
            dailyNewTarget = settings.dailyNew,
            todayNewLearned = todayLearned,
            remainingNewQuota = quota,
            dailyReviewLimit = settings.dailyReviewLimit,
            dueCount = dueWordIds.size,
            newTargetReached = reached,
            extraNewApplied = extraApplied,
        )
    }
}
