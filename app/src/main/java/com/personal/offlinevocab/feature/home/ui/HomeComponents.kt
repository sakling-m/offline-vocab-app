package com.personal.offlinevocab.feature.home.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.personal.offlinevocab.ui.components.LiquidGlassSurface
import com.personal.offlinevocab.ui.theme.LiquidGlassTokens
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass

/** 首页信息行：左侧说明 + 右侧数值（数值可带测试标签，供语义断言）。 */
@Composable
internal fun HomeInfoRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueTag: String? = null,
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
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
            modifier = Modifier
                .padding(start = 12.dp)
                .then(if (valueTag != null) Modifier.testTag(valueTag) else Modifier),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = colorScheme.onSurface,
            textAlign = TextAlign.End,
        )
    }
}

/** 今日学习数字单元格（纯文本两行：标签 + 数值；不额外包玻璃面板，避免嵌套）。 */
@Composable
internal fun HomeStatCell(
    label: String,
    value: String,
    valueTag: String,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            text = value,
            modifier = Modifier.testTag(valueTag),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = colorScheme.primary,
            maxLines = 1,
        )
    }
}

/**
 * 首页词书切换胶囊（与 A06/A13 液态玻璃胶囊风格一致：选中为主色玻璃，未选中为薄玻璃）；
 * 选中/禁用状态带语义，供无障碍与测试断言。
 */
@Composable
internal fun HomeBookChip(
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
        shape = RoundedCornerShape(percent = LiquidGlassTokens.CAPSULE_PERCENT),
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
