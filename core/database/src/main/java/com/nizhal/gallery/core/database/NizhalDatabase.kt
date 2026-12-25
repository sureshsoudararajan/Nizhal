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
import com.nizhal.gallery.core.database.dao.MlFaceDao
import com.nizhal.gallery.core.database.dao.MlIndexedMediaDao
import com.nizhal.gallery.core.database.dao.MlPeopleClusterDao
import com.nizhal.gallery.core.database.dao.OcrIndexedTextDao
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
import com.nizhal.gallery.core.database.entity.MlFaceEntity
import com.nizhal.gallery.core.database.entity.MlIndexedMediaEntity
import com.nizhal.gallery.core.database.entity.MlPersonClusterEntity
import com.nizhal.gallery.core.database.entity.OcrIndexedTextEntity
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
        MlIndexedMediaEntity::class,
        MlPersonClusterEntity::class,
        MlFaceEntity::class,
        OcrIndexedTextEntity::class
    ],
    version = 4,
    exportSchema = true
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
    abstract fun mlIndexedMediaDao(): MlIndexedMediaDao
    abstract fun mlPeopleClusterDao(): MlPeopleClusterDao
    abstract fun mlFaceDao(): MlFaceDao
    abstract fun ocrIndexedTextDao(): OcrIndexedTextDao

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

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ml_indexed_media` (
                        `mediaKey` TEXT NOT NULL,
                        `mediaId` INTEGER NOT NULL,
                        `isVaultMedia` INTEGER NOT NULL,
                        `contentSignature` TEXT NOT NULL,
                        `dHashHex` TEXT,
                        `visualEmbedding` BLOB,
                        `blurScore` REAL,
                        `isDocumentOrScreenshot` INTEGER NOT NULL,
                        `suggestionDismissed` INTEGER NOT NULL,
                        `labelsCsv` TEXT NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`mediaKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ml_indexed_media_mediaId` ON `ml_indexed_media` (`mediaId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ml_indexed_media_isVaultMedia` ON `ml_indexed_media` (`isVaultMedia`)")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_ml_indexed_media_isDocumentOrScreenshot` " +
                        "ON `ml_indexed_media` (`isDocumentOrScreenshot`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ml_people_clusters` (
                        `clusterId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `isHidden` INTEGER NOT NULL,
                        `coverFaceId` INTEGER,
                        `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ml_people_clusters_isHidden` ON `ml_people_clusters` (`isHidden`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ml_faces` (
                        `faceId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `mediaKey` TEXT NOT NULL,
                        `mediaId` INTEGER NOT NULL,
                        `isVaultMedia` INTEGER NOT NULL,
                        `clusterId` INTEGER,
                        `confidence` REAL NOT NULL,
                        `boxLeft` REAL NOT NULL,
                        `boxTop` REAL NOT NULL,
                        `boxRight` REAL NOT NULL,
                        `boxBottom` REAL NOT NULL,
                        `encryptedEmbedding` BLOB NOT NULL,
                        `thumbnailPath` TEXT,
                        `createdAtMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ml_faces_mediaKey` ON `ml_faces` (`mediaKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ml_faces_clusterId` ON `ml_faces` (`clusterId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ml_faces_isVaultMedia` ON `ml_faces` (`isVaultMedia`)")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ocr_indexed_text` (
                        `mediaKey` TEXT NOT NULL,
                        `mediaId` INTEGER NOT NULL,
                        `isVaultMedia` INTEGER NOT NULL,
                        `contentSignature` TEXT NOT NULL,
                        `encryptedText` TEXT NOT NULL,
                        `hasText` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`mediaKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ocr_indexed_text_mediaId` ON `ocr_indexed_text` (`mediaId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ocr_indexed_text_isVaultMedia` ON `ocr_indexed_text` (`isVaultMedia`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ocr_indexed_text_hasText` ON `ocr_indexed_text` (`hasText`)")
            }
        }

        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
    }
}
