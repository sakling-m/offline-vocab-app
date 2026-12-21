package com.personal.offlinevocab.feature.word.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.offlinevocab.core.audio.SpeechPlayer
import com.personal.offlinevocab.core.audio.TtsStatus
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.MasteredBy
import com.personal.offlinevocab.core.model.Note
import com.personal.offlinevocab.core.model.WordDetail
import com.personal.offlinevocab.core.practice.Proficiency
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.NotebookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.feature.word.NOTE_BLANK_ERROR
import com.personal.offlinevocab.feature.word.NoteActionResult
import com.personal.offlinevocab.feature.word.WordActions
import com.personal.offlinevocab.feature.word.formatDateTime
import com.personal.offlinevocab.feature.word.noteIsEdited
import com.personal.offlinevocab.feature.word.resolveBookLabel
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
 * 单词详情页 ViewModel（A10 · F5/F15）。
 *
 * - 通过 `WordRepository.observeWordDetail(wordId)` 读取详情（word 不存在时发射 null → NOT_FOUND 空态）；
 *   另以 `NotebookRepository.observeNotes(wordId)` 观察当前词笔记，新增/编辑/删除后经 Room Flow 即时刷新；
 * - 所属词书 code 经 `BookRepository.getBookByCode` 解析为展示名（找不到时回退内置中文名/code）；
 * - 个人词数据写入全部走 [WordActions]（仅 Repository 接口）：生词本切换、笔记 CRUD、标熟/恢复学习；
 * - TTS：可用性只看 `SpeechPlayer.status == READY`；语速取 `settings.speechRate`；
 *   `autoPronounce && READY` 时每个词进入/就绪后自动朗读一次，手动喇叭随时可朗读（READY 时）。
 *
 * 不直接访问 DAO / Room Entity；时间格式化使用注入 [AppClock] 的时区。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WordDetailViewModel(
    private val wordId: Long,
    private val wordRepository: WordRepository,
    private val notebookRepository: NotebookRepository,
    studyRepository: StudyRepository,
    private val bookRepository: BookRepository,
    private val settingsRepository: SettingsRepository,
    private val speechPlayer: SpeechPlayer,
    private val clock: AppClock = SystemAppClock(),
) : ViewModel() {

    private val actions = WordActions(notebookRepository, studyRepository)

    private val _ui = MutableStateFlow(
        WordDetailUiState(
            wordId = wordId,
            ttsReady = speechPlayer.status.value == TtsStatus.READY,
        ),
    )
    val state: StateFlow<WordDetailUiState> = _ui.asStateFlow()

    private var latestSettings: AppSettings = AppSettings.DEFAULTS
    private var actionInFlight: Boolean = false
    private var autoSpokenWordId: Long? = null
    private val reloadTrigger = MutableStateFlow(0)
    private val notesRetryTrigger = MutableStateFlow(0)
    private val bookLabelCache = mutableMapOf<String, String>()

    private sealed interface DetailEvent {
        data class Loaded(val detail: WordDetail?) : DetailEvent
        data class Failed(val message: String) : DetailEvent
    }

    private sealed interface NotesEvent {
        data class Loaded(val notes: List<Note>) : NotesEvent
        data class Failed(val message: String) : NotesEvent
    }

    init {
        viewModelScope.launch {
            speechPlayer.status.collect { status ->
                _ui.update { it.copy(ttsReady = status == TtsStatus.READY) }
                maybeAutoSpeak()
            }
        }
        viewModelScope.launch {
            settingsRepository.observeSettings().collect { settings ->
                latestSettings = settings
                speechPlayer.setRate(settings.speechRate)
                _ui.update {
                    it.copy(
                        autoPronounce = settings.autoPronounce,
                        showEnglishDefinition = settings.showEnglishDefinition,
                    )
                }
                maybeAutoSpeak()
            }
        }
        viewModelScope.launch {
            reloadTrigger.flatMapLatest {
                flow {
                    try {
                        wordRepository.observeWordDetail(wordId).collect { detail ->
                            emit(DetailEvent.Loaded(detail))
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        emit(DetailEvent.Failed(e.message ?: "未知错误"))
                    }
                }
            }.collect { event ->
                when (event) {
                    is DetailEvent.Loaded -> applyDetail(event.detail)
                    is DetailEvent.Failed -> _ui.update {
                        it.copy(
                            mode = WordDetailMode.ERROR,
                            detail = null,
                            bookLabels = emptyList(),
                            dotLevel = 0,
                            errorMessage = "加载失败：${event.message}",
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            notesRetryTrigger.flatMapLatest {
                flow {
                    try {
                        notebookRepository.observeNotes(wordId).collect { notes ->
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
                        val rows = event.notes.map { note ->
                            NoteRowUi(
                                note = note,
                                updatedAtLabel = formatDateTime(note.updatedAt, zone),
                                edited = noteIsEdited(note),
                            )
                        }
                        _ui.update { it.copy(notes = rows) }
                    }
                    is NotesEvent.Failed -> _ui.update {
                        it.copy(noteError = "笔记加载失败：${event.message}")
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- 用户操作

    /** 加入 / 移出生词本（toggleNotebook），即时落库并同步生词本虚拟词书。 */
    fun onToggleNotebook() {
        if (actionInFlight) return
        val current = _ui.value
        val word = current.word ?: return
        if (current.mode != WordDetailMode.CONTENT) return
        actionInFlight = true
        _ui.update { it.copy(submitting = true) }
        viewModelScope.launch {
            try {
                val inNotebook = actions.toggleNotebook(word.id)
                _ui.update {
                    it.copy(
                        notice = if (inNotebook) {
                            "已加入生词本「${word.spelling}」"
                        } else {
                            "已移出生词本「${word.spelling}」"
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(notice = "操作失败：${e.message ?: "未知错误"}") }
            } finally {
                _ui.update { it.copy(submitting = false) }
                actionInFlight = false
            }
        }
    }

    /** 标熟（StudyRepository.markMastered → MASTERED / MANUAL；已 MASTERED 幂等）。 */
    fun onMarkMastered() {
        if (actionInFlight) return
        val current = _ui.value
        val word = current.word ?: return
        if (current.mode != WordDetailMode.CONTENT) return
        actionInFlight = true
        _ui.update { it.copy(submitting = true) }
        viewModelScope.launch {
            try {
                val state = actions.markMastered(word.id)
                val notice = if (state.masteredBy == MasteredBy.GRADUATED) {
                    "「${word.spelling}」已掌握（自动毕业）"
                } else {
                    "已标熟「${word.spelling}」，不再参与学习与复习"
                }
                _ui.update { it.copy(notice = notice) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(notice = "标熟失败：${e.message ?: "未知错误"}") }
            } finally {
                _ui.update { it.copy(submitting = false) }
                actionInFlight = false
            }
        }
    }

    /** 恢复学习（仅 MASTERED 生效 → REVIEW / dueAt=now / 清空 mastered 字段）。 */
    fun onResumeLearning() {
        if (actionInFlight) return
        val current = _ui.value
        val word = current.word ?: return
        if (current.mode != WordDetailMode.CONTENT) return
        actionInFlight = true
        _ui.update { it.copy(submitting = true) }
        viewModelScope.launch {
            try {
                val resumed = actions.resumeLearning(word.id)
                val notice = if (resumed != null) {
                    "已恢复学习：「${word.spelling}」重新加入到期复习"
                } else {
                    "恢复失败：该词当前不是已掌握状态"
                }
                _ui.update { it.copy(notice = notice) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(notice = "恢复失败：${e.message ?: "未知错误"}") }
            } finally {
                _ui.update { it.copy(submitting = false) }
                actionInFlight = false
            }
        }
    }

    /** 手动点喇叭朗读当前词（仅 speechPlayer.status == READY 时提交给播放器）。 */
    fun onSpeak() {
        if (speechPlayer.status.value != TtsStatus.READY) return
        val word = _ui.value.word ?: return
        if (word.spelling.isBlank()) return
        speechPlayer.speak(word.spelling)
    }

    /** 笔记草稿变化（受控输入），输入时清除旧错误提示。 */
    fun onNoteDraftChange(value: String) {
        if (_ui.value.submitting) return
        _ui.update { it.copy(noteDraft = value, noteError = null) }
    }

    /** 开始编辑已有笔记：把内容载入编辑框。 */
    fun onStartEditNote(noteId: Long) {
        if (_ui.value.submitting) return
        val note = _ui.value.notes.firstOrNull { it.note.id == noteId }?.note ?: return
        _ui.update { it.copy(editingNoteId = noteId, noteDraft = note.content, noteError = null) }
    }

    /** 取消编辑并清空草稿。 */
    fun onCancelEditNote() {
        if (_ui.value.submitting) return
        _ui.update { it.copy(editingNoteId = null, noteDraft = "", noteError = null) }
    }

    /** 保存笔记（无 editingNoteId 时新增，否则更新）；空内容校验失败只显示错误不写库。 */
    fun onSaveNote() {
        if (actionInFlight) return
        val current = _ui.value
        if (current.mode != WordDetailMode.CONTENT) return
        val draft = current.noteDraft
        if (validateNoteContent(draft) != null) {
            _ui.update { it.copy(noteError = NOTE_BLANK_ERROR) }
            return
        }
        val editingId = current.editingNoteId
        actionInFlight = true
        _ui.update { it.copy(submitting = true, noteError = null) }
        viewModelScope.launch {
            try {
                val result = if (editingId != null) {
                    actions.updateNote(editingId, draft)
                } else {
                    actions.addNote(wordId, draft)
                }
                when (result) {
                    is NoteActionResult.Saved -> _ui.update {
                        it.copy(
                            noteDraft = "",
                            editingNoteId = null,
                            noteError = null,
                            notice = if (editingId != null) "笔记已更新" else "笔记已添加",
                        )
                    }
                    NoteActionResult.BlankContent -> _ui.update { it.copy(noteError = NOTE_BLANK_ERROR) }
                    NoteActionResult.NotFound -> _ui.update {
                        it.copy(editingNoteId = null, noteDraft = "", noteError = "笔记不存在或已被删除")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(noteError = "保存失败：${e.message ?: "未知错误"}") }
            } finally {
                _ui.update { it.copy(submitting = false) }
                actionInFlight = false
            }
        }
    }

    /** 删除笔记；若正在编辑该笔记则同时退出编辑态。 */
    fun onDeleteNote(noteId: Long) {
        if (actionInFlight) return
        if (_ui.value.mode != WordDetailMode.CONTENT) return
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
                        noteDraft = if (clearEdit) "" else st.noteDraft,
                        noteError = null,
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

    /** 错误态重试：回到 LOADING 并重新订阅详情与笔记 Flow。 */
    fun onRetry() {
        if (actionInFlight) return
        _ui.update { it.copy(mode = WordDetailMode.LOADING, detail = null, errorMessage = null, notice = null) }
        reloadTrigger.update { it + 1 }
        notesRetryTrigger.update { it + 1 }
    }

    /** 页面离开前停止朗读（只 stop 不 release，共享单例由 SpeechPlayerEffect 托管）。 */
    fun onLeave() {
        speechPlayer.stop()
    }

    override fun onCleared() {
        speechPlayer.stop()
        super.onCleared()
    }

    // ---------------------------------------------------------------- 内部流程

    private suspend fun applyDetail(detail: WordDetail?) {
        if (detail == null) {
            _ui.update {
                it.copy(
                    mode = WordDetailMode.NOT_FOUND,
                    detail = null,
                    bookLabels = emptyList(),
                    dotLevel = 0,
                    errorMessage = null,
                )
            }
            return
        }
        val labels = resolveBookLabels(detail.bookCodes)
        _ui.update {
            it.copy(
                mode = WordDetailMode.CONTENT,
                detail = detail,
                bookLabels = labels,
                dotLevel = Proficiency.dotLevel(detail.studyState),
                errorMessage = null,
            )
        }
        maybeAutoSpeak()
    }

    private suspend fun resolveBookLabels(codes: List<String>): List<String> = codes.map { code ->
        val cached = bookLabelCache[code]
        val label = if (cached != null) {
            cached
        } else {
            val fetchedName = try {
                bookRepository.getBookByCode(code)?.name
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            resolveBookLabel(code, fetchedName).also { bookLabelCache[code] = it }
        }
        label
    }

    /** 自动朗读：detail 就绪 + autoPronounce + READY 时，每个词只自动朗读一次。 */
    private fun maybeAutoSpeak() {
        val current = _ui.value
        val detail = current.detail ?: return
        if (current.mode != WordDetailMode.CONTENT) return
        if (!latestSettings.autoPronounce) return
        if (speechPlayer.status.value != TtsStatus.READY) return
        val word = detail.word
        if (word.spelling.isBlank() || autoSpokenWordId == word.id) return
        autoSpokenWordId = word.id
        speechPlayer.speak(word.spelling)
    }
}
