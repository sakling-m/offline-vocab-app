package com.personal.offlinevocab.feature.word.ui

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
import com.personal.offlinevocab.core.database.WordFormEntity
import com.personal.offlinevocab.core.database.WordRootEntity
import com.personal.offlinevocab.core.database.WordRootRelEntity
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.NotebookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.core.repository.impl.BookRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.NotebookRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.SettingsRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.StudyRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.WordRepositoryImpl
import com.personal.offlinevocab.core.scheduler.FsrsScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import java.time.ZoneId

internal const val WORD_UI_T0 = 1797732000000L // 2026-12-20 10:00:00 +08:00
internal const val WORD_UI_DAY_MS = 86_400_000L
internal const val WORD_UI_HOUR_MS = 3_600_000L

internal class WordUiFakeClock(
    var current: Long = WORD_UI_T0,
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

internal val WORD_UI_SPELLINGS: List<Pair<Long, String>> = listOf(
    1L to "abandon",
    2L to "abandoned",
    3L to "apple",
    4L to "apply",
    5L to "banana",
    6L to "cat",
    7L to "dog",
    8L to "egg",
    9L to "fish",
)

/** A10 页面测试图：内存 Room + A04 真实 RepositoryImpl + A05 真实 FsrsScheduler。 */
internal class WordUiGraph(context: Context) {
    val clock = WordUiFakeClock(WORD_UI_T0)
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
    val words: WordRepository = WordRepositoryImpl(
        db.wordDao(), db.bookDao(), db.studyDao(), db.notebookDao(), db.noteDao(), db.reviewLogDao(), clock,
    )
    val notebook: NotebookRepository = NotebookRepositoryImpl(
        db, db.notebookDao(), db.noteDao(), db.wordDao(), db.studyDao(), db.bookDao(), db.reviewLogDao(), clock,
    )

    fun close() = db.close()
}

/**
 * 种子：9 个词（ids 1..9），abandon 带音标/英文释义/多行中文释义/3 个词形/词根 ab- 与同根词 abandoned；
 * abandoned 带原型词（其 word_form.form=abandoned 指向 abandon）；cet4 4 词、zk 7 词；生词本系统书暂不存在。
 */
internal fun seedWordUiGraph(g: WordUiGraph) {
    runBlocking {
        g.db.wordDao().insertWords(
            listOf(
                WordEntity(
                    id = 1, spelling = "abandon", sw = "abandon", phonetic = "əˈbændən",
                    definition = "to leave someone or something behind",
                    translation = "v. 放弃；抛弃\nn. 放任", pos = "v:100", tag = "cet4 zk",
                ),
                WordEntity(
                    id = 2, spelling = "abandoned", sw = "abandoned", phonetic = "əˈbændənd",
                    definition = "left empty or no longer cared for",
                    translation = "a. 被抛弃的；废弃的", pos = "a:80", tag = "cet4",
                ),
                WordEntity(
                    id = 3, spelling = "apple", sw = "apple", phonetic = "ˈæpl",
                    definition = "a round fruit with red or green skin",
                    translation = "n. 苹果", pos = "n:100", tag = "zk",
                ),
                WordEntity(
                    id = 4, spelling = "apply", sw = "apply", phonetic = "əˈplaɪ",
                    definition = "make a formal request",
                    translation = "v. 申请；应用", pos = "v:90", tag = "cet4",
                ),
                WordEntity(
                    id = 5, spelling = "banana", sw = "banana", phonetic = "bəˈnɑːnə",
                    definition = "a long curved yellow fruit",
                    translation = "n. 香蕉", pos = "n:100", tag = "cet4 zk",
                ),
                WordEntity(
                    id = 6, spelling = "cat", sw = "cat", phonetic = "kæt",
                    definition = "a small furry animal",
                    translation = "n. 猫", pos = "n:100", tag = "zk",
                ),
                WordEntity(
                    id = 7, spelling = "dog", sw = "dog", phonetic = "dɒɡ",
                    definition = "a loyal animal",
                    translation = "n. 狗", pos = "n:100", tag = "zk",
                ),
                WordEntity(
                    id = 8, spelling = "egg", sw = "egg", phonetic = "eɡ",
                    definition = "an oval food laid by birds",
                    translation = "n. 鸡蛋", pos = "n:100", tag = "zk",
                ),
                WordEntity(
                    id = 9, spelling = "fish", sw = "fish", phonetic = "fɪʃ",
                    definition = "an animal that lives in water",
                    translation = "n. 鱼", pos = "n:100", tag = "zk",
                ),
            ),
        )
        g.db.wordDao().insertWordForms(
            listOf(
                WordFormEntity(1, 1, "p", "abandoned"),
                WordFormEntity(2, 1, "d", "abandoned"),
                WordFormEntity(3, 1, "i", "abandoning"),
                WordFormEntity(4, 4, "s", "applies"),
            ),
        )
        g.db.wordDao().insertWordRoots(
            listOf(
                WordRootEntity(1, "ab-", "away", "prefix", "Latin", "", "", "[\"abandon\",\"abandoned\"]"),
            ),
        )
        g.db.wordDao().insertWordRootRels(
            listOf(WordRootRelEntity(1, 1), WordRootRelEntity(2, 1)),
        )
        g.db.bookDao().insertBooks(
            listOf(
                BookEntity(1, "cet4", "四级", 4, false, "ecdict", null),
                BookEntity(2, "zk", "中考", 7, false, "ecdict", null),
            ),
        )
        g.db.bookDao().insertBookWords(
            listOf(
                BookWordEntity(1, 1, 1),
                BookWordEntity(1, 2, 2),
                BookWordEntity(1, 4, 3),
                BookWordEntity(1, 5, 4),
                BookWordEntity(2, 1, 1),
                BookWordEntity(2, 3, 2),
                BookWordEntity(2, 5, 3),
                BookWordEntity(2, 6, 4),
                BookWordEntity(2, 7, 5),
                BookWordEntity(2, 8, 6),
                BookWordEntity(2, 9, 7),
            ),
        )
        g.books.setActiveBook(1L)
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
