package com.personal.offlinevocab.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.ui.theme.LiquidGlassTokens
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme

/** 音标展示格式化：去空白；空值返回 null；未带 `/.../` 或 `[...]` 包裹时补 `/`。 */
fun formatPhonetic(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    val alreadyWrapped = (trimmed.startsWith("/") && trimmed.endsWith("/")) ||
        (trimmed.startsWith("[") && trimmed.endsWith("]"))
    return if (alreadyWrapped) trimmed else "/$trimmed/"
}

/**
 * 单词卡片（无业务/无数据库依赖，参数 + 回调驱动）：
 * 大字拼写 + 可选音标 + 可选喇叭 + 可选熟练度圆点 + 可选释义/英文释义。
 * 用于 G0 自评卡、复习卡、详情页头部、词表预览等；是否展示释义由 [showTranslation] 控制。
 *
 * Liquid Glass 改版：32dp 大圆角半透明磨砂玻璃面板，带顶部受光高光、折射边缘、斜向柔和光泽与渐变发丝分割线；
 * 默认内边距调整为 [PaddingValues](horizontal = 22dp, vertical = 26dp)（仍可由调用方覆盖，签名兼容）。
 */
@Composable
fun WordCard(
    spelling: String,
    modifier: Modifier = Modifier,
    phonetic: String? = null,
    translation: String? = null,
    englishDefinition: String? = null,
    showTranslation: Boolean = true,
    showEnglishDefinition: Boolean = false,
    dotLevel: Int? = null,
    onSpeak: (() -> Unit)? = null,
    speakEnabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 22.dp, vertical = 26.dp),
) {
    val glass = LocalLiquidGlass.current
    LiquidGlassSurface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(VocabTestTags.WORD_CARD),
        shape = RoundedCornerShape(LiquidGlassTokens.CardCorner),
        style = glass.regular,
        onClick = onClick,
        role = Role.Button,
        contentPadding = contentPadding,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = spelling,
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                if (onSpeak != null) {
                    SpeakerButton(
                        onClick = onSpeak,
                        enabled = speakEnabled,
                    )
                }
            }

            formatPhonetic(phonetic)?.let { formatted ->
                Text(
                    text = formatted,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (dotLevel != null) {
                ProgressDots(
                    level = dotLevel,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }

            val trimmedTranslation = translation?.trim().orEmpty()
            if (showTranslation && trimmedTranslation.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                        .height(1.dp)
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    Color.Transparent,
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
                                    Color.Transparent,
                                ),
                            ),
                        ),
                )
                Text(
                    text = trimmedTranslation,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            val trimmedDefinition = englishDefinition?.trim().orEmpty()
            if (showEnglishDefinition && trimmedDefinition.isNotEmpty()) {
                Text(
                    text = trimmedDefinition,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                )
            }
        }
    }
}

/** Word 模型便捷重载：直接映射 spelling/phonetic/translation/definition。 */
@Composable
fun WordCard(
    word: Word,
    modifier: Modifier = Modifier,
    showTranslation: Boolean = true,
    showEnglishDefinition: Boolean = false,
    dotLevel: Int? = null,
    onSpeak: (() -> Unit)? = null,
    speakEnabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    WordCard(
        spelling = word.spelling,
        modifier = modifier,
        phonetic = word.phonetic,
        translation = word.translation,
        englishDefinition = word.definition,
        showTranslation = showTranslation,
        showEnglishDefinition = showEnglishDefinition,
        dotLevel = dotLevel,
        onSpeak = onSpeak,
        speakEnabled = speakEnabled,
        onClick = onClick,
    )
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun WordCardPreview() {
    OfflineVocabTheme {
        LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.padding(16.dp)) {
                WordCard(
                    spelling = "apple",
                    phonetic = "ˈæpl",
                    translation = "n. 苹果\nn. 苹果树",
                    dotLevel = 3,
                    onSpeak = {},
                )
            }
        }
    }
}
