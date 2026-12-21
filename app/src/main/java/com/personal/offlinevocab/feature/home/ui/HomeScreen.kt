package com.personal.offlinevocab.feature.home.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.feature.home.domain.HomePhase
import com.personal.offlinevocab.feature.home.domain.HomeUiState
import com.personal.offlinevocab.feature.home.domain.bookProgressText
import com.personal.offlinevocab.feature.home.domain.cursorLabel
import com.personal.offlinevocab.feature.home.domain.unitRangeLabel
import com.personal.offlinevocab.feature.library.ui.LibraryProgressBar
import com.personal.offlinevocab.feature.word.ui.NoticeBanner
import com.personal.offlinevocab.feature.word.ui.WordPillButton
import com.personal.offlinevocab.feature.word.ui.WordPillKind
import com.personal.offlinevocab.feature.word.ui.WordSection
import com.personal.offlinevocab.feature.word.ui.WordTopBar
import com.personal.offlinevocab.ui.components.EmptyState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/**
 * A14a 首页仪表盘路由入口（F2 + M6，A15 在 `Routes.HOME = "home"` 注册）。
 *
 * 页面不含根主题与页面根背景（由 A15 外层 `SettingsTheme + LiquidGlassBackground` 包裹），
 * 自带 `statusBarsPadding()` 与底部 28dp 留白；底部导航避让由 A15 外层 Scaffold 处理。
 *
 * 回调与 A15 路由映射建议：
 * - [onOpenLearn] → `Routes.LEARN`（点击继续/开始学习时，ViewModel 已先执行 A07
 *   `LearningEntryContract.prepareLearning(bookRepository, activeBookId)` 再回调本回调）；
 * - [onOpenReview] → `Routes.REVIEW`（全屏路由；dueReviewCount == 0 时按钮禁用并提示「今日暂无到期复习」）；
 * - [onOpenBooks] → `Routes.BOOKS`（无当前词书空态「去选书」与快捷入口「词书」）；
 * - [onOpenBookPlan] → `Routes.bookPlan(bookId)`（当前词书卡片「学习计划」）；
 * - [onOpenWordList] → `bookId?.let { Routes.wordListForBook(WordListMode.BROWSE, it) } ?:
 *   Routes.wordList(WordListMode.BROWSE, WordListScope.All)`（快捷入口「词表」）；
 * - [onOpenNotebook] → `Routes.NOTEBOOK`；[onOpenLookup] → `Routes.lookup()`；
 * - [onOpenSettings] → `Routes.SETTINGS`。
 *
 * @param studyRepository 学习仓库（只读 observeHomeOverview，用于首页全部统计数字）。
 * @param bookRepository 词书仓库（observeBooks / getNotebookBook / setActiveBook）。
 * @param onOpenLearn 进入学习页（A15 映射 `Routes.LEARN`）。
 * @param onOpenReview 进入复习页（A15 映射 `Routes.REVIEW`）。
 * @param onOpenBooks 进入选书页（A15 映射 `Routes.BOOKS`）。
 * @param modifier 根修饰符。
 * @param onOpenBookPlan 可选：打开当前词书学习计划（参数为当前词书 id）。
 * @param onOpenWordList 可选：打开词表（参数为当前词书 id，可能为 null）。
 * @param onOpenNotebook 可选：打开生词本。
 * @param onOpenLookup 可选：打开查词中心。
 * @param onOpenSettings 可选：打开设置。
 * @param clock 注入时钟（默认 [SystemAppClock]；用于顶栏本地日期文案）。
 * @param ioDispatcher 仓库访问调度器（默认 [Dispatchers.IO]；测试可注入）。
 */
@Composable
fun HomeRoute(
    studyRepository: StudyRepository,
    bookRepository: BookRepository,
    onOpenLearn: () -> Unit,
    onOpenReview: () -> Unit,
    onOpenBooks: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenBookPlan: ((Long) -> Unit)? = null,
    onOpenWordList: ((Long?) -> Unit)? = null,
    onOpenNotebook: (() -> Unit)? = null,
    onOpenLookup: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    clock: AppClock = SystemAppClock(),
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    val homeViewModel: HomeViewModel = viewModel(
        key = "feature_home",
        factory = viewModelFactory {
            initializer {
                HomeViewModel(
                    studyRepository = studyRepository,
                    bookRepository = bookRepository,
                    clock = clock,
                    ioDispatcher = ioDispatcher,
                )
            }
        },
    )
    val state by homeViewModel.state.collectAsStateWithLifecycle()
    HomeContent(
        state = state,
        onRetry = homeViewModel::onRetry,
        onOpenBooks = onOpenBooks,
        onStartLearning = { homeViewModel.onStartLearning(onOpenLearn) },
        onOpenReview = onOpenReview,
        onSetActiveBook = homeViewModel::onSetActiveBook,
        modifier = modifier,
        onOpenBookPlan = onOpenBookPlan,
        onOpenWordList = onOpenWordList,
        onOpenNotebook = onOpenNotebook,
        onOpenLookup = onOpenLookup,
        onOpenSettings = onOpenSettings,
    )
}

/**
 * 首页无状态内容（供测试、预览与复用）：按 [HomeUiState.phase] 渲染
 * LOADING / ERROR（重试）/ EMPTY（未选词书，引导去选书）/ CONTENT（当前词书进度、今日数字、主操作、
 * 切换当前词书、快捷入口）。不访问任何仓库；所有动作经回调交由调用方处理。
 */
@Composable
fun HomeContent(
    state: HomeUiState,
    onRetry: () -> Unit,
    onOpenBooks: () -> Unit,
    onStartLearning: () -> Unit,
    onOpenReview: () -> Unit,
    onSetActiveBook: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onOpenBookPlan: ((Long) -> Unit)? = null,
    onOpenWordList: ((Long?) -> Unit)? = null,
    onOpenNotebook: (() -> Unit)? = null,
    onOpenLookup: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag(HomeTags.SCREEN),
    ) {
        WordTopBar(
            title = "离线背单词",
            subtitle = state.dateLabel.takeIf { it.isNotBlank() },
        )
        when (state.phase) {
            HomePhase.LOADING -> HomeLoading()
            HomePhase.ERROR -> HomeError(message = state.errorMessage, onRetry = onRetry)
            HomePhase.EMPTY -> HomeEmpty(
                notice = state.notice,
                onOpenBooks = onOpenBooks,
                onOpenWordList = onOpenWordList,
                onOpenNotebook = onOpenNotebook,
                onOpenLookup = onOpenLookup,
                onOpenSettings = onOpenSettings,
            )
            HomePhase.CONTENT -> HomeDashboard(
                state = state,
                onOpenBooks = onOpenBooks,
                onStartLearning = onStartLearning,
                onOpenReview = onOpenReview,
                onSetActiveBook = onSetActiveBook,
                onOpenBookPlan = onOpenBookPlan,
                onOpenWordList = onOpenWordList,
                onOpenNotebook = onOpenNotebook,
                onOpenLookup = onOpenLookup,
                onOpenSettings = onOpenSettings,
            )
        }
    }
}

@Composable
private fun HomeLoading() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag(HomeTags.LOADING),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "正在加载首页…",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun HomeError(
    message: String?,
    onRetry: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .testTag(HomeTags.ERROR),
    ) {
        EmptyState(
            title = "首页加载失败",
            message = message?.takeIf { it.isNotBlank() } ?: "加载首页数据时出错，请稍后重试",
            actionLabel = "重试",
            onAction = onRetry,
        )
    }
}

@Composable
private fun HomeEmpty(
    notice: String?,
    onOpenBooks: () -> Unit,
    onOpenWordList: ((Long?) -> Unit)?,
    onOpenNotebook: (() -> Unit)?,
    onOpenLookup: (() -> Unit)?,
    onOpenSettings: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .testTag(HomeTags.EMPTY)
            .padding(horizontal = 16.dp)
            .padding(top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (!notice.isNullOrBlank()) {
            NoticeBanner(text = notice, tag = HomeTags.NOTICE)
        }
        EmptyState(
            title = "尚未选择词书",
            message = "去词书页选择一本词书，开始你的学习计划。",
            actionLabel = "去选书",
            onAction = onOpenBooks,
        )
        QuickEntriesSection(
            activeBookId = null,
            onOpenBooks = onOpenBooks,
            onOpenWordList = onOpenWordList,
            onOpenNotebook = onOpenNotebook,
            onOpenLookup = onOpenLookup,
            onOpenSettings = onOpenSettings,
        )
    }
}

@Composable
private fun HomeDashboard(
    state: HomeUiState,
    onOpenBooks: () -> Unit,
    onStartLearning: () -> Unit,
    onOpenReview: () -> Unit,
    onSetActiveBook: (Long) -> Unit,
    onOpenBookPlan: ((Long) -> Unit)?,
    onOpenWordList: ((Long?) -> Unit)?,
    onOpenNotebook: (() -> Unit)?,
    onOpenLookup: (() -> Unit)?,
    onOpenSettings: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .testTag(HomeTags.CONTENT)
            .padding(horizontal = 16.dp)
            .padding(top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (!state.notice.isNullOrBlank()) {
            NoticeBanner(text = state.notice, tag = HomeTags.NOTICE)
        }
        CurrentBookSection(state = state, onOpenBookPlan = onOpenBookPlan)
        TodayStatsSection(state = state)
        ActionsSection(
            state = state,
            onStartLearning = onStartLearning,
            onOpenReview = onOpenReview,
        )
        BookSwitchSection(state = state, onSetActiveBook = onSetActiveBook)
        QuickEntriesSection(
            activeBookId = state.activeBookId,
            onOpenBooks = onOpenBooks,
            onOpenWordList = onOpenWordList,
            onOpenNotebook = onOpenNotebook,
            onOpenLookup = onOpenLookup,
            onOpenSettings = onOpenSettings,
        )
    }
}

@Composable
private fun CurrentBookSection(
    state: HomeUiState,
    onOpenBookPlan: ((Long) -> Unit)?,
) {
    val colorScheme = MaterialTheme.colorScheme
    WordSection(title = "当前词书", tag = HomeTags.BOOK_SECTION) {
        Text(
            text = state.activeBookName ?: "未选择",
            modifier = Modifier.testTag(HomeTags.BOOK_NAME),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = colorScheme.onSurface,
        )
        LibraryProgressBar(
            progress = state.bookProgress,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(HomeTags.BOOK_PROGRESS_BAR),
        )
        HomeInfoRow(
            label = "词书进度",
            value = bookProgressText(state.bookLearned, state.bookTotal, state.bookProgressPercent),
            valueTag = HomeTags.BOOK_PROGRESS_TEXT,
        )
        HomeInfoRow(
            label = "本书已掌握",
            value = "${state.bookMastered} 词",
            valueTag = HomeTags.BOOK_MASTERED,
        )
        HomeInfoRow(
            label = "剩余新词",
            value = "${state.bookRemainingNew} 词",
            valueTag = HomeTags.BOOK_REMAINING,
        )
        if (state.bookUnitRange != null) {
            HomeInfoRow(
                label = "范围内待学新词",
                value = "${state.bookUnitRangeNewCount} 词",
                valueTag = HomeTags.BOOK_RANGE_NEW,
            )
        }
        HomeInfoRow(
            label = "当前单元",
            value = unitRangeLabel(state.bookUnitRange),
            valueTag = HomeTags.BOOK_UNIT_RANGE,
        )
        HomeInfoRow(
            label = "学习游标",
            value = cursorLabel(state.bookCursor),
            valueTag = HomeTags.BOOK_CURSOR,
        )
        val activeId = state.activeBookId
        if (onOpenBookPlan != null && activeId != null) {
            WordPillButton(
                label = "学习计划",
                onClick = { onOpenBookPlan(activeId) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(HomeTags.OPEN_BOOK_PLAN),
                kind = WordPillKind.SECONDARY,
                minHeight = 48,
            )
        }
    }
}

@Composable
private fun TodayStatsSection(state: HomeUiState) {
    WordSection(title = "今日学习", tag = HomeTags.STATS_SECTION) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HomeStatCell(
                label = "今日新学",
                value = "${state.todayNewLearned} / ${state.dailyNewTarget}",
                valueTag = HomeTags.STAT_TODAY_NEW,
                modifier = Modifier.weight(1f),
            )
            HomeStatCell(
                label = "今日可学新词",
                value = "${state.newWordsToLearnNow}",
                valueTag = HomeTags.STAT_NEW_AVAILABLE,
                modifier = Modifier.weight(1f),
            )
            HomeStatCell(
                label = "今日待复习",
                value = "${state.dueReviewCount}",
                valueTag = HomeTags.STAT_DUE_REVIEW,
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HomeStatCell(
                label = "今日已复习",
                value = "${state.todayReviewsDone}",
                valueTag = HomeTags.STAT_TODAY_REVIEWS,
                modifier = Modifier.weight(1f),
            )
            HomeStatCell(
                label = "已掌握（全部）",
                value = "${state.masteredCount}",
                valueTag = HomeTags.STAT_MASTERED,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun ActionsSection(
    state: HomeUiState,
    onStartLearning: () -> Unit,
    onOpenReview: () -> Unit,
) {
    val learning = state.learningEntry
    val review = state.reviewEntry
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(HomeTags.ACTIONS_SECTION),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        WordPillButton(
            label = learning.label,
            onClick = onStartLearning,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(HomeTags.START_LEARN),
            kind = WordPillKind.PRIMARY,
            enabled = learning.enabled && !state.learningBusy && state.switchingBookId == null,
            minHeight = 56,
        )
        Text(
            text = learning.hint,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(HomeTags.LEARN_HINT),
            style = MaterialTheme.typography.bodySmall,
            color = colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        WordPillButton(
            label = review.label,
            onClick = onOpenReview,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(HomeTags.OPEN_REVIEW),
            kind = WordPillKind.SECONDARY,
            enabled = review.enabled,
            minHeight = 52,
        )
        Text(
            text = review.hint,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(HomeTags.REVIEW_HINT),
            style = MaterialTheme.typography.bodySmall,
            color = colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun BookSwitchSection(
    state: HomeUiState,
    onSetActiveBook: (Long) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    WordSection(title = "切换当前词书", tag = HomeTags.BOOK_SWITCH_SECTION) {
        if (state.books.isEmpty()) {
            Text(
                text = "暂无可切换的词书",
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant,
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                state.books.forEach { book ->
                    val switching = state.switchingBookId
                    val enabled = switching == null || switching == book.bookId
                    HomeBookChip(
                        label = book.name,
                        selected = book.isActive,
                        onClick = { if (!book.isActive) onSetActiveBook(book.bookId) },
                        modifier = Modifier.testTag(HomeTags.bookChip(book.bookId)),
                        enabled = enabled,
                    )
                }
            }
            Text(
                text = "点击其他词书即可设为当前词书",
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
            )
        }
    }
}

private data class QuickEntry(
    val label: String,
    val tag: String,
    val onClick: () -> Unit,
)

@Composable
private fun QuickEntriesSection(
    activeBookId: Long?,
    onOpenBooks: () -> Unit,
    onOpenWordList: ((Long?) -> Unit)?,
    onOpenNotebook: (() -> Unit)?,
    onOpenLookup: (() -> Unit)?,
    onOpenSettings: (() -> Unit)?,
) {
    val entries = buildList {
        add(QuickEntry("词书", HomeTags.QUICK_BOOKS, onOpenBooks))
        if (onOpenWordList != null) {
            add(QuickEntry("词表", HomeTags.QUICK_WORD_LIST) { onOpenWordList(activeBookId) })
        }
        if (onOpenNotebook != null) {
            add(QuickEntry("生词本", HomeTags.QUICK_NOTEBOOK, onOpenNotebook))
        }
        if (onOpenLookup != null) {
            add(QuickEntry("查词", HomeTags.QUICK_LOOKUP, onOpenLookup))
        }
        if (onOpenSettings != null) {
            add(QuickEntry("设置", HomeTags.QUICK_SETTINGS, onOpenSettings))
        }
    }
    WordSection(title = "快捷入口", tag = HomeTags.QUICK_SECTION) {
        entries.chunked(2).forEach { rowEntries ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                rowEntries.forEach { entry ->
                    WordPillButton(
                        label = entry.label,
                        onClick = entry.onClick,
                        modifier = Modifier
                            .weight(1f)
                            .testTag(entry.tag),
                        kind = WordPillKind.SECONDARY,
                        minHeight = 48,
                    )
                }
                if (rowEntries.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}
