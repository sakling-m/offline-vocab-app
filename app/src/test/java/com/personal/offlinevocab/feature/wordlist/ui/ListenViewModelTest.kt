package com.personal.offlinevocab.feature.wordlist.ui

import android.content.Context
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.audio.TtsStatus
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.RandomSource
import com.personal.offlinevocab.core.model.WordListQuery
import com.personal.offlinevocab.core.model.WordListScope
import com.personal.offlinevocab.core.practice.SeededRandomSource
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.feature.wordlist.ManualListenDelay
import com.personal.offlinevocab.feature.wordlist.TestSpeechPlayer
import com.personal.offlinevocab.feature.wordlist.WordListGraph
import com.personal.offlinevocab.feature.wordlist.createTestViewModel
import com.personal.offlinevocab.feature.wordlist.idleMainLooper
import com.personal.offlinevocab.feature.wordlist.seedWordListGraph
import com.personal.offlinevocab.feature.wordlist.waitUntilMain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import com.personal.offlinevocab.feature.wordlist.domain.ListenPhase
import com.personal.offlinevocab.feature.wordlist.domain.PlayOrder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * A13 听音模式 ViewModel 测试（Robolectric + 内存 Room + A04 真实仓库 + 可控 ListenDelay + Fake SpeechPlayer）：
 * 自动逐词朗读、间隔 2/4/6 持久化、顺序/循环/随机播放、暂停/继续/上一词/下一词/停止、TTS 降级与恢复、
 * 离开/销毁只 stop 不 release。
 */
@RunWith(RobolectricTestRunner::class)
class ListenViewModelTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: WordListGraph
    private val stores = mutableListOf<ViewModelStore>()

    @Before
    fun setUp() {
        g = WordListGraph(context)
        seedWordListGraph(g)
    }

    @After
    fun tearDown() {
        stores.forEach { it.clear() }
        stores.clear()
        g.close()
    }

    private fun createVm(
        scope: WordListScope = WordListScope.Book(1L),
        player: TestSpeechPlayer,
        delay: ManualListenDelay,
        random: RandomSource = SeededRandomSource(7L),
        clock: AppClock = g.clock,
        repository: WordRepository = g.words,
    ): ListenViewModel {
        val (vm, store) = createTestViewModel {
            ListenViewModel(
                scope = scope,
                wordRepository = repository,
                settingsRepository = g.settings,
                speechPlayer = player,
                clock = clock,
                randomSource = random,
                ioDispatcher = Dispatchers.Unconfined,
                listenDelay = delay,
            )
        }
        stores += store
        return vm
    }

    @Test
    fun autoPlaysSequentially_withSettingsRateAndInterval_untilFinished() {
        runBlocking {
            g.settings.setSpeechRate(1.35f)
            g.settings.setListenIntervalSeconds(4)
        }
        val player = TestSpeechPlayer(TtsStatus.READY)
        val delay = ManualListenDelay()
        val vm = createVm(player = player, delay = delay)

        waitUntilMain { vm.state.value.loadMode == WordListLoadMode.CONTENT && player.spoken.size == 1 }
        waitUntilMain { vm.state.value.phase == ListenPhase.PLAYING && vm.state.value.intervalSeconds == 4 }
        var state = vm.state.value
        assertEquals(listOf("abandon"), player.spoken)
        assertEquals(1.35f, player.rate, 0.0001f)
        assertTrue(player.rateHistory.contains(1.35f))
        assertEquals(1L, state.currentWord?.id)
        assertEquals(1, state.position)
        assertEquals(4, state.total)
        assertEquals(PlayOrder.SEQUENTIAL, state.playOrder)
        assertTrue(state.ttsReady)
        assertNull(state.degradedMessage)
        waitUntilMain { delay.pendingCount == 1 }
        assertEquals(listOf(4_000L), delay.requestedMillis.toList())

        // 间隔结束后自动推进下一词（按 book_word.position 顺序）。
        delay.completeNext()
        waitUntilMain { player.spoken.size == 2 }
        waitUntilMain { delay.pendingCount == 1 }
        assertEquals(listOf("abandon", "abandoned"), player.spoken.toList())
        assertEquals(2, vm.state.value.position)
        assertEquals(listOf(4_000L, 4_000L), delay.requestedMillis.toList())

        delay.completeNext()
        waitUntilMain { player.spoken.size == 3 }
        assertEquals("apply", player.spoken[2])
        waitUntilMain { delay.pendingCount == 1 }

        delay.completeNext()
        waitUntilMain { player.spoken.size == 4 }
        assertEquals("banana", player.spoken[3])
        waitUntilMain { delay.pendingCount == 1 }

        // 最后一个词之后：顺序播放完成（不循环），停止且不再等待。
        delay.completeNext()
        waitUntilMain { vm.state.value.phase == ListenPhase.FINISHED }
        state = vm.state.value
        assertEquals(4, state.position)
        assertEquals(4, player.spoken.size)
        assertEquals(0, delay.pendingCount)
        assertEquals("已播放完所有单词", state.notice)
        assertTrue(player.stopCount >= 1)
        assertFalse(delay.completeNext())
        assertEquals(0, player.releaseCount)

        // 完成后再次播放/重播从头开始。
        vm.onTogglePlayPause()
        waitUntilMain { vm.state.value.phase == ListenPhase.PLAYING && player.spoken.size == 5 }
        assertEquals("abandon", player.spoken[4])
        assertEquals(1, vm.state.value.position)
    }

    @Test
    fun pauseResume_nextPreviousStop_controlPlayback() {
        val player = TestSpeechPlayer(TtsStatus.READY)
        val delay = ManualListenDelay()
        val vm = createVm(player = player, delay = delay)
        waitUntilMain { player.spoken.size == 1 && delay.pendingCount == 1 }
        assertEquals("abandon", player.spoken[0])

        // 暂停：取消等待并 stop，无残留朗读。
        vm.onTogglePlayPause()
        waitUntilMain { vm.state.value.phase == ListenPhase.PAUSED }
        assertTrue(player.stopCount >= 1)
        waitUntilMain { delay.pendingCount == 0 }
        assertFalse(delay.completeNext())
        idleMainLooper()
        assertEquals(listOf("abandon"), player.spoken)

        // 继续：重读当前词并重新开始间隔等待。
        vm.onTogglePlayPause()
        waitUntilMain { vm.state.value.phase == ListenPhase.PLAYING && player.spoken.size == 2 }
        assertEquals("abandon", player.spoken[1])
        waitUntilMain { delay.pendingCount == 1 }

        // 下一词：立即切换并朗读，重新计时。
        vm.onNext()
        waitUntilMain { player.spoken.size == 3 && vm.state.value.currentWord?.spelling == "abandoned" }
        assertEquals("abandoned", player.spoken[2])
        assertEquals(2, vm.state.value.position)
        waitUntilMain { delay.pendingCount == 1 }

        // 上一词：回到前一个词并朗读。
        vm.onPrevious()
        waitUntilMain { player.spoken.size == 4 && vm.state.value.currentWord?.spelling == "abandon" }
        assertEquals("abandon", player.spoken[3])
        assertEquals(1, vm.state.value.position)
        waitUntilMain { delay.pendingCount == 1 }

        // 停止：停止朗读、重置到序列第一个词、进入已停止。
        vm.onStop()
        waitUntilMain { vm.state.value.phase == ListenPhase.IDLE }
        waitUntilMain { delay.pendingCount == 0 }
        assertEquals(1, vm.state.value.position)
        assertEquals("已停止播放", vm.state.value.notice)
        assertFalse(delay.completeNext())
        idleMainLooper()
        assertEquals(4, player.spoken.size)

        // 已停止时下一词只切换显示，不朗读。
        vm.onNext()
        waitUntilMain { vm.state.value.currentWord?.spelling == "abandoned" && vm.state.value.position == 2 }
        assertEquals(4, player.spoken.size)
        assertEquals(ListenPhase.IDLE, vm.state.value.phase)

        // 从已停止状态点击播放：从当前显示的词开始朗读。
        vm.onTogglePlayPause()
        waitUntilMain { vm.state.value.phase == ListenPhase.PLAYING && player.spoken.size == 5 }
        assertEquals("abandoned", player.spoken[4])
        assertEquals(2, vm.state.value.position)
        waitUntilMain { delay.pendingCount == 1 }
        assertEquals(0, player.releaseCount)
    }

    @Test
    fun pause_whileWaiting_nextPrevious_doNotSpeakUntilResume() {
        val player = TestSpeechPlayer(TtsStatus.READY)
        val delay = ManualListenDelay()
        val vm = createVm(player = player, delay = delay)
        waitUntilMain { player.spoken.size == 1 && delay.pendingCount == 1 }
        vm.onTogglePlayPause()
        waitUntilMain { vm.state.value.phase == ListenPhase.PAUSED }

        vm.onNext()
        waitUntilMain { vm.state.value.currentWord?.spelling == "abandoned" && vm.state.value.position == 2 }
        assertEquals(listOf("abandon"), player.spoken)
        vm.onPrevious()
        waitUntilMain { vm.state.value.currentWord?.spelling == "abandon" && vm.state.value.position == 1 }
        assertEquals(listOf("abandon"), player.spoken)
        assertEquals(0, delay.pendingCount)
        assertEquals(0, player.releaseCount)
    }

    @Test
    fun loopOrder_wrapsAroundAtEndWithoutFinishing() {
        val player = TestSpeechPlayer(TtsStatus.READY)
        val delay = ManualListenDelay()
        val vm = createVm(player = player, delay = delay)
        waitUntilMain { player.spoken.size == 1 && delay.pendingCount == 1 }
        vm.onPlayOrderChange(PlayOrder.LOOP)
        waitUntilMain { vm.state.value.playOrder == PlayOrder.LOOP }
        assertEquals("abandon", vm.state.value.currentWord?.spelling)

        repeat(4) {
            delay.completeNext()
            waitUntilMain { player.spoken.size == it + 2 }
            waitUntilMain { delay.pendingCount == 1 }
        }
        assertEquals(
            listOf("abandon", "abandoned", "apply", "banana", "abandon"),
            player.spoken.toList(),
        )
        assertEquals(ListenPhase.PLAYING, vm.state.value.phase)
        assertEquals(1, vm.state.value.position)
        assertEquals(1, vm.state.value.round)
    }

    @Test
    fun randomOrder_isDeterministicWithFixedSeed_andCoversAllWords() {
        fun runSequence(seed: Long): List<String> {
            val player = TestSpeechPlayer(TtsStatus.READY)
            val delay = ManualListenDelay()
            val vm = createVm(player = player, delay = delay, random = SeededRandomSource(seed))
            waitUntilMain { player.spoken.size == 1 && delay.pendingCount == 1 }
            vm.onPlayOrderChange(PlayOrder.RANDOM)
            waitUntilMain { vm.state.value.playOrder == PlayOrder.RANDOM }
            // 切换时保留当前词（abandon）在新随机序列首位。
            assertEquals("abandon", vm.state.value.currentWord?.spelling)
            assertEquals(1, vm.state.value.round)
            repeat(4) {
                delay.completeNext()
                waitUntilMain { player.spoken.size == it + 2 }
                waitUntilMain { delay.pendingCount == 1 }
            }
            return player.spoken.toList()
        }

        val first = runSequence(2026L)
        val second = runSequence(2026L)
        val other = runSequence(99L)
        assertEquals(first, second)
        // 第一轮 4 词恰好覆盖 4 个不同的词（abandon 开头 + 其余 3 词任意顺序）。
        assertEquals(4, first.take(4).toSet().size)
        assertEquals(setOf("abandon", "abandoned", "apply", "banana"), first.take(4).toSet())
        assertEquals("abandon", first.first())
        assertEquals(5, first.size)
        assertEquals(5, other.size)
        // 第一轮剩余 3 词不重复、不遗漏；第 5 次为第二轮首词，跨轮不立即重复。
        assertEquals(setOf("abandoned", "apply", "banana"), first.subList(1, 4).toSet())
        assertTrue(first[4] in setOf("abandon", "abandoned", "apply", "banana"))
        assertTrue(first[4] != first[3])
    }

    @Test
    fun intervalChange_persistsToSettings_andAppliesToNextWait() {
        val player = TestSpeechPlayer(TtsStatus.READY)
        val delay = ManualListenDelay()
        val vm = createVm(player = player, delay = delay)
        waitUntilMain { player.spoken.size == 1 && delay.pendingCount == 1 }
        assertEquals(2, vm.state.value.intervalSeconds)
        assertEquals(listOf(2_000L), delay.requestedMillis.toList())

        vm.onIntervalChange(6)
        waitUntilMain { vm.state.value.intervalSeconds == 6 && runBlocking { g.settings.getSettings().listenIntervalSeconds } == 6 }

        // 当前等待仍按旧间隔结束；结束后下一词与下一次等待使用新间隔。
        delay.completeNext()
        waitUntilMain { player.spoken.size == 2 }
        waitUntilMain { delay.requestedMillis.size == 2 }
        assertEquals(6_000L, delay.requestedMillis[1])

        vm.onIntervalChange(4)
        waitUntilMain { vm.state.value.intervalSeconds == 4 && runBlocking { g.settings.getSettings().listenIntervalSeconds } == 4 }
        delay.completeNext()
        waitUntilMain { player.spoken.size == 3 }
        waitUntilMain { delay.requestedMillis.size == 3 }
        assertEquals(4_000L, delay.requestedMillis[2])

        // 非法间隔忽略，不写设置。
        vm.onIntervalChange(5)
        idleMainLooper()
        Thread.sleep(20)
        idleMainLooper()
        assertEquals(4, vm.state.value.intervalSeconds)
        assertEquals(4, runBlocking { g.settings.getSettings().listenIntervalSeconds })
    }

    @Test
    fun initialSettings_intervalAndKeepScreenOnAndSpeechRateApplied() {
        runBlocking {
            g.settings.setListenIntervalSeconds(6)
            g.settings.setListenKeepScreenOn(false)
            g.settings.setSpeechRate(0.75f)
        }
        val player = TestSpeechPlayer(TtsStatus.READY)
        val delay = ManualListenDelay()
        val vm = createVm(player = player, delay = delay)
        waitUntilMain { player.spoken.size == 1 && vm.state.value.intervalSeconds == 6 }
        assertEquals(6, vm.state.value.intervalSeconds)
        assertFalse(vm.state.value.keepScreenOn)
        assertEquals(0.75f, player.rate, 0.0001f)
        waitUntilMain { delay.pendingCount == 1 }
        assertEquals(listOf(6_000L), delay.requestedMillis.toList())

        // 页内切换常亮写回设置。
        vm.onKeepScreenOnChange(true)
        waitUntilMain { vm.state.value.keepScreenOn && runBlocking { g.settings.getSettings().listenKeepScreenOn } }
    }

    @Test
    fun ttsUnavailable_degradesGracefully_noSpeechNoWait_andRecoversWhenReady() {
        val player = TestSpeechPlayer(TtsStatus.UNAVAILABLE)
        val delay = ManualListenDelay()
        val vm = createVm(player = player, delay = delay)
        waitUntilMain { vm.state.value.loadMode == WordListLoadMode.CONTENT && vm.state.value.phase == ListenPhase.TTS_UNAVAILABLE }
        var state = vm.state.value
        assertFalse(state.ttsReady)
        assertTrue(state.degradedMessage!!.contains("TTS 不可用"))
        assertTrue(player.spoken.isEmpty())
        assertTrue(delay.requestedMillis.isEmpty())
        assertEquals(0, delay.pendingCount)
        assertEquals("abandon", state.currentWord?.spelling)
        assertEquals(1, state.position)

        // 降级时点击播放无效；上一词/下一词只切换显示不朗读、不等待。
        vm.onTogglePlayPause()
        idleMainLooper()
        assertEquals(ListenPhase.TTS_UNAVAILABLE, vm.state.value.phase)
        vm.onNext()
        waitUntilMain { vm.state.value.position == 2 && vm.state.value.currentWord?.spelling == "abandoned" }
        vm.onReplayCurrent()
        idleMainLooper()
        vm.onPrevious()
        waitUntilMain { vm.state.value.position == 1 && vm.state.value.currentWord?.spelling == "abandon" }
        assertTrue(player.spoken.isEmpty())
        assertTrue(delay.requestedMillis.isEmpty())
        assertEquals(0, player.releaseCount)

        // TTS 就绪：自动从当前词开始播放。
        player.statusFlow.value = TtsStatus.READY
        waitUntilMain { vm.state.value.phase == ListenPhase.PLAYING && player.spoken.size == 1 }
        assertEquals("abandon", player.spoken[0])
        assertNull(vm.state.value.degradedMessage)
        assertTrue(vm.state.value.ttsReady)
        waitUntilMain { delay.pendingCount == 1 }
        assertEquals(listOf(2_000L), delay.requestedMillis.toList())

        // 播放中 TTS 变为不可用：取消等待、stop、显示降级提示，不再有残留朗读。
        val stopBefore = player.stopCount
        player.statusFlow.value = TtsStatus.UNAVAILABLE
        waitUntilMain { vm.state.value.phase == ListenPhase.TTS_UNAVAILABLE }
        waitUntilMain { delay.pendingCount == 0 }
        assertTrue(player.stopCount > stopBefore)
        assertTrue(vm.state.value.degradedMessage!!.contains("TTS 不可用"))
        assertFalse(delay.completeNext())
        idleMainLooper()
        assertEquals(1, player.spoken.size)

        // 再次就绪：从当前词恢复自动播放。
        player.statusFlow.value = TtsStatus.READY
        waitUntilMain { vm.state.value.phase == ListenPhase.PLAYING && player.spoken.size == 2 }
        assertEquals("abandon", player.spoken[1])
        waitUntilMain { delay.pendingCount == 1 }
        assertEquals(0, player.releaseCount)
    }

    @Test
    fun ttsInitializing_waitsThenAutoPlaysWhenReady() {
        val player = TestSpeechPlayer(TtsStatus.INITIALIZING)
        val delay = ManualListenDelay()
        val vm = createVm(player = player, delay = delay)
        waitUntilMain { vm.state.value.loadMode == WordListLoadMode.CONTENT && vm.state.value.phase == ListenPhase.TTS_UNAVAILABLE }
        assertTrue(vm.state.value.degradedMessage!!.contains("初始化"))
        assertTrue(player.spoken.isEmpty())
        assertEquals(0, delay.pendingCount)

        player.statusFlow.value = TtsStatus.READY
        waitUntilMain { vm.state.value.phase == ListenPhase.PLAYING && player.spoken.size == 1 }
        assertEquals("abandon", player.spoken[0])
        waitUntilMain { delay.pendingCount == 1 }
    }

    @Test
    fun emptyScope_showsEmpty_andNeverPlays() {
        val player = TestSpeechPlayer(TtsStatus.READY)
        val delay = ManualListenDelay()
        val vm = createVm(scope = WordListScope.Book(3L), player = player, delay = delay)
        waitUntilMain { vm.state.value.loadMode == WordListLoadMode.EMPTY }
        assertEquals(0, vm.state.value.total)
        assertNull(vm.state.value.currentWord)
        assertEquals(ListenPhase.IDLE, vm.state.value.phase)
        vm.onTogglePlayPause()
        idleMainLooper()
        assertTrue(player.spoken.isEmpty())
        assertTrue(delay.requestedMillis.isEmpty())
    }

    @Test
    fun loadError_showsError_thenRetrySucceeds() {
        var fail = true
        val flaky = object : WordRepository by g.words {
            override suspend fun getWordList(query: WordListQuery, limit: Int, offset: Int): List<com.personal.offlinevocab.core.model.WordListItem> {
                if (fail) throw IllegalStateException("boom")
                return g.words.getWordList(query, limit, offset)
            }
        }
        val player = TestSpeechPlayer(TtsStatus.READY)
        val delay = ManualListenDelay()
        val vm = createVm(player = player, delay = delay, repository = flaky)
        waitUntilMain { vm.state.value.loadMode == WordListLoadMode.ERROR }
        assertEquals("boom", vm.state.value.errorMessage)
        assertTrue(player.spoken.isEmpty())
        assertTrue(delay.requestedMillis.isEmpty())

        fail = false
        vm.onRetry()
        waitUntilMain { vm.state.value.loadMode == WordListLoadMode.CONTENT && player.spoken.size == 1 }
        assertNull(vm.state.value.errorMessage)
        waitUntilMain { delay.pendingCount == 1 }
    }

    @Test
    fun onLeaveAndOnCleared_cancelWaitAndStop_withoutReleasingSharedPlayer() {
        val player = TestSpeechPlayer(TtsStatus.READY)
        val delay = ManualListenDelay()
        val vm = createVm(player = player, delay = delay)
        waitUntilMain { player.spoken.size == 1 && delay.pendingCount == 1 }

        // 返回/离开组合：取消等待 + stop，不 release。
        vm.onLeave()
        waitUntilMain { vm.state.value.phase == ListenPhase.PAUSED }
        waitUntilMain { delay.pendingCount == 0 }
        assertTrue(player.stopCount >= 1)
        assertEquals(0, player.releaseCount)
        assertFalse(delay.completeNext())
        idleMainLooper()
        assertEquals(1, player.spoken.size)

        // 继续播放后测试 ViewModel.onCleared()：取消等待 + stop，不 release。
        vm.onTogglePlayPause()
        waitUntilMain { vm.state.value.phase == ListenPhase.PLAYING && player.spoken.size == 2 }
        waitUntilMain { delay.pendingCount == 1 }
        val stopsBeforeClear = player.stopCount
        stores.forEach { it.clear() }
        stores.clear()
        waitUntilMain { player.stopCount > stopsBeforeClear && delay.pendingCount == 0 }
        assertEquals(0, player.releaseCount)
        assertFalse(delay.completeNext())
        idleMainLooper()
        assertEquals(2, player.spoken.size)
    }

    @Test
    fun onPauseFromBackground_pausesOnlyWhilePlaying() {
        val player = TestSpeechPlayer(TtsStatus.READY)
        val delay = ManualListenDelay()
        val vm = createVm(player = player, delay = delay)
        waitUntilMain { player.spoken.size == 1 && delay.pendingCount == 1 }
        vm.onPauseFromBackground()
        waitUntilMain { vm.state.value.phase == ListenPhase.PAUSED }
        waitUntilMain { delay.pendingCount == 0 }
        assertTrue(player.stopCount >= 1)
        assertEquals(0, player.releaseCount)
        // 暂停态再收到后台事件不改变状态。
        vm.onPauseFromBackground()
        idleMainLooper()
        assertEquals(ListenPhase.PAUSED, vm.state.value.phase)
    }
}
