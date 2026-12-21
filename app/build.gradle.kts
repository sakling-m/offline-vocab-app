import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.net.URI

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)   // AGP 9：不要再加 org.jetbrains.kotlin.android
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.personal.offlinevocab"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "com.personal.offlinevocab"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += "arm64-v8a" }   // 目标设备仅 iQOO 13（arm64-v8a）
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
    androidResources { noCompress += "db" }

    // 电脑端 JVM 测试：Robolectric 需要 Android 资源与 assets（含首启 dict.db），无需真机/模拟器
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

// Robolectric 首次运行会下载 android-all-instrumented；使用国内镜像并沿用本机代理环境变量
tasks.withType<Test>().configureEach {
    systemProperty("robolectric.dependency.repo.id", "aliyun")
    systemProperty("robolectric.dependency.repo.url", "https://maven.aliyun.com/repository/public")
    val proxy = System.getenv("HTTPS_PROXY") ?: System.getenv("https_proxy")
        ?: System.getenv("HTTP_PROXY") ?: System.getenv("http_proxy")
    if (!proxy.isNullOrBlank()) {
        runCatching {
            val uri = URI(proxy)
            if (uri.host != null && uri.port > 0) {
                systemProperty("https.proxyHost", uri.host)
                systemProperty("https.proxyPort", uri.port.toString())
                systemProperty("http.proxyHost", uri.host)
                systemProperty("http.proxyPort", uri.port.toString())
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)

    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.robolectric)
    // 纯 JVM 单测（非 Robolectric）读取 fsrs_golden.json 需要真实 org.json 实现
    testImplementation(libs.json)
    // A06：电脑端 Robolectric + Compose 渲染/交互测试（版本由既有 Compose BOM 管理，仅测试配置）
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
