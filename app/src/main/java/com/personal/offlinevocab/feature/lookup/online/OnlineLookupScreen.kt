package com.personal.offlinevocab.feature.lookup.online

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.personal.offlinevocab.core.model.OnlineLookupResult
import com.personal.offlinevocab.core.network.NetworkStatusProvider
import com.personal.offlinevocab.core.network.OnlineLookupDataSource
import com.personal.offlinevocab.core.repository.LookupRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.feature.lookup.ui.LookupUiState
import com.personal.offlinevocab.feature.word.ui.NoticeBanner
import com.personal.offlinevocab.feature.word.ui.WordPillButton
import com.personal.offlinevocab.feature.word.ui.WordPillKind
import com.personal.offlinevocab.feature.word.ui.WordSection
import com.personal.offlinevocab.ui.components.LiquidGlassSurface
import com.personal.offlinevocab.ui.components.MeaningList
import com.personal.offlinevocab.ui.components.formatPhonetic
import com.personal.offlinevocab.ui.theme.LiquidGlassTokens
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass

/** OnlineLookupHost 默认 ViewModel key；A11c 浮层等可能存在多个查词页时由调用方传入独立 key。 */
const val DEFAULT_ONLINE_LOOKUP_VIEW_MODEL_KEY: String = "feature_lookup_online"

/**
 * A12 在线查词附加区域宿主（有状态）：由 A15 挂载在 A11b 查词结果区的「无结果」面板之后
 * （或作为结果区末尾的附加槽位，绝不替换本地结果卡片/本地空态）。
 *
 * - 自动把 A11b [LookupUiState] 的 `searchedQuery` / `cards` / `showNoResult` 同步给 [OnlineLookupViewModel]：
 *   本地命中、查询中、输入错误、查询异常时在线区域自动隐藏（不渲染任何节点、不遮挡本地结果）；
 * - 本地全部未命中时按设置与网络状态显示「在线查询」按钮或自动查询，展示带「在线释义，仅供参考」与来源的附加卡片；
 * - 不持有/不修改本地查词状态，也不调用 A11b 的任何写方法。
 *
 * @param viewModelKey 同一 ViewModelStoreOwner 下多个查词页（如 A11c 浮层）请传不同 key，例如带 initialQuery。
 */
@Composable
fun OnlineLookupHost(
    localState: LookupUiState,
    lookupRepository: LookupRepository,
    settingsRepository: SettingsRepository,
    dataSource: OnlineLookupDataSource,
    networkStatusProvider: NetworkStatusProvider,
    clock: AppClock,
    modifier: Modifier = Modifier,
    viewModelKey: String = DEFAULT_ONLINE_LOOKUP_VIEW_MODEL_KEY,
) {
    val viewModel: OnlineLookupViewModel = viewModel(
        key = viewModelKey,
        factory = viewModelFactory {
            initializer {
                OnlineLookupViewModel(
                    lookupRepository = lookupRepository,
                    settingsRepository = settingsRepository,
                    dataSource = dataSource,
                    networkStatusProvider = networkStatusProvider,
                    clock = clock,
                )
            }
        },
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val searchedQuery = localState.searchedQuery
    val hasLocalCards = localState.cards.isNotEmpty()
    val showNoResult = localState.showNoResult
    LaunchedEffect(searchedQuery, hasLocalCards, showNoResult) {
        viewModel.onLocalLookupState(
            query = searchedQuery,
            localHasHit = hasLocalCards,
            showNoResult = showNoResult,
        )
    }
    OnlineLookupSection(
        state = state,
        onOnlineQueryClick = viewModel::onOnlineQueryClick,
        onCancel = viewModel::onCancel,
        onClearOnlineCache = viewModel::onClearOnlineCache,
        modifier = modifier,
    )
}

/**
 * A12 在线查词无状态附加区域（交互测试可直接驱动任意 [OnlineLookupUiState]）。
 * 当 [OnlineLookupUiState.visible] = false 或阶段为 HIDDEN 时不渲染任何节点
 * （本地命中/设置关闭/断网/数据源不可用时完全不出现在线入口）。
 *
 * 渲染结构（纵向排列在本地结果区之后，不覆盖任何本地内容）：
 * - IDLE：说明 + 「在线查询」按钮；
 * - LOADING：正在查询提示 + 「取消」按钮（取消进行中的请求）；
 * - RESULT：[OnlineLookupResultCard]（固定标注「在线释义，仅供参考」并显示来源 sourceName）；
 * - NO_ENTRY：在线词典未找到提示；
 * - ERROR：失败提示（保留本地结果）+ 可手动重试的「在线查询」按钮；
 * - 底部「清空在线缓存」按钮（调用 LookupRepository.clearOnlineCache）。
 */
@Composable
fun OnlineLookupSection(
    state: OnlineLookupUiState,
    onOnlineQueryClick: () -> Unit,
    onCancel: () -> Unit,
    onClearOnlineCache: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.visible || state.phase == OnlineLookupPhase.HIDDEN) return
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag(OnlineLookupTags.SECTION),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (state.phase) {
            OnlineLookupPhase.IDLE -> OnlineEntryPanel(onOnlineQueryClick = onOnlineQueryClick)
            OnlineLookupPhase.LOADING -> OnlineLoadingPanel(onCancel = onCancel)
            OnlineLookupPhase.RESULT -> {
                val result = state.result
                if (result != null) {
                    OnlineLookupResultCard(result = result, fromCache = state.fromCache)
                }
            }
            OnlineLookupPhase.NO_ENTRY -> OnlineNoEntryPanel(query = state.query.orEmpty())
            OnlineLookupPhase.ERROR -> OnlineErrorPanel(
                message = state.errorMessage.orEmpty(),
                onOnlineQueryClick = onOnlineQueryClick,
            )
            OnlineLookupPhase.HIDDEN -> Unit
        }
        val notice = state.notice
        if (!notice.isNullOrBlank()) {
            NoticeBanner(text = notice, tag = OnlineLookupTags.NOTICE)
        }
        if (state.phase != OnlineLookupPhase.LOADING) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OnlineCacheClearButton(onClearOnlineCache = onClearOnlineCache)
            }
        }
    }
}

/** 独立的「清空在线缓存」入口（A14b 设置页等可复用；点击回调应调用 `LookupRepository.clearOnlineCache`）。 */
@Composable
fun OnlineCacheClearButton(
    onClearOnlineCache: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    WordPillButton(
        label = ONLINE_LOOKUP_CLEAR_CACHE_LABEL,
        onClick = onClearOnlineCache,
        modifier = modifier.testTag(OnlineLookupTags.CLEAR_CACHE),
        kind = WordPillKind.SECONDARY,
        enabled = enabled,
        minHeight = 44,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
    )
}

@Composable
private fun OnlineEntryPanel(onOnlineQueryClick: () -> Unit) {
    WordSection(
        title = "在线查词",
        modifier = Modifier
            .fillMaxWidth()
            .testTag(OnlineLookupTags.ENTRY_PANEL),
    ) {
        Text(
            text = "本地词典未找到该词。可联网查询在线词典（仅发送被查单词文本，不登录、不上传学习数据；超时 3 秒自动降级）。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        WordPillButton(
            label = ONLINE_LOOKUP_BUTTON_LABEL,
            onClick = onOnlineQueryClick,
            modifier = Modifier.testTag(OnlineLookupTags.QUERY_BUTTON),
            kind = WordPillKind.PRIMARY,
            minHeight = 48,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun OnlineLoadingPanel(onCancel: () -> Unit) {
    WordSection(
        title = "在线查词",
        modifier = Modifier
            .fillMaxWidth()
            .testTag(OnlineLookupTags.LOADING_PANEL),
    ) {
        Text(
            text = "正在查询在线词典…（超时 3 秒）",
            modifier = Modifier.testTag(OnlineLookupTags.LOADING),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        WordPillButton(
            label = ONLINE_LOOKUP_CANCEL_LABEL,
            onClick = onCancel,
            modifier = Modifier.testTag(OnlineLookupTags.CANCEL_BUTTON),
            kind = WordPillKind.SECONDARY,
            minHeight = 44,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun OnlineErrorPanel(message: String, onOnlineQueryClick: () -> Unit) {
    WordSection(
        title = "在线查词",
        modifier = Modifier
            .fillMaxWidth()
            .testTag(OnlineLookupTags.ERROR_PANEL),
    ) {
        Text(
            text = message,
            modifier = Modifier.testTag(OnlineLookupTags.ERROR),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.error,
        )
        WordPillButton(
            label = ONLINE_LOOKUP_BUTTON_LABEL,
            onClick = onOnlineQueryClick,
            modifier = Modifier.testTag(OnlineLookupTags.QUERY_BUTTON),
            kind = WordPillKind.SECONDARY,
            minHeight = 44,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun OnlineNoEntryPanel(query: String) {
    WordSection(
        title = "在线查词",
        modifier = Modifier
            .fillMaxWidth()
            .testTag(OnlineLookupTags.NO_ENTRY_PANEL),
    ) {
        Text(
            text = "$ONLINE_LOOKUP_EMPTY_RESULT_PREFIX「$query」，已保留本地无结果提示。",
            modifier = Modifier.testTag(OnlineLookupTags.NO_ENTRY),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * 在线释义附加卡片（A12）：独立玻璃卡片，追加在本地结果区域之后。
 * 固定标注「在线释义，仅供参考」并显示来源 sourceName、查询词、音标（如有）与各词性释义；
 * [fromCache] = true 时标注来自本地在线缓存。在线卡片不提供生词本/笔记/详情操作（无 ECDICT wordId）。
 */
@Composable
fun OnlineLookupResultCard(
    result: OnlineLookupResult,
    fromCache: Boolean,
    modifier: Modifier = Modifier,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    LiquidGlassSurface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(OnlineLookupTags.RESULT_CARD),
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
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = ONLINE_LOOKUP_DISCLAIMER,
                    modifier = Modifier.testTag(OnlineLookupTags.DISCLAIMER),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.primary,
                )
                val source = result.sourceName.trim().ifEmpty { "未知来源" }
                Text(
                    text = "来源：$source",
                    modifier = Modifier.testTag(OnlineLookupTags.SOURCE),
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = result.query,
                    modifier = Modifier.testTag(OnlineLookupTags.HEADWORD),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface,
                )
                val phonetic = formatPhonetic(result.phonetic)
                if (phonetic != null) {
                    Text(
                        text = phonetic,
                        modifier = Modifier.testTag(OnlineLookupTags.PHONETIC),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(OnlineLookupTags.MEANINGS),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                result.meanings.forEachIndexed { index, meaning ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(OnlineLookupTags.meaning(index)),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val partOfSpeech = meaning.partOfSpeech.trim()
                        if (partOfSpeech.isNotEmpty()) {
                            Text(
                                text = partOfSpeech,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                color = colorScheme.primary,
                            )
                        }
                        MeaningList(lines = meaning.definitions)
                    }
                }
            }
            if (fromCache) {
                Text(
                    text = "来自本地在线缓存",
                    modifier = Modifier.testTag(OnlineLookupTags.FROM_CACHE),
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
