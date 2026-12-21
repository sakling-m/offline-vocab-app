package com.personal.offlinevocab.feature.settings.ui

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException

/** A14b SAF 文件读写边界测试（Robolectric ContentResolver + 本地 file uri，不起系统选择器）。 */
@RunWith(RobolectricTestRunner::class)
class SafBackupFileIoTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun writeReadAndDisplayName_roundTripUtf8Text() {
        val file = File(context.cacheDir, "offline-vocab-test-backup.json")
        if (file.exists()) file.delete()
        val io = SafBackupFileIo(context)
        val handle = Uri.fromFile(file).toString()
        val json = "{\"title\":\"我的词书\",\"value\":1}"
        io.writeText(handle, json)
        assertEquals(json, file.readText(Charsets.UTF_8))
        assertEquals(json, io.readText(handle))
        assertEquals("offline-vocab-test-backup.json", io.displayName(handle))

        io.writeText(handle, "覆盖内容")
        assertEquals("覆盖内容", io.readText(handle))
    }

    @Test
    fun readMissingFile_throwsIOExceptionWithMessage() {
        val io = SafBackupFileIo(context)
        val missing = Uri.fromFile(File(context.cacheDir, "does-not-exist-12345.json")).toString()
        try {
            io.readText(missing)
            fail("expected IOException")
        } catch (e: IOException) {
            assertTrue(!e.message.isNullOrBlank())
        }
    }
}
