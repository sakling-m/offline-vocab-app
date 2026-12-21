package com.personal.offlinevocab.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.personal.offlinevocab.core.model.AppSettings
import kotlin.math.abs

/**
 * 可选字体（设置项 `font_family` 的取值）。全部使用系统内置字体族，不打包字体文件。
 * 未知/空值回退 [SYSTEM]（对应设置表默认值 "system"）。
 */
enum class AppFontFamily(
    val id: String,
    val label: String,
    val family: FontFamily,
) {
    SYSTEM("system", "系统默认", FontFamily.Default),
    SERIF("serif", "衬线体", FontFamily.Serif),
    SANS_SERIF("sans_serif", "无衬线体", FontFamily.SansSerif),
    MONOSPACE("monospace", "等宽体", FontFamily.Monospace),
    CURSIVE("cursive", "手写体", FontFamily.Cursive);

    companion object {
        val DEFAULT: AppFontFamily = SYSTEM

        fun fromId(id: String?): AppFontFamily {
            val normalized = id?.trim()?.lowercase()
            return entries.firstOrNull { it.id == normalized } ?: SYSTEM
        }
    }
}

/**
 * 四档字号预设（M9 设置页字号选项）：对应 `font_scale` 0.85–1.3。
 * 主题实际按存储的 fontScale（夹取后连续值）生效；本枚举供设置页展示四档选项及显示当前档位。
 */
enum class FontScalePreset(val label: String, val scale: Float) {
    SMALL("小", 0.85f),
    STANDARD("标准", 1.0f),
    LARGE("大", 1.15f),
    EXTRA_LARGE("特大", 1.3f);

    companion object {
        /** 取与给定缩放最接近的预设档位；越界先夹取，NaN 回退标准档。 */
        fun nearest(scale: Float): FontScalePreset {
            val normalized = normalizeFontScale(scale)
            return entries.minByOrNull { abs(it.scale - normalized) } ?: STANDARD
        }
    }
}

/** 夹取字号缩放到 0.85–1.3；NaN 回退默认 1.0。 */
fun normalizeFontScale(scale: Float): Float =
    if (scale.isNaN()) {
        AppSettings.DEFAULTS.fontScale
    } else {
        scale.coerceIn(AppSettings.FONT_SCALE_MIN, AppSettings.FONT_SCALE_MAX)
    }

/**
 * 生成全部排版样式都使用指定 [fontFamily] 的 Material3 Typography（字号缩放由 LocalDensity.fontScale 统一处理）。
 * Liquid Glass 改版：收紧标题字距、放大展示字号并统一半粗层级，中文通过字重/字号对比形成类似 SF Pro 的清爽层级；
 * 仅调整字号、行高、字距与字重，不引入任何额外字体文件，5 种系统字体族照常生效。
 */
fun buildAppTypography(fontFamily: FontFamily = FontFamily.Default): Typography {
    val base = Typography()
    return Typography(
        displayLarge = base.displayLarge.copy(
            fontFamily = fontFamily,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.6).sp,
        ),
        displayMedium = base.displayMedium.copy(
            fontFamily = fontFamily,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.5).sp,
        ),
        displaySmall = base.displaySmall.copy(
            fontFamily = fontFamily,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.4).sp,
        ),
        headlineLarge = base.headlineLarge.copy(
            fontFamily = fontFamily,
            fontSize = 36.sp,
            lineHeight = 44.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.5).sp,
        ),
        headlineMedium = base.headlineMedium.copy(
            fontFamily = fontFamily,
            fontSize = 30.sp,
            lineHeight = 38.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.3).sp,
        ),
        headlineSmall = base.headlineSmall.copy(
            fontFamily = fontFamily,
            fontSize = 24.sp,
            lineHeight = 32.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.2).sp,
        ),
        titleLarge = base.titleLarge.copy(
            fontFamily = fontFamily,
            fontSize = 22.sp,
            lineHeight = 28.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        titleMedium = base.titleMedium.copy(
            fontFamily = fontFamily,
            fontSize = 17.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.sp,
        ),
        titleSmall = base.titleSmall.copy(
            fontFamily = fontFamily,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        bodyLarge = base.bodyLarge.copy(
            fontFamily = fontFamily,
            fontSize = 17.sp,
            lineHeight = 26.sp,
            letterSpacing = (-0.1).sp,
        ),
        bodyMedium = base.bodyMedium.copy(
            fontFamily = fontFamily,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            letterSpacing = 0.sp,
        ),
        bodySmall = base.bodySmall.copy(
            fontFamily = fontFamily,
            fontSize = 13.sp,
            lineHeight = 18.sp,
        ),
        labelLarge = base.labelLarge.copy(
            fontFamily = fontFamily,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        labelMedium = base.labelMedium.copy(
            fontFamily = fontFamily,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium,
        ),
        labelSmall = base.labelSmall.copy(
            fontFamily = fontFamily,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Medium,
        ),
    )
}
