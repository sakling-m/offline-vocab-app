package com.personal.offlinevocab.feature.review.ui

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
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
import com.personal.offlinevocab.core.database.StudyStateEntity
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.MasteredBy
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.SessionType
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.practice.Proficiency
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.ui.components.LiquidGlassBackground
import com.personal.offlinevocab.ui.components.VocabTestTags
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * A09 复习页 Robolectric + Compose 交互测试（真实 ReviewViewModel + A04 仓库 + 内存 Room +
 * A05 FsrsScheduler；SpeechPlayer 用测试替身）：
 * - 空态与返回；
 * - 回想卡「显示答案」→ 四档评价（含「很简单」）→ 逐词 applyReview 落库；
 * - 模糊/忘记了队尾追加拼写验证卡（SpellJudge Close/Wrong）→ 只记 REVIEW_VERIFY、不改 FSRS / daily_stat；
 * - 标熟（确认/反馈）移出队列、已掌握面板（同步 L7 + masteredBy 文案）→ 恢复学习重新到期 → 继续复习；
 * - 预置 GRADUATED 已掌握词的空态展示与恢复学习；
 * - TTS（status / autoPronounce / speechRate / 手动喇叭 / 验证卡不朗读）；
 * - 中途退出已评分词保留、确认弹窗；退出/销毁只 stop 不 release（releaseOnDispose=false）；
 * - 外部标熟中途安全跳过（不调用 applyReview）；
 * - dailyReviewLimit 截断批次与「继续复习」下一批。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h2400dp-mdpi")
class ReviewScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: ReviewUiGraph
    private lateinit var player: FakeSpeechPlayer
    private var exitCount = 0

    @Before
    fun setUp() {
        g = ReviewUiGraph(context)
        seedReviewUiGraph(g)
        player = FakeSpeechPlayer(TtsStatus.READY)
    }

    @After
    fun tearDown() {
        g.close()
    }

    private fun setReviewContent(
        visible: MutableState<Boolean>? = null,
        wordRepository: WordRepository? = null,
    ) {
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    if (visible == null || visible.value) {
                        ReviewRoute(
                            bookRepository = g.books,
                            studyRepository = g.study,
                            settingsRepository = g.settings,
                            speechPlayer = player,
                            onExit = { exitCount++ },
                            clock = g.clock,
                            wordRepository = wordRepository,
                        )
                    }
                }
            }
        }
    }

    private fun progressDotDescriptions(): List<String> =
        composeRule.onAllNodesWithTag(VocabTestTags.PROGRESS_DOTS).fetchSemanticsNodes().map { node ->
            node.config[SemanticsProperties.ContentDescription].first()
        }

    private fun waitForRecallCard(spelling: String) {
        composeRule.waitUntilIdle {
            composeRule.existsText(spelling) && composeRule.existsTag(ReviewTags.REVEAL_ANSWER)
        }
    }

    private fun setClock(ms: Long) {
        composeRule.runOnIdle { g.clock.current = ms }
    }

    private fun advanceClock(deltaMs: Long) {
        composeRule.runOnIdle { g.clock.current += deltaMs }
    }

    // ------------------------------------------------------------------ 空态

    @Test
    fun noDueWords_showsEmptyState_andReturns() {
        g.clock.current = REVIEW_UI_T0
        setReviewContent()
        composeRule.waitForTag(VocabTestTags.EMPTY_STATE)
        composeRule.onNodeWithText("今日暂无到期复习").assertIsDisplayed()
        composeRule.onNodeWithText("今天没有到期的复习单词，可以去学新词或休息一下。").assertIsDisplayed()
        composeRule.onNodeWithText("返回").assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(1, exitCount) }
        assertEquals(0, player.releaseCount)
    }

    // ------------------------------------------------------------------ 主闭环：四档评价 + 验证卡 + 小结

    @Test
    fun fullSession_revealFourRatings_verifyCards_summary_andRateFromSettings() {
        seedDueWordsForReview(g, 4)
        setReviewContent()

        // 进入：回想卡隐藏释义 + 音标 + 喇叭；自动朗读 apple；语速来自设置（默认 1.0）。
        composeRule.waitForTag(ReviewTags.REVEAL_ANSWER)
        waitForRecallCard("apple")
        composeRule.waitUntilIdle { player.spoken.isNotEmpty() }
        assertEquals(listOf("apple"), player.spoken.toList())
        assertTrue(player.rateHistory.isNotEmpty())
        assertEquals(1.0f, player.rate, 0.0001f)
        composeRule.onNodeWithTag(VocabTestTags.WORD_CARD).assertIsDisplayed()
        composeRule.onNodeWithTag(VocabTestTags.SPEAKER_BUTTON).assertIsDisplayed()
        composeRule.onNodeWithText("n. 苹果").assertDoesNotExist() // 显示答案前不展示释义
        composeRule.onNodeWithTag(VocabTestTags.RATING_GOOD).assertDoesNotExist()
        composeRule.onNodeWithTag(ReviewTags.REVEAL_ANSWER).assertIsDisplayed()
        composeRule.onNodeWithTag(ReviewTags.PROGRESS_TEXT).assertTextEquals("已复习 0/4 词")
        // 进度圆点（表头 + 卡片）使用当前词学习状态（ProgressDots(state) 重载）。
        val level1 = runBlocking { Proficiency.dotLevel(g.study.getStudyState(1L)!!) }
        assertEquals(2, progressDotDescriptions().size)
        assertTrue(progressDotDescriptions().all { it == "熟练度 L$level1" })

        // 1) apple：显示答案 → 四档按钮（含「很简单」）→ EASY(4)，用时 1000ms。
        setClock(REVIEW_UI_T0 + 1_000L)
        composeRule.onNodeWithTag(ReviewTags.REVEAL_ANSWER).performClick()
        composeRule.waitForTag(VocabTestTags.RATING_GOOD)
        composeRule.onNodeWithText("n. 苹果").assertIsDisplayed()
        composeRule.onNodeWithTag(VocabTestTags.RATING_AGAIN).assertExists()
        composeRule.onNodeWithTag(VocabTestTags.RATING_HARD).assertExists()
        composeRule.onNodeWithTag(VocabTestTags.RATING_GOOD).assertExists()
        composeRule.onNodeWithTag(VocabTestTags.RATING_EASY).assertExists()
        composeRule.onNodeWithText("很简单").assertIsDisplayed()
        composeRule.onNodeWithTag(VocabTestTags.RATING_EASY).performClick()

        // 下一张：apply 回想卡（剩余到期词在前；EASY 不追加验证卡）。
        waitForRecallCard("apply")
        composeRule.waitUntilIdle { player.spoken.size == 2 }
        assertEquals(listOf("apple", "apply"), player.spoken.toList())
        composeRule.onNodeWithTag(ReviewTags.PROGRESS_TEXT).assertTextEquals("已复习 1/4 词")
        runBlocking {
            val st1 = g.study.getStudyState(1L)!!
            assertEquals(CardStatus.REVIEW, st1.status)
            assertEquals(2, st1.reps)
            val logs = g.db.reviewLogDao().getAll().filter { it.sessionType == SessionType.REVIEW.dbValue }
            assertEquals(1, logs.size)
            assertEquals(SessionType.REVIEW.dbValue, logs.single().sessionType)
            assertEquals(Rating.EASY.value, logs.single().rating)
            val stat = g.study.getDailyStat("2026-12-20")!!
            assertEquals(1, stat.reviews)
            assertEquals(0, stat.againCount)
            assertEquals(1_000L, stat.durationMs)
        }

        // 2) apply：模糊 HARD(2)，用时 1500ms → 队尾追加验证卡，但当前仍是 banana 回想卡。
        setClock(REVIEW_UI_T0 + 2_500L)
        composeRule.onNodeWithTag(ReviewTags.REVEAL_ANSWER).performClick()
        composeRule.waitForTag(VocabTestTags.RATING_HARD)
        composeRule.onNodeWithTag(VocabTestTags.RATING_HARD).performClick()
        waitForRecallCard("banana")
        composeRule.waitUntilIdle { composeRule.existsText("已复习 2/4 词 · 验证卡 0/1") }
        runBlocking {
            val st2 = g.study.getStudyState(2L)!!
            assertEquals(CardStatus.REVIEW, st2.status)
            val stat = g.study.getDailyStat("2026-12-20")!!
            assertEquals(2, stat.reviews)
            assertEquals(0, stat.againCount)
            assertEquals(2_500L, stat.durationMs)
        }

        // 3) banana：认识 GOOD(3)，用时 1000ms。
        setClock(REVIEW_UI_T0 + 3_500L)
        composeRule.onNodeWithTag(ReviewTags.REVEAL_ANSWER).performClick()
        composeRule.waitForTag(VocabTestTags.RATING_GOOD)
        composeRule.onNodeWithTag(VocabTestTags.RATING_GOOD).performClick()
        waitForRecallCard("cat")

        // 4) cat：忘记了 AGAIN(1)，用时 1500ms → RELEARNING；队尾追加验证卡。
        setClock(REVIEW_UI_T0 + 5_000L)
        composeRule.onNodeWithTag(ReviewTags.REVEAL_ANSWER).performClick()
        composeRule.waitForTag(VocabTestTags.RATING_AGAIN)
        composeRule.onNodeWithTag(VocabTestTags.RATING_AGAIN).performClick()
        composeRule.waitForTag(VocabTestTags.SPELLING_FIELD)
        composeRule.waitForText("v. 申请")
        composeRule.waitUntilIdle { composeRule.existsText("已复习 4/4 词 · 验证卡 0/2") }
        var state2AfterRating: com.personal.offlinevocab.core.model.StudyState? = null
        var state3AfterRating: com.personal.offlinevocab.core.model.StudyState? = null
        var state4AfterRating: com.personal.offlinevocab.core.model.StudyState? = null
        var statAfterRatings: com.personal.offlinevocab.core.model.DailyStat? = null
        runBlocking {
            val st3 = g.study.getStudyState(3L)!!
            assertEquals(CardStatus.REVIEW, st3.status)
            val st4 = g.study.getStudyState(4L)!!
            assertEquals(CardStatus.RELEARNING, st4.status)
            assertEquals(1, st4.lapses)
            assertEquals(2, st4.reps)
            val logs = g.db.reviewLogDao().getAll().filter { it.sessionType == SessionType.REVIEW.dbValue }
            assertEquals(4, logs.size)
            assertEquals(listOf(4, 2, 3, 1), logs.map { it.rating })
            val stat = g.study.getDailyStat("2026-12-20")!!
            assertEquals(4, stat.reviews)
            assertEquals(1, stat.againCount)
            assertEquals(5_000L, stat.durationMs)
            statAfterRatings = stat
            state2AfterRating = g.study.getStudyState(2L)!!
            state3AfterRating = st3
            state4AfterRating = st4
        }
        // 验证卡：MeaningList + SpellingField，无喇叭（不泄露拼写）、无首字母/长度提示。
        composeRule.onNodeWithTag(VocabTestTags.MEANING_LIST).assertIsDisplayed()
        composeRule.onNodeWithTag(VocabTestTags.SPEAKER_BUTTON).assertDoesNotExist()
        assertFalse(composeRule.existsText("首字母"))
        assertFalse(composeRule.existsText("apply")) // 验证卡不显示正确拼写
        composeRule.onNodeWithTag(VocabTestTags.SPELLING_SUBMIT).assertIsNotEnabled()

        // 验证 1（apply）：输入 appl → Close(1) 判对；只写 REVIEW_VERIFY，不改状态 / 统计 / 追加。
        setClock(REVIEW_UI_T0 + 5_600L)
        composeRule.onNodeWithTag(VocabTestTags.SPELLING_FIELD).performTextInput("appl")
        composeRule.onNodeWithTag(VocabTestTags.SPELLING_SUBMIT).performClick()
        composeRule.waitForTag(VocabTestTags.SPELLING_FEEDBACK)
        composeRule.onNodeWithTag(VocabTestTags.SPELLING_FEEDBACK)
            .assertTextEquals("拼写正确（与正确拼写相差 1 个字母）")
        composeRule.waitForTag(ReviewTags.VERIFY_FEEDBACK)
        composeRule.waitForText("验证正确")
        composeRule.waitForTag(ReviewTags.VERIFY_CONTINUE)
        runBlocking {
            assertEquals(state2AfterRating, g.study.getStudyState(2L))
            assertEquals(statAfterRatings, g.study.getDailyStat("2026-12-20"))
            val logs = g.db.reviewLogDao().getAll()
            val verifyLogs = logs.filter { it.sessionType == SessionType.REVIEW_VERIFY.dbValue }
            assertEquals(1, verifyLogs.size)
            assertEquals(2L, verifyLogs.single().wordId)
            assertEquals(Rating.GOOD.value, verifyLogs.single().rating)
            assertEquals(0.0, verifyLogs.single().elapsedDays, 0.0)
            assertEquals(0.0, verifyLogs.single().scheduledDays, 0.0)
            assertEquals(1, logs.count { it.wordId == 2L && it.sessionType == SessionType.REVIEW.dbValue })
        }

        // 验证 2（cat）：继续 → 队尾第二张验证卡；输入 cut → Wrong；不改状态与统计（againCount 仍为 1）。
        composeRule.onNodeWithTag(ReviewTags.VERIFY_CONTINUE).performClick()
        composeRule.waitUntilIdle {
            composeRule.existsTag(VocabTestTags.SPELLING_FIELD) &&
                composeRule.existsText("n. 猫") && !composeRule.existsText("v. 申请")
        }
        composeRule.waitUntilIdle { composeRule.existsText("已复习 4/4 词 · 验证卡 1/2") }
        setClock(REVIEW_UI_T0 + 6_300L)
        composeRule.onNodeWithTag(VocabTestTags.SPELLING_FIELD).performTextInput("cut")
        composeRule.onNodeWithTag(VocabTestTags.SPELLING_SUBMIT).performClick()
        composeRule.waitForTag(VocabTestTags.SPELLING_FEEDBACK)
        composeRule.onNodeWithTag(VocabTestTags.SPELLING_FEEDBACK).assertTextEquals("拼写错误")
        composeRule.waitForText("验证错误")
        composeRule.waitForText("正确答案：cat")
        runBlocking {
            assertEquals(state4AfterRating, g.study.getStudyState(4L))
            assertEquals(state3AfterRating, g.study.getStudyState(3L))
            assertEquals(statAfterRatings, g.study.getDailyStat("2026-12-20"))
            val logs = g.db.reviewLogDao().getAll()
            assertEquals(4, logs.count { it.sessionType == SessionType.REVIEW.dbValue })
            val verifyLogs = logs.filter { it.sessionType == SessionType.REVIEW_VERIFY.dbValue }
            assertEquals(listOf(2L, 4L), verifyLogs.map { it.wordId })
            assertEquals(listOf(Rating.GOOD.value, Rating.AGAIN.value), verifyLogs.map { it.rating })
            assertTrue(verifyLogs.all { it.elapsedDays == 0.0 && it.scheduledDays == 0.0 })
            assertEquals(1, logs.count { it.wordId == 4L && it.sessionType == SessionType.REVIEW.dbValue })
        }

        // 继续 → 小结。
        composeRule.onNodeWithTag(ReviewTags.VERIFY_CONTINUE).performClick()
        composeRule.waitForTag(ReviewTags.SUMMARY)
        composeRule.onNodeWithText("今日复习完成").assertIsDisplayed()
        composeRule.onNodeWithTag(ReviewTags.SUMMARY_STATS)
            .assertTextEquals("复习 4 词 · 已掌握 0 词 · 验证卡 1/2 正确 · 用时 6.3 秒")
        composeRule.onNodeWithTag(ReviewTags.SUMMARY_SKIPPED).assertDoesNotExist()
        composeRule.onNodeWithTag(ReviewTags.SUMMARY_NEXT_HINT).assertDoesNotExist()
        (1L..4L).forEach { id ->
            composeRule.onNodeWithTag(ReviewTags.summaryWord(id)).assertExists()
        }
        assertTrue(composeRule.existsText("很简单"))
        assertTrue(composeRule.existsText("模糊"))
        assertTrue(composeRule.existsText("认识"))
        assertTrue(composeRule.existsText("忘记了"))
        assertTrue(composeRule.existsText("验证卡：正确"))
        assertTrue(composeRule.existsText("验证卡：错误"))
        // 小结每词 ProgressDots(state) 与落库后稳定度一致（含 RELEARNING 的 cat）。
        val expectedDots = runBlocking {
            (1L..4L)
                .map { "熟练度 L" + Proficiency.dotLevel(g.study.getStudyState(it)!!) }
                .sorted()
        }
        composeRule.waitUntilIdle { progressDotDescriptions().sorted() == expectedDots }
        composeRule.onNodeWithTag(ReviewTags.MASTERED_PANEL).assertDoesNotExist()

        // 自动朗读：4 张回想卡各 1 次（interrupt=true）；验证卡不朗读；验证用时不计入 daily_stat。
        assertEquals(4, player.spoken.size)
        assertEquals(listOf("apple", "apply", "banana", "cat"), player.spoken.toList())
        assertTrue(player.spokeWithInterrupt.all { it })
        runBlocking {
            val stat = g.study.getDailyStat("2026-12-20")!!
            assertEquals(4, stat.reviews)
            assertEquals(1, stat.againCount)
            assertEquals(5_000L, stat.durationMs)
            assertEquals(6, g.db.reviewLogDao().getAll().count { it.sessionType != SessionType.LEARN.dbValue })
            assertEquals(4, g.db.reviewLogDao().getAll().count { it.sessionType == SessionType.LEARN.dbValue })
            assertTrue(g.study.getDueWords(10).isEmpty())
        }

        // 完成 → onExit；共享单例只 stop 不 release。
        composeRule.onNodeWithTag(ReviewTags.FINISH_BUTTON).performClick()
        composeRule.runOnIdle { assertEquals(1, exitCount) }
        assertTrue(player.stopCount >= 1)
        assertEquals(0, player.releaseCount)
    }

    // ------------------------------------------------------------------ 标熟 / 已掌握 / 恢复学习

    @Test
    fun markMastered_confirmAndFeedback_removesWord_resumeLearningMakesDueAgain_andStartsNewBatch() {
        seedDueWordsForReview(g, 2)
        setReviewContent()
        waitForRecallCard("apple")
        composeRule.onNodeWithTag(ReviewTags.PROGRESS_TEXT).assertTextEquals("已复习 0/2 词")

        // 标熟按钮 → 确认弹窗；取消无副作用。
        composeRule.onNodeWithTag(ReviewTags.MARK_MASTERED).performClick()
        composeRule.waitForTag(ReviewTags.MARK_MASTERED_DIALOG)
        composeRule.onNodeWithText("标熟「apple」？").assertIsDisplayed()
        composeRule.onNodeWithTag(ReviewTags.MARK_MASTERED_CANCEL).performClick()
        composeRule.waitUntilIdle { !composeRule.existsTag(ReviewTags.MARK_MASTERED_DIALOG) }
        assertEquals(CardStatus.LEARNING, runBlocking { g.study.getStudyState(1L)!!.status })
        waitForRecallCard("apple")

        // 确认标熟 → markMastered 落库、移出队列、下一张 apply + 反馈 notice。
        composeRule.onNodeWithTag(ReviewTags.MARK_MASTERED).performClick()
        composeRule.waitForTag(ReviewTags.MARK_MASTERED_DIALOG)
        composeRule.onNodeWithTag(ReviewTags.MARK_MASTERED_CONFIRM).performClick()
        waitForRecallCard("apply")
        composeRule.waitForTag(ReviewTags.NOTICE)
        composeRule.waitForText("已标熟「apple」，已移出今日复习")
        runBlocking {
            val st1 = g.study.getStudyState(1L)!!
            assertEquals(CardStatus.MASTERED, st1.status)
            assertEquals(MasteredBy.MANUAL, st1.masteredBy)
            assertEquals(REVIEW_UI_T0, st1.masteredAt)
            assertEquals(0, g.db.reviewLogDao().getAll().count { it.sessionType != SessionType.LEARN.dbValue })
            assertNull(g.study.getDailyStat("2026-12-20"))
            assertEquals(listOf(2L), g.study.getDueWords(10).map { it.word.id })
            assertEquals(1, g.study.observeDueCount().first())
            assertEquals(1, g.study.observeHomeOverview().first().masteredCount)
        }
        composeRule.onNodeWithTag(ReviewTags.PROGRESS_TEXT).assertTextEquals("已复习 0/2 词")

        // 复习剩余 apply（GOOD，800ms）→ 小结：已复习 1 词、已掌握 1 词。
        setClock(REVIEW_UI_T0 + 800L)
        composeRule.onNodeWithTag(ReviewTags.REVEAL_ANSWER).performClick()
        composeRule.waitForTag(VocabTestTags.RATING_GOOD)
        composeRule.onNodeWithTag(VocabTestTags.RATING_GOOD).performClick()
        composeRule.waitForTag(ReviewTags.SUMMARY)
        composeRule.onNodeWithTag(ReviewTags.SUMMARY_STATS)
            .assertTextEquals("复习 1 词 · 已掌握 1 词 · 验证卡 0/0 正确 · 用时 0.8 秒")
        composeRule.onNodeWithTag(ReviewTags.summaryWord(2)).assertExists()
        composeRule.onNodeWithTag(ReviewTags.summaryWord(1)).assertDoesNotExist()
        // 已掌握面板：apple 行（手动标熟 + L7 圆点 + 恢复学习按钮）。
        composeRule.waitForTag(ReviewTags.MASTERED_PANEL)
        composeRule.waitForTag(ReviewTags.masteredWord(1L))
        composeRule.onNodeWithTag(ReviewTags.masteredLabel(1L)).assertTextEquals("手动标熟")
        composeRule.waitUntilIdle { progressDotDescriptions().contains("熟练度 L7") }
        composeRule.onNodeWithTag(ReviewTags.resumeMastered(1L)).assertIsDisplayed()
        composeRule.onNodeWithTag(ReviewTags.START_NEW_BATCH).assertDoesNotExist()
        runBlocking {
            assertEquals(CardStatus.REVIEW, g.study.getStudyState(2L)!!.status)
            val logs = g.db.reviewLogDao().getAll().filter { it.sessionType == SessionType.REVIEW.dbValue }
            assertEquals(1, logs.size)
            assertEquals(2L, logs.single().wordId)
            assertEquals(Rating.GOOD.value, logs.single().rating)
            val stat = g.study.getDailyStat("2026-12-20")!!
            assertEquals(1, stat.reviews)
            assertEquals(800L, stat.durationMs)
        }

        // 恢复学习 → REVIEW / dueAt=now / 清空 mastered；从已掌握面板移除；小结提示可继续复习。
        composeRule.onNodeWithTag(ReviewTags.resumeMastered(1L)).performClick()
        composeRule.waitUntilIdle { composeRule.existsText("已恢复学习：「apple」重新加入到期复习") }
        composeRule.waitUntilIdle { !composeRule.existsTag(ReviewTags.masteredWord(1L)) }
        composeRule.waitForTag(ReviewTags.START_NEW_BATCH)
        composeRule.waitForTag(ReviewTags.SUMMARY_NEXT_HINT)
        composeRule.onNodeWithTag(ReviewTags.SUMMARY_NEXT_HINT).assertTextEquals("今日仍有到期单词，可继续复习")
        composeRule.waitUntilIdle { !composeRule.existsTag(ReviewTags.MASTERED_PANEL) }
        runBlocking {
            val st1 = g.study.getStudyState(1L)!!
            assertEquals(CardStatus.REVIEW, st1.status)
            assertEquals(REVIEW_UI_T0 + 800L, st1.dueAt)
            assertNull(st1.masteredAt)
            assertNull(st1.masteredBy)
            assertEquals(REVIEW_UI_YESTERDAY, st1.lastReviewAt) // 保留上次学习/复习时间
            val due = g.study.getDueWords(10)
            assertEquals(listOf(1L), due.map { it.word.id })
            assertEquals(1, g.study.observeDueCount().first())
            assertEquals(0, g.study.observeHomeOverview().first().masteredCount)
        }

        // 继续复习 → 重新加载到期词，仅 apple（apply 已排到未来）。
        composeRule.onNodeWithTag(ReviewTags.START_NEW_BATCH).performClick()
        waitForRecallCard("apple")
        composeRule.onNodeWithTag(ReviewTags.PROGRESS_TEXT).assertTextEquals("已复习 0/1 词")
        composeRule.waitUntilIdle { !composeRule.existsTag(ReviewTags.NOTICE) }
        // 自动朗读序列：apple（首轮）→ apply（标熟后下一张）→ apple（恢复学习后的新一批）。
        composeRule.waitUntilIdle { player.spoken.size == 3 && player.spoken.last() == "apple" }
        assertEquals(0, player.releaseCount)
    }

    @Test
    fun emptyState_withGraduatedMasteredWord_showsAutoGraduatedL7_andResumeStartsReview() {
        g.clock.current = REVIEW_UI_T0
        val past = REVIEW_UI_T0 - 5_000L
        runBlocking {
            g.db.studyDao().upsertState(
                StudyStateEntity(
                    wordId = 5L, // dog
                    status = CardStatus.MASTERED.dbValue,
                    stability = 45.0,
                    difficulty = 5.5,
                    dueAt = past,
                    lastReviewAt = past,
                    reps = 6,
                    lapses = 0,
                    masteredAt = past,
                    masteredBy = MasteredBy.GRADUATED.dbValue,
                ),
            )
        }
        setReviewContent()
        composeRule.waitForTag(VocabTestTags.EMPTY_STATE)
        composeRule.onNodeWithText("今日暂无到期复习").assertIsDisplayed()
        composeRule.waitForTag(ReviewTags.masteredWord(5L))
        composeRule.onNodeWithTag(ReviewTags.masteredLabel(5L)).assertTextEquals("自动毕业")
        composeRule.onNodeWithText("dog").assertIsDisplayed()
        composeRule.waitUntilIdle { progressDotDescriptions() == listOf("熟练度 L7") }
        composeRule.onNodeWithTag(ReviewTags.resumeMastered(5L)).assertIsDisplayed()

        // 恢复学习 → REVIEW / dueAt=now；已掌握面板移除，空态切换为「有单词重新到期」+「开始复习」。
        composeRule.onNodeWithTag(ReviewTags.resumeMastered(5L)).performClick()
        composeRule.waitForText("有单词重新到期")
        composeRule.waitUntilIdle { !composeRule.existsTag(ReviewTags.masteredWord(5L)) }
        composeRule.waitForText("开始复习")
        runBlocking {
            val resumed = g.study.getStudyState(5L)!!
            assertEquals(CardStatus.REVIEW, resumed.status)
            assertEquals(REVIEW_UI_T0, resumed.dueAt)
            assertNull(resumed.masteredAt)
            assertNull(resumed.masteredBy)
            assertEquals(past, resumed.lastReviewAt)
            assertEquals(listOf(5L), g.study.getDueWords(10).map { it.word.id })
        }
        composeRule.onNodeWithText("开始复习").performClick()
        waitForRecallCard("dog")
        composeRule.onNodeWithTag(ReviewTags.PROGRESS_TEXT).assertTextEquals("已复习 0/1 词")
        composeRule.waitUntilIdle { player.spoken.contains("dog") }

        // 中途退出：确认弹窗 → 取消留下；确认退出 → onExit；已恢复未评分的词不改状态、不写日志。
        composeRule.onNodeWithTag(ReviewTags.EXIT_BUTTON).performClick()
        composeRule.waitForTag(ReviewTags.EXIT_DIALOG)
        composeRule.waitForText("退出复习？")
        composeRule.onNodeWithTag(ReviewTags.EXIT_CANCEL).performClick()
        composeRule.waitUntilIdle { !composeRule.existsTag(ReviewTags.EXIT_DIALOG) }
        assertEquals(0, exitCount)
        composeRule.onNodeWithTag(ReviewTags.EXIT_BUTTON).performClick()
        composeRule.waitForTag(ReviewTags.EXIT_DIALOG)
        composeRule.onNodeWithTag(ReviewTags.EXIT_CONFIRM).performClick()
        composeRule.waitUntilIdle { exitCount == 1 }
        assertTrue(player.stopCount >= 1)
        assertEquals(0, player.releaseCount)
        runBlocking {
            assertEquals(0, g.db.reviewLogDao().getAll().count { it.sessionType != SessionType.LEARN.dbValue })
            assertNull(g.study.getDailyStat("2026-12-20"))
            val st = g.study.getStudyState(5L)!!
            assertEquals(CardStatus.REVIEW, st.status)
            assertEquals(REVIEW_UI_T0, st.dueAt)
        }
    }

    // ------------------------------------------------------------------ TTS

    @Test
    fun ttsUnavailable_speakerDisabled_noAutoSpeak_rateFromSettings() {
        seedDueWordsForReview(g, 1)
        runBlocking { g.settings.setSpeechRate(1.25f) }
        player.statusFlow.value = TtsStatus.UNAVAILABLE
        setReviewContent()
        waitForRecallCard("apple")
        composeRule.waitUntilIdle { player.rateHistory.isNotEmpty() }
        assertEquals(1.25f, player.rate, 0.0001f)
        composeRule.onNodeWithTag(VocabTestTags.SPEAKER_BUTTON).assertIsNotEnabled()
        assertTrue(player.spoken.isEmpty())

        composeRule.onNodeWithTag(ReviewTags.REVEAL_ANSWER).performClick()
        composeRule.waitForTag(VocabTestTags.RATING_EASY)
        composeRule.onNodeWithTag(VocabTestTags.SPEAKER_BUTTON).assertIsNotEnabled()
        composeRule.onNodeWithTag(VocabTestTags.RATING_EASY).performClick()
        composeRule.waitForTag(ReviewTags.SUMMARY)
        assertTrue(player.spoken.isEmpty())
        assertEquals(1.25f, player.rate, 0.0001f)
        assertEquals(0, player.releaseCount)
    }

    @Test
    fun autoPronounceOff_noAutoSpeak_manualSpeakerWorks_verifyCardNotSpoken() {
        seedDueWordsForReview(g, 1)
        runBlocking {
            g.settings.setAutoPronounce(false)
            g.settings.setSpeechRate(1.4f)
        }
        setReviewContent()
        waitForRecallCard("apple")
        composeRule.waitUntilIdle { player.rateHistory.isNotEmpty() }
        assertEquals(1.4f, player.rate, 0.0001f)
        assertTrue(player.spoken.isEmpty()) // 自动朗读关闭

        // 手动点喇叭仍可朗读。
        composeRule.onNodeWithTag(VocabTestTags.SPEAKER_BUTTON).assertIsDisplayed().performClick()
        composeRule.waitUntilIdle { player.spoken.size == 1 }
        assertEquals(listOf("apple"), player.spoken.toList())
        assertEquals(listOf(true), player.spokeWithInterrupt.toList())

        // 显示答案 → 忘记了 → 验证卡：不自动朗读、不显示喇叭。
        composeRule.onNodeWithTag(ReviewTags.REVEAL_ANSWER).performClick()
        composeRule.waitForTag(VocabTestTags.RATING_AGAIN)
        composeRule.onNodeWithTag(VocabTestTags.RATING_AGAIN).performClick()
        composeRule.waitForTag(VocabTestTags.SPELLING_FIELD)
        composeRule.onNodeWithTag(VocabTestTags.SPEAKER_BUTTON).assertDoesNotExist()
        assertEquals(1, player.spoken.size)
        runBlocking {
            assertEquals(1, g.db.reviewLogDao().getAll().count { it.sessionType == SessionType.REVIEW.dbValue })
        }
    }

    @Test
    fun showEnglishDefinitionSetting_showsDefinitionOnlyAfterReveal() {
        seedDueWordsForReview(g, 1)
        runBlocking { g.settings.setShowEnglishDefinition(true) }
        setReviewContent()
        waitForRecallCard("apple")
        assertFalse(composeRule.existsText("a round fruit"))
        composeRule.onNodeWithTag(ReviewTags.REVEAL_ANSWER).performClick()
        composeRule.waitForTag(VocabTestTags.RATING_GOOD)
        composeRule.waitForText("a round fruit")
        composeRule.onNodeWithText("n. 苹果").assertIsDisplayed()
    }

    // ------------------------------------------------------------------ 退出 / 生命周期

    @Test
    fun exitMidSession_confirms_keepsCommittedWords_andDisposeOnlyStopsSharedPlayer() {
        seedDueWordsForReview(g, 2)
        val visible = mutableStateOf(true)
        setReviewContent(visible = visible)
        waitForRecallCard("apple")

        // 先评价 apple（GOOD，600ms）：立即逐词落库。
        setClock(REVIEW_UI_T0 + 600L)
        composeRule.onNodeWithTag(ReviewTags.REVEAL_ANSWER).performClick()
        composeRule.waitForTag(VocabTestTags.RATING_GOOD)
        composeRule.onNodeWithTag(VocabTestTags.RATING_GOOD).performClick()
        waitForRecallCard("apply")
        runBlocking {
            assertEquals(CardStatus.REVIEW, g.study.getStudyState(1L)!!.status)
            val logs = g.db.reviewLogDao().getAll().filter { it.sessionType == SessionType.REVIEW.dbValue }
            assertEquals(1, logs.size)
            assertEquals(1L, logs.single().wordId)
            assertEquals(SessionType.REVIEW.dbValue, logs.single().sessionType)
            assertEquals(Rating.GOOD.value, logs.single().rating)
            val stat = g.study.getDailyStat("2026-12-20")!!
            assertEquals(1, stat.reviews)
            assertEquals(600L, stat.durationMs)
        }

        // 退出 → 二次确认说明已评分保存不回滚；取消留在会话。
        composeRule.onNodeWithTag(ReviewTags.EXIT_BUTTON).performClick()
        composeRule.waitForTag(ReviewTags.EXIT_DIALOG)
        composeRule.onNodeWithText("退出复习？").assertIsDisplayed()
        composeRule.onNodeWithText("已评分的单词会立即保存并生效，不会回滚；未完成的单词之后仍会到期，下次可继续复习。")
            .assertIsDisplayed()
        composeRule.onNodeWithTag(ReviewTags.EXIT_CANCEL).performClick()
        composeRule.waitUntilIdle { !composeRule.existsTag(ReviewTags.EXIT_DIALOG) }
        assertEquals(0, exitCount)
        composeRule.onNodeWithTag(ReviewTags.REVEAL_ANSWER).assertExists()

        // 再次退出并确认：回调 onExit；已评分 apple 保留生效，未完成的 apply 仍为 LEARNING 且到期。
        composeRule.onNodeWithTag(ReviewTags.EXIT_BUTTON).performClick()
        composeRule.waitForTag(ReviewTags.EXIT_DIALOG)
        composeRule.onNodeWithTag(ReviewTags.EXIT_CONFIRM).performClick()
        composeRule.waitUntilIdle { exitCount == 1 }
        assertTrue(player.stopCount >= 1)
        assertEquals(0, player.releaseCount)
        runBlocking {
            assertEquals(CardStatus.REVIEW, g.study.getStudyState(1L)!!.status)
            assertEquals(listOf(1L), g.db.reviewLogDao().getAll().filter { it.sessionType == SessionType.REVIEW.dbValue }.map { it.wordId })
            val stat = g.study.getDailyStat("2026-12-20")!!
            assertEquals(1, stat.reviews)
            assertEquals(600L, stat.durationMs)
            val applyState = g.study.getStudyState(2L)!!
            assertEquals(CardStatus.LEARNING, applyState.status)
            assertEquals(1, applyState.reps)
            assertEquals(listOf(2L), g.study.getDueWords(10).map { it.word.id })
            assertEquals(1, g.study.observeDueCount().first())
        }

        // 离开组合（页面销毁）：SpeechPlayerEffect(releaseOnDispose = false) 只 stop 不 release。
        val stopsBeforeDispose = player.stopCount
        composeRule.runOnIdle { visible.value = false }
        composeRule.waitForIdle()
        assertTrue("expected stop on dispose", player.stopCount > stopsBeforeDispose)
        assertEquals(0, player.releaseCount)
    }

    // ------------------------------------------------------------------ 外部 MASTERED 安全跳过

    @Test
    fun externalMasteredQueuedWord_isSkippedWithoutApplyReview() {
        seedDueWordsForReview(g, 2)
        setReviewContent()
        waitForRecallCard("apple")

        // 队列中的 apply 在复习过程中被外部标熟（例如 A10 详情页）。
        runBlocking { g.study.markMastered(2L) }
        setClock(REVIEW_UI_T0 + 500L)
        composeRule.onNodeWithTag(ReviewTags.REVEAL_ANSWER).performClick()
        composeRule.waitForTag(VocabTestTags.RATING_GOOD)
        composeRule.onNodeWithTag(VocabTestTags.RATING_GOOD).performClick()

        composeRule.waitForTag(ReviewTags.SUMMARY)
        composeRule.onNodeWithTag(ReviewTags.SUMMARY_STATS)
            .assertTextEquals("复习 1 词 · 已掌握 0 词 · 验证卡 0/0 正确 · 用时 0.5 秒")
        composeRule.onNodeWithTag(ReviewTags.SUMMARY_SKIPPED).assertTextEquals("跳过已掌握 1 词")
        composeRule.onNodeWithTag(ReviewTags.SUMMARY_NEXT_HINT).assertTextEquals("已跳过 1 个已掌握单词")
        runBlocking {
            val st2 = g.study.getStudyState(2L)!!
            assertEquals(CardStatus.MASTERED, st2.status)
            assertEquals(MasteredBy.MANUAL, st2.masteredBy)
            val logs = g.db.reviewLogDao().getAll().filter { it.sessionType == SessionType.REVIEW.dbValue }
            assertEquals(1, logs.size)
            assertEquals(1L, logs.single().wordId)
            assertEquals(SessionType.REVIEW.dbValue, logs.single().sessionType)
            assertEquals(1, g.study.getDailyStat("2026-12-20")!!.reviews)
        }
        // 外部标熟的 apply 出现在已掌握面板（当前词书 手动标熟 + L7）。
        composeRule.waitForTag(ReviewTags.masteredWord(2L))
        composeRule.onNodeWithTag(ReviewTags.masteredLabel(2L)).assertTextEquals("手动标熟")
    }

    @Test
    fun externalMasteredCurrentWord_isSkippedWithoutCallingApplyReview() {
        seedDueWordsForReview(g, 1)
        setReviewContent()
        waitForRecallCard("apple")

        // 当前展示的词在评价前被外部标熟：评价时应跳过，绝不调用 applyReview。
        runBlocking { g.study.markMastered(1L) }
        composeRule.onNodeWithTag(ReviewTags.REVEAL_ANSWER).performClick()
        composeRule.waitForTag(VocabTestTags.RATING_GOOD)
        composeRule.onNodeWithTag(VocabTestTags.RATING_GOOD).performClick()

        composeRule.waitForTag(ReviewTags.SUMMARY)
        composeRule.onNodeWithTag(ReviewTags.SUMMARY_STATS)
            .assertTextEquals("复习 0 词 · 已掌握 0 词 · 验证卡 0/0 正确 · 用时 0.0 秒")
        composeRule.onNodeWithTag(ReviewTags.SUMMARY_SKIPPED).assertTextEquals("跳过已掌握 1 词")
        runBlocking {
            val st1 = g.study.getStudyState(1L)!!
            assertEquals(CardStatus.MASTERED, st1.status)
            assertEquals(MasteredBy.MANUAL, st1.masteredBy)
            assertEquals(0, g.db.reviewLogDao().getAll().count { it.sessionType != SessionType.LEARN.dbValue })
            assertNull(g.study.getDailyStat("2026-12-20"))
        }
        composeRule.waitForTag(ReviewTags.masteredWord(1L))
        composeRule.onNodeWithTag(ReviewTags.masteredLabel(1L)).assertTextEquals("手动标熟")
        assertEquals(0, player.releaseCount)
    }

    // ------------------------------------------------------------------ dailyReviewLimit 截断 + 继续复习

    @Test
    fun dailyReviewLimit_truncatesBatch_summaryOffersContinueForRemainingDue() {
        seedDueWordsForReview(g, 11)
        runBlocking { g.settings.setDailyReviewLimit(10) }
        setReviewContent()
        waitForRecallCard("apple")
        composeRule.onNodeWithTag(ReviewTags.PROGRESS_TEXT).assertTextEquals("已复习 0/10 词")

        var completed = 0
        while (completed < 10) {
            composeRule.waitForTag(ReviewTags.REVEAL_ANSWER)
            composeRule.onNodeWithTag(ReviewTags.REVEAL_ANSWER).performClick()
            composeRule.waitForTag(VocabTestTags.RATING_GOOD)
            composeRule.onNodeWithTag(VocabTestTags.RATING_GOOD).performClick()
            completed += 1
            if (completed < 10) {
                composeRule.waitUntilIdle {
                    composeRule.existsText("已复习 $completed/10 词") && composeRule.existsTag(ReviewTags.REVEAL_ANSWER)
                }
            }
        }
        composeRule.waitForTag(ReviewTags.SUMMARY)
        composeRule.onNodeWithTag(ReviewTags.SUMMARY_STATS)
            .assertTextEquals("复习 10 词 · 已掌握 0 词 · 验证卡 0/0 正确 · 用时 0.0 秒")
        composeRule.onNodeWithTag(ReviewTags.SUMMARY_NEXT_HINT).assertTextEquals("今日仍有到期单词，可继续复习")
        composeRule.onNodeWithTag(ReviewTags.START_NEW_BATCH).assertIsDisplayed()
        runBlocking {
            assertEquals(10, g.db.reviewLogDao().getAll().count { it.sessionType == SessionType.REVIEW.dbValue })
            assertEquals(listOf(11L), g.study.getDueWords(10).map { it.word.id }) // 第 11 词仍到期
            assertEquals(1, g.study.observeDueCount().first())
        }

        // 继续复习 → 新一批只含第 11 词（jump）。
        composeRule.onNodeWithTag(ReviewTags.START_NEW_BATCH).performClick()
        waitForRecallCard("jump")
        composeRule.onNodeWithTag(ReviewTags.PROGRESS_TEXT).assertTextEquals("已复习 0/1 词")
        composeRule.onNodeWithTag(ReviewTags.REVEAL_ANSWER).assertExists()
        runBlocking {
            assertEquals(1, g.study.getStudyState(11L)!!.reps)
            assertEquals(10, g.db.reviewLogDao().getAll().count { it.sessionType == SessionType.REVIEW.dbValue })
        }
    }

    // ------------------------------------------------------------------ 可选 wordRepository：全局已掌握列表

    @Test
    fun withWordRepository_masteredPanel_usesGlobalMasteredQuery_andResumes() {
        g.clock.current = REVIEW_UI_T0
        runBlocking {
            // word 13 不属于当前词书（book 1），但全局已掌握：只有传入 wordRepository 的全局查询才会展示它。
            g.db.wordDao().insertWords(
                listOf(
                    com.personal.offlinevocab.core.database.WordEntity(
                        id = 13L,
                        spelling = "zealous",
                        sw = "zealous",
                        phonetic = "/ˈzeləs/",
                        definition = "full of zeal",
                        translation = "a. 热心的",
                    ),
                ),
            )
            g.db.studyDao().upsertState(
                StudyStateEntity(
                    wordId = 13L,
                    status = CardStatus.MASTERED.dbValue,
                    stability = 30.0,
                    difficulty = 5.0,
                    dueAt = REVIEW_UI_T0 - 10_000L,
                    lastReviewAt = REVIEW_UI_T0 - 10_000L,
                    reps = 4,
                    lapses = 0,
                    masteredAt = REVIEW_UI_T0 - 10_000L,
                    masteredBy = MasteredBy.MANUAL.dbValue,
                ),
            )
        }
        setReviewContent(wordRepository = g.words)
        composeRule.waitForTag(VocabTestTags.EMPTY_STATE)
        composeRule.onNodeWithText("今日暂无到期复习").assertIsDisplayed()
        composeRule.waitForTag(ReviewTags.masteredWord(13L))
        composeRule.onNodeWithText("zealous").assertIsDisplayed()
        composeRule.onNodeWithTag(ReviewTags.masteredLabel(13L)).assertTextEquals("手动标熟")
        composeRule.waitUntilIdle { progressDotDescriptions() == listOf("熟练度 L7") }

        composeRule.onNodeWithTag(ReviewTags.resumeMastered(13L)).performClick()
        composeRule.waitForText("有单词重新到期")
        runBlocking {
            val st = g.study.getStudyState(13L)!!
            assertEquals(CardStatus.REVIEW, st.status)
            assertEquals(REVIEW_UI_T0, st.dueAt)
            assertNull(st.masteredAt)
            assertNull(st.masteredBy)
            assertEquals(listOf(13L), g.study.getDueWords(10).map { it.word.id })
        }
        composeRule.waitUntilIdle { !composeRule.existsTag(ReviewTags.masteredWord(13L)) }
        assertEquals(0, player.releaseCount)
    }
}
