package com.personal.offlinevocab.feature.word

import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.Note
import com.personal.offlinevocab.core.model.StudyState
import com.personal.offlinevocab.core.practice.Proficiency
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A10 纯展示格式化/状态映射辅助（纯 Kotlin，无 Android 依赖，可用纯 JVM 单测覆盖）。
 */

/** 学习状态中文文案：无记录 → 未学习；LEARNING/REVIEW/RELEARNING/MASTERED 对应状态机文案。 */
fun studyStateLabel(state: StudyState?): String = when (state?.status) {
    null -> "未学习"
    CardStatus.LEARNING -> "学习中"
    CardStatus.REVIEW -> "复习中"
    CardStatus.RELEARNING -> "重学中"
    CardStatus.MASTERED -> "已掌握"
}

/** 熟练度等级文案（L0–L7，与 [Proficiency] / ProgressDots 口径一致；越界夹取）。 */
fun proficiencyLevelLabel(level: Int): String = "L${level.coerceIn(0, Proficiency.MAX_LEVEL)}"

/** ECDICT exchange 词形类型 kind → 中文标签（p/d/i/3/r/t/s）；未知类型原样展示。 */
fun wordFormKindLabel(kind: String): String = when (kind.trim().lowercase(Locale.ROOT)) {
    "p" -> "过去式"
    "d" -> "过去分词"
    "i" -> "现在分词"
    "3" -> "第三人称单数"
    "r" -> "比较级"
    "t" -> "最高级"
    "s" -> "复数"
    else -> kind.trim().ifEmpty { "词形" }
}

/** 关联词关系标签（同根词/派生词/原型词）；未知关系原样展示。 */
fun relationLabel(relation: String): String = when (relation.trim().lowercase(Locale.ROOT)) {
    "same-root" -> "同根词"
    "derived" -> "派生词"
    "lemma" -> "原型词"
    else -> relation.trim().ifEmpty { "相关词" }
}

private val BUILTIN_BOOK_NAMES: Map<String, String> = mapOf(
    "zk" to "中考",
    "gk" to "高考",
    "cet4" to "四级",
    "cet6" to "六级",
    "ky" to "考研",
    "toefl" to "托福",
    "ielts" to "雅思",
    "gre" to "GRE",
    "notebook" to "生词本",
)

/** 内置词书 code 的回退中文名；未知 code 原样返回。 */
fun bookFallbackName(code: String): String {
    val trimmed = code.trim()
    return BUILTIN_BOOK_NAMES[trimmed.lowercase(Locale.ROOT)] ?: trimmed
}

/** 词书展示名：优先仓库返回的词书名，缺失/空白时回退内置名或 code 本身。 */
fun resolveBookLabel(code: String, bookName: String?): String {
    val name = bookName?.trim().orEmpty()
    return if (name.isNotEmpty()) name else bookFallbackName(code)
}

/** 错词次数文案。 */
fun wrongCountLabel(count: Int): String = "错误 ${count.coerceAtLeast(0)} 次"

/** 笔记是否被编辑过（updatedAt 晚于 createdAt）。 */
fun noteIsEdited(note: Note): Boolean = note.updatedAt > note.createdAt

/** 本地日期时间 `yyyy-MM-dd HH:mm`（按给定 [zoneId]）。 */
fun formatDateTime(epochMs: Long, zoneId: ZoneId): String =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)
        .format(Instant.ofEpochMilli(epochMs).atZone(zoneId))

/**
 * 相对日期时间（按给定 [zoneId] 的本地日历日判断）：
 * 同一本地日 → `今天 HH:mm`；前一本地日 → `昨天 HH:mm`；
 * 同年其它日期 → `MM-dd HH:mm`；跨年 → `yyyy-MM-dd HH:mm`。
 */
fun formatRelativeDateTime(epochMs: Long, nowMs: Long, zoneId: ZoneId): String {
    val target = Instant.ofEpochMilli(epochMs).atZone(zoneId)
    val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
    val date = target.toLocalDate()
    val time = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT).format(target)
    return when {
        date == today -> "今天 $time"
        date == today.minusDays(1) -> "昨天 $time"
        date.year == today.year -> DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.ROOT).format(target)
        else -> DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT).format(target)
    }
}
