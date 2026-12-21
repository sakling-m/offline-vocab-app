package com.personal.offlinevocab.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.ui.theme.LiquidGlassTokens
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass
import com.personal.offlinevocab.ui.theme.LocalRatingColors
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme

/** 一档评分按钮的展示规格：评分、按钮文案、测试标签。 */
data class RatingButtonSpec(
    val rating: Rating,
    val label: String,
    val testTag: String,
)

/**
 * 三档大按钮（v2.2 §5.2/§5.3 固定文案与映射）：
 * 忘记了 = AGAIN(1)、模糊 = HARD(2)、认识 = GOOD(3)。从左到右按“由差到好”排列。
 */
val PRIMARY_RATING_BUTTONS: List<RatingButtonSpec> = listOf(
    RatingButtonSpec(Rating.AGAIN, "忘记了", VocabTestTags.RATING_AGAIN),
    RatingButtonSpec(Rating.HARD, "模糊", VocabTestTags.RATING_HARD),
    RatingButtonSpec(Rating.GOOD, "认识", VocabTestTags.RATING_GOOD),
)

/** 小按钮「很简单」（复习评价映射 EASY(4)）。 */
const val EASY_RATING_LABEL: String = "很简单"

/**
 * 评分栏（U2）：
 * - 三个大按钮「忘记了 / 模糊 / 认识」→ 回调 [Rating.AGAIN] / [Rating.HARD] / [Rating.GOOD]；
 * - 右上小按钮「很简单」→ 回调 [Rating.EASY]（[showEasy] 控制显示）；
 * - 可选小字操作「看答案」（[revealLabel] + [onReveal]，G0 自评时按“忘记了”处理由调用方决定）。
 * 无业务/无数据库依赖，纯回调驱动。
 *
 * Liquid Glass 改版：三档大按钮改为染色的半透明磨砂胶囊玻璃（语义色染底 + 强调色折射边缘 + 顶部高光），
 * 「很简单」为同语言的小号胶囊玻璃，「看答案」为轻质玻璃文字胶囊；按下轻微收缩不改变布局。
 */
@Composable
fun RatingBar(
    onRating: (Rating) -> Unit,
    modifier: Modifier = Modifier,
    showEasy: Boolean = true,
    enabled: Boolean = true,
    revealLabel: String? = null,
    onReveal: (() -> Unit)? = null,
) {
    val palette = LocalRatingColors.current
    val glass = LocalLiquidGlass.current
    val capsule = RoundedCornerShape(percent = LiquidGlassTokens.CAPSULE_PERCENT)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val hasReveal = revealLabel != null && onReveal != null
        if (showEasy || hasReveal) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (revealLabel != null && onReveal != null) {
                    LiquidGlassSurface(
                        onClick = onReveal,
                        enabled = enabled,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag(VocabTestTags.RATING_REVEAL),
                        shape = capsule,
                        style = glass.thin,
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = revealLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                if (showEasy) {
                    LiquidGlassSurface(
                        onClick = { onRating(Rating.EASY) },
                        enabled = enabled,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag(VocabTestTags.RATING_EASY),
                        shape = capsule,
                        style = glass.tinted(
                            tint = palette.easyContainer,
                            rim = palette.easyAccent,
                            elevation = 12.dp,
                        ),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = EASY_RATING_LABEL,
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.easyContent,
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PRIMARY_RATING_BUTTONS.forEach { spec ->
                val container: Color
                val content: Color
                val accent: Color
                when (spec.rating) {
                    Rating.AGAIN -> {
                        container = palette.againContainer
                        content = palette.againContent
                        accent = palette.againAccent
                    }
                    Rating.HARD -> {
                        container = palette.hardContainer
                        content = palette.hardContent
                        accent = palette.hardAccent
                    }
                    else -> {
                        container = palette.goodContainer
                        content = palette.goodContent
                        accent = palette.goodAccent
                    }
                }
                LiquidGlassSurface(
                    onClick = { onRating(spec.rating) },
                    enabled = enabled,
                    modifier = Modifier
                        .weight(1f)
                        .height(64.dp)
                        .testTag(spec.testTag),
                    shape = capsule,
                    style = glass.tinted(
                        tint = container,
                        rim = accent,
                        elevation = 12.dp,
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = spec.label,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = content,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun RatingBarPreview() {
    OfflineVocabTheme {
        LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.padding(16.dp)) {
                RatingBar(onRating = {}, revealLabel = "看答案", onReveal = {})
            }
        }
    }
}
