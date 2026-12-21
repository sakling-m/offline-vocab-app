package com.personal.offlinevocab.feature.lookup.entry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.personal.offlinevocab.feature.lookup.ui.LookupEntryTags
import com.personal.offlinevocab.feature.lookup.ui.LookupRoute
import com.personal.offlinevocab.feature.word.ui.WordTopBar
import com.personal.offlinevocab.ui.components.EmptyState

/**
 * A11c 跨 App 划词入口页面（无状态；由 [LookupProcessTextActivity] 设置内容）：
 * - Valid：复用 A11b [LookupRoute]（同一查词页/结果组件/历史/收藏/生词本/笔记/发音），
 *   传 initialQuery 自动规范化并查询；
 * - Invalid：展示稳定提示（EmptyState + 关闭按钮），不创建 ViewModel、不写历史。
 */
@Composable
fun LookupProcessTextScreen(
    request: LookupEntryRequest,
    dependencies: LookupEntryDependencies,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenDictionaries: () -> Unit = {},
    onOpenWord: ((Long) -> Unit)? = null,
) {
    when (request) {
        is LookupEntryRequest.Valid -> LookupRoute(
            wordRepository = dependencies.wordRepository,
            lookupRepository = dependencies.lookupRepository,
            notebookRepository = dependencies.notebookRepository,
            studyRepository = dependencies.studyRepository,
            settingsRepository = dependencies.settingsRepository,
            speechPlayer = dependencies.speechPlayer,
            onBack = onClose,
            modifier = modifier,
            onOpenDictionaries = onOpenDictionaries,
            onOpenWord = onOpenWord,
            initialQuery = request.rawText,
            clock = dependencies.clock,
            onlineLookupDependencies = dependencies.onlineLookupDependencies,
        )

        is LookupEntryRequest.Invalid -> LookupProcessTextErrorContent(
            message = request.message,
            rawText = request.rawText,
            onClose = onClose,
            modifier = modifier,
        )
    }
}

@Composable
private fun LookupProcessTextErrorContent(
    message: String,
    rawText: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag(LookupEntryTags.PROCESS_TEXT_SCREEN),
    ) {
        WordTopBar(
            title = "查词",
            subtitle = "来自其他应用的划词查词",
            onBack = onClose,
            backTestTag = LookupEntryTags.PROCESS_TEXT_CLOSE,
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(LookupEntryTags.PROCESS_TEXT_ERROR),
            ) {
                EmptyState(
                    title = message,
                    message = "请在其它应用中选中英文单词后重试，或直接打开背单词 App 查词。",
                    actionLabel = "关闭",
                    onAction = onClose,
                )
            }
            if (rawText.isNotBlank()) {
                val preview = if (rawText.length > 80) rawText.take(80) + "…" else rawText
                Text(
                    text = "接收到的文本：$preview",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
