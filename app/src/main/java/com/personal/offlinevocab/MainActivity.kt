package com.personal.offlinevocab

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.personal.offlinevocab.ui.nav.AppRoot

/**
 * 唯一 Activity（A15 接线）：承载根界面 [AppRoot]（SettingsTheme + LiquidGlassBackground +
 * 底部导航 Scaffold + NavHost）。跨 App 文本查词由独立的 LookupProcessTextActivity 承载。
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as OfflineVocabApp).container
        setContent {
            AppRoot(container = container)
        }
    }

    override fun onDestroy() {
        if (isFinishing) {
            // 离开应用时停止共享 TTS 的残留朗读（不 release，跨 App 查词 Activity 可能仍在同进程使用）。
            (application as? OfflineVocabApp)?.let { app ->
                if (app.isContainerInitialized()) {
                    app.container.speechPlayer.stop()
                }
            }
        }
        super.onDestroy()
    }
}
