package com.personal.offlinevocab.feature.wordlist.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.personal.offlinevocab.core.audio.SpeechPlayer
import com.personal.offlinevocab.core.audio.SpeechPlayerEffect
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.RandomSource
import com.personal.offlinevocab.core.model.WordListMode
import com.personal.offlinevocab.core.model.WordListScope
import com.personal.offlinevocab.core.practice.SeededRandomSource
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.LookupRepository
import com.personal.offlinevocab.core.repository.NotebookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.feature.lookup.ui.LookupOverlayHost
import com.personal.offlinevocab.feature.word.ui.WordTopBar
import com.personal.offlinevocab.feature.wordlist.domain.ListenDelay
import com.personal.offlinevocab.feature.wordlist.domain.WordListRouteArgs
import com.personal.offlinevocab.feature.wordlist.domain.wordListScopeLabel
import com.personal.offlinevocab.ui.components.EmptyState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A13 词表四模式路由入口（F8；A15 在 `Routes.WORD_LIST_PATTERN = "wordlist/{mode}/{scope}"` 注册，
 * 用 [WordListRouteArgs.parseMode] / [WordListRouteArgs.parseScope] 解析 `Routes.ARG_MODE` / `Routes.ARG_SCOPE`，
 * 或直接调用 [WordListRouteFromArgs]）。
 *
 * ### 四模式共用同一份词表数据
 * - 四种模式的 ViewModel 都通过 [com.personal.offlinevocab.feature.wordlist.domain.WordListGateway] +
 *   [com.personal.offlinevocab.feature.wordlist.domain.WordListQueryFactory] 生成统一 `WordListQuery`
 *   访问 `WordRepository`（不直接访问 DAO / Room Entity、不拼 SQL）；同一 scope 下数据顺序与范围语义一致。
 * - BROWSE：分页浏览（拼写/音标/释义/英文释义开关/状态圆点/数量与进度）、查词复用 A11c
 *   [ClickableEnglishText] + [LookupOverlayHost]、标熟/恢复学习/生词本复用 A10 [com.personal.offlinevocab.feature.word.WordActions]；
 *   点击行回调 [onOpenWord] 打开详情。
 * - LISTEN：自动逐词朗读（`SpeechPlayer.status == READY` 门控、语速读设置）、间隔 2/4/6 秒可调并持久化、
 *   播放顺序（顺序/循环/随机）可切换、暂停/继续/上一词/下一词/停止、听音常亮（View.keepScreenOn）、
 *   TTS 不可用降级提示；离开组合/返回/销毁均 `stop()`，共享单例只 stop 不 release。
 * - FILTER：切换 WordFilter 与词书单元范围（整本/已配置单元范围），刷新数量与列表，只读不改学习状态。
 * - SPELL：逐词拼写练习，复用 A05 `SpellJudge` 与 A06 `SpellingField`，进度/下一词/结果统计/重来/随机顺序，
 *   不写学习状态与复习日志。
 *
 * 页面不含 `OfflineVocabTheme`（由 A15 的 `SettingsTheme + LiquidGlassBackground` 外层包裹）。
 *
 * @param mode 词表模式（来自路由 `mode` 参数）。
 * @param scope 词表范围（来自路由 `scope` 参数）。
 * @param onBack 返回上一页（A15 传入 `navController::popBackStack`）。
 * @param onOpenWord 查看单词详情（A15 传入 `{ navController.navigate(Routes.word(it)) }`）。
 * @param onSelectMode 可选：模式标签切换回调（A15 传入 `{ navController.navigate(Routes.wordList(it, scope)) }`）；
 *   为 null 时不显示模式标签栏。
 * @param onOpenDictionaries 可选：查词浮层内「词典管理」入口（A15 传入 `{ navController.navigate(Routes.LOOKUP_DICTS) }`）。
 * @param clock 注入时钟（默认 [SystemAppClock]；用于默认随机源种子与查词浮层时间文案）。
 * @param randomSource 注入随机源（听音随机播放/拼写随机顺序；为 null 时用 `SeededRandomSource(clock.now())`）。
 * @param ioDispatcher 仓库访问调度器（默认 [Dispatchers.IO]；测试可注入）。
 * @param listenDelay 听音间隔等待（默认协程 delay；测试可注入可控实现）。
 */
@Composable
fun WordListRoute(
    mode: WordListMode,
    scope: WordListScope,
    wordRepository: WordRepository,
    notebookRepository: NotebookRepository,
    studyRepository: StudyRepository,
    bookRepository: BookRepository,
    settingsRepository: SettingsRepository,
    lookupRepository: LookupRepository,
    speechPlayer: SpeechPlayer,
    onBack: () -> Unit,
    onOpenWord: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onSelectMode: ((WordListMode) -> Unit)? = null,
    onOpenDictionaries: () -> Unit = {},
    clock: AppClock = SystemAppClock(),
    randomSource: RandomSource? = null,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    listenDelay: ListenDelay = ListenDelay.Default,
) {
    val resolvedRandom = remember(randomSource) { randomSource ?: SeededRandomSource(clock.now()) }
    var bookName by remember(scope) { mutableStateOf<String?>(null) }
    LaunchedEffect(scope, bookRepository, ioDispatcher) {
        val bookScope = scope as? WordListScope.Book
        if (bookScope != null) {
            bookName = try {
                withContext(ioDispatcher) { bookRepository.getBook(bookScope.bookId)?.name }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
    }
    val scopeLabel = wordListScopeLabel(scope, bookName)

    // 共享单例 SpeechPlayer：ON_STOP / 离开组合只 stop 不 release（与 A08/A09/A10/A11 约定一致）。
    SpeechPlayerEffect(player = speechPlayer, releaseOnDispose = false)

    when (mode) {
        WordListMode.BROWSE -> {
            val browseViewModel: BrowseViewModel = viewModel(
                key = "feature_wordlist_browse_${scope.routeValue()}",
                factory = viewModelFactory {
                    initializer {
                        BrowseViewModel(
                            scope = scope,
                            wordRepository = wordRepository,
                            notebookRepository = notebookRepository,
                            studyRepository = studyRepository,
                            settingsRepository = settingsRepository,
                            ioDispatcher = ioDispatcher,
                        )
                    }
                },
            )
            val state by browseViewModel.state.collectAsStateWithLifecycle()
            var lookupQuery by remember(scope) { mutableStateOf<String?>(null) }
            BackHandler(onBack = onBack)
            BrowseContent(
                state = state,
                scopeLabel = scopeLabel,
                onBack = onBack,
                onRetry = browseViewModel::onRetry,
                onLoadMore = browseViewModel::onLoadMore,
                onOpenWord = onOpenWord,
                onLookupWord = { word -> lookupQuery = word },
                onMarkMastered = browseViewModel::onMarkMastered,
                onResumeLearning = browseViewModel::onResumeLearning,
                onToggleNotebook = browseViewModel::onToggleNotebook,
                modifier = modifier,
                onSelectMode = onSelectMode,
            )
            LookupOverlayHost(
                visible = lookupQuery != null,
                initialQuery = lookupQuery,
                wordRepository = wordRepository,
                lookupRepository = lookupRepository,
                notebookRepository = notebookRepository,
                studyRepository = studyRepository,
                settingsRepository = settingsRepository,
                speechPlayer = speechPlayer,
                onDismiss = { lookupQuery = null },
                onOpenDictionaries = onOpenDictionaries,
                onOpenWord = onOpenWord,
                clock = clock,
            )
        }
        WordListMode.FILTER -> {
            val filterViewModel: FilterViewModel = viewModel(
                key = "feature_wordlist_filter_${scope.routeValue()}",
                factory = viewModelFactory {
                    initializer {
                        FilterViewModel(
                            scope = scope,
                            wordRepository = wordRepository,
                            bookRepository = bookRepository,
                            settingsRepository = settingsRepository,
                            ioDispatcher = ioDispatcher,
                        )
                    }
                },
            )
            val state by filterViewModel.state.collectAsStateWithLifecycle()
            BackHandler(onBack = onBack)
            FilterContent(
                state = state,
                scopeLabel = scopeLabel,
                onBack = onBack,
                onFilterChange = filterViewModel::onFilterChange,
                onUnitRangeToggle = filterViewModel::onUnitRangeToggle,
                onLoadMore = filterViewModel::onLoadMore,
                onRetry = filterViewModel::onRetry,
                onOpenWord = onOpenWord,
                modifier = modifier,
                onSelectMode = onSelectMode,
            )
        }
        WordListMode.LISTEN -> {
            val listenViewModel: ListenViewModel = viewModel(
                key = "feature_wordlist_listen_${scope.routeValue()}",
                factory = viewModelFactory {
                    initializer {
                        ListenViewModel(
                            scope = scope,
                            wordRepository = wordRepository,
                            settingsRepository = settingsRepository,
                            speechPlayer = speechPlayer,
                            clock = clock,
                            randomSource = resolvedRandom,
                            ioDispatcher = ioDispatcher,
                            listenDelay = listenDelay,
                        )
                    }
                },
            )
            val state by listenViewModel.state.collectAsStateWithLifecycle()
            val exitListen: () -> Unit = {
                listenViewModel.onLeave()
                onBack()
            }
            BackHandler { exitListen() }
            // 离开组合（切换路由/被覆盖/测试移除组合）时立即取消等待并停止朗读，即使 ViewModel 尚未被清理。
            DisposableEffect(listenViewModel) {
                onDispose { listenViewModel.onLeave() }
            }
            OnLifecycleStopEffect(onStop = listenViewModel::onPauseFromBackground)
            ListenContent(
                state = state,
                scopeLabel = scopeLabel,
                onBack = exitListen,
                onPlayPause = listenViewModel::onTogglePlayPause,
                onPrevious = listenViewModel::onPrevious,
                onNext = listenViewModel::onNext,
                onStop = listenViewModel::onStop,
                onReplay = listenViewModel::onReplayCurrent,
                onIntervalChange = listenViewModel::onIntervalChange,
                onOrderChange = listenViewModel::onPlayOrderChange,
                onKeepScreenOnChange = listenViewModel::onKeepScreenOnChange,
                onRetry = listenViewModel::onRetry,
                modifier = modifier,
                onSelectMode = onSelectMode,
            )
        }
        WordListMode.SPELL -> {
            val spellViewModel: SpellViewModel = viewModel(
                key = "feature_wordlist_spell_${scope.routeValue()}",
                factory = viewModelFactory {
                    initializer {
                        SpellViewModel(
                            scope = scope,
                            wordRepository = wordRepository,
                            clock = clock,
                            randomSource = resolvedRandom,
                            ioDispatcher = ioDispatcher,
                        )
                    }
                },
            )
            val state by spellViewModel.state.collectAsStateWithLifecycle()
            BackHandler(onBack = onBack)
            SpellContent(
                state = state,
                scopeLabel = scopeLabel,
                onBack = onBack,
                onInputChange = spellViewModel::onInputChange,
                onSubmit = spellViewModel::onSubmit,
                onNext = spellViewModel::onNext,
                onRestart = spellViewModel::onRestart,
                onToggleRandomOrder = spellViewModel::onToggleRandomOrder,
                onRetry = spellViewModel::onRetry,
                modifier = modifier,
                onSelectMode = onSelectMode,
            )
        }
    }
}

/**
 * A13 路由参数入口：直接接收 NavHost 的 `mode` / `scope` 原始字符串，经 [WordListRouteArgs]
 * （即 [com.personal.offlinevocab.ui.nav.Routes.parseWordListMode] / `parseWordListScope`）解析后渲染
 * [WordListRoute]；参数非法时显示稳定空态「无效的词表链接」并可返回。
 */
@Composable
fun WordListRouteFromArgs(
    modeArg: String?,
    scopeArg: String?,
    wordRepository: WordRepository,
    notebookRepository: NotebookRepository,
    studyRepository: StudyRepository,
    bookRepository: BookRepository,
    settingsRepository: SettingsRepository,
    lookupRepository: LookupRepository,
    speechPlayer: SpeechPlayer,
    onBack: () -> Unit,
    onOpenWord: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onSelectMode: ((WordListMode) -> Unit)? = null,
    onOpenDictionaries: () -> Unit = {},
    clock: AppClock = SystemAppClock(),
    randomSource: RandomSource? = null,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    listenDelay: ListenDelay = ListenDelay.Default,
) {
    val mode = WordListRouteArgs.parseMode(modeArg)
    val scope = WordListRouteArgs.parseScope(scopeArg)
    if (mode == null || scope == null) {
        BackHandler(onBack = onBack)
        Column(
            modifier = modifier
                .fillMaxSize()
                .statusBarsPadding()
                .testTag(WordListTags.SCREEN),
        ) {
            WordTopBar(
                title = "词表",
                onBack = onBack,
                backTestTag = WordListTags.BACK,
            )
            EmptyState(
                title = "无效的词表链接",
                message = "无法识别词表模式或范围参数，请返回重试。",
                actionLabel = "返回",
                onAction = onBack,
                modifier = Modifier
                    .padding(16.dp)
                    .testTag(WordListTags.INVALID_ROUTE),
            )
        }
        return
    }
    WordListRoute(
        mode = mode,
        scope = scope,
        wordRepository = wordRepository,
        notebookRepository = notebookRepository,
        studyRepository = studyRepository,
        bookRepository = bookRepository,
        settingsRepository = settingsRepository,
        lookupRepository = lookupRepository,
        speechPlayer = speechPlayer,
        onBack = onBack,
        onOpenWord = onOpenWord,
        modifier = modifier,
        onSelectMode = onSelectMode,
        onOpenDictionaries = onOpenDictionaries,
        clock = clock,
        randomSource = randomSource,
        ioDispatcher = ioDispatcher,
        listenDelay = listenDelay,
    )
}

/** 前台切后台（ON_STOP）时回调 [onStop]，供听音页暂停并停止朗读。 */
@Composable
private fun OnLifecycleStopEffect(onStop: () -> Unit) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnStop by rememberUpdatedState(onStop)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) currentOnStop()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}
