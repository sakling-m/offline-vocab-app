package com.personal.offlinevocab.feature.learn.ui

import android.content.Context
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.room.Room
import com.personal.offlinevocab.core.audio.SpeechPlayer
import com.personal.offlinevocab.core.audio.TtsStatus
import com.personal.offlinevocab.core.database.AppDatabase
import com.personal.offlinevocab.core.database.BookEntity
import com.personal.offlinevocab.core.database.BookWordEntity
import com.personal.offlinevocab.core.database.WordEntity
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.NotebookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.impl.BookRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.NotebookRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.SettingsRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.StudyRepositoryImpl
import com.personal.offlinevocab.core.scheduler.FsrsScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import java.time.ZoneId

internal const val LEARN_UI_T0 = 1797732000000L // 2026-12-20 10:00:00 +08:00

internal class LearnUiFakeClock(
    var current: Long = LEARN_UI_T0,
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai"),
) : AppClock {
    override fun now(): Long = current
    override fun zoneId(): ZoneId = zone
}

/** SpeechPlayer 测试替身：记录朗读/语速/停止/释放调用；status 可随时切换。 */
internal class FakeSpeechPlayer(initialStatus: TtsStatus = TtsStatus.READY) : SpeechPlayer {
    val statusFlow = MutableStateFlow(initialStatus)
    override val status: StateFlow<TtsStatus> = statusFlow

    private var currentRate: Float = 1.0f
    override val rate: Float get() = currentRate

    val rateHistory = mutableListOf<Float>()
    val spoken = mutableListOf<String>()
    val spokeWithInterrupt = mutableListOf<Boolean>()
    var stopCount = 0
    var releaseCount = 0

    override fun setRate(rate: Float) {
        currentRate = rate
        rateHistory += rate
    }

    override fun speak(text: String, interrupt: Boolean): Boolean {
        if (statusFlow.value != TtsStatus.READY) return false
        if (text.isBlank()) return false
        spoken += text
        spokeWithInterrupt += interrupt
        return true
    }

    override fun stop() {
        stopCount++
    }

    override fun release() {
        releaseCount++
        statusFlow.value = TtsStatus.UNAVAILABLE
    }
}

/** A08 学习页测试图：内存 Room + A04 真实 RepositoryImpl + A05 真实 FsrsScheduler。 */
internal class LearnUiGraph(context: Context) {
    val clock = LearnUiFakeClock()
    val db: AppDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    val scheduler = FsrsScheduler(clock.zoneId())
    val settings: SettingsRepository = SettingsRepositoryImpl(db.settingDao())
    val books: BookRepository = BookRepositoryImpl(
        db, db.bookDao(), db.studyDao(), db.wordDao(), db.notebookDao(), settings, clock,
    )
    val study: StudyRepository = StudyRepositoryImpl(
        db, db.studyDao(), db.reviewLogDao(), db.dailyStatDao(), db.bookDao(), db.metaDao(),
        settings, books, scheduler, clock,
    )
    val notebook: NotebookRepository = NotebookRepositoryImpl(
        db, db.notebookDao(), db.noteDao(), db.wordDao(), db.studyDao(), db.bookDao(), db.reviewLogDao(), clock,
    )

    fun close() = db.close()
}

/** 6 词词书（id=1「四级」，position 1..6）。 */
internal data class KnownWord(val id: Long, val spelling: String, val translationLine: String)

internal val KNOWN_WORDS: List<KnownWord> = listOf(
    KnownWord(1, "apple", "n. 苹果"),
    KnownWord(2, "apply", "v. 申请"),
    KnownWord(3, "banana", "n. 香蕉"),
    KnownWord(4, "cat", "n. 猫"),
    KnownWord(5, "dog", "n. 狗"),
    KnownWord(6, "egg", "n. 鸡蛋"),
)

internal fun seedLearnUiGraph(g: LearnUiGraph) {
    runBlocking {
        g.db.wordDao().insertWords(
            listOf(
                WordEntity(1, "apple", "apple", phonetic = "ˈæpl", translation = "n. 苹果", pos = "n:60"),
                WordEntity(2, "apply", "apply", phonetic = "əˈplaɪ", translation = "v. 申请", pos = "v:50"),
                WordEntity(3, "banana", "banana", phonetic = "bəˈnɑːnə", translation = "n. 香蕉", pos = "n:55"),
                WordEntity(4, "cat", "cat", phonetic = "kæt", translation = "n. 猫", pos = "n:40"),
                WordEntity(5, "dog", "dog", phonetic = "dɒɡ", translation = "n. 狗", pos = "n:45"),
                WordEntity(6, "egg", "egg", phonetic = "eɡ", translation = "n. 鸡蛋", pos = "n:30"),
            )
        )
        g.db.bookDao().insertBooks(
            listOf(
                BookEntity(1, "cet4", "四级", 6, false, "ecdict", null),
                BookEntity(3, "single", "单词书", 1, false, "ecdict", null),
            )
        )
        g.db.bookDao().insertBookWords(
            (1..6).map { BookWordEntity(1, it.toLong(), it) } +
                BookWordEntity(3, 1, 1) // 单词书只有 apple
        )
    }
}

internal fun ComposeContentTestRule.waitForTag(tag: String, timeoutMillis: Long = 10_000) {
    waitUntil(timeoutMillis) { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
}

internal fun ComposeContentTestRule.waitForText(
    text: String,
    substring: Boolean = false,
    timeoutMillis: Long = 10_000,
) {
    waitUntil(timeoutMillis) {
        onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()
    }
}

/** 等待 Room/ViewModel 协程结果写回：每轮先 waitForIdle 驱动主线程 Looper 与 Compose。 */
internal fun ComposeContentTestRule.waitUntilIdle(
    timeoutMillis: Long = 10_000,
    condition: () -> Boolean,
) {
    waitUntil(timeoutMillis) {
        waitForIdle()
        condition()
    }
}

internal fun ComposeContentTestRule.existsTag(tag: String): Boolean =
    onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

internal fun ComposeContentTestRule.existsText(text: String, substring: Boolean = false): Boolean =
    onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()
