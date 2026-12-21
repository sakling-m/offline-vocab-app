package com.personal.offlinevocab.core.repository.impl

import com.personal.offlinevocab.core.database.SettingDao
import com.personal.offlinevocab.core.database.SettingEntity
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 设置仓库实现（setting 表 key/value 字符串）。
 * 非法/缺失值读取时回退默认值；setter 夹取到合法范围（规则见 SettingsRepository KDoc）。
 */
class SettingsRepositoryImpl(private val settingDao: SettingDao) : SettingsRepository {

    override fun observeSettings(): Flow<AppSettings> =
        settingDao.observeAll().map { parse(it) }

    override suspend fun getSettings(): AppSettings = parse(settingDao.getAll())

    private fun parse(rows: List<SettingEntity>): AppSettings {
        val m = rows.associate { it.key to it.value }
        val d = AppSettings.DEFAULTS
        return AppSettings(
            activeBookId = m[KEY_ACTIVE_BOOK_ID]?.trim()?.toLongOrNull(),
            dailyNew = m[KEY_DAILY_NEW]?.toIntOrNull()?.coerceIn(AppSettings.DAILY_NEW_MIN, AppSettings.DAILY_NEW_MAX) ?: d.dailyNew,
            dailyReviewLimit = m[KEY_DAILY_REVIEW_LIMIT]?.toIntOrNull()?.coerceIn(AppSettings.DAILY_REVIEW_LIMIT_MIN, AppSettings.DAILY_REVIEW_LIMIT_MAX) ?: d.dailyReviewLimit,
            autoPronounce = m[KEY_AUTO_PRONOUNCE]?.toBooleanStrictOrNull() ?: d.autoPronounce,
            speechRate = m[KEY_SPEECH_RATE]?.toFloatOrNull()?.coerceIn(AppSettings.SPEECH_RATE_MIN, AppSettings.SPEECH_RATE_MAX) ?: d.speechRate,
            showEnglishDefinition = m[KEY_SHOW_ENGLISH_DEFINITION]?.toBooleanStrictOrNull() ?: d.showEnglishDefinition,
            themeMode = ThemeMode.fromDbValue(m[KEY_THEME_MODE]),
            fontScale = m[KEY_FONT_SCALE]?.toFloatOrNull()?.coerceIn(AppSettings.FONT_SCALE_MIN, AppSettings.FONT_SCALE_MAX) ?: d.fontScale,
            fontFamily = m[KEY_FONT_FAMILY]?.trim()?.takeIf { it.isNotEmpty() } ?: d.fontFamily,
            passStreak = m[KEY_PASS_STREAK]?.toIntOrNull()?.takeIf { it == 3 || it == 4 } ?: d.passStreak,
            autoGraduateThresholdDays = sanitizeGraduateDays(m[KEY_AUTO_GRADUATE_THRESHOLD_DAYS]?.toIntOrNull()),
            onboardingDone = m[KEY_ONBOARDING_DONE]?.toBooleanStrictOrNull() ?: d.onboardingDone,
            onlineLookupEnabled = m[KEY_ONLINE_LOOKUP_ENABLED]?.toBooleanStrictOrNull() ?: d.onlineLookupEnabled,
            onlineLookupAuto = m[KEY_ONLINE_LOOKUP_AUTO]?.toBooleanStrictOrNull() ?: d.onlineLookupAuto,
            listenIntervalSeconds = m[KEY_LISTEN_INTERVAL_SECONDS]?.toIntOrNull()?.takeIf { it in AppSettings.LISTEN_INTERVALS } ?: d.listenIntervalSeconds,
            listenKeepScreenOn = m[KEY_LISTEN_KEEP_SCREEN_ON]?.toBooleanStrictOrNull() ?: d.listenKeepScreenOn,
            simpleMode = m[KEY_SIMPLE_MODE]?.toBooleanStrictOrNull() ?: d.simpleMode,
            reminderEnabled = m[KEY_REMINDER_ENABLED]?.toBooleanStrictOrNull() ?: d.reminderEnabled,
            reminderMinutes = m[KEY_REMINDER_MINUTES]?.toIntOrNull()?.coerceIn(0, 1439) ?: d.reminderMinutes,
        )
    }

    private suspend fun put(key: String, value: String) {
        settingDao.put(SettingEntity(key, value))
    }

    override suspend fun setActiveBookId(bookId: Long?) {
        if (bookId == null) settingDao.delete(KEY_ACTIVE_BOOK_ID) else put(KEY_ACTIVE_BOOK_ID, bookId.toString())
    }

    override suspend fun setDailyNew(count: Int) =
        put(KEY_DAILY_NEW, count.coerceIn(AppSettings.DAILY_NEW_MIN, AppSettings.DAILY_NEW_MAX).toString())

    override suspend fun setDailyReviewLimit(limit: Int) =
        put(KEY_DAILY_REVIEW_LIMIT, limit.coerceIn(AppSettings.DAILY_REVIEW_LIMIT_MIN, AppSettings.DAILY_REVIEW_LIMIT_MAX).toString())

    override suspend fun setAutoPronounce(enabled: Boolean) = put(KEY_AUTO_PRONOUNCE, enabled.toString())

    override suspend fun setSpeechRate(rate: Float) =
        put(KEY_SPEECH_RATE, rate.coerceIn(AppSettings.SPEECH_RATE_MIN, AppSettings.SPEECH_RATE_MAX).toString())

    override suspend fun setShowEnglishDefinition(enabled: Boolean) = put(KEY_SHOW_ENGLISH_DEFINITION, enabled.toString())

    override suspend fun setThemeMode(mode: ThemeMode) = put(KEY_THEME_MODE, mode.dbValue)

    override suspend fun setFontScale(scale: Float) =
        put(KEY_FONT_SCALE, scale.coerceIn(AppSettings.FONT_SCALE_MIN, AppSettings.FONT_SCALE_MAX).toString())

    override suspend fun setFontFamily(fontFamily: String) =
        put(KEY_FONT_FAMILY, fontFamily.trim().ifEmpty { AppSettings.DEFAULTS.fontFamily })

    override suspend fun setPassStreak(streak: Int) =
        put(KEY_PASS_STREAK, (if (streak == 4) 4 else 3).toString())

    override suspend fun setAutoGraduateThresholdDays(days: Int) =
        put(KEY_AUTO_GRADUATE_THRESHOLD_DAYS, sanitizeGraduateDays(days).toString())

    override suspend fun setOnboardingDone(done: Boolean) = put(KEY_ONBOARDING_DONE, done.toString())

    override suspend fun setOnlineLookupEnabled(enabled: Boolean) = put(KEY_ONLINE_LOOKUP_ENABLED, enabled.toString())

    override suspend fun setOnlineLookupAuto(auto: Boolean) = put(KEY_ONLINE_LOOKUP_AUTO, auto.toString())

    override suspend fun setListenIntervalSeconds(seconds: Int) =
        put(KEY_LISTEN_INTERVAL_SECONDS, (if (seconds in AppSettings.LISTEN_INTERVALS) seconds else 2).toString())

    override suspend fun setListenKeepScreenOn(enabled: Boolean) = put(KEY_LISTEN_KEEP_SCREEN_ON, enabled.toString())

    override suspend fun setSimpleMode(enabled: Boolean) = put(KEY_SIMPLE_MODE, enabled.toString())

    override suspend fun setReminderEnabled(enabled: Boolean) = put(KEY_REMINDER_ENABLED, enabled.toString())

    override suspend fun setReminderMinutes(minutes: Int) =
        put(KEY_REMINDER_MINUTES, minutes.coerceIn(0, 1439).toString())

    override suspend fun resetToDefaults() {
        settingDao.clear()
    }

    companion object {
        const val KEY_ACTIVE_BOOK_ID = "active_book_id"
        const val KEY_DAILY_NEW = "daily_new"
        const val KEY_DAILY_REVIEW_LIMIT = "daily_review_limit"
        const val KEY_AUTO_PRONOUNCE = "auto_pronounce"
        const val KEY_SPEECH_RATE = "speech_rate"
        const val KEY_SHOW_ENGLISH_DEFINITION = "show_english_definition"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_FONT_SCALE = "font_scale"
        const val KEY_FONT_FAMILY = "font_family"
        const val KEY_PASS_STREAK = "pass_streak"
        const val KEY_AUTO_GRADUATE_THRESHOLD_DAYS = "auto_graduate_threshold_days"
        const val KEY_ONBOARDING_DONE = "onboarding_done"
        const val KEY_ONLINE_LOOKUP_ENABLED = "online_lookup_enabled"
        const val KEY_ONLINE_LOOKUP_AUTO = "online_lookup_auto"
        const val KEY_LISTEN_INTERVAL_SECONDS = "listen_interval_seconds"
        const val KEY_LISTEN_KEEP_SCREEN_ON = "listen_keep_screen_on"
        const val KEY_SIMPLE_MODE = "simple_mode"
        const val KEY_REMINDER_ENABLED = "reminder_enabled"
        const val KEY_REMINDER_MINUTES = "reminder_minutes"

        fun sanitizeGraduateDays(days: Int?): Int = when {
            days == null || days <= 0 -> 0
            days < 30 -> 30
            else -> days
        }
    }
}
