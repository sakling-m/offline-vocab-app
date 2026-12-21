package com.personal.offlinevocab.feature.learn

import com.personal.offlinevocab.core.model.Gate
import com.personal.offlinevocab.core.model.RandomSource
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.SessionAnswer
import com.personal.offlinevocab.core.model.SessionConfig
import com.personal.offlinevocab.core.model.SessionOption
import com.personal.offlinevocab.core.model.SessionResult
import com.personal.offlinevocab.core.model.SessionSummary
import com.personal.offlinevocab.core.model.SessionTask
import com.personal.offlinevocab.core.model.SessionType
import com.personal.offlinevocab.core.model.SpellVerdict
import com.personal.offlinevocab.core.model.TaskFeedback
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.practice.OptionPicker
import com.personal.offlinevocab.core.practice.SeededRandomSource
import com.personal.offlinevocab.core.practice.SpellJudge

/**
 * 新词学习会话引擎（v2.2 §5.2 SessionEngine v2；纯 Kotlin，无 Android/DB 依赖）。
 *
 * 一次引擎实例对应「一组」新词（默认 4 词，见 [SessionConfig.groupSize]）：
 * - 单词内部状态：streak（连对）、gate（当前关卡）、errors（本课错误数）、finished（已出队）。
 * - 关卡序列：INTRO（三档自评）→ CHOICE_MEANING（看词选义）→
 *   LISTEN_CHOICE（听音选词；TTS 不可用时替换为 SPELL_HINT 带首字母与长度提示的拼写）→
 *   SPELL（无提示拼写，终关）→ 循环。
 * - INTRO：认识→streak=2、模糊→streak=1、忘记了/看答案→streak=0；随后进入 CHOICE_MEANING，以
 *   [SessionConfig.requeueGapCorrect] 隔位重现；不计对错、不计错误数。
 * - 答对：streak+1；若处于终关 SPELL 且 streak >= [SessionConfig.passStreak] 则本词完成（mastered）；
 *   否则进入下一关并以 [SessionConfig.requeueGapCorrect] 隔位重现。
 * - 答错：errors+1、streak 清零、关卡不变，以 [SessionConfig.requeueGapWrong] 隔位重现；
 *   errors 达到 [SessionConfig.maxWrong] 时本词记为未掌握并出队（mastered=false）。
 * - 插入位置：insertAt(q, item, gap) = 插到下标 min(gap, q.size)（队列不足则队尾）。
 * - 课后结算评级（[summary] 的 results / [SessionResult.toLearnOutcome]）：
 *   errors==0 且完成 → GOOD；errors>=1 且完成 → HARD；未掌握 → AGAIN。
 *
 * 随机数：选项由 A05 [OptionPicker] 生成；随机源必须在构造时注入。当 [SessionConfig.seed] 非空时，
 * 固定该种子（与单词/关卡种子混合），相同配置与同一组词产生完全一致的选项与顺序；config.seed 为空时
 * 使用注入的 [rng]（构造时取一次基准种子，保证可复现测试）。
 */
class SessionEngine(
    words: List<Word>,
    private val config: SessionConfig = SessionConfig(),
    rng: RandomSource = SeededRandomSource(config.seed ?: 0L),
    candidatePool: List<Word> = emptyList(),
) {
    private data class Item(
        val word: Word,
        var gate: Gate = Gate.INTRO,
        var streak: Int = 0,
        var errors: Int = 0,
        var finished: Boolean = false,
        var mastered: Boolean = false,
        var failed: Boolean = false,
        var attempts: Int = 0,
    )

    /** 本组单词（去重并截断到 groupSize，保持传入顺序）。 */
    private val items: List<Item> = words.distinctBy { it.id }.take(config.groupSize).map { Item(it) }

    /** 选项候选池：本组词优先 + 调用方补充的同词书邻近词。 */
    private val pool: List<Word> = (items.map { it.word } + candidatePool).distinctBy { it.id }

    /** 基准种子：config.seed 优先，否则从注入随机源取一次。 */
    private val baseSeed: Long = config.seed ?: rng.nextLong()

    /** 等待出题的队列（队首 = 下一个出题项）；当前出题项从队列中取出。 */
    private val pending = ArrayList<Item>()

    private var current: Item? = null

    /** 当前出题任务；null 表示本组已完成。 */
    var currentTask: SessionTask? = null
        private set

    /** 本组单词总数。 */
    val totalWords: Int get() = items.size

    /** 本组已出队（通关或未掌握）的单词数。 */
    val finishedCount: Int get() = items.count { it.finished }

    /** 本组是否已结束（无当前题且队列为空）。 */
    val isComplete: Boolean get() = current == null && pending.isEmpty()

    /** 本组课堂小结（未结束时 results 只含已出队单词；全部完成后即最终结算输入）。 */
    val summary: SessionSummary
        get() {
            val results = items.filter { it.finished }.map { it.toResult() }
            return SessionSummary(
                sessionType = SessionType.LEARN,
                totalWords = items.size,
                masteredCount = results.count { it.mastered },
                unmasteredCount = results.count { !it.mastered },
                totalErrors = items.sumOf { it.errors },
                results = results,
                durationMs = 0,
            )
        }

    init {
        if (items.isNotEmpty()) {
            pending.addAll(items)
            advance()
        }
    }

    /**
     * 提交当前题目的作答并返回反馈；内部立即推进到下一题（或结束本组）。
     * 作答类型必须与当前关卡匹配：INTRO 需 [SessionAnswer.SelfRating]，
     * CHOICE_MEANING/LISTEN_CHOICE 需 [SessionAnswer.Choice]，SPELL/SPELL_HINT 需 [SessionAnswer.Spelling]。
     *
     * @throws IllegalStateException 当前没有出题任务（本组已结束）
     * @throws IllegalArgumentException 作答类型与关卡不匹配
     */
    fun submit(answer: SessionAnswer): TaskFeedback {
        val task = currentTask ?: throw IllegalStateException("No active task: session is already finished")
        val item = current ?: throw IllegalStateException("No active item")
        val feedback = when (task.gate) {
            Gate.INTRO -> handleIntro(task, item, answer)
            Gate.CHOICE_MEANING,
            Gate.LISTEN_CHOICE,
            Gate.SPELL_HINT,
            Gate.SPELL,
            -> handleGraded(task, item, answer)
        }
        advance()
        return feedback
    }

    private fun advance() {
        if (pending.isEmpty()) {
            current = null
            currentTask = null
            return
        }
        val next = pending.removeAt(0)
        current = next
        currentTask = buildTask(next)
    }

    private fun buildTask(item: Item): SessionTask {
        val word = item.word
        val gate = item.gate
        val options: List<SessionOption> = when (gate) {
            Gate.CHOICE_MEANING -> OptionPicker.pickMeaningOptions(
                correct = word,
                candidates = pool,
                optionCount = config.optionCount,
                rng = optionsRng(word.id, gate),
            )
            Gate.LISTEN_CHOICE -> OptionPicker.pickSpellingOptions(
                correct = word,
                candidates = pool,
                optionCount = config.optionCount,
                rng = optionsRng(word.id, gate),
            )
            else -> emptyList()
        }
        return SessionTask(
            wordId = word.id,
            gate = gate,
            sessionType = SessionType.LEARN,
            word = word,
            options = options,
            hint = if (gate == Gate.SPELL_HINT) hintFor(word) else null,
            autoSpeak = gate == Gate.INTRO || gate == Gate.LISTEN_CHOICE,
            groupIndex = 0,
        )
    }

    /** 每个「单词 + 关卡」使用独立的确定性随机源（A05 OptionPicker.seedFor 口径）。 */
    private fun optionsRng(wordId: Long, gate: Gate): RandomSource =
        SeededRandomSource(baseSeed xor OptionPicker.seedFor(wordId, gate.ordinal))

    private fun nextGate(gate: Gate): Gate = when (gate) {
        Gate.INTRO -> Gate.CHOICE_MEANING
        Gate.CHOICE_MEANING -> if (config.ttsAvailable) Gate.LISTEN_CHOICE else Gate.SPELL_HINT
        Gate.LISTEN_CHOICE -> Gate.SPELL
        Gate.SPELL_HINT -> Gate.SPELL
        Gate.SPELL -> Gate.CHOICE_MEANING
    }

    /** insertAt(q, item, gap) = 插到下标 min(gap, len(q))；队列不足则队尾。 */
    private fun insertAt(item: Item, gap: Int) {
        pending.add(minOf(gap, pending.size), item)
    }

    private fun handleIntro(task: SessionTask, item: Item, answer: SessionAnswer): TaskFeedback {
        require(answer is SessionAnswer.SelfRating) {
            "INTRO requires SessionAnswer.SelfRating, got ${answer::class.simpleName}"
        }
        val effectiveRating = if (answer.revealed) {
            Rating.AGAIN
        } else {
            when (answer.rating) {
                Rating.GOOD -> Rating.GOOD
                Rating.HARD -> Rating.HARD
                Rating.AGAIN -> Rating.AGAIN
                // 自评只提供三档；若误传 EASY 按最好档「认识」处理。
                Rating.EASY -> Rating.GOOD
            }
        }
        item.streak = when (effectiveRating) {
            Rating.GOOD -> INITIAL_STREAK_GOOD
            Rating.HARD -> INITIAL_STREAK_HARD
            else -> INITIAL_STREAK_AGAIN
        }
        item.gate = Gate.CHOICE_MEANING
        insertAt(item, config.requeueGapCorrect)
        return TaskFeedback(
            correct = true,
            expected = task.word.spelling,
            translation = task.word.translation,
            verdict = null,
            streak = item.streak,
            errors = item.errors,
            wordFinished = false,
            wordFailed = false,
            message = null,
        )
    }

    private fun handleGraded(task: SessionTask, item: Item, answer: SessionAnswer): TaskFeedback {
        val word = task.word
        val expectedText = expectedText(task)
        val verdict: SpellVerdict?
        val correct: Boolean
        when (task.gate) {
            Gate.CHOICE_MEANING, Gate.LISTEN_CHOICE -> {
                require(answer is SessionAnswer.Choice) {
                    "${task.gate} requires SessionAnswer.Choice, got ${answer::class.simpleName}"
                }
                val chosen = task.options.firstOrNull { it.id == answer.optionId }
                correct = chosen != null && isCorrectOption(task, chosen)
                verdict = null
            }
            Gate.SPELL, Gate.SPELL_HINT -> {
                require(answer is SessionAnswer.Spelling) {
                    "${task.gate} requires SessionAnswer.Spelling, got ${answer::class.simpleName}"
                }
                val judged = SpellJudge.judge(word.spelling, answer.input)
                verdict = judged
                correct = judged is SpellVerdict.Exact || judged is SpellVerdict.Close
            }
            Gate.INTRO -> error("INTRO is handled separately")
        }
        item.attempts += 1
        if (correct) {
            item.streak += 1
            if (task.gate == Gate.SPELL && item.streak >= config.passStreak) {
                item.finished = true
                item.mastered = true
                item.failed = false
            } else {
                item.gate = nextGate(task.gate)
                insertAt(item, config.requeueGapCorrect)
            }
        } else {
            item.errors += 1
            item.streak = 0
            if (item.errors >= config.maxWrong) {
                item.finished = true
                item.mastered = false
                item.failed = true
            } else {
                // 关卡不变，隔位重现。
                insertAt(item, config.requeueGapWrong)
            }
        }
        val message = when {
            correct -> null
            item.failed -> MESSAGE_FAILED
            else -> MESSAGE_STREAK_RESET
        }
        return TaskFeedback(
            correct = correct,
            expected = expectedText,
            translation = word.translation,
            verdict = verdict,
            streak = item.streak,
            errors = item.errors,
            wordFinished = item.finished,
            wordFailed = item.failed,
            message = message,
        )
    }

    private fun isCorrectOption(task: SessionTask, option: SessionOption): Boolean =
        option.wordId == task.wordId || (option.wordId == null && option.id == task.wordId.toString())

    private fun expectedText(task: SessionTask): String = when (task.gate) {
        Gate.CHOICE_MEANING -> task.word.firstTranslationLine()
        Gate.INTRO,
        Gate.LISTEN_CHOICE,
        Gate.SPELL_HINT,
        Gate.SPELL,
        -> task.word.spelling
    }

    private fun Item.toResult(): SessionResult {
        val rating = when {
            !mastered -> Rating.AGAIN
            errors == 0 -> Rating.GOOD
            else -> Rating.HARD
        }
        return SessionResult(
            wordId = word.id,
            rating = rating,
            errors = errors,
            finished = finished,
            mastered = mastered,
            attempts = attempts,
        )
    }

    companion object {
        const val GROUP_SIZE: Int = 4
        const val PASS_STREAK: Int = 3
        const val REQUEUE_GAP_CORRECT: Int = 2
        const val REQUEUE_GAP_WRONG: Int = 3
        const val MAX_WRONG: Int = 8
        const val OPTION_COUNT: Int = 4

        /** 自评后的初始连对：认识=2、模糊=1、忘记了/看答案=0（§5.2）。 */
        const val INITIAL_STREAK_GOOD: Int = 2
        const val INITIAL_STREAK_HARD: Int = 1
        const val INITIAL_STREAK_AGAIN: Int = 0

        /** 答错（未达错误上限）提示文案（§8 #18：「答对次数已清零」）。 */
        const val MESSAGE_STREAK_RESET: String = "答对次数已清零"

        /** 达到错误上限时的提示文案。 */
        const val MESSAGE_FAILED: String = "错误次数已达上限，本词记为未掌握"

        /**
         * SPELL_HINT 提示：首字母与长度（如「首字母 a · 共 5 个字母」）。
         * 不暴露除首字母外的其它字母。
         */
        fun hintFor(word: Word): String {
            val spelling = word.spelling.trim()
            if (spelling.isEmpty()) return "首字母 ? · 共 0 个字母"
            return "首字母 ${spelling.first()} · 共 ${spelling.length} 个字母"
        }
    }
}
