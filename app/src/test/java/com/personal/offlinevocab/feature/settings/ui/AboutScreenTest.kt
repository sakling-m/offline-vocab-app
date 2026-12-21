package com.personal.offlinevocab.feature.settings.ui

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.feature.settings.domain.AboutInfo
import com.personal.offlinevocab.feature.settings.domain.AppVersionInfo
import com.personal.offlinevocab.feature.settings.existsText
import com.personal.offlinevocab.feature.settings.waitForTag
import com.personal.offlinevocab.feature.settings.waitForTagText
import com.personal.offlinevocab.ui.components.LiquidGlassBackground
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A14b 关于页 Robolectric + Compose 测试：离线/隐私声明、ECDICT（含 wordroot）/Tatoeba/FSRS 许可、
 * 扩展词典版权声明（不内置第三方词典、版权归原作者）、版本信息与返回回调。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h2600dp-mdpi")
class AboutScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun aboutRoute_rendersOfflineStatementLicensesExtensionPolicyVersion_andBack() {
        var backCalls = 0
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    AboutRoute(
                        onBack = { backCalls++ },
                        appVersion = AppVersionInfo("9.9.9", 42),
                    )
                }
            }
        }
        composeRule.waitForTag(AboutTags.SCREEN)
        composeRule.onNodeWithTag(AboutTags.SCREEN).assertIsDisplayed()
        composeRule.onNodeWithTag(AboutTags.OFFLINE_STATEMENT).assertIsDisplayed()
        composeRule.waitForTagText(
            AboutTags.OFFLINE_STATEMENT,
            "核心离线可用、联网仅增强、不登录不收集数据",
        )
        composeRule.waitForTagText(AboutTags.OFFLINE_DETAIL, "飞行模式", substring = true)

        composeRule.waitForTagText(AboutTags.LICENSE_ECDICT, "ECDICT", substring = true)
        composeRule.waitForTagText(AboutTags.LICENSE_ECDICT, "MIT", substring = true)
        composeRule.waitForTagText(AboutTags.LICENSE_ECDICT, "wordroot", substring = true)
        composeRule.waitForTagText(AboutTags.LICENSE_ECDICT, "内置词库仅 ECDICT", substring = true)
        composeRule.waitForTagText(AboutTags.LICENSE_TATOEBA, "Tatoeba", substring = true)
        composeRule.waitForTagText(AboutTags.LICENSE_TATOEBA, "CC-BY 2.0 FR", substring = true)
        composeRule.waitForTagText(AboutTags.LICENSE_TATOEBA, "当前版本未内置", substring = true)
        composeRule.waitForTagText(AboutTags.LICENSE_FSRS, "FSRS", substring = true)
        composeRule.waitForTagText(AboutTags.LICENSE_FSRS, "MIT", substring = true)
        composeRule.waitForTagText(AboutTags.LICENSE_FSRS, "py-fsrs", substring = true)

        composeRule.waitForTagText(AboutTags.EXTENSION_POLICY, "扩展词典由用户自行导入", substring = true)
        composeRule.waitForTagText(AboutTags.EXTENSION_POLICY, "版权归原词典作者", substring = true)
        composeRule.waitForTagText(AboutTags.EXTENSION_POLICY, "不内置任何第三方版权词典内容", substring = true)
        composeRule.waitForTagText(AboutTags.PRIVACY, "不登录账号", substring = true)
        composeRule.waitForTagText(AboutTags.PRIVACY, "不上传学习数据", substring = true)
        composeRule.waitForTagText(AboutTags.PRIVACY, "不申请存储读写权限", substring = true)
        composeRule.waitForTagText(AboutTags.VERSION, "版本 9.9.9（构建 42）", substring = true)
        composeRule.waitForTagText(AboutTags.ORIGINAL_NOTE, "不使用、不搬运原版 App", substring = true)

        // 关于页文案不出现原版 App 名称。
        assertTrue(!composeRule.existsText("不背单词", substring = true))
        assertTrue(!composeRule.existsText("BeiWords", substring = true))

        composeRule.onNodeWithTag(AboutTags.BACK).performClick()
        composeRule.waitUntil(2_000) { backCalls == 1 }
        assertEquals(1, backCalls)
    }

    @Test
    fun aboutRoute_withoutInjectedVersion_readsPackageManagerOrFallback() {
        val version = readAppVersion(context)
        assertTrue(version.versionName.isNotBlank())
        assertTrue(version.versionCode > 0)

        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    AboutRoute(onBack = {})
                }
            }
        }
        composeRule.waitForTag(AboutTags.SCREEN)
        composeRule.waitForTagText(AboutTags.VERSION, "版本 ", substring = true)
        composeRule.waitForTagText(AboutTags.VERSION, "（构建 ", substring = true)
        composeRule.onNodeWithTag(AboutTags.VERSION).performScrollTo()
        composeRule.onNodeWithText("应用名称：${AboutInfo.APP_NAME}").assertIsDisplayed()
    }
}
