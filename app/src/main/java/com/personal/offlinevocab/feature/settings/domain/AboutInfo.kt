package com.personal.offlinevocab.feature.settings.domain

/**
 * A14b 关于页静态文案/许可声明常量（M9 / 验收 27 / M7.6 合规）。
 * 不引用原版 App 名称、图标或内容；不要求外链或联网即可完整阅读。
 */
object AboutInfo {
    const val APP_NAME = "离线背单词"

    /** 与 app/build.gradle.kts 的 versionName/versionCode 保持一致的回退值（PackageManager 不可得时使用）。 */
    const val FALLBACK_VERSION_NAME = "0.1.0"
    const val FALLBACK_VERSION_CODE = 1L

    const val OFFLINE_STATEMENT = "核心离线可用、联网仅增强、不登录不收集数据"

    const val OFFLINE_DETAIL =
        "选书、学新词、复习、词表、生词本、本地查词与备份导出/导入均无需网络，飞行模式下核心学习闭环完整可用；" +
            "在线查词仅为可选增强，失败自动回退本地，不登录账号、不上传学习记录。"

    const val LICENSE_ECDICT =
        "ECDICT（MIT License，Copyright (c) 2025 Linwei）：内置词典与词根 wordroot 数据均来自 ECDICT 开源项目；" +
            "内置词库仅 ECDICT。"

    const val LICENSE_TATOEBA =
        "Tatoeba 例句（CC-BY 2.0 FR）：规划用于后续版本（P1），当前版本未内置任何 Tatoeba 例句数据；" +
            "启用后将按 CC-BY 2.0 FR 署名。"

    const val LICENSE_FSRS =
        "FSRS（MIT License）：间隔复习算法采用 FSRS-6，移植自开源项目 py-fsrs 6.3.4" +
            "（https://github.com/open-spaced-repetition/py-fsrs）。"

    const val EXTENSION_POLICY =
        "扩展词典由用户自行导入，App 不内置任何第三方版权词典内容；导入词典的版权归原词典作者所有，" +
            "请仅导入你有权使用的词库。扩展词典正文不进入备份文件，请自行保留原始词典文件。"

    const val PRIVACY =
        "不登录账号，不上传学习数据；备份文件仅写入或读取用户通过系统文件选择器指定的位置，不申请存储读写权限。" +
            "应用仅声明 INTERNET 与 ACCESS_NETWORK_STATE 权限用于可选的在线查词（默认未启用在线数据源，仅发送被查单词文本）。"

    const val ORIGINAL_CONTENT_NOTE =
        "本应用为个人自用的离线学习工具，不使用、不搬运原版 App 的名称、图标、词库、释义或内容。"

    const val RESERVED_SETTINGS_NOTE =
        "精简学习模式与每日提醒为后续版本预留，当前版本不提供开关。"

    const val ABOUT_SUBTITLE = "数据来源、许可与隐私声明"
}
