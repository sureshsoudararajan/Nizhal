package com.nizhal.gallery

import android.content.Context
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.key.Keyer
import coil.request.Options
import com.nizhal.gallery.core.security.AppLockManager
import com.nizhal.gallery.core.security.VaultManager
import com.nizhal.gallery.core.security.VaultThumbnailRequest
import okio.Buffer

internal class VaultThumbnailKeyer : Keyer<VaultThumbnailRequest> {
    override fun key(data: VaultThumbnailRequest, options: Options): String =
        "vault_thumb:${data.entity.id}:${data.entity.encryptedFileName}"
}

internal class VaultThumbnailFetcher(
    private val data: VaultThumbnailRequest,
    private val vaultManager: VaultManager,
    private val appLockManager: AppLockManager,
    private val context: Context
) : Fetcher {

    override suspend fun fetch(): FetchResult {
        check(appLockManager.isVaultUnlocked.value) { "Vault is locked" }
        val decryptedBytes = vaultManager.decryptThumbnailBytes(data.entity).getOrThrow()
        check(appLockManager.isVaultUnlocked.value) { "Vault locked before thumbnail decode completed" }
        val buffer = Buffer().write(decryptedBytes)
        val mimeType = if (data.entity.isVideo) "image/jpeg" else data.entity.mimeType
        return SourceResult(
            source = ImageSource(source = buffer, context = context),
            mimeType = mimeType,
            dataSource = DataSource.MEMORY
        )
    }

    class Factory(
        private val vaultManager: VaultManager,
        private val appLockManager: AppLockManager
    ) : Fetcher.Factory<VaultThumbnailRequest> {
        override fun create(
            data: VaultThumbnailRequest,
            options: Options,
            imageLoader: ImageLoader
        ): Fetcher = VaultThumbnailFetcher(
            data = data,
            vaultManager = vaultManager,
            appLockManager = appLockManager,
            context = options.context
        )
    }
}
