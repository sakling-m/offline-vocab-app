package com.personal.offlinevocab.feature.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A14b 静态约束检查（纯 JVM）：
 * - 设置页/ViewModel/domain 不直接访问 DAO/SQL（仅 backup 数据层经 core.database 的 DAO 读写全表数据）；
 * - 全部 feature/settings 主源码不联网、不依赖 core.network、不使用环境时间/随机数、不写 SQL 字符串、
 *   不含根主题/NavController/Material Card、不实现/依赖其它功能模块内部实现（仅复用明确允许的共享组件）。
 */
class SettingsSourceHygieneTest {

    private fun settingsMainDir(): File {
        val candidates = listOf(
            File("src/main/java/com/personal/offlinevocab/feature/settings"),
            File("app/src/main/java/com/personal/offlinevocab/feature/settings"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("feature/settings main source dir not found from ${File(".").absolutePath}")
    }

    private fun settingsMainSources(): List<Pair<String, String>> {
        val dir = settingsMainDir()
        val files = dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.sortedBy { it.path }.toList()
        assertTrue("feature/settings main sources should not be empty", files.isNotEmpty())
        return files.map { file ->
            file.relativeTo(dir).path.replace('\\', '/') to stripComments(file.readText())
        }
    }

    /** 去掉 KDoc/块注释（支持嵌套）与行注释，仅保留代码与字符串字面量用于约束扫描。 */
    private fun stripComments(source: String): String {
        val out = StringBuilder(source.length)
        var i = 0
        var inString = false
        var inChar = false
        var inLineComment = false
        var blockDepth = 0
        while (i < source.length) {
            val c = source[i]
            val next = if (i + 1 < source.length) source[i + 1] else '\u0000'
            when {
                inLineComment -> {
                    if (c == '\n') {
                        inLineComment = false
                        out.append(c)
                    }
                    i++
                }
                blockDepth > 0 -> {
                    if (c == '/' && next == '*') {
                        blockDepth++
                        i += 2
                    } else if (c == '*' && next == '/') {
                        blockDepth--
                        i += 2
                    } else {
                        if (c == '\n') out.append('\n')
                        i++
                    }
                }
                inString -> {
                    out.append(c)
                    if (c == '\\' && i + 1 < source.length) {
                        out.append(source[i + 1])
                        i += 2
                    } else {
                        if (c == '"') inString = false
                        i++
                    }
                }
                inChar -> {
                    out.append(c)
                    if (c == '\\' && i + 1 < source.length) {
                        out.append(source[i + 1])
                        i += 2
                    } else {
                        if (c == '\'') inChar = false
                        i++
                    }
                }
                c == '"' -> {
                    inString = true
                    out.append(c)
                    i++
                }
                c == '\'' -> {
                    inChar = true
                    out.append(c)
                    i++
                }
                c == '/' && next == '/' -> {
                    inLineComment = true
                    i += 2
                }
                c == '/' && next == '*' -> {
                    blockDepth = 1
                    i += 2
                }
                else -> {
                    out.append(c)
                    i++
                }
            }
        }
        return out.toString()
    }

    @Test
    fun allSettingsSources_stayOfflineWithoutSqlAmbientTimeRandomOrRootTheme() {
        val forbidden = listOf(
            "core.network",
            "java.net",
            "HttpURLConnection",
            "OkHttp",
            "System.currentTimeMillis",
            "Math.random",
            "kotlin.random",
            "java.util.Random",
            "OfflineVocabTheme",
            "NavController",
            "androidx.compose.material3.Card",
            "feature.home",
            "feature.lookup",
            "feature.wordlist",
            "feature.learn",
            "feature.review",
            "rawQuery",
            "execSQL",
            "SELECT ",
            "INSERT INTO",
            "DELETE FROM",
            "UPDATE ",
            "android.permission",
        )
        val hits = settingsMainSources().flatMap { (name, text) ->
            forbidden.filter { token -> text.contains(token) }.map { token -> "$name -> $token" }
        }
        assertTrue("feature/settings main sources must stay offline/repository-only: $hits", hits.isEmpty())
    }

    @Test
    fun settingsUiDomainAndViewModel_doNotTouchDatabaseOrSettingDaoOrAndroidContext() {
        val dbForbidden = listOf("core.database", "androidx.room", "SettingDao", "SettingEntity")
        val scoped = settingsMainSources().filterNot { (name, _) -> name.startsWith("backup/") }
        assertTrue(scoped.isNotEmpty())
        val dbHits = scoped.flatMap { (name, text) ->
            dbForbidden.filter { token -> text.contains(token) }.map { token -> "$name -> $token" }
        }
        assertTrue("settings UI/ViewModel/domain must use SettingsRepository/BackupService only: $dbHits", dbHits.isEmpty())

        // ViewModel 与 domain 纯 Kotlin，不持有 Android Context / SAF / ActivityResult。
        val androidForbidden = listOf(
            "android.content.Context",
            "LocalContext",
            "ContentResolver",
            "android.net.Uri",
            "androidx.activity",
        )
        val pureKotlin = settingsMainSources().filter { (name, _) ->
            name.startsWith("backup/") || name.startsWith("domain/") || name == "ui/SettingsViewModel.kt"
        }
        assertTrue(pureKotlin.isNotEmpty())
        val androidHits = pureKotlin.flatMap { (name, text) ->
            androidForbidden.filter { token -> text.contains(token) }.map { token -> "$name -> $token" }
        }
        assertTrue("ViewModel/domain/backup data layer must not hold Android Context or use SAF: $androidHits", androidHits.isEmpty())

        // backup 数据层（纯 Kotlin + Room DAO）也不得引用 Android Context/SAF 或网络。
        val backupSources = settingsMainSources().filter { (name, _) -> name.startsWith("backup/") }
        assertTrue(backupSources.isNotEmpty())
        val backupForbidden = listOf(
            "android.content.Context",
            "LocalContext",
            "ContentResolver",
            "android.net.Uri",
            "androidx.activity",
            "java.net",
        )
        val backupHits = backupSources.flatMap { (name, text) ->
            backupForbidden.filter { token -> text.contains(token) }.map { token -> "$name -> $token" }
        }
        assertTrue("backup data layer must stay Android-free: $backupHits", backupHits.isEmpty())
    }

    @Test
    fun settingsSources_onlyReuseAllowlistedSharedComponents() {
        val allowedImports = setOf(
            "import com.personal.offlinevocab.feature.library.ui.GlassTextField",
            "import com.personal.offlinevocab.feature.library.ui.LibraryConfirmDialog",
            "import com.personal.offlinevocab.feature.library.ui.LibraryInfoRow",
            "import com.personal.offlinevocab.feature.word.ui.NoticeBanner",
            "import com.personal.offlinevocab.feature.word.ui.WordPillButton",
            "import com.personal.offlinevocab.feature.word.ui.WordPillKind",
            "import com.personal.offlinevocab.feature.word.ui.WordSection",
            "import com.personal.offlinevocab.feature.word.ui.WordTopBar",
        )
        val violations = mutableListOf<String>()
        settingsMainSources().forEach { (name, text) ->
            text.lineSequence().map { it.trim() }.filter { it.startsWith("import com.personal.offlinevocab.feature.") }
                .forEach { line ->
                    val normalized = line.removeSuffix(" as something")
                    val allowed = normalized in allowedImports ||
                        normalized.startsWith("import com.personal.offlinevocab.feature.settings.")
                    if (!allowed) violations += "$name -> $normalized"
                }
        }
        assertTrue("unexpected cross-feature imports: $violations", violations.isEmpty())
    }

    @Test
    fun settingsMainSources_useExpectedContractsAndImplementBackupService() {
        val sources = settingsMainSources().associate { it.first to it.second }
        val all = sources.values.joinToString("\n")
        assertTrue(all.contains("settingsRepository.observeSettings()"))
        assertTrue(all.contains("settingsRepository.setDailyNew"))
        assertTrue(all.contains("settingsRepository.setThemeMode"))
        assertTrue(all.contains("settingsRepository.setFontScale"))
        assertTrue(all.contains("settingsRepository.setFontFamily"))
        assertTrue(all.contains("settingsRepository.setOnlineLookupEnabled"))
        assertTrue(all.contains("settingsRepository.setOnlineLookupAuto"))
        assertTrue(all.contains("backupService.export"))
        assertTrue(all.contains("backupService.precheck"))
        assertTrue(all.contains("backupService.import"))
        assertTrue(all.contains(": BackupService"))
        assertTrue(all.contains("CreateDocument"))
        assertTrue(all.contains("OpenDocument"))
        assertTrue(all.contains("核心离线可用、联网仅增强、不登录不收集数据"))
        assertTrue(all.contains("wordroot"))
        assertTrue(all.contains("CC-BY 2.0 FR"))
        assertTrue(all.contains("FSRS"))
        // 关于页与设置页均不自带根主题。
        assertFalse(all.contains("OfflineVocabTheme("))
        // SettingsViewModel 不持有 Context；备份文件选择经 BackupFileGateway。
        val vm = sources["ui/SettingsViewModel.kt"] ?: error("SettingsViewModel.kt missing")
        assertTrue(vm.contains("BackupFileGateway"))
        assertFalse(vm.contains("android.content"))
        assertFalse(vm.contains("androidx.activity"))
        val backupImpl = sources["backup/BackupServiceImpl.kt"] ?: error("BackupServiceImpl.kt missing")
        assertTrue(backupImpl.contains("db.withTransaction"))
        assertTrue(backupImpl.contains("BackupJsonCodec"))
        assertFalse(backupImpl.contains("clearSources"))
    }
}
