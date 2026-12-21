package com.personal.offlinevocab.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface LookupHistoryDao {
    @Query("SELECT * FROM lookup_history ORDER BY looked_at DESC LIMIT :limit")
    fun observeHistory(limit: Int): Flow<List<LookupHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: LookupHistoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<LookupHistoryEntity>)

    @Query("DELETE FROM lookup_history WHERE query = :query COLLATE NOCASE")
    suspend fun deleteByQuery(query: String): Int

    @Query("SELECT * FROM lookup_history ORDER BY looked_at ASC, query ASC")
    suspend fun getAll(): List<LookupHistoryEntity>

    @Query("SELECT COUNT(*) FROM lookup_history")
    suspend fun count(): Int

    @Query("DELETE FROM lookup_history")
    suspend fun clear()
}

@Dao
interface LookupFavoriteDao {
    @Query("SELECT * FROM lookup_favorite ORDER BY added_at DESC, query ASC")
    fun observeFavorites(): Flow<List<LookupFavoriteEntity>>

    @Query("SELECT COUNT(*) FROM lookup_favorite WHERE query = :query")
    fun observeIsFavorite(query: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM lookup_favorite WHERE query = :query")
    suspend fun countFavorite(query: String): Int

    @Query("SELECT * FROM lookup_favorite WHERE query = :query")
    suspend fun getFavorite(query: String): LookupFavoriteEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(item: LookupFavoriteEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<LookupFavoriteEntity>)

    @Query("DELETE FROM lookup_favorite WHERE query = :query")
    suspend fun delete(query: String): Int

    @Query("SELECT * FROM lookup_favorite ORDER BY added_at ASC, query ASC")
    suspend fun getAll(): List<LookupFavoriteEntity>

    @Query("SELECT COUNT(*) FROM lookup_favorite")
    suspend fun count(): Int

    @Query("DELETE FROM lookup_favorite")
    suspend fun clear()
}

@Dao
interface OnlineCacheDao {
    @Query("SELECT * FROM online_lookup_cache WHERE query_lc = :queryLc")
    suspend fun get(queryLc: String): OnlineLookupCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: OnlineLookupCacheEntity)

    @Query("SELECT COUNT(*) FROM online_lookup_cache")
    suspend fun count(): Int

    @Query("DELETE FROM online_lookup_cache")
    suspend fun clear()
}
