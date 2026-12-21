package com.personal.offlinevocab.feature.learn.ui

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
import com.personal.offlinevocab.core.model.Gate
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.SessionResult
import com.personal.offlinevocab.core.model.SessionSummary
import com.personal.offlinevocab.core.model.SessionTask
import com.personal.offlinevocab.core.model.SessionType
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.model.Word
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
 * A08 学习页 Robolectric NATIVE 像素渲染测试（浅色/深色）：
 * 1) 验证无状态 [LearnContent] 在 Liquid Glass 主题与背景上真实绘制出非空白、有层次色彩的像素；
 * 2) 输出截图到 app/build/reports/a08-screens/ 供 docs/agent-progress 留档。
 * 根主题/背景由测试模拟 A15 接线（OfflineVocabTheme + LiquidGlassBackground）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h1500dp-mdpi")
class LearnScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    init {
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware")
    }

    @Test
    fun introScreen_rendersLightAndDark() {
        var mode by mutableStateOf(ThemeMode.LIGHT)
        composeRule.setContent {
            OfflineVocabTheme(themeMode = mode) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize().testTag(ROOT_TAG)) {
                    LearnContent(
                        state = sampleIntroState(),
                        onSelfRating = {},
                        onRevealAnswer = {},
                        onSelectOption = {},
                        onSpellingChange = {},
                        onSpellingSubmit = {},
                        onContinue = {},
                        onSpeak = {},
                        onNextGroup = {},
                        onExit = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()
        assertScreen(renderAndSave("learn-light.png"), dark = false)
        composeRule.runOnIdle { mode = ThemeMode.DARK }
        composeRule.waitForIdle()
        assertScreen(renderAndSave("learn-dark.png"), dark = true)
    }

    @Test
    fun summaryScreen_rendersLightAndDark() {
        var mode by mutableStateOf(ThemeMode.LIGHT)
        composeRule.setContent {
            OfflineVocabTheme(themeMode = mode) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize().testTag(ROOT_TAG)) {
                    LearnContent(
                        state = sampleSummaryState(),
                        onSelfRating = {},
                        onRevealAnswer = {},
                        onSelectOption = {},
                        onSpellingChange = {},
                        onSpellingSubmit = {},
                        onContinue = {},
                        onSpeak = {},
                        onNextGroup = {},
                        onExit = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()
        assertScreen(renderAndSave("summary-light.png"), dark = false)
        composeRule.runOnIdle { mode = ThemeMode.DARK }
        composeRule.waitForIdle()
        assertScreen(renderAndSave("summary-dark.png"), dark = true)
    }

    private fun renderAndSave(fileName: String): Bitmap {
        val bitmap = composeRule.onNodeWithTag(ROOT_TAG).captureToImage().asAndroidBitmap()
        val outDir = File("build/reports/a08-screens").apply { mkdirs() }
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

    private fun sampleIntroState(): LearnUiState {
        val word = Word(
            id = 1,
            spelling = "apple",
            phonetic = "ˈæpl",
            translation = "n. 苹果\nn. 苹果树",
            pos = "n:60",
        )
        val task = SessionTask(
            wordId = word.id,
            gate = Gate.INTRO,
            sessionType = SessionType.LEARN,
            word = word,
            autoSpeak = true,
        )
        return LearnUiState(
            mode = LearnMode.SESSION,
            bookId = 1,
            bookName = "四级",
            ttsReady = true,
            autoPronounce = true,
            task = LearnTaskUi(
                task = task,
                groupNumber = 1,
                groupTotal = 4,
                groupFinished = 1,
                dotLevel = 0,
            ),
        )
    }

    private fun sampleSummaryState(): LearnUiState {
        val words = listOf(
            Word(1, "apple", phonetic = "ˈæpl", translation = "n. 苹果"),
            Word(2, "apply", phonetic = "əˈplaɪ", translation = "v. 申请"),
            Word(3, "banana", phonetic = "bəˈnɑːnə", translation = "n. 香蕉"),
            Word(4, "cat", phonetic = "kæt", translation = "n. 猫"),
        )
        val results = listOf(
            SessionResult(1, Rating.GOOD, 0, true, true, 3),
            SessionResult(2, Rating.HARD, 1, true, true, 7),
            SessionResult(3, Rating.GOOD, 0, true, true, 3),
            SessionResult(4, Rating.AGAIN, 8, true, false, 8),
        )
        val dots = listOf(2, 1, 2, 0)
        val summary = SessionSummary(
            sessionType = SessionType.LEARN,
            totalWords = 4,
            masteredCount = 3,
            unmasteredCount = 1,
            totalErrors = 9,
            results = results,
            durationMs = 84_000,
        )
        return LearnUiState(
            mode = LearnMode.SUMMARY,
            bookId = 1,
            bookName = "四级",
            ttsReady = true,
            summary = LearnSummaryUi(
                summary = summary,
                words = results.mapIndexed { index, result ->
                    LearnSummaryWordUi(
                        result = result,
                        word = words[index],
                        dotLevel = dots[index],
                        ratingLabel = ratingLabel(result.rating),
                    )
                },
                canNextGroup = true,
                nextHint = null,
            ),
        )
    }

    private companion object {
        const val ROOT_TAG = "a08_screen_root"
    }
}
