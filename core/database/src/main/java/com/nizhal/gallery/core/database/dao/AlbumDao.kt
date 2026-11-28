package com.nizhal.gallery.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.nizhal.gallery.core.database.entity.AlbumEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AlbumDao {
    @Query("SELECT * FROM custom_albums ORDER BY isPinned DESC, sortOrder ASC, name ASC")
    fun getAllAlbums(): Flow<List<AlbumEntity>>

    @Query("SELECT * FROM custom_albums WHERE parentAlbumId IS NULL ORDER BY isPinned DESC, sortOrder ASC, name ASC")
    fun getRootAlbums(): Flow<List<AlbumEntity>>

    @Query("SELECT * FROM custom_albums WHERE parentAlbumId = :parentId ORDER BY isPinned DESC, sortOrder ASC, name ASC")
    fun getChildAlbums(parentId: Long): Flow<List<AlbumEntity>>

    @Query("SELECT * FROM custom_albums WHERE id = :id")
    fun getAlbumById(id: Long): Flow<AlbumEntity?>

    @Query("SELECT * FROM custom_albums WHERE id = :id")
    suspend fun getAlbumByIdOnce(id: Long): AlbumEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAlbum(album: AlbumEntity): Long

    @Update
    suspend fun updateAlbum(album: AlbumEntity)

    @Query("UPDATE custom_albums SET name = :name WHERE id = :id")
    suspend fun renameAlbum(id: Long, name: String)

    @Query("UPDATE custom_albums SET isPinned = :isPinned WHERE id = :id")
    suspend fun setPinned(id: Long, isPinned: Boolean)

    @Query("UPDATE custom_albums SET isHidden = :isHidden WHERE id = :id")
    suspend fun setHidden(id: Long, isHidden: Boolean)

    @Query("UPDATE custom_albums SET coverUri = :coverUri WHERE id = :id")
    suspend fun setCoverUri(id: Long, coverUri: String?)

    @Query("DELETE FROM custom_albums WHERE id = :id")
    suspend fun deleteAlbum(id: Long)
}
