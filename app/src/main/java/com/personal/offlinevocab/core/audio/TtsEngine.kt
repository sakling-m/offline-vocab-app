package com.personal.offlinevocab.core.audio

import com.personal.offlinevocab.core.model.AppSettings
import java.util.Locale

/**
 * 语音描述（纯 Kotlin，不依赖 Android framework 的 Voice，便于 JVM 单测）。
 * language 为 ISO 639-1 小写代码（如 "en"），country 为 ISO 3166-1 大写代码（如 "US"，未知为空串）。
 */
internal data class TtsVoiceInfo(
    val name: String,
    val language: String,
    val country: String,
    val requiresNetwork: Boolean,
    val quality: Int,
) {
    val isEnglish: Boolean get() = language.equals("en", ignoreCase = true)
    val isOffline: Boolean get() = !requiresNetwork

    fun toLocale(): Locale {
        val tag = if (country.isBlank()) {
            language.lowercase()
        } else {
            "${language.lowercase()}-${country.uppercase()}"
        }
        return Locale.forLanguageTag(tag)
    }
}

/**
 * 系统 TTS 引擎适配层（生产实现 SystemTtsEngine；测试注入 Fake）。
 * 所有方法都可能抛异常（例如引擎绑定失败），由 [AndroidSpeechPlayer] 统一捕获，保证不向调用方抛出。
 */
internal interface TtsEngine {
    /** 开始异步初始化；完成后回调 onInit(true=成功)。回调可能同步也可能异步到达。 */
    fun initialize(onInit: (success: Boolean) -> Unit)

    /** 设置语言；>= LANG_AVAILABLE 视为可用。 */
    fun setLanguage(locale: Locale): Boolean

    /** 当前引擎可用的语音列表（可能为空）。 */
    fun voices(): List<TtsVoiceInfo>

    fun setVoice(voice: TtsVoiceInfo): Boolean

    fun setSpeechRate(rate: Float): Boolean

    /** @param queueMode [QUEUE_FLUSH] 或 [QUEUE_ADD]；返回 true 表示已提交。 */
    fun speak(text: String, queueMode: Int): Boolean

    fun stop()

    fun shutdown()

    companion object {
        const val QUEUE_FLUSH = 0
        const val QUEUE_ADD = 1
    }
}

/** 语速夹取到 0.5–1.5；NaN 回退默认 1.0。 */
internal fun normalizeSpeechRate(rate: Float): Float =
    if (rate.isNaN()) {
        AppSettings.DEFAULTS.speechRate
    } else {
        rate.coerceIn(AppSettings.SPEECH_RATE_MIN, AppSettings.SPEECH_RATE_MAX)
    }

/**
 * 从可用语音中挑选离线英文语音（蓝图 F11）：只接受 `language == "en"` 且 `requiresNetwork == false`。
 * 优先级：美式（country == "US"）> 音质高 > name 字典序（保证结果确定）；没有离线英文语音返回 null。
 */
internal fun selectOfflineEnglishVoice(voices: List<TtsVoiceInfo>): TtsVoiceInfo? =
    voices
        .asSequence()
        .filter { it.isEnglish && it.isOffline }
        .sortedWith(
            compareByDescending<TtsVoiceInfo> { it.country.equals("US", ignoreCase = true) }
                .thenByDescending { it.quality }
                .thenBy { it.name },
        )
        .firstOrNull()
