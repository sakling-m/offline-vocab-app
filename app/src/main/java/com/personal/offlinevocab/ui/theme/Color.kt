package com.personal.offlinevocab.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Liquid Glass 配色（A06-liquid-glass）：清透的蓝青主调 + 中性冷灰底，浅/深一一对应。
 * 色值同时供 MaterialTheme 配色与 [LiquidGlassPalette] 的玻璃材质令牌使用，避免界面里散落十六进制色。
 */

internal val LightPrimary = Color(0xFF0A58CC)
internal val LightOnPrimary = Color(0xFFFFFFFF)
internal val LightBackground = Color(0xFFF1F3FA)
internal val LightOnBackground = Color(0xFF171A21)
internal val LightOnSurfaceVariant = Color(0xFF464A56)
internal val LightGoodAccent = Color(0xFF0B6236)

internal val DarkPrimary = Color(0xFF9CC7FF)
internal val DarkOnPrimary = Color(0xFF032254)
internal val DarkBackground = Color(0xFF121318)
internal val DarkOnBackground = Color(0xFFE7E9F2)
internal val DarkOnSurfaceVariant = Color(0xFFBEC4D4)

internal val LightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = Color(0xFFD7E7FF),
    onPrimaryContainer = Color(0xFF04285F),
    inversePrimary = Color(0xFFA9C8FF),
    secondary = Color(0xFF0E8F82),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFBDF1E7),
    onSecondaryContainer = Color(0xFF00352F),
    tertiary = Color(0xFFA86500),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFE2B5),
    onTertiaryContainer = Color(0xFF2E1A00),
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = Color(0xFFF6F7FC),
    onSurface = LightOnBackground,
    surfaceVariant = Color(0xFFE2E5F0),
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceTint = LightPrimary,
    inverseSurface = Color(0xFF2C2F38),
    inverseOnSurface = Color(0xFFF0F1F7),
    error = Color(0xFFB01717),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    outline = Color(0xFF7A7F8C),
    outlineVariant = Color(0xFFC9CDDA),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFBFBFE),
    surfaceDim = Color(0xFFDCE0EC),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F8FC),
    surfaceContainer = Color(0xFFEFF1F8),
    surfaceContainerHigh = Color(0xFFE8EBF4),
    surfaceContainerHighest = Color(0xFFE1E4EE),
)

internal val DarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = Color(0xFF1B4FBF),
    onPrimaryContainer = Color(0xFFD9E7FF),
    inversePrimary = LightPrimary,
    secondary = Color(0xFF6FDBC9),
    onSecondary = Color(0xFF00382F),
    secondaryContainer = Color(0xFF135144),
    onSecondaryContainer = Color(0xFFB9EFDD),
    tertiary = Color(0xFFFFC46B),
    onTertiary = Color(0xFF422C00),
    tertiaryContainer = Color(0xFF5D4200),
    onTertiaryContainer = Color(0xFFFFDEA6),
    background = DarkBackground,
    onBackground = DarkOnBackground,
    surface = DarkBackground,
    onSurface = DarkOnBackground,
    surfaceVariant = Color(0xFF3E4250),
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceTint = DarkPrimary,
    inverseSurface = Color(0xFFE7E9F2),
    inverseOnSurface = Color(0xFF2C2F38),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    outline = Color(0xFF8B91A3),
    outlineVariant = Color(0xFF3E4250),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF3A3D48),
    surfaceDim = DarkBackground,
    surfaceContainerLowest = Color(0xFF0C0D12),
    surfaceContainerLow = Color(0xFF191A21),
    surfaceContainer = Color(0xFF1E2028),
    surfaceContainerHigh = Color(0xFF282B35),
    surfaceContainerHighest = Color(0xFF333745),
)

/**
 * 评分按钮（三档大按钮 + 很简单）的语义配色；由 [OfflineVocabTheme] 随浅/深色切换提供。
 * 在 Liquid Glass 中 container 作为胶囊玻璃的染色层，accent 作为折射边缘与描边色，content 为文字色。
 */
@Immutable
data class RatingColors(
    val againContainer: Color,
    val againContent: Color,
    val againAccent: Color,
    val hardContainer: Color,
    val hardContent: Color,
    val hardAccent: Color,
    val goodContainer: Color,
    val goodContent: Color,
    val goodAccent: Color,
    val easyContainer: Color,
    val easyContent: Color,
    val easyAccent: Color,
)

internal val LightRatingColors = RatingColors(
    againContainer = Color(0xFFFFE1DD),
    againContent = Color(0xFF8A1812),
    againAccent = Color(0xFFD93025),
    hardContainer = Color(0xFFFFE8C7),
    hardContent = Color(0xFF6A3F00),
    hardAccent = Color(0xFFC26A00),
    goodContainer = Color(0xFFD6F5E3),
    goodContent = Color(0xFF0A4D2E),
    goodAccent = LightGoodAccent,
    easyContainer = Color(0xFFDCE8FF),
    easyContent = Color(0xFF163C8C),
    easyAccent = LightPrimary,
)

internal val DarkRatingColors = RatingColors(
    againContainer = Color(0xFF5A1B1B),
    againContent = Color(0xFFFFDAD6),
    againAccent = Color(0xFFFF8A80),
    hardContainer = Color(0xFF4B3400),
    hardContent = Color(0xFFFFDEA6),
    hardAccent = Color(0xFFFFB74D),
    goodContainer = Color(0xFF0D4430),
    goodContent = Color(0xFFB9EFDD),
    goodAccent = Color(0xFF66D19E),
    easyContainer = Color(0xFF1B3A78),
    easyContent = Color(0xFFD9E7FF),
    easyAccent = Color(0xFF9CC2FF),
)

/** 当前评分语义配色；未包裹在 [OfflineVocabTheme] 中时回退浅色。 */
val LocalRatingColors = staticCompositionLocalOf { LightRatingColors }
