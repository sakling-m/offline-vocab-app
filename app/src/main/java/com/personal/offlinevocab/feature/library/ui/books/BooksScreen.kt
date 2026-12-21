package com.personal.offlinevocab.feature.library.ui.books

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.personal.offlinevocab.core.model.Book
import com.personal.offlinevocab.core.model.BookSource
import com.personal.offlinevocab.core.model.BookType
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.feature.library.LibraryNavigator
import com.personal.offlinevocab.feature.library.LibraryTags
import com.personal.offlinevocab.feature.library.importer.ImportRules
import com.personal.offlinevocab.feature.library.ui.LibraryBadge
import com.personal.offlinevocab.feature.library.ui.LibraryButton
import com.personal.offlinevocab.feature.library.ui.LibraryButtonKind
import com.personal.offlinevocab.feature.library.ui.LibraryMessage
import com.personal.offlinevocab.feature.library.ui.LibraryProgressBar
import com.personal.offlinevocab.feature.library.ui.LibrarySectionTitle
import com.personal.offlinevocab.feature.library.ui.LibraryTopBar
import com.personal.offlinevocab.ui.components.EmptyState
import com.personal.offlinevocab.ui.components.LiquidGlassSurface
import com.personal.offlinevocab.ui.theme.LiquidGlassTokens
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass

/**
 * A07 选书页路由入口（A15 在 `Routes.BOOKS` 注册）。
 * 无状态内容见 [BooksContent]；页面根背景/主题由 A15 的 `SettingsTheme + LiquidGlassBackground` 提供。
 */
@Composable
fun BooksRoute(
    bookRepository: BookRepository,
    settingsRepository: SettingsRepository,
    navigator: LibraryNavigator,
    modifier: Modifier = Modifier,
) {
    val viewModel: BooksViewModel = viewModel(
        key = "library_books",
        factory = viewModelFactory {
            initializer { BooksViewModel(bookRepository, settingsRepository) }
        },
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    BooksContent(
        state = state,
        modifier = modifier,
        onOpenImport = navigator::openBookImport,
        onOpenPlan = navigator::openBookPlan,
        onSetActive = viewModel::setActive,
        onStartLearn = { bookId -> viewModel.startLearning(bookId, navigator::openLearn) },
    )
}

@Composable
fun BooksContent(
    state: BooksUiState,
    onOpenImport: () -> Unit,
    onOpenPlan: (Long) -> Unit,
    onSetActive: (Long) -> Unit,
    onStartLearn: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag(LibraryTags.BOOKS_SCREEN),
    ) {
        LibraryTopBar(
            title = "词书",
            subtitle = "选择要学习的词书 · 生词本也能当词书学",
            modifier = Modifier.padding(horizontal = 14.dp),
            trailing = {
                LibraryButton(
                    label = "导入词书",
                    onClick = onOpenImport,
                    modifier = Modifier.testTag(LibraryTags.BOOKS_IMPORT_BUTTON),
                    kind = LibraryButtonKind.PRIMARY,
                )
            },
        )
        if (!state.message.isNullOrBlank()) {
            LibraryMessage(
                text = state.message,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
        when {
            state.loading && state.cards.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "正在加载词书…",
                        style = MaterialTheme.typography.bodyLarge,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            }
            state.cards.isEmpty() -> {
                Box(modifier = Modifier.padding(16.dp)) {
                    EmptyState(
                        title = "暂无词书",
                        message = "导入 TXT / CSV / TSV 或粘贴词表即可创建自定义词书",
                        actionLabel = "导入词书",
                        onAction = onOpenImport,
                        modifier = Modifier.testTag(LibraryTags.BOOKS_EMPTY),
                    )
                }
            }
            else -> {
                val activeCard = state.cards.firstOrNull { it.plan.book.id == state.activeBookId }
                val builtin = state.cards.filter { it.plan.book.type == BookType.BUILTIN }
                val custom = state.cards.filter { it.plan.book.type == BookType.CUSTOM }
                val notebook = state.cards.filter { it.plan.book.isNotebook }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (activeCard != null) {
                        item(key = "active-header") {
                            CurrentBookCard(
                                card = activeCard,
                                busy = state.busyBookId != null,
                                onOpenPlan = onOpenPlan,
                                onStartLearn = onStartLearn,
                            )
                        }
                    }
                    if (builtin.isNotEmpty()) {
                        item(key = "title-builtin") { LibrarySectionTitle("内置词书（${builtin.size}）") }
                        items(builtin, key = { "book-${it.plan.book.id}" }) { card ->
                            BookCard(
                                card = card,
                                busy = state.busyBookId != null,
                                onOpenPlan = onOpenPlan,
                                onSetActive = onSetActive,
                                onStartLearn = onStartLearn,
                            )
                        }
                    }
                    item(key = "title-custom") { LibrarySectionTitle("我的词书（${custom.size}）") }
                    if (custom.isEmpty()) {
                        item(key = "custom-empty") {
                            CustomEmptyCard(onOpenImport = onOpenImport)
                        }
                    } else {
                        items(custom, key = { "book-${it.plan.book.id}" }) { card ->
                            BookCard(
                                card = card,
                                busy = state.busyBookId != null,
                                onOpenPlan = onOpenPlan,
                                onSetActive = onSetActive,
                                onStartLearn = onStartLearn,
                            )
                        }
                    }
                    if (notebook.isNotEmpty()) {
                        item(key = "title-notebook") { LibrarySectionTitle("系统词书") }
                        items(notebook, key = { "book-${it.plan.book.id}" }) { card ->
                            BookCard(
                                card = card,
                                busy = state.busyBookId != null,
                                onOpenPlan = onOpenPlan,
                                onSetActive = onSetActive,
                                onStartLearn = onStartLearn,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CurrentBookCard(
    card: BookCardModel,
    busy: Boolean,
    onOpenPlan: (Long) -> Unit,
    onStartLearn: (Long) -> Unit,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    val plan = card.plan
    val summary = card.summary
    LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth().testTag(LibraryTags.BOOKS_CURRENT_CARD),
        shape = RoundedCornerShape(LiquidGlassTokens.CardCorner),
        style = glass.tinted(
            tint = colorScheme.primaryContainer,
            rim = colorScheme.primary,
            elevation = glass.regular.shadowElevation,
        ),
        contentPadding = PaddingValues(20.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LibraryBadge(text = "当前词书", prominent = true)
                Text(
                    text = plan.book.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = "已学 ${plan.learnedCount} / ${plan.book.total} · 已掌握 ${plan.masteredCount} · ${summary.progressPercent}%",
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant,
            )
            LibraryProgressBar(progress = plan.progress)
            Text(
                text = planLine(card),
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurface,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (plan.book.total > 0) {
                    LibraryButton(
                        label = "继续学习",
                        onClick = { onStartLearn(plan.book.id) },
                        modifier = Modifier.weight(1f),
                        kind = LibraryButtonKind.PRIMARY,
                        enabled = !busy,
                    )
                }
                LibraryButton(
                    label = "查看计划",
                    onClick = { onOpenPlan(plan.book.id) },
                    modifier = Modifier.weight(1f),
                    kind = LibraryButtonKind.SECONDARY,
                )
            }
        }
    }
}

@Composable
private fun BookCard(
    card: BookCardModel,
    busy: Boolean,
    onOpenPlan: (Long) -> Unit,
    onSetActive: (Long) -> Unit,
    onStartLearn: (Long) -> Unit,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    val plan = card.plan
    val summary = card.summary
    val book = plan.book
    val active = summary.isActive
    val style = if (active) {
        glass.tinted(
            tint = colorScheme.primaryContainer,
            rim = colorScheme.primary,
            elevation = glass.regular.shadowElevation,
        )
    } else {
        glass.regular
    }
    LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth().testTag(LibraryTags.bookCard(book.id)),
        shape = RoundedCornerShape(LiquidGlassTokens.CardCorner),
        style = style,
        contentPadding = PaddingValues(20.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = book.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (active) LibraryBadge(text = "当前", prominent = true)
                LibraryBadge(text = bookBadgeLabel(book))
            }
            Text(
                text = statsLine(card),
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant,
            )
            LibraryProgressBar(
                progress = plan.progress,
                modifier = Modifier.testTag(LibraryTags.bookProgress(book.id)),
            )
            Text(
                text = "已学 ${plan.learnedCount} / ${book.total} · ${summary.progressPercent}%",
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurface,
            )
            Text(
                text = planLine(card),
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant,
            )
            if (book.isNotebook) {
                Text(
                    text = "加入生词后自动进入本词书，可像普通词书一样学习与复习",
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }
            if (book.total == 0) {
                Text(
                    text = "词书暂无单词，先加入生词或导入词书后再开始学习",
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LibraryButton(
                    label = "开始学习",
                    onClick = { onStartLearn(book.id) },
                    modifier = Modifier.weight(1f).testTag(LibraryTags.bookStartLearn(book.id)),
                    kind = LibraryButtonKind.PRIMARY,
                    enabled = !busy && book.total > 0,
                )
                LibraryButton(
                    label = "计划",
                    onClick = { onOpenPlan(book.id) },
                    modifier = Modifier.testTag(LibraryTags.bookOpenPlan(book.id)),
                    kind = LibraryButtonKind.SECONDARY,
                )
            }
            if (!active) {
                LibraryButton(
                    label = "设为当前词书",
                    onClick = { onSetActive(book.id) },
                    modifier = Modifier.fillMaxWidth().testTag(LibraryTags.bookSetActive(book.id)),
                    kind = LibraryButtonKind.SECONDARY,
                    enabled = !busy,
                )
            }
        }
    }
}

@Composable
private fun CustomEmptyCard(onOpenImport: () -> Unit) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(LiquidGlassTokens.PanelCorner),
        style = glass.regular,
        contentPadding = PaddingValues(20.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "还没有自定义词书",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colorScheme.onSurface,
            )
            Text(
                text = "支持 TXT / CSV / TSV 文件与粘贴导入，单书最多 ${ImportRules.MAX_WORDS} 个有效唯一词；不背单词生词本导出的 TXT 也可直接导入。",
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant,
            )
            LibraryButton(
                label = "导入词书",
                onClick = onOpenImport,
                modifier = Modifier.testTag(LibraryTags.BOOKS_IMPORT_EMPTY_BUTTON),
                kind = LibraryButtonKind.PRIMARY,
            )
        }
    }
}

private fun bookBadgeLabel(book: Book): String = when {
    book.isNotebook -> "生词本"
    book.source == BookSource.BBDC_EXPORT -> "不背迁移"
    book.source == BookSource.IMPORT -> "自定义"
    else -> "内置"
}

private fun statsLine(card: BookCardModel): String {
    val plan = card.plan
    val book = plan.book
    val base = "共 ${book.total} 词 · 已学 ${plan.learnedCount} · 已掌握 ${plan.masteredCount} · 剩余新词 ${plan.remainingNewCount}"
    val range = plan.unitRange ?: return base
    return "$base · 范围 ${range.start}–${range.endInclusive}（新词 ${plan.unitRangeNewCount}）"
}

private fun planLine(card: BookCardModel): String {
    val plan = card.plan
    val summary = card.summary
    val book = plan.book
    return when {
        book.total == 0 -> "暂无单词"
        plan.unitRangeNewCount == 0 -> "当前范围内新词已学完，可继续复习或调整单元范围"
        summary.estimatedDays != null -> "每日新词 ${summary.dailyNewTarget} · 预计 ${summary.estimatedDays} 天学完范围内新词"
        else -> "每日新词 ${summary.dailyNewTarget}"
    }
}
