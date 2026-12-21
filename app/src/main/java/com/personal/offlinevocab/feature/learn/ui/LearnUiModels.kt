package com.personal.offlinevocab.feature.learn.ui

import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.SessionResult
import com.personal.offlinevocab.core.model.SessionSummary
import com.personal.offlinevocab.core.model.SessionTask
import com.personal.offlinevocab.core.model.TaskFeedback
import com.personal.offlinevocab.core.model.Word

/** 学习页阶段。 */
enum class LearnMode {
    /** 正在读取当前词书、今日额度与新词。 */
    LOADING,

    /** 无当前词书 / 今日新词额度已用完 / 词书暂无新词。 */
    EMPTY,

    /** 正在作答本组题目。 */
    SESSION,

    /** 本组最后一个小节已结束，正在单事务结算落库。 */
    COMMITTING,

    /** 组末小结（本组已结算完成）。 */
    SUMMARY,

    /** 加载或结算失败。 */
    ERROR,
}

/** 学习页空态原因。 */
enum class LearnEmptyReason {
    /** 尚未设置当前词书（setting.active_book_id 为空或词书不存在）。 */
    NO_ACTIVE_BOOK,

    /** 今日新词已达到 daily_new 额度。 */
    DAILY_GOAL_REACHED,

    /** 当前词书（或所选单元范围/游标之后）没有可学的新词。 */
    NO_NEW_WORDS,
}

data class LearnEmptyUi(
    val reason: LearnEmptyReason,
    val title: String,
    val message: String,
)

/** 当前出题任务及组内进度。 */
data class LearnTaskUi(
    val task: SessionTask,
    /** 第几组（从 1 开始，仅用于展示）。 */
    val groupNumber: Int,
    val groupTotal: Int,
    /** 本组已出队（完成或未掌握）的单词数。 */
    val groupFinished: Int,
    /** 当前词熟练度圆点等级（新词无学习记录为 0）。 */
    val dotLevel: Int,
)

/** 组末小结中的单条单词结果（含落库后的熟练度圆点等级）。 */
data class LearnSummaryWordUi(
    val result: SessionResult,
    val word: Word,
    val dotLevel: Int,
    val ratingLabel: String,
)

/** 组末小结。 */
data class LearnSummaryUi(
    val summary: SessionSummary,
    val words: List<LearnSummaryWordUi>,
    val canNextGroup: Boolean,
    /** 不能进入下一组时的说明（如「今日新词目标已完成」）；能继续时为 null。 */
    val nextHint: String?,
)

/** 学习页完整 UI 状态。 */
data class LearnUiState(
    val mode: LearnMode = LearnMode.LOADING,
    val bookId: Long? = null,
    val bookName: String? = null,
    /** 依据 SpeechPlayer.status 判断（READY 才可用；不看 speak() 返回值）。 */
    val ttsReady: Boolean = false,
    val autoPronounce: Boolean = true,
    val task: LearnTaskUi? = null,
    /** 选择题当前选中的 optionId（提交后用于红/绿高亮）。 */
    val selectedOptionId: String? = null,
    /** 拼写题受控输入。 */
    val spellingInput: String = "",
    /** 当前题提交后的反馈；null 表示尚在作答。 */
    val feedback: TaskFeedback? = null,
    val summary: LearnSummaryUi? = null,
    val empty: LearnEmptyUi? = null,
    val errorMessage: String? = null,
) {
    val isSessionActive: Boolean get() = mode == LearnMode.SESSION
}

/** 组末小结评级文案。 */
fun ratingLabel(rating: Rating): String = when (rating) {
    Rating.GOOD -> "一次通过"
    Rating.HARD -> "有错通关"
    Rating.AGAIN -> "未掌握"
    Rating.EASY -> "很简单"
}
