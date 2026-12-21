package com.personal.offlinevocab.ui.nav

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.personal.offlinevocab.core.importer.DictImportProgress
import com.personal.offlinevocab.core.model.WordListMode
import com.personal.offlinevocab.core.model.WordListScope
import com.personal.offlinevocab.di.AppContainer
import com.personal.offlinevocab.di.DictionaryBootstrapState
import com.personal.offlinevocab.feature.home.ui.HomeRoute
import com.personal.offlinevocab.feature.learn.ui.LearnRoute
import com.personal.offlinevocab.feature.library.RoutesLibraryNavigator
import com.personal.offlinevocab.feature.library.ui.LibraryProgressBar
import com.personal.offlinevocab.feature.library.ui.books.BooksRoute
import com.personal.offlinevocab.feature.library.ui.importer.BookImportRoute
import com.personal.offlinevocab.feature.library.ui.plan.BookPlanRoute
import com.personal.offlinevocab.feature.lookup.ui.DictionaryManagementRoute
import com.personal.offlinevocab.feature.lookup.ui.LookupRoute
import com.personal.offlinevocab.feature.review.ui.ReviewRoute
import com.personal.offlinevocab.feature.settings.ui.AboutRoute
import com.personal.offlinevocab.feature.settings.ui.SettingsRoute
import com.personal.offlinevocab.feature.word.ui.NotebookRoute
import com.personal.offlinevocab.feature.word.ui.NotesRoute
import com.personal.offlinevocab.feature.word.ui.WordDetailRoute
import com.personal.offlinevocab.feature.word.ui.WordPillButton
import com.personal.offlinevocab.feature.wordlist.domain.WordListRouteArgs
import com.personal.offlinevocab.feature.wordlist.ui.WordListRouteFromArgs
import com.personal.offlinevocab.ui.components.LiquidGlassBackground
import com.personal.offlinevocab.ui.components.LiquidGlassSurface
import com.personal.offlinevocab.ui.theme.LiquidGlassTokens
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass
import com.personal.offlinevocab.ui.theme.SettingsTheme

/** A15 根界面/底部导航/首启词典导入门卫的语义测试标签（集成回归测试用）。 */
object AppRootTags {
    const val ROOT = "app_root"
    const val BOTTOM_BAR = "app_bottom_bar"
    const val TAB_HOME = "app_tab_home"
    const val TAB_BOOKS = "app_tab_books"
    const val TAB_NOTEBOOK = "app_tab_notebook"
    const val TAB_SETTINGS = "app_tab_settings"
    const val DICT_LOADING = "app_dict_loading"
    const val DICT_PROGRESS = "app_dict_progress"
    const val DICT_FAILED = "app_dict_failed"
    const val DICT_FAILED_MESSAGE = "app_dict_failed_message"
    const val DICT_RETRY = "app_dict_retry"
}

/** 底部导航的四个一级入口（学习/复习为全屏路由，不在此列）。 */
enum class BottomTab(val route: String, val label: String, val tag: String) {
    HOME(Routes.HOME, "首页", AppRootTags.TAB_HOME),
    BOOKS(Routes.BOOKS, "词书", AppRootTags.TAB_BOOKS),
    NOTEBOOK(Routes.NOTEBOOK, "生词本", AppRootTags.TAB_NOTEBOOK),
    SETTINGS(Routes.SETTINGS, "设置", AppRootTags.TAB_SETTINGS),
}

/** 隐藏底部导航的全屏路由（A01：学习与复习为全屏路由）。 */
internal val FULL_SCREEN_ROUTES: Set<String> = setOf(Routes.LEARN, Routes.REVIEW)

/**
 * 应用根界面（MainActivity 与集成测试共用）：
 * `SettingsTheme(settingsRepository) → LiquidGlassBackground → Scaffold(bottomBar) → NavHost`。
 *
 * - 页面根透明并自带 `statusBarsPadding()`，本层不再包裹不透明 Surface；
 * - 底部导航仅含 首页/词书/生词本/设置，学习/复习全屏隐藏底栏；
 * - `Scaffold.contentWindowInsets = WindowInsets(0,0,0,0)`：顶栏系统栏由各页面 `statusBarsPadding()` 处理，
 *   底栏自身带 `navigationBarsPadding()`，`innerPadding` 只反映底栏高度，避免双重顶部留白；
 * - 首启词典导入未就绪时显示「正在初始化词库」进度/失败重试页，就绪后才挂载 NavHost（避免误判空数据）。
 */
@Composable
fun AppRoot(
    container: AppContainer,
    modifier: Modifier = Modifier,
) {
    SettingsTheme(repository = container.settingsRepository) {
        AppRootContent(container = container, modifier = modifier)
    }
}

/** 根界面的主题内层（测试可自行包裹 [SettingsTheme] + 探针以验证主题/字号/字体实时生效）。 */
@Composable
internal fun AppRootContent(
    container: AppContainer,
    modifier: Modifier = Modifier,
) {
    // 全局语速同步：设置中的 speechRate 始终同步到进程级共享 SpeechPlayer（各页面内部也会同步，二者一致）。
    LaunchedEffect(container) {
        container.settingsRepository.observeSettings().collect { settings ->
            container.speechPlayer.setRate(settings.speechRate)
        }
    }
    LiquidGlassBackground(modifier = modifier.fillMaxSize()) {
        val bootstrapState by container.dictionaryBootstrap.state.collectAsStateWithLifecycle()
        when (val boot = bootstrapState) {
            is DictionaryBootstrapState.Preparing -> DictionaryPreparingScreen(boot.progress)
            is DictionaryBootstrapState.Failed -> DictionaryFailedScreen(
                message = boot.message,
                onRetry = container.dictionaryBootstrap::retry,
            )
            DictionaryBootstrapState.Ready -> AppNavigation(container)
        }
    }
}

/** 当前路由对应的底部导航选中项（二级页面高亮其所属 tab；词表/详情/查词等中性页面无选中项）。 */
internal fun tabForRoute(route: String?): BottomTab? = when (route) {
    Routes.HOME -> BottomTab.HOME
    Routes.BOOKS, Routes.BOOK_IMPORT, Routes.BOOK_PLAN_PATTERN, Routes.BOOK_DETAIL_PATTERN -> BottomTab.BOOKS
    Routes.NOTEBOOK, Routes.NOTES -> BottomTab.NOTEBOOK
    Routes.SETTINGS, Routes.ABOUT -> BottomTab.SETTINGS
    else -> null
}

@Composable
private fun AppNavigation(container: AppContainer) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute !in FULL_SCREEN_ROUTES
    val libraryNavigator = remember(navController) {
        RoutesLibraryNavigator(
            navigate = { route -> navController.navigate(route) },
            popBackStack = { navController.popBackStack() },
        )
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .testTag(AppRootTags.ROOT),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                AppBottomBar(
                    selectedTab = tabForRoute(currentRoute),
                    onSelect = { tab -> navigateToTab(navController, tab) },
                )
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier.padding(innerPadding),
        ) {
            // 未实现引导页（A15 不伪造）：若历史状态/外部入口落到 onboarding，直接进入首页。
            composable(Routes.ONBOARDING) {
                LaunchedEffect(Unit) {
                    navController.navigate(Routes.HOME) {
                        popUpTo(Routes.ONBOARDING) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            }

            composable(Routes.HOME) {
                HomeRoute(
                    studyRepository = container.studyRepository,
                    bookRepository = container.bookRepository,
                    onOpenLearn = { navController.navigate(Routes.LEARN) },
                    onOpenReview = { navController.navigate(Routes.REVIEW) },
                    onOpenBooks = { navController.navigate(Routes.BOOKS) { launchSingleTop = true } },
                    onOpenBookPlan = { bookId -> navController.navigate(Routes.bookPlan(bookId)) },
                    onOpenWordList = { bookId ->
                        if (bookId != null) {
                            navController.navigate(Routes.wordListForBook(WordListMode.BROWSE, bookId))
                        } else {
                            navController.navigate(Routes.wordList(WordListMode.BROWSE, WordListScope.All))
                        }
                    },
                    onOpenNotebook = { navController.navigate(Routes.NOTEBOOK) { launchSingleTop = true } },
                    onOpenLookup = { navController.navigate(Routes.lookup()) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) { launchSingleTop = true } },
                    clock = container.clock,
                )
            }

            composable(Routes.LEARN) {
                LearnRoute(
                    bookRepository = container.bookRepository,
                    studyRepository = container.studyRepository,
                    settingsRepository = container.settingsRepository,
                    speechPlayer = container.speechPlayer,
                    onExit = { navController.popBackStack() },
                    onOpenBooks = { navController.navigate(Routes.BOOKS) { launchSingleTop = true } },
                    clock = container.clock,
                )
            }

            composable(Routes.REVIEW) {
                ReviewRoute(
                    bookRepository = container.bookRepository,
                    studyRepository = container.studyRepository,
                    settingsRepository = container.settingsRepository,
                    speechPlayer = container.speechPlayer,
                    onExit = { navController.popBackStack() },
                    clock = container.clock,
                    wordRepository = container.wordRepository,
                )
            }

            composable(Routes.BOOKS) {
                BooksRoute(
                    bookRepository = container.bookRepository,
                    settingsRepository = container.settingsRepository,
                    navigator = libraryNavigator,
                )
            }

            composable(
                route = Routes.BOOK_PLAN_PATTERN,
                arguments = listOf(navArgument(Routes.ARG_BOOK_ID) { type = NavType.LongType }),
            ) { entry ->
                val bookId = entry.arguments?.getLong(Routes.ARG_BOOK_ID)
                if (bookId != null) {
                    BookPlanRoute(
                        bookId = bookId,
                        bookRepository = container.bookRepository,
                        studyRepository = container.studyRepository,
                        settingsRepository = container.settingsRepository,
                        navigator = libraryNavigator,
                    )
                } else {
                    LaunchedEffect(Unit) { navController.popBackStack() }
                }
            }

            composable(Routes.BOOK_IMPORT) {
                BookImportRoute(
                    bookRepository = container.bookRepository,
                    navigator = libraryNavigator,
                )
            }

            // 词书详情页尚无实现（A07 报告）：词书卡片/计划入口统一指向 Routes.bookPlan(bookId)，
            // 因此不注册 Routes.BOOK_DETAIL_PATTERN（避免与 books/import 的路由匹配歧义）。
            composable(
                route = Routes.WORD_PATTERN,
                arguments = listOf(navArgument(Routes.ARG_WORD_ID) { type = NavType.LongType }),
            ) { entry ->
                val wordId = entry.arguments?.getLong(Routes.ARG_WORD_ID)
                if (wordId != null) {
                    WordDetailRoute(
                        wordId = wordId,
                        wordRepository = container.wordRepository,
                        notebookRepository = container.notebookRepository,
                        studyRepository = container.studyRepository,
                        bookRepository = container.bookRepository,
                        settingsRepository = container.settingsRepository,
                        speechPlayer = container.speechPlayer,
                        onBack = { navController.popBackStack() },
                        clock = container.clock,
                        onOpenWord = { id -> navController.navigate(Routes.word(id)) { launchSingleTop = true } },
                    )
                } else {
                    LaunchedEffect(Unit) { navController.popBackStack() }
                }
            }

            composable(Routes.NOTEBOOK) {
                NotebookRoute(
                    notebookRepository = container.notebookRepository,
                    studyRepository = container.studyRepository,
                    onOpenWord = { id -> navController.navigate(Routes.word(id)) { launchSingleTop = true } },
                    onOpenNotes = { navController.navigate(Routes.NOTES) },
                    clock = container.clock,
                )
            }

            composable(Routes.NOTES) {
                NotesRoute(
                    notebookRepository = container.notebookRepository,
                    studyRepository = container.studyRepository,
                    onOpenWord = { id -> navController.navigate(Routes.word(id)) { launchSingleTop = true } },
                    onBack = { navController.popBackStack() },
                    clock = container.clock,
                )
            }

            composable(
                route = Routes.WORD_LIST_PATTERN,
                arguments = listOf(
                    navArgument(Routes.ARG_MODE) { type = NavType.StringType },
                    navArgument(Routes.ARG_SCOPE) { type = NavType.StringType },
                ),
            ) { entry ->
                val modeRaw = entry.arguments?.getString(Routes.ARG_MODE)
                val scopeRaw = entry.arguments?.getString(Routes.ARG_SCOPE)
                WordListRouteFromArgs(
                    modeArg = modeRaw,
                    scopeArg = scopeRaw,
                    wordRepository = container.wordRepository,
                    notebookRepository = container.notebookRepository,
                    studyRepository = container.studyRepository,
                    bookRepository = container.bookRepository,
                    settingsRepository = container.settingsRepository,
                    lookupRepository = container.lookupRepository,
                    speechPlayer = container.speechPlayer,
                    onBack = { navController.popBackStack() },
                    onOpenWord = { id -> navController.navigate(Routes.word(id)) { launchSingleTop = true } },
                    onSelectMode = { newMode ->
                        val scope = WordListRouteArgs.parseScope(scopeRaw)
                        if (scope != null) {
                            navController.navigate(Routes.wordList(newMode, scope)) { launchSingleTop = true }
                        }
                    },
                    onOpenDictionaries = { navController.navigate(Routes.LOOKUP_DICTS) },
                    clock = container.clock,
                )
            }

            composable(
                route = Routes.LOOKUP_PATTERN,
                arguments = listOf(
                    navArgument(Routes.ARG_QUERY) {
                        type = NavType.StringType
                        defaultValue = ""
                    },
                ),
            ) { entry ->
                val initialQuery = Routes.decodeQuery(entry.arguments?.getString(Routes.ARG_QUERY))
                LookupRoute(
                    wordRepository = container.wordRepository,
                    lookupRepository = container.lookupRepository,
                    notebookRepository = container.notebookRepository,
                    studyRepository = container.studyRepository,
                    settingsRepository = container.settingsRepository,
                    speechPlayer = container.speechPlayer,
                    onBack = { navController.popBackStack() },
                    onOpenDictionaries = { navController.navigate(Routes.LOOKUP_DICTS) },
                    onOpenWord = { id -> navController.navigate(Routes.word(id)) { launchSingleTop = true } },
                    initialQuery = initialQuery.ifBlank { null },
                    clock = container.clock,
                    onlineLookupDependencies = container.onlineLookupDependencies,
                )
            }

            composable(Routes.LOOKUP_DICTS) {
                DictionaryManagementRoute(
                    service = container.extensionImportService,
                    onBack = { navController.popBackStack() },
                    clock = container.clock,
                )
            }

            composable(Routes.SETTINGS) {
                SettingsRoute(
                    settingsRepository = container.settingsRepository,
                    backupService = container.backupService,
                    onOpenAbout = { navController.navigate(Routes.ABOUT) { launchSingleTop = true } },
                    onBack = null,
                    lookupRepository = container.lookupRepository,
                    clock = container.clock,
                )
            }

            composable(Routes.ABOUT) {
                AboutRoute(onBack = { navController.popBackStack() })
            }
        }
    }
}

/**
 * 底部 tab 切换（A15 真机回归修正）：
 * 不使用 `saveState/restoreState`——在 Navigation 2.10.2 中，从首页进入二级页（如词表）后
 * 点「首页」tab 时，`popUpTo(start){saveState=true}` 保存的二级页回退栈会被 `restoreState=true`
 * 恢复到首页目的地，导致点「首页」仍停留在词表（已在 iQOO 13 实测复现）。
 * 这里统一 `popUpTo(起始页 HOME)` 清理二级页后再导航到目标 tab，并用 `launchSingleTop` 去重；
 * 重复点击当前 tab 直接忽略；点击所属 tab 的二级页（如关于/笔记）会回到该 tab 根页面。
 */
private fun navigateToTab(navController: NavHostController, tab: BottomTab) {
    val currentRoute = navController.currentBackStackEntry?.destination?.route
    if (currentRoute == tab.route) return
    navController.navigate(tab.route) {
        popUpTo(navController.graph.findStartDestination().id) {
            inclusive = false
        }
        launchSingleTop = true
    }
}

@Composable
private fun AppBottomBar(
    selectedTab: BottomTab?,
    onSelect: (BottomTab) -> Unit,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag(AppRootTags.BOTTOM_BAR),
    ) {
        LiquidGlassSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(LiquidGlassTokens.PanelCorner),
            style = glass.regular,
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BottomTab.entries.forEach { tab ->
                    val isSelected = tab == selectedTab
                    LiquidGlassSurface(
                        onClick = { onSelect(tab) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag(tab.tag)
                            .semantics {
                                selected = isSelected
                                contentDescription = tab.label
                            },
                        shape = RoundedCornerShape(percent = LiquidGlassTokens.CAPSULE_PERCENT),
                        style = if (isSelected) glass.prominent else glass.thin,
                        role = Role.Tab,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (isSelected) colorScheme.onPrimary else colorScheme.onSurface,
                            maxLines = 1,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DictionaryPreparingScreen(progress: DictImportProgress?) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp)
            .testTag(AppRootTags.DICT_LOADING),
        contentAlignment = Alignment.Center,
    ) {
        LiquidGlassSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(LiquidGlassTokens.CardCorner),
            style = LocalLiquidGlass.current.regular,
            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 26.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "正在初始化词库",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val fraction = progress?.fraction ?: 0f
                LibraryProgressBar(
                    progress = fraction,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("app_dict_progress_bar"),
                )
                Text(
                    text = dictionaryProgressText(progress),
                    modifier = Modifier.testTag(AppRootTags.DICT_PROGRESS),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "首次启动需要导入内置词典，全程离线进行；导入完成后自动进入首页。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun DictionaryFailedScreen(
    message: String,
    onRetry: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp)
            .testTag(AppRootTags.DICT_FAILED),
        contentAlignment = Alignment.Center,
    ) {
        LiquidGlassSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(LiquidGlassTokens.CardCorner),
            style = LocalLiquidGlass.current.regular,
            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 26.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "词库初始化失败",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = message.ifBlank { "请检查存储空间后重试。" },
                    modifier = Modifier.testTag(AppRootTags.DICT_FAILED_MESSAGE),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "已回滚本次导入，不会影响已有数据；点击重试将重新导入内置词典。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                WordPillButton(
                    label = "重试",
                    onClick = onRetry,
                    modifier = Modifier.testTag(AppRootTags.DICT_RETRY),
                )
            }
        }
    }
}

internal fun dictionaryTableLabel(table: String): String = when (table) {
    "word" -> "单词"
    "word_form" -> "词形"
    "book" -> "词书"
    "book_word" -> "词书词表"
    "word_root" -> "词根"
    "word_root_rel" -> "词根关联"
    else -> table
}

internal fun dictionaryProgressText(progress: DictImportProgress?): String {
    if (progress == null) return "正在准备…"
    val percent = (progress.fraction * 100f + 0.5f).toInt().coerceIn(0, 100)
    return "正在导入${dictionaryTableLabel(progress.table)} $percent%（${progress.importedRows}/${progress.totalRows}）"
}
