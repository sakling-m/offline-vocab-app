package com.personal.offlinevocab.core.audio

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * [SpeechPlayer] 的系统 TTS 实现（A06，蓝图 F11）。
 *
 * 行为口径：
 * - 初始化中 status = [TtsStatus.INITIALIZING]；初始化成功后 `setLanguage(Locale.US)` 并挑选离线英文语音
 *   （locale.language == "en" 且不需要网络）；找不到离线英文语音（含“只有需联网英文语音”）或初始化失败 →
 *   [TtsStatus.UNAVAILABLE]，此后 [speak] 恒返回 false 且不抛异常（调用方据此降级）。
 * - 引擎不返回语音列表（部分旧引擎）时，若 `setLanguage(Locale.US)` 成功则视为 [TtsStatus.READY]。
 * - [speak] 连点节流：`interrupt = true`（QUEUE_FLUSH）时 [throttleMs]（默认 300ms）内连续调用只提交一次；
 *   `interrupt = false`（QUEUE_ADD）用于听音模式连续排队，不受节流限制；文本为空、未就绪、已释放、被节流或引擎提交失败都返回 false。
 * - [setRate] 夹取到 0.5–1.5；初始化完成后自动套用当前语速。
 * - [stop] 停止朗读并清除节流窗口；[release] 先 stop 再 shutdown 引擎，可重复调用；释放后 [speak] 恒返回 false，
 *   [status] 变为 [TtsStatus.UNAVAILABLE]。
 *
 * 线程：生产构造函数 `AndroidSpeechPlayer(context)` 必须在主线程调用（TextToSpeech 回调依赖主 Looper）。
 * 页面生命周期托管见 [SpeechPlayerEffect]。
 */
class AndroidSpeechPlayer internal constructor(
    private val engine: TtsEngine,
    private val nowMs: () -> Long,
    private val throttleMs: Long = DEFAULT_THROTTLE_MS,
) : SpeechPlayer {

    /** 生产构造函数；必须在主线程调用。 */
    constructor(context: Context) : this(
        engine = SystemTtsEngine(context.applicationContext),
        nowMs = { SystemClock.elapsedRealtime() },
    )

    private val _status = MutableStateFlow(TtsStatus.INITIALIZING)
    override val status: StateFlow<TtsStatus> = _status.asStateFlow()

    @Volatile
    private var currentRate: Float = 1.0f
    override val rate: Float get() = currentRate

    private var released = false
    private var lastSpeakAtMs: Long? = null

    init {
        engine.initialize { success -> handleInit(success) }
    }

    private fun handleInit(success: Boolean) {
        if (released) return
        if (!success) {
            _status.value = TtsStatus.UNAVAILABLE
            return
        }
        val ready = try {
            val languageAvailable = engine.setLanguage(Locale.US)
            val voices = engine.voices()
            val offlineVoice = selectOfflineEnglishVoice(voices)
            when {
                offlineVoice != null -> if (engine.setVoice(offlineVoice)) true else languageAvailable
                // 有英文语音但全部需要联网：核心功能离线可用，按不可用降级（A01 TtsStatus 无 ONLINE_ONLY 状态）。
                voices.any { it.isEnglish } -> false
                else -> languageAvailable
            }
        } catch (_: Throwable) {
            false
        }

        if (ready) {
            ignoreFailure { engine.setSpeechRate(currentRate) }
        }
        _status.value = if (ready) TtsStatus.READY else TtsStatus.UNAVAILABLE
    }

    override fun setRate(rate: Float) {
        val clamped = normalizeSpeechRate(rate)
        currentRate = clamped
        if (released || _status.value != TtsStatus.READY) return
        ignoreFailure { engine.setSpeechRate(clamped) }
    }

    override fun speak(text: String, interrupt: Boolean): Boolean {
        if (released || _status.value != TtsStatus.READY) return false
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false

        val now = nowMs()
        if (interrupt) {
            val previous = lastSpeakAtMs
            if (previous != null) {
                val elapsed = now - previous
                if (elapsed in 0 until throttleMs) return false
            }
        }

        val queueMode = if (interrupt) TtsEngine.QUEUE_FLUSH else TtsEngine.QUEUE_ADD
        val submitted = try {
            engine.speak(trimmed, queueMode)
        } catch (_: Throwable) {
            false
        }
        if (submitted) {
            lastSpeakAtMs = now
        }
        return submitted
    }

    override fun stop() {
        if (released) return
        lastSpeakAtMs = null
        ignoreFailure { engine.stop() }
    }

    override fun release() {
        if (released) return
        released = true
        lastSpeakAtMs = null
        // 页面退出时先停止朗读，再释放引擎；任何一步异常都不得抛给调用方。
        ignoreFailure { engine.stop() }
        ignoreFailure { engine.shutdown() }
        _status.value = TtsStatus.UNAVAILABLE
    }

    private inline fun ignoreFailure(block: () -> Unit) {
        try {
            block()
        } catch (_: Throwable) {
            // 降级：TTS 引擎异常不得影响页面
        }
    }

    companion object {
        /** 连点节流窗口（蓝图 F11：连点 300ms 内只读一次）。 */
        const val DEFAULT_THROTTLE_MS = 300L
    }
}
