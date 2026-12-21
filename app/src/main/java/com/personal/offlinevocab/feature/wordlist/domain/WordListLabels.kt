package com.personal.offlinevocab.feature.wordlist.domain

import com.personal.offlinevocab.core.model.UnitRange
import com.personal.offlinevocab.core.model.WordFilter
import com.personal.offlinevocab.core.model.WordListMode
import com.personal.offlinevocab.core.model.WordListScope

/** A13 纯展示文案/标签辅助（纯 Kotlin，可 JVM 单测）。 */

/** 页面标题。 */
fun wordListModeTitle(mode: WordListMode): String = when (mode) {
    WordListMode.BROWSE -> "词表浏览"
    WordListMode.LISTEN -> "听音模式"
    WordListMode.FILTER -> "筛选词表"
    WordListMode.SPELL -> "拼写练习"
}

/** 模式切换标签（短文案）。 */
fun wordListModeLabel(mode: WordListMode): String = when (mode) {
    WordListMode.BROWSE -> "浏览"
    WordListMode.LISTEN -> "听音"
    WordListMode.FILTER -> "筛选"
    WordListMode.SPELL -> "拼写"
}

/** 筛选条件中文名（对应 WordFilter 9 个取值）。 */
fun wordFilterLabel(filter: WordFilter): String = when (filter) {
    WordFilter.ALL -> "全部"
    WordFilter.NEW -> "未学习"
    WordFilter.LEARNING -> "学习中"
    WordFilter.REVIEW -> "复习中"
    WordFilter.RELEARNING -> "重学中"
    WordFilter.MASTERED -> "已掌握"
    WordFilter.IN_STUDY -> "在学中"
    WordFilter.NOTEBOOK -> "生词本"
    WordFilter.WRONG -> "错词"
}

/** 范围显示名：词书范围优先用仓库返回的词书名，缺失时回退 `词书 #id`。 */
fun wordListScopeLabel(scope: WordListScope, bookName: String? = null): String = when (scope) {
    is WordListScope.All -> "全部单词"
    is WordListScope.Book -> {
        val trimmed = bookName?.trim().orEmpty()
        if (trimmed.isNotEmpty()) trimmed else "词书 #${scope.bookId}"
    }
    is WordListScope.Notebook -> "生词本"
    is WordListScope.WrongWords -> "错词"
}

/** 浏览模式数量/进度文案。 */
fun browseCountLabel(loaded: Int, total: Int): String =
    "已加载 ${loaded.coerceAtLeast(0)} / 共 ${total.coerceAtLeast(0)} 词"

/** 筛选模式数量文案。 */
fun filterCountLabel(total: Int): String = "共 ${total.coerceAtLeast(0)} 词"

/** 浏览模式空态说明。 */
fun browseEmptyMessage(scope: WordListScope): String = when (scope) {
    is WordListScope.All -> "词库中暂无单词。"
    is WordListScope.Book -> "该词书暂无单词。"
    is WordListScope.Notebook -> "生词本为空，可在单词详情页或词表中加入生词。"
    is WordListScope.WrongWords -> "最近 30 天没有错词记录。"
}

/** 筛选模式空态说明；[scopeLabel] 为页面显示的范围名（词书范围可传已解析的词书名）。 */
fun filterEmptyMessage(
    scope: WordListScope,
    filter: WordFilter,
    unitRange: UnitRange?,
    scopeLabel: String = wordListScopeLabel(scope),
): String {
    val rangeText = if (scope is WordListScope.Book && unitRange != null) {
        "第 ${unitRange.start}–${unitRange.endInclusive} 词"
    } else {
        "当前范围"
    }
    return "「$scopeLabel」$rangeText 下没有满足「${wordFilterLabel(filter)}」的单词，请切换筛选条件或范围。"
}

/** 拼写模式进度文案（index 从 0 开始）。 */
fun spellProgressLabel(index: Int, total: Int): String {
    if (total <= 0) return "共 0 词"
    val safeIndex = index.coerceIn(0, total - 1)
    return "第 ${safeIndex + 1} / $total 词"
}

/** 拼写结果统计文案。 */
fun spellStatsLabel(stats: SpellStats): String =
    "共 ${stats.total} 词 · 答对 ${stats.correctCount} 词（完全正确 ${stats.exactCount} · 近似正确 ${stats.closeCount}）" +
        "· 错误 ${stats.wrongCount} 词 · 正确率 ${stats.accuracyPercent}%"

/** 听音阶段标签。 */
fun listenPhaseLabel(phase: ListenPhase): String = when (phase) {
    ListenPhase.IDLE -> "已停止"
    ListenPhase.PLAYING -> "播放中"
    ListenPhase.PAUSED -> "已暂停"
    ListenPhase.FINISHED -> "播放完成"
    ListenPhase.TTS_UNAVAILABLE -> "语音不可用"
}

/** 听音进度文案：顺序/循环显示「第 x / n 词」，随机额外显示轮次。 */
fun listenPositionLabel(position: Int, total: Int, order: PlayOrder, round: Int): String {
    if (total <= 0 || position <= 0) return "0 / ${total.coerceAtLeast(0)}"
    return if (order == PlayOrder.RANDOM) {
        "第 $position / $total 词 · 第 ${round.coerceAtLeast(1)} 轮"
    } else {
        "第 $position / $total 词"
    }
}
