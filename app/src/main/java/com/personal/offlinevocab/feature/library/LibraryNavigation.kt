package com.personal.offlinevocab.feature.library

import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.ui.nav.Routes

/**
 * A07 词书模块向外发出的导航意图（不依赖 NavController，便于 A15 接线与测试）。
 * A15 可直接用 [RoutesLibraryNavigator] 把意图映射为 A01 冻结的 [Routes]。
 */
interface LibraryNavigator {
    fun openBookPlan(bookId: Long)

    fun openBookImport()

    /** 进入学习页（A08 契约：当前词书已由 [LearningEntryContract.prepareLearning] 写入）。 */
    fun openLearn()

    fun back()
}

/** 把 [LibraryNavigator] 映射到 A01 的 [Routes]；A15 传入 `navController::navigate` 与 `navController::popBackStack`。 */
class RoutesLibraryNavigator(
    private val navigate: (String) -> Unit,
    private val popBackStack: () -> Unit = {},
) : LibraryNavigator {
    override fun openBookPlan(bookId: Long) = navigate(Routes.bookPlan(bookId))

    override fun openBookImport() = navigate(Routes.BOOK_IMPORT)

    override fun openLearn() = navigate(Routes.LEARN)

    override fun back() = popBackStack()
}

/**
 * A07 → A08 学习入口约定（A08 尚未开工，仅冻结调用顺序，不改 A01 路由）：
 *
 * 1. 用户从选书页/计划页点「开始学习」时，A07 先把目标词书（含生词本虚拟词书）设为当前词书
 *    （`settings.active_book_id`，并保证该词书存在且含 `book_word`）；
 * 2. 随后导航到 [LEARN_ROUTE]（`Routes.LEARN`，无参数）；
 * 3. A08 学习页应通过 `BookRepository.observeActiveBook()` / `getActiveBookPlan()` 读取当前词书，
 *    用 `StudyRepository.getNextNewWords(activeBookId, limit)` 取新词（该方法已遵守 `unit_range` 与 cursor）。
 *
 * 生词本虚拟词书（code = "notebook"）与普通词书走同一入口：加入生词后其 `book_word` 由
 * `NotebookRepository` 同步，因此可被 `getNextNewWords` 正常读取。
 */
object LearningEntryContract {
    const val LEARN_ROUTE: String = Routes.LEARN

    suspend fun prepareLearning(bookRepository: BookRepository, bookId: Long) {
        bookRepository.setActiveBook(bookId)
    }
}
