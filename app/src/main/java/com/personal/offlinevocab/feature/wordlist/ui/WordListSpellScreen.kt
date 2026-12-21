package com.personal.offlinevocab.feature.wordlist.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.personal.offlinevocab.core.model.WordListMode
import com.personal.offlinevocab.feature.wordlist.domain.SpellRecord
import com.personal.offlinevocab.feature.wordlist.domain.SpellStats
import com.personal.offlinevocab.feature.wordlist.domain.spellProgressLabel
import com.personal.offlinevocab.feature.wordlist.domain.spellStatsLabel
import com.personal.offlinevocab.feature.wordlist.domain.wordListModeTitle
import com.personal.offlinevocab.feature.word.ui.WordPillButton
import com.personal.offlinevocab.feature.word.ui.WordPillKind
import com.personal.offlinevocab.feature.word.ui.WordSection
import com.personal.offlinevocab.ui.components.EmptyState
import com.personal.offlinevocab.ui.components.LiquidGlassSurface
import com.personal.offlinevocab.ui.components.MeaningList
import com.personal.offlinevocab.ui.components.SpellingFeedback
import com.personal.offlinevocab.ui.components.SpellingField
import com.personal.offlinevocab.ui.components.formatPhonetic
import com.personal.offlinevocab.ui.theme.LiquidGlassTokens
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass
import com.personal.offlinevocab.ui.theme.LocalRatingColors

/**
 * A13 拼写模式无状态内容（ListWordSpell）。
 *
 * - 展示当前词中文释义（[MeaningList]，不展示拼写）、进度（第 x / n 词）与已答对统计；
 * - 输入与判定复用 A06 [SpellingField]（内含 [SpellingFeedback] / `SpellingDiff` 高亮）：
 *   Exact/Close 均算对，Close/Wrong 显示正确拼写与错位高亮；
 * - 判定后显示「下一词 / 查看结果」；全部完成后展示结果统计与逐词记录，可「重来」；
 * - 「随机顺序」开关使用注入随机源洗牌（切换会重置本轮练习）；
 * - 只做练习：不写学习状态/复习日志（由 ViewModel 只读 WordRepository 保证）。
 */
@Composable
fun SpellContent(
    state: SpellUiState,
    scopeLabel: String,
    onBack: () -> Unit,
    onInputChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onNext: () -> Unit,
    onRestart: () -> Unit,
    onToggleRandomOrder: (Boolean) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onSelectMode: ((WordListMode) -> Unit)? = null,
) {
    WordListScaffold(
        currentMode = WordListMode.SPELL,
        title = wordListModeTitle(WordListMode.SPELL),
        subtitle = scopeLabel,
        onBack = onBack,
        onSelectMode = onSelectMode,
        modifier = modifier,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            when (state.phase) {
                SpellPhase.LOADING -> WordListCenterMessage(
                    text = "正在加载词表…",
                    tag = WordListTags.LOADING,
                )
                SpellPhase.ERROR -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    EmptyState(
                        title = "加载失败",
                        message = state.errorMessage ?: "请稍后重试",
                        actionLabel = "重试",
                        onAction = onRetry,
                        modifier = Modifier.testTag(WordListTags.ERROR),
                    )
                }
                SpellPhase.EMPTY -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    EmptyState(
                        title = "暂无可练习的单词",
                        message = "当前范围没有可练习的单词。",
                        actionLabel = "返回",
                        onAction = onBack,
                        modifier = Modifier.testTag(WordListTags.EMPTY),
                    )
                }
                SpellPhase.PRACTICE -> SpellPracticeBody(
                    state = state,
                    onInputChange = onInputChange,
                    onSubmit = onSubmit,
                    onNext = onNext,
                    onToggleRandomOrder = onToggleRandomOrder,
                )
                SpellPhase.RESULT -> SpellResultBody(
                    state = state,
                    onRestart = onRestart,
                    onBack = onBack,
                )
            }
        }
    }
}

@Composable
private fun SpellPracticeBody(
    state: SpellUiState,
    onInputChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onNext: () -> Unit,
    onToggleRandomOrder: (Boolean) -> Unit,
) {
    val word = state.currentWord ?: return
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 4.dp, bottom = 28.dp)
            .testTag(WordListTags.SPELL_PRACTICE),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = spellProgressLabel(state.index, state.total),
                modifier = Modifier
                    .weight(1f)
                    .testTag(WordListTags.SPELL_PROGRESS),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            WordListChip(
                label = if (state.randomOrder) "随机顺序：开" else "随机顺序：关",
                selected = state.randomOrder,
                onClick = { onToggleRandomOrder(!state.randomOrder) },
                testTag = WordListTags.SPELL_RANDOM_TOGGLE,
            )
        }
        Text(
            text = "已答对 ${state.stats.correctCount} 词 / 已答 ${state.stats.answered} 词",
            modifier = Modifier.testTag(WordListTags.SPELL_SCORE),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        WordSection(title = "根据释义写出英文单词") {
            formatPhonetic(word.phonetic)?.let { phonetic ->
                Text(
                    text = phonetic,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            MeaningList(word = word)
        }
        SpellingField(
            value = state.input,
            onValueChange = onInputChange,
            onSubmit = onSubmit,
            enabled = state.verdict == null,
            verdict = state.verdict,
            expected = if (state.verdict != null) word.spelling else null,
            showSubmitButton = state.verdict == null,
        )
        if (state.verdict != null) {
            WordPillButton(
                label = if (state.isLastWord) "查看结果" else "下一词",
                onClick = onNext,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(WordListTags.SPELL_NEXT),
                kind = WordPillKind.PRIMARY,
            )
        }
    }
}

@Composable
private fun SpellResultBody(
    state: SpellUiState,
    onRestart: () -> Unit,
    onBack: () -> Unit,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 4.dp, bottom = 28.dp)
            .testTag(WordListTags.SPELL_RESULT),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LiquidGlassSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(LiquidGlassTokens.CardCorner),
            style = glass.regular,
            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 20.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "练习完成",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = spellStatsLabel(state.stats),
                    modifier = Modifier.testTag(WordListTags.SPELL_STATS),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                )
            }
        }
        state.records.forEach { record ->
            SpellResultRow(
                record = record,
                modifier = Modifier.testTag(WordListTags.spellResultRow(record.word.id)),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WordPillButton(
                label = "重来",
                onClick = onRestart,
                modifier = Modifier
                    .weight(1f)
                    .testTag(WordListTags.SPELL_RESTART),
                kind = WordPillKind.PRIMARY,
            )
            WordPillButton(
                label = "返回",
                onClick = onBack,
                modifier = Modifier
                    .weight(1f)
                    .testTag(WordListTags.SPELL_BACK),
                kind = WordPillKind.SECONDARY,
            )
        }
    }
}

@Composable
private fun SpellResultRow(
    record: SpellRecord,
    modifier: Modifier = Modifier,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    val ratingColors = LocalRatingColors.current
    val message = SpellingFeedback.message(record.verdict).orEmpty()
    val color = if (record.correct) ratingColors.goodAccent else colorScheme.error
    LiquidGlassSurface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(LiquidGlassTokens.PanelCorner),
        style = glass.thin,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = record.word.spelling,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colorScheme.onSurface,
            )
            Text(
                text = "你的拼写：${record.input}",
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant,
            )
            val detail = if (record.correct) {
                message
            } else {
                "$message · 正确拼写：${record.word.spelling}"
            }
            Text(
                text = detail,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = color,
            )
        }
    }
}
