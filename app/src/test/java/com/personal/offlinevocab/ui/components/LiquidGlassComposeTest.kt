package com.personal.offlinevocab.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.ui.theme.DarkLiquidGlassPalette
import com.personal.offlinevocab.ui.theme.LightLiquidGlassPalette
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

private data class GlassSnapshot(
    val isDark: Boolean,
    val regularFillTop: Color,
    val prominentFillTop: Color,
    val fontScale: Float,
    val bodyFontFamily: FontFamily?,
)

/**
 * Liquid Glass 主题/面板/背景的电脑端 Robolectric + Compose 测试：
 * 主题切换时玻璃材质令牌随浅/深/跟随系统同步；LiquidGlassSurface 具备点击/禁用语义；
 * LiquidGlassBackground 真实绘制出主题底色 + 氛围光斑（像素验证）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiquidGlassComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    init {
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware")
    }

    @Test
    fun offlineVocabTheme_providesGlassPalette_followingLightDarkSystem_andKeepsFontSettings() {
        var mode by mutableStateOf(ThemeMode.LIGHT)
        var systemDark by mutableStateOf(false)
        var latest: GlassSnapshot? = null
        composeRule.setContent {
            OfflineVocabTheme(
                themeMode = mode,
                fontScale = 1.15f,
                fontFamily = "serif",
                systemInDarkTheme = systemDark,
            ) {
                val glass = LocalLiquidGlass.current
                val snapshot = GlassSnapshot(
                    isDark = glass.isDark,
                    regularFillTop = glass.regular.fillTop,
                    prominentFillTop = glass.prominent.fillTop,
                    fontScale = LocalDensity.current.fontScale,
                    bodyFontFamily = MaterialTheme.typography.bodyLarge.fontFamily,
                )
                SideEffect { latest = snapshot }
                Text(text = "glass-probe")
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            val s = checkNotNull(latest)
            assertFalse(s.isDark)
            assertEquals(LightLiquidGlassPalette.regular.fillTop, s.regularFillTop)
            assertEquals(LightLiquidGlassPalette.prominent.fillTop, s.prominentFillTop)
            assertEquals(1.15f, s.fontScale, 0.0001f)
            assertEquals(FontFamily.Serif, s.bodyFontFamily)
        }

        composeRule.runOnIdle { mode = ThemeMode.DARK }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            val s = checkNotNull(latest)
            assertTrue(s.isDark)
            assertEquals(DarkLiquidGlassPalette.regular.fillTop, s.regularFillTop)
            assertEquals(DarkLiquidGlassPalette.prominent.fillTop, s.prominentFillTop)
            assertEquals(1.15f, s.fontScale, 0.0001f)
        }

        composeRule.runOnIdle {
            mode = ThemeMode.SYSTEM
            systemDark = true
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            val s = checkNotNull(latest)
            assertTrue(s.isDark)
            assertEquals(DarkLiquidGlassPalette.regular.fillTop, s.regularFillTop)
        }

        composeRule.runOnIdle { systemDark = false }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            val s = checkNotNull(latest)
            assertFalse(s.isDark)
            assertEquals(LightLiquidGlassPalette.regular.fillTop, s.regularFillTop)
        }
    }

    @Test
    fun liquidGlassSurface_clickableAndDisabledSemantics() {
        var clicks = 0
        composeRule.setContent {
            OfflineVocabTheme {
                Column {
                    LiquidGlassSurface(
                        onClick = { clicks++ },
                        modifier = Modifier
                            .width(140.dp)
                            .height(48.dp)
                            .testTag("glass_enabled"),
                    ) {
                        Text(text = "可用")
                    }
                    LiquidGlassSurface(
                        onClick = { clicks += 100 },
                        enabled = false,
                        modifier = Modifier
                            .width(140.dp)
                            .height(48.dp)
                            .testTag("glass_disabled"),
                    ) {
                        Text(text = "禁用")
                    }
                }
            }
        }
        composeRule.onNodeWithTag("glass_enabled").assertIsEnabled().performClick()
        composeRule.onNodeWithTag("glass_disabled").assertIsNotEnabled().performClick()
        composeRule.runOnIdle { assertEquals(1, clicks) }
    }

    @Test
    @Config(qualifiers = "w400dp-h560dp-mdpi")
    fun liquidGlassBackground_drawsBaseColorAtCornerAndAmbientBlobsInside() {
        var mode by mutableStateOf(ThemeMode.LIGHT)
        composeRule.setContent {
            OfflineVocabTheme(themeMode = mode) {
                LiquidGlassBackground(
                    modifier = Modifier
                        .width(380.dp)
                        .height(520.dp)
                        .testTag(BG_TAG),
                ) {}
            }
        }
        composeRule.waitForIdle()
        val light = composeRule.onNodeWithTag(BG_TAG).captureToImage().asAndroidBitmap()
        assertBackground(light, baseRed = 0xF1, baseGreen = 0xF3, baseBlue = 0xFA)

        composeRule.runOnIdle { mode = ThemeMode.DARK }
        composeRule.waitForIdle()
        val dark = composeRule.onNodeWithTag(BG_TAG).captureToImage().asAndroidBitmap()
        assertBackground(dark, baseRed = 0x12, baseGreen = 0x13, baseBlue = 0x18)
    }

    private fun assertBackground(bitmap: Bitmap, baseRed: Int, baseGreen: Int, baseBlue: Int) {
        assertEquals(380, bitmap.width)
        assertEquals(520, bitmap.height)
        val corner = bitmap.getPixel(2, 2)
        assertTrue(abs(android.graphics.Color.red(corner) - baseRed) <= 4)
        assertTrue(abs(android.graphics.Color.green(corner) - baseGreen) <= 4)
        assertTrue(abs(android.graphics.Color.blue(corner) - baseBlue) <= 4)

        // 右上角光斑中心（x=0.92w, y=0.065h）应明显偏蓝，与底色不同
        val blobX = (bitmap.width * 0.92f).toInt()
        val blobY = (bitmap.height * 0.065f).toInt()
        val blob = bitmap.getPixel(blobX, blobY)
        assertTrue("corner and blob should differ", blob != corner)
        val blueMinusRed = android.graphics.Color.blue(blob) - android.graphics.Color.red(blob)
        assertTrue("expected blue ambient blob, blue-red=$blueMinusRed", blueMinusRed > 20)
    }

    private companion object {
        const val BG_TAG = "liquid_glass_bg"
    }
}
