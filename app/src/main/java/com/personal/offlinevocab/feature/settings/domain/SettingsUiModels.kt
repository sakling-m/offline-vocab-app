package com.personal.offlinevocab.feature.settings.domain

import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.BackupCounts
import com.personal.offlinevocab.core.model.BackupImportMode
import com.personal.offlinevocab.core.model.BackupImportReport
import com.personal.offlinevocab.core.model.BackupPrecheck
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.ui.theme.AppFontFamily
import com.personal.offlinevocab.ui.theme.FontScalePreset

/**
 * A14b 设置/备份/关于的纯 Kotlin UI 状态模型（不含 Compose / Android / Room 依赖，可用纯 JVM 单测覆盖）。
 */

/** 设置页加载阶段。 */
enum class SettingsPhase { LOADING, CONTENT, ERROR }

/** 备份导出阶段。 */
enum class BackupExportPhase { IDLE, EXPORTING, SUCCESS, ERROR }

/** 备份导入阶段（PRECHECK_READY 表示预检通过、等待用户确认模式并导入）。 */
enum class BackupImportPhase { IDLE, PRECHECKING, PRECHECK_READY, IMPORTING, SUCCESS, ERROR }

/** 最近一次成功导出给 UI 的摘要（JSON 字符串本身不放进 UI 状态）。 */
data class BackupExportResultUi(
    val fileName: String,
    val suggestedFileName: String,
    val sizeBytes: Long,
    val exportedAt: Long,
    val exportedAtLabel: String,
    val counts: BackupCounts,
)

/** 备份区域状态。 */
data class BackupUiState(
    val includeLookupHistory: Boolean = true,
    val exportPhase: BackupExportPhase = BackupExportPhase.IDLE,
    val exportResult: BackupExportResultUi? = null,
    val exportError: String? = null,
    val importPhase: BackupImportPhase = BackupImportPhase.IDLE,
    val pendingFileName: String? = null,
    val precheck: BackupPrecheck? = null,
    val importMode: BackupImportMode = BackupImportMode.MERGE,
    val importReport: BackupImportReport? = null,
    val importErrors: List<String> = emptyList(),
    val importWarnings: List<String> = emptyList(),
) {
    val exporting: Boolean get() = exportPhase == BackupExportPhase.EXPORTING

    val importing: Boolean
        get() = importPhase == BackupImportPhase.PRECHECKING || importPhase == BackupImportPhase.IMPORTING

    val canExport: Boolean get() = !exporting && !importing

    val canImport: Boolean get() = !importing && !exporting

    /** 预检通过且等待确认或正在写入时才显示导入模式与确认按钮。 */
    val showImportConfirmActions: Boolean
        get() = precheck?.valid == true &&
            (importPhase == BackupImportPhase.PRECHECK_READY || importPhase == BackupImportPhase.IMPORTING)

    /** 预检失败或导入失败时展示的错误列表。 */
    val visibleErrors: List<String>
        get() = when {
            precheck?.valid == false -> precheck.errors
            importErrors.isNotEmpty() -> importErrors
            importReport?.success == false -> importReport.errors
            else -> emptyList()
        }

    val visibleWarnings: List<String>
        get() = when {
            precheck != null && precheck.warnings.isNotEmpty() -> precheck.warnings
            importWarnings.isNotEmpty() -> importWarnings
            importReport != null && importReport.warnings.isNotEmpty() -> importReport.warnings
            else -> emptyList()
        }
}

/** 设置页整体状态。 */
data class SettingsUiState(
    val phase: SettingsPhase = SettingsPhase.LOADING,
    val errorMessage: String? = null,
    val settings: AppSettings? = null,
    val dailyNewInput: String = "",
    val dailyNewError: String? = null,
    val dailyReviewLimitInput: String = "",
    val dailyReviewLimitError: String? = null,
    val autoGraduateInput: String = "",
    val autoGraduateError: String? = null,
    val notice: String? = null,
    val clearingOnlineCache: Boolean = false,
    val backup: BackupUiState = BackupUiState(),
    val precheckExportedAtLabel: String? = null,
) {
    /** 非 CONTENT 阶段回退默认值，仅用于渲染选项选中态；实际写入始终来自仓库读取值。 */
    val currentSettings: AppSettings get() = settings ?: AppSettings.DEFAULTS

    val currentThemeMode: ThemeMode get() = currentSettings.themeMode

    val currentFontScalePreset: FontScalePreset get() = FontScalePreset.nearest(currentSettings.fontScale)

    val currentFontFamily: AppFontFamily get() = AppFontFamily.fromId(currentSettings.fontFamily)

    val currentSpeechRateOption: Float get() = nearestSpeechRate(currentSettings.speechRate)
}

/** 关于页版本信息（来源：PackageManager 的 versionName/versionCode；不可得时回退构建配置默认值）。 */
data class AppVersionInfo(
    val versionName: String,
    val versionCode: Long,
)

/** 整数输入校验结果（纯函数返回，便于 UI 提示与测试）。 */
sealed interface IntInputResult {
    data class Valid(val value: Int) : IntInputResult
    data class Invalid(val message: String) : IntInputResult
}
