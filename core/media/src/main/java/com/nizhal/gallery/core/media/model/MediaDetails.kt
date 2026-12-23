package com.nizhal.gallery.core.media.model

data class MediaMetadataInfo(
    val mediaItem: MediaItem,
    val fileExtension: String,
    val aspectRatio: String,
    val cameraMake: String? = null,
    val cameraModel: String? = null,
    val lensModel: String? = null,
    val iso: String? = null,
    val exposureTime: String? = null,
    val aperture: String? = null,
    val focalLength: String? = null,
    val focalLength35mm: String? = null,
    val flashMode: String? = null,
    val whiteBalance: String? = null,
    val meteringMode: String? = null,
    val exposureBias: String? = null,
    val software: String? = null,
    val artist: String? = null,
    val gpsCoordinates: String? = null,
    val gpsAltitude: String? = null,
    val orientationLabel: String? = null,
    val colorSpace: String? = null,
    val videoResolution: String? = null,
    val videoCodec: String? = null,
    val frameRate: String? = null,
    val bitrate: String? = null,
    val videoRotation: String? = null,
    val mediaTitle: String? = null,
    val audioCodec: String? = null,
    val audioChannels: String? = null,
    val audioSampleRate: String? = null
)

enum class DuplicateMatchKind {
    EXACT_SHA256,
    SIMILAR_DHASH
}

data class DuplicateGroup(
    val key: String,
    val items: List<MediaItem>,
    val wastedBytes: Long,
    val matchReason: String,
    val matchKind: DuplicateMatchKind = DuplicateMatchKind.EXACT_SHA256
)

data class BlurryImageResult(val item: MediaItem, val sharpnessVariance: Double)

data class StorageStats(
    val totalDeviceBytes: Long,
    val freeDeviceBytes: Long,
    val usedDeviceBytes: Long,
    val photosBytes: Long,
    val photosCount: Int,
    val videosBytes: Long,
    val videosCount: Int,
    val appCacheBytes: Long
)

data class MediaStatisticsSummary(
    val totalItems: Int,
    val totalPhotos: Int,
    val totalVideos: Int,
    val totalSizeBytes: Long,
    val favoriteCount: Int,
    val hiddenCount: Int,
    val albumCount: Int,
    val largestItem: MediaItem?
)

enum class HashAlgorithm(val displayName: String, val jcaName: String) {
    MD5("MD5", "MD5"),
    SHA1("SHA-1", "SHA-1"),
    SHA256("SHA-256", "SHA-256"),
    SHA512("SHA-512", "SHA-512")
}

data class FileHashInfo(val md5: String = "", val sha1: String = "", val sha256: String = "", val sha512: String = "") {
    fun verifyMatch(expectedHash: String): String? {
        val normalized = expectedHash.trim().lowercase()
        if (normalized.isEmpty()) return null
        return when (normalized) {
            md5.lowercase().takeIf { it.isNotEmpty() } -> "MD5"
            sha1.lowercase().takeIf { it.isNotEmpty() } -> "SHA-1"
            sha256.lowercase().takeIf { it.isNotEmpty() } -> "SHA-256"
            sha512.lowercase().takeIf { it.isNotEmpty() } -> "SHA-512"
            else -> null
        }
    }
}

enum class ExportImageFormat(val mimeType: String, val extension: String) {
    JPEG("image/jpeg", "jpg"),
    PNG("image/png", "png"),
    WEBP("image/webp", "webp")
}
