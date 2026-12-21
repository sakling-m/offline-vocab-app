package com.personal.offlinevocab.core.repository

import com.personal.offlinevocab.core.model.DailyStat
import com.personal.offlinevocab.core.model.DueWord
import com.personal.offlinevocab.core.model.HomeOverview
import com.personal.offlinevocab.core.model.LearnCommitResult
import com.personal.offlinevocab.core.model.LearnOutcome
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.ReviewApplyResult
import com.personal.offlinevocab.core.model.SessionSnapshot
import com.personal.offlinevocab.core.model.StudyState
import com.personal.offlinevocab.core.model.Word
import kotlinx.coroutines.flow.Flow

/**
 * 学习/复习/排期写入仓库（A04 实现；A08/A09/A14 消费）。
 * 所有涉及 FSRS 的写入必须委托给注入的 Scheduler；所有“现在/今天”必须来自注入的 AppClock。
 * MASTERED 状态不进入任何到期查询。
 */
interface StudyRepository {
    suspend fun getStudyState(wordId: Long): StudyState?

    fun observeStudyState(wordId: Long): Flow<StudyState?>

    /**
     * 今天到期的复习词：未掌握（status != MASTERED，含 LEARNING/REVIEW/RELEARNING）
     * 且 dueAt < startOfNextLocalDay(now)，按 dueAt 升序、wordId 升序，最多 limit 个（limit <= 0 返回空）。
     * 学习课结算后的 LEARNING/RELEARNING 次日起进入复习；MASTERED 永不返回。
     */
    suspend fun getDueWords(limit: Int): List<DueWord>

    /**
     * 今日待复习数量：status != MASTERED 且今天到期（dueAt < startOfNextLocalDay(now)）的词数，
     * 上限为 setting.daily_review_limit（= min(到期总数, daily_review_limit)）。MASTERED 不计入。
     */
    fun observeDueCount(): Flow<Int>

    /**
     * 取下一批新词（A08 组学习/计划使用）：
     * 当前词书内 position > book_progress.cursor、无 study_state，且在 unitRange（若设置）内的词，
     * 按 position 升序最多 limit 个。若书尚未开始（无 book_progress），cursor 视为 0。
     */
    suspend fun getNextNewWords(bookId: Long, limit: Int): List<Word>

    /** 今天已学新词数（daily_stat[今天].newLearned，无记录为 0）。 */
    suspend fun countTodayLearnedNew(): Int

    /**
     * 学习课课后事务结算（单个事务）：
     * 1) 每个 outcome 调用 Scheduler.first(wordId, rating, now) 生成/覆盖 study_state；
     * 2) 为每个 outcome 写 review_log(session_type=LEARN)；
     * 3) 更新 daily_stat[今天]：newLearned += outcomes.size，againCount += rating==AGAIN 的数量，
     *    durationMs += durationMs；
     * 4) 推进 book_progress：started_at 为空则写入 now；cursor = cursorPosition ?: 本批词在该词书中的最大 position
     *    （仅当新值大于旧 cursor 时推进，不回退）；
     * 5) 若设置 auto_graduate_threshold_days > 0 且生成的稳定性 >= 阈值，可按 M9 将状态置为 MASTERED
     *    （masteredBy=GRADUATED；默认 0 关闭）。
     * outcomes 为空时仍更新 durationMs（如 > 0），cursor 不变。
     */
    suspend fun commitLearnSession(
        bookId: Long,
        outcomes: List<LearnOutcome>,
        durationMs: Long = 0,
        cursorPosition: Int? = null,
    ): LearnCommitResult

    /**
     * 正常复习评分（逐词提交，单个事务）：
     * 1) 读 study_state，调用 Scheduler.review(state.toCardState(), rating, now)；
     * 2) 写回 study_state（MASTERED 不可由此入口修改）；
     * 3) 追加 review_log(session_type=REVIEW, rating, elapsedDays, scheduledDays, reviewedAt=now)；
     * 4) daily_stat[今天]：reviews += 1，rating==AGAIN 时 againCount += 1，durationMs += durationMs；
     * 5) 若设置 auto_graduate_threshold_days > 0 且新稳定性 >= 阈值，可置为 MASTERED/GRADUATED（默认关闭）。
     * 单词尚无 study_state 时按 Scheduler.first(wordId, rating, now) 处理并在 review_log 记 REVIEW。
     */
    suspend fun applyReview(wordId: Long, rating: Rating, durationMs: Long = 0): ReviewApplyResult

    /**
     * 复习验证卡（模糊/忘记后的拼写验证，纯练习）：
     * 只追加 review_log(session_type=REVIEW_VERIFY, rating = if (correct) GOOD else AGAIN,
     * elapsedDays=0.0, scheduledDays=0.0, reviewedAt=now)；不修改 study_state 与 daily_stat。
     */
    suspend fun logReviewVerify(wordId: Long, correct: Boolean, durationMs: Long = 0)

    /**
     * 标熟（任何时刻可用）：status=MASTERED，masteredBy=MANUAL，masteredAt=now，dueAt 不再参与排期
     * （实现可保留原 dueAt 或置为 Long.MAX_VALUE，但到期查询必须排除 MASTERED）。
     * 无学习记录的词也可标熟：新建一行 MASTERED 状态（stability/difficulty 取合法初值，reps/lapses 为 0，
     * lastReviewAt=now）。已 MASTERED 时幂等返回现有状态。
     */
    suspend fun markMastered(wordId: Long): StudyState

    /**
     * 恢复学习：仅对 MASTERED 词有效——status=REVIEW，dueAt=now，masteredAt/masteredBy 清空，
     * lastReviewAt 保持原值（从未复习过的标熟词置为 now），使该词立即重新到期。
     * 非 MASTERED 词返回 null 且不修改数据。
     */
    suspend fun resumeLearning(wordId: Long): StudyState?

    /** 首页聚合（语义见 HomeOverview 注释）；数据变化时重新发射。 */
    fun observeHomeOverview(): Flow<HomeOverview>

    fun observeTodayStat(): Flow<DailyStat?>

    suspend fun getDailyStat(day: String): DailyStat?

    /** 保存学习会话快照（覆盖旧快照）。 */
    suspend fun saveSessionSnapshot(snapshot: SessionSnapshot)

    /** 读取快照；不存在或 version 不匹配时返回 null。 */
    suspend fun loadSessionSnapshot(): SessionSnapshot?

    suspend fun clearSessionSnapshot()
}
