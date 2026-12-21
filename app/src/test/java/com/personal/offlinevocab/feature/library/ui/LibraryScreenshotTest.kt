package com.personal.offlinevocab.feature.library.ui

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
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.Book
import com.personal.offlinevocab.core.model.BookPlan
import com.personal.offlinevocab.core.model.BookSource
import com.personal.offlinevocab.core.model.CustomBookImportPreview
import com.personal.offlinevocab.core.model.DailyStat
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.model.UnitRange
import com.personal.offlinevocab.feature.library.domain.LibraryPlanCalculator
import com.personal.offlinevocab.feature.library.importer.ImportSource
import com.personal.offlinevocab.feature.library.ui.books.BookCardModel
import com.personal.offlinevocab.feature.library.ui.books.BooksContent
import com.personal.offlinevocab.feature.library.ui.books.BooksUiState
import com.personal.offlinevocab.feature.library.ui.importer.BookImportContent
import com.personal.offlinevocab.feature.library.ui.importer.BookImportUiState
import com.personal.offlinevocab.feature.library.ui.importer.ImportPhase
import com.personal.offlinevocab.feature.library.ui.plan.BookPlanContent
import com.personal.offlinevocab.feature.library.ui.plan.BookPlanUiState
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
 * A07 三个页面的 Robolectric NATIVE 像素渲染测试（浅色/深色）：
 * 1) 验证页面可真实绘制出非空白、有层次色彩的像素；
 * 2) 输出截图到 app/build/reports/a07-screens/ 供 docs/agent-progress 留档。
 * 页面根背景/主题由测试模拟 A15 接线（OfflineVocabTheme + LiquidGlassBackground）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h1500dp-mdpi")
class LibraryScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    init {
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware")
    }

    @Test
    fun booksScreen_rendersLightAndDark() {
        var mode by mutableStateOf(ThemeMode.LIGHT)
        composeRule.setContent {
            OfflineVocabTheme(themeMode = mode) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize().testTag(ROOT_TAG)) {
                    BooksContent(
                        state = sampleBooksState(),
                        onOpenImport = {},
                        onOpenPlan = {},
                        onSetActive = {},
                        onStartLearn = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()
        assertScreen(renderAndSave("books-light.png"), dark = false)
        composeRule.runOnIdle { mode = ThemeMode.DARK }
        composeRule.waitForIdle()
        assertScreen(renderAndSave("books-dark.png"), dark = true)
    }

    @Test
    fun planScreen_rendersLightAndDark() {
        var mode by mutableStateOf(ThemeMode.LIGHT)
        composeRule.setContent {
            OfflineVocabTheme(themeMode = mode) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize().testTag(ROOT_TAG)) {
                    BookPlanContent(
                        state = samplePlanState(),
                        onBack = {},
                        onStartLearn = {},
                        onSetActive = {},
                        onRangeStartChange = {},
                        onRangeEndChange = {},
                        onApplyRange = {},
                        onClearRange = {},
                        onResetProgress = {},
                        onDeleteBook = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()
        assertScreen(renderAndSave("plan-light.png"), dark = false)
        composeRule.runOnIdle { mode = ThemeMode.DARK }
        composeRule.waitForIdle()
        assertScreen(renderAndSave("plan-dark.png"), dark = true)
    }

    @Test
    fun importScreen_rendersLightAndDark() {
        var mode by mutableStateOf(ThemeMode.LIGHT)
        composeRule.setContent {
            OfflineVocabTheme(themeMode = mode) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize().testTag(ROOT_TAG)) {
                    BookImportContent(
                        state = sampleImportState(),
                        onBack = {},
                        onSourceSelected = {},
                        onPickFile = {},
                        onTextChange = {},
                        onBookNameChange = {},
                        onBbdcSourceChange = {},
                        onConfirm = {},
                        onOverwrite = {},
                        onReset = {},
                        onViewPlan = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()
        assertScreen(renderAndSave("import-light.png"), dark = false)
        composeRule.runOnIdle { mode = ThemeMode.DARK }
        composeRule.waitForIdle()
        assertScreen(renderAndSave("import-dark.png"), dark = true)
    }

    private fun renderAndSave(fileName: String): Bitmap {
        val bitmap = composeRule.onNodeWithTag(ROOT_TAG).captureToImage().asAndroidBitmap()
        val outDir = File("build/reports/a07-screens").apply { mkdirs() }
        File(outDir, fileName).outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return bitmap
    }

    private fun assertScreen(bitmap: Bitmap, dark: Boolean) {
        assertTrue(bitmap.width == 400 && bitmap.height == 1500)
        val colors = HashSet<Int>()
        var samples = 0
        val stepX = (bitmap.width / 40).coerceAtLeast(1)
        val stepY = (bitmap.height / 80).coerceAtLeast(1)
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

    private fun card(
        book: Book,
        learned: Int,
        mastered: Int,
        remaining: Int,
        unitRange: UnitRange? = null,
        rangeNew: Int = remaining,
        active: Boolean,
        dailyNew: Int = 20,
    ): BookCardModel {
        val plan = BookPlan(
            book = book,
            cursor = if (learned > 0) learned else 0,
            startedAt = if (learned > 0) 1L else null,
            learnedCount = learned,
            masteredCount = mastered,
            remainingNewCount = remaining,
            unitRange = unitRange,
            unitRangeNewCount = rangeNew,
        )
        val summary = LibraryPlanCalculator.summarize(
            plan = plan,
            settings = AppSettings(dailyNew = dailyNew, dailyReviewLimit = 200),
            todayStat = null,
            isActive = active,
        )
        return BookCardModel(plan = plan, summary = summary)
    }

    private fun sampleBooksState(): BooksUiState {
        val cet4 = card(Book(1, "cet4", "四级", 3846, false, BookSource.ECDICT, null), learned = 420, mastered = 85, remaining = 3426, active = true)
        val ielts = card(Book(2, "ielts", "雅思", 5038, false, BookSource.ECDICT, null), learned = 0, mastered = 0, remaining = 5038, active = false)
        val custom = card(
            Book(9, "custom-9", "不背单词生词本", 120, true, BookSource.BBDC_EXPORT, 1000L),
            learned = 34, mastered = 8, remaining = 86, unitRange = UnitRange(11, 60), rangeNew = 30, active = false,
        )
        val notebook = card(Book(10, "notebook", "生词本", 42, false, BookSource.NOTEBOOK, 1001L), learned = 6, mastered = 2, remaining = 36, active = false)
        return BooksUiState(
            loading = false,
            cards = listOf(cet4, ielts, custom, notebook),
            activeBookId = 1,
            activeBookName = "四级",
            dailyNew = 20,
        )
    }

    private fun samplePlanState(): BookPlanUiState {
        val card = card(
            book = Book(9, "custom-9", "不背单词生词本", 120, true, BookSource.BBDC_EXPORT, 1000L),
            learned = 34, mastered = 8, remaining = 86, unitRange = UnitRange(11, 60), rangeNew = 30, active = true,
        )
        val plan = card.plan
        val settings = AppSettings(dailyNew = 20, dailyReviewLimit = 200)
        val today = DailyStat(day = "2026-12-20", newLearned = 5, reviews = 12)
        return BookPlanUiState(
            loading = false,
            plan = plan,
            summary = LibraryPlanCalculator.summarize(plan, settings, today, isActive = true),
            active = true,
            settings = settings,
            todayStat = today,
            rangeStartInput = "11",
            rangeEndInput = "60",
            canDelete = true,
            isNotebook = false,
        )
    }

    private fun sampleImportState(): BookImportUiState {
        val preview = CustomBookImportPreview(
            totalInput = 22,
            validUniqueCount = 20,
            matchedEcdictCount = 6,
            newWordCount = 14,
            duplicateCount = 1,
            invalidCount = 1,
            matchedSamples = listOf("abandon", "apple", "apply", "banana", "cat", "dog"),
            newSamples = listOf("zealous", "quokka", "nimbus", "quasar", "zephyr", "obsidian", "vermilion", "labyrinth", "solstice", "equinox"),
        )
        return BookImportUiState(
            source = ImportSource.PASTE,
            rawText = "abandon\tv. 放弃\napple\tn. 苹果\nzealous\ta. 热心的\nApple\tn. 重复\nlonelyword",
            bookName = "不背单词生词本",
            bbdcSource = true,
            recordCount = 22,
            skippedLines = 0,
            preview = preview,
            phase = ImportPhase.IDLE,
        )
    }

    private companion object {
        const val ROOT_TAG = "a07_screen_root"
    }
}
