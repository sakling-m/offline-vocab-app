package com.personal.offlinevocab.feature.settings

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.database.AppDatabase
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.impl.SettingsRepositoryImpl
import com.personal.offlinevocab.feature.settings.backup.BackupSettingKeys
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * A14b 设置持久化集成测试（Robolectric + 内存 Room + A04 真实 SettingsRepositoryImpl）：
 * 全部设置项写入 → 重建 RepositoryImpl 实例重读同一 DB（模拟重启）保持；越界夹取/回退；复位默认。
 */
@RunWith(RobolectricTestRunner::class)
class SettingsPersistenceTest {

    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    /** 每次新建 RepositoryImpl 实例（同一 DB），用于验证“重启后保持”。 */
    private fun newRepository(): SettingsRepository = SettingsRepositoryImpl(db.settingDao())

    @Test
    fun allSettingsWritten_persistAcrossRepositoryRebuild() {
        val repo = newRepository()
        val expected = AppSettings(
            activeBookId = 7L,
            dailyNew = 35,
            dailyReviewLimit = 300,
            autoPronounce = false,
            speechRate = 1.25f,
            showEnglishDefinition = true,
            themeMode = ThemeMode.DARK,
            fontScale = 1.15f,
            fontFamily = "serif",
            passStreak = 4,
            autoGraduateThresholdDays = 45,
            onboardingDone = true,
            onlineLookupEnabled = false,
            onlineLookupAuto = true,
            listenIntervalSeconds = 4,
            listenKeepScreenOn = false,
            simpleMode = true,
            reminderEnabled = true,
            reminderMinutes = 905,
        )
        runBlocking {
            repo.setActiveBookId(7L)
            repo.setDailyNew(35)
            repo.setDailyReviewLimit(300)
            repo.setAutoPronounce(false)
            repo.setSpeechRate(1.25f)
            repo.setShowEnglishDefinition(true)
            repo.setThemeMode(ThemeMode.DARK)
            repo.setFontScale(1.15f)
            repo.setFontFamily("serif")
            repo.setPassStreak(4)
            repo.setAutoGraduateThresholdDays(45)
            repo.setOnboardingDone(true)
            repo.setOnlineLookupEnabled(false)
            repo.setOnlineLookupAuto(true)
            repo.setListenIntervalSeconds(4)
            repo.setListenKeepScreenOn(false)
            repo.setSimpleMode(true)
            repo.setReminderEnabled(true)
            repo.setReminderMinutes(905)
        }

        // 模拟重启：重建 RepositoryImpl 实例，从同一 DB 重读。
        val restarted = newRepository()
        val loaded = runBlocking { restarted.getSettings() }
        assertEquals(expected, loaded)
        assertEquals(expected, runBlocking { restarted.observeSettings().first() })

        // 设置键落在 setting 表预期键名上（经仓库读写，不绕过仓库）。
        runBlocking {
            assertEquals("7", db.settingDao().get("active_book_id"))
            assertEquals("35", db.settingDao().get("daily_new"))
            assertEquals("300", db.settingDao().get("daily_review_limit"))
            assertEquals("false", db.settingDao().get("auto_pronounce"))
            assertEquals("1.25", db.settingDao().get("speech_rate"))
            assertEquals("true", db.settingDao().get("show_english_definition"))
            assertEquals("dark", db.settingDao().get("theme_mode"))
            assertEquals("1.15", db.settingDao().get("font_scale"))
            assertEquals("serif", db.settingDao().get("font_family"))
            assertEquals("4", db.settingDao().get("pass_streak"))
            assertEquals("45", db.settingDao().get("auto_graduate_threshold_days"))
            assertEquals("true", db.settingDao().get("onboarding_done"))
            assertEquals("false", db.settingDao().get("online_lookup_enabled"))
            assertEquals("true", db.settingDao().get("online_lookup_auto"))
            assertEquals("4", db.settingDao().get("listen_interval_seconds"))
            assertEquals("false", db.settingDao().get("listen_keep_screen_on"))
            assertEquals("true", db.settingDao().get("simple_mode"))
            assertEquals("true", db.settingDao().get("reminder_enabled"))
            assertEquals("905", db.settingDao().get("reminder_minutes"))
        }

        // 切换主题/字号/字体后再次重建仍保持（验收 26 的“重启后保持”）。
        runBlocking {
            restarted.setThemeMode(ThemeMode.LIGHT)
            restarted.setFontScale(0.85f)
            restarted.setFontFamily("monospace")
        }
        val third = runBlocking { newRepository().getSettings() }
        assertEquals(ThemeMode.LIGHT, third.themeMode)
        assertEquals(0.85f, third.fontScale, 0.0001f)
        assertEquals("monospace", third.fontFamily)
    }

    @Test
    fun repositorySetters_clampOutOfRangeValues_andFallbackInvalidChoices() {
        val repo = newRepository()
        runBlocking {
            repo.setDailyNew(0)
            assertEquals(1, repo.getSettings().dailyNew)
            repo.setDailyNew(999)
            assertEquals(500, repo.getSettings().dailyNew)

            repo.setDailyReviewLimit(5)
            assertEquals(10, repo.getSettings().dailyReviewLimit)
            repo.setDailyReviewLimit(5000)
            assertEquals(1000, repo.getSettings().dailyReviewLimit)

            repo.setSpeechRate(0.1f)
            assertEquals(0.5f, repo.getSettings().speechRate, 0.0001f)
            repo.setSpeechRate(9f)
            assertEquals(1.5f, repo.getSettings().speechRate, 0.0001f)

            repo.setFontScale(0.1f)
            assertEquals(0.85f, repo.getSettings().fontScale, 0.0001f)
            repo.setFontScale(9f)
            assertEquals(1.3f, repo.getSettings().fontScale, 0.0001f)

            repo.setPassStreak(7)
            assertEquals(3, repo.getSettings().passStreak)
            repo.setPassStreak(4)
            assertEquals(4, repo.getSettings().passStreak)

            repo.setAutoGraduateThresholdDays(-5)
            assertEquals(0, repo.getSettings().autoGraduateThresholdDays)
            repo.setAutoGraduateThresholdDays(5)
            assertEquals(30, repo.getSettings().autoGraduateThresholdDays)
            repo.setAutoGraduateThresholdDays(60)
            assertEquals(60, repo.getSettings().autoGraduateThresholdDays)

            repo.setListenIntervalSeconds(3)
            assertEquals(2, repo.getSettings().listenIntervalSeconds)
            repo.setListenIntervalSeconds(6)
            assertEquals(6, repo.getSettings().listenIntervalSeconds)

            repo.setReminderMinutes(-1)
            assertEquals(0, repo.getSettings().reminderMinutes)
            repo.setReminderMinutes(2000)
            assertEquals(1439, repo.getSettings().reminderMinutes)

            repo.setFontFamily("   ")
            assertEquals("system", repo.getSettings().fontFamily)
        }

        // 重建后仍为夹取后的合法值。
        val restarted = runBlocking { newRepository().getSettings() }
        assertEquals(500, restarted.dailyNew)
        assertEquals(1000, restarted.dailyReviewLimit)
        assertEquals(1.5f, restarted.speechRate, 0.0001f)
        assertEquals(1.3f, restarted.fontScale, 0.0001f)
        assertEquals(4, restarted.passStreak)
        assertEquals(60, restarted.autoGraduateThresholdDays)
        assertEquals(6, restarted.listenIntervalSeconds)
        assertEquals(1439, restarted.reminderMinutes)
        assertEquals("system", restarted.fontFamily)
    }

    @Test
    fun resetToDefaults_clearsAllSettingKeys_andSurvivesRebuild() {
        val repo = newRepository()
        runBlocking {
            repo.setActiveBookId(3L)
            repo.setDailyNew(50)
            repo.setThemeMode(ThemeMode.DARK)
            repo.setFontScale(1.3f)
            repo.setFontFamily("cursive")
            repo.setOnlineLookupEnabled(false)
            repo.resetToDefaults()
        }
        val restarted = newRepository()
        val loaded = runBlocking { restarted.getSettings() }
        assertEquals(AppSettings.DEFAULTS, loaded)
        assertTrue(runBlocking { db.settingDao().getAll() }.isEmpty())
    }

    @Test
    fun backupSettingKeys_matchRepositoryImplementationKeyNames() {
        val repoKeys = setOf(
            SettingsRepositoryImpl.KEY_DAILY_NEW,
            SettingsRepositoryImpl.KEY_DAILY_REVIEW_LIMIT,
            SettingsRepositoryImpl.KEY_AUTO_PRONOUNCE,
            SettingsRepositoryImpl.KEY_SPEECH_RATE,
            SettingsRepositoryImpl.KEY_SHOW_ENGLISH_DEFINITION,
            SettingsRepositoryImpl.KEY_THEME_MODE,
            SettingsRepositoryImpl.KEY_FONT_SCALE,
            SettingsRepositoryImpl.KEY_FONT_FAMILY,
            SettingsRepositoryImpl.KEY_PASS_STREAK,
            SettingsRepositoryImpl.KEY_AUTO_GRADUATE_THRESHOLD_DAYS,
            SettingsRepositoryImpl.KEY_ONBOARDING_DONE,
            SettingsRepositoryImpl.KEY_ONLINE_LOOKUP_ENABLED,
            SettingsRepositoryImpl.KEY_ONLINE_LOOKUP_AUTO,
            SettingsRepositoryImpl.KEY_LISTEN_INTERVAL_SECONDS,
            SettingsRepositoryImpl.KEY_LISTEN_KEEP_SCREEN_ON,
            SettingsRepositoryImpl.KEY_SIMPLE_MODE,
            SettingsRepositoryImpl.KEY_REMINDER_ENABLED,
            SettingsRepositoryImpl.KEY_REMINDER_MINUTES,
        )
        assertEquals(18, BackupSettingKeys.ORDERED.size)
        assertEquals(18, BackupSettingKeys.ORDERED.toSet().size)
        assertEquals(repoKeys, BackupSettingKeys.ALL)
        assertEquals("active_book_id", SettingsRepositoryImpl.KEY_ACTIVE_BOOK_ID)
        assertTrue(SettingsRepositoryImpl.KEY_ACTIVE_BOOK_ID !in BackupSettingKeys.ALL)
    }
}
