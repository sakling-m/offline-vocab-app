package com.personal.offlinevocab.feature.home.ui

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.feature.home.ControllableBookRepository
import com.personal.offlinevocab.feature.home.ControllableStudyRepository
import com.personal.offlinevocab.feature.home.HomeGraph
import com.personal.offlinevocab.feature.home.learnToday
import com.personal.offlinevocab.feature.home.seedHomeGraph
import com.personal.offlinevocab.feature.home.seedLearnedYesterday
import com.personal.offlinevocab.feature.home.waitForTag
import com.personal.offlinevocab.feature.home.waitForTagText
import com.personal.offlinevocab.feature.home.waitUntilIdle
import com.personal.offlinevocab.feature.home.existsTag
import com.personal.offlinevocab.feature.home.existsText
import com.personal.offlinevocab.feature.home.domain.HomeBookOption
import com.personal.offlinevocab.feature.home.domain.HomePhase
import com.personal.offlinevocab.feature.home.domain.HomeUiState
import com.personal.offlinevocab.ui.components.LiquidGlassBackground
import com.personal.offlinevocab.ui.components.VocabTestTags
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A14a 首页 Robolectric + Compose 交互测试（真实 HomeRoute/HomeViewModel + A04 仓库 + 内存 Room + A05 FsrsScheduler）：
 * LOADING/CONTENT/EMPTY/ERROR 重试、当前词书进度与今日数字、继续学习先准备当前词书再回调、开始复习回调与禁用态、
 * 切换/设为当前词书（含生词本虚拟词书）即时刷新、标熟/恢复/复习/验证日志后刷新、快捷入口回调、无 P1 图表。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h3200dp-mdpi")
class HomeScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: HomeGraph

    @Before
    fun setUp() {
        g = HomeGraph(context)
        seedHomeGraph(g)
    }

    @After
    fun tearDown() {
        g.close()
    }

    private fun setHomeContent(
        study: StudyRepository = g.study,
        books: BookRepository = g.books,
        onOpenLearn: () -> Unit = {},
        onOpenReview: () -> Unit = {},
        onOpenBooks: () -> Unit = {},
        onOpenBookPlan: ((Long) -> Unit)? = null,
        onOpenWordList: ((Long?) -> Unit)? = null,
        onOpenNotebook: (() -> Unit)? = null,
        onOpenLookup: (() -> Unit)? = null,
        onOpenSettings: (() -> Unit)? = null,
    ) {
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    HomeRoute(
                        studyRepository = study,
                        bookRepository = books,
                        onOpenLearn = onOpenLearn,
                        onOpenReview = onOpenReview,
                        onOpenBooks = onOpenBooks,
                        onOpenBookPlan = onOpenBookPlan,
                        onOpenWordList = onOpenWordList,
                        onOpenNotebook = onOpenNotebook,
                        onOpenLookup = onOpenLookup,
                        onOpenSettings = onOpenSettings,
                        clock = g.clock,
                        ioDispatcher = Dispatchers.IO,
                    )
                }
            }
        }
    }

    @Test
    fun loadingThenContent_showsBookProgressTodayNumbersAndHints_withoutP1Charts() {
        val controlledStudy = ControllableStudyRepository(g.study)
        val gate = CompletableDeferred<Unit>()
        controlledStudy.gate = gate
        var reviewCalls = 0
        setHomeContent(study = controlledStudy, onOpenReview = { reviewCalls++ })

        composeRule.waitForTag(HomeTags.LOADING)
        composeRule.onNodeWithTag(HomeTags.LOADING).assertIsDisplayed()
        composeRule.onNodeWithText("正在加载首页…").assertIsDisplayed()
        composeRule.onNodeWithTag(HomeTags.CONTENT).assertDoesNotExist()

        gate.complete(Unit)
        composeRule.waitForTag(HomeTags.CONTENT)
        composeRule.waitForTagText(HomeTags.BOOK_NAME, "四级")
        composeRule.onNodeWithText("2026年12月20日 周日").assertIsDisplayed()
        composeRule.waitForTagText(HomeTags.BOOK_PROGRESS_TEXT, "已学 0 / 6 词 · 0%")
        composeRule.waitForTagText(HomeTags.BOOK_MASTERED, "0 词")
        composeRule.waitForTagText(HomeTags.BOOK_REMAINING, "6 词")
        composeRule.waitForTagText(HomeTags.BOOK_UNIT_RANGE, "整本词书")
        composeRule.waitForTagText(HomeTags.BOOK_CURSOR, "尚未开始")
        composeRule.waitForTagText(HomeTags.STAT_TODAY_NEW, "0 / 20")
        composeRule.waitForTagText(HomeTags.STAT_NEW_AVAILABLE, "6")
        composeRule.waitForTagText(HomeTags.STAT_DUE_REVIEW, "0")
        composeRule.waitForTagText(HomeTags.STAT_TODAY_REVIEWS, "0")
        composeRule.waitForTagText(HomeTags.STAT_MASTERED, "0")
        composeRule.onNodeWithText("开始学习").assertIsDisplayed()
        composeRule.waitForTagText(HomeTags.LEARN_HINT, "今日还可学 6 个新词")
        composeRule.onNodeWithTag(HomeTags.START_LEARN).assertIsEnabled()
        composeRule.onNodeWithTag(HomeTags.OPEN_REVIEW).assertIsNotEnabled()
        composeRule.waitForTagText(HomeTags.REVIEW_HINT, "今日暂无到期复习")
        // due = 0 时点击禁用的复习按钮不触发回调。
        composeRule.onNodeWithTag(HomeTags.OPEN_REVIEW).performClick()
        composeRule.waitUntilIdle { reviewCalls == 0 }
        composeRule.onNodeWithTag(HomeTags.bookChip(1L)).assertIsSelected()
        composeRule.onNodeWithTag(HomeTags.QUICK_BOOKS).assertExists()
        composeRule.onNodeWithTag(HomeTags.QUICK_WORD_LIST).assertDoesNotExist()
        composeRule.onNodeWithTag(HomeTags.OPEN_BOOK_PLAN).assertDoesNotExist()

        // 不实现 P1 图表（近 7 天柱状图/学习日历）。
        assertFalse(composeRule.existsText("近 7 天", substring = true))
        assertFalse(composeRule.existsText("近7天", substring = true))
        assertFalse(composeRule.existsText("学习日历", substring = true))
        assertFalse(composeRule.existsText("柱状图", substring = true))
        assertFalse(composeRule.existsText("日历", substring = true))
        assertFalse(composeRule.existsText("图表", substring = true))
    }

    @Test
    fun emptyState_whenActiveBookInvalid_guidesToBooks_andQuickEntriesWork() {
        runBlocking { g.settings.setActiveBookId(99999L) }
        val calls = mutableListOf<String>()
        setHomeContent(
            onOpenBooks = { calls += "books" },
            onOpenWordList = { id -> calls += "wordlist:$id" },
            onOpenNotebook = { calls += "notebook" },
            onOpenLookup = { calls += "lookup" },
            onOpenSettings = { calls += "settings" },
        )
        composeRule.waitForTag(HomeTags.EMPTY)
        composeRule.onNodeWithTag(HomeTags.EMPTY).assertIsDisplayed()
        composeRule.onNodeWithTag(HomeTags.CONTENT).assertDoesNotExist()
        composeRule.onNodeWithTag(HomeTags.STATS_SECTION).assertDoesNotExist()
        composeRule.onNodeWithTag(VocabTestTags.EMPTY_STATE).assertIsDisplayed()
        composeRule.onNodeWithText("尚未选择词书").assertIsDisplayed()
        composeRule.onNodeWithText("去选书").assertIsDisplayed().performClick()
        composeRule.waitUntilIdle { calls.contains("books") }

        composeRule.onNodeWithTag(HomeTags.QUICK_WORD_LIST).performScrollTo().performClick()
        composeRule.onNodeWithTag(HomeTags.QUICK_NOTEBOOK).performScrollTo().performClick()
        composeRule.onNodeWithTag(HomeTags.QUICK_LOOKUP).performScrollTo().performClick()
        composeRule.onNodeWithTag(HomeTags.QUICK_SETTINGS).performScrollTo().performClick()
        composeRule.waitUntilIdle { calls.size == 5 }
        composeRule.runOnIdle {
            assertEquals(
                listOf("books", "wordlist:null", "notebook", "lookup", "settings"),
                calls,
            )
        }
    }

    @Test
    fun errorState_showsRetry_andRecoversToContent() {
        val controlledStudy = ControllableStudyRepository(g.study).apply { failOverview = true }
        setHomeContent(study = controlledStudy)
        composeRule.waitForTag(HomeTags.ERROR)
        composeRule.onNodeWithText("首页加载失败").assertIsDisplayed()
        composeRule.onNodeWithText("首页数据加载失败").assertIsDisplayed()
        composeRule.onNodeWithTag(HomeTags.CONTENT).assertDoesNotExist()

        controlledStudy.failOverview = false
        composeRule.onNodeWithText("重试").assertIsDisplayed().performClick()
        composeRule.waitForTag(HomeTags.CONTENT)
        composeRule.waitForTagText(HomeTags.BOOK_NAME, "四级")
        composeRule.onNodeWithTag(HomeTags.ERROR).assertDoesNotExist()
    }

    @Test
    fun startLearning_preparesActiveBookBeforeCallback_andFailureShowsNotice() {
        val controlledBooks = ControllableBookRepository(g.books)
        val callbacks = mutableListOf<String>()
        var learnCount = 0
        setHomeContent(
            books = controlledBooks,
            onOpenLearn = {
                learnCount++
                callbacks += "openLearn:${controlledBooks.events.toList()}"
            },
        )
        composeRule.waitForTagText(HomeTags.BOOK_NAME, "四级")

        composeRule.onNodeWithTag(HomeTags.START_LEARN).assertIsEnabled().performClick()
        composeRule.waitUntilIdle { learnCount == 1 }
        composeRule.runOnIdle {
            assertEquals(listOf("openLearn:[setActiveBook:1]"), callbacks)
            assertEquals(1L, runBlocking { g.settings.getSettings().activeBookId })
        }

        controlledBooks.failSetActive = true
        composeRule.onNodeWithTag(HomeTags.START_LEARN).performClick()
        composeRule.waitForTagText(HomeTags.NOTICE, "无法开始学习：写入当前词书失败")
        composeRule.runOnIdle { assertEquals(1, learnCount) }

        controlledBooks.failSetActive = false
        composeRule.onNodeWithTag(HomeTags.START_LEARN).performClick()
        composeRule.waitUntilIdle { learnCount == 2 }
        composeRule.waitUntilIdle { !composeRule.existsTag(HomeTags.NOTICE) }
    }

    @Test
    fun quotaExhausted_showsHint_andStillOpensLearn() {
        runBlocking { g.settings.setDailyNew(2) }
        learnToday(g, bookId = 1L, wordIds = listOf(1L, 2L), rating = Rating.GOOD)
        var learnCount = 0
        setHomeContent(onOpenLearn = { learnCount++ })

        composeRule.waitForTagText(HomeTags.STAT_TODAY_NEW, "2 / 2")
        composeRule.waitForTagText(HomeTags.STAT_NEW_AVAILABLE, "0")
        composeRule.waitForTagText(
            HomeTags.LEARN_HINT,
            "今日新词目标已完成（2 / 2），仍可进入学习页查看",
        )
        composeRule.onNodeWithTag(HomeTags.START_LEARN).assertIsEnabled().performClick()
        composeRule.waitUntilIdle { learnCount == 1 }
    }

    @Test
    fun noNewWords_afterFinishingBook_showsHint_andStillOpensLearn() {
        learnToday(g, bookId = 1L, wordIds = listOf(1L, 2L, 3L, 4L, 5L, 6L), rating = Rating.GOOD)
        var learnCount = 0
        setHomeContent(onOpenLearn = { learnCount++ })

        composeRule.waitForTagText(HomeTags.STAT_TODAY_NEW, "6 / 20")
        composeRule.waitForTagText(HomeTags.BOOK_PROGRESS_TEXT, "已学 6 / 6 词 · 100%")
        composeRule.waitForTagText(HomeTags.BOOK_REMAINING, "0 词")
        composeRule.waitForTagText(HomeTags.STAT_NEW_AVAILABLE, "0")
        composeRule.waitForTagText(
            HomeTags.LEARN_HINT,
            "当前词书暂无更多新词，可进入学习页查看或切换词书",
        )
        composeRule.onNodeWithText("继续学习").assertIsDisplayed()
        composeRule.onNodeWithTag(HomeTags.START_LEARN).assertIsEnabled().performClick()
        composeRule.waitUntilIdle { learnCount == 1 }
    }

    @Test
    fun reviewEntry_enabledWhenDue_invokesOpenReview() {
        seedLearnedYesterday(g, bookId = 1L, wordIds = listOf(1L, 2L, 3L, 4L), rating = Rating.HARD)
        var reviewCount = 0
        setHomeContent(onOpenReview = { reviewCount++ })

        composeRule.waitForTagText(HomeTags.STAT_DUE_REVIEW, "4")
        composeRule.waitForTagText(HomeTags.STAT_TODAY_NEW, "0 / 20")
        composeRule.waitForTagText(HomeTags.REVIEW_HINT, "今日待复习 4 词 · 已复习 0 次")
        composeRule.onNodeWithTag(HomeTags.OPEN_REVIEW).assertIsEnabled().performClick()
        composeRule.waitUntilIdle { reviewCount == 1 }
    }

    @Test
    fun switchBookChip_updatesDashboardAndNotice_includingNotebookVirtualBook() {
        setHomeContent()
        composeRule.waitForTagText(HomeTags.BOOK_NAME, "四级")
        composeRule.waitForTagText(HomeTags.STAT_NEW_AVAILABLE, "6")

        composeRule.onNodeWithTag(HomeTags.bookChip(2L)).performScrollTo().performClick()
        composeRule.waitForTagText(HomeTags.BOOK_NAME, "中考")
        composeRule.waitForTagText(HomeTags.BOOK_PROGRESS_TEXT, "已学 0 / 4 词 · 0%")
        composeRule.waitForTagText(HomeTags.BOOK_REMAINING, "4 词")
        composeRule.waitForTagText(HomeTags.STAT_NEW_AVAILABLE, "4")
        composeRule.waitForTagText(HomeTags.NOTICE, "已将「中考」设为当前词书")
        composeRule.waitUntilIdle {
            runCatching {
                composeRule.onNodeWithTag(HomeTags.bookChip(2L)).assertIsSelected()
                composeRule.onNodeWithTag(HomeTags.bookChip(1L)).assertIsNotSelected()
                true
            }.getOrDefault(false)
        }
        composeRule.runOnIdle {
            assertEquals(2L, runBlocking { g.settings.getSettings().activeBookId })
        }

        // 生词本虚拟词书（HomeViewModel 初始化时确保存在）可作为当前词书切换。
        runBlocking { g.notebook.addToNotebook(3L) }
        val notebookBook = runBlocking { g.books.getNotebookBook() }
        composeRule.waitForTag(HomeTags.bookChip(notebookBook.id))
        composeRule.onNodeWithTag(HomeTags.bookChip(notebookBook.id)).performScrollTo().performClick()
        composeRule.waitForTagText(HomeTags.BOOK_NAME, "生词本")
        composeRule.waitForTagText(HomeTags.BOOK_PROGRESS_TEXT, "已学 0 / 1 词 · 0%")
        composeRule.waitForTagText(HomeTags.STAT_NEW_AVAILABLE, "1")
        composeRule.waitForTagText(HomeTags.NOTICE, "已将「生词本」设为当前词书")
        composeRule.runOnIdle {
            assertEquals(notebookBook.id, runBlocking { g.settings.getSettings().activeBookId })
        }
    }

    @Test
    fun markMasteredAndResumeLearning_refreshHomeNumbers() {
        seedLearnedYesterday(g, bookId = 1L, wordIds = listOf(1L, 2L, 3L, 4L), rating = Rating.HARD)
        setHomeContent()
        composeRule.waitForTagText(HomeTags.STAT_DUE_REVIEW, "4")
        composeRule.waitForTagText(HomeTags.STAT_MASTERED, "0")
        composeRule.waitForTagText(HomeTags.BOOK_MASTERED, "0 词")

        runBlocking { g.study.markMastered(1L) }
        composeRule.waitForTagText(HomeTags.STAT_DUE_REVIEW, "3")
        composeRule.waitForTagText(HomeTags.STAT_MASTERED, "1")
        composeRule.waitForTagText(HomeTags.BOOK_MASTERED, "1 词")

        runBlocking { g.study.resumeLearning(1L) }
        composeRule.waitForTagText(HomeTags.STAT_DUE_REVIEW, "4")
        composeRule.waitForTagText(HomeTags.STAT_MASTERED, "0")
        composeRule.waitForTagText(HomeTags.BOOK_MASTERED, "0 词")
    }

    @Test
    fun applyReviewAndVerifyLog_refreshTodayReviewNumbers() {
        seedLearnedYesterday(g, bookId = 1L, wordIds = listOf(1L, 2L, 3L, 4L), rating = Rating.HARD)
        setHomeContent()
        composeRule.waitForTagText(HomeTags.STAT_DUE_REVIEW, "4")
        composeRule.waitForTagText(HomeTags.STAT_TODAY_REVIEWS, "0")

        runBlocking { g.study.applyReview(1L, Rating.GOOD, durationMs = 1000) }
        composeRule.waitForTagText(HomeTags.STAT_TODAY_REVIEWS, "1")
        composeRule.waitForTagText(HomeTags.STAT_DUE_REVIEW, "3")
        composeRule.waitForTagText(HomeTags.REVIEW_HINT, "今日待复习 3 词 · 已复习 1 次")

        // 验证卡日志不改今日复习次数与待复习数。
        runBlocking { g.study.logReviewVerify(2L, correct = true, durationMs = 300) }
        composeRule.waitUntilIdle {
            runBlocking { g.study.observeHomeOverview().first().todayReviewsDone == 1 }
        }
        composeRule.waitForTagText(HomeTags.STAT_TODAY_REVIEWS, "1")
        composeRule.waitForTagText(HomeTags.STAT_DUE_REVIEW, "3")

        runBlocking { g.study.applyReview(2L, Rating.HARD, durationMs = 800) }
        composeRule.waitForTagText(HomeTags.STAT_TODAY_REVIEWS, "2")
        val expectedDue = runBlocking { g.study.observeHomeOverview().first().dueReviewCount }
        composeRule.waitForTagText(HomeTags.STAT_DUE_REVIEW, expectedDue.toString())
        composeRule.waitForTagText(HomeTags.REVIEW_HINT, "今日待复习 $expectedDue 词 · 已复习 2 次")
    }

    @Test
    fun quickEntriesAndPlanButton_invokeMappedCallbacks() {
        val calls = mutableListOf<String>()
        setHomeContent(
            onOpenBooks = { calls += "books" },
            onOpenBookPlan = { id -> calls += "plan:$id" },
            onOpenWordList = { id -> calls += "wordlist:$id" },
            onOpenNotebook = { calls += "notebook" },
            onOpenLookup = { calls += "lookup" },
            onOpenSettings = { calls += "settings" },
        )
        composeRule.waitForTagText(HomeTags.BOOK_NAME, "四级")

        composeRule.onNodeWithTag(HomeTags.OPEN_BOOK_PLAN).performScrollTo().performClick()
        composeRule.onNodeWithTag(HomeTags.QUICK_BOOKS).performScrollTo().performClick()
        composeRule.onNodeWithTag(HomeTags.QUICK_WORD_LIST).performScrollTo().performClick()
        composeRule.onNodeWithTag(HomeTags.QUICK_NOTEBOOK).performScrollTo().performClick()
        composeRule.onNodeWithTag(HomeTags.QUICK_LOOKUP).performScrollTo().performClick()
        composeRule.onNodeWithTag(HomeTags.QUICK_SETTINGS).performScrollTo().performClick()
        composeRule.waitUntilIdle { calls.size == 6 }
        composeRule.runOnIdle {
            assertEquals(
                listOf("plan:1", "books", "wordlist:1", "notebook", "lookup", "settings"),
                calls,
            )
        }
    }

    @Test
    fun statelessContent_rendersLoadingErrorEmptyAndEmptyBookContent() {
        val state = mutableStateOf(
            HomeUiState(phase = HomePhase.LOADING, dateLabel = "2026年12月20日 周日"),
        )
        var retryCount = 0
        var booksCount = 0
        var learnCount = 0
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    HomeContent(
                        state = state.value,
                        onRetry = { retryCount++ },
                        onOpenBooks = { booksCount++ },
                        onStartLearning = { learnCount++ },
                        onOpenReview = {},
                        onSetActiveBook = {},
                    )
                }
            }
        }
        composeRule.waitForTag(HomeTags.LOADING)
        composeRule.onNodeWithTag(HomeTags.SCREEN).assertExists()

        state.value = HomeUiState(phase = HomePhase.ERROR, dateLabel = "d", errorMessage = "数据库不可用")
        composeRule.waitForTag(HomeTags.ERROR)
        composeRule.onNodeWithText("数据库不可用").assertIsDisplayed()
        composeRule.onNodeWithText("重试").performClick()
        composeRule.waitUntilIdle { retryCount == 1 }

        state.value = HomeUiState(phase = HomePhase.EMPTY, dateLabel = "d", notice = "提示A")
        composeRule.waitForTag(HomeTags.EMPTY)
        composeRule.waitForTagText(HomeTags.NOTICE, "提示A")
        composeRule.onNodeWithText("去选书").performClick()
        composeRule.waitUntilIdle { booksCount == 1 }

        state.value = HomeUiState(
            phase = HomePhase.CONTENT,
            dateLabel = "2026年12月20日 周日",
            activeBookId = 1L,
            activeBookName = "空词书",
            bookTotal = 0,
            bookRemainingNew = 0,
            books = listOf(HomeBookOption(1L, "空词书", isActive = true, isNotebook = false, total = 0, learnedCount = 0, progressPercent = 0)),
            notice = "提示B",
        )
        composeRule.waitForTag(HomeTags.CONTENT)
        composeRule.waitForTagText(HomeTags.BOOK_NAME, "空词书")
        composeRule.waitForTagText(HomeTags.BOOK_PROGRESS_TEXT, "已学 0 / 0 词 · 0%")
        composeRule.waitForTagText(HomeTags.LEARN_HINT, "当前词书暂无单词，可切换词书或去词书页管理")
        composeRule.waitForTagText(HomeTags.NOTICE, "提示B")
        composeRule.waitForTagText(HomeTags.STAT_TODAY_NEW, "0 / 20")
        composeRule.onNodeWithTag(HomeTags.START_LEARN).assertIsEnabled().performClick()
        composeRule.waitUntilIdle { learnCount == 1 }
        composeRule.onNodeWithTag(HomeTags.OPEN_REVIEW).assertIsNotEnabled()
        composeRule.onNodeWithTag(HomeTags.QUICK_SECTION).assertExists()
        assertTrue(composeRule.existsText("空词书"))
        assertFalse(composeRule.existsText("近 7 天", substring = true))
        assertFalse(composeRule.existsText("学习日历", substring = true))
    }
}
