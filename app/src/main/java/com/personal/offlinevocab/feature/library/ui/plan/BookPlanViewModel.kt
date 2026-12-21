package com.personal.offlinevocab.feature.library.ui.plan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.BookPlan
import com.personal.offlinevocab.core.model.BookSource
import com.personal.offlinevocab.core.model.DailyStat
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.feature.library.LearningEntryContract
import com.personal.offlinevocab.feature.library.domain.LibraryPlanCalculator
import com.personal.offlinevocab.feature.library.domain.PlanSummary
import com.personal.offlinevocab.feature.library.domain.UnitRangeInputError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class BookPlanUiState(
    val loading: Boolean = true,
    val notFound: Boolean = false,
    val plan: BookPlan? = null,
    val summary: PlanSummary? = null,
    val active: Boolean = false,
    val activeBookName: String? = null,
    val settings: AppSettings = AppSettings.DEFAULTS,
    val todayStat: DailyStat? = null,
    val rangeStartInput: String = "",
    val rangeEndInput: String = "",
    val rangeError: UnitRangeInputError? = null,
    val busy: Boolean = false,
    val message: String? = null,
    val deleted: Boolean = false,
    val canDelete: Boolean = false,
    val isNotebook: Boolean = false,
)

/**
 * 学习计划页 ViewModel：组合 `observeBookPlan` / `observeActiveBook` / 设置仓库 / `observeTodayStat`，
 * 提供当前词书切换、单元范围（getUnitRange/setUnitRange）、重置进度（resetBookProgress）、
 * 删除自定义词书与开始学习入口。
 */
class BookPlanViewModel(
    private val bookId: Long,
    private val bookRepository: BookRepository,
    private val studyRepository: StudyRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private data class LocalState(
        val rangeStartInput: String? = null,
        val rangeEndInput: String? = null,
        val rangeError: UnitRangeInputError? = null,
        val busy: Boolean = false,
        val message: String? = null,
        val deleted: Boolean = false,
    )

    private val local = MutableStateFlow(LocalState())

    val state: StateFlow<BookPlanUiState> = combine(
        bookRepository.observeBookPlan(bookId),
        bookRepository.observeActiveBook(),
        settingsRepository.observeSettings(),
        studyRepository.observeTodayStat(),
        local,
    ) { plan, activePlan, settings, todayStat, localState ->
        val active = plan != null && activePlan?.book?.id == plan.book.id
        val book = plan?.book
        BookPlanUiState(
            loading = false,
            notFound = plan == null,
            plan = plan,
            summary = plan?.let { LibraryPlanCalculator.summarize(it, settings, todayStat, active) },
            active = active,
            activeBookName = activePlan?.book?.name,
            settings = settings,
            todayStat = todayStat,
            rangeStartInput = localState.rangeStartInput ?: plan?.unitRange?.start?.toString() ?: "",
            rangeEndInput = localState.rangeEndInput ?: plan?.unitRange?.endInclusive?.toString() ?: "",
            rangeError = localState.rangeError,
            busy = localState.busy,
            message = localState.message,
            deleted = localState.deleted,
            canDelete = book != null && !book.isNotebook && book.isCustom &&
                (book.source == BookSource.IMPORT || book.source == BookSource.BBDC_EXPORT),
            isNotebook = book?.isNotebook == true,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, BookPlanUiState())

    fun onRangeStartChange(value: String) {
        local.value = local.value.copy(rangeStartInput = value, rangeError = null)
    }

    fun onRangeEndChange(value: String) {
        local.value = local.value.copy(rangeEndInput = value, rangeError = null)
    }

    fun applyUnitRange() {
        val current = state.value
        val plan = current.plan ?: return
        if (current.isNotebook) {
            local.value = local.value.copy(message = "生词本词条动态变化，不支持固定单元范围")
            return
        }
        val validation = LibraryPlanCalculator.validateRangeInput(
            startText = current.rangeStartInput,
            endText = current.rangeEndInput,
            totalWords = plan.book.total,
        )
        if (validation.error != null) {
            local.value = local.value.copy(rangeError = validation.error)
            return
        }
        val range = validation.range ?: return
        viewModelScope.launch {
            local.value = local.value.copy(busy = true, rangeError = null, message = null)
            try {
                bookRepository.setUnitRange(bookId, range)
                local.value = local.value.copy(
                    busy = false,
                    rangeStartInput = null,
                    rangeEndInput = null,
                    message = "已设置学习范围 ${range.start}–${range.endInclusive}",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                local.value = local.value.copy(busy = false, message = e.message ?: "设置学习范围失败")
            }
        }
    }

    fun clearUnitRange() {
        viewModelScope.launch {
            local.value = local.value.copy(busy = true, rangeError = null, message = null)
            try {
                bookRepository.setUnitRange(bookId, null)
                local.value = local.value.copy(
                    busy = false,
                    rangeStartInput = null,
                    rangeEndInput = null,
                    message = "已恢复学习整本词书",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                local.value = local.value.copy(busy = false, message = e.message ?: "清除学习范围失败")
            }
        }
    }

    fun resetProgress() {
        viewModelScope.launch {
            local.value = local.value.copy(busy = true, message = null, rangeError = null)
            try {
                bookRepository.resetBookProgress(bookId)
                local.value = local.value.copy(
                    busy = false,
                    rangeStartInput = null,
                    rangeEndInput = null,
                    message = "已重置本书学习进度（共有词状态与复习记录已保留）",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                local.value = local.value.copy(busy = false, message = e.message ?: "重置学习进度失败")
            }
        }
    }

    fun setActive() {
        viewModelScope.launch {
            local.value = local.value.copy(busy = true, message = null)
            try {
                bookRepository.setActiveBook(bookId)
                local.value = local.value.copy(busy = false, message = "已将本书设为当前词书")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                local.value = local.value.copy(busy = false, message = e.message ?: "切换当前词书失败")
            }
        }
    }

    fun startLearning(onReady: () -> Unit) {
        viewModelScope.launch {
            local.value = local.value.copy(busy = true, message = null)
            try {
                LearningEntryContract.prepareLearning(bookRepository, bookId)
                local.value = local.value.copy(busy = false)
                onReady()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                local.value = local.value.copy(busy = false, message = e.message ?: "无法开始学习，请稍后重试")
            }
        }
    }

    fun deleteBook(onDeleted: () -> Unit) {
        if (!state.value.canDelete) return
        viewModelScope.launch {
            local.value = local.value.copy(busy = true, message = null)
            try {
                bookRepository.deleteCustomBook(bookId)
                local.value = local.value.copy(busy = false, deleted = true)
                onDeleted()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                local.value = local.value.copy(busy = false, message = e.message ?: "删除词书失败")
            }
        }
    }

    fun clearMessage() {
        local.value = local.value.copy(message = null)
    }
}
