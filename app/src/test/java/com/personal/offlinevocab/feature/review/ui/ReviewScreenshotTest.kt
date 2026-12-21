package com.personal.offlinevocab.feature.review.ui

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
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.SpellVerdict
import com.personal.offlinevocab.core.model.StudyState
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.practice.Proficiency
import com.personal.offlinevocab.feature.review.ReviewCardKind
import com.personal.offlinevocab.feature.review.VerifyOutcome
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
 * A09 复习页 Robolectric NATIVE 像素渲染测试（浅色/深色）：
 * 1) 验证无状态 [ReviewContent] 在 Liquid Glass 主题与背景上真实绘制出非空白、有层次色彩的像素；
 * 2) 输出截图到 app/build/reports/a09-screens/ 供 docs/agent-progress 留档。
 * 根主题/背景由测试模拟 A15 接线（OfflineVocabTheme + LiquidGlassBackground）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h1500dp-mdpi")
class ReviewScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    init {
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware")
    }

    @Test
    fun reviewCard_rendersLightAndDark() {
        var mode by mutableStateOf(ThemeMode.LIGHT)
        composeRule.setContent {
            OfflineVocabTheme(themeMode = mode) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize().testTag(ROOT_TAG)) {
                    ReviewContent(
                        state = sampleReviewState(),
                        onRevealAnswer = {},
                        onRate = {},
                        onSpellingChange = {},
                        onVerifySubmit = {},
                        onContinueAfterVerify = {},
                        onSpeak = {},
                        onMarkCurrentMastered = {},
                        onResumeMastered = {},
                        onStartNewBatch = {},
                        onExit = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()
        assertScreen(renderAndSave("review-light.png"), dark = false)
        composeRule.runOnIdle { mode = ThemeMode.DARK }
        composeRule.waitForIdle()
        assertScreen(renderAndSave("review-dark.png"), dark = true)
    }

    @Test
    fun summaryScreen_rendersLightAndDark() {
        var mode by mutableStateOf(ThemeMode.LIGHT)
        composeRule.setContent {
            OfflineVocabTheme(themeMode = mode) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize().testTag(ROOT_TAG)) {
                    ReviewContent(
                        state = sampleSummaryState(),
                        onRevealAnswer = {},
                        onRate = {},
                        onSpellingChange = {},
                        onVerifySubmit = {},
                        onContinueAfterVerify = {},
                        onSpeak = {},
                        onMarkCurrentMastered = {},
                        onResumeMastered = {},
                        onStartNewBatch = {},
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
        val outDir = File("build/reports/a09-screens").apply { mkdirs() }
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

    private fun sampleReviewState(): ReviewUiState {
        val word = Word(
            id = 1,
            spelling = "apple",
            phonetic = "ˈæpl",
            definition = "a round fruit with red or green skin",
            translation = "n. 苹果\nn. 苹果树",
        )
        val state = StudyState(
            wordId = word.id,
            status = CardStatus.REVIEW,
            stability = 6.5,
            difficulty = 5.0,
            dueAt = 1_797_732_000_000L,
            lastReviewAt = 1_797_645_600_000L,
            reps = 2,
            lapses = 0,
        )
        return ReviewUiState(
            mode = ReviewMode.SESSION,
            ttsReady = true,
            autoPronounce = true,
            showEnglishDefinition = true,
            card = ReviewCardUi(
                word = word,
                kind = ReviewCardKind.RECALL,
                answerRevealed = true,
                state = state,
                dotLevel = Proficiency.dotLevel(state),
            ),
            progressReviewed = 2,
            progressTotal = 4,
            verifyDone = 0,
            verifyTotal = 1,
        )
    }

    private fun sampleSummaryState(): ReviewUiState {
        val apple = Word(1, "apple", phonetic = "ˈæpl", translation = "n. 苹果")
        val apply = Word(2, "apply", phonetic = "əˈplaɪ", translation = "v. 申请")
        val appleState = StudyState(
            wordId = 1,
            status = CardStatus.REVIEW,
            stability = 12.0,
            difficulty = 5.2,
            dueAt = 1_797_818_400_000L,
            lastReviewAt = 1_797_732_000_000L,
            reps = 2,
            lapses = 0,
        )
        val applyMastered = StudyState(
            wordId = 2,
            status = CardStatus.MASTERED,
            stability = 3.0,
            difficulty = 5.6,
            dueAt = 1_797_818_400_000L,
            lastReviewAt = 1_797_732_000_000L,
            reps = 2,
            lapses = 0,
            masteredAt = 1_797_732_005_000L,
            masteredBy = MasteredBy.MANUAL,
        )
        val summary = ReviewSummaryUi(
            totalWords = 2,
            reviewedCount = 2,
            masteredCount = 1,
            manualMasteredCount = 1,
            graduatedCount = 0,
            verifyTotal = 1,
            verifyCorrect = 1,
            verifyWrong = 0,
            skippedMasteredCount = 0,
            durationMs = 6_300L,
            words = listOf(
                ReviewSummaryWordUi(
                    word = apple,
                    rating = Rating.GOOD,
                    ratingLabel = reviewRatingLabel(Rating.GOOD),
                    state = appleState,
                    dotLevel = Proficiency.dotLevel(appleState),
                    durationMs = 1_200L,
                    verify = null,
                    masteredInSession = false,
                ),
                ReviewSummaryWordUi(
                    word = apply,
                    rating = Rating.HARD,
                    ratingLabel = reviewRatingLabel(Rating.HARD),
                    state = applyMastered,
                    dotLevel = Proficiency.dotLevel(applyMastered),
                    durationMs = 2_300L,
                    verify = VerifyOutcome(
                        word = apply,
                        input = "appl",
                        verdict = SpellVerdict.Close(1),
                        correct = true,
                        durationMs = 600L,
                    ),
                    masteredInSession = true,
                ),
            ),
            masteredWords = listOf(MasteredWordUi(apply, applyMastered)),
            hasMoreDue = true,
            nextHint = "今日仍有到期单词，可继续复习",
        )
        return ReviewUiState(
            mode = ReviewMode.SUMMARY,
            ttsReady = true,
            autoPronounce = true,
            summary = summary,
            progressReviewed = 2,
            progressTotal = 2,
            verifyDone = 1,
            verifyTotal = 1,
            masteredWords = listOf(MasteredWordUi(apply, applyMastered)),
            masteredTotalCount = 1,
            todayReviewsDone = 2,
            todayAgainCount = 0,
            dueCountNow = 1,
            canStartNewBatch = true,
        )
    }

    private companion object {
        const val ROOT_TAG = "a09_screen_root"
    }
}
