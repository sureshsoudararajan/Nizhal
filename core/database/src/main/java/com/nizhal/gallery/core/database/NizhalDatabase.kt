package com.nizhal.gallery.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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
import com.nizhal.gallery.core.database.security.EncryptedVaultMediaDao
import com.nizhal.gallery.core.database.security.VaultMetadataFieldCipher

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
    version = 2,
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
    protected abstract fun vaultMediaDaoRaw(): VaultMediaDao
    abstract fun excludedFolderDao(): ExcludedFolderDao
    abstract fun recentlyDeletedDao(): RecentlyDeletedDao

    private val encryptedVaultDao: VaultMediaDao by lazy {
        EncryptedVaultMediaDao(vaultMediaDaoRaw())
    }

    open fun vaultMediaDao(): VaultMediaDao = encryptedVaultDao

    companion object {
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.query("SELECT id, originalPath, displayName FROM vault_media").use { cursor ->
                    val idIdx = cursor.getColumnIndexOrThrow("id")
                    val pathIdx = cursor.getColumnIndexOrThrow("originalPath")
                    val nameIdx = cursor.getColumnIndexOrThrow("displayName")
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idIdx)
                        val rawPath = cursor.getString(pathIdx) ?: ""
                        val rawName = cursor.getString(nameIdx) ?: ""
                        val encPath = if (
                            VaultMetadataFieldCipher.isValidCiphertext(
                                rawPath,
                                VaultMetadataFieldCipher.AAD_ORIGINAL_PATH
                            )
                        ) {
                            rawPath
                        } else {
                            VaultMetadataFieldCipher.encryptField(
                                rawPath,
                                VaultMetadataFieldCipher.AAD_ORIGINAL_PATH
                            )
                        }
                        val encName = if (
                            VaultMetadataFieldCipher.isValidCiphertext(
                                rawName,
                                VaultMetadataFieldCipher.AAD_DISPLAY_NAME
                            )
                        ) {
                            rawName
                        } else {
                            VaultMetadataFieldCipher.encryptField(
                                rawName,
                                VaultMetadataFieldCipher.AAD_DISPLAY_NAME
                            )
                        }
                        db.execSQL(
                            "UPDATE vault_media SET originalPath = ?, displayName = ? WHERE id = ?",
                            arrayOf<Any>(encPath, encName, id)
                        )
                    }
                }
            }
        }

        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2)
    }
}
