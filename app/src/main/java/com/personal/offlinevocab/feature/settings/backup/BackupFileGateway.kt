package com.personal.offlinevocab.feature.settings.backup

/**
 * A14b 备份文件的用户选择与读写边界（纯接口，不依赖 Android Context）。
 *
 * 生产实现由设置路由层使用 SAF（ActivityResultContracts.CreateDocument / OpenDocument）+
 * ContentResolver 完成；ViewModel 只通过本接口选择保存位置/读取内容，不持有 Context。
 * 测试可注入内存 Fake（脚本化取消、IO 失败等），从而覆盖导出取消/失败与导入读取失败路径。
 *
 * handle 为不透明字符串（生产为 SAF uri 字符串），仅在对应 Gateway 实例内有意义。
 */
interface BackupFileGateway {
    /** 让用户选择导出保存位置；返回 handle，用户取消返回 null。由主线程调用。 */
    suspend fun pickExportTarget(suggestedFileName: String): String?

    /** 让用户选择要导入的备份文件；返回 handle，用户取消返回 null。由主线程调用。 */
    suspend fun pickImportSource(): String?

    /** 把 UTF-8 JSON 文本写入 handle 对应位置；失败抛异常（在 IO 调度器调用）。 */
    suspend fun writeText(handle: String, text: String)

    /** 读取 handle 对应文件的 UTF-8 文本；失败抛异常（在 IO 调度器调用）。 */
    suspend fun readText(handle: String): String

    /** 可选的展示文件名（如 SAF DISPLAY_NAME）；不可得时返回 null，由调用方回退。 */
    fun displayName(handle: String): String? = null
}
