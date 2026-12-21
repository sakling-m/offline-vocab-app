package com.personal.offlinevocab.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme

/**
 * 释义行列表（WordDetail、详情/查词/词表共用）：每行一条释义，前缀圆点。
 * Liquid Glass 改版：圆点使用主色加粗字形，与半粗释义层级形成清晰对比；不额外包裹玻璃面板，避免与宿主卡片嵌套。
 */
@Composable
fun MeaningList(
    lines: List<String>,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    lineSpacing: Dp = 8.dp,
) {
    Column(
        modifier = modifier.testTag(VocabTestTags.MEANING_LIST),
        verticalArrangement = Arrangement.spacedBy(lineSpacing),
    ) {
        lines.forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "•",
                    style = textStyle,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = line,
                    style = textStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/** Word 模型便捷重载：自动按行拆分 translation。 */
@Composable
fun MeaningList(
    word: Word,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    lineSpacing: Dp = 8.dp,
) {
    MeaningList(
        lines = word.translationLines(),
        modifier = modifier,
        textStyle = textStyle,
        lineSpacing = lineSpacing,
    )
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun MeaningListPreview() {
    OfflineVocabTheme {
        LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.padding(16.dp)) {
                MeaningList(lines = listOf("n. 苹果", "n. 苹果树", "n. 掌上明珠"))
            }
        }
    }
}
