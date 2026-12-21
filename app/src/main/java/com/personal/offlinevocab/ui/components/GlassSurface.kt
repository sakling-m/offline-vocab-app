package com.personal.offlinevocab.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.personal.offlinevocab.ui.theme.GlassStyle
import com.personal.offlinevocab.ui.theme.LiquidGlassTokens
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass

/**
 * Liquid Glass 可复用玻璃面板（iOS 26 风格，纯 Compose 绘制，无新依赖、minSdk 24 全版本可用）：
 * 半透明磨砂渐变底 + 顶部受光高光 + 底部内阴影 + 斜向光泽 + 冷暖折射边缘 + 渐变描边 + 多层柔和投影。
 * 内部绘制完全遵循 [LocalLiquidGlass] 的浅/深材质令牌；传入 [onClick] 时具备无涟漪的按压缩放反馈与无障碍语义。
 *
 * 注意：Compose 1.13.1 尚无「背景模糊（backdrop blur）」公共 API，磨砂通透感由
 * 半透明渐变层叠加在 [LiquidGlassBackground] 的柔和氛围光斑上实现，不引入第三方模糊库。
 */
@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(LiquidGlassTokens.CardCorner),
    style: GlassStyle = LocalLiquidGlass.current.regular,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    role: Role? = Role.Button,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit,
) {
    val palette = LocalLiquidGlass.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val interactive = onClick != null
    val activePress = interactive && enabled && pressed
    val scale by animateFloatAsState(
        targetValue = if (activePress) LiquidGlassTokens.PRESSED_SCALE else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 1100f),
        label = "liquidGlassPressScale",
    )
    val glassModifier = modifier
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            alpha = if (interactive && !enabled) LiquidGlassTokens.DISABLED_ALPHA else 1f
        }
        .liquidGlassSurface(
            shape = shape,
            style = style,
            pressed = activePress,
            pressedOverlay = palette.pressedOverlay,
        )
        .then(
            if (onClick != null) {
                Modifier
                    .semantics { if (!enabled) disabled() }
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        enabled = enabled,
                        role = role,
                        onClick = onClick,
                    )
            } else {
                Modifier
            },
        )
    Box(modifier = glassModifier, contentAlignment = contentAlignment) {
        Box(
            modifier = Modifier.padding(contentPadding),
            contentAlignment = contentAlignment,
            content = content,
        )
    }
}

/**
 * Liquid Glass 氛围背景：主题底色 + 若干柔和径向光斑（浅色天蓝/薄荷/杏色/玫瑰，深色湛蓝/青绿/暖橙）。
 * 为玻璃面板提供可透出的前后景层次；页面根布局复用（A15 接线时包在 NavHost 外层）。
 */
@Composable
fun LiquidGlassBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val palette = LocalLiquidGlass.current
    val baseColor = MaterialTheme.colorScheme.background
    Box(
        modifier = modifier.drawBehind {
            drawRect(color = baseColor)
            palette.backgroundBlobs.forEach { blob ->
                val center = Offset(size.width * blob.xFraction, size.height * blob.yFraction)
                val radius = size.width * blob.radiusFraction
                if (radius <= 0f) return@forEach
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to blob.color,
                        0.42f to blob.color.copy(alpha = blob.color.alpha * 0.42f),
                        1f to Color.Transparent,
                        center = center,
                        radius = radius,
                    ),
                    radius = radius,
                    center = center,
                )
            }
        },
        content = content,
    )
}

/** 玻璃材质绘制修饰符：外层投影（不裁剪）→ 形状裁剪 → 半透明材质各层。 */
internal fun Modifier.liquidGlassSurface(
    shape: Shape,
    style: GlassStyle,
    pressed: Boolean,
    pressedOverlay: Color,
): Modifier = this
    .then(
        if (style.shadowElevation > 0.dp) {
            Modifier.drawBehind { drawGlassShadow(shape, style) }
        } else {
            Modifier
        },
    )
    .clip(shape)
    .drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val w = size.width
        val h = size.height

        val fillBrush = Brush.linearGradient(
            0f to style.fillTop,
            0.55f to style.fillMid,
            1f to style.fillBottom,
            start = Offset(0f, 0f),
            end = Offset(w, h),
        )
        val hasTint = style.tintTop.alpha > 0f || style.tintMid.alpha > 0f || style.tintBottom.alpha > 0f
        val tintBrush = if (hasTint) {
            Brush.linearGradient(
                0f to style.tintTop,
                0.5f to style.tintMid,
                1f to style.tintBottom,
                start = Offset(0f, 0f),
                end = Offset(w, h),
            )
        } else {
            null
        }
        val bloomHeight = minOf(h * 0.42f, 56.dp.toPx())
        val bloomBrush = Brush.verticalGradient(
            0f to style.rimHighlight,
            1f to Color.Transparent,
            startY = 0f,
            endY = bloomHeight,
        )
        val shadeHeight = minOf(h * 0.32f, 36.dp.toPx())
        val shadeBrush = Brush.verticalGradient(
            0f to Color.Transparent,
            1f to style.innerShadow,
            startY = h - shadeHeight,
            endY = h,
        )
        val sheenBrush = Brush.linearGradient(
            0f to Color.Transparent,
            0.34f to Color.Transparent,
            0.46f to style.sheen,
            0.58f to Color.Transparent,
            1f to Color.Transparent,
            start = Offset(0f, 0f),
            end = Offset(w, h),
        )
        val refractionBrush = Brush.linearGradient(
            0f to style.refractionCool,
            0.40f to Color.Transparent,
            0.60f to Color.Transparent,
            1f to style.refractionWarm,
            start = Offset(w, 0f),
            end = Offset(0f, h),
        )
        val borderBrush = Brush.linearGradient(
            0f to style.borderTop,
            0.46f to style.borderMid,
            1f to style.borderBottom,
            start = Offset(0f, 0f),
            end = Offset(w, h),
        )
        val specularBrush = Brush.verticalGradient(
            0f to style.rimHighlight,
            0.5f to Color.Transparent,
            startY = 0f,
            endY = h * 0.55f,
        )

        val borderWidth = LiquidGlassTokens.BorderWidth.toPx()
        val specularWidth = LiquidGlassTokens.SpecularWidth.toPx()
        val refractionWidth = LiquidGlassTokens.RefractionWidth.toPx()
        val hasRefraction = style.refractionCool.alpha > 0f || style.refractionWarm.alpha > 0f

        onDrawBehind {
            // 1) 半透明磨砂底
            drawRect(brush = fillBrush)
            // 2) 语义染色层（评分胶囊 / 主按钮）
            if (tintBrush != null) {
                drawRect(brush = tintBrush)
            }
            // 3) 顶部受光、底部内阴影
            drawRect(brush = bloomBrush)
            drawRect(brush = shadeBrush)
            // 4) 斜向光泽带
            drawRect(brush = sheenBrush)
            // 5) 冷暖折射边缘 + 渐变描边 + 顶部镜面高光弧
            if (hasRefraction) {
                drawOutline(outline, brush = refractionBrush, style = Stroke(width = refractionWidth))
            }
            drawOutline(outline, brush = borderBrush, style = Stroke(width = borderWidth))
            drawOutline(outline, brush = specularBrush, style = Stroke(width = specularWidth))
            if (pressed) {
                drawRect(color = pressedOverlay)
            }
        }
    }

/** 多层外扩描边近似柔和投影：只在形状外侧可见（内侧被玻璃面板覆盖），不依赖 RenderNode 阴影。 */
private fun DrawScope.drawGlassShadow(shape: Shape, style: GlassStyle) {
    val elevation = style.shadowElevation.toPx()
    if (elevation <= 0f) return
    val outline = shape.createOutline(size, layoutDirection, this)
    val steps = listOf(
        0.18f to 0.50f,
        0.48f to 0.28f,
        0.90f to 0.15f,
        1.45f to 0.075f,
        2.10f to 0.035f,
    )
    translate(top = elevation * 0.16f) {
        steps.forEach { (widthFactor, alphaFactor) ->
            drawOutline(
                outline = outline,
                color = style.shadow.copy(alpha = style.shadow.alpha * alphaFactor),
                style = Stroke(width = elevation * widthFactor),
            )
        }
    }
}
