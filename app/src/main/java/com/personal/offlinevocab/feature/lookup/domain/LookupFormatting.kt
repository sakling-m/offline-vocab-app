package com.personal.offlinevocab.feature.lookup.domain

import com.personal.offlinevocab.feature.word.formatRelativeDateTime
import java.time.ZoneId
import java.util.Locale

/**
 * A11b 纯 Kotlin 展示格式化辅助（无 Android 依赖，可纯 JVM 单测）。
 */

/**
 * ECDICT `word.pos` 字段展示格式化：`pos` 形如 `v:100`、`n:50/v:50`、`a:80`；
 * 取冒号前的词性代号、去尾点、小写、去重后以 ` / ` 连接并补 `.`（如 `v.`、`n. / v.`）。
 * 空/空白/无法解析返回 null。
 */
fun formatPartOfSpeech(raw: String?): String? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return null
    val parts = text
        .split('/', ' ', ',', ';')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .map { token -> token.substringBefore(':').trim().trimEnd('.').lowercase(Locale.ROOT) }
        .filter { it.isNotEmpty() }
        .distinct()
    if (parts.isEmpty()) return null
    return parts.joinToString(" / ") { "$it." }
}

/**
 * 查词历史/收藏时间文案：按注入 [ZoneId] 与当前时刻 [nowMs] 输出
 * `今天 HH:mm` / `昨天 HH:mm` / `MM-dd HH:mm` / `yyyy-MM-dd HH:mm`（复用 A10 [formatRelativeDateTime] 口径）。
 */
fun formatLookupTimeLabel(epochMs: Long, nowMs: Long, zoneId: ZoneId): String =
    formatRelativeDateTime(epochMs, nowMs, zoneId)
