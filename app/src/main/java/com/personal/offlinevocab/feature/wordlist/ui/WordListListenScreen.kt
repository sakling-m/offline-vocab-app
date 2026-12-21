package com.personal.offlinevocab.feature.wordlist.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.WordListMode
import com.personal.offlinevocab.feature.word.ui.WordPillButton
import com.personal.offlinevocab.feature.word.ui.WordPillKind
import com.personal.offlinevocab.feature.word.ui.WordSection
import com.personal.offlinevocab.feature.wordlist.domain.ListenPhase
import com.personal.offlinevocab.feature.wordlist.domain.PlayOrder
import com.personal.offlinevocab.feature.wordlist.domain.browseEmptyMessage
import com.personal.offlinevocab.feature.wordlist.domain.listenPhaseLabel
import com.personal.offlinevocab.feature.wordlist.domain.listenPositionLabel
import com.personal.offlinevocab.feature.wordlist.domain.wordListModeTitle
import com.personal.offlinevocab.ui.components.EmptyState
import com.personal.offlinevocab.ui.components.WordCard

/**
 * 听音常亮（M8 验收 25）：开启且处于听音模式（本内容组合存在）时通过 View.keepScreenOn 设置窗口
 * KEEP_SCREEN_ON 标志；关闭或离开组合（离开听音模式/页面）时立即清除。
 */
@Composable
fun KeepScreenOnEffect(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, enabled) {
        view.keepScreenOn = enabled
        onDispose { view.keepScreenOn = false }
    }
}

/**
 * A13 听音模式无状态内容（ListWordListen + PlayOrder）。
 *
 * - 当前词大字卡片（WordCard：拼写/音标/释义，英文释义按设置；喇叭重读，TTS 不可用时禁用）；
 * - 进度（第 x / n 词，随机模式含轮次）+ 阶段（播放中/已暂停/已停止/播放完成/语音不可用）；
 * - 控制：上一词 / 播放·暂停·继续 / 下一词 / 停止；
 * - 间隔 2/4/6 秒（来自设置并可切换持久化）、播放顺序 顺序/循环/随机、听音常亮开关；
 * - TTS 非 READY 时展示明确降级提示（[WordListTags.LISTEN_TTS_NOTICE]），不崩溃、不卡死、不等待。
 */
@Composable
fun ListenContent(
    state: ListenUiState,
    scopeLabel: String,
    onBack: () -> Unit,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onStop: () -> Unit,
    onReplay: () -> Unit,
    onIntervalChange: (Int) -> Unit,
    onOrderChange: (PlayOrder) -> Unit,
    onKeepScreenOnChange: (Boolean) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onSelectMode: ((WordListMode) -> Unit)? = null,
) {
    KeepScreenOnEffect(enabled = state.keepScreenOn)
    WordListScaffold(
        currentMode = WordListMode.LISTEN,
        title = wordListModeTitle(WordListMode.LISTEN),
        subtitle = scopeLabel,
        onBack = onBack,
        onSelectMode = onSelectMode,
        modifier = modifier,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            when (state.loadMode) {
                WordListLoadMode.LOADING -> WordListCenterMessage(
                    text = "正在加载词表…",
                    tag = WordListTags.LOADING,
                )
                WordListLoadMode.ERROR -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    EmptyState(
                        title = "加载失败",
                        message = state.errorMessage ?: "请稍后重试",
                        actionLabel = "重试",
                        onAction = onRetry,
                        modifier = Modifier.testTag(WordListTags.ERROR),
                    )
                }
                WordListLoadMode.EMPTY -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    EmptyState(
                        title = "暂无可听单词",
                        message = browseEmptyMessage(state.scope),
                        actionLabel = "返回",
                        onAction = onBack,
                        modifier = Modifier.testTag(WordListTags.EMPTY),
                    )
                }
                WordListLoadMode.CONTENT -> ListenBody(
                    state = state,
                    onPlayPause = onPlayPause,
                    onPrevious = onPrevious,
                    onNext = onNext,
                    onStop = onStop,
                    onReplay = onReplay,
                    onIntervalChange = onIntervalChange,
                    onOrderChange = onOrderChange,
                    onKeepScreenOnChange = onKeepScreenOnChange,
                )
            }
        }
    }
}

@Composable
private fun ListenBody(
    state: ListenUiState,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onStop: () -> Unit,
    onReplay: () -> Unit,
    onIntervalChange: (Int) -> Unit,
    onOrderChange: (PlayOrder) -> Unit,
    onKeepScreenOnChange: (Boolean) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val degraded = state.degradedMessage
        if (degraded != null) {
            WordListNotice(
                text = degraded,
                tag = WordListTags.LISTEN_TTS_NOTICE,
            )
        }
        val notice = state.notice
        if (!notice.isNullOrBlank()) {
            WordListNotice(text = notice)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = listenPositionLabel(state.position, state.total, state.playOrder, state.round),
                modifier = Modifier
                    .weight(1f)
                    .testTag(WordListTags.LISTEN_POSITION),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = listenPhaseLabel(state.phase),
                modifier = Modifier.testTag(WordListTags.LISTEN_PHASE),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Box(modifier = Modifier.testTag(WordListTags.LISTEN_CURRENT_WORD)) {
            val word = state.currentWord
            if (word != null) {
                WordCard(
                    word = word,
                    showTranslation = true,
                    showEnglishDefinition = state.showEnglishDefinition,
                    onSpeak = onReplay,
                    speakEnabled = state.ttsReady,
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val compact = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
            WordPillButton(
                label = "上一词",
                onClick = onPrevious,
                modifier = Modifier
                    .weight(1f)
                    .testTag(WordListTags.LISTEN_PREV),
                kind = WordPillKind.SECONDARY,
                enabled = state.hasWords,
                minHeight = 48,
                contentPadding = compact,
            )
            WordPillButton(
                label = listenPlayPauseLabel(state.phase),
                onClick = onPlayPause,
                modifier = Modifier
                    .weight(1f)
                    .testTag(WordListTags.LISTEN_PLAY_PAUSE),
                kind = WordPillKind.PRIMARY,
                enabled = state.canControlPlayback,
                minHeight = 48,
                contentPadding = compact,
            )
            WordPillButton(
                label = "下一词",
                onClick = onNext,
                modifier = Modifier
                    .weight(1f)
                    .testTag(WordListTags.LISTEN_NEXT),
                kind = WordPillKind.SECONDARY,
                enabled = state.hasWords,
                minHeight = 48,
                contentPadding = compact,
            )
            WordPillButton(
                label = "停止",
                onClick = onStop,
                modifier = Modifier
                    .weight(1f)
                    .testTag(WordListTags.LISTEN_STOP),
                kind = WordPillKind.SECONDARY,
                enabled = state.hasWords,
                minHeight = 48,
                contentPadding = compact,
            )
        }
        WordSection(title = "播放间隔（秒）") {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppSettings.LISTEN_INTERVALS.sorted().forEach { seconds ->
                    WordListChip(
                        label = "$seconds 秒",
                        selected = state.intervalSeconds == seconds,
                        onClick = { onIntervalChange(seconds) },
                        testTag = WordListTags.listenInterval(seconds),
                    )
                }
            }
            Text(
                text = "当前间隔：${state.intervalSeconds} 秒",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        WordSection(title = "播放顺序") {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlayOrder.entries.forEach { order ->
                    WordListChip(
                        label = order.label,
                        selected = state.playOrder == order,
                        onClick = { onOrderChange(order) },
                        testTag = WordListTags.listenOrder(order),
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "屏幕常亮",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            WordListChip(
                label = if (state.keepScreenOn) "常亮：开" else "常亮：关",
                selected = state.keepScreenOn,
                onClick = { onKeepScreenOnChange(!state.keepScreenOn) },
                testTag = WordListTags.LISTEN_KEEP_SCREEN_ON,
            )
        }
    }
}

/** 播放/暂停按钮文案（随阶段变化）。 */
internal fun listenPlayPauseLabel(phase: ListenPhase): String = when (phase) {
    ListenPhase.PLAYING -> "暂停"
    ListenPhase.PAUSED -> "继续"
    ListenPhase.IDLE -> "播放"
    ListenPhase.FINISHED -> "重播"
    ListenPhase.TTS_UNAVAILABLE -> "播放"
}
