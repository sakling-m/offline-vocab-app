package com.personal.offlinevocab.feature.wordlist.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.personal.offlinevocab.core.model.WordListMode
import com.personal.offlinevocab.core.model.WordListItem
import com.personal.offlinevocab.feature.lookup.ui.ClickableEnglishText
import com.personal.offlinevocab.feature.word.studyStateLabel
import com.personal.offlinevocab.feature.word.ui.WordPillButton
import com.personal.offlinevocab.feature.word.ui.WordPillKind
import com.personal.offlinevocab.feature.word.wrongCountLabel
import com.personal.offlinevocab.feature.wordlist.domain.browseCountLabel
import com.personal.offlinevocab.feature.wordlist.domain.browseEmptyMessage
import com.personal.offlinevocab.feature.wordlist.domain.wordListModeTitle
import com.personal.offlinevocab.ui.components.EmptyState
import com.personal.offlinevocab.ui.components.LiquidGlassSurface
import com.personal.offlinevocab.ui.components.ProgressDots
import com.personal.offlinevocab.ui.components.formatPhonetic
import com.personal.offlinevocab.ui.theme.LiquidGlassTokens
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass

/**
 * A13 浏览模式无状态内容（ListWordPreview）。
 *
 * - 展示当前范围/筛选的单词列表：拼写（A11c [ClickableEnglishText] 点词）、音标、释义、学习状态圆点，
 *   英文释义按 [BrowseUiState.showEnglishDefinition] 显示（显示时同样支持点词）；
 * - 数量/进度（已加载 x / 共 y 词）+ 滚动到底部/点击「加载更多」分页；
 * - 操作：查词（[onLookupWord] → A11c 浮层）、标熟/恢复学习、加入/移出生词本（由路由层 ViewModel 走 A10 WordActions）；
 *   整行点击查看详情（[onOpenWord]）；
 * - 空态/错误态/加载态稳定可断言；不含 OfflineVocabTheme，复用 Liquid Glass 共享组件。
 */
@Composable
fun BrowseContent(
    state: BrowseUiState,
    scopeLabel: String,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenWord: (Long) -> Unit,
    onLookupWord: (String) -> Unit,
    onMarkMastered: (Long) -> Unit,
    onResumeLearning: (Long) -> Unit,
    onToggleNotebook: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onSelectMode: ((WordListMode) -> Unit)? = null,
) {
    WordListScaffold(
        currentMode = WordListMode.BROWSE,
        title = wordListModeTitle(WordListMode.BROWSE),
        subtitle = scopeLabel,
        onBack = onBack,
        onSelectMode = onSelectMode,
        modifier = modifier,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            val notice = state.notice
            if (!notice.isNullOrBlank()) {
                WordListNotice(notice)
            }
            when (state.loadMode) {
                WordListLoadMode.LOADING -> WordListCenterMessage(
                    text = "正在加载词表…",
                    tag = WordListTags.LOADING,
                )
                WordListLoadMode.ERROR -> Box(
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
                WordListLoadMode.EMPTY -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    EmptyState(
                        title = "暂无单词",
                        message = browseEmptyMessage(state.scope),
                        actionLabel = "返回",
                        onAction = onBack,
                        modifier = Modifier.testTag(WordListTags.EMPTY),
                    )
                }
                WordListLoadMode.CONTENT -> Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = browseCountLabel(state.loadedCount, state.totalCount),
                            modifier = Modifier
                                .weight(1f)
                                .testTag(WordListTags.BROWSE_COUNT),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (state.submitting) {
                            Text(
                                text = "处理中…",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag(WordListTags.BROWSE_LIST),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(state.rows, key = { it.word.id }) { item ->
                            BrowseRow(
                                item = item,
                                showEnglishDefinition = state.showEnglishDefinition,
                                enabled = !state.submitting,
                                onOpenWord = onOpenWord,
                                onLookupWord = onLookupWord,
                                onMarkMastered = onMarkMastered,
                                onResumeLearning = onResumeLearning,
                                onToggleNotebook = onToggleNotebook,
                            )
                        }
                        if (state.hasMore || state.loadingMore) {
                            item(key = "load_more") {
                                WordListLoadMoreFooter(
                                    hasMore = state.hasMore,
                                    loadingMore = state.loadingMore,
                                    loadedCount = state.loadedCount,
                                    onLoadMore = onLoadMore,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowseRow(
    item: WordListItem,
    showEnglishDefinition: Boolean,
    enabled: Boolean,
    onOpenWord: (Long) -> Unit,
    onLookupWord: (String) -> Unit,
    onMarkMastered: (Long) -> Unit,
    onResumeLearning: (Long) -> Unit,
    onToggleNotebook: (Long) -> Unit,
) {
    val word = item.word
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    val isMastered = item.studyState?.isMastered == true
    val compactPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
    LiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(WordListTags.browseRow(word.id)),
        shape = RoundedCornerShape(LiquidGlassTokens.PanelCorner),
        style = glass.thin,
        onClick = { onOpenWord(word.id) },
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ClickableEnglishText(
                    text = word.spelling,
                    onWordClick = { clicked -> onLookupWord(clicked) },
                    textStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colorScheme.onSurface,
                )
                formatPhonetic(word.phonetic)?.let { phonetic ->
                    Text(
                        text = phonetic,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                text = word.translation.trim(),
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant,
                maxLines = 3,
            )
            if (showEnglishDefinition && word.definition.isNotBlank()) {
                ClickableEnglishText(
                    text = word.definition,
                    onWordClick = { clicked -> onLookupWord(clicked) },
                    textStyle = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProgressDots(state = item.studyState)
                Text(
                    text = studyStateLabel(item.studyState),
                    modifier = Modifier.testTag(WordListTags.browseStatus(word.id)),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = colorScheme.primary,
                    maxLines = 1,
                )
                if (item.inNotebook) {
                    Text(
                        text = "生词本",
                        style = MaterialTheme.typography.labelLarge,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                if (item.wrongCount > 0) {
                    Text(
                        text = wrongCountLabel(item.wrongCount),
                        modifier = Modifier.testTag(WordListTags.browseWrongCount(word.id)),
                        style = MaterialTheme.typography.labelLarge,
                        color = colorScheme.error,
                        maxLines = 1,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WordPillButton(
                    label = "查词",
                    onClick = { onLookupWord(word.spelling) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag(WordListTags.browseLookupButton(word.id)),
                    kind = WordPillKind.SECONDARY,
                    enabled = enabled,
                    minHeight = 44,
                    contentPadding = compactPadding,
                )
                if (isMastered) {
                    WordPillButton(
                        label = "恢复学习",
                        onClick = { onResumeLearning(word.id) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag(WordListTags.browseResumeButton(word.id)),
                        kind = WordPillKind.PRIMARY,
                        enabled = enabled,
                        minHeight = 44,
                        contentPadding = compactPadding,
                    )
                } else {
                    WordPillButton(
                        label = "标熟",
                        onClick = { onMarkMastered(word.id) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag(WordListTags.browseMasteredButton(word.id)),
                        kind = WordPillKind.PRIMARY,
                        enabled = enabled,
                        minHeight = 44,
                        contentPadding = compactPadding,
                    )
                }
                WordPillButton(
                    label = if (item.inNotebook) "移出生词本" else "加入生词本",
                    onClick = { onToggleNotebook(word.id) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag(WordListTags.browseNotebookButton(word.id)),
                    kind = WordPillKind.SECONDARY,
                    enabled = enabled,
                    minHeight = 44,
                    contentPadding = compactPadding,
                )
            }
        }
    }
}
