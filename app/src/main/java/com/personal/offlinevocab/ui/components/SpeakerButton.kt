package com.personal.offlinevocab.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme

/**
 * 喇叭按钮（F11）：只负责展示与回调，不持有 SpeechPlayer。
 * TTS 可用时 [enabled] = true（图标为声波）；不可用时传 false（图标变为静音，点击由调用方决定是否提示）。
 * 点击行为由调用方通过 [onClick] 驱动。
 *
 * Liquid Glass 改版：48dp 圆形磨砂玻璃按钮（薄玻璃材质 + 高光边缘），启用时图标用主色，禁用时整体半透明并用静音图标。
 */
@Composable
fun SpeakerButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescription: String? = "朗读",
    size: Dp = 48.dp,
) {
    val colorScheme = MaterialTheme.colorScheme
    val glass = LocalLiquidGlass.current
    LiquidGlassSurface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .size(size)
            .testTag(VocabTestTags.SPEAKER_BUTTON)
            .semantics { if (contentDescription != null) this.contentDescription = contentDescription },
        shape = CircleShape,
        style = glass.thin,
        role = Role.Button,
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (enabled) AppIcons.VolumeUp else AppIcons.VolumeOff,
            contentDescription = null, // 语义由外层统一提供，避免重复朗读
            tint = if (enabled) colorScheme.primary else colorScheme.onSurfaceVariant,
            modifier = Modifier.size(size * 0.5f),
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun SpeakerButtonPreview() {
    OfflineVocabTheme {
        LiquidGlassBackground(modifier = Modifier.size(120.dp)) {
            SpeakerButton(
                onClick = {},
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}
