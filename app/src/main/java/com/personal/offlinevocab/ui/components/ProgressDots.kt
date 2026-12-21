package com.personal.offlinevocab.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.StudyState
import com.personal.offlinevocab.core.practice.Proficiency
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme

object ProgressDotsDefaults {
    /** 八颗圆点对应 L0–L7（Proficiency.MAX_LEVEL + 1）。 */
    const val DOT_COUNT: Int = Proficiency.MAX_LEVEL + 1
    val DotSize: Dp = 8.dp
    val DotSpacing: Dp = 4.dp
}

/** 把等级夹取到 0..7（L0–L7）。 */
fun normalizeDotLevel(level: Int): Int = level.coerceIn(0, Proficiency.MAX_LEVEL)

/** 给定等级（夹取后）应点亮的圆点数量 = 等级（L0 点亮 0 颗，L7 点亮 7 颗，共 8 颗槽位）。 */
fun filledDotCount(level: Int): Int = normalizeDotLevel(level)

/**
 * 熟练度圆点（v2.2 §5.5 / U7）：八颗圆点，按 [Proficiency] 的 L0–L7 点亮前 level 颗。
 * 纯展示组件：通过参数驱动；用 state/status+stability 重载可直接复用 [Proficiency.dotLevel]。
 *
 * Liquid Glass 改版：点亮圆点为带左上高光与底部内阴影的「液态玻璃珠」，未点亮为半透明磨砂空槽 + 细亮边；
 * 尺寸、间距、语义（`熟练度 L{level}`）与参数签名保持不变。
 */
@Composable
fun ProgressDots(
    level: Int,
    modifier: Modifier = Modifier,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    inactiveColor: Color = MaterialTheme.colorScheme.outlineVariant,
    dotSize: Dp = ProgressDotsDefaults.DotSize,
    spacing: Dp = ProgressDotsDefaults.DotSpacing,
) {
    val glass = LocalLiquidGlass.current
    val clamped = normalizeDotLevel(level)
    val description = "熟练度 L$clamped"
    Row(
        modifier = modifier
            .clearAndSetSemantics {
                contentDescription = description
                testTag = VocabTestTags.PROGRESS_DOTS
            },
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(ProgressDotsDefaults.DOT_COUNT) { index ->
            val active = index < clamped
            Canvas(modifier = Modifier.size(dotSize)) {
                val radius = size.minDimension / 2f
                if (radius <= 0f) return@Canvas
                val rimWidth = 0.75.dp.toPx().coerceAtMost(radius * 0.6f)
                val highlightCenter = Offset(size.width * 0.34f, size.height * 0.28f)
                if (active) {
                    drawCircle(color = activeColor)
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to glass.beadHighlight,
                            0.55f to glass.beadHighlight.copy(alpha = glass.beadHighlight.alpha * 0.35f),
                            1f to Color.Transparent,
                            center = highlightCenter,
                            radius = radius * 1.15f,
                        ),
                        radius = radius,
                    )
                    drawCircle(
                        brush = Brush.verticalGradient(
                            0f to Color.Transparent,
                            1f to Color.Black.copy(alpha = if (glass.isDark) 0.24f else 0.12f),
                            startY = size.height * 0.45f,
                            endY = size.height,
                        ),
                        radius = radius,
                    )
                    drawCircle(
                        color = glass.beadRim.copy(alpha = glass.beadRim.alpha * 0.7f),
                        radius = radius - rimWidth / 2f,
                        style = Stroke(width = rimWidth),
                    )
                } else {
                    drawCircle(color = inactiveColor.copy(alpha = glass.inactiveBeadAlpha))
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to glass.beadHighlight.copy(alpha = glass.beadHighlight.alpha * 0.45f),
                            1f to Color.Transparent,
                            center = highlightCenter,
                            radius = radius,
                        ),
                        radius = radius,
                    )
                    drawCircle(
                        color = glass.beadRim.copy(alpha = glass.beadRim.alpha * 0.65f),
                        radius = radius - rimWidth / 2f,
                        style = Stroke(width = rimWidth),
                    )
                }
            }
        }
    }
}

/** 由学习状态换算圆点（无记录/未学 → L0；MASTERED → L7）。 */
@Composable
fun ProgressDots(
    state: StudyState?,
    modifier: Modifier = Modifier,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    inactiveColor: Color = MaterialTheme.colorScheme.outlineVariant,
    dotSize: Dp = ProgressDotsDefaults.DotSize,
    spacing: Dp = ProgressDotsDefaults.DotSpacing,
) {
    ProgressDots(
        level = Proficiency.dotLevel(state),
        modifier = modifier,
        activeColor = activeColor,
        inactiveColor = inactiveColor,
        dotSize = dotSize,
        spacing = spacing,
    )
}

/** 由卡片状态与 FSRS 稳定性换算圆点。 */
@Composable
fun ProgressDots(
    status: CardStatus,
    stability: Double,
    modifier: Modifier = Modifier,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    inactiveColor: Color = MaterialTheme.colorScheme.outlineVariant,
    dotSize: Dp = ProgressDotsDefaults.DotSize,
    spacing: Dp = ProgressDotsDefaults.DotSpacing,
) {
    ProgressDots(
        level = Proficiency.dotLevel(status, stability),
        modifier = modifier,
        activeColor = activeColor,
        inactiveColor = inactiveColor,
        dotSize = dotSize,
        spacing = spacing,
    )
}

@Preview(showBackground = true)
@Composable
private fun ProgressDotsPreview() {
    OfflineVocabTheme {
        LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.padding(16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ProgressDots(level = 0)
                    ProgressDots(level = 3)
                    ProgressDots(level = 5)
                    ProgressDots(level = 7)
                }
            }
        }
    }
}
