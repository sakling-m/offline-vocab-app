package com.personal.offlinevocab.core.repository.impl

import androidx.room.withTransaction
import com.personal.offlinevocab.core.database.AppDatabase
import com.personal.offlinevocab.core.database.DictDao
import com.personal.offlinevocab.core.database.DictEntryEntity
import com.personal.offlinevocab.core.database.DictSourceEntity
import com.personal.offlinevocab.core.database.LookupFavoriteDao
import com.personal.offlinevocab.core.database.LookupFavoriteEntity
import com.personal.offlinevocab.core.database.LookupHistoryDao
import com.personal.offlinevocab.core.database.LookupHistoryEntity
import com.personal.offlinevocab.core.database.OnlineCacheDao
import com.personal.offlinevocab.core.database.OnlineLookupCacheEntity
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.DictEntryDraft
import com.personal.offlinevocab.core.model.DictHit
import com.personal.offlinevocab.core.model.DictImportResult
import com.personal.offlinevocab.core.model.DictSource
import com.personal.offlinevocab.core.model.DictSourceMeta
import com.personal.offlinevocab.core.model.DuplicateDictPolicy
import com.personal.offlinevocab.core.model.LookupFavorite
import com.personal.offlinevocab.core.model.LookupHistoryItem
import com.personal.offlinevocab.core.model.OnlineCacheEntry
import com.personal.offlinevocab.core.repository.LookupRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

class LookupRepositoryImpl(
    private val db: AppDatabase,
    private val dictDao: DictDao,
    private val lookupHistoryDao: LookupHistoryDao,
    private val lookupFavoriteDao: LookupFavoriteDao,
    private val onlineCacheDao: OnlineCacheDao,
    private val clock: AppClock,
) : LookupRepository {

    override fun observeDictSources(): Flow<List<DictSource>> =
        dictDao.observeSources().map { list -> list.map { it.toDomain() } }

    override suspend fun getDictSource(sourceId: Long): DictSource? =
        dictDao.getSourceWithCount(sourceId)?.toDomain()

    override suspend fun findDictSourceByTitle(title: String): DictSource? {
        val t = title.trim()
        if (t.isEmpty()) return null
        return dictDao.findByTitle(t)?.toDomain()
    }

    override suspend fun importDictSource(
        meta: DictSourceMeta,
        entries: List<DictEntryDraft>,
        onDuplicateTitle: DuplicateDictPolicy,
    ): DictImportResult {
        val title = meta.title.trim()
        require(title.isNotEmpty()) { "dictionary title must not be blank" }
        return db.withTransaction {
            val existing = dictDao.findByTitle(title)
            if (existing != null) {
                when (onDuplicateTitle) {
                    DuplicateDictPolicy.SKIP -> return@withTransaction DictImportResult(
                        sourceId = existing.source.id,
                        imported = false,
                        skipped = true,
                        entryCount = existing.entryCount,
                        reason = "同名词典已存在，已跳过",
                    )
                    DuplicateDictPolicy.OVERWRITE -> dictDao.deleteSource(existing.source.id)
                }
            }
            val now = clock.now()
            val sortOrder = dictDao.getMaxSortOrder() + 1
            val sourceId = dictDao.insertSource(
                DictSourceEntity(
                    title = title,
                    description = meta.description.trim().ifEmpty { null },
                    author = meta.author.trim().ifEmpty { null },
                    email = meta.email.trim().ifEmpty { null },
                    website = meta.website.trim().ifEmpty { null },
                    copyright = meta.copyright.trim().ifEmpty { null },
                    kind = meta.kind.dbValue,
                    enabled = true,
                    sortOrder = sortOrder,
                    createdAt = now,
                )
            )
            val nowRows = ArrayList<DictEntryEntity>(entries.size)
            for (draft in entries) {
                val headword = draft.headword.trim()
                val definition = draft.definition.trim()
                if (headword.isEmpty() || definition.isEmpty()) continue
                val aliases = draft.aliases.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                nowRows.add(
                    DictEntryEntity(
                        sourceId = sourceId,
                        headword = headword,
                        headwordLc = headword.lowercase(),
                        aliases = aliases.takeIf { it.isNotEmpty() }?.joinToString("\n"),
                        definition = definition,
                    )
                )
            }
            nowRows.chunked(INSERT_BATCH).forEach { chunk -> dictDao.insertEntries(chunk) }
            val count = dictDao.countEntries(sourceId)
            DictImportResult(sourceId = sourceId, imported = true, skipped = false, entryCount = count)
        }
    }

    override suspend fun setDictSourceEnabled(sourceId: Long, enabled: Boolean) {
        dictDao.setEnabled(sourceId, enabled)
    }

    override suspend fun reorderDictSources(orderedIds: List<Long>) {
        db.withTransaction {
            val all = dictDao.getAllSources()
            val byId = all.associateBy { it.id }
            val finalOrder = ArrayList<Long>(all.size)
            val seen = HashSet<Long>()
            for (id in orderedIds) {
                if (id in byId && seen.add(id)) finalOrder.add(id)
            }
            for (s in all) {
                if (seen.add(s.id)) finalOrder.add(s.id)
            }
            finalOrder.forEachIndexed { index, id -> dictDao.setSortOrder(id, index) }
        }
    }

    override suspend fun deleteDictSource(sourceId: Long) {
        dictDao.deleteSource(sourceId)
    }

    override suspend fun queryExtensionDicts(queryLc: String): List<DictHit> {
        val q = queryLc.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val token = "\n$q\n"
        val result = ArrayList<DictHit>()
        for (source in dictDao.getEnabledSources()) {
            val entry = dictDao.findMatchingEntry(source.source.id, q, token) ?: continue
            result.add(DictHit(source = source.toDomain(), entry = entry.toDomain()))
        }
        return result
    }

    override suspend fun queryExtensionPrefix(prefixLc: String, limit: Int): List<String> {
        val p = prefixLc.trim().lowercase()
        if (p.isEmpty() || limit <= 0) return emptyList()
        return dictDao.suggestPrefix(WordRepositoryImpl.escapeLike(p) + "%", limit)
    }

    override fun observeHistory(limit: Int): Flow<List<LookupHistoryItem>> {
        if (limit <= 0) return flowOf(emptyList())
        return lookupHistoryDao.observeHistory(limit).map { list -> list.map { it.toDomain() } }
    }

    override suspend fun recordLookup(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        val now = clock.now()
        db.withTransaction {
            lookupHistoryDao.deleteByQuery(q)
            lookupHistoryDao.insert(LookupHistoryEntity(query = q, lookedAt = now))
        }
    }

    override suspend fun deleteHistory(query: String) {
        lookupHistoryDao.deleteByQuery(query.trim())
    }

    override suspend fun clearHistory() {
        lookupHistoryDao.clear()
    }

    override fun observeFavorites(): Flow<List<LookupFavorite>> =
        lookupFavoriteDao.observeFavorites().map { list -> list.map { it.toDomain() } }

    override suspend fun addFavorite(query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return false
        return db.withTransaction {
            if (lookupFavoriteDao.countFavorite(q) > 0) return@withTransaction false
            lookupFavoriteDao.insert(LookupFavoriteEntity(query = q, addedAt = clock.now())) > 0
        }
    }

    override suspend fun removeFavorite(query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return false
        return lookupFavoriteDao.delete(q) > 0
    }

    override suspend fun toggleFavorite(query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return false
        return db.withTransaction {
            if (lookupFavoriteDao.countFavorite(q) > 0) {
                lookupFavoriteDao.delete(q)
                false
            } else {
                lookupFavoriteDao.insert(LookupFavoriteEntity(query = q, addedAt = clock.now())) > 0
            }
        }
    }

    override fun observeIsFavorite(query: String): Flow<Boolean> {
        val q = query.trim()
        if (q.isEmpty()) return flowOf(false)
        return lookupFavoriteDao.observeIsFavorite(q).map { it > 0 }
    }

    override suspend fun getOnlineCache(queryLc: String): OnlineCacheEntry? =
        onlineCacheDao.get(queryLc.trim().lowercase())?.toDomain()

    override suspend fun putOnlineCache(entry: OnlineCacheEntry) {
        onlineCacheDao.upsert(
            OnlineLookupCacheEntity(
                queryLc = entry.queryLc.trim().lowercase(),
                result = entry.resultJson,
                fetchedAt = entry.fetchedAt,
            )
        )
    }

    override suspend fun clearOnlineCache() {
        onlineCacheDao.clear()
    }

    companion object {
        private const val INSERT_BATCH = 500
    }
}
