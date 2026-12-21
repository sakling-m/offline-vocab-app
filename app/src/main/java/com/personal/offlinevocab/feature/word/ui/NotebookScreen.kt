package com.personal.offlinevocab.feature.word.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.repository.NotebookRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.ui.components.EmptyState

/**
 * A10 生词本 / 错词页路由入口（A15 在 `Routes.NOTEBOOK = "notebook"` 注册，底部导航「生词本」）。
 *
 * 路由与入口设计（生词本列表与错词列表合并在同一页的两个标签页）：
 * - 默认打开「生词本」标签页（`NotebookRepository.observeNotebook()`），可移出生词本、点行进入详情；
 * - 「错词」标签页展示 `NotebookRepository.observeWrongWords()`（最近 30 天 rating=AGAIN 聚合，
 *   错误次数降序、最近错误时间降序），展示拼写/释义/错误次数/最近错误时间/学习状态/圆点，
 *   可点行进详情或直接加入/移出生词本；
 * - 顶部「笔记」按钮通过 [onOpenNotes] 进入 `Routes.NOTES`（A15 传入 `{ navController.navigate(Routes.NOTES) }`）；
 * - 点行通过 [onOpenWord] 进入单词详情（A15 传入 `{ navController.navigate(Routes.word(it)) }`）。
 *
 * 页面根背景/主题由 A15 的 `SettingsTheme + LiquidGlassBackground` 包裹（本页不含 OfflineVocabTheme）。
 *
 * @param initialTab 初始标签页（默认生词本；A14 等需要直达错词时可传 [NotebookTab.WRONG_WORDS]）。
 * @param clock 默认系统时钟；测试可注入固定时钟（格式化加入时间/最近错误时间的时区与“今天/昨天”判断）。
 */
@Composable
fun NotebookRoute(
    notebookRepository: NotebookRepository,
    studyRepository: StudyRepository,
    onOpenWord: (Long) -> Unit,
    onOpenNotes: () -> Unit,
    modifier: Modifier = Modifier,
    initialTab: NotebookTab = NotebookTab.NOTEBOOK,
    clock: AppClock = SystemAppClock(),
) {
    val viewModel: NotebookViewModel = viewModel(
        key = "feature_notebook_${initialTab.name}",
        factory = viewModelFactory {
            initializer {
                NotebookViewModel(
                    notebookRepository = notebookRepository,
                    studyRepository = studyRepository,
                    clock = clock,
                    initialTab = initialTab,
                )
            }
        },
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    NotebookContent(
        state = state,
        onTabChange = viewModel::onTabChange,
        onOpenNotes = onOpenNotes,
        onOpenWord = onOpenWord,
        onRemoveFromNotebook = viewModel::onRemoveFromNotebook,
        onToggleNotebookForWrong = viewModel::onToggleNotebookForWrong,
        onRetry = viewModel::onRetry,
        modifier = modifier,
    )
}

/**
 * 无状态生词本 / 错词页内容（交互测试与截图测试可直接驱动任意 [NotebookUiState]）。
 * 复用 A06 Liquid Glass：WordRowCard（薄玻璃面板 + ProgressDots）/ EmptyState / LiquidGlassSurface；不使用 Card。
 */
@Composable
fun NotebookContent(
    state: NotebookUiState,
    onTabChange: (NotebookTab) -> Unit,
    onOpenNotes: () -> Unit,
    onOpenWord: (Long) -> Unit,
    onRemoveFromNotebook: (Long) -> Unit,
    onToggleNotebookForWrong: (Long) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag(WordTags.NOTEBOOK_SCREEN),
    ) {
        WordTopBar(
            title = "生词本",
            subtitle = "生词本词书 · 错词复习",
            trailing = {
                WordPillButton(
                    label = "笔记",
                    onClick = onOpenNotes,
                    modifier = Modifier.testTag(WordTags.NOTEBOOK_OPEN_NOTES),
                    kind = WordPillKind.SECONDARY,
                    minHeight = 48,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                )
            },
        )
        val notice = state.notice
        if (!notice.isNullOrBlank()) {
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                NoticeBanner(notice)
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WordPillButton(
                label = "生词本",
                onClick = { onTabChange(NotebookTab.NOTEBOOK) },
                modifier = Modifier
                    .weight(1f)
                    .testTag(WordTags.NOTEBOOK_TAB_NOTEBOOK),
                kind = if (state.tab == NotebookTab.NOTEBOOK) WordPillKind.PRIMARY else WordPillKind.SECONDARY,
                minHeight = 48,
            )
            WordPillButton(
                label = "错词",
                onClick = { onTabChange(NotebookTab.WRONG_WORDS) },
                modifier = Modifier
                    .weight(1f)
                    .testTag(WordTags.NOTEBOOK_TAB_WRONG),
                kind = if (state.tab == NotebookTab.WRONG_WORDS) WordPillKind.PRIMARY else WordPillKind.SECONDARY,
                minHeight = 48,
            )
        }
        when (state.tab) {
            NotebookTab.NOTEBOOK -> NotebookTabBody(
                state = state,
                onOpenWord = onOpenWord,
                onRemoveFromNotebook = onRemoveFromNotebook,
                onRetry = onRetry,
            )
            NotebookTab.WRONG_WORDS -> WrongWordsTabBody(
                state = state,
                onOpenWord = onOpenWord,
                onToggleNotebookForWrong = onToggleNotebookForWrong,
                onRetry = onRetry,
            )
        }
    }
}

@Composable
private fun NotebookTabBody(
    state: NotebookUiState,
    onOpenWord: (Long) -> Unit,
    onRemoveFromNotebook: (Long) -> Unit,
    onRetry: () -> Unit,
) {
    when (state.notebookMode) {
        WordListScreenMode.LOADING -> WordCenterMessage("正在加载生词本…", WordTags.NOTEBOOK_LOADING)
        WordListScreenMode.ERROR -> ErrorBody(
            title = "生词本加载失败",
            message = state.errorMessage,
            onRetry = onRetry,
        )
        WordListScreenMode.EMPTY -> EmptyBody(
            title = "生词本为空",
            message = "在单词详情页点「加入生词本」，或从错词列表加入单词；生词本可像普通词书一样进入学习。",
        )
        WordListScreenMode.CONTENT -> Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 6.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "生词本共 ${state.notebookRows.size} 词",
                modifier = Modifier.testTag(WordTags.NOTEBOOK_COUNT),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            state.notebookRows.forEach { row ->
                WordRowCard(
                    word = row.word,
                    modifier = Modifier.testTag(WordTags.notebookRow(row.word.id)),
                    studyState = row.studyState,
                    subtitle = "加入于 ${row.addedAtLabel}",
                    statusTestTag = WordTags.notebookRowStatus(row.word.id),
                    onClick = { onOpenWord(row.word.id) },
                    trailing = {
                        WordPillButton(
                            label = "移出",
                            onClick = { onRemoveFromNotebook(row.word.id) },
                            modifier = Modifier.testTag(WordTags.notebookRowRemove(row.word.id)),
                            kind = WordPillKind.DANGER,
                            enabled = !state.submitting,
                            minHeight = 48,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun WrongWordsTabBody(
    state: NotebookUiState,
    onOpenWord: (Long) -> Unit,
    onToggleNotebookForWrong: (Long) -> Unit,
    onRetry: () -> Unit,
) {
    when (state.wrongMode) {
        WordListScreenMode.LOADING -> WordCenterMessage("正在加载错词…", WordTags.NOTEBOOK_LOADING)
        WordListScreenMode.ERROR -> ErrorBody(
            title = "错词加载失败",
            message = state.errorMessage,
            onRetry = onRetry,
        )
        WordListScreenMode.EMPTY -> EmptyBody(
            title = "暂无错词",
            message = "最近 30 天没有「忘记了」记录的单词，继续保持。",
        )
        WordListScreenMode.CONTENT -> Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 6.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "最近 30 天忘记过的单词 · 共 ${state.wrongRows.size} 词（按错误次数排序）",
                modifier = Modifier.testTag(WordTags.WRONG_COUNT),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            state.wrongRows.forEach { row ->
                WordRowCard(
                    word = row.item.word,
                    modifier = Modifier.testTag(WordTags.wrongRow(row.item.word.id)),
                    studyState = row.item.studyState,
                    badge = row.wrongCountLabel,
                    badgeTestTag = WordTags.wrongRowWrongCount(row.item.word.id),
                    subtitle = "最近错误 ${row.lastWrongLabel}",
                    subtitleTestTag = WordTags.wrongRowLastWrong(row.item.word.id),
                    statusTestTag = WordTags.wrongRowStatus(row.item.word.id),
                    onClick = { onOpenWord(row.item.word.id) },
                    trailing = {
                        WordPillButton(
                            label = if (row.inNotebook) "移出生词本" else "加入生词本",
                            onClick = { onToggleNotebookForWrong(row.item.word.id) },
                            modifier = Modifier.testTag(WordTags.wrongRowToggle(row.item.word.id)),
                            kind = if (row.inNotebook) WordPillKind.SECONDARY else WordPillKind.PRIMARY,
                            enabled = !state.submitting,
                            minHeight = 48,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun EmptyBody(title: String, message: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        EmptyState(
            title = title,
            message = message,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ErrorBody(title: String, message: String?, onRetry: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        EmptyState(
            title = title,
            message = message ?: "请稍后重试",
            actionLabel = "重试",
            onAction = onRetry,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
