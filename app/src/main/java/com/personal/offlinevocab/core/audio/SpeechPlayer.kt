package com.personal.offlinevocab.core.audio

import kotlinx.coroutines.flow.StateFlow

/** 系统 TTS 初始化/可用状态。INITIALIZING：初始化中；READY：可朗读；UNAVAILABLE：不可用（需降级）。 */
enum class TtsStatus {
    INITIALIZING,
    READY,
    UNAVAILABLE,
}

/**
 * 发音播放器接口（A06 用系统 TTS 实现；A08/A09/A10/A13 消费）。
 * 不可用时 speak 返回 false 且不抛异常；界面据此自动隐藏发音入口并把 LISTEN_CHOICE 降级为 SPELL_HINT。
 * 退出页面/应用时必须调用 stop()；release() 后实例不可再用。
 */
interface SpeechPlayer {
    /** 当前初始化/可用状态。 */
    val status: StateFlow<TtsStatus>

    /** 当前语速（0.5f–1.5f）。 */
    val rate: Float

    /** 设置语速，夹取到 0.5f–1.5f。 */
    fun setRate(rate: Float)

    /**
     * 朗读文本（英文单词/例句）。interrupt=true 时打断当前朗读并立即开始。
     * 返回 true 表示已提交给 TTS；未就绪/不可用/空文本返回 false。
     */
    fun speak(text: String, interrupt: Boolean = true): Boolean

    /** 停止当前朗读（保留已排队内容可选；实现应停止全部）。 */
    fun stop()

    /** 释放 TTS 引擎等资源（页面/应用销毁时调用）。 */
    fun release()
}
