package com.nizhal.gallery.core.database.di

import android.content.Context
import androidx.room.Room
import com.nizhal.gallery.core.database.NizhalDatabase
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
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideNizhalDatabase(@ApplicationContext context: Context): NizhalDatabase {
        return Room.databaseBuilder(
            context,
            NizhalDatabase::class.java,
            "nizhal_gallery.db"
        ).addMigrations(*NizhalDatabase.MIGRATIONS)
            .build()
    }

    @Provides fun provideFavoriteDao(db: NizhalDatabase): FavoriteDao = db.favoriteDao()

    @Provides fun providePinnedMediaDao(db: NizhalDatabase): PinnedMediaDao = db.pinnedMediaDao()

    @Provides fun provideHiddenMediaDao(db: NizhalDatabase): HiddenMediaDao = db.hiddenMediaDao()

    @Provides fun provideAlbumDao(db: NizhalDatabase): AlbumDao = db.albumDao()

    @Provides fun provideCustomAlbumMediaDao(db: NizhalDatabase): CustomAlbumMediaDao = db.customAlbumMediaDao()

    @Provides fun provideFolderAlbumPrefDao(db: NizhalDatabase): FolderAlbumPrefDao = db.folderAlbumPrefDao()

    @Provides fun provideRecentlyViewedDao(db: NizhalDatabase): RecentlyViewedDao = db.recentlyViewedDao()

    @Provides fun provideVaultMediaDao(db: NizhalDatabase): VaultMediaDao = db.vaultMediaDao()

    @Provides fun provideExcludedFolderDao(db: NizhalDatabase): ExcludedFolderDao = db.excludedFolderDao()

    @Provides fun provideRecentlyDeletedDao(db: NizhalDatabase): RecentlyDeletedDao = db.recentlyDeletedDao()

    @Provides fun provideMlIndexedMediaDao(db: NizhalDatabase): MlIndexedMediaDao = db.mlIndexedMediaDao()

    @Provides fun provideMlPeopleClusterDao(db: NizhalDatabase): MlPeopleClusterDao = db.mlPeopleClusterDao()

    @Provides fun provideMlFaceDao(db: NizhalDatabase): MlFaceDao = db.mlFaceDao()

    @Provides fun provideOcrIndexedTextDao(db: NizhalDatabase): OcrIndexedTextDao = db.ocrIndexedTextDao()
}
