package com.personal.offlinevocab.feature.home.domain

import com.personal.offlinevocab.core.model.BookPlan
import com.personal.offlinevocab.core.model.HomeOverview
import com.personal.offlinevocab.core.model.UnitRange
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * A14a 首页纯 Kotlin 逻辑（无 Android/仓库依赖，可用纯 JVM 单测覆盖）：
 * 状态映射、词书进度/单元范围/游标/日期文案、学习与复习入口判定、操作反馈文案。
 */

private val WEEKDAY_LABELS = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

/** 当前词书为空（未选择或已失效）→ EMPTY；有当前词书计划 → CONTENT。 */
fun homePhase(plan: BookPlan?): HomePhase = if (plan == null) HomePhase.EMPTY else HomePhase.CONTENT

/** 今日剩余新词额度 = max(dailyNewTarget - todayNewLearned, 0)。 */
fun dailyQuotaRemaining(todayNewLearned: Int, dailyNewTarget: Int): Int =
    (dailyNewTarget - todayNewLearned).coerceAtLeast(0)

/** 进度换算百分比（与 A07 LibraryPlanCalculator 同口径：先夹取 0..1，再四舍五入 0..100）。 */
fun progressPercent(progress: Float): Int {
    if (progress.isNaN()) return 0
    return (progress.coerceIn(0f, 1f) * 100f).roundToInt().coerceIn(0, 100)
}

/** 词书进度文案：「已学 x / y 词 · p%」。 */
fun bookProgressText(learnedCount: Int, total: Int, percent: Int): String =
    "已学 ${learnedCount.coerceAtLeast(0)} / ${total.coerceAtLeast(0)} 词 · ${percent.coerceIn(0, 100)}%"

/** 当前单元范围文案：未设置 → 「整本词书」；已设置 → 「第 a–b 词（共 n 词）」。 */
fun unitRangeLabel(range: UnitRange?): String =
    if (range == null) {
        "整本词书"
    } else {
        "第 ${range.start}–${range.endInclusive} 词（共 ${range.count} 词）"
    }

/** 学习游标文案：0 → 「尚未开始」；>0 → 「第 n 词」。 */
fun cursorLabel(cursor: Int): String = if (cursor <= 0) "尚未开始" else "第 $cursor 词"

/**
 * 首页顶栏日期文案（按注入时区）：`yyyy年M月d日 周X`，如 `2026年12月20日 周日`。
 * 时区切换（或注入时钟变化后数据流重新发射）会得到对应本地日期。
 */
fun formatHomeDate(epochMs: Long, zoneId: ZoneId): String {
    val date = Instant.ofEpochMilli(epochMs).atZone(zoneId).toLocalDate()
    val weekday = WEEKDAY_LABELS[date.dayOfWeek.value - 1]
    return "${date.year}年${date.monthValue}月${date.dayOfMonth}日 $weekday"
}

/** 可切换词书列表映射（保持仓库顺序；activeBookId 标记当前书）。 */
fun bookOptions(books: List<BookPlan>, activeBookId: Long?): List<HomeBookOption> =
    books.map { plan ->
        HomeBookOption(
            bookId = plan.book.id,
            name = plan.book.name,
            isActive = plan.book.id == activeBookId,
            isNotebook = plan.book.isNotebook,
            total = plan.book.total,
            learnedCount = plan.learnedCount,
            progressPercent = progressPercent(plan.progress),
        )
    }

/**
 * 继续/开始学习入口判定（纯函数）：
 * - 无当前词书 → 禁用（首页此时显示 EMPTY 空态而不是学习按钮）；
 * - 有当前词书 → 始终可进入学习页（额度用尽/无新词/空词书时给出合理提示文案，
 *   由 A08 学习页自身的空态兜底）；
 * - 按钮文案：计划已开始（startedAt/cursor/learnedCount 任一）→「继续学习」，否则「开始学习」。
 */
fun evaluateLearningEntry(
    hasActiveBook: Boolean,
    bookTotal: Int,
    bookStarted: Boolean,
    todayNewLearned: Int,
    dailyNewTarget: Int,
    newWordsToLearnNow: Int,
): LearningEntryState {
    if (!hasActiveBook) {
        return LearningEntryState(
            label = "开始学习",
            hint = "请先选择词书",
            kind = LearningHintKind.NO_BOOK,
            enabled = false,
        )
    }
    val label = if (bookStarted) "继续学习" else "开始学习"
    val quota = dailyQuotaRemaining(todayNewLearned, dailyNewTarget)
    val learned = todayNewLearned.coerceAtLeast(0)
    val target = dailyNewTarget.coerceAtLeast(0)
    return when {
        bookTotal <= 0 -> LearningEntryState(
            label = label,
            hint = "当前词书暂无单词，可切换词书或去词书页管理",
            kind = LearningHintKind.EMPTY_BOOK,
            enabled = true,
        )
        quota <= 0 -> LearningEntryState(
            label = label,
            hint = "今日新词目标已完成（$learned / $target），仍可进入学习页查看",
            kind = LearningHintKind.QUOTA_EXHAUSTED,
            enabled = true,
        )
        newWordsToLearnNow <= 0 -> LearningEntryState(
            label = label,
            hint = "当前词书暂无更多新词，可进入学习页查看或切换词书",
            kind = LearningHintKind.NO_NEW_WORDS,
            enabled = true,
        )
        else -> LearningEntryState(
            label = label,
            hint = "今日还可学 ${newWordsToLearnNow} 个新词",
            kind = LearningHintKind.AVAILABLE,
            enabled = true,
        )
    }
}

/**
 * 开始复习入口判定（纯函数，与 A09 复习页口径一致）：
 * - dueReviewCount > 0（仓库口径 = min(到期总数, dailyReviewLimit)，MASTERED 不计入）→ 可用；
 * - dueReviewCount == 0 → 禁用并明确提示「今日暂无到期复习」（今天已复习过时附带已完成次数）。
 */
fun evaluateReviewEntry(dueReviewCount: Int, todayReviewsDone: Int): ReviewEntryState {
    val due = dueReviewCount.coerceAtLeast(0)
    val done = todayReviewsDone.coerceAtLeast(0)
    return if (due > 0) {
        ReviewEntryState(
            label = "开始复习",
            hint = "今日待复习 $due 词 · 已复习 $done 次",
            enabled = true,
        )
    } else {
        ReviewEntryState(
            label = "开始复习",
            hint = if (done > 0) "今日暂无到期复习 · 已完成 $done 次复习" else "今日暂无到期复习",
            enabled = false,
        )
    }
}

/** 将仓库返回的 HomeOverview + 词书列表映射为 UI 状态（纯函数）。 */
fun mapHomeData(
    overview: HomeOverview,
    books: List<BookPlan>,
    dateLabel: String,
    switchingBookId: Long? = null,
    learningBusy: Boolean = false,
    notice: String? = null,
): HomeUiState {
    val plan = overview.activeBookPlan
    val book = overview.activeBook ?: plan?.book
    val phase = if (plan == null || book == null) HomePhase.EMPTY else HomePhase.CONTENT
    val base = HomeUiState(
        phase = phase,
        dateLabel = dateLabel,
        todayNewLearned = overview.todayNewLearned,
        dailyNewTarget = overview.dailyNewTarget,
        newWordsToLearnNow = overview.newWordsToLearnNow,
        dueReviewCount = overview.dueReviewCount,
        todayReviewsDone = overview.todayReviewsDone,
        masteredCount = overview.masteredCount,
        books = bookOptions(books, book?.id),
        switchingBookId = switchingBookId,
        learningBusy = learningBusy,
        notice = notice,
        errorMessage = null,
    )
    if (phase != HomePhase.CONTENT || plan == null || book == null) return base
    return base.copy(
        activeBookId = book.id,
        activeBookName = book.name,
        activeBookIsNotebook = book.isNotebook,
        bookTotal = book.total,
        bookLearned = plan.learnedCount,
        bookMastered = plan.masteredCount,
        bookRemainingNew = plan.remainingNewCount,
        bookCursor = plan.cursor,
        bookUnitRange = plan.unitRange,
        bookUnitRangeNewCount = plan.unitRangeNewCount,
        bookProgress = plan.progress,
        bookStarted = plan.isStarted,
    )
}

private fun noticeDetail(detail: String?): String =
    detail?.trim()?.takeIf { it.isNotEmpty() } ?: "未知错误"

/** 切换当前词书成功反馈。 */
fun switchBookNotice(bookName: String): String = "已将「$bookName」设为当前词书"

/** 切换当前词书失败反馈。 */
fun switchBookErrorNotice(detail: String?): String = "切换当前词书失败：${noticeDetail(detail)}"

/** 开始/继续学习前准备当前词书失败反馈。 */
fun startLearningErrorNotice(detail: String?): String = "无法开始学习：${noticeDetail(detail)}"
