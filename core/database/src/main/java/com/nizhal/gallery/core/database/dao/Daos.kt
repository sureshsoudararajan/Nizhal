package com.nizhal.gallery.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.nizhal.gallery.core.database.entity.CustomAlbumMediaEntity
import com.nizhal.gallery.core.database.entity.ExcludedFolderEntity
import com.nizhal.gallery.core.database.entity.FavoriteEntity
import com.nizhal.gallery.core.database.entity.FolderAlbumPrefEntity
import com.nizhal.gallery.core.database.entity.HiddenMediaEntity
import com.nizhal.gallery.core.database.entity.PinnedMediaEntity
import com.nizhal.gallery.core.database.entity.RecentlyDeletedEntity
import com.nizhal.gallery.core.database.entity.RecentlyViewedEntity
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FavoriteDao {
    @Query("SELECT * FROM favorites ORDER BY dateAdded DESC")
    fun getAllFavorites(): Flow<List<FavoriteEntity>>

    @Query("SELECT mediaId FROM favorites")
    fun getFavoriteIds(): Flow<List<Long>>

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE mediaId = :mediaId)")
    fun isFavorite(mediaId: Long): Flow<Boolean>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(favorite: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE mediaId = :mediaId")
    suspend fun deleteById(mediaId: Long)

    @Query("SELECT COUNT(*) FROM favorites")
    fun getCount(): Flow<Int>
}

@Dao
interface PinnedMediaDao {
    @Query("SELECT * FROM pinned_media ORDER BY pinnedAt DESC")
    fun getAllPinned(): Flow<List<PinnedMediaEntity>>

    @Query("SELECT mediaId FROM pinned_media")
    fun getPinnedIds(): Flow<List<Long>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(pinned: PinnedMediaEntity)

    @Query("DELETE FROM pinned_media WHERE mediaId = :mediaId")
    suspend fun deleteById(mediaId: Long)
}

@Dao
interface HiddenMediaDao {
    @Query("SELECT * FROM hidden_media ORDER BY hiddenDate DESC")
    fun getAllHidden(): Flow<List<HiddenMediaEntity>>

    @Query("SELECT mediaId FROM hidden_media")
    fun getHiddenIds(): Flow<List<Long>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(hidden: HiddenMediaEntity)

    @Query("DELETE FROM hidden_media WHERE mediaId = :mediaId")
    suspend fun deleteById(mediaId: Long)
}

@Dao
interface CustomAlbumMediaDao {
    @Query("SELECT * FROM custom_album_media ORDER BY addedAt DESC")
    fun getAllEntries(): Flow<List<CustomAlbumMediaEntity>>

    @Query("SELECT * FROM custom_album_media WHERE albumId = :albumId ORDER BY addedAt DESC")
    fun getMediaForAlbum(albumId: Long): Flow<List<CustomAlbumMediaEntity>>

    @Query("SELECT COUNT(*) FROM custom_album_media WHERE albumId = :albumId")
    suspend fun getCountForAlbum(albumId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: CustomAlbumMediaEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<CustomAlbumMediaEntity>)

    @Query("DELETE FROM custom_album_media WHERE albumId = :albumId AND mediaId = :mediaId")
    suspend fun removeFromAlbum(albumId: Long, mediaId: Long)

    @Query("DELETE FROM custom_album_media WHERE albumId = :albumId")
    suspend fun clearAlbum(albumId: Long)
}

@Dao
interface FolderAlbumPrefDao {
    @Query("SELECT * FROM folder_album_prefs")
    fun getAllPrefs(): Flow<List<FolderAlbumPrefEntity>>

    @Query("SELECT * FROM folder_album_prefs WHERE bucketId = :bucketId")
    suspend fun getPref(bucketId: Long): FolderAlbumPrefEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(pref: FolderAlbumPrefEntity)
}

@Dao
interface RecentlyViewedDao {
    @Query("SELECT * FROM recently_viewed ORDER BY lastViewed DESC LIMIT :limit")
    fun getRecent(limit: Int = 100): Flow<List<RecentlyViewedEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: RecentlyViewedEntity)

    @Query(
        "DELETE FROM recently_viewed WHERE mediaId NOT IN (SELECT mediaId FROM recently_viewed ORDER BY lastViewed DESC LIMIT :keepLimit)"
    )
    suspend fun pruneOld(keepLimit: Int = 100)

    @Query("DELETE FROM recently_viewed")
    suspend fun clearAll()
}

@Dao
interface VaultMediaDao {
    @Query("SELECT * FROM vault_media ORDER BY dateAdded DESC")
    fun getAllVaultMedia(): Flow<List<VaultMediaEntity>>

    @Query("SELECT * FROM vault_media WHERE id = :id")
    suspend fun getById(id: Long): VaultMediaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: VaultMediaEntity): Long

    @Query("DELETE FROM vault_media WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface ExcludedFolderDao {
    @Query("SELECT * FROM excluded_folders ORDER BY path ASC")
    fun getAllExcluded(): Flow<List<ExcludedFolderEntity>>

    @Query("SELECT path FROM excluded_folders")
    fun getExcludedPaths(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(folder: ExcludedFolderEntity)

    @Query("DELETE FROM excluded_folders WHERE path = :path")
    suspend fun deleteByPath(path: String)
}

@Dao
interface RecentlyDeletedDao {
    @Query("SELECT * FROM recently_deleted ORDER BY deletedAt DESC")
    fun getAllTrashed(): Flow<List<RecentlyDeletedEntity>>

    @Query("SELECT * FROM recently_deleted WHERE id = :id")
    suspend fun getById(id: Long): RecentlyDeletedEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: RecentlyDeletedEntity): Long

    @Query("DELETE FROM recently_deleted WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM recently_deleted")
    suspend fun clearAll()
}
