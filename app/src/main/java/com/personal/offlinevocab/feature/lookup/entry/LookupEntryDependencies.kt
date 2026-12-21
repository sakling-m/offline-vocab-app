package com.personal.offlinevocab.feature.lookup.entry

import android.app.Application
import com.personal.offlinevocab.OfflineVocabApp
import com.personal.offlinevocab.core.audio.SpeechPlayer
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.LookupRepository
import com.personal.offlinevocab.core.repository.NotebookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.feature.lookup.online.OnlineLookupDependencies

/**
 * A11c 跨 App 独立查词 Activity 的依赖集合。
 *
 * A15 统一接线后，[create] 直接复用 [AppContainer] 中的进程级共享单例
 * （同一 Room 库、同一 [AppClock]、同一仓库实例、同一共享 [SpeechPlayer]、同一在线查词依赖），
 * 不再新建 Room/TTS 实例。
 *
 * [sharedSpeechPlayer] = true 表示 [speechPlayer] 属于进程级共享单例：
 * 页面/Activity 销毁时只能 `stop()`，禁止 `release()`（否则主 App 其他页面会拿到已释放实例）。
 */
class LookupEntryDependencies(
    val clock: AppClock,
    val settingsRepository: SettingsRepository,
    val bookRepository: BookRepository,
    val studyRepository: StudyRepository,
    val wordRepository: WordRepository,
    val notebookRepository: NotebookRepository,
    val lookupRepository: LookupRepository,
    val speechPlayer: SpeechPlayer,
    val onlineLookupDependencies: OnlineLookupDependencies? = null,
    val sharedSpeechPlayer: Boolean = false,
) {
    companion object {
        /** 必须在主线程调用（首次访问时创建 AppContainer，其中 AndroidSpeechPlayer 要求主线程）。 */
        fun create(application: Application): LookupEntryDependencies {
            val container = (application as OfflineVocabApp).container
            return LookupEntryDependencies(
                clock = container.clock,
                settingsRepository = container.settingsRepository,
                bookRepository = container.bookRepository,
                studyRepository = container.studyRepository,
                wordRepository = container.wordRepository,
                notebookRepository = container.notebookRepository,
                lookupRepository = container.lookupRepository,
                speechPlayer = container.speechPlayer,
                onlineLookupDependencies = container.onlineLookupDependencies,
                sharedSpeechPlayer = true,
            )
        }
    }
}
