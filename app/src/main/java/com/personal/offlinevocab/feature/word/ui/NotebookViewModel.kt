package com.personal.offlinevocab.feature.word.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.NotebookEntry
import com.personal.offlinevocab.core.model.WrongWordItem
import com.personal.offlinevocab.core.practice.Proficiency
import com.personal.offlinevocab.core.repository.NotebookRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.feature.word.WordActions
import com.personal.offlinevocab.feature.word.formatRelativeDateTime
import com.personal.offlinevocab.feature.word.studyStateLabel
import com.personal.offlinevocab.feature.word.wrongCountLabel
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
 * 生词本 / 错词页 ViewModel（A10 · F7；对应 `Routes.NOTEBOOK`）。
 *
 * - 生词本列表：`NotebookRepository.observeNotebook()`（A04 按 addedAt 倒序），展示加入时间、
 *   学习状态与 [Proficiency] 圆点；
 * - 错词列表：`NotebookRepository.observeWrongWords()`（A04 统计最近 30 天 rating=AGAIN 的
 *   LEARN/REVIEW/REVIEW_VERIFY 日志，按错误次数降序、最近错误时间降序），本类原样保持仓库顺序；
 * - 操作全部走 [WordActions]：移出生词本、错词行加入/移出生词本（同步生词本虚拟词书）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NotebookViewModel(
    private val notebookRepository: NotebookRepository,
    studyRepository: StudyRepository,
    private val clock: AppClock = SystemAppClock(),
    initialTab: NotebookTab = NotebookTab.NOTEBOOK,
) : ViewModel() {

    private val actions = WordActions(notebookRepository, studyRepository)

    private val _ui = MutableStateFlow(NotebookUiState(tab = initialTab))
    val state: StateFlow<NotebookUiState> = _ui.asStateFlow()

    private var actionInFlight: Boolean = false
    private val retryTrigger = MutableStateFlow(0)

    private var latestNotebookEntries: List<NotebookEntry> = emptyList()
    private var latestWrongItems: List<WrongWordItem> = emptyList()
    private var notebookIds: Set<Long> = emptySet()

    private sealed interface NotebookEvent {
        data class Loaded(val entries: List<NotebookEntry>) : NotebookEvent
        data class Failed(val message: String) : NotebookEvent
    }

    private sealed interface WrongEvent {
        data class Loaded(val items: List<WrongWordItem>) : WrongEvent
        data class Failed(val message: String) : WrongEvent
    }

    init {
        viewModelScope.launch {
            retryTrigger.flatMapLatest {
                flow {
                    try {
                        notebookRepository.observeNotebook().collect { entries ->
                            emit(NotebookEvent.Loaded(entries))
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        emit(NotebookEvent.Failed(e.message ?: "未知错误"))
                    }
                }
            }.collect { event ->
                when (event) {
                    is NotebookEvent.Loaded -> {
                        latestNotebookEntries = event.entries
                        notebookIds = event.entries.mapTo(HashSet()) { it.word.id }
                        publishNotebook()
                        publishWrong()
                    }
                    is NotebookEvent.Failed -> _ui.update {
                        it.copy(
                            notebookMode = WordListScreenMode.ERROR,
                            errorMessage = "加载生词本失败：${event.message}",
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            retryTrigger.flatMapLatest {
                flow {
                    try {
                        notebookRepository.observeWrongWords().collect { items ->
                            emit(WrongEvent.Loaded(items))
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        emit(WrongEvent.Failed(e.message ?: "未知错误"))
                    }
                }
            }.collect { event ->
                when (event) {
                    is WrongEvent.Loaded -> {
                        latestWrongItems = event.items
                        publishWrong()
                    }
                    is WrongEvent.Failed -> _ui.update {
                        it.copy(
                            wrongMode = WordListScreenMode.ERROR,
                            errorMessage = "加载错词失败：${event.message}",
                        )
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- 用户操作

    /** 切换标签页（生词本 / 错词）。 */
    fun onTabChange(tab: NotebookTab) {
        _ui.update { it.copy(tab = tab) }
    }

    /** 生词本行「移出」：调用 removeFromNotebook，即时落库并同步生词本虚拟词书。 */
    fun onRemoveFromNotebook(wordId: Long) {
        if (actionInFlight) return
        val spelling = _ui.value.notebookRows.firstOrNull { it.word.id == wordId }?.word?.spelling.orEmpty()
        actionInFlight = true
        _ui.update { it.copy(submitting = true) }
        viewModelScope.launch {
            try {
                val removed = actions.removeFromNotebook(wordId)
                _ui.update {
                    it.copy(
                        notice = if (removed) {
                            "已移出生词本「$spelling」"
                        } else {
                            "该词不在生词本中"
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

    /** 错词行「加入/移出生词本」：调用 toggleNotebook，即时落库并同步生词本虚拟词书。 */
    fun onToggleNotebookForWrong(wordId: Long) {
        if (actionInFlight) return
        val spelling = _ui.value.wrongRows.firstOrNull { it.item.word.id == wordId }?.item?.word?.spelling.orEmpty()
        actionInFlight = true
        _ui.update { it.copy(submitting = true) }
        viewModelScope.launch {
            try {
                val inNotebook = actions.toggleNotebook(wordId)
                _ui.update {
                    it.copy(
                        notice = if (inNotebook) {
                            "已加入生词本「$spelling」"
                        } else {
                            "已移出生词本「$spelling」"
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

    /** 错误态重试：重新订阅两条列表 Flow。 */
    fun onRetry() {
        if (actionInFlight) return
        _ui.update {
            it.copy(
                notebookMode = WordListScreenMode.LOADING,
                wrongMode = WordListScreenMode.LOADING,
                errorMessage = null,
                notice = null,
            )
        }
        retryTrigger.update { it + 1 }
    }

    // ---------------------------------------------------------------- 内部投影

    private fun publishNotebook() {
        val now = clock.now()
        val zone = clock.zoneId()
        val rows = latestNotebookEntries.map { entry ->
            NotebookRowUi(
                word = entry.word,
                addedAt = entry.addedAt,
                addedAtLabel = formatRelativeDateTime(entry.addedAt, now, zone),
                studyState = entry.studyState,
                dotLevel = Proficiency.dotLevel(entry.studyState),
                statusLabel = studyStateLabel(entry.studyState),
            )
        }
        _ui.update {
            it.copy(
                notebookRows = rows,
                notebookMode = if (rows.isEmpty()) WordListScreenMode.EMPTY else WordListScreenMode.CONTENT,
            )
        }
    }

    private fun publishWrong() {
        val now = clock.now()
        val zone = clock.zoneId()
        val rows = latestWrongItems.map { item ->
            WrongWordRowUi(
                item = item,
                dotLevel = Proficiency.dotLevel(item.studyState),
                statusLabel = studyStateLabel(item.studyState),
                wrongCountLabel = wrongCountLabel(item.wrongCount),
                lastWrongLabel = formatRelativeDateTime(item.lastWrongAt, now, zone),
                inNotebook = item.word.id in notebookIds,
            )
        }
        _ui.update {
            it.copy(
                wrongRows = rows,
                wrongMode = if (rows.isEmpty()) WordListScreenMode.EMPTY else WordListScreenMode.CONTENT,
            )
        }
    }
}
