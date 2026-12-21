package com.personal.offlinevocab.core.audio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * 页面级语音生命周期托管（A08/A09/A10/A13 复用）：
 * - 页面进入 ON_STOP（切后台/被覆盖）时调用 [SpeechPlayer.stop]，避免退出后残留朗读；
 * - 离开组合（页面销毁/退出）时先 `stop()`，`releaseOnDispose = true`（默认）时再 `release()` 释放 TTS 引擎。
 *
 * 用法：
 * - 页面自建/独占的 [SpeechPlayer] 实例：使用默认 `releaseOnDispose = true`；
 * - 若多个页面复用同一个单例（AppContainer 持有），传 `releaseOnDispose = false`（只 stop 不 release，避免其他页面拿到已释放实例）。
 */
@Composable
fun SpeechPlayerEffect(
    player: SpeechPlayer,
    releaseOnDispose: Boolean = true,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val releaseOnDisposeState = rememberUpdatedState(releaseOnDispose)
    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                player.stop()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            player.stop()
            if (releaseOnDisposeState.value) {
                player.release()
            }
        }
    }
}
