package com.personal.offlinevocab.core.repository.impl

import androidx.room.withTransaction
import com.personal.offlinevocab.core.database.AppDatabase
import com.personal.offlinevocab.core.database.BookDao
import com.personal.offlinevocab.core.database.BookProgressEntity
import com.personal.offlinevocab.core.database.DailyStatDao
import com.personal.offlinevocab.core.database.DailyStatEntity
import com.personal.offlinevocab.core.database.MetaDao
import com.personal.offlinevocab.core.database.MetaEntity
import com.personal.offlinevocab.core.database.ReviewLogDao
import com.personal.offlinevocab.core.database.ReviewLogEntity
import com.personal.offlinevocab.core.database.StudyDao
import com.personal.offlinevocab.core.database.StudyStateEntity
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.CardState
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.DailyStat
import com.personal.offlinevocab.core.model.DueWord
import com.personal.offlinevocab.core.model.HomeOverview
import com.personal.offlinevocab.core.model.LearnCommitResult
import com.personal.offlinevocab.core.model.LearnOutcome
import com.personal.offlinevocab.core.model.MasteredBy
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.ReviewApplyResult
import com.personal.offlinevocab.core.model.ReviewLog
import com.personal.offlinevocab.core.model.SessionSnapshot
import com.personal.offlinevocab.core.model.SessionType
import com.personal.offlinevocab.core.model.StudyState
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.scheduler.Scheduler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

class StudyRepositoryImpl(
    private val db: AppDatabase,
    private val studyDao: StudyDao,
    private val reviewLogDao: ReviewLogDao,
    private val dailyStatDao: DailyStatDao,
    private val bookDao: BookDao,
    private val metaDao: MetaDao,
    private val settingsRepository: SettingsRepository,
    private val bookRepository: BookRepository,
    private val scheduler: Scheduler,
    private val clock: AppClock,
) : StudyRepository {

    override suspend fun getStudyState(wordId: Long): StudyState? = studyDao.getState(wordId)?.toDomain()

    override fun observeStudyState(wordId: Long): Flow<StudyState?> =
        studyDao.observeState(wordId).map { it?.toDomain() }

    override suspend fun getDueWords(limit: Int): List<DueWord> {
        if (limit <= 0) return emptyList()
        val endOfToday = clock.startOfNextLocalDay(clock.now())
        return studyDao.getDueWordRows(endOfToday, limit).map { DueWord(word = it.word.toDomain(), state = it.state.toDomain()) }
    }

    override fun observeDueCount(): Flow<Int> = combine(
        studyDao.observeAllStates(),
        settingsRepository.observeSettings(),
    ) { states, settings ->
        val endOfToday = clock.startOfNextLocalDay(clock.now())
        states.count { it.status != MASTERED && it.dueAt < endOfToday }
            .coerceAtMost(settings.dailyReviewLimit)
    }

    override suspend fun getNextNewWords(bookId: Long, limit: Int): List<Word> {
        if (limit <= 0) return emptyList()
        val cursor = bookDao.getProgress(bookId)?.cursor ?: 0
        val range = bookDao.getUnitRange(bookId)
        return studyDao.getNextNewWords(bookId, cursor, range?.startPos, range?.endPos, limit).map { it.toDomain() }
    }

    override suspend fun countTodayLearnedNew(): Int {
        val today = clock.localDayString(clock.now())
        return dailyStatDao.getByDay(today)?.newLearned ?: 0
    }

    /** 构造落库状态；启用自动毕业阈值且新稳定性达标时置为 MASTERED/GRADUATED（默认关闭）。 */
    private fun toPersistedState(card: CardState, settings: AppSettings, now: Long): StudyStateEntity {
        val threshold = settings.autoGraduateThresholdDays
        return if (threshold > 0 && card.stability >= threshold) {
            card.toEntity(masteredAt = now, masteredBy = MasteredBy.GRADUATED)
                .copy(status = CardStatus.MASTERED.dbValue)
        } else {
            card.toEntity()
        }
    }

    override suspend fun commitLearnSession(
        bookId: Long,
        outcomes: List<LearnOutcome>,
        durationMs: Long,
        cursorPosition: Int?,
    ): LearnCommitResult {
        val now = clock.now()
        val day = clock.localDayString(now)
        return db.withTransaction {
            val settings = settingsRepository.getSettings()
            val states = ArrayList<StudyStateEntity>(outcomes.size)
            val logs = ArrayList<ReviewLogEntity>(outcomes.size)
            for (o in outcomes) {
                val res = scheduler.first(o.wordId, o.rating, now)
                states.add(toPersistedState(res.card, settings, now))
                logs.add(
                    ReviewLogEntity(
                        wordId = o.wordId,
                        sessionType = SessionType.LEARN.dbValue,
                        rating = o.rating.value,
                        elapsedDays = res.elapsedDays,
                        scheduledDays = res.scheduledDays,
                        reviewedAt = now,
                    )
                )
            }
            if (states.isNotEmpty()) studyDao.upsertStates(states)
            if (logs.isNotEmpty()) reviewLogDao.insertAll(logs)

            if (outcomes.isNotEmpty() || durationMs > 0) {
                val existing = dailyStatDao.getByDay(day)
                dailyStatDao.upsert(
                    DailyStatEntity(
                        day = day,
                        newLearned = (existing?.newLearned ?: 0) + outcomes.size,
                        reviews = existing?.reviews ?: 0,
                        againCount = (existing?.againCount ?: 0) + outcomes.count { it.rating == Rating.AGAIN },
                        durationMs = (existing?.durationMs ?: 0) + durationMs,
                    )
                )
            }

            val progress = bookDao.getProgress(bookId)
            var newCursor: Int? = progress?.cursor
            if (outcomes.isNotEmpty() || cursorPosition != null) {
                val oldCursor = progress?.cursor ?: 0
                val candidate = cursorPosition
                    ?: if (outcomes.isNotEmpty()) bookDao.getMaxPositionForWords(bookId, outcomes.map { it.wordId }) else null
                if (candidate != null) {
                    val target = maxOf(oldCursor, candidate)
                    if (progress == null) {
                        bookDao.upsertProgress(BookProgressEntity(bookId = bookId, cursor = target, startedAt = now))
                    } else if (progress.cursor != target || progress.startedAt == null) {
                        bookDao.upsertProgress(progress.copy(cursor = target, startedAt = progress.startedAt ?: now))
                    }
                    newCursor = target
                }
            }
            LearnCommitResult(
                committedCount = outcomes.size,
                newCursor = newCursor,
                states = states.map { it.toDomain() },
            )
        }
    }

    override suspend fun applyReview(wordId: Long, rating: Rating, durationMs: Long): ReviewApplyResult {
        val now = clock.now()
        val day = clock.localDayString(now)
        return db.withTransaction {
            val settings = settingsRepository.getSettings()
            val existing = studyDao.getState(wordId)
            check(existing?.status != CardStatus.MASTERED.dbValue) {
                "MASTERED study state cannot be modified by applyReview (wordId=$wordId)"
            }
            val result = if (existing != null) {
                scheduler.review(existing.toCardState(), rating, now)
            } else {
                scheduler.first(wordId, rating, now)
            }
            val entity = toPersistedState(result.card, settings, now)
            studyDao.upsertState(entity)
            val logId = reviewLogDao.insert(
                ReviewLogEntity(
                    wordId = wordId,
                    sessionType = SessionType.REVIEW.dbValue,
                    rating = rating.value,
                    elapsedDays = result.elapsedDays,
                    scheduledDays = result.scheduledDays,
                    reviewedAt = now,
                )
            )
            val stat = dailyStatDao.getByDay(day)
            dailyStatDao.upsert(
                DailyStatEntity(
                    day = day,
                    newLearned = stat?.newLearned ?: 0,
                    reviews = (stat?.reviews ?: 0) + 1,
                    againCount = (stat?.againCount ?: 0) + if (rating == Rating.AGAIN) 1 else 0,
                    durationMs = (stat?.durationMs ?: 0) + durationMs,
                )
            )
            ReviewApplyResult(
                state = entity.toDomain(),
                log = ReviewLog(
                    id = logId,
                    wordId = wordId,
                    sessionType = SessionType.REVIEW,
                    rating = rating,
                    elapsedDays = result.elapsedDays,
                    scheduledDays = result.scheduledDays,
                    reviewedAt = now,
                ),
            )
        }
    }

    override suspend fun logReviewVerify(wordId: Long, correct: Boolean, durationMs: Long) {
        val now = clock.now()
        db.withTransaction {
            reviewLogDao.insert(
                ReviewLogEntity(
                    wordId = wordId,
                    sessionType = SessionType.REVIEW_VERIFY.dbValue,
                    rating = if (correct) Rating.GOOD.value else Rating.AGAIN.value,
                    elapsedDays = 0.0,
                    scheduledDays = 0.0,
                    reviewedAt = now,
                )
            )
        }
    }

    override suspend fun markMastered(wordId: Long): StudyState {
        val now = clock.now()
        return db.withTransaction {
            val existing = studyDao.getState(wordId)
            if (existing != null) {
                if (existing.status == CardStatus.MASTERED.dbValue) {
                    return@withTransaction existing.toDomain()
                }
                val updated = existing.copy(
                    status = CardStatus.MASTERED.dbValue,
                    masteredAt = now,
                    masteredBy = MasteredBy.MANUAL.dbValue,
                )
                studyDao.upsertState(updated)
                updated.toDomain()
            } else {
                val created = StudyStateEntity(
                    wordId = wordId,
                    status = CardStatus.MASTERED.dbValue,
                    stability = 0.0,
                    difficulty = 5.0,
                    dueAt = Long.MAX_VALUE,
                    lastReviewAt = now,
                    reps = 0,
                    lapses = 0,
                    masteredAt = now,
                    masteredBy = MasteredBy.MANUAL.dbValue,
                )
                studyDao.upsertState(created)
                created.toDomain()
            }
        }
    }

    override suspend fun resumeLearning(wordId: Long): StudyState? {
        val now = clock.now()
        return db.withTransaction {
            val existing = studyDao.getState(wordId) ?: return@withTransaction null
            if (existing.status != CardStatus.MASTERED.dbValue) return@withTransaction null
            val neverReviewed = existing.reps == 0 && existing.stability == 0.0
            val updated = existing.copy(
                status = CardStatus.REVIEW.dbValue,
                dueAt = now,
                masteredAt = null,
                masteredBy = null,
                lastReviewAt = if (neverReviewed) now else existing.lastReviewAt,
            )
            studyDao.upsertState(updated)
            updated.toDomain()
        }
    }

    override fun observeHomeOverview(): Flow<HomeOverview> {
        val todayFlow = dailyStatDao.observeByDay(clock.localDayString(clock.now()))
        return combine(
            settingsRepository.observeSettings(),
            bookRepository.observeActiveBook(),
            studyDao.observeAllStates(),
            todayFlow,
        ) { settings, activePlan, states, today ->
            val endOfToday = clock.startOfNextLocalDay(clock.now())
            val dueCount = states.count { it.status != MASTERED && it.dueAt < endOfToday }
                .coerceAtMost(settings.dailyReviewLimit)
            val newLearned = today?.newLearned ?: 0
            val remainingQuota = (settings.dailyNew - newLearned).coerceAtLeast(0)
            val availableNew = activePlan?.unitRangeNewCount ?: 0
            HomeOverview(
                activeBook = activePlan?.book,
                activeBookPlan = activePlan,
                todayNewLearned = newLearned,
                dailyNewTarget = settings.dailyNew,
                newWordsToLearnNow = minOf(remainingQuota, availableNew),
                dueReviewCount = dueCount,
                todayReviewsDone = today?.reviews ?: 0,
                masteredCount = states.count { it.status == CardStatus.MASTERED.dbValue },
            )
        }
    }

    override fun observeTodayStat(): Flow<DailyStat?> {
        val today = clock.localDayString(clock.now())
        return dailyStatDao.observeByDay(today).map { it?.toDomain() }
    }

    override suspend fun getDailyStat(day: String): DailyStat? = dailyStatDao.getByDay(day)?.toDomain()

    override suspend fun saveSessionSnapshot(snapshot: SessionSnapshot) {
        metaDao.put(MetaEntity(KEY_SESSION_SNAPSHOT, SessionSnapshotCodec.encode(snapshot)))
    }

    override suspend fun loadSessionSnapshot(): SessionSnapshot? {
        val raw = metaDao.get(KEY_SESSION_SNAPSHOT) ?: return null
        return SessionSnapshotCodec.decode(raw)
    }

    override suspend fun clearSessionSnapshot() {
        metaDao.delete(KEY_SESSION_SNAPSHOT)
    }

    companion object {
        const val KEY_SESSION_SNAPSHOT = "session_snapshot"
        private val MASTERED = CardStatus.MASTERED.dbValue
    }
}
