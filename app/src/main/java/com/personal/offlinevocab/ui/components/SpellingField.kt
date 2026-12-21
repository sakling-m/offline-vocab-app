package com.personal.offlinevocab.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.personal.offlinevocab.core.model.SpellVerdict
import com.personal.offlinevocab.ui.theme.LiquidGlassTokens
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass
import com.personal.offlinevocab.ui.theme.LocalRatingColors
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme

/** 拼写判定结果的展示口径（与 A05 SpellJudge / v2.2 §5.6 对齐：Exact/Close 均算对）。 */
object SpellingFeedback {
    fun isCorrect(verdict: SpellVerdict?): Boolean =
        verdict is SpellVerdict.Exact || verdict is SpellVerdict.Close

    fun isError(verdict: SpellVerdict?): Boolean = verdict is SpellVerdict.Wrong

    fun message(verdict: SpellVerdict?): String? = when (verdict) {
        null -> null
        SpellVerdict.Exact -> "拼写正确"
        is SpellVerdict.Close -> "拼写正确（与正确拼写相差 ${verdict.distance} 个字母）"
        is SpellVerdict.Wrong -> "拼写错误"
    }
}

/**
 * 拼写错位对齐（Close 高亮错位、Wrong 给出正确拼写对照）：
 * 以 expected 为基准做大小写不敏感的 Levenshtein 对齐，分别返回 expected 与 input 中未匹配的字符下标。
 */
object SpellingDiff {
    data class Result(
        val expectedMismatch: Set<Int>,
        val inputMismatch: Set<Int>,
    )

    fun diff(expected: String, input: String): Result {
        val m = expected.length
        val n = input.length
        if (m == 0) return Result(emptySet(), input.indices.toSet())
        if (n == 0) return Result(expected.indices.toSet(), emptySet())

        val dp = Array(m + 1) { IntArray(n + 1) }
        for (i in 0..m) dp[i][0] = i
        for (j in 0..n) dp[0][j] = j
        for (i in 1..m) {
            for (j in 1..n) {
                dp[i][j] = if (sameChar(expected[i - 1], input[j - 1])) {
                    dp[i - 1][j - 1]
                } else {
                    1 + minOf(dp[i - 1][j - 1], dp[i - 1][j], dp[i][j - 1])
                }
            }
        }

        val expectedMismatch = sortedSetOf<Int>()
        val inputMismatch = sortedSetOf<Int>()
        var i = m
        var j = n
        while (i > 0 || j > 0) {
            when {
                i > 0 && j > 0 && sameChar(expected[i - 1], input[j - 1]) && dp[i][j] == dp[i - 1][j - 1] -> {
                    i--
                    j--
                }
                i > 0 && j > 0 && dp[i][j] == dp[i - 1][j - 1] + 1 -> {
                    // 替换
                    expectedMismatch += i - 1
                    inputMismatch += j - 1
                    i--
                    j--
                }
                i > 0 && dp[i][j] == dp[i - 1][j] + 1 -> {
                    // 输入缺少 expected[i-1]
                    expectedMismatch += i - 1
                    i--
                }
                else -> {
                    // 输入多出 input[j-1]
                    inputMismatch += j - 1
                    j--
                }
            }
        }
        return Result(expectedMismatch, inputMismatch)
    }

    private fun sameChar(a: Char, b: Char): Boolean = a.equals(b, ignoreCase = true)
}

private fun highlightedLine(
    prefix: String,
    text: String,
    mismatch: Set<Int>,
    baseColor: Color,
    highlightColor: Color,
): AnnotatedString = buildAnnotatedString {
    withStyle(SpanStyle(color = baseColor)) { append(prefix) }
    text.forEachIndexed { index, ch ->
        if (index in mismatch) {
            withStyle(
                SpanStyle(
                    color = highlightColor,
                    fontWeight = FontWeight.Bold,
                    background = highlightColor.copy(alpha = 0.18f),
                ),
            ) { append(ch) }
        } else {
            withStyle(SpanStyle(color = baseColor)) { append(ch) }
        }
    }
}

/**
 * 拼写输入组件（A08 G3/SPELL_HINT、A09 拼写验证卡、A13 拼写模式复用）：
 * - 受控输入：value + onValueChange；键盘 Done 或「确认」按钮触发 onSubmit（空文本时按钮禁用）；
 * - [hint]：SPELL_HINT 的首字母与长度提示（由调用方生成）；
 * - [verdict] + [expected]：显示对错反馈；Close/Wrong 时给正确拼写并高亮错位字符。
 * 无业务/无数据库依赖：判定由调用方（A05 SpellJudge）完成并传入 verdict。
 *
 * Liquid Glass 改版：输入区为 26dp 圆角磨砂玻璃（聚焦时蓝色折射描边，正确/错误时分别染绿/染红），
 * 「确认」为胶囊形主色玻璃按钮；BasicTextField 保留原有测试标签、IME Done 提交与受控语义。
 */
@Suppress("DEPRECATION") // 保留受控 String 版 BasicTextField 以兼容 value/onValueChange 既有 API 与测试语义
@Composable
fun SpellingField(
    value: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    hint: String? = null,
    verdict: SpellVerdict? = null,
    expected: String? = null,
    submitLabel: String = "确认",
    showSubmitButton: Boolean = true,
) {
    val palette = LocalRatingColors.current
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    val correct = SpellingFeedback.isCorrect(verdict)
    val isError = SpellingFeedback.isError(verdict)
    val goodColor = palette.goodAccent
    val errorColor = colorScheme.error
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val fieldStyle = when {
        isError -> glass.tinted(
            tint = colorScheme.errorContainer,
            rim = errorColor,
            elevation = glass.thin.shadowElevation,
        )
        correct -> glass.tinted(
            tint = palette.goodContainer,
            rim = goodColor,
            elevation = glass.thin.shadowElevation,
        )
        focused -> glass.focused
        else -> glass.thin
    }
    val textColor = if (enabled) colorScheme.onSurface else colorScheme.onSurfaceVariant
    val cursorColor = when {
        correct -> goodColor
        isError -> errorColor
        else -> colorScheme.primary
    }
    val capsule = RoundedCornerShape(percent = LiquidGlassTokens.CAPSULE_PERCENT)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!hint.isNullOrBlank()) {
            Text(
                text = hint,
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant,
            )
        }

        LiquidGlassSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(LiquidGlassTokens.FieldCorner),
            style = fieldStyle,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(VocabTestTags.SPELLING_FIELD),
                enabled = enabled,
                singleLine = true,
                textStyle = MaterialTheme.typography.titleMedium.copy(color = textColor),
                cursorBrush = SolidColor(cursorColor),
                interactionSource = interactionSource,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = { if (enabled) onSubmit() },
                ),
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 17.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (value.isEmpty()) {
                            Text(
                                text = "输入拼写",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Normal,
                                color = colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                            )
                        }
                        innerTextField()
                    }
                },
            )
        }

        if (showSubmitButton) {
            LiquidGlassSurface(
                onClick = onSubmit,
                enabled = enabled && value.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .testTag(VocabTestTags.SPELLING_SUBMIT),
                shape = capsule,
                style = glass.prominent,
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = submitLabel,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onPrimary,
                    maxLines = 1,
                )
            }
        }

        val message = SpellingFeedback.message(verdict)
        if (message != null) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (correct) goodColor else errorColor,
                modifier = Modifier.testTag(VocabTestTags.SPELLING_FEEDBACK),
            )
        }

        val expectedText = expected?.trim().orEmpty()
        if ((verdict is SpellVerdict.Close || verdict is SpellVerdict.Wrong) && expectedText.isNotEmpty()) {
            val diff = SpellingDiff.diff(expectedText, value)
            val baseColor = colorScheme.onSurface
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (value.isNotEmpty()) {
                    Text(
                        text = highlightedLine("你的拼写：", value, diff.inputMismatch, baseColor, errorColor),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Text(
                    text = highlightedLine("正确拼写：", expectedText, diff.expectedMismatch, baseColor, errorColor),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun SpellingFieldPreview() {
    OfflineVocabTheme {
        LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                SpellingField(
                    value = "",
                    onValueChange = {},
                    onSubmit = {},
                    hint = "首字母 a，共 5 个字母",
                )
                SpellingField(
                    value = "applf",
                    onValueChange = {},
                    onSubmit = {},
                    verdict = SpellVerdict.Close(1),
                    expected = "apple",
                    showSubmitButton = false,
                )
                SpellingField(
                    value = "aple",
                    onValueChange = {},
                    onSubmit = {},
                    verdict = SpellVerdict.Wrong(3),
                    expected = "apple",
                    showSubmitButton = false,
                )
            }
        }
    }
}
