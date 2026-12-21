package com.personal.offlinevocab.feature.word.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.personal.offlinevocab.core.model.StudyState
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.feature.word.studyStateLabel
import com.personal.offlinevocab.ui.components.LiquidGlassSurface
import com.personal.offlinevocab.ui.components.ProgressDots
import com.personal.offlinevocab.ui.theme.LiquidGlassTokens
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass

/** 玻璃胶囊按钮语义类型。 */
enum class WordPillKind {
    PRIMARY,
    SECONDARY,
    DANGER,
}

/**
 * A10 可复用玻璃胶囊按钮（与 A06 Liquid Glass 令牌一致；A11/A13 可复用）。
 * 最小触控高度 48–52dp；禁用态使用玻璃禁用语义与半透明。
 */
@Composable
fun WordPillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: WordPillKind = WordPillKind.PRIMARY,
    enabled: Boolean = true,
    minHeight: Int = 52,
    contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    val style = when (kind) {
        WordPillKind.PRIMARY -> glass.prominent
        WordPillKind.SECONDARY -> glass.thin
        WordPillKind.DANGER -> glass.tinted(
            tint = colorScheme.errorContainer,
            rim = colorScheme.error,
            elevation = glass.thin.shadowElevation,
        )
    }
    val textColor = when (kind) {
        WordPillKind.PRIMARY -> colorScheme.onPrimary
        WordPillKind.SECONDARY -> colorScheme.onSurface
        WordPillKind.DANGER -> colorScheme.onErrorContainer
    }
    LiquidGlassSurface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = minHeight.dp),
        shape = RoundedCornerShape(percent = LiquidGlassTokens.CAPSULE_PERCENT),
        style = style,
        contentPadding = contentPadding,
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = textColor,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * A10 页面顶栏：可选圆形玻璃返回按钮 + 标题/副标题 + 尾部槽位。
 * 页面根背景由 A15 的 `SettingsTheme + LiquidGlassBackground` 提供，本组件不画背景。
 */
@Composable
fun WordTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    backTestTag: String? = null,
    backContentDescription: String = "返回",
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (onBack != null) {
            LiquidGlassSurface(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .then(if (backTestTag != null) Modifier.testTag(backTestTag) else Modifier)
                    .semantics { contentDescription = backContentDescription },
                shape = CircleShape,
                style = glass.thin,
                contentPadding = PaddingValues(0.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "←",
                    style = MaterialTheme.typography.titleMedium,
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
                    maxLines = 1,
                )
            }
        }
        trailing()
    }
}

/**
 * 玻璃分区面板（薄玻璃 + 大圆角），用于详情页的释义/状态/词形/词根/相关词/词书/笔记分区。
 * 不要把已玻璃化的共享组件（WordCard/EmptyState 等）再包进本组件，避免嵌套卡片。
 */
@Composable
fun WordSection(
    title: String,
    modifier: Modifier = Modifier,
    tag: String? = null,
    content: @Composable () -> Unit,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    LiquidGlassSurface(
        modifier = modifier
            .fillMaxWidth()
            .then(if (tag != null) Modifier.testTag(tag) else Modifier),
        shape = RoundedCornerShape(LiquidGlassTokens.PanelCorner),
        style = glass.thin,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colorScheme.onSurface,
            )
            content()
        }
    }
}

/** 居中的加载/提示文字（页面通用）。 */
@Composable
internal fun WordCenterMessage(text: String, tag: String? = null, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .then(if (tag != null) Modifier.testTag(tag) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 操作反馈提示条（薄玻璃胶囊面板 + 主色文字）。 */
@Composable
fun NoticeBanner(
    text: String,
    modifier: Modifier = Modifier,
    tag: String = WordTags.NOTICE,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    LiquidGlassSurface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(tag),
        shape = RoundedCornerShape(LiquidGlassTokens.ControlCorner),
        style = glass.thin,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = colorScheme.primary,
        )
    }
}

/**
 * 液态玻璃文本输入框（受控 value/onValueChange；聚焦时使用 glass.focused 蓝色折射描边）。
 * 与 A06 SpellingField / A07 GlassTextField 同一约定：String 版 BasicTextField 保留受控 API。
 */
@Suppress("DEPRECATION")
@Composable
fun WordTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else 6,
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
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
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
            keyboardOptions = KeyboardOptions.Default,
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

/**
 * 可复用笔记编辑器（详情页与笔记列表页共用；A11/A13 如需写笔记可直接复用）：
 * - 多行玻璃输入框（[WordTags.NOTE_INPUT]）+ 保存按钮（[WordTags.NOTE_SAVE]）；
 * - 编辑已有笔记时显示取消按钮（[WordTags.NOTE_CANCEL]）与「保存修改」文案；
 * - [error] 非空时在输入框下方显示错误提示（[WordTags.NOTE_ERROR]）。
 */
@Composable
fun NoteEditor(
    value: String,
    onValueChange: (String) -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    editing: Boolean = false,
    onCancel: (() -> Unit)? = null,
    error: String? = null,
    enabled: Boolean = true,
    placeholder: String = "写下对这个单词的理解、例句或记忆点…",
    saveLabel: String? = null,
    cancelLabel: String = "取消",
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        WordTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholder,
            enabled = enabled,
            singleLine = false,
            minLines = 3,
            maxLines = 6,
            testTag = WordTags.NOTE_INPUT,
        )
        if (!error.isNullOrBlank()) {
            Text(
                text = error,
                modifier = Modifier.testTag(WordTags.NOTE_ERROR),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (editing && onCancel != null) {
                WordPillButton(
                    label = cancelLabel,
                    onClick = onCancel,
                    modifier = Modifier.testTag(WordTags.NOTE_CANCEL),
                    kind = WordPillKind.SECONDARY,
                    enabled = enabled,
                )
            }
            WordPillButton(
                label = saveLabel ?: if (editing) "保存修改" else "保存笔记",
                onClick = onSave,
                modifier = Modifier.testTag(WordTags.NOTE_SAVE),
                kind = WordPillKind.PRIMARY,
                enabled = enabled,
            )
        }
    }
}

/**
 * A10 可复用单词操作栏（加入/移出生词本 + 标熟/恢复学习）：
 * - 生词本按钮文案随 [inNotebook] 切换：`加入生词本` / `移出生词本`（[WordTags.NOTEBOOK_TOGGLE]）；
 * - 学习状态按钮：未掌握显示 `标熟`（[WordTags.MASTERED_ACTION]），已掌握显示 `恢复学习`（[WordTags.RESUME_ACTION]）。
 * 动作由调用方注入（通常委托 [com.personal.offlinevocab.feature.word.WordActions]）。
 */
@Composable
fun WordActionsBar(
    inNotebook: Boolean,
    studyState: StudyState?,
    onToggleNotebook: () -> Unit,
    onMarkMastered: () -> Unit,
    onResumeLearning: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val isMastered = studyState?.isMastered == true
    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag(WordTags.ACTIONS_BAR),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WordPillButton(
            label = if (inNotebook) "移出生词本" else "加入生词本",
            onClick = onToggleNotebook,
            modifier = Modifier
                .weight(1f)
                .testTag(WordTags.NOTEBOOK_TOGGLE),
            kind = WordPillKind.SECONDARY,
            enabled = enabled,
        )
        if (isMastered) {
            WordPillButton(
                label = "恢复学习",
                onClick = onResumeLearning,
                modifier = Modifier
                    .weight(1f)
                    .testTag(WordTags.RESUME_ACTION),
                kind = WordPillKind.PRIMARY,
                enabled = enabled,
            )
        } else {
            WordPillButton(
                label = "标熟",
                onClick = onMarkMastered,
                modifier = Modifier
                    .weight(1f)
                    .testTag(WordTags.MASTERED_ACTION),
                kind = WordPillKind.PRIMARY,
                enabled = enabled,
            )
        }
    }
}

/**
 * A10 可复用词条行卡片（薄玻璃面板）：拼写 + 首行释义 + 熟练度圆点 [ProgressDots] + 学习状态文案 +
 * 可选角标/副标题/尾部操作槽位/整行点击。用于生词本列表、错词列表，A13 词表亦可复用。
 */
@Composable
fun WordRowCard(
    word: Word,
    modifier: Modifier = Modifier,
    studyState: StudyState? = null,
    subtitle: String? = null,
    badge: String? = null,
    onClick: (() -> Unit)? = null,
    badgeTestTag: String? = null,
    subtitleTestTag: String? = null,
    statusTestTag: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    LiquidGlassSurface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(LiquidGlassTokens.PanelCorner),
        style = glass.thin,
        onClick = onClick,
        role = Role.Button,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = word.spelling,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.onSurface,
                    )
                    if (!badge.isNullOrBlank()) {
                        Text(
                            text = badge,
                            modifier = if (badgeTestTag != null) Modifier.testTag(badgeTestTag) else Modifier,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.primary,
                        )
                    }
                }
                Text(
                    text = word.firstTranslationLine(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ProgressDots(state = studyState)
                    Text(
                        text = studyStateLabel(studyState),
                        modifier = if (statusTestTag != null) Modifier.testTag(statusTestTag) else Modifier,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        color = colorScheme.primary,
                        maxLines = 1,
                    )
                }
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        modifier = if (subtitleTestTag != null) Modifier.testTag(subtitleTestTag) else Modifier,
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 2,
                    )
                }
            }
            if (trailing != null) trailing()
        }
    }
}
