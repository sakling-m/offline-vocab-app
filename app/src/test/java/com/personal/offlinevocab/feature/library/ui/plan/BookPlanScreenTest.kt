package com.personal.offlinevocab.feature.library.ui.plan

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.model.CustomBookEntry
import com.personal.offlinevocab.core.model.CustomBookImportRequest
import com.personal.offlinevocab.core.model.LearnOutcome
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.model.UnitRange
import com.personal.offlinevocab.feature.library.LibraryTags
import com.personal.offlinevocab.feature.library.ui.LibraryUiGraph
import com.personal.offlinevocab.feature.library.ui.RecordingNavigator
import com.personal.offlinevocab.feature.library.ui.seedLibraryUiGraph
import com.personal.offlinevocab.feature.library.ui.waitForTag
import com.personal.offlinevocab.feature.library.ui.waitForText
import com.personal.offlinevocab.feature.library.ui.waitUntilIdle
import com.personal.offlinevocab.ui.components.LiquidGlassBackground
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
 * 学习计划页 Robolectric + Compose 测试（真实 ViewModel + A04 仓库 + A05 FsrsScheduler）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h2800dp-mdpi")
class BookPlanScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: LibraryUiGraph
    private lateinit var navigator: RecordingNavigator

    @Before
    fun setUp() {
        g = LibraryUiGraph(context)
        seedLibraryUiGraph(g)
        navigator = RecordingNavigator()
    }

    @After
    fun tearDown() {
        g.close()
    }

    private fun setPlanContent(bookId: Long) {
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    BookPlanRoute(
                        bookId = bookId,
                        bookRepository = g.books,
                        studyRepository = g.study,
                        settingsRepository = g.settings,
                        navigator = navigator,
                    )
                }
            }
        }
        composeRule.waitForText("词书进度")
    }

    @Test
    fun planScreen_showsProgressAndDailyPlan_switchesActive_startsLearning() {
        runBlocking {
            g.settings.setDailyNew(2)
            g.settings.setDailyReviewLimit(50)
            g.settings.setActiveBookId(2)
            g.study.commitLearnSession(
                bookId = 1,
                outcomes = listOf(LearnOutcome(1, Rating.GOOD, 0), LearnOutcome(2, Rating.GOOD, 0)),
                durationMs = 120,
            )
        }
        setPlanContent(1)

        composeRule.onAllNodesWithText("四级").assertCountEquals(2) // 顶部副标题 + 进度卡标题
        composeRule.onNodeWithText("已学 2 / 4（50%）").assertIsDisplayed()
        composeRule.onNodeWithText("50 词").assertIsDisplayed()
        composeRule.onNodeWithText("每日新词目标").assertIsDisplayed()
        composeRule.onNodeWithText("今日计划").assertIsDisplayed()
        composeRule.onNodeWithText("约 1 天").assertIsDisplayed()
        composeRule.onNodeWithText("按当前范围今日可学新词").assertIsDisplayed()
        composeRule.onNodeWithText("当前范围：整本词书").assertIsDisplayed()

        // 未设为当前词书 → 显示「设为当前词书」，点击后写入设置
        composeRule.onNodeWithTag(LibraryTags.PLAN_SET_ACTIVE).performClick()
        composeRule.waitUntilIdle { runBlocking { g.books.getActiveBookPlan()?.book?.id == 1L } }
        composeRule.waitForText("已将本书设为当前词书")
        composeRule.waitForTag(LibraryTags.PLAN_START_LEARN)
        composeRule.onNodeWithTag(LibraryTags.PLAN_SET_ACTIVE).assertDoesNotExist()
        composeRule.onNodeWithText("当前词书").assertIsDisplayed()

        // 开始学习 → 当前词书保持 1，并进入 A08 学习路由
        composeRule.onNodeWithTag(LibraryTags.PLAN_START_LEARN).assertIsEnabled().performClick()
        composeRule.waitUntilIdle { navigator.events.contains("learn") }
        composeRule.runOnIdle {
            assertEquals(1L, runBlocking { g.books.getActiveBookPlan()?.book?.id })
        }

        // 返回按钮
        composeRule.onNodeWithTag(LibraryTags.BACK_BUTTON).performClick()
        composeRule.runOnIdle { assertEquals(listOf("learn", "back"), navigator.events) }
    }

    @Test
    fun planScreen_unitRange_validationApplyAndClear() {
        setPlanContent(1)

        composeRule.onNodeWithTag(LibraryTags.PLAN_RANGE_START).performTextReplacement("4")
        composeRule.onNodeWithTag(LibraryTags.PLAN_RANGE_END).performTextReplacement("2")
        composeRule.onNodeWithTag(LibraryTags.PLAN_APPLY_RANGE).performClick()
        composeRule.waitForTag(LibraryTags.PLAN_RANGE_ERROR)
        composeRule.onNodeWithText("起始位置不能大于结束位置").assertIsDisplayed()
        assertNull(runBlocking { g.books.getUnitRange(1) })

        composeRule.onNodeWithTag(LibraryTags.PLAN_RANGE_START).performTextReplacement("1")
        composeRule.onNodeWithTag(LibraryTags.PLAN_RANGE_END).performTextReplacement("9")
        composeRule.onNodeWithTag(LibraryTags.PLAN_APPLY_RANGE).performClick()
        composeRule.waitForText("结束位置不能超过词书总词数 4")
        assertNull(runBlocking { g.books.getUnitRange(1) })

        composeRule.onNodeWithTag(LibraryTags.PLAN_RANGE_START).performTextReplacement("2")
        composeRule.onNodeWithTag(LibraryTags.PLAN_RANGE_END).performTextReplacement("3")
        composeRule.onNodeWithTag(LibraryTags.PLAN_APPLY_RANGE).performClick()
        composeRule.waitUntilIdle { runBlocking { g.books.getUnitRange(1) == UnitRange(2, 3) } }
        composeRule.waitForText("当前范围：2–3（新词 2 个）")
        composeRule.waitForText("已设置学习范围 2–3")
        composeRule.waitForText("范围内待学新词")
        val rangedPlan = runBlocking { g.books.observeBookPlan(1).first() }
        assertEquals(2, rangedPlan?.unitRangeNewCount)

        composeRule.onNodeWithTag(LibraryTags.PLAN_CLEAR_RANGE).performClick()
        composeRule.waitUntilIdle { runBlocking { g.books.getUnitRange(1) == null } }
        composeRule.waitForText("当前范围：整本词书")
        composeRule.waitForText("已恢复学习整本词书")
        val clearedPlan = runBlocking { g.books.observeBookPlan(1).first() }
        assertEquals(4, clearedPlan?.unitRangeNewCount)
    }

    @Test
    fun planScreen_resetProgressWithConfirm_keepsSharedWordStateAndReviewLogs() {
        runBlocking {
            g.study.commitLearnSession(
                bookId = 1,
                outcomes = listOf(LearnOutcome(1, Rating.GOOD, 0), LearnOutcome(2, Rating.GOOD, 0)),
                durationMs = 80,
            )
            g.books.setUnitRange(1, UnitRange(1, 2))
        }
        setPlanContent(1)
        composeRule.waitForText("当前范围：1–2（新词 0 个）")

        // 对话框取消：不做任何修改
        composeRule.onNodeWithTag(LibraryTags.PLAN_RESET_PROGRESS).performClick()
        composeRule.waitForTag(LibraryTags.DIALOG)
        composeRule.onNodeWithText("重置学习进度？").assertIsDisplayed()
        composeRule.onNodeWithTag(LibraryTags.DIALOG_CANCEL).performClick()
        composeRule.waitUntilIdle { composeRule.onAllNodesWithTag(LibraryTags.DIALOG).fetchSemanticsNodes().isEmpty() }
        assertNotNull(runBlocking { g.books.getUnitRange(1) })
        assertEquals(2, runBlocking { g.books.observeBookPlan(1).first()!!.cursor })

        // 确认重置：独占词 2 状态删除、共享词 1 保留、日志保留、游标/范围清空
        composeRule.onNodeWithTag(LibraryTags.PLAN_RESET_PROGRESS).performClick()
        composeRule.waitForTag(LibraryTags.DIALOG)
        composeRule.onNodeWithTag(LibraryTags.DIALOG_CONFIRM).performClick()
        composeRule.waitUntilIdle { runBlocking { g.books.observeBookPlan(1).first()!!.cursor == 0 } }
        composeRule.waitForText("已重置本书学习进度（共有词状态与复习记录已保留）")
        composeRule.waitForText("当前范围：整本词书")
        composeRule.waitForText("已学 1 / 4（25%）")

        composeRule.runOnIdle {
            runBlocking {
                assertEquals(0, g.books.observeBookPlan(1).first()!!.cursor)
                assertNull(g.books.observeBookPlan(1).first()!!.startedAt)
                assertNull(g.books.getUnitRange(1))
                assertNull(g.study.getStudyState(2)) // 只属于书 1
                assertNotNull(g.study.getStudyState(1)) // 与书 2 共享 → 保留
                assertEquals(2, g.db.reviewLogDao().count())
            }
        }
    }

    @Test
    fun planScreen_deleteCustomBookWithConfirm() {
        val bookId = runBlocking {
            g.books.importCustomBook(
                CustomBookImportRequest(
                    name = "待删除词书",
                    entries = listOf(CustomBookEntry("cat", "n. 猫"), CustomBookEntry("zealous", "a. 热心的")),
                )
            ).book.id
        }
        runBlocking { g.books.setActiveBook(bookId) }
        setPlanContent(bookId)
        composeRule.waitForText("删除自定义词书")

        composeRule.onNodeWithTag(LibraryTags.PLAN_DELETE_BOOK).performClick()
        composeRule.waitForTag(LibraryTags.DIALOG)
        composeRule.onNodeWithText("删除自定义词书？").assertIsDisplayed()
        composeRule.onNodeWithTag(LibraryTags.DIALOG_CONFIRM).performClick()
        composeRule.waitUntilIdle { navigator.events.contains("back") }
        composeRule.runOnIdle {
            runBlocking {
                assertNull(g.books.getBook(bookId))
                assertNull(g.books.getActiveBookPlan())
                assertNotNull(g.words.findWordBySpelling("zealous"))
            }
        }
    }

    @Test
    fun planScreen_missingBook_showsNotFoundAndBack() {
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    BookPlanRoute(
                        bookId = 999,
                        bookRepository = g.books,
                        studyRepository = g.study,
                        settingsRepository = g.settings,
                        navigator = navigator,
                    )
                }
            }
        }
        composeRule.waitForTag(LibraryTags.PLAN_NOT_FOUND)
        composeRule.onNodeWithText("词书不存在").assertIsDisplayed()
        composeRule.onNodeWithText("返回").performClick()
        composeRule.runOnIdle { assertTrue(navigator.events.contains("back")) }
    }
}
