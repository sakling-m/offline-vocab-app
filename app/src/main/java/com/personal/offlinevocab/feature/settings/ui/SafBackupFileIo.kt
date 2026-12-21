package com.personal.offlinevocab.feature.settings.ui

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.personal.offlinevocab.feature.settings.backup.BackupFileGateway
import kotlinx.coroutines.CompletableDeferred
import java.io.IOException

/**
 * SAF 文件读写实现（URL 选择由 [rememberSafBackupFileGateway] 通过 ActivityResultContracts 完成）：
 * - 读取：ContentResolver.openInputStream → UTF-8 文本；
 * - 写入：ContentResolver.openOutputStream（先 "wt" 截断模式，不支持时回退默认模式）→ UTF-8 文本；
 * - 显示名：OpenableColumns.DISPLAY_NAME，回退 uri.lastPathSegment。
 * 不申请存储权限；所有方法为阻塞调用，由 ViewModel 在注入的 ioDispatcher 上调用。
 */
internal class SafBackupFileIo(context: Context) {
    private val resolver: ContentResolver = context.applicationContext.contentResolver

    fun readText(handle: String): String {
        val uri = Uri.parse(handle)
        val stream = resolver.openInputStream(uri) ?: throw IOException("无法读取所选文件")
        return stream.use { it.readBytes() }.toString(Charsets.UTF_8)
    }

    fun writeText(handle: String, text: String) {
        val uri = Uri.parse(handle)
        val stream = runCatching { resolver.openOutputStream(uri, "wt") }.getOrNull()
            ?: runCatching { resolver.openOutputStream(uri) }.getOrNull()
            ?: throw IOException("无法写入所选文件")
        stream.use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
        }
    }

    fun displayName(handle: String): String? {
        val uri = Uri.parse(handle)
        if (uri.scheme == "file") {
            val path = uri.path ?: return null
            return path.substringAfterLast('/').substringAfterLast('\\').takeIf { it.isNotEmpty() }
        }
        return runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index) else null
            }
        }.getOrNull() ?: uri.lastPathSegment
    }
}

/**
 * 生产用 SAF 备份文件网关：CreateDocument（导出，application/json）与 OpenDocument（导入，任意 MIME 类型）。
 * 选择器在组合内通过 ActivityResultContracts 启动；取消时回调 null；选中后把 uri 字符串作为 handle 返回。
 * 文件读写委托给 [SafBackupFileIo]（不持有 Activity Context，使用 applicationContext）。
 */
@Composable
internal fun rememberSafBackupFileGateway(): BackupFileGateway {
    val context = LocalContext.current.applicationContext
    val io = remember(context) { SafBackupFileIo(context) }
    var pendingCreate by remember { mutableStateOf<CompletableDeferred<String?>?>(null) }
    var pendingOpen by remember { mutableStateOf<CompletableDeferred<String?>?>(null) }

    val createLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val deferred = pendingCreate
        pendingCreate = null
        deferred?.complete(uri?.toString())
    }
    val openLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val deferred = pendingOpen
        pendingOpen = null
        deferred?.complete(uri?.toString())
    }
    val createRef = rememberUpdatedState(createLauncher)
    val openRef = rememberUpdatedState(openLauncher)

    return remember(io) {
        object : BackupFileGateway {
            override suspend fun pickExportTarget(suggestedFileName: String): String? {
                val deferred = CompletableDeferred<String?>()
                pendingCreate = deferred
                try {
                    createRef.value.launch(suggestedFileName)
                } catch (e: Exception) {
                    if (pendingCreate === deferred) pendingCreate = null
                    throw e
                }
                return deferred.await()
            }

            override suspend fun pickImportSource(): String? {
                val deferred = CompletableDeferred<String?>()
                pendingOpen = deferred
                try {
                    openRef.value.launch(arrayOf("*/*"))
                } catch (e: Exception) {
                    if (pendingOpen === deferred) pendingOpen = null
                    throw e
                }
                return deferred.await()
            }

            override suspend fun writeText(handle: String, text: String) = io.writeText(handle, text)

            override suspend fun readText(handle: String): String = io.readText(handle)

            override fun displayName(handle: String): String? = io.displayName(handle)
        }
    }
}
