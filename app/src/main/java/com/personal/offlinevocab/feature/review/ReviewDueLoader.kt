package com.personal.offlinevocab.feature.review

import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.DueWord
import com.personal.offlinevocab.core.repository.StudyRepository

/**
 * 读取本次复习会话的到期词（A09）：
 * 到期边界（`dueAt < startOfNextLocalDay(now)`、排除 MASTERED、按 dueAt/wordId 升序）全部由 A04
 * [StudyRepository.getDueWords] 负责；本函数只按设置 `dailyReviewLimit` 作为上限调用，
 * 功能层不拼接任何日期逻辑。A14a 如需预览“现在开始复习会拿到哪些词”也可复用本函数。
 */
suspend fun loadReviewDueWords(studyRepository: StudyRepository, settings: AppSettings): List<DueWord> =
    studyRepository.getDueWords(settings.dailyReviewLimit)
