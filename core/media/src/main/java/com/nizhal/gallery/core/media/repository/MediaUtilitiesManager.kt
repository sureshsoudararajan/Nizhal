package com.nizhal.gallery.core.media.repository

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import com.nizhal.gallery.core.common.IoDispatcher
import com.nizhal.gallery.core.common.suspendRunCatching
import com.nizhal.gallery.core.database.dao.FavoriteDao
import com.nizhal.gallery.core.database.dao.HiddenMediaDao
import com.nizhal.gallery.core.media.model.Album
import com.nizhal.gallery.core.media.model.BlurryImageResult
import com.nizhal.gallery.core.media.model.DuplicateGroup
import com.nizhal.gallery.core.media.model.DuplicateMatchKind
import com.nizhal.gallery.core.media.model.ExportImageFormat
import com.nizhal.gallery.core.media.model.FileHashInfo
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.model.MediaStatisticsSummary
import com.nizhal.gallery.core.media.model.StorageStats
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MediaUtilitiesManager @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    private val mediaRepository: MediaRepository,
    private val favoriteDao: FavoriteDao,
    private val hiddenMediaDao: HiddenMediaDao,
) {
    /**
     * Finds exact duplicate files using streaming SHA-256 hashes, pre-filtered by identical size.
     */
    suspend fun findExactDuplicates(items: List<MediaItem>): List<DuplicateGroup> = withContext(ioDispatcher) {
        val candidatesBySize = items.filter { it.size > 0L }.groupBy { it.size }.filterValues { it.size > 1 }
        val byHash = mutableMapOf<String, MutableList<MediaItem>>()

        for ((_, sameSizeItems) in candidatesBySize) {
            for (item in sameSizeItems) {
                val hash = computeSha256(item.uri) ?: continue
                byHash.getOrPut(hash) { mutableListOf() }.add(item)
            }
        }

        byHash.filterValues { it.size > 1 }.map { (hash, dupItems) ->
            val sorted = dupItems.sortedBy { it.effectiveTimestampMillis }
            DuplicateGroup(
                key = hash,
                items = sorted,
                wastedBytes = sorted.drop(1).sumOf { it.size },
                matchReason = "Identical SHA-256 checksum",
                matchKind = DuplicateMatchKind.EXACT_SHA256
            )
        }.sortedByDescending { it.wastedBytes }
    }

    /**
     * Non-AI perceptual similarity detection using 9x8 difference hash (dHash) Hamming distance.
     */
    suspend fun findSimilarImages(items: List<MediaItem>, maxHammingDistance: Int = 6): List<DuplicateGroup> =
        withContext(ioDispatcher) {
            val images = items.filter { it.isImage }.take(1500)
            val hashes = images.mapNotNull { item ->
                computeDHash(item.uri)?.let { hash -> item to hash }
            }
            val visited = HashSet<Long>()
            val groups = mutableListOf<DuplicateGroup>()

            for (i in hashes.indices) {
                val (baseItem, baseHash) = hashes[i]
                if (baseItem.id in visited) continue
                val cluster = mutableListOf(baseItem)
                for (j in i + 1 until hashes.size) {
                    val (otherItem, otherHash) = hashes[j]
                    if (otherItem.id in visited) continue
                    val dist = java.lang.Long.bitCount(baseHash xor otherHash)
                    if (dist <= maxHammingDistance) {
                        cluster.add(otherItem)
                        visited.add(otherItem.id)
                    }
                }
                if (cluster.size > 1) {
                    visited.add(baseItem.id)
                    groups.add(
                        DuplicateGroup(
                            key = "dhash_${baseItem.id}",
                            items = cluster,
                            wastedBytes = cluster.drop(1).sumOf { it.size },
                            matchReason = "Visually similar (dHash)",
                            matchKind = DuplicateMatchKind.SIMILAR_DHASH
                        )
                    )
                }
            }
            groups.sortedByDescending { it.wastedBytes }
        }

    fun findLargeFiles(items: List<MediaItem>, minBytes: Long = 20L * 1024L * 1024L): List<MediaItem> {
        return items.filter { it.size >= minBytes }.sortedByDescending { it.size }
    }

    fun findEmptyAlbums(albums: List<Album>): List<Album> {
        return albums.filter { it.mediaCount == 0 }
    }

    fun findZeroByteOrBrokenMedia(items: List<MediaItem>): List<MediaItem> {
        return items.filter { it.size <= 0L || (it.isImage && (it.width <= 0 || it.height <= 0)) }
    }

    /**
     * Identifies screenshots using bucket, relative path, file path, and naming heuristics.
     */
    fun findScreenshots(items: List<MediaItem>): List<MediaItem> {
        return items.filter { item ->
            if (!item.isImage) return@filter false
            val bucket = item.bucketName.lowercase()
            val rel = item.relativePath.lowercase()
            val path = item.path.lowercase()
            val name = item.name.lowercase()
            bucket.contains("screenshot") ||
                rel.contains("screenshot") ||
                path.contains("/screenshots/") ||
                name.startsWith("screenshot")
        }.sortedByDescending { it.effectiveTimestampMillis }
    }

    /**
     * Detects potentially blurry images by computing the discrete Laplacian variance of luminance
     * on downscaled copies (low variance indicates lack of sharp high-frequency edges).
     */
    suspend fun findBlurryImages(
        items: List<MediaItem>,
        varianceThreshold: Double = 45.0,
        maxCandidates: Int = 500
    ): List<BlurryImageResult> = withContext(ioDispatcher) {
        val candidates = items.filter { it.isImage && it.size > 0L }.take(maxCandidates)
        val results = mutableListOf<BlurryImageResult>()
        for (item in candidates) {
            val bmp = runCatching { decodeSampledBitmap(item.uri, maxDim = 160) }.getOrNull() ?: continue
            try {
                val variance = computeLaplacianVariance(bmp)
                if (variance < varianceThreshold) {
                    results.add(BlurryImageResult(item = item, sharpnessVariance = variance))
                }
            } finally {
                bmp.recycle()
            }
        }
        results.sortedBy { it.sharpnessVariance }
    }

    internal fun computeLaplacianVariance(bitmap: Bitmap): Double {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 3 || h < 3) return 0.0
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val lum = DoubleArray(w * h)
        for (i in pixels.indices) {
            val c = pixels[i]
            lum[i] = 0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)
        }
        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        for (y in 1 until (h - 1)) {
            val rowOffset = y * w
            for (x in 1 until (w - 1)) {
                val idx = rowOffset + x
                val lap = lum[idx - w] + lum[idx + w] + lum[idx - 1] + lum[idx + 1] - 4.0 * lum[idx]
                sum += lap
                sumSq += lap * lap
                count++
            }
        }
        if (count == 0) return 0.0
        val mean = sum / count
        return (sumSq / count - mean * mean).coerceAtLeast(0.0)
    }

    suspend fun computeFileHashes(uri: Uri): FileHashInfo? = mediaRepository.computeFileHashes(uri)

    suspend fun batchStripGpsMetadata(items: List<MediaItem>): Int = withContext(ioDispatcher) {
        var count = 0
        items.filter { it.isImage }.forEach { item ->
            if (mediaRepository.createGpsStrippedCopy(item).isSuccess) count++
        }
        count
    }

    suspend fun createPhotoCollage(items: List<MediaItem>, targetColumns: Int = 0): Result<Uri> =
        withContext(ioDispatcher) {
            suspendRunCatching {
                val images = items.filter { it.isImage }.take(9)
                require(images.size >= 2) { "Select 2 to 9 images for collage" }
                val cols = if (targetColumns > 0) {
                    targetColumns.coerceIn(1, images.size)
                } else if (images.size <= 4) {
                    2
                } else {
                    3
                }
                val rows = (images.size + cols - 1) / cols
                val cellSize = 600
                val gap = 16
                val canvasW = cols * cellSize + (cols + 1) * gap
                val canvasH = rows * cellSize + (rows + 1) * gap
                val outBmp = Bitmap.createBitmap(canvasW, canvasH, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(outBmp)
                canvas.drawColor(Color.BLACK)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

                images.forEachIndexed { idx, item ->
                    val bmp = decodeSampledBitmap(item.uri, maxDim = cellSize) ?: return@forEachIndexed
                    val r = idx / cols
                    val c = idx % cols
                    val left = gap + c * (cellSize + gap)
                    val top = gap + r * (cellSize + gap)
                    val srcRect = centerSquareRect(bmp.width, bmp.height)
                    val dstRect = Rect(left, top, left + cellSize, top + cellSize)
                    canvas.drawBitmap(bmp, srcRect, dstRect, paint)
                    bmp.recycle()
                }
                val fileName = "Nizhal_Collage_${System.currentTimeMillis()}.jpg"
                val outUri = saveBitmapToPictures(outBmp, fileName, ExportImageFormat.JPEG, 92)
                outBmp.recycle()
                mediaRepository.refreshMedia()
                outUri
            }
        }

    private fun centerSquareRect(width: Int, height: Int): Rect {
        val side = minOf(width, height).coerceAtLeast(1)
        val x = ((width - side) / 2).coerceAtLeast(0)
        val y = ((height - side) / 2).coerceAtLeast(0)
        return Rect(x, y, x + side, y + side)
    }

    suspend fun computeStorageStats(items: List<MediaItem>): StorageStats = withContext(ioDispatcher) {
        val statFs = StatFs(Environment.getDataDirectory().path)
        val total = statFs.totalBytes
        val free = statFs.availableBytes
        val photos = items.filter { it.isImage }
        val videos = items.filter { it.isVideo }
        val cacheBytes = calculateDirSize(context.cacheDir)
        StorageStats(
            totalDeviceBytes = total,
            freeDeviceBytes = free,
            usedDeviceBytes = (total - free).coerceAtLeast(0L),
            photosBytes = photos.sumOf { it.size },
            photosCount = photos.size,
            videosBytes = videos.sumOf { it.size },
            videosCount = videos.size,
            appCacheBytes = cacheBytes
        )
    }

    suspend fun computeStatisticsSummary(items: List<MediaItem>, albums: List<Album>): MediaStatisticsSummary =
        withContext(ioDispatcher) {
            val favCount = favoriteDao.getCount().first()
            val hiddenCount = hiddenMediaDao.getHiddenIds().first().size
            MediaStatisticsSummary(
                totalItems = items.size,
                totalPhotos = items.count { it.isImage },
                totalVideos = items.count { it.isVideo },
                totalSizeBytes = items.sumOf { it.size },
                favoriteCount = favCount,
                hiddenCount = hiddenCount,
                albumCount = albums.size,
                largestItem = items.maxByOrNull { it.size }
            )
        }

    suspend fun compressOrConvertImage(
        item: MediaItem,
        format: ExportImageFormat,
        quality: Int = 85,
        targetWidth: Int? = null,
        targetHeight: Int? = null
    ): Result<Uri> = withContext(ioDispatcher) {
        suspendRunCatching {
            require(item.isImage) { "Only image items can be converted or compressed" }
            val original = decodeSampledBitmap(item.uri, maxDim = 4096)
                ?: error("Unable to decode image")
            val bitmap = if (targetWidth != null && targetHeight != null && targetWidth > 0 && targetHeight > 0) {
                Bitmap.createScaledBitmap(original, targetWidth, targetHeight, true).also {
                    if (it !== original) original.recycle()
                }
            } else {
                original
            }

            val baseName = item.name.substringBeforeLast('.')
            val outName = "${baseName}_${System.currentTimeMillis()}.${format.extension}"
            val outUri = saveBitmapToPictures(bitmap, outName, format, quality)
            bitmap.recycle()
            mediaRepository.refreshMedia()
            outUri
        }
    }

    suspend fun extractVideoThumbnail(item: MediaItem, timeUs: Long = 1_000_000L): Result<Uri> =
        withContext(ioDispatcher) {
            suspendRunCatching {
                require(item.isVideo) { "Selected item is not a video" }
                val retriever = MediaMetadataRetriever()
                val frame: Bitmap = try {
                    retriever.setDataSource(context, item.uri)
                    retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.frameAtTime
                        ?: error("Could not extract video frame")
                } finally {
                    runCatching { retriever.release() }
                }
                val baseName = item.name.substringBeforeLast('.')
                val outName = "${baseName}_frame_${System.currentTimeMillis()}.jpg"
                val outUri = saveBitmapToPictures(frame, outName, ExportImageFormat.JPEG, 92)
                frame.recycle()
                mediaRepository.refreshMedia()
                outUri
            }
        }

    suspend fun exportImagesToPdf(items: List<MediaItem>, pdfFileName: String): Result<Uri> =
        withContext(ioDispatcher) {
            suspendRunCatching {
                val images = items.filter { it.isImage }
                require(images.isNotEmpty()) { "Select at least one image" }
                val pdfDoc = PdfDocument()
                try {
                    images.forEachIndexed { index, item ->
                        val bmp = decodeSampledBitmap(item.uri, maxDim = 2000) ?: return@forEachIndexed
                        val pageInfo = PdfDocument.PageInfo.Builder(bmp.width, bmp.height, index + 1).create()
                        val page = pdfDoc.startPage(pageInfo)
                        page.canvas.drawBitmap(bmp, 0f, 0f, null)
                        pdfDoc.finishPage(page)
                        bmp.recycle()
                    }
                    val cleanName = pdfFileName.trim().ifBlank { "Nizhal_Export_${System.currentTimeMillis()}" }
                        .let { if (it.endsWith(".pdf", ignoreCase = true)) it else "$it.pdf" }

                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, cleanName)
                        put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOCUMENTS}/Nizhal")
                            put(MediaStore.MediaColumns.IS_PENDING, 1)
                        }
                    }
                    val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    } else {
                        MediaStore.Files.getContentUri("external")
                    }
                    val outUri = context.contentResolver.insert(collection, values)
                        ?: error("Failed creating PDF document in Documents/Nizhal")
                    context.contentResolver.openOutputStream(outUri)?.use { out ->
                        pdfDoc.writeTo(out)
                    } ?: error("Failed writing PDF")

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        values.clear()
                        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                        context.contentResolver.update(outUri, values, null, null)
                    }
                    outUri
                } finally {
                    pdfDoc.close()
                }
            }
        }

    fun clearAppCache(): Long {
        val before = calculateDirSize(context.cacheDir)
        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        return before
    }

    fun getAppCacheSizeBytes(): Long = calculateDirSize(context.cacheDir)

    private fun saveBitmapToPictures(
        bitmap: Bitmap,
        fileName: String,
        format: ExportImageFormat,
        quality: Int
    ): Uri {
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, format.mimeType)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Nizhal")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val uri = context.contentResolver.insert(collection, values)
            ?: error("Could not insert output image into MediaStore")
        val compressFormat = when (format) {
            ExportImageFormat.JPEG -> Bitmap.CompressFormat.JPEG
            ExportImageFormat.PNG -> Bitmap.CompressFormat.PNG
            ExportImageFormat.WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
        }
        context.contentResolver.openOutputStream(uri)?.use { out ->
            bitmap.compress(compressFormat, quality.coerceIn(10, 100), out)
        } ?: error("Failed to write output bitmap")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
        }
        return uri
    }

    private fun decodeSampledBitmap(uri: Uri, maxDim: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null
        var sample = 1
        while ((boundsOpts.outWidth / sample) > maxDim || (boundsOpts.outHeight / sample) > maxDim) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        }
    }

    private fun computeSha256(uri: Uri): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        context.contentResolver.openInputStream(uri)?.use { input ->
            var read = input.read(buffer)
            while (read > 0) {
                digest.update(buffer, 0, read)
                read = input.read(buffer)
            }
        } ?: return null
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    private fun computeDHash(uri: Uri): Long? = runCatching {
        val sampled = decodeSampledBitmap(uri, maxDim = 64) ?: return null
        val tiny = Bitmap.createScaledBitmap(sampled, 9, 8, true)
        if (tiny !== sampled) sampled.recycle()
        var hash = 0L
        var bit = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                val p1 = tiny.getPixel(x, y)
                val p2 = tiny.getPixel(x + 1, y)
                val lum1 = (Color.red(p1) * 299 + Color.green(p1) * 587 + Color.blue(p1) * 114)
                val lum2 = (Color.red(p2) * 299 + Color.green(p2) * 587 + Color.blue(p2) * 114)
                if (lum1 > lum2) {
                    hash = hash or (1L shl bit)
                }
                bit++
            }
        }
        tiny.recycle()
        hash
    }.getOrNull()

    private fun calculateDirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
