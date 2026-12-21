package com.personal.offlinevocab.core.model

/**
 * 学习关卡（§5.2 v2 Gate）。
 * INTRO：三档自评（不计对错）；CHOICE_MEANING：看词选义；LISTEN_CHOICE：听音选词；
 * SPELL：无提示拼写（终关）；SPELL_HINT：TTS 不可用时替代 LISTEN_CHOICE 的“带首字母与长度提示的拼写”。
 */
enum class Gate(val dbValue: String) {
    INTRO("INTRO"),
    CHOICE_MEANING("CHOICE_MEANING"),
    LISTEN_CHOICE("LISTEN_CHOICE"),
    SPELL("SPELL"),
    SPELL_HINT("SPELL_HINT");

    companion object {
        fun fromDbValue(value: String): Gate? = entries.firstOrNull { it.dbValue == value }
    }
}

/**
 * 会话配置（A08 SessionEngine / A09 复用）。
 * groupSize=4；passStreak 取 3 或 4（设置项）；requeueGapCorrect=2；requeueGapWrong=3；maxWrong=8；optionCount=4。
 * ttsAvailable=false 时 LISTEN_CHOICE 自动替换为 SPELL_HINT。
 * seed 非空时固定随机种子，用于可复现测试；空值使用注入的系统随机源。
 */
data class SessionConfig(
    val groupSize: Int = 4,
    val passStreak: Int = 3,
    val requeueGapCorrect: Int = 2,
    val requeueGapWrong: Int = 3,
    val maxWrong: Int = 8,
    val optionCount: Int = 4,
    val ttsAvailable: Boolean = true,
    val seed: Long? = null,
) {
    init {
        require(groupSize >= 1)
        require(passStreak >= 1)
        require(requeueGapCorrect >= 0)
        require(requeueGapWrong >= 0)
        require(maxWrong >= 1)
        require(optionCount >= 1)
    }
}

/** 选项条目：id 在一次出题内唯一；text 为展示文本（释义第一行或英文拼写）；wordId 为干扰项/正确项对应词。 */
data class SessionOption(
    val id: String,
    val text: String,
    val wordId: Long? = null,
)

/**
 * 一次出题任务（界面按 gate 渲染）。
 * word：出题单词；options：CHOICE_MEANING/LISTEN_CHOICE 的选项（其他关卡为空）；
 * hint：SPELL_HINT 的首字母与长度提示（其他关卡为 null）；
 * autoSpeak：是否应在出题时自动朗读；groupIndex：当前组下标（从 0 开始，单组为 0）。
 */
data class SessionTask(
    val wordId: Long,
    val gate: Gate,
    val sessionType: SessionType = SessionType.LEARN,
    val word: Word,
    val options: List<SessionOption> = emptyList(),
    val hint: String? = null,
    val autoSpeak: Boolean = true,
    val groupIndex: Int = 0,
)

/** 作答输入。 */
sealed interface SessionAnswer {
    /**
     * INTRO 三档自评：认识=GOOD(3)、模糊=HARD(2)、忘记了=AGAIN(1)。
     * revealed=true 表示用户点了「看答案」，按「忘记了」(AGAIN) 处理。
     */
    data class SelfRating(val rating: Rating, val revealed: Boolean = false) : SessionAnswer

    /** 选择题：选择 optionId。 */
    data class Choice(val optionId: String) : SessionAnswer

    /** 拼写题：输入原文（判定由 SpellJudge 负责）。 */
    data class Spelling(val input: String) : SessionAnswer
}

/** 拼写判定结果（A05 SpellJudge 与 A08 反馈、A13 拼写模式共用）。 */
sealed interface SpellVerdict {
    data object Exact : SpellVerdict
    data class Close(val distance: Int) : SpellVerdict
    data class Wrong(val distance: Int) : SpellVerdict
}

/**
 * 提交一次作答后的反馈。
 * correct：本题是否算答对（INTRO 自评恒为 true，不计对错；Close 也算答对）。
 * expected：正确答案展示（拼写或释义）；translation：完整释义。
 * streak/errors：该词当前连对与累计错误数；wordFinished：该词本课已出队（通关或未掌握均 true）。
 * wordFailed：达到错误上限、记为未掌握；message：可选提示文案（如“答对次数已清零”）。
 */
data class TaskFeedback(
    val correct: Boolean,
    val expected: String,
    val translation: String,
    val verdict: SpellVerdict? = null,
    val streak: Int = 0,
    val errors: Int = 0,
    val wordFinished: Boolean = false,
    val wordFailed: Boolean = false,
    val message: String? = null,
)

/** 单个单词的会话结果（A08 结算输入 / 快照已完成列表）。 */
data class SessionResult(
    val wordId: Long,
    val rating: Rating,
    val errors: Int,
    val finished: Boolean,
    val mastered: Boolean,
    val attempts: Int = 0,
) {
    fun toLearnOutcome(): LearnOutcome = LearnOutcome(
        wordId = wordId,
        rating = rating,
        errors = errors,
        mastered = mastered,
    )
}

/** 一组/一次学习的结算摘要。masteredCount 为通关词数，unmasteredCount 为错误达到上限词数。 */
data class SessionSummary(
    val sessionType: SessionType,
    val totalWords: Int,
    val masteredCount: Int,
    val unmasteredCount: Int,
    val totalErrors: Int,
    val results: List<SessionResult> = emptyList(),
    val durationMs: Long = 0,
)

/** 快照中的单个单词状态（A08 会话快照断点续学增强项使用）。 */
data class SessionWordSnapshot(
    val wordId: Long,
    val spelling: String,
    val gate: Gate,
    val streak: Int,
    val errors: Int,
    val finished: Boolean,
    val mastered: Boolean = false,
    val failed: Boolean = false,
    val attempts: Int = 0,
)

/**
 * 学习会话快照 DTO（版本 1）。仅包含学习会话状态，A04 的 StudyRepository 负责持久化/读取/清除。
 * version 与实际内容不匹配时，加载方应丢弃快照回退到正常流程。
 */
data class SessionSnapshot(
    val version: Int = 1,
    val sessionType: SessionType = SessionType.LEARN,
    val bookId: Long? = null,
    val groupIndex: Int = 0,
    val pending: List<SessionWordSnapshot> = emptyList(),
    val current: SessionWordSnapshot? = null,
    val completed: List<SessionResult> = emptyList(),
    val totalErrors: Int = 0,
    val cursorPosition: Int? = null,
    val savedAt: Long = 0,
) {
    companion object {
        const val CURRENT_VERSION = 1
    }
}
