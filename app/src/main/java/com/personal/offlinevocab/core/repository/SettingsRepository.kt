package com.personal.offlinevocab.core.repository

import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.ThemeMode
import kotlinx.coroutines.flow.Flow

/**
 * 设置仓库（A04 实现；A06–A14 消费）。全部设置存于 setting 表（key/value 字符串）。
 * 读取时缺失或非法值回退 AppSettings.DEFAULTS 对应默认值；setter 对越界数值夹取到合法范围
 * （passStreak 只接受 3/4，其它值回退 3；listenIntervalSeconds 只接受 2/4/6，其它回退 2）。
 */
interface SettingsRepository {
    /** 观察全部设置；任意设置变化时重新发射。 */
    fun observeSettings(): Flow<AppSettings>

    suspend fun getSettings(): AppSettings

    suspend fun setActiveBookId(bookId: Long?)

    suspend fun setDailyNew(count: Int)

    suspend fun setDailyReviewLimit(limit: Int)

    suspend fun setAutoPronounce(enabled: Boolean)

    suspend fun setSpeechRate(rate: Float)

    suspend fun setShowEnglishDefinition(enabled: Boolean)

    suspend fun setThemeMode(mode: ThemeMode)

    suspend fun setFontScale(scale: Float)

    suspend fun setFontFamily(fontFamily: String)

    suspend fun setPassStreak(streak: Int)

    suspend fun setAutoGraduateThresholdDays(days: Int)

    suspend fun setOnboardingDone(done: Boolean)

    suspend fun setOnlineLookupEnabled(enabled: Boolean)

    suspend fun setOnlineLookupAuto(auto: Boolean)

    suspend fun setListenIntervalSeconds(seconds: Int)

    suspend fun setListenKeepScreenOn(enabled: Boolean)

    suspend fun setSimpleMode(enabled: Boolean)

    suspend fun setReminderEnabled(enabled: Boolean)

    suspend fun setReminderMinutes(minutes: Int)

    /** 把 setting 表中所有已知设置键恢复为默认值（active_book_id 清空）。 */
    suspend fun resetToDefaults()
}
