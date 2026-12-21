package com.personal.offlinevocab.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow

/**
 * 主题模式解析（纯函数）：SYSTEM 跟随系统深浅色；LIGHT 恒浅色；DARK 恒深色。
 */
fun resolveDarkTheme(mode: ThemeMode, systemInDarkTheme: Boolean): Boolean = when (mode) {
    ThemeMode.SYSTEM -> systemInDarkTheme
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/**
 * 应用主题（A06 / Liquid Glass 改版）：浅色/深色/跟随系统 + 字号缩放 + 字体族 + 玻璃材质调色板。
 *
 * - [themeMode] 变化（例如来自设置 Flow 的新值）会立即触发重组切换配色，无需重启；
 * - [fontScale] 夹取到 0.85–1.3 后叠加到系统的 fontScale 上（仅影响 sp 字号，不影响 dp 尺寸）；
 * - [fontFamily] 为 [AppFontFamily.id]，未知值回退系统默认字体；
 * - 同时提供 [LocalRatingColors] 与 [LocalLiquidGlass]（浅/深两套 Liquid Glass 材质令牌）。
 *
 * 注意：内部读取 LocalDensity 后以 `density` 与 `fontScale * appScale` 覆盖，组合内所有文字随之缩放。
 */
@Composable
fun OfflineVocabTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    fontScale: Float = AppSettings.DEFAULTS.fontScale,
    fontFamily: String = AppSettings.DEFAULTS.fontFamily,
    systemInDarkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val darkTheme = resolveDarkTheme(themeMode, systemInDarkTheme)
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val ratingColors = if (darkTheme) DarkRatingColors else LightRatingColors
    val glassPalette = if (darkTheme) DarkLiquidGlassPalette else LightLiquidGlassPalette
    val family = AppFontFamily.fromId(fontFamily)
    val typography = remember(family) { buildAppTypography(family.family) }
    val scale = normalizeFontScale(fontScale)
    val baseDensity = LocalDensity.current
    val scaledDensity = remember(baseDensity, scale) {
        Density(baseDensity.density, baseDensity.fontScale * scale)
    }
    CompositionLocalProvider(
        LocalDensity provides scaledDensity,
        LocalRatingColors provides ratingColors,
        LocalLiquidGlass provides glassPalette,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            content = content,
        )
    }
}

/**
 * 订阅 [settings]（通常是 `SettingsRepository.observeSettings()`）：主题、字号、字体随设置流变化实时生效，不重启。
 * 首帧使用 [AppSettings.DEFAULTS]，随后由真实设置更新。
 */
@Composable
fun ObserveAppTheme(
    settings: Flow<AppSettings>,
    content: @Composable () -> Unit,
) {
    val state by settings.collectAsStateWithLifecycle(initialValue = AppSettings.DEFAULTS)
    OfflineVocabTheme(
        themeMode = state.themeMode,
        fontScale = state.fontScale,
        fontFamily = state.fontFamily,
        content = content,
    )
}

/**
 * 直接绑定 [SettingsRepository] 的主题宿主：A15 在 NavHost 外层包裹 `SettingsTheme(settingsRepository) { ... }` 即可。
 */
@Composable
fun SettingsTheme(
    repository: SettingsRepository,
    content: @Composable () -> Unit,
) {
    val settings = remember(repository) { repository.observeSettings() }
    ObserveAppTheme(settings = settings, content = content)
}
