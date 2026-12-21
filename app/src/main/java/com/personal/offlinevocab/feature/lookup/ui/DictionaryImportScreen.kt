package com.personal.offlinevocab.feature.lookup.ui

import android.content.ContentResolver
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.DuplicateDictPolicy
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.feature.lookup.data.ExtensionDictionaryImportService
import com.personal.offlinevocab.feature.lookup.data.ExtensionImportStatus
import com.personal.offlinevocab.feature.lookup.data.TextEncoding
import com.personal.offlinevocab.feature.lookup.domain.DictionaryImportOutcomeUi
import com.personal.offlinevocab.feature.lookup.domain.DictionaryImportPreviewUi
import com.personal.offlinevocab.feature.word.ui.WordPillButton
import com.personal.offlinevocab.feature.word.ui.WordPillKind
import com.personal.offlinevocab.feature.word.ui.WordSection
import com.personal.offlinevocab.feature.word.ui.WordTopBar
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/** 单次预览最多展示的失败行条数（超出时提示剩余数量；统计里仍保留完整 failureCount）。 */
private const val MAX_FAILURE_ROWS = 50

/**
 * 通过 ContentResolver 读取 SAF 文档字节（调用方应置于 IO 调度器；流在 use 内关闭）。
 * 读取失败时抛出异常由调用方捕获并反馈；无输入流时返回 null。
 */
internal suspend fun readDocumentBytes(resolver: ContentResolver, uri: Uri): ByteArray? =
    resolver.openInputStream(uri)?.use { it.readBytes() }

/**
 * A11b 扩展词典导入路由入口（词典管理页内嵌；也可由 A15/A11c 独立路由复用）。
 *
 * - 文件选择：`ActivityResultContracts.OpenDocument()`（MIME 通配 `*` / `*`，SAF 授权，不申请存储权限）；
 * - 读取 Uri 字节（IO）→ `ExtensionDictionaryImportService.preview(bytes)` 自动检测编码解析预览；
 * - 预览支持手动切换编码重新预览（自动 / UTF-8 / UTF-16 LE / UTF-16 BE → `forcedEncoding`）；
 * - 预览被拒绝（无标题/无有效词条）时展示拒绝原因并禁用导入；同名重复提示「跳过/覆盖」并按决策展示动作；
 * - 确认后 `importFromPreview(preview, policy)`，按 `IMPORTED / SKIPPED_DUPLICATE / REJECTED` 反馈；
 * - 页面生命周期结束时重置 ViewModel（下一次进入重新从选择文件开始）。
 *
 * @param readBytes 可选测试/复用注入的字节读取器（在 IO 调度器调用）；为 null 时经 ContentResolver 读取 Uri。
 */
@Composable
fun DictionaryImportRoute(
    service: ExtensionDictionaryImportService,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    clock: AppClock = SystemAppClock(),
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    readBytes: (suspend (Uri) -> ByteArray?)? = null,
) {
    val resolver = LocalContext.current.contentResolver
    val reader: suspend (Uri) -> ByteArray? = remember(readBytes, resolver) {
        { uri -> readBytes?.invoke(uri) ?: readDocumentBytes(resolver, uri) }
    }
    val viewModel: DictionaryImportViewModel = viewModel(
        key = "feature_lookup_import",
        factory = viewModelFactory {
            initializer {
                DictionaryImportViewModel(
                    service = service,
                    clock = clock,
                    ioDispatcher = ioDispatcher,
                )
            }
        },
    )
    DisposableEffect(viewModel) {
        onDispose { viewModel.onReset() }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            viewModel.onDocumentPicked(uri, reader)
        }
    }
    BackHandler { onBack() }
    val state by viewModel.state.collectAsStateWithLifecycle()
    DictionaryImportContent(
        state = state,
        onBack = onBack,
        onPickFile = { launcher.launch(arrayOf("*/*")) },
        onEncodingSelected = viewModel::onEncodingSelected,
        onDuplicatePolicySelected = viewModel::onDuplicatePolicySelected,
        onConfirmImport = viewModel::onConfirmImport,
        onReset = viewModel::onReset,
        modifier = modifier,
    )
}

/** 无状态导入页内容（交互测试可直接驱动任意 [DictionaryImportUiState]）。 */
@Composable
fun DictionaryImportContent(
    state: DictionaryImportUiState,
    onBack: () -> Unit,
    onPickFile: () -> Unit,
    onEncodingSelected: (TextEncoding?) -> Unit,
    onDuplicatePolicySelected: (DuplicateDictPolicy) -> Unit,
    onConfirmImport: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag(LookupTags.IMPORT_SCREEN),
    ) {
        WordTopBar(
            title = "导入词典",
            subtitle = state.documentName ?: "灵格斯 TXT 源格式（.ldf / .txt）",
            onBack = onBack,
            backTestTag = LookupTags.IMPORT_BACK,
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val error = state.errorMessage
            if (!error.isNullOrBlank()) {
                Text(
                    text = error,
                    modifier = Modifier.testTag(LookupTags.IMPORT_ERROR),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            when (state.phase) {
                DictionaryImportPhase.IDLE -> ImportIdlePanel(onPickFile = onPickFile)
                DictionaryImportPhase.LOADING -> Text(
                    text = "正在读取并解析文件…",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp)
                        .testTag(LookupTags.IMPORT_LOADING),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                DictionaryImportPhase.PREVIEW -> {
                    val preview = state.preview
                    if (preview == null) {
                        WordPillButton(
                            label = "重新选择文件",
                            onClick = onReset,
                            modifier = Modifier.testTag(LookupTags.IMPORT_RESET),
                            kind = WordPillKind.SECONDARY,
                        )
                    } else {
                        ImportPreviewBody(
                            preview = preview,
                            state = state,
                            onEncodingSelected = onEncodingSelected,
                            onDuplicatePolicySelected = onDuplicatePolicySelected,
                            onConfirmImport = onConfirmImport,
                            onReset = onReset,
                        )
                    }
                }
                DictionaryImportPhase.IMPORTING -> Text(
                    text = "正在导入《${state.preview?.title.orEmpty()}》…",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp)
                        .testTag(LookupTags.IMPORT_IMPORTING),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                DictionaryImportPhase.OUTCOME -> {
                    val outcome = state.outcome
                    if (outcome == null) {
                        WordPillButton(
                            label = "重新选择文件",
                            onClick = onReset,
                            modifier = Modifier.testTag(LookupTags.IMPORT_RESET),
                            kind = WordPillKind.SECONDARY,
                        )
                    } else {
                        ImportOutcomeBody(
                            outcome = outcome,
                            onDone = onBack,
                            onAgain = onReset,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ImportIdlePanel(onPickFile: () -> Unit) {
    WordSection(title = "选择词典文件", modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "选择灵格斯 TXT 源格式词典文件（.ldf / .txt）：解析失败的行会被跳过并列出，不中断整库导入。" +
                "仅读取所选文件，不联网、无需存储权限。",
            modifier = Modifier.testTag(LookupTags.IMPORT_PICK_HINT),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        WordPillButton(
            label = "选择文件",
            onClick = onPickFile,
            modifier = Modifier.testTag(LookupTags.IMPORT_PICK_FILE),
            kind = WordPillKind.PRIMARY,
        )
    }
}

@Composable
private fun ImportPreviewBody(
    preview: DictionaryImportPreviewUi,
    state: DictionaryImportUiState,
    onEncodingSelected: (TextEncoding?) -> Unit,
    onDuplicatePolicySelected: (DuplicateDictPolicy) -> Unit,
    onConfirmImport: () -> Unit,
    onReset: () -> Unit,
) {
    val selectedEncoding = LookupImportEncodingOption.fromForcedEncoding(state.forcedEncoding)
    WordSection(title = "文本编码", modifier = Modifier.fillMaxWidth(), tag = LookupTags.IMPORT_ENCODING_ROW) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf(LookupImportEncodingOption.AUTO, LookupImportEncodingOption.UTF_8).forEach { option ->
                    WordPillButton(
                        label = option.label,
                        onClick = { onEncodingSelected(option.forcedEncoding) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag(option.testTag),
                        kind = if (option == selectedEncoding) WordPillKind.PRIMARY else WordPillKind.SECONDARY,
                        enabled = !state.busy,
                        minHeight = 44,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf(LookupImportEncodingOption.UTF_16_LE, LookupImportEncodingOption.UTF_16_BE).forEach { option ->
                    WordPillButton(
                        label = option.label,
                        onClick = { onEncodingSelected(option.forcedEncoding) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag(option.testTag),
                        kind = if (option == selectedEncoding) WordPillKind.PRIMARY else WordPillKind.SECONDARY,
                        enabled = !state.busy,
                        minHeight = 44,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }
        val decodingText = if (preview.hasDecodingInfo) {
            "编码：${preview.encodingLabel} · 异常字节：${preview.malformedByteCount}" +
                if (preview.hadMalformedBytes) "（已替换为 U+FFFD，可切换编码重新预览）" else "（无坏字节）"
        } else {
            "编码：${preview.encodingLabel}"
        }
        Text(
            text = decodingText,
            modifier = Modifier.testTag(LookupTags.IMPORT_DECODING),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    WordSection(title = "词典信息", modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "标题：${preview.title.ifBlank { "（未识别标题）" }}",
            modifier = Modifier.testTag(LookupTags.IMPORT_TITLE),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "描述：${preview.description.ifBlank { "未填写" }}",
            modifier = Modifier.testTag(LookupTags.IMPORT_DESCRIPTION),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "作者：${preview.author.ifBlank { "未填写" }}",
            modifier = Modifier.testTag(LookupTags.IMPORT_AUTHOR),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "邮箱：${preview.email.ifBlank { "未填写" }}",
            modifier = Modifier.testTag(LookupTags.IMPORT_EMAIL),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "网站：${preview.website.ifBlank { "未填写" }}",
            modifier = Modifier.testTag(LookupTags.IMPORT_WEBSITE),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "版权：${preview.copyright.ifBlank { "未填写" }}",
            modifier = Modifier.testTag(LookupTags.IMPORT_COPYRIGHT),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "词条数：${preview.entryCount}",
            modifier = Modifier.testTag(LookupTags.IMPORT_ENTRY_COUNT),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "失败行数：${preview.failureCount}",
            modifier = Modifier.testTag(LookupTags.IMPORT_FAILURE_COUNT),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = if (preview.failureCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "预览时间：${preview.previewedAtLabel}",
            modifier = Modifier.testTag(LookupTags.IMPORT_PREVIEWED_AT),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    WordSection(title = "解析统计", modifier = Modifier.fillMaxWidth(), tag = LookupTags.IMPORT_STATS) {
        preview.stats.displayLines.forEach { line ->
            Text(
                text = line,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    val rejection = preview.rejectionMessage
    if (rejection != null) {
        WordSection(title = "无法导入", modifier = Modifier.fillMaxWidth(), tag = LookupTags.IMPORT_REJECTION) {
            Text(
                text = rejection,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }

    if (preview.hasDuplicateTitle) {
        WordSection(title = "同名词典已存在", modifier = Modifier.fillMaxWidth(), tag = LookupTags.IMPORT_DUPLICATE) {
            val copyrightPart = preview.duplicateCopyright?.let { "，现有版权：$it" }.orEmpty()
            Text(
                text = "同名《${preview.duplicateTitle.orEmpty()}》已存在（现有 ${preview.duplicateEntryCount ?: 0} 条词条$copyrightPart）。" +
                    "请选择处理方式：",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val selected = state.duplicatePolicy
                WordPillButton(
                    label = "跳过（保留现有）",
                    onClick = { onDuplicatePolicySelected(DuplicateDictPolicy.SKIP) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag(LookupTags.IMPORT_POLICY_SKIP),
                    kind = if (selected == DuplicateDictPolicy.SKIP) WordPillKind.PRIMARY else WordPillKind.SECONDARY,
                    enabled = !state.busy,
                    minHeight = 44,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                )
                WordPillButton(
                    label = "覆盖（删除旧词典）",
                    onClick = { onDuplicatePolicySelected(DuplicateDictPolicy.OVERWRITE) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag(LookupTags.IMPORT_POLICY_OVERWRITE),
                    kind = if (selected == DuplicateDictPolicy.OVERWRITE) WordPillKind.PRIMARY else WordPillKind.SECONDARY,
                    enabled = !state.busy,
                    minHeight = 44,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }

    if (preview.failures.isNotEmpty()) {
        WordSection(
            title = "失败行（${preview.failureCount}）",
            modifier = Modifier.fillMaxWidth(),
            tag = LookupTags.IMPORT_FAILURES,
        ) {
            preview.failures.take(MAX_FAILURE_ROWS).forEachIndexed { index, failure ->
                Text(
                    text = failure.summary,
                    modifier = Modifier.testTag(LookupTags.importFailure(index)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (preview.failures.size > MAX_FAILURE_ROWS) {
                Text(
                    text = "… 另有 ${preview.failures.size - MAX_FAILURE_ROWS} 条失败行未展开",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (preview.importable) {
        WordSection(title = "将要执行的动作", modifier = Modifier.fillMaxWidth()) {
            Text(
                text = preview.decisionLabel(state.duplicatePolicy),
                modifier = Modifier.testTag(LookupTags.IMPORT_DECISION),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WordPillButton(
            label = if (preview.hasDuplicateTitle && state.duplicatePolicy == DuplicateDictPolicy.OVERWRITE) {
                "确认覆盖并导入"
            } else {
                "确认导入"
            },
            onClick = onConfirmImport,
            modifier = Modifier
                .weight(1f)
                .testTag(LookupTags.IMPORT_CONFIRM),
            kind = WordPillKind.PRIMARY,
            enabled = preview.importable && !state.busy,
        )
        WordPillButton(
            label = "重新选择",
            onClick = onReset,
            modifier = Modifier.testTag(LookupTags.IMPORT_RESET),
            kind = WordPillKind.SECONDARY,
            enabled = !state.busy,
        )
    }
}

@Composable
private fun ImportOutcomeBody(
    outcome: DictionaryImportOutcomeUi,
    onDone: () -> Unit,
    onAgain: () -> Unit,
) {
    val statusColor = when (outcome.status) {
        ExtensionImportStatus.IMPORTED -> MaterialTheme.colorScheme.primary
        ExtensionImportStatus.SKIPPED_DUPLICATE -> MaterialTheme.colorScheme.onSurfaceVariant
        ExtensionImportStatus.REJECTED -> MaterialTheme.colorScheme.error
    }
    WordSection(title = "导入结果", modifier = Modifier.fillMaxWidth(), tag = LookupTags.IMPORT_OUTCOME) {
        Text(
            text = outcome.statusLabel,
            modifier = Modifier.testTag(LookupTags.IMPORT_OUTCOME_STATUS),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = statusColor,
        )
        Text(
            text = outcome.message,
            modifier = Modifier.testTag(LookupTags.IMPORT_OUTCOME_MESSAGE),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "词条数：${outcome.entryCount}",
            modifier = Modifier.testTag(LookupTags.IMPORT_OUTCOME_ENTRIES),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val replaced = outcome.replacedEntryCount
        if (replaced != null) {
            Text(
                text = "替换旧词典词条数：$replaced",
                modifier = Modifier.testTag(LookupTags.IMPORT_OUTCOME_REPLACED),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = "失败行数：${outcome.failureCount}（跳过非空物理行：${outcome.skippedLineCount}）",
            modifier = Modifier.testTag(LookupTags.IMPORT_OUTCOME_FAILURES),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val reason = outcome.reason
        if (!reason.isNullOrBlank()) {
            Text(
                text = "原因：$reason",
                modifier = Modifier.testTag(LookupTags.IMPORT_OUTCOME_REASON),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = "完成时间：${outcome.finishedAtLabel}",
            modifier = Modifier.testTag(LookupTags.IMPORT_OUTCOME_TIME),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (outcome.failures.isNotEmpty()) {
            outcome.failures.take(MAX_FAILURE_ROWS).forEachIndexed { index, failure ->
                Text(
                    text = failure.summary,
                    modifier = Modifier.testTag(LookupTags.importOutcomeFailure(index)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (outcome.failures.size > MAX_FAILURE_ROWS) {
                Text(
                    text = "… 另有 ${outcome.failures.size - MAX_FAILURE_ROWS} 条失败行未展开",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WordPillButton(
            label = "完成",
            onClick = onDone,
            modifier = Modifier
                .weight(1f)
                .testTag(LookupTags.IMPORT_DONE),
            kind = WordPillKind.PRIMARY,
        )
        WordPillButton(
            label = "再导入一份",
            onClick = onAgain,
            modifier = Modifier.testTag(LookupTags.IMPORT_AGAIN),
            kind = WordPillKind.SECONDARY,
        )
    }
}
