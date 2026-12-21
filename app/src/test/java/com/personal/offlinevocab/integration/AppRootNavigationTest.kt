package com.personal.offlinevocab.integration

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.font.FontFamily
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.model.WordListMode
import com.personal.offlinevocab.core.repository.impl.SettingsRepositoryImpl
import com.personal.offlinevocab.feature.home.ui.HomeTags
import com.personal.offlinevocab.feature.learn.ui.LearnTags
import com.personal.offlinevocab.feature.library.LibraryTags
import com.personal.offlinevocab.feature.lookup.ui.LookupTags
import com.personal.offlinevocab.feature.review.ui.ReviewTags
import com.personal.offlinevocab.feature.settings.domain.AboutInfo
import com.personal.offlinevocab.feature.settings.ui.AboutTags
import com.personal.offlinevocab.feature.settings.ui.SettingsTags
import com.personal.offlinevocab.feature.word.ui.WordTags
import com.personal.offlinevocab.feature.wordlist.ui.WordListTags
import com.personal.offlinevocab.ui.components.VocabTestTags
import com.personal.offlinevocab.ui.nav.AppRoot
import com.personal.offlinevocab.ui.nav.AppRootContent
import com.personal.offlinevocab.ui.nav.AppRootTags
import com.personal.offlinevocab.ui.theme.AppFontFamily
import com.personal.offlinevocab.ui.theme.DarkColorScheme
import com.personal.offlinevocab.ui.theme.FontScalePreset
import com.personal.offlinevocab.ui.theme.LightColorScheme
import com.personal.offlinevocab.ui.theme.SettingsTheme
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
import kotlin.math.abs

private data class AppThemeProbeSnapshot(
    val background: Color,
    val fontScale: Float,
    val bodyFontFamily: FontFamily?,
)

@Composable
private fun AppThemeProbe(onSnapshot: (AppThemeProbeSnapshot) -> Unit) {
    val background = MaterialTheme.colorScheme.background
    val scale = LocalDensity.current.fontScale
    val family = MaterialTheme.typography.bodyLarge.fontFamily
    SideEffect { onSnapshot(AppThemeProbeSnapshot(background, scale, family)) }
}

/**
 * A15 根应用/NavHost 集成回归测试（Robolectric + Compose NATIVE）：
 * 真实 AppContainer + AppRoot（SettingsTheme + LiquidGlassBackground + Scaffold 底部导航 + NavHost），
 * 覆盖：四个底部 tab 渲染与切换、首页快捷入口 → 设置 → 关于并返回、About 声明可见、
 * 学习/复习全屏隐藏底栏与系统返回、查词/词典管理/词表四模式/生词本/笔记/详情路由接线、
 * 设置主题/字号/字体经 SettingsTheme 实时生效并持久化。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h2400dp-mdpi")
class AppRootNavigationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var g: IntegrationGraph

    @Before
    fun setUp() {
        g = IntegrationGraph.create()
        seedIntegrationBase(g)
    }

    @After
    fun tearDown() {
        g.close()
    }

    private fun setAppRoot() {
        composeRule.setContent {
            AppRoot(container = g.container)
        }
    }

    private fun pressBack() {
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
    }

    @Test
    fun startup_rendersHome_andBottomTabsSwitchAllFourTopLevelDestinations() {
        setAppRoot()
        composeRule.waitForTag(HomeTags.CONTENT, 20_000)
        composeRule.waitForTag(AppRootTags.BOTTOM_BAR)
        composeRule.onNodeWithTag(AppRootTags.TAB_HOME).assertIsDisplayed().assertIsSelected()
        composeRule.onNodeWithTag(AppRootTags.TAB_BOOKS).assertIsDisplayed()
        composeRule.onNodeWithTag(AppRootTags.TAB_NOTEBOOK).assertIsDisplayed()
        composeRule.onNodeWithTag(AppRootTags.TAB_SETTINGS).assertIsDisplayed()

        composeRule.clickTag(AppRootTags.TAB_BOOKS)
        composeRule.waitForTag(LibraryTags.BOOKS_SCREEN)
        composeRule.waitForTag(LibraryTags.bookCard(1))
        composeRule.onNodeWithTag(AppRootTags.TAB_BOOKS).assertIsSelected()

        composeRule.clickTag(AppRootTags.TAB_NOTEBOOK)
        composeRule.waitForTag(WordTags.NOTEBOOK_SCREEN)
        composeRule.waitForTag(WordTags.notebookRow(2))
        composeRule.onNodeWithTag(AppRootTags.TAB_NOTEBOOK).assertIsSelected()

        composeRule.clickTag(AppRootTags.TAB_SETTINGS)
        composeRule.waitForTag(SettingsTags.CONTENT)
        composeRule.onNodeWithTag(AppRootTags.TAB_SETTINGS).assertIsSelected()

        composeRule.clickTag(AppRootTags.TAB_HOME)
        composeRule.waitForTag(HomeTags.CONTENT)
        composeRule.onNodeWithTag(AppRootTags.TAB_HOME).assertIsSelected()
        // 全程离线：在线查词数据源一次都未被调用。
        assertEquals(0, g.onlineDataSource.calls)
    }

    @Test
    fun homeQuickSettings_opensSettingsAndAbout_showsDeclarations_andBackReturns() {
        setAppRoot()
        composeRule.waitForTag(HomeTags.CONTENT, 20_000)

        composeRule.clickTag(HomeTags.QUICK_SETTINGS, scroll = true)
        composeRule.waitForTag(SettingsTags.CONTENT)
        composeRule.clickTag(SettingsTags.OPEN_ABOUT, scroll = true)
        composeRule.waitForTag(AboutTags.SCREEN)

        composeRule.onNodeWithText(AboutInfo.OFFLINE_STATEMENT).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(AboutTags.OFFLINE_DETAIL).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(AboutTags.LICENSE_ECDICT).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(AboutTags.LICENSE_TATOEBA).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(AboutTags.LICENSE_FSRS).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(AboutTags.EXTENSION_POLICY).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(AboutTags.PRIVACY).performScrollTo().assertIsDisplayed()
        // 声明文本内容包含核心离线/联网仅增强/不登录不收集与 ECDICT/FSRS 许可。
        assertTrue(AboutInfo.OFFLINE_STATEMENT.contains("核心离线可用"))
        assertTrue(AboutInfo.OFFLINE_STATEMENT.contains("联网仅增强"))
        assertTrue(AboutInfo.OFFLINE_STATEMENT.contains("不登录不收集"))
        assertTrue(AboutInfo.LICENSE_ECDICT.contains("MIT"))
        assertTrue(AboutInfo.LICENSE_FSRS.contains("FSRS"))

        composeRule.onNodeWithTag(AboutTags.BACK).performClick()
        composeRule.waitForTag(SettingsTags.CONTENT)
        composeRule.waitForCondition { !composeRule.existsTag(AboutTags.SCREEN) }
        composeRule.onNodeWithTag(AppRootTags.TAB_SETTINGS).assertIsSelected()
    }

    @Test
    fun learnAndReview_areFullScreen_hidingBottomBar_andSystemBackReturnsHome() {
        setAppRoot()
        composeRule.waitForTag(HomeTags.CONTENT, 20_000)

        // 学习：首页「继续/开始学习」→ 全屏学习页（隐藏底栏）；系统返回弹退出确认 → 确认退出回首页。
        composeRule.clickTag(HomeTags.START_LEARN, scroll = true)
        composeRule.waitForTag(LearnTags.SCREEN)
        composeRule.waitForCondition { !composeRule.existsTag(AppRootTags.BOTTOM_BAR) }
        composeRule.waitForTag(VocabTestTags.RATING_REVEAL)
        pressBack()
        composeRule.waitForTag(LearnTags.EXIT_CONFIRM)
        composeRule.clickTag(LearnTags.EXIT_CONFIRM)
        composeRule.waitForTag(HomeTags.CONTENT)
        composeRule.waitForTag(AppRootTags.BOTTOM_BAR)

        // 复习：昨日 HARD 词今日到期 → 全屏复习页；系统返回退出确认 → 回首页。
        composeRule.clickTag(HomeTags.OPEN_REVIEW, scroll = true)
        composeRule.waitForTag(ReviewTags.SCREEN)
        composeRule.waitForCondition { !composeRule.existsTag(AppRootTags.BOTTOM_BAR) }
        composeRule.waitForTag(ReviewTags.REVEAL_ANSWER)
        pressBack()
        composeRule.waitForTag(ReviewTags.EXIT_CONFIRM)
        composeRule.clickTag(ReviewTags.EXIT_CONFIRM)
        composeRule.waitForTag(HomeTags.CONTENT)
        composeRule.waitForTag(AppRootTags.BOTTOM_BAR)
        // 共享单例 SpeechPlayer 未被页面释放（releaseOnDispose = false）。
        assertEquals(0, g.speechPlayer.releaseCount)
    }

    @Test
    fun homeQuickLookup_navigatesToLookupCenter_andDictionaryManagement_andBack() {
        setAppRoot()
        composeRule.waitForTag(HomeTags.CONTENT, 20_000)

        composeRule.clickTag(HomeTags.QUICK_LOOKUP, scroll = true)
        composeRule.waitForTag(LookupTags.SCREEN)
        composeRule.onNodeWithTag(AppRootTags.BOTTOM_BAR).assertIsDisplayed()

        composeRule.clickTag(LookupTags.OPEN_DICTS)
        composeRule.waitForTag(LookupTags.DICTS_SCREEN)
        composeRule.clickTag(LookupTags.DICTS_BACK)
        composeRule.waitForTag(LookupTags.SCREEN)

        composeRule.clickTag(LookupTags.BACK)
        composeRule.waitForTag(HomeTags.CONTENT)
    }

    @Test
    fun bottomTabHome_fromSecondaryRoute_returnsToHome_andRepeatedTabTapIsNoOp() {
        setAppRoot()
        composeRule.waitForTag(HomeTags.CONTENT, 20_000)

        // 首页 → 二级页词表 → 点底部「首页」必须回到首页（真机曾因 restoreState 恢复回词表）。
        composeRule.clickTag(HomeTags.QUICK_WORD_LIST, scroll = true)
        composeRule.waitForTag(WordListTags.SCREEN)
        composeRule.waitForTag(WordListTags.BROWSE_LIST)
        composeRule.clickTag(AppRootTags.TAB_HOME)
        composeRule.waitForTag(HomeTags.CONTENT)
        composeRule.waitForCondition { !composeRule.existsTag(WordListTags.SCREEN) }

        // 词表 → 切「词书」tab → 再点「首页」tab 也回到首页。
        composeRule.clickTag(HomeTags.QUICK_WORD_LIST, scroll = true)
        composeRule.waitForTag(WordListTags.SCREEN)
        composeRule.clickTag(AppRootTags.TAB_BOOKS)
        composeRule.waitForTag(LibraryTags.BOOKS_SCREEN)
        composeRule.clickTag(AppRootTags.TAB_HOME)
        composeRule.waitForTag(HomeTags.CONTENT)
        composeRule.waitForCondition { !composeRule.existsTag(LibraryTags.BOOKS_SCREEN) }

        // 重复点击当前 tab 保持在该 tab（不重建页面）。
        composeRule.clickTag(AppRootTags.TAB_NOTEBOOK)
        composeRule.waitForTag(WordTags.NOTEBOOK_SCREEN)
        composeRule.clickTag(AppRootTags.TAB_NOTEBOOK)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(WordTags.NOTEBOOK_SCREEN).assertIsDisplayed()
    }

    @Test
    fun homeQuickWordList_navigatesToBrowse_andSwitchesToSpellModeThroughRouteArgs() {
        setAppRoot()
        composeRule.waitForTag(HomeTags.CONTENT, 20_000)

        composeRule.clickTag(HomeTags.QUICK_WORD_LIST, scroll = true)
        composeRule.waitForTag(WordListTags.SCREEN)
        composeRule.waitForTag(WordListTags.BROWSE_LIST)

        composeRule.clickTag(WordListTags.modeTab(WordListMode.SPELL))
        composeRule.waitForTag(WordListTags.SPELL_PRACTICE)
    }

    @Test
    fun notebookTab_navigatesToNotesAndWordDetail_andReturns() {
        setAppRoot()
        composeRule.waitForTag(HomeTags.CONTENT, 20_000)

        composeRule.clickTag(AppRootTags.TAB_NOTEBOOK)
        composeRule.waitForTag(WordTags.NOTEBOOK_SCREEN)
        composeRule.waitForTag(WordTags.notebookRow(2))

        composeRule.clickTag(WordTags.NOTEBOOK_OPEN_NOTES)
        composeRule.waitForTag(WordTags.NOTES_SCREEN)
        composeRule.waitForTag(WordTags.NOTES_BACK)
        composeRule.clickTag(WordTags.NOTES_BACK)
        composeRule.waitForTag(WordTags.NOTEBOOK_SCREEN)
        composeRule.waitForCondition { !composeRule.existsTag(WordTags.NOTES_SCREEN) }

        composeRule.clickTag(WordTags.notebookRow(2))
        composeRule.waitForTag(WordTags.SCREEN)
        composeRule.waitForTag(WordTags.BACK_BUTTON)
        composeRule.clickTag(WordTags.BACK_BUTTON)
        composeRule.waitForTag(WordTags.NOTEBOOK_SCREEN)
        composeRule.waitForCondition { !composeRule.existsTag(WordTags.SCREEN) }
    }

    @Test
    fun settingsTheme_fontScale_fontFamily_applyImmediatelyThroughSettingsTheme_andPersist() {
        var latest by mutableStateOf<AppThemeProbeSnapshot?>(null)
        composeRule.setContent {
            SettingsTheme(repository = g.container.settingsRepository) {
                AppThemeProbe { snapshot -> latest = snapshot }
                AppRootContent(container = g.container)
            }
        }
        composeRule.waitForTag(HomeTags.CONTENT, 20_000)
        composeRule.waitForCondition { latest?.background == LightColorScheme.background }

        composeRule.clickTag(AppRootTags.TAB_SETTINGS)
        composeRule.waitForTag(SettingsTags.CONTENT)

        composeRule.clickTagSemantics(SettingsTags.themeOption(ThemeMode.DARK), scroll = true)
        composeRule.waitForCondition(15_000) {
            runBlocking { g.container.settingsRepository.getSettings().themeMode == ThemeMode.DARK }
        }
        composeRule.clickTagSemantics(SettingsTags.fontScaleOption(FontScalePreset.EXTRA_LARGE), scroll = true)
        composeRule.waitForCondition(15_000) {
            runBlocking { g.container.settingsRepository.getSettings().fontScale == FontScalePreset.EXTRA_LARGE.scale }
        }
        composeRule.clickTagSemantics(SettingsTags.fontFamilyOption(AppFontFamily.SERIF), scroll = true)
        composeRule.waitForCondition(15_000) {
            runBlocking { g.container.settingsRepository.getSettings().fontFamily == "serif" }
        }

        composeRule.waitForCondition(20_000) {
            val s = latest
            s != null &&
                s.background == DarkColorScheme.background &&
                abs(s.fontScale - FontScalePreset.EXTRA_LARGE.scale) < 0.001f &&
                s.bodyFontFamily == FontFamily.Serif
        }
        val saved = runBlocking { g.container.settingsRepository.getSettings() }
        assertEquals(ThemeMode.DARK, saved.themeMode)
        assertEquals(FontScalePreset.EXTRA_LARGE.scale, saved.fontScale, 0.0001f)
        assertEquals("serif", saved.fontFamily)
        // 「重启后保持」：同一数据库重新构造 SettingsRepositoryImpl 读回一致。
        val reread = runBlocking { SettingsRepositoryImpl(g.db.settingDao()).getSettings() }
        assertEquals(ThemeMode.DARK, reread.themeMode)
        assertEquals(FontScalePreset.EXTRA_LARGE.scale, reread.fontScale, 0.0001f)
        assertEquals("serif", reread.fontFamily)
        assertFalse(saved.onlineLookupEnabled.not())
    }

    @Test
    fun globalSpeechRate_isSyncedToSharedPlayerFromSettings() {
        composeRule.setContent { AppRoot(container = g.container) }
        composeRule.waitForTag(HomeTags.CONTENT, 20_000)
        runBlocking { g.container.settingsRepository.setSpeechRate(1.25f) }
        composeRule.waitForCondition { abs(g.speechPlayer.rate - 1.25f) < 0.001f }
    }
}
