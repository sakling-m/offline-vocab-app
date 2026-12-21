package com.personal.offlinevocab.feature.word.ui

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.audio.TtsStatus
import com.personal.offlinevocab.core.database.StudyStateEntity
import com.personal.offlinevocab.core.database.WordEntity
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.MasteredBy
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.model.WordDetail
import com.personal.offlinevocab.core.practice.Proficiency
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
 * A10 单词详情页 Robolectric + Compose 交互测试（真实 WordDetailViewModel + A04 仓库 + 内存 Room +
 * A05 FsrsScheduler；FakeSpeechPlayer 测试替身）：
 * - 完整字段展示（拼写/音标/释义/英文释义开关/词形/词根/相关词/词书/学习状态圆点/笔记/生词本/标熟）与相关词点击；
 * - word 不存在空态、字段缺失省略不崩溃；
 * - 生词本切换落库 + 详情动作栏/所属词书/虚拟词书同步 + notice 反馈；
 * - 笔记空内容校验、新增/编辑/取消/删除与详情即时刷新；
 * - 标熟/恢复学习（含 GRADUATED 已掌握）状态文案/圆点/按钮切换与 a 到期队列；
 * - TTS：READY 自动朗读一次、语速、手动喇叭、autoPronounce=false、UNAVAILABLE 降级与就绪后自动朗读；
 * - 返回/销毁只 stop 不 release（共享单例 releaseOnDispose=false）；
 * - 无状态内容 LOADING / ERROR（重试）/ NOT_FOUND / CONTENT notice 状态。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h3200dp-mdpi")
class WordDetailScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: WordUiGraph
    private lateinit var player: FakeSpeechPlayer
    private var backCount = 0
    private val openedWords = mutableListOf<Long>()

    @Before
    fun setUp() {
        g = WordUiGraph(context)
        seedWordUiGraph(g)
        player = FakeSpeechPlayer(TtsStatus.READY)
        backCount = 0
        openedWords.clear()
    }

    @After
    fun tearDown() {
        g.close()
    }

    private fun setDetail(wordId: Long, visible: MutableState<Boolean>? = null) {
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    if (visible == null || visible.value) {
                        WordDetailRoute(
                            wordId = wordId,
                            wordRepository = g.words,
                            notebookRepository = g.notebook,
                            studyRepository = g.study,
                            bookRepository = g.books,
                            settingsRepository = g.settings,
                            speechPlayer = player,
                            onBack = { backCount++ },
                            clock = g.clock,
                            onOpenWord = { openedWords += it },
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

    private fun waitForDetail(spelling: String) {
        composeRule.waitForTag(WordTags.STATUS_SECTION)
        composeRule.waitForText(spelling)
        composeRule.waitUntilIdle { composeRule.existsTag(WordTags.NOTES_SECTION) }
    }

    @Test
    fun detail_displaysAllFields_andEnglishDefinitionToggle() {
        runBlocking {
            g.notebook.addNote(1, "existing note")
            g.db.studyDao().upsertState(
                StudyStateEntity(
                    wordId = 1L,
                    status = CardStatus.REVIEW.dbValue,
                    stability = 6.5,
                    difficulty = 5.0,
                    dueAt = WORD_UI_T0 + 2 * WORD_UI_DAY_MS,
                    lastReviewAt = WORD_UI_T0 - WORD_UI_DAY_MS,
                    reps = 3,
                    lapses = 0,
                ),
            )
        }
        setDetail(1L)
        waitForDetail("abandon")
        composeRule.waitUntilIdle { composeRule.existsText("existing note") }

        // 头部 WordCard：拼写 + 音标 + 喇叭；释义为独立分区 MeaningList。
        composeRule.onNodeWithTag(VocabTestTags.WORD_CARD).assertIsDisplayed()
        composeRule.waitForText("/əˈbændən/")
        composeRule.onNodeWithTag(VocabTestTags.MEANING_LIST).assertIsDisplayed()
        composeRule.onNodeWithText("v. 放弃；抛弃").assertExists()
        composeRule.onNodeWithText("n. 放任").assertExists()

        // 英文释义默认关闭（showEnglishDefinition=false）。
        assertFalse(composeRule.existsTag(WordTags.ENGLISH_DEFINITION))
        assertFalse(composeRule.existsText("to leave someone or something behind"))

        // 学习状态与圆点：REVIEW / 稳定性 6.5 → L2。
        composeRule.waitUntilIdle {
            composeRule.existsText("复习中") && composeRule.existsText("熟练度 L2") &&
                progressDotDescriptions() == listOf("熟练度 L2")
        }
        composeRule.onNodeWithTag(WordTags.STATUS_LABEL).assertTextEquals("复习中")
        composeRule.onNodeWithTag(WordTags.DOT_LEVEL).assertTextEquals("熟练度 L2")
        composeRule.onNodeWithTag(VocabTestTags.PROGRESS_DOTS).assertIsDisplayed()

        // 动作栏：未在生词本 → 加入生词本；未掌握 → 标熟。
        composeRule.onNodeWithTag(WordTags.NOTEBOOK_TOGGLE).assertTextEquals("加入生词本")
        composeRule.onNodeWithTag(WordTags.MASTERED_ACTION).assertTextEquals("标熟")
        assertFalse(composeRule.existsTag(WordTags.RESUME_ACTION))
        assertFalse(composeRule.existsTag(WordTags.MASTERED_BY))

        // 词形变化。
        composeRule.onNodeWithTag(WordTags.FORMS_SECTION).assertExists()
        composeRule.onNodeWithText("过去式：abandoned").assertExists()
        composeRule.onNodeWithText("过去分词：abandoned").assertExists()
        composeRule.onNodeWithText("现在分词：abandoning").assertExists()

        // 词根词缀。
        composeRule.onNodeWithTag(WordTags.ROOTS_SECTION).assertExists()
        composeRule.onNodeWithText("ab-").assertExists()
        composeRule.onNodeWithText("away").assertExists()
        composeRule.onNodeWithText("例：abandon、abandoned").assertExists()

        // 同根 / 相关词（可点击进入相关词详情）。
        composeRule.onNodeWithTag(WordTags.RELATED_SECTION).assertExists()
        composeRule.onNodeWithText("abandoned").assertExists()
        composeRule.onNodeWithText("a. 被抛弃的；废弃的 · 同根词 · 词根 ab-").assertExists()
        composeRule.onNodeWithTag(WordTags.relatedWord(2L)).performClick()
        composeRule.runOnIdle { assertEquals(listOf(2L), openedWords) }

        // 所属词书（bookCodes 经 BookRepository 解析为词书名）。
        composeRule.onNodeWithTag(WordTags.bookLabel("cet4")).assertTextEquals("• 四级")
        composeRule.onNodeWithTag(WordTags.bookLabel("zk")).assertTextEquals("• 中考")

        // 笔记（observeNotes → 行 + 编辑器）。
        composeRule.onNodeWithText("笔记（1）").assertExists()
        composeRule.onNodeWithText("existing note").assertExists()
        assertFalse(composeRule.existsTag(WordTags.NOTES_EMPTY))
        composeRule.onNodeWithTag(WordTags.NOTE_INPUT).assertExists()
        composeRule.onNodeWithTag(WordTags.NOTE_SAVE).assertTextEquals("保存笔记")

        // 设置 showEnglishDefinition=true → 即时显示英文释义；关闭后消失。
        runBlocking { g.settings.setShowEnglishDefinition(true) }
        composeRule.waitForTag(WordTags.ENGLISH_DEFINITION)
        composeRule.onNodeWithTag(WordTags.ENGLISH_DEFINITION)
            .assertTextEquals("to leave someone or something behind")
        runBlocking { g.settings.setShowEnglishDefinition(false) }
        composeRule.waitUntilIdle { !composeRule.existsTag(WordTags.ENGLISH_DEFINITION) }
    }

    @Test
    fun missingWord_showsEmptyState_andBack() {
        setDetail(999L)
        composeRule.waitForText("未找到该单词")
        composeRule.waitForTag(VocabTestTags.EMPTY_STATE)
        composeRule.onNodeWithText("单词不存在或已从词库移除。").assertExists()
        assertFalse(composeRule.existsTag(WordTags.STATUS_SECTION))
        composeRule.onNodeWithText("返回").performClick()
        composeRule.waitUntilIdle { backCount == 1 }
        assertTrue(player.stopCount >= 1)
        assertEquals(0, player.releaseCount)
    }

    @Test
    fun sparseDetail_omitsEmptySections_showsUnlearnedDotsAndEmptyNotes() {
        setDetail(3L) // apple：无词形/词根/相关词/笔记/学习状态；仅 zk 词书。
        waitForDetail("apple")
        composeRule.waitForText("/ˈæpl/")
        composeRule.onNodeWithText("n. 苹果").assertExists()
        composeRule.waitUntilIdle {
            composeRule.existsText("未学习") && composeRule.existsText("熟练度 L0") &&
                progressDotDescriptions() == listOf("熟练度 L0")
        }
        assertFalse(composeRule.existsTag(WordTags.FORMS_SECTION))
        assertFalse(composeRule.existsTag(WordTags.LEMMAS_ROW))
        assertFalse(composeRule.existsTag(WordTags.ROOTS_SECTION))
        assertFalse(composeRule.existsTag(WordTags.RELATED_SECTION))
        composeRule.onNodeWithTag(WordTags.bookLabel("zk")).assertTextEquals("• 中考")
        assertFalse(composeRule.existsTag(WordTags.bookLabel("cet4")))
        composeRule.onNodeWithTag(WordTags.NOTES_EMPTY).assertTextEquals("暂无笔记")
        composeRule.onNodeWithText("笔记（0）").assertExists()
        composeRule.onNodeWithTag(WordTags.NOTEBOOK_TOGGLE).assertTextEquals("加入生词本")
        composeRule.onNodeWithTag(WordTags.MASTERED_ACTION).assertTextEquals("标熟")

        // TTS READY + 默认 autoPronounce → 自动朗读一次。
        composeRule.waitUntilIdle { player.spoken == listOf("apple") }
    }

    @Test
    fun wordWithoutAnyBookOrOptionalData_omitsAllEmptySections() {
        runBlocking {
            g.db.wordDao().insertWords(
                listOf(WordEntity(100, "orphan", "orphan", translation = "n. 孤儿")),
            )
        }
        setDetail(100L)
        waitForDetail("orphan")
        composeRule.onNodeWithText("n. 孤儿").assertExists()
        composeRule.waitUntilIdle { composeRule.existsText("未学习") && composeRule.existsText("熟练度 L0") }
        assertFalse(composeRule.existsTag(WordTags.FORMS_SECTION))
        assertFalse(composeRule.existsTag(WordTags.ROOTS_SECTION))
        assertFalse(composeRule.existsTag(WordTags.RELATED_SECTION))
        assertFalse(composeRule.existsTag(WordTags.BOOKS_SECTION))
        composeRule.onNodeWithTag(WordTags.NOTES_EMPTY).assertExists()
        assertEquals(0, backCount)
    }

    @Test
    fun notebookToggle_persistsSyncsVirtualBook_andShowsNotice() {
        setDetail(3L)
        waitForDetail("apple")

        // 加入生词本。
        composeRule.onNodeWithTag(WordTags.NOTEBOOK_TOGGLE).performClick()
        composeRule.waitForText("已加入生词本「apple」")
        composeRule.waitForTag(WordTags.NOTICE)
        composeRule.waitUntilIdle { composeRule.onNodeWithTag(WordTags.NOTEBOOK_TOGGLE).fetchSemanticsNode().config[SemanticsProperties.Text].first().text == "移出生词本" }
        composeRule.waitUntilIdle { composeRule.existsTag(WordTags.bookLabel("notebook")) }
        composeRule.onNodeWithTag(WordTags.bookLabel("notebook")).assertTextEquals("• 生词本")
        runBlocking {
            assertTrue(g.notebook.isInNotebook(3L))
            assertEquals(1, g.notebook.observeNotebookCount().first())
            assertEquals(listOf("apple"), g.notebook.observeNotebook().first().map { it.word.spelling })
            val book = g.books.getNotebookBook()
            assertEquals(1, book.total)
            assertEquals(listOf("apple"), g.books.getBookWords(book.id).map { it.word.spelling })
            val detail = g.words.getWordDetail(3L)!!
            assertTrue(detail.inNotebook)
            assertTrue(detail.bookCodes.contains("notebook"))
        }

        // 再次点击 → 移出生词本，虚拟词书同步清空。
        composeRule.onNodeWithTag(WordTags.NOTEBOOK_TOGGLE).performClick()
        composeRule.waitForText("已移出生词本「apple」")
        composeRule.waitUntilIdle { composeRule.onNodeWithTag(WordTags.NOTEBOOK_TOGGLE).fetchSemanticsNode().config[SemanticsProperties.Text].first().text == "加入生词本" }
        composeRule.waitUntilIdle { !composeRule.existsTag(WordTags.bookLabel("notebook")) }
        runBlocking {
            assertFalse(g.notebook.isInNotebook(3L))
            assertEquals(0, g.notebook.observeNotebookCount().first())
            val book = g.books.getNotebookBook()
            assertEquals(0, book.total)
            assertTrue(g.books.getBookWords(book.id).isEmpty())
            assertFalse(g.words.getWordDetail(3L)!!.inNotebook)
        }
    }

    @Test
    fun notes_validationAddEditCancelDelete_andDetailRefreshes() {
        setDetail(1L)
        waitForDetail("abandon")

        // 空输入 → 错误提示且不写库。
        composeRule.onNodeWithTag(WordTags.NOTE_SAVE).performClick()
        composeRule.waitForTag(WordTags.NOTE_ERROR)
        composeRule.onNodeWithTag(WordTags.NOTE_ERROR).assertTextEquals("笔记内容不能为空")
        runBlocking { assertTrue(g.notebook.observeNotes(1L).first().isEmpty()) }
        composeRule.waitUntilIdle { composeRule.existsTag(WordTags.NOTES_EMPTY) }

        // 新增（首尾空白被 trim）。
        composeRule.onNodeWithTag(WordTags.NOTE_INPUT).performTextInput("  first note  ")
        composeRule.onNodeWithTag(WordTags.NOTE_SAVE).performClick()
        composeRule.waitForText("first note")
        composeRule.waitForText("笔记已添加")
        composeRule.waitUntilIdle { !composeRule.existsTag(WordTags.NOTE_ERROR) }
        val noteId = runBlocking {
            val notes = g.notebook.observeNotes(1L).first()
            assertEquals(1, notes.size)
            val note = notes.single()
            assertEquals("first note", note.content)
            assertEquals(WORD_UI_T0, note.createdAt)
            assertEquals(WORD_UI_T0, note.updatedAt)
            assertEquals(listOf("first note"), g.words.getWordDetail(1L)!!.notes.map { it.content })
            note.id
        }
        composeRule.waitForTag(WordTags.note(noteId))
        composeRule.waitForText("笔记（1）")
        assertFalse(composeRule.existsTag(WordTags.NOTES_EMPTY))

        // 编辑：载入原文 + 取消不写库。
        composeRule.onNodeWithTag(WordTags.noteEdit(noteId)).performClick()
        composeRule.waitForTag(WordTags.NOTE_CANCEL)
        composeRule.onNodeWithTag(WordTags.NOTE_SAVE).assertTextEquals("保存修改")
        composeRule.onNodeWithTag(WordTags.NOTE_CANCEL).performClick()
        composeRule.waitUntilIdle { !composeRule.existsTag(WordTags.NOTE_CANCEL) }
        runBlocking { assertEquals("first note", g.notebook.observeNotes(1L).first().single().content) }

        // 编辑：空白校验 → 原内容不变。
        composeRule.onNodeWithTag(WordTags.noteEdit(noteId)).performClick()
        composeRule.waitForTag(WordTags.NOTE_CANCEL)
        composeRule.onNodeWithTag(WordTags.NOTE_INPUT).performTextReplacement("   ")
        composeRule.onNodeWithTag(WordTags.NOTE_SAVE).performClick()
        composeRule.waitForTag(WordTags.NOTE_ERROR)
        composeRule.onNodeWithTag(WordTags.NOTE_ERROR).assertTextEquals("笔记内容不能为空")
        runBlocking {
            val note = g.notebook.observeNotes(1L).first().single()
            assertEquals("first note", note.content)
            assertEquals(WORD_UI_T0, note.updatedAt)
        }

        // 编辑保存：内容 trim、updatedAt 更新、详情笔记即时刷新并显示「已编辑」。
        composeRule.runOnIdle { g.clock.current = WORD_UI_T0 + 60_000L }
        composeRule.onNodeWithTag(WordTags.NOTE_INPUT).performTextReplacement("  first updated  ")
        composeRule.onNodeWithTag(WordTags.NOTE_SAVE).performClick()
        composeRule.waitForText("first updated")
        composeRule.waitForText("笔记已更新")
        composeRule.waitUntilIdle { !composeRule.existsTag(WordTags.NOTE_CANCEL) && composeRule.existsText("已编辑", substring = true) }
        runBlocking {
            val note = g.notebook.observeNotes(1L).first().single()
            assertEquals("first updated", note.content)
            assertEquals(WORD_UI_T0, note.createdAt)
            assertEquals(WORD_UI_T0 + 60_000L, note.updatedAt)
            assertEquals(listOf("first updated"), g.words.getWordDetail(1L)!!.notes.map { it.content })
        }

        // 删除：列表与详情即时清空。
        composeRule.onNodeWithTag(WordTags.noteDelete(noteId)).performClick()
        composeRule.waitForText("笔记已删除")
        composeRule.waitForTag(WordTags.NOTES_EMPTY)
        composeRule.waitUntilIdle { !composeRule.existsTag(WordTags.note(noteId)) }
        composeRule.waitForText("笔记（0）")
        runBlocking {
            assertTrue(g.notebook.observeNotes(1L).first().isEmpty())
            assertTrue(g.words.getWordDetail(1L)!!.notes.isEmpty())
        }
    }

    @Test
    fun markMastered_andResumeLearning_updatesStatusDotsActionsAndDueQueue() {
        setDetail(1L)
        waitForDetail("abandon")
        composeRule.waitUntilIdle { composeRule.existsText("未学习") && progressDotDescriptions() == listOf("熟练度 L0") }

        // 标熟：MASTERED / MANUAL / L7 / 文案 + 按钮切为恢复学习 + notice。
        composeRule.onNodeWithTag(WordTags.MASTERED_ACTION).performClick()
        composeRule.waitForText("已掌握")
        composeRule.waitForTag(WordTags.MASTERED_BY)
        composeRule.waitForText("已标熟「abandon」，不再参与学习与复习")
        composeRule.waitUntilIdle {
            composeRule.existsTag(WordTags.RESUME_ACTION) &&
                progressDotDescriptions() == listOf("熟练度 L7") &&
                composeRule.existsText("熟练度 L7")
        }
        composeRule.onNodeWithTag(WordTags.MASTERED_BY).assertTextEquals("手动标熟")
        composeRule.onNodeWithTag(WordTags.RESUME_ACTION).assertTextEquals("恢复学习")
        assertFalse(composeRule.existsTag(WordTags.MASTERED_ACTION))
        runBlocking {
            val state = g.study.getStudyState(1L)!!
            assertEquals(CardStatus.MASTERED, state.status)
            assertEquals(MasteredBy.MANUAL, state.masteredBy)
            assertEquals(WORD_UI_T0, state.masteredAt)
            assertEquals(7, Proficiency.dotLevel(state))
            assertTrue(g.study.getDueWords(10).isEmpty())
            assertEquals(0, g.study.observeDueCount().first())
        }

        // 恢复学习：REVIEW / dueAt=now / 清空 mastered 字段；按钮回到标熟，圆点回落 L0（稳定性 0.0）。
        composeRule.onNodeWithTag(WordTags.RESUME_ACTION).performClick()
        composeRule.waitForText("已恢复学习：「abandon」重新加入到期复习")
        composeRule.waitUntilIdle {
            composeRule.existsText("复习中") &&
                composeRule.existsTag(WordTags.MASTERED_ACTION) &&
                progressDotDescriptions() == listOf("熟练度 L0") &&
                !composeRule.existsTag(WordTags.MASTERED_BY)
        }
        composeRule.onNodeWithTag(WordTags.DOT_LEVEL).assertTextEquals("熟练度 L0")
        runBlocking {
            val state = g.study.getStudyState(1L)!!
            assertEquals(CardStatus.REVIEW, state.status)
            assertEquals(WORD_UI_T0, state.dueAt)
            assertNull(state.masteredAt)
            assertNull(state.masteredBy)
            assertEquals(0, Proficiency.dotLevel(state))
            assertEquals(listOf(1L), g.study.getDueWords(10).map { it.word.id })
            assertEquals(1, g.study.observeDueCount().first())
        }
    }

    @Test
    fun graduatedMasteredDetail_showsAutoGraduatedL7_andResumeLearning() {
        val past = WORD_UI_T0 - 5 * WORD_UI_DAY_MS
        runBlocking {
            g.db.studyDao().upsertState(
                StudyStateEntity(
                    wordId = 2L,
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
        setDetail(2L) // abandoned：带原型词 abandon
        waitForDetail("abandoned")
        composeRule.waitUntilIdle {
            composeRule.existsTag(WordTags.MASTERED_BY) &&
                composeRule.existsTag(WordTags.RESUME_ACTION) &&
                progressDotDescriptions() == listOf("熟练度 L7")
        }
        composeRule.onNodeWithTag(WordTags.STATUS_LABEL).assertTextEquals("已掌握")
        composeRule.onNodeWithTag(WordTags.MASTERED_BY).assertTextEquals("自动毕业")
        composeRule.onNodeWithTag(WordTags.DOT_LEVEL).assertTextEquals("熟练度 L7")
        composeRule.onNodeWithTag(WordTags.LEMMAS_ROW).assertExists()
        composeRule.onNodeWithText("原型词").assertExists()
        composeRule.onNodeWithText("abandon  v. 放弃；抛弃").assertExists()
        assertFalse(composeRule.existsTag(WordTags.NOTICE))

        composeRule.onNodeWithTag(WordTags.RESUME_ACTION).performClick()
        composeRule.waitForText("已恢复学习：「abandoned」重新加入到期复习")
        composeRule.waitUntilIdle {
            composeRule.existsText("复习中") &&
                composeRule.existsTag(WordTags.MASTERED_ACTION) &&
                !composeRule.existsTag(WordTags.MASTERED_BY)
        }
        runBlocking {
            val state = g.study.getStudyState(2L)!!
            assertEquals(CardStatus.REVIEW, state.status)
            assertEquals(WORD_UI_T0, state.dueAt)
            assertNull(state.masteredAt)
            assertNull(state.masteredBy)
            assertEquals(past, state.lastReviewAt)
            assertTrue(g.study.getDueWords(10).any { it.word.id == 2L })
        }
    }

    @Test
    fun tts_ready_autoSpeaksOnceWithRate_manualSpeakerWorks() {
        runBlocking {
            g.settings.setSpeechRate(1.35f)
            g.settings.setAutoPronounce(true)
        }
        setDetail(1L)
        waitForDetail("abandon")
        composeRule.waitUntilIdle { player.spoken == listOf("abandon") }
        assertEquals(1.35f, player.rate)
        assertTrue(player.rateHistory.contains(1.35f))
        assertEquals(listOf(true), player.spokeWithInterrupt.toList())

        // 详情数据刷新（标熟）不重复自动朗读。
        composeRule.onNodeWithTag(WordTags.MASTERED_ACTION).performClick()
        composeRule.waitForText("已掌握")
        composeRule.waitUntilIdle { composeRule.existsTag(WordTags.RESUME_ACTION) }
        assertEquals(listOf("abandon"), player.spoken)

        // 手动点喇叭：再次朗读（interrupt=true）。
        composeRule.onNodeWithTag(VocabTestTags.SPEAKER_BUTTON).performClick()
        composeRule.waitUntilIdle { player.spoken.size == 2 }
        assertEquals(listOf("abandon", "abandon"), player.spoken)
        assertEquals(listOf(true, true), player.spokeWithInterrupt.toList())
        assertEquals(0, player.releaseCount)
    }

    @Test
    fun tts_autoPronounceOff_noAutoSpeak_manualSpeakerUsesRate() {
        runBlocking {
            g.settings.setAutoPronounce(false)
            g.settings.setSpeechRate(1.5f)
        }
        setDetail(1L)
        waitForDetail("abandon")
        // 给协程足够时间完成首次加载与设置采集。
        composeRule.waitUntilIdle { player.rate == 1.5f }
        assertTrue("autoPronounce=false 不应自动朗读", player.spoken.isEmpty())

        composeRule.onNodeWithTag(VocabTestTags.SPEAKER_BUTTON).performClick()
        composeRule.waitUntilIdle { player.spoken == listOf("abandon") }
        assertEquals(1.5f, player.rate)
        assertEquals(listOf(true), player.spokeWithInterrupt.toList())
    }

    @Test
    fun tts_unavailable_disablesSpeaker_andAutoSpeaksWhenReady() {
        player = FakeSpeechPlayer(TtsStatus.UNAVAILABLE)
        setDetail(1L)
        waitForDetail("abandon")
        composeRule.onNodeWithTag(VocabTestTags.SPEAKER_BUTTON).assertIsNotEnabled()
        composeRule.waitUntilIdle { composeRule.existsText("未学习") }
        assertTrue(player.spoken.isEmpty())

        // 就绪后（autoPronounce=true）自动朗读一次且喇叭可用。
        composeRule.runOnIdle { player.statusFlow.value = TtsStatus.READY }
        composeRule.waitUntilIdle { player.spoken == listOf("abandon") }
        composeRule.onNodeWithTag(VocabTestTags.SPEAKER_BUTTON).assertIsEnabled()
        composeRule.onNodeWithTag(VocabTestTags.SPEAKER_BUTTON).performClick()
        composeRule.waitUntilIdle { player.spoken.size == 2 }
        assertEquals(0, player.releaseCount)
    }

    @Test
    fun backAndDispose_stopSpeechWithoutRelease() {
        val visible = mutableStateOf(true)
        setDetail(1L, visible)
        waitForDetail("abandon")
        val stopsBefore = player.stopCount

        composeRule.onNodeWithTag(WordTags.BACK_BUTTON).performClick()
        composeRule.waitUntilIdle { backCount == 1 }
        assertTrue(player.stopCount >= stopsBefore + 1)
        assertEquals(0, player.releaseCount)

        // 离开组合（页面销毁）→ 只 stop 不 release（共享单例约定）。
        val stopsAtBack = player.stopCount
        composeRule.runOnIdle { visible.value = false }
        composeRule.waitForIdle()
        assertTrue(player.stopCount >= stopsAtBack + 1)
        assertEquals(0, player.releaseCount)
    }

    @Test
    fun statelessContent_showsLoadingErrorNotFoundAndNoticeStates() {
        var uiState by mutableStateOf(WordDetailUiState(wordId = 1L, mode = WordDetailMode.LOADING))
        var retryCount = 0
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    WordDetailContent(
                        state = uiState,
                        onBack = {},
                        onRetry = { retryCount++ },
                        onSpeak = {},
                        onToggleNotebook = {},
                        onMarkMastered = {},
                        onResumeLearning = {},
                        onNoteDraftChange = {},
                        onStartEditNote = {},
                        onCancelEditNote = {},
                        onSaveNote = {},
                        onDeleteNote = {},
                    )
                }
            }
        }
        composeRule.waitForTag(WordTags.LOADING)
        composeRule.onNodeWithText("正在加载单词详情…").assertExists()

        composeRule.runOnIdle {
            uiState = WordDetailUiState(wordId = 1L, mode = WordDetailMode.ERROR, errorMessage = "加载失败：磁盘异常")
        }
        composeRule.waitForText("加载失败")
        composeRule.waitForText("加载失败：磁盘异常")
        composeRule.onNodeWithText("重试").performClick()
        composeRule.runOnIdle { assertEquals(1, retryCount) }

        composeRule.runOnIdle {
            uiState = WordDetailUiState(wordId = 999L, mode = WordDetailMode.NOT_FOUND)
        }
        composeRule.waitForText("未找到该单词")
        assertFalse(composeRule.existsText("加载失败", substring = true))

        composeRule.runOnIdle {
            uiState = WordDetailUiState(
                wordId = 1L,
                mode = WordDetailMode.CONTENT,
                detail = WordDetail(word = Word(id = 1, spelling = "apple", translation = "n. 苹果")),
                notice = "已加入生词本「apple」",
                dotLevel = 0,
            )
        }
        composeRule.waitForTag(WordTags.NOTICE)
        composeRule.waitForText("已加入生词本「apple」")
        composeRule.waitForText("未学习")
        composeRule.waitForTag(WordTags.NOTES_EMPTY)
        composeRule.onNodeWithTag(VocabTestTags.EMPTY_STATE).assertDoesNotExist()
    }
}
