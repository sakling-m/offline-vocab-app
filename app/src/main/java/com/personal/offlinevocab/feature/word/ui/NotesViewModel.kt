package com.personal.offlinevocab.feature.word.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.NoteWithWord
import com.personal.offlinevocab.core.repository.NotebookRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.feature.word.NOTE_BLANK_ERROR
import com.personal.offlinevocab.feature.word.NoteActionResult
import com.personal.offlinevocab.feature.word.WordActions
import com.personal.offlinevocab.feature.word.formatDateTime
import com.personal.offlinevocab.feature.word.noteIsEdited
import com.personal.offlinevocab.feature.word.validateNoteContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 全部笔记列表页 ViewModel（A10 · F7；对应 `Routes.NOTES`）。
 *
 * - 列表数据：`NotebookRepository.observeAllNotes()`（A04 按 updatedAt 降序），展示所属单词、
 *   笔记内容、更新时间与「已编辑」标记；
 * - 编辑/删除通过 [WordActions]（仅 Repository 接口）：空内容校验返回错误提示、不调用仓库。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NotesViewModel(
    private val notebookRepository: NotebookRepository,
    studyRepository: StudyRepository,
    private val clock: AppClock = SystemAppClock(),
) : ViewModel() {

    private val actions = WordActions(notebookRepository, studyRepository)

    private val _ui = MutableStateFlow(NotesUiState())
    val state: StateFlow<NotesUiState> = _ui.asStateFlow()

    private var actionInFlight: Boolean = false
    private val retryTrigger = MutableStateFlow(0)

    private sealed interface NotesEvent {
        data class Loaded(val notes: List<NoteWithWord>) : NotesEvent
        data class Failed(val message: String) : NotesEvent
    }

    init {
        viewModelScope.launch {
            retryTrigger.flatMapLatest {
                flow {
                    try {
                        notebookRepository.observeAllNotes().collect { notes ->
                            emit(NotesEvent.Loaded(notes))
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        emit(NotesEvent.Failed(e.message ?: "未知错误"))
                    }
                }
            }.collect { event ->
                when (event) {
                    is NotesEvent.Loaded -> {
                        val zone = clock.zoneId()
                        val rows = event.notes.map { nw ->
                            NoteListRowUi(
                                note = nw.note,
                                word = nw.word,
                                updatedAtLabel = formatDateTime(nw.note.updatedAt, zone),
                                edited = noteIsEdited(nw.note),
                            )
                        }
                        _ui.update {
                            it.copy(
                                rows = rows,
                                mode = if (rows.isEmpty()) WordListScreenMode.EMPTY else WordListScreenMode.CONTENT,
                                errorMessage = null,
                            )
                        }
                    }
                    is NotesEvent.Failed -> _ui.update {
                        it.copy(
                            mode = WordListScreenMode.ERROR,
                            errorMessage = "加载笔记失败：${event.message}",
                        )
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- 用户操作

    /** 开始编辑某条笔记（载入原文到编辑框）。 */
    fun onStartEditNote(noteId: Long) {
        if (_ui.value.submitting) return
        val row = _ui.value.rows.firstOrNull { it.note.id == noteId } ?: return
        _ui.update { it.copy(editingNoteId = noteId, draft = row.note.content, error = null) }
    }

    fun onDraftChange(value: String) {
        if (_ui.value.submitting) return
        _ui.update { it.copy(draft = value, error = null) }
    }

    fun onCancelEdit() {
        if (_ui.value.submitting) return
        _ui.update { it.copy(editingNoteId = null, draft = "", error = null) }
    }

    /** 保存对当前编辑笔记的修改（空内容只提示错误，不写库）。 */
    fun onSaveEdit() {
        if (actionInFlight) return
        val editingId = _ui.value.editingNoteId ?: return
        val draft = _ui.value.draft
        if (validateNoteContent(draft) != null) {
            _ui.update { it.copy(error = NOTE_BLANK_ERROR) }
            return
        }
        actionInFlight = true
        _ui.update { it.copy(submitting = true, error = null) }
        viewModelScope.launch {
            try {
                when (val result = actions.updateNote(editingId, draft)) {
                    is NoteActionResult.Saved -> _ui.update {
                        it.copy(
                            editingNoteId = null,
                            draft = "",
                            error = null,
                            notice = "笔记已更新",
                        )
                    }
                    NoteActionResult.BlankContent -> _ui.update { it.copy(error = NOTE_BLANK_ERROR) }
                    NoteActionResult.NotFound -> _ui.update {
                        it.copy(
                            editingNoteId = null,
                            draft = "",
                            error = null,
                            notice = "笔记不存在或已被删除",
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(error = "保存失败：${e.message ?: "未知错误"}") }
            } finally {
                _ui.update { it.copy(submitting = false) }
                actionInFlight = false
            }
        }
    }

    /** 删除笔记（若正在编辑该条则退出编辑态）。 */
    fun onDeleteNote(noteId: Long) {
        if (actionInFlight) return
        actionInFlight = true
        _ui.update { it.copy(submitting = true) }
        viewModelScope.launch {
            try {
                val deleted = actions.deleteNote(noteId)
                _ui.update { st ->
                    val clearEdit = st.editingNoteId == noteId
                    st.copy(
                        notice = if (deleted) "笔记已删除" else "笔记不存在或已删除",
                        editingNoteId = if (clearEdit) null else st.editingNoteId,
                        draft = if (clearEdit) "" else st.draft,
                        error = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(notice = "删除失败：${e.message ?: "未知错误"}") }
            } finally {
                _ui.update { it.copy(submitting = false) }
                actionInFlight = false
            }
        }
    }

    /** 错误态重试：重新订阅全部笔记 Flow。 */
    fun onRetry() {
        if (actionInFlight) return
        _ui.update {
            it.copy(
                mode = WordListScreenMode.LOADING,
                errorMessage = null,
                notice = null,
                error = null,
            )
        }
        retryTrigger.update { it + 1 }
    }
}
