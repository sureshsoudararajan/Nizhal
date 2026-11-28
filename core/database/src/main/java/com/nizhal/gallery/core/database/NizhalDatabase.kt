package com.nizhal.gallery.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import com.nizhal.gallery.core.database.dao.AlbumDao
import com.nizhal.gallery.core.database.dao.CustomAlbumMediaDao
import com.nizhal.gallery.core.database.dao.ExcludedFolderDao
import com.nizhal.gallery.core.database.dao.FavoriteDao
import com.nizhal.gallery.core.database.dao.FolderAlbumPrefDao
import com.nizhal.gallery.core.database.dao.HiddenMediaDao
import com.nizhal.gallery.core.database.dao.PinnedMediaDao
import com.nizhal.gallery.core.database.dao.RecentlyDeletedDao
import com.nizhal.gallery.core.database.dao.RecentlyViewedDao
import com.nizhal.gallery.core.database.dao.VaultMediaDao
import com.nizhal.gallery.core.database.entity.AlbumEntity
import com.nizhal.gallery.core.database.entity.CustomAlbumMediaEntity
import com.nizhal.gallery.core.database.entity.ExcludedFolderEntity
import com.nizhal.gallery.core.database.entity.FavoriteEntity
import com.nizhal.gallery.core.database.entity.FolderAlbumPrefEntity
import com.nizhal.gallery.core.database.entity.HiddenMediaEntity
import com.nizhal.gallery.core.database.entity.PinnedMediaEntity
import com.nizhal.gallery.core.database.entity.RecentlyDeletedEntity
import com.nizhal.gallery.core.database.entity.RecentlyViewedEntity
import com.nizhal.gallery.core.database.entity.VaultMediaEntity

@Database(
    entities = [
        FavoriteEntity::class,
        PinnedMediaEntity::class,
        HiddenMediaEntity::class,
        AlbumEntity::class,
        CustomAlbumMediaEntity::class,
        FolderAlbumPrefEntity::class,
        RecentlyViewedEntity::class,
        VaultMediaEntity::class,
        ExcludedFolderEntity::class,
        RecentlyDeletedEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class NizhalDatabase : RoomDatabase() {
    abstract fun favoriteDao(): FavoriteDao
    abstract fun pinnedMediaDao(): PinnedMediaDao
    abstract fun hiddenMediaDao(): HiddenMediaDao
    abstract fun albumDao(): AlbumDao
    abstract fun customAlbumMediaDao(): CustomAlbumMediaDao
    abstract fun folderAlbumPrefDao(): FolderAlbumPrefDao
    abstract fun recentlyViewedDao(): RecentlyViewedDao
    abstract fun vaultMediaDao(): VaultMediaDao
    abstract fun excludedFolderDao(): ExcludedFolderDao
    abstract fun recentlyDeletedDao(): RecentlyDeletedDao

    companion object {
        val MIGRATIONS: Array<Migration> = emptyArray()
    }
}
