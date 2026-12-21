package com.personal.offlinevocab.core.audio

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowTextToSpeech
import java.util.Locale

/**
 * 真实 [AndroidSpeechPlayer] + 系统 TextToSpeech 构造路径（Robolectric ShadowTextToSpeech）：
 * 验证初始化回调、离线英文语音挑选、朗读队列、停止与释放确实作用到系统 TTS API。
 */
@RunWith(RobolectricTestRunner::class)
class AndroidSpeechPlayerRobolectricTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        ShadowTextToSpeech.reset()
    }

    @After
    fun tearDown() {
        ShadowTextToSpeech.reset()
    }

    private fun voice(
        name: String,
        locale: Locale = Locale.US,
        requiresNetwork: Boolean = false,
        quality: Int = 400,
    ): Voice = Voice(name, locale, quality, 200, requiresNetwork, emptySet())

    private fun createPlayerAndBind(success: Boolean): Pair<AndroidSpeechPlayer, ShadowTextToSpeech> {
        val player = AndroidSpeechPlayer(context)
        val tts = ShadowTextToSpeech.getLastTextToSpeechInstance()
        assertNotNull("TextToSpeech 实例应由生产构造创建", tts)
        val shadow = Shadows.shadowOf(tts)
        assertEquals(TtsStatus.INITIALIZING, player.status.value)
        val listener = shadow.onInitListener
        assertNotNull("应注册 OnInitListener", listener)
        listener.onInit(if (success) TextToSpeech.SUCCESS else TextToSpeech.ERROR)
        return player to shadow
    }

    @Test
    fun initSuccess_withOfflineEnglishVoice_becomesReady_selectsVoice_andSpeaks() {
        ShadowTextToSpeech.addVoice(voice("en-us-online", requiresNetwork = true, quality = 500))
        ShadowTextToSpeech.addVoice(voice("en-us-offline", requiresNetwork = false, quality = 400))

        val (player, shadow) = createPlayerAndBind(success = true)

        assertEquals(TtsStatus.READY, player.status.value)
        assertEquals(Locale.US, shadow.currentLanguage)
        assertEquals("en-us-offline", shadow.currentVoice?.name)
        assertTrue(player.speak("apple"))
        assertEquals("apple", shadow.lastSpokenText)
        assertEquals(TextToSpeech.QUEUE_FLUSH, shadow.queueMode)
        assertFalse(shadow.isShutdown)
        player.release()
    }

    @Test
    fun initSuccess_onlyOnlineEnglishVoice_becomesUnavailable_andSpeakFailsGracefully() {
        ShadowTextToSpeech.addVoice(voice("en-us-online", requiresNetwork = true, quality = 500))
        ShadowTextToSpeech.addLanguageAvailability(Locale.US)

        val (player, shadow) = createPlayerAndBind(success = true)

        assertEquals(TtsStatus.UNAVAILABLE, player.status.value)
        assertFalse(player.speak("apple"))
        assertEquals(null, shadow.lastSpokenText)
        player.release()
    }

    @Test
    fun initSuccess_emptyVoicesWithoutEnglish_fallsBackToSetLanguageResult() {
        // Shadow 默认没有任何可用语言 → setLanguage(US) 失败 → UNAVAILABLE
        val (unavailable, _) = createPlayerAndBind(success = true)
        assertEquals(TtsStatus.UNAVAILABLE, unavailable.status.value)
        assertFalse(unavailable.speak("apple"))
        unavailable.release()

        ShadowTextToSpeech.reset()
        ShadowTextToSpeech.addLanguageAvailability(Locale.US)
        val (ready, shadow) = createPlayerAndBind(success = true)
        assertEquals(TtsStatus.READY, ready.status.value)
        assertTrue(ready.speak("banana"))
        assertEquals("banana", shadow.lastSpokenText)
        ready.release()
    }

    @Test
    fun initError_becomesUnavailable_andSpeakReturnsFalseWithoutThrowing() {
        val (player, shadow) = createPlayerAndBind(success = false)

        assertEquals(TtsStatus.UNAVAILABLE, player.status.value)
        assertFalse(player.speak("apple"))
        assertEquals(null, shadow.lastSpokenText)
        player.release()
    }

    @Test
    fun stopAndRelease_reachSystemTts_andReleaseIsIdempotent() {
        ShadowTextToSpeech.addVoice(voice("en-us-offline"))
        val (player, shadow) = createPlayerAndBind(success = true)

        player.setRate(1.5f)
        assertTrue(player.speak("apple"))
        player.stop()
        assertTrue(shadow.isStopped)

        player.release()
        assertTrue(shadow.isShutdown)
        assertEquals(TtsStatus.UNAVAILABLE, player.status.value)
        assertFalse(player.speak("apple"))

        // 再次释放不抛异常
        player.release()
        assertTrue(shadow.isShutdown)
    }
}
