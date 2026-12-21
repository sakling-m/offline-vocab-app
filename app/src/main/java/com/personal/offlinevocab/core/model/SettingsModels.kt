package com.personal.offlinevocab.core.model

/** 主题模式；dbValue 对应设置项 `theme_mode`。 */
enum class ThemeMode(val dbValue: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromDbValue(value: String?): ThemeMode =
            entries.firstOrNull { it.dbValue == value } ?: SYSTEM
    }
}

/**
 * 全部应用设置的强类型快照（setting 表键值见各字段注释）。
 * 默认值即 setting 表缺省值；字段与键名对应关系由 SettingsRepository 实现负责。
 *
 * 取值范围约定（SettingsRepository 实现校验/夹取）：
 * - dailyNew: 1..500；dailyReviewLimit: 10..1000
 * - speechRate: 0.5f..1.5f；fontScale: 0.85f..1.3f
 * - passStreak: 3 或 4；autoGraduateThresholdDays: 0（关闭）或 >= 30
 * - listenIntervalSeconds: 2 / 4 / 6；reminderMinutes: 0..1439
 */
data class AppSettings(
    /** `active_book_id`：当前词书 id；未选书为 null。 */
    val activeBookId: Long? = null,
    /** `daily_new`：每日新词数。 */
    val dailyNew: Int = 20,
    /** `daily_review_limit`：每日复习上限。 */
    val dailyReviewLimit: Int = 200,
    /** `auto_pronounce`：出题时自动朗读。 */
    val autoPronounce: Boolean = true,
    /** `speech_rate`：TTS 语速 0.5–1.5。 */
    val speechRate: Float = 1.0f,
    /** `show_english_definition`：卡片是否显示英文释义。 */
    val showEnglishDefinition: Boolean = false,
    /** `theme_mode`：system / light / dark。 */
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** `font_scale`：字号缩放 0.85–1.3（M9 四种字号预设由此实现）。 */
    val fontScale: Float = 1.0f,
    /** `font_family`：字体标识，默认 "system"（具体可选值由 A06/A14b 约定，未知值回退 system）。 */
    val fontFamily: String = "system",
    /** `pass_streak`：通关连对次数，3 或 4（M9）。 */
    val passStreak: Int = 3,
    /** `auto_graduate_threshold_days`：自动毕业阈值（天），0 表示关闭（默认关，M9）。 */
    val autoGraduateThresholdDays: Int = 0,
    /** `onboarding_done`：是否完成引导/首启流程。 */
    val onboardingDone: Boolean = false,
    /** `online_lookup_enabled`：是否允许在线查词兜底入口（v2.2）。 */
    val onlineLookupEnabled: Boolean = true,
    /** `online_lookup_auto`：本地无结果且联网时是否自动发起在线查询（false=仅显示「在线查询」按钮）。 */
    val onlineLookupAuto: Boolean = false,
    /** `listen_interval_seconds`：听音模式自动播放间隔 2/4/6 秒（M8）。 */
    val listenIntervalSeconds: Int = 2,
    /** `listen_keep_screen_on`：听音模式保持常亮（M8）。 */
    val listenKeepScreenOn: Boolean = true,
    /** `simple_mode`：精简学习模式（P1/P2 预留）。 */
    val simpleMode: Boolean = false,
    /** `reminder_enabled`：每日提醒（P1 预留）。 */
    val reminderEnabled: Boolean = false,
    /** `reminder_minutes`：提醒时刻，当天零点起的分钟数（默认 1200 = 20:00）。 */
    val reminderMinutes: Int = 1200,
) {
    companion object {
        val DEFAULTS = AppSettings()

        const val DAILY_NEW_MIN = 1
        const val DAILY_NEW_MAX = 500
        const val DAILY_REVIEW_LIMIT_MIN = 10
        const val DAILY_REVIEW_LIMIT_MAX = 1000
        const val SPEECH_RATE_MIN = 0.5f
        const val SPEECH_RATE_MAX = 1.5f
        const val FONT_SCALE_MIN = 0.85f
        const val FONT_SCALE_MAX = 1.3f
        val LISTEN_INTERVALS = setOf(2, 4, 6)
    }
}
