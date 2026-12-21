package com.personal.offlinevocab.feature.settings.ui

import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.personal.offlinevocab.feature.settings.domain.AboutInfo
import com.personal.offlinevocab.feature.settings.domain.AppVersionInfo
import com.personal.offlinevocab.feature.word.ui.WordSection
import com.personal.offlinevocab.feature.word.ui.WordTopBar

/**
 * A14b 关于页路由入口（A15 在 `Routes.ABOUT = "about"` 注册；由设置页 `SettingsRoute.onOpenAbout` 打开）。
 *
 * 页面不含根主题与页面根背景（由 A15 外层 `SettingsTheme + LiquidGlassBackground` 包裹），
 * 自带 `statusBarsPadding()` 与底部 28dp 留白；全部声明为本地静态文案，不要求外链或联网。
 *
 * @param onBack 返回回调（A15 映射 `navController.popBackStack()`）。
 * @param modifier 根修饰符。
 * @param appVersion 可注入版本信息（测试用）；null 时从 PackageManager 读取，失败回退构建默认值 0.1.0（构建 1）。
 */
@Composable
fun AboutRoute(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    appVersion: AppVersionInfo? = null,
) {
    val context = LocalContext.current
    val version = appVersion ?: remember(context) { readAppVersion(context) }
    AboutContent(
        version = version,
        onBack = onBack,
        modifier = modifier,
    )
}

/** 读取应用版本（PackageManager 的 versionName/versionCode；不可得/非正数时回退 AboutInfo 默认值）。 */
internal fun readAppVersion(context: Context): AppVersionInfo {
    return runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val name = info.versionName?.trim()?.takeIf { it.isNotEmpty() } ?: AboutInfo.FALLBACK_VERSION_NAME
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        AppVersionInfo(
            versionName = name,
            versionCode = if (code > 0L) code else AboutInfo.FALLBACK_VERSION_CODE,
        )
    }.getOrElse {
        AppVersionInfo(AboutInfo.FALLBACK_VERSION_NAME, AboutInfo.FALLBACK_VERSION_CODE)
    }
}

/**
 * 关于页无状态内容（供测试、预览与复用）：
 * 离线/隐私声明、ECDICT（MIT，含 wordroot）/Tatoeba（CC-BY 2.0 FR，按实际启用口径）/FSRS（MIT）许可、
 * 扩展词典与版权声明、隐私与权限、版本信息、原版内容说明。
 */
@Composable
fun AboutContent(
    version: AppVersionInfo,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag(AboutTags.SCREEN),
    ) {
        WordTopBar(
            title = "关于",
            subtitle = AboutInfo.ABOUT_SUBTITLE,
            onBack = onBack,
            backTestTag = AboutTags.BACK,
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            WordSection(title = "离线与隐私声明", tag = AboutTags.OFFLINE_STATEMENT) {
                Text(
                    text = AboutInfo.OFFLINE_STATEMENT,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.primary,
                )
                Text(
                    text = AboutInfo.OFFLINE_DETAIL,
                    modifier = Modifier.testTag(AboutTags.OFFLINE_DETAIL),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                )
            }
            WordSection(title = "数据来源与许可", tag = AboutTags.LICENSES) {
                LicenseText(
                    text = AboutInfo.LICENSE_ECDICT,
                    tag = AboutTags.LICENSE_ECDICT,
                )
                LicenseText(
                    text = AboutInfo.LICENSE_TATOEBA,
                    tag = AboutTags.LICENSE_TATOEBA,
                )
                LicenseText(
                    text = AboutInfo.LICENSE_FSRS,
                    tag = AboutTags.LICENSE_FSRS,
                )
            }
            WordSection(title = "扩展词典与版权", tag = AboutTags.EXTENSION_POLICY) {
                Text(
                    text = AboutInfo.EXTENSION_POLICY,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                )
            }
            WordSection(title = "隐私与权限", tag = AboutTags.PRIVACY) {
                Text(
                    text = AboutInfo.PRIVACY,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                )
            }
            WordSection(title = "版本信息", tag = AboutTags.VERSION) {
                Text(
                    text = "版本 ${version.versionName}（构建 ${version.versionCode}）",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = "应用名称：${AboutInfo.APP_NAME}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                )
            }
            WordSection(title = "内容说明", tag = AboutTags.ORIGINAL_NOTE) {
                Text(
                    text = AboutInfo.ORIGINAL_CONTENT_NOTE,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LicenseText(text: String, tag: String) {
    Text(
        text = text,
        modifier = Modifier.testTag(tag),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
