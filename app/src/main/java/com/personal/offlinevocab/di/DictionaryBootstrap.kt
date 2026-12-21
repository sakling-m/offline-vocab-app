package com.personal.offlinevocab.di

import com.personal.offlinevocab.core.importer.DictImportOutcome
import com.personal.offlinevocab.core.importer.DictImportProgress
import com.personal.offlinevocab.core.importer.DictImporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 首启词典导入状态（A15 接线；A04 [DictImporter] 的 UI 门卫）。
 *
 * 冷启动时在后台线程执行 `DictImporter.importIfNeeded`，页面（首页/词书等）只在
 * [DictionaryBootstrapState.Ready] 后进入 NavHost，避免词库尚未导入时被误判为空数据。
 */
sealed interface DictionaryBootstrapState {
    /** 正在准备/导入词库（progress 为 null 表示尚未收到首个分页进度）。 */
    data class Preparing(val progress: DictImportProgress? = null) : DictionaryBootstrapState

    /** 词库已就绪（本次新导入完成或此前已导入）。 */
    data object Ready : DictionaryBootstrapState

    /** 导入失败：词典区已由 DictImporter 回滚为空，可安全重试。 */
    data class Failed(val message: String) : DictionaryBootstrapState
}

/**
 * 首启词典导入协程宿主（进程级单例，由 [AppContainer] 创建）。
 *
 * - [create]：立即在 `Dispatchers.IO` 上执行导入（不阻塞主线程）；失败后可通过 [retry] 重试
 *   （[DictImporter.importIfNeeded] 幂等，失败时已回滚，重试会从头导入）；
 * - [ready]：测试/已就绪场景直接返回 [DictionaryBootstrapState.Ready]（不触碰数据库）；
 * - [close]：取消后台协程（可重复调用）。
 */
class DictionaryBootstrap private constructor(
    private val importer: DictImporter?,
    private val onImported: suspend () -> Unit,
    private val scope: CoroutineScope?,
    initialState: DictionaryBootstrapState,
) {
    private val _state = MutableStateFlow(initialState)
    val state: StateFlow<DictionaryBootstrapState> = _state.asStateFlow()

    private var job: Job? = null
    @Volatile
    private var closed = false

    /** 导入失败后重试（正在进行中或已关闭时忽略）。 */
    fun retry() {
        val imp = importer ?: return
        val sc = scope ?: return
        if (closed || job?.isActive == true) return
        _state.value = DictionaryBootstrapState.Preparing()
        job = sc.launch { runImport(imp) }
    }

    private suspend fun runImport(imp: DictImporter) {
        try {
            val outcome = imp.importIfNeeded { progress ->
                if (!closed) _state.value = DictionaryBootstrapState.Preparing(progress)
            }
            when (outcome) {
                is DictImportOutcome.AlreadyImported, is DictImportOutcome.Imported -> {
                    try {
                        onImported()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // 首启附加动作（onboarding_done / 生词本系统书）失败不阻断进入首页。
                    }
                    if (!closed) _state.value = DictionaryBootstrapState.Ready
                }
                is DictImportOutcome.Failed -> {
                    if (!closed) _state.value = DictionaryBootstrapState.Failed(outcome.message)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (!closed) _state.value = DictionaryBootstrapState.Failed(t.message ?: t.javaClass.simpleName)
        }
    }

    /** 取消后台导入协程（可重复调用）；不关闭 Room 数据库。 */
    fun close() {
        closed = true
        scope?.cancel()
    }

    companion object {
        /** 生产入口：启动后台首启导入（必须从任意线程调用均可，导入本身在 Dispatchers.IO 执行）。 */
        fun create(
            importer: DictImporter,
            onImported: suspend () -> Unit = {},
        ): DictionaryBootstrap {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val bootstrap = DictionaryBootstrap(
                importer = importer,
                onImported = onImported,
                scope = scope,
                initialState = DictionaryBootstrapState.Preparing(),
            )
            bootstrap.job = scope.launch { bootstrap.runImport(importer) }
            return bootstrap
        }

        /** 直接就绪（集成测试注入内存库/已备好数据时使用，不启动导入）。 */
        fun ready(): DictionaryBootstrap = DictionaryBootstrap(
            importer = null,
            onImported = {},
            scope = null,
            initialState = DictionaryBootstrapState.Ready,
        )
    }
}
