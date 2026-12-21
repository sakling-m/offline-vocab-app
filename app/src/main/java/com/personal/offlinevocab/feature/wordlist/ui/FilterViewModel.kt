package com.personal.offlinevocab.feature.wordlist.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.offlinevocab.core.model.UnitRange
import com.personal.offlinevocab.core.model.WordFilter
import com.personal.offlinevocab.core.model.WordListScope
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.feature.wordlist.domain.WordListGateway
import com.personal.offlinevocab.feature.wordlist.domain.WordListQueryFactory
import com.personal.offlinevocab.feature.wordlist.domain.WordListSelection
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
 * A13 筛选模式 ViewModel（F8 / ListWordFilter）。
 *
 * - 支持在路由给定的 [scope] 内切换 [WordFilter]；词书范围（[WordListScope.Book]）额外支持切换是否套用
 *   词书计划当前配置的单元范围（`BookRepository.getUnitRange(bookId)`，默认整本）；
 * - 每次条件变化都通过 [WordListGateway]（`WordListQueryFactory` 统一查询语义）重新统计数量并刷新列表，
 *   与浏览/听音/拼写/拼写模式共用同一份数据源；分页方式与浏览模式一致；
 * - 只读：不调用任何学习状态写入接口（不写 study_state / review_log）。
 */
class FilterViewModel(
    private val scope: WordListScope,
    wordRepository: WordRepository,
    private val bookRepository: BookRepository,
    private val settingsRepository: SettingsRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val pageSize: Int = WordListGateway.DEFAULT_PAGE_SIZE,
) : ViewModel() {

    private val gateway = WordListGateway(wordRepository, ioDispatcher)

    private val _ui = MutableStateFlow(FilterUiState(scope = scope))
    val state: StateFlow<FilterUiState> = _ui.asStateFlow()

    private var loadJob: Job? = null
    private var loadGeneration: Int = 0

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
                // 设置读取失败不影响筛选。
            }
        }
        val bookScope = scope as? WordListScope.Book
        if (bookScope != null) {
            viewModelScope.launch {
                val range = try {
                    withContext(ioDispatcher) { bookRepository.getUnitRange(bookScope.bookId) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                _ui.update { it.copy(bookUnitRange = range) }
            }
        }
        reload()
    }

    /** 当前选择（用于查询与测试断言）。 */
    fun currentSelection(): WordListSelection {
        val current = _ui.value
        return WordListQueryFactory.selectionFor(
            scope = scope,
            filter = current.filter,
            unitRange = effectiveUnitRange(current),
        )
    }

    /** 切换 WordFilter：更新条件并刷新数量与列表。 */
    fun onFilterChange(filter: WordFilter) {
        if (_ui.value.filter == filter) return
        _ui.update { it.copy(filter = filter) }
        reload()
    }

    /** 词书范围下切换「整本 / 单元范围」；非词书范围或未配置单元范围时忽略。 */
    fun onUnitRangeToggle(useRange: Boolean) {
        if (scope !is WordListScope.Book) return
        val current = _ui.value
        if (useRange && current.bookUnitRange == null) return
        if (current.useUnitRange == useRange) return
        _ui.update { it.copy(useUnitRange = useRange) }
        reload()
    }

    /** 错误态重试。 */
    fun onRetry() {
        reload()
    }

    /** 加载下一页。 */
    fun onLoadMore() {
        val current = _ui.value
        if (current.loadMode != WordListLoadMode.CONTENT || current.loadingMore || !current.hasMore) return
        val generation = loadGeneration
        val selection = currentSelection()
        val offset = current.rows.size
        _ui.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            try {
                val more = gateway.page(selection, pageSize, offset)
                val total = gateway.count(selection)
                if (generation != loadGeneration) return@launch
                _ui.update { state ->
                    val merged = (state.rows + more).distinctBy { it.word.id }
                    state.copy(
                        rows = merged,
                        totalCount = total,
                        loadingMore = false,
                        hasMore = merged.size < total,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (generation != loadGeneration) return@launch
                _ui.update { it.copy(loadingMore = false) }
            }
        }
    }

    // ---------------------------------------------------------------- 内部流程

    private fun effectiveUnitRange(state: FilterUiState): UnitRange? =
        if (scope is WordListScope.Book && state.useUnitRange) state.bookUnitRange else null

    private fun reload() {
        loadJob?.cancel()
        val generation = ++loadGeneration
        val selection = currentSelection()
        _ui.update {
            it.copy(
                loadMode = WordListLoadMode.LOADING,
                loadingMore = false,
                errorMessage = null,
            )
        }
        loadJob = viewModelScope.launch {
            try {
                val total = gateway.count(selection)
                val items = if (total <= 0) emptyList() else gateway.page(selection, pageSize, 0)
                if (generation != loadGeneration) return@launch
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
}
