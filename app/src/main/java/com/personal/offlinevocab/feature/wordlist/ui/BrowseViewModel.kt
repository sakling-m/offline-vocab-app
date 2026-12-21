package com.personal.offlinevocab.feature.wordlist.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.offlinevocab.core.model.MasteredBy
import com.personal.offlinevocab.core.model.WordListMode
import com.personal.offlinevocab.core.model.WordListScope
import com.personal.offlinevocab.core.repository.NotebookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.feature.word.WordActions
import com.personal.offlinevocab.feature.wordlist.domain.WordListGateway
import com.personal.offlinevocab.feature.wordlist.domain.WordListQueryFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A13 浏览模式 ViewModel（F8 / ListWordPreview）。
 *
 * - 数据：经 [WordListGateway] 使用 `WordListQueryFactory.selectionFor(BROWSE, scope)` 生成的统一查询，
 *   通过 `WordRepository.countWordList / getWordList` 分页读取（每页 [pageSize] 个，滚动到底部加载更多）；
 * - 设置：采集 `SettingsRepository.observeSettings()` 驱动 [BrowseUiState.showEnglishDefinition]；
 * - 操作：标熟/恢复学习/生词本切换全部复用 A10 [WordActions]（仅 Repository 接口）；操作完成后按
 *   「已加载数量」重新拉取数量与列表（保持当前分页深度），A10 口径的 notice 反馈；
 * - 所有仓库调用在注入的 [ioDispatcher] 执行；不直接访问 DAO / Room Entity。
 */
class BrowseViewModel(
    private val scope: WordListScope,
    wordRepository: WordRepository,
    notebookRepository: NotebookRepository,
    studyRepository: StudyRepository,
    private val settingsRepository: SettingsRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val pageSize: Int = WordListGateway.DEFAULT_PAGE_SIZE,
) : ViewModel() {

    private val actions = WordActions(notebookRepository, studyRepository)
    private val gateway = WordListGateway(wordRepository, ioDispatcher)
    private val selection = WordListQueryFactory.selectionFor(WordListMode.BROWSE, scope)

    private val _ui = MutableStateFlow(BrowseUiState(scope = scope))
    val state: StateFlow<BrowseUiState> = _ui.asStateFlow()

    private var loadJob: Job? = null
    private var loadGeneration: Int = 0
    private var loadedTarget: Int = 0
    private var actionInFlight: Boolean = false

    init {
        require(pageSize > 0) { "pageSize must be > 0" }
        viewModelScope.launch {
            try {
                settingsRepository.observeSettings()
                    .flowOn(ioDispatcher)
                    .collect { settings ->
                        _ui.update { it.copy(showEnglishDefinition = settings.showEnglishDefinition) }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 设置读取失败不影响词表浏览（保持默认设置）。
            }
        }
        reload()
    }

    /** 错误态重试 / 重新加载第一页。 */
    fun onRetry() {
        reload()
    }

    /** 加载下一页（滚动到底部触发或点击「加载更多」）。 */
    fun onLoadMore() {
        val current = _ui.value
        if (current.loadMode != WordListLoadMode.CONTENT || current.loadingMore || !current.hasMore) return
        val generation = loadGeneration
        val offset = current.rows.size
        _ui.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            try {
                val more = gateway.page(selection, pageSize, offset)
                val total = gateway.count(selection)
                if (generation != loadGeneration) return@launch
                _ui.update { state ->
                    val merged = (state.rows + more).distinctBy { it.word.id }
                    loadedTarget = merged.size
                    state.copy(
                        rows = merged,
                        totalCount = total,
                        loadingMore = false,
                        hasMore = merged.size < total,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != loadGeneration) return@launch
                _ui.update {
                    it.copy(
                        loadingMore = false,
                        notice = "加载更多失败：${e.message ?: "未知错误"}",
                    )
                }
            }
        }
    }

    /** 标熟（复用 A10 [WordActions.markMastered]），随后刷新数量与列表状态。 */
    fun onMarkMastered(wordId: Long) {
        val word = _ui.value.rows.firstOrNull { it.word.id == wordId }?.word ?: return
        runAction {
            val state = withContext(ioDispatcher) { actions.markMastered(wordId) }
            if (state.masteredBy == MasteredBy.GRADUATED) {
                "「${word.spelling}」已掌握（自动毕业）"
            } else {
                "已标熟「${word.spelling}」，不再参与学习与复习"
            }
        }
    }

    /** 恢复学习（复用 A10 [WordActions.resumeLearning]），随后刷新数量与列表状态。 */
    fun onResumeLearning(wordId: Long) {
        val word = _ui.value.rows.firstOrNull { it.word.id == wordId }?.word ?: return
        runAction {
            val resumed = withContext(ioDispatcher) { actions.resumeLearning(wordId) }
            if (resumed != null) {
                "已恢复学习：「${word.spelling}」重新加入到期复习"
            } else {
                "恢复失败：该词当前不是已掌握状态"
            }
        }
    }

    /** 加入/移出生词本（复用 A10 [WordActions.toggleNotebook]），随后刷新数量与列表状态。 */
    fun onToggleNotebook(wordId: Long) {
        val word = _ui.value.rows.firstOrNull { it.word.id == wordId }?.word ?: return
        runAction {
            val inNotebook = withContext(ioDispatcher) { actions.toggleNotebook(wordId) }
            if (inNotebook) "已加入生词本「${word.spelling}」" else "已移出生词本「${word.spelling}」"
        }
    }

    // ---------------------------------------------------------------- 内部流程

    private fun reload() {
        loadJob?.cancel()
        val generation = ++loadGeneration
        _ui.update {
            it.copy(
                loadMode = WordListLoadMode.LOADING,
                loadingMore = false,
                errorMessage = null,
                notice = null,
            )
        }
        loadJob = viewModelScope.launch {
            try {
                val total = gateway.count(selection)
                val items = if (total <= 0) emptyList() else gateway.page(selection, pageSize, 0)
                if (generation != loadGeneration) return@launch
                loadedTarget = items.size
                _ui.update {
                    it.copy(
                        loadMode = if (total <= 0) WordListLoadMode.EMPTY else WordListLoadMode.CONTENT,
                        rows = items,
                        totalCount = total,
                        loadingMore = false,
                        hasMore = items.size < total,
                        errorMessage = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != loadGeneration) return@launch
                _ui.update {
                    it.copy(
                        loadMode = WordListLoadMode.ERROR,
                        loadingMore = false,
                        errorMessage = e.message ?: "未知错误",
                    )
                }
            }
        }
    }

    private fun runAction(block: suspend () -> String) {
        if (actionInFlight) return
        if (_ui.value.loadMode != WordListLoadMode.CONTENT) return
        actionInFlight = true
        _ui.update { it.copy(submitting = true, notice = null) }
        viewModelScope.launch {
            var notice: String
            try {
                notice = block()
                refreshLoaded()
            } catch (e: CancellationException) {
                actionInFlight = false
                throw e
            } catch (e: Exception) {
                notice = "操作失败：${e.message ?: "未知错误"}"
            }
            actionInFlight = false
            _ui.update { it.copy(submitting = false, notice = notice) }
        }
    }

    /** 保持已加载数量重新拉取数量与列表（标熟/恢复/生词本切换后刷新）。 */
    private suspend fun refreshLoaded() {
        loadJob?.cancel()
        val generation = ++loadGeneration
        val keep = maxOf(loadedTarget, pageSize)
        val total = gateway.count(selection)
        val items = if (total <= 0) emptyList() else gateway.page(selection, keep, 0)
        if (generation != loadGeneration) return
        loadedTarget = items.size
        _ui.update {
            it.copy(
                loadMode = if (total <= 0) WordListLoadMode.EMPTY else WordListLoadMode.CONTENT,
                rows = items,
                totalCount = total,
                loadingMore = false,
                hasMore = items.size < total,
                errorMessage = null,
            )
        }
    }
}
