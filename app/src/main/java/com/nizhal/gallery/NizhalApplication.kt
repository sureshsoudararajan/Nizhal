package com.nizhal.gallery

import android.app.Application
import androidx.annotation.VisibleForTesting
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.nizhal.gallery.core.common.ShareFileHelper
import com.nizhal.gallery.core.database.security.EncryptedOcrTextStore
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.ocr.OcrSearchIndexer
import com.nizhal.gallery.core.media.repository.TrashPurgeScheduler
import com.nizhal.gallery.core.security.AppLockManager
import com.nizhal.gallery.core.security.VaultManager
import com.nizhal.gallery.update.AppUpdateScheduler
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltAndroidApp
class NizhalApplication :
    Application(),
    ImageLoaderFactory {

    @Inject
    lateinit var vaultManager: VaultManager

    @Inject
    lateinit var appLockManager: AppLockManager

    @Inject
    lateinit var preferencesRepository: UserPreferencesRepository

    @Inject
    lateinit var encryptedOcrTextStore: EncryptedOcrTextStore

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @VisibleForTesting
    internal var startupCleanupJob: Job? = null

    @VisibleForTesting
    internal var appLockWarmupJob: Job? = null

    @Volatile
    private var cachedImageLoader: ImageLoader? = null

    override fun onCreate() {
        super.onCreate()
        startupCleanupJob = applicationScope.launch(Dispatchers.IO) {
            VaultManager.wipePreviewCaches(this@NizhalApplication)
            ShareFileHelper.cleanupShareDir(this@NizhalApplication, maxAgeMs = 0L)
            runCatching { TrashPurgeScheduler.enqueuePeriodicPurge(this@NizhalApplication) }
            runCatching {
                val prefs = preferencesRepository.userPreferences.first()
                AppUpdateScheduler.syncPeriodicSchedule(this@NizhalApplication, prefs.autoUpdateCheckEnabled)
                if (prefs.ocrAutoIndexEnabled) {
                    OcrSearchIndexer.scheduleBackgroundIndexing(
                        context = this@NizhalApplication,
                        delaySeconds = 5L
                    )
                }
            }
        }
        appLockWarmupJob = applicationScope.launch(Dispatchers.IO) {
            appLockManager.warmUp()
        }
        applicationScope.launch {
            var wasUnlocked = false
            appLockManager.isVaultUnlocked.collect { unlocked ->
                if (unlocked) {
                    wasUnlocked = true
                } else {
                    encryptedOcrTextStore.evictMemoryCache()
                    if (wasUnlocked) {
                        withContext(Dispatchers.IO) {
                            VaultManager.wipePreviewCaches(this@NizhalApplication)
                        }
                        clearCoilMemoryCache()
                        wasUnlocked = false
                    } else {
                        clearCoilMemoryCache()
                    }
                }
            }
        }
    }

    internal fun clearCoilMemoryCache() {
        cachedImageLoader?.memoryCache?.clear()
    }

    override fun newImageLoader(): ImageLoader {
        return cachedImageLoader ?: synchronized(this) {
            cachedImageLoader ?: buildImageLoader(vaultManager, appLockManager)
                .also { cachedImageLoader = it }
        }
    }

    @VisibleForTesting
    internal fun installTestImageLoader(vault: VaultManager): ImageLoader {
        return buildImageLoader(vault, appLockManager).also {
            cachedImageLoader = it
        }
    }

    private fun buildImageLoader(vault: VaultManager, lockManager: AppLockManager): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                add(VaultThumbnailKeyer())
                add(VaultThumbnailFetcher.Factory(vault, lockManager))
                add(VideoFrameDecoder.Factory())
            }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizePercent(0.05)
                    .build()
            }
            .crossfade(true)
            .build()
    }
}
