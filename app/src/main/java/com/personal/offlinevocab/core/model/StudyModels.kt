package com.personal.offlinevocab.core.model

/** 四档评分；value 与 `review_log.rating` 一致。 */
enum class Rating(val value: Int) {
    AGAIN(1),
    HARD(2),
    GOOD(3),
    EASY(4);

    companion object {
        fun fromValue(value: Int): Rating? = entries.firstOrNull { it.value == value }
    }
}

/** 学习状态，对应 `study_state.status`。 */
enum class CardStatus(val dbValue: String) {
    LEARNING("LEARNING"),
    REVIEW("REVIEW"),
    RELEARNING("RELEARNING"),
    MASTERED("MASTERED");

    companion object {
        fun fromDbValue(value: String): CardStatus? =
            entries.firstOrNull { it.dbValue == value }
    }
}

/** MASTERED 状态来源，对应 `study_state.mastered_by`。 */
enum class MasteredBy(val dbValue: String) {
    MANUAL("MANUAL"),
    GRADUATED("GRADUATED");

    companion object {
        fun fromDbValue(value: String?): MasteredBy? =
            entries.firstOrNull { it.dbValue == value }
    }
}

/** 会话类型，对应 `review_log.session_type`。 */
enum class SessionType(val dbValue: String) {
    LEARN("LEARN"),
    REVIEW("REVIEW"),
    /** 复习中「模糊/忘记」后的拼写验证卡：只记日志，不改 FSRS 状态。 */
    REVIEW_VERIFY("REVIEW_VERIFY");

    companion object {
        fun fromDbValue(value: String): SessionType? =
            entries.firstOrNull { it.dbValue == value }
    }
}

/** 排期算法输入/输出用的卡片状态（A05 Scheduler 只依赖此模型，不接触数据库）。 */
data class CardState(
    val wordId: Long,
    val status: CardStatus,
    val stability: Double,
    val difficulty: Double,
    val dueAt: Long,
    val lastReviewAt: Long,
    val reps: Int,
    val lapses: Int,
)

/** 排期结果；scheduledDays 为本次安排的间隔（天），elapsedDays 为距上次复习的真实流逝天数。 */
data class SchedulingResult(
    val card: CardState,
    val elapsedDays: Double,
    val scheduledDays: Double,
)

/**
 * 持久化的学习状态（每个单词全局一行，不按词书）。
 * masteredAt / masteredBy 仅在 status == MASTERED 时非空。
 */
data class StudyState(
    val wordId: Long,
    val status: CardStatus,
    val stability: Double,
    val difficulty: Double,
    val dueAt: Long,
    val lastReviewAt: Long,
    val reps: Int,
    val lapses: Int,
    val masteredAt: Long? = null,
    val masteredBy: MasteredBy? = null,
) {
    val isMastered: Boolean get() = status == CardStatus.MASTERED

    fun toCardState(): CardState = CardState(
        wordId = wordId,
        status = status,
        stability = stability,
        difficulty = difficulty,
        dueAt = dueAt,
        lastReviewAt = lastReviewAt,
        reps = reps,
        lapses = lapses,
    )

    companion object {
        fun fromCardState(
            card: CardState,
            masteredAt: Long? = null,
            masteredBy: MasteredBy? = null,
        ): StudyState = StudyState(
            wordId = card.wordId,
            status = card.status,
            stability = card.stability,
            difficulty = card.difficulty,
            dueAt = card.dueAt,
            lastReviewAt = card.lastReviewAt,
            reps = card.reps,
            lapses = card.lapses,
            masteredAt = masteredAt,
            masteredBy = masteredBy,
        )
    }
}

/** 一次评分日志（review_log 行）。 */
data class ReviewLog(
    val id: Long,
    val wordId: Long,
    val sessionType: SessionType,
    val rating: Rating,
    val elapsedDays: Double,
    val scheduledDays: Double,
    val reviewedAt: Long,
)

/** 按本地日期聚合的每日统计（daily_stat 行）；day 为 yyyy-MM-dd。 */
data class DailyStat(
    val day: String,
    val newLearned: Int = 0,
    val reviews: Int = 0,
    val againCount: Int = 0,
    val durationMs: Long = 0,
)

/** 到期复习条目。 */
data class DueWord(
    val word: Word,
    val state: StudyState,
)

/**
 * 学习课结算的单条输入（A08 组学习完成后交给 StudyRepository.commitLearnSession）。
 * rating 由 A08 按 §5.2 计算：全对 GOOD、有错但完成 HARD、未掌握 AGAIN。
 * mastered=true 表示在本次学习课内通关；false 表示错误达到上限“未掌握”（rating 应为 AGAIN）。
 */
data class LearnOutcome(
    val wordId: Long,
    val rating: Rating,
    val errors: Int,
    val mastered: Boolean = true,
)

/** commitLearnSession 的返回值。newCursor：落库后的 book_progress.cursor。 */
data class LearnCommitResult(
    val committedCount: Int,
    val newCursor: Int?,
    val states: List<StudyState> = emptyList(),
)

/** applyReview 的返回值。 */
data class ReviewApplyResult(
    val state: StudyState,
    val log: ReviewLog,
)

/**
 * 首页仪表盘聚合（A14a 直接消费，不在 ViewModel 里拼统计 SQL）。
 * activeBookPlan：当前词书计划（含 learned/mastered/remaining 统计）；未选书为 null。
 * todayNewLearned：daily_stat[今天].newLearned；dailyNewTarget：设置 daily_new。
 * newWordsToLearnNow：现在点「学习新词」会拿到的数量（受今日剩余额度、unitRange 与 remainingNewCount 约束）。
 * dueReviewCount：今天到期可复习数量（status != MASTERED，dueAt < startOfNextLocalDay(now)，且不超过 daily_review_limit）。
 * todayReviewsDone：daily_stat[今天].reviews（已完成的正常复习次数，不含验证卡）。
 * masteredCount：全部单词中 status=MASTERED 的数量（当前词书的已掌握数见 activeBookPlan.masteredCount）。
 */
data class HomeOverview(
    val activeBook: Book? = null,
    val activeBookPlan: BookPlan? = null,
    val todayNewLearned: Int = 0,
    val dailyNewTarget: Int = 20,
    val newWordsToLearnNow: Int = 0,
    val dueReviewCount: Int = 0,
    val todayReviewsDone: Int = 0,
    val masteredCount: Int = 0,
)
