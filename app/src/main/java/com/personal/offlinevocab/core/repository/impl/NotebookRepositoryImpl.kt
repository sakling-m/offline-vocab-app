package com.personal.offlinevocab.core.repository.impl

import androidx.room.withTransaction
import com.personal.offlinevocab.core.database.AppDatabase
import com.personal.offlinevocab.core.database.BookDao
import com.personal.offlinevocab.core.database.BookEntity
import com.personal.offlinevocab.core.database.BookWordEntity
import com.personal.offlinevocab.core.database.NoteDao
import com.personal.offlinevocab.core.database.NoteEntity
import com.personal.offlinevocab.core.database.NotebookDao
import com.personal.offlinevocab.core.database.NotebookItemEntity
import com.personal.offlinevocab.core.database.ReviewLogDao
import com.personal.offlinevocab.core.database.StudyDao
import com.personal.offlinevocab.core.database.WordDao
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.BookSource
import com.personal.offlinevocab.core.model.NOTEBOOK_BOOK_CODE
import com.personal.offlinevocab.core.model.Note
import com.personal.offlinevocab.core.model.NoteWithWord
import com.personal.offlinevocab.core.model.NotebookEntry
import com.personal.offlinevocab.core.model.WrongWordItem
import com.personal.offlinevocab.core.repository.NotebookRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

class NotebookRepositoryImpl(
    private val db: AppDatabase,
    private val notebookDao: NotebookDao,
    private val noteDao: NoteDao,
    private val wordDao: WordDao,
    private val studyDao: StudyDao,
    private val bookDao: BookDao,
    private val reviewLogDao: ReviewLogDao,
    private val clock: AppClock,
) : NotebookRepository {

    /** 保证生词本虚拟词书行存在并返回其 id（须在事务内调用）。 */
    private suspend fun ensureNotebookBookId(): Long {
        val existing = bookDao.getByCode(NOTEBOOK_BOOK_CODE)
        if (existing != null) return existing.id
        val id = (bookDao.getAllBooks().maxOfOrNull { it.id } ?: 0L) + 1
        bookDao.upsertBook(
            BookEntity(
                id = id,
                code = NOTEBOOK_BOOK_CODE,
                name = "生词本",
                total = notebookDao.count(),
                isCustom = false,
                source = BookSource.NOTEBOOK.dbValue,
                createdAt = clock.now(),
            )
        )
        return id
    }

    private suspend fun syncNotebookBook(bookId: Long) {
        val count = notebookDao.count()
        bookDao.updateTotal(bookId, count)
    }

    override fun observeNotebook(): Flow<List<NotebookEntry>> = combine(
        notebookDao.observeItems(),
        wordDao.observeAllWords(),
        studyDao.observeAllStates(),
    ) { items, words, states ->
        val wordMap = words.associateBy { it.id }
        val stateMap = states.associateBy { it.wordId }
        items.mapNotNull { item ->
            val w = wordMap[item.wordId] ?: return@mapNotNull null
            NotebookEntry(word = w.toDomain(), addedAt = item.addedAt, studyState = stateMap[item.wordId]?.toDomain())
        }
    }

    override fun observeNotebookCount(): Flow<Int> = notebookDao.observeCount()

    override fun observeIsInNotebook(wordId: Long): Flow<Boolean> =
        notebookDao.observeItem(wordId).map { it != null }

    override suspend fun isInNotebook(wordId: Long): Boolean = notebookDao.getItem(wordId) != null

    override suspend fun addToNotebook(wordId: Long): Boolean {
        if (wordDao.getById(wordId) == null) return false
        return db.withTransaction {
            val now = clock.now()
            val inserted = notebookDao.insert(NotebookItemEntity(wordId = wordId, addedAt = now)) > 0
            if (!inserted) return@withTransaction false
            val notebookBookId = ensureNotebookBookId()
            val nextPosition = (bookDao.getMaxPosition(notebookBookId) ?: 0) + 1
            bookDao.upsertBookWord(BookWordEntity(bookId = notebookBookId, wordId = wordId, position = nextPosition))
            syncNotebookBook(notebookBookId)
            true
        }
    }

    override suspend fun removeFromNotebook(wordId: Long): Boolean = db.withTransaction {
        val deleted = notebookDao.delete(wordId) > 0
        if (deleted) {
            val book = bookDao.getByCode(NOTEBOOK_BOOK_CODE)
            if (book != null) {
                bookDao.deleteBookWord(book.id, wordId)
                syncNotebookBook(book.id)
            }
        }
        deleted
    }

    override suspend fun toggleNotebook(wordId: Long): Boolean {
        val inNotebook = notebookDao.getItem(wordId) != null
        return if (inNotebook) {
            removeFromNotebook(wordId)
            false
        } else {
            addToNotebook(wordId)
        }
    }

    override fun observeNotes(wordId: Long): Flow<List<Note>> =
        noteDao.observeNotes(wordId).map { list -> list.map { it.toDomain() } }

    override fun observeAllNotes(): Flow<List<NoteWithWord>> = combine(
        noteDao.observeAllNotes(),
        wordDao.observeAllWords(),
    ) { notes, words ->
        val wordMap = words.associateBy { it.id }
        notes.mapNotNull { n -> wordMap[n.wordId]?.let { NoteWithWord(note = n.toDomain(), word = it.toDomain()) } }
    }

    override suspend fun addNote(wordId: Long, content: String): Long {
        val text = content.trim()
        require(text.isNotEmpty()) { "note content must not be blank" }
        val now = clock.now()
        return noteDao.insert(NoteEntity(wordId = wordId, content = text, createdAt = now, updatedAt = now))
    }

    override suspend fun updateNote(noteId: Long, content: String): Boolean {
        val text = content.trim()
        require(text.isNotEmpty()) { "note content must not be blank" }
        return noteDao.updateContent(noteId, text, clock.now()) > 0
    }

    override suspend fun deleteNote(noteId: Long): Boolean = noteDao.delete(noteId) > 0

    override fun observeWrongWords(): Flow<List<WrongWordItem>> {
        val cutoff = clock.now() - WRONG_WINDOW_MS
        return combine(
            reviewLogDao.observeWrongCounts(cutoff),
            wordDao.observeAllWords(),
            studyDao.observeAllStates(),
        ) { rows, words, states ->
            val wordMap = words.associateBy { it.id }
            val stateMap = states.associateBy { it.wordId }
            rows.mapNotNull { row ->
                val w = wordMap[row.wordId] ?: return@mapNotNull null
                WrongWordItem(
                    word = w.toDomain(),
                    wrongCount = row.wrongCount,
                    lastWrongAt = row.lastWrongAt,
                    studyState = stateMap[row.wordId]?.toDomain(),
                )
            }
        }
    }

    companion object {
        const val WRONG_WINDOW_MS = 30L * 24 * 60 * 60 * 1000
    }
}
