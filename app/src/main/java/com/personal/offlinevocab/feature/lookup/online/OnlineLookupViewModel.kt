package com.personal.offlinevocab.feature.lookup.online

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.network.NetworkStatusProvider
import com.personal.offlinevocab.core.network.OnlineLookupDataSource
import com.personal.offlinevocab.core.network.OnlineLookupFailure
import com.personal.offlinevocab.core.network.OnlineLookupFailureKind
import com.personal.offlinevocab.core.repository.LookupRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * A12 在线查词 ViewModel（仅本地查词全部未命中时的附加兜底，不影响本地查词与学习闭环）。
 *
 * 入口条件（全部满足才 [OnlineLookupUiState.visible] = true，否则组件不渲染任何在线入口）：
 * 1. 本地查词全部未命中（由上层传入 `showNoResult = true` 且 `localHasHit = false`）；
 * 2. 设置 `onlineLookupEnabled = true`；
 * 3. 当前联网（[NetworkStatusProvider.isOnline] / observeOnline）；
 * 4. 数据源可用（[OnlineLookupDataSource.isAvailable]；默认配置因条款未核实为 false）。
 *
 * 行为：
 * - 设置 `onlineLookupAuto = false`（默认）：只显示「在线查询」按钮，由用户点击发起；
 * - 设置 `onlineLookupAuto = true`：本地未命中且满足入口条件时自动发起一次查询（不重复自动触发/不重试轰炸）；
 * - 断网、关闭开关或数据源不可用：立即取消进行中的请求并隐藏在线入口；恢复联网后按当前模式显示按钮或自动查询；
 * - 缓存命中（[OnlineLookupService]）不发起网络请求，第二次查询同一词直接展示缓存结果并标记来自缓存；
 * - 失败（超时/网络/HTTP 非 2xx/坏 JSON/空结果）给出稳定提示，保持本地结果/本地空态不变；
 * - 取消进行中的请求；清空在线缓存（调用 [LookupRepository.clearOnlineCache]）。
 *
 * 所有耗时操作（缓存读写、在线查询）在注入的 [ioDispatcher] 执行；时钟一律使用注入的 [clock]。
 */
class OnlineLookupViewModel(
    lookupRepository: LookupRepository,
    private val settingsRepository: SettingsRepository,
    private val dataSource: OnlineLookupDataSource,
    private val networkStatusProvider: NetworkStatusProvider,
    clock: AppClock,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val service = OnlineLookupService(lookupRepository, dataSource, clock)

    private val _ui = MutableStateFlow(OnlineLookupUiState())
    val state: StateFlow<OnlineLookupUiState> = _ui.asStateFlow()

    private var settings: AppSettings = AppSettings.DEFAULTS
    private var settingsLoaded: Boolean = false
    private var online: Boolean = runCatching { networkStatusProvider.isOnline() }.getOrDefault(false)
    private var contextQuery: String? = null
    private var autoAttemptedForContext: Boolean = false
    private var lookupJob: Job? = null
    private var clearJob: Job? = null
    private var lookupSequence: Long = 0L

    init {
        viewModelScope.launch {
            settingsRepository.observeSettings()
                .catch {
                    // 设置读取失败时按关闭处理（失败即隐藏在线入口），不影响本地查词。
                    settingsLoaded = false
                    refresh(triggerAuto = false)
                }
                .collect { updated ->
                    settings = updated
                    settingsLoaded = true
                    refresh(triggerAuto = true)
                }
        }
        viewModelScope.launch {
            networkStatusProvider.observeOnline()
                .catch { emit(runCatching { networkStatusProvider.isOnline() }.getOrDefault(false)) }
                .collect { isOnline ->
                    online = isOnline
                    refresh(triggerAuto = true)
                }
        }
    }

    /**
     * 由查词页在本地查词状态变化时调用（`OnlineLookupHost` 已自动同步 [com.personal.offlinevocab.feature.lookup.ui.LookupUiState]）。
     * - [query] 规范化后的查询串（A11b `searchedQuery`）；
     * - [localHasHit] 本地已有结果卡片；
     * - [showNoResult] 本地全部未命中（A11b `LookupUiState.showNoResult`）。
     */
    fun onLocalLookupState(query: String?, localHasHit: Boolean, showNoResult: Boolean) {
        val normalized = if (!localHasHit && showNoResult && !query.isNullOrBlank()) {
            query.trim().lowercase(Locale.ROOT)
        } else {
            null
        }
        if (normalized == null) {
            cancelLookupJob()
            contextQuery = null
            autoAttemptedForContext = false
            _ui.value = OnlineLookupUiState()
            return
        }
        if (contextQuery != normalized) {
            cancelLookupJob()
            contextQuery = normalized
            autoAttemptedForContext = false
            _ui.value = OnlineLookupUiState()
        }
        refresh(triggerAuto = true)
    }

    /** 手动点击「在线查询」/失败后手动重试：只发起一次请求（不自动重试循环）。 */
    fun onOnlineQueryClick() {
        val query = contextQuery ?: return
        if (!isEligible()) return
        val phase = _ui.value.phase
        if (phase == OnlineLookupPhase.LOADING || phase == OnlineLookupPhase.RESULT) return
        autoAttemptedForContext = true
        startLookup(query)
    }

    /** 取消进行中的在线查询：协程取消会触发传输层断开连接；回到「在线查询」按钮状态。 */
    fun onCancel() {
        if (_ui.value.phase != OnlineLookupPhase.LOADING) return
        cancelLookupJob()
        autoAttemptedForContext = true
        _ui.update { state ->
            if (state.visible) {
                state.copy(
                    phase = OnlineLookupPhase.IDLE,
                    result = null,
                    fromCache = false,
                    errorMessage = null,
                )
            } else {
                state
            }
        }
    }

    /** 清空在线查词缓存（调用 LookupRepository.clearOnlineCache），清空后当前结果回到可重新查询状态。 */
    fun onClearOnlineCache() {
        if (clearJob?.isActive == true) return
        clearJob = viewModelScope.launch {
            val cleared = try {
                withContext(ioDispatcher) { service.clearCache() }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            cancelLookupJob()
            autoAttemptedForContext = true
            _ui.update { state ->
                when {
                    !cleared -> state.copy(notice = "清空在线缓存失败")
                    state.visible -> state.copy(
                        phase = OnlineLookupPhase.IDLE,
                        result = null,
                        fromCache = false,
                        errorMessage = null,
                        notice = "已清空在线缓存",
                    )
                    else -> state.copy(notice = "已清空在线缓存")
                }
            }
            clearJob = null
        }
    }

    private fun isEligible(): Boolean =
        contextQuery != null && settingsLoaded && settings.onlineLookupEnabled && online && dataSource.isAvailable

    private fun refresh(triggerAuto: Boolean) {
        val query = contextQuery
        val current = _ui.value
        if (query == null || !isEligible()) {
            cancelLookupJob()
            if (current.visible || current.phase != OnlineLookupPhase.HIDDEN) {
                _ui.value = OnlineLookupUiState(
                    visible = false,
                    autoMode = settings.onlineLookupAuto,
                    phase = OnlineLookupPhase.HIDDEN,
                )
            }
            // 注意：不重置 autoAttemptedForContext。同一查询上下文只自动发起一次，
            // 断网/重连/设置变化不会自动重试已失败或已取消的自动请求（避免重试轰炸），需用户手动点击。
            return
        }
        val autoMode = settings.onlineLookupAuto
        val sameContext = current.visible && current.query == query
        if (sameContext && current.phase != OnlineLookupPhase.IDLE && current.phase != OnlineLookupPhase.HIDDEN) {
            if (current.autoMode != autoMode) {
                _ui.value = current.copy(autoMode = autoMode)
            }
            return
        }
        if (!sameContext || current.phase != OnlineLookupPhase.IDLE) {
            _ui.value = OnlineLookupUiState(
                visible = true,
                autoMode = autoMode,
                phase = OnlineLookupPhase.IDLE,
                query = query,
            )
        } else if (current.autoMode != autoMode) {
            _ui.value = current.copy(autoMode = autoMode)
        }
        if (triggerAuto && autoMode && !autoAttemptedForContext) {
            autoAttemptedForContext = true
            startLookup(query)
        }
    }

    private fun startLookup(query: String) {
        cancelLookupJob()
        val sequence = lookupSequence
        _ui.update { state ->
            state.copy(
                visible = true,
                autoMode = settings.onlineLookupAuto,
                phase = OnlineLookupPhase.LOADING,
                query = query,
                result = null,
                fromCache = false,
                errorMessage = null,
                notice = null,
            )
        }
        lookupJob = viewModelScope.launch {
            val outcome = try {
                withContext(ioDispatcher) { service.lookup(query) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                OnlineLookupFetchResult.Failure(OnlineLookupFailure(OnlineLookupFailureKind.UNKNOWN))
            }
            if (sequence != lookupSequence || contextQuery != query) return@launch
            applyOutcome(query, outcome)
            lookupJob = null
        }
    }

    private fun applyOutcome(query: String, outcome: OnlineLookupFetchResult) {
        _ui.update { state ->
            if (state.query != query || !state.visible) return@update state
            when (outcome) {
                is OnlineLookupFetchResult.Success -> state.copy(
                    phase = OnlineLookupPhase.RESULT,
                    result = outcome.result,
                    fromCache = outcome.fromCache,
                    errorMessage = null,
                )

                OnlineLookupFetchResult.NoEntry -> state.copy(
                    phase = OnlineLookupPhase.NO_ENTRY,
                    result = null,
                    fromCache = false,
                    errorMessage = null,
                )

                is OnlineLookupFetchResult.Failure -> state.copy(
                    phase = OnlineLookupPhase.ERROR,
                    result = null,
                    fromCache = false,
                    errorMessage = onlineLookupErrorMessage(outcome.failure),
                )
            }
        }
    }

    private fun cancelLookupJob() {
        lookupSequence++
        lookupJob?.cancel()
        lookupJob = null
    }

    override fun onCleared() {
        lookupJob?.cancel()
        clearJob?.cancel()
        super.onCleared()
    }
}
