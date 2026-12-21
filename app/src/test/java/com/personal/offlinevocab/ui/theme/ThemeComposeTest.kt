package com.personal.offlinevocab.ui.theme

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.font.FontFamily
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.database.AppDatabase
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.impl.SettingsRepositoryImpl
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

private data class ThemeSnapshot(
    val background: Color,
    val primary: Color,
    val fontScale: Float,
    val bodyFontFamily: FontFamily?,
    val defaultTextFamily: FontFamily?,
    val ratingGoodContainer: Color,
)

/**
 * 主题真实渲染测试（电脑端 Robolectric + Compose）：
 * 浅/深/跟随系统配色、字号缩放、字体族，以及绑定 SettingsRepository 后切换主题无需重启即时生效。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var db: AppDatabase? = null

    @Before
    fun setUp() {
        db = null
    }

    @After
    fun tearDown() {
        db?.close()
        db = null
    }

    @Test
    fun offlineVocabTheme_appliesDarkLightFollowSystem_fontScaleAndFontFamily() {
        var mode by mutableStateOf(ThemeMode.LIGHT)
        var scale by mutableStateOf(0.85f)
        var family by mutableStateOf("system")
        var systemDark by mutableStateOf(false)
        var latest: ThemeSnapshot? = null

        composeRule.setContent {
            OfflineVocabTheme(
                themeMode = mode,
                fontScale = scale,
                fontFamily = family,
                systemInDarkTheme = systemDark,
            ) {
                val snapshot = ThemeSnapshot(
                    background = MaterialTheme.colorScheme.background,
                    primary = MaterialTheme.colorScheme.primary,
                    fontScale = LocalDensity.current.fontScale,
                    bodyFontFamily = MaterialTheme.typography.bodyLarge.fontFamily,
                    defaultTextFamily = LocalTextStyle.current.fontFamily,
                    ratingGoodContainer = LocalRatingColors.current.goodContainer,
                )
                SideEffect { latest = snapshot }
                Text(text = "theme-probe")
            }
        }
        composeRule.onNodeWithText("theme-probe").assertIsDisplayed()

        // LIGHT：即使系统深色也保持浅色
        composeRule.runOnIdle {
            checkNotNull(latest)
            assertEquals(LightColorScheme.background, latest!!.background)
            assertEquals(LightColorScheme.primary, latest!!.primary)
            assertEquals(0.85f, latest!!.fontScale, 0.0001f)
            assertEquals(FontFamily.Default, latest!!.bodyFontFamily)
            assertEquals(LightRatingColors.goodContainer, latest!!.ratingGoodContainer)
        }

        // 切换到 DARK：同一组合内立即生效（不重建 Activity）
        composeRule.runOnIdle { mode = ThemeMode.DARK }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertEquals(DarkColorScheme.background, latest!!.background)
            assertEquals(DarkColorScheme.primary, latest!!.primary)
            assertEquals(DarkRatingColors.goodContainer, latest!!.ratingGoodContainer)
        }

        // SYSTEM + 系统深色 → 深色；系统切浅色 → 浅色（即时跟随）
        composeRule.runOnIdle {
            mode = ThemeMode.SYSTEM
            systemDark = true
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle { assertEquals(DarkColorScheme.background, latest!!.background) }

        composeRule.runOnIdle { systemDark = false }
        composeRule.waitForIdle()
        composeRule.runOnIdle { assertEquals(LightColorScheme.background, latest!!.background) }

        // 字号与字体变化即时生效
        composeRule.runOnIdle {
            scale = 1.3f
            family = "serif"
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertEquals(1.3f, latest!!.fontScale, 0.0001f)
            assertEquals(FontFamily.Serif, latest!!.bodyFontFamily)
            // 未显式指定 style 的 Text 使用 LocalTextStyle，也应使用所选字体族
            assertEquals(FontFamily.Serif, latest!!.defaultTextFamily)
        }
    }

    @Test
    fun offlineVocabTheme_clampsFontScale_andFallsBackForUnknownFontFamily() {
        var latest: ThemeSnapshot? = null
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT, fontScale = 9f, fontFamily = "no-such-font") {
                val snapshot = ThemeSnapshot(
                    background = MaterialTheme.colorScheme.background,
                    primary = MaterialTheme.colorScheme.primary,
                    fontScale = LocalDensity.current.fontScale,
                    bodyFontFamily = MaterialTheme.typography.bodyLarge.fontFamily,
                    defaultTextFamily = LocalTextStyle.current.fontFamily,
                    ratingGoodContainer = LocalRatingColors.current.goodContainer,
                )
                SideEffect { latest = snapshot }
                Text(text = "probe")
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            // Robolectric 默认系统 fontScale = 1.0，应用 1.3 夹取后应为 1.3
            assertEquals(1.3f, latest!!.fontScale, 0.0001f)
            assertEquals(FontFamily.Default, latest!!.bodyFontFamily)
        }
    }

    @Test
    fun settingsTheme_readsSettingsRepository_andDarkModeTakesEffectWithoutRestart() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        db = database
        val repository: SettingsRepository = SettingsRepositoryImpl(database.settingDao())
        runBlocking {
            repository.setThemeMode(ThemeMode.LIGHT)
            repository.setFontScale(1.0f)
            repository.setFontFamily("system")
        }

        var latest: ThemeSnapshot? = null
        composeRule.setContent {
            SettingsTheme(repository = repository) {
                val snapshot = ThemeSnapshot(
                    background = MaterialTheme.colorScheme.background,
                    primary = MaterialTheme.colorScheme.primary,
                    fontScale = LocalDensity.current.fontScale,
                    bodyFontFamily = MaterialTheme.typography.bodyLarge.fontFamily,
                    defaultTextFamily = LocalTextStyle.current.fontFamily,
                    ratingGoodContainer = LocalRatingColors.current.goodContainer,
                )
                SideEffect { latest = snapshot }
                Text(text = "settings-theme-probe")
            }
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            latest?.background == LightColorScheme.background
        }
        composeRule.runOnIdle {
            assertEquals(LightColorScheme.background, latest!!.background)
            assertEquals(1.0f, latest!!.fontScale, 0.0001f)
        }

        // 写入设置仓库后，不重建任何 Activity/组合，仅靠 Flow 发射切换深色
        runBlocking { repository.setThemeMode(ThemeMode.DARK) }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            latest?.background == DarkColorScheme.background
        }
        composeRule.runOnIdle {
            assertEquals(DarkColorScheme.background, latest!!.background)
            assertEquals(DarkColorScheme.primary, latest!!.primary)
            assertEquals(DarkRatingColors.goodContainer, latest!!.ratingGoodContainer)
        }

        // 字号与字体设置同样实时生效
        runBlocking {
            repository.setFontScale(1.3f)
            repository.setFontFamily("monospace")
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            latest?.fontScale == 1.3f && latest?.bodyFontFamily == FontFamily.Monospace
        }
        composeRule.runOnIdle {
            assertEquals(1.3f, latest!!.fontScale, 0.0001f)
            assertEquals(FontFamily.Monospace, latest!!.bodyFontFamily)
            assertTrue(latest!!.background == DarkColorScheme.background)
        }

        // 回到跟随系统：Robolectric 默认浅色系统 → 浅色
        runBlocking {
            repository.setThemeMode(ThemeMode.SYSTEM)
            repository.setFontScale(AppSettings.DEFAULTS.fontScale)
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            latest?.background == LightColorScheme.background && latest?.fontScale == 1.0f
        }
    }
}
