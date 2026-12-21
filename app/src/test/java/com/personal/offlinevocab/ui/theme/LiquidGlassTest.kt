package com.personal.offlinevocab.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Liquid Glass 材质令牌纯 JVM 测试：圆角体系、浅/深材质差异、玻璃层合成后的文字对比度（WCAG AA 4.5:1）、
 * 背景氛围光斑几何（画廊左上角保持主题底色）。
 */
class LiquidGlassTest {

    private enum class Layer { TOP, MID, BOTTOM }

    private data class ContrastCase(
        val name: String,
        val palette: LiquidGlassPalette,
        val scheme: ColorScheme,
        val rating: RatingColors,
    )

    private fun linear(v: Float): Float =
        if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)

    private fun relativeLuminance(c: Color): Float =
        0.2126f * linear(c.red) + 0.7152f * linear(c.green) + 0.0722f * linear(c.blue)

    private fun contrast(a: Color, b: Color): Float {
        val la = relativeLuminance(a)
        val lb = relativeLuminance(b)
        return (max(la, lb) + 0.05f) / (min(la, lb) + 0.05f)
    }

    /** SrcOver 合成：fg 的不透明度可再乘 [alphaScale]。 */
    private fun over(fg: Color, bg: Color, alphaScale: Float = 1f): Color {
        val a = (fg.alpha * alphaScale).coerceIn(0f, 1f)
        return Color(
            red = fg.red * a + bg.red * (1f - a),
            green = fg.green * a + bg.green * (1f - a),
            blue = fg.blue * a + bg.blue * (1f - a),
            alpha = 1f,
        )
    }

    /** 主题底色 + 每个氛围光斑处于峰值（中心）时的背景色。 */
    private fun ambientPeaks(palette: LiquidGlassPalette, base: Color): List<Color> =
        listOf(base) + palette.backgroundBlobs.map { over(it.color, base) }

    /** 玻璃材质在代表位置（顶/中/底）的有效底色：fill → tint → 顶部 50% 高光 bloom / 底部 50% 内阴影。 */
    private fun layered(style: GlassStyle, bg: Color, layer: Layer): Color = when (layer) {
        Layer.TOP -> {
            var c = over(style.fillTop, bg)
            c = over(style.tintTop, c)
            over(style.rimHighlight, c, 0.5f)
        }
        Layer.MID -> {
            var c = over(style.fillMid, bg)
            over(style.tintMid, c)
        }
        Layer.BOTTOM -> {
            var c = over(style.fillBottom, bg)
            c = over(style.tintBottom, c)
            over(style.innerShadow, c, 0.5f)
        }
    }

    private fun lerp(a: Color, b: Color, t: Float): Color {
        val k = t.coerceIn(0f, 1f)
        return Color(
            red = a.red + (b.red - a.red) * k,
            green = a.green + (b.green - a.green) * k,
            blue = a.blue + (b.blue - a.blue) * k,
            alpha = a.alpha + (b.alpha - a.alpha) * k,
        )
    }

    /** 与 GlassSurface 绘制顺序一致的 CTA 按钮内部有效底色（填充 → 染色 → 顶部 bloom → 底部内阴影 → 斜向光泽）。 */
    private fun prominentAt(style: GlassStyle, bg: Color, t: Float, heightDp: Float): Color {
        val fill = if (t <= 0.55f) {
            lerp(style.fillTop, style.fillMid, t / 0.55f)
        } else {
            lerp(style.fillMid, style.fillBottom, (t - 0.55f) / 0.45f)
        }
        var c = over(fill, bg)
        val tint = if (t <= 0.5f) {
            lerp(style.tintTop, style.tintMid, t / 0.5f)
        } else {
            lerp(style.tintMid, style.tintBottom, (t - 0.5f) / 0.5f)
        }
        c = over(tint, c)
        val bloomHeight = minOf(heightDp * 0.42f, 56f)
        val y = t * heightDp
        if (y < bloomHeight) {
            c = over(style.rimHighlight, c, 1f - y / bloomHeight)
        }
        val shadeHeight = minOf(heightDp * 0.32f, 36f)
        if (y > heightDp - shadeHeight) {
            c = over(style.innerShadow, c, (y - (heightDp - shadeHeight)) / shadeHeight)
        }
        c = over(style.sheen, c)
        return c
    }

    @Test
    fun tokens_defineConcentricRadiiCapsulesAndMotion() {
        assertEquals(32f, LiquidGlassTokens.CardCorner.value, 0f)
        assertEquals(30f, LiquidGlassTokens.PanelCorner.value, 0f)
        assertEquals(26f, LiquidGlassTokens.FieldCorner.value, 0f)
        assertEquals(22f, LiquidGlassTokens.ControlCorner.value, 0f)
        assertTrue(LiquidGlassTokens.CardCorner > LiquidGlassTokens.PanelCorner)
        assertTrue(LiquidGlassTokens.PanelCorner > LiquidGlassTokens.FieldCorner)
        assertTrue(LiquidGlassTokens.FieldCorner > LiquidGlassTokens.ControlCorner)
        // 大圆角/胶囊多样化，不是所有容器同一圆角
        assertEquals(4, setOf(32.dp, 30.dp, 26.dp, 22.dp).size)
        assertEquals(50, LiquidGlassTokens.CAPSULE_PERCENT)
        assertTrue(LiquidGlassTokens.BorderWidth.value > 0f)
        assertTrue(LiquidGlassTokens.SpecularWidth > LiquidGlassTokens.BorderWidth)
        assertTrue(LiquidGlassTokens.RefractionWidth > LiquidGlassTokens.BorderWidth)
        assertTrue(LiquidGlassTokens.PRESSED_SCALE in 0.9f..1.0f)
        assertTrue(LiquidGlassTokens.DISABLED_ALPHA in 0.3f..0.8f)
    }

    @Test
    fun liquidGlassPalettes_lightAndDarkProvideDistinctLayeredStyles() {
        val light = LightLiquidGlassPalette
        val dark = DarkLiquidGlassPalette
        assertFalse(light.isDark)
        assertTrue(dark.isDark)
        val stylePairs = listOf(
            "regular" to (light.regular to dark.regular),
            "thin" to (light.thin to dark.thin),
            "focused" to (light.focused to dark.focused),
            "prominent" to (light.prominent to dark.prominent),
        )
        stylePairs.forEach { (name, pair) ->
            val (l, d) = pair
            assertNotEquals("$name fillTop", l.fillTop, d.fillTop)
            assertNotEquals("$name borderTop", l.borderTop, d.borderTop)
            assertNotEquals("$name shadow", l.shadow, d.shadow)
            assertTrue("$name elevation", l.shadowElevation > 0.dp && d.shadowElevation > 0.dp)
            // 每套材质都具备高光 / 内阴影 / 光泽 / 冷暖折射与投影
            listOf(l, d).forEach { style ->
                assertTrue("$name rim", style.rimHighlight.alpha > 0f)
                assertTrue("$name innerShadow", style.innerShadow.alpha > 0f)
                assertTrue("$name sheen", style.sheen.alpha > 0f)
                assertTrue("$name refraction", style.refractionCool.alpha > 0f && style.refractionWarm.alpha > 0f)
                assertTrue("$name border", style.borderTop.alpha > style.borderMid.alpha)
            }
        }
        // 染色胶囊由语义色派生，浅深两套的染色层透明度不同但都可见
        val lightTinted = light.tinted(tint = LightRatingColors.againContainer, rim = LightRatingColors.againAccent)
        val darkTinted = dark.tinted(tint = DarkRatingColors.againContainer, rim = DarkRatingColors.againAccent)
        assertTrue(lightTinted.tintTop.alpha > 0f && darkTinted.tintTop.alpha > 0f)
        assertNotEquals(lightTinted.tintTop, darkTinted.tintTop)
        assertNotEquals(lightTinted.fillTop, darkTinted.fillTop)
        // 染色玻璃的底边由 rim 强调色着色
        assertEquals(LightRatingColors.againAccent.red, lightTinted.borderBottom.red, 0.0001f)
        assertEquals(DarkRatingColors.againAccent.blue, darkTinted.borderBottom.blue, 0.0001f)
        // 玻璃珠 / 按压覆盖层
        assertNotEquals(light.beadHighlight, dark.beadHighlight)
        assertNotEquals(light.beadRim, dark.beadRim)
        assertTrue(light.inactiveBeadAlpha in 0f..1f && dark.inactiveBeadAlpha in 0f..1f)
        assertTrue(light.pressedOverlay.alpha > 0f && dark.pressedOverlay.alpha > 0f)
    }

    @Test
    fun glassStyles_keepTextContrastAtWcagAA_overAmbientBlobs() {
        val cases = listOf(
            ContrastCase("light", LightLiquidGlassPalette, LightColorScheme, LightRatingColors),
            ContrastCase("dark", DarkLiquidGlassPalette, DarkColorScheme, DarkRatingColors),
        )
        val aa = 4.5f
        for (case in cases) {
            val palette = case.palette
            val scheme = case.scheme
            val peaks = ambientPeaks(palette, scheme.background)
            val textRoles = listOf(
                "onSurface" to scheme.onSurface,
                "onSurfaceVariant" to scheme.onSurfaceVariant,
                "primary" to scheme.primary,
            )
            // 1) 卡片 / 薄玻璃 / 聚焦态：正文、次要文字、主色文字在任意光斑峰值上均 ≥ 4.5:1
            val styles = listOf("regular" to palette.regular, "thin" to palette.thin, "focused" to palette.focused)
            for ((styleName, style) in styles) {
                for (layer in Layer.entries) {
                    for (peak in peaks) {
                        val effective = layered(style, peak, layer)
                        for ((role, color) in textRoles) {
                            val ratio = contrast(color, effective)
                            assertTrue("${case.name} $styleName/$layer/$role contrast=$ratio", ratio >= aa)
                        }
                    }
                }
            }
            // 2) 直接绘制在氛围背景上的反馈文字（正确=goodAccent / 错误=error）≥ 4.5:1
            for (peak in peaks) {
                assertTrue("${case.name} goodAccent on bg", contrast(case.rating.goodAccent, peak) >= aa)
                assertTrue("${case.name} error on bg", contrast(scheme.error, peak) >= aa)
            }
            // 3) 评分胶囊（语义染色玻璃）：三档大按钮与「很简单」文字 ≥ 4.5:1
            val ratingSpecs = listOf(
                Triple(case.rating.againContainer, case.rating.againAccent, case.rating.againContent),
                Triple(case.rating.hardContainer, case.rating.hardAccent, case.rating.hardContent),
                Triple(case.rating.goodContainer, case.rating.goodAccent, case.rating.goodContent),
                Triple(case.rating.easyContainer, case.rating.easyAccent, case.rating.easyContent),
            )
            ratingSpecs.forEachIndexed { index, (tint, rim, content) ->
                val style = palette.tinted(tint = tint, rim = rim)
                for (layer in Layer.entries) {
                    for (peak in peaks) {
                        val effective = layered(style, peak, layer)
                        val ratio = contrast(content, effective)
                        assertTrue("${case.name} rating[$index]/$layer contrast=$ratio", ratio >= aa)
                    }
                }
            }
            // 4) 主按钮（prominent）：沿按钮高度 15%–85% 采样（含高光、斜向光泽与底部内阴影），文字 ≥ 4.5:1
            for (peak in peaks) {
                for (height in listOf(48f, 54f)) {
                    for (t in listOf(0.15f, 0.25f, 0.35f, 0.5f, 0.65f, 0.75f, 0.85f)) {
                        val effective = prominentAt(palette.prominent, peak, t, height)
                        val ratio = contrast(scheme.onPrimary, effective)
                        assertTrue("${case.name} prominent t=$t h=$height contrast=$ratio", ratio >= aa)
                    }
                }
            }
        }
    }

    @Test
    fun backgroundBlobs_keepGalleryTopLeftCornerUntinted_andStaySubtle() {
        val width = 380f
        val height = 1400f
        val cornerX = 2f
        val cornerY = 2f
        listOf("light" to LightLiquidGlassPalette, "dark" to DarkLiquidGlassPalette).forEach { (name, palette) ->
            assertTrue("$name blobs", palette.backgroundBlobs.size >= 3)
            palette.backgroundBlobs.forEach { blob ->
                val cx = width * blob.xFraction
                val cy = height * blob.yFraction
                val radius = width * blob.radiusFraction
                val dx = cx - cornerX
                val dy = cy - cornerY
                assertTrue("$name blob covers corner (dist=${sqrt(dx * dx + dy * dy)}, r=$radius)", sqrt(dx * dx + dy * dy) > radius)
                assertTrue("$name blob radius", blob.radiusFraction in 0.2f..0.9f)
                assertTrue("$name blob alpha", blob.color.alpha in 0.05f..0.6f)
            }
        }
    }
}
