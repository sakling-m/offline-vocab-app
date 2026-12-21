package com.personal.offlinevocab.feature.wordlist.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.personal.offlinevocab.core.model.WordListMode
import com.personal.offlinevocab.feature.word.ui.NoticeBanner
import com.personal.offlinevocab.feature.word.ui.WordPillButton
import com.personal.offlinevocab.feature.word.ui.WordPillKind
import com.personal.offlinevocab.feature.word.ui.WordTopBar
import com.personal.offlinevocab.feature.wordlist.domain.wordListModeLabel
import com.personal.offlinevocab.ui.components.LiquidGlassSurface
import com.personal.offlinevocab.ui.theme.LiquidGlassTokens
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass

/**
 * A13 词表通用液态玻璃胶囊选项（模式切换/筛选条件/间隔/播放顺序/常亮/随机顺序等）。
 * 选中态为主色玻璃「prominent」，未选中为薄玻璃；并带 `selected` 语义便于无障碍与测试断言。
 */
@Composable
fun WordListChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    testTag: String? = null,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    LiquidGlassSurface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .heightIn(min = 44.dp)
            .semantics { this.selected = selected }
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
        shape = RoundedCornerShape(percent = LiquidGlassTokens.CAPSULE_PERCENT),
        style = if (selected) glass.prominent else glass.thin,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) colorScheme.onPrimary else colorScheme.onSurface,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

/** 四模式切换标签栏（横向可滚动；由调用方提供 [onSelect] 时显示）。 */
@Composable
fun WordListModeTabs(
    current: WordListMode,
    onSelect: (WordListMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WordListMode.entries.forEach { mode ->
            WordListChip(
                label = wordListModeLabel(mode),
                selected = mode == current,
                onClick = { if (mode != current) onSelect(mode) },
                testTag = WordListTags.modeTab(mode),
            )
        }
    }
}

/** 词表页面骨架：顶栏（返回 + 标题 + 范围副标题）+ 可选模式标签栏；根背景/主题由 A15 外层提供。 */
@Composable
fun WordListScaffold(
    currentMode: WordListMode,
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onSelectMode: ((WordListMode) -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag(WordListTags.SCREEN),
    ) {
        WordTopBar(
            title = title,
            subtitle = subtitle,
            onBack = onBack,
            backTestTag = WordListTags.BACK,
        )
        if (onSelectMode != null) {
            WordListModeTabs(current = currentMode, onSelect = onSelectMode)
        }
        content()
    }
}

/** 居中的加载/提示文字。 */
@Composable
fun WordListCenterMessage(
    text: String,
    modifier: Modifier = Modifier,
    tag: String = WordListTags.LOADING,
) {
    Box(
        modifier = modifier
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

/** 词表操作反馈条（A10 NoticeBanner 复用；默认标签 [WordListTags.NOTICE]，降级提示可传自定义标签）。 */
@Composable
fun WordListNotice(
    text: String,
    modifier: Modifier = Modifier,
    tag: String = WordListTags.NOTICE,
) {
    NoticeBanner(
        text = text,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        tag = tag,
    )
}

/**
 * 列表底部「加载更多」：进入组合（滚动到底部）时自动触发一次 [onLoadMore]，
 * 也提供显式按钮；加载中显示进度文案。
 */
@Composable
fun WordListLoadMoreFooter(
    hasMore: Boolean,
    loadingMore: Boolean,
    loadedCount: Int,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!hasMore && !loadingMore) return
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (loadingMore) {
            Text(
                text = "正在加载更多…",
                modifier = Modifier.testTag(WordListTags.LOADING_MORE),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LaunchedEffect(loadedCount) {
                if (hasMore && !loadingMore) onLoadMore()
            }
            WordPillButton(
                label = "加载更多",
                onClick = onLoadMore,
                modifier = Modifier.testTag(WordListTags.LOAD_MORE),
                kind = WordPillKind.SECONDARY,
                minHeight = 48,
            )
        }
    }
}
