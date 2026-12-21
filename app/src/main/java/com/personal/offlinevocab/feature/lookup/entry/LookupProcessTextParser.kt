package com.personal.offlinevocab.feature.lookup.entry

import android.content.Intent
import com.personal.offlinevocab.feature.lookup.domain.LookupQueryError
import com.personal.offlinevocab.feature.lookup.domain.LookupQueryInput
import com.personal.offlinevocab.feature.lookup.domain.LookupQueryNormalizer

/** 跨 App 划词入口解析结果：Valid 自动查词；Invalid 展示稳定提示并关闭。 */
sealed interface LookupEntryRequest {
    data class Valid(val rawText: String, val normalized: String) : LookupEntryRequest
    data class Invalid(val error: LookupQueryError, val message: String, val rawText: String) : LookupEntryRequest
}

/**
 * A11c 跨 App 文本处理入口（ACTION_PROCESS_TEXT）的输入解析与异常过滤：
 * - 只读取 `Intent.EXTRA_PROCESS_TEXT`（不读 EXTRA_TEXT、不持久化、不联网）；
 * - 缺失/空白文本 → "未获取到选中的文本"；
 * - 其余复用 A11b [LookupQueryNormalizer]：纯标点/规范化后为空 → EMPTY 文案；超长 → TOO_LONG 文案；
 *   非单词 → NOT_A_WORD 文案；合法文本返回 rawText（后续交给 LookupRoute/LookupViewModel 自动查询）与 normalized。
 */
object LookupProcessTextParser {
    const val EMPTY_SELECTION_MESSAGE: String = "未获取到选中的文本"

    fun textFromIntent(intent: Intent?): String? {
        if (intent == null) return null
        return intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
    }

    fun parseIntent(intent: Intent?): LookupEntryRequest = parseText(textFromIntent(intent))

    fun parseText(text: CharSequence?): LookupEntryRequest {
        val raw = text?.toString()
        if (raw.isNullOrBlank()) {
            return LookupEntryRequest.Invalid(
                error = LookupQueryError.EMPTY,
                message = EMPTY_SELECTION_MESSAGE,
                rawText = raw.orEmpty(),
            )
        }
        return when (val parsed = LookupQueryNormalizer.parse(raw)) {
            is LookupQueryInput.Valid -> LookupEntryRequest.Valid(
                rawText = raw,
                normalized = parsed.normalized,
            )
            is LookupQueryInput.Invalid -> LookupEntryRequest.Invalid(
                error = parsed.error,
                message = parsed.message,
                rawText = raw,
            )
        }
    }
}
