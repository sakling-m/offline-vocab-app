package com.personal.offlinevocab.feature.lookup.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.feature.lookup.data.ExtensionDictionaryImportService
import com.personal.offlinevocab.feature.word.ui.NoticeBanner
import com.personal.offlinevocab.feature.word.ui.WordPillButton
import com.personal.offlinevocab.feature.word.ui.WordPillKind
import com.personal.offlinevocab.feature.word.ui.WordTopBar
import com.personal.offlinevocab.ui.components.EmptyState
import com.personal.offlinevocab.ui.components.LiquidGlassSurface
import com.personal.offlinevocab.ui.theme.LiquidGlassTokens
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass

/**
 * A11b 词典管理路由入口（A15 在 `Routes.LOOKUP_DICTS = "lookup/dicts"` 注册）。
 *
 * - 列表：`ExtensionDictionaryImportService.observeSources()` 驱动，显示标题/作者/词条数/Copyright/描述，
 *   支持启用开关、上移/下移（首位/末位禁用）、删除（页内二次确认，级联删除词条）；
 * - 导入：点击「导入词典」在同一路由内切换到 [DictionaryImportRoute]（SAF OpenDocument，不申请存储权限），
 *   返回后列表随 Flow 自动刷新；
 * - 页面根背景/主题由 A15 的 `SettingsTheme + LiquidGlassBackground` 包裹（本页不含 OfflineVocabTheme）。
 */
@Composable
fun DictionaryManagementRoute(
    service: ExtensionDictionaryImportService,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    clock: AppClock = SystemAppClock(),
) {
    var importing by rememberSaveable { mutableStateOf(false) }
    if (importing) {
        DictionaryImportRoute(
            service = service,
            onBack = { importing = false },
            modifier = modifier,
            clock = clock,
        )
        return
    }
    val viewModel: DictionaryManagementViewModel = viewModel(
        key = "feature_lookup_dicts",
        factory = viewModelFactory {
            initializer { DictionaryManagementViewModel(service = service) }
        },
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    DictionaryManagementContent(
        state = state,
        onBack = onBack,
        onImportClick = { importing = true },
        onToggleEnabled = viewModel::onToggleEnabled,
        onMoveUp = viewModel::onMoveUp,
        onMoveDown = viewModel::onMoveDown,
        onDeleteRequest = viewModel::onDeleteRequest,
        onDeleteConfirm = viewModel::onDeleteConfirm,
        onDeleteCancel = viewModel::onDeleteCancel,
        onRetry = viewModel::onRetry,
        modifier = modifier,
    )
}

/** 无状态词典管理页内容（可任意驱动 [DictionaryManagementUiState] 做交互测试/截图）。 */
@Composable
fun DictionaryManagementContent(
    state: DictionaryManagementUiState,
    onBack: () -> Unit,
    onImportClick: () -> Unit,
    onToggleEnabled: (Long, Boolean) -> Unit,
    onMoveUp: (Long) -> Unit,
    onMoveDown: (Long) -> Unit,
    onDeleteRequest: (Long) -> Unit,
    onDeleteConfirm: () -> Unit,
    onDeleteCancel: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag(LookupTags.DICTS_SCREEN),
    ) {
        WordTopBar(
            title = "词典管理",
            subtitle = "扩展词典 · 用户导入，离线可用",
            onBack = onBack,
            backTestTag = LookupTags.DICTS_BACK,
            trailing = {
                WordPillButton(
                    label = "导入词典",
                    onClick = onImportClick,
                    modifier = Modifier.testTag(LookupTags.IMPORT_OPEN),
                    kind = WordPillKind.PRIMARY,
                    minHeight = 48,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                )
            },
        )
        val notice = state.notice
        if (!notice.isNullOrBlank()) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                NoticeBanner(text = notice, tag = LookupTags.NOTICE)
            }
        }
        when (state.mode) {
            DictionaryListMode.LOADING -> CenterMessage("正在加载词典列表…", LookupTags.DICTS_LOADING)
            DictionaryListMode.ERROR -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
            ) {
                EmptyState(
                    title = "词典列表加载失败",
                    message = state.errorMessage,
                    actionLabel = "重试",
                    onAction = onRetry,
                )
            }
            DictionaryListMode.EMPTY -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
            ) {
                EmptyState(
                    title = "尚未导入扩展词典",
                    message = "导入灵格斯 TXT 源格式词典（.ldf / .txt），解析失败的词条会跳过并列出；" +
                        "导入后离线查词时与 ECDICT 并排展示。",
                    actionLabel = "导入词典",
                    onAction = onImportClick,
                )
            }
            DictionaryListMode.CONTENT -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "共 ${state.totalSourceCount} 部词典 · ${state.enabledSourceCount} 部启用 · " +
                        "${state.totalEntryCount} 条词条",
                    modifier = Modifier.testTag(LookupTags.DICT_SUMMARY),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.rows.forEach { row ->
                    DictionaryRowPanel(
                        row = row,
                        state = state,
                        onToggleEnabled = onToggleEnabled,
                        onMoveUp = onMoveUp,
                        onMoveDown = onMoveDown,
                        onDeleteRequest = onDeleteRequest,
                        onDeleteConfirm = onDeleteConfirm,
                        onDeleteCancel = onDeleteCancel,
                    )
                }
            }
        }
    }
}

@Composable
private fun CenterMessage(text: String, tag: String) {
    androidx.compose.foundation.layout.Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DictionaryRowPanel(
    row: DictionaryRowUi,
    state: DictionaryManagementUiState,
    onToggleEnabled: (Long, Boolean) -> Unit,
    onMoveUp: (Long) -> Unit,
    onMoveDown: (Long) -> Unit,
    onDeleteRequest: (Long) -> Unit,
    onDeleteConfirm: () -> Unit,
    onDeleteCancel: () -> Unit,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    LiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(LookupTags.dictRow(row.id)),
        shape = RoundedCornerShape(LiquidGlassTokens.PanelCorner),
        style = glass.regular,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = row.title,
                        modifier = Modifier.testTag(LookupTags.dictTitle(row.id)),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.onSurface,
                    )
                    Text(
                        text = "作者：${row.author.ifBlank { "未填写" }}",
                        modifier = Modifier.testTag(LookupTags.dictAuthor(row.id)),
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "词条数：${row.entryCount}",
                        modifier = Modifier.testTag(LookupTags.dictEntryCount(row.id)),
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "版权：${row.copyright.ifBlank { "未填写" }}",
                        modifier = Modifier.testTag(LookupTags.dictCopyright(row.id)),
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                    if (row.description.isNotBlank()) {
                        Text(
                            text = row.description,
                            modifier = Modifier.testTag(LookupTags.dictDescription(row.id)),
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 3,
                        )
                    }
                }
                WordPillButton(
                    label = if (row.enabled) "已启用" else "已禁用",
                    onClick = { onToggleEnabled(row.id, !row.enabled) },
                    modifier = Modifier.testTag(LookupTags.dictToggle(row.id)),
                    kind = if (row.enabled) WordPillKind.PRIMARY else WordPillKind.SECONDARY,
                    enabled = !state.busy,
                    minHeight = 44,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WordPillButton(
                    label = "上移",
                    onClick = { onMoveUp(row.id) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag(LookupTags.dictMoveUp(row.id)),
                    kind = WordPillKind.SECONDARY,
                    enabled = !state.busy && row.canMoveUp,
                    minHeight = 44,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                )
                WordPillButton(
                    label = "下移",
                    onClick = { onMoveDown(row.id) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag(LookupTags.dictMoveDown(row.id)),
                    kind = WordPillKind.SECONDARY,
                    enabled = !state.busy && row.canMoveDown,
                    minHeight = 44,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                )
                WordPillButton(
                    label = "删除",
                    onClick = { onDeleteRequest(row.id) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag(LookupTags.dictDelete(row.id)),
                    kind = WordPillKind.DANGER,
                    enabled = !state.busy,
                    minHeight = 44,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            if (state.pendingDelete?.id == row.id) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "确认删除词典《${row.title}》？将同时删除其 ${row.entryCount} 条词条，此操作不可撤销。",
                        modifier = Modifier.testTag(LookupTags.dictDeleteConfirmText(row.id)),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = colorScheme.error,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        WordPillButton(
                            label = "确认删除",
                            onClick = onDeleteConfirm,
                            modifier = Modifier
                                .weight(1f)
                                .testTag(LookupTags.dictDeleteConfirm(row.id)),
                            kind = WordPillKind.DANGER,
                            enabled = !state.busy,
                            minHeight = 44,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        )
                        WordPillButton(
                            label = "取消",
                            onClick = onDeleteCancel,
                            modifier = Modifier
                                .weight(1f)
                                .testTag(LookupTags.dictDeleteCancel(row.id)),
                            kind = WordPillKind.SECONDARY,
                            enabled = !state.busy,
                            minHeight = 44,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}
