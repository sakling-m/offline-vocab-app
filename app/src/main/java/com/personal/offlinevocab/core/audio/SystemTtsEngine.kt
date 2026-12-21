package com.personal.offlinevocab.core.audio

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import java.util.Locale

/**
 * [TtsEngine] 的生产实现：封装系统 [TextToSpeech]（蓝图 F11）。
 * 必须在主线程创建（TextToSpeech 初始化回调依赖 Looper）；[AndroidSpeechPlayer] 的生产构造函数保证这一点。
 */
internal class SystemTtsEngine(private val context: Context) : TtsEngine {

    private var tts: TextToSpeech? = null
    private val voicesByName = mutableMapOf<String, Voice>()
    private var utteranceCounter = 0

    override fun initialize(onInit: (Boolean) -> Unit) {
        tts = TextToSpeech(context) { status ->
            onInit(status == TextToSpeech.SUCCESS)
        }
    }

    override fun setLanguage(locale: Locale): Boolean {
        val engine = tts ?: return false
        return engine.setLanguage(locale) >= TextToSpeech.LANG_AVAILABLE
    }

    override fun voices(): List<TtsVoiceInfo> {
        val engine = tts ?: return emptyList()
        val available = engine.voices ?: return emptyList()
        voicesByName.clear()
        val result = ArrayList<TtsVoiceInfo>(available.size)
        for (voice in available) {
            if (voice == null) continue
            voicesByName[voice.name] = voice
            result += TtsVoiceInfo(
                name = voice.name,
                language = voice.locale.language.orEmpty(),
                country = voice.locale.country.orEmpty(),
                requiresNetwork = voice.isNetworkConnectionRequired,
                quality = voice.quality,
            )
        }
        return result
    }

    override fun setVoice(voice: TtsVoiceInfo): Boolean {
        val engine = tts ?: return false
        val target = voicesByName[voice.name]
            ?: engine.voices?.firstOrNull { it?.name == voice.name }
            ?: return false
        return engine.setVoice(target) == TextToSpeech.SUCCESS
    }

    override fun setSpeechRate(rate: Float): Boolean {
        val engine = tts ?: return false
        return engine.setSpeechRate(rate) == TextToSpeech.SUCCESS
    }

    override fun speak(text: String, queueMode: Int): Boolean {
        val engine = tts ?: return false
        val mode = if (queueMode == TtsEngine.QUEUE_ADD) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH
        val utteranceId = "offline-vocab-${utteranceCounter++}"
        return engine.speak(text, mode, null as Bundle?, utteranceId) == TextToSpeech.SUCCESS
    }

    override fun stop() {
        tts?.stop()
    }

    override fun shutdown() {
        val engine = tts ?: return
        tts = null
        voicesByName.clear()
        engine.shutdown()
    }
}
