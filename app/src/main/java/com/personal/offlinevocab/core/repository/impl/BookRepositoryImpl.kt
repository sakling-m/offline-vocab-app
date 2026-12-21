package com.personal.offlinevocab.core.repository.impl

import androidx.room.withTransaction
import com.personal.offlinevocab.core.database.AppDatabase
import com.personal.offlinevocab.core.database.BookDao
import com.personal.offlinevocab.core.database.BookEntity
import com.personal.offlinevocab.core.database.BookProgressEntity
import com.personal.offlinevocab.core.database.BookUnitRangeEntity
import com.personal.offlinevocab.core.database.BookWordEntity
import com.personal.offlinevocab.core.database.NotebookDao
import com.personal.offlinevocab.core.database.StudyDao
import com.personal.offlinevocab.core.database.StudyStateEntity
import com.personal.offlinevocab.core.database.WordDao
import com.personal.offlinevocab.core.database.WordEntity
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.Book
import com.personal.offlinevocab.core.model.BookPlan
import com.personal.offlinevocab.core.model.BookSource
import com.personal.offlinevocab.core.model.BookWordItem
import com.personal.offlinevocab.core.model.CustomBookEntry
import com.personal.offlinevocab.core.model.CustomBookImportPreview
import com.personal.offlinevocab.core.model.CustomBookImportRequest
import com.personal.offlinevocab.core.model.CustomBookImportResult
import com.personal.offlinevocab.core.model.NOTEBOOK_BOOK_CODE
import com.personal.offlinevocab.core.model.UnitRange
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

class BookRepositoryImpl(
    private val db: AppDatabase,
    private val bookDao: BookDao,
    private val studyDao: StudyDao,
    private val wordDao: WordDao,
    private val notebookDao: NotebookDao,
    private val settingsRepository: SettingsRepository,
    private val clock: AppClock,
) : BookRepository {

    private val planOrder = Comparator<BookPlan> { a, b ->
        val ra = bookRank(a.book)
        val rb = bookRank(b.book)
        if (ra != rb) ra.compareTo(rb) else {
            if (ra == 1) {
                val ca = a.book.createdAt ?: Long.MAX_VALUE
                val cb = b.book.createdAt ?: Long.MAX_VALUE
                if (ca != cb) ca.compareTo(cb) else a.book.id.compareTo(b.book.id)
            } else {
                a.book.id.compareTo(b.book.id)
            }
        }
    }

    private fun bookRank(book: Book): Int = when {
        book.isNotebook -> 2
        book.source == BookSource.ECDICT -> 0
        else -> 1
    }

    private fun buildPlan(
        book: BookEntity,
        progress: BookProgressEntity?,
        range: BookUnitRangeEntity?,
        rows: List<BookWordEntity>,
        stateMap: Map<Long, StudyStateEntity>,
    ): BookPlan {
        var learned = 0
        var mastered = 0
        var remaining = 0
        var rangeNew = 0
        for (row in rows) {
            val st = stateMap[row.wordId]
            if (st == null) {
                remaining++
                if (range != null && row.position in range.startPos..range.endPos) rangeNew++
            } else {
                learned++
                if (st.status == "MASTERED") mastered++
            }
        }
        val unitRange = range?.let { UnitRange(it.startPos, it.endPos) }
        return BookPlan(
            book = book.toDomain(),
            cursor = progress?.cursor ?: 0,
            startedAt = progress?.startedAt,
            learnedCount = learned,
            masteredCount = mastered,
            remainingNewCount = remaining,
            unitRange = unitRange,
            unitRangeNewCount = if (unitRange != null) rangeNew else remaining,
        )
    }

    override fun observeBooks(): Flow<List<BookPlan>> = combine(
        bookDao.observeAllBooks(),
        bookDao.observeAllProgress(),
        bookDao.observeAllUnitRanges(),
        bookDao.observeAllBookWordRows(),
        studyDao.observeAllStates(),
    ) { books, progressList, ranges, rows, states ->
        val progressMap = progressList.associateBy { it.bookId }
        val rangeMap = ranges.associateBy { it.bookId }
        val rowsMap = rows.groupBy { it.bookId }
        val stateMap = states.associateBy { it.wordId }
        books.map { b ->
            buildPlan(b, progressMap[b.id], rangeMap[b.id], rowsMap[b.id].orEmpty(), stateMap)
        }.sortedWith(planOrder)
    }

    override fun observeBookPlan(bookId: Long): Flow<BookPlan?> = combine(
        bookDao.observeById(bookId),
        bookDao.observeProgress(bookId),
        bookDao.observeUnitRange(bookId),
        bookDao.observeBookWordRows(bookId),
        studyDao.observeAllStates(),
    ) { book, progress, range, rows, states ->
        if (book == null) null else buildPlan(book, progress, range, rows, states.associateBy { it.wordId })
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeActiveBook(): Flow<BookPlan?> =
        settingsRepository.observeSettings()
            .map { it.activeBookId }
            .distinctUntilChanged()
            .flatMapLatest { id -> if (id == null) flowOf(null) else observeBookPlan(id) }

    override suspend fun getBook(bookId: Long): Book? = bookDao.getById(bookId)?.toDomain()

    override suspend fun getBookByCode(code: String): Book? = bookDao.getByCode(code)?.toDomain()

    override suspend fun getActiveBookPlan(): BookPlan? {
        val id = settingsRepository.getSettings().activeBookId ?: return null
        val book = bookDao.getById(id) ?: return null
        return buildPlan(
            book = book,
            progress = bookDao.getProgress(id),
            range = bookDao.getUnitRange(id),
            rows = bookDao.getBookWordRows(id),
            stateMap = studyDao.getAllStates().associateBy { it.wordId },
        )
    }

    override suspend fun setActiveBook(bookId: Long) {
        requireNotNull(bookDao.getById(bookId)) { "book $bookId not found" }
        settingsRepository.setActiveBookId(bookId)
    }

    override suspend fun getUnitRange(bookId: Long): UnitRange? =
        bookDao.getUnitRange(bookId)?.let { UnitRange(it.startPos, it.endPos) }

    override suspend fun setUnitRange(bookId: Long, range: UnitRange?) {
        val book = bookDao.getById(bookId) ?: throw IllegalArgumentException("book $bookId not found")
        if (range == null) {
            bookDao.deleteUnitRange(bookId)
        } else {
            require(range.endInclusive <= book.total) { "unit range end ${range.endInclusive} exceeds book total ${book.total}" }
            bookDao.upsertUnitRange(BookUnitRangeEntity(bookId, range.start, range.endInclusive))
        }
    }

    override suspend fun resetBookProgress(bookId: Long) {
        db.withTransaction {
            studyDao.deleteExclusiveStatesInBook(bookId)
            bookDao.deleteProgress(bookId)
            bookDao.deleteUnitRange(bookId)
        }
    }

    private data class PreparedEntries(
        val valid: List<CustomBookEntry>,
        val invalidCount: Int,
        val duplicateCount: Int,
    )

    private fun prepare(entries: List<CustomBookEntry>): PreparedEntries {
        val seen = HashSet<String>()
        val valid = ArrayList<CustomBookEntry>(entries.size)
        var invalid = 0
        var duplicate = 0
        for (e in entries) {
            val spelling = e.spelling.trim()
            val translation = e.translation.trim()
            if (spelling.isEmpty() || translation.isEmpty()) {
                invalid++
                continue
            }
            if (!seen.add(spelling.lowercase())) {
                duplicate++
                continue
            }
            valid.add(CustomBookEntry(spelling, translation))
        }
        return PreparedEntries(valid, invalid, duplicate)
    }

    override suspend fun previewCustomBook(entries: List<CustomBookEntry>): CustomBookImportPreview {
        val prepared = prepare(entries)
        val existing = wordDao.getAllWordSpellings().mapTo(HashSet()) { it.spelling.lowercase() }
        val matched = prepared.valid.filter { it.spelling.lowercase() in existing }
        val fresh = prepared.valid.filter { it.spelling.lowercase() !in existing }
        return CustomBookImportPreview(
            totalInput = entries.size,
            validUniqueCount = prepared.valid.size,
            matchedEcdictCount = matched.size,
            newWordCount = fresh.size,
            duplicateCount = prepared.duplicateCount,
            invalidCount = prepared.invalidCount,
            matchedSamples = matched.take(10).map { it.spelling },
            newSamples = fresh.take(10).map { it.spelling },
        )
    }

    override suspend fun importCustomBook(request: CustomBookImportRequest): CustomBookImportResult {
        val prepared = prepare(request.entries)
        require(prepared.valid.size <= MAX_CUSTOM_BOOK_WORDS) {
            "自定义词书最多 $MAX_CUSTOM_BOOK_WORDS 个有效词，当前 ${prepared.valid.size}"
        }
        val name = request.name.trim()
        return db.withTransaction {
            val existingByName = bookDao.getCustomBooks().firstOrNull { it.name == name }
            if (existingByName != null && !request.replaceExisting) {
                val book = existingByName.copy(total = bookDao.countBookWords(existingByName.id)).toDomain()
                return@withTransaction CustomBookImportResult(
                    book = book,
                    importedCount = 0,
                    reusedEcdictCount = 0,
                    createdWordCount = 0,
                    duplicateCount = prepared.valid.size + prepared.duplicateCount,
                    invalidCount = prepared.invalidCount,
                    skippedExisting = true,
                )
            }

            val bookId: Long
            val createdAt: Long
            val code: String
            if (existingByName != null) {
                bookId = existingByName.id
                createdAt = existingByName.createdAt ?: clock.now()
                code = existingByName.code
                bookDao.deleteBookWords(bookId)
                bookDao.deleteProgress(bookId)
                bookDao.deleteUnitRange(bookId)
            } else {
                bookId = (bookDao.getAllBooks().maxOfOrNull { it.id } ?: 0L) + 1
                createdAt = clock.now()
                code = "custom-$bookId"
            }

            val bookEntity = BookEntity(
                id = bookId,
                code = code,
                name = name,
                total = 0,
                isCustom = true,
                source = request.source.dbValue,
                createdAt = createdAt,
            )
            bookDao.upsertBook(bookEntity)

            val allSpellings = wordDao.getAllWordSpellings()
            val spellingToId = allSpellings.associateTo(HashMap()) { it.spelling.lowercase() to it.id }
            var nextWordId = (allSpellings.maxOfOrNull { it.id } ?: 0L) + 1
            var reused = 0
            var created = 0
            val rows = ArrayList<BookWordEntity>(prepared.valid.size)
            prepared.valid.forEachIndexed { index, entry ->
                val key = entry.spelling.lowercase()
                val existingId = spellingToId[key]
                val wordId = if (existingId != null) {
                    reused++
                    existingId
                } else {
                    val id = nextWordId++
                    spellingToId[key] = id
                    wordDao.upsertWord(
                        WordEntity(
                            id = id,
                            spelling = entry.spelling,
                            sw = stripWord(entry.spelling),
                            translation = entry.translation,
                            source = "import",
                        )
                    )
                    created++
                    id
                }
                rows.add(BookWordEntity(bookId, wordId, index + 1))
            }
            if (rows.isNotEmpty()) bookDao.insertBookWords(rows)
            bookDao.updateTotal(bookId, rows.size)
            CustomBookImportResult(
                book = bookEntity.copy(total = rows.size).toDomain(),
                importedCount = rows.size,
                reusedEcdictCount = reused,
                createdWordCount = created,
                duplicateCount = prepared.duplicateCount,
                invalidCount = prepared.invalidCount,
                skippedExisting = false,
            )
        }
    }

    private fun stripWord(spelling: String): String =
        spelling.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }

    override suspend fun deleteCustomBook(bookId: Long) {
        db.withTransaction {
            val book = bookDao.getById(bookId) ?: throw IllegalArgumentException("book $bookId not found")
            val source = BookSource.fromDbValue(book.source)
            require(book.isCustom && (source == BookSource.IMPORT || source == BookSource.BBDC_EXPORT)) {
                "只能删除自定义词书 (bookId=$bookId)"
            }
            bookDao.deleteBookWords(bookId)
            bookDao.deleteProgress(bookId)
            bookDao.deleteUnitRange(bookId)
            bookDao.deleteBook(bookId)
            if (settingsRepository.getSettings().activeBookId == bookId) {
                settingsRepository.setActiveBookId(null)
            }
        }
    }

    override fun observeBookWords(bookId: Long, range: UnitRange?): Flow<List<BookWordItem>> {
        val rowsFlow = if (range == null) {
            bookDao.observeBookWordItems(bookId)
        } else {
            bookDao.observeBookWordItemsInRange(bookId, range.start, range.endInclusive)
        }
        return combine(rowsFlow, studyDao.observeAllStates(), notebookDao.observeItems()) { rows, states, notebook ->
            val stateMap = states.associateBy { it.wordId }
            val notebookSet = notebook.mapTo(HashSet()) { it.wordId }
            rows.map { row ->
                BookWordItem(
                    bookId = bookId,
                    position = row.position,
                    word = row.word.toDomain(),
                    studyState = stateMap[row.word.id]?.toDomain(),
                    inNotebook = row.word.id in notebookSet,
                )
            }
        }
    }

    override suspend fun getBookWords(
        bookId: Long,
        range: UnitRange?,
        limit: Int,
        offset: Int,
    ): List<BookWordItem> {
        if (limit <= 0) return emptyList()
        val rows = if (range == null) {
            bookDao.getBookWordItems(bookId, limit, offset)
        } else {
            bookDao.getBookWordItemsInRange(bookId, range.start, range.endInclusive, limit, offset)
        }
        val stateMap = studyDao.getAllStates().associateBy { it.wordId }
        val notebookSet = notebookDao.getAll().mapTo(HashSet()) { it.wordId }
        return rows.map { row ->
            BookWordItem(
                bookId = bookId,
                position = row.position,
                word = row.word.toDomain(),
                studyState = stateMap[row.word.id]?.toDomain(),
                inNotebook = row.word.id in notebookSet,
            )
        }
    }

    override suspend fun getNotebookBook(): Book = db.withTransaction {
        val count = notebookDao.count()
        val existing = bookDao.getByCode(NOTEBOOK_BOOK_CODE)
        if (existing != null) {
            if (existing.total != count) bookDao.updateTotal(existing.id, count)
            return@withTransaction existing.copy(total = count).toDomain()
        }
        val id = (bookDao.getAllBooks().maxOfOrNull { it.id } ?: 0L) + 1
        val entity = BookEntity(
            id = id,
            code = NOTEBOOK_BOOK_CODE,
            name = "生词本",
            total = count,
            isCustom = false,
            source = BookSource.NOTEBOOK.dbValue,
            createdAt = clock.now(),
        )
        bookDao.upsertBook(entity)
        entity.toDomain()
    }

    companion object {
        const val MAX_CUSTOM_BOOK_WORDS = 5000
    }
}
