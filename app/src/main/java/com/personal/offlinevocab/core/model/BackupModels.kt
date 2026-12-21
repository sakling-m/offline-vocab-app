package com.personal.offlinevocab.core.model

/** 当前备份 JSON 版本（v2.2：schema_version = 3）。 */
const val BACKUP_SCHEMA_VERSION = 3

/** 备份/导入涉及的用户区数据计数。 */
data class BackupCounts(
    val studyStates: Int = 0,
    val reviewLogs: Int = 0,
    val dailyStats: Int = 0,
    val notebookItems: Int = 0,
    val notes: Int = 0,
    val settings: Int = 0,
    val customBooks: Int = 0,
    val customBookWords: Int = 0,
    val bookProgress: Int = 0,
    val dictSources: Int = 0,
    val lookupHistory: Int = 0,
    val lookupFavorites: Int = 0,
)

/**
 * 导出结果（A14b UI 负责通过 SAF 把 json 写入用户选择的位置）。
 * fileName 建议形如 offline-vocab-backup-YYYYMMDD-HHmm.json；schemaVersion 固定为 BACKUP_SCHEMA_VERSION。
 * 备份内容：用户区数据 + 自定义词书的 spelling/释义 + dict_source 元数据 + 查词历史/收藏；
 * 不包含扩展词典正文（dict_entry）与在线缓存。
 */
data class BackupExportResult(
    val fileName: String,
    val json: String,
    val schemaVersion: Int = BACKUP_SCHEMA_VERSION,
    val exportedAt: Long = 0,
    val counts: BackupCounts = BackupCounts(),
)

/** 导入预检结果；valid=false 时 errors 给出原因，导入必须被拒绝且不得改动现有数据。 */
data class BackupPrecheck(
    val valid: Boolean,
    val schemaVersion: Int? = null,
    val exportedAt: Long? = null,
    val appVersion: String? = null,
    val counts: BackupCounts = BackupCounts(),
    val errors: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
)

/**
 * 导入模式。
 * REPLACE：在单个事务中替换用户区数据（学习状态/日志/统计/生词本/笔记/设置/词书进度/自定义词书/
 * 查词历史收藏/扩展词典元数据），任何失败整体回滚；扩展词典正文（dict_entry）不随备份删除或覆盖。
 * MERGE：按主键或自然键合并，冲突项以备份内容为准；不删除备份中未出现的现有数据。
 */
enum class BackupImportMode {
    REPLACE,
    MERGE,
}

/** 导入报告；success=false 时 errors 说明原因，现有数据保持导入前状态。 */
data class BackupImportReport(
    val success: Boolean,
    val mode: BackupImportMode,
    val imported: BackupCounts = BackupCounts(),
    val errors: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
)
