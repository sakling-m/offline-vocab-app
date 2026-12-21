package com.personal.offlinevocab.feature.learn

import com.personal.offlinevocab.core.model.Gate
import com.personal.offlinevocab.core.model.LearnOutcome
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.SessionAnswer
import com.personal.offlinevocab.core.model.SessionConfig
import com.personal.offlinevocab.core.model.SessionTask
import com.personal.offlinevocab.core.model.SessionType
import com.personal.offlinevocab.core.model.SpellVerdict
import com.personal.offlinevocab.core.model.TaskFeedback
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.practice.SeededRandomSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SessionEngine 纯 JVM 单元测试（v2.2 §5.2 新词会话 v2）：
 * 全认识 / 全忘记 / 答错清零 / 错误上限 / 单词队列 / 重现顺序 / TTS 降级 / 评分配置 / 固定随机种子 /
 * 组末小结与评级映射。
 */
class SessionEngineTest {

    private class Recorded(val task: SessionTask, val feedback: TaskFeedback)

    private fun word(
        id: Long,
        spelling: String,
        translation: String,
        pos: String = "n:50",
        phonetic: String = "",
    ): Word = Word(
        id = id,
        spelling = spelling,
        phonetic = phonetic,
        translation = translation,
        pos = pos,
    )

    /** 4 个基础词：释义、拼写、词性互不重复，便于生成 4 个选项。 */
    private val fourWords = listOf(
        word(1, "apple", "n. 苹果", "n:60"),
        word(2, "apply", "v. 申请", "v:60"),
        word(3, "banana", "n. 香蕉", "n:50"),
        word(4, "cat", "n. 猫", "n:40"),
    )

    private fun correctOptionId(task: SessionTask): String =
        task.options.first { it.wordId == task.wordId }.id

    private fun correctAnswer(task: SessionTask, introRating: Rating = Rating.GOOD): SessionAnswer =
        when (task.gate) {
            Gate.INTRO -> SessionAnswer.SelfRating(introRating)
            Gate.CHOICE_MEANING, Gate.LISTEN_CHOICE -> SessionAnswer.Choice(correctOptionId(task))
            Gate.SPELL, Gate.SPELL_HINT -> SessionAnswer.Spelling(task.word.spelling)
        }

    private fun wrongAnswer(task: SessionTask): SessionAnswer = when (task.gate) {
        Gate.INTRO -> SessionAnswer.SelfRating(Rating.AGAIN)
        Gate.CHOICE_MEANING, Gate.LISTEN_CHOICE -> SessionAnswer.Choice("__wrong__")
        Gate.SPELL, Gate.SPELL_HINT -> SessionAnswer.Spelling("zzzzzzzzzz")
    }

    /** 全程答对（INTRO 按给定自评档），超过上限步数直接失败以避免死循环。 */
    private fun playAllCorrect(
        engine: SessionEngine,
        introRating: Rating = Rating.GOOD,
        maxSteps: Int = 500,
    ): List<Recorded> {
        val recorded = ArrayList<Recorded>()
        while (true) {
            val task = engine.currentTask ?: break
            check(recorded.size < maxSteps) { "engine did not finish within $maxSteps tasks" }
            val fb = engine.submit(correctAnswer(task, introRating))
            recorded += Recorded(task, fb)
        }
        return recorded
    }

    // ------------------------------------------------------------------ 常量与默认配置

    @Test
    fun constants_matchSpec_andConfigDefaults() {
        assertEquals(4, SessionEngine.GROUP_SIZE)
        assertEquals(3, SessionEngine.PASS_STREAK)
        assertEquals(2, SessionEngine.REQUEUE_GAP_CORRECT)
        assertEquals(3, SessionEngine.REQUEUE_GAP_WRONG)
        assertEquals(8, SessionEngine.MAX_WRONG)
        assertEquals(4, SessionEngine.OPTION_COUNT)

        val defaults = SessionConfig()
        assertEquals(SessionEngine.GROUP_SIZE, defaults.groupSize)
        assertEquals(SessionEngine.PASS_STREAK, defaults.passStreak)
        assertEquals(SessionEngine.REQUEUE_GAP_CORRECT, defaults.requeueGapCorrect)
        assertEquals(SessionEngine.REQUEUE_GAP_WRONG, defaults.requeueGapWrong)
        assertEquals(SessionEngine.MAX_WRONG, defaults.maxWrong)
        assertEquals(SessionEngine.OPTION_COUNT, defaults.optionCount)
        assertTrue(defaults.ttsAvailable)
        assertNull(defaults.seed)
        assertEquals("首字母 a · 共 5 个字母", SessionEngine.hintFor(word(1, "apple", "n. 苹果")))
        assertEquals("首字母 ? · 共 0 个字母", SessionEngine.hintFor(word(1, "  ", "n. 空")))
    }

    // ------------------------------------------------------------------ 全认识 / 全忘记 / 模糊

    @Test
    fun allKnowAndAllCorrect_eachWordCompletesWithThreeGradedAnswers() {
        val engine = SessionEngine(fourWords, SessionConfig(seed = 42L))
        val recorded = playAllCorrect(engine, introRating = Rating.GOOD)

        // 每词 4 次出题（自评 INTRO + 3 个关卡作答：看词选义 / 听音选词 / 终关无提示拼写）。
        assertEquals(16, recorded.size)
        val byWord = recorded.groupBy { it.task.wordId }
        assertEquals(setOf(1L, 2L, 3L, 4L), byWord.keys)
        byWord.forEach { (wordId, list) ->
            assertEquals(
                "word $wordId gate order",
                listOf(Gate.INTRO, Gate.CHOICE_MEANING, Gate.LISTEN_CHOICE, Gate.SPELL),
                list.map { it.task.gate },
            )
            // 每词 3 次关卡作答（不含 INTRO 自评）。
            assertEquals(3, list.count { it.task.gate != Gate.INTRO })
            assertTrue(list.dropLast(1).none { it.feedback.wordFinished })
            val finalFeedback = list.last().feedback
            assertTrue(finalFeedback.wordFinished)
            assertFalse(finalFeedback.wordFailed)
            assertTrue(finalFeedback.correct)
            // 认识初值 streak=2，再过 3 关全对 → 5。
            assertEquals(5, finalFeedback.streak)
            assertEquals(listOf(2, 3, 4, 5), list.map { it.feedback.streak })
            assertEquals(listOf(0, 0, 0, 0), list.map { it.feedback.errors })
            // INTRO 不计对错，恒为 correct=true。
            assertTrue(list.first().feedback.correct)
            assertNull(list.first().feedback.verdict)
        }
        assertEquals(12, recorded.count { it.task.gate != Gate.INTRO })

        assertTrue(engine.isComplete)
        assertNull(engine.currentTask)
        val summary = engine.summary
        assertEquals(SessionType.LEARN, summary.sessionType)
        assertEquals(4, summary.totalWords)
        assertEquals(4, summary.masteredCount)
        assertEquals(0, summary.unmasteredCount)
        assertEquals(0, summary.totalErrors)
        assertEquals(0L, summary.durationMs)
        assertEquals(listOf(1L, 2L, 3L, 4L), summary.results.map { it.wordId })
        summary.results.forEach { result ->
            assertEquals(Rating.GOOD, result.rating)
            assertEquals(0, result.errors)
            assertTrue(result.finished)
            assertTrue(result.mastered)
            assertEquals(3, result.attempts)
            assertEquals(LearnOutcome(result.wordId, Rating.GOOD, 0, mastered = true), result.toLearnOutcome())
        }
    }

    @Test
    fun firstRatingForgot_thenAllCorrect_completesInFourTasksWithStreakThree() {
        val single = listOf(word(9, "apple", "n. 苹果"))
        val engine = SessionEngine(single, SessionConfig(seed = 1L))
        val recorded = playAllCorrect(engine, introRating = Rating.AGAIN)

        // 首现「忘记了」全对 = 共 4 次出题（INTRO + 3 关；连对恰为 3 达标）。
        assertEquals(4, recorded.size)
        assertEquals(
            listOf(Gate.INTRO, Gate.CHOICE_MEANING, Gate.LISTEN_CHOICE, Gate.SPELL),
            recorded.map { it.task.gate },
        )
        assertTrue(recorded.first().feedback.correct)
        assertEquals(0, recorded.first().feedback.streak)
        assertEquals(listOf(0, 1, 2, 3), recorded.map { it.feedback.streak })
        assertTrue(recorded.last().feedback.wordFinished)
        assertEquals(3, recorded.last().feedback.streak)

        val summary = engine.summary
        assertEquals(1, summary.masteredCount)
        assertEquals(0, summary.totalErrors)
        val result = summary.results.single()
        assertEquals(Rating.GOOD, result.rating) // errors==0 且完成 → GOOD
        assertEquals(3, result.attempts)
        assertTrue(result.mastered)
    }

    @Test
    fun revealAnswer_isTreatedAsForgot_streakStartsAtZero() {
        val single = listOf(word(1, "apple", "n. 苹果"))
        val engine = SessionEngine(single, SessionConfig(seed = 1L))
        val introTask = engine.currentTask!!
        assertEquals(Gate.INTRO, introTask.gate)
        // 「看答案」= 按 AGAIN 处理（revealed=true）。
        val revealed = engine.submit(SessionAnswer.SelfRating(Rating.GOOD, revealed = true))
        assertTrue(revealed.correct)
        assertEquals(0, revealed.streak)
        val rest = playAllCorrect(engine, introRating = Rating.GOOD)
        assertEquals(listOf(1, 2, 3), rest.map { it.feedback.streak })
        assertEquals(Gate.SPELL, rest.last().task.gate)
        assertTrue(rest.last().feedback.wordFinished)
        assertEquals(Rating.GOOD, engine.summary.results.single().rating)
    }

    @Test
    fun hardSelfRating_givesInitialStreakOne_andStillFinishesAtSpell() {
        val single = listOf(word(1, "apple", "n. 苹果"))
        val engine = SessionEngine(single, SessionConfig(seed = 1L))
        val recorded = playAllCorrect(engine, introRating = Rating.HARD)
        assertEquals(4, recorded.size)
        assertEquals(listOf(Gate.INTRO, Gate.CHOICE_MEANING, Gate.LISTEN_CHOICE, Gate.SPELL), recorded.map { it.task.gate })
        assertEquals(listOf(1, 2, 3, 4), recorded.map { it.feedback.streak })
        assertTrue(recorded.last().feedback.wordFinished)
        assertEquals(0, engine.summary.totalErrors)
        assertEquals(Rating.GOOD, engine.summary.results.single().rating)
    }

    // ------------------------------------------------------------------ 队列与重现位置

    @Test
    fun requeueGapCorrectTwo_placesRequeuedWordAtQueueIndexTwo() {
        // 4 词：INTRO 后以 gap=2 插回；随后看词选义/听音选词同样 gap=2。
        val engine = SessionEngine(fourWords, SessionConfig(seed = 3L))
        val recorded = ArrayList<Recorded>()
        repeat(8) {
            val task = engine.currentTask!!
            recorded += Recorded(task, engine.submit(correctAnswer(task)))
        }
        assertEquals(
            listOf(
                1L to Gate.INTRO,
                2L to Gate.INTRO,
                3L to Gate.INTRO,
                1L to Gate.CHOICE_MEANING,
                2L to Gate.CHOICE_MEANING,
                3L to Gate.CHOICE_MEANING,
                1L to Gate.LISTEN_CHOICE,
                2L to Gate.LISTEN_CHOICE,
            ),
            recorded.map { it.task.wordId to it.task.gate },
        )
        // 第 4 个词在第 1 个词插到下标 2 后一直排在其后，直到前 3 词完成才轮到（符合 insertAt 下标 min(gap, len)）。
        val rest = playAllCorrect(engine)
        val all = recorded + rest
        assertEquals(16, all.size)
        assertEquals(setOf(1L, 2L, 3L, 4L), all.map { it.task.wordId }.toSet())
        assertEquals(4, engine.summary.masteredCount)
    }

    @Test
    fun wrongAnswer_resetsStreak_keepsGate_andRequeuesWithGapThree() {
        // 4 词：先完成 3 个 INTRO，使第 4 题处于 w1 的 CHOICE_MEANING，且待队列为 [w2, w3, w4]（长度 3）。
        val engine = SessionEngine(fourWords, SessionConfig(seed = 3L))
        repeat(3) {
            val t = engine.currentTask!!
            assertEquals(Gate.INTRO, t.gate)
            engine.submit(SessionAnswer.SelfRating(Rating.GOOD))
        }
        val task4 = engine.currentTask!!
        assertEquals(1L, task4.wordId)
        assertEquals(Gate.CHOICE_MEANING, task4.gate)

        val wrong = engine.submit(SessionAnswer.Choice("__wrong__"))
        assertFalse(wrong.correct)
        assertEquals("答对次数已清零", wrong.message)
        assertEquals(1, wrong.errors)
        assertEquals(0, wrong.streak)
        assertFalse(wrong.wordFinished)
        assertFalse(wrong.wordFailed)
        assertEquals("n. 苹果", wrong.expected)
        assertEquals("n. 苹果", wrong.translation)

        // gap=3 插入队列末尾（下标 min(3, 3) = 3）：接下来依次是 w2 G1、w3 G1、w4 INTRO，均不是 w1。
        val nextThree = ArrayList<Pair<Long, Gate>>()
        repeat(3) {
            val t = engine.currentTask!!
            nextThree += t.wordId to t.gate
            engine.submit(correctAnswer(t))
        }
        assertEquals(
            listOf(2L to Gate.CHOICE_MEANING, 3L to Gate.CHOICE_MEANING, 4L to Gate.INTRO),
            nextThree,
        )
        assertTrue(nextThree.none { it.first == 1L })
        // 全部完成后 w1 仍是 1 次错误、完成 → HARD。
        playAllCorrect(engine)
        val results = engine.summary.results.associateBy { it.wordId }
        assertEquals(Rating.HARD, results.getValue(1L).rating)
        assertEquals(1, results.getValue(1L).errors)
        assertEquals(Rating.GOOD, results.getValue(2L).rating)
        assertEquals(Rating.GOOD, results.getValue(3L).rating)
        assertEquals(Rating.GOOD, results.getValue(4L).rating)
    }

    @Test
    fun wrongAnswer_withTwoWords_requeuesAtClampedTailAndRepeatsSameGate() {
        val two = fourWords.take(2)
        val engine = SessionEngine(two, SessionConfig(seed = 5L))
        // w1 INTRO, w2 INTRO, w1 CHOICE_MEANING
        assertEquals(1L, engine.currentTask!!.wordId)
        assertEquals(Gate.INTRO, engine.currentTask!!.gate)
        engine.submit(SessionAnswer.SelfRating(Rating.GOOD))
        assertEquals(2L, engine.currentTask!!.wordId)
        engine.submit(SessionAnswer.SelfRating(Rating.GOOD))
        val choiceTask = engine.currentTask!!
        assertEquals(1L, choiceTask.wordId)
        assertEquals(Gate.CHOICE_MEANING, choiceTask.gate)

        val wrong = engine.submit(SessionAnswer.Choice("__wrong__"))
        assertFalse(wrong.correct)
        assertEquals(0, wrong.streak)
        assertEquals(1, wrong.errors)
        assertEquals("答对次数已清零", wrong.message)

        // 队列只剩 1 项时 gap 夹取到队尾：先出 w2 G1，再回到 w1 同一关（看词选义）。
        assertEquals(2L, engine.currentTask!!.wordId)
        assertEquals(Gate.CHOICE_MEANING, engine.currentTask!!.gate)
        engine.submit(correctAnswer(engine.currentTask!!))
        val repeatTask = engine.currentTask!!
        assertEquals(1L, repeatTask.wordId)
        assertEquals(Gate.CHOICE_MEANING, repeatTask.gate)

        val afterCorrect = engine.submit(correctAnswer(repeatTask))
        assertTrue(afterCorrect.correct)
        assertEquals(1, afterCorrect.streak)
        assertEquals(1, afterCorrect.errors) // 错误数保留
        assertFalse(afterCorrect.wordFinished)
        assertEquals(2L, engine.currentTask!!.wordId)
        assertEquals(Gate.LISTEN_CHOICE, engine.currentTask!!.gate)
    }

    @Test
    fun wrongAtListenChoice_repeatsSameGate_andCorrectAdvancesOneGateOnly() {
        val single = listOf(word(1, "apple", "n. 苹果"))
        val engine = SessionEngine(single, SessionConfig(seed = 2L))
        assertEquals(Gate.INTRO, engine.currentTask!!.gate)
        engine.submit(SessionAnswer.SelfRating(Rating.GOOD))
        assertEquals(Gate.CHOICE_MEANING, engine.currentTask!!.gate)
        engine.submit(correctAnswer(engine.currentTask!!)) // streak 3
        val listen = engine.currentTask!!
        assertEquals(Gate.LISTEN_CHOICE, listen.gate)
        val wrong = engine.submit(SessionAnswer.Choice("__wrong__"))
        assertEquals(0, wrong.streak)
        assertEquals(1, wrong.errors)
        assertEquals("apple", wrong.expected)
        assertFalse(wrong.wordFinished)
        val retry = engine.currentTask!!
        assertEquals(Gate.LISTEN_CHOICE, retry.gate) // 停留本关
        val ok = engine.submit(correctAnswer(retry))
        assertTrue(ok.correct)
        assertEquals(1, ok.streak)
        assertEquals(1, ok.errors)
        assertFalse(ok.wordFinished)
        // 只前进一步进入终关，而不是跳过 SPELL 直接完成。
        assertEquals(Gate.SPELL, engine.currentTask!!.gate)
    }

    // ------------------------------------------------------------------ 终关循环 / 错误累计 / 错误上限

    @Test
    fun wrongAtSpell_resetsStreak_leavesGateUnchanged_andClosesCountsCorrectly() {
        val single = listOf(word(1, "apple", "n. 苹果", phonetic = "ˈæpl"))
        val engine = SessionEngine(single, SessionConfig(seed = 11L))
        engine.submit(SessionAnswer.SelfRating(Rating.GOOD)) // streak 2 → G1
        engine.submit(correctAnswer(engine.currentTask!!)) // G1 streak 3 → G2
        engine.submit(correctAnswer(engine.currentTask!!)) // G2 streak 4 → G3
        val spell = engine.currentTask!!
        assertEquals(Gate.SPELL, spell.gate)
        assertNull(spell.hint)
        assertTrue(spell.options.isEmpty())

        val wrong = engine.submit(SessionAnswer.Spelling("zzzzz"))
        assertFalse(wrong.correct)
        assertEquals(0, wrong.streak)
        assertEquals(1, wrong.errors)
        assertFalse(wrong.wordFinished)
        assertEquals("答对次数已清零", wrong.message)
        assertTrue(wrong.verdict is SpellVerdict.Wrong)
        assertEquals("apple", wrong.expected)
        // 停留终关（1 词队列立即重现）。
        assertEquals(Gate.SPELL, engine.currentTask!!.gate)

        // Close 也算答对：apple → appl（距离 1，长度 5 容错 1）。
        val close = engine.submit(SessionAnswer.Spelling("appl"))
        assertTrue(close.correct)
        assertEquals(SpellVerdict.Close(1), close.verdict)
        assertEquals(1, close.streak)
        assertEquals(1, close.errors)
        // 连对 1 < passStreak 3：终关过关但未完成，循环回 G1。
        assertFalse(close.wordFinished)
        assertEquals(Gate.CHOICE_MEANING, engine.currentTask!!.gate)
        // 再连过 3 关（G1→G2→G3，streak 4 达标）。
        engine.submit(correctAnswer(engine.currentTask!!)) // streak 2
        engine.submit(correctAnswer(engine.currentTask!!)) // streak 3
        assertEquals(Gate.SPELL, engine.currentTask!!.gate)
        val done = engine.submit(correctAnswer(engine.currentTask!!)) // streak 4
        assertTrue(done.correct)
        assertEquals(4, done.streak)
        assertTrue(done.wordFinished)
        assertTrue(engine.isComplete)

        val summary = engine.summary
        assertEquals(1, summary.masteredCount)
        assertEquals(1, summary.totalErrors)
        val result = summary.results.single()
        assertEquals(Rating.HARD, result.rating) // errors>=1 且完成 → HARD
        assertEquals(1, result.errors)
        assertTrue(result.mastered)
        assertEquals(7, result.attempts)
    }

    @Test
    fun allForgotThenContinuousWrong_eightErrorsMarksUnmastered() {
        val single = listOf(word(1, "apple", "n. 苹果"))
        val engine = SessionEngine(single, SessionConfig(seed = 4L))
        // G0 忘记了（不计错）
        val intro = engine.submit(SessionAnswer.SelfRating(Rating.AGAIN))
        assertTrue(intro.correct)
        assertEquals(0, intro.errors)
        assertFalse(intro.wordFinished)
        assertEquals(0, intro.streak)
        assertEquals(Gate.CHOICE_MEANING, engine.currentTask!!.gate)

        for (i in 1..7) {
            val t = engine.currentTask!!
            assertEquals(Gate.CHOICE_MEANING, t.gate)
            val fb = engine.submit(SessionAnswer.Choice("__wrong__"))
            assertFalse(fb.correct)
            assertEquals(i, fb.errors)
            assertEquals(0, fb.streak)
            assertFalse(fb.wordFinished)
            assertFalse(fb.wordFailed)
            assertEquals("答对次数已清零", fb.message)
            // 队列只剩 1 词：立即以同一关卡重现（不死循环、不丢词）。
            assertEquals(1L, engine.currentTask!!.wordId)
            assertEquals(Gate.CHOICE_MEANING, engine.currentTask!!.gate)
        }
        val eighth = engine.submit(SessionAnswer.Choice("__wrong__"))
        assertFalse(eighth.correct)
        assertEquals(8, eighth.errors)
        assertEquals(0, eighth.streak)
        assertTrue(eighth.wordFinished)
        assertTrue(eighth.wordFailed)
        assertEquals(SessionEngine.MESSAGE_FAILED, eighth.message)
        assertNull(engine.currentTask)
        assertTrue(engine.isComplete)
        assertThrows(IllegalStateException::class.java) {
            engine.submit(SessionAnswer.Choice("__wrong__"))
        }

        val summary = engine.summary
        assertEquals(1, summary.totalWords)
        assertEquals(0, summary.masteredCount)
        assertEquals(1, summary.unmasteredCount)
        assertEquals(8, summary.totalErrors)
        val result = summary.results.single()
        assertEquals(1L, result.wordId)
        assertEquals(Rating.AGAIN, result.rating)
        assertEquals(8, result.errors)
        assertTrue(result.finished)
        assertFalse(result.mastered)
        assertEquals(8, result.attempts)
        assertEquals(LearnOutcome(1L, Rating.AGAIN, 8, mastered = false), result.toLearnOutcome())
    }

    @Test
    fun singleWordQueue_completesAndNeverLoopsForever() {
        val single = listOf(word(1, "apple", "n. 苹果"))
        val engine = SessionEngine(single, SessionConfig(seed = 6L))
        var steps = 0
        while (engine.currentTask != null) {
            check(steps < 20) { "single-word queue must terminate quickly" }
            engine.submit(correctAnswer(engine.currentTask!!))
            steps++
        }
        assertEquals(4, steps)
        assertEquals(3, engine.summary.results.single().attempts)
    }

    @Test
    fun summary_withMixedResults_countsMasteredUnmasteredAndKeepsInputOrder() {
        val two = listOf(
            word(1, "apple", "n. 苹果"),
            word(2, "banana", "n. 香蕉"),
        )
        val engine = SessionEngine(two, SessionConfig(seed = 8L))
        var guard = 0
        while (engine.currentTask != null) {
            check(guard++ < 200) { "engine did not finish" }
            val t = engine.currentTask!!
            val answer = if (t.wordId == 1L) {
                correctAnswer(t)
            } else if (t.gate == Gate.INTRO) {
                SessionAnswer.SelfRating(Rating.GOOD)
            } else {
                wrongAnswer(t)
            }
            engine.submit(answer)
        }
        assertEquals(2, engine.finishedCount)
        val summary = engine.summary
        assertEquals(2, summary.totalWords)
        assertEquals(1, summary.masteredCount)
        assertEquals(1, summary.unmasteredCount)
        assertEquals(8, summary.totalErrors)
        assertEquals(listOf(1L, 2L), summary.results.map { it.wordId })
        val first = summary.results[0]
        assertEquals(Rating.GOOD, first.rating)
        assertEquals(0, first.errors)
        assertTrue(first.mastered)
        val second = summary.results[1]
        assertEquals(Rating.AGAIN, second.rating)
        assertEquals(8, second.errors)
        assertFalse(second.mastered)
        assertTrue(second.finished)
    }

    // ------------------------------------------------------------------ TTS 降级 / 关卡与提示

    @Test
    fun ttsUnavailable_replacesListenChoiceWithSpellHint_andHintShowsFirstLetterAndLength() {
        val single = listOf(word(1, "apple", "n. 苹果", phonetic = "ˈæpl"))
        val engine = SessionEngine(single, SessionConfig(seed = 12L, ttsAvailable = false))
        val recorded = playAllCorrect(engine)
        assertEquals(
            listOf(Gate.INTRO, Gate.CHOICE_MEANING, Gate.SPELL_HINT, Gate.SPELL),
            recorded.map { it.task.gate },
        )
        assertTrue(recorded.none { it.task.gate == Gate.LISTEN_CHOICE })
        val hintTask = recorded[2].task
        assertEquals(Gate.SPELL_HINT, hintTask.gate)
        val hint = hintTask.hint
        assertEquals("首字母 a · 共 5 个字母", hint)
        assertTrue(hint!!.contains("a"))
        assertTrue(hint.contains("5"))
        assertTrue(hintTask.options.isEmpty())
        assertEquals(listOf(true, false, false, false), recorded.map { it.task.autoSpeak })
        val spellTask = recorded[3].task
        assertEquals(Gate.SPELL, spellTask.gate)
        assertNull(spellTask.hint)
        assertTrue(spellTask.options.isEmpty())
        assertEquals(1, engine.summary.masteredCount)
        assertEquals(Rating.GOOD, engine.summary.results.single().rating)
        // SPELL_HINT 的判定同样走 SpellJudge（见专门用例）。
        assertTrue(recorded[2].feedback.correct)
        assertEquals(SpellVerdict.Exact, recorded[2].feedback.verdict)
    }

    @Test
    fun ttsAvailable_usesListenChoiceWithFourSpellingOptions() {
        val single = listOf(word(1, "apple", "n. 苹果"))
        val engine = SessionEngine(single, SessionConfig(seed = 12L, ttsAvailable = true), candidatePool = fourWords.drop(1))
        val recorded = playAllCorrect(engine)
        assertEquals(
            listOf(Gate.INTRO, Gate.CHOICE_MEANING, Gate.LISTEN_CHOICE, Gate.SPELL),
            recorded.map { it.task.gate },
        )
        assertEquals(listOf(true, false, true, false), recorded.map { it.task.autoSpeak })
        val listen = recorded[2].task
        assertEquals(Gate.LISTEN_CHOICE, listen.gate)
        assertNull(listen.hint)
        assertEquals(4, listen.options.size)
        assertTrue(listen.options.any { it.wordId == 1L && it.text == "apple" })
        assertEquals(listen.options.size, listen.options.map { it.text }.toSet().size)
        assertEquals(listen.options.size, listen.options.map { it.id }.toSet().size)
        assertTrue(listen.options.all { it.id == it.wordId.toString() })
    }

    @Test
    fun spellHintGate_judgesWithSpellJudge_closeIsCorrect() {
        val single = listOf(word(1, "apple", "n. 苹果"))
        val engine = SessionEngine(single, SessionConfig(seed = 13L, ttsAvailable = false))
        engine.submit(SessionAnswer.SelfRating(Rating.GOOD))
        engine.submit(correctAnswer(engine.currentTask!!)) // G1
        val hintTask = engine.currentTask!!
        assertEquals(Gate.SPELL_HINT, hintTask.gate)
        val close = engine.submit(SessionAnswer.Spelling("APPLE"))
        assertEquals(SpellVerdict.Exact, close.verdict)
        assertTrue(close.correct)
        // 重新开一个引擎测试 Close（appl vs apple，距离 1 ≤ 容错 1）。
        val engine2 = SessionEngine(single, SessionConfig(seed = 13L, ttsAvailable = false))
        engine2.submit(SessionAnswer.SelfRating(Rating.GOOD))
        engine2.submit(correctAnswer(engine2.currentTask!!))
        val closeFb = engine2.submit(SessionAnswer.Spelling("appl"))
        assertEquals(SpellVerdict.Close(1), closeFb.verdict)
        assertTrue(closeFb.correct)
        assertEquals(Gate.SPELL, engine2.currentTask!!.gate)
    }

    @Test
    fun spellGate_exactOk_shortWordNoTolerance() {
        // 长度 <=3 不容错：cat → cot 距离 1 > 容错 0，判错。
        val single = listOf(word(1, "cat", "n. 猫"))
        val engine = SessionEngine(single, SessionConfig(seed = 14L, ttsAvailable = false))
        engine.submit(SessionAnswer.SelfRating(Rating.GOOD))
        engine.submit(correctAnswer(engine.currentTask!!))
        engine.submit(correctAnswer(engine.currentTask!!)) // SPELL_HINT streak 4
        assertEquals(Gate.SPELL, engine.currentTask!!.gate)
        val wrong = engine.submit(SessionAnswer.Spelling("cot"))
        assertEquals(SpellVerdict.Wrong(1), wrong.verdict)
        assertFalse(wrong.correct)
        assertEquals(1, wrong.errors)
        assertEquals("答对次数已清零", wrong.message)
        val ok = engine.submit(SessionAnswer.Spelling("cat"))
        assertEquals(SpellVerdict.Exact, ok.verdict)
        assertTrue(ok.correct)
        assertEquals(1, ok.streak)
        assertFalse(ok.wordFinished) // 连对被清零后仅 1 连对，未达 3
        assertEquals(Gate.CHOICE_MEANING, engine.currentTask!!.gate)
        // 再连过 3 关（G1 → SPELL_HINT → SPELL）才完成，最终 rated HARD。
        engine.submit(correctAnswer(engine.currentTask!!)) // G1 streak 2
        engine.submit(correctAnswer(engine.currentTask!!)) // SPELL_HINT streak 3
        assertEquals(Gate.SPELL, engine.currentTask!!.gate)
        val done = engine.submit(correctAnswer(engine.currentTask!!)) // SPELL streak 4
        assertTrue(done.correct)
        assertTrue(done.wordFinished)
        assertEquals(Rating.HARD, engine.summary.results.single().rating)
        assertEquals(1, engine.summary.results.single().errors)
    }

    // ------------------------------------------------------------------ 连对闸门可配置（3/4）

    @Test
    fun passStreakFour_fromForgot_needsExtraCycleAndFinishesAtSpell() {
        val single = listOf(word(1, "apple", "n. 苹果"))
        val engine = SessionEngine(single, SessionConfig(passStreak = 4, seed = 15L))
        val recorded = playAllCorrect(engine, introRating = Rating.AGAIN)
        assertEquals(
            listOf(
                Gate.INTRO,
                Gate.CHOICE_MEANING,
                Gate.LISTEN_CHOICE,
                Gate.SPELL, // streak 3 < 4：终关过关但未完成，循环回 G1
                Gate.CHOICE_MEANING,
                Gate.LISTEN_CHOICE,
                Gate.SPELL, // streak 6 >= 4：完成
            ),
            recorded.map { it.task.gate },
        )
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6), recorded.map { it.feedback.streak })
        assertTrue(recorded.take(6).none { it.feedback.wordFinished })
        assertTrue(recorded.last().feedback.wordFinished)
        assertEquals(0, engine.summary.totalErrors)
        assertEquals(Rating.GOOD, engine.summary.results.single().rating)
    }

    @Test
    fun passStreakFour_fromKnow_finishesOnFirstSpellVisit() {
        val single = listOf(word(1, "apple", "n. 苹果"))
        val engine = SessionEngine(single, SessionConfig(passStreak = 4, seed = 15L))
        val recorded = playAllCorrect(engine, introRating = Rating.GOOD)
        assertEquals(
            listOf(Gate.INTRO, Gate.CHOICE_MEANING, Gate.LISTEN_CHOICE, Gate.SPELL),
            recorded.map { it.task.gate },
        )
        assertEquals(listOf(2, 3, 4, 5), recorded.map { it.feedback.streak })
        assertTrue(recorded.last().feedback.wordFinished)
    }

    // ------------------------------------------------------------------ 选项生成 / 固定种子

    @Test
    fun meaningOptions_preferSamePos_excludeDuplicateFirstLine_andCapAtOptionCount() {
        val correct = word(1, "apple", "n. 苹果\nn. 苹果树", "n:90")
        val candidates = listOf(
            word(2, "banana", "n. 香蕉", "n:80"),
            word(3, "pear", "n. 梨", "n:70"),
            word(4, "peach", "n. 桃子", "n:60"),
            word(5, "apply", "v. 申请", "v:99"),
            word(6, "apricot", "n. 苹果", "n:50"), // 首行释义相同 → 排除
            word(7, "pomme", "n. 苹果", "n:40"), // 首行释义相同 → 排除
            word(8, "Apple", "n. 另一个苹果", "n:30"), // 拼写大小写相同 → 排除
        )
        val engine = SessionEngine(
            words = listOf(correct),
            config = SessionConfig(seed = 7L, optionCount = 4),
            candidatePool = candidates,
        )
        assertEquals(Gate.INTRO, engine.currentTask!!.gate)
        engine.submit(SessionAnswer.SelfRating(Rating.GOOD))
        val choiceTask = engine.currentTask!!
        assertEquals(Gate.CHOICE_MEANING, choiceTask.gate)
        assertEquals(SessionType.LEARN, choiceTask.sessionType)
        assertEquals(0, choiceTask.groupIndex)
        assertEquals(4, choiceTask.options.size)
        assertEquals(4, choiceTask.options.map { it.text }.toSet().size)
        assertEquals(4, choiceTask.options.map { it.id }.toSet().size)
        val correctOption = choiceTask.options.single { it.wordId == 1L }
        assertEquals("n. 苹果", correctOption.text)
        assertEquals("1", correctOption.id)
        // 同词性 n 的词优先：恰好需要 3 个干扰项，全部来自同词性词（排除同首行/同拼写后）。
        assertEquals(
            setOf("n. 苹果", "n. 香蕉", "n. 梨", "n. 桃子"),
            choiceTask.options.map { it.text }.toSet(),
        )
        assertTrue(choiceTask.options.all { it.id == it.wordId.toString() })
    }

    @Test
    fun spellingOptions_preferSameFirstLetterAndCloseLength() {
        val correct = word(1, "apple", "n. 苹果")
        val candidates = listOf(
            word(2, "apply", "v. 申请"), // 同首字母 a，长度差 0
            word(3, "apricot", "n. 杏"), // 同首字母 a，长度差 2
            word(4, "ant", "n. 蚂蚁"), // 同首字母 a，长度差 2
            word(5, "banana", "n. 香蕉"), // 不同首字母
            word(6, "zebra", "n. 斑马"), // 不同首字母
        )
        // ttsAvailable=true 时 G2 为 LISTEN_CHOICE（听音选词）。
        val listenEngine = SessionEngine(
            words = listOf(correct),
            config = SessionConfig(seed = 21L, optionCount = 4, ttsAvailable = true),
            candidatePool = candidates,
        )
        listenEngine.submit(SessionAnswer.SelfRating(Rating.GOOD))
        listenEngine.submit(correctAnswer(listenEngine.currentTask!!))
        val listenTask = listenEngine.currentTask!!
        assertEquals(Gate.LISTEN_CHOICE, listenTask.gate)
        assertEquals(4, listenTask.options.size)
        assertTrue(listenTask.options.any { it.wordId == 1L && it.text == "apple" })
        assertEquals(
            setOf("apple", "apply", "apricot", "ant"),
            listenTask.options.map { it.text }.toSet(),
        )
    }

    @Test
    fun fixedSeed_producesReproducibleTasksAndOptions() {
        fun snapshot(engine: SessionEngine): List<String> {
            val recorded = playAllCorrect(engine)
            return recorded.map { rec ->
                val t = rec.task
                val opts = t.options.joinToString(",") { "${it.id}:${it.text}" }
                "${t.wordId}|${t.gate}|${t.hint}|$opts"
            }
        }
        val a = SessionEngine(fourWords, SessionConfig(seed = 20261220L))
        val b = SessionEngine(fourWords, SessionConfig(seed = 20261220L))
        val snapA = snapshot(a)
        val snapB = snapshot(b)
        assertEquals(snapA, snapB)
        // 选项内容确实进入快照（4 词每组选择题有 4 个选项）。
        assertTrue(snapA.any { s -> s.split("|")[3].split(",").size == 4 })

        // config.seed 优先于注入 rng；相同 config.seed + 不同 rng 仍完全一致。
        val c = SessionEngine(fourWords, SessionConfig(seed = 20261220L), SeededRandomSource(1L))
        val d = SessionEngine(fourWords, SessionConfig(seed = 20261220L), SeededRandomSource(2L))
        assertEquals(snapA, snapshot(c))
        assertEquals(snapA, snapshot(d))

        // config.seed 为空时使用注入随机源；相同种子可复现。
        val e = SessionEngine(fourWords, SessionConfig(), SeededRandomSource(99L))
        val f = SessionEngine(fourWords, SessionConfig(), SeededRandomSource(99L))
        assertEquals(snapshot(e), snapshot(f))
    }

    @Test
    fun seed_changesOptionOrder_acrossSeeds() {
        fun meaningOptionIds(seed: Long): String {
            val engine = SessionEngine(
                words = listOf(fourWords[0]),
                config = SessionConfig(seed = seed, optionCount = 4),
                candidatePool = fourWords.drop(1),
            )
            engine.submit(SessionAnswer.SelfRating(Rating.GOOD))
            return engine.currentTask!!.options.joinToString(",") { it.id }
        }
        val base = meaningOptionIds(20261220L)
        assertTrue(base.split(",").size == 4)
        val variants = (1L..40L).map { meaningOptionIds(it) }.toSet()
        assertTrue("expected seed to influence option order, got $variants", variants.size > 1)
    }

    // ------------------------------------------------------------------ 其他边界

    @Test
    fun groupSize_capsWords_duplicateIdsDeduped_andEmptyInputIsComplete() {
        val five = fourWords + word(5, "dog", "n. 狗")
        val engine = SessionEngine(five, SessionConfig(seed = 1L))
        assertEquals(4, engine.totalWords)
        val ids = playAllCorrect(engine).map { it.task.wordId }.toSet()
        assertEquals(setOf(1L, 2L, 3L, 4L), ids)
        assertFalse(ids.contains(5L))

        val dup = listOf(
            word(1, "apple", "n. 苹果"),
            word(1, "apple", "n. 苹果"),
            word(2, "apply", "v. 申请"),
        )
        val deduped = SessionEngine(dup, SessionConfig(seed = 1L))
        assertEquals(2, deduped.totalWords)
        playAllCorrect(deduped)
        assertEquals(2, deduped.summary.results.size)

        val empty = SessionEngine(emptyList(), SessionConfig())
        assertNull(empty.currentTask)
        assertTrue(empty.isComplete)
        assertThrows(IllegalStateException::class.java) {
            empty.submit(SessionAnswer.SelfRating(Rating.GOOD))
        }
        val emptySummary = empty.summary
        assertEquals(0, emptySummary.totalWords)
        assertEquals(0, emptySummary.masteredCount)
        assertEquals(0, emptySummary.unmasteredCount)
        assertTrue(emptySummary.results.isEmpty())
    }

    @Test
    fun mismatchedAnswerTypes_throwAndDoNotMutateState() {
        val single = listOf(word(1, "apple", "n. 苹果"))
        val engine = SessionEngine(single, SessionConfig(seed = 1L))
        assertEquals(Gate.INTRO, engine.currentTask!!.gate)
        assertThrows(IllegalArgumentException::class.java) {
            engine.submit(SessionAnswer.Choice("1"))
        }
        assertEquals(Gate.INTRO, engine.currentTask!!.gate)

        engine.submit(SessionAnswer.SelfRating(Rating.GOOD))
        assertEquals(Gate.CHOICE_MEANING, engine.currentTask!!.gate)
        assertThrows(IllegalArgumentException::class.java) {
            engine.submit(SessionAnswer.SelfRating(Rating.GOOD))
        }
        assertThrows(IllegalArgumentException::class.java) {
            engine.submit(SessionAnswer.Spelling("apple"))
        }
        assertEquals(Gate.CHOICE_MEANING, engine.currentTask!!.gate)
    }

    @Test
    fun taskIncludesWordOptionsAndExpectedTexts() {
        val single = listOf(word(7, "apple", "n. 苹果\nn. 苹果树", "n:90", phonetic = "ˈæpl"))
        val engine = SessionEngine(single, SessionConfig(seed = 1L), candidatePool = fourWords.drop(1))
        val intro = engine.currentTask!!
        assertEquals(7L, intro.wordId)
        assertEquals(Gate.INTRO, intro.gate)
        assertEquals(single[0], intro.word)
        assertTrue(intro.options.isEmpty())
        assertNull(intro.hint)
        assertTrue(intro.autoSpeak)

        engine.submit(SessionAnswer.SelfRating(Rating.GOOD))
        val choice = engine.currentTask!!
        assertNotNull(choice.options.firstOrNull { it.wordId == 7L })
        val wrong = engine.submit(SessionAnswer.Choice("__none__"))
        assertEquals("n. 苹果", wrong.expected)
        assertEquals("n. 苹果\nn. 苹果树", wrong.translation)
        assertFalse(wrong.correct)
        assertEquals(1, wrong.errors)
    }
}
