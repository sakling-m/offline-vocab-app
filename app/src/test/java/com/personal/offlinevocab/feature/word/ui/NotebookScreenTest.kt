package com.personal.offlinevocab.feature.word.ui

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.practice.Proficiency
import com.personal.offlinevocab.ui.components.LiquidGlassBackground
import com.personal.offlinevocab.ui.components.VocabTestTags
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A10 生词本 / 错词页 Robolectric + Compose 交互测试（真实 NotebookViewModel + A04 仓库 + 内存 Room +
 * A05 FsrsScheduler）：
 * - 生词本标签页：addedAt 倒序、学习状态文案与圆点、点行进详情、移出后虚拟词书与列表即时刷新、空态、笔记入口；
 * - 错词标签页：真实 applyReview/logReviewVerify 日志驱动 30 天窗口与排序、错误次数/最近错误时间/状态/圆点、
 *   点行进详情、加入/移出生词本切换与虚拟词书同步、空态；
 * - 无状态内容 LOADING / ERROR（重试）/ EMPTY / notice。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h2400dp-mdpi")
class NotebookScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: WordUiGraph
    private val openedWords = mutableListOf<Long>()
    private var openNotesCount = 0

    @Before
    fun setUp() {
        g = WordUiGraph(context)
        seedWordUiGraph(g)
        openedWords.clear()
        openNotesCount = 0
    }

    @After
    fun tearDown() {
        g.close()
    }

    private fun setNotebook(initialTab: NotebookTab = NotebookTab.NOTEBOOK) {
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    NotebookRoute(
                        notebookRepository = g.notebook,
                        studyRepository = g.study,
                        onOpenWord = { openedWords += it },
                        onOpenNotes = { openNotesCount++ },
                        initialTab = initialTab,
                        clock = g.clock,
                    )
                }
            }
        }
    }

    private fun progressDotDescriptions(): List<String> =
        composeRule.onAllNodesWithTag(VocabTestTags.PROGRESS_DOTS, useUnmergedTree = true).fetchSemanticsNodes().map { node ->
            node.config[SemanticsProperties.ContentDescription].first()
        }

    private fun topOf(tag: String): Float =
        composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top

    private fun buttonText(tag: String): String =
        composeRule.onNodeWithTag(tag).fetchSemanticsNode()
            .config[SemanticsProperties.Text].first().text

    @Test
    fun notebookTab_listsEntriesWithStatusDots_removesEntry_andOpensDetailOrNotes() {
        runBlocking {
            assertTrue(g.notebook.addToNotebook(1)) // abandon（未学习）
            g.clock.current = WORD_UI_T0 + 1000
            assertTrue(g.notebook.addToNotebook(3)) // apple（随后标熟 → L7）
            g.study.markMastered(3)
        }

        setNotebook()
        composeRule.waitForTag(WordTags.NOTEBOOK_COUNT)
        composeRule.waitForText("生词本共 2 词")
        composeRule.waitForTag(WordTags.notebookRow(3))
        composeRule.waitForTag(WordTags.notebookRow(1))
        // addedAt 倒序：apple（T0+1000）在 abandon（T0）之前。
        assertTrue(topOf(WordTags.notebookRow(3)) < topOf(WordTags.notebookRow(1)))
        composeRule.onNodeWithText("n. 苹果").assertExists()
        composeRule.waitUntilIdle {
            composeRule.onAllNodesWithText("加入于 今天 10:00").fetchSemanticsNodes().size == 2
        }
        composeRule.waitUntilIdle { composeRule.existsText("已掌握") && composeRule.existsText("未学习") }
        composeRule.onNodeWithTag(WordTags.notebookRowStatus(3), useUnmergedTree = true).assertTextEquals("已掌握")
        composeRule.onNodeWithTag(WordTags.notebookRowStatus(1), useUnmergedTree = true).assertTextEquals("未学习")
        composeRule.waitUntilIdle { progressDotDescriptions() == listOf("熟练度 L7", "熟练度 L0") }

        // 点行进详情、点顶部「笔记」进笔记页。
        composeRule.onNodeWithTag(WordTags.notebookRow(1)).performClick()
        composeRule.runOnIdle { assertEquals(listOf(1L), openedWords) }
        composeRule.onNodeWithTag(WordTags.NOTEBOOK_OPEN_NOTES).performClick()
        composeRule.runOnIdle { assertEquals(1, openNotesCount) }

        // 移出 apple：行消失、计数更新、虚拟词书同步、notice 反馈。
        composeRule.onNodeWithTag(WordTags.notebookRowRemove(3)).performClick()
        composeRule.waitForText("已移出生词本「apple」")
        composeRule.waitUntilIdle {
            !composeRule.existsTag(WordTags.notebookRow(3)) && composeRule.existsText("生词本共 1 词")
        }
        composeRule.waitUntilIdle { progressDotDescriptions() == listOf("熟练度 L0") }
        runBlocking {
            assertEquals(listOf("abandon"), g.notebook.observeNotebook().first().map { it.word.spelling })
            assertEquals(1, g.notebook.observeNotebookCount().first())
            val book = g.books.getNotebookBook()
            assertEquals(1, book.total)
            assertEquals(listOf("abandon"), g.books.getBookWords(book.id).map { it.word.spelling })
        }

        // 移出最后一个词 → 空态。
        composeRule.onNodeWithTag(WordTags.notebookRowRemove(1)).performClick()
        composeRule.waitForText("已移出生词本「abandon」")
        composeRule.waitForText("生词本为空")
        composeRule.waitForTag(VocabTestTags.EMPTY_STATE)
        runBlocking {
            assertEquals(0, g.notebook.observeNotebookCount().first())
            assertEquals(0, g.books.getNotebookBook().total)
            assertTrue(g.books.getBookWords(g.books.getNotebookBook().id).isEmpty())
        }
    }

    @Test
    fun wrongTab_listsRealWrongWordsSorted_showsCountsTimesStatus_andTogglesNotebook() {
        val t0 = WORD_UI_T0
        runBlocking {
            // apple(3): 2 次 AGAIN（3 天前、1 天前）→ 2 次，最近 T0-1d。
            g.clock.current = t0 - 3 * WORD_UI_DAY_MS
            g.study.applyReview(3, Rating.AGAIN)
            g.clock.current = t0 - WORD_UI_DAY_MS
            g.study.applyReview(3, Rating.AGAIN)
            // abandon(1): 1 次 AGAIN（2 小时前）→ 1 次。
            g.clock.current = t0 - 2 * WORD_UI_HOUR_MS
            g.study.applyReview(1, Rating.AGAIN)
            // banana(5): 仅 REVIEW_VERIFY AGAIN（5 小时前），无 study_state → 未学习。
            g.clock.current = t0 - 5 * WORD_UI_HOUR_MS
            g.study.logReviewVerify(5, correct = false)
            // 当前时刻：把 abandon 加入生词本（虚拟词书 total=1）。
            g.clock.current = t0
            assertTrue(g.notebook.addToNotebook(1))
        }

        setNotebook(initialTab = NotebookTab.WRONG_WORDS)
        composeRule.waitForTag(WordTags.WRONG_COUNT)
        composeRule.waitForText("最近 30 天忘记过的单词 · 共 3 词（按错误次数排序）")
        composeRule.waitForTag(WordTags.wrongRow(5))
        composeRule.waitForTag(WordTags.wrongRow(1))
        composeRule.waitForTag(WordTags.wrongRow(3))

        // 排序：错误次数降序、同次数最近错误时间降序 → apple(3) → abandon(1) → banana(5)。
        assertTrue(topOf(WordTags.wrongRow(3)) < topOf(WordTags.wrongRow(1)))
        assertTrue(topOf(WordTags.wrongRow(1)) < topOf(WordTags.wrongRow(5)))

        // 错误次数 / 最近错误时间 / 学习状态 / 圆点。
        composeRule.onNodeWithTag(WordTags.wrongRowWrongCount(3), useUnmergedTree = true).assertTextEquals("错误 2 次")
        composeRule.onNodeWithTag(WordTags.wrongRowWrongCount(1), useUnmergedTree = true).assertTextEquals("错误 1 次")
        composeRule.onNodeWithTag(WordTags.wrongRowWrongCount(5), useUnmergedTree = true).assertTextEquals("错误 1 次")
        composeRule.onNodeWithTag(WordTags.wrongRowLastWrong(3), useUnmergedTree = true).assertTextEquals("最近错误 昨天 10:00")
        composeRule.onNodeWithTag(WordTags.wrongRowLastWrong(1), useUnmergedTree = true).assertTextEquals("最近错误 今天 08:00")
        composeRule.onNodeWithTag(WordTags.wrongRowLastWrong(5), useUnmergedTree = true).assertTextEquals("最近错误 今天 05:00")
        composeRule.waitUntilIdle {
            composeRule.existsText("重学中") && composeRule.existsText("未学习")
        }
        composeRule.onNodeWithTag(WordTags.wrongRowStatus(3), useUnmergedTree = true).assertTextEquals("重学中")
        composeRule.onNodeWithTag(WordTags.wrongRowStatus(1), useUnmergedTree = true).assertTextEquals("重学中")
        composeRule.onNodeWithTag(WordTags.wrongRowStatus(5), useUnmergedTree = true).assertTextEquals("未学习")
        val expectedDots = runBlocking {
            listOf(3L, 1L, 5L).map { id -> "熟练度 L${Proficiency.dotLevel(g.study.getStudyState(id))}" }
        }
        composeRule.waitUntilIdle { progressDotDescriptions() == expectedDots }
        assertEquals("熟练度 L0", expectedDots.last()) // banana 无学习状态

        // 初始未在生词本 → 「加入生词本」；点击后落库、虚拟词书 total=2、按钮变「移出生词本」。
        composeRule.waitUntilIdle { buttonText(WordTags.wrongRowToggle(5)) == "加入生词本" }
        composeRule.onNodeWithTag(WordTags.wrongRowToggle(5)).performClick()
        composeRule.waitForText("已加入生词本「banana」")
        composeRule.waitForTag(WordTags.NOTICE)
        composeRule.waitUntilIdle { buttonText(WordTags.wrongRowToggle(5)) == "移出生词本" }
        composeRule.waitUntilIdle { buttonText(WordTags.wrongRowToggle(1)) == "移出生词本" }
        runBlocking {
            assertTrue(g.notebook.isInNotebook(5L))
            val book = g.books.getNotebookBook()
            assertEquals(2, book.total)
            assertEquals(setOf("abandon", "banana"), g.books.getBookWords(book.id).map { it.word.spelling }.toSet())
            assertEquals(2, g.notebook.observeNotebookCount().first())
        }

        // 再次点击 → 移出生词本，虚拟词书同步回落。
        composeRule.onNodeWithTag(WordTags.wrongRowToggle(5)).performClick()
        composeRule.waitForText("已移出生词本「banana」")
        composeRule.waitUntilIdle { buttonText(WordTags.wrongRowToggle(5)) == "加入生词本" }
        runBlocking {
            assertFalse(g.notebook.isInNotebook(5L))
            val book = g.books.getNotebookBook()
            assertEquals(1, book.total)
            assertEquals(listOf("abandon"), g.books.getBookWords(book.id).map { it.word.spelling })
        }

        // 点错词行 → 进入详情。
        composeRule.onNodeWithTag(WordTags.wrongRow(1)).performClick()
        composeRule.runOnIdle { assertEquals(listOf(1L), openedWords) }

        // 切回生词本标签页：展示 abandon。
        composeRule.onNodeWithTag(WordTags.NOTEBOOK_TAB_NOTEBOOK).performClick()
        composeRule.waitForText("生词本共 1 词")
        composeRule.waitForTag(WordTags.notebookRow(1))
        assertFalse(composeRule.existsTag(WordTags.wrongRow(1)))
    }

    @Test
    fun emptyNotebookAndEmptyWrongTab_showEmptyStates_andOpenNotes() {
        setNotebook()
        composeRule.waitForText("生词本为空")
        composeRule.waitForTag(VocabTestTags.EMPTY_STATE)
        composeRule.onNodeWithTag(WordTags.NOTEBOOK_OPEN_NOTES).performClick()
        composeRule.runOnIdle { assertEquals(1, openNotesCount) }

        composeRule.onNodeWithTag(WordTags.NOTEBOOK_TAB_WRONG).performClick()
        composeRule.waitForText("暂无错词")
        composeRule.waitForTag(VocabTestTags.EMPTY_STATE)
        composeRule.onNodeWithText("最近 30 天没有「忘记了」记录的单词，继续保持。").assertExists()
        assertFalse(composeRule.existsTag(WordTags.notebookRow(1)))
    }

    @Test
    fun statelessContent_showsLoadingErrorAndNoticeStates() {
        var uiState by mutableStateOf(NotebookUiState(tab = NotebookTab.NOTEBOOK, notebookMode = WordListScreenMode.LOADING))
        var retryCount = 0
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    NotebookContent(
                        state = uiState,
                        onTabChange = {},
                        onOpenNotes = {},
                        onOpenWord = {},
                        onRemoveFromNotebook = {},
                        onToggleNotebookForWrong = {},
                        onRetry = { retryCount++ },
                    )
                }
            }
        }
        composeRule.waitForTag(WordTags.NOTEBOOK_LOADING)
        composeRule.onNodeWithText("正在加载生词本…").assertExists()

        composeRule.runOnIdle {
            uiState = NotebookUiState(
                tab = NotebookTab.NOTEBOOK,
                notebookMode = WordListScreenMode.ERROR,
                errorMessage = "加载生词本失败：磁盘异常",
            )
        }
        composeRule.waitForText("生词本加载失败")
        composeRule.waitForText("加载生词本失败：磁盘异常")
        composeRule.onNodeWithText("重试").performClick()
        composeRule.runOnIdle { assertEquals(1, retryCount) }

        composeRule.runOnIdle {
            uiState = NotebookUiState(tab = NotebookTab.WRONG_WORDS, wrongMode = WordListScreenMode.LOADING)
        }
        composeRule.waitForText("正在加载错词…")

        composeRule.runOnIdle {
            uiState = NotebookUiState(
                tab = NotebookTab.WRONG_WORDS,
                wrongMode = WordListScreenMode.ERROR,
                errorMessage = "加载错词失败：磁盘异常",
                notice = "已移出生词本「apple」",
            )
        }
        composeRule.waitForText("错词加载失败")
        composeRule.waitForText("加载错词失败：磁盘异常")
        composeRule.waitForTag(WordTags.NOTICE)
        composeRule.waitForText("已移出生词本「apple」")

        composeRule.runOnIdle {
            uiState = NotebookUiState(tab = NotebookTab.NOTEBOOK, notebookMode = WordListScreenMode.EMPTY)
        }
        composeRule.waitForText("生词本为空")
    }
}
