package com.personal.offlinevocab.feature.lookup.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.DuplicateDictPolicy
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.feature.lookup.data.ExtensionDictionaryImportService
import com.personal.offlinevocab.feature.lookup.data.ExtensionDictionaryPreview
import com.personal.offlinevocab.feature.lookup.data.TextEncoding
import com.personal.offlinevocab.feature.lookup.domain.mapDictionaryImportOutcome
import com.personal.offlinevocab.feature.lookup.domain.mapDictionaryImportPreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A11b 扩展词典导入页 ViewModel（SAF 读取 → IO 解析预览 → 手动编码重试 → 重复策略 → 确认导入 → 结果反馈）。
 *
 * - 文件读取（[onDocumentPicked] 的 `readBytes` 回调）、解析预览与导入均在注入 [ioDispatcher] 上执行；
 * - [onBytesLoaded] 为字节入口（测试/复用直接注入字节，不经过 SAF）；
 * - 手动编码切换调用 `service.preview(bytes, forcedEncoding)`（保持同一份字节）；
 * - 预览被拒绝（`preview.rejection != null`）时禁用导入，[onConfirmImport] 直接忽略不写库；
 * - 导入前查重以 A11a 服务为准（同名由 preview.hasDuplicateTitle + decisionFor(SKIP/OVERWRITE) 展示）；
 * - 预览/结果时间由注入 [AppClock] 的时区格式化。
 */
class DictionaryImportViewModel(
    private val service: ExtensionDictionaryImportService,
    private val clock: AppClock = SystemAppClock(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _ui = MutableStateFlow(DictionaryImportUiState())
    val state: StateFlow<DictionaryImportUiState> = _ui.asStateFlow()

    private var documentBytes: ByteArray? = null
    private var currentPreview: ExtensionDictionaryPreview? = null
    private var loadSequence: Long = 0L
    private var importInFlight: Boolean = false

    /**
     * SAF 选择文档后调用：在 IO 调度器调用 `readBytes(uri)` 读取字节并进入自动编码预览。
     * `readBytes` 返回 null 表示无法读取（如 openInputStream 返回 null）。
     */
    fun onDocumentPicked(uri: Uri, readBytes: suspend (Uri) -> ByteArray?) {
        val sequence = ++loadSequence
        documentBytes = null
        currentPreview = null
        importInFlight = false
        _ui.value = DictionaryImportUiState(
            phase = DictionaryImportPhase.LOADING,
            documentName = uri.lastPathSegment,
            forcedEncoding = null,
            duplicatePolicy = DuplicateDictPolicy.SKIP,
            hasBytes = false,
        )
        viewModelScope.launch {
            try {
                val bytes = withContext(ioDispatcher) { readBytes(uri) }
                if (sequence != loadSequence) return@launch
                if (bytes == null) {
                    _ui.update {
                        it.copy(phase = DictionaryImportPhase.IDLE, errorMessage = "无法读取所选文件")
                    }
                    return@launch
                }
                documentBytes = bytes
                _ui.update { it.copy(hasBytes = true) }
                previewInternal(bytes, forcedEncoding = null, sequence = sequence, keepDuplicatePolicy = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (sequence != loadSequence) return@launch
                _ui.update {
                    it.copy(
                        phase = DictionaryImportPhase.IDLE,
                        errorMessage = "读取文件失败：${e.message ?: "未知错误"}",
                    )
                }
            }
        }
    }

    /** 直接加载字节（自动编码检测）预览；供测试/复用调用。 */
    fun onBytesLoaded(bytes: ByteArray, documentName: String? = null) {
        val sequence = ++loadSequence
        documentBytes = bytes
        currentPreview = null
        importInFlight = false
        _ui.value = DictionaryImportUiState(
            phase = DictionaryImportPhase.LOADING,
            documentName = documentName,
            forcedEncoding = null,
            duplicatePolicy = DuplicateDictPolicy.SKIP,
            hasBytes = true,
        )
        viewModelScope.launch {
            try {
                previewInternal(bytes, forcedEncoding = null, sequence = sequence, keepDuplicatePolicy = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (sequence != loadSequence) return@launch
                _ui.update {
                    it.copy(
                        phase = DictionaryImportPhase.PREVIEW,
                        preview = null,
                        errorMessage = "解析失败：${e.message ?: "未知错误"}",
                    )
                }
            }
        }
    }

    /** 手动切换编码（null=自动）重新预览同一份字节；无字节时忽略。 */
    fun onEncodingSelected(forcedEncoding: TextEncoding?) {
        val bytes = documentBytes ?: return
        val sequence = ++loadSequence
        currentPreview = null
        importInFlight = false
        _ui.update {
            it.copy(
                phase = DictionaryImportPhase.LOADING,
                forcedEncoding = forcedEncoding,
                preview = null,
                outcome = null,
                errorMessage = null,
            )
        }
        viewModelScope.launch {
            try {
                previewInternal(bytes, forcedEncoding, sequence, keepDuplicatePolicy = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (sequence != loadSequence) return@launch
                _ui.update {
                    it.copy(
                        phase = DictionaryImportPhase.PREVIEW,
                        preview = null,
                        errorMessage = "解析失败：${e.message ?: "未知错误"}",
                    )
                }
            }
        }
    }

    private suspend fun previewInternal(
        bytes: ByteArray,
        forcedEncoding: TextEncoding?,
        sequence: Long,
        keepDuplicatePolicy: Boolean,
    ) {
        val preview = withContext(ioDispatcher) { service.preview(bytes, forcedEncoding) }
        if (sequence != loadSequence) return
        currentPreview = preview
        val uiPreview = mapDictionaryImportPreview(preview, clock.zoneId())
        _ui.update { state ->
            state.copy(
                phase = DictionaryImportPhase.PREVIEW,
                preview = uiPreview,
                outcome = null,
                errorMessage = null,
                forcedEncoding = forcedEncoding,
                duplicatePolicy = if (keepDuplicatePolicy) state.duplicatePolicy else DuplicateDictPolicy.SKIP,
                hasBytes = true,
            )
        }
    }

    fun onDuplicatePolicySelected(policy: DuplicateDictPolicy) {
        _ui.update { it.copy(duplicatePolicy = policy) }
    }

    /** 确认导入（以当前预览 + 所选重复策略调用 `service.importFromPreview`）；被拒绝或未预览时忽略。 */
    fun onConfirmImport() {
        val state = _ui.value
        val previewUi = state.preview ?: return
        val rawPreview = currentPreview ?: return
        if (state.phase != DictionaryImportPhase.PREVIEW) return
        if (!previewUi.importable || importInFlight) return
        val policy = state.duplicatePolicy
        importInFlight = true
        _ui.update { it.copy(phase = DictionaryImportPhase.IMPORTING, errorMessage = null) }
        viewModelScope.launch {
            try {
                val outcome = withContext(ioDispatcher) { service.importFromPreview(rawPreview, policy) }
                val uiOutcome = mapDictionaryImportOutcome(outcome, clock.zoneId())
                _ui.update {
                    it.copy(
                        phase = DictionaryImportPhase.OUTCOME,
                        outcome = uiOutcome,
                        errorMessage = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update {
                    it.copy(
                        phase = DictionaryImportPhase.PREVIEW,
                        errorMessage = "导入失败：${e.message ?: "未知错误"}",
                    )
                }
            } finally {
                importInFlight = false
            }
        }
    }

    /** 重置到初始（选择文件）状态。 */
    fun onReset() {
        loadSequence++
        documentBytes = null
        currentPreview = null
        importInFlight = false
        _ui.value = DictionaryImportUiState()
    }

    override fun onCleared() {
        loadSequence++
        super.onCleared()
    }
}
