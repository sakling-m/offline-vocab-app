package com.personal.offlinevocab.feature.library.importer

import com.personal.offlinevocab.core.model.CustomBookImportPreview
import kotlin.math.roundToInt

/** 保存自定义词书前的校验结果（纯逻辑，供 UI 禁用保存按钮与提示文案）。 */
enum class ImportValidationError {
    NO_INPUT,
    NO_VALID_WORDS,
    EXCEEDS_LIMIT,
    NAME_BLANK,
}

/** 自定义词书导入的前置规则（与 A01 `BookRepository.importCustomBook` KDoc 口径一致）。 */
object ImportRules {
    /** 单书有效唯一词上限（MASTER_PLAN_v2 §6；与仓库实现保持一致，不直接依赖实现类）。 */
    const val MAX_WORDS = 5000

    const val DEFAULT_BOOK_NAME = "我的词书"

    fun validate(bookName: String, preview: CustomBookImportPreview?): ImportValidationError? = when {
        preview == null -> ImportValidationError.NO_INPUT
        preview.validUniqueCount <= 0 -> ImportValidationError.NO_VALID_WORDS
        preview.validUniqueCount > MAX_WORDS -> ImportValidationError.EXCEEDS_LIMIT
        bookName.isBlank() -> ImportValidationError.NAME_BLANK
        else -> null
    }

    fun message(error: ImportValidationError, validUniqueCount: Int = 0): String = when (error) {
        ImportValidationError.NO_INPUT -> "请先选择文件或粘贴词表"
        ImportValidationError.NO_VALID_WORDS -> "没有可导入的有效词条（单词与释义都不能为空）"
        ImportValidationError.EXCEEDS_LIMIT ->
            "有效唯一词 $validUniqueCount 个，超过单书上限 $MAX_WORDS 个，请删减后重新导入"
        ImportValidationError.NAME_BLANK -> "请填写词书名称"
    }

    /** 识别率（0..1）→ 0..100 的整数百分比。 */
    fun recognizedPercent(rate: Float): Int = (rate * 100f).roundToInt().coerceIn(0, 100)

    /** 由文件名推断默认词书名（去目录与扩展名，最多 40 字符；为空回退「我的词书」）。 */
    fun suggestBookName(fileName: String?): String {
        val base = fileName.orEmpty()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()
        val withoutExt = if ('.' in base) base.substringBeforeLast('.') else base
        val cleaned = withoutExt.trim().take(40)
        return if (cleaned.isEmpty()) DEFAULT_BOOK_NAME else cleaned
    }
}
