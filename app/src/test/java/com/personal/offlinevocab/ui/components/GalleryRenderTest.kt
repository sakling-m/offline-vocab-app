package com.personal.offlinevocab.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.SpellVerdict
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.ui.theme.LiquidGlassTokens
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs

/**
 * 组件画廊真实像素渲染测试（Robolectric NATIVE 图形 + Compose captureToImage）：
 * 1) 验证浅色/深色主题下组件能真实绘制出非空白、有颜色差异的像素（Liquid Glass 材质含渐变/高光/投影）；
 * 2) 将渲染图输出到 app/build/reports/a06-gallery/{light,dark}.png 作为界面证据（不修改主工程源码/资源）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h1400dp-mdpi")
class GalleryRenderTest {

    @get:Rule
    val composeRule = createComposeRule()

    init {
        // Robolectric 原生图形模式下用硬件渲染模拟 PixelCopy，使 captureToImage 可用
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware")
    }

    @Composable
    private fun GalleryContent() {
        val word = Word(
            id = 1,
            spelling = "apple",
            phonetic = "ˈæpl",
            definition = "a round fruit with red or green skin",
            translation = "n. 苹果\nn. 苹果树",
        )
        val glass = LocalLiquidGlass.current
        LiquidGlassBackground(
            modifier = Modifier
                .width(380.dp)
                .fillMaxHeight()
                .testTag(GALLERY_TAG),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                WordCard(
                    word = word,
                    showTranslation = true,
                    showEnglishDefinition = true,
                    dotLevel = 4,
                    onSpeak = {},
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ProgressDots(level = 0)
                    ProgressDots(level = 2)
                    ProgressDots(level = 4)
                    ProgressDots(level = 6)
                    ProgressDots(level = 7)
                }
                SpellingField(
                    value = "applf",
                    onValueChange = {},
                    onSubmit = {},
                    hint = "首字母 a，共 5 个字母",
                    verdict = SpellVerdict.Close(1),
                    expected = "apple",
                )
                SpellingField(
                    value = "applf",
                    onValueChange = {},
                    onSubmit = {},
                    hint = "首字母 a，共 5 个字母",
                    verdict = SpellVerdict.Wrong(4),
                    expected = "apple",
                    showSubmitButton = false,
                )
                RatingBar(
                    onRating = { _: Rating -> },
                    revealLabel = "看答案",
                    onReveal = {},
                )
                LiquidGlassSurface(
                    modifier = Modifier.width(344.dp),
                    shape = RoundedCornerShape(LiquidGlassTokens.ControlCorner),
                    style = glass.thin,
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
                ) {
                    MeaningList(word = word)
                }
                EmptyState(
                    title = "生词本还是空的",
                    message = "查词或学习时点收藏加入生词本",
                    actionLabel = "去查词",
                    onAction = {},
                )
            }
        }
    }

    private fun renderAndSave(mode: ThemeMode, fileName: String): Bitmap {
        composeRule.setContent {
            OfflineVocabTheme(themeMode = mode, fontScale = 1.0f, fontFamily = "system") {
                GalleryContent()
            }
        }
        composeRule.waitForIdle()
        val bitmap = composeRule.onNodeWithTag(GALLERY_TAG).captureToImage().asAndroidBitmap()
        val outDir = File("build/reports/a06-gallery").apply { mkdirs() }
        File(outDir, fileName).outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return bitmap
    }

    private fun assertNonBlankAndColorful(bitmap: Bitmap) {
        assertTrue("width > 0", bitmap.width > 0)
        assertTrue("height > 0", bitmap.height > 0)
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
        // 组件画廊包含玻璃渐变、高光边缘、前景/背景/评分配色，采样颜色数应明显多于纯色画面
        assertTrue("expected many distinct colors, got ${colors.size}", colors.size >= 12)
        assertTrue("expected samples", samples > 100)
    }

    @Test
    fun gallery_lightTheme_rendersNonBlankPixels() {
        val bitmap = renderAndSave(ThemeMode.LIGHT, "light.png")
        assertNonBlankAndColorful(bitmap)
        // 顶左角为未受光斑影响的主题底色，应偏亮
        val bg = bitmap.getPixel(2, 2)
        assertTrue("light background should be bright", android.graphics.Color.red(bg) > 200)
    }

    @Test
    fun gallery_darkTheme_rendersNonBlankPixels() {
        val bitmap = renderAndSave(ThemeMode.DARK, "dark.png")
        assertNonBlankAndColorful(bitmap)
        // 顶左角保持深色主题底色 #121318 附近
        val bg = bitmap.getPixel(2, 2)
        assertTrue("dark background should be dark", android.graphics.Color.red(bg) < 60)
        assertTrue(abs(android.graphics.Color.red(bg) - 0x12) < 20)
    }

    private companion object {
        const val GALLERY_TAG = "a06_gallery"
    }
}
