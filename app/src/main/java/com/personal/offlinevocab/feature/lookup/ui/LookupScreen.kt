package com.personal.offlinevocab.feature.lookup.ui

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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.personal.offlinevocab.core.audio.SpeechPlayer
import com.personal.offlinevocab.core.audio.SpeechPlayerEffect
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.repository.LookupRepository
import com.personal.offlinevocab.core.repository.NotebookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.feature.lookup.domain.RenderedDefinition
import com.personal.offlinevocab.feature.lookup.online.OnlineLookupDependencies
import com.personal.offlinevocab.feature.lookup.online.OnlineLookupHost
import com.personal.offlinevocab.feature.word.relationLabel
import com.personal.offlinevocab.feature.word.ui.NoteEditor
import com.personal.offlinevocab.feature.word.ui.NoticeBanner
import com.personal.offlinevocab.feature.word.ui.WordPillButton
import com.personal.offlinevocab.feature.word.ui.WordPillKind
import com.personal.offlinevocab.feature.word.ui.WordSection
import com.personal.offlinevocab.feature.word.ui.WordTextField
import com.personal.offlinevocab.feature.word.ui.WordTopBar
import com.personal.offlinevocab.ui.components.EmptyState
import com.personal.offlinevocab.ui.components.LiquidGlassSurface
import com.personal.offlinevocab.ui.components.MeaningList
import com.personal.offlinevocab.ui.components.SpeakerButton
import com.personal.offlinevocab.ui.components.formatPhonetic
import com.personal.offlinevocab.ui.theme.LiquidGlassTokens
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass

/**
 * A11b 本地查词中心路由入口（A15 在 `Routes.LOOKUP_PATTERN = "lookup?q={query}"` 注册，
 * 解析 `Routes.decodeQuery(entry.arguments?.getString(Routes.ARG_QUERY))` 后作为 [initialQuery] 传入；
 * A11c 跨 App 文本处理也走同一入口）。
 *
 * - 查询：本地离线编排（ECDICT 精确 → 词形还原 → 已启用扩展词典 → 无命中建议）；不联网、不申请权限；
 * - 结果卡片按「词典卡片」展示并标注来源；支持收藏、加入/移出生词本、写笔记、发音、查看详情回调；
 * - 历史/收藏：查看、点击重查、删除/清空（清空二次确认）、收藏切换/取消；
 * - 页面根背景与主题由 A15 的 `SettingsTheme + LiquidGlassBackground` 包裹（本页不含 OfflineVocabTheme）；
 * - SpeechPlayer 共享单例：根部 [SpeechPlayerEffect] 传 `releaseOnDispose = false`，离开/返回只 stop 不 release。
 *
 * @param onBack 返回上一页（A15 传入 `navController::popBackStack`）。
 * @param onOpenDictionaries 进入词典管理页（A15 传入 `{ navController.navigate(Routes.LOOKUP_DICTS) }`）。
 * @param onOpenWord 可选：点击结果卡片「查看详情」打开单词详情（A15 传入 `{ navController.navigate(Routes.word(it)) }`）。
 * @param initialQuery 来自路由 `q` 参数的初始查询（非空时自动查询；A11c 跨 App 划词入口复用）。
 * @param clock 默认系统时钟；测试注入固定时钟（历史/收藏时间文案的时区与“今天/昨天”判断）。
 * @param onlineLookupDependencies A12 在线查词依赖（A15 传入 `AppContainer.onlineLookupDependencies`）；
 *   为 null 时页面与 A11b 完全一致（不渲染在线区域）。默认禁用数据源时即使传入也不显示在线入口。
 */
@Composable
fun LookupRoute(
    wordRepository: WordRepository,
    lookupRepository: LookupRepository,
    notebookRepository: NotebookRepository,
    studyRepository: StudyRepository,
    settingsRepository: SettingsRepository,
    speechPlayer: SpeechPlayer,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenDictionaries: () -> Unit = {},
    onOpenWord: ((Long) -> Unit)? = null,
    initialQuery: String? = null,
    clock: AppClock = SystemAppClock(),
    onlineLookupDependencies: OnlineLookupDependencies? = null,
) {
    val viewModel: LookupViewModel = viewModel(
        key = "feature_lookup_screen_${initialQuery.orEmpty()}",
        factory = viewModelFactory {
            initializer {
                LookupViewModel(
                    wordRepository = wordRepository,
                    lookupRepository = lookupRepository,
                    notebookRepository = notebookRepository,
                    studyRepository = studyRepository,
                    settingsRepository = settingsRepository,
                    speechPlayer = speechPlayer,
                    clock = clock,
                    initialQuery = initialQuery,
                )
            }
        },
    )
    // 共享单例 SpeechPlayer：只 stop 不 release（与 A08/A09/A10 约定一致）。
    SpeechPlayerEffect(player = speechPlayer, releaseOnDispose = false)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val onlineDeps = onlineLookupDependencies
    val onlineSection: (@Composable () -> Unit)? = if (onlineDeps != null) {
        {
            OnlineLookupHost(
                localState = state,
                lookupRepository = lookupRepository,
                settingsRepository = settingsRepository,
                dataSource = onlineDeps.dataSource,
                networkStatusProvider = onlineDeps.networkStatusProvider,
                clock = clock,
                viewModelKey = "feature_lookup_online_${initialQuery.orEmpty()}",
            )
        }
    } else {
        null
    }
    LookupContent(
        state = state,
        onBack = {
            viewModel.onLeave()
            onBack()
        },
        onOpenDictionaries = onOpenDictionaries,
        onOpenWord = onOpenWord,
        onQueryChange = viewModel::onQueryChange,
        onSearch = viewModel::onSearch,
        onQueryClick = viewModel::onQueryClick,
        onToggleFavorite = viewModel::onToggleFavorite,
        onToggleNotebook = viewModel::onToggleNotebook,
        onOpenNoteEditor = viewModel::onOpenNoteEditor,
        onNoteDraftChange = viewModel::onNoteDraftChange,
        onCancelNoteEditor = viewModel::onCancelNoteEditor,
        onSaveNote = viewModel::onSaveNote,
        onSpeak = viewModel::onSpeak,
        onHistoryDelete = viewModel::onDeleteHistory,
        onRequestClearHistory = viewModel::onRequestClearHistory,
        onCancelClearHistory = viewModel::onCancelClearHistory,
        onConfirmClearHistory = viewModel::onConfirmClearHistory,
        onFavoriteRemove = viewModel::onRemoveFavorite,
        modifier = modifier,
        onlineSection = onlineSection,
    )
}

/**
 * 无状态查词页内容（交互测试/截图测试可直接驱动任意 [LookupUiState]）。
 * 复用 A06/A10 Liquid Glass 组件：WordTopBar / WordSection / WordPillButton / WordTextField / NoteEditor /
 * NoticeBanner / LiquidGlassSurface / MeaningList / SpeakerButton / EmptyState；不使用 Card/AlertDialog。
 */
@Composable
fun LookupContent(
    state: LookupUiState,
    onBack: () -> Unit,
    onOpenDictionaries: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onQueryClick: (String) -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleNotebook: (String) -> Unit,
    onOpenNoteEditor: (String) -> Unit,
    onNoteDraftChange: (String) -> Unit,
    onCancelNoteEditor: () -> Unit,
    onSaveNote: (String) -> Unit,
    onSpeak: (String) -> Unit,
    onHistoryDelete: (String) -> Unit,
    onRequestClearHistory: () -> Unit,
    onCancelClearHistory: () -> Unit,
    onConfirmClearHistory: () -> Unit,
    onFavoriteRemove: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenWord: ((Long) -> Unit)? = null,
    onlineSection: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag(LookupTags.SCREEN),
    ) {
        WordTopBar(
            title = "查词中心",
            subtitle = "离线查词 · ECDICT + 扩展词典",
            onBack = onBack,
            backTestTag = LookupTags.BACK,
            trailing = {
                WordPillButton(
                    label = "词典管理",
                    onClick = onOpenDictionaries,
                    modifier = Modifier.testTag(LookupTags.OPEN_DICTS),
                    kind = WordPillKind.SECONDARY,
                    minHeight = 48,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                )
            },
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WordTextField(
                    value = state.queryInput,
                    onValueChange = onQueryChange,
                    placeholder = "输入英文单词或短语",
                    modifier = Modifier.weight(1f),
                    testTag = LookupTags.QUERY_INPUT,
                )
                WordPillButton(
                    label = "查词",
                    onClick = onSearch,
                    modifier = Modifier.testTag(LookupTags.SEARCH_BUTTON),
                    kind = WordPillKind.PRIMARY,
                )
            }
            val queryError = state.queryError
            if (!queryError.isNullOrBlank()) {
                Text(
                    text = queryError,
                    modifier = Modifier.testTag(LookupTags.QUERY_ERROR),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            val notice = state.notice
            if (!notice.isNullOrBlank()) {
                NoticeBanner(text = notice, tag = LookupTags.NOTICE)
            }
            when {
                state.searching -> LookupCenterMessage("正在查询…", LookupTags.LOADING)
                state.hasSearched -> LookupResultZone(
                    state = state,
                    onToggleFavorite = onToggleFavorite,
                    onQueryClick = onQueryClick,
                    onToggleNotebook = onToggleNotebook,
                    onOpenNoteEditor = onOpenNoteEditor,
                    onNoteDraftChange = onNoteDraftChange,
                    onCancelNoteEditor = onCancelNoteEditor,
                    onSaveNote = onSaveNote,
                    onSpeak = onSpeak,
                    onOpenWord = onOpenWord,
                )
                state.showGuide -> LookupGuidePanel()
            }
            // A12 在线查词附加区域：仅本地全部未命中（showNoResult）时挂载在无结果面板之后，
            // 不覆盖本地卡片/本地空态；禁用数据源或断网时 OnlineLookupHost 内部不渲染任何在线节点。
            if (state.showNoResult && onlineSection != null) {
                onlineSection()
            }
            if (state.history.isNotEmpty() || state.confirmingClearHistory) {
                LookupHistorySection(
                    state = state,
                    onQueryClick = onQueryClick,
                    onHistoryDelete = onHistoryDelete,
                    onRequestClearHistory = onRequestClearHistory,
                    onCancelClearHistory = onCancelClearHistory,
                    onConfirmClearHistory = onConfirmClearHistory,
                )
            }
            if (state.favorites.isNotEmpty()) {
                LookupFavoritesSection(
                    state = state,
                    onQueryClick = onQueryClick,
                    onFavoriteRemove = onFavoriteRemove,
                )
            }
        }
    }
}

@Composable
private fun LookupCenterMessage(text: String, tag: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp)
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
private fun LookupGuidePanel() {
    WordSection(title = "离线查词", modifier = Modifier.fillMaxWidth(), tag = LookupTags.GUIDE) {
        Text(
            text = "输入英文单词或短语后点「查词」，按顺序查询 ECDICT 主词典、词形还原与已导入并启用的扩展词典；" +
                "全部未命中时给出前缀建议与拼写相近词。查词历史与收藏仅保存在本机，不联网。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LookupResultZone(
    state: LookupUiState,
    onToggleFavorite: () -> Unit,
    onQueryClick: (String) -> Unit,
    onToggleNotebook: (String) -> Unit,
    onOpenNoteEditor: (String) -> Unit,
    onNoteDraftChange: (String) -> Unit,
    onCancelNoteEditor: () -> Unit,
    onSaveNote: (String) -> Unit,
    onSpeak: (String) -> Unit,
    onOpenWord: ((Long) -> Unit)?,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "「${state.searchedQuery.orEmpty()}」",
                modifier = Modifier
                    .weight(1f)
                    .testTag(LookupTags.RESULT_HEADER),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            WordPillButton(
                label = if (state.isFavorite) "已收藏" else "收藏",
                onClick = onToggleFavorite,
                modifier = Modifier.testTag(LookupTags.FAVORITE_TOGGLE),
                kind = if (state.isFavorite) WordPillKind.PRIMARY else WordPillKind.SECONDARY,
                minHeight = 48,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        val resultError = state.resultError
        if (!resultError.isNullOrBlank()) {
            Text(
                text = resultError,
                modifier = Modifier.testTag(LookupTags.ERROR_MESSAGE),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (state.cards.isNotEmpty()) {
            state.cards.forEach { card ->
                LookupCardPanel(
                    card = card,
                    state = state,
                    onToggleNotebook = onToggleNotebook,
                    onOpenNoteEditor = onOpenNoteEditor,
                    onNoteDraftChange = onNoteDraftChange,
                    onCancelNoteEditor = onCancelNoteEditor,
                    onSaveNote = onSaveNote,
                    onSpeak = onSpeak,
                    onOpenWord = onOpenWord,
                )
            }
        } else if (state.showNoResult) {
            LookupNoResultPanel(state = state, onQueryClick = onQueryClick)
        }
    }
}

@Composable
private fun LookupNoResultPanel(state: LookupUiState, onQueryClick: (String) -> Unit) {
    Box(modifier = Modifier.fillMaxWidth().testTag(LookupTags.NO_RESULT)) {
        EmptyState(
            title = "本地词典未找到「${state.searchedQuery.orEmpty()}」",
            message = "未在 ECDICT 与已启用的扩展词典中找到匹配词条。可尝试下方建议或检查拼写；在线查词将在后续版本提供。",
        )
    }
    if (state.prefixSuggestions.isNotEmpty()) {
        WordSection(
            title = "前缀建议（Top ${state.prefixSuggestions.size}）",
            modifier = Modifier.fillMaxWidth(),
            tag = LookupTags.PREFIX_SECTION,
        ) {
            state.prefixSuggestions.forEachIndexed { index, suggestion ->
                LookupSuggestionRow(
                    text = suggestion.text,
                    sourceLabel = suggestion.sourceLabel,
                    tag = LookupTags.prefixSuggestion(index),
                    onClick = { onQueryClick(suggestion.text) },
                )
            }
        }
    }
    if (state.similarWords.isNotEmpty()) {
        WordSection(
            title = "拼写相近（Top ${state.similarWords.size}）",
            modifier = Modifier.fillMaxWidth(),
            tag = LookupTags.SIMILAR_SECTION,
        ) {
            state.similarWords.forEachIndexed { index, suggestion ->
                LookupSuggestionRow(
                    text = suggestion.text,
                    sourceLabel = suggestion.sourceLabel,
                    tag = LookupTags.similarSuggestion(index),
                    onClick = { onQueryClick(suggestion.text) },
                )
            }
        }
    }
    if (!state.hasAnySuggestion) {
        Text(
            text = "暂无前缀建议或拼写相近词",
            modifier = Modifier.testTag(LookupTags.NO_SUGGESTIONS),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LookupSuggestionRow(
    text: String,
    sourceLabel: String,
    tag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        WordPillButton(
            label = text,
            onClick = onClick,
            modifier = Modifier.testTag(tag),
            kind = WordPillKind.SECONDARY,
            minHeight = 44,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
        )
        Text(
            text = sourceLabel,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LookupCardPanel(
    card: LookupCardUi,
    state: LookupUiState,
    onToggleNotebook: (String) -> Unit,
    onOpenNoteEditor: (String) -> Unit,
    onNoteDraftChange: (String) -> Unit,
    onCancelNoteEditor: () -> Unit,
    onSaveNote: (String) -> Unit,
    onSpeak: (String) -> Unit,
    onOpenWord: ((Long) -> Unit)?,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    LiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(LookupTags.card(card.key)),
        shape = RoundedCornerShape(LiquidGlassTokens.PanelCorner),
        style = glass.regular,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = card.sourceTitle,
                            modifier = Modifier.testTag(LookupTags.cardSource(card.key)),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.primary,
                        )
                        val detail = card.sourceDetail
                        if (!detail.isNullOrBlank()) {
                            Text(
                                text = detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = card.headword,
                            modifier = Modifier.testTag(LookupTags.cardHeadword(card.key)),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurface,
                        )
                        val phonetic = formatPhonetic(card.phonetic)
                        if (phonetic != null) {
                            Text(
                                text = phonetic,
                                modifier = Modifier.testTag(LookupTags.cardPhonetic(card.key)),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colorScheme.onSurfaceVariant,
                            )
                        }
                        val pos = card.partOfSpeech
                        if (!pos.isNullOrBlank()) {
                            Text(
                                text = pos,
                                modifier = Modifier.testTag(LookupTags.cardPos(card.key)),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = colorScheme.primary,
                            )
                        }
                    }
                }
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(modifier = Modifier.testTag(LookupTags.cardSpeaker(card.key))) {
                        SpeakerButton(
                            onClick = { onSpeak(card.headword) },
                            enabled = state.ttsReady,
                            contentDescription = if (state.ttsReady) "朗读 ${card.headword}" else "发音不可用",
                        )
                    }
                    if (state.ttsUnavailable) {
                        Text(
                            text = "发音不可用",
                            modifier = Modifier.testTag(LookupTags.TTS_UNAVAILABLE),
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            val matchedAlias = card.matchedAlias
            if (matchedAlias != null) {
                Text(
                    text = "别名命中：候选词「$matchedAlias」→ 主词条「${card.headword}」",
                    modifier = Modifier.testTag(LookupTags.cardAlias(card.key)),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = colorScheme.primary,
                )
            }
            if (card.entryAliases.isNotEmpty()) {
                Text(
                    text = "候选词：${card.entryAliases.joinToString("、")}",
                    modifier = Modifier.testTag(LookupTags.cardAliases(card.key)),
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }
            if (card.translationLines.isNotEmpty()) {
                Column(modifier = Modifier.testTag(LookupTags.cardTranslation(card.key))) {
                    MeaningList(lines = card.translationLines)
                }
            }
            val english = card.englishDefinition
            if (!english.isNullOrBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "英文释义",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        color = colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = english,
                        modifier = Modifier.testTag(LookupTags.cardEnglishDefinition(card.key)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurface,
                    )
                }
            }
            val definition = card.definition
            if (definition != null) {
                if (definition.isEmpty) {
                    Text(
                        text = "（无释义）",
                        modifier = Modifier.testTag(LookupTags.cardDefinition(card.key)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurfaceVariant,
                    )
                } else {
                    DefinitionMarkupText(
                        definition = definition,
                        modifier = Modifier.testTag(LookupTags.cardDefinition(card.key)),
                    )
                }
            }
            if (card.roots.isNotEmpty() || card.relatedWords.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(LookupTags.cardKnowledge(card.key)),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (card.roots.isNotEmpty()) {
                        Text(
                            text = "词根词缀",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                            color = colorScheme.onSurfaceVariant,
                        )
                        card.roots.forEach { root ->
                            val examples = if (root.examples.isNotEmpty()) {
                                "（例：${root.examples.joinToString("、")}）"
                            } else {
                                ""
                            }
                            Text(
                                text = "${root.root} · ${root.meaning}$examples",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colorScheme.onSurface,
                            )
                        }
                    }
                    if (card.relatedWords.isNotEmpty()) {
                        Text(
                            text = "同根/相关词",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                            color = colorScheme.onSurfaceVariant,
                        )
                        card.relatedWords.forEach { related ->
                            val rootPart = related.root?.let { " · $it" }.orEmpty()
                            Text(
                                text = "${related.word.spelling}（${relationLabel(related.relation)}$rootPart）· " +
                                    related.word.firstTranslationLine(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
            if (card.supportsWordActions) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WordPillButton(
                        label = if (card.inNotebook) "移出生词本" else "加入生词本",
                        onClick = { onToggleNotebook(card.key) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag(LookupTags.cardNotebook(card.key)),
                        kind = WordPillKind.SECONDARY,
                        minHeight = 48,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    )
                    val noteOpen = state.noteEditorCardKey == card.key
                    WordPillButton(
                        label = if (noteOpen) "收起笔记" else "写笔记",
                        onClick = {
                            if (noteOpen) onCancelNoteEditor() else onOpenNoteEditor(card.key)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag(LookupTags.cardNoteButton(card.key)),
                        kind = WordPillKind.SECONDARY,
                        minHeight = 48,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
                if (onOpenWord != null && card.wordId != null) {
                    WordPillButton(
                        label = "查看详情",
                        onClick = { onOpenWord(card.wordId) },
                        modifier = Modifier.testTag(LookupTags.cardOpenWord(card.key)),
                        kind = WordPillKind.PRIMARY,
                        minHeight = 44,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
                if (state.noteEditorCardKey == card.key) {
                    NoteEditor(
                        value = state.noteDraft,
                        onValueChange = onNoteDraftChange,
                        onSave = { onSaveNote(card.key) },
                        editing = true,
                        onCancel = onCancelNoteEditor,
                        error = state.noteError,
                        saveLabel = "保存笔记",
                    )
                }
            } else {
                Text(
                    text = "该词条来自用户导入的扩展词典，暂不支持加入生词本或写笔记。",
                    modifier = Modifier.testTag(LookupTags.cardExtensionHint(card.key)),
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 释义标记渲染展示：把 [RenderedDefinition]（纯数据）转为 Compose [AnnotatedString] 绘制
 * （粗体/斜体/下划线/上下标/颜色/引用着色；换行与列表已由渲染器写入文本），不执行任意 HTML。
 */
@Composable
fun DefinitionMarkupText(
    definition: RenderedDefinition,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = MaterialTheme.colorScheme.onSurface,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val annotated: AnnotatedString = remember(definition, primaryColor) {
        buildAnnotatedString {
            definition.lines.forEachIndexed { lineIndex, line ->
                if (lineIndex > 0) append('\n')
                for (span in line.spans) {
                    val spanColor = span.colorArgb?.let { Color(it) }
                        ?: if (span.reference) primaryColor else Color.Unspecified
                    val spanStyle = SpanStyle(
                        fontWeight = if (span.bold) FontWeight.Bold else null,
                        fontStyle = if (span.italic) FontStyle.Italic else null,
                        textDecoration = if (span.underline) TextDecoration.Underline else null,
                        baselineShift = when {
                            span.superscript -> BaselineShift.Superscript
                            span.subscript -> BaselineShift.Subscript
                            else -> null
                        },
                        color = spanColor,
                    )
                    withStyle(spanStyle) { append(span.text) }
                }
            }
        }
    }
    Text(
        text = annotated,
        modifier = modifier,
        style = style,
        color = color,
    )
}

@Composable
private fun LookupHistorySection(
    state: LookupUiState,
    onQueryClick: (String) -> Unit,
    onHistoryDelete: (String) -> Unit,
    onRequestClearHistory: () -> Unit,
    onCancelClearHistory: () -> Unit,
    onConfirmClearHistory: () -> Unit,
) {
    WordSection(
        title = "历史记录（${state.history.size}）",
        modifier = Modifier.fillMaxWidth(),
        tag = LookupTags.HISTORY_SECTION,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WordPillButton(
                label = "清空历史",
                onClick = onRequestClearHistory,
                modifier = Modifier.testTag(LookupTags.HISTORY_CLEAR),
                kind = WordPillKind.SECONDARY,
                enabled = !state.confirmingClearHistory,
                minHeight = 44,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            )
        }
        if (state.confirmingClearHistory) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(LookupTags.HISTORY_CLEAR_PROMPT),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "确认清空全部查词历史？此操作不可撤销。",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.error,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WordPillButton(
                        label = "确认清空",
                        onClick = onConfirmClearHistory,
                        modifier = Modifier.testTag(LookupTags.HISTORY_CLEAR_CONFIRM),
                        kind = WordPillKind.DANGER,
                        minHeight = 44,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    )
                    WordPillButton(
                        label = "取消",
                        onClick = onCancelClearHistory,
                        modifier = Modifier.testTag(LookupTags.HISTORY_CLEAR_CANCEL),
                        kind = WordPillKind.SECONDARY,
                        minHeight = 44,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }
        }
        state.history.forEachIndexed { index, row ->
            LookupQueryRow(
                query = row.query,
                timeLabel = row.timeLabel,
                queryTag = LookupTags.historyQuery(index),
                timeTag = LookupTags.historyTime(index),
                actionLabel = "删除",
                actionTag = LookupTags.historyDelete(index),
                onQueryClick = { onQueryClick(row.query) },
                onAction = { onHistoryDelete(row.query) },
            )
        }
    }
}

@Composable
private fun LookupFavoritesSection(
    state: LookupUiState,
    onQueryClick: (String) -> Unit,
    onFavoriteRemove: (String) -> Unit,
) {
    WordSection(
        title = "收藏（${state.favorites.size}）",
        modifier = Modifier.fillMaxWidth(),
        tag = LookupTags.FAVORITES_SECTION,
    ) {
        state.favorites.forEachIndexed { index, row ->
            LookupQueryRow(
                query = row.query,
                timeLabel = row.timeLabel,
                queryTag = LookupTags.favoriteQuery(index),
                timeTag = LookupTags.favoriteTime(index),
                actionLabel = "取消收藏",
                actionTag = LookupTags.favoriteRemove(index),
                onQueryClick = { onQueryClick(row.query) },
                onAction = { onFavoriteRemove(row.query) },
            )
        }
    }
}

@Composable
private fun LookupQueryRow(
    query: String,
    timeLabel: String,
    queryTag: String,
    timeTag: String,
    actionLabel: String,
    actionTag: String,
    onQueryClick: () -> Unit,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        WordPillButton(
            label = query,
            onClick = onQueryClick,
            modifier = Modifier
                .weight(1f)
                .testTag(queryTag),
            kind = WordPillKind.SECONDARY,
            minHeight = 44,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
        )
        Text(
            text = timeLabel,
            modifier = Modifier.testTag(timeTag),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        WordPillButton(
            label = actionLabel,
            onClick = onAction,
            modifier = Modifier.testTag(actionTag),
            kind = WordPillKind.SECONDARY,
            minHeight = 44,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}
