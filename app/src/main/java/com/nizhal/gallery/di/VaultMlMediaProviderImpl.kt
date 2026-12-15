package com.nizhal.gallery.di

import com.nizhal.gallery.core.database.dao.VaultMediaDao
import com.nizhal.gallery.core.media.ml.VaultMlMediaProvider
import com.nizhal.gallery.core.media.ml.VaultMlSource
import com.nizhal.gallery.core.security.AppLockManager
import com.nizhal.gallery.core.security.VaultManager
import com.nizhal.gallery.core.security.VaultSessionMode
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

@Singleton
class VaultMlMediaProviderImpl @Inject constructor(
    private val appLockManager: AppLockManager,
    private val vaultMediaDao: VaultMediaDao,
    private val vaultManager: VaultManager
) : VaultMlMediaProvider {

    override suspend fun isRealVaultUnlocked(): Boolean {
        return appLockManager.isVaultUnlocked.value &&
            appLockManager.vaultSessionMode.value == VaultSessionMode.REAL
    }

    override suspend fun listUnlockedRealVaultSources(): List<VaultMlSource> {
        if (!isRealVaultUnlocked()) return emptyList()
        return vaultMediaDao.getAllVaultMedia().first().map { entity ->
            VaultMlSource(
                vaultId = entity.id,
                contentSignature = "${entity.sizeBytes}_${entity.dateAdded}",
                displayName = entity.displayName,
                isVideo = entity.isVideo,
                loadThumbnailBytes = {
                    if (!isRealVaultUnlocked()) {
                        null
                    } else {
                        vaultManager.decryptThumbnailBytes(entity).getOrNull()
                    }
                }
            )
        }
    }
}
