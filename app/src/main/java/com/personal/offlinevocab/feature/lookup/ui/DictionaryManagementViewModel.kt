package com.personal.offlinevocab.feature.lookup.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.offlinevocab.core.model.DictSource
import com.personal.offlinevocab.feature.lookup.data.ExtensionDictionaryImportService
import com.personal.offlinevocab.feature.lookup.domain.DefinitionMarkupRenderer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A11b 词典管理页 ViewModel：通过 A11a [ExtensionDictionaryImportService] 观察/操作扩展词典
 * （启用/禁用、上移/下移、删除（二次确认）、列表与统计）。
 *
 * - 列表由 `service.observeSources()` Flow 驱动（已按 sortOrder、id 排序并含 entryCount）；
 * - 删除必须先经 [onDeleteRequest] 进入待确认状态，再由 [onDeleteConfirm] 执行（级联删除词条）；
 * - 所有写操作在注入 [ioDispatcher] 上执行并防重入；Copyright/Description 用 [DefinitionMarkupRenderer]
 *   降级为可读纯文本（不执行 HTML）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DictionaryManagementViewModel(
    private val service: ExtensionDictionaryImportService,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _ui = MutableStateFlow(DictionaryManagementUiState())
    val state: StateFlow<DictionaryManagementUiState> = _ui.asStateFlow()

    private val retryTrigger = MutableStateFlow(0)
    private var actionInFlight: Boolean = false

    init {
        viewModelScope.launch {
            retryTrigger.flatMapLatest {
                service.observeSources()
                    .map<List<DictSource>, SourcesEvent> { SourcesEvent.Loaded(it) }
                    .catch { error ->
                        if (error is CancellationException) throw error
                        emit(SourcesEvent.Failed(error.message ?: "未知错误"))
                    }
            }.collect { event ->
                when (event) {
                    is SourcesEvent.Loaded -> applySources(event.sources)
                    is SourcesEvent.Failed -> _ui.update {
                        it.copy(mode = DictionaryListMode.ERROR, errorMessage = event.message)
                    }
                }
            }
        }
    }

    private fun applySources(sources: List<DictSource>) {
        val rows = sources.mapIndexed { index, source ->
            DictionaryRowUi(
                id = source.id,
                title = source.title,
                author = source.author.trim(),
                description = DefinitionMarkupRenderer.toPlainText(source.description).trim(),
                copyright = DefinitionMarkupRenderer.toPlainText(source.copyright).trim(),
                entryCount = source.entryCount,
                enabled = source.enabled,
                sortOrder = source.sortOrder,
                canMoveUp = index > 0,
                canMoveDown = index < sources.lastIndex,
            )
        }
        _ui.update { current ->
            val pending = current.pendingDelete?.let { pendingRow ->
                rows.firstOrNull { it.id == pendingRow.id }
            }
            current.copy(
                mode = if (rows.isEmpty()) DictionaryListMode.EMPTY else DictionaryListMode.CONTENT,
                rows = rows,
                totalSourceCount = rows.size,
                enabledSourceCount = rows.count { it.enabled },
                totalEntryCount = rows.sumOf { it.entryCount },
                pendingDelete = pending,
                errorMessage = null,
            )
        }
    }

    fun onRetry() {
        _ui.update { it.copy(mode = DictionaryListMode.LOADING, errorMessage = null) }
        retryTrigger.update { it + 1 }
    }

    fun onToggleEnabled(id: Long, enabled: Boolean) {
        val row = _ui.value.rows.firstOrNull { it.id == id } ?: return
        runAction(notice = null) {
            withContext(ioDispatcher) { service.setEnabled(id, enabled) }
            _ui.update {
                it.copy(notice = if (enabled) "已启用《${row.title}》" else "已禁用《${row.title}》")
            }
        }
    }

    fun onMoveUp(id: Long) = move(id, up = true)

    fun onMoveDown(id: Long) = move(id, up = false)

    private fun move(id: Long, up: Boolean) {
        val row = _ui.value.rows.firstOrNull { it.id == id } ?: return
        runAction(notice = null) {
            val moved = withContext(ioDispatcher) {
                if (up) service.moveUp(id) else service.moveDown(id)
            }
            _ui.update {
                it.copy(
                    notice = when {
                        moved && up -> "已上移《${row.title}》"
                        moved -> "已下移《${row.title}》"
                        up -> "《${row.title}》已在首位，无法上移"
                        else -> "《${row.title}》已在末位，无法下移"
                    },
                )
            }
        }
    }

    fun onDeleteRequest(id: Long) {
        if (actionInFlight) return
        val row = _ui.value.rows.firstOrNull { it.id == id } ?: return
        _ui.update { it.copy(pendingDelete = row, notice = null) }
    }

    fun onDeleteCancel() {
        _ui.update { it.copy(pendingDelete = null) }
    }

    fun onDeleteConfirm() {
        val row = _ui.value.pendingDelete ?: return
        runAction(notice = null) {
            withContext(ioDispatcher) { service.delete(row.id) }
            _ui.update { it.copy(pendingDelete = null, notice = "已删除《${row.title}》") }
        }
    }

    private fun runAction(notice: String?, block: suspend () -> Unit) {
        if (actionInFlight) return
        actionInFlight = true
        _ui.update { it.copy(busy = true, notice = notice) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(notice = "操作失败：${e.message ?: "未知错误"}") }
            } finally {
                actionInFlight = false
                _ui.update { it.copy(busy = false) }
            }
        }
    }

    private sealed interface SourcesEvent {
        data class Loaded(val sources: List<DictSource>) : SourcesEvent
        data class Failed(val message: String) : SourcesEvent
    }
}
