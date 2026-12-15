package com.nizhal.gallery.core.common

import java.io.File
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Formats a file size in bytes to a human-readable string.
 * e.g., 1024 -> "1.00 KB", 1048576 -> "1.00 MB"
 */
fun Long.formatFileSize(): String {
    if (this <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    val digitGroups = (Math.log10(this.toDouble()) / Math.log10(1024.0)).toInt()
    val safeGroup = digitGroups.coerceIn(0, units.lastIndex)
    val formatter = DecimalFormat("#,##0.##")
    return "${formatter.format(this / Math.pow(1024.0, safeGroup.toDouble()))} ${units[safeGroup]}"
}

/**
 * Formats a timestamp (millis) to a date string using the given pattern.
 */
fun Long.formatDate(pattern: String = Constants.DATE_FORMAT_DEFAULT): String {
    return try {
        val sdf = SimpleDateFormat(pattern, Locale.getDefault())
        sdf.format(Date(this))
    } catch (_: IllegalArgumentException) {
        ""
    }
}

/**
 * Formats a timestamp (millis) to a time string using the given pattern.
 */
fun Long.formatTime(pattern: String = Constants.TIME_FORMAT_12H): String {
    return try {
        val sdf = SimpleDateFormat(pattern, Locale.getDefault())
        sdf.format(Date(this))
    } catch (_: IllegalArgumentException) {
        ""
    }
}

/**
 * Formats a timestamp (millis) to a date and time string.
 */
fun Long.formatDateTime(datePattern: String = Constants.DATE_FORMAT_DEFAULT, timePattern: String = Constants.TIME_FORMAT_12H): String {
    return "${this.formatDate(datePattern)} ${this.formatTime(timePattern)}"
}

/**
 * Formats a duration in milliseconds to "mm:ss" or "h:mm:ss".
 */
fun Long.formatDuration(): String {
    if (this <= 0) return "0:00"
    val hours = TimeUnit.MILLISECONDS.toHours(this)
    val minutes = TimeUnit.MILLISECONDS.toMinutes(this) % 60
    val seconds = TimeUnit.MILLISECONDS.toSeconds(this) % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

/**
 * Formats remaining playback duration as "-mm:ss" or "-h:mm:ss".
 */
fun formatRemainingDuration(positionMs: Long, durationMs: Long): String {
    if (durationMs <= 0L) return "-0:00"
    val clampedPosition = positionMs.coerceIn(0L, durationMs)
    val remainingMs = (durationMs - clampedPosition).coerceAtLeast(0L)
    return "-${remainingMs.formatDuration()}"
}

/**
 * Returns a relative time string like "Just now", "5 min ago", "2 hours ago", "Yesterday".
 */
fun Long.toRelativeTimeString(): String {
    val now = System.currentTimeMillis()
    val diff = now - this
    return when {
        diff < TimeUnit.MINUTES.toMillis(1) -> "Just now"
        diff < TimeUnit.HOURS.toMillis(1) -> {
            val mins = TimeUnit.MILLISECONDS.toMinutes(diff)
            "$mins min ago"
        }
        diff < TimeUnit.DAYS.toMillis(1) -> {
            val hrs = TimeUnit.MILLISECONDS.toHours(diff)
            "$hrs hour${if (hrs > 1) "s" else ""} ago"
        }
        diff < TimeUnit.DAYS.toMillis(2) -> "Yesterday"
        diff < TimeUnit.DAYS.toMillis(7) -> {
            val days = TimeUnit.MILLISECONDS.toDays(diff)
            "$days days ago"
        }
        else -> this.formatDate()
    }
}

/**
 * Checks if a MIME type represents an image.
 */
fun String.isImageMimeType(): Boolean {
    return this.startsWith("image/")
}

/**
 * Checks if a MIME type represents a video.
 */
fun String.isVideoMimeType(): Boolean {
    return this.startsWith("video/")
}

/**
 * Checks if a MIME type is a supported media type.
 */
fun String.isSupportedMediaType(): Boolean {
    return this in Constants.SUPPORTED_IMAGE_MIME_TYPES ||
        this in Constants.SUPPORTED_VIDEO_MIME_TYPES ||
        this in Constants.VIDEO_CONTAINER_MIME_ALIASES
}

/**
 * Returns true if the given filename/path or MIME type represents a video file,
 * handling missing or misclassified container MIME types such as Matroska (.mkv).
 */
fun isVideoMediaFile(name: String, path: String = "", mimeType: String = ""): Boolean {
    val normMime = mimeType.trim().lowercase(Locale.US)
    val ext = name.getFileExtension().ifBlank { path.getFileExtension() }
    if (ext in Constants.NON_VIDEO_EXTENSIONS) return false
    if (normMime.startsWith("image/") || normMime.startsWith("audio/") || normMime.startsWith("text/")) {
        return false
    }
    if (normMime.startsWith("video/")) return true
    if (normMime in Constants.VIDEO_CONTAINER_MIME_ALIASES) {
        return ext.isBlank() || ext in Constants.SUPPORTED_VIDEO_EXTENSIONS
    }
    return ext in Constants.SUPPORTED_VIDEO_EXTENSIONS
}

/**
 * Normalizes a video MIME type using the file extension when MediaStore provides an empty,
 * generic (`application/octet-stream`), or non-`video/` container MIME type.
 */
fun resolveVideoMimeType(rawMimeType: String?, name: String, path: String = ""): String {
    val cleaned = rawMimeType?.trim().orEmpty()
    val lower = cleaned.lowercase(Locale.US)
    val ext = name.getFileExtension().ifBlank { path.getFileExtension() }
    if (lower.startsWith("video/") && lower != "video/*") {
        return cleaned
    }
    if (ext in Constants.SUPPORTED_VIDEO_EXTENSIONS) {
        return ext.extensionToMimeType()
    }
    if (lower == "application/x-matroska" || lower == "application/matroska") {
        return "video/x-matroska"
    }
    return cleaned.takeIf { lower.startsWith("video/") } ?: "video/*"
}

/**
 * Returns the file extension from a path or filename.
 */
fun String.getFileExtension(): String {
    return this.substringAfterLast('.', "").lowercase(Locale.US)
}

/**
 * Returns the filename without extension.
 */
fun String.getFileNameWithoutExtension(): String {
    return this.substringBeforeLast('.')
}

/**
 * Returns a MIME type guess from a file extension.
 */
fun String.extensionToMimeType(): String {
    return when (this.lowercase(Locale.US)) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "bmp" -> "image/bmp"
        "heif" -> "image/heif"
        "heic" -> "image/heic"
        "avif" -> "image/avif"
        "dng" -> "image/x-adobe-dng"
        "svg" -> "image/svg+xml"
        "mp4" -> "video/mp4"
        "m4v" -> "video/m4v"
        "3gp", "3gpp" -> "video/3gpp"
        "3g2" -> "video/3gpp2"
        "avi", "divx" -> "video/avi"
        "mkv", "mk3d" -> "video/x-matroska"
        "webm" -> "video/webm"
        "mov" -> "video/quicktime"
        "ts", "m2ts", "mts" -> "video/mp2t"
        "flv" -> "video/x-flv"
        "wmv" -> "video/x-ms-wmv"
        "asf" -> "video/x-ms-asf"
        "mpg", "mpeg", "vob" -> "video/mpeg"
        "ogv" -> "video/ogg"
        else -> "application/octet-stream"
    }
}

/**
 * Returns dimension string "W × H".
 */
fun Pair<Int, Int>.formatDimensions(): String {
    return "$first × $second"
}

/**
 * Returns aspect ratio string.
 */
fun Pair<Int, Int>.aspectRatio(): Float {
    if (second == 0) return 1f
    return first.toFloat() / second.toFloat()
}

/**
 * Sanitizes a user/MediaStore-supplied filename so it cannot contain path separators, traversal
 * segments, control/NUL characters, or exceed safe filesystem filename limits.
 */
fun sanitizeFileName(raw: String, fallback: String = "media", maxLength: Int = 120): String {
    val safeFallback = fallback.ifBlank { "media" }
    val cleaned = raw
        .filterNot { it.code < 0x20 || it.code == 0x7F }
        .replace('/', '_')
        .replace('\\', '_')
        .replace(':', '_')
        .replace('*', '_')
        .replace('?', '_')
        .replace('"', '_')
        .replace('<', '_')
        .replace('>', '_')
        .replace('|', '_')
        .replace(Regex("\\.{2,}"), "_")
        .replace(Regex("_+"), "_")
        .trim()
        .trim('.')
    val candidate = cleaned.ifBlank { safeFallback }
    if (candidate.length <= maxLength) return candidate
    val dotIdx = candidate.lastIndexOf('.')
    if (dotIdx in 1 until candidate.lastIndex) {
        val ext = candidate.substring(dotIdx).take(16)
        val maxStem = (maxLength - ext.length).coerceAtLeast(1)
        return candidate.substring(0, dotIdx).take(maxStem).trimEnd('.') + ext
    }
    return candidate.take(maxLength)
}

/**
 * Extracts a safe alphanumeric extension (or falls back by media kind) for cache files.
 */
fun sanitizeFileExtension(name: String, mimeType: String = "", isVideo: Boolean = false): String {
    val ignoredInternalExtensions = setOf("nzl", "nzlt", "meta", "thumb", "tmp", "bak")
    val rawExt = name.substringAfterLast('.', "")
        .filter { it.isLetterOrDigit() }
        .lowercase(Locale.US)
        .take(10)
    if (rawExt.isNotBlank() && rawExt !in ignoredInternalExtensions) return rawExt
    val fromMime = mimeType.substringAfter('/', "").substringBefore(';')
        .filter { it.isLetterOrDigit() }
        .lowercase(Locale.US)
        .take(10)
    if (fromMime.isNotBlank()) return fromMime
    return if (isVideo) "mp4" else "jpg"
}

/**
 * Resolves [childName] under [parentDir] after sanitization and verifies the canonical path
 * stays strictly within [parentDir].
 */
fun resolveSafeChildFile(parentDir: File, childName: String): File {
    val safeName = sanitizeFileName(childName)
    val canonicalParent = parentDir.canonicalFile
    val candidate = File(canonicalParent, safeName)
    val canonicalCandidate = candidate.canonicalFile
    val parentPrefix = canonicalParent.path.let {
        if (it.endsWith(File.separator)) it else it + File.separator
    }
    require(canonicalCandidate.path.startsWith(parentPrefix)) {
        "Resolved path escapes target directory"
    }
    return candidate
}
