package com.personal.offlinevocab.core.model

/**
 * 单词来源。内置词典（ECDICT）词为 ECDICT；自定义词书中 ECDICT 未收录、由导入文本新建的词为 IMPORT。
 * dbValue 与 `word.source` 列取值一致。
 */
enum class WordSource(val dbValue: String) {
    ECDICT("ecdict"),
    IMPORT("import");

    companion object {
        fun fromDbValue(value: String): WordSource =
            entries.firstOrNull { it.dbValue == value } ?: ECDICT
    }
}

/**
 * 单词主数据（只读词典区）。
 * 字段与 dict.db / AppDatabase 的 word 表一致；translation 内多行以真实换行 '\n' 分隔。
 */
data class Word(
    val id: Long,
    val spelling: String,
    val sw: String = "",
    val phonetic: String = "",
    val definition: String = "",
    val translation: String,
    val pos: String = "",
    val collins: Int = 0,
    val oxford: Int = 0,
    val bnc: Int? = null,
    val frq: Int? = null,
    val tag: String = "",
    val source: WordSource = WordSource.ECDICT,
) {
    /** 释义按行拆分并去除空白行。 */
    fun translationLines(): List<String> =
        translation.split('\n').map { it.trim() }.filter { it.isNotEmpty() }

    /** 第一行释义；用于选项干扰项、列表摘要与卡片展示。 */
    fun firstTranslationLine(): String =
        translationLines().firstOrNull() ?: translation.trim()
}

/** 词形变化（ECDICT exchange 展开）：kind 取值 p/d/i/3/r/t/s。 */
data class WordForm(
    val id: Long,
    val wordId: Long,
    val kind: String,
    val form: String,
)

/** 词根/词缀条目（F15）。 */
data class WordRoot(
    val root: String,
    val meaning: String,
    val examples: List<String> = emptyList(),
)

/** 同根词/派生词/还原词等关联词。relation 为展示用关系标签（如 "lemma"、"derived"、"same-root"）。 */
data class RelatedWord(
    val word: Word,
    val relation: String,
    val root: String? = null,
)

/**
 * 单词详情聚合（F5/F15），由 WordRepository 组装，不是数据库表。
 * forms：本词的屈折/派生形式；lemmas：exchange 中 0: 指向的原型词；roots：词根词缀；
 * relatedWords：同根词/派生词；bookCodes：收录该词的内置/自定义词书 code。
 */
data class WordDetail(
    val word: Word,
    val forms: List<WordForm> = emptyList(),
    val lemmas: List<Word> = emptyList(),
    val roots: List<WordRoot> = emptyList(),
    val relatedWords: List<RelatedWord> = emptyList(),
    val studyState: StudyState? = null,
    val inNotebook: Boolean = false,
    val notes: List<Note> = emptyList(),
    val bookCodes: List<String> = emptyList(),
)

/** 词表四种模式（F8/A13）。routeValue 用于导航路由。 */
enum class WordListMode(val routeValue: String) {
    BROWSE("browse"),
    LISTEN("listen"),
    FILTER("filter"),
    SPELL("spell");

    companion object {
        fun fromRouteValue(value: String): WordListMode? =
            entries.firstOrNull { it.routeValue == value }
    }
}

/** 词表数据范围；routeValue 为单个 URL 路径段。 */
sealed interface WordListScope {
    fun routeValue(): String

    data object All : WordListScope {
        override fun routeValue(): String = "all"
    }

    data class Book(val bookId: Long) : WordListScope {
        override fun routeValue(): String = "book-$bookId"
    }

    data object Notebook : WordListScope {
        override fun routeValue(): String = "notebook"
    }

    data object WrongWords : WordListScope {
        override fun routeValue(): String = "wrong"
    }

    companion object {
        fun parse(raw: String): WordListScope? = when {
            raw == "all" -> All
            raw == "notebook" -> Notebook
            raw == "wrong" -> WrongWords
            raw.startsWith("book-") -> raw.removePrefix("book-").toLongOrNull()?.let { Book(it) }
            else -> null
        }
    }
}

/** 词表筛选条件/数据查询过滤。 */
enum class WordFilter {
    ALL,
    NEW,
    LEARNING,
    REVIEW,
    RELEARNING,
    MASTERED,
    IN_STUDY,
    NOTEBOOK,
    WRONG,
}

/**
 * 词表查询参数。
 * bookId 非空时限定在该词书的 book_word 内；filter 为 NOTEBOOK/WRONG 时以生词本/错词集合为准。
 */
data class WordListQuery(
    val bookId: Long? = null,
    val filter: WordFilter = WordFilter.ALL,
    val unitRange: UnitRange? = null,
)

/** 词表/列表行（A13 词表四模式、A10 列表共用）。 */
data class WordListItem(
    val word: Word,
    val position: Int? = null,
    val studyState: StudyState? = null,
    val inNotebook: Boolean = false,
    val wrongCount: Int = 0,
    val noteCount: Int = 0,
)
