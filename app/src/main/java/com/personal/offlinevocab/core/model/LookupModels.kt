package com.personal.offlinevocab.core.model

/** 扩展词典类型；dbValue 对应 `dict_source.kind`。v1 只解析灵格斯源格式 TXT。 */
enum class DictSourceKind(val dbValue: String) {
    LINGOES_TXT("lingoes_txt");

    companion object {
        fun fromDbValue(value: String): DictSourceKind =
            entries.firstOrNull { it.dbValue == value } ?: LINGOES_TXT
    }
}

/** 导入一部扩展词典时的元数据（灵格斯文件头 6 行 + kind）。 */
data class DictSourceMeta(
    val title: String,
    val description: String = "",
    val author: String = "",
    val email: String = "",
    val website: String = "",
    val copyright: String = "",
    val kind: DictSourceKind = DictSourceKind.LINGOES_TXT,
)

/**
 * 已导入的扩展词典（dict_source 行 + 词条数）。
 * enabled/sortOrder 控制多词典并排顺序；entryCount 为 dict_entry 行数。
 */
data class DictSource(
    val id: Long,
    val title: String,
    val description: String = "",
    val author: String = "",
    val email: String = "",
    val website: String = "",
    val copyright: String = "",
    val kind: DictSourceKind = DictSourceKind.LINGOES_TXT,
    val enabled: Boolean = true,
    val sortOrder: Int = 0,
    val createdAt: Long? = null,
    val entryCount: Int = 0,
)

/** 一条解析后的扩展词典词条草稿（由 A11a 解析器产出）。 */
data class DictEntryDraft(
    val headword: String,
    val aliases: List<String> = emptyList(),
    val definition: String,
)

/** 扩展词典词条（dict_entry 行）。aliases 为候选词列表；definition 保留原始简单标记。 */
data class DictEntry(
    val id: Long,
    val sourceId: Long,
    val headword: String,
    val headwordLc: String,
    val aliases: List<String> = emptyList(),
    val definition: String,
)

/** 同标题词典重复导入策略：SKIP 跳过不覆盖；OVERWRITE 删除旧词典及词条后重新导入。 */
enum class DuplicateDictPolicy {
    SKIP,
    OVERWRITE,
}

/**
 * 扩展词典导入结果。
 * imported=true 表示已写入（含 OVERWRITE 覆盖）；skipped=true 表示因 SKIP 策略未写入；
 * sourceId 为已写入/已存在词典 id（未写入且不存在时为 null）；entryCount 为该词典当前/已写入词条数。
 */
data class DictImportResult(
    val sourceId: Long?,
    val imported: Boolean,
    val skipped: Boolean,
    val entryCount: Int,
    val reason: String? = null,
)

/** 扩展词典命中：source 为来源词典，entry 为命中的主词条。 */
data class DictHit(
    val source: DictSource,
    val entry: DictEntry,
)

/** 查词历史条目（lookup_history 行）；按 looked_at 倒序。 */
data class LookupHistoryItem(
    val query: String,
    val lookedAt: Long,
)

/** 查词收藏条目（lookup_favorite 行）。 */
data class LookupFavorite(
    val query: String,
    val addedAt: Long,
)

/** 在线查词缓存条目（online_lookup_cache 行）；resultJson 为 OnlineLookupResult 的 JSON 序列化。 */
data class OnlineCacheEntry(
    val queryLc: String,
    val resultJson: String,
    val fetchedAt: Long,
)

/** 在线查词单条释义组（A12 解析结果、A11b 在线卡片展示）。 */
data class OnlineMeaning(
    val partOfSpeech: String = "",
    val definitions: List<String> = emptyList(),
)

/**
 * 在线查词结果（仅作“在线释义，仅供参考”展示并缓存）。
 * sourceName：数据来源标识（如接口名）；fetchedAt：抓取时间 epoch 毫秒。
 */
data class OnlineLookupResult(
    val query: String,
    val phonetic: String = "",
    val meanings: List<OnlineMeaning> = emptyList(),
    val sourceName: String = "",
    val fetchedAt: Long = 0,
)
