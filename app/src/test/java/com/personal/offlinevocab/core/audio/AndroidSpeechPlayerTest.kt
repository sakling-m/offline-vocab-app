package com.personal.offlinevocab.core.audio

import com.personal.offlinevocab.core.model.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

private fun voice(
    name: String,
    language: String = "en",
    country: String = "US",
    requiresNetwork: Boolean = false,
    quality: Int = 400,
): TtsVoiceInfo = TtsVoiceInfo(
    name = name,
    language = language,
    country = country,
    requiresNetwork = requiresNetwork,
    quality = quality,
)

private class FakeEngine(private val callInitSynchronously: Boolean = false) : TtsEngine {
    var onInit: ((Boolean) -> Unit)? = null
    var initCount = 0
    var languageResult = true
    var setVoiceResult = true
    var speakResult = true
    var voicesResult: List<TtsVoiceInfo> = emptyList()
    var throwOnVoices = false
    var throwOnSpeak = false
    var throwOnStop = false
    var throwOnShutdown = false
    var throwOnSetLanguage = false

    val calls = mutableListOf<String>()
    var lastLanguage: Locale? = null
    var lastVoice: TtsVoiceInfo? = null
    var lastRate: Float? = null
    var lastSpeakText: String? = null
    var lastQueueMode: Int? = null

    override fun initialize(onInit: (Boolean) -> Unit) {
        initCount++
        this.onInit = onInit
        if (callInitSynchronously) onInit(true)
    }

    fun completeInit(success: Boolean) {
        onInit?.invoke(success)
    }

    override fun setLanguage(locale: Locale): Boolean {
        calls += "setLanguage"
        if (throwOnSetLanguage) throw IllegalStateException("setLanguage boom")
        lastLanguage = locale
        return languageResult
    }

    override fun voices(): List<TtsVoiceInfo> {
        calls += "voices"
        if (throwOnVoices) throw IllegalStateException("voices boom")
        return voicesResult
    }

    override fun setVoice(voice: TtsVoiceInfo): Boolean {
        calls += "setVoice:${voice.name}"
        lastVoice = voice
        return setVoiceResult
    }

    override fun setSpeechRate(rate: Float): Boolean {
        calls += "setSpeechRate:$rate"
        lastRate = rate
        return true
    }

    override fun speak(text: String, queueMode: Int): Boolean {
        calls += "speak:$text"
        if (throwOnSpeak) throw IllegalStateException("speak boom")
        lastSpeakText = text
        lastQueueMode = queueMode
        return speakResult
    }

    override fun stop() {
        calls += "stop"
        if (throwOnStop) throw IllegalStateException("stop boom")
    }

    override fun shutdown() {
        calls += "shutdown"
        if (throwOnShutdown) throw IllegalStateException("shutdown boom")
    }
}

class AndroidSpeechPlayerTest {

    private var now = 1_000L

    private fun player(engine: FakeEngine, throttleMs: Long = 300L): AndroidSpeechPlayer =
        AndroidSpeechPlayer(engine, nowMs = { now }, throttleMs = throttleMs)

    @Test
    fun newPlayer_isInitializingWithDefaultRate_andSpeakReturnsFalseBeforeReady() {
        val engine = FakeEngine()
        val player = player(engine)

        assertEquals(1, engine.initCount)
        assertEquals(TtsStatus.INITIALIZING, player.status.value)
        assertEquals(1.0f, player.rate, 0f)
        assertFalse(player.speak("apple"))
        assertNull(engine.lastSpeakText)
        assertTrue(engine.calls.none { it.startsWith("speak") })
    }

    @Test
    fun initFailure_becomesUnavailable_andSpeakReturnsFalseWithoutThrowing() {
        val engine = FakeEngine()
        val player = player(engine)

        engine.completeInit(false)

        assertEquals(TtsStatus.UNAVAILABLE, player.status.value)
        assertFalse(player.speak("apple"))
        assertEquals(0, engine.calls.count { it.startsWith("speak") })
        // 不可用时设置语速也不得抛异常或调用引擎
        player.setRate(1.2f)
        assertEquals(1.2f, player.rate, 0f)
        assertTrue(engine.calls.none { it.startsWith("setSpeechRate") })
    }

    @Test
    fun initSuccess_selectsOfflineEnglishVoiceAndBecomesReady() {
        val engine = FakeEngine()
        engine.voicesResult = listOf(
            voice("en-us-online", country = "US", requiresNetwork = true, quality = 500),
            voice("en-gb-offline-hq", country = "GB", requiresNetwork = false, quality = 500),
            voice("en-us-offline", country = "US", requiresNetwork = false, quality = 300),
            voice("zh-cn-offline", language = "zh", country = "CN", requiresNetwork = false, quality = 500),
        )
        val player = player(engine)

        engine.completeInit(true)

        assertEquals(TtsStatus.READY, player.status.value)
        assertEquals(Locale.US, engine.lastLanguage)
        assertEquals("en-us-offline", engine.lastVoice?.name)
        assertEquals(1.0f, engine.lastRate!!, 0f)
        assertTrue(player.speak("apple"))
        assertEquals("apple", engine.lastSpeakText)
    }

    @Test
    fun initSuccess_onlyOnlineEnglishVoice_becomesUnavailable() {
        val engine = FakeEngine()
        engine.voicesResult = listOf(
            voice("en-us-online", country = "US", requiresNetwork = true, quality = 500),
            voice("en-gb-online", country = "GB", requiresNetwork = true, quality = 500),
        )
        val player = player(engine)

        engine.completeInit(true)

        assertEquals(TtsStatus.UNAVAILABLE, player.status.value)
        assertNull(engine.lastVoice)
        assertFalse(player.speak("apple"))
        assertTrue(engine.calls.none { it.startsWith("speak") })
    }

    @Test
    fun initSuccess_noEnglishVoice_becomesUnavailable() {
        val engine = FakeEngine()
        engine.languageResult = false
        engine.voicesResult = listOf(
            voice("zh-cn-offline", language = "zh", country = "CN"),
            voice("ja-jp-offline", language = "ja", country = "JP"),
        )
        val player = player(engine)

        engine.completeInit(true)

        assertEquals(TtsStatus.UNAVAILABLE, player.status.value)
        assertFalse(player.speak("apple"))
    }

    @Test
    fun initSuccess_emptyVoiceList_fallsBackToLanguageAvailability() {
        val readyEngine = FakeEngine()
        readyEngine.languageResult = true
        readyEngine.voicesResult = emptyList()
        val readyPlayer = player(readyEngine)
        readyEngine.completeInit(true)
        assertEquals(TtsStatus.READY, readyPlayer.status.value)
        assertTrue(readyPlayer.speak("apple"))

        val unavailableEngine = FakeEngine()
        unavailableEngine.languageResult = false
        unavailableEngine.voicesResult = emptyList()
        val unavailablePlayer = player(unavailableEngine)
        unavailableEngine.completeInit(true)
        assertEquals(TtsStatus.UNAVAILABLE, unavailablePlayer.status.value)
        assertFalse(unavailablePlayer.speak("apple"))
    }

    @Test
    fun initSuccess_setVoiceFailure_usesLanguageAvailabilityResult() {
        val okEngine = FakeEngine()
        okEngine.languageResult = true
        okEngine.setVoiceResult = false
        okEngine.voicesResult = listOf(voice("en-us-offline"))
        val okPlayer = player(okEngine)
        okEngine.completeInit(true)
        assertEquals(TtsStatus.READY, okPlayer.status.value)

        val failEngine = FakeEngine()
        failEngine.languageResult = false
        failEngine.setVoiceResult = false
        failEngine.voicesResult = listOf(voice("en-us-offline"))
        val failPlayer = player(failEngine)
        failEngine.completeInit(true)
        assertEquals(TtsStatus.UNAVAILABLE, failPlayer.status.value)
        assertFalse(failPlayer.speak("apple"))
    }

    @Test
    fun initSuccess_engineThrows_degradesToUnavailableWithoutCrash() {
        val throwingVoices = FakeEngine().apply { throwOnVoices = true }
        val p1 = player(throwingVoices)
        throwingVoices.completeInit(true)
        assertEquals(TtsStatus.UNAVAILABLE, p1.status.value)

        val throwingLanguage = FakeEngine().apply { throwOnSetLanguage = true }
        val p2 = player(throwingLanguage)
        throwingLanguage.completeInit(true)
        assertEquals(TtsStatus.UNAVAILABLE, p2.status.value)
        assertFalse(p1.speak("apple"))
        assertFalse(p2.speak("apple"))
    }

    @Test
    fun initCallbackFiredSynchronouslyDuringConstruction_stillBecomesReady() {
        val engine = FakeEngine(callInitSynchronously = true)
        engine.voicesResult = listOf(voice("en-us-offline"))

        val player = player(engine)

        assertEquals(TtsStatus.READY, player.status.value)
        assertTrue(player.speak("apple"))
    }

    @Test
    fun speak_usesInterruptQueueMode_trimsText_andRejectsBlank() {
        val engine = FakeEngine()
        engine.voicesResult = listOf(voice("en-us-offline"))
        val player = player(engine)
        engine.completeInit(true)

        assertFalse(player.speak("   "))
        assertFalse(player.speak(""))
        assertTrue(engine.calls.none { it.startsWith("speak") })

        assertTrue(player.speak("  apple "))
        assertEquals("apple", engine.lastSpeakText)
        assertEquals(TtsEngine.QUEUE_FLUSH, engine.lastQueueMode)

        now += 300
        assertTrue(player.speak("banana", interrupt = false))
        assertEquals("banana", engine.lastSpeakText)
        assertEquals(TtsEngine.QUEUE_ADD, engine.lastQueueMode)
    }

    @Test
    fun speak_throttlesWithin300ms_andAllowsAgainAfterWindow() {
        val engine = FakeEngine()
        engine.voicesResult = listOf(voice("en-us-offline"))
        val player = player(engine)
        engine.completeInit(true)

        now = 10_000
        assertTrue(player.speak("apple"))
        now = 10_299
        assertFalse(player.speak("apple"))
        // 300ms 窗口内换词也不重复提交（连点只读一次）
        assertFalse(player.speak("banana"))
        assertEquals(1, engine.calls.count { it.startsWith("speak") })

        now = 10_300
        assertTrue(player.speak("banana"))
        assertEquals(2, engine.calls.count { it.startsWith("speak") })
    }

    @Test
    fun speak_queueModeIsNotThrottled() {
        val engine = FakeEngine()
        engine.voicesResult = listOf(voice("en-us-offline"))
        val player = player(engine)
        engine.completeInit(true)

        now = 20_000
        assertTrue(player.speak("apple", interrupt = false))
        now = 20_050
        assertTrue(player.speak("banana", interrupt = false))
        now = 20_100
        assertTrue(player.speak("cherry", interrupt = false))
        assertEquals(3, engine.calls.count { it.startsWith("speak") })
        assertEquals(TtsEngine.QUEUE_ADD, engine.lastQueueMode)
        // 排队调用之后，打断式朗读仍按上一次提交时间节流
        now = 20_150
        assertFalse(player.speak("apple", interrupt = true))
        now = 20_400
        assertTrue(player.speak("apple", interrupt = true))
        assertEquals(TtsEngine.QUEUE_FLUSH, engine.lastQueueMode)
    }

    @Test
    fun stop_stopsEngine_andClearsThrottleWindow() {
        val engine = FakeEngine()
        engine.voicesResult = listOf(voice("en-us-offline"))
        val player = player(engine)
        engine.completeInit(true)

        assertTrue(player.speak("apple"))
        player.stop()
        assertEquals(1, engine.calls.count { it == "stop" })
        // stop 后同一时刻再次朗读不被节流窗口拦截
        assertTrue(player.speak("apple"))
        assertEquals(2, engine.calls.count { it.startsWith("speak") })
    }

    @Test
    fun speak_engineFailureOrException_returnsFalse_andDoesNotStartThrottle() {
        val engine = FakeEngine()
        engine.voicesResult = listOf(voice("en-us-offline"))
        engine.speakResult = false
        val player = player(engine)
        engine.completeInit(true)

        assertFalse(player.speak("apple"))
        engine.speakResult = true
        // 上次未真正提交，不进入节流窗口
        assertTrue(player.speak("apple"))

        engine.throwOnSpeak = true
        now += 1_000
        assertFalse(player.speak("apple"))
    }

    @Test
    fun setRate_clampsToRange_appliesImmediatelyWhenReady_andDefersUntilReady() {
        val engine = FakeEngine()
        engine.voicesResult = listOf(voice("en-us-offline"))
        val player = player(engine)

        // 初始化前设置：只记录，不调用引擎
        player.setRate(1.3f)
        assertEquals(1.3f, player.rate, 0f)
        assertNull(engine.lastRate)

        engine.completeInit(true)
        assertEquals(1.3f, engine.lastRate!!, 0f)

        player.setRate(2.5f)
        assertEquals(AppSettings.SPEECH_RATE_MAX, player.rate, 0f)
        assertEquals(AppSettings.SPEECH_RATE_MAX, engine.lastRate!!, 0f)

        player.setRate(0.1f)
        assertEquals(AppSettings.SPEECH_RATE_MIN, player.rate, 0f)
        assertEquals(AppSettings.SPEECH_RATE_MIN, engine.lastRate!!, 0f)

        player.setRate(Float.NaN)
        assertEquals(AppSettings.DEFAULTS.speechRate, player.rate, 0f)
    }

    @Test
    fun release_stopsThenShutsDown_isIdempotent_andBlocksFurtherSpeak() {
        val engine = FakeEngine()
        engine.voicesResult = listOf(voice("en-us-offline"))
        val player = player(engine)
        engine.completeInit(true)
        assertTrue(player.speak("apple"))
        engine.calls.clear()

        player.release()

        assertEquals(listOf("stop", "shutdown"), engine.calls)
        assertEquals(TtsStatus.UNAVAILABLE, player.status.value)
        assertFalse(player.speak("apple"))
        assertEquals(0, engine.calls.count { it.startsWith("speak") })

        // 幂等：重复 release / stop / setRate 不再调用引擎
        player.release()
        player.stop()
        player.setRate(1.5f)
        assertEquals(listOf("stop", "shutdown"), engine.calls)
    }

    @Test
    fun release_swallowsEngineExceptions() {
        val engine = FakeEngine()
        engine.voicesResult = listOf(voice("en-us-offline"))
        engine.throwOnStop = true
        engine.throwOnShutdown = true
        val player = player(engine)
        engine.completeInit(true)

        player.release()

        assertEquals(listOf("stop", "shutdown"), engine.calls.filter { it == "stop" || it == "shutdown" })
        assertFalse(player.speak("apple"))
        // 业务方法遇引擎异常不抛出
        val throwStop = FakeEngine().apply { throwOnStop = true }
        val p2 = player(throwStop)
        throwStop.completeInit(true)
        p2.stop()
    }

    @Test
    fun initCallbackAfterRelease_isIgnored() {
        val engine = FakeEngine()
        engine.voicesResult = listOf(voice("en-us-offline"))
        val player = player(engine)

        player.release()
        engine.completeInit(true)

        assertEquals(TtsStatus.UNAVAILABLE, player.status.value)
        assertFalse(player.speak("apple"))
        assertTrue(engine.calls.none { it.startsWith("speak") })
    }

    @Test
    fun selectOfflineEnglishVoice_prefersUsThenQualityThenName() {
        val voices = listOf(
            voice("en-gb-best", country = "GB", quality = 500),
            voice("en-us-low", country = "US", quality = 300),
            voice("en-us-online", country = "US", requiresNetwork = true, quality = 500),
            voice("zh-offline", language = "zh", country = "CN", quality = 500),
        )
        assertEquals("en-us-low", selectOfflineEnglishVoice(voices)?.name)

        val sameRegion = listOf(
            voice("en-us-b", country = "US", quality = 400),
            voice("en-us-a", country = "US", quality = 400),
            voice("en-us-high", country = "US", quality = 500),
        )
        assertEquals("en-us-high", selectOfflineEnglishVoice(sameRegion)?.name)

        val ties = listOf(
            voice("en-us-b", country = "US", quality = 400),
            voice("en-us-a", country = "US", quality = 400),
        )
        assertEquals("en-us-a", selectOfflineEnglishVoice(ties)?.name)
        assertNull(selectOfflineEnglishVoice(listOf(voice("en-online", requiresNetwork = true))))
        assertNull(selectOfflineEnglishVoice(emptyList()))
    }

    @Test
    fun normalizeSpeechRate_clampsAndHandlesNaN() {
        assertEquals(0.5f, normalizeSpeechRate(0.2f), 0f)
        assertEquals(1.0f, normalizeSpeechRate(1.0f), 0f)
        assertEquals(1.5f, normalizeSpeechRate(9f), 0f)
        assertEquals(1.0f, normalizeSpeechRate(Float.NaN), 0f)
    }

    @Test
    fun ttsVoiceInfo_toLocaleAndFlags() {
        assertEquals(Locale.US, voice("v", language = "en", country = "US").toLocale())
        assertEquals(Locale.UK, voice("v", language = "en", country = "GB").toLocale())
        assertEquals("en", voice("v", language = "EN", country = "").toLocale().language)
        assertTrue(voice("v", language = "en").isEnglish)
        assertFalse(voice("v", language = "zh").isEnglish)
        assertTrue(voice("v", requiresNetwork = false).isOffline)
        assertFalse(voice("v", requiresNetwork = true).isOffline)
    }
}
