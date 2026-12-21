package com.personal.offlinevocab.feature.wordlist.ui

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.audio.TtsStatus
import com.personal.offlinevocab.core.model.RandomSource
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.model.WordListMode
import com.personal.offlinevocab.core.model.WordListScope
import com.personal.offlinevocab.core.practice.SeededRandomSource
import com.personal.offlinevocab.feature.wordlist.ManualListenDelay
import com.personal.offlinevocab.feature.wordlist.TestSpeechPlayer
import com.personal.offlinevocab.feature.wordlist.WordListGraph
import com.personal.offlinevocab.feature.wordlist.domain.PlayOrder
import com.personal.offlinevocab.feature.wordlist.existsTag
import com.personal.offlinevocab.feature.wordlist.isSelectedSemantics
import com.personal.offlinevocab.feature.wordlist.existsText
import com.personal.offlinevocab.feature.wordlist.seedWordListGraph
import com.personal.offlinevocab.feature.wordlist.waitForTag
import com.personal.offlinevocab.feature.wordlist.waitForText
import com.personal.offlinevocab.feature.wordlist.waitUntilIdle
import com.personal.offlinevocab.ui.components.LiquidGlassBackground
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme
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
 * A13 听音模式 Robolectric + Compose 交互测试（真实 WordListRoute/ListenViewModel + A04 仓库 + 内存 Room +
 * 可控 ListenDelay + Fake SpeechPlayer；捕获 LocalView 验证窗口常亮）：
 * 自动逐词、间隔切换与持久化、播放顺序、暂停/继续/上一词/下一词/停止、TTS 降级与恢复、
 * 常亮跟随设置且离开组合清除、返回/离开组合停止朗读不 release 共享单例。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h3200dp-mdpi")
class WordListListenScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: WordListGraph
    private lateinit var player: TestSpeechPlayer
    private lateinit var delay: ManualListenDelay
    private var backCount = 0
    private val selectedModes = mutableListOf<WordListMode>()
    private var rootView: View? = null

    @Before
    fun setUp() {
        g = WordListGraph(context)
        seedWordListGraph(g)
        player = TestSpeechPlayer(TtsStatus.READY)
        delay = ManualListenDelay()
        backCount = 0
        selectedModes.clear()
        rootView = null
    }

    @After
    fun tearDown() {
        delay.clear()
        g.close()
    }

    private fun setListenRoute(
        scope: WordListScope,
        showState: MutableState<Boolean>? = null,
        randomSource: RandomSource = SeededRandomSource(7L),
    ) {
        composeRule.setContent {
            rootView = LocalView.current
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    if (showState == null || showState.value) {
                        WordListRoute(
                            mode = WordListMode.LISTEN,
                            scope = scope,
                            wordRepository = g.words,
                            notebookRepository = g.notebook,
                            studyRepository = g.study,
                            bookRepository = g.books,
                            settingsRepository = g.settings,
                            lookupRepository = g.lookup,
                            speechPlayer = player,
                            onBack = { backCount++ },
                            onOpenWord = {},
                            onSelectMode = { selectedModes += it },
                            clock = g.clock,
                            randomSource = randomSource,
                            listenDelay = delay,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun listen_autoPlaysAdvancesByInterval_andControlsWork() {
        runBlocking { g.settings.setSpeechRate(1.25f) }
        setListenRoute(WordListScope.Book(1L))
        composeRule.waitUntilIdle { player.spoken == listOf("abandon") && delay.pendingCount == 1 }
        composeRule.waitForTag(WordListTags.LISTEN_CURRENT_WORD)
        composeRule.waitForText("四级")

        // 初始界面：当前词、位置、阶段、语速、间隔/顺序默认选中、常亮开启。
        assertEquals(1.25f, player.rate, 0.0001f)
        composeRule.onNodeWithTag(WordListTags.LISTEN_POSITION).assertTextEquals("第 1 / 4 词")
        composeRule.onNodeWithTag(WordListTags.LISTEN_PHASE).assertTextEquals("播放中")
        composeRule.onNodeWithText("abandon").assertExists()
        composeRule.onNodeWithTag(WordListTags.LISTEN_PLAY_PAUSE).assertTextEquals("暂停")
        composeRule.onNodeWithTag(WordListTags.listenInterval(2)).assertIsSelected()
        composeRule.onNodeWithTag(WordListTags.listenOrder(PlayOrder.SEQUENTIAL)).assertIsSelected()
        composeRule.waitUntilIdle { delay.requestedMillis == listOf(2_000L) }
        composeRule.runOnIdle { assertTrue(requireNotNull(rootView).keepScreenOn) }

        // 间隔结束自动推进下一词。
        composeRule.runOnIdle { assertTrue(delay.completeNext()) }
        composeRule.waitUntilIdle {
            player.spoken.size == 2 && delay.pendingCount == 1 && composeRule.existsText("第 2 / 4 词")
        }
        composeRule.waitForText("abandoned")

        // 间隔切换 6 秒 → 持久化设置，下一词后新的等待使用 6 秒。
        composeRule.onNodeWithTag(WordListTags.listenInterval(6)).performScrollTo().performClick()
        composeRule.waitUntilIdle {
            composeRule.existsText("当前间隔：6 秒") &&
                runBlocking { g.settings.getSettings().listenIntervalSeconds } == 6
        }
        composeRule.onNodeWithTag(WordListTags.listenInterval(6)).assertIsSelected()
        composeRule.runOnIdle { assertTrue(delay.completeNext()) }
        composeRule.waitUntilIdle {
            player.spoken.size == 3 && delay.requestedMillis.last() == 6_000L && composeRule.existsText("第 3 / 4 词")
        }
        assertEquals("apply", player.spoken[2])

        // 切回 4 秒 → 持久化并用于后续等待。
        composeRule.onNodeWithTag(WordListTags.listenInterval(4)).performScrollTo().performClick()
        composeRule.waitUntilIdle {
            composeRule.existsText("当前间隔：4 秒") &&
                runBlocking { g.settings.getSettings().listenIntervalSeconds } == 4
        }
        composeRule.onNodeWithTag(WordListTags.listenInterval(2)).performScrollTo().performClick()
        composeRule.waitUntilIdle {
            composeRule.existsText("当前间隔：2 秒") &&
                runBlocking { g.settings.getSettings().listenIntervalSeconds } == 2
        }

        // 暂停：取消等待并 stop，无残留朗读；继续：重读当前词并恢复自动推进。
        composeRule.onNodeWithTag(WordListTags.LISTEN_PLAY_PAUSE).performClick()
        composeRule.waitUntilIdle {
            composeRule.existsText("已暂停") && delay.pendingCount == 0 && player.stopCount >= 1
        }
        composeRule.onNodeWithTag(WordListTags.LISTEN_PLAY_PAUSE).assertTextEquals("继续")
        assertFalse(delay.completeNext())
        val spokenWhilePaused = player.spoken.size
        composeRule.waitForIdle()
        assertEquals(spokenWhilePaused, player.spoken.size)

        composeRule.onNodeWithTag(WordListTags.LISTEN_PLAY_PAUSE).performClick()
        composeRule.waitUntilIdle {
            composeRule.existsText("播放中") && player.spoken.size == spokenWhilePaused + 1 && delay.pendingCount == 1
        }
        assertEquals("apply", player.spoken.last())

        // 下一词 / 上一词。
        val beforeNext = player.spoken.size
        composeRule.onNodeWithTag(WordListTags.LISTEN_NEXT).performClick()
        composeRule.waitUntilIdle {
            player.spoken.size == beforeNext + 1 && composeRule.existsText("第 4 / 4 词") && composeRule.existsText("banana")
        }
        val beforePrev = player.spoken.size
        composeRule.onNodeWithTag(WordListTags.LISTEN_PREV).performClick()
        composeRule.waitUntilIdle {
            player.spoken.size == beforePrev + 1 && composeRule.existsText("第 3 / 4 词")
        }
        assertEquals("apply", player.spoken.last())

        // 停止：重置到第 1 词、取消等待、阶段「已停止」；再点播放从头开始。
        composeRule.onNodeWithTag(WordListTags.LISTEN_STOP).performClick()
        composeRule.waitUntilIdle {
            composeRule.existsText("已停止") && delay.pendingCount == 0 && composeRule.existsText("第 1 / 4 词")
        }
        composeRule.onNodeWithTag(WordListTags.LISTEN_PLAY_PAUSE).assertTextEquals("播放")
        assertFalse(delay.completeNext())
        val beforeReplay = player.spoken.size
        composeRule.onNodeWithTag(WordListTags.LISTEN_PLAY_PAUSE).performClick()
        composeRule.waitUntilIdle {
            composeRule.existsText("播放中") && player.spoken.size == beforeReplay + 1 && delay.pendingCount == 1
        }
        assertEquals("abandon", player.spoken.last())

        // 播放顺序切换：循环 / 随机标签选中（顺序播放按注入随机源）。
        composeRule.onNodeWithTag(WordListTags.listenOrder(PlayOrder.LOOP)).performScrollTo().performClick()
        composeRule.waitUntilIdle { composeRule.onNodeWithTag(WordListTags.listenOrder(PlayOrder.LOOP)).isSelectedSemantics() }
        composeRule.onNodeWithTag(WordListTags.listenOrder(PlayOrder.RANDOM)).performScrollTo().performClick()
        composeRule.waitUntilIdle { composeRule.onNodeWithTag(WordListTags.listenOrder(PlayOrder.RANDOM)).isSelectedSemantics() }
        assertEquals(0, player.releaseCount)
    }

    @Test
    fun listen_ttsUnavailable_showsDegradedNotice_noSpeechNoWait_thenRecoversWhenReady() {
        player = TestSpeechPlayer(TtsStatus.UNAVAILABLE)
        setListenRoute(WordListScope.Book(1L))
        composeRule.waitUntilIdle {
            composeRule.existsTag(WordListTags.LISTEN_TTS_NOTICE) && composeRule.existsTag(WordListTags.LISTEN_POSITION)
        }
        assertTrue(composeRule.existsText("TTS 不可用", substring = true))
        composeRule.onNodeWithTag(WordListTags.LISTEN_PHASE).assertTextEquals("语音不可用")
        composeRule.onNodeWithTag(WordListTags.LISTEN_PLAY_PAUSE).assertIsNotEnabled()
        assertTrue(player.spoken.isEmpty())
        assertEquals(0, delay.pendingCount)
        assertTrue(delay.requestedMillis.isEmpty())

        // 降级时仍可切换显示词（不朗读、不等待、不崩溃）。
        composeRule.onNodeWithTag(WordListTags.LISTEN_NEXT).performClick()
        composeRule.waitUntilIdle { composeRule.existsText("第 2 / 4 词") }
        composeRule.waitForText("abandoned")
        assertTrue(player.spoken.isEmpty())
        assertEquals(0, delay.pendingCount)

        // TTS 就绪 → 自动从当前词开始，降级提示消失。
        composeRule.runOnIdle { player.statusFlow.value = TtsStatus.READY }
        composeRule.waitUntilIdle {
            player.spoken == listOf("abandoned") && delay.pendingCount == 1 && composeRule.existsText("播放中")
        }
        composeRule.waitUntilIdle { !composeRule.existsTag(WordListTags.LISTEN_TTS_NOTICE) }
        assertEquals("abandoned", player.spoken.single())
        assertEquals(0, player.releaseCount)
    }

    @Test
    fun listen_keepScreenOn_followsSettingChip_andClearsWhenLeavingComposition() {
        val show = mutableStateOf(true)
        setListenRoute(WordListScope.Book(1L), showState = show)
        composeRule.waitUntilIdle { player.spoken.size == 1 && delay.pendingCount == 1 }
        composeRule.runOnIdle { assertTrue(requireNotNull(rootView).keepScreenOn) }
        composeRule.onNodeWithTag(WordListTags.LISTEN_KEEP_SCREEN_ON).assertIsSelected()

        // 设置关闭 → 窗口常亮清除。
        runBlocking { g.settings.setListenKeepScreenOn(false) }
        composeRule.waitUntilIdle {
            !requireNotNull(rootView).keepScreenOn && composeRule.existsText("常亮：关")
        }
        // 页内胶囊打开 → 写回设置并恢复常亮。
        composeRule.onNodeWithTag(WordListTags.LISTEN_KEEP_SCREEN_ON).performScrollTo().performClick()
        composeRule.waitUntilIdle {
            requireNotNull(rootView).keepScreenOn &&
                runBlocking { g.settings.getSettings().listenKeepScreenOn } &&
                composeRule.existsText("常亮：开")
        }

        // 离开组合（退出听音模式/页面）→ 常亮清除 + 取消等待 + stop，无残留朗读，不 release 共享单例。
        val spokenBeforeLeave = player.spoken.size
        composeRule.runOnIdle { show.value = false }
        composeRule.waitUntilIdle {
            !requireNotNull(rootView).keepScreenOn && delay.pendingCount == 0 && player.stopCount >= 1
        }
        assertFalse(delay.completeNext())
        composeRule.waitForIdle()
        assertEquals(spokenBeforeLeave, player.spoken.size)
        assertEquals(0, player.releaseCount)
    }

    @Test
    fun listen_backButton_stopsAndCallsOnBack_withoutReleasingPlayer() {
        setListenRoute(WordListScope.Book(1L))
        composeRule.waitUntilIdle { player.spoken.size == 1 && delay.pendingCount == 1 }
        composeRule.onNodeWithTag(WordListTags.BACK).performClick()
        composeRule.waitUntilIdle {
            backCount == 1 && delay.pendingCount == 0 && player.stopCount >= 1
        }
        assertFalse(delay.completeNext())
        composeRule.waitForIdle()
        assertEquals(listOf("abandon"), player.spoken)
        assertEquals(0, player.releaseCount)
    }

    @Test
    fun listen_emptyScope_showsEmptyState_andModeTabsWork() {
        setListenRoute(WordListScope.Book(3L))
        composeRule.waitForTag(WordListTags.EMPTY)
        composeRule.onNodeWithText("暂无可听单词").assertExists()
        composeRule.onNodeWithTag(WordListTags.LISTEN_POSITION, useUnmergedTree = true).assertDoesNotExist()
        assertTrue(player.spoken.isEmpty())
        composeRule.onNodeWithTag(WordListTags.modeTab(WordListMode.BROWSE)).performClick()
        composeRule.runOnIdle { assertEquals(listOf(WordListMode.BROWSE), selectedModes) }
        composeRule.onNodeWithText("返回").performClick()
        composeRule.runOnIdle { assertEquals(1, backCount) }
    }
}
