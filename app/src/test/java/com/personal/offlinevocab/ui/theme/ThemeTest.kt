package com.personal.offlinevocab.ui.theme

import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTest {

    @Test
    fun resolveDarkTheme_mapsSystemLightDark() {
        assertTrue(resolveDarkTheme(ThemeMode.SYSTEM, systemInDarkTheme = true))
        assertFalse(resolveDarkTheme(ThemeMode.SYSTEM, systemInDarkTheme = false))
        assertFalse(resolveDarkTheme(ThemeMode.LIGHT, systemInDarkTheme = true))
        assertFalse(resolveDarkTheme(ThemeMode.LIGHT, systemInDarkTheme = false))
        assertTrue(resolveDarkTheme(ThemeMode.DARK, systemInDarkTheme = true))
        assertTrue(resolveDarkTheme(ThemeMode.DARK, systemInDarkTheme = false))
    }

    @Test
    fun normalizeFontScale_clampsToRange_andFallsBackOnNaN() {
        assertEquals(0.85f, normalizeFontScale(0.1f), 0f)
        assertEquals(0.85f, normalizeFontScale(0.85f), 0f)
        assertEquals(1.0f, normalizeFontScale(1.0f), 0f)
        assertEquals(1.275f, normalizeFontScale(1.275f), 0f)
        assertEquals(1.3f, normalizeFontScale(1.3f), 0f)
        assertEquals(1.3f, normalizeFontScale(5.0f), 0f)
        assertEquals(1.0f, normalizeFontScale(Float.NaN), 0f)
        assertEquals(AppSettings.FONT_SCALE_MIN, normalizeFontScale(Float.NEGATIVE_INFINITY), 0f)
    }

    @Test
    fun fontScalePreset_hasFourTiersCoveringMinToMax() {
        assertEquals(4, FontScalePreset.entries.size)
        assertEquals(AppSettings.FONT_SCALE_MIN, FontScalePreset.SMALL.scale, 0f)
        assertEquals(1.0f, FontScalePreset.STANDARD.scale, 0f)
        assertEquals(1.15f, FontScalePreset.LARGE.scale, 0f)
        assertEquals(AppSettings.FONT_SCALE_MAX, FontScalePreset.EXTRA_LARGE.scale, 0f)
        assertEquals(4, FontScalePreset.entries.map { it.label }.toSet().size)
    }

    @Test
    fun fontScalePreset_nearestPicksClosestTier() {
        assertEquals(FontScalePreset.SMALL, FontScalePreset.nearest(0.10f))
        assertEquals(FontScalePreset.SMALL, FontScalePreset.nearest(0.85f))
        assertEquals(FontScalePreset.SMALL, FontScalePreset.nearest(0.90f))
        assertEquals(FontScalePreset.STANDARD, FontScalePreset.nearest(0.95f))
        assertEquals(FontScalePreset.STANDARD, FontScalePreset.nearest(1.0f))
        assertEquals(FontScalePreset.STANDARD, FontScalePreset.nearest(1.05f))
        assertEquals(FontScalePreset.LARGE, FontScalePreset.nearest(1.10f))
        assertEquals(FontScalePreset.LARGE, FontScalePreset.nearest(1.15f))
        assertEquals(FontScalePreset.LARGE, FontScalePreset.nearest(1.20f))
        assertEquals(FontScalePreset.EXTRA_LARGE, FontScalePreset.nearest(1.25f))
        assertEquals(FontScalePreset.EXTRA_LARGE, FontScalePreset.nearest(1.30f))
        assertEquals(FontScalePreset.EXTRA_LARGE, FontScalePreset.nearest(9f))
        assertEquals(FontScalePreset.STANDARD, FontScalePreset.nearest(Float.NaN))
    }

    @Test
    fun fontFamily_fromIdResolvesKnownIds_andFallsBackToSystem() {
        assertEquals(AppFontFamily.SYSTEM, AppFontFamily.fromId("system"))
        assertEquals(AppFontFamily.SYSTEM, AppFontFamily.fromId(AppSettings.DEFAULTS.fontFamily))
        assertEquals(AppFontFamily.SERIF, AppFontFamily.fromId("serif"))
        assertEquals(AppFontFamily.SANS_SERIF, AppFontFamily.fromId("sans_serif"))
        assertEquals(AppFontFamily.MONOSPACE, AppFontFamily.fromId("monospace"))
        assertEquals(AppFontFamily.CURSIVE, AppFontFamily.fromId("cursive"))
        // 大小写/空白容错
        assertEquals(AppFontFamily.SERIF, AppFontFamily.fromId("  SERIF "))
        // 未知值/空值/null 回退系统默认
        assertEquals(AppFontFamily.SYSTEM, AppFontFamily.fromId("kaiti"))
        assertEquals(AppFontFamily.SYSTEM, AppFontFamily.fromId(""))
        assertEquals(AppFontFamily.SYSTEM, AppFontFamily.fromId(null))
        // id 唯一且全为小写非空
        val ids = AppFontFamily.entries.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.all { it.isNotBlank() && it == it.lowercase() })
        assertTrue(AppFontFamily.entries.all { it.label.isNotBlank() })
    }

    @Test
    fun buildAppTypography_appliesFontFamilyToEveryStyle() {
        val serif = buildAppTypography(FontFamily.Serif)
        val styles = listOf(
            serif.displayLarge, serif.displayMedium, serif.displaySmall,
            serif.headlineLarge, serif.headlineMedium, serif.headlineSmall,
            serif.titleLarge, serif.titleMedium, serif.titleSmall,
            serif.bodyLarge, serif.bodyMedium, serif.bodySmall,
            serif.labelLarge, serif.labelMedium, serif.labelSmall,
        )
        assertTrue(styles.all { it.fontFamily == FontFamily.Serif })

        val mono = buildAppTypography(FontFamily.Monospace)
        assertEquals(FontFamily.Monospace, mono.bodyLarge.fontFamily)
        assertEquals(FontFamily.Default, buildAppTypography().bodyLarge.fontFamily)
    }

    @Test
    fun colorSchemes_lightIsLight_darkIsDark_andDistinct() {
        assertTrue(LightColorScheme.background.luminance() > 0.8f)
        assertTrue(LightColorScheme.surface.luminance() > 0.8f)
        assertTrue(DarkColorScheme.background.luminance() < 0.05f)
        assertTrue(DarkColorScheme.surface.luminance() < 0.05f)
        assertNotEquals(LightColorScheme.background, DarkColorScheme.background)
        assertNotEquals(LightColorScheme.onSurface, DarkColorScheme.onSurface)
        assertNotEquals(LightColorScheme.primary, DarkColorScheme.primary)
        // 文本与背景对比足够（感知亮度差）
        assertTrue(LightColorScheme.onSurface.luminance() < LightColorScheme.surface.luminance())
        assertTrue(DarkColorScheme.onSurface.luminance() > DarkColorScheme.surface.luminance())
    }

    @Test
    fun ratingColors_lightAndDarkPalettesDifferForEverySemanticSlot() {
        assertNotEquals(LightRatingColors.againContainer, DarkRatingColors.againContainer)
        assertNotEquals(LightRatingColors.hardContainer, DarkRatingColors.hardContainer)
        assertNotEquals(LightRatingColors.goodContainer, DarkRatingColors.goodContainer)
        assertNotEquals(LightRatingColors.easyContainer, DarkRatingColors.easyContainer)
        assertNotEquals(LightRatingColors.goodContent, LightRatingColors.againContent)
    }
}
