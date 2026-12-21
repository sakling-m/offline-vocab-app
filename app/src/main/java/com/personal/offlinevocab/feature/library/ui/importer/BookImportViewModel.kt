package com.personal.offlinevocab.feature.library.ui.importer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.offlinevocab.core.model.BookSource
import com.personal.offlinevocab.core.model.CustomBookImportPreview
import com.personal.offlinevocab.core.model.CustomBookImportRequest
import com.personal.offlinevocab.core.model.CustomBookImportResult
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.feature.library.importer.CustomBookImportParser
import com.personal.offlinevocab.feature.library.importer.ImportRules
import com.personal.offlinevocab.feature.library.importer.ImportSource
import com.personal.offlinevocab.feature.library.importer.ImportTextDecoder
import com.personal.offlinevocab.feature.library.importer.ImportValidationError
import com.personal.offlinevocab.feature.library.importer.ParsedImport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ImportPhase { IDLE, IMPORTING, IMPORTED, SKIPPED_EXISTING, ERROR }

data class BookImportUiState(
    val source: ImportSource = ImportSource.TXT,
    val rawText: String = "",
    val pickedFileName: String? = null,
    val decodedCharset: String? = null,
    val bookName: String = "",
    val bbdcSource: Boolean = false,
    val recordCount: Int = 0,
    val skippedLines: Int = 0,
    val preview: CustomBookImportPreview? = null,
    val previewing: Boolean = false,
    val previewError: String? = null,
    val phase: ImportPhase = ImportPhase.IDLE,
    val result: CustomBookImportResult? = null,
    val message: String? = null,
) {
    val validationError: ImportValidationError?
        get() = ImportRules.validate(bookName, preview)

    val canConfirm: Boolean
        get() = preview != null && validationError == null &&
            phase != ImportPhase.IMPORTING && phase != ImportPhase.IMPORTED && phase != ImportPhase.SKIPPED_EXISTING
}

/**
 * 导入页 ViewModel：粘贴/文件 → 解析 → `previewCustomBook` 预览识别率 → `importCustomBook` 确认导入。
 * 支持同名冲突（替换 / 跳过）与覆盖已有词书；所有去重/无效/上限判定以仓库与 A01 口径为准。
 */
class BookImportViewModel(
    private val bookRepository: BookRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(BookImportUiState())
    val state: StateFlow<BookImportUiState> = _state.asStateFlow()

    private var parsed: ParsedImport? = null
    private var previewJob: Job? = null

    fun selectSource(source: ImportSource) {
        val current = _state.value
        if (current.source == source) return
        previewJob?.cancel()
        parsed = null
        _state.value = BookImportUiState(
            source = source,
            bookName = current.bookName,
            bbdcSource = current.bbdcSource,
        )
    }

    fun onTextChanged(text: String) {
        val current = _state.value
        if (current.source != ImportSource.PASTE) return
        _state.value = current.copy(
            rawText = text,
            pickedFileName = null,
            decodedCharset = null,
            phase = ImportPhase.IDLE,
            result = null,
            message = null,
            previewError = null,
        )
        schedulePreview(text, ImportSource.PASTE)
    }

    fun onBookNameChange(name: String) {
        val current = _state.value
        _state.value = current.copy(
            bookName = name,
            message = null,
            phase = if (current.phase == ImportPhase.SKIPPED_EXISTING || current.phase == ImportPhase.ERROR) {
                ImportPhase.IDLE
            } else {
                current.phase
            },
        )
    }

    fun setBbdcSource(enabled: Boolean) {
        _state.value = _state.value.copy(bbdcSource = enabled)
    }

    fun onDocumentError(message: String) {
        _state.update { it.copy(phase = ImportPhase.ERROR, message = message) }
    }

    /** 文件读取完成后的字节流入口：解码（UTF-8 / UTF-16 / GBK 自动）→ 解析 → 预览。 */
    fun onDocumentLoaded(fileName: String, bytes: ByteArray, source: ImportSource) {
        val actualSource = if (source == ImportSource.PASTE) ImportSource.TXT else source
        val decoded = try {
            ImportTextDecoder.decode(bytes)
        } catch (e: Exception) {
            _state.update { it.copy(phase = ImportPhase.ERROR, message = "无法解码文件：${e.message ?: "未知编码"}") }
            return
        }
        val current = _state.value
        val name = if (current.bookName.isBlank()) ImportRules.suggestBookName(fileName) else current.bookName
        _state.value = current.copy(
            source = actualSource,
            rawText = decoded.text,
            pickedFileName = fileName,
            decodedCharset = decoded.charsetLabel,
            bookName = name,
            phase = ImportPhase.IDLE,
            result = null,
            message = null,
            previewError = null,
        )
        schedulePreview(decoded.text, actualSource)
    }

    private fun schedulePreview(text: String, source: ImportSource) {
        previewJob?.cancel()
        if (text.isBlank()) {
            parsed = null
            _state.update {
                it.copy(preview = null, previewing = false, recordCount = 0, skippedLines = 0, previewError = null)
            }
            return
        }
        val outcome = CustomBookImportParser.parse(text, source)
        parsed = outcome
        _state.update {
            it.copy(
                preview = null,
                previewing = true,
                recordCount = outcome.recordCount,
                skippedLines = outcome.skippedLines,
                previewError = null,
            )
        }
        previewJob = viewModelScope.launch {
            try {
                val preview = bookRepository.previewCustomBook(outcome.entries)
                if (_state.value.source == source && _state.value.rawText == text) {
                    _state.update { it.copy(preview = preview, previewing = false, previewError = null) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (_state.value.source == source && _state.value.rawText == text) {
                    _state.update {
                        it.copy(preview = null, previewing = false, previewError = e.message ?: "预览失败")
                    }
                }
            }
        }
    }

    /**
     * 确认导入（默认 replaceExisting=false：同名自定义词书已存在时不写库并返回 skippedExisting=true）。
     * [replaceExisting] 仅在同名冲突后由「覆盖已有词书」调用。
     */
    fun confirmImport(replaceExisting: Boolean = false) {
        val current = _state.value
        val entries = parsed?.entries
        if (entries == null) {
            _state.update {
                it.copy(phase = ImportPhase.ERROR, message = ImportRules.message(ImportValidationError.NO_INPUT))
            }
            return
        }
        val validation = ImportRules.validate(current.bookName, current.preview)
        if (validation != null) {
            _state.update {
                it.copy(
                    phase = ImportPhase.ERROR,
                    message = ImportRules.message(validation, current.preview?.validUniqueCount ?: 0),
                )
            }
            return
        }
        val request = CustomBookImportRequest(
            name = current.bookName.trim(),
            entries = entries,
            source = if (current.bbdcSource) BookSource.BBDC_EXPORT else BookSource.IMPORT,
            replaceExisting = replaceExisting,
        )
        _state.update { it.copy(phase = ImportPhase.IMPORTING, message = null) }
        viewModelScope.launch {
            try {
                val result = bookRepository.importCustomBook(request)
                _state.update {
                    it.copy(
                        phase = if (result.skippedExisting) ImportPhase.SKIPPED_EXISTING else ImportPhase.IMPORTED,
                        result = result,
                        message = if (result.skippedExisting) {
                            "同名词书「${result.book.name}」已存在，本次未写入任何数据"
                        } else {
                            null
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(phase = ImportPhase.ERROR, message = e.message ?: "导入失败，请重试") }
            }
        }
    }

    /** 清空当前输入与结果，保留来源类型与来源标记（「继续导入」）。 */
    fun resetForm() {
        previewJob?.cancel()
        parsed = null
        val current = _state.value
        _state.value = BookImportUiState(source = current.source, bbdcSource = current.bbdcSource)
    }
}
