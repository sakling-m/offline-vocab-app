package com.personal.offlinevocab.core.repository.impl

import com.personal.offlinevocab.core.database.BookEntity
import com.personal.offlinevocab.core.database.DailyStatEntity
import com.personal.offlinevocab.core.database.DictEntryEntity
import com.personal.offlinevocab.core.database.DictSourceWithCount
import com.personal.offlinevocab.core.database.LookupFavoriteEntity
import com.personal.offlinevocab.core.database.LookupHistoryEntity
import com.personal.offlinevocab.core.database.NoteEntity
import com.personal.offlinevocab.core.database.OnlineLookupCacheEntity
import com.personal.offlinevocab.core.database.ReviewLogEntity
import com.personal.offlinevocab.core.database.StudyStateEntity
import com.personal.offlinevocab.core.database.WordEntity
import com.personal.offlinevocab.core.database.WordFormEntity
import com.personal.offlinevocab.core.database.WordRootEntity
import com.personal.offlinevocab.core.model.Book
import com.personal.offlinevocab.core.model.BookSource
import com.personal.offlinevocab.core.model.CardState
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.DailyStat
import com.personal.offlinevocab.core.model.DictEntry
import com.personal.offlinevocab.core.model.DictSource
import com.personal.offlinevocab.core.model.DictSourceKind
import com.personal.offlinevocab.core.model.LookupFavorite
import com.personal.offlinevocab.core.model.LookupHistoryItem
import com.personal.offlinevocab.core.model.MasteredBy
import com.personal.offlinevocab.core.model.Note
import com.personal.offlinevocab.core.model.OnlineCacheEntry
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.ReviewLog
import com.personal.offlinevocab.core.model.SessionType
import com.personal.offlinevocab.core.model.StudyState
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.model.WordForm
import com.personal.offlinevocab.core.model.WordRoot
import com.personal.offlinevocab.core.model.WordSource
import org.json.JSONArray

internal fun WordEntity.toDomain(): Word = Word(
    id = id,
    spelling = spelling,
    sw = sw,
    phonetic = phonetic,
    definition = definition,
    translation = translation,
    pos = pos,
    collins = collins,
    oxford = oxford,
    bnc = bnc,
    frq = frq,
    tag = tag,
    source = WordSource.fromDbValue(source),
)

internal fun WordFormEntity.toDomain(): WordForm = WordForm(id = id, wordId = wordId, kind = kind, form = form)

internal fun parseExamples(raw: String): List<String> {
    if (raw.isBlank()) return emptyList()
    return try {
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i -> arr.optString(i, "").takeIf { it.isNotBlank() } }
    } catch (_: Exception) {
        emptyList()
    }
}

internal fun WordRootEntity.toDomain(): WordRoot = WordRoot(
    root = root,
    meaning = meaning,
    examples = parseExamples(examples),
)

internal fun StudyStateEntity.toDomain(): StudyState = StudyState(
    wordId = wordId,
    status = CardStatus.fromDbValue(status) ?: CardStatus.LEARNING,
    stability = stability,
    difficulty = difficulty,
    dueAt = dueAt,
    lastReviewAt = lastReviewAt,
    reps = reps,
    lapses = lapses,
    masteredAt = masteredAt,
    masteredBy = MasteredBy.fromDbValue(masteredBy),
)

internal fun StudyStateEntity.toCardState(): CardState = CardState(
    wordId = wordId,
    status = CardStatus.fromDbValue(status) ?: CardStatus.LEARNING,
    stability = stability,
    difficulty = difficulty,
    dueAt = dueAt,
    lastReviewAt = lastReviewAt,
    reps = reps,
    lapses = lapses,
)

internal fun CardState.toEntity(masteredAt: Long? = null, masteredBy: MasteredBy? = null): StudyStateEntity =
    StudyStateEntity(
        wordId = wordId,
        status = status.dbValue,
        stability = stability,
        difficulty = difficulty,
        dueAt = dueAt,
        lastReviewAt = lastReviewAt,
        reps = reps,
        lapses = lapses,
        masteredAt = masteredAt,
        masteredBy = masteredBy?.dbValue,
    )

internal fun BookEntity.toDomain(): Book = Book(
    id = id,
    code = code,
    name = name,
    total = total,
    isCustom = isCustom,
    source = BookSource.fromDbValue(source),
    createdAt = createdAt,
)

internal fun ReviewLogEntity.toDomain(): ReviewLog = ReviewLog(
    id = id,
    wordId = wordId,
    sessionType = SessionType.fromDbValue(sessionType) ?: SessionType.REVIEW,
    rating = Rating.fromValue(rating) ?: Rating.AGAIN,
    elapsedDays = elapsedDays,
    scheduledDays = scheduledDays,
    reviewedAt = reviewedAt,
)

internal fun DailyStatEntity.toDomain(): DailyStat = DailyStat(
    day = day,
    newLearned = newLearned,
    reviews = reviews,
    againCount = againCount,
    durationMs = durationMs,
)

internal fun NoteEntity.toDomain(): Note = Note(
    id = id,
    wordId = wordId,
    content = content,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun DictSourceWithCount.toDomain(): DictSource = DictSource(
    id = source.id,
    title = source.title,
    description = source.description.orEmpty(),
    author = source.author.orEmpty(),
    email = source.email.orEmpty(),
    website = source.website.orEmpty(),
    copyright = source.copyright.orEmpty(),
    kind = DictSourceKind.fromDbValue(source.kind),
    enabled = source.enabled,
    sortOrder = source.sortOrder,
    createdAt = source.createdAt,
    entryCount = entryCount,
)

internal fun DictEntryEntity.toDomain(): DictEntry = DictEntry(
    id = id,
    sourceId = sourceId,
    headword = headword,
    headwordLc = headwordLc,
    aliases = aliases?.split('\n')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
    definition = definition,
)

internal fun LookupHistoryEntity.toDomain(): LookupHistoryItem = LookupHistoryItem(query = query, lookedAt = lookedAt)

internal fun LookupFavoriteEntity.toDomain(): LookupFavorite = LookupFavorite(query = query, addedAt = addedAt)

internal fun OnlineLookupCacheEntity.toDomain(): OnlineCacheEntry =
    OnlineCacheEntry(queryLc = queryLc, resultJson = result, fetchedAt = fetchedAt)
