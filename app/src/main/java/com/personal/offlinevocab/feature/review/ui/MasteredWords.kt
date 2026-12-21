package com.personal.offlinevocab.feature.review.ui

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.personal.offlinevocab.core.model.MasteredBy
import com.personal.offlinevocab.core.model.StudyState
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.ui.components.LiquidGlassSurface
import com.personal.offlinevocab.ui.components.ProgressDots
import com.personal.offlinevocab.ui.theme.LiquidGlassTokens
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass

/**
 * 已掌握/毕业单词展示模型（A09 公开，供 A10 词表、A14 首页/设置等复用）。
 * 仅承载展示数据；恢复学习动作由调用方通过 StudyRepository.resumeLearning(wordId) 完成。
 */
data class MasteredWordUi(
    val word: Word,
    val state: StudyState,
)

/** masteredBy 文案：MANUAL → 手动标熟；GRADUATED → 自动毕业；缺失（异常旧数据）→ 已掌握。 */
fun masteredByLabel(masteredBy: MasteredBy?): String = when (masteredBy) {
    MasteredBy.MANUAL -> "手动标熟"
    MasteredBy.GRADUATED -> "自动毕业"
    null -> "已掌握"
}

/** 仅当状态为 MASTERED 时构造展示模型，供 A10/A14 从词表/词书条目转换。 */
fun masteredWordUi(word: Word, state: StudyState?): MasteredWordUi? =
    if (state?.isMastered == true) MasteredWordUi(word, state) else null

/**
 * 已掌握单词面板（A09 可复用公开组件）：
 * - 每行展示拼写、首行释义、masteredBy 文案（手动标熟 / 自动毕业）与 ProgressDots(state)（MASTERED → L7）；
 * - 右侧「恢复学习」按钮回调 onResume(wordId)，调用方应执行 StudyRepository.resumeLearning(wordId)
 *   后该词状态变为 REVIEW / dueAt=now 并重新进入到期复习。
 * - A10/A14 可直接复用本组件：数据来自 WordRepository.observeWordList(WordListQuery(filter = WordFilter.MASTERED))
 *   或 BookRepository.observeBookWords(bookId).filter { it.studyState?.isMastered == true }。
 */
@Composable
fun MasteredWordsPanel(
    items: List<MasteredWordUi>,
    onResume: (Long) -> Unit,
    modifier: Modifier = Modifier,
    title: String = "已掌握单词",
    resumeEnabled: Boolean = true,
) {
    if (items.isEmpty()) return
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag(ReviewTags.MASTERED_PANEL),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = colorScheme.onSurface,
        )
        items.forEach { item ->
            MasteredWordRow(item = item, onResume = onResume, resumeEnabled = resumeEnabled)
        }
    }
}

@Composable
private fun MasteredWordRow(
    item: MasteredWordUi,
    onResume: (Long) -> Unit,
    resumeEnabled: Boolean,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    LiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(ReviewTags.masteredWord(item.word.id)),
        shape = RoundedCornerShape(LiquidGlassTokens.PanelCorner),
        style = glass.thin,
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
                Text(
                    text = item.word.spelling,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = item.word.firstTranslationLine(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = masteredByLabel(item.state.masteredBy),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        color = colorScheme.primary,
                        modifier = Modifier.testTag(ReviewTags.masteredLabel(item.word.id)),
                    )
                    ProgressDots(state = item.state)
                }
            }
            LiquidGlassSurface(
                onClick = { onResume(item.word.id) },
                enabled = resumeEnabled,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag(ReviewTags.resumeMastered(item.word.id)),
                shape = RoundedCornerShape(percent = LiquidGlassTokens.CAPSULE_PERCENT),
                style = glass.prominent,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "恢复学习",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onPrimary,
                    maxLines = 1,
                )
            }
        }
    }
}
