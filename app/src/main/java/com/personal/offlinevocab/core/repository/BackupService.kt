package com.personal.offlinevocab.core.repository

import com.personal.offlinevocab.core.model.BackupExportResult
import com.personal.offlinevocab.core.model.BackupImportMode
import com.personal.offlinevocab.core.model.BackupImportReport
import com.personal.offlinevocab.core.model.BackupPrecheck

/**
 * JSON v3 备份服务接口（A14b 实现；A14b UI/A15 消费）。
 * 不直接做文件读写：UI 通过 SAF 选择文件后把 JSON 文本交给本接口，导出同理。
 */
interface BackupService {
    /**
     * 导出当前数据为 JSON v3 字符串（不写文件）。
     * includeLookupHistory=false 时不包含查词历史（收藏与词典元数据始终包含）。
     * 不包含扩展词典正文（dict_entry）与在线查词缓存。
     */
    suspend fun export(includeLookupHistory: Boolean = true): BackupExportResult

    /**
     * 预检（不修改任何数据）：解析 JSON、校验 schema_version 与字段结构。
     * schema_version != 3 或 JSON 损坏时 valid=false 并在 errors 中给出原因；
     * 旧版本不兼容必须明确报错，不能清空或改动现有数据。
     */
    suspend fun precheck(json: String): BackupPrecheck

    /**
     * 导入备份（先做与 precheck 相同的校验；校验失败直接返回 success=false 且不改动任何数据）。
     * 实际写入在单个事务中完成，失败整体回滚并返回 success=false。
     * REPLACE / MERGE 语义见 BackupImportMode 注释。
     */
    suspend fun import(
        json: String,
        mode: BackupImportMode = BackupImportMode.MERGE,
    ): BackupImportReport
}
