package com.personal.offlinevocab.feature.word.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.personal.offlinevocab.core.audio.SpeechPlayer
import com.personal.offlinevocab.core.audio.SpeechPlayerEffect
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.WordDetail
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.NotebookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.feature.review.ui.masteredByLabel
import com.personal.offlinevocab.feature.word.proficiencyLevelLabel
import com.personal.offlinevocab.feature.word.relationLabel
import com.personal.offlinevocab.feature.word.resolveBookLabel
import com.personal.offlinevocab.feature.word.studyStateLabel
import com.personal.offlinevocab.feature.word.wordFormKindLabel
import com.personal.offlinevocab.ui.components.EmptyState
import com.personal.offlinevocab.ui.components.MeaningList
import com.personal.offlinevocab.ui.components.ProgressDots
import com.personal.offlinevocab.ui.components.WordCard

/**
 * A10 单词详情页路由入口（A15 在 `Routes.WORD_PATTERN = "word/{wordId}"` 注册，解析
 * `Routes.ARG_WORD_ID` 后传入 [wordId]）。
 *
 * - 详情读取：`WordRepository.observeWordDetail(wordId)`（word 不存在发射 null → EmptyState 空态，不崩溃）；
 * - 展示：拼写/音标/发音（仅 speechPlayer.status==READY 可用）/释义（MeaningList）/英文释义（按设置开关）/
 *   词形与原型词/词根词缀/同根相关词/所属词书/学习状态与熟练度圆点（ProgressDots(state)）/标熟或恢复学习/
 *   生词本切换/笔记列表与编辑器；
 * - 页面根背景与主题由 A15 的 `SettingsTheme + LiquidGlassBackground` 包裹（本页不含 OfflineVocabTheme）；
 * - SpeechPlayer 采用共享单例方案：根部 [SpeechPlayerEffect] 传 `releaseOnDispose = false`，
 *   切后台/离开只 stop 不 release。
 *
 * @param onBack 返回上一页（A15 传入 `navController::popBackStack`，点击返回/空态「返回」时调用）。
 * @param clock 默认系统时钟；测试可注入固定时钟（决定笔记时间格式化时区）。
 * @param onOpenWord 可选：点击同根/相关词时打开对应详情（A15 传入 `{ navController.navigate(Routes.word(it)) }`）。
 */
@Composable
fun WordDetailRoute(
    wordId: Long,
    wordRepository: WordRepository,
    notebookRepository: NotebookRepository,
    studyRepository: StudyRepository,
    bookRepository: BookRepository,
    settingsRepository: SettingsRepository,
    speechPlayer: SpeechPlayer,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    clock: AppClock = SystemAppClock(),
    onOpenWord: ((Long) -> Unit)? = null,
) {
    val viewModel: WordDetailViewModel = viewModel(
        key = "feature_word_detail_$wordId",
        factory = viewModelFactory {
            initializer {
                WordDetailViewModel(
                    wordId = wordId,
                    wordRepository = wordRepository,
                    notebookRepository = notebookRepository,
                    studyRepository = studyRepository,
                    bookRepository = bookRepository,
                    settingsRepository = settingsRepository,
                    speechPlayer = speechPlayer,
                    clock = clock,
                )
            }
        },
    )
    // 共享单例 SpeechPlayer：只 stop 不 release（与 A08/A09 约定一致）。
    SpeechPlayerEffect(player = speechPlayer, releaseOnDispose = false)
    val state by viewModel.state.collectAsStateWithLifecycle()
    WordDetailContent(
        state = state,
        onBack = {
            viewModel.onLeave()
            onBack()
        },
        onRetry = viewModel::onRetry,
        onSpeak = viewModel::onSpeak,
        onToggleNotebook = viewModel::onToggleNotebook,
        onMarkMastered = viewModel::onMarkMastered,
        onResumeLearning = viewModel::onResumeLearning,
        onNoteDraftChange = viewModel::onNoteDraftChange,
        onStartEditNote = viewModel::onStartEditNote,
        onCancelEditNote = viewModel::onCancelEditNote,
        onSaveNote = viewModel::onSaveNote,
        onDeleteNote = viewModel::onDeleteNote,
        onOpenRelatedWord = onOpenWord,
        modifier = modifier,
    )
}

/**
 * 无状态单词详情页内容（交互测试与截图测试可直接驱动任意 [WordDetailUiState]）。
 *
 * 复用 A06 Liquid Glass 共享组件：WordCard / MeaningList / ProgressDots / SpeakerButton（WordCard 内）/
 * EmptyState / LiquidGlassSurface；不使用 Card 包裹玻璃组件。
 */
@Composable
fun WordDetailContent(
    state: WordDetailUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onSpeak: () -> Unit,
    onToggleNotebook: () -> Unit,
    onMarkMastered: () -> Unit,
    onResumeLearning: () -> Unit,
    onNoteDraftChange: (String) -> Unit,
    onStartEditNote: (Long) -> Unit,
    onCancelEditNote: () -> Unit,
    onSaveNote: () -> Unit,
    onDeleteNote: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onOpenRelatedWord: ((Long) -> Unit)? = null,
) {
    BackHandler(onBack = onBack)
    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag(WordTags.SCREEN),
    ) {
        WordTopBar(
            title = "单词详情",
            subtitle = "拼写 · 释义 · 词形 · 词根 · 学习状态 · 笔记",
            onBack = onBack,
            backTestTag = WordTags.BACK_BUTTON,
        )
        val notice = state.notice
        if (!notice.isNullOrBlank()) {
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                NoticeBanner(notice)
            }
        }
        when (state.mode) {
            WordDetailMode.LOADING -> WordCenterMessage("正在加载单词详情…", WordTags.LOADING)
            WordDetailMode.NOT_FOUND -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                EmptyState(
                    title = "未找到该单词",
                    message = "单词不存在或已从词库移除。",
                    actionLabel = "返回",
                    onAction = onBack,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            WordDetailMode.ERROR -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                EmptyState(
                    title = "加载失败",
                    message = state.errorMessage ?: "请稍后重试",
                    actionLabel = "重试",
                    onAction = onRetry,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            WordDetailMode.CONTENT -> {
                val detail = state.detail
                if (detail == null) {
                    WordCenterMessage("正在加载单词详情…", WordTags.LOADING)
                } else {
                    WordDetailBody(
                        state = state,
                        detail = detail,
                        onSpeak = onSpeak,
                        onToggleNotebook = onToggleNotebook,
                        onMarkMastered = onMarkMastered,
                        onResumeLearning = onResumeLearning,
                        onNoteDraftChange = onNoteDraftChange,
                        onStartEditNote = onStartEditNote,
                        onCancelEditNote = onCancelEditNote,
                        onSaveNote = onSaveNote,
                        onDeleteNote = onDeleteNote,
                        onOpenRelatedWord = onOpenRelatedWord,
                    )
                }
            }
        }
    }
}

@Composable
private fun WordDetailBody(
    state: WordDetailUiState,
    detail: WordDetail,
    onSpeak: () -> Unit,
    onToggleNotebook: () -> Unit,
    onMarkMastered: () -> Unit,
    onResumeLearning: () -> Unit,
    onNoteDraftChange: (String) -> Unit,
    onStartEditNote: (Long) -> Unit,
    onCancelEditNote: () -> Unit,
    onSaveNote: () -> Unit,
    onDeleteNote: (Long) -> Unit,
    onOpenRelatedWord: ((Long) -> Unit)?,
) {
    val word = detail.word
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 头部卡片：拼写 + 音标 + 喇叭（TTS READY 才可用）。
        WordCard(
            word = word,
            showTranslation = false,
            showEnglishDefinition = false,
            onSpeak = onSpeak,
            speakEnabled = state.ttsReady,
        )

        // 释义（MeaningList(word)）+ 英文释义（按 settings.showEnglishDefinition）。
        WordSection(title = "释义", tag = WordTags.MEANING_SECTION) {
            MeaningList(word = word)
            if (state.showEnglishDefinition && word.definition.isNotBlank()) {
                Text(
                    text = "英文释义",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = word.definition,
                    modifier = Modifier.testTag(WordTags.ENGLISH_DEFINITION),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // 学习状态 + 熟练度圆点（ProgressDots(state)；MASTERED → L7）。
        val studyState = detail.studyState
        WordSection(title = "学习状态", tag = WordTags.STATUS_SECTION) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = studyStateLabel(studyState),
                            modifier = Modifier.testTag(WordTags.STATUS_LABEL),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (studyState?.isMastered == true) {
                            Text(
                                text = masteredByLabel(studyState.masteredBy),
                                modifier = Modifier.testTag(WordTags.MASTERED_BY),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Text(
                        text = "熟练度 ${proficiencyLevelLabel(state.dotLevel)}",
                        modifier = Modifier.testTag(WordTags.DOT_LEVEL),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ProgressDots(state = studyState)
            }
        }

        // 个人词数据操作：加入/移出生词本 + 标熟/恢复学习。
        WordActionsBar(
            inNotebook = detail.inNotebook,
            studyState = studyState,
            onToggleNotebook = onToggleNotebook,
            onMarkMastered = onMarkMastered,
            onResumeLearning = onResumeLearning,
            enabled = !state.submitting,
        )

        // 词形变化 / 原型词（缺失时不显示该分区）。
        if (detail.forms.isNotEmpty() || detail.lemmas.isNotEmpty()) {
            WordSection(title = "词形变化", tag = WordTags.FORMS_SECTION) {
                detail.forms.forEach { form ->
                    Text(
                        text = "${wordFormKindLabel(form.kind)}：${form.form}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (detail.lemmas.isNotEmpty()) {
                    Column(
                        modifier = Modifier.testTag(WordTags.LEMMAS_ROW),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "原型词",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        detail.lemmas.forEach { lemma ->
                            val line = buildString {
                                append(lemma.spelling)
                                val t = lemma.firstTranslationLine()
                                if (t.isNotBlank()) {
                                    append("  ")
                                    append(t)
                                }
                            }
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }

        // 词根词缀（缺失时不显示该分区）。
        if (detail.roots.isNotEmpty()) {
            WordSection(title = "词根词缀", tag = WordTags.ROOTS_SECTION) {
                detail.roots.forEach { root ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = root.root,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            if (root.meaning.isNotBlank()) {
                                Text(
                                    text = root.meaning,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                        if (root.examples.isNotEmpty()) {
                            Text(
                                text = "例：${root.examples.joinToString("、")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // 同根 / 相关词（缺失时不显示该分区）。
        if (detail.relatedWords.isNotEmpty()) {
            WordSection(title = "同根 / 相关词", tag = WordTags.RELATED_SECTION) {
                detail.relatedWords.forEach { related ->
                    val rowModifier = if (onOpenRelatedWord != null) {
                        Modifier
                            .fillMaxWidth()
                            .testTag(WordTags.relatedWord(related.word.id))
                            .clickable { onOpenRelatedWord(related.word.id) }
                    } else {
                        Modifier.fillMaxWidth()
                    }
                    Column(
                        modifier = rowModifier.padding(vertical = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = related.word.spelling,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        val meta = listOfNotNull(
                            related.word.firstTranslationLine().takeIf { it.isNotBlank() },
                            relationLabel(related.relation),
                            related.root?.takeIf { it.isNotBlank() }?.let { "词根 $it" },
                        ).joinToString(" · ")
                        if (meta.isNotBlank()) {
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // 所属词书（bookCodes 为空时省略该分区）。
        if (detail.bookCodes.isNotEmpty()) {
            WordSection(title = "所属词书", tag = WordTags.BOOKS_SECTION) {
                detail.bookCodes.forEachIndexed { index, code ->
                    val label = state.bookLabels.getOrElse(index) { resolveBookLabel(code, null) }
                    Text(
                        text = "• $label",
                        modifier = Modifier.testTag(WordTags.bookLabel(code)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        // 笔记：列表（observeNotes）+ 写/编辑/删除（addNote/updateNote/deleteNote）。
        WordSection(title = "笔记（${state.notes.size}）", tag = WordTags.NOTES_SECTION) {
            if (state.notes.isEmpty()) {
                Text(
                    text = "暂无笔记",
                    modifier = Modifier.testTag(WordTags.NOTES_EMPTY),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                state.notes.forEach { row ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(WordTags.note(row.note.id)),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = row.note.content,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = buildString {
                                    append(row.updatedAtLabel)
                                    if (row.edited) append(" · 已编辑")
                                },
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            WordPillButton(
                                label = "编辑",
                                onClick = { onStartEditNote(row.note.id) },
                                modifier = Modifier.testTag(WordTags.noteEdit(row.note.id)),
                                kind = WordPillKind.SECONDARY,
                                enabled = !state.submitting,
                                minHeight = 48,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            )
                            WordPillButton(
                                label = "删除",
                                onClick = { onDeleteNote(row.note.id) },
                                modifier = Modifier.testTag(WordTags.noteDelete(row.note.id)),
                                kind = WordPillKind.DANGER,
                                enabled = !state.submitting,
                                minHeight = 48,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
            NoteEditor(
                value = state.noteDraft,
                onValueChange = onNoteDraftChange,
                onSave = onSaveNote,
                editing = state.editingNoteId != null,
                onCancel = onCancelEditNote,
                error = state.noteError,
                enabled = !state.submitting,
            )
        }
    }
}
