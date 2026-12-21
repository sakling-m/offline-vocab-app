package com.personal.offlinevocab.feature.word.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.MasteredBy
import com.personal.offlinevocab.core.model.Note
import com.personal.offlinevocab.core.model.RelatedWord
import com.personal.offlinevocab.core.model.StudyState
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.model.WordDetail
import com.personal.offlinevocab.core.model.WordForm
import com.personal.offlinevocab.core.model.WordRoot
import com.personal.offlinevocab.core.model.WrongWordItem
import com.personal.offlinevocab.core.practice.Proficiency
import com.personal.offlinevocab.ui.components.LiquidGlassBackground
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * A10 Robolectric NATIVE 像素渲染测试（浅色/深色）：
 * 输出到 app/build/reports/a10-screens/：
 * - detail-{light,dark}.png（单词详情页完整内容：WordCard + 释义/英文释义 + 学习状态 L2 + 操作栏 +
 *   词形/词根/相关词/所属词书/笔记与编辑器）；
 * - notebook-{light,dark}.png（生词本标签页：多条不同状态/圆点的词条行）；
 * - wrong-{light,dark}.png（错词标签页：错误次数/最近错误时间/状态/圆点 + 加入生词本）；
 * - notes-{light,dark}.png（全部笔记列表页：两条已编辑笔记）。
 * 根主题/背景由测试模拟 A15 接线（OfflineVocabTheme + LiquidGlassBackground）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h1700dp-mdpi")
class WordScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    init {
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware")
    }

    @Test
    fun detailScreen_rendersLightAndDark() {
        var mode by mutableStateOf(ThemeMode.LIGHT)
        composeRule.setContent {
            OfflineVocabTheme(themeMode = mode) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize().testTag(ROOT_TAG)) {
                    WordDetailContent(
                        state = sampleDetailState(),
                        onBack = {},
                        onRetry = {},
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
        composeRule.waitForIdle()
        assertScreen(renderAndSave("detail-light.png"), dark = false)
        composeRule.runOnIdle { mode = ThemeMode.DARK }
        composeRule.waitForIdle()
        assertScreen(renderAndSave("detail-dark.png"), dark = true)
    }

    @Test
    fun notebookAndWrongScreens_renderLightAndDark() {
        var mode by mutableStateOf(ThemeMode.LIGHT)
        var state by mutableStateOf(sampleNotebookState())
        composeRule.setContent {
            OfflineVocabTheme(themeMode = mode) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize().testTag(ROOT_TAG)) {
                    NotebookContent(
                        state = state,
                        onTabChange = {},
                        onOpenNotes = {},
                        onOpenWord = {},
                        onRemoveFromNotebook = {},
                        onToggleNotebookForWrong = {},
                        onRetry = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()
        assertScreen(renderAndSave("notebook-light.png"), dark = false)
        composeRule.runOnIdle { mode = ThemeMode.DARK }
        composeRule.waitForIdle()
        assertScreen(renderAndSave("notebook-dark.png"), dark = true)

        composeRule.runOnIdle {
            mode = ThemeMode.LIGHT
            state = sampleWrongState()
        }
        composeRule.waitForIdle()
        assertScreen(renderAndSave("wrong-light.png"), dark = false)
        composeRule.runOnIdle { mode = ThemeMode.DARK }
        composeRule.waitForIdle()
        assertScreen(renderAndSave("wrong-dark.png"), dark = true)
    }

    @Test
    fun notesScreen_rendersLightAndDark() {
        var mode by mutableStateOf(ThemeMode.LIGHT)
        composeRule.setContent {
            OfflineVocabTheme(themeMode = mode) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize().testTag(ROOT_TAG)) {
                    NotesContent(
                        state = sampleNotesState(),
                        onBack = {},
                        onRetry = {},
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
        composeRule.waitForIdle()
        assertScreen(renderAndSave("notes-light.png"), dark = false)
        composeRule.runOnIdle { mode = ThemeMode.DARK }
        composeRule.waitForIdle()
        assertScreen(renderAndSave("notes-dark.png"), dark = true)
    }

    private fun renderAndSave(fileName: String): Bitmap {
        val bitmap = composeRule.onNodeWithTag(ROOT_TAG).captureToImage().asAndroidBitmap()
        val outDir = File("build/reports/a10-screens").apply { mkdirs() }
        File(outDir, fileName).outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return bitmap
    }

    private fun assertScreen(bitmap: Bitmap, dark: Boolean) {
        assertTrue(bitmap.width == 400 && bitmap.height == 1700)
        val colors = HashSet<Int>()
        var samples = 0
        val stepX = (bitmap.width / 40).coerceAtLeast(1)
        val stepY = (bitmap.height / 85).coerceAtLeast(1)
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                colors += bitmap.getPixel(x, y)
                samples++
                x += stepX
            }
            y += stepY
        }
        assertTrue("expected many distinct colors, got ${colors.size}", colors.size >= 12)
        assertTrue("expected samples", samples > 100)
        val bg = bitmap.getPixel(2, 2)
        if (dark) {
            assertTrue("dark background should be dark", android.graphics.Color.red(bg) < 60)
        } else {
            assertTrue("light background should be bright", android.graphics.Color.red(bg) > 200)
        }
    }

    private fun sampleWord(id: Long, spelling: String, phonetic: String, translation: String, definition: String = "") =
        Word(id = id, spelling = spelling, sw = spelling, phonetic = phonetic, translation = translation, definition = definition)

    private fun sampleDetailState(): WordDetailUiState {
        val abandon = sampleWord(
            id = 1,
            spelling = "abandon",
            phonetic = "əˈbændən",
            translation = "v. 放弃；抛弃\nn. 放任",
            definition = "to leave someone or something behind",
        )
        val abandoned = sampleWord(
            id = 2,
            spelling = "abandoned",
            phonetic = "əˈbændənd",
            translation = "a. 被抛弃的；废弃的",
        )
        val state = StudyState(
            wordId = 1,
            status = CardStatus.REVIEW,
            stability = 6.5,
            difficulty = 5.1,
            dueAt = WORD_UI_T0 + 2 * WORD_UI_DAY_MS,
            lastReviewAt = WORD_UI_T0 - WORD_UI_DAY_MS,
            reps = 3,
            lapses = 1,
        )
        val detail = WordDetail(
            word = abandon,
            forms = listOf(
                WordForm(1, 1, "p", "abandoned"),
                WordForm(2, 1, "d", "abandoned"),
                WordForm(3, 1, "i", "abandoning"),
            ),
            lemmas = emptyList(),
            roots = listOf(WordRoot("ab-", "away", listOf("abandon", "abandoned"))),
            relatedWords = listOf(RelatedWord(abandoned, "same-root", "ab-")),
            studyState = state,
            inNotebook = true,
            notes = emptyList(),
            bookCodes = listOf("cet4", "zk", "notebook"),
        )
        return WordDetailUiState(
            wordId = 1,
            mode = WordDetailMode.CONTENT,
            detail = detail,
            notes = listOf(
                NoteRowUi(
                    note = Note(1, 1, "谐音记忆：a + band + on → 乐队散了，只好放弃。", WORD_UI_T0 - 60_000, WORD_UI_T0),
                    updatedAtLabel = "2026-12-20 10:00",
                    edited = true,
                ),
            ),
            bookLabels = listOf("四级", "中考", "生词本"),
            dotLevel = Proficiency.dotLevel(state),
            ttsReady = true,
            autoPronounce = true,
            showEnglishDefinition = true,
            notice = "已加入生词本「abandon」",
        )
    }

    private fun sampleNotebookState(): NotebookUiState {
        val state1 = StudyState(
            wordId = 1,
            status = CardStatus.REVIEW,
            stability = 12.0,
            difficulty = 5.2,
            dueAt = WORD_UI_T0 + WORD_UI_DAY_MS,
            lastReviewAt = WORD_UI_T0,
            reps = 4,
            lapses = 0,
        )
        val state2 = StudyState(
            wordId = 3,
            status = CardStatus.LEARNING,
            stability = 2.2,
            difficulty = 5.8,
            dueAt = WORD_UI_T0 + WORD_UI_DAY_MS,
            lastReviewAt = WORD_UI_T0,
            reps = 1,
            lapses = 0,
        )
        val state3 = StudyState(
            wordId = 5,
            status = CardStatus.MASTERED,
            stability = 6.0,
            difficulty = 5.0,
            dueAt = Long.MAX_VALUE,
            lastReviewAt = WORD_UI_T0 - WORD_UI_DAY_MS,
            reps = 2,
            lapses = 0,
            masteredAt = WORD_UI_T0 - WORD_UI_DAY_MS,
            masteredBy = MasteredBy.MANUAL,
        )
        val rows = listOf(
            NotebookRowUi(
                word = sampleWord(1, "abandon", "əˈbændən", "v. 放弃；抛弃"),
                addedAt = WORD_UI_T0,
                addedAtLabel = "今天 10:00",
                studyState = state1,
                dotLevel = Proficiency.dotLevel(state1),
                statusLabel = "复习中",
            ),
            NotebookRowUi(
                word = sampleWord(3, "apple", "ˈæpl", "n. 苹果"),
                addedAt = WORD_UI_T0 - 1000,
                addedAtLabel = "昨天 21:15",
                studyState = state2,
                dotLevel = Proficiency.dotLevel(state2),
                statusLabel = "学习中",
            ),
            NotebookRowUi(
                word = sampleWord(5, "banana", "bəˈnɑːnə", "n. 香蕉"),
                addedAt = WORD_UI_T0 - 86_400_000L,
                addedAtLabel = "12-15 08:30",
                studyState = state3,
                dotLevel = Proficiency.dotLevel(state3),
                statusLabel = "已掌握",
            ),
        )
        return NotebookUiState(
            tab = NotebookTab.NOTEBOOK,
            notebookMode = WordListScreenMode.CONTENT,
            notebookRows = rows,
            wrongMode = WordListScreenMode.CONTENT,
            notice = null,
        )
    }

    private fun sampleWrongState(): NotebookUiState {
        val appleState = StudyState(
            wordId = 3,
            status = CardStatus.RELEARNING,
            stability = 1.4,
            difficulty = 6.1,
            dueAt = WORD_UI_T0,
            lastReviewAt = WORD_UI_T0 - 86_400_000L,
            reps = 3,
            lapses = 2,
        )
        val bananaState = StudyState(
            wordId = 5,
            status = CardStatus.REVIEW,
            stability = 3.5,
            difficulty = 5.4,
            dueAt = WORD_UI_T0 + 86_400_000L,
            lastReviewAt = WORD_UI_T0 - 3_600_000L,
            reps = 2,
            lapses = 0,
        )
        val wrongRows = listOf(
            WrongWordRowUi(
                item = WrongWordItem(sampleWord(3, "apple", "ˈæpl", "n. 苹果"), wrongCount = 3, lastWrongAt = WORD_UI_T0 - 86_400_000L, studyState = appleState),
                dotLevel = Proficiency.dotLevel(appleState),
                statusLabel = "重学中",
                wrongCountLabel = "错误 3 次",
                lastWrongLabel = "昨天 10:00",
                inNotebook = true,
            ),
            WrongWordRowUi(
                item = WrongWordItem(sampleWord(5, "banana", "bəˈnɑːnə", "n. 香蕉"), wrongCount = 1, lastWrongAt = WORD_UI_T0 - 3_600_000L, studyState = bananaState),
                dotLevel = Proficiency.dotLevel(bananaState),
                statusLabel = "复习中",
                wrongCountLabel = "错误 1 次",
                lastWrongLabel = "今天 09:00",
                inNotebook = false,
            ),
        )
        return NotebookUiState(
            tab = NotebookTab.WRONG_WORDS,
            notebookMode = WordListScreenMode.CONTENT,
            notebookRows = emptyList(),
            wrongMode = WordListScreenMode.CONTENT,
            wrongRows = wrongRows,
            notice = "已加入生词本「banana」",
        )
    }

    private fun sampleNotesState(): NotesUiState {
        val apple = sampleWord(3, "apple", "ˈæpl", "n. 苹果")
        val abandon = sampleWord(1, "abandon", "əˈbændən", "v. 放弃；抛弃")
        val rows = listOf(
            NoteListRowUi(
                note = Note(2, 1, "谐音记忆：a + band + on → 乐队散了，只好放弃。", WORD_UI_T0 - 120_000, WORD_UI_T0),
                word = abandon,
                updatedAtLabel = "2026-12-20 10:00",
                edited = true,
            ),
            NoteListRowUi(
                note = Note(1, 3, "搭配：an apple a day keeps the doctor away.", WORD_UI_T0 - 300_000, WORD_UI_T0 - 300_000),
                word = apple,
                updatedAtLabel = "2026-12-20 09:55",
                edited = false,
            ),
        )
        return NotesUiState(
            mode = WordListScreenMode.CONTENT,
            rows = rows,
            notice = null,
        )
    }

    private companion object {
        const val ROOT_TAG = "a10_screen_root"
    }
}
