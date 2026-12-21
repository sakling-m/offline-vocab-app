package com.personal.offlinevocab.feature.library.ui.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.personal.offlinevocab.core.model.Book
import com.personal.offlinevocab.core.model.BookSource
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.feature.library.LibraryNavigator
import com.personal.offlinevocab.feature.library.LibraryTags
import com.personal.offlinevocab.feature.library.domain.LibraryPlanCalculator
import com.personal.offlinevocab.feature.library.domain.PlanSummary
import com.personal.offlinevocab.feature.library.ui.GlassTextField
import com.personal.offlinevocab.feature.library.ui.LibraryBadge
import com.personal.offlinevocab.feature.library.ui.LibraryButton
import com.personal.offlinevocab.feature.library.ui.LibraryButtonKind
import com.personal.offlinevocab.feature.library.ui.LibraryConfirmDialog
import com.personal.offlinevocab.feature.library.ui.LibraryInfoRow
import com.personal.offlinevocab.feature.library.ui.LibraryMessage
import com.personal.offlinevocab.feature.library.ui.LibraryProgressBar
import com.personal.offlinevocab.feature.library.ui.LibrarySectionTitle
import com.personal.offlinevocab.feature.library.ui.LibraryTopBar
import com.personal.offlinevocab.ui.components.EmptyState
import com.personal.offlinevocab.ui.components.LiquidGlassSurface
import com.personal.offlinevocab.ui.theme.LiquidGlassTokens
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass

/**
 * A07 学习计划页路由入口（A15 在 `Routes.BOOK_PLAN_PATTERN` 注册并解析 `Routes.ARG_BOOK_ID`）。
 */
@Composable
fun BookPlanRoute(
    bookId: Long,
    bookRepository: BookRepository,
    studyRepository: StudyRepository,
    settingsRepository: SettingsRepository,
    navigator: LibraryNavigator,
    modifier: Modifier = Modifier,
) {
    val viewModel: BookPlanViewModel = viewModel(
        key = "library_book_plan_$bookId",
        factory = viewModelFactory {
            initializer { BookPlanViewModel(bookId, bookRepository, studyRepository, settingsRepository) }
        },
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    BookPlanContent(
        state = state,
        modifier = modifier,
        onBack = navigator::back,
        onStartLearn = { viewModel.startLearning(navigator::openLearn) },
        onSetActive = viewModel::setActive,
        onRangeStartChange = viewModel::onRangeStartChange,
        onRangeEndChange = viewModel::onRangeEndChange,
        onApplyRange = viewModel::applyUnitRange,
        onClearRange = viewModel::clearUnitRange,
        onResetProgress = viewModel::resetProgress,
        onDeleteBook = { viewModel.deleteBook(navigator::back) },
    )
}

@Composable
fun BookPlanContent(
    state: BookPlanUiState,
    onBack: () -> Unit,
    onStartLearn: () -> Unit,
    onSetActive: () -> Unit,
    onRangeStartChange: (String) -> Unit,
    onRangeEndChange: (String) -> Unit,
    onApplyRange: () -> Unit,
    onClearRange: () -> Unit,
    onResetProgress: () -> Unit,
    onDeleteBook: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    var showResetDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag(LibraryTags.PLAN_SCREEN),
    ) {
        LibraryTopBar(
            title = "学习计划",
            subtitle = state.plan?.book?.name,
            modifier = Modifier.padding(horizontal = 14.dp),
            onBack = onBack,
        )
        if (!state.message.isNullOrBlank()) {
            LibraryMessage(
                text = state.message,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
        val plan = state.plan
        val summary = state.summary
        when {
            state.loading && plan == null -> {
                Text(
                    text = "正在加载词书计划…",
                    style = MaterialTheme.typography.bodyLarge,
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp),
                )
            }
            plan == null || summary == null -> {
                EmptyState(
                    title = "词书不存在",
                    message = "该词书可能已被删除或链接已失效",
                    actionLabel = "返回",
                    onAction = onBack,
                    modifier = Modifier
                        .padding(16.dp)
                        .testTag(LibraryTags.PLAN_NOT_FOUND),
                )
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    item(key = "summary") {
                        PlanSummaryCard(plan = plan, summary = summary)
                    }
                    item(key = "actions") {
                        PlanActionsCard(
                            summary = summary,
                            active = state.active,
                            busy = state.busy,
                            onStartLearn = onStartLearn,
                            onSetActive = onSetActive,
                        )
                    }
                    item(key = "daily") {
                        DailyPlanCard(summary = summary, active = state.active, activeBookName = state.activeBookName)
                    }
                    item(key = "range") {
                        UnitRangeCard(
                            state = state,
                            plan = plan,
                            onRangeStartChange = onRangeStartChange,
                            onRangeEndChange = onRangeEndChange,
                            onApplyRange = onApplyRange,
                            onClearRange = onClearRange,
                        )
                    }
                    item(key = "reset") {
                        ResetProgressCard(
                            busy = state.busy,
                            onClick = { showResetDialog = true },
                        )
                    }
                    if (state.canDelete) {
                        item(key = "delete") {
                            DeleteBookCard(
                                busy = state.busy,
                                onClick = { showDeleteDialog = true },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showResetDialog) {
        LibraryConfirmDialog(
            title = "重置学习进度？",
            message = "仅清除只属于本书单词的学习状态；同时属于其它词书的共有词保留状态，复习历史保留。词书游标归零，开始时间与单元范围一并清除。",
            confirmLabel = "确认重置",
            dismissLabel = "取消",
            destructive = true,
            onConfirm = {
                showResetDialog = false
                onResetProgress()
            },
            onDismiss = { showResetDialog = false },
        )
    }
    if (showDeleteDialog) {
        LibraryConfirmDialog(
            title = "删除自定义词书？",
            message = "将移除「${state.plan?.book?.name.orEmpty()}」及其词表、学习进度与单元范围；单词、学习记录与生词本条目保留。此操作不可恢复。",
            confirmLabel = "确认删除",
            dismissLabel = "取消",
            destructive = true,
            onConfirm = {
                showDeleteDialog = false
                onDeleteBook()
            },
            onDismiss = { showDeleteDialog = false },
        )
    }
}

@Composable
private fun PlanCard(
    title: String,
    modifier: Modifier = Modifier,
    prominent: Boolean = false,
    content: @Composable () -> Unit,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    val style = if (prominent) {
        glass.tinted(
            tint = colorScheme.primaryContainer,
            rim = colorScheme.primary,
            elevation = glass.regular.shadowElevation,
        )
    } else {
        glass.regular
    }
    LiquidGlassSurface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(LiquidGlassTokens.CardCorner),
        style = style,
        contentPadding = PaddingValues(20.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colorScheme.onSurface,
            )
            content()
        }
    }
}

@Composable
private fun PlanSummaryCard(plan: com.personal.offlinevocab.core.model.BookPlan, summary: PlanSummary) {
    val colorScheme = MaterialTheme.colorScheme
    PlanCard(
        title = "词书进度",
        prominent = summary.isActive,
        modifier = Modifier.testTag(LibraryTags.PLAN_PROGRESS_BAR),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = plan.book.name,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (summary.isActive) LibraryBadge(text = "当前词书", prominent = true)
            LibraryBadge(text = bookBadgeLabel(plan.book))
        }
        LibraryProgressBar(progress = plan.progress)
        LibraryInfoRow("学习进度", "已学 ${plan.learnedCount} / ${plan.book.total}（${summary.progressPercent}%）")
        LibraryInfoRow("已掌握", "${plan.masteredCount} 词")
        LibraryInfoRow("剩余新词（全书）", "${plan.remainingNewCount} 词")
        LibraryInfoRow(
            label = "学习单元范围",
            value = plan.unitRange?.let { "${it.start}–${it.endInclusive}（共 ${it.count} 词）" } ?: "整本词书",
        )
        LibraryInfoRow("范围内待学新词", "${summary.unitRangeNewCount} 词")
        LibraryInfoRow("学习游标", if (plan.cursor > 0) "位置 ${plan.cursor}" else "未开始")
        LibraryInfoRow("开始状态", if (plan.isStarted) "已开始" else "未开始")
    }
}

@Composable
private fun PlanActionsCard(
    summary: PlanSummary,
    active: Boolean,
    busy: Boolean,
    onStartLearn: () -> Unit,
    onSetActive: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    PlanCard(title = "学习入口") {
        Text(
            text = if (summary.isNotebook) {
                "生词本也是词书：开始学习会把生词本设为当前词书，并进入新词学习流程。"
            } else {
                "开始学习会把本书设为当前词书，并按当前单元范围与每日目标进入新词学习。"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LibraryButton(
                label = "开始学习",
                onClick = onStartLearn,
                modifier = Modifier.weight(1f).testTag(LibraryTags.PLAN_START_LEARN),
                kind = LibraryButtonKind.PRIMARY,
                enabled = !busy && summary.canStartLearning,
            )
            if (!active) {
                LibraryButton(
                    label = "设为当前词书",
                    onClick = onSetActive,
                    modifier = Modifier.weight(1f).testTag(LibraryTags.PLAN_SET_ACTIVE),
                    kind = LibraryButtonKind.SECONDARY,
                    enabled = !busy,
                )
            }
        }
        if (!summary.canStartLearning) {
            Text(
                text = "词书暂无单词，先加入生词或导入词书后再开始学习。",
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DailyPlanCard(
    summary: PlanSummary,
    active: Boolean,
    activeBookName: String?,
) {
    val colorScheme = MaterialTheme.colorScheme
    PlanCard(title = "今日计划") {
        LibraryInfoRow("每日新词目标", "${summary.dailyNewTarget} 词")
        LibraryInfoRow("今日已学新词", "${summary.todayNewLearned} 词")
        LibraryInfoRow("今日剩余新词额度", "${summary.todayNewRemaining} 词")
        LibraryInfoRow("按当前范围今日可学新词", "${summary.newWordsAvailableToday} 词")
        LibraryInfoRow("每日复习上限", "${summary.dailyReviewLimit} 词")
        LibraryInfoRow("今日已完成复习", "${summary.todayReviewsDone} 次")
        LibraryInfoRow(
            label = "预计完成范围内新词",
            value = when {
                summary.estimatedDays != null -> "约 ${summary.estimatedDays} 天"
                summary.isFinished -> "范围内新词已学完"
                else -> "—"
            },
        )
        if (!active) {
            Text(
                text = "当前词书：${activeBookName ?: "未选择"}；点「开始学习」会自动把本书设为当前词书。",
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = "每日新词目标与复习上限来自设置页；今日数据来自本地学习统计。",
            style = MaterialTheme.typography.bodySmall,
            color = colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun UnitRangeCard(
    state: BookPlanUiState,
    plan: com.personal.offlinevocab.core.model.BookPlan,
    onRangeStartChange: (String) -> Unit,
    onRangeEndChange: (String) -> Unit,
    onApplyRange: () -> Unit,
    onClearRange: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val total = plan.book.total
    PlanCard(title = "学习单元范围") {
        Text(
            text = "只学指定位置区间的单词（闭区间，位置从 1 开始，共 $total 个位置）。未设置时学习整本词书。",
            style = MaterialTheme.typography.bodyMedium,
            color = colorScheme.onSurfaceVariant,
        )
        Text(
            text = "当前范围：" + (plan.unitRange?.let { "${it.start}–${it.endInclusive}（新词 ${plan.unitRangeNewCount} 个）" } ?: "整本词书"),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = colorScheme.onSurface,
        )
        if (state.isNotebook) {
            Text(
                text = "生词本词条会随加入/移除动态变化，不支持设置固定单元范围。",
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
            )
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassTextField(
                    value = state.rangeStartInput,
                    onValueChange = onRangeStartChange,
                    placeholder = "起始位置（1）",
                    modifier = Modifier.weight(1f),
                    enabled = !state.busy && total > 0,
                    keyboardType = KeyboardType.Number,
                    testTag = LibraryTags.PLAN_RANGE_START,
                )
                GlassTextField(
                    value = state.rangeEndInput,
                    onValueChange = onRangeEndChange,
                    placeholder = "结束位置（$total）",
                    modifier = Modifier.weight(1f),
                    enabled = !state.busy && total > 0,
                    keyboardType = KeyboardType.Number,
                    testTag = LibraryTags.PLAN_RANGE_END,
                )
            }
            state.rangeError?.let { error ->
                Text(
                    text = LibraryPlanCalculator.rangeErrorMessage(error, total),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = colorScheme.error,
                    modifier = Modifier.testTag(LibraryTags.PLAN_RANGE_ERROR),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LibraryButton(
                    label = "应用范围",
                    onClick = onApplyRange,
                    modifier = Modifier.weight(1f).testTag(LibraryTags.PLAN_APPLY_RANGE),
                    kind = LibraryButtonKind.PRIMARY,
                    enabled = !state.busy && total > 0,
                )
                LibraryButton(
                    label = "恢复整本",
                    onClick = onClearRange,
                    modifier = Modifier.weight(1f).testTag(LibraryTags.PLAN_CLEAR_RANGE),
                    kind = LibraryButtonKind.SECONDARY,
                    enabled = !state.busy && (plan.unitRange != null || state.rangeStartInput.isNotEmpty() || state.rangeEndInput.isNotEmpty()),
                )
            }
        }
    }
}

@Composable
private fun ResetProgressCard(
    busy: Boolean,
    onClick: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    PlanCard(title = "重置学习进度") {
        Text(
            text = "词书游标归零，清空开始时间与单元范围。只清除仅属于本书单词的学习状态；同时属于其它词书的共有词保留状态，复习历史保留（蓝图 F6）。",
            style = MaterialTheme.typography.bodyMedium,
            color = colorScheme.onSurfaceVariant,
        )
        LibraryButton(
            label = "重置学习进度",
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().testTag(LibraryTags.PLAN_RESET_PROGRESS),
            kind = LibraryButtonKind.DANGER,
            enabled = !busy,
        )
    }
}

@Composable
private fun DeleteBookCard(
    busy: Boolean,
    onClick: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    PlanCard(title = "删除自定义词书") {
        Text(
            text = "删除后本词书及其词表、学习进度、单元范围一并移除；单词、学习记录与生词本条目保留；若为当前词书将清空当前选择。",
            style = MaterialTheme.typography.bodyMedium,
            color = colorScheme.onSurfaceVariant,
        )
        LibraryButton(
            label = "删除词书",
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().testTag(LibraryTags.PLAN_DELETE_BOOK),
            kind = LibraryButtonKind.DANGER,
            enabled = !busy,
        )
    }
}

private fun bookBadgeLabel(book: Book): String = when {
    book.isNotebook -> "生词本"
    book.source == BookSource.BBDC_EXPORT -> "不背迁移"
    book.source == BookSource.IMPORT -> "自定义"
    else -> "内置"
}
