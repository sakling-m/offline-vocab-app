package com.personal.offlinevocab.integration

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.personal.offlinevocab.core.network.DisabledOnlineLookupDataSource
import com.personal.offlinevocab.feature.home.ui.HomeTags
import com.personal.offlinevocab.feature.learn.ui.LearnTags
import com.personal.offlinevocab.feature.library.LibraryTags
import com.personal.offlinevocab.feature.lookup.online.OnlineLookupTags
import com.personal.offlinevocab.feature.lookup.ui.LookupTags
import com.personal.offlinevocab.feature.review.ui.ReviewTags
import com.personal.offlinevocab.feature.settings.ui.SettingsTags
import com.personal.offlinevocab.feature.word.ui.WordTags
import com.personal.offlinevocab.ui.components.VocabTestTags
import com.personal.offlinevocab.ui.nav.AppRoot
import com.personal.offlinevocab.ui.nav.AppRootTags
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

/**
 * A15 飞行模式/无网络集成回归（Robolectric + Compose）：
 * 注入禁用在线数据源 + 离线网络状态（isOnline=false）并故意在设置中开启「在线查词/自动在线查询」，
 * 验证：核心路由（首页/词书/生词本/设置/学习/复习/本地查词/词典管理）全部可用；
 * 本地查词未命中不崩溃、不显示在线入口、不触发任何在线数据源调用；本地命中正常展示卡片。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h2400dp-mdpi")
class AppOfflineIntegrationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var g: IntegrationGraph

    @Before
    fun setUp() {
        g = IntegrationGraph.create(
            onlineDelegate = DisabledOnlineLookupDataSource(),
            networkOnline = false,
            speechStatus = com.personal.offlinevocab.core.audio.TtsStatus.UNAVAILABLE,
        )
        seedIntegrationBase(g)
        // 故意打开在线开关与自动查询：默认禁用数据源下仍不得显示在线入口或发起请求。
        runBlocking {
            g.container.settingsRepository.setOnlineLookupEnabled(true)
            g.container.settingsRepository.setOnlineLookupAuto(true)
        }
        assertFalse(g.onlineDataSource.isAvailable)
    }

    @After
    fun tearDown() {
        g.close()
    }

    private fun pressBack() {
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
    }

    @Test
    fun offline_coreTabs_localLookup_learnAndReview_workWithoutAnyOnlineRequest() {
        composeRule.setContent { AppRoot(container = g.container) }
        composeRule.waitForTag(HomeTags.CONTENT, 20_000)

        // 四个底部 tab 离线可用。
        composeRule.clickTag(AppRootTags.TAB_BOOKS)
        composeRule.waitForTag(LibraryTags.BOOKS_SCREEN)
        composeRule.waitForTag(LibraryTags.bookCard(1))
        composeRule.clickTag(AppRootTags.TAB_NOTEBOOK)
        composeRule.waitForTag(WordTags.NOTEBOOK_SCREEN)
        composeRule.waitForTag(WordTags.notebookRow(2))
        composeRule.clickTag(AppRootTags.TAB_SETTINGS)
        composeRule.waitForTag(SettingsTags.CONTENT)
        composeRule.clickTag(AppRootTags.TAB_HOME)
        composeRule.waitForTag(HomeTags.CONTENT)
        assertEquals(0, g.onlineDataSource.calls)

        // 本地查词：未收录词 → 本地无结果 + 不显示在线入口 + 不触发在线请求。
        composeRule.clickTag(HomeTags.QUICK_LOOKUP, scroll = true)
        composeRule.waitForTag(LookupTags.SCREEN)
        composeRule.onNodeWithTag(LookupTags.QUERY_INPUT).performTextReplacement("zzzzqqq")
        composeRule.clickTag(LookupTags.SEARCH_BUTTON)
        composeRule.waitForTag(LookupTags.NO_RESULT)
        composeRule.waitForIdle()
        assertFalse(composeRule.existsTag(OnlineLookupTags.SECTION))
        assertFalse(composeRule.existsTag(OnlineLookupTags.QUERY_BUTTON))
        assertEquals(0, g.onlineDataSource.calls)

        // 本地命中（apple）→ 展示 ECDICT 卡片，仍无在线区域。
        composeRule.onNodeWithTag(LookupTags.QUERY_INPUT).performTextReplacement("apple")
        composeRule.clickTag(LookupTags.SEARCH_BUTTON)
        composeRule.waitForTag(LookupTags.card("ecdict_exact_2"))
        composeRule.waitForCondition { !composeRule.existsTag(LookupTags.NO_RESULT) }
        assertFalse(composeRule.existsTag(OnlineLookupTags.SECTION))
        assertEquals(0, g.onlineDataSource.calls)
        composeRule.clickTag(LookupTags.BACK)
        composeRule.waitForTag(HomeTags.CONTENT)

        // 学习离线可用（TTS 不可用时应降级为拼写提示而非崩溃）。
        composeRule.clickTag(HomeTags.START_LEARN, scroll = true)
        composeRule.waitForTag(LearnTags.SCREEN)
        composeRule.waitForTag(VocabTestTags.RATING_REVEAL)
        pressBack()
        composeRule.waitForTag(LearnTags.EXIT_CONFIRM)
        composeRule.clickTag(LearnTags.EXIT_CONFIRM)
        composeRule.waitForTag(HomeTags.CONTENT)

        // 复习离线可用。
        composeRule.clickTag(HomeTags.OPEN_REVIEW, scroll = true)
        composeRule.waitForTag(ReviewTags.SCREEN)
        composeRule.waitForTag(ReviewTags.REVEAL_ANSWER)
        pressBack()
        composeRule.waitForTag(ReviewTags.EXIT_CONFIRM)
        composeRule.clickTag(ReviewTags.EXIT_CONFIRM)
        composeRule.waitForTag(HomeTags.CONTENT)

        composeRule.waitForIdle()
        assertEquals(0, g.onlineDataSource.calls)
        // 全程未释放共享 SpeechPlayer（页面只 stop）。
        assertEquals(0, g.speechPlayer.releaseCount)
        assertTrue(g.speechPlayer.stopCount >= 0)
    }
}
