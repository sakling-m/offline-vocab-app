package com.personal.offlinevocab.feature.settings.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.BackupImportMode
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.repository.BackupService
import com.personal.offlinevocab.core.repository.LookupRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.feature.settings.backup.BackupFileGateway
import com.personal.offlinevocab.feature.settings.domain.BackupExportPhase
import com.personal.offlinevocab.feature.settings.domain.BackupExportResultUi
import com.personal.offlinevocab.feature.settings.domain.BackupImportPhase
import com.personal.offlinevocab.feature.settings.domain.BackupUiState
import com.personal.offlinevocab.feature.settings.domain.IntInputResult
import com.personal.offlinevocab.feature.settings.domain.SettingsPhase
import com.personal.offlinevocab.feature.settings.domain.SettingsUiState
import com.personal.offlinevocab.feature.settings.domain.backupExportCanceledNotice
import com.personal.offlinevocab.feature.settings.domain.backupExportErrorNotice
import com.personal.offlinevocab.feature.settings.domain.backupExportSavedNotice
import com.personal.offlinevocab.feature.settings.domain.backupImportCanceledNotice
import com.personal.offlinevocab.feature.settings.domain.backupImportFailedNotice
import com.personal.offlinevocab.feature.settings.domain.backupImportInvalidNotice
import com.personal.offlinevocab.feature.settings.domain.backupImportReadErrorDetail
import com.personal.offlinevocab.feature.settings.domain.backupImportSucceededNotice
import com.personal.offlinevocab.feature.settings.domain.formatSettingsDateTime
import com.personal.offlinevocab.feature.settings.domain.onlineCacheClearErrorNotice
import com.personal.offlinevocab.feature.settings.domain.onlineCacheClearedNotice
import com.personal.offlinevocab.feature.settings.domain.settingsSaveErrorNotice
import com.personal.offlinevocab.feature.settings.domain.settingsSavedNotice
import com.personal.offlinevocab.feature.settings.domain.validateAutoGraduateDaysInput
import com.personal.offlinevocab.feature.settings.domain.validateDailyNewInput
import com.personal.offlinevocab.feature.settings.domain.validateDailyReviewLimitInput
import com.personal.offlinevocab.ui.theme.AppFontFamily
import com.personal.offlinevocab.ui.theme.FontScalePreset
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
 * A14b 设置页 ViewModel（设置 + 备份；关于页为独立无状态页面）。
 *
 * 约束与口径：
 * - 设置全部经 [SettingsRepository]（observeSettings / 各 setXxx / resetToDefaults）读写；
 *   不访问 SettingDao/SQL，不在本类复制仓库的夹取规则；UI 侧先校验数值输入，非法输入不调用仓库并给出提示。
 * - 备份经注入的 [BackupService] 导出/预检/导入；文件选择与读写全部经注入的 [BackupFileGateway]，
 *   本类不持有 Android Context、不申请存储权限、不联网。
 * - 所有仓库与备份/文件 IO 访问都在注入的 [ioDispatcher] 执行；文件选择器调用在主线程进行。
 * - 导出/导入的取消与失败均给出稳定 notice；预检失败/导入失败不得改动数据（由 BackupService 保证）。
 *
 * @param settingsRepository 设置仓库。
 * @param backupService 备份服务（生产为 feature.settings.backup.BackupServiceImpl）。
 * @param fileGateway 备份文件选择/读写边界（生产为 SAF 实现，测试注入 Fake）。
 * @param lookupRepository 可选；非空时提供「清空在线缓存」（仅调用 clearOnlineCache，不依赖网络模块）。
 * @param clock 注入时钟（用于展示预检/导出时间，默认 [SystemAppClock]）。
 * @param ioDispatcher 仓库/备份/文件 IO 调度器（默认 [Dispatchers.IO]，测试可注入）。
 */
class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val backupService: BackupService,
    private val fileGateway: BackupFileGateway,
    private val lookupRepository: LookupRepository? = null,
    private val clock: AppClock = SystemAppClock(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private sealed interface LoadState {
        data object Loading : LoadState
        data class Ready(val settings: AppSettings) : LoadState
        data class Failed(val message: String) : LoadState
    }

    private data class LocalState(
        val dailyNewDraft: String? = null,
        val dailyNewError: String? = null,
        val dailyReviewLimitDraft: String? = null,
        val dailyReviewLimitError: String? = null,
        val autoGraduateDraft: String? = null,
        val autoGraduateError: String? = null,
        val notice: String? = null,
        val clearingCache: Boolean = false,
        val backup: BackupUiState = BackupUiState(),
    )

    private val retryTrigger = MutableStateFlow(0)
    private val local = MutableStateFlow(LocalState())
    private var pendingImportJson: String? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    private val loadFlow: Flow<LoadState> = retryTrigger
        .flatMapLatest {
            flow {
                emit(LoadState.Loading)
                try {
                    settingsRepository.observeSettings().collect { emit(LoadState.Ready(it)) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emit(LoadState.Failed(e.message?.takeIf { it.isNotBlank() } ?: "未知错误"))
                }
            }
        }
        .flowOn(ioDispatcher)

    val state: StateFlow<SettingsUiState> = combine(loadFlow, local) { load, localState ->
        val precheckLabel = localState.backup.precheck?.exportedAt?.let { ms ->
            formatSettingsDateTime(ms, clock.zoneId())
        }
        when (load) {
            LoadState.Loading -> SettingsUiState(
                phase = SettingsPhase.LOADING,
                notice = localState.notice,
                clearingOnlineCache = localState.clearingCache,
                backup = localState.backup,
                precheckExportedAtLabel = precheckLabel,
            )
            is LoadState.Failed -> SettingsUiState(
                phase = SettingsPhase.ERROR,
                errorMessage = load.message,
                notice = localState.notice,
                clearingOnlineCache = localState.clearingCache,
                backup = localState.backup,
                precheckExportedAtLabel = precheckLabel,
            )
            is LoadState.Ready -> {
                val settings = load.settings
                SettingsUiState(
                    phase = SettingsPhase.CONTENT,
                    settings = settings,
                    dailyNewInput = localState.dailyNewDraft ?: settings.dailyNew.toString(),
                    dailyNewError = localState.dailyNewError,
                    dailyReviewLimitInput = localState.dailyReviewLimitDraft ?: settings.dailyReviewLimit.toString(),
                    dailyReviewLimitError = localState.dailyReviewLimitError,
                    autoGraduateInput = localState.autoGraduateDraft ?: settings.autoGraduateThresholdDays.toString(),
                    autoGraduateError = localState.autoGraduateError,
                    notice = localState.notice,
                    clearingOnlineCache = localState.clearingCache,
                    backup = localState.backup,
                    precheckExportedAtLabel = precheckLabel,
                )
            }
        }
    }
        .flowOn(ioDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = SettingsUiState(phase = SettingsPhase.LOADING),
        )

    // ---------------------------------------------------------------- 加载/重试

    fun onRetry() {
        local.update { it.copy(notice = null) }
        retryTrigger.update { it + 1 }
    }

    // ---------------------------------------------------------------- 数值输入（草稿 + 校验）

    fun onDailyNewChange(text: String) {
        local.update { it.copy(dailyNewDraft = text, dailyNewError = null) }
    }

    fun onSaveDailyNew() {
        when (val result = validateDailyNewInput(state.value.dailyNewInput)) {
            is IntInputResult.Invalid -> local.update { it.copy(dailyNewError = result.message) }
            is IntInputResult.Valid -> {
                local.update { it.copy(dailyNewError = null, notice = null) }
                viewModelScope.launch {
                    try {
                        withContext(ioDispatcher) { settingsRepository.setDailyNew(result.value) }
                        local.update {
                            it.copy(
                                dailyNewDraft = null,
                                dailyNewError = null,
                                notice = settingsSavedNotice("每日新词数", result.value.toString()),
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        local.update { it.copy(notice = settingsSaveErrorNotice(e.message)) }
                    }
                }
            }
        }
    }

    fun onDailyReviewLimitChange(text: String) {
        local.update { it.copy(dailyReviewLimitDraft = text, dailyReviewLimitError = null) }
    }

    fun onSaveDailyReviewLimit() {
        when (val result = validateDailyReviewLimitInput(state.value.dailyReviewLimitInput)) {
            is IntInputResult.Invalid -> local.update { it.copy(dailyReviewLimitError = result.message) }
            is IntInputResult.Valid -> {
                local.update { it.copy(dailyReviewLimitError = null, notice = null) }
                viewModelScope.launch {
                    try {
                        withContext(ioDispatcher) { settingsRepository.setDailyReviewLimit(result.value) }
                        local.update {
                            it.copy(
                                dailyReviewLimitDraft = null,
                                dailyReviewLimitError = null,
                                notice = settingsSavedNotice("每日复习上限", result.value.toString()),
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        local.update { it.copy(notice = settingsSaveErrorNotice(e.message)) }
                    }
                }
            }
        }
    }

    fun onAutoGraduateChange(text: String) {
        local.update { it.copy(autoGraduateDraft = text, autoGraduateError = null) }
    }

    fun onSaveAutoGraduate() {
        when (val result = validateAutoGraduateDaysInput(state.value.autoGraduateInput)) {
            is IntInputResult.Invalid -> local.update { it.copy(autoGraduateError = result.message) }
            is IntInputResult.Valid -> {
                local.update { it.copy(autoGraduateError = null, notice = null) }
                viewModelScope.launch {
                    try {
                        withContext(ioDispatcher) { settingsRepository.setAutoGraduateThresholdDays(result.value) }
                        val label = if (result.value == 0) "已关闭" else "${result.value} 天"
                        local.update {
                            it.copy(
                                autoGraduateDraft = null,
                                autoGraduateError = null,
                                notice = settingsSavedNotice("自动毕业阈值", label),
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        local.update { it.copy(notice = settingsSaveErrorNotice(e.message)) }
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- 开关/选项类设置

    fun onPassStreakChange(streak: Int) {
        runSettingWrite { settingsRepository.setPassStreak(streak) }
    }

    fun onAutoPronounceChange(enabled: Boolean) {
        runSettingWrite { settingsRepository.setAutoPronounce(enabled) }
    }

    fun onShowEnglishDefinitionChange(enabled: Boolean) {
        runSettingWrite { settingsRepository.setShowEnglishDefinition(enabled) }
    }

    fun onSpeechRateChange(rate: Float) {
        runSettingWrite { settingsRepository.setSpeechRate(rate) }
    }

    fun onThemeModeChange(mode: ThemeMode) {
        runSettingWrite { settingsRepository.setThemeMode(mode) }
    }

    fun onFontScaleChange(preset: FontScalePreset) {
        runSettingWrite { settingsRepository.setFontScale(preset.scale) }
    }

    fun onFontFamilyChange(font: AppFontFamily) {
        runSettingWrite { settingsRepository.setFontFamily(font.id) }
    }

    fun onListenIntervalChange(seconds: Int) {
        runSettingWrite { settingsRepository.setListenIntervalSeconds(seconds) }
    }

    fun onListenKeepScreenOnChange(enabled: Boolean) {
        runSettingWrite { settingsRepository.setListenKeepScreenOn(enabled) }
    }

    fun onOnlineLookupEnabledChange(enabled: Boolean) {
        runSettingWrite { settingsRepository.setOnlineLookupEnabled(enabled) }
    }

    fun onOnlineLookupAutoChange(auto: Boolean) {
        runSettingWrite { settingsRepository.setOnlineLookupAuto(auto) }
    }

    private fun runSettingWrite(write: suspend () -> Unit) {
        local.update { it.copy(notice = null) }
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) { write() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                local.update { it.copy(notice = settingsSaveErrorNotice(e.message)) }
            }
        }
    }

    /** 清空在线查词缓存（调用 LookupRepository.clearOnlineCache；不依赖网络模块）。 */
    fun onClearOnlineCache() {
        val repository = lookupRepository ?: return
        if (local.value.clearingCache) return
        local.update { it.copy(clearingCache = true, notice = null) }
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) { repository.clearOnlineCache() }
                local.update { it.copy(clearingCache = false, notice = onlineCacheClearedNotice()) }
            } catch (e: CancellationException) {
                local.update { it.copy(clearingCache = false) }
                throw e
            } catch (e: Exception) {
                local.update { it.copy(clearingCache = false, notice = onlineCacheClearErrorNotice(e.message)) }
            }
        }
    }

    // ---------------------------------------------------------------- 备份：导出

    fun onIncludeLookupHistoryChange(include: Boolean) {
        local.update { it.copy(backup = it.backup.copy(includeLookupHistory = include)) }
    }

    fun onExportBackup() {
        val current = local.value.backup
        if (current.exporting || current.importing) return
        local.update {
            it.copy(
                notice = null,
                backup = it.backup.copy(
                    exportPhase = BackupExportPhase.EXPORTING,
                    exportResult = null,
                    exportError = null,
                ),
            )
        }
        viewModelScope.launch {
            try {
                val include = local.value.backup.includeLookupHistory
                val exported = withContext(ioDispatcher) { backupService.export(include) }
                val handle = fileGateway.pickExportTarget(exported.fileName)
                if (handle == null) {
                    local.update {
                        it.copy(
                            notice = backupExportCanceledNotice(),
                            backup = it.backup.copy(exportPhase = BackupExportPhase.IDLE),
                        )
                    }
                    return@launch
                }
                val displayName = fileGateway.displayName(handle) ?: exported.fileName
                withContext(ioDispatcher) { fileGateway.writeText(handle, exported.json) }
                val resultUi = BackupExportResultUi(
                    fileName = displayName,
                    suggestedFileName = exported.fileName,
                    sizeBytes = exported.json.toByteArray(Charsets.UTF_8).size.toLong(),
                    exportedAt = exported.exportedAt,
                    exportedAtLabel = formatSettingsDateTime(exported.exportedAt, clock.zoneId()),
                    counts = exported.counts,
                )
                local.update {
                    it.copy(
                        notice = backupExportSavedNotice(displayName),
                        backup = it.backup.copy(
                            exportPhase = BackupExportPhase.SUCCESS,
                            exportResult = resultUi,
                            exportError = null,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                local.update { it.copy(backup = it.backup.copy(exportPhase = BackupExportPhase.IDLE)) }
                throw e
            } catch (e: Exception) {
                val detail = e.message?.takeIf { it.isNotBlank() } ?: "未知错误"
                local.update {
                    it.copy(
                        notice = backupExportErrorNotice(detail),
                        backup = it.backup.copy(exportPhase = BackupExportPhase.ERROR, exportError = detail),
                    )
                }
            }
        }
    }

    // ---------------------------------------------------------------- 备份：导入（选择 → 预检 → 确认 → 导入）

    fun onImportBackup() {
        val current = local.value.backup
        if (current.importing || current.exporting) return
        local.update {
            it.copy(
                notice = null,
                backup = it.backup.copy(
                    importPhase = BackupImportPhase.PRECHECKING,
                    pendingFileName = null,
                    precheck = null,
                    importReport = null,
                    importErrors = emptyList(),
                    importWarnings = emptyList(),
                ),
            )
        }
        pendingImportJson = null
        viewModelScope.launch {
            try {
                val handle = fileGateway.pickImportSource()
                if (handle == null) {
                    local.update {
                        it.copy(
                            notice = backupImportCanceledNotice(),
                            backup = it.backup.copy(importPhase = BackupImportPhase.IDLE),
                        )
                    }
                    return@launch
                }
                val displayName = fileGateway.displayName(handle) ?: handle
                local.update { it.copy(backup = it.backup.copy(pendingFileName = displayName)) }
                val json = withContext(ioDispatcher) { fileGateway.readText(handle) }
                val precheck = withContext(ioDispatcher) { backupService.precheck(json) }
                if (precheck.valid) {
                    pendingImportJson = json
                    local.update {
                        it.copy(
                            backup = it.backup.copy(
                                importPhase = BackupImportPhase.PRECHECK_READY,
                                precheck = precheck,
                                importErrors = emptyList(),
                                importWarnings = precheck.warnings,
                            ),
                        )
                    }
                } else {
                    pendingImportJson = null
                    local.update {
                        it.copy(
                            notice = backupImportInvalidNotice(),
                            backup = it.backup.copy(
                                importPhase = BackupImportPhase.ERROR,
                                precheck = precheck,
                                importErrors = precheck.errors,
                                importWarnings = precheck.warnings,
                            ),
                        )
                    }
                }
            } catch (e: CancellationException) {
                local.update { it.copy(backup = it.backup.copy(importPhase = BackupImportPhase.IDLE)) }
                throw e
            } catch (e: Exception) {
                val detail = e.message?.takeIf { it.isNotBlank() } ?: "未知错误"
                local.update {
                    it.copy(
                        notice = backupImportFailedNotice(),
                        backup = it.backup.copy(
                            importPhase = BackupImportPhase.ERROR,
                            importErrors = listOf(backupImportReadErrorDetail(detail)),
                            importWarnings = emptyList(),
                        ),
                    )
                }
            }
        }
    }

    fun onImportModeChange(mode: BackupImportMode) {
        val current = local.value.backup
        if (current.importing) return
        local.update { it.copy(backup = it.backup.copy(importMode = mode)) }
    }

    fun onConfirmImport() {
        val current = local.value.backup
        val json = pendingImportJson ?: return
        if (current.importPhase != BackupImportPhase.PRECHECK_READY) return
        local.update {
            it.copy(
                notice = null,
                backup = it.backup.copy(importPhase = BackupImportPhase.IMPORTING, importErrors = emptyList()),
            )
        }
        viewModelScope.launch {
            try {
                val mode = local.value.backup.importMode
                val report = withContext(ioDispatcher) { backupService.import(json, mode) }
                if (report.success) {
                    pendingImportJson = null
                    local.update {
                        it.copy(
                            notice = backupImportSucceededNotice(mode),
                            backup = it.backup.copy(
                                importPhase = BackupImportPhase.SUCCESS,
                                importReport = report,
                                importErrors = emptyList(),
                                importWarnings = report.warnings,
                            ),
                        )
                    }
                } else {
                    local.update {
                        it.copy(
                            notice = backupImportFailedNotice(),
                            backup = it.backup.copy(
                                importPhase = BackupImportPhase.ERROR,
                                importReport = report,
                                importErrors = report.errors,
                                importWarnings = report.warnings,
                            ),
                        )
                    }
                }
            } catch (e: CancellationException) {
                local.update { it.copy(backup = it.backup.copy(importPhase = BackupImportPhase.PRECHECK_READY)) }
                throw e
            } catch (e: Exception) {
                val detail = e.message?.takeIf { it.isNotBlank() } ?: "未知错误"
                local.update {
                    it.copy(
                        notice = backupImportFailedNotice(),
                        backup = it.backup.copy(
                            importPhase = BackupImportPhase.ERROR,
                            importErrors = listOf("导入失败，现有数据未改动：$detail"),
                        ),
                    )
                }
            }
        }
    }

    /** 取消/关闭当前预检或导入结果面板（不影响已落库数据）。 */
    fun onCancelPendingImport() {
        if (local.value.backup.importing) return
        pendingImportJson = null
        local.update {
            it.copy(
                backup = it.backup.copy(
                    importPhase = BackupImportPhase.IDLE,
                    pendingFileName = null,
                    precheck = null,
                    importReport = null,
                    importErrors = emptyList(),
                    importWarnings = emptyList(),
                ),
            )
        }
    }
}
