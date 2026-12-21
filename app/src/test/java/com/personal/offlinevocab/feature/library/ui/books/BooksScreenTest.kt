package com.personal.offlinevocab.feature.library.ui.books

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.model.BookSource
import com.personal.offlinevocab.core.model.CustomBookEntry
import com.personal.offlinevocab.core.model.CustomBookImportRequest
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.feature.library.LibraryTags
import com.personal.offlinevocab.feature.library.ui.LibraryUiGraph
import com.personal.offlinevocab.feature.library.ui.RecordingNavigator
import com.personal.offlinevocab.feature.library.ui.seedLibraryUiGraph
import com.personal.offlinevocab.feature.library.ui.waitForTag
import com.personal.offlinevocab.feature.library.ui.waitForText
import com.personal.offlinevocab.ui.components.LiquidGlassBackground
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
 * 选书页 Robolectric + Compose 测试（真实 ViewModel + A04 仓库 + 内存 Room）：
 * 显示内置/自定义/生词本词书、切换当前词书、打开计划/导入、开始学习写入当前词书并进入 A08 学习路由。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h2200dp-mdpi")
class BooksScreenTest {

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

    private fun setBooksContent() {
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    BooksRoute(
                        bookRepository = g.books,
                        settingsRepository = g.settings,
                        navigator = navigator,
                    )
                }
            }
        }
        composeRule.waitForTag(LibraryTags.bookCard(1))
    }

    @Test
    fun booksList_showsSections_switchesActive_opensPlanAndImport() {
        runBlocking {
            g.settings.setDailyNew(20)
            g.books.importCustomBook(
                CustomBookImportRequest(
                    name = "我的自定义书",
                    entries = listOf(CustomBookEntry("cat", "n. 猫"), CustomBookEntry("zealous", "a. 热心的")),
                )
            )
        }
        setBooksContent()

        // 内置两本 + 自定义一本 + 生词本虚拟词书（首次进入时自动创建系统行）
        composeRule.waitForText("我的自定义书")
        composeRule.waitForText("生词本")
        composeRule.onNodeWithText("内置词书（2）").assertIsDisplayed()
        composeRule.onNodeWithText("我的词书（1）").assertIsDisplayed()
        composeRule.onNodeWithText("系统词书").assertIsDisplayed()
        composeRule.onNodeWithTag(LibraryTags.bookCard(1)).assertIsDisplayed()
        composeRule.onNodeWithTag(LibraryTags.bookCard(2)).assertIsDisplayed()
        // 生词本为空时「开始学习」禁用
        val notebook = runBlocking { g.books.getNotebookBook() }
        composeRule.onNodeWithTag(LibraryTags.bookStartLearn(notebook.id)).assertIsNotEnabled()

        // 顶部「导入词书」→ navigator.openBookImport
        composeRule.onNodeWithTag(LibraryTags.BOOKS_IMPORT_BUTTON).performClick()
        composeRule.runOnIdle { assertEquals(listOf("import"), navigator.events) }

        // 「计划」→ navigator.openBookPlan(1)
        composeRule.onNodeWithTag(LibraryTags.bookOpenPlan(1)).performClick()
        composeRule.runOnIdle { assertEquals(listOf("import", "plan:1"), navigator.events) }

        // 「设为当前词书」把 active_book_id 写入设置并更新 UI 当前标记
        assertNull(runBlocking { g.books.getActiveBookPlan() })
        composeRule.onNodeWithTag(LibraryTags.bookSetActive(2)).performClick()
        composeRule.waitForTag(LibraryTags.BOOKS_CURRENT_CARD)
        composeRule.runOnIdle {
            assertEquals(2L, runBlocking { g.books.getActiveBookPlan()?.book?.id })
        }
        composeRule.waitForText("已将「中考」设为当前词书")
        // 中考已成为当前书 → 其卡片不再显示「设为当前词书」按钮
        composeRule.onNodeWithTag(LibraryTags.bookSetActive(2)).assertDoesNotExist()

        // 「开始学习」：先写入当前词书（1），再通知导航进入学习路由
        composeRule.onNodeWithTag(LibraryTags.bookStartLearn(1)).assertIsEnabled().performClick()
        composeRule.waitUntil(5_000) {
            composeRule.waitForIdle()
            navigator.events.contains("learn")
        }
        composeRule.runOnIdle {
            assertEquals(1L, runBlocking { g.books.getActiveBookPlan()?.book?.id })
            assertEquals(listOf("import", "plan:1", "learn"), navigator.events)
        }
    }

    @Test
    fun notebookBook_shownWithSyncedTotal_andCanStartLearningLikeNormalBook() {
        runBlocking {
            g.notebook.addToNotebook(2) // apple
            g.notebook.addToNotebook(4) // banana
            g.settings.setDailyNew(2)
        }
        setBooksContent()
        val notebookId = runBlocking { g.books.getNotebookBook().id }
        composeRule.waitForTag(LibraryTags.bookCard(notebookId))
        composeRule.waitForText("共 2 词 · 已学 0 · 已掌握 0 · 剩余新词 2")
        composeRule.onAllNodesWithText("生词本").assertCountEquals(2) // 词书名 + 类型标签
        composeRule.onNodeWithText("加入生词后自动进入本词书，可像普通词书一样学习与复习").assertIsDisplayed()

        composeRule.onNodeWithTag(LibraryTags.bookStartLearn(notebookId)).assertIsEnabled().performClick()
        composeRule.waitUntil(5_000) {
            composeRule.waitForIdle()
            navigator.events.contains("learn")
        }
        composeRule.runOnIdle {
            val active = runBlocking { g.books.getActiveBookPlan() }
            assertEquals(notebookId, active?.book?.id)
            assertTrue(active!!.book.isNotebook)
            assertEquals(BookSource.NOTEBOOK, active.book.source)
            // A08 学习入口契约：当前词书为生词本时，新词接口直接返回生词本词条
            val next = runBlocking { g.study.getNextNewWords(notebookId, 10) }
            assertEquals(listOf("apple", "banana"), next.map { it.spelling })
        }
    }

    @Test
    fun emptyCustomSection_showsImportHintEntry() {
        // 生词本未创建前的初始列表也应正常渲染；自定义为空时显示导入提示
        setBooksContent()
        composeRule.waitForText("还没有自定义词书")
        composeRule.onNodeWithTag(LibraryTags.BOOKS_IMPORT_EMPTY_BUTTON).performClick()
        composeRule.runOnIdle { assertEquals(listOf("import"), navigator.events) }
    }
}
