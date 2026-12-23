package com.videoshell.app.core.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM site_bookmarks ORDER BY isHome DESC, sortOrder ASC, createdAt DESC")
    fun observeAll(): Flow<List<SiteBookmarkEntity>>

    @Query("SELECT * FROM site_bookmarks ORDER BY isHome DESC, sortOrder ASC, createdAt DESC")
    suspend fun getAll(): List<SiteBookmarkEntity>

    @Query("SELECT * FROM site_bookmarks WHERE isHome = 1 LIMIT 1")
    suspend fun getHomeSite(): SiteBookmarkEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: SiteBookmarkEntity): Long

    @Update
    suspend fun update(item: SiteBookmarkEntity)

    @Delete
    suspend fun delete(item: SiteBookmarkEntity)

    @Query("UPDATE site_bookmarks SET isHome = 0")
    suspend fun clearHomeFlag()

    @Query("UPDATE site_bookmarks SET isHome = 1 WHERE id = :id")
    suspend fun markAsHome(id: Long)

    @Transaction
    suspend fun setHomeSite(id: Long) {
        clearHomeFlag()
        markAsHome(id)
    }
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM play_history ORDER BY lastPlayedAt DESC LIMIT 100")
    fun observeRecent(): Flow<List<PlayHistoryEntity>>

    @Query("SELECT * FROM play_history WHERE pageKey = :pageKey LIMIT 1")
    suspend fun findByPageKey(pageKey: String): PlayHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: PlayHistoryEntity)

    @Query("DELETE FROM play_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM play_history")
    suspend fun clearAll()
}

@Dao
interface AdRuleDao {
    @Query("SELECT * FROM adblock_rules ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<AdBlockRuleEntity>>

    @Query("SELECT * FROM adblock_rules WHERE enabled = 1")
    suspend fun getEnabledRules(): List<AdBlockRuleEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(rule: AdBlockRuleEntity)

    @Delete
    suspend fun delete(rule: AdBlockRuleEntity)
}

@Dao
interface FavoriteDao {
    @Query("SELECT * FROM favorites ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<FavoriteEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE siteId = :siteId AND vodId = :vodId)")
    fun observeIsFavorite(siteId: String, vodId: String): Flow<Boolean>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE siteId = :siteId AND vodId = :vodId")
    suspend fun remove(siteId: String, vodId: String)
}
