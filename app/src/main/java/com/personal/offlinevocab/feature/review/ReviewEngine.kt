package com.personal.offlinevocab.feature.review

import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.DueWord
import com.personal.offlinevocab.core.model.MasteredBy
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.ReviewLog
import com.personal.offlinevocab.core.model.SpellVerdict
import com.personal.offlinevocab.core.model.StudyState
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.practice.SpellJudge
import com.personal.offlinevocab.core.repository.StudyRepository

/**
 * 复习四档评价映射（v2.2 §5.3）：认识→GOOD(3)、模糊→HARD(2)、忘记了→AGAIN(1)、很简单→EASY(4)。
 * 评价为「模糊 / 忘记了」时需要追加拼写验证卡（纯练习，不再计分）。
 */
enum class ReviewRating(val rating: Rating, val label: String) {
    AGAIN(Rating.AGAIN, "忘记了"),
    HARD(Rating.HARD, "模糊"),
    GOOD(Rating.GOOD, "认识"),
    EASY(Rating.EASY, "很简单");

    /** 是否需要在队尾追加同词的拼写验证卡（仅「模糊 / 忘记了」）。 */
    val requiresVerify: Boolean get() = this == HARD || this == AGAIN

    companion object {
        fun fromRating(rating: Rating): ReviewRating = entries.first { it.rating == rating }

        fun requiresVerify(rating: Rating): Boolean = fromRating(rating).requiresVerify

        fun label(rating: Rating): String = fromRating(rating).label
    }
}

/** 队列卡片类型：回想卡（两阶段：看词→显示答案→评价）或拼写验证卡（纯练习）。 */
enum class ReviewCardKind { RECALL, VERIFY }

/** 队列条目。回想卡与验证卡都指向同一 [DueWord]（含到期时的学习状态快照）。 */
data class ReviewItem(
    val dueWord: DueWord,
    val kind: ReviewCardKind,
    /** 验证卡追加序号（从 1 开始，按追加顺序递增）；回想卡为 0。 */
    val verifyOrdinal: Int = 0,
) {
    val word: Word get() = dueWord.word
    val wordId: Long get() = dueWord.word.id
}

/** 验证卡提交后的判定反馈（供 SpellingField / 反馈面板展示）。 */
data class VerifyFeedback(
    val spelling: String,
    val input: String,
    val verdict: SpellVerdict,
    val correct: Boolean,
    val durationMs: Long,
)

/** 一次正常复习评价的结果（applyReview 落库后的状态与日志）。 */
data class ReviewOutcome(
    val word: Word,
    val rating: Rating,
    val durationMs: Long,
    val resultState: StudyState,
    val log: ReviewLog,
) {
    val wordId: Long get() = word.id
}

/** 一次拼写验证卡的结果（只记 REVIEW_VERIFY 日志，不改 FSRS 状态 / daily_stat）。 */
data class VerifyOutcome(
    val word: Word,
    val input: String,
    val verdict: SpellVerdict,
    val correct: Boolean,
    val durationMs: Long,
) {
    val wordId: Long get() = word.id
}

/** 本次会话中变为已掌握（手动标熟或 applyReview 自动毕业）的单词。 */
data class MasteredDuringSession(
    val word: Word,
    val state: StudyState,
    val source: MasteredBy,
)

/** 复习会话小结（引擎口径）。 */
data class ReviewSummary(
    val totalWords: Int,
    val reviewedCount: Int,
    val masteredCount: Int,
    val manualMasteredCount: Int,
    val graduatedCount: Int,
    val verifyTotal: Int,
    val verifyCorrect: Int,
    val verifyWrong: Int,
    val skippedMasteredCount: Int,
    val duplicateIgnoredCount: Int,
    val durationMs: Long,
    val outcomes: List<ReviewOutcome>,
    val verifyOutcomes: List<VerifyOutcome>,
    val masteredWords: List<MasteredDuringSession>,
)

/** submitRating 的结果：正常评分落库，或检测到该词已被外部标熟（安全跳过，不调用 applyReview）。 */
sealed interface RatingSubmitResult {
    data class Rated(val outcome: ReviewOutcome) : RatingSubmitResult

    /** 评价前发现该词已是 MASTERED（外部标熟/毕业）：不调用 applyReview，移出队列（含未完成验证卡）。 */
    data class SkippedMastered(val wordId: Long, val state: StudyState) : RatingSubmitResult
}

/**
 * 复习会话引擎（A09，纯 Kotlin，不依赖 Android）：
 *
 * 队列规则（v2.2 §5.3 / §5.1）：
 * - 调用方传入到期词（A04 [StudyRepository.getDueWords] 的结果：已排除 MASTERED、按 dueAt 升序、截断到上限）；
 * - 每个到期词一张回想卡：先看拼写/音标/朗读 → [revealAnswer] → [submitRating] 四档评价；
 * - [submitRating] 立即调用 [StudyRepository.applyReview] 逐词提交（每词只计分一次，重复/并发调用会被拒绝）；
 * - 评价为「模糊(HARD) / 忘记了(AGAIN)」时，在**队尾**追加同词一张拼写验证卡；剩余到期词始终排在验证卡之前；
 * - 验证卡只做拼写练习：[submitVerify] 用 A05 [SpellJudge.judge]（Exact/Close 均算对）判定后调用
 *   [StudyRepository.logReviewVerify]，绝不修改 FSRS 状态 / daily_stat，也不追加新的验证卡；
 * - [markMastered] 调用 [StudyRepository.markMastered] 并把该词从队列（含其未完成的验证卡）移除；
 * - 构造时过滤已 MASTERED 的到期词；评价前再次读取持久化状态，若已被外部标熟则安全跳过（不调用 applyReview）；
 * - 所有“现在”与每词时长均来自注入的 [AppClock]：时长 = 当前卡片展示后到提交时的毫秒差（>=0）。
 *
 * 到期边界 / 排序 / 上限均由 A04 仓库负责，本引擎不拼接任何日期逻辑，只保持调用方传入的顺序。
 */
class ReviewEngine(
    dueWords: List<DueWord>,
    private val studyRepository: StudyRepository,
    private val clock: AppClock,
) {
    private val queue: ArrayDeque<ReviewItem> = ArrayDeque()
    private val latestStates: MutableMap<Long, StudyState> = HashMap()

    private val outcomesById: LinkedHashMap<Long, ReviewOutcome> = LinkedHashMap()
    private val verifyById: LinkedHashMap<Long, VerifyOutcome> = LinkedHashMap()
    private val masteredDuringSession: LinkedHashMap<Long, MasteredDuringSession> = LinkedHashMap()
    private val manualMasteredIds: LinkedHashSet<Long> = LinkedHashSet()
    private val graduatedIds: LinkedHashSet<Long> = LinkedHashSet()

    private var answerRevealed: Boolean = false
    private var verifyFeedback: VerifyFeedback? = null
    private var verifySequence: Int = 0
    private var busy: Boolean = false

    private val sessionStartedAtMs: Long = clock.now()
    private var itemShownAtMs: Long = sessionStartedAtMs

    /** 初始可复习词数（去重并过滤 MASTERED 之后的回想卡数量）。 */
    val totalWords: Int

    /** 构造时被过滤掉的 MASTERED 词数量（正常由 A04 getDueWords 排除，此处为防御）。 */
    val duplicateIgnoredCount: Int

    /** 因已 MASTERED 而被跳过的词数（含构造时过滤与中途外部标熟）。 */
    var skippedMasteredCount: Int = 0
        private set

    init {
        var initialMastered = 0
        var duplicates = 0
        val seen = HashSet<Long>()
        for (due in dueWords) {
            val id = due.word.id
            if (!seen.add(id)) {
                duplicates += 1
                continue
            }
            if (due.state.isMastered) {
                initialMastered += 1
                continue
            }
            queue.addLast(ReviewItem(dueWord = due, kind = ReviewCardKind.RECALL))
        }
        totalWords = queue.size
        skippedMasteredCount = initialMastered
        duplicateIgnoredCount = duplicates
    }

    // ---------------------------------------------------------------- 只读状态

    /** 当前队首卡片；队列为空表示会话完成。 */
    val current: ReviewItem? get() = queue.firstOrNull()

    /** 当前回想卡是否已点「显示答案」。 */
    val isAnswerRevealed: Boolean get() = answerRevealed

    /** 当前验证卡提交后的判定反馈；尚未提交或当前为回想卡时为 null。 */
    val verifyFeedbackOrNull: VerifyFeedback? get() = verifyFeedback

    /** 当前词最新学习状态（评价后为落库后的状态；未评价时为到期快照）。 */
    val currentState: StudyState?
        get() {
            val item = current ?: return null
            return latestStates[item.wordId] ?: item.dueWord.state
        }

    val isComplete: Boolean get() = queue.isEmpty()

    val reviewedCount: Int get() = outcomesById.size

    val manualMasteredCount: Int get() = manualMasteredIds.size

    val graduatedCount: Int get() = graduatedIds.size

    val verifyTotal: Int get() = verifyById.size

    val verifyCorrect: Int get() = verifyById.values.count { it.correct }

    val verifyWrong: Int get() = verifyById.values.count { !it.correct }

    val pendingRecallCount: Int get() = queue.count { it.kind == ReviewCardKind.RECALL }

    /** 仍在排队且尚未提交的验证卡数（已提交但还在展示反馈的当前验证卡不计入）。 */
    val pendingVerifyCount: Int
        get() = queue.count { it.kind == ReviewCardKind.VERIFY && verifyById[it.wordId] == null }

    val remainingCount: Int get() = queue.size

    /** 本次复习有效的验证卡总数（已提交 + 仍在排队未提交；被标熟移除的验证卡不计入）。 */
    val totalVerifyCount: Int get() = verifyById.size + pendingVerifyCount

    val outcomes: List<ReviewOutcome> get() = outcomesById.values.toList()

    val verifyOutcomes: List<VerifyOutcome> get() = verifyById.values.toList()

    val masteredResults: List<MasteredDuringSession> get() = masteredDuringSession.values.toList()

    val summary: ReviewSummary
        get() = ReviewSummary(
            totalWords = totalWords,
            reviewedCount = reviewedCount,
            masteredCount = masteredDuringSession.size,
            manualMasteredCount = manualMasteredCount,
            graduatedCount = graduatedCount,
            verifyTotal = verifyTotal,
            verifyCorrect = verifyCorrect,
            verifyWrong = verifyWrong,
            skippedMasteredCount = skippedMasteredCount,
            duplicateIgnoredCount = duplicateIgnoredCount,
            durationMs = (clock.now() - sessionStartedAtMs).coerceAtLeast(0L),
            outcomes = outcomes,
            verifyOutcomes = verifyOutcomes,
            masteredWords = masteredResults,
        )

    // ---------------------------------------------------------------- 回想卡

    /**
     * 点「显示答案」：仅对当前回想卡有效；重复调用返回 false（幂等）。
     */
    fun revealAnswer(): Boolean {
        val item = current ?: return false
        if (item.kind != ReviewCardKind.RECALL || answerRevealed) return false
        answerRevealed = true
        return true
    }

    /**
     * 提交四档评价：校验必须已显示答案，再立即调用 [StudyRepository.applyReview] 逐词提交。
     *
     * - 每词只计分一次：评价成功后当前回想卡出队，再次调用会因新卡片尚未显示答案 / 类型不符而被拒绝；
     * - 「模糊 / 忘记了」在队尾追加一张同词拼写验证卡；「认识 / 很简单」不追加；
     * - 若评价前读取到的持久化状态已是 MASTERED（外部标熟/毕业），不调用 applyReview，安全跳过该词并移出队列；
     * - 若 applyReview 将状态置为 MASTERED（自动毕业阈值开启），不追加验证卡，计入 graduated。
     *
     * @throws IllegalStateException 队列为空、当前不是回想卡、尚未显示答案、或上一操作仍在进行。
     */
    suspend fun submitRating(rating: Rating): RatingSubmitResult {
        check(!busy) { "Another review action is already in progress" }
        val item = current ?: error("Review session is already complete")
        check(item.kind == ReviewCardKind.RECALL) { "Current card is a verification card, not a recall card" }
        check(answerRevealed) { "Answer must be revealed before rating" }
        busy = true
        try {
            val wordId = item.wordId
            val now = clock.now()
            val persisted = studyRepository.getStudyState(wordId)
            if (persisted?.isMastered == true) {
                skipMasteredWord(wordId, persisted)
                return RatingSubmitResult.SkippedMastered(wordId, persisted)
            }
            val durationMs = (now - itemShownAtMs).coerceAtLeast(0L)
            val applied = studyRepository.applyReview(wordId, rating, durationMs)
            val outcome = ReviewOutcome(
                word = item.word,
                rating = rating,
                durationMs = durationMs,
                resultState = applied.state,
                log = applied.log,
            )
            outcomesById[wordId] = outcome
            latestStates[wordId] = applied.state
            queue.removeFirst()
            if (applied.state.isMastered) {
                graduatedIds += wordId
                masteredDuringSession[wordId] = MasteredDuringSession(
                    word = item.word,
                    state = applied.state,
                    source = applied.state.masteredBy ?: MasteredBy.GRADUATED,
                )
                queue.removeAll { it.wordId == wordId }
            } else if (ReviewRating.requiresVerify(rating)) {
                verifySequence += 1
                queue.addLast(
                    ReviewItem(
                        dueWord = item.dueWord,
                        kind = ReviewCardKind.VERIFY,
                        verifyOrdinal = verifySequence,
                    ),
                )
            }
            resetCardState()
            return RatingSubmitResult.Rated(outcome)
        } finally {
            busy = false
        }
    }

    // ---------------------------------------------------------------- 拼写验证卡

    /**
     * 提交当前验证卡的拼写输入：A05 [SpellJudge.judge]（Exact/Close 均算对）→ [StudyRepository.logReviewVerify]。
     * 只记验证日志，不改 study_state / daily_stat，不再追加验证卡。
     *
     * 提交成功后停留在当前验证卡展示反馈（见 [verifyFeedbackOrNull]），由 [continueAfterVerify] 推进到下一张。
     * 同一张验证卡重复提交幂等：返回首次结果，不会重复写入日志。
     *
     * @throws IllegalStateException 队列为空、当前不是验证卡、或上一操作仍在进行。
     * @throws IllegalArgumentException 输入为空白。
     */
    suspend fun submitVerify(input: String): VerifyOutcome {
        check(!busy) { "Another review action is already in progress" }
        val item = current ?: error("Review session is already complete")
        check(item.kind == ReviewCardKind.VERIFY) { "Current card is not a verification card" }
        val previous = verifyFeedback
        if (previous != null) {
            return verifyById[item.wordId] ?: error("Verification outcome missing")
        }
        require(input.isNotBlank()) { "Spelling input must not be blank" }
        busy = true
        try {
            val now = clock.now()
            val durationMs = (now - itemShownAtMs).coerceAtLeast(0L)
            val verdict = SpellJudge.judge(item.word.spelling, input)
            val correct = verdict is SpellVerdict.Exact || verdict is SpellVerdict.Close
            studyRepository.logReviewVerify(item.wordId, correct, durationMs)
            val outcome = VerifyOutcome(
                word = item.word,
                input = input,
                verdict = verdict,
                correct = correct,
                durationMs = durationMs,
            )
            verifyById[item.wordId] = outcome
            verifyFeedback = VerifyFeedback(
                spelling = item.word.spelling,
                input = input,
                verdict = verdict,
                correct = correct,
                durationMs = durationMs,
            )
            return outcome
        } finally {
            busy = false
        }
    }

    /**
     * 验证卡展示反馈后点「继续」：当前验证卡出队并推进到下一张（剩余验证卡或结束）。
     * 未提交验证卡或当前不是验证卡时返回 false。
     */
    fun continueAfterVerify(): Boolean {
        val item = current ?: return false
        if (item.kind != ReviewCardKind.VERIFY) return false
        if (verifyFeedback == null) return false
        queue.removeFirst()
        resetCardState()
        return true
    }

    // ---------------------------------------------------------------- 标熟 / 外部已掌握

    /**
     * 标熟队列中的某个词（通常是当前卡）：调用 [StudyRepository.markMastered]，
     * 并把该词从队列中全部移除（当前回想卡/验证卡以及队尾未完成的验证卡）。
     * 该词若尚未评价，不会调用 applyReview；若已评价过，已提交的评分不回收（逐词立即生效）。
     *
     * @return 标熟结果；若该词不在当前队列中返回 null（不调用仓库，避免误标下一个词）。
     */
    suspend fun markMastered(wordId: Long): MasteredDuringSession? {
        check(!busy) { "Another review action is already in progress" }
        val target = queue.firstOrNull { it.wordId == wordId } ?: return null
        busy = true
        try {
            val state = studyRepository.markMastered(wordId)
            latestStates[wordId] = state
            val entry = MasteredDuringSession(
                word = target.word,
                state = state,
                source = state.masteredBy ?: MasteredBy.MANUAL,
            )
            masteredDuringSession[wordId] = entry
            manualMasteredIds += wordId
            val frontBefore = queue.firstOrNull()?.wordId
            queue.removeAll { it.wordId == wordId }
            if (frontBefore == wordId) {
                resetCardState()
            }
            return entry
        } finally {
            busy = false
        }
    }

    /**
     * 如果词仍未评价之前被外部标熟/毕业，安全跳过：移出该词的所有队列条目（含验证卡）并计入 skipped。
     * 仅当 [state] 为 MASTERED 且该词仍在队列中时生效；重复调用返回 false 且不重复计数。
     */
    fun skipMasteredWord(wordId: Long, state: StudyState): Boolean {
        if (!state.isMastered) return false
        if (queue.none { it.wordId == wordId }) return false
        val frontBefore = queue.firstOrNull()?.wordId
        queue.removeAll { it.wordId == wordId }
        latestStates[wordId] = state
        skippedMasteredCount += 1
        if (frontBefore == wordId) {
            resetCardState()
        }
        return true
    }

    private fun resetCardState() {
        answerRevealed = false
        verifyFeedback = null
        itemShownAtMs = clock.now()
    }
}
