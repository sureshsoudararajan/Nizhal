package com.nizhal.gallery.core.media.ml

data class VaultMlSource(
    val vaultId: Long,
    val contentSignature: String,
    val displayName: String,
    val isVideo: Boolean,
    val loadThumbnailBytes: suspend () -> ByteArray?
)

/**
 * Bridge implemented by `:app` over `:core:security` so ML indexing excludes all
 * vault photos by default and only accesses decrypted thumbnails of the real vault
 * when the user explicitly opts in AND has unlocked the real vault.
 */
interface VaultMlMediaProvider {
    suspend fun isRealVaultUnlocked(): Boolean
    suspend fun listUnlockedRealVaultSources(): List<VaultMlSource>
}
