package com.personal.offlinevocab.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Liquid Glass 材质设计令牌（iOS 26 风格）：大圆角 / 胶囊、磨砂玻璃透光填充、
 * 顶部高光、底部内阴影、斜向光泽、冷暖折射边缘与柔和投影。所有数值集中在此，组件不得散落魔法色值。
 */
object LiquidGlassTokens {
    /** 卡片类玻璃面板的大圆角（32dp）。 */
    val CardCorner: Dp = 32.dp
    /** 空状态等浮动面板圆角（30dp）。 */
    val PanelCorner: Dp = 30.dp
    /** 输入框圆角（26dp）。 */
    val FieldCorner: Dp = 26.dp
    /** 次级控件圆角（22dp）。 */
    val ControlCorner: Dp = 22.dp
    /** 胶囊控件的圆角百分比。 */
    const val CAPSULE_PERCENT: Int = 50
    /** 玻璃外缘主描边宽度。 */
    val BorderWidth: Dp = 1.dp
    /** 顶部镜面高光弧宽度。 */
    val SpecularWidth: Dp = 1.5.dp
    /** 冷暖折射边缘宽度。 */
    val RefractionWidth: Dp = 1.75.dp
    /** 按下时的轻微收缩比例（不改变布局）。 */
    const val PRESSED_SCALE: Float = 0.975f
    /** 禁用态整体透明度。 */
    const val DISABLED_ALPHA: Float = 0.55f
}

/**
 * 一套玻璃材质的绘制规格。
 * - fill*：半透明磨砂底色渐变（透出下方氛围背景）；
 * - tint*：可选的染色层（评分胶囊、主按钮等）；
 * - border*：外缘渐变描边；rimHighlight / innerShadow：顶部受光与底部内阴影；
 * - sheen：斜向光泽带；refractionCool / refractionWarm：边缘冷暖折射色；
 * - shadow / shadowElevation：外层柔和投影。
 */
@Immutable
data class GlassStyle(
    val fillTop: Color,
    val fillMid: Color,
    val fillBottom: Color,
    val tintTop: Color = Color.Transparent,
    val tintMid: Color = Color.Transparent,
    val tintBottom: Color = Color.Transparent,
    val borderTop: Color,
    val borderMid: Color,
    val borderBottom: Color,
    val rimHighlight: Color,
    val innerShadow: Color,
    val sheen: Color,
    val refractionCool: Color,
    val refractionWarm: Color,
    val shadow: Color,
    val shadowElevation: Dp,
)

/** 背景氛围光斑：以相对尺寸定位的柔和径向渐变，为玻璃提供可被"折射"的层次。 */
@Immutable
data class GlassBlob(
    val xFraction: Float,
    val yFraction: Float,
    val radiusFraction: Float,
    val color: Color,
)

/**
 * 浅/深两套 Liquid Glass 材质调色板；由 [OfflineVocabTheme] 通过 [LocalLiquidGlass] 提供。
 * [tinted] 以语义色（容器色 + 强调色）派生染色胶囊玻璃，保持 rating 等语义色的一致性。
 */
@Immutable
data class LiquidGlassPalette(
    val isDark: Boolean,
    val regular: GlassStyle,
    val thin: GlassStyle,
    val focused: GlassStyle,
    val prominent: GlassStyle,
    val backgroundBlobs: List<GlassBlob>,
    val beadHighlight: Color,
    val beadRim: Color,
    val inactiveBeadAlpha: Float,
    val pressedOverlay: Color,
) {
    fun tinted(
        tint: Color,
        rim: Color = tint,
        elevation: Dp = regular.shadowElevation,
    ): GlassStyle = if (isDark) {
        GlassStyle(
            fillTop = Color.White.copy(alpha = 0.10f),
            fillMid = Color.White.copy(alpha = 0.07f),
            fillBottom = Color.White.copy(alpha = 0.05f),
            tintTop = tint.copy(alpha = 0.46f),
            tintMid = tint.copy(alpha = 0.34f),
            tintBottom = tint.copy(alpha = 0.26f),
            borderTop = Color.White.copy(alpha = 0.46f),
            borderMid = Color.White.copy(alpha = 0.14f),
            borderBottom = rim.copy(alpha = 0.40f),
            rimHighlight = Color.White.copy(alpha = 0.10f),
            innerShadow = Color.Black.copy(alpha = 0.22f),
            sheen = Color.White.copy(alpha = 0.06f),
            refractionCool = Color(0xFF8FE3FF).copy(alpha = 0.20f),
            refractionWarm = Color(0xFFFFC4A8).copy(alpha = 0.12f),
            shadow = Color.Black.copy(alpha = 0.32f),
            shadowElevation = elevation,
        )
    } else {
        GlassStyle(
            fillTop = Color.White.copy(alpha = 0.70f),
            fillMid = Color.White.copy(alpha = 0.55f),
            fillBottom = Color.White.copy(alpha = 0.44f),
            tintTop = tint.copy(alpha = 0.56f),
            tintMid = tint.copy(alpha = 0.44f),
            tintBottom = tint.copy(alpha = 0.34f),
            borderTop = Color.White.copy(alpha = 0.95f),
            borderMid = Color.White.copy(alpha = 0.30f),
            borderBottom = rim.copy(alpha = 0.46f),
            rimHighlight = Color.White.copy(alpha = 0.32f),
            innerShadow = Color(0xFF22346B).copy(alpha = 0.06f),
            sheen = Color.White.copy(alpha = 0.16f),
            refractionCool = Color(0xFF86D8FF).copy(alpha = 0.28f),
            refractionWarm = Color(0xFFFFC0A6).copy(alpha = 0.18f),
            shadow = Color(0xFF22346B).copy(alpha = 0.14f),
            shadowElevation = elevation,
        )
    }
}

internal val LightLiquidGlassPalette = LiquidGlassPalette(
    isDark = false,
    regular = GlassStyle(
        fillTop = Color.White.copy(alpha = 0.80f),
        fillMid = Color.White.copy(alpha = 0.66f),
        fillBottom = Color(0xFFE9F1FF).copy(alpha = 0.58f),
        borderTop = Color.White.copy(alpha = 0.96f),
        borderMid = Color.White.copy(alpha = 0.42f),
        borderBottom = Color.White.copy(alpha = 0.70f),
        rimHighlight = Color.White.copy(alpha = 0.38f),
        innerShadow = Color(0xFF22346B).copy(alpha = 0.06f),
        sheen = Color.White.copy(alpha = 0.16f),
        refractionCool = Color(0xFF7FD6FF).copy(alpha = 0.30f),
        refractionWarm = Color(0xFFFFC4B0).copy(alpha = 0.20f),
        shadow = Color(0xFF1F3570).copy(alpha = 0.16f),
        shadowElevation = 18.dp,
    ),
    thin = GlassStyle(
        fillTop = Color.White.copy(alpha = 0.66f),
        fillMid = Color.White.copy(alpha = 0.50f),
        fillBottom = Color(0xFFE6EEFF).copy(alpha = 0.44f),
        borderTop = Color.White.copy(alpha = 0.92f),
        borderMid = Color.White.copy(alpha = 0.30f),
        borderBottom = Color.White.copy(alpha = 0.58f),
        rimHighlight = Color.White.copy(alpha = 0.28f),
        innerShadow = Color(0xFF22346B).copy(alpha = 0.05f),
        sheen = Color.White.copy(alpha = 0.12f),
        refractionCool = Color(0xFF7FD6FF).copy(alpha = 0.24f),
        refractionWarm = Color(0xFFFFC4B0).copy(alpha = 0.16f),
        shadow = Color(0xFF1F3570).copy(alpha = 0.12f),
        shadowElevation = 10.dp,
    ),
    focused = GlassStyle(
        fillTop = Color.White.copy(alpha = 0.74f),
        fillMid = Color.White.copy(alpha = 0.60f),
        fillBottom = Color(0xFFE1EDFF).copy(alpha = 0.54f),
        borderTop = Color(0xFF4C93FF).copy(alpha = 0.90f),
        borderMid = LightPrimary.copy(alpha = 0.42f),
        borderBottom = LightPrimary.copy(alpha = 0.82f),
        rimHighlight = Color.White.copy(alpha = 0.32f),
        innerShadow = Color(0xFF22346B).copy(alpha = 0.05f),
        sheen = Color.White.copy(alpha = 0.14f),
        refractionCool = Color(0xFF9BE4FF).copy(alpha = 0.30f),
        refractionWarm = Color(0xFFFFC9D8).copy(alpha = 0.14f),
        shadow = LightPrimary.copy(alpha = 0.20f),
        shadowElevation = 14.dp,
    ),
    prominent = GlassStyle(
        fillTop = Color(0xFF124FB8).copy(alpha = 0.94f),
        fillMid = Color(0xFF0A44A6).copy(alpha = 0.94f),
        fillBottom = Color(0xFF08388C).copy(alpha = 0.94f),
        tintTop = Color.White.copy(alpha = 0.02f),
        tintMid = Color.Transparent,
        tintBottom = Color(0xFF042F86).copy(alpha = 0.16f),
        borderTop = Color.White.copy(alpha = 0.62f),
        borderMid = Color.White.copy(alpha = 0.16f),
        borderBottom = Color(0xFFBBD4FF).copy(alpha = 0.35f),
        rimHighlight = Color.White.copy(alpha = 0.12f),
        innerShadow = Color(0xFF001B4D).copy(alpha = 0.22f),
        sheen = Color.White.copy(alpha = 0.08f),
        refractionCool = Color(0xFFB8ECFF).copy(alpha = 0.30f),
        refractionWarm = Color(0xFFFFD2B8).copy(alpha = 0.14f),
        shadow = Color(0xFF0A3FA8).copy(alpha = 0.32f),
        shadowElevation = 16.dp,
    ),
    backgroundBlobs = listOf(
        GlassBlob(0.92f, 0.065f, 0.62f, Color(0xFF8EC5FF).copy(alpha = 0.55f)),
        GlassBlob(-0.04f, 0.38f, 0.58f, Color(0xFF8BE8DA).copy(alpha = 0.42f)),
        GlassBlob(0.88f, 0.78f, 0.60f, Color(0xFFFFC38E).copy(alpha = 0.40f)),
        GlassBlob(0.06f, 1.00f, 0.50f, Color(0xFFFFB5C9).copy(alpha = 0.28f)),
    ),
    beadHighlight = Color.White.copy(alpha = 0.80f),
    beadRim = Color.White.copy(alpha = 0.75f),
    inactiveBeadAlpha = 0.60f,
    pressedOverlay = Color(0xFF1F3570).copy(alpha = 0.06f),
)

internal val DarkLiquidGlassPalette = LiquidGlassPalette(
    isDark = true,
    regular = GlassStyle(
        fillTop = Color.White.copy(alpha = 0.10f),
        fillMid = Color.White.copy(alpha = 0.06f),
        fillBottom = Color(0xFF9CC0FF).copy(alpha = 0.05f),
        borderTop = Color.White.copy(alpha = 0.50f),
        borderMid = Color.White.copy(alpha = 0.12f),
        borderBottom = Color.White.copy(alpha = 0.28f),
        rimHighlight = Color.White.copy(alpha = 0.10f),
        innerShadow = Color.Black.copy(alpha = 0.32f),
        sheen = Color.White.copy(alpha = 0.07f),
        refractionCool = Color(0xFF7FDFFF).copy(alpha = 0.24f),
        refractionWarm = Color(0xFFFFB89C).copy(alpha = 0.12f),
        shadow = Color.Black.copy(alpha = 0.42f),
        shadowElevation = 20.dp,
    ),
    thin = GlassStyle(
        fillTop = Color.White.copy(alpha = 0.085f),
        fillMid = Color.White.copy(alpha = 0.05f),
        fillBottom = Color(0xFF9CC0FF).copy(alpha = 0.04f),
        borderTop = Color.White.copy(alpha = 0.38f),
        borderMid = Color.White.copy(alpha = 0.09f),
        borderBottom = Color.White.copy(alpha = 0.20f),
        rimHighlight = Color.White.copy(alpha = 0.08f),
        innerShadow = Color.Black.copy(alpha = 0.24f),
        sheen = Color.White.copy(alpha = 0.05f),
        refractionCool = Color(0xFF7FDFFF).copy(alpha = 0.18f),
        refractionWarm = Color(0xFFFFB89C).copy(alpha = 0.08f),
        shadow = Color.Black.copy(alpha = 0.30f),
        shadowElevation = 10.dp,
    ),
    focused = GlassStyle(
        fillTop = Color.White.copy(alpha = 0.11f),
        fillMid = Color.White.copy(alpha = 0.07f),
        fillBottom = Color(0xFF9CC0FF).copy(alpha = 0.08f),
        borderTop = Color(0xFFB8D7FF).copy(alpha = 0.82f),
        borderMid = DarkPrimary.copy(alpha = 0.38f),
        borderBottom = DarkPrimary.copy(alpha = 0.72f),
        rimHighlight = Color.White.copy(alpha = 0.09f),
        innerShadow = Color.Black.copy(alpha = 0.26f),
        sheen = Color.White.copy(alpha = 0.06f),
        refractionCool = Color(0xFF9BE8FF).copy(alpha = 0.26f),
        refractionWarm = Color(0xFFB8C8FF).copy(alpha = 0.14f),
        shadow = Color(0xFF0A2E6E).copy(alpha = 0.46f),
        shadowElevation = 14.dp,
    ),
    prominent = GlassStyle(
        fillTop = Color(0xFFA5CCFF).copy(alpha = 0.95f),
        fillMid = Color(0xFF86B8FF).copy(alpha = 0.95f),
        fillBottom = Color(0xFF5F9BFF).copy(alpha = 0.95f),
        tintTop = Color.White.copy(alpha = 0.04f),
        tintMid = Color.Transparent,
        tintBottom = Color.Transparent,
        borderTop = Color.White.copy(alpha = 0.75f),
        borderMid = Color.White.copy(alpha = 0.20f),
        borderBottom = Color(0xFF2F62C4).copy(alpha = 0.55f),
        rimHighlight = Color.White.copy(alpha = 0.14f),
        innerShadow = Color(0xFF143A8C).copy(alpha = 0.20f),
        sheen = Color.White.copy(alpha = 0.10f),
        refractionCool = Color(0xFFE3F6FF).copy(alpha = 0.30f),
        refractionWarm = Color(0xFFFFE0CC).copy(alpha = 0.14f),
        shadow = Color(0xFF06153A).copy(alpha = 0.50f),
        shadowElevation = 16.dp,
    ),
    backgroundBlobs = listOf(
        GlassBlob(0.92f, 0.06f, 0.62f, Color(0xFF3D7DFF).copy(alpha = 0.30f)),
        GlassBlob(-0.04f, 0.38f, 0.56f, Color(0xFF13B8A6).copy(alpha = 0.22f)),
        GlassBlob(0.90f, 0.79f, 0.58f, Color(0xFFFF9552).copy(alpha = 0.16f)),
        GlassBlob(0.05f, 1.00f, 0.48f, Color(0xFF5B7CFF).copy(alpha = 0.18f)),
    ),
    beadHighlight = Color.White.copy(alpha = 0.62f),
    beadRim = Color.White.copy(alpha = 0.30f),
    inactiveBeadAlpha = 0.72f,
    pressedOverlay = Color.White.copy(alpha = 0.07f),
)

/** 当前 Liquid Glass 材质调色板；未包裹在 [OfflineVocabTheme] 中时回退浅色。 */
val LocalLiquidGlass = staticCompositionLocalOf { LightLiquidGlassPalette }
