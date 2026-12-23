package com.nizhal.gallery.core.database.security

import com.nizhal.gallery.core.database.dao.MlFaceDao
import com.nizhal.gallery.core.database.entity.MlFaceEntity
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

data class DecryptedMlFace(
    val faceId: Long,
    val mediaKey: String,
    val mediaId: Long,
    val isVaultMedia: Boolean,
    val clusterId: Long?,
    val confidence: Float,
    val boxLeft: Float,
    val boxTop: Float,
    val boxRight: Float,
    val boxBottom: Float,
    val embedding: FloatArray,
    val thumbnailPath: String?,
    val createdAtMs: Long
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DecryptedMlFace) return false
        return faceId == other.faceId &&
            mediaKey == other.mediaKey &&
            mediaId == other.mediaId &&
            isVaultMedia == other.isVaultMedia &&
            clusterId == other.clusterId &&
            confidence == other.confidence &&
            boxLeft == other.boxLeft &&
            boxTop == other.boxTop &&
            boxRight == other.boxRight &&
            boxBottom == other.boxBottom &&
            embedding.contentEquals(other.embedding) &&
            thumbnailPath == other.thumbnailPath &&
            createdAtMs == other.createdAtMs
    }

    override fun hashCode(): Int {
        var result = faceId.hashCode()
        result = 31 * result + mediaKey.hashCode()
        result = 31 * result + mediaId.hashCode()
        result = 31 * result + isVaultMedia.hashCode()
        result = 31 * result + (clusterId?.hashCode() ?: 0)
        result = 31 * result + confidence.hashCode()
        result = 31 * result + boxLeft.hashCode()
        result = 31 * result + boxTop.hashCode()
        result = 31 * result + boxRight.hashCode()
        result = 31 * result + boxBottom.hashCode()
        result = 31 * result + embedding.contentHashCode()
        result = 31 * result + (thumbnailPath?.hashCode() ?: 0)
        result = 31 * result + createdAtMs.hashCode()
        return result
    }
}

/**
 * Encrypts all persisted face embedding vectors with Android Keystore AES-256-GCM before
 * storing in Room SQLite, ensuring raw biometric templates never reside plaintext on disk.
 */
@Singleton
class EncryptedMlFaceStore @Inject constructor(private val faceDao: MlFaceDao) {

    fun observeAllFaces(): Flow<List<MlFaceEntity>> = faceDao.observeAllFaces()

    suspend fun insertFace(
        mediaKey: String,
        mediaId: Long,
        isVaultMedia: Boolean,
        clusterId: Long?,
        confidence: Float,
        boxLeft: Float,
        boxTop: Float,
        boxRight: Float,
        boxBottom: Float,
        embedding: FloatArray,
        thumbnailPath: String?,
        createdAtMs: Long
    ): Long {
        val rawBytes = VaultMetadataFieldCipher.floatArrayToBytes(embedding)
        val encrypted = VaultMetadataFieldCipher.encryptBytes(
            plainBytes = rawBytes,
            columnAad = VaultMetadataFieldCipher.AAD_FACE_EMBEDDING
        )
        return faceDao.insert(
            MlFaceEntity(
                mediaKey = mediaKey,
                mediaId = mediaId,
                isVaultMedia = isVaultMedia,
                clusterId = clusterId,
                confidence = confidence,
                boxLeft = boxLeft,
                boxTop = boxTop,
                boxRight = boxRight,
                boxBottom = boxBottom,
                encryptedEmbedding = encrypted,
                thumbnailPath = thumbnailPath,
                createdAtMs = createdAtMs
            )
        )
    }

    suspend fun getAllDecryptedFaces(): List<DecryptedMlFace> = faceDao.getAllFacesSync().map(::decrypt)

    suspend fun getDecryptedFacesByCluster(clusterId: Long): List<DecryptedMlFace> = faceDao.getFacesByCluster(clusterId).map(::decrypt)

    suspend fun reassignCluster(oldClusterId: Long, newClusterId: Long) = faceDao.reassignCluster(oldClusterId, newClusterId)

    suspend fun reassignFacesCluster(faceIds: List<Long>, newClusterId: Long) {
        if (faceIds.isNotEmpty()) {
            faceDao.reassignFacesCluster(faceIds, newClusterId)
        }
    }

    suspend fun deleteByMediaKey(mediaKey: String) = faceDao.deleteByMediaKey(mediaKey)

    suspend fun deleteByMediaKeys(mediaKeys: List<String>) {
        mediaKeys.chunked(500).forEach { chunk ->
            if (chunk.isNotEmpty()) faceDao.deleteByMediaKeys(chunk)
        }
    }

    suspend fun deleteVaultFaces() = faceDao.deleteVaultFaces()

    suspend fun clearAll() = faceDao.clearAll()

    private fun decrypt(entity: MlFaceEntity): DecryptedMlFace {
        val plainBytes = VaultMetadataFieldCipher.decryptBytesOrNull(
            stored = entity.encryptedEmbedding,
            columnAad = VaultMetadataFieldCipher.AAD_FACE_EMBEDDING
        )
        val embedding = if (plainBytes != null) {
            VaultMetadataFieldCipher.bytesToFloatArray(plainBytes)
        } else {
            FloatArray(0)
        }
        return DecryptedMlFace(
            faceId = entity.faceId,
            mediaKey = entity.mediaKey,
            mediaId = entity.mediaId,
            isVaultMedia = entity.isVaultMedia,
            clusterId = entity.clusterId,
            confidence = entity.confidence,
            boxLeft = entity.boxLeft,
            boxTop = entity.boxTop,
            boxRight = entity.boxRight,
            boxBottom = entity.boxBottom,
            embedding = embedding,
            thumbnailPath = entity.thumbnailPath,
            createdAtMs = entity.createdAtMs
        )
    }
}
