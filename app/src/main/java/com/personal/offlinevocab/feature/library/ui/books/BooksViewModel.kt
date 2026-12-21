package com.personal.offlinevocab.feature.library.ui.books

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.BookPlan
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.feature.library.LearningEntryContract
import com.personal.offlinevocab.feature.library.domain.LibraryPlanCalculator
import com.personal.offlinevocab.feature.library.domain.PlanSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 选书页单张词书卡片的数据。 */
data class BookCardModel(
    val plan: BookPlan,
    val summary: PlanSummary,
)

data class BooksUiState(
    val loading: Boolean = true,
    val cards: List<BookCardModel> = emptyList(),
    val activeBookId: Long? = null,
    val activeBookName: String? = null,
    val dailyNew: Int = AppSettings.DEFAULTS.dailyNew,
    val busyBookId: Long? = null,
    val message: String? = null,
)

/**
 * 选书页 ViewModel：观察全部词书计划（含生词本虚拟词书）与当前词书、每日新词设置。
 * 首次进入时调用 `getNotebookBook()` 保证生词本系统词书行存在（A01：始终存在）。
 */
class BooksViewModel(
    private val bookRepository: BookRepository,
    settingsRepository: SettingsRepository,
) : ViewModel() {

    private data class LocalState(
        val busyBookId: Long? = null,
        val message: String? = null,
    )

    private val local = MutableStateFlow(LocalState())

    val state: StateFlow<BooksUiState> = combine(
        bookRepository.observeBooks(),
        bookRepository.observeActiveBook(),
        settingsRepository.observeSettings(),
        local,
    ) { plans, active, settings, localState ->
        val activeId = active?.book?.id
        BooksUiState(
            loading = false,
            cards = plans.map { plan ->
                BookCardModel(
                    plan = plan,
                    summary = LibraryPlanCalculator.summarize(
                        plan = plan,
                        settings = settings,
                        todayStat = null,
                        isActive = plan.book.id == activeId,
                    ),
                )
            },
            activeBookId = activeId,
            activeBookName = active?.book?.name,
            dailyNew = settings.dailyNew,
            busyBookId = localState.busyBookId,
            message = localState.message,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, BooksUiState())

    init {
        viewModelScope.launch {
            try {
                bookRepository.getNotebookBook()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 生词本虚拟词书惰性创建失败不阻塞词书列表；下次进入或加入生词时会重试。
            }
        }
    }

    fun setActive(bookId: Long) {
        viewModelScope.launch {
            local.value = local.value.copy(busyBookId = bookId, message = null)
            try {
                bookRepository.setActiveBook(bookId)
                val name = state.value.cards.firstOrNull { it.plan.book.id == bookId }?.plan?.book?.name ?: "词书"
                local.value = local.value.copy(busyBookId = null, message = "已将「$name」设为当前词书")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                local.value = local.value.copy(busyBookId = null, message = e.message ?: "切换当前词书失败")
            }
        }
    }

    /**
     * 开始学习：按 [LearningEntryContract] 先写入当前词书，再通过 [onReady] 交给导航层跳转学习页。
     */
    fun startLearning(bookId: Long, onReady: () -> Unit) {
        viewModelScope.launch {
            local.value = local.value.copy(busyBookId = bookId, message = null)
            try {
                LearningEntryContract.prepareLearning(bookRepository, bookId)
                local.value = local.value.copy(busyBookId = null)
                onReady()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                local.value = local.value.copy(busyBookId = null, message = e.message ?: "无法开始学习，请稍后重试")
            }
        }
    }

    fun clearMessage() {
        local.value = local.value.copy(message = null)
    }
}
