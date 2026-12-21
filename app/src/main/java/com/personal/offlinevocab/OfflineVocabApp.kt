package com.personal.offlinevocab

import android.app.Application
import com.personal.offlinevocab.di.AppContainer

/**
 * 应用入口（A15 接线）：
 * - [container] 惰性创建（首次在 MainActivity / 跨 App 查词 Activity 访问时，即主线程上构造）；
 * - 惰性创建可避免纯 Robolectric 单元测试因系统自动实例化 Application 而无故触发
 *   Room 文件库、TTS 初始化与首启词典导入；生产环境首次访问即完成同样的装配。
 */
class OfflineVocabApp : Application() {
    private val containerDelegate = lazy { AppContainer(this) }

    val container: AppContainer by containerDelegate

    /** 容器是否已创建（不触发惰性初始化）。 */
    fun isContainerInitialized(): Boolean = containerDelegate.isInitialized()

    override fun onTerminate() {
        if (containerDelegate.isInitialized()) {
            container.release()
        }
        super.onTerminate()
    }
}
