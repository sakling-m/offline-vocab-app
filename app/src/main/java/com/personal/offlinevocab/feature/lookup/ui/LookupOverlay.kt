package com.personal.offlinevocab.feature.lookup.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.personal.offlinevocab.core.audio.SpeechPlayer
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.repository.LookupRepository
import com.personal.offlinevocab.core.repository.NotebookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.feature.lookup.domain.WordTokenExtractor
import com.personal.offlinevocab.ui.components.LiquidGlassSurface
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass

private const val OVERLAY_HEIGHT_FRACTION = 0.88f

/**
 * A11c App 内点词文本：展示任意英文句子/释义，点击任意英文单词回调 [onWordClick]。
 * 点击空白、标点、数字等非单词字符不会触发回调。
 */
@Composable
fun ClickableEnglishText(
    text: String,
    onWordClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = MaterialTheme.colorScheme.onSurface,
) {
    val layoutHolder = remember(text) { arrayOfNulls<TextLayoutResult>(1) }
    Text(
        text = text,
        modifier = modifier
            .testTag(LookupEntryTags.CLICKABLE_TEXT)
            .pointerInput(text) {
                detectTapGestures { position ->
                    val layout = layoutHolder[0] ?: return@detectTapGestures
                    val charOffset = layout.getOffsetForPosition(position)
                    val word = WordTokenExtractor.extractWordAt(text, charOffset)
                    if (word != null) onWordClick(word)
                }
            },
        style = textStyle,
        color = color,
        onTextLayout = { layoutResult -> layoutHolder[0] = layoutResult },
    )
}

/**
 * A11c 底部浮层查词：全屏半透明遮罩 + 底部 88% 高度的液态玻璃面板，
 * 内部直接复用 A11b [LookupRoute]（同一 ViewModel、结果卡片、建议、历史/收藏、生词本/笔记/发音操作）。
 * 点击遮罩或面板内返回箭头都会先停止朗读再回调 [onDismiss]。
 *
 * 外层需提供主题与背景（例如 A15 页面里的 SettingsTheme + LiquidGlassBackground）。
 */
@Composable
fun LookupOverlayHost(
    visible: Boolean,
    initialQuery: String?,
    wordRepository: WordRepository,
    lookupRepository: LookupRepository,
    notebookRepository: NotebookRepository,
    studyRepository: StudyRepository,
    settingsRepository: SettingsRepository,
    speechPlayer: SpeechPlayer,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenDictionaries: () -> Unit = {},
    onOpenWord: ((Long) -> Unit)? = null,
    clock: AppClock = SystemAppClock(),
) {
    if (!visible) return
    val scrimInteraction = remember { MutableInteractionSource() }
    val glass = LocalLiquidGlass.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag(LookupEntryTags.OVERLAY_ROOT),
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(Color.Black.copy(alpha = 0.32f))
                .clickable(
                    interactionSource = scrimInteraction,
                    indication = null,
                ) {
                    speechPlayer.stop()
                    onDismiss()
                }
                .testTag(LookupEntryTags.OVERLAY_SCRIM),
        )
        LiquidGlassSurface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(OVERLAY_HEIGHT_FRACTION)
                .testTag(LookupEntryTags.OVERLAY_PANEL),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp, bottomEnd = 0.dp, bottomStart = 0.dp),
            style = glass.regular,
            contentPadding = PaddingValues(0.dp),
            contentAlignment = Alignment.TopStart,
        ) {
            LookupRoute(
                wordRepository = wordRepository,
                lookupRepository = lookupRepository,
                notebookRepository = notebookRepository,
                studyRepository = studyRepository,
                settingsRepository = settingsRepository,
                speechPlayer = speechPlayer,
                onBack = {
                    speechPlayer.stop()
                    onDismiss()
                },
                modifier = Modifier.fillMaxSize(),
                onOpenDictionaries = onOpenDictionaries,
                onOpenWord = onOpenWord,
                initialQuery = initialQuery,
                clock = clock,
            )
        }
    }
}

/**
 * A11c 可直接嵌入的「例句/词表点词 + 底部查词浮层」组合入口（A13 词表/例句、A15 页面内复用）：
 * 点击 [sentence] 中任意英文单词 → 弹出底部浮层并自动查询该词；点遮罩或返回关闭。
 */
@Composable
fun ClickableSentenceLookup(
    sentence: String,
    wordRepository: WordRepository,
    lookupRepository: LookupRepository,
    notebookRepository: NotebookRepository,
    studyRepository: StudyRepository,
    settingsRepository: SettingsRepository,
    speechPlayer: SpeechPlayer,
    modifier: Modifier = Modifier,
    onOpenDictionaries: () -> Unit = {},
    onOpenWord: ((Long) -> Unit)? = null,
    clock: AppClock = SystemAppClock(),
) {
    var overlayQuery by remember { mutableStateOf<String?>(null) }
    ClickableEnglishText(
        text = sentence,
        onWordClick = { word -> overlayQuery = word },
        modifier = modifier,
    )
    LookupOverlayHost(
        visible = overlayQuery != null,
        initialQuery = overlayQuery,
        wordRepository = wordRepository,
        lookupRepository = lookupRepository,
        notebookRepository = notebookRepository,
        studyRepository = studyRepository,
        settingsRepository = settingsRepository,
        speechPlayer = speechPlayer,
        onDismiss = { overlayQuery = null },
        onOpenDictionaries = onOpenDictionaries,
        onOpenWord = onOpenWord,
        clock = clock,
    )
}
