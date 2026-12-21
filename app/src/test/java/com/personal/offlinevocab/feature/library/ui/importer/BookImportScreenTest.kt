package com.personal.offlinevocab.feature.library.ui.importer

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.model.BookSource
import com.personal.offlinevocab.core.model.BookType
import com.personal.offlinevocab.core.model.CustomBookImportRequest
import com.personal.offlinevocab.core.model.LearnOutcome
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.model.WordSource
import com.personal.offlinevocab.feature.library.LibraryTags
import com.personal.offlinevocab.feature.library.importer.CustomBookImportParser
import com.personal.offlinevocab.feature.library.importer.ImportSource
import com.personal.offlinevocab.feature.library.ui.LibraryUiGraph
import com.personal.offlinevocab.feature.library.ui.RecordingNavigator
import com.personal.offlinevocab.feature.library.ui.seedLibraryUiGraph
import com.personal.offlinevocab.feature.library.ui.uiTwentyWordText
import com.personal.offlinevocab.feature.library.ui.waitForTag
import com.personal.offlinevocab.feature.library.ui.waitForText
import com.personal.offlinevocab.feature.library.ui.waitUntilIdle
import com.personal.offlinevocab.ui.components.LiquidGlassBackground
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
 * 导入页 Robolectric + Compose 测试（真实 ViewModel + A04 仓库 + 内存 Room）：
 * 四类来源切换、粘贴 → 预览识别率 → 保存词书、同名跳过与覆盖、未收录词保留导入释义。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h2800dp-mdpi")
class BookImportScreenTest {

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

    private fun setImportContent() {
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    BookImportRoute(bookRepository = g.books, navigator = navigator)
                }
            }
        }
        composeRule.waitForTag(LibraryTags.IMPORT_SCREEN)
    }

    @Test
    fun pastePreview_validation_saveImportWithMissingWordMeaning_andViewPlan() {
        setImportContent()
        composeRule.onNodeWithTag(LibraryTags.importSource(ImportSource.PASTE.name)).performClick()
        composeRule.waitForTag(LibraryTags.IMPORT_PASTE_FIELD)
        composeRule.onNodeWithTag(LibraryTags.IMPORT_PASTE_FIELD).performTextReplacement(uiTwentyWordText())
        composeRule.waitForTag(LibraryTags.IMPORT_PREVIEW_CARD)

        // 预览统计：22 行输入 → 20 有效唯一词，识别率 30%（6/20），14 个未收录词，去重 1、无效 1
        composeRule.onNodeWithText("导入预览").assertIsDisplayed()
        composeRule.onNodeWithText("22").assertIsDisplayed()
        composeRule.onNodeWithText("20").assertIsDisplayed()
        composeRule.onNodeWithText("30%（已收录 6 / 20）").assertIsDisplayed()
        composeRule.onNodeWithText("14（保留导入释义）").assertIsDisplayed()
        composeRule.onNodeWithText("重复词（已去重）").assertIsDisplayed()
        composeRule.onNodeWithText("无效行（缺单词或释义）").assertIsDisplayed()

        // 书名为空 → 校验错误、保存按钮禁用
        composeRule.waitForTag(LibraryTags.IMPORT_VALIDATION_ERROR)
        composeRule.onNodeWithText("请填写词书名称").assertIsDisplayed()
        composeRule.onNodeWithTag(LibraryTags.IMPORT_CONFIRM).assertIsNotEnabled()

        // 填写书名 + 标记为不背单词迁移来源 → 可保存
        composeRule.onNodeWithTag(LibraryTags.IMPORT_NAME_FIELD).performTextReplacement("不背单词生词本")
        composeRule.waitUntilIdle {
            composeRule.onAllNodesWithTag(LibraryTags.IMPORT_VALIDATION_ERROR).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag(LibraryTags.IMPORT_BBDC_TOGGLE).performClick()
        composeRule.onNodeWithTag(LibraryTags.IMPORT_CONFIRM).assertIsEnabled().performClick()

        composeRule.waitForTag(LibraryTags.IMPORT_RESULT_CARD)
        composeRule.waitForText("导入完成")
        composeRule.onNodeWithText("20 词").assertIsDisplayed()
        composeRule.onNodeWithText("14 词").assertIsDisplayed()

        var importedBookId = -1L
        composeRule.runOnIdle {
            runBlocking {
                val custom = g.books.observeBooks().first().first { it.book.type == BookType.CUSTOM }
                importedBookId = custom.book.id
                assertEquals("不背单词生词本", custom.book.name)
                assertEquals(BookSource.BBDC_EXPORT, custom.book.source)
                assertEquals(20, custom.book.total)
                assertEquals(20, g.books.getBookWords(custom.book.id).size)
                val zealous = g.words.findWordBySpelling("zealous")!!
                assertEquals(WordSource.IMPORT, zealous.source)
                assertEquals("a. 热心的", zealous.translation)
                assertEquals("n. 苹果", g.words.findWordBySpelling("apple")!!.translation)
            }
        }

        composeRule.onNodeWithTag(LibraryTags.IMPORT_VIEW_PLAN).performClick()
        composeRule.runOnIdle {
            assertEquals(listOf("plan:$importedBookId"), navigator.events)
        }
    }

    @Test
    fun sameNameImport_skipsWithoutWriting_thenOverwriteAfterConfirm() {
        val existing = runBlocking {
            val parsed = CustomBookImportParser.parse(uiTwentyWordText(), ImportSource.TXT)
            val res = g.books.importCustomBook(CustomBookImportRequest("不背单词生词本", parsed.entries))
            g.study.commitLearnSession(res.book.id, listOf(LearnOutcome(1, Rating.GOOD, 0)), durationMs = 10)
            res.book
        }
        val wordRowsBefore = runBlocking { g.db.bookDao().getAllBookWordRows().size }
        assertEquals(1, runBlocking { g.books.observeBookPlan(existing.id).first()!!.cursor })

        setImportContent()
        composeRule.onNodeWithTag(LibraryTags.importSource(ImportSource.PASTE.name)).performClick()
        composeRule.waitForTag(LibraryTags.IMPORT_PASTE_FIELD)
        composeRule.onNodeWithTag(LibraryTags.IMPORT_PASTE_FIELD).performTextReplacement(uiTwentyWordText())
        composeRule.waitForTag(LibraryTags.IMPORT_PREVIEW_CARD)
        composeRule.onNodeWithTag(LibraryTags.IMPORT_NAME_FIELD).performTextReplacement("不背单词生词本")
        composeRule.waitUntilIdle {
            composeRule.onAllNodesWithTag(LibraryTags.IMPORT_VALIDATION_ERROR).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag(LibraryTags.IMPORT_CONFIRM).assertIsEnabled().performClick()

        // replaceExisting=false：同名冲突 → skippedExisting，不写库
        composeRule.waitForText("同名词书已存在")
        composeRule.onNodeWithText("同名词书「不背单词生词本」已存在，本次未写入任何数据").assertIsDisplayed()
        composeRule.onNodeWithTag(LibraryTags.IMPORT_OVERWRITE).assertIsDisplayed()
        composeRule.onNodeWithTag(LibraryTags.IMPORT_RESULT_CARD).assertDoesNotExist()
        composeRule.runOnIdle {
            runBlocking {
                assertEquals(1, g.books.observeBooks().first().count { it.book.type == BookType.CUSTOM })
                assertEquals(20, g.books.getBookWords(existing.id).size)
                assertEquals(wordRowsBefore, g.db.bookDao().getAllBookWordRows().size)
                assertEquals(1, g.books.observeBookPlan(existing.id).first()!!.cursor)
            }
        }

        // 覆盖已有词书：确认对话框 → 替换词表、清空进度
        composeRule.onNodeWithTag(LibraryTags.IMPORT_OVERWRITE).performClick()
        composeRule.waitForTag(LibraryTags.DIALOG)
        composeRule.onNodeWithText("覆盖同名词书？").assertIsDisplayed()
        composeRule.onNodeWithTag(LibraryTags.DIALOG_CONFIRM).performClick()
        composeRule.waitForTag(LibraryTags.IMPORT_RESULT_CARD)
        composeRule.waitForText("导入完成")
        composeRule.runOnIdle {
            runBlocking {
                val custom = g.books.observeBooks().first().filter { it.book.type == BookType.CUSTOM }
                assertEquals(1, custom.size)
                assertEquals(existing.id, custom.single().book.id)
                assertEquals(20, custom.single().book.total)
                assertEquals(20, g.books.getBookWords(existing.id).size)
                val plan = g.books.observeBookPlan(existing.id).first()!!
                assertEquals(0, plan.cursor)
                assertNull(plan.startedAt)
                assertFalse(plan.startedAt != null)
                assertTrue(g.books.getBookWords(existing.id).any { it.word.spelling == "harbor" })
            }
        }
    }

    @Test
    fun sourceChips_switchBetweenFileAndPasteInputs() {
        setImportContent()
        // 默认 TXT 文件来源
        composeRule.onNodeWithText("选择TXT文件").assertIsDisplayed()
        composeRule.onNodeWithTag(LibraryTags.IMPORT_PICK_FILE).assertIsDisplayed()
        composeRule.onNodeWithTag(LibraryTags.IMPORT_PASTE_FIELD).assertDoesNotExist()
        composeRule.onNodeWithTag(LibraryTags.IMPORT_FORMAT_HELP).assertIsDisplayed()

        composeRule.onNodeWithTag(LibraryTags.importSource(ImportSource.CSV.name)).performClick()
        composeRule.waitForText("选择CSV文件")
        composeRule.onNodeWithTag(LibraryTags.IMPORT_PICK_FILE).assertIsDisplayed()

        composeRule.onNodeWithTag(LibraryTags.importSource(ImportSource.TSV.name)).performClick()
        composeRule.waitForText("选择TSV文件")

        composeRule.onNodeWithTag(LibraryTags.importSource(ImportSource.PASTE.name)).performClick()
        composeRule.waitForTag(LibraryTags.IMPORT_PASTE_FIELD)
        composeRule.onNodeWithTag(LibraryTags.IMPORT_PICK_FILE).assertDoesNotExist()
    }
}
