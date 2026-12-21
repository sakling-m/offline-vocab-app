package com.personal.offlinevocab.feature.learn.ui

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.audio.TtsStatus
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.LearnOutcome
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.practice.SeededRandomSource
import com.personal.offlinevocab.feature.library.LearningEntryContract
import com.personal.offlinevocab.ui.components.LiquidGlassBackground
import com.personal.offlinevocab.ui.components.VocabTestTags
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A08 学习页 Robolectric + Compose 交互测试（真实 LearnViewModel + A04 仓库 + 内存 Room +
 * A05 FsrsScheduler；SpeechPlayer 用测试替身）：
 * 空态、完整一组 4 词（INTRO / 看词选义 / 听音选词 / 无提示拼写）→ 单事务落库 → 组末小结；
 * TTS 不可用降级 SPELL_HINT / Close 判定 / 答错清零提示 / HARD 映射；每日额度驱动的分组与「下一组」；
 * 中途退出确认不落库；共享 SpeechPlayer 只 stop 不 release。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h2400dp-mdpi")
class LearnScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: LearnUiGraph
    private lateinit var player: FakeSpeechPlayer
    private var exitCount = 0
    private var openBooksCount = 0

    @Before
    fun setUp() {
        g = LearnUiGraph(context)
        seedLearnUiGraph(g)
        player = FakeSpeechPlayer(TtsStatus.READY)
    }

    @After
    fun tearDown() {
        g.close()
    }

    private fun setLearnContent(
        visible: MutableState<Boolean>? = null,
        randomSeed: Long = 42L,
    ) {
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    if (visible == null || visible.value) {
                        LearnRoute(
                            bookRepository = g.books,
                            studyRepository = g.study,
                            settingsRepository = g.settings,
                            speechPlayer = player,
                            onExit = { exitCount++ },
                            onOpenBooks = { openBooksCount++ },
                            clock = g.clock,
                            randomSource = SeededRandomSource(randomSeed),
                        )
                    }
                }
            }
        }
    }

    /**
     * 通用答题驱动（按真实 UI 语义操作，不跳过任何关卡）：
     * 有「继续」先点；INTRO 点「认识」；拼写题按当前释义找到单词并输入正确拼写；选择题按当前词点击正确选项。
     * 终关（SPELL）与 SPELL_HINT 之后继续循环直到组末小结出现。
     */
    private fun completeGroup(knownWords: List<KnownWord>) {
        var steps = 0
        while (!composeRule.existsTag(LearnTags.SUMMARY)) {
            check(steps++ < 400) { "group did not complete within 400 steps" }
            composeRule.waitForIdle()
            if (composeRule.existsTag(LearnTags.SUMMARY)) break
            when {
                composeRule.existsTag(LearnTags.CONTINUE_BUTTON) -> {
                    composeRule.onNodeWithTag(LearnTags.CONTINUE_BUTTON).performClick()
                    composeRule.waitForIdle()
                }
                composeRule.existsTag(LearnTags.COMMITTING) -> {
                    composeRule.waitUntilIdle {
                        composeRule.existsTag(LearnTags.SUMMARY) || !composeRule.existsTag(LearnTags.COMMITTING)
                    }
                }
                composeRule.existsTag(VocabTestTags.RATING_GOOD) -> {
                    composeRule.onNodeWithTag(VocabTestTags.RATING_GOOD).performClick()
                    composeRule.waitForIdle()
                }
                composeRule.existsTag(VocabTestTags.SPELLING_FIELD) -> {
                    val word = knownWords.firstOrNull { composeRule.existsText(it.translationLine) }
                        ?: error("cannot determine current word on spelling gate")
                    composeRule.onNodeWithTag(VocabTestTags.SPELLING_FIELD).performTextInput(word.spelling)
                    composeRule.onNodeWithTag(VocabTestTags.SPELLING_SUBMIT).performClick()
                    composeRule.waitForIdle()
                }
                composeRule.existsTag(LearnTags.OPTION_LIST) -> {
                    val wordId = if (composeRule.existsTag(LearnTags.LISTEN_PROMPT)) {
                        val spoken = player.spoken.lastOrNull() ?: error("listen gate without auto-speak")
                        knownWords.firstOrNull { it.spelling == spoken }?.id
                            ?: error("last spoken '$spoken' not in known words")
                    } else {
                        knownWords.firstOrNull { composeRule.existsText(it.spelling) }?.id
                            ?: error("cannot determine current word on meaning gate")
                    }
                    composeRule.onNodeWithTag(LearnTags.option(wordId.toString())).performClick()
                    composeRule.waitForIdle()
                }
                else -> error("unexpected UI state while completing group")
            }
        }
    }

    // ------------------------------------------------------------------ 空态

    @Test
    fun noActiveBook_showsEmptyState_andGoToBooks() {
        setLearnContent()
        composeRule.waitForTag(VocabTestTags.EMPTY_STATE)
        composeRule.onNodeWithText("尚未选择词书").assertIsDisplayed()
        composeRule.onNodeWithText("去选书").assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(1, openBooksCount) }
        assertEquals(0, exitCount)
    }

    @Test
    fun activeBookAllLearned_showsNoNewWordsEmptyState_andReturns() {
        runBlocking {
            val all = g.study.getNextNewWords(1L, 10)
            assertEquals(6, all.size)
            g.study.commitLearnSession(
                bookId = 1L,
                outcomes = all.map { LearnOutcome(it.id, Rating.GOOD, 0, mastered = true) },
                durationMs = 100L,
                cursorPosition = null,
            )
            LearningEntryContract.prepareLearning(g.books, 1L)
        }
        setLearnContent()
        composeRule.waitForTag(VocabTestTags.EMPTY_STATE)
        composeRule.onNodeWithText("暂无新词").assertIsDisplayed()
        composeRule.onNodeWithText("「四级」的新词已全部学完，可以先去复习，或换一本词书继续学习。").assertIsDisplayed()
        composeRule.onNodeWithText("返回").performClick()
        composeRule.runOnIdle { assertEquals(1, exitCount) }
        assertEquals(0, openBooksCount)
    }

    @Test
    fun dailyGoalReached_showsDailyGoalEmptyState() {
        runBlocking {
            g.settings.setDailyNew(2)
            val next = g.study.getNextNewWords(1L, 2)
            assertEquals(listOf("apple", "apply"), next.map { it.spelling })
            g.study.commitLearnSession(
                bookId = 1L,
                outcomes = next.map { LearnOutcome(it.id, Rating.GOOD, 0, mastered = true) },
                durationMs = 0L,
                cursorPosition = null,
            )
            LearningEntryContract.prepareLearning(g.books, 1L)
        }
        setLearnContent()
        composeRule.waitForTag(VocabTestTags.EMPTY_STATE)
        composeRule.onNodeWithText("今日新词已完成").assertIsDisplayed()
        composeRule.onNodeWithText("今日已学 2 / 2 个新词，明天再来，或先复习已学单词。").assertIsDisplayed()
    }

    // ------------------------------------------------------------------ 完整一组（TTS 可用）

    @Test
    fun completeFourWordGroup_ttsReady_commitsToDb_showsSummaryDotsAndRate() {
        runBlocking { LearningEntryContract.prepareLearning(g.books, 1L) }
        setLearnContent()
        composeRule.waitForTag(VocabTestTags.RATING_GOOD)
        composeRule.waitForText("第 1 组 · 已完成 0/4 词")
        composeRule.onNodeWithText("当前词书：四级").assertIsDisplayed()
        assertTrue(composeRule.existsTag(VocabTestTags.PROGRESS_DOTS))
        // 语速取设置 speechRate（默认 1.0）。
        composeRule.waitUntilIdle { player.rateHistory.isNotEmpty() }
        assertEquals(1.0f, player.rate, 0.0001f)

        // 推进假时钟 15 秒校验 durationMs。
        composeRule.runOnIdle { g.clock.current = LEARN_UI_T0 + 15_000L }
        completeGroup(KNOWN_WORDS)

        composeRule.waitForTag(LearnTags.SUMMARY)
        composeRule.onNodeWithText("本组学习完成").assertIsDisplayed()
        composeRule.onNodeWithText("通关 4 词 · 未掌握 0 词 · 错误 0 次 · 用时 15.0 秒").assertIsDisplayed()
        KNOWN_WORDS.take(4).forEach { w ->
            composeRule.onNodeWithTag(LearnTags.summaryWord(w.id)).assertExists()
        }
        composeRule.onAllNodesWithTag(VocabTestTags.PROGRESS_DOTS).assertCountEquals(4)
        composeRule.onNodeWithTag(LearnTags.NEXT_GROUP_BUTTON).assertIsDisplayed()
        composeRule.onNodeWithTag(LearnTags.FINISH_BUTTON).assertIsDisplayed()
        composeRule.onNodeWithTag(LearnTags.SUMMARY_NEXT_HINT).assertDoesNotExist()

        // 自动朗读：每词 INTRO + LISTEN_CHOICE 各 1 次，共 8 次（interrupt 默认 true）。
        assertEquals(8, player.spoken.size)
        KNOWN_WORDS.take(4).forEach { w ->
            assertEquals("speak count for ${w.spelling}", 2, player.spoken.count { it == w.spelling })
        }
        assertTrue(player.spoken.all { s -> KNOWN_WORDS.take(4).any { it.spelling == s } })
        assertTrue(player.spokeWithInterrupt.all { it })

        // 单事务落库：词书进度、study_state、review_log、daily_stat。
        runBlocking {
            val plan = g.books.getActiveBookPlan()!!
            assertEquals(4, plan.cursor)
            assertEquals(4, plan.learnedCount)
            assertEquals(2, plan.remainingNewCount)
            assertEquals(LEARN_UI_T0 + 15_000L, plan.startedAt)
            for (id in 1L..4L) {
                val st = g.study.getStudyState(id)!!
                assertEquals(CardStatus.LEARNING, st.status)
                assertEquals(1, st.reps)
            }
            val logs = g.db.reviewLogDao().getAll()
            assertEquals(4, logs.size)
            assertTrue(logs.all {
                it.sessionType == "LEARN" && it.rating == Rating.GOOD.value &&
                    it.reviewedAt == LEARN_UI_T0 + 15_000L
            })
            val stat = g.study.getDailyStat(g.clock.localDayString(LEARN_UI_T0))!!
            assertEquals(4, stat.newLearned)
            assertEquals(0, stat.againCount)
            assertEquals(15_000L, stat.durationMs)
        }

        // 完成 → onExit 回调；共享单例只 stop 不 release。
        composeRule.onNodeWithTag(LearnTags.FINISH_BUTTON).performClick()
        composeRule.runOnIdle { assertEquals(1, exitCount) }
        assertTrue(player.stopCount >= 1)
        assertEquals(0, player.releaseCount)
    }

    // ------------------------------------------------------------------ TTS 不可用降级 + 答错 + Close + HARD

    @Test
    fun ttsUnavailable_usesSpellHint_showsErrorResetAndCloseVerdict_commitsHard() {
        runBlocking { LearningEntryContract.prepareLearning(g.books, 3L) } // 单词书：仅 apple
        player.statusFlow.value = TtsStatus.UNAVAILABLE
        setLearnContent()
        composeRule.waitForTag(VocabTestTags.RATING_GOOD)
        composeRule.waitForText("当前词书：单词书")
        // TTS 不可用由 status 判断：喇叭禁用、「看答案」可用。
        composeRule.onNodeWithTag(VocabTestTags.SPEAKER_BUTTON).assertIsNotEnabled()
        composeRule.onNodeWithText("看答案").assertIsDisplayed()

        // INTRO 认识 → 反馈 → 看词选义。
        composeRule.onNodeWithTag(VocabTestTags.RATING_GOOD).performClick()
        composeRule.waitForTag(LearnTags.CONTINUE_BUTTON)
        composeRule.waitForText("认识 · 接下来看词选义")
        composeRule.onNodeWithTag(LearnTags.CONTINUE_BUTTON).performClick()
        composeRule.waitForText("选择正确的中文释义")
        composeRule.onNodeWithTag(LearnTags.option("1")).performClick()
        composeRule.waitForTag(LearnTags.CONTINUE_BUTTON)
        composeRule.onNodeWithText("回答正确").assertIsDisplayed()
        composeRule.onNodeWithTag(LearnTags.CONTINUE_BUTTON).performClick()

        // G2 降级为 SPELL_HINT：首字母 + 长度提示，绝不出现听音选词。
        composeRule.waitForText("拼写：根据释义和首字母提示写出英文单词")
        composeRule.waitForText("首字母 a · 共 5 个字母")
        composeRule.onNodeWithTag(LearnTags.LISTEN_PROMPT).assertDoesNotExist()
        composeRule.onNodeWithTag(VocabTestTags.MEANING_LIST).assertIsDisplayed()
        assertTrue(player.spoken.isEmpty())

        // 答错：停留本关，显示「答对次数已清零」。
        composeRule.onNodeWithTag(VocabTestTags.SPELLING_FIELD).performTextInput("zzzzz")
        composeRule.onNodeWithTag(VocabTestTags.SPELLING_SUBMIT).performClick()
        composeRule.waitForTag(VocabTestTags.SPELLING_FEEDBACK)
        composeRule.onNodeWithTag(VocabTestTags.SPELLING_FEEDBACK).assertTextEquals("拼写错误")
        composeRule.onNodeWithTag(LearnTags.FEEDBACK_MESSAGE).assertTextEquals("答对次数已清零")
        composeRule.onNodeWithText("正确答案：apple").assertIsDisplayed()
        composeRule.onNodeWithTag(LearnTags.CONTINUE_BUTTON).performClick()

        // 同一关立即重现（单词队列）：Close 也算答对。
        composeRule.waitUntilIdle {
            composeRule.existsTag(VocabTestTags.SPELLING_FIELD) && !composeRule.existsTag(LearnTags.CONTINUE_BUTTON)
        }
        composeRule.waitForText("拼写：根据释义和首字母提示写出英文单词")
        composeRule.onNodeWithTag(VocabTestTags.SPELLING_FIELD).performTextInput("appl")
        composeRule.onNodeWithTag(VocabTestTags.SPELLING_SUBMIT).performClick()
        composeRule.waitForTag(VocabTestTags.SPELLING_FEEDBACK)
        composeRule.onNodeWithTag(VocabTestTags.SPELLING_FEEDBACK)
            .assertTextEquals("拼写正确（与正确拼写相差 1 个字母）")
        composeRule.onNodeWithTag(LearnTags.CONTINUE_BUTTON).performClick()

        // 进入终关 SPELL：无提示、不出现听音关卡。
        composeRule.waitForText("无提示拼写：根据释义写出英文单词")
        assertFalse(composeRule.existsText("首字母 a · 共 5 个字母"))
        composeRule.onNodeWithTag(LearnTags.LISTEN_PROMPT).assertDoesNotExist()
        // 连对被清零后仅 1 连对 < 3：答对终关也不立即完成，继续循环直到达标。
        composeRule.onNodeWithTag(VocabTestTags.SPELLING_FIELD).performTextInput("apple")
        composeRule.onNodeWithTag(VocabTestTags.SPELLING_SUBMIT).performClick()
        composeRule.waitForTag(VocabTestTags.SPELLING_FEEDBACK)
        composeRule.onNodeWithTag(VocabTestTags.SPELLING_FEEDBACK).assertTextEquals("拼写正确")
        composeRule.onNodeWithTag(LearnTags.CONTINUE_BUTTON).performClick()
        completeGroup(KNOWN_WORDS)

        composeRule.waitForTag(LearnTags.SUMMARY)
        composeRule.onNodeWithText("通关 1 词 · 未掌握 0 词 · 错误 1 次 · 用时 0.0 秒").assertIsDisplayed()
        composeRule.onNodeWithTag(LearnTags.SUMMARY_NEXT_HINT).assertTextEquals("当前词书暂无更多新词")
        composeRule.onNodeWithTag(LearnTags.FINISH_BUTTON).performClick()
        composeRule.runOnIdle { assertEquals(1, exitCount) }

        // TTS 全程不可用：从未朗读；退出/销毁只 stop 不 release。
        assertTrue(player.spoken.isEmpty())
        assertTrue(player.rateHistory.isNotEmpty())
        assertEquals(1.0f, player.rate, 0.0001f)
        assertEquals(0, player.releaseCount)
        assertTrue(player.stopCount >= 1)

        // 落库：1 词、1 次错误 → HARD(2)；againCount 不计 HARD。
        runBlocking {
            val logs = g.db.reviewLogDao().getAll()
            assertEquals(1, logs.size)
            assertEquals(Rating.HARD.value, logs.single().rating)
            assertEquals("LEARN", logs.single().sessionType)
            assertEquals(CardStatus.LEARNING, g.study.getStudyState(1L)!!.status)
            val stat = g.study.getDailyStat(g.clock.localDayString(LEARN_UI_T0))!!
            assertEquals(1, stat.newLearned)
            assertEquals(0, stat.againCount)
            val plan = g.books.getActiveBookPlan()!!
            assertEquals(1, plan.cursor)
            assertEquals(1, plan.learnedCount)
            assertEquals(0, plan.remainingNewCount)
        }
    }

    // ------------------------------------------------------------------ 两组：组内切组 + 每日额度

    @Test
    fun twoGroups_respectDailyQuota_showGroupNumberAndNextGroup() {
        runBlocking {
            g.settings.setDailyNew(5)
            LearningEntryContract.prepareLearning(g.books, 1L)
        }
        setLearnContent()
        composeRule.waitForTag(VocabTestTags.RATING_GOOD)
        composeRule.waitForText("第 1 组 · 已完成 0/4 词")
        composeRule.runOnIdle { g.clock.current = LEARN_UI_T0 + 10_000L }
        completeGroup(KNOWN_WORDS)

        composeRule.waitForTag(LearnTags.SUMMARY)
        composeRule.onNodeWithText("通关 4 词 · 未掌握 0 词 · 错误 0 次 · 用时 10.0 秒").assertIsDisplayed()
        composeRule.onNodeWithTag(LearnTags.NEXT_GROUP_BUTTON).assertIsDisplayed()
        composeRule.onNodeWithTag(LearnTags.FINISH_BUTTON).assertIsDisplayed()
        composeRule.onNodeWithTag(LearnTags.SUMMARY_NEXT_HINT).assertDoesNotExist()
        runBlocking {
            assertEquals(4, g.books.getActiveBookPlan()!!.cursor)
            assertEquals(4, g.study.getDailyStat("2026-12-20")!!.newLearned)
        }

        // 下一组：今日额度只剩 1，第 2 组只取 1 词（dog，position 5）。
        composeRule.onNodeWithTag(LearnTags.NEXT_GROUP_BUTTON).performClick()
        composeRule.waitForText("第 2 组 · 已完成 0/1 词")
        composeRule.waitForTag(VocabTestTags.RATING_GOOD)
        composeRule.runOnIdle { g.clock.current = LEARN_UI_T0 + 14_000L }
        completeGroup(KNOWN_WORDS)

        composeRule.waitForTag(LearnTags.SUMMARY)
        composeRule.onNodeWithText("通关 1 词 · 未掌握 0 词 · 错误 0 次 · 用时 4.0 秒").assertIsDisplayed()
        composeRule.onNodeWithTag(LearnTags.SUMMARY_NEXT_HINT).assertTextEquals("今日新词目标（5 词）已完成")
        composeRule.onNodeWithTag(LearnTags.NEXT_GROUP_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(LearnTags.FINISH_BUTTON).assertIsDisplayed()
        composeRule.onNodeWithTag(LearnTags.FINISH_BUTTON).performClick()
        composeRule.runOnIdle { assertEquals(1, exitCount) }

        runBlocking {
            val plan = g.books.getActiveBookPlan()!!
            assertEquals(5, plan.cursor)
            assertEquals(5, plan.learnedCount)
            assertEquals(1, plan.remainingNewCount)
            val stat = g.study.getDailyStat("2026-12-20")!!
            assertEquals(5, stat.newLearned)
            assertEquals(14_000L, stat.durationMs)
            val logs = g.db.reviewLogDao().getAll()
            assertEquals(5, logs.size)
            assertTrue(logs.all { it.sessionType == "LEARN" && it.rating == Rating.GOOD.value })
            assertNotNull(g.study.getStudyState(5L))
            assertNull(g.study.getStudyState(6L))
            assertEquals(listOf("egg"), g.study.getNextNewWords(1L, 4).map { it.spelling })
        }
    }

    // ------------------------------------------------------------------ 中途退出 / 看答案 / 生命周期

    @Test
    fun exitMidSession_confirmsAndDoesNotCommit_andDisposeOnlyStopsSharedPlayer() {
        runBlocking { LearningEntryContract.prepareLearning(g.books, 3L) }
        val visible = mutableStateOf(true)
        setLearnContent(visible = visible)
        composeRule.waitForTag(VocabTestTags.RATING_GOOD)

        // 「看答案」按忘记了处理：自评 recorded、streak 0。
        composeRule.onNodeWithTag(VocabTestTags.RATING_REVEAL).performClick()
        composeRule.waitForTag(LearnTags.CONTINUE_BUTTON)
        composeRule.waitForText("忘记了（看答案）· 接下来看词选义")

        // 退出按钮 → 二次确认弹窗；取消留在本组。
        composeRule.onNodeWithTag(LearnTags.EXIT_BUTTON).performClick()
        composeRule.waitForTag(LearnTags.EXIT_DIALOG)
        composeRule.onNodeWithText("退出学习？").assertIsDisplayed()
        composeRule.onNodeWithText("本组进度不会保存，已作答内容不会写入学习记录。").assertIsDisplayed()
        composeRule.onNodeWithTag(LearnTags.EXIT_CANCEL).performClick()
        composeRule.waitUntilIdle { !composeRule.existsTag(LearnTags.EXIT_DIALOG) }
        assertEquals(0, exitCount)
        composeRule.onNodeWithTag(LearnTags.CONTINUE_BUTTON).assertExists()

        // 再次退出并确认 → 回调 onExit；中途退出不写任何学习数据。
        composeRule.onNodeWithTag(LearnTags.EXIT_BUTTON).performClick()
        composeRule.waitForTag(LearnTags.EXIT_DIALOG)
        composeRule.onNodeWithTag(LearnTags.EXIT_CONFIRM).performClick()
        composeRule.waitUntilIdle { exitCount == 1 }
        assertTrue(player.stopCount >= 1)
        assertEquals(0, player.releaseCount)
        runBlocking {
            assertEquals(0, g.db.studyDao().countStates())
            assertEquals(0, g.db.reviewLogDao().count())
            assertNull(g.study.getDailyStat("2026-12-20"))
            val plan = g.books.getActiveBookPlan()!!
            assertEquals(0, plan.cursor)
            assertNull(plan.startedAt)
            assertEquals(0, plan.learnedCount)
            assertEquals(plan.book.total, plan.remainingNewCount)
        }

        // 离开组合：SpeechPlayerEffect(releaseOnDispose = false) 只 stop 不 release 共享单例。
        val stopsBeforeDispose = player.stopCount
        composeRule.runOnIdle { visible.value = false }
        composeRule.waitForIdle()
        assertTrue("expected stop on dispose", player.stopCount > stopsBeforeDispose)
        assertEquals(0, player.releaseCount)
    }
}
