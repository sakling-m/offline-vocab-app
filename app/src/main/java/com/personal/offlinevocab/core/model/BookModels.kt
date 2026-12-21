package com.personal.offlinevocab.core.model

/** 生词本虚拟词书的固定 code（系统 book 行，随包创建）。 */
const val NOTEBOOK_BOOK_CODE = "notebook"

/**
 * 词书来源，对应 `book.source` 列。
 * isCustom 对应 `book.is_custom` 列：自定义导入（import / bbdc_export）为 true。
 */
enum class BookSource(val dbValue: String, val isCustom: Boolean) {
    ECDICT("ecdict", false),
    IMPORT("import", true),
    BBDC_EXPORT("bbdc_export", true),
    NOTEBOOK("notebook", false);

    companion object {
        fun fromDbValue(value: String): BookSource =
            entries.firstOrNull { it.dbValue == value } ?: ECDICT
    }
}

/** 词书类型（由来源派生，不单独落库）。 */
enum class BookType {
    /** 内置 ECDICT 词书（zk/gk/cet4/cet6/ky/toefl/ielts/gre）。 */
    BUILTIN,

    /** 自定义导入词书。 */
    CUSTOM,

    /** 生词本虚拟词书。 */
    NOTEBOOK,
}

/** 词书主数据。 */
data class Book(
    val id: Long,
    val code: String,
    val name: String,
    val total: Int,
    val isCustom: Boolean = false,
    val source: BookSource = BookSource.ECDICT,
    val createdAt: Long? = null,
) {
    val type: BookType
        get() = when (source) {
            BookSource.ECDICT -> BookType.BUILTIN
            BookSource.IMPORT, BookSource.BBDC_EXPORT -> BookType.CUSTOM
            BookSource.NOTEBOOK -> BookType.NOTEBOOK
        }

    val isNotebook: Boolean
        get() = code == NOTEBOOK_BOOK_CODE || source == BookSource.NOTEBOOK
}

/** 词书内的闭区间位置范围（position 从 1 开始，含首尾）。 */
data class UnitRange(
    val start: Int,
    val endInclusive: Int,
) {
    init {
        require(start >= 1) { "unit range start must be >= 1" }
        require(endInclusive >= start) { "unit range endInclusive must be >= start" }
    }

    val count: Int get() = endInclusive - start + 1

    operator fun contains(position: Int): Boolean = position in start..endInclusive
}

/**
 * 词书学习计划/进度聚合（F6/A07/A14 共用）。
 * cursor：下一个要学的新词位置（book_progress.cursor，0 表示未开始）。
 * learnedCount：词书内已有 study_state 的词数（含 MASTERED）；masteredCount：其中 status=MASTERED 的词数。
 * remainingNewCount：词书内还没有 study_state 的词数（受 unitRange 约束时只统计范围内）。
 * unitRange：本词书选择的学习单元范围（position 闭区间），null 表示整本。
 * unitRangeNewCount：范围内尚未学习的新词数；未设置范围时等于 remainingNewCount。
 */
data class BookPlan(
    val book: Book,
    val cursor: Int = 0,
    val startedAt: Long? = null,
    val learnedCount: Int = 0,
    val masteredCount: Int = 0,
    val remainingNewCount: Int = 0,
    val unitRange: UnitRange? = null,
    val unitRangeNewCount: Int = 0,
) {
    val progress: Float
        get() = if (book.total > 0) {
            (learnedCount.toFloat() / book.total).coerceIn(0f, 1f)
        } else {
            0f
        }

    val isStarted: Boolean
        get() = startedAt != null || cursor > 0 || learnedCount > 0
}

/** 词书词表条目（A07 词书页、A13 词表）。 */
data class BookWordItem(
    val bookId: Long,
    val position: Int,
    val word: Word,
    val studyState: StudyState? = null,
    val inNotebook: Boolean = false,
)

/** 自定义词书导入的单条输入（A07 解析 txt/csv/tsv/粘贴后得到）。 */
data class CustomBookEntry(
    val spelling: String,
    val translation: String,
)

/** 自定义词书导入请求。entries 已按输入顺序排列；source 只允许 IMPORT 或 BBDC_EXPORT。 */
data class CustomBookImportRequest(
    val name: String,
    val entries: List<CustomBookEntry>,
    val source: BookSource = BookSource.IMPORT,
    val replaceExisting: Boolean = false,
) {
    init {
        require(source == BookSource.IMPORT || source == BookSource.BBDC_EXPORT) {
            "custom book source must be IMPORT or BBDC_EXPORT"
        }
        require(name.isNotBlank()) { "book name must not be blank" }
    }
}

/**
 * 保存前预览（“预览识别率”）。
 * validUniqueCount：去除无效行、按 spelling 大小写不敏感去重后的有效词数。
 * matchedEcdictCount：其中 ECDICT 已收录（复用原 word.id）的词数；newWordCount：ECDICT 未收录需新建的词数。
 * duplicateCount：输入内重复被合并的词数；invalidCount：空拼写/空释义等无效行数。
 */
data class CustomBookImportPreview(
    val totalInput: Int,
    val validUniqueCount: Int,
    val matchedEcdictCount: Int,
    val newWordCount: Int,
    val duplicateCount: Int,
    val invalidCount: Int,
    val matchedSamples: List<String> = emptyList(),
    val newSamples: List<String> = emptyList(),
) {
    val recognizedRate: Float
        get() = if (validUniqueCount > 0) {
            matchedEcdictCount.toFloat() / validUniqueCount
        } else {
            0f
        }
}

/**
 * 自定义词书导入结果。
 * book：最终写入/已存在的词书；importedCount：本次新增的 book_word 行数；
 * reusedEcdictCount：复用 ECDICT 已有词的条数；createdWordCount：新建 IMPORT 词的条数；
 * duplicateCount：重复（输入内或与既有词书重复）跳过的条数；invalidCount：无效行数；
 * skippedExisting：同名自定义词书已存在且 replaceExisting=false，本次未写入任何数据。
 */
data class CustomBookImportResult(
    val book: Book,
    val importedCount: Int,
    val reusedEcdictCount: Int,
    val createdWordCount: Int,
    val duplicateCount: Int,
    val invalidCount: Int,
    val skippedExisting: Boolean,
)
