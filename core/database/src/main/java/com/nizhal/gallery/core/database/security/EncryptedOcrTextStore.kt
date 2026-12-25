package com.nizhal.gallery.core.database.security

import com.nizhal.gallery.core.database.dao.OcrIndexedTextDao
import com.nizhal.gallery.core.database.entity.OcrIndexedTextEntity
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Encrypts all OCR-extracted text with Android Keystore AES-256-GCM (+ column AAD) before
 * persisting to Room SQLite so plaintext image text never resides on disk or leaks outside the app.
 *
 * A transient lowercase in-memory cache accelerates repeated search queries and is cleared on
 * lock/wipe/eviction — never written to disk. Vault media rows are strictly excluded.
 */
@Singleton
class EncryptedOcrTextStore @Inject constructor(private val ocrDao: OcrIndexedTextDao) {
    private data class CachedEntry(val mediaId: Long, val contentSignature: String, val lowerText: String)

    private val memoryCache = ConcurrentHashMap<String, CachedEntry>()

    fun observePublicIndexedCount(): Flow<Int> = ocrDao.observeAllPublic().map { it.size }

    fun observePublicWithTextCount(): Flow<Int> = ocrDao.observeAllPublic().map { rows ->
        rows.count { it.hasText }
    }

    suspend fun getAllPublicSignatureMap(): Map<String, String> = ocrDao.getAllPublicSync().associate { it.mediaKey to it.contentSignature }

    suspend fun getAllPublicKeys(): Set<String> = ocrDao.getAllPublicSync().mapTo(HashSet()) { it.mediaKey }

    suspend fun savePublicOcrText(
        mediaKey: String,
        mediaId: Long,
        contentSignature: String,
        plainText: String,
        updatedAtMs: Long = System.currentTimeMillis()
    ) {
        val cleaned = plainText.trim()
        val hasText = cleaned.isNotEmpty()
        val cipherText = VaultMetadataFieldCipher.encryptField(
            plaintext = cleaned,
            columnAad = VaultMetadataFieldCipher.AAD_OCR_TEXT
        )
        ocrDao.upsert(
            OcrIndexedTextEntity(
                mediaKey = mediaKey,
                mediaId = mediaId,
                isVaultMedia = false,
                contentSignature = contentSignature,
                encryptedText = cipherText,
                hasText = hasText,
                updatedAtMs = updatedAtMs
            )
        )
        if (hasText) {
            memoryCache[mediaKey] = CachedEntry(
                mediaId = mediaId,
                contentSignature = contentSignature,
                lowerText = cleaned.lowercase(Locale.ROOT)
            )
        } else {
            memoryCache.remove(mediaKey)
        }
    }

    suspend fun searchPublicMediaIds(query: String): Set<Long> {
        val tokens = query.trim().lowercase(Locale.ROOT)
            .split(WHITESPACE_REGEX)
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptySet()

        val rows = ocrDao.getPublicWithTextSync()
        if (rows.isEmpty()) {
            memoryCache.clear()
            return emptySet()
        }

        val activeKeys = HashSet<String>(rows.size)
        val matchedIds = HashSet<Long>()
        for (row in rows) {
            activeKeys.add(row.mediaKey)
            val cached = memoryCache[row.mediaKey]
            val lowerText = if (cached != null && cached.contentSignature == row.contentSignature) {
                cached.lowerText
            } else {
                val decrypted = VaultMetadataFieldCipher.decryptField(
                    stored = row.encryptedText,
                    columnAad = VaultMetadataFieldCipher.AAD_OCR_TEXT
                ).lowercase(Locale.ROOT)
                memoryCache[row.mediaKey] = CachedEntry(
                    mediaId = row.mediaId,
                    contentSignature = row.contentSignature,
                    lowerText = decrypted
                )
                decrypted
            }
            if (lowerText.isNotEmpty() && tokens.all { lowerText.contains(it) }) {
                matchedIds.add(row.mediaId)
            }
        }
        memoryCache.keys.retainAll(activeKeys)
        return matchedIds
    }

    suspend fun deleteByMediaKey(mediaKey: String) {
        memoryCache.remove(mediaKey)
        ocrDao.deleteByMediaKey(mediaKey)
    }

    suspend fun deleteByMediaId(mediaId: Long) {
        memoryCache.remove("pub:$mediaId")
        ocrDao.deleteByMediaId(mediaId)
    }

    suspend fun deleteByMediaIds(mediaIds: Collection<Long>) {
        if (mediaIds.isEmpty()) return
        val keys = mediaIds.map { "pub:$it" }
        deleteByMediaKeys(keys)
    }

    suspend fun deleteByMediaKeys(mediaKeys: List<String>) {
        if (mediaKeys.isEmpty()) return
        mediaKeys.forEach { memoryCache.remove(it) }
        mediaKeys.chunked(500).forEach { chunk ->
            ocrDao.deleteByMediaKeys(chunk)
        }
    }

    suspend fun clearAll() {
        memoryCache.clear()
        ocrDao.clearAll()
    }

    fun evictMemoryCache() {
        memoryCache.clear()
    }

    companion object {
        private val WHITESPACE_REGEX = Regex("\\s+")
    }
}
