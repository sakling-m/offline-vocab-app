package com.personal.offlinevocab.feature.review.ui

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
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.feature.review.ReviewCardKind
import com.personal.offlinevocab.ui.components.EmptyState
import com.personal.offlinevocab.ui.components.LiquidGlassSurface
import com.personal.offlinevocab.ui.components.MeaningList
import com.personal.offlinevocab.ui.components.ProgressDots
import com.personal.offlinevocab.ui.components.RatingBar
import com.personal.offlinevocab.ui.components.SpellingField
import com.personal.offlinevocab.ui.components.WordCard
import com.personal.offlinevocab.ui.theme.LiquidGlassTokens
import com.personal.offlinevocab.ui.theme.LocalLiquidGlass

/**
 * A09 复习页路由入口（A15 在 `Routes.REVIEW` 注册；无参数）。
 *
 * - 进入时读取设置与到期词（`getDueWords(limit = dailyReviewLimit)`，到期口径完全由 A04 仓库负责）；
 * - 无到期词时展示空态（今日暂无到期复习）与已掌握单词面板（可恢复学习）；
 * - 有到期词时展示回想卡（拼写+音标+自动朗读 → 显示答案 → 忘记/模糊/认识/很简单），
 *   评价立即逐词落库；模糊/忘记了在队尾追加拼写验证卡（只记 REVIEW_VERIFY，不改 FSRS/daily_stat）；
 * - 复习中可「标熟」当前词（调用 markMastered 并移出队列，含未完成验证卡）；
 * - 全部完成后展示小结；已掌握/毕业单词（MANUAL/GRADUATED）显示 L7 圆点并可「恢复学习」。
 *
 * 页面根背景/主题由 A15 的 `SettingsTheme + LiquidGlassBackground` 包裹（本页不含 OfflineVocabTheme）。
 *
 * SpeechPlayer 生命周期：与 A08 一致采用「共享单例」方案 —— 页面根部 [SpeechPlayerEffect] 传
 * `releaseOnDispose = false`：切后台/离开只 stop 不 release，避免其它页面拿到已释放实例。
 *
 * 退出说明：复习为逐词立即提交，中途退出时已评分词已生效（蓝图 F4 口径，不回滚）；
 * [ReviewViewModel.abandonSession] 只清理引擎状态并停止朗读。
 *
 * @param onExit 退出复习路由（A15 传入 `navController::popBackStack`）。
 * @param clock 默认系统时钟；测试可注入固定时钟（用于每词时长与恢复学习后的到期判断）。
 * @param wordRepository 可选：传入后已掌握列表改为全局查询（`observeWordList(filter = MASTERED)`）；
 *   不传时回退为「当前词书内已掌握词 + 本次复习中标熟的词」。
 */
@Composable
fun ReviewRoute(
    bookRepository: BookRepository,
    studyRepository: StudyRepository,
    settingsRepository: SettingsRepository,
    speechPlayer: SpeechPlayer,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
    clock: AppClock = SystemAppClock(),
    wordRepository: WordRepository? = null,
) {
    val viewModel: ReviewViewModel = viewModel(
        key = "feature_review",
        factory = viewModelFactory {
            initializer {
                ReviewViewModel(
                    studyRepository = studyRepository,
                    bookRepository = bookRepository,
                    settingsRepository = settingsRepository,
                    speechPlayer = speechPlayer,
                    clock = clock,
                    wordRepository = wordRepository,
                )
            }
        },
    )
    // 共享单例 SpeechPlayer：只 stop 不 release（与 A08/A15 约定一致）。
    SpeechPlayerEffect(player = speechPlayer, releaseOnDispose = false)
    val state by viewModel.state.collectAsStateWithLifecycle()
    ReviewContent(
        state = state,
        onRevealAnswer = viewModel::onRevealAnswer,
        onRate = viewModel::onRate,
        onSpellingChange = viewModel::onSpellingChange,
        onVerifySubmit = viewModel::onVerifySubmit,
        onContinueAfterVerify = viewModel::onContinueAfterVerify,
        onSpeak = viewModel::onSpeakCurrentWord,
        onMarkCurrentMastered = viewModel::onMarkCurrentMastered,
        onResumeMastered = viewModel::onResumeMastered,
        onStartNewBatch = viewModel::onStartNewBatch,
        onExit = {
            viewModel.abandonSession()
            onExit()
        },
        modifier = modifier,
    )
}

/**
 * 无状态复习页内容（交互测试与截图测试可直接驱动任意 [ReviewUiState]）。
 * 复用 A06 Liquid Glass 共享组件：WordCard / RatingBar / SpellingField / MeaningList / ProgressDots /
 * EmptyState / LiquidGlassSurface / MasteredWordsPanel；不使用 Card 包裹玻璃组件。
 */
@Composable
fun ReviewContent(
    state: ReviewUiState,
    onRevealAnswer: () -> Unit,
    onRate: (Rating) -> Unit,
    onSpellingChange: (String) -> Unit,
    onVerifySubmit: () -> Unit,
    onContinueAfterVerify: () -> Unit,
    onSpeak: () -> Unit,
    onMarkCurrentMastered: () -> Unit,
    onResumeMastered: (Long) -> Unit,
    onStartNewBatch: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showExitDialog by remember { mutableStateOf(false) }
    var markMasteredSpelling by remember { mutableStateOf<String?>(null) }
    val exitAllowed = state.mode != ReviewMode.LOADING
    BackHandler(enabled = exitAllowed) {
        if (state.mode == ReviewMode.SESSION) showExitDialog = true else onExit()
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag(ReviewTags.SCREEN),
    ) {
        ReviewTopBar(
            exitEnabled = exitAllowed,
            onExit = {
                if (state.mode == ReviewMode.SESSION) showExitDialog = true else onExit()
            },
        )
        val notice = state.notice
        if (!notice.isNullOrBlank()) {
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                NoticeBanner(notice)
            }
        }
        when (state.mode) {
            ReviewMode.LOADING -> CenterMessage("正在加载今日复习…", ReviewTags.LOADING)
            ReviewMode.ERROR -> ErrorBody(state.errorMessage, onStartNewBatch)
            ReviewMode.EMPTY -> EmptyBody(
                state = state,
                onStartNewBatch = onStartNewBatch,
                onResumeMastered = onResumeMastered,
                onExit = onExit,
            )
            ReviewMode.SESSION -> {
                val card = state.card
                if (card != null) {
                    SessionBody(
                        state = state,
                        card = card,
                        onRevealAnswer = onRevealAnswer,
                        onRate = onRate,
                        onSpellingChange = onSpellingChange,
                        onVerifySubmit = onVerifySubmit,
                        onContinueAfterVerify = onContinueAfterVerify,
                        onSpeak = onSpeak,
                        onRequestMarkMastered = { markMasteredSpelling = card.word.spelling },
                    )
                }
            }
            ReviewMode.SUMMARY -> SummaryBody(
                state = state,
                onResumeMastered = onResumeMastered,
                onStartNewBatch = onStartNewBatch,
                onExit = onExit,
            )
        }
    }
    if (showExitDialog && state.mode == ReviewMode.SESSION) {
        ExitConfirmDialog(
            onDismiss = { showExitDialog = false },
            onConfirm = {
                showExitDialog = false
                onExit()
            },
        )
    }
    val targetSpelling = markMasteredSpelling
    if (targetSpelling != null && state.mode == ReviewMode.SESSION) {
        MarkMasteredDialog(
            spelling = targetSpelling,
            onDismiss = { markMasteredSpelling = null },
            onConfirm = {
                markMasteredSpelling = null
                onMarkCurrentMastered()
            },
        )
    }
}

@Composable
private fun ReviewTopBar(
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
                .testTag(ReviewTags.EXIT_BUTTON)
                .semantics { contentDescription = "退出复习" },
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
                text = "复习",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = colorScheme.onSurface,
            )
            Text(
                text = "到期单词四档自评 · 模糊/忘记追加拼写验证",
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
private fun NoticeBanner(notice: String) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    LiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(ReviewTags.NOTICE),
        shape = RoundedCornerShape(LiquidGlassTokens.ControlCorner),
        style = glass.thin,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(
            text = notice,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = colorScheme.primary,
        )
    }
}

@Composable
private fun ErrorBody(errorMessage: String?, onRetry: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        EmptyState(
            title = "复习加载失败",
            message = errorMessage ?: "请稍后重试",
            actionLabel = "重试",
            onAction = onRetry,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun EmptyBody(
    state: ReviewUiState,
    onStartNewBatch: () -> Unit,
    onResumeMastered: (Long) -> Unit,
    onExit: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.canStartNewBatch) {
            EmptyState(
                title = "有单词重新到期",
                message = "恢复学习的单词已重新进入今日复习，点击「开始复习」继续。",
                actionLabel = "开始复习",
                onAction = onStartNewBatch,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            EmptyState(
                title = "今日暂无到期复习",
                message = "今天没有到期的复习单词，可以去学新词或休息一下。",
                actionLabel = "返回",
                onAction = onExit,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (state.todayReviewsDone > 0) {
            Text(
                text = "今日已复习 ${state.todayReviewsDone} 词",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.masteredWords.isNotEmpty()) {
            MasteredWordsPanel(
                items = state.masteredWords,
                onResume = onResumeMastered,
                title = "已掌握（${state.masteredTotalCount.coerceAtLeast(state.masteredWords.size)}）",
                resumeEnabled = !state.submitting,
            )
        }
    }
}

@Composable
private fun SessionBody(
    state: ReviewUiState,
    card: ReviewCardUi,
    onRevealAnswer: () -> Unit,
    onRate: (Rating) -> Unit,
    onSpellingChange: (String) -> Unit,
    onVerifySubmit: () -> Unit,
    onContinueAfterVerify: () -> Unit,
    onSpeak: () -> Unit,
    onRequestMarkMastered: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ProgressHeader(state = state, card = card)
        when (card.kind) {
            ReviewCardKind.RECALL -> RecallBody(
                state = state,
                card = card,
                onRevealAnswer = onRevealAnswer,
                onRate = onRate,
                onSpeak = onSpeak,
                onRequestMarkMastered = onRequestMarkMastered,
            )
            ReviewCardKind.VERIFY -> VerifyBody(
                state = state,
                card = card,
                onSpellingChange = onSpellingChange,
                onVerifySubmit = onVerifySubmit,
                onContinueAfterVerify = onContinueAfterVerify,
                onRequestMarkMastered = onRequestMarkMastered,
            )
        }
    }
}

@Composable
private fun ProgressHeader(state: ReviewUiState, card: ReviewCardUi) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    LiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(ReviewTags.PROGRESS_HEADER),
        shape = RoundedCornerShape(LiquidGlassTokens.ControlCorner),
        style = glass.thin,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val progressText = buildString {
                    append("已复习 ${state.progressReviewed}/${state.progressTotal} 词")
                    if (state.verifyTotal > 0) {
                        append(" · 验证卡 ${state.verifyDone}/${state.verifyTotal}")
                    }
                }
                Text(
                    text = progressText,
                    style = MaterialTheme.typography.labelLarge,
                    color = colorScheme.onSurface,
                    modifier = Modifier.testTag(ReviewTags.PROGRESS_TEXT),
                )
                Text(
                    text = if (card.kind == ReviewCardKind.RECALL) {
                        "回想卡：看到单词回想释义"
                    } else {
                        "拼写验证卡 #${card.verifyOrdinal}：纯练习，不计入复习排期"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }
            ProgressDots(state = card.state)
        }
    }
}

@Composable
private fun RecallBody(
    state: ReviewUiState,
    card: ReviewCardUi,
    onRevealAnswer: () -> Unit,
    onRate: (Rating) -> Unit,
    onSpeak: () -> Unit,
    onRequestMarkMastered: () -> Unit,
) {
    WordCard(
        spelling = card.word.spelling,
        phonetic = card.word.phonetic,
        translation = card.word.translation,
        englishDefinition = card.word.definition,
        showTranslation = card.answerRevealed,
        showEnglishDefinition = card.answerRevealed && state.showEnglishDefinition,
        dotLevel = card.dotLevel,
        onSpeak = onSpeak,
        speakEnabled = state.ttsReady,
    )
    if (!card.answerRevealed) {
        Text(
            text = "还记得这个单词的意思吗？",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ReviewPillButton(
            label = "显示答案",
            onClick = onRevealAnswer,
            modifier = Modifier.fillMaxWidth(),
            kind = ReviewPillKind.PRIMARY,
            enabled = !state.submitting,
            testTag = ReviewTags.REVEAL_ANSWER,
        )
    } else {
        RatingBar(
            onRating = onRate,
            showEasy = true,
            enabled = !state.submitting,
        )
    }
    MarkMasteredButton(enabled = !state.submitting, onClick = onRequestMarkMastered)
}

@Composable
private fun VerifyBody(
    state: ReviewUiState,
    card: ReviewCardUi,
    onSpellingChange: (String) -> Unit,
    onVerifySubmit: () -> Unit,
    onContinueAfterVerify: () -> Unit,
    onRequestMarkMastered: () -> Unit,
) {
    val feedback = card.verifyFeedback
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
                text = "拼写验证：根据释义写出英文单词（无提示，不计入排期）",
                style = MaterialTheme.typography.labelLarge,
                color = colorScheme.onSurfaceVariant,
            )
            MeaningList(word = card.word)
        }
    }
    SpellingField(
        value = state.spellingInput,
        onValueChange = onSpellingChange,
        onSubmit = onVerifySubmit,
        enabled = feedback == null && !state.submitting,
        hint = null,
        verdict = feedback?.verdict,
        expected = card.word.spelling,
    )
    if (feedback != null) {
        VerifyFeedbackPanel(card, feedback)
        ReviewPillButton(
            label = "继续",
            onClick = onContinueAfterVerify,
            modifier = Modifier.fillMaxWidth(),
            kind = ReviewPillKind.PRIMARY,
            enabled = !state.submitting,
            testTag = ReviewTags.VERIFY_CONTINUE,
        )
    }
    MarkMasteredButton(enabled = !state.submitting, onClick = onRequestMarkMastered)
}

@Composable
private fun VerifyFeedbackPanel(card: ReviewCardUi, feedback: VerifyFeedbackUi) {
    val glass = LocalLiquidGlass.current
    val colors = com.personal.offlinevocab.ui.theme.LocalRatingColors.current
    val colorScheme = MaterialTheme.colorScheme
    LiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(ReviewTags.VERIFY_FEEDBACK),
        shape = RoundedCornerShape(LiquidGlassTokens.PanelCorner),
        style = glass.thin,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = if (feedback.correct) "验证正确" else "验证错误",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (feedback.correct) colors.goodAccent else colorScheme.error,
            )
            if (!feedback.correct) {
                Text(
                    text = "正确答案：${card.word.spelling}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurface,
                )
            }
            Text(
                text = "验证卡只记录练习结果，不改变复习排期与今日复习统计。",
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MarkMasteredButton(enabled: Boolean, onClick: () -> Unit) {
    ReviewPillButton(
        label = "标熟（移出今日复习）",
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        kind = ReviewPillKind.SECONDARY,
        enabled = enabled,
        testTag = ReviewTags.MARK_MASTERED,
    )
}

@Composable
private fun SummaryBody(
    state: ReviewUiState,
    onResumeMastered: (Long) -> Unit,
    onStartNewBatch: () -> Unit,
    onExit: () -> Unit,
) {
    val summary = state.summary ?: return
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 4.dp, bottom = 28.dp)
            .testTag(ReviewTags.SUMMARY),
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
                    text = "今日复习完成",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = "复习 ${summary.reviewedCount} 词 · 已掌握 ${summary.masteredCount} 词 · " +
                        "验证卡 ${summary.verifyCorrect}/${summary.verifyTotal} 正确 · " +
                        "用时 ${formatReviewDuration(summary.durationMs)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(ReviewTags.SUMMARY_STATS),
                )
                if (summary.skippedMasteredCount > 0) {
                    Text(
                        text = "跳过已掌握 ${summary.skippedMasteredCount} 词",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag(ReviewTags.SUMMARY_SKIPPED),
                    )
                }
                val nextHint = summary.nextHint
                if (!nextHint.isNullOrBlank()) {
                    Text(
                        text = nextHint,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = colorScheme.primary,
                        modifier = Modifier.testTag(ReviewTags.SUMMARY_NEXT_HINT),
                    )
                }
            }
        }
        summary.words.forEach { item -> SummaryWordRow(item) }
        val masteredItems = (summary.masteredWords.map { MasteredWordUi(it.word, it.state) } + state.masteredWords)
            .distinctBy { it.word.id }
        if (masteredItems.isNotEmpty()) {
            MasteredWordsPanel(
                items = masteredItems,
                onResume = onResumeMastered,
                title = "已掌握（${state.masteredTotalCount.coerceAtLeast(masteredItems.size)}）",
                resumeEnabled = !state.submitting,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (summary.hasMoreDue) {
                ReviewPillButton(
                    label = "继续复习",
                    onClick = onStartNewBatch,
                    modifier = Modifier.weight(1f),
                    kind = ReviewPillKind.PRIMARY,
                    enabled = !state.submitting,
                    testTag = ReviewTags.START_NEW_BATCH,
                )
                ReviewPillButton(
                    label = "完成",
                    onClick = onExit,
                    modifier = Modifier.weight(1f),
                    kind = ReviewPillKind.SECONDARY,
                    testTag = ReviewTags.FINISH_BUTTON,
                )
            } else {
                ReviewPillButton(
                    label = "完成",
                    onClick = onExit,
                    modifier = Modifier.weight(1f),
                    kind = ReviewPillKind.PRIMARY,
                    testTag = ReviewTags.FINISH_BUTTON,
                )
            }
        }
    }
}

@Composable
private fun SummaryWordRow(item: ReviewSummaryWordUi) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    val colors = com.personal.offlinevocab.ui.theme.LocalRatingColors.current
    LiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(ReviewTags.summaryWord(item.word.id)),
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
                val verify = item.verify
                if (verify != null) {
                    Text(
                        text = if (verify.correct) "验证卡：正确" else "验证卡：错误",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (verify.correct) colors.goodAccent else colorScheme.error,
                    )
                }
                if (item.masteredInSession) {
                    Text(
                        text = "本次已标熟/毕业",
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.primary,
                    )
                }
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
                ProgressDots(state = item.state)
            }
        }
    }
}

private enum class ReviewPillKind { PRIMARY, SECONDARY, DANGER }

@Composable
private fun ReviewPillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ReviewPillKind = ReviewPillKind.PRIMARY,
    enabled: Boolean = true,
    testTag: String? = null,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    val style = when (kind) {
        ReviewPillKind.PRIMARY -> glass.prominent
        ReviewPillKind.SECONDARY -> glass.thin
        ReviewPillKind.DANGER -> glass.tinted(
            tint = colorScheme.errorContainer,
            rim = colorScheme.error,
            elevation = glass.thin.shadowElevation,
        )
    }
    val textColor = when (kind) {
        ReviewPillKind.PRIMARY -> colorScheme.onPrimary
        ReviewPillKind.SECONDARY -> colorScheme.onSurface
        ReviewPillKind.DANGER -> colorScheme.onErrorContainer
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
                .testTag(ReviewTags.EXIT_DIALOG),
            shape = RoundedCornerShape(LiquidGlassTokens.PanelCorner),
            style = glass.regular,
            contentPadding = PaddingValues(22.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "退出复习？",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = "已评分的单词会立即保存并生效，不会回滚；未完成的单词之后仍会到期，下次可继续复习。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                ) {
                    ReviewPillButton(
                        label = "继续复习",
                        onClick = onDismiss,
                        kind = ReviewPillKind.SECONDARY,
                        testTag = ReviewTags.EXIT_CANCEL,
                    )
                    ReviewPillButton(
                        label = "退出",
                        onClick = onConfirm,
                        kind = ReviewPillKind.DANGER,
                        testTag = ReviewTags.EXIT_CONFIRM,
                    )
                }
            }
        }
    }
}

@Composable
private fun MarkMasteredDialog(
    spelling: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val glass = LocalLiquidGlass.current
    val colorScheme = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismiss) {
        LiquidGlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(ReviewTags.MARK_MASTERED_DIALOG),
            shape = RoundedCornerShape(LiquidGlassTokens.PanelCorner),
            style = glass.regular,
            contentPadding = PaddingValues(22.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "标熟「$spelling」？",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = "标熟后该词会移出今日复习队列并计入已掌握，可在「已掌握」列表点「恢复学习」重新加入复习。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                ) {
                    ReviewPillButton(
                        label = "取消",
                        onClick = onDismiss,
                        kind = ReviewPillKind.SECONDARY,
                        testTag = ReviewTags.MARK_MASTERED_CANCEL,
                    )
                    ReviewPillButton(
                        label = "标熟",
                        onClick = onConfirm,
                        kind = ReviewPillKind.DANGER,
                        testTag = ReviewTags.MARK_MASTERED_CONFIRM,
                    )
                }
            }
        }
    }
}
