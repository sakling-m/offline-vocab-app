package com.personal.offlinevocab.feature.library.ui.importer

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.personal.offlinevocab.core.model.CustomBookImportPreview
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.feature.library.LibraryNavigator
import com.personal.offlinevocab.feature.library.LibraryTags
import com.personal.offlinevocab.feature.library.importer.ImportRules
import com.personal.offlinevocab.feature.library.importer.ImportSource
import com.personal.offlinevocab.feature.library.importer.ImportValidationError
import com.personal.offlinevocab.feature.library.ui.GlassTextField
import com.personal.offlinevocab.feature.library.ui.LibraryButton
import com.personal.offlinevocab.feature.library.ui.LibraryButtonKind
import com.personal.offlinevocab.feature.library.ui.LibraryConfirmDialog
import com.personal.offlinevocab.feature.library.ui.LibraryInfoRow
import com.personal.offlinevocab.feature.library.ui.LibraryMessage
import com.personal.offlinevocab.feature.library.ui.LibrarySectionTitle
import com.personal.offlinevocab.feature.library.ui.LibraryTopBar
import com.personal.offlinevocab.ui.components.LiquidGlassSurface
import com.personal.offlinevocab.ui.theme.LiquidGlassTokens
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A07 导入页路由入口（A15 在 `Routes.BOOK_IMPORT` 注册）。
 * 文件来源使用 SAF `OpenDocument` 读取字节后交由 [BookImportViewModel.onDocumentLoaded] 解码解析；
 * 粘贴来源直接在文本框中编辑并实时预览。
 */
@Composable
fun BookImportRoute(
    bookRepository: BookRepository,
    navigator: LibraryNavigator,
    modifier: Modifier = Modifier,
) {
    val viewModel: BookImportViewModel = viewModel(
        key = "library_book_import",
        factory = viewModelFactory {
            initializer { BookImportViewModel(bookRepository) }
        },
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingSource by remember { mutableStateOf(ImportSource.TXT) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val chosenSource = pendingSource
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val resolver = context.contentResolver
                        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: error("无法读取所选文件")
                        val displayName = queryDisplayName(resolver, uri)
                            ?: uri.lastPathSegment
                            ?: "import.${chosenSource.name.lowercase()}"
                        displayName to bytes
                    }
                }
                result.onSuccess { (name, bytes) -> viewModel.onDocumentLoaded(name, bytes, chosenSource) }
                    .onFailure { e -> viewModel.onDocumentError(e.message ?: "无法读取所选文件") }
            }
        }
    }
    BookImportContent(
        state = state,
        modifier = modifier,
        onBack = navigator::back,
        onSourceSelected = viewModel::selectSource,
        onPickFile = { source ->
            pendingSource = source
            picker.launch(arrayOf("*/*"))
        },
        onTextChange = viewModel::onTextChanged,
        onBookNameChange = viewModel::onBookNameChange,
        onBbdcSourceChange = viewModel::setBbdcSource,
        onConfirm = { viewModel.confirmImport(replaceExisting = false) },
        onOverwrite = { viewModel.confirmImport(replaceExisting = true) },
        onReset = viewModel::resetForm,
        onViewPlan = { bookId -> navigator.openBookPlan(bookId) },
    )
}

private fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? = runCatching {
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (!cursor.moveToFirst()) return@use null
        val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (index >= 0) cursor.getString(index) else null
    }
}.getOrNull()

@Composable
fun BookImportContent(
    state: BookImportUiState,
    onBack: () -> Unit,
    onSourceSelected: (ImportSource) -> Unit,
    onPickFile: (ImportSource) -> Unit,
    onTextChange: (String) -> Unit,
    onBookNameChange: (String) -> Unit,
    onBbdcSourceChange: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onOverwrite: () -> Unit,
    onReset: () -> Unit,
    onViewPlan: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    var showOverwriteDialog by remember { mutableStateOf(false) }
    val editingEnabled = state.phase != ImportPhase.IMPORTING

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .imePadding()
            .testTag(LibraryTags.IMPORT_SCREEN),
    ) {
        LibraryTopBar(
            title = "导入词书",
            subtitle = "TXT / CSV / TSV / 粘贴 → 预览识别率 → 保存为自定义词书",
            modifier = Modifier.padding(horizontal = 14.dp),
            onBack = onBack,
        )
        if (!state.message.isNullOrBlank()) {
            LibraryMessage(
                text = state.message,
                isError = state.phase == ImportPhase.ERROR || state.phase == ImportPhase.SKIPPED_EXISTING,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "source") {
                SourceSelector(state = state, onSourceSelected = onSourceSelected)
            }
            item(key = "input") {
                ImportInputCard(
                    state = state,
                    editingEnabled = editingEnabled,
                    onPickFile = onPickFile,
                    onTextChange = onTextChange,
                )
            }
            item(key = "name") {
                ImportNameCard(
                    state = state,
                    editingEnabled = editingEnabled,
                    onBookNameChange = onBookNameChange,
                    onBbdcSourceChange = onBbdcSourceChange,
                )
            }
            if (state.previewing) {
                item(key = "previewing") {
                    ImportPanel(title = "导入预览") {
                        Text(
                            text = "正在分析识别率…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (!state.previewError.isNullOrBlank()) {
                item(key = "preview-error") {
                    LibraryMessage(text = "预览失败：${state.previewError}", isError = true)
                }
            }
            state.preview?.let { preview ->
                item(key = "preview") {
                    PreviewPanel(
                        preview = preview,
                        skippedLines = state.skippedLines,
                        validationError = state.validationError,
                    )
                }
            }
            item(key = "help") {
                FormatHelpCard()
            }
            if (state.phase == ImportPhase.IMPORTED && state.result != null) {
                item(key = "result") {
                    ImportResultPanel(
                        state = state,
                        onViewPlan = onViewPlan,
                        onReset = onReset,
                    )
                }
            } else if (state.preview != null) {
                item(key = "actions") {
                    ImportActionRow(
                        state = state,
                        onConfirm = onConfirm,
                        onOverwriteRequest = { showOverwriteDialog = true },
                    )
                }
            }
        }
    }

    if (showOverwriteDialog) {
        LibraryConfirmDialog(
            title = "覆盖同名词书？",
            message = "将替换已有同名词书的词表，并清空它的学习进度与单元范围；单词与复习记录保留。",
            confirmLabel = "确认覆盖",
            dismissLabel = "取消",
            destructive = true,
            onConfirm = {
                showOverwriteDialog = false
                onOverwrite()
            },
            onDismiss = { showOverwriteDialog = false },
        )
    }
}

@Composable
private fun SourceSelector(
    state: BookImportUiState,
    onSourceSelected: (ImportSource) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ImportSource.entries.forEach { source ->
            LibraryButton(
                label = source.label,
                onClick = { onSourceSelected(source) },
                modifier = Modifier
                    .weight(1f)
                    .testTag(LibraryTags.importSource(source.name)),
                kind = if (source == state.source) LibraryButtonKind.PRIMARY else LibraryButtonKind.SECONDARY,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun ImportPanel(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    LiquidGlassSurface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(LiquidGlassTokens.CardCorner),
        style = glass.regular,
        contentPadding = PaddingValues(20.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colorScheme.onSurface,
            )
            content()
        }
    }
}

@Composable
private fun ImportInputCard(
    state: BookImportUiState,
    editingEnabled: Boolean,
    onPickFile: (ImportSource) -> Unit,
    onTextChange: (String) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    ImportPanel(title = if (state.source.isFileSource) "选择${state.source.label}文件" else "粘贴词表") {
        if (state.source.isFileSource) {
            Text(
                text = when (state.source) {
                    ImportSource.TXT -> "每行一个单词与释义：支持 Tab、|、逗号、=、冒号、两个以上空格等分隔。"
                    ImportSource.CSV -> "单词,释义；支持引号与不背单词 takeout 的 序号,单词,释义 三列格式（GBK/UTF-8 自动识别）。"
                    ImportSource.TSV -> "单词<Tab>释义；兼容 序号<Tab>单词<Tab>释义。"
                    ImportSource.PASTE -> ""
                },
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant,
            )
            LibraryButton(
                label = if (state.pickedFileName == null) "选择文件" else "重新选择文件",
                onClick = { onPickFile(state.source) },
                modifier = Modifier.fillMaxWidth().testTag(LibraryTags.IMPORT_PICK_FILE),
                kind = LibraryButtonKind.PRIMARY,
                enabled = editingEnabled,
            )
            if (state.pickedFileName != null) {
                Text(
                    text = "已读取：${state.pickedFileName}（${state.decodedCharset ?: "UTF-8"}，${state.recordCount} 条记录，忽略 ${state.skippedLines} 行）",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = colorScheme.onSurface,
                    modifier = Modifier.testTag(LibraryTags.IMPORT_FILE_INFO),
                )
            } else {
                Text(
                    text = "尚未选择文件；读取后自动解码（UTF-8 / UTF-16 / GBK）并预览识别率。",
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }
        } else {
            GlassTextField(
                value = state.rawText,
                onValueChange = onTextChange,
                placeholder = "粘贴词表，每行一个单词与释义，例如：\napple\t苹果\nabandon, v. 放弃",
                singleLine = false,
                minLines = 6,
                maxLines = 12,
                enabled = editingEnabled,
                testTag = LibraryTags.IMPORT_PASTE_FIELD,
            )
            Text(
                text = if (state.rawText.isBlank()) {
                    "粘贴后自动解析并预览识别率"
                } else {
                    "已解析 ${state.recordCount} 条记录，忽略 ${state.skippedLines} 行（空行 / # 注释 / 表头）"
                },
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ImportNameCard(
    state: BookImportUiState,
    editingEnabled: Boolean,
    onBookNameChange: (String) -> Unit,
    onBbdcSourceChange: (Boolean) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    ImportPanel(title = "词书信息") {
        GlassTextField(
            value = state.bookName,
            onValueChange = onBookNameChange,
            placeholder = "词书名（如：不背单词生词本）",
            enabled = editingEnabled,
            testTag = LibraryTags.IMPORT_NAME_FIELD,
        )
        val nameError = state.validationError == ImportValidationError.NAME_BLANK
        if (nameError) {
            Text(
                text = ImportRules.message(ImportValidationError.NAME_BLANK),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = colorScheme.error,
                modifier = Modifier.testTag(LibraryTags.IMPORT_VALIDATION_ERROR),
            )
        }
        Text(
            text = "来源标记（仅用于区分词书来源，导入流程完全相同）",
            style = MaterialTheme.typography.bodySmall,
            color = colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LibraryButton(
                label = "普通导入",
                onClick = { onBbdcSourceChange(false) },
                modifier = Modifier.weight(1f),
                kind = if (!state.bbdcSource) LibraryButtonKind.PRIMARY else LibraryButtonKind.SECONDARY,
                enabled = editingEnabled,
            )
            LibraryButton(
                label = "不背单词迁移",
                onClick = { onBbdcSourceChange(true) },
                modifier = Modifier.weight(1f).testTag(LibraryTags.IMPORT_BBDC_TOGGLE),
                kind = if (state.bbdcSource) LibraryButtonKind.PRIMARY else LibraryButtonKind.SECONDARY,
                enabled = editingEnabled,
            )
        }
    }
}

@Composable
private fun PreviewPanel(
    preview: CustomBookImportPreview,
    skippedLines: Int,
    validationError: ImportValidationError?,
) {
    val colorScheme = MaterialTheme.colorScheme
    ImportPanel(title = "导入预览", modifier = Modifier.testTag(LibraryTags.IMPORT_PREVIEW_CARD)) {
        LibraryInfoRow("总输入行数", "${preview.totalInput}")
        LibraryInfoRow("有效唯一词", "${preview.validUniqueCount}")
        LibraryInfoRow(
            label = "词典识别率",
            value = "${ImportRules.recognizedPercent(preview.recognizedRate)}%（已收录 ${preview.matchedEcdictCount} / ${preview.validUniqueCount}）",
        )
        LibraryInfoRow("需新建词（词典未收录）", "${preview.newWordCount}（保留导入释义）")
        LibraryInfoRow("重复词（已去重）", "${preview.duplicateCount}")
        LibraryInfoRow("无效行（缺单词或释义）", "${preview.invalidCount}")
        LibraryInfoRow("忽略行（空行/注释/表头）", "$skippedLines")
        if (preview.matchedSamples.isNotEmpty()) {
            Text(
                text = "已收录示例：${preview.matchedSamples.joinToString("、")}",
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
            )
        }
        if (preview.newSamples.isNotEmpty()) {
            Text(
                text = "未收录示例：${preview.newSamples.joinToString("、")}",
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
            )
        }
        if (validationError == ImportValidationError.NO_VALID_WORDS || validationError == ImportValidationError.EXCEEDS_LIMIT) {
            Text(
                text = ImportRules.message(validationError, preview.validUniqueCount),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = colorScheme.error,
                modifier = Modifier.testTag(LibraryTags.IMPORT_VALIDATION_ERROR),
            )
        }
    }
}

@Composable
private fun FormatHelpCard() {
    val colorScheme = MaterialTheme.colorScheme
    ImportPanel(title = "支持的行格式", modifier = Modifier.testTag(LibraryTags.IMPORT_FORMAT_HELP)) {
        Text(
            text = listOf(
                "单词<Tab>释义（TSV，第 3 列忽略；兼容 序号<Tab>单词<Tab>释义）",
                "单词|释义[|例句]（第 3 列例句忽略）",
                "单词,释义（CSV，支持引号与引号内逗号；兼容 序号,单词,释义）",
                "单词=释义",
                "单词:释义 / 单词：释义",
                "单词    释义（两个及以上空格）",
            ).joinToString("\n"),
            style = MaterialTheme.typography.bodyMedium,
            color = colorScheme.onSurfaceVariant,
        )
        Text(
            text = "规则：以 # 开头的行与空行、表头行忽略；拼写与释义都去除首尾空白与成对引号；大小写不敏感去重；单书最多 ${ImportRules.MAX_WORDS} 个有效唯一词。",
            style = MaterialTheme.typography.bodySmall,
            color = colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ImportActionRow(
    state: BookImportUiState,
    onConfirm: () -> Unit,
    onOverwriteRequest: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    if (state.phase == ImportPhase.SKIPPED_EXISTING) {
        ImportPanel(title = "同名词书已存在") {
            Text(
                text = "默认不会覆盖同名自定义词书，本次未写入任何数据。可修改词书名后重新保存，或覆盖已有词书。",
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant,
            )
            LibraryButton(
                label = "覆盖已有词书",
                onClick = onOverwriteRequest,
                modifier = Modifier.fillMaxWidth().testTag(LibraryTags.IMPORT_OVERWRITE),
                kind = LibraryButtonKind.DANGER,
            )
        }
        return
    }
    val importing = state.phase == ImportPhase.IMPORTING
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LibraryButton(
            label = if (importing) "正在导入…" else "保存词书",
            onClick = onConfirm,
            modifier = Modifier.fillMaxWidth().testTag(LibraryTags.IMPORT_CONFIRM),
            kind = LibraryButtonKind.PRIMARY,
            enabled = state.canConfirm && !importing,
        )
        Text(
            text = "保存后生成自定义词书，可直接进入学习；词典未收录的词会保留导入释义。",
            style = MaterialTheme.typography.bodySmall,
            color = colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ImportResultPanel(
    state: BookImportUiState,
    onViewPlan: (Long) -> Unit,
    onReset: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val result = state.result ?: return
    ImportPanel(title = "导入完成", modifier = Modifier.testTag(LibraryTags.IMPORT_RESULT_CARD)) {
        LibraryInfoRow("词书名", result.book.name)
        LibraryInfoRow("本次导入", "${result.importedCount} 词")
        LibraryInfoRow("复用已有词", "${result.reusedEcdictCount} 词")
        LibraryInfoRow("新建导入词（词典未收录）", "${result.createdWordCount} 词")
        LibraryInfoRow("重复跳过", "${result.duplicateCount} 词")
        LibraryInfoRow("无效行", "${result.invalidCount} 行")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LibraryButton(
                label = "查看学习计划",
                onClick = { onViewPlan(result.book.id) },
                modifier = Modifier.weight(1f).testTag(LibraryTags.IMPORT_VIEW_PLAN),
                kind = LibraryButtonKind.PRIMARY,
            )
            LibraryButton(
                label = "继续导入",
                onClick = onReset,
                modifier = Modifier.weight(1f).testTag(LibraryTags.IMPORT_CONTINUE),
                kind = LibraryButtonKind.SECONDARY,
            )
        }
        Text(
            text = "已生成的词书可在「词书」页查看、设为当前词书并开始学习。",
            style = MaterialTheme.typography.bodySmall,
            color = colorScheme.onSurfaceVariant,
        )
    }
}
