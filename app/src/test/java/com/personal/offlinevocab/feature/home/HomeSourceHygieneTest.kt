package com.personal.offlinevocab.feature.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A14a 静态约束检查（纯 JVM）：首页主源码不得复制统计 SQL / 访问数据库实体 / 联网 / 使用环境时间或随机数 /
 * 引入根主题或其它功能页实现。
 */
class HomeSourceHygieneTest {

    private fun homeMainDir(): File {
        val candidates = listOf(
            File("src/main/java/com/personal/offlinevocab/feature/home"),
            File("app/src/main/java/com/personal/offlinevocab/feature/home"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("feature/home main source dir not found from ${File(".").absolutePath}")
    }

    private fun homeMainSources(): List<Pair<String, String>> {
        val dir = homeMainDir()
        val files = dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.sortedBy { it.path }.toList()
        assertTrue("feature/home main sources should not be empty", files.isNotEmpty())
        return files.map { file -> file.relativeTo(dir).path to file.readText() }
    }

    @Test
    fun homeMainSources_doNotAccessDatabaseSqlNetworkAmbientTimeOrRandom() {
        val forbidden = listOf(
            "core.database",
            "androidx.room",
            "rawQuery",
            "SELECT ",
            "core.network",
            "java.net",
            "HttpURLConnection",
            "System.currentTimeMillis",
            "Math.random",
            "kotlin.random",
            "java.util.Random",
        )
        val hits = homeMainSources().flatMap { (name, text) ->
            forbidden.filter { token -> text.contains(token) }.map { token -> "$name -> $token" }
        }
        assertTrue("feature/home main sources must stay offline and repository-only: $hits", hits.isEmpty())
    }

    @Test
    fun homeMainSources_doNotIncludeRootThemeNavigationOrOtherFeatureScreens() {
        val forbidden = listOf(
            "OfflineVocabTheme",
            "NavController",
            "androidx.compose.material3.Card",
            "feature.learn",
            "feature.review",
            "feature.wordlist",
            "feature.lookup",
            "feature.settings",
            "INTERNET",
        )
        val hits = homeMainSources().flatMap { (name, text) ->
            forbidden.filter { token -> text.contains(token) }.map { token -> "$name -> $token" }
        }
        assertTrue("feature/home should not depend on root theme/other feature implementations: $hits", hits.isEmpty())
        assertFalse(hits.any { it.contains("feature.home") })
        // 主源码确实存在且依赖 A07 学习入口契约与共享仓库接口。
        val allText = homeMainSources().joinToString("\n") { it.second }
        assertTrue(allText.contains("LearningEntryContract.prepareLearning"))
        assertTrue(allText.contains("observeHomeOverview"))
    }
}
