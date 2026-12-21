package com.personal.offlinevocab.feature.settings.ui

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.font.FontFamily
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.BackupImportMode
import com.personal.offlinevocab.core.model.OnlineCacheEntry
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.repository.LookupRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.feature.settings.ControllableSettingsRepository
import com.personal.offlinevocab.feature.settings.FakeBackupFileGateway
import com.personal.offlinevocab.feature.settings.SETTINGS_T0
import com.personal.offlinevocab.feature.settings.SettingsGraph
import com.personal.offlinevocab.feature.settings.backup.BackupFileGateway
import com.personal.offlinevocab.feature.settings.current
import com.personal.offlinevocab.feature.settings.existsTag
import com.personal.offlinevocab.feature.settings.existsText
import com.personal.offlinevocab.feature.settings.seedSettingsBase
import com.personal.offlinevocab.feature.settings.waitForTag
import com.personal.offlinevocab.feature.settings.waitForTagText
import com.personal.offlinevocab.feature.settings.waitForText
import com.personal.offlinevocab.feature.settings.waitUntilIdle
import com.personal.offlinevocab.ui.components.LiquidGlassBackground
import com.personal.offlinevocab.ui.theme.DarkColorScheme
import com.personal.offlinevocab.ui.theme.FontScalePreset
import com.personal.offlinevocab.ui.theme.LightColorScheme
import com.personal.offlinevocab.ui.theme.SettingsTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private data class ThemeProbeSnapshot(
    val background: Color,
    val fontScale: Float,
    val bodyFontFamily: FontFamily?,
)

@Composable
private fun ThemeProbe(onSnapshot: (ThemeProbeSnapshot) -> Unit) {
    val background = MaterialTheme.colorScheme.background
    val scale = LocalDensity.current.fontScale
    val family = MaterialTheme.typography.bodyLarge.fontFamily
    SideEffect { onSnapshot(ThemeProbeSnapshot(background, scale, family)) }
}

/**
 * A14b 设置页 Robolectric + Compose 交互测试（真实 SettingsRoute/SettingsViewModel + A04 仓库 + 内存 Room +
 * 真实 BackupServiceImpl + Fake 文件网关 + 外层 SettingsTheme 模拟 A15）：加载/错误重试、输入校验与落库、
 * 全部设置项切换、主题/字号/字体实时联动、清空在线缓存、关于入口与返回。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h3600dp-mdpi")
class SettingsScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: SettingsGraph
    private lateinit var gateway: FakeBackupFileGateway

    @Before
    fun setUp() {
        g = SettingsGraph(context)
        seedSettingsBase(g)
        gateway = FakeBackupFileGateway()
    }

    @After
    fun tearDown() {
        g.close()
    }

    private fun setSettingsContent(
        repository: SettingsRepository = g.settings,
        onOpenAbout: () -> Unit = {},
        onBack: (() -> Unit)? = null,
        lookupRepository: LookupRepository? = g.lookup,
        fileGateway: BackupFileGateway = gateway,
    ) {
        composeRule.setContent {
            SettingsTheme(g.settings) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    SettingsRoute(
                        settingsRepository = repository,
                        backupService = g.backup,
                        onOpenAbout = onOpenAbout,
                        onBack = onBack,
                        lookupRepository = lookupRepository,
                        clock = g.clock,
                        ioDispatcher = Dispatchers.IO,
                        fileGateway = fileGateway,
                    )
                }
            }
        }
    }

    private fun clickTag(tag: String) {
        composeRule.onNodeWithTag(tag).performScrollTo().performClick()
    }

    /** 等待某胶囊选项在语义树中变为 selected（避免仓库已落库但设置流尚未重组完成的竞态）。 */
    private fun waitSelected(tag: String) {
        composeRule.waitUntil(10_000) {
            composeRule.waitForIdle()
            composeRule.onAllNodes(hasTestTag(tag) and isSelected()).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun loadingThenContent_showsAllSectionsSelectionsAndReservedNote() {
        val controlled = ControllableSettingsRepository(g.settings)
        val gate = CompletableDeferred<Unit>()
        controlled.gate = gate
        setSettingsContent(repository = controlled)

        composeRule.waitForTag(SettingsTags.LOADING)
        composeRule.onNodeWithText("正在加载设置…").assertIsDisplayed()
        composeRule.onNodeWithTag(SettingsTags.CONTENT).assertDoesNotExist()

        gate.complete(Unit)
        composeRule.waitForTag(SettingsTags.CONTENT)
        listOf(
            SettingsTags.SECTION_STUDY,
            SettingsTags.SECTION_SPEECH,
            SettingsTags.SECTION_APPEARANCE,
            SettingsTags.SECTION_LISTEN,
            SettingsTags.SECTION_ONLINE,
            SettingsTags.SECTION_BACKUP,
            SettingsTags.SECTION_ABOUT,
        ).forEach { tag ->
            composeRule.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
        }
        composeRule.waitForText("当前生效：20 个/天")
        composeRule.waitForText("当前生效：200 个/天")
        composeRule.waitForText("当前生效：已关闭")

        composeRule.onNodeWithTag(SettingsTags.themeOption(ThemeMode.SYSTEM)).assertIsSelected()
        composeRule.onNodeWithTag(SettingsTags.themeOption(ThemeMode.DARK)).assertIsNotSelected()
        composeRule.onNodeWithTag(SettingsTags.fontScaleOption(FontScalePreset.STANDARD)).assertIsSelected()
        composeRule.onNodeWithTag(SettingsTags.fontScaleOption(FontScalePreset.LARGE)).assertIsNotSelected()
        composeRule.onNodeWithTag(SettingsTags.fontFamilyOption(com.personal.offlinevocab.ui.theme.AppFontFamily.SYSTEM))
            .assertIsSelected()
        composeRule.onNodeWithTag(SettingsTags.passStreakOption(3)).assertIsSelected()
        composeRule.onNodeWithTag(SettingsTags.passStreakOption(4)).assertIsNotSelected()
        composeRule.onNodeWithTag(SettingsTags.speechRateOption(1.0f)).assertIsSelected()
        composeRule.onNodeWithTag(SettingsTags.listenIntervalOption(2)).assertIsSelected()
        composeRule.onNodeWithTag(SettingsTags.toggleOption(SettingsTags.TOGGLE_AUTO_PRONOUNCE, true))
            .assertIsSelected()
        composeRule.onNodeWithTag(SettingsTags.toggleOption(SettingsTags.TOGGLE_SHOW_ENGLISH_DEFINITION, false))
            .assertIsSelected()
        composeRule.onNodeWithTag(SettingsTags.toggleOption(SettingsTags.TOGGLE_LISTEN_KEEP_SCREEN_ON, true))
            .assertIsSelected()
        composeRule.onNodeWithTag(SettingsTags.toggleOption(SettingsTags.TOGGLE_ONLINE_LOOKUP_ENABLED, true))
            .assertIsSelected()
        composeRule.onNodeWithTag(SettingsTags.toggleOption(SettingsTags.TOGGLE_ONLINE_LOOKUP_AUTO, false))
            .assertIsSelected()
        composeRule.onNodeWithTag(SettingsTags.toggleOption(SettingsTags.TOGGLE_BACKUP_INCLUDE_HISTORY, true))
            .assertIsSelected()
        composeRule.onNodeWithTag(SettingsTags.CLEAR_ONLINE_CACHE).performScrollTo().assertIsDisplayed()
        composeRule.waitForTagText(SettingsTags.RESERVED_NOTE, "精简学习模式", substring = true)
        composeRule.waitForTagText(SettingsTags.RESERVED_NOTE, "每日提醒", substring = true)
        composeRule.onNodeWithTag(SettingsTags.BACK).assertDoesNotExist()
    }

    @Test
    fun loadError_showsErrorAndRetryRecoversToContent() {
        val controlled = ControllableSettingsRepository(g.settings).apply { failLoad = true }
        setSettingsContent(repository = controlled)
        composeRule.waitForTag(SettingsTags.ERROR)
        composeRule.onNodeWithTag(SettingsTags.ERROR).assertIsDisplayed()
        composeRule.onNodeWithText("设置加载失败").assertIsDisplayed()
        composeRule.onNodeWithText("设置读取异常").assertIsDisplayed()
        controlled.failLoad = false
        composeRule.onNodeWithText("重试").performClick()
        composeRule.waitUntilIdle { composeRule.existsTag(SettingsTags.CONTENT) }
        composeRule.onNodeWithTag(SettingsTags.LOADING).assertDoesNotExist()
    }

    @Test
    fun numericInputs_invalidShowsErrorAndDoesNotWrite_validSavesToRepositoryAndNotice() {
        setSettingsContent()
        composeRule.waitForTag(SettingsTags.CONTENT)

        // 每日新词数：0 / abc 非法不写库；35 合法写入。
        composeRule.onNodeWithTag(SettingsTags.DAILY_NEW_INPUT).performScrollTo().performTextReplacement("0")
        clickTag(SettingsTags.DAILY_NEW_SAVE)
        composeRule.waitForTagText(SettingsTags.DAILY_NEW_ERROR, "1–500", substring = true)
        assertEquals(20, g.settings.current().dailyNew)

        composeRule.onNodeWithTag(SettingsTags.DAILY_NEW_INPUT).performScrollTo().performTextReplacement("abc")
        clickTag(SettingsTags.DAILY_NEW_SAVE)
        composeRule.waitForTagText(SettingsTags.DAILY_NEW_ERROR, "必须是整数", substring = true)
        assertEquals(20, g.settings.current().dailyNew)

        composeRule.onNodeWithTag(SettingsTags.DAILY_NEW_INPUT).performScrollTo().performTextReplacement(" 35 ")
        clickTag(SettingsTags.DAILY_NEW_SAVE)
        composeRule.waitUntilIdle { g.settings.current().dailyNew == 35 }
        composeRule.waitForTagText(SettingsTags.NOTICE, "每日新词数已保存：35", substring = true)
        composeRule.waitForTagText(SettingsTags.DAILY_NEW_INPUT, "35")
        composeRule.onNodeWithText("当前生效：35 个/天").assertIsDisplayed()

        // 每日复习上限。
        composeRule.onNodeWithTag(SettingsTags.DAILY_REVIEW_INPUT).performScrollTo().performTextReplacement("5")
        clickTag(SettingsTags.DAILY_REVIEW_SAVE)
        composeRule.waitForTagText(SettingsTags.DAILY_REVIEW_ERROR, "10–1000", substring = true)
        assertEquals(200, g.settings.current().dailyReviewLimit)
        composeRule.onNodeWithTag(SettingsTags.DAILY_REVIEW_INPUT).performScrollTo().performTextReplacement("400")
        clickTag(SettingsTags.DAILY_REVIEW_SAVE)
        composeRule.waitUntilIdle { g.settings.current().dailyReviewLimit == 400 }
        composeRule.waitForTagText(SettingsTags.NOTICE, "每日复习上限已保存：400", substring = true)

        // 自动毕业阈值：10 非法；-3 非法；0 关闭；45 合法。
        composeRule.onNodeWithTag(SettingsTags.AUTO_GRADUATE_INPUT).performScrollTo().performTextReplacement("10")
        clickTag(SettingsTags.AUTO_GRADUATE_SAVE)
        composeRule.waitForTagText(SettingsTags.AUTO_GRADUATE_ERROR, "0（关闭）或不少于 30 天", substring = true)
        assertEquals(0, g.settings.current().autoGraduateThresholdDays)
        composeRule.onNodeWithTag(SettingsTags.AUTO_GRADUATE_INPUT).performScrollTo().performTextReplacement("-3")
        clickTag(SettingsTags.AUTO_GRADUATE_SAVE)
        composeRule.waitForTagText(SettingsTags.AUTO_GRADUATE_ERROR, "不能为负数", substring = true)
        composeRule.onNodeWithTag(SettingsTags.AUTO_GRADUATE_INPUT).performScrollTo().performTextReplacement("0")
        clickTag(SettingsTags.AUTO_GRADUATE_SAVE)
        composeRule.waitUntilIdle { g.settings.current().autoGraduateThresholdDays == 0 }
        composeRule.waitForTagText(SettingsTags.NOTICE, "自动毕业阈值已保存：已关闭", substring = true)
        composeRule.onNodeWithTag(SettingsTags.AUTO_GRADUATE_INPUT).performScrollTo().performTextReplacement("45")
        clickTag(SettingsTags.AUTO_GRADUATE_SAVE)
        composeRule.waitUntilIdle { g.settings.current().autoGraduateThresholdDays == 45 }
        composeRule.waitForTagText(SettingsTags.NOTICE, "自动毕业阈值已保存：45 天", substring = true)
        composeRule.waitForText("当前生效：45 天")
    }

    @Test
    fun choiceChipsAndToggles_writeAllSettingsAndUpdateSelectedState() {
        setSettingsContent()
        composeRule.waitForTag(SettingsTags.CONTENT)

        clickTag(SettingsTags.passStreakOption(4))
        composeRule.waitUntilIdle { g.settings.current().passStreak == 4 }
        waitSelected(SettingsTags.passStreakOption(4))
        composeRule.onNodeWithTag(SettingsTags.passStreakOption(4)).assertIsSelected()

        clickTag(SettingsTags.toggleOption(SettingsTags.TOGGLE_AUTO_PRONOUNCE, false))
        composeRule.waitUntilIdle { !g.settings.current().autoPronounce }
        waitSelected(SettingsTags.toggleOption(SettingsTags.TOGGLE_AUTO_PRONOUNCE, false))
        composeRule.onNodeWithTag(SettingsTags.toggleOption(SettingsTags.TOGGLE_AUTO_PRONOUNCE, false))
            .assertIsSelected()

        clickTag(SettingsTags.toggleOption(SettingsTags.TOGGLE_SHOW_ENGLISH_DEFINITION, true))
        composeRule.waitUntilIdle { g.settings.current().showEnglishDefinition }
        waitSelected(SettingsTags.toggleOption(SettingsTags.TOGGLE_SHOW_ENGLISH_DEFINITION, true))
        composeRule.onNodeWithTag(SettingsTags.toggleOption(SettingsTags.TOGGLE_SHOW_ENGLISH_DEFINITION, true))
            .assertIsSelected()

        clickTag(SettingsTags.speechRateOption(1.25f))
        composeRule.waitUntilIdle { g.settings.current().speechRate == 1.25f }
        waitSelected(SettingsTags.speechRateOption(1.25f))
        composeRule.onNodeWithTag(SettingsTags.speechRateOption(1.25f)).assertIsSelected()
        composeRule.waitForText("当前：1.25×", substring = true)

        clickTag(SettingsTags.listenIntervalOption(6))
        composeRule.waitUntilIdle { g.settings.current().listenIntervalSeconds == 6 }
        waitSelected(SettingsTags.listenIntervalOption(6))
        composeRule.onNodeWithTag(SettingsTags.listenIntervalOption(6)).assertIsSelected()

        clickTag(SettingsTags.toggleOption(SettingsTags.TOGGLE_LISTEN_KEEP_SCREEN_ON, false))
        composeRule.waitUntilIdle { !g.settings.current().listenKeepScreenOn }
        waitSelected(SettingsTags.toggleOption(SettingsTags.TOGGLE_LISTEN_KEEP_SCREEN_ON, false))
        composeRule.onNodeWithTag(SettingsTags.toggleOption(SettingsTags.TOGGLE_LISTEN_KEEP_SCREEN_ON, false))
            .assertIsSelected()

        // 关闭在线查词后，自动查询开关禁用且不写库。
        clickTag(SettingsTags.toggleOption(SettingsTags.TOGGLE_ONLINE_LOOKUP_ENABLED, false))
        composeRule.waitUntilIdle { !g.settings.current().onlineLookupEnabled }
        waitSelected(SettingsTags.toggleOption(SettingsTags.TOGGLE_ONLINE_LOOKUP_ENABLED, false))
        composeRule.onNodeWithTag(SettingsTags.toggleOption(SettingsTags.TOGGLE_ONLINE_LOOKUP_AUTO, true))
            .performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag(SettingsTags.toggleOption(SettingsTags.TOGGLE_ONLINE_LOOKUP_AUTO, true))
            .performScrollTo().performClick()
        composeRule.waitForIdle()
        assertFalse(g.settings.current().onlineLookupAuto)

        // 重新开启在线查词后可设置自动查询。
        clickTag(SettingsTags.toggleOption(SettingsTags.TOGGLE_ONLINE_LOOKUP_ENABLED, true))
        composeRule.waitUntilIdle { g.settings.current().onlineLookupEnabled }
        composeRule.onNodeWithTag(SettingsTags.toggleOption(SettingsTags.TOGGLE_ONLINE_LOOKUP_AUTO, true))
            .performScrollTo().assertIsEnabled().performClick()
        composeRule.waitUntilIdle { g.settings.current().onlineLookupAuto }
        composeRule.onNodeWithTag(SettingsTags.toggleOption(SettingsTags.TOGGLE_ONLINE_LOOKUP_AUTO, true))
            .assertIsSelected()

        // 设置值经仓库持久化（重建仓库可读回）。
        val persisted = runBlocking { com.personal.offlinevocab.core.repository.impl.SettingsRepositoryImpl(g.db.settingDao()).getSettings() }
        assertEquals(4, persisted.passStreak)
        assertFalse(persisted.autoPronounce)
        assertTrue(persisted.showEnglishDefinition)
        assertEquals(1.25f, persisted.speechRate, 0.0001f)
        assertEquals(6, persisted.listenIntervalSeconds)
        assertFalse(persisted.listenKeepScreenOn)
        assertTrue(persisted.onlineLookupEnabled)
        assertTrue(persisted.onlineLookupAuto)
    }

    @Test
    fun themeFontScaleAndFontFamily_applyLiveThroughSettingsTheme_andPersist() {
        var latest by mutableStateOf<ThemeProbeSnapshot?>(null)
        composeRule.setContent {
            SettingsTheme(g.settings) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        SettingsRoute(
                            settingsRepository = g.settings,
                            backupService = g.backup,
                            onOpenAbout = {},
                            lookupRepository = g.lookup,
                            clock = g.clock,
                            ioDispatcher = Dispatchers.IO,
                            fileGateway = gateway,
                        )
                        ThemeProbe { snapshot -> latest = snapshot }
                    }
                }
            }
        }
        composeRule.waitForTag(SettingsTags.CONTENT)
        composeRule.waitUntilIdle {
            latest != null &&
                latest?.background == LightColorScheme.background &&
                latest?.fontScale == 1.0f &&
                latest?.bodyFontFamily == FontFamily.Default
        }

        // 深色主题：不重启即时生效并落库。
        clickTag(SettingsTags.themeOption(ThemeMode.DARK))
        composeRule.waitUntilIdle {
            g.settings.current().themeMode == ThemeMode.DARK &&
                latest?.background == DarkColorScheme.background
        }
        waitSelected(SettingsTags.themeOption(ThemeMode.DARK))
        composeRule.onNodeWithTag(SettingsTags.themeOption(ThemeMode.DARK)).assertIsSelected()

        // 字号四档：大 1.15× 即时生效。
        clickTag(SettingsTags.fontScaleOption(FontScalePreset.LARGE))
        composeRule.waitUntilIdle {
            g.settings.current().fontScale == 1.15f && latest?.fontScale == 1.15f
        }
        waitSelected(SettingsTags.fontScaleOption(FontScalePreset.LARGE))
        composeRule.onNodeWithTag(SettingsTags.fontScaleOption(FontScalePreset.LARGE)).assertIsSelected()

        // 字体：等宽体即时生效。
        clickTag(SettingsTags.fontFamilyOption(com.personal.offlinevocab.ui.theme.AppFontFamily.MONOSPACE))
        composeRule.waitUntilIdle {
            g.settings.current().fontFamily == "monospace" &&
                latest?.bodyFontFamily == FontFamily.Monospace
        }
        waitSelected(
            SettingsTags.fontFamilyOption(com.personal.offlinevocab.ui.theme.AppFontFamily.MONOSPACE),
        )
        composeRule.onNodeWithTag(
            SettingsTags.fontFamilyOption(com.personal.offlinevocab.ui.theme.AppFontFamily.MONOSPACE),
        ).assertIsSelected()

        // 切回浅色与跟随系统。
        clickTag(SettingsTags.themeOption(ThemeMode.LIGHT))
        composeRule.waitUntilIdle {
            g.settings.current().themeMode == ThemeMode.LIGHT &&
                latest?.background == LightColorScheme.background
        }
        clickTag(SettingsTags.themeOption(ThemeMode.SYSTEM))
        composeRule.waitUntilIdle { g.settings.current().themeMode == ThemeMode.SYSTEM }

        // 重建 RepositoryImpl / SettingsTheme 读取同一 DB：主题/字号/字体“重启后保持”。
        val persisted = runBlocking {
            com.personal.offlinevocab.core.repository.impl.SettingsRepositoryImpl(g.db.settingDao()).getSettings()
        }
        assertEquals(ThemeMode.SYSTEM, persisted.themeMode)
        assertEquals(1.15f, persisted.fontScale, 0.0001f)
        assertEquals("monospace", persisted.fontFamily)
    }

    @Test
    fun clearOnlineCacheButton_clearsCacheAndShowsNotice() {
        runBlocking { g.lookup.putOnlineCache(OnlineCacheEntry("apple", "{}", SETTINGS_T0)) }
        setSettingsContent()
        composeRule.waitForTag(SettingsTags.CONTENT)
        assertEquals(1, runBlocking { g.db.onlineCacheDao().count() })
        clickTag(SettingsTags.CLEAR_ONLINE_CACHE)
        composeRule.waitForTagText(SettingsTags.NOTICE, "已清空在线缓存", substring = true)
        composeRule.waitUntilIdle { runBlocking { g.db.onlineCacheDao().count() } == 0 }
        assertEquals(null, runBlocking { g.lookup.getOnlineCache("apple") })
    }

    @Test
    fun aboutEntryAndBackCallbacks_areInvoked() {
        var aboutCalls = 0
        var backCalls = 0
        setSettingsContent(onOpenAbout = { aboutCalls++ }, onBack = { backCalls++ })
        composeRule.waitForTag(SettingsTags.CONTENT)
        clickTag(SettingsTags.OPEN_ABOUT)
        composeRule.waitUntilIdle { aboutCalls == 1 }
        assertEquals(1, aboutCalls)
        composeRule.onNodeWithTag(SettingsTags.BACK).performClick()
        composeRule.waitUntilIdle { backCalls == 1 }
        assertEquals(1, backCalls)
        composeRule.onNodeWithTag(SettingsTags.SECTION_BACKUP).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun saveFailure_showsErrorNoticeAndDoesNotWrite() {
        val controlled = ControllableSettingsRepository(g.settings).apply { failSave = true }
        setSettingsContent(repository = controlled)
        composeRule.waitForTag(SettingsTags.CONTENT)
        composeRule.onNodeWithTag(SettingsTags.DAILY_NEW_INPUT).performScrollTo().performTextReplacement("40")
        clickTag(SettingsTags.DAILY_NEW_SAVE)
        composeRule.waitForTagText(SettingsTags.NOTICE, "保存失败：写入设置失败", substring = true)
        assertEquals(20, g.settings.current().dailyNew)
    }

    @Test
    fun externalResetToDefaults_refreshesUiValuesAndSelections() {
        setSettingsContent()
        composeRule.waitForTag(SettingsTags.CONTENT)
        runBlocking {
            g.settings.setDailyNew(60)
            g.settings.setThemeMode(ThemeMode.DARK)
        }
        composeRule.waitUntilIdle {
            g.settings.current().dailyNew == 60 &&
                composeRule.existsText("当前生效：60 个/天")
        }
        composeRule.waitUntilIdle {
            composeRule.onNodeWithTag(SettingsTags.themeOption(ThemeMode.DARK)).assertIsSelected(); true
        }
        runBlocking { g.settings.resetToDefaults() }
        composeRule.waitUntilIdle {
            g.settings.current().dailyNew == 20 &&
                composeRule.existsText("当前生效：20 个/天")
        }
        composeRule.waitUntilIdle {
            composeRule.onNodeWithTag(SettingsTags.themeOption(ThemeMode.SYSTEM)).assertIsSelected(); true
        }
        composeRule.waitForTagText(SettingsTags.DAILY_NEW_INPUT, "20")
    }

    @Test
    fun clearOnlineCacheFailure_showsErrorNotice() {
        val failing = com.personal.offlinevocab.feature.settings.FailingClearLookupRepository(g.lookup)
        setSettingsContent(lookupRepository = failing)
        composeRule.waitForTag(SettingsTags.CONTENT)
        clickTag(SettingsTags.CLEAR_ONLINE_CACHE)
        composeRule.waitForTagText(SettingsTags.NOTICE, "清空在线缓存失败：缓存清理失败", substring = true)
    }

    @Test
    fun repositoryAndBackupAccess_runOnInjectedIoDispatcher() {
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "settings-io-test")
        }
        val dispatcher = executor.asCoroutineDispatcher()
        try {
            val recordingRepo = com.personal.offlinevocab.feature.settings.RecordingSettingsRepository(g.settings)
            val recordingBackup = com.personal.offlinevocab.feature.settings.RecordingBackupService(g.backup)
            gateway.exportPick = "content://fake/export"
            composeRule.setContent {
                SettingsTheme(g.settings) {
                    LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                        SettingsRoute(
                            settingsRepository = recordingRepo,
                            backupService = recordingBackup,
                            onOpenAbout = {},
                            lookupRepository = g.lookup,
                            clock = g.clock,
                            ioDispatcher = dispatcher,
                            fileGateway = gateway,
                        )
                    }
                }
            }
            composeRule.waitForTag(SettingsTags.CONTENT)
            clickTag(SettingsTags.themeOption(ThemeMode.DARK))
            composeRule.waitUntilIdle { g.settings.current().themeMode == ThemeMode.DARK }
            clickTag(SettingsTags.BACKUP_EXPORT)
            composeRule.waitForTag(SettingsTags.BACKUP_EXPORT_RESULT)
            assertTrue(recordingRepo.workerThreads.isNotEmpty())
            assertTrue(recordingBackup.workerThreads.isNotEmpty())
            assertTrue(
                "repo threads=${recordingRepo.workerThreads}",
                recordingRepo.workerThreads.all { it.startsWith("settings-io-test") },
            )
            assertTrue(
                "backup threads=${recordingBackup.workerThreads}",
                recordingBackup.workerThreads.all { it.startsWith("settings-io-test") },
            )
            assertEquals(1, gateway.written.size)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun statelessContent_loadingErrorRetryAndNoClearCacheWithoutRepository() {
        var retries = 0
        composeRule.setContent {
            SettingsTheme(g.settings) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    SettingsContent(
                        state = com.personal.offlinevocab.feature.settings.domain.SettingsUiState(
                            phase = com.personal.offlinevocab.feature.settings.domain.SettingsPhase.CONTENT,
                            settings = AppSettings.DEFAULTS,
                            dailyNewInput = "20",
                            dailyReviewLimitInput = "200",
                            autoGraduateInput = "0",
                        ),
                        onRetry = { retries++ },
                        onOpenAbout = {},
                        showClearOnlineCache = false,
                    )
                }
            }
        }
        composeRule.waitForTag(SettingsTags.CONTENT)
        composeRule.onNodeWithTag(SettingsTags.CLEAR_ONLINE_CACHE).assertDoesNotExist()
        composeRule.onNodeWithTag(SettingsTags.BACK).assertDoesNotExist()
        composeRule.onNodeWithTag(SettingsTags.SECTION_BACKUP).performScrollTo().assertIsDisplayed()
        assertEquals(0, retries)
        // 备注：无状态 Content 的 LOADING/ERROR 分支由 SettingsRoute 测试覆盖；此处确认默认回调不崩溃。
        composeRule.onNodeWithTag(SettingsTags.OPEN_ABOUT).performScrollTo().performClick()
        composeRule.waitForIdle()
    }
}
