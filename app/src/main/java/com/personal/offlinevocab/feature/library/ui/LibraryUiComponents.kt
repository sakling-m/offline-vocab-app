package com.personal.offlinevocab.feature.library.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.personal.offlinevocab.feature.library.LibraryTags
import com.personal.offlinevocab.ui.components.LiquidGlassSurface
import com.personal.offlinevocab.ui.theme.LiquidGlassTokens
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass
import com.personal.offlinevocab.ui.theme.LocalRatingColors

/** A07 页面级玻璃按钮样式。 */
enum class LibraryButtonKind { PRIMARY, SECONDARY, DANGER }

/**
 * A07 通用顶部栏：可选圆形玻璃返回按钮 + 标题/副标题 + 右侧操作槽。
 * 页面根背景由 A15 的 LiquidGlassBackground 提供，这里保持透明。
 */
@Composable
fun LibraryTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (onBack != null) {
            LiquidGlassSurface(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .testTag(LibraryTags.BACK_BUTTON)
                    .semantics { contentDescription = "返回" },
                shape = CircleShape,
                style = glass.thin,
                contentPadding = PaddingValues(0.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "←",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface,
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = colorScheme.onSurface,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                )
            }
        }
        trailing()
    }
}

/** 胶囊玻璃按钮（主操作/次操作/危险操作）。 */
@Composable
fun LibraryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: LibraryButtonKind = LibraryButtonKind.SECONDARY,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 11.dp),
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    val style = when (kind) {
        LibraryButtonKind.PRIMARY -> glass.prominent
        LibraryButtonKind.SECONDARY -> glass.thin
        LibraryButtonKind.DANGER -> glass.tinted(
            tint = colorScheme.errorContainer,
            rim = colorScheme.error,
            elevation = glass.thin.shadowElevation,
        )
    }
    val textColor = when (kind) {
        LibraryButtonKind.PRIMARY -> colorScheme.onPrimary
        LibraryButtonKind.SECONDARY -> colorScheme.onSurface
        LibraryButtonKind.DANGER -> colorScheme.onErrorContainer
    }
    LiquidGlassSurface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(percent = LiquidGlassTokens.CAPSULE_PERCENT),
        style = style,
        contentPadding = contentPadding,
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = textColor,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * 液态玻璃输入框（受控：value + onValueChange）。聚焦时使用 glass.focused 蓝色折射描边。
 * 内部使用 String 版 BasicTextField 以保持受控 value API（与 A06 SpellingField 相同约定）。
 */
@Suppress("DEPRECATION")
@Composable
fun GlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else 8,
    keyboardType: KeyboardType = KeyboardType.Text,
    testTag: String? = null,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val style = when {
        !enabled -> glass.thin
        focused -> glass.focused
        else -> glass.thin
    }
    val textColor = if (enabled) colorScheme.onSurface else colorScheme.onSurfaceVariant
    LiquidGlassSurface(
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = RoundedCornerShape(LiquidGlassTokens.FieldCorner),
        style = style,
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
            enabled = enabled,
            singleLine = singleLine,
            minLines = minLines,
            maxLines = maxLines,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = textColor),
            cursorBrush = SolidColor(colorScheme.primary),
            interactionSource = interactionSource,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            decorationBox = { innerTextField ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = MaterialTheme.typography.bodyLarge,
                            color = colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                        )
                    }
                    innerTextField()
                }
            },
        )
    }
}

/** 词书进度条（胶囊玻璃槽 + 主色渐变填充）。 */
@Composable
fun LibraryProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val fraction = progress.coerceIn(0f, 1f)
    val shape = RoundedCornerShape(percent = LiquidGlassTokens.CAPSULE_PERCENT)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(shape)
            .background(colorScheme.surfaceVariant.copy(alpha = 0.55f)),
    ) {
        if (fraction > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction)
                    .clip(shape)
                    .background(
                        Brush.horizontalGradient(
                            listOf(colorScheme.primary, colorScheme.tertiary),
                        ),
                    ),
            )
        }
    }
}

/** 小胶囊标签（如「当前」「内置」「自定义」「生词本」「不背单词迁移」）。 */
@Composable
fun LibraryBadge(
    text: String,
    modifier: Modifier = Modifier,
    prominent: Boolean = false,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    val style = if (prominent) {
        glass.prominent.copy(shadowElevation = 4.dp)
    } else {
        glass.thin.copy(shadowElevation = 2.dp)
    }
    LiquidGlassSurface(
        modifier = modifier,
        shape = RoundedCornerShape(percent = LiquidGlassTokens.CAPSULE_PERCENT),
        style = style,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (prominent) colorScheme.onPrimary else colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

/** 计划页/预览页的信息行：左侧说明 + 右侧数值。 */
@Composable
fun LibraryInfoRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            textAlign = TextAlign.End,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

/** 状态/错误提示条（玻璃染色胶囊面板）。 */
@Composable
fun LibraryMessage(
    text: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
) {
    val glass = LocalLiquidGlass.current
    val palette = LocalRatingColors.current
    val colorScheme = MaterialTheme.colorScheme
    val tint = if (isError) colorScheme.errorContainer else palette.goodContainer
    val rim = if (isError) colorScheme.error else palette.goodAccent
    val contentColor = if (isError) colorScheme.onErrorContainer else colorScheme.onSurface
    LiquidGlassSurface(
        modifier = modifier.fillMaxWidth().testTag(LibraryTags.MESSAGE),
        shape = RoundedCornerShape(LiquidGlassTokens.ControlCorner),
        style = glass.tinted(tint = tint, rim = rim, elevation = glass.thin.shadowElevation),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = contentColor,
        )
    }
}

/** 分组标题。 */
@Composable
fun LibrarySectionTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.padding(start = 4.dp, top = 4.dp),
    )
}

/** 液态玻璃确认对话框（替换默认卡片式 AlertDialog，避免与玻璃材质冲突）。 */
@Composable
fun LibraryConfirmDialog(
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    confirmLabel: String = "确认",
    dismissLabel: String = "取消",
    destructive: Boolean = false,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismiss) {
        LiquidGlassSurface(
            modifier = modifier.fillMaxWidth().testTag(LibraryTags.DIALOG),
            shape = RoundedCornerShape(LiquidGlassTokens.PanelCorner),
            style = glass.regular,
            contentPadding = PaddingValues(22.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                ) {
                    LibraryButton(
                        label = dismissLabel,
                        onClick = onDismiss,
                        modifier = Modifier.testTag(LibraryTags.DIALOG_CANCEL),
                        kind = LibraryButtonKind.SECONDARY,
                    )
                    LibraryButton(
                        label = confirmLabel,
                        onClick = onConfirm,
                        modifier = Modifier.testTag(LibraryTags.DIALOG_CONFIRM),
                        kind = if (destructive) LibraryButtonKind.DANGER else LibraryButtonKind.PRIMARY,
                    )
                }
            }
        }
    }
}
