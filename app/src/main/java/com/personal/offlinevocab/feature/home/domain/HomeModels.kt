package com.personal.offlinevocab.feature.home.domain

import com.personal.offlinevocab.core.model.UnitRange

/**
 * 首页仪表盘渲染阶段（稳定可断言）：
 * LOADING 首次加载中 / CONTENT 有当前词书 / EMPTY 未选择词书或当前词书已失效 / ERROR 加载失败可重试。
 */
enum class HomePhase {
    LOADING,
    CONTENT,
    EMPTY,
    ERROR,
}

/** 学习入口文案分类（纯展示判断，不改变可进入学习页的行为）。 */
enum class LearningHintKind {
    /** 未选择词书（不展示学习按钮，仅用于状态完整性）。 */
    NO_BOOK,

    /** 今日仍有额度且有可学新词。 */
    AVAILABLE,

    /** 今日新词额度已用尽（仍可进入学习页查看）。 */
    QUOTA_EXHAUSTED,

    /** 额度未用尽但当前词书/范围内没有新词（仍可进入学习页查看）。 */
    NO_NEW_WORDS,

    /** 当前词书没有任何单词（仍可进入学习页由其空态处理）。 */
    EMPTY_BOOK,
}

/** 学习入口按钮文案、副文案与可用性（全部由纯函数计算）。 */
data class LearningEntryState(
    val label: String,
    val hint: String,
    val kind: LearningHintKind,
    val enabled: Boolean,
)

/** 复习入口按钮文案、副文案与可用性（dueReviewCount == 0 时禁用并明确提示）。 */
data class ReviewEntryState(
    val label: String,
    val hint: String,
    val enabled: Boolean,
)

/** 切换当前词书列表中的一本（数据来自 BookRepository.observeBooks 的 BookPlan）。 */
data class HomeBookOption(
    val bookId: Long,
    val name: String,
    val isActive: Boolean,
    val isNotebook: Boolean,
    val total: Int,
    val learnedCount: Int,
    val progressPercent: Int,
)

/**
 * 首页仪表盘 UI 状态（只读展示数据全部来自 StudyRepository.observeHomeOverview 与
 * BookRepository.observeBooks 的返回值映射；派生字段只做展示格式化，不重新计算仓库统计口径）。
 *
 * - activeBookPlan / activeBook：当前词书与计划（未选书或词书失效时为 null → EMPTY）；
 * - todayNewLearned / dailyNewTarget / newWordsToLearnNow / dueReviewCount / todayReviewsDone /
 *   masteredCount 原样取自 HomeOverview（dueReviewCount 已由仓库按 dailyReviewLimit 截断且排除 MASTERED；
 *   masteredCount 为全部单词中 MASTERED 总数，当前词书已掌握数见 bookMastered）；
 * - books：可切换的词书列表（含生词本虚拟词书，若已创建）；
 * - switchingBookId / learningBusy：用户主动触发的写操作进行中标记（用于禁用重复点击）；
 * - notice：操作反馈文案（NoticeBanner）；errorMessage：ERROR 阶段错误说明。
 */
data class HomeUiState(
    val phase: HomePhase = HomePhase.LOADING,
    val dateLabel: String = "",
    val activeBookId: Long? = null,
    val activeBookName: String? = null,
    val activeBookIsNotebook: Boolean = false,
    val bookTotal: Int = 0,
    val bookLearned: Int = 0,
    val bookMastered: Int = 0,
    val bookRemainingNew: Int = 0,
    val bookCursor: Int = 0,
    val bookUnitRange: UnitRange? = null,
    val bookUnitRangeNewCount: Int = 0,
    val bookProgress: Float = 0f,
    val bookStarted: Boolean = false,
    val todayNewLearned: Int = 0,
    val dailyNewTarget: Int = 20,
    val newWordsToLearnNow: Int = 0,
    val dueReviewCount: Int = 0,
    val todayReviewsDone: Int = 0,
    val masteredCount: Int = 0,
    val books: List<HomeBookOption> = emptyList(),
    val switchingBookId: Long? = null,
    val learningBusy: Boolean = false,
    val notice: String? = null,
    val errorMessage: String? = null,
) {
    val hasActiveBook: Boolean get() = activeBookId != null

    /** 今日剩余新词额度（仅展示用；今日可学新词以仓库口径 newWordsToLearnNow 为准）。 */
    val remainingDailyQuota: Int get() = dailyQuotaRemaining(todayNewLearned, dailyNewTarget)

    /** 当前词书进度百分比（与 A07 计划页同一舍入口径）。 */
    val bookProgressPercent: Int get() = progressPercent(bookProgress)

    /** 继续/开始学习入口判定（纯函数）。 */
    val learningEntry: LearningEntryState
        get() = evaluateLearningEntry(
            hasActiveBook = hasActiveBook,
            bookTotal = bookTotal,
            bookStarted = bookStarted,
            todayNewLearned = todayNewLearned,
            dailyNewTarget = dailyNewTarget,
            newWordsToLearnNow = newWordsToLearnNow,
        )

    /** 开始复习入口判定（纯函数）。 */
    val reviewEntry: ReviewEntryState
        get() = evaluateReviewEntry(dueReviewCount, todayReviewsDone)
}
