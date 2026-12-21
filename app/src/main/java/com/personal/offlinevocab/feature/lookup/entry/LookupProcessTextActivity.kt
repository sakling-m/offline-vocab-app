package com.personal.offlinevocab.feature.lookup.entry

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.personal.offlinevocab.ui.components.LiquidGlassBackground
import com.personal.offlinevocab.ui.theme.SettingsTheme

/**
 * A11c 跨 App 文本处理入口 Activity（在 AndroidManifest.xml 中声明 exported：
 * `android.intent.action.PROCESS_TEXT` + `text/plain`）。
 *
 * 其他 App 选中文字后点系统菜单「查词」→ 系统把选中文字放入 `Intent.EXTRA_PROCESS_TEXT` 启动本页：
 * 合法单词自动进入 A11b 查词页查询；空文本/超长/非单词展示稳定提示。
 * 不申请任何权限、不联网、不读写剪贴板。
 */
class LookupProcessTextActivity : ComponentActivity() {
    private var dependencies: LookupEntryDependencies? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val deps = LookupEntryDependencies.create(application)
        dependencies = deps
        val request = LookupProcessTextParser.parseIntent(intent)
        setContent {
            SettingsTheme(repository = deps.settingsRepository) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    LookupProcessTextScreen(
                        request = request,
                        dependencies = deps,
                        onClose = { finish() },
                    )
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        dependencies?.speechPlayer?.stop()
    }

    override fun onDestroy() {
        val deps = dependencies
        deps?.speechPlayer?.stop()
        // A15 接线后 speechPlayer 来自 AppContainer 进程级单例：只 stop 不 release，
        // 仅非共享实例（测试/独立构造）才在销毁时 release。
        if (deps != null && !deps.sharedSpeechPlayer) {
            deps.speechPlayer.release()
        }
        dependencies = null
        super.onDestroy()
    }
}
