package com.personal.offlinevocab.core.audio

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

private class RecordingSpeechPlayer : SpeechPlayer {
    private val _status = MutableStateFlow(TtsStatus.READY)
    override val status: StateFlow<TtsStatus> = _status
    override var rate: Float = 1.0f
        private set
    val calls = mutableListOf<String>()

    override fun setRate(rate: Float) {
        this.rate = rate
    }

    override fun speak(text: String, interrupt: Boolean): Boolean {
        calls += "speak:$text"
        return true
    }

    override fun stop() {
        calls += "stop"
    }

    override fun release() {
        calls += "release"
        _status.value = TtsStatus.UNAVAILABLE
    }
}

private class FakeLifecycleOwner : LifecycleOwner {
    val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = registry
}

/**
 * SpeechPlayerEffect：退出页面（离开组合）必须 stop 并 release；ON_STOP 时 stop；releaseOnDispose=false 只 stop。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SpeechPlayerLifecycleComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun leavingComposition_stopsAndReleasesPlayerByDefault() {
        val player = RecordingSpeechPlayer()
        var show by mutableStateOf(true)
        composeRule.setContent {
            if (show) {
                SpeechPlayerEffect(player)
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertEquals(emptyList<String>(), player.calls)
            show = false
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertEquals(listOf("stop", "release"), player.calls)
            assertEquals(TtsStatus.UNAVAILABLE, player.status.value)
        }
    }

    @Test
    fun leavingComposition_withReleaseOnDisposeFalse_onlyStops() {
        val player = RecordingSpeechPlayer()
        var show by mutableStateOf(true)
        composeRule.setContent {
            if (show) {
                SpeechPlayerEffect(player, releaseOnDispose = false)
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle { show = false }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertEquals(listOf("stop"), player.calls)
            assertFalse(player.calls.contains("release"))
        }
    }

    @Test
    fun onStop_stopsPlaybackWithoutReleasing() {
        val player = RecordingSpeechPlayer()
        val owner = FakeLifecycleOwner()
        owner.registry.currentState = Lifecycle.State.RESUMED
        composeRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                SpeechPlayerEffect(player, releaseOnDispose = false)
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertEquals(emptyList<String>(), player.calls)
            owner.registry.currentState = Lifecycle.State.CREATED
        }
        composeRule.runOnIdle {
            assertEquals(listOf("stop"), player.calls)
            assertFalse(player.calls.contains("release"))
        }
    }
}
