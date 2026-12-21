package com.personal.offlinevocab.feature.settings.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.personal.offlinevocab.feature.library.ui.GlassTextField
import com.personal.offlinevocab.feature.word.ui.WordPillButton
import com.personal.offlinevocab.feature.word.ui.WordPillKind
import com.personal.offlinevocab.ui.components.LiquidGlassSurface
import com.personal.offlinevocab.ui.theme.LiquidGlassTokens
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass

/** 设置页胶囊选项（key 用于回调映射，tag 为语义测试标签）。 */
data class SettingsChipOption(
    val key: String,
    val label: String,
    val selected: Boolean,
    val tag: String,
    val enabled: Boolean = true,
)

/** 设置页玻璃胶囊单选标签（与 A13/A14a 胶囊风格一致：选中为主色玻璃，未选中为薄玻璃）。 */
@Composable
internal fun SettingsChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    LiquidGlassSurface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .heightIn(min = 44.dp)
            .semantics { this.selected = selected },
        shape = androidx.compose.foundation.shape.RoundedCornerShape(percent = LiquidGlassTokens.CAPSULE_PERCENT),
        style = if (selected) glass.prominent else glass.thin,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) colorScheme.onPrimary else colorScheme.onSurface,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

/** 可横向滚动的胶囊选项行。 */
@Composable
internal fun SettingsChipRow(
    options: List<SettingsChipOption>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { option ->
            SettingsChoiceChip(
                label = option.label,
                selected = option.selected,
                onClick = { onSelect(option.key) },
                modifier = Modifier.testTag(option.tag),
                enabled = option.enabled,
            )
        }
    }
}

/** 设置分组内的选项块：标题 + 说明 + 控件槽位。 */
@Composable
internal fun SettingsChoiceBlock(
    label: String,
    hint: String?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = colorScheme.onSurface,
        )
        if (!hint.isNullOrBlank()) {
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
            )
        }
        content()
    }
}

/** 开关型设置（开启/关闭两枚胶囊，带 selected 语义）。 */
@Composable
internal fun SettingsToggleRow(
    label: String,
    hint: String?,
    toggleKey: String,
    current: Boolean,
    onSelect: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    SettingsChoiceBlock(label = label, hint = hint, modifier = modifier) {
        SettingsChipRow(
            options = listOf(
                SettingsChipOption(
                    key = "on",
                    label = "开启",
                    selected = current,
                    enabled = enabled,
                    tag = SettingsTags.toggleOption(toggleKey, true),
                ),
                SettingsChipOption(
                    key = "off",
                    label = "关闭",
                    selected = !current,
                    enabled = enabled,
                    tag = SettingsTags.toggleOption(toggleKey, false),
                ),
            ),
            onSelect = { key -> onSelect(key == "on") },
        )
    }
}

/** 数值输入 + 保存按钮 + 错误提示（UI 侧先校验；非法输入由 ViewModel 拒绝写库）。 */
@Composable
internal fun SettingsFieldControl(
    label: String,
    hint: String?,
    currentText: String,
    input: String,
    onInputChange: (String) -> Unit,
    onSave: () -> Unit,
    error: String?,
    inputTag: String,
    saveTag: String,
    errorTag: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    enabled: Boolean = true,
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = colorScheme.onSurface,
        )
        if (!hint.isNullOrBlank()) {
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
            )
        }
        GlassTextField(
            value = input,
            onValueChange = onInputChange,
            placeholder = placeholder,
            enabled = enabled,
            keyboardType = KeyboardType.Number,
            testTag = inputTag,
        )
        if (!error.isNullOrBlank()) {
            Text(
                text = error,
                modifier = Modifier.testTag(errorTag),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = colorScheme.error,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = currentText,
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            WordPillButton(
                label = "保存",
                onClick = onSave,
                modifier = Modifier.testTag(saveTag),
                kind = WordPillKind.SECONDARY,
                enabled = enabled,
                minHeight = 44,
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            )
        }
    }
}
