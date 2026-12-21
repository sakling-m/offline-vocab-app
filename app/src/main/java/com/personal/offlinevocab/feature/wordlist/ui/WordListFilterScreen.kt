package com.personal.offlinevocab.feature.wordlist.ui

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.personal.offlinevocab.core.model.UnitRange
import com.personal.offlinevocab.core.model.WordFilter
import com.personal.offlinevocab.core.model.WordListMode
import com.personal.offlinevocab.core.model.WordListScope
import com.personal.offlinevocab.feature.word.ui.WordPillButton
import com.personal.offlinevocab.feature.word.ui.WordPillKind
import com.personal.offlinevocab.feature.word.ui.WordRowCard
import com.personal.offlinevocab.feature.word.wrongCountLabel
import com.personal.offlinevocab.feature.wordlist.domain.filterCountLabel
import com.personal.offlinevocab.feature.wordlist.domain.filterEmptyMessage
import com.personal.offlinevocab.feature.wordlist.domain.wordFilterLabel
import com.personal.offlinevocab.feature.wordlist.domain.wordListModeTitle
import com.personal.offlinevocab.ui.components.EmptyState

/**
 * A13 筛选模式无状态内容（ListWordFilter）。
 *
 * - 顶部为 [WordFilter] 9 个条件的玻璃胶囊（点击切换筛选并刷新数量/列表）；
 * - 词书范围显示单元范围切换：整本 vs 词书计划配置的单元范围（未配置时显示说明，不提供切换）；
 * - 列表只读（复用 A10 [WordRowCard]，点击行查看详情）；不修改任何学习状态；
 * - 与浏览/听音/拼写共用 `WordListQueryFactory` 的统一查询语义；
 * - 无结果时稳定显示 EmptyState「没有符合条件的单词」（标签 [WordListTags.EMPTY]）。
 */
@Composable
fun FilterContent(
    state: FilterUiState,
    scopeLabel: String,
    onBack: () -> Unit,
    onFilterChange: (WordFilter) -> Unit,
    onUnitRangeToggle: (Boolean) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onOpenWord: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onSelectMode: ((WordListMode) -> Unit)? = null,
) {
    WordListScaffold(
        currentMode = WordListMode.FILTER,
        title = wordListModeTitle(WordListMode.FILTER),
        subtitle = scopeLabel,
        onBack = onBack,
        onSelectMode = onSelectMode,
        modifier = modifier,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            FilterChipsRow(
                selected = state.filter,
                onFilterChange = onFilterChange,
            )
            val bookScope = state.scope as? WordListScope.Book
            if (bookScope != null) {
                UnitRangeRow(
                    bookUnitRange = state.bookUnitRange,
                    useUnitRange = state.useUnitRange,
                    onUnitRangeToggle = onUnitRangeToggle,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = filterCountLabel(state.totalCount),
                    modifier = Modifier
                        .weight(1f)
                        .testTag(WordListTags.FILTER_COUNT),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            when (state.loadMode) {
                WordListLoadMode.LOADING -> WordListCenterMessage(
                    text = "正在筛选词表…",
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
                    val effectiveRange = if (state.useUnitRange) state.bookUnitRange else null
                    EmptyState(
                        title = "没有符合条件的单词",
                        message = filterEmptyMessage(state.scope, state.filter, effectiveRange, scopeLabel),
                        actionLabel = "返回",
                        onAction = onBack,
                        modifier = Modifier.testTag(WordListTags.EMPTY),
                    )
                }
                WordListLoadMode.CONTENT -> LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag(WordListTags.FILTER_LIST),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.rows, key = { it.word.id }) { item ->
                        val definitionSubtitle = if (state.showEnglishDefinition && item.word.definition.isNotBlank()) {
                            item.word.definition.trim()
                        } else {
                            null
                        }
                        WordRowCard(
                            word = item.word,
                            modifier = Modifier.testTag(WordListTags.filterRow(item.word.id)),
                            studyState = item.studyState,
                            subtitle = definitionSubtitle,
                            badge = if (item.wrongCount > 0) wrongCountLabel(item.wrongCount) else null,
                            onClick = { onOpenWord(item.word.id) },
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

@Composable
private fun FilterChipsRow(
    selected: WordFilter,
    onFilterChange: (WordFilter) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WordFilter.entries.forEach { filter ->
            WordListChip(
                label = wordFilterLabel(filter),
                selected = filter == selected,
                onClick = { onFilterChange(filter) },
                testTag = WordListTags.filterChip(filter),
            )
        }
    }
}

@Composable
private fun UnitRangeRow(
    bookUnitRange: UnitRange?,
    useUnitRange: Boolean,
    onUnitRangeToggle: (Boolean) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (bookUnitRange == null) {
            Text(
                text = "未设置单元范围（整本书）",
                modifier = Modifier
                    .padding(horizontal = 2.dp)
                    .testTag(WordListTags.FILTER_UNIT_INFO),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WordListChip(
                    label = "整本",
                    selected = !useUnitRange,
                    onClick = { onUnitRangeToggle(false) },
                    testTag = WordListTags.UNIT_RANGE_ALL,
                )
                WordListChip(
                    label = "单元 ${bookUnitRange.start}–${bookUnitRange.endInclusive}",
                    selected = useUnitRange,
                    onClick = { onUnitRangeToggle(true) },
                    testTag = WordListTags.UNIT_RANGE_BOOK,
                )
            }
            val info = if (useUnitRange) {
                "单元范围：第 ${bookUnitRange.start}–${bookUnitRange.endInclusive} 词"
            } else {
                "范围：整本书（已设置单元范围 第 ${bookUnitRange.start}–${bookUnitRange.endInclusive} 词）"
            }
            Text(
                text = info,
                modifier = Modifier
                    .padding(horizontal = 2.dp)
                    .testTag(WordListTags.FILTER_UNIT_INFO),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
