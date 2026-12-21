package com.personal.offlinevocab.feature.word.ui

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.model.ThemeMode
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
 * A10 全部笔记列表页 Robolectric + Compose 交互测试（真实 NotesViewModel + A04 仓库 + 内存 Room）：
 * - updatedAt 降序列表、所属单词/内容/时间/已编辑标记、点单词进详情；
 * - 行内编辑（预填原文）、空白校验错误不写库、保存后 updatedAt/排序/已编辑即时刷新；
 * - 取消编辑不改数据；删除后列表与仓库即时刷新、空态；空态与返回；无状态内容 LOADING/ERROR/notice。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h2400dp-mdpi")
class NotesScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: WordUiGraph
    private val openedWords = mutableListOf<Long>()
    private var backCount = 0

    @Before
    fun setUp() {
        g = WordUiGraph(context)
        seedWordUiGraph(g)
        openedWords.clear()
        backCount = 0
    }

    @After
    fun tearDown() {
        g.close()
    }

    private fun setNotes() {
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    NotesRoute(
                        notebookRepository = g.notebook,
                        studyRepository = g.study,
                        onOpenWord = { openedWords += it },
                        onBack = { backCount++ },
                        clock = g.clock,
                    )
                }
            }
        }
    }

    private fun topOf(tag: String): Float =
        composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top

    @Test
    fun notesList_sortedByUpdated_showsWordAndTime_andEditsDeletes() {
        val (idApple, idBanana) = runBlocking {
            val a = g.notebook.addNote(3, "apple note") // T0
            g.clock.current = WORD_UI_T0 + 1000
            val b = g.notebook.addNote(5, "banana note") // T0 + 1000
            g.clock.current = WORD_UI_T0 + 2000
            assertTrue(g.notebook.updateNote(a, "apple edited")) // updatedAt = T0 + 2000
            g.clock.current = WORD_UI_T0 + 5000
            a to b
        }

        setNotes()
        composeRule.waitForTag(WordTags.noteRow(idApple))
        composeRule.waitForTag(WordTags.noteRow(idBanana))
        // updatedAt 降序：apple edited（T0+2000）在 banana note（T0+1000）之前。
        assertTrue(topOf(WordTags.noteRow(idApple)) < topOf(WordTags.noteRow(idBanana)))
        composeRule.onNodeWithText("apple").assertExists()
        composeRule.onNodeWithText("n. 苹果").assertExists()
        composeRule.onNodeWithText("apple edited").assertExists()
        composeRule.onNodeWithText("banana").assertExists()
        composeRule.onNodeWithText("n. 香蕉").assertExists()
        composeRule.onNodeWithText("banana note").assertExists()
        // updatedAtLabel 使用注入时钟时区（Asia/Shanghai）；已编辑标记仅在 updatedAt > createdAt 时出现。
        composeRule.onNodeWithText("2026-12-20 10:00 · 已编辑").assertExists()
        composeRule.onNodeWithText("2026-12-20 10:00").assertExists()

        // 点所属单词 → 进入单词详情。
        composeRule.onNodeWithTag(WordTags.noteRowWord(idApple)).performClick()
        composeRule.runOnIdle { assertEquals(listOf(3L), openedWords) }

        // 编辑 banana：空内容 → 错误提示且不写库。
        composeRule.onNodeWithTag(WordTags.noteRowEdit(idBanana)).performClick()
        composeRule.waitForTag(WordTags.NOTE_CANCEL)
        composeRule.onNodeWithTag(WordTags.NOTE_SAVE).assertTextEquals("保存修改")
        composeRule.onNodeWithTag(WordTags.NOTE_INPUT).performTextReplacement("   ")
        composeRule.onNodeWithTag(WordTags.NOTE_SAVE).performClick()
        composeRule.waitForTag(WordTags.NOTE_ERROR)
        composeRule.onNodeWithTag(WordTags.NOTE_ERROR).assertTextEquals("笔记内容不能为空")
        runBlocking { assertEquals("banana note", g.notebook.observeAllNotes().first().first { it.note.id == idBanana }.note.content) }

        // 编辑保存：trim 落库、updatedAt 更新、排序变为 banana 在前、均显示已编辑。
        composeRule.runOnIdle { g.clock.current = WORD_UI_T0 + 60_000 }
        composeRule.onNodeWithTag(WordTags.NOTE_INPUT).performTextReplacement("  banana updated  ")
        composeRule.onNodeWithTag(WordTags.NOTE_SAVE).performClick()
        composeRule.waitForText("banana updated")
        composeRule.waitForText("笔记已更新")
        composeRule.waitUntilIdle { !composeRule.existsTag(WordTags.NOTE_CANCEL) }
        composeRule.waitUntilIdle { topOf(WordTags.noteRow(idBanana)) < topOf(WordTags.noteRow(idApple)) }
        composeRule.waitUntilIdle {
            composeRule.onAllNodesWithText("2026-12-20 10:01 · 已编辑").fetchSemanticsNodes().isNotEmpty()
        }
        runBlocking {
            val note = g.notebook.observeAllNotes().first().first { it.note.id == idBanana }.note
            assertEquals("banana updated", note.content)
            assertEquals(WORD_UI_T0 + 1000, note.createdAt)
            assertEquals(WORD_UI_T0 + 60_000, note.updatedAt)
            assertEquals("banana updated", g.words.getWordDetail(5L)!!.notes.single().content)
        }

        // 删除 apple：行消失，仓库仅剩 banana。
        composeRule.onNodeWithTag(WordTags.noteRowDelete(idApple)).performClick()
        composeRule.waitForText("笔记已删除")
        composeRule.waitUntilIdle { !composeRule.existsTag(WordTags.noteRow(idApple)) }
        runBlocking {
            assertEquals(listOf(idBanana), g.notebook.observeAllNotes().first().map { it.note.id })
            assertTrue(g.words.getWordDetail(3L)!!.notes.isEmpty())
        }

        // 删除最后一条 → 空态。
        composeRule.onNodeWithTag(WordTags.noteRowDelete(idBanana)).performClick()
        composeRule.waitForText("笔记已删除")
        composeRule.waitUntilIdle { composeRule.existsText("暂无笔记") && composeRule.existsTag(VocabTestTags.EMPTY_STATE) }
        runBlocking {
            assertTrue(g.notebook.observeAllNotes().first().isEmpty())
            assertTrue(g.notebook.observeNotes(5L).first().isEmpty())
        }
    }

    @Test
    fun editCancel_keepsOriginalContent_andBackWorks() {
        val noteId = runBlocking { g.notebook.addNote(1, "keep me") }
        setNotes()
        composeRule.waitForTag(WordTags.noteRow(noteId))
        composeRule.onNodeWithTag(WordTags.noteRowEdit(noteId)).performClick()
        composeRule.waitForTag(WordTags.NOTE_CANCEL)
        composeRule.onNodeWithTag(WordTags.NOTE_INPUT).performTextReplacement("discard me")
        composeRule.onNodeWithTag(WordTags.NOTE_CANCEL).performClick()
        composeRule.waitUntilIdle { !composeRule.existsTag(WordTags.NOTE_CANCEL) }
        composeRule.waitForText("keep me")
        assertFalse(composeRule.existsText("discard me"))
        runBlocking {
            val notes = g.notebook.observeAllNotes().first()
            assertEquals("keep me", notes.single().note.content)
            assertEquals(WORD_UI_T0, notes.single().note.updatedAt)
        }

        composeRule.onNodeWithTag(WordTags.NOTES_BACK).performClick()
        composeRule.runOnIdle { assertEquals(1, backCount) }
    }

    @Test
    fun notesEmpty_showsEmptyState() {
        setNotes()
        composeRule.waitForText("暂无笔记")
        composeRule.waitForTag(VocabTestTags.EMPTY_STATE)
        composeRule.onNodeWithText("在单词详情页可以为单词写笔记；保存后会出现在这里。").assertExists()
        assertFalse(composeRule.existsText("keep me"))
    }

    @Test
    fun statelessContent_showsLoadingErrorAndNoticeStates() {
        var uiState by mutableStateOf(NotesUiState(mode = WordListScreenMode.LOADING))
        var retryCount = 0
        var back = 0
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    NotesContent(
                        state = uiState,
                        onBack = { back++ },
                        onRetry = { retryCount++ },
                        onOpenWord = {},
                        onStartEditNote = {},
                        onDraftChange = {},
                        onCancelEdit = {},
                        onSaveEdit = {},
                        onDeleteNote = {},
                    )
                }
            }
        }
        composeRule.waitForTag(WordTags.NOTES_LOADING)
        composeRule.onNodeWithText("正在加载笔记…").assertExists()

        composeRule.runOnIdle {
            uiState = NotesUiState(mode = WordListScreenMode.ERROR, errorMessage = "加载笔记失败：磁盘异常")
        }
        composeRule.waitForText("笔记加载失败")
        composeRule.waitForText("加载笔记失败：磁盘异常")
        composeRule.onNodeWithText("重试").performClick()
        composeRule.runOnIdle { assertEquals(1, retryCount) }

        composeRule.runOnIdle {
            uiState = NotesUiState(mode = WordListScreenMode.EMPTY, notice = "笔记已删除")
        }
        composeRule.waitForText("暂无笔记")
        composeRule.waitForTag(WordTags.NOTICE)
        composeRule.waitForText("笔记已删除")
        composeRule.onNodeWithTag(VocabTestTags.EMPTY_STATE).assertExists()
        composeRule.onNodeWithTag(WordTags.NOTES_BACK).performClick()
        composeRule.runOnIdle { assertEquals(1, back) }
    }
}
