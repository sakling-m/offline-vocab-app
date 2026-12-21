package com.personal.offlinevocab.feature.learn.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.personal.offlinevocab.core.audio.SpeechPlayer
import com.personal.offlinevocab.core.audio.SpeechPlayerEffect
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.Gate
import com.personal.offlinevocab.core.model.RandomSource
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.SessionTask
import com.personal.offlinevocab.core.model.TaskFeedback
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.practice.SeededRandomSource
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.feature.learn.SessionEngine
import com.personal.offlinevocab.ui.components.EmptyState
import com.personal.offlinevocab.ui.components.LiquidGlassSurface
import com.personal.offlinevocab.ui.components.MeaningList
import com.personal.offlinevocab.ui.components.ProgressDots
import com.personal.offlinevocab.ui.components.RatingBar
import com.personal.offlinevocab.ui.components.SpeakerButton
import com.personal.offlinevocab.ui.components.SpellingField
import com.personal.offlinevocab.ui.components.WordCard
import com.personal.offlinevocab.ui.theme.LiquidGlassTokens
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass
import com.personal.offlinevocab.ui.theme.LocalRatingColors
import java.util.Locale

/**
 * A08 新词学习页路由入口（A15 在 `Routes.LEARN` 注册；无参数）。
 *
 * 当前词书由 A07 [com.personal.offlinevocab.feature.library.LearningEntryContract] 在点「开始学习」前
 * 写入 setting.active_book_id；本页通过 [BookRepository.getActiveBookPlan] 读取，不假设路由带参。
 * 页面根背景/主题由 A15 的 `SettingsTheme + LiquidGlassBackground` 包裹（本页不含 OfflineVocabTheme）。
 *
 * SpeechPlayer 生命周期：本页按「共享单例」方案（A06 方案 B）处理 —— 根部
 * [SpeechPlayerEffect] 传 `releaseOnDispose = false`：切后台/离开只 stop 不 release，避免其它页面
 * 拿到已释放的播放器；`AppContainer` 持有进程级单例并在应用退出时释放。
 *
 * @param onExit 退出学习路由（A15 传入 `navController::popBackStack`；中途退出不落库）。
 * @param onOpenBooks 可选：空态「尚未选择词书」时的「去选书」回调（A15 可指向 `Routes.BOOKS`）；
 *   为 null 时空态只提供「返回」。
 * @param clock 默认系统时钟；测试可注入固定时钟。
 * @param randomSource 默认以时钟种子创建的 [SeededRandomSource]；测试可注入固定种子随机源。
 */
@Composable
fun LearnRoute(
    bookRepository: BookRepository,
    studyRepository: StudyRepository,
    settingsRepository: SettingsRepository,
    speechPlayer: SpeechPlayer,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenBooks: (() -> Unit)? = null,
    clock: AppClock = SystemAppClock(),
    randomSource: RandomSource? = null,
) {
    val resolvedRandom = remember(randomSource) { randomSource ?: SeededRandomSource(clock.now()) }
    val viewModel: LearnViewModel = viewModel(
        key = "feature_learn",
        factory = viewModelFactory {
            initializer {
                LearnViewModel(
                    bookRepository = bookRepository,
                    studyRepository = studyRepository,
                    settingsRepository = settingsRepository,
                    speechPlayer = speechPlayer,
                    clock = clock,
                    randomSource = resolvedRandom,
                )
            }
        },
    )
    // 共享单例 SpeechPlayer：只 stop 不 release（见 KDoc 与 A08 报告 §7）。
    SpeechPlayerEffect(player = speechPlayer, releaseOnDispose = false)
    val state by viewModel.state.collectAsStateWithLifecycle()
    LearnContent(
        state = state,
        onSelfRating = viewModel::onSelfRating,
        onRevealAnswer = viewModel::onRevealAnswer,
        onSelectOption = viewModel::onSelectOption,
        onSpellingChange = viewModel::onSpellingChange,
        onSpellingSubmit = viewModel::onSpellingSubmit,
        onContinue = viewModel::onContinue,
        onSpeak = viewModel::onSpeakCurrentWord,
        onNextGroup = viewModel::onNextGroup,
        onExit = {
            viewModel.abandonSession()
            onExit()
        },
        onOpenBooks = onOpenBooks,
        modifier = modifier,
    )
}

/**
 * 无状态学习页内容（页面交互测试与截图测试可直接驱动任意 [LearnUiState]）。
 * 复用 A06 Liquid Glass 共享组件：WordCard / RatingBar / SpellingField / MeaningList / ProgressDots /
 * SpeakerButton / EmptyState / LiquidGlassSurface；不使用 Card 包裹玻璃组件。
 */
@Composable
fun LearnContent(
    state: LearnUiState,
    onSelfRating: (Rating) -> Unit,
    onRevealAnswer: () -> Unit,
    onSelectOption: (String) -> Unit,
    onSpellingChange: (String) -> Unit,
    onSpellingSubmit: () -> Unit,
    onContinue: () -> Unit,
    onSpeak: () -> Unit,
    onNextGroup: () -> Unit,
    onExit: () -> Unit,
    onOpenBooks: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var showExitDialog by remember { mutableStateOf(false) }
    val exitAllowed = state.mode != LearnMode.LOADING && state.mode != LearnMode.COMMITTING
    BackHandler(enabled = exitAllowed) {
        if (state.mode == LearnMode.SESSION) showExitDialog = true else onExit()
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag(LearnTags.SCREEN),
    ) {
        LearnTopBar(
            bookName = state.bookName,
            exitEnabled = exitAllowed,
            onExit = {
                if (state.mode == LearnMode.SESSION) showExitDialog = true else onExit()
            },
        )
        when (state.mode) {
            LearnMode.LOADING -> CenterMessage("正在加载学习内容…")
            LearnMode.COMMITTING -> CenterMessage("正在结算本组学习…", tag = LearnTags.COMMITTING)
            LearnMode.EMPTY -> EmptyBody(state.empty, onOpenBooks, onExit)
            LearnMode.ERROR -> ErrorBody(state.errorMessage, onExit)
            LearnMode.SESSION -> SessionBody(
                state = state,
                onSelfRating = onSelfRating,
                onRevealAnswer = onRevealAnswer,
                onSelectOption = onSelectOption,
                onSpellingChange = onSpellingChange,
                onSpellingSubmit = onSpellingSubmit,
                onContinue = onContinue,
                onSpeak = onSpeak,
            )
            LearnMode.SUMMARY -> SummaryBody(state.summary, onNextGroup, onExit)
        }
    }
    if (showExitDialog && state.mode == LearnMode.SESSION) {
        ExitConfirmDialog(
            onDismiss = { showExitDialog = false },
            onConfirm = {
                showExitDialog = false
                onExit()
            },
        )
    }
}

@Composable
private fun LearnTopBar(
    bookName: String?,
    exitEnabled: Boolean,
    onExit: () -> Unit,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LiquidGlassSurface(
            onClick = onExit,
            enabled = exitEnabled,
            modifier = Modifier
                .size(48.dp)
                .testTag(LearnTags.EXIT_BUTTON)
                .semantics { contentDescription = "退出学习" },
            shape = CircleShape,
            style = glass.thin,
            contentPadding = PaddingValues(0.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "✕",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colorScheme.onSurface,
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "新词学习",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = colorScheme.onSurface,
            )
            val subtitle = if (bookName.isNullOrBlank()) {
                "每组 4 词 · 认识 / 模糊 / 忘记了 三档自评"
            } else {
                "当前词书：$bookName"
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun CenterMessage(text: String, tag: String? = null) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(if (tag != null) Modifier.testTag(tag) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EmptyBody(
    empty: LearnEmptyUi?,
    onOpenBooks: (() -> Unit)?,
    onExit: () -> Unit,
) {
    if (empty == null) return
    val actionLabel: String
    val action: () -> Unit
    if (empty.reason == LearnEmptyReason.NO_ACTIVE_BOOK && onOpenBooks != null) {
        actionLabel = "去选书"
        action = onOpenBooks
    } else {
        actionLabel = "返回"
        action = onExit
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        EmptyState(
            title = empty.title,
            message = empty.message,
            actionLabel = actionLabel,
            onAction = action,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ErrorBody(errorMessage: String?, onExit: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        EmptyState(
            title = "学习出错",
            message = errorMessage ?: "请稍后重试",
            actionLabel = "返回",
            onAction = onExit,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SessionBody(
    state: LearnUiState,
    onSelfRating: (Rating) -> Unit,
    onRevealAnswer: () -> Unit,
    onSelectOption: (String) -> Unit,
    onSpellingChange: (String) -> Unit,
    onSpellingSubmit: () -> Unit,
    onContinue: () -> Unit,
    onSpeak: () -> Unit,
) {
    val taskUi = state.task ?: return
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        GroupHeader(taskUi)
        when (taskUi.task.gate) {
            Gate.INTRO -> IntroBody(state, taskUi, onSelfRating, onRevealAnswer, onSpeak, onContinue)
            Gate.CHOICE_MEANING -> ChoiceBody(state, taskUi, onSelectOption, onSpeak, onContinue)
            Gate.LISTEN_CHOICE -> ListenBody(state, taskUi, onSelectOption, onSpeak, onContinue)
            Gate.SPELL_HINT, Gate.SPELL -> SpellBody(state, taskUi, onSpellingChange, onSpellingSubmit, onContinue)
        }
    }
}

@Composable
private fun GroupHeader(taskUi: LearnTaskUi) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    LiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(LearnTags.GROUP_INFO),
        shape = RoundedCornerShape(LiquidGlassTokens.ControlCorner),
        style = glass.thin,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "第 ${taskUi.groupNumber} 组 · 已完成 ${taskUi.groupFinished}/${taskUi.groupTotal} 词",
                style = MaterialTheme.typography.labelLarge,
                color = colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            ProgressDots(level = taskUi.dotLevel)
        }
    }
}

@Composable
private fun IntroBody(
    state: LearnUiState,
    taskUi: LearnTaskUi,
    onSelfRating: (Rating) -> Unit,
    onRevealAnswer: () -> Unit,
    onSpeak: () -> Unit,
    onContinue: () -> Unit,
) {
    val task = taskUi.task
    val word = task.word
    val feedback = state.feedback
    WordCard(
        word = word,
        showTranslation = feedback != null,
        dotLevel = taskUi.dotLevel,
        onSpeak = onSpeak,
        speakEnabled = state.ttsReady,
    )
    if (feedback == null) {
        Text(
            text = "你认识这个单词吗？",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        RatingBar(
            onRating = onSelfRating,
            showEasy = false,
            revealLabel = "看答案",
            onReveal = onRevealAnswer,
        )
    } else {
        FeedbackPanel(task.gate, feedback, word)
        ContinueButton(onContinue)
    }
}

@Composable
private fun ChoiceBody(
    state: LearnUiState,
    taskUi: LearnTaskUi,
    onSelectOption: (String) -> Unit,
    onSpeak: () -> Unit,
    onContinue: () -> Unit,
) {
    val task = taskUi.task
    val word = task.word
    val feedback = state.feedback
    WordCard(
        word = word,
        showTranslation = false,
        dotLevel = taskUi.dotLevel,
        onSpeak = onSpeak,
        speakEnabled = state.ttsReady,
    )
    PromptText("选择正确的中文释义", LearnTags.OPTIONS_PROMPT)
    OptionsColumn(task, state.selectedOptionId, feedback, onSelectOption)
    if (feedback != null) {
        FeedbackPanel(task.gate, feedback, word)
        ContinueButton(onContinue)
    }
}

@Composable
private fun ListenBody(
    state: LearnUiState,
    taskUi: LearnTaskUi,
    onSelectOption: (String) -> Unit,
    onSpeak: () -> Unit,
    onContinue: () -> Unit,
) {
    val task = taskUi.task
    val word = task.word
    val feedback = state.feedback
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(LiquidGlassTokens.CardCorner),
        style = glass.regular,
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SpeakerButton(
                onClick = onSpeak,
                enabled = state.ttsReady,
                size = 72.dp,
                contentDescription = "播放发音",
            )
            Text(
                text = "点击喇叭听发音，选择你听到的单词",
                style = MaterialTheme.typography.titleMedium,
                color = colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
        }
    }
    PromptText("选择正确的拼写", LearnTags.LISTEN_PROMPT)
    OptionsColumn(task, state.selectedOptionId, feedback, onSelectOption)
    if (feedback != null) {
        FeedbackPanel(task.gate, feedback, word)
        ContinueButton(onContinue)
    }
}

@Composable
private fun PromptText(text: String, tag: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag(tag),
    )
}

@Composable
private fun OptionsColumn(
    task: SessionTask,
    selectedOptionId: String?,
    feedback: TaskFeedback?,
    onSelectOption: (String) -> Unit,
) {
    val glass = LocalLiquidGlass.current
    val colors = LocalRatingColors.current
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(LearnTags.OPTION_LIST),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        task.options.forEach { option ->
            val isCorrectOption = option.wordId == task.wordId ||
                (option.wordId == null && option.id == task.wordId.toString())
            val selected = selectedOptionId == option.id
            val style = when {
                feedback != null && isCorrectOption -> glass.tinted(
                    tint = colors.goodContainer,
                    rim = colors.goodAccent,
                    elevation = glass.thin.shadowElevation,
                )
                feedback != null && selected -> glass.tinted(
                    tint = colorScheme.errorContainer,
                    rim = colorScheme.error,
                    elevation = glass.thin.shadowElevation,
                )
                else -> glass.thin
            }
            val textColor = when {
                feedback != null && isCorrectOption -> colors.goodContent
                feedback != null && selected -> colorScheme.onErrorContainer
                else -> colorScheme.onSurface
            }
            val click: (() -> Unit)? = if (feedback == null) {
                { onSelectOption(option.id) }
            } else {
                null
            }
            LiquidGlassSurface(
                onClick = click,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(LearnTags.option(option.id)),
                shape = RoundedCornerShape(LiquidGlassTokens.FieldCorner),
                style = style,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = option.text,
                    style = MaterialTheme.typography.titleMedium,
                    color = textColor,
                )
            }
        }
    }
}

@Composable
private fun SpellBody(
    state: LearnUiState,
    taskUi: LearnTaskUi,
    onSpellingChange: (String) -> Unit,
    onSpellingSubmit: () -> Unit,
    onContinue: () -> Unit,
) {
    val task = taskUi.task
    val word = task.word
    val feedback = state.feedback
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(LiquidGlassTokens.CardCorner),
        style = glass.regular,
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 20.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = if (task.gate == Gate.SPELL) {
                    "无提示拼写：根据释义写出英文单词"
                } else {
                    "拼写：根据释义和首字母提示写出英文单词"
                },
                style = MaterialTheme.typography.labelLarge,
                color = colorScheme.onSurfaceVariant,
            )
            MeaningList(word = word)
        }
    }
    SpellingField(
        value = state.spellingInput,
        onValueChange = onSpellingChange,
        onSubmit = onSpellingSubmit,
        enabled = feedback == null,
        hint = task.hint,
        verdict = feedback?.verdict,
        expected = if (feedback != null) word.spelling else null,
    )
    if (feedback != null) {
        FeedbackPanel(task.gate, feedback, word)
        ContinueButton(onContinue)
    }
}

@Composable
private fun FeedbackPanel(
    gate: Gate,
    feedback: TaskFeedback,
    word: Word,
) {
    val glass = LocalLiquidGlass.current
    val colors = LocalRatingColors.current
    val colorScheme = MaterialTheme.colorScheme
    LiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(LearnTags.FEEDBACK),
        shape = RoundedCornerShape(LiquidGlassTokens.PanelCorner),
        style = glass.thin,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val title = when (gate) {
                Gate.INTRO -> "自评已记录"
                Gate.CHOICE_MEANING, Gate.LISTEN_CHOICE -> if (feedback.correct) "回答正确" else "回答错误"
                Gate.SPELL, Gate.SPELL_HINT -> if (feedback.correct) "拼写正确" else "拼写错误"
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (feedback.correct) colors.goodAccent else colorScheme.error,
            )
            when (gate) {
                Gate.INTRO -> {
                    val detail = when (feedback.streak) {
                        SessionEngine.INITIAL_STREAK_GOOD -> "认识 · 接下来看词选义"
                        SessionEngine.INITIAL_STREAK_HARD -> "模糊 · 接下来看词选义"
                        else -> "忘记了（看答案）· 接下来看词选义"
                    }
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
                Gate.CHOICE_MEANING, Gate.LISTEN_CHOICE -> {
                    Text(
                        text = "正确答案：${feedback.expected}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurface,
                    )
                    if (!feedback.correct) {
                        Text(
                            text = "释义：${word.translation}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Gate.SPELL, Gate.SPELL_HINT -> {
                    if (!feedback.correct) {
                        Text(
                            text = "正确答案：${feedback.expected}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colorScheme.onSurface,
                        )
                    }
                    Text(
                        text = "释义：${word.translation}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            }
            val message = feedback.message
            if (!message.isNullOrBlank()) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (feedback.wordFailed) colorScheme.error else colorScheme.primary,
                    modifier = Modifier.testTag(LearnTags.FEEDBACK_MESSAGE),
                )
            }
        }
    }
}

@Composable
private fun ContinueButton(onClick: () -> Unit) {
    LearnPillButton(
        label = "继续",
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        kind = LearnPillKind.PRIMARY,
        testTag = LearnTags.CONTINUE_BUTTON,
    )
}

@Composable
private fun SummaryBody(
    summaryUi: LearnSummaryUi?,
    onNextGroup: () -> Unit,
    onExit: () -> Unit,
) {
    val summary = summaryUi?.summary ?: return
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 4.dp, bottom = 28.dp)
            .testTag(LearnTags.SUMMARY),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LiquidGlassSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(LiquidGlassTokens.CardCorner),
            style = glass.regular,
            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 20.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "本组学习完成",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = "通关 ${summary.masteredCount} 词 · 未掌握 ${summary.unmasteredCount} 词 · " +
                        "错误 ${summary.totalErrors} 次 · 用时 ${formatDuration(summary.durationMs)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(LearnTags.SUMMARY_STATS),
                )
                val nextHint = summaryUi.nextHint
                if (!nextHint.isNullOrBlank()) {
                    Text(
                        text = nextHint,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = colorScheme.primary,
                        modifier = Modifier.testTag(LearnTags.SUMMARY_NEXT_HINT),
                    )
                }
            }
        }
        summaryUi.words.forEach { item -> SummaryWordRow(item) }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (summaryUi.canNextGroup) {
                LearnPillButton(
                    label = "下一组",
                    onClick = onNextGroup,
                    modifier = Modifier.weight(1f),
                    kind = LearnPillKind.PRIMARY,
                    testTag = LearnTags.NEXT_GROUP_BUTTON,
                )
                LearnPillButton(
                    label = "完成",
                    onClick = onExit,
                    modifier = Modifier.weight(1f),
                    kind = LearnPillKind.SECONDARY,
                    testTag = LearnTags.FINISH_BUTTON,
                )
            } else {
                LearnPillButton(
                    label = "完成",
                    onClick = onExit,
                    modifier = Modifier.weight(1f),
                    kind = LearnPillKind.PRIMARY,
                    testTag = LearnTags.FINISH_BUTTON,
                )
            }
        }
    }
}

@Composable
private fun SummaryWordRow(item: LearnSummaryWordUi) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    LiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(LearnTags.summaryWord(item.word.id)),
        shape = RoundedCornerShape(LiquidGlassTokens.PanelCorner),
        style = glass.thin,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = item.word.spelling,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = item.word.firstTranslationLine(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                )
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = item.ratingLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = "错误 ${item.result.errors} 次",
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
                ProgressDots(level = item.dotLevel)
            }
        }
    }
}

private enum class LearnPillKind { PRIMARY, SECONDARY, DANGER }

@Composable
private fun LearnPillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: LearnPillKind = LearnPillKind.PRIMARY,
    enabled: Boolean = true,
    testTag: String? = null,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    val style = when (kind) {
        LearnPillKind.PRIMARY -> glass.prominent
        LearnPillKind.SECONDARY -> glass.thin
        LearnPillKind.DANGER -> glass.tinted(
            tint = colorScheme.errorContainer,
            rim = colorScheme.error,
            elevation = glass.thin.shadowElevation,
        )
    }
    val textColor = when (kind) {
        LearnPillKind.PRIMARY -> colorScheme.onPrimary
        LearnPillKind.SECONDARY -> colorScheme.onSurface
        LearnPillKind.DANGER -> colorScheme.onErrorContainer
    }
    LiquidGlassSurface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .heightIn(min = 52.dp)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
        shape = RoundedCornerShape(percent = LiquidGlassTokens.CAPSULE_PERCENT),
        style = style,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = textColor,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ExitConfirmDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismiss) {
        LiquidGlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(LearnTags.EXIT_DIALOG),
            shape = RoundedCornerShape(LiquidGlassTokens.PanelCorner),
            style = glass.regular,
            contentPadding = PaddingValues(22.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "退出学习？",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = "本组进度不会保存，已作答内容不会写入学习记录。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                ) {
                    LearnPillButton(
                        label = "继续学习",
                        onClick = onDismiss,
                        kind = LearnPillKind.SECONDARY,
                        testTag = LearnTags.EXIT_CANCEL,
                    )
                    LearnPillButton(
                        label = "退出",
                        onClick = onConfirm,
                        kind = LearnPillKind.DANGER,
                        testTag = LearnTags.EXIT_CONFIRM,
                    )
                }
            }
        }
    }
}

/** 组末小结用时文案（毫秒 → 「x.x 秒」，固定 US 小数格式便于测试断言）。 */
internal fun formatDuration(durationMs: Long): String {
    val seconds = durationMs.coerceAtLeast(0L) / 1000.0
    return String.format(Locale.US, "%.1f 秒", seconds)
}
