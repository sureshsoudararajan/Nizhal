package com.nizhal.gallery.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "ml_indexed_media",
    indices = [
        Index(value = ["mediaId"]),
        Index(value = ["isVaultMedia"]),
        Index(value = ["isDocumentOrScreenshot"])
    ]
)
data class MlIndexedMediaEntity(
    @PrimaryKey val mediaKey: String,
    val mediaId: Long,
    val isVaultMedia: Boolean,
    val contentSignature: String,
    val dHashHex: String? = null,
    val visualEmbedding: ByteArray? = null,
    val blurScore: Double? = null,
    val isDocumentOrScreenshot: Boolean = false,
    val suggestionDismissed: Boolean = false,
    val labelsCsv: String = "",
    val updatedAtMs: Long = 0L
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MlIndexedMediaEntity) return false
        return mediaKey == other.mediaKey &&
            mediaId == other.mediaId &&
            isVaultMedia == other.isVaultMedia &&
            contentSignature == other.contentSignature &&
            dHashHex == other.dHashHex &&
            visualEmbedding.contentEqualsNullable(other.visualEmbedding) &&
            blurScore == other.blurScore &&
            isDocumentOrScreenshot == other.isDocumentOrScreenshot &&
            suggestionDismissed == other.suggestionDismissed &&
            labelsCsv == other.labelsCsv &&
            updatedAtMs == other.updatedAtMs
    }

    override fun hashCode(): Int {
        var result = mediaKey.hashCode()
        result = 31 * result + mediaId.hashCode()
        result = 31 * result + isVaultMedia.hashCode()
        result = 31 * result + contentSignature.hashCode()
        result = 31 * result + (dHashHex?.hashCode() ?: 0)
        result = 31 * result + (visualEmbedding?.contentHashCode() ?: 0)
        result = 31 * result + (blurScore?.hashCode() ?: 0)
        result = 31 * result + isDocumentOrScreenshot.hashCode()
        result = 31 * result + suggestionDismissed.hashCode()
        result = 31 * result + labelsCsv.hashCode()
        result = 31 * result + updatedAtMs.hashCode()
        return result
    }
}

@Entity(
    tableName = "ml_people_clusters",
    indices = [Index(value = ["isHidden"])]
)
data class MlPersonClusterEntity(
    @PrimaryKey(autoGenerate = true) val clusterId: Long = 0,
    val name: String,
    val isHidden: Boolean = false,
    val coverFaceId: Long? = null,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
)

@Entity(
    tableName = "ml_faces",
    indices = [
        Index(value = ["mediaKey"]),
        Index(value = ["clusterId"]),
        Index(value = ["isVaultMedia"])
    ]
)
data class MlFaceEntity(
    @PrimaryKey(autoGenerate = true) val faceId: Long = 0,
    val mediaKey: String,
    val mediaId: Long,
    val isVaultMedia: Boolean,
    val clusterId: Long? = null,
    val confidence: Float,
    val boxLeft: Float,
    val boxTop: Float,
    val boxRight: Float,
    val boxBottom: Float,
    val encryptedEmbedding: ByteArray,
    val thumbnailPath: String? = null,
    val createdAtMs: Long = 0L
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MlFaceEntity) return false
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
            encryptedEmbedding.contentEquals(other.encryptedEmbedding) &&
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
        result = 31 * result + encryptedEmbedding.contentHashCode()
        result = 31 * result + (thumbnailPath?.hashCode() ?: 0)
        result = 31 * result + createdAtMs.hashCode()
        return result
    }
}

@Entity(
    tableName = "ocr_indexed_text",
    indices = [
        Index(value = ["mediaId"]),
        Index(value = ["isVaultMedia"]),
        Index(value = ["hasText"])
    ]
)
data class OcrIndexedTextEntity(
    @PrimaryKey val mediaKey: String,
    val mediaId: Long,
    val isVaultMedia: Boolean = false,
    val contentSignature: String,
    val encryptedText: String,
    val hasText: Boolean = false,
    val updatedAtMs: Long = 0L
)

private fun ByteArray?.contentEqualsNullable(other: ByteArray?): Boolean {
    if (this === other) return true
    if (this == null || other == null) return false
    return this.contentEquals(other)
}
