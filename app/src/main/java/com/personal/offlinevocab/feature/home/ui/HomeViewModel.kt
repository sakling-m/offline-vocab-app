package com.personal.offlinevocab.feature.home.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.BookPlan
import com.personal.offlinevocab.core.model.HomeOverview
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.feature.home.domain.HomePhase
import com.personal.offlinevocab.feature.home.domain.HomeUiState
import com.personal.offlinevocab.feature.home.domain.formatHomeDate
import com.personal.offlinevocab.feature.home.domain.mapHomeData
import com.personal.offlinevocab.feature.home.domain.startLearningErrorNotice
import com.personal.offlinevocab.feature.home.domain.switchBookErrorNotice
import com.personal.offlinevocab.feature.home.domain.switchBookNotice
import com.personal.offlinevocab.feature.library.LearningEntryContract
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A14a 首页仪表盘 ViewModel（只读展示 + 少量用户主动触发的写操作）。
 *
 * 数据口径（全部来自仓库接口，不在本类复制统计逻辑或直接访问数据库）：
 * - 核心指标：`StudyRepository.observeHomeOverview()` 的 HomeOverview（activeBook、activeBookPlan、
 *   todayNewLearned、dailyNewTarget、newWordsToLearnNow、dueReviewCount、todayReviewsDone、masteredCount）；
 *   dueReviewCount 已由仓库截断到 dailyReviewLimit 且排除 MASTERED。
 * - 可切换词书列表：`BookRepository.observeBooks()`；初始化时调用一次 `getNotebookBook()` 保证生词本虚拟词书
 *   可出现在切换列表中（失败不阻塞首页）。
 * - 写操作仅两类（均由用户点击触发，均在注入的 [ioDispatcher] 执行）：
 *   1) 切换当前词书：`BookRepository.setActiveBook(bookId)`（写 settings.active_book_id）；
 *   2) 继续/开始学习：先按 A07 契约 `LearningEntryContract.prepareLearning(bookRepository, bookId)`
 *      （即 setActiveBook）确保当前词书正确，再回调导航层进入学习页。
 *   不写任何学习状态/复习日志等学习数据。
 * - 加载失败进入 ERROR（可 [onRetry] 重新订阅）；首次发射前为 LOADING；未选词书/当前词书失效为 EMPTY。
 *
 * @param studyRepository 学习/复习/统计仓库（只读 observeHomeOverview）。
 * @param bookRepository 词书仓库（observeBooks / getNotebookBook / setActiveBook）。
 * @param clock 注入时钟（用于顶栏本地日期文案，默认 [SystemAppClock]）。
 * @param ioDispatcher 仓库访问调度器（默认 [Dispatchers.IO]；测试可注入）。
 */
class HomeViewModel(
    private val studyRepository: StudyRepository,
    private val bookRepository: BookRepository,
    private val clock: AppClock = SystemAppClock(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private sealed interface LoadState {
        data object Loading : LoadState

        data class Ready(
            val overview: HomeOverview,
            val books: List<BookPlan>,
        ) : LoadState

        data class Failed(val message: String) : LoadState
    }

    private data class LocalState(
        val switchingBookId: Long? = null,
        val learningBusy: Boolean = false,
        val notice: String? = null,
    )

    private val retryTrigger = MutableStateFlow(0)
    private val local = MutableStateFlow(LocalState())

    @OptIn(ExperimentalCoroutinesApi::class)
    private val loadFlow: Flow<LoadState> = retryTrigger
        .flatMapLatest {
            flow {
                emit(LoadState.Loading)
                try {
                    combine(
                        studyRepository.observeHomeOverview(),
                        bookRepository.observeBooks(),
                    ) { overview, books -> LoadState.Ready(overview, books) }
                        .collect { emit(it) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emit(LoadState.Failed(e.message?.takeIf { it.isNotBlank() } ?: "未知错误"))
                }
            }
        }
        .flowOn(ioDispatcher)

    val state: StateFlow<HomeUiState> = combine(loadFlow, local) { load, localState ->
        val dateLabel = formatHomeDate(clock.now(), clock.zoneId())
        when (load) {
            LoadState.Loading -> HomeUiState(
                phase = HomePhase.LOADING,
                dateLabel = dateLabel,
                switchingBookId = localState.switchingBookId,
                learningBusy = localState.learningBusy,
                notice = localState.notice,
            )

            is LoadState.Failed -> HomeUiState(
                phase = HomePhase.ERROR,
                dateLabel = dateLabel,
                errorMessage = load.message,
                switchingBookId = localState.switchingBookId,
                learningBusy = localState.learningBusy,
                notice = localState.notice,
            )

            is LoadState.Ready -> mapHomeData(
                overview = load.overview,
                books = load.books,
                dateLabel = dateLabel,
                switchingBookId = localState.switchingBookId,
                learningBusy = localState.learningBusy,
                notice = localState.notice,
            )
        }
    }
        .flowOn(ioDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = HomeUiState(
                phase = HomePhase.LOADING,
                dateLabel = formatHomeDate(clock.now(), clock.zoneId()),
            ),
        )

    init {
        viewModelScope.launch {
            try {
                // A07 口径补偿：生词本虚拟词书行惰性创建，确保切换列表可展示生词本。
                withContext(ioDispatcher) { bookRepository.getNotebookBook() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 补建失败不阻塞首页；后续数据流仍可正常展示其它词书。
            }
        }
    }

    /** 错误态重试：重新订阅首页数据流（进入 LOADING，成功后恢复 CONTENT/EMPTY）。 */
    fun onRetry() {
        local.update { it.copy(notice = null) }
        retryTrigger.update { it + 1 }
    }

    /**
     * 用户主动切换当前词书：经 [BookRepository.setActiveBook] 写入 settings.active_book_id，
     * 随后 observeHomeOverview/observeBooks 数据流自动刷新首页；失败以 notice 反馈。
     */
    fun onSetActiveBook(bookId: Long) {
        val current = state.value
        if (current.activeBookId == bookId) return
        if (local.value.switchingBookId != null || local.value.learningBusy) return
        val bookName = current.books.firstOrNull { it.bookId == bookId }?.name
        local.update { it.copy(switchingBookId = bookId, notice = null) }
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) { bookRepository.setActiveBook(bookId) }
                local.update {
                    it.copy(
                        switchingBookId = null,
                        notice = switchBookNotice(bookName ?: "词书"),
                    )
                }
            } catch (e: CancellationException) {
                local.update { it.copy(switchingBookId = null) }
                throw e
            } catch (e: Exception) {
                local.update {
                    it.copy(
                        switchingBookId = null,
                        notice = switchBookErrorNotice(e.message),
                    )
                }
            }
        }
    }

    /**
     * 继续/开始学习：有当前词书时先执行 [LearningEntryContract.prepareLearning] 确保 activeBookId 正确，
     * 成功后在主线程调用 [onReady]（由路由层映射到学习页导航）；失败以 notice 反馈且不回调。
     * 无当前词书或已有写操作进行中时忽略。
     */
    fun onStartLearning(onReady: () -> Unit) {
        val current = state.value
        val bookId = current.activeBookId
        if (current.phase != HomePhase.CONTENT || bookId == null) return
        if (local.value.learningBusy || local.value.switchingBookId != null) return
        local.update { it.copy(learningBusy = true, notice = null) }
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) {
                    LearningEntryContract.prepareLearning(bookRepository, bookId)
                }
                local.update { it.copy(learningBusy = false) }
                onReady()
            } catch (e: CancellationException) {
                local.update { it.copy(learningBusy = false) }
                throw e
            } catch (e: Exception) {
                local.update {
                    it.copy(
                        learningBusy = false,
                        notice = startLearningErrorNotice(e.message),
                    )
                }
            }
        }
    }
}
