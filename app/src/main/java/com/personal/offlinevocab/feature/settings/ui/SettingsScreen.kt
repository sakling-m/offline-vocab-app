package com.personal.offlinevocab.feature.settings.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.BackupCounts
import com.personal.offlinevocab.core.model.BackupImportMode
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.repository.BackupService
import com.personal.offlinevocab.core.repository.LookupRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.feature.library.ui.LibraryConfirmDialog
import com.personal.offlinevocab.feature.library.ui.LibraryInfoRow
import com.personal.offlinevocab.feature.settings.backup.BackupFileGateway
import com.personal.offlinevocab.feature.settings.domain.AboutInfo
import com.personal.offlinevocab.feature.settings.domain.BackupExportPhase
import com.personal.offlinevocab.feature.settings.domain.BackupExportResultUi
import com.personal.offlinevocab.feature.settings.domain.BackupImportPhase
import com.personal.offlinevocab.feature.settings.domain.BackupUiState
import com.personal.offlinevocab.feature.settings.domain.FONT_FAMILY_OPTIONS
import com.personal.offlinevocab.feature.settings.domain.FONT_SCALE_PRESET_OPTIONS
import com.personal.offlinevocab.feature.settings.domain.LISTEN_INTERVAL_OPTIONS
import com.personal.offlinevocab.feature.settings.domain.SPEECH_RATE_OPTIONS
import com.personal.offlinevocab.feature.settings.domain.SettingsPhase
import com.personal.offlinevocab.feature.settings.domain.SettingsUiState
import com.personal.offlinevocab.feature.settings.domain.THEME_MODE_OPTIONS
import com.personal.offlinevocab.feature.settings.domain.backupCountsRows
import com.personal.offlinevocab.feature.settings.domain.backupExportErrorNotice
import com.personal.offlinevocab.feature.settings.domain.backupImportConfirmMessage
import com.personal.offlinevocab.feature.settings.domain.backupImportConfirmTitle
import com.personal.offlinevocab.feature.settings.domain.backupImportModeDescription
import com.personal.offlinevocab.feature.settings.domain.backupImportModeLabel
import com.personal.offlinevocab.feature.settings.domain.currentFontFamilyLabel
import com.personal.offlinevocab.feature.settings.domain.currentFontScaleDescription
import com.personal.offlinevocab.feature.settings.domain.fontScalePresetDetail
import com.personal.offlinevocab.feature.settings.domain.formatByteSize
import com.personal.offlinevocab.feature.settings.domain.speechRateLabel
import com.personal.offlinevocab.feature.settings.domain.themeModeLabel
import com.personal.offlinevocab.feature.word.ui.NoticeBanner
import com.personal.offlinevocab.feature.word.ui.WordPillButton
import com.personal.offlinevocab.feature.word.ui.WordPillKind
import com.personal.offlinevocab.feature.word.ui.WordSection
import com.personal.offlinevocab.feature.word.ui.WordTopBar
import com.personal.offlinevocab.ui.components.EmptyState
import com.personal.offlinevocab.ui.theme.AppFontFamily
import com.personal.offlinevocab.ui.theme.FontScalePreset
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/**
 * A14b 设置页路由入口（A15 在 `Routes.SETTINGS = "settings"` 注册；底部导航「设置」tab）。
 *
 * 页面不含根主题与页面根背景（由 A15 外层 `SettingsTheme + LiquidGlassBackground` 包裹），
 * 自带 `statusBarsPadding()` 与底部 28dp 留白；主题/字号/字体修改经 SettingsRepository 由外层
 * SettingsTheme 实时生效（不重启，重建后保持由持久化保证）。
 *
 * 文件保存/选择使用 SAF（[rememberSafBackupFileGateway]：CreateDocument / OpenDocument），
 * 不申请存储权限；测试可注入 [fileGateway]（Fake）绕过系统选择器并脚本化取消/IO 失败。
 *
 * @param settingsRepository 设置仓库（observeSettings / 各 setXxx）。
 * @param backupService 备份服务（JSON v3 导出/预检/导入）。
 * @param onOpenAbout 打开关于页（A15 映射 `Routes.ABOUT`）。
 * @param modifier 根修饰符。
 * @param onBack 可选返回回调（底部 tab 场景传 null；独立路由传 popBackStack）。
 * @param lookupRepository 可选；非空时显示「清空在线缓存」并调用 clearOnlineCache（不联网）。
 * @param clock 注入时钟（展示导出/预检时间，默认 [SystemAppClock]）。
 * @param ioDispatcher 仓库/备份/文件 IO 调度器（默认 [Dispatchers.IO]）。
 * @param fileGateway 备份文件选择/读写边界；null 时使用生产 SAF 实现。
 */
@Composable
fun SettingsRoute(
    settingsRepository: SettingsRepository,
    backupService: BackupService,
    onOpenAbout: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    lookupRepository: LookupRepository? = null,
    clock: AppClock = SystemAppClock(),
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    fileGateway: BackupFileGateway? = null,
) {
    val safGateway = if (fileGateway == null) rememberSafBackupFileGateway() else null
    val gateway = fileGateway ?: safGateway!!
    val settingsViewModel: SettingsViewModel = viewModel(
        key = "feature_settings",
        factory = viewModelFactory {
            initializer {
                SettingsViewModel(
                    settingsRepository = settingsRepository,
                    backupService = backupService,
                    fileGateway = gateway,
                    lookupRepository = lookupRepository,
                    clock = clock,
                    ioDispatcher = ioDispatcher,
                )
            }
        },
    )
    val state by settingsViewModel.state.collectAsStateWithLifecycle()
    SettingsContent(
        state = state,
        onRetry = settingsViewModel::onRetry,
        onOpenAbout = onOpenAbout,
        modifier = modifier,
        onBack = onBack,
        onDailyNewChange = settingsViewModel::onDailyNewChange,
        onSaveDailyNew = settingsViewModel::onSaveDailyNew,
        onDailyReviewLimitChange = settingsViewModel::onDailyReviewLimitChange,
        onSaveDailyReviewLimit = settingsViewModel::onSaveDailyReviewLimit,
        onPassStreakChange = settingsViewModel::onPassStreakChange,
        onAutoGraduateChange = settingsViewModel::onAutoGraduateChange,
        onSaveAutoGraduate = settingsViewModel::onSaveAutoGraduate,
        onAutoPronounceChange = settingsViewModel::onAutoPronounceChange,
        onShowEnglishDefinitionChange = settingsViewModel::onShowEnglishDefinitionChange,
        onSpeechRateChange = settingsViewModel::onSpeechRateChange,
        onThemeModeChange = settingsViewModel::onThemeModeChange,
        onFontScaleChange = settingsViewModel::onFontScaleChange,
        onFontFamilyChange = settingsViewModel::onFontFamilyChange,
        onListenIntervalChange = settingsViewModel::onListenIntervalChange,
        onListenKeepScreenOnChange = settingsViewModel::onListenKeepScreenOnChange,
        onOnlineLookupEnabledChange = settingsViewModel::onOnlineLookupEnabledChange,
        onOnlineLookupAutoChange = settingsViewModel::onOnlineLookupAutoChange,
        onClearOnlineCache = settingsViewModel::onClearOnlineCache,
        showClearOnlineCache = lookupRepository != null,
        onIncludeLookupHistoryChange = settingsViewModel::onIncludeLookupHistoryChange,
        onExportBackup = settingsViewModel::onExportBackup,
        onImportBackup = settingsViewModel::onImportBackup,
        onImportModeChange = settingsViewModel::onImportModeChange,
        onConfirmImport = settingsViewModel::onConfirmImport,
        onCancelPendingImport = settingsViewModel::onCancelPendingImport,
    )
}

/**
 * 设置页无状态内容（供测试、预览与复用）：按 [SettingsUiState.phase] 渲染 LOADING / ERROR（重试）/
 * CONTENT（学习、发音、主题与字体、听音、在线查词、备份与恢复、关于）。不访问仓库；动作全部经回调。
 */
@Composable
fun SettingsContent(
    state: SettingsUiState,
    onRetry: () -> Unit,
    onOpenAbout: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    onDailyNewChange: (String) -> Unit = {},
    onSaveDailyNew: () -> Unit = {},
    onDailyReviewLimitChange: (String) -> Unit = {},
    onSaveDailyReviewLimit: () -> Unit = {},
    onPassStreakChange: (Int) -> Unit = {},
    onAutoGraduateChange: (String) -> Unit = {},
    onSaveAutoGraduate: () -> Unit = {},
    onAutoPronounceChange: (Boolean) -> Unit = {},
    onShowEnglishDefinitionChange: (Boolean) -> Unit = {},
    onSpeechRateChange: (Float) -> Unit = {},
    onThemeModeChange: (ThemeMode) -> Unit = {},
    onFontScaleChange: (FontScalePreset) -> Unit = {},
    onFontFamilyChange: (AppFontFamily) -> Unit = {},
    onListenIntervalChange: (Int) -> Unit = {},
    onListenKeepScreenOnChange: (Boolean) -> Unit = {},
    onOnlineLookupEnabledChange: (Boolean) -> Unit = {},
    onOnlineLookupAutoChange: (Boolean) -> Unit = {},
    onClearOnlineCache: () -> Unit = {},
    showClearOnlineCache: Boolean = false,
    onIncludeLookupHistoryChange: (Boolean) -> Unit = {},
    onExportBackup: () -> Unit = {},
    onImportBackup: () -> Unit = {},
    onImportModeChange: (BackupImportMode) -> Unit = {},
    onConfirmImport: () -> Unit = {},
    onCancelPendingImport: () -> Unit = {},
) {
    var confirmImportVisible by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .imePadding()
            .testTag(SettingsTags.SCREEN),
    ) {
        WordTopBar(
            title = "设置",
            subtitle = "离线可用 · 设置保存在本机",
            onBack = onBack,
            backTestTag = SettingsTags.BACK,
        )
        if (!state.notice.isNullOrBlank()) {
            NoticeBanner(
                text = state.notice,
                tag = SettingsTags.NOTICE,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        when (state.phase) {
            SettingsPhase.LOADING -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag(SettingsTags.LOADING),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "正在加载设置…",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SettingsPhase.ERROR -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
                    .testTag(SettingsTags.ERROR),
            ) {
                EmptyState(
                    title = "设置加载失败",
                    message = state.errorMessage?.takeIf { it.isNotBlank() } ?: "读取设置时出错，请稍后重试",
                    actionLabel = "重试",
                    onAction = onRetry,
                )
            }
            SettingsPhase.CONTENT -> SettingsBody(
                state = state,
                onOpenAbout = onOpenAbout,
                onDailyNewChange = onDailyNewChange,
                onSaveDailyNew = onSaveDailyNew,
                onDailyReviewLimitChange = onDailyReviewLimitChange,
                onSaveDailyReviewLimit = onSaveDailyReviewLimit,
                onPassStreakChange = onPassStreakChange,
                onAutoGraduateChange = onAutoGraduateChange,
                onSaveAutoGraduate = onSaveAutoGraduate,
                onAutoPronounceChange = onAutoPronounceChange,
                onShowEnglishDefinitionChange = onShowEnglishDefinitionChange,
                onSpeechRateChange = onSpeechRateChange,
                onThemeModeChange = onThemeModeChange,
                onFontScaleChange = onFontScaleChange,
                onFontFamilyChange = onFontFamilyChange,
                onListenIntervalChange = onListenIntervalChange,
                onListenKeepScreenOnChange = onListenKeepScreenOnChange,
                onOnlineLookupEnabledChange = onOnlineLookupEnabledChange,
                onOnlineLookupAutoChange = onOnlineLookupAutoChange,
                onClearOnlineCache = onClearOnlineCache,
                showClearOnlineCache = showClearOnlineCache,
                onIncludeLookupHistoryChange = onIncludeLookupHistoryChange,
                onExportBackup = onExportBackup,
                onImportBackup = onImportBackup,
                onImportModeChange = onImportModeChange,
                onRequestConfirmImport = { confirmImportVisible = true },
                onCancelPendingImport = onCancelPendingImport,
            )
        }
    }

    val backup = state.backup
    if (confirmImportVisible && backup.importPhase == BackupImportPhase.PRECHECK_READY) {
        LibraryConfirmDialog(
            title = backupImportConfirmTitle(backup.importMode),
            message = backupImportConfirmMessage(backup.importMode),
            confirmLabel = if (backup.importMode == BackupImportMode.REPLACE) "确认替换" else "确认合并",
            dismissLabel = "取消",
            destructive = backup.importMode == BackupImportMode.REPLACE,
            onConfirm = {
                confirmImportVisible = false
                onConfirmImport()
            },
            onDismiss = { confirmImportVisible = false },
        )
    }
}

@Composable
private fun SettingsBody(
    state: SettingsUiState,
    onOpenAbout: () -> Unit,
    onDailyNewChange: (String) -> Unit,
    onSaveDailyNew: () -> Unit,
    onDailyReviewLimitChange: (String) -> Unit,
    onSaveDailyReviewLimit: () -> Unit,
    onPassStreakChange: (Int) -> Unit,
    onAutoGraduateChange: (String) -> Unit,
    onSaveAutoGraduate: () -> Unit,
    onAutoPronounceChange: (Boolean) -> Unit,
    onShowEnglishDefinitionChange: (Boolean) -> Unit,
    onSpeechRateChange: (Float) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onFontScaleChange: (FontScalePreset) -> Unit,
    onFontFamilyChange: (AppFontFamily) -> Unit,
    onListenIntervalChange: (Int) -> Unit,
    onListenKeepScreenOnChange: (Boolean) -> Unit,
    onOnlineLookupEnabledChange: (Boolean) -> Unit,
    onOnlineLookupAutoChange: (Boolean) -> Unit,
    onClearOnlineCache: () -> Unit,
    showClearOnlineCache: Boolean,
    onIncludeLookupHistoryChange: (Boolean) -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onImportModeChange: (BackupImportMode) -> Unit,
    onRequestConfirmImport: () -> Unit,
    onCancelPendingImport: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .testTag(SettingsTags.CONTENT)
            .padding(horizontal = 16.dp)
            .padding(top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        StudySection(
            state = state,
            onDailyNewChange = onDailyNewChange,
            onSaveDailyNew = onSaveDailyNew,
            onDailyReviewLimitChange = onDailyReviewLimitChange,
            onSaveDailyReviewLimit = onSaveDailyReviewLimit,
            onPassStreakChange = onPassStreakChange,
            onAutoGraduateChange = onAutoGraduateChange,
            onSaveAutoGraduate = onSaveAutoGraduate,
            onAutoPronounceChange = onAutoPronounceChange,
            onShowEnglishDefinitionChange = onShowEnglishDefinitionChange,
        )
        SpeechSection(state = state, onSpeechRateChange = onSpeechRateChange)
        AppearanceSection(
            state = state,
            onThemeModeChange = onThemeModeChange,
            onFontScaleChange = onFontScaleChange,
            onFontFamilyChange = onFontFamilyChange,
        )
        ListenSection(
            state = state,
            onListenIntervalChange = onListenIntervalChange,
            onListenKeepScreenOnChange = onListenKeepScreenOnChange,
        )
        OnlineSection(
            state = state,
            onOnlineLookupEnabledChange = onOnlineLookupEnabledChange,
            onOnlineLookupAutoChange = onOnlineLookupAutoChange,
            onClearOnlineCache = onClearOnlineCache,
            showClearOnlineCache = showClearOnlineCache,
        )
        BackupSection(
            backup = state.backup,
            precheckExportedAtLabel = state.precheckExportedAtLabel,
            onIncludeLookupHistoryChange = onIncludeLookupHistoryChange,
            onExportBackup = onExportBackup,
            onImportBackup = onImportBackup,
            onImportModeChange = onImportModeChange,
            onRequestConfirmImport = onRequestConfirmImport,
            onCancelPendingImport = onCancelPendingImport,
        )
        AboutSection(onOpenAbout = onOpenAbout)
    }
}

@Composable
private fun SectionHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun StudySection(
    state: SettingsUiState,
    onDailyNewChange: (String) -> Unit,
    onSaveDailyNew: () -> Unit,
    onDailyReviewLimitChange: (String) -> Unit,
    onSaveDailyReviewLimit: () -> Unit,
    onPassStreakChange: (Int) -> Unit,
    onAutoGraduateChange: (String) -> Unit,
    onSaveAutoGraduate: () -> Unit,
    onAutoPronounceChange: (Boolean) -> Unit,
    onShowEnglishDefinitionChange: (Boolean) -> Unit,
) {
    val current = state.currentSettings
    WordSection(title = "学习设置", tag = SettingsTags.SECTION_STUDY) {
        SettingsFieldControl(
            label = "每日新词数（${AppSettings.DAILY_NEW_MIN}–${AppSettings.DAILY_NEW_MAX}）",
            hint = "今日新词目标，超出范围的输入不会保存",
            currentText = "当前生效：${current.dailyNew} 个/天",
            input = state.dailyNewInput,
            onInputChange = onDailyNewChange,
            onSave = onSaveDailyNew,
            error = state.dailyNewError,
            inputTag = SettingsTags.DAILY_NEW_INPUT,
            saveTag = SettingsTags.DAILY_NEW_SAVE,
            errorTag = SettingsTags.DAILY_NEW_ERROR,
            placeholder = "${AppSettings.DAILY_NEW_MIN}–${AppSettings.DAILY_NEW_MAX}",
        )
        SettingsFieldControl(
            label = "每日复习上限（${AppSettings.DAILY_REVIEW_LIMIT_MIN}–${AppSettings.DAILY_REVIEW_LIMIT_MAX}）",
            hint = "今日待复习数量按该上限截断",
            currentText = "当前生效：${current.dailyReviewLimit} 个/天",
            input = state.dailyReviewLimitInput,
            onInputChange = onDailyReviewLimitChange,
            onSave = onSaveDailyReviewLimit,
            error = state.dailyReviewLimitError,
            inputTag = SettingsTags.DAILY_REVIEW_INPUT,
            saveTag = SettingsTags.DAILY_REVIEW_SAVE,
            errorTag = SettingsTags.DAILY_REVIEW_ERROR,
            placeholder = "${AppSettings.DAILY_REVIEW_LIMIT_MIN}–${AppSettings.DAILY_REVIEW_LIMIT_MAX}",
        )
        SettingsChoiceBlock(label = "通关连对次数", hint = "新词学习中连续答对达到该次数才通关（3 或 4）") {
            SettingsChipRow(
                options = listOf(3, 4).map { streak ->
                    SettingsChipOption(
                        key = streak.toString(),
                        label = "连对 $streak 次",
                        selected = current.passStreak == streak,
                        tag = SettingsTags.passStreakOption(streak),
                    )
                },
                onSelect = { key -> onPassStreakChange(key.toInt()) },
            )
        }
        SettingsFieldControl(
            label = "自动毕业阈值（天）",
            hint = "0 表示关闭；启用需 ≥ 30 天（按学习稳定性判定毕业）",
            currentText = "当前生效：${if (current.autoGraduateThresholdDays == 0) "已关闭" else "${current.autoGraduateThresholdDays} 天"}",
            input = state.autoGraduateInput,
            onInputChange = onAutoGraduateChange,
            onSave = onSaveAutoGraduate,
            error = state.autoGraduateError,
            inputTag = SettingsTags.AUTO_GRADUATE_INPUT,
            saveTag = SettingsTags.AUTO_GRADUATE_SAVE,
            errorTag = SettingsTags.AUTO_GRADUATE_ERROR,
            placeholder = "0 或 ≥ 30",
        )
        SettingsToggleRow(
            label = "出题时自动朗读",
            hint = "学习/复习出题时自动朗读单词（系统离线 TTS）",
            toggleKey = SettingsTags.TOGGLE_AUTO_PRONOUNCE,
            current = current.autoPronounce,
            onSelect = onAutoPronounceChange,
        )
        SettingsToggleRow(
            label = "显示英文释义",
            hint = "单词卡片同时显示英文释义",
            toggleKey = SettingsTags.TOGGLE_SHOW_ENGLISH_DEFINITION,
            current = current.showEnglishDefinition,
            onSelect = onShowEnglishDefinitionChange,
        )
    }
}

@Composable
private fun SpeechSection(
    state: SettingsUiState,
    onSpeechRateChange: (Float) -> Unit,
) {
    val current = state.currentSettings
    WordSection(title = "发音设置", tag = SettingsTags.SECTION_SPEECH) {
        SettingsChoiceBlock(
            label = "朗读语速",
            hint = "当前：${speechRateLabel(current.speechRate)}（系统 TTS，合法范围 ${speechRateLabel(AppSettings.SPEECH_RATE_MIN)}–${speechRateLabel(AppSettings.SPEECH_RATE_MAX)}）",
        ) {
            SettingsChipRow(
                options = SPEECH_RATE_OPTIONS.map { rate ->
                    SettingsChipOption(
                        key = rate.toString(),
                        label = speechRateLabel(rate),
                        selected = state.currentSpeechRateOption == rate,
                        tag = SettingsTags.speechRateOption(rate),
                    )
                },
                onSelect = { key -> onSpeechRateChange(key.toFloat()) },
            )
        }
    }
}

@Composable
private fun AppearanceSection(
    state: SettingsUiState,
    onThemeModeChange: (ThemeMode) -> Unit,
    onFontScaleChange: (FontScalePreset) -> Unit,
    onFontFamilyChange: (AppFontFamily) -> Unit,
) {
    val current = state.currentSettings
    WordSection(title = "主题与字体", tag = SettingsTags.SECTION_APPEARANCE) {
        SectionHint("切换后即时生效，重启后保持。")
        SettingsChoiceBlock(
            label = "主题模式",
            hint = "当前：${themeModeLabel(state.currentThemeMode)}",
        ) {
            SettingsChipRow(
                options = THEME_MODE_OPTIONS.map { mode ->
                    SettingsChipOption(
                        key = mode.name,
                        label = themeModeLabel(mode),
                        selected = state.currentThemeMode == mode,
                        tag = SettingsTags.themeOption(mode),
                    )
                },
                onSelect = { key -> onThemeModeChange(ThemeMode.valueOf(key)) },
            )
        }
        SettingsChoiceBlock(
            label = "字号",
            hint = "当前：${currentFontScaleDescription(current)}（四档预设，仅缩放字号）",
        ) {
            SettingsChipRow(
                options = FONT_SCALE_PRESET_OPTIONS.map { preset ->
                    SettingsChipOption(
                        key = preset.name,
                        label = fontScalePresetDetail(preset),
                        selected = state.currentFontScalePreset == preset,
                        tag = SettingsTags.fontScaleOption(preset),
                    )
                },
                onSelect = { key -> onFontScaleChange(FontScalePreset.valueOf(key)) },
            )
        }
        SettingsChoiceBlock(
            label = "字体",
            hint = "当前：${currentFontFamilyLabel(current)}（全部使用系统内置字体，不打包字体文件）",
        ) {
            SettingsChipRow(
                options = FONT_FAMILY_OPTIONS.map { font ->
                    SettingsChipOption(
                        key = font.id,
                        label = font.label,
                        selected = state.currentFontFamily == font,
                        tag = SettingsTags.fontFamilyOption(font),
                    )
                },
                onSelect = { key -> onFontFamilyChange(AppFontFamily.fromId(key)) },
            )
        }
    }
}

@Composable
private fun ListenSection(
    state: SettingsUiState,
    onListenIntervalChange: (Int) -> Unit,
    onListenKeepScreenOnChange: (Boolean) -> Unit,
) {
    val current = state.currentSettings
    WordSection(title = "听音设置", tag = SettingsTags.SECTION_LISTEN) {
        SettingsChoiceBlock(
            label = "自动播放间隔",
            hint = "词表听音模式每词间隔（秒）：当前 ${current.listenIntervalSeconds} 秒",
        ) {
            SettingsChipRow(
                options = LISTEN_INTERVAL_OPTIONS.map { seconds ->
                    SettingsChipOption(
                        key = seconds.toString(),
                        label = "$seconds 秒",
                        selected = current.listenIntervalSeconds == seconds,
                        tag = SettingsTags.listenIntervalOption(seconds),
                    )
                },
                onSelect = { key -> onListenIntervalChange(key.toInt()) },
            )
        }
        SettingsToggleRow(
            label = "听音时屏幕常亮",
            hint = "听音模式保持屏幕点亮，离开后自动清除",
            toggleKey = SettingsTags.TOGGLE_LISTEN_KEEP_SCREEN_ON,
            current = current.listenKeepScreenOn,
            onSelect = onListenKeepScreenOnChange,
        )
    }
}

@Composable
private fun OnlineSection(
    state: SettingsUiState,
    onOnlineLookupEnabledChange: (Boolean) -> Unit,
    onOnlineLookupAutoChange: (Boolean) -> Unit,
    onClearOnlineCache: () -> Unit,
    showClearOnlineCache: Boolean,
) {
    val current = state.currentSettings
    WordSection(title = "在线查词（可选增强）", tag = SettingsTags.SECTION_ONLINE) {
        SectionHint("核心学习与本地查词完全离线可用；在线查词仅在本地无结果时作为增强（当前版本默认未启用在线数据源），不登录、不上传学习数据，仅发送被查单词文本。")
        SettingsToggleRow(
            label = "启用在线查词入口",
            hint = "保存 online_lookup_enabled 设置；关闭后查词页隐藏在线入口",
            toggleKey = SettingsTags.TOGGLE_ONLINE_LOOKUP_ENABLED,
            current = current.onlineLookupEnabled,
            onSelect = onOnlineLookupEnabledChange,
        )
        SettingsToggleRow(
            label = "本地无结果时自动在线查询",
            hint = "关闭时仅显示「在线查询」按钮（online_lookup_auto）",
            toggleKey = SettingsTags.TOGGLE_ONLINE_LOOKUP_AUTO,
            current = current.onlineLookupAuto,
            enabled = current.onlineLookupEnabled,
            onSelect = onOnlineLookupAutoChange,
        )
        if (showClearOnlineCache) {
            WordPillButton(
                label = if (state.clearingOnlineCache) "正在清空…" else "清空在线缓存",
                onClick = onClearOnlineCache,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(SettingsTags.CLEAR_ONLINE_CACHE),
                kind = WordPillKind.SECONDARY,
                enabled = !state.clearingOnlineCache,
                minHeight = 48,
            )
        }
    }
}

@Composable
private fun BackupSection(
    backup: BackupUiState,
    precheckExportedAtLabel: String?,
    onIncludeLookupHistoryChange: (Boolean) -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onImportModeChange: (BackupImportMode) -> Unit,
    onRequestConfirmImport: () -> Unit,
    onCancelPendingImport: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    WordSection(title = "备份与恢复（JSON v3）", tag = SettingsTags.SECTION_BACKUP) {
        SectionHint("通过系统文件选择器（SAF）导出/导入，不申请存储权限、不上传、不联网。备份包含学习状态、复习记录、每日统计、生词本、笔记、自定义词书与未收录词、设置、查词收藏与可选查词历史、扩展词典元数据；不包含扩展词典正文与在线缓存。")
        SettingsToggleRow(
            label = "导出时包含查词历史",
            hint = "关闭后导出文件不含查词历史（收藏、词典元数据与其它数据始终包含）",
            toggleKey = SettingsTags.TOGGLE_BACKUP_INCLUDE_HISTORY,
            current = backup.includeLookupHistory,
            enabled = !backup.exporting && !backup.importing,
            onSelect = onIncludeLookupHistoryChange,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WordPillButton(
                label = if (backup.exporting) "正在导出…" else "导出备份",
                onClick = onExportBackup,
                modifier = Modifier
                    .weight(1f)
                    .testTag(SettingsTags.BACKUP_EXPORT),
                kind = WordPillKind.PRIMARY,
                enabled = backup.canExport,
                minHeight = 50,
            )
            WordPillButton(
                label = if (backup.importing) "正在处理…" else "导入备份",
                onClick = onImportBackup,
                modifier = Modifier
                    .weight(1f)
                    .testTag(SettingsTags.BACKUP_IMPORT),
                kind = WordPillKind.SECONDARY,
                enabled = backup.canImport,
                minHeight = 50,
            )
        }

        if (backup.exportPhase == BackupExportPhase.SUCCESS && backup.exportResult != null) {
            ExportResultPanel(backup.exportResult)
        }
        if (backup.exportPhase == BackupExportPhase.ERROR && !backup.exportError.isNullOrBlank()) {
            Text(
                text = backupExportErrorNotice(backup.exportError),
                modifier = Modifier.testTag(SettingsTags.BACKUP_EXPORT_ERROR),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = colorScheme.error,
            )
        }

        when (backup.importPhase) {
            BackupImportPhase.IDLE -> Unit
            BackupImportPhase.PRECHECKING -> ImportPanel(tag = SettingsTags.BACKUP_PRECHECK) {
                Text(
                    text = "正在读取并校验备份…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                )
                if (!backup.pendingFileName.isNullOrBlank()) {
                    LibraryInfoRow("所选文件", backup.pendingFileName)
                }
            }
            BackupImportPhase.PRECHECK_READY, BackupImportPhase.IMPORTING -> PrecheckReadyPanel(
                backup = backup,
                precheckExportedAtLabel = precheckExportedAtLabel,
                onImportModeChange = onImportModeChange,
                onRequestConfirmImport = onRequestConfirmImport,
                onCancelPendingImport = onCancelPendingImport,
            )
            BackupImportPhase.SUCCESS -> {
                val report = backup.importReport
                if (report != null) {
                    ImportPanel(tag = SettingsTags.BACKUP_REPORT) {
                        Text(
                            text = "导入完成（${backupImportModeLabel(report.mode)}）",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurface,
                        )
                        BackupCountsBlock(report.imported)
                        WarningsBlock(backup.visibleWarnings)
                        WordPillButton(
                            label = "完成",
                            onClick = onCancelPendingImport,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(SettingsTags.BACKUP_CANCEL_PENDING),
                            kind = WordPillKind.SECONDARY,
                            minHeight = 48,
                        )
                    }
                }
            }
            BackupImportPhase.ERROR -> ImportErrorPanel(
                backup = backup,
                precheckExportedAtLabel = precheckExportedAtLabel,
                onCancelPendingImport = onCancelPendingImport,
            )
        }
    }
}

@Composable
private fun ImportPanel(
    tag: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        content()
    }
}

@Composable
private fun ExportResultPanel(result: BackupExportResultUi) {
    ImportPanel(tag = SettingsTags.BACKUP_EXPORT_RESULT) {
        Text(
            text = "导出完成",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        LibraryInfoRow("文件名", result.fileName)
        LibraryInfoRow("大小", formatByteSize(result.sizeBytes))
        LibraryInfoRow("导出时间", result.exportedAtLabel)
        BackupCountsBlock(result.counts)
    }
}

@Composable
private fun BackupCountsBlock(counts: BackupCounts) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        backupCountsRows(counts).forEach { (label, value) ->
            LibraryInfoRow(label = label, value = value)
        }
    }
}

@Composable
private fun WarningsBlock(warnings: List<String>) {
    if (warnings.isEmpty()) return
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(SettingsTags.BACKUP_PRECHECK_WARNINGS),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        warnings.forEach { warning ->
            Text(
                text = "提示：$warning",
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ErrorsBlock(errors: List<String>, tag: String) {
    if (errors.isEmpty()) return
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        errors.forEach { error ->
            Text(
                text = error,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = colorScheme.error,
            )
        }
    }
}

@Composable
private fun PrecheckReadyPanel(
    backup: BackupUiState,
    precheckExportedAtLabel: String?,
    onImportModeChange: (BackupImportMode) -> Unit,
    onRequestConfirmImport: () -> Unit,
    onCancelPendingImport: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val precheck = backup.precheck ?: return
    val busy = backup.importing
    ImportPanel(tag = SettingsTags.BACKUP_PRECHECK) {
        Text(
            text = "导入预检",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = colorScheme.onSurface,
        )
        if (!backup.pendingFileName.isNullOrBlank()) {
            LibraryInfoRow("所选文件", backup.pendingFileName)
        }
        Text(
            text = "校验通过 · JSON v${precheck.schemaVersion ?: 3}",
            modifier = Modifier.testTag(SettingsTags.BACKUP_PRECHECK_SUMMARY),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = colorScheme.primary,
        )
        if (!precheckExportedAtLabel.isNullOrBlank()) {
            LibraryInfoRow("导出时间", precheckExportedAtLabel)
        }
        if (!precheck.appVersion.isNullOrBlank()) {
            LibraryInfoRow("备份应用版本", precheck.appVersion)
        }
        BackupCountsBlock(precheck.counts)
        WarningsBlock(backup.visibleWarnings)
        SettingsChoiceBlock(label = "导入模式", hint = null) {
            SettingsChipRow(
                options = listOf(BackupImportMode.MERGE, BackupImportMode.REPLACE).map { mode ->
                    SettingsChipOption(
                        key = mode.name,
                        label = backupImportModeLabel(mode),
                        selected = backup.importMode == mode,
                        enabled = !busy,
                        tag = SettingsTags.backupModeOption(mode),
                    )
                },
                onSelect = { key -> onImportModeChange(BackupImportMode.valueOf(key)) },
            )
        }
        SectionHint(backupImportModeDescription(backup.importMode))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WordPillButton(
                label = "取消",
                onClick = onCancelPendingImport,
                modifier = Modifier
                    .weight(1f)
                    .testTag(SettingsTags.BACKUP_CANCEL_PENDING),
                kind = WordPillKind.SECONDARY,
                enabled = !busy,
                minHeight = 48,
            )
            WordPillButton(
                label = if (busy) "正在导入…" else "开始导入",
                onClick = onRequestConfirmImport,
                modifier = Modifier
                    .weight(1f)
                    .testTag(SettingsTags.BACKUP_CONFIRM_IMPORT),
                kind = if (backup.importMode == BackupImportMode.REPLACE) WordPillKind.DANGER else WordPillKind.PRIMARY,
                enabled = !busy,
                minHeight = 48,
            )
        }
    }
}

@Composable
private fun ImportErrorPanel(
    backup: BackupUiState,
    precheckExportedAtLabel: String?,
    onCancelPendingImport: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val precheck = backup.precheck
    val precheckInvalid = precheck?.valid == false
    val panelTag = if (precheckInvalid) SettingsTags.BACKUP_PRECHECK else SettingsTags.BACKUP_REPORT
    val errorTag = if (precheckInvalid) SettingsTags.BACKUP_PRECHECK_ERRORS else SettingsTags.BACKUP_REPORT_ERRORS
    ImportPanel(tag = panelTag) {
        Text(
            text = if (precheckInvalid) "导入预检未通过（现有数据未改动）" else "导入失败（现有数据未改动）",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = colorScheme.error,
        )
        if (!backup.pendingFileName.isNullOrBlank()) {
            LibraryInfoRow("所选文件", backup.pendingFileName)
        }
        if (precheck != null) {
            val versionText = precheck.schemaVersion?.let { " · schema_version=$it" } ?: ""
            Text(
                text = if (precheckInvalid) "校验未通过$versionText" else "校验通过 · JSON v${precheck.schemaVersion ?: 3}",
                modifier = Modifier.testTag(SettingsTags.BACKUP_PRECHECK_SUMMARY),
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant,
            )
            if (!precheckExportedAtLabel.isNullOrBlank()) {
                LibraryInfoRow("导出时间", precheckExportedAtLabel)
            }
            if (!precheck.appVersion.isNullOrBlank()) {
                LibraryInfoRow("备份应用版本", precheck.appVersion)
            }
            if (precheck.valid) BackupCountsBlock(precheck.counts)
        }
        WarningsBlock(backup.visibleWarnings)
        ErrorsBlock(backup.visibleErrors, errorTag)
        WordPillButton(
            label = "关闭",
            onClick = onCancelPendingImport,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(SettingsTags.BACKUP_CANCEL_PENDING),
            kind = WordPillKind.SECONDARY,
            minHeight = 48,
        )
    }
}

@Composable
private fun AboutSection(onOpenAbout: () -> Unit) {
    val colorScheme = MaterialTheme.colorScheme
    WordSection(title = "关于", tag = SettingsTags.SECTION_ABOUT) {
        SectionHint("查看数据来源与开源许可（ECDICT、Tatoeba、FSRS）、离线与隐私声明以及应用版本。")
        WordPillButton(
            label = "关于与数据许可",
            onClick = onOpenAbout,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(SettingsTags.OPEN_ABOUT),
            kind = WordPillKind.SECONDARY,
            minHeight = 48,
        )
        Text(
            text = AboutInfo.RESERVED_SETTINGS_NOTE,
            modifier = Modifier.testTag(SettingsTags.RESERVED_NOTE),
            style = MaterialTheme.typography.bodySmall,
            color = colorScheme.onSurfaceVariant,
        )
    }
}
