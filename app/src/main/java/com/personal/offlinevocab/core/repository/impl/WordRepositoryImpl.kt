package com.personal.offlinevocab.core.repository.impl

import com.personal.offlinevocab.core.database.BookDao
import com.personal.offlinevocab.core.database.NoteDao
import com.personal.offlinevocab.core.database.NotebookDao
import com.personal.offlinevocab.core.database.ReviewLogDao
import com.personal.offlinevocab.core.database.StudyDao
import com.personal.offlinevocab.core.database.WordDao
import com.personal.offlinevocab.core.database.WordEntity
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.RelatedWord
import com.personal.offlinevocab.core.model.StudyState
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.model.WordDetail
import com.personal.offlinevocab.core.model.WordFilter
import com.personal.offlinevocab.core.model.WordForm
import com.personal.offlinevocab.core.model.WordListQuery
import com.personal.offlinevocab.core.model.WordListItem
import com.personal.offlinevocab.core.repository.WordRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

class WordRepositoryImpl(
    private val wordDao: WordDao,
    private val bookDao: BookDao,
    private val studyDao: StudyDao,
    private val notebookDao: NotebookDao,
    private val noteDao: NoteDao,
    private val reviewLogDao: ReviewLogDao,
    private val clock: AppClock,
) : WordRepository {

    override suspend fun getWord(wordId: Long): Word? = wordDao.getById(wordId)?.toDomain()

    override suspend fun getWordsByIds(wordIds: List<Long>): List<Word> {
        if (wordIds.isEmpty()) return emptyList()
        val map = wordDao.getByIds(wordIds).associateBy { it.id }
        return wordIds.mapNotNull { map[it]?.toDomain() }
    }

    override suspend fun findWordBySpelling(spelling: String): Word? {
        val s = spelling.trim()
        if (s.isEmpty()) return null
        return wordDao.findBySpelling(s)?.toDomain()
    }

    override suspend fun findWordsByForm(form: String): List<Word> {
        val f = form.trim()
        if (f.isEmpty()) return emptyList()
        return wordDao.findWordsByForm(f).map { it.toDomain() }
    }

    override suspend fun getWordForms(wordId: Long): List<WordForm> =
        wordDao.getForms(wordId).map { it.toDomain() }

    override suspend fun getWordDetail(wordId: Long): WordDetail? {
        val entity = wordDao.getById(wordId) ?: return null
        return buildDetail(entity)
    }

    private suspend fun buildDetail(
        entity: WordEntity,
        forms: List<WordForm>? = null,
        state: StudyState? = null,
        inNotebook: Boolean? = null,
        notes: List<com.personal.offlinevocab.core.model.Note>? = null,
    ): WordDetail {
        val word = entity.toDomain()
        val actualForms = forms ?: wordDao.getForms(entity.id).map { it.toDomain() }
        val lemmas = wordDao.findLemmasByForm(word.spelling, word.id).map { it.toDomain() }
        val rootEntities = wordDao.getRootsForWord(entity.id)
        val roots = rootEntities.map { it.toDomain() }
        val rootById = rootEntities.associateBy { it.id }
        val related: List<RelatedWord> = if (rootEntities.isEmpty()) {
            emptyList()
        } else {
            val relations = wordDao.getRootRelations(rootEntities.map { it.id }, entity.id)
            val relatedWords = wordDao.getByIds(relations.map { it.wordId }.distinct()).associateBy { it.id }
            relations.mapNotNull { rel ->
                val w = relatedWords[rel.wordId] ?: return@mapNotNull null
                RelatedWord(word = w.toDomain(), relation = "same-root", root = rootById[rel.rootId]?.root)
            }.distinctBy { it.word.id to it.root }
        }
        return WordDetail(
            word = word,
            forms = actualForms,
            lemmas = lemmas,
            roots = roots,
            relatedWords = related,
            studyState = state ?: studyDao.getState(entity.id)?.toDomain(),
            inNotebook = inNotebook ?: (notebookDao.getItem(entity.id) != null),
            notes = notes ?: noteDao.getNotes(entity.id).map { it.toDomain() },
            bookCodes = bookDao.getBookCodesForWord(entity.id),
        )
    }

    private data class DynamicParts(
        val forms: List<com.personal.offlinevocab.core.database.WordFormEntity>,
        val state: com.personal.offlinevocab.core.database.StudyStateEntity?,
        val inNotebook: Boolean,
        val notes: List<com.personal.offlinevocab.core.database.NoteEntity>,
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeWordDetail(wordId: Long): Flow<WordDetail?> =
        wordDao.observeById(wordId).flatMapLatest { entity ->
            if (entity == null) {
                flowOf(null)
            } else {
                combine(
                    wordDao.observeForms(wordId),
                    studyDao.observeState(wordId),
                    notebookDao.observeItem(wordId),
                    noteDao.observeNotes(wordId),
                ) { forms, state, notebook, notes ->
                    DynamicParts(forms, state, notebook != null, notes)
                }.map { parts ->
                    buildDetail(
                        entity = entity,
                        forms = parts.forms.map { it.toDomain() },
                        state = parts.state?.toDomain(),
                        inNotebook = parts.inNotebook,
                        notes = parts.notes.map { it.toDomain() },
                    )
                }
            }
        }

    override fun observeWordList(query: WordListQuery): Flow<List<WordListItem>> {
        val base: Flow<List<Pair<WordEntity, Int?>>> = if (query.bookId != null) {
            val range = query.unitRange
            val rows = if (range == null) {
                bookDao.observeBookWordItems(query.bookId)
            } else {
                bookDao.observeBookWordItemsInRange(query.bookId, range.start, range.endInclusive)
            }
            rows.map { list -> list.map { it.word to it.position } }
        } else {
            wordDao.observeAllWords().map { list -> list.map { it to null } }
        }
        val cutoff = clock.now() - WRONG_WINDOW_MS
        return combine(
            base,
            studyDao.observeAllStates(),
            notebookDao.observeItems(),
            reviewLogDao.observeWrongCounts(cutoff),
            noteDao.observeAllNotes(),
        ) { words, states, notebookItems, wrongRows, notes ->
            val stateMap = states.associateBy { it.wordId }
            val notebookSet = notebookItems.mapTo(HashSet()) { it.wordId }
            val wrongMap = wrongRows.associateBy { it.wordId }
            val noteCounts = notes.groupingBy { it.wordId }.eachCount()
            words.mapNotNull { (word, position) ->
                val st = stateMap[word.id]
                val inNotebook = word.id in notebookSet
                val wrong = wrongMap[word.id]
                if (!matchesFilter(query.filter, st?.status, inNotebook, wrong != null)) {
                    return@mapNotNull null
                }
                WordListItem(
                    word = word.toDomain(),
                    position = position,
                    studyState = st?.toDomain(),
                    inNotebook = inNotebook,
                    wrongCount = wrong?.wrongCount ?: 0,
                    noteCount = noteCounts[word.id] ?: 0,
                )
            }
        }
    }

    private fun matchesFilter(filter: WordFilter, statusDb: String?, inNotebook: Boolean, isWrong: Boolean): Boolean =
        when (filter) {
            WordFilter.ALL -> true
            WordFilter.NEW -> statusDb == null
            WordFilter.LEARNING -> statusDb == CardStatus.LEARNING.dbValue
            WordFilter.REVIEW -> statusDb == CardStatus.REVIEW.dbValue
            WordFilter.RELEARNING -> statusDb == CardStatus.RELEARNING.dbValue
            WordFilter.MASTERED -> statusDb == CardStatus.MASTERED.dbValue
            WordFilter.IN_STUDY -> statusDb == CardStatus.LEARNING.dbValue ||
                statusDb == CardStatus.REVIEW.dbValue ||
                statusDb == CardStatus.RELEARNING.dbValue
            WordFilter.NOTEBOOK -> inNotebook
            WordFilter.WRONG -> isWrong
        }

    override suspend fun getWordList(query: WordListQuery, limit: Int, offset: Int): List<WordListItem> {
        if (limit <= 0) return emptyList()
        return observeWordList(query).first().drop(offset).take(limit)
    }

    override suspend fun countWordList(query: WordListQuery): Int = observeWordList(query).first().size

    override suspend fun searchByPrefix(prefix: String, limit: Int): List<Word> {
        val p = prefix.trim()
        if (p.isEmpty() || limit <= 0) return emptyList()
        return wordDao.searchByPrefix(escapeLike(p) + "%", limit).map { it.toDomain() }
    }

    override suspend fun searchSimilar(spelling: String, maxDistance: Int, limit: Int): List<Word> {
        val target = spelling.trim().lowercase()
        if (target.isEmpty() || limit <= 0) return emptyList()
        val scored = wordDao.getAllWordSpellings().mapNotNull { row ->
            val s = row.spelling.lowercase()
            if (s == target) return@mapNotNull null
            val d = levenshteinBounded(s, target, maxDistance)
            if (d <= maxDistance) Triple(row.id, d, row.spelling) else null
        }.sortedWith(compareBy<Triple<Long, Int, String>> { it.second }.thenBy { it.third.lowercase() }.thenBy { it.third })
            .take(limit)
        val words = wordDao.getByIds(scored.map { it.first }).associateBy { it.id }
        return scored.mapNotNull { words[it.first]?.toDomain() }
    }

    companion object {
        const val WRONG_WINDOW_MS = 30L * 24 * 60 * 60 * 1000

        /** LIKE 转义：%、_、\ 前加反斜杠（SQL 侧使用 ESCAPE '\'）。 */
        fun escapeLike(raw: String): String = buildString(raw.length) {
            for (ch in raw) {
                if (ch == '\\' || ch == '%' || ch == '_') append('\\')
                append(ch)
            }
        }

        /** 带上限的 Levenshtein 距离；超过 maxDist 提前返回 maxDist + 1。 */
        fun levenshteinBounded(a: String, b: String, maxDist: Int): Int {
            if (kotlin.math.abs(a.length - b.length) > maxDist) return maxDist + 1
            if (a == b) return 0
            var prev = IntArray(b.length + 1) { it }
            var cur = IntArray(b.length + 1)
            for (i in 1..a.length) {
                cur[0] = i
                var rowMin = cur[0]
                val ca = a[i - 1]
                for (j in 1..b.length) {
                    val cost = if (ca == b[j - 1]) 0 else 1
                    cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                    if (cur[j] < rowMin) rowMin = cur[j]
                }
                if (rowMin > maxDist) return maxDist + 1
                val tmp = prev; prev = cur; cur = tmp
            }
            return prev[b.length]
        }
    }
}
