package com.personal.offlinevocab.feature.settings.domain

import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.BackupCounts
import com.personal.offlinevocab.core.model.BackupImportMode
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.ui.theme.AppFontFamily
import com.personal.offlinevocab.ui.theme.FontScalePreset
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A14b 设置页纯逻辑（校验/格式化/选项映射/反馈文案，无 Android 与仓库依赖）。
 */

// ---------------------------------------------------------------- 数值输入校验（UI 侧重校验，不落库非法输入）

fun validateDailyNewInput(raw: String): IntInputResult {
    val text = raw.trim()
    if (text.isEmpty()) return IntInputResult.Invalid("请输入每日新词数")
    val value = text.toIntOrNull() ?: return IntInputResult.Invalid("每日新词数必须是整数")
    if (value !in AppSettings.DAILY_NEW_MIN..AppSettings.DAILY_NEW_MAX) {
        return IntInputResult.Invalid("每日新词数需在 ${AppSettings.DAILY_NEW_MIN}–${AppSettings.DAILY_NEW_MAX} 之间")
    }
    return IntInputResult.Valid(value)
}

fun validateDailyReviewLimitInput(raw: String): IntInputResult {
    val text = raw.trim()
    if (text.isEmpty()) return IntInputResult.Invalid("请输入每日复习上限")
    val value = text.toIntOrNull() ?: return IntInputResult.Invalid("每日复习上限必须是整数")
    if (value !in AppSettings.DAILY_REVIEW_LIMIT_MIN..AppSettings.DAILY_REVIEW_LIMIT_MAX) {
        return IntInputResult.Invalid(
            "每日复习上限需在 ${AppSettings.DAILY_REVIEW_LIMIT_MIN}–${AppSettings.DAILY_REVIEW_LIMIT_MAX} 之间",
        )
    }
    return IntInputResult.Valid(value)
}

fun validateAutoGraduateDaysInput(raw: String): IntInputResult {
    val text = raw.trim()
    if (text.isEmpty()) return IntInputResult.Invalid("请输入自动毕业阈值（0 表示关闭）")
    val value = text.toIntOrNull() ?: return IntInputResult.Invalid("自动毕业阈值必须是整数")
    if (value < 0) return IntInputResult.Invalid("自动毕业阈值不能为负数")
    if (value in 1..29) return IntInputResult.Invalid("自动毕业阈值需为 0（关闭）或不少于 30 天")
    return IntInputResult.Valid(value)
}

// ---------------------------------------------------------------- 语速/字号/主题/字体选项

/** 语速预设（均在 0.5–1.5 合法范围内）。 */
val SPEECH_RATE_OPTIONS: List<Float> = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f)

/** 取与当前语速最接近的预设档位；NaN 回退 1.0，越界先夹取。 */
fun nearestSpeechRate(rate: Float): Float {
    val normalized = if (rate.isNaN()) {
        AppSettings.DEFAULTS.speechRate
    } else {
        rate.coerceIn(AppSettings.SPEECH_RATE_MIN, AppSettings.SPEECH_RATE_MAX)
    }
    return SPEECH_RATE_OPTIONS.minByOrNull { abs(it - normalized) } ?: AppSettings.DEFAULTS.speechRate
}

/** 倍数格式化：0.5→0.5×、0.75→0.75×、1.0→1.0×、1.25→1.25×、1.5→1.5×。 */
fun formatMultiplier(value: Float): String {
    val safe = if (value.isNaN()) 1.0f else value
    val hundredths = (safe * 100f).roundToInt()
    val whole = hundredths / 100
    val frac = hundredths % 100
    return when {
        frac == 0 -> "${whole}.0×"
        frac % 10 == 0 -> "$whole.${frac / 10}×"
        else -> "$whole.${frac.toString().padStart(2, '0')}×"
    }
}

fun speechRateLabel(rate: Float): String = formatMultiplier(rate)

fun themeModeLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.SYSTEM -> "跟随系统"
    ThemeMode.LIGHT -> "浅色"
    ThemeMode.DARK -> "深色"
}

val THEME_MODE_OPTIONS: List<ThemeMode> = ThemeMode.entries

fun fontScalePresetLabel(preset: FontScalePreset): String = preset.label

fun fontScalePresetDetail(preset: FontScalePreset): String = "${preset.label} ${formatMultiplier(preset.scale)}"

val FONT_SCALE_PRESET_OPTIONS: List<FontScalePreset> = FontScalePreset.entries

val FONT_FAMILY_OPTIONS: List<AppFontFamily> = AppFontFamily.entries

/** 当前字号缩放对应的预设百分比描述，例如 `标准 1.0×`。 */
fun currentFontScaleDescription(settings: AppSettings): String =
    fontScalePresetDetail(FontScalePreset.nearest(settings.fontScale))

/** 当前字体族描述（未知值按 A06 口径回退系统默认）。 */
fun currentFontFamilyLabel(settings: AppSettings): String =
    AppFontFamily.fromId(settings.fontFamily).label

/** 听音间隔选项（与 AppSettings.LISTEN_INTERVALS 一致，固定 2/4/6）。 */
val LISTEN_INTERVAL_OPTIONS: List<Int> = listOf(2, 4, 6)

// ---------------------------------------------------------------- 时间/文件名/大小格式化

fun formatBackupFileName(epochMs: Long, zoneId: ZoneId): String {
    val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm", Locale.ROOT)
        .format(Instant.ofEpochMilli(epochMs).atZone(zoneId))
    return "offline-vocab-backup-$stamp.json"
}

fun formatSettingsDateTime(epochMs: Long, zoneId: ZoneId): String =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)
        .format(Instant.ofEpochMilli(epochMs).atZone(zoneId))

fun formatByteSize(bytes: Long): String = when {
    bytes < 0L -> "0 B"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
}

// ---------------------------------------------------------------- 备份计数/模式文案

fun backupCountsRows(counts: BackupCounts): List<Pair<String, String>> = listOf(
    "学习状态" to "${counts.studyStates} 条",
    "复习记录" to "${counts.reviewLogs} 条",
    "每日统计" to "${counts.dailyStats} 天",
    "生词本条目" to "${counts.notebookItems} 条",
    "笔记" to "${counts.notes} 条",
    "设置项" to "${counts.settings} 项",
    "自定义词书" to "${counts.customBooks} 本",
    "自定义词书词条" to "${counts.customBookWords} 词",
    "词书进度" to "${counts.bookProgress} 条",
    "扩展词典元数据" to "${counts.dictSources} 部",
    "查词历史" to "${counts.lookupHistory} 条",
    "查词收藏" to "${counts.lookupFavorites} 条",
)

fun backupImportModeLabel(mode: BackupImportMode): String = when (mode) {
    BackupImportMode.MERGE -> "合并导入"
    BackupImportMode.REPLACE -> "替换导入"
}

fun backupImportModeDescription(mode: BackupImportMode): String = when (mode) {
    BackupImportMode.MERGE -> "按主键/词书合并，冲突项以备份为准；保留备份中未出现的本机数据"
    BackupImportMode.REPLACE -> "清空并替换用户区数据；扩展词典正文与内置词库不受影响"
}

fun backupImportConfirmTitle(mode: BackupImportMode): String = when (mode) {
    BackupImportMode.MERGE -> "确认合并导入？"
    BackupImportMode.REPLACE -> "确认替换全部数据？"
}

fun backupImportConfirmMessage(mode: BackupImportMode): String = when (mode) {
    BackupImportMode.MERGE ->
        "将把备份中与现有数据冲突的部分更新为备份内容，备份中未出现的本机数据会保留，不会清空现有数据。"
    BackupImportMode.REPLACE ->
        "将用备份替换本机学习状态、复习记录、统计、生词本、笔记、设置、自定义词书、查词历史与收藏及扩展词典元数据；" +
            "本机扩展词典正文与内置词库不受影响。此操作不可撤销。"
}

// ---------------------------------------------------------------- 反馈文案（统一经 NoticeBanner 展示）

fun settingsSavedNotice(label: String, value: String): String = "${label}已保存：$value"

fun settingsSaveErrorNotice(detail: String?): String =
    "保存失败：${detail?.takeIf { it.isNotBlank() } ?: "未知错误"}"

fun backupExportSavedNotice(fileName: String): String = "备份已导出：$fileName"

fun backupExportCanceledNotice(): String = "已取消保存备份"

fun backupExportErrorNotice(detail: String?): String =
    "导出失败：${detail?.takeIf { it.isNotBlank() } ?: "未知错误"}"

fun backupImportCanceledNotice(): String = "已取消选择备份文件"

fun backupImportInvalidNotice(): String = "备份校验未通过，现有数据未改动"

fun backupImportReadErrorDetail(detail: String?): String =
    "读取备份文件失败：${detail?.takeIf { it.isNotBlank() } ?: "未知错误"}"

fun backupImportSucceededNotice(mode: BackupImportMode): String =
    "备份导入完成（${backupImportModeLabel(mode)}）"

fun backupImportFailedNotice(): String = "导入失败，现有数据未改动"

fun onlineCacheClearedNotice(): String = "已清空在线缓存"

fun onlineCacheClearErrorNotice(detail: String?): String =
    "清空在线缓存失败：${detail?.takeIf { it.isNotBlank() } ?: "未知错误"}"
