package com.personal.offlinevocab.core.database

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** 单词主表（内置词典 + 自定义导入词）。spelling 大小写不敏感唯一。 */
@Entity(
    tableName = "word",
    indices = [
        Index(value = ["spelling"], unique = true, name = "index_word_spelling"),
        Index(value = ["frq"], name = "idx_word_frq"),
        Index(value = ["sw"], name = "idx_word_sw"),
    ],
)
data class WordEntity(
    @PrimaryKey val id: Long,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val spelling: String,
    val sw: String,
    val phonetic: String = "",
    val definition: String = "",
    val translation: String,
    val pos: String = "",
    val collins: Int = 0,
    val oxford: Int = 0,
    val bnc: Int? = null,
    val frq: Int? = null,
    val tag: String = "",
    @ColumnInfo(defaultValue = "ecdict") val source: String = "ecdict",
)

/** 词形变化（p/d/i/3/r/t/s）；form 大小写不敏感匹配。 */
@Entity(
    tableName = "word_form",
    foreignKeys = [
        ForeignKey(
            entity = WordEntity::class,
            parentColumns = ["id"],
            childColumns = ["word_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["word_id"], name = "idx_word_form_word"),
        Index(value = ["form"], name = "idx_word_form_form"),
    ],
)
data class WordFormEntity(
    @PrimaryKey val id: Long,
    @ColumnInfo(name = "word_id") val wordId: Long,
    val kind: String,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val form: String,
)

/** 词根/词缀条目（F15，来自 ECDICT wordroot.txt）。examples 为 JSON 字符串数组文本。 */
@Entity(
    tableName = "word_root",
    indices = [Index(value = ["root"], unique = true, name = "index_word_root_root")],
)
data class WordRootEntity(
    @PrimaryKey val id: Long,
    val root: String,
    val meaning: String = "",
    @ColumnInfo(name = "class") val rootClass: String = "",
    val origin: String = "",
    val synonyms: String = "",
    val antonyms: String = "",
    val examples: String = "[]",
)

/** 单词 ↔ 词根关联。 */
@Entity(
    tableName = "word_root_rel",
    primaryKeys = ["word_id", "root_id"],
    foreignKeys = [
        ForeignKey(
            entity = WordEntity::class,
            parentColumns = ["id"],
            childColumns = ["word_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = WordRootEntity::class,
            parentColumns = ["id"],
            childColumns = ["root_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["root_id"], name = "idx_word_root_rel_root")],
)
data class WordRootRelEntity(
    @ColumnInfo(name = "word_id") val wordId: Long,
    @ColumnInfo(name = "root_id") val rootId: Long,
)

/** 例句（P1 预留，v1 为空表）。 */
@Entity(tableName = "sentence")
data class SentenceEntity(
    @PrimaryKey val id: Long,
    val en: String,
    val zh: String,
    val author: String,
)

/** 单词 ↔ 例句（P1 预留）。 */
@Entity(
    tableName = "word_sentence",
    primaryKeys = ["word_id", "sentence_id"],
    indices = [Index(value = ["sentence_id"], name = "idx_word_sentence_sentence")],
    foreignKeys = [
        ForeignKey(
            entity = WordEntity::class,
            parentColumns = ["id"],
            childColumns = ["word_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = SentenceEntity::class,
            parentColumns = ["id"],
            childColumns = ["sentence_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class WordSentenceEntity(
    @ColumnInfo(name = "word_id") val wordId: Long,
    @ColumnInfo(name = "sentence_id") val sentenceId: Long,
)

/** id + 拼写（相似度检索用轻量投影）。 */
data class WordSpellingRow(
    val id: Long,
    val spelling: String,
)

/** 词根 → 关联单词投影。 */
data class RootRelationRow(
    val rootId: Long,
    val wordId: Long,
)

/** 词书词表投影：单词 + 在词书内的 position。 */
data class BookWordItemRow(
    @Embedded val word: WordEntity,
    val position: Int,
)
