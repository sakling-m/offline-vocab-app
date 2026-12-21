package com.personal.offlinevocab.feature.word.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.personal.offlinevocab.ui.components.LiquidGlassSurface
import com.personal.offlinevocab.ui.theme.LiquidGlassTokens
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass

/**
 * A10 全部笔记列表页路由入口（A15 在 `Routes.NOTES = "notes"` 注册）。
 *
 * - 列表：`NotebookRepository.observeAllNotes()`（updatedAt 降序），每条展示所属单词、释义摘要、
 *   笔记内容、更新时间与「已编辑」标记；
 * - 操作：点单词进入详情（[onOpenWord] → `Routes.word(wordId)`）、编辑（行内玻璃编辑器 + 保存/取消）、
 *   删除（即时落库并提示）；空内容校验在 ViewModel/WordActions 中拦截并显示错误提示；
 * - 写新笔记入口在单词详情页（详情页含 NoteEditor；本页负责既有笔记的查看/编辑/删除）。
 * - 页面根背景/主题由 A15 的 `SettingsTheme + LiquidGlassBackground` 包裹（本页不含 OfflineVocabTheme）。
 *
 * @param onBack 返回上一页（A15 传入 `navController::popBackStack`）。
 * @param clock 默认系统时钟；测试可注入固定时钟（笔记更新时间格式化时区）。
 */
@Composable
fun NotesRoute(
    notebookRepository: NotebookRepository,
    studyRepository: StudyRepository,
    onOpenWord: (Long) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    clock: AppClock = SystemAppClock(),
) {
    val viewModel: NotesViewModel = viewModel(
        key = "feature_notes",
        factory = viewModelFactory {
            initializer {
                NotesViewModel(
                    notebookRepository = notebookRepository,
                    studyRepository = studyRepository,
                    clock = clock,
                )
            }
        },
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    NotesContent(
        state = state,
        onBack = onBack,
        onRetry = viewModel::onRetry,
        onOpenWord = onOpenWord,
        onStartEditNote = viewModel::onStartEditNote,
        onDraftChange = viewModel::onDraftChange,
        onCancelEdit = viewModel::onCancelEdit,
        onSaveEdit = viewModel::onSaveEdit,
        onDeleteNote = viewModel::onDeleteNote,
        modifier = modifier,
    )
}

/**
 * 无状态全部笔记列表页内容（交互测试与截图测试可直接驱动任意 [NotesUiState]）。
 * 复用 A06 Liquid Glass：LiquidGlassSurface（笔记行玻璃面板）/ NoteEditor / EmptyState；不使用 Card。
 */
@Composable
fun NotesContent(
    state: NotesUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpenWord: (Long) -> Unit,
    onStartEditNote: (Long) -> Unit,
    onDraftChange: (String) -> Unit,
    onCancelEdit: () -> Unit,
    onSaveEdit: () -> Unit,
    onDeleteNote: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag(WordTags.NOTES_SCREEN),
    ) {
        WordTopBar(
            title = "笔记",
            subtitle = "全部单词笔记（按更新时间排序）",
            onBack = onBack,
            backTestTag = WordTags.NOTES_BACK,
        )
        val notice = state.notice
        if (!notice.isNullOrBlank()) {
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                NoticeBanner(notice)
            }
        }
        when (state.mode) {
            WordListScreenMode.LOADING -> WordCenterMessage("正在加载笔记…", WordTags.NOTES_LOADING)
            WordListScreenMode.ERROR -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                contentAlignment = androidx.compose.ui.Alignment.TopCenter,
            ) {
                EmptyState(
                    title = "笔记加载失败",
                    message = state.errorMessage ?: "请稍后重试",
                    actionLabel = "重试",
                    onAction = onRetry,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            WordListScreenMode.EMPTY -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                contentAlignment = androidx.compose.ui.Alignment.TopCenter,
            ) {
                EmptyState(
                    title = "暂无笔记",
                    message = "在单词详情页可以为单词写笔记；保存后会出现在这里。",
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            WordListScreenMode.CONTENT -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(top = 6.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                state.rows.forEach { row ->
                    NoteListCard(
                        row = row,
                        editing = state.editingNoteId == row.note.id,
                        draft = state.draft,
                        error = if (state.editingNoteId == row.note.id) state.error else null,
                        submitting = state.submitting,
                        onOpenWord = { onOpenWord(row.word.id) },
                        onStartEdit = { onStartEditNote(row.note.id) },
                        onDraftChange = onDraftChange,
                        onCancelEdit = onCancelEdit,
                        onSaveEdit = onSaveEdit,
                        onDelete = { onDeleteNote(row.note.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun NoteListCard(
    row: NoteListRowUi,
    editing: Boolean,
    draft: String,
    error: String?,
    submitting: Boolean,
    onOpenWord: () -> Unit,
    onStartEdit: () -> Unit,
    onDraftChange: (String) -> Unit,
    onCancelEdit: () -> Unit,
    onSaveEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    LiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(WordTags.noteRow(row.note.id)),
        shape = RoundedCornerShape(LiquidGlassTokens.PanelCorner),
        style = glass.thin,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 所属单词（点击进入详情）。
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(WordTags.noteRowWord(row.note.id))
                    .clickable(onClick = onOpenWord),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = row.word.spelling,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.primary,
                )
                Text(
                    text = row.word.firstTranslationLine(),
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
            if (editing) {
                NoteEditor(
                    value = draft,
                    onValueChange = onDraftChange,
                    onSave = onSaveEdit,
                    editing = true,
                    onCancel = onCancelEdit,
                    error = error,
                    enabled = !submitting,
                )
            } else {
                Text(
                    text = row.note.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurface,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = buildString {
                            append(row.updatedAtLabel)
                            if (row.edited) append(" · 已编辑")
                        },
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                    WordPillButton(
                        label = "编辑",
                        onClick = onStartEdit,
                        modifier = Modifier.testTag(WordTags.noteRowEdit(row.note.id)),
                        kind = WordPillKind.SECONDARY,
                        enabled = !submitting,
                        minHeight = 48,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    )
                    WordPillButton(
                        label = "删除",
                        onClick = onDelete,
                        modifier = Modifier.testTag(WordTags.noteRowDelete(row.note.id)),
                        kind = WordPillKind.DANGER,
                        enabled = !submitting,
                        minHeight = 48,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}
