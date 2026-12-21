package com.personal.offlinevocab.feature.settings.ui

import com.personal.offlinevocab.core.model.BackupImportMode
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.ui.theme.AppFontFamily
import com.personal.offlinevocab.ui.theme.FontScalePreset

/**
 * A14b 设置页语义测试标签（沿用既有 snake_case 风格；动态项以实体值作后缀）。
 * 共享组件继续使用既有 `VocabTestTags`、`LibraryTags`（确认对话框）与 `WordTags`（NoticeBanner 默认 tag 被本页覆盖）。
 */
object SettingsTags {
    // ---------- 页面与阶段 ----------
    const val SCREEN = "settings_screen"
    const val BACK = "settings_back"
    const val LOADING = "settings_loading"
    const val CONTENT = "settings_content"
    const val ERROR = "settings_error"
    const val NOTICE = "settings_notice"

    // ---------- 学习设置 ----------
    const val SECTION_STUDY = "settings_section_study"
    const val DAILY_NEW_INPUT = "settings_daily_new_input"
    const val DAILY_NEW_SAVE = "settings_daily_new_save"
    const val DAILY_NEW_ERROR = "settings_daily_new_error"
    const val DAILY_REVIEW_INPUT = "settings_daily_review_input"
    const val DAILY_REVIEW_SAVE = "settings_daily_review_save"
    const val DAILY_REVIEW_ERROR = "settings_daily_review_error"
    const val AUTO_GRADUATE_INPUT = "settings_auto_graduate_input"
    const val AUTO_GRADUATE_SAVE = "settings_auto_graduate_save"
    const val AUTO_GRADUATE_ERROR = "settings_auto_graduate_error"

    fun passStreakOption(streak: Int): String = "settings_pass_streak_$streak"

    fun toggleOption(key: String, enabled: Boolean): String =
        "settings_toggle_${key}_${if (enabled) "on" else "off"}"

    const val TOGGLE_AUTO_PRONOUNCE = "auto_pronounce"
    const val TOGGLE_SHOW_ENGLISH_DEFINITION = "show_english_definition"
    const val TOGGLE_LISTEN_KEEP_SCREEN_ON = "listen_keep_screen_on"
    const val TOGGLE_ONLINE_LOOKUP_ENABLED = "online_lookup_enabled"
    const val TOGGLE_ONLINE_LOOKUP_AUTO = "online_lookup_auto"
    const val TOGGLE_BACKUP_INCLUDE_HISTORY = "backup_include_history"

    // ---------- 发音设置 ----------
    const val SECTION_SPEECH = "settings_section_speech"

    fun speechRateOption(rate: Float): String = "settings_speech_rate_${(rate * 100f + 0.5f).toInt()}"

    // ---------- 主题与字体 ----------
    const val SECTION_APPEARANCE = "settings_section_appearance"

    fun themeOption(mode: ThemeMode): String = "settings_theme_${mode.dbValue}"

    fun fontScaleOption(preset: FontScalePreset): String =
        "settings_font_scale_${preset.name.lowercase()}"

    fun fontFamilyOption(font: AppFontFamily): String = "settings_font_family_${font.id}"

    // ---------- 听音设置 ----------
    const val SECTION_LISTEN = "settings_section_listen"

    fun listenIntervalOption(seconds: Int): String = "settings_listen_interval_$seconds"

    // ---------- 在线查词设置 ----------
    const val SECTION_ONLINE = "settings_section_online"
    const val CLEAR_ONLINE_CACHE = "settings_clear_online_cache"

    // ---------- 备份 ----------
    const val SECTION_BACKUP = "settings_section_backup"
    const val BACKUP_EXPORT = "settings_backup_export"
    const val BACKUP_IMPORT = "settings_backup_import"
    const val BACKUP_EXPORT_RESULT = "settings_backup_export_result"
    const val BACKUP_PRECHECK = "settings_backup_precheck"
    const val BACKUP_PRECHECK_SUMMARY = "settings_backup_precheck_summary"
    const val BACKUP_PRECHECK_ERRORS = "settings_backup_precheck_errors"
    const val BACKUP_PRECHECK_WARNINGS = "settings_backup_precheck_warnings"
    const val BACKUP_CONFIRM_IMPORT = "settings_backup_confirm_import"
    const val BACKUP_CANCEL_PENDING = "settings_backup_cancel_pending"
    const val BACKUP_REPORT = "settings_backup_report"
    const val BACKUP_REPORT_ERRORS = "settings_backup_report_errors"
    const val BACKUP_EXPORT_ERROR = "settings_backup_export_error"

    fun backupModeOption(mode: BackupImportMode): String =
        "settings_backup_mode_${mode.name.lowercase()}"

    // ---------- 关于 ----------
    const val SECTION_ABOUT = "settings_section_about"
    const val OPEN_ABOUT = "settings_open_about"
    const val RESERVED_NOTE = "settings_reserved_note"
}
