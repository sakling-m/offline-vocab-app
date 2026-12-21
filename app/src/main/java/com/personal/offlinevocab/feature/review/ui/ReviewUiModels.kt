package com.personal.offlinevocab.feature.review.ui

import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.SpellVerdict
import com.personal.offlinevocab.core.model.StudyState
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.feature.review.ReviewCardKind
import com.personal.offlinevocab.feature.review.ReviewRating
import com.personal.offlinevocab.feature.review.VerifyOutcome
import java.util.Locale

/** 复习页阶段。 */
enum class ReviewMode {
    /** 正在读取设置与到期词。 */
    LOADING,

    /** 今日暂无到期复习（可展示已掌握单词并提供恢复学习）。 */
    EMPTY,

    /** 正在复习（回想卡或拼写验证卡）。 */
    SESSION,

    /** 本次复习完成，展示小结与已掌握单词。 */
    SUMMARY,

    /** 加载失败。 */
    ERROR,
}

/** 验证卡提交后的反馈 UI（verdict 用于 SpellingField，correct 用于反馈面板）。 */
data class VerifyFeedbackUi(
    val input: String,
    val verdict: SpellVerdict,
    val correct: Boolean,
)

/** 当前正在复习的卡片。 */
data class ReviewCardUi(
    val word: Word,
    val kind: ReviewCardKind,
    val answerRevealed: Boolean,
    /** 当前词最新学习状态（ProgressDots 的 state 重载直接使用；MASTERED 为 L7）。 */
    val state: StudyState,
    val dotLevel: Int,
    val verifyOrdinal: Int = 0,
    val verifyFeedback: VerifyFeedbackUi? = null,
)

/** 复习小结中的单词行（落库后状态与圆点）。 */
data class ReviewSummaryWordUi(
    val word: Word,
    val rating: Rating,
    val ratingLabel: String,
    val state: StudyState,
    val dotLevel: Int,
    val durationMs: Long,
    val verify: VerifyOutcome?,
    val masteredInSession: Boolean,
)

/** 本次复习小结。 */
data class ReviewSummaryUi(
    val totalWords: Int,
    val reviewedCount: Int,
    val masteredCount: Int,
    val manualMasteredCount: Int,
    val graduatedCount: Int,
    val verifyTotal: Int,
    val verifyCorrect: Int,
    val verifyWrong: Int,
    val skippedMasteredCount: Int,
    val durationMs: Long,
    val words: List<ReviewSummaryWordUi>,
    val masteredWords: List<MasteredWordUi>,
    val hasMoreDue: Boolean,
    val nextHint: String?,
)

/** 复习页完整 UI 状态。 */
data class ReviewUiState(
    val mode: ReviewMode = ReviewMode.LOADING,
    /** 依据 SpeechPlayer.status == READY 判断（不看 speak() 返回值）。 */
    val ttsReady: Boolean = false,
    val autoPronounce: Boolean = true,
    val showEnglishDefinition: Boolean = false,
    val card: ReviewCardUi? = null,
    /** 验证卡受控拼写输入。 */
    val spellingInput: String = "",
    /** 评分 / 验证提交 / 标熟 / 恢复学习进行中（用于禁用按钮防重复提交）。 */
    val submitting: Boolean = false,
    val progressReviewed: Int = 0,
    val progressTotal: Int = 0,
    val verifyDone: Int = 0,
    val verifyTotal: Int = 0,
    val summary: ReviewSummaryUi? = null,
    val errorMessage: String? = null,
    /** 操作反馈（标熟成功、恢复学习、跳过已掌握等）。 */
    val notice: String? = null,
    /** 已掌握单词列表（手动标熟 / 自动毕业），可在小结与空态中恢复学习。 */
    val masteredWords: List<MasteredWordUi> = emptyList(),
    val masteredTotalCount: Int = 0,
    val todayReviewsDone: Int = 0,
    val todayAgainCount: Int = 0,
    /** observeDueCount() 的当前值（min(到期总数, dailyReviewLimit)）。 */
    val dueCountNow: Int = 0,
    /** EMPTY/SUMMARY 时是否还有到期词可开新一批（例如恢复学习后重新到期，或超出每日上限仍有到期词）。 */
    val canStartNewBatch: Boolean = false,
) {
    val isSessionActive: Boolean get() = mode == ReviewMode.SESSION
}

/** 复习评级文案（与 RatingBar 四档一致）：忘记了 / 模糊 / 认识 / 很简单。 */
fun reviewRatingLabel(rating: Rating): String = ReviewRating.label(rating)

/** 用时文案（毫秒 → 「x.x 秒」，固定 US 小数格式便于测试断言）。 */
internal fun formatReviewDuration(durationMs: Long): String {
    val seconds = durationMs.coerceAtLeast(0L) / 1000.0
    return String.format(Locale.US, "%.1f 秒", seconds)
}
