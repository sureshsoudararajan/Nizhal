package com.nizhal.gallery.core.media.repository

import android.Manifest
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.graphics.BitmapFactory
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import com.nizhal.gallery.core.common.AlbumSortOrder
import com.nizhal.gallery.core.common.AppLogger
import com.nizhal.gallery.core.common.IoDispatcher
import com.nizhal.gallery.core.common.MediaSortOrder
import com.nizhal.gallery.core.common.ShareFileHelper
import com.nizhal.gallery.core.common.UiText
import com.nizhal.gallery.core.common.aspectRatioLabel
import com.nizhal.gallery.core.common.formatFileSize
import com.nizhal.gallery.core.common.getFileExtension
import com.nizhal.gallery.core.common.isVideoMediaFile
import com.nizhal.gallery.core.common.resolveSafeChildFile
import com.nizhal.gallery.core.common.resolveVideoMimeType
import com.nizhal.gallery.core.common.sanitizeFileName
import com.nizhal.gallery.core.common.suspendRunCatching
import com.nizhal.gallery.core.database.dao.AlbumDao
import com.nizhal.gallery.core.database.dao.CustomAlbumMediaDao
import com.nizhal.gallery.core.database.dao.ExcludedFolderDao
import com.nizhal.gallery.core.database.dao.FavoriteDao
import com.nizhal.gallery.core.database.dao.FolderAlbumPrefDao
import com.nizhal.gallery.core.database.dao.HiddenMediaDao
import com.nizhal.gallery.core.database.dao.PinnedMediaDao
import com.nizhal.gallery.core.database.dao.RecentlyDeletedDao
import com.nizhal.gallery.core.database.dao.RecentlyViewedDao
import com.nizhal.gallery.core.database.entity.AlbumEntity
import com.nizhal.gallery.core.database.entity.CustomAlbumMediaEntity
import com.nizhal.gallery.core.database.entity.ExcludedFolderEntity
import com.nizhal.gallery.core.database.entity.FavoriteEntity
import com.nizhal.gallery.core.database.entity.FolderAlbumPrefEntity
import com.nizhal.gallery.core.database.entity.HiddenMediaEntity
import com.nizhal.gallery.core.database.entity.PinnedMediaEntity
import com.nizhal.gallery.core.database.entity.RecentlyDeletedEntity
import com.nizhal.gallery.core.database.entity.RecentlyViewedEntity
import com.nizhal.gallery.core.database.security.EncryptedOcrTextStore
import com.nizhal.gallery.core.media.R
import com.nizhal.gallery.core.media.model.Album
import com.nizhal.gallery.core.media.model.FileHashInfo
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.model.MediaMetadataInfo
import com.nizhal.gallery.core.media.ocr.OcrSearchIndexer
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.lang.ref.WeakReference
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Singleton
class MediaRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    private val favoriteDao: FavoriteDao,
    private val pinnedMediaDao: PinnedMediaDao,
    private val hiddenMediaDao: HiddenMediaDao,
    private val albumDao: AlbumDao,
    private val customAlbumMediaDao: CustomAlbumMediaDao,
    private val folderAlbumPrefDao: FolderAlbumPrefDao,
    private val excludedFolderDao: ExcludedFolderDao,
    private val recentlyViewedDao: RecentlyViewedDao,
    private val recentlyDeletedDao: RecentlyDeletedDao,
    private val encryptedOcrTextStore: EncryptedOcrTextStore?
) : MediaRepository {

    constructor(
        context: Context,
        ioDispatcher: CoroutineDispatcher,
        favoriteDao: FavoriteDao,
        pinnedMediaDao: PinnedMediaDao,
        hiddenMediaDao: HiddenMediaDao,
        albumDao: AlbumDao,
        customAlbumMediaDao: CustomAlbumMediaDao,
        folderAlbumPrefDao: FolderAlbumPrefDao,
        excludedFolderDao: ExcludedFolderDao,
        recentlyViewedDao: RecentlyViewedDao,
        recentlyDeletedDao: RecentlyDeletedDao
    ) : this(
        context = context,
        ioDispatcher = ioDispatcher,
        favoriteDao = favoriteDao,
        pinnedMediaDao = pinnedMediaDao,
        hiddenMediaDao = hiddenMediaDao,
        albumDao = albumDao,
        customAlbumMediaDao = customAlbumMediaDao,
        folderAlbumPrefDao = folderAlbumPrefDao,
        excludedFolderDao = excludedFolderDao,
        recentlyViewedDao = recentlyViewedDao,
        recentlyDeletedDao = recentlyDeletedDao,
        encryptedOcrTextStore = null
    )

    private val repoScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val rawMediaFlow = MutableStateFlow<List<MediaItem>>(emptyList())
    private val rawMediaLoaded = AtomicBoolean(false)
    private val rawLoadMutex = Mutex()
    private val activePagingSources = CopyOnWriteArrayList<WeakReference<PagingSource<Int, MediaItem>>>()
    private var observerRefreshJob: Job? = null
    private var ocrScheduleJob: Job? = null

    private val trashDir: File by lazy {
        File(context.filesDir, "nizhal_trash").apply { mkdirs() }
    }

    @androidx.annotation.VisibleForTesting
    internal var trashQuotaBytesOverride: Long? = null

    @androidx.annotation.VisibleForTesting
    internal var availableTrashStorageProvider: (() -> Long)? = null

    @Volatile
    private var pendingApi29DeleteUris: List<Uri> = emptyList()

    @Volatile
    private var pendingRenameRequest: Pair<Uri, String>? = null

    @Volatile
    private var pendingTrashRollbackIds: List<Long> = emptyList()

    @Volatile
    private var pendingOcrDeleteIds: List<Long> = emptyList()

    private val contentObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            observerRefreshJob?.cancel()
            observerRefreshJob = repoScope.launch {
                delay(MEDIA_OBSERVER_DEBOUNCE_MS)
                refreshMedia()
            }
            if (encryptedOcrTextStore != null) {
                ocrScheduleJob?.cancel()
                ocrScheduleJob = repoScope.launch {
                    delay(OCR_OBSERVER_DEBOUNCE_MS)
                    OcrSearchIndexer.scheduleBackgroundIndexing(context, delaySeconds = 2L)
                }
            }
        }
    }

    init {
        runCatching {
            context.contentResolver.registerContentObserver(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                true,
                contentObserver
            )
            context.contentResolver.registerContentObserver(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                true,
                contentObserver
            )
            context.contentResolver.registerContentObserver(
                MediaStore.Files.getContentUri("external"),
                true,
                contentObserver
            )
        }
        repoScope.launch {
            combine(
                favoriteDao.getFavoriteIds(),
                pinnedMediaDao.getPinnedIds(),
                hiddenMediaDao.getHiddenIds(),
                excludedFolderDao.getExcludedPaths(),
                folderAlbumPrefDao.getAllPrefs()
            ) { values -> values.contentHashCode() }
                .distinctUntilChanged()
                .drop(1)
                .collect { invalidateActivePagingSources() }
        }
    }

    private fun invalidateActivePagingSources() {
        val iterator = activePagingSources.iterator()
        while (iterator.hasNext()) {
            val ref = iterator.next()
            val src = ref.get()
            if (src == null) {
                activePagingSources.remove(ref)
            } else {
                src.invalidate()
            }
        }
    }

    private suspend fun ensureRawMediaLoaded() = withContext(ioDispatcher) {
        if (rawMediaLoaded.get()) return@withContext
        rawLoadMutex.withLock {
            if (!rawMediaLoaded.get()) {
                rawMediaFlow.value = if (hasMediaPermission()) queryMediaStore() else emptyList()
                rawMediaLoaded.set(true)
            }
        }
    }

    private fun hasMediaPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val img = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) ==
                PackageManager.PERMISSION_GRANTED
            val vid = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) ==
                PackageManager.PERMISSION_GRANTED
            val partial = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) ==
                    PackageManager.PERMISSION_GRANTED
            } else {
                false
            }
            img || vid || partial
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    override suspend fun refreshMedia() = withContext(ioDispatcher) {
        invalidateActivePagingSources()
        if (!hasMediaPermission()) {
            rawMediaFlow.value = emptyList()
            return@withContext
        }
        if (rawMediaFlow.subscriptionCount.value > 0 || rawMediaLoaded.get()) {
            rawMediaFlow.value = queryMediaStore()
            rawMediaLoaded.set(true)
        }
    }

    private fun mediaProjection(): Array<String> = buildList {
        add(MediaStore.Files.FileColumns._ID)
        add(MediaStore.Files.FileColumns.DISPLAY_NAME)
        add(MediaStore.Files.FileColumns.MIME_TYPE)
        add(MediaStore.Files.FileColumns.DATE_ADDED)
        add(MediaStore.Files.FileColumns.DATE_MODIFIED)
        add(MediaStore.MediaColumns.DATE_TAKEN)
        add(MediaStore.Files.FileColumns.SIZE)
        add(MediaStore.MediaColumns.WIDTH)
        add(MediaStore.MediaColumns.HEIGHT)
        add(MediaStore.Video.VideoColumns.DURATION)
        add(MediaStore.MediaColumns.BUCKET_ID)
        add(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
        add(MediaStore.MediaColumns.ORIENTATION)
        add(MediaStore.MediaColumns.DATA)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            add(MediaStore.MediaColumns.RELATIVE_PATH)
        }
        add(MediaStore.Files.FileColumns.MEDIA_TYPE)
    }.toTypedArray()

    private class MediaCursorIndices(cursor: Cursor) {
        val idCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
        val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
        val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
        val addedCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_ADDED)
        val modCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
        val takenCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
        val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
        val widthCol = cursor.getColumnIndex(MediaStore.MediaColumns.WIDTH)
        val heightCol = cursor.getColumnIndex(MediaStore.MediaColumns.HEIGHT)
        val durCol = cursor.getColumnIndex(MediaStore.Video.VideoColumns.DURATION)
        val bucketIdCol = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_ID)
        val bucketNameCol = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
        val orientCol = cursor.getColumnIndex(MediaStore.MediaColumns.ORIENTATION)
        val dataCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
        val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
        } else {
            -1
        }
        val mediaTypeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
    }

    private fun readMediaItemFromCursor(
        cursor: Cursor,
        cols: MediaCursorIndices,
        favSet: Set<Long> = emptySet(),
        pinSet: Set<Long> = emptySet(),
        hiddenSet: Set<Long> = emptySet()
    ): MediaItem? {
        val id = cursor.getLong(cols.idCol)
        val mediaType = cursor.getInt(cols.mediaTypeCol)
        val name = cursor.getString(cols.nameCol) ?: "media_$id"
        val rawMime = cursor.getString(cols.mimeCol)?.trim().orEmpty()
        val path = (if (cols.dataCol >= 0) cursor.getString(cols.dataCol) else null).orEmpty()
        val relativePath = (if (cols.relPathCol >= 0) cursor.getString(cols.relPathCol) else null).orEmpty()
        if (isExcludedRecoveryFile(name = name, relativePath = relativePath, path = path)) {
            return null
        }

        val isImage = mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE ||
            (mediaType != MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO && rawMime.startsWith("image/", ignoreCase = true))
        val isVideo = mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO ||
            (!isImage && isVideoMediaFile(name = name, path = path, mimeType = rawMime))
        if (!isImage && !isVideo) {
            return null
        }

        val baseUri = when (mediaType) {
            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            else -> MediaStore.Files.getContentUri("external")
        }
        val contentUri = ContentUris.withAppendedId(baseUri, id)
        val mimeType = if (isVideo) {
            resolveVideoMimeType(rawMimeType = rawMime, name = name, path = path)
        } else {
            rawMime.ifBlank { "image/*" }
        }
        val dateAdded = cursor.getLong(cols.addedCol)
        val dateModified = cursor.getLong(cols.modCol)
        val dateTaken = if (cols.takenCol >= 0) cursor.getLong(cols.takenCol) else 0L
        val size = cursor.getLong(cols.sizeCol)
        val width = if (cols.widthCol >= 0) cursor.getInt(cols.widthCol) else 0
        val height = if (cols.heightCol >= 0) cursor.getInt(cols.heightCol) else 0
        val duration = if (cols.durCol >= 0 && isVideo) cursor.getLong(cols.durCol) else 0L
        val bucketId = if (cols.bucketIdCol >= 0) cursor.getLong(cols.bucketIdCol) else 0L
        val bucketName = (if (cols.bucketNameCol >= 0) cursor.getString(cols.bucketNameCol) else null) ?: "Internal"
        val orientation = if (cols.orientCol >= 0) cursor.getInt(cols.orientCol) else 0

        return MediaItem(
            id = id,
            uri = contentUri,
            name = name,
            path = path,
            relativePath = relativePath,
            mimeType = mimeType,
            dateAdded = dateAdded,
            dateModified = dateModified,
            dateTaken = dateTaken,
            size = size,
            width = width,
            height = height,
            duration = duration,
            bucketId = bucketId,
            bucketName = bucketName,
            orientation = orientation,
            isFavorite = id in favSet,
            isPinned = id in pinSet,
            isHidden = id in hiddenSet
        )
    }

    private fun queryMediaStore(): List<MediaItem> {
        val items = mutableListOf<MediaItem>()
        val seenIds = HashSet<Long>()
        val seenPaths = HashSet<String>()
        val filesUri = MediaStore.Files.getContentUri("external")
        val spec = buildMediaStoreQuerySpec(
            filter = MediaFilter.ALL,
            sortOrder = MediaSortOrder.DATE_DESC,
            searchQuery = "",
            sdkInt = Build.VERSION.SDK_INT
        )

        val filesSucceeded = runCatching {
            context.contentResolver.query(
                filesUri,
                mediaProjection(),
                spec.selection,
                spec.selectionArgs,
                "${MediaStore.Files.FileColumns.DATE_ADDED} DESC"
            )?.use { cursor ->
                val cols = MediaCursorIndices(cursor)
                while (cursor.moveToNext()) {
                    val item = readMediaItemFromCursor(cursor, cols) ?: continue
                    addDeduplicatedItem(item, items, seenIds, seenPaths)
                }
            }
        }.isSuccess

        // Fallback to MediaStore.Video.Media if MediaStore.Files failed or returned zero items
        if (!filesSucceeded || items.none { it.isVideo }) {
            queryVideoStoreFallback(items, seenIds, seenPaths)
        }

        // Scoped-storage compatible fallback for unindexed video files when All Files Access is granted
        if (hasAllFilesAccess()) {
            val unindexed = scanUnindexedVideoFiles(seenPaths)
            if (unindexed.isNotEmpty()) {
                unindexed.forEach { item ->
                    addDeduplicatedItem(item, items, seenIds, seenPaths)
                }
            }
        }
        return items
    }

    private fun addDeduplicatedItem(
        item: MediaItem,
        target: MutableList<MediaItem>,
        seenIds: MutableSet<Long>,
        seenPaths: MutableSet<String>
    ): Boolean {
        if (!seenIds.add(item.id)) return false
        val normPath = normalizeMediaPathKey(item.path)
        if (normPath != null && !seenPaths.add(normPath)) return false
        target.add(item)
        return true
    }

    private fun normalizeMediaPathKey(path: String): String? {
        val trimmed = path.trim()
        if (trimmed.isEmpty()) return null
        return trimmed.lowercase(Locale.ROOT)
    }

    private fun queryVideoStoreFallback(target: MutableList<MediaItem>, seenIds: MutableSet<Long>, seenPaths: MutableSet<String>) {
        val videoUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val clauses = mutableListOf("${MediaStore.MediaColumns.SIZE} > 0")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            clauses.add("${MediaStore.MediaColumns.IS_PENDING} = 0")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            clauses.add("${MediaStore.MediaColumns.IS_TRASHED} = 0")
        }
        val videoProjection = buildList {
            add(MediaStore.Video.Media._ID)
            add(MediaStore.Video.Media.DISPLAY_NAME)
            add(MediaStore.Video.Media.MIME_TYPE)
            add(MediaStore.Video.Media.DATE_ADDED)
            add(MediaStore.Video.Media.DATE_MODIFIED)
            add(MediaStore.Video.Media.DATE_TAKEN)
            add(MediaStore.Video.Media.SIZE)
            add(MediaStore.Video.Media.WIDTH)
            add(MediaStore.Video.Media.HEIGHT)
            add(MediaStore.Video.Media.DURATION)
            add(MediaStore.Video.Media.BUCKET_ID)
            add(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            add(MediaStore.Video.Media.ORIENTATION)
            add(MediaStore.Video.Media.DATA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Video.Media.RELATIVE_PATH)
            }
        }.toTypedArray()

        runCatching {
            context.contentResolver.query(
                videoUri,
                videoProjection,
                clauses.joinToString(" AND "),
                null,
                "${MediaStore.Video.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
                val addedCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                val modCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)
                val takenCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_TAKEN)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val widthCol = cursor.getColumnIndex(MediaStore.Video.Media.WIDTH)
                val heightCol = cursor.getColumnIndex(MediaStore.Video.Media.HEIGHT)
                val durCol = cursor.getColumnIndex(MediaStore.Video.Media.DURATION)
                val bucketIdCol = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_ID)
                val bucketNameCol = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                val orientCol = cursor.getColumnIndex(MediaStore.Video.Media.ORIENTATION)
                val dataCol = cursor.getColumnIndex(MediaStore.Video.Media.DATA)
                val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
                } else {
                    -1
                }

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: "video_$id"
                    val rawMime = cursor.getString(mimeCol)?.trim().orEmpty()
                    val path = (if (dataCol >= 0) cursor.getString(dataCol) else null).orEmpty()
                    val relPath = (if (relCol >= 0) cursor.getString(relCol) else null).orEmpty()
                    if (isExcludedRecoveryFile(name = name, relativePath = relPath, path = path)) continue
                    val item = MediaItem(
                        id = id,
                        uri = ContentUris.withAppendedId(videoUri, id),
                        name = name,
                        path = path,
                        relativePath = relPath,
                        mimeType = resolveVideoMimeType(rawMime, name, path),
                        dateAdded = cursor.getLong(addedCol),
                        dateModified = cursor.getLong(modCol),
                        dateTaken = if (takenCol >= 0) cursor.getLong(takenCol) else 0L,
                        size = cursor.getLong(sizeCol),
                        width = if (widthCol >= 0) cursor.getInt(widthCol) else 0,
                        height = if (heightCol >= 0) cursor.getInt(heightCol) else 0,
                        duration = if (durCol >= 0) cursor.getLong(durCol) else 0L,
                        bucketId = if (bucketIdCol >= 0) cursor.getLong(bucketIdCol) else 0L,
                        bucketName = (if (bucketNameCol >= 0) cursor.getString(bucketNameCol) else null) ?: "Internal",
                        orientation = if (orientCol >= 0) cursor.getInt(orientCol) else 0
                    )
                    addDeduplicatedItem(item, target, seenIds, seenPaths)
                }
            }
        }
    }

    private fun scanUnindexedVideoFiles(existingPaths: Set<String>): List<MediaItem> {
        val roots = buildList {
            @Suppress("DEPRECATION")
            val primary = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
            if (primary != null && primary.exists()) {
                listOf(
                    Environment.DIRECTORY_MOVIES,
                    Environment.DIRECTORY_DOWNLOADS,
                    Environment.DIRECTORY_DCIM,
                    Environment.DIRECTORY_PICTURES,
                    "Videos"
                ).forEach { sub ->
                    val dir = File(primary, sub)
                    if (dir.exists() && dir.isDirectory) add(dir)
                }
            }
        }
        if (roots.isEmpty()) return emptyList()

        val found = mutableListOf<MediaItem>()
        val toScanPaths = mutableListOf<String>()
        val maxResults = 500
        for (root in roots) {
            if (found.size >= maxResults) break
            val queue = ArrayDeque<Pair<File, Int>>()
            queue.add(root to 0)
            while (queue.isNotEmpty() && found.size < maxResults) {
                val (dir, depth) = queue.removeFirst()
                val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
                for (child in children) {
                    if (found.size >= maxResults) break
                    val childName = child.name
                    if (childName.startsWith(".")) continue
                    if (child.isDirectory) {
                        val excludedDirNames = setOf("android", "nizhal_vault", "nizhal_trash")
                        val isScannableDir = depth < 4 && childName.lowercase(Locale.US) !in excludedDirNames
                        if (isScannableDir) {
                            queue.add(child to depth + 1)
                        }
                        continue
                    }
                    if (!child.isFile || child.length() <= 0L) continue
                    if (!isVideoMediaFile(name = childName, path = child.absolutePath)) continue
                    val normPath = normalizeMediaPathKey(child.absolutePath)
                    if (normPath != null && normPath in existingPaths) continue
                    val parentDir = child.parentFile
                    val bucketPath = parentDir?.absolutePath.orEmpty()
                    val bucketId = -(bucketPath.lowercase(Locale.ROOT).hashCode().toLong() and 0x7FFF_FFFFL) - 10_000L
                    val syntheticId = -(child.absolutePath.lowercase(Locale.ROOT).hashCode().toLong() and 0x7FFF_FFFFL) - 1_000_000L
                    val modSec = child.lastModified() / 1000L
                    found.add(
                        MediaItem(
                            id = syntheticId,
                            uri = Uri.fromFile(child),
                            name = childName,
                            path = child.absolutePath,
                            relativePath = parentDir?.name.orEmpty(),
                            mimeType = resolveVideoMimeType(null, childName, child.absolutePath),
                            dateAdded = modSec,
                            dateModified = modSec,
                            dateTaken = child.lastModified(),
                            size = child.length(),
                            width = 0,
                            height = 0,
                            duration = 0L,
                            bucketId = bucketId,
                            bucketName = parentDir?.name ?: "Videos"
                        )
                    )
                    toScanPaths.add(child.absolutePath)
                }
            }
        }
        if (toScanPaths.isNotEmpty()) {
            runCatching {
                MediaScannerConnection.scanFile(context, toScanPaths.toTypedArray(), null, null)
            }
        }
        return found
    }

    private fun enrichedMediaFlow(includeHidden: Boolean): Flow<List<MediaItem>> {
        return combine(
            rawMediaFlow.onStart { ensureRawMediaLoaded() },
            favoriteDao.getFavoriteIds(),
            pinnedMediaDao.getPinnedIds(),
            hiddenMediaDao.getHiddenIds(),
            excludedFolderDao.getExcludedPaths()
        ) { raw, favIds, pinIds, hiddenIds, excludedPaths ->
            val favSet = favIds.toHashSet()
            val pinSet = pinIds.toHashSet()
            val hiddenSet = hiddenIds.toHashSet()
            val excludedSet = excludedPaths.toHashSet()

            raw.mapNotNull { item ->
                val folderPath = item.path.substringBeforeLast('/', "")
                val isExcluded = folderPath in excludedSet || item.relativePath in excludedSet
                if (isExcluded) return@mapNotNull null

                val isHidden = item.id in hiddenSet
                if (isHidden && !includeHidden) return@mapNotNull null

                item.copy(
                    isFavorite = item.id in favSet,
                    isPinned = item.id in pinSet,
                    isHidden = isHidden
                )
            }
        }.flowOn(ioDispatcher)
    }

    private data class RoomVisibilitySnapshot(
        val favSet: Set<Long>,
        val pinSet: Set<Long>,
        val hiddenSet: Set<Long>,
        val excludedSet: Set<String>,
        val hiddenBuckets: Set<Long>,
        val recentIdsOrdered: List<Long>
    )

    private suspend fun captureRoomSnapshot(includeHidden: Boolean): RoomVisibilitySnapshot {
        val favSet = favoriteDao.getFavoriteIds().first().toHashSet()
        val pinSet = pinnedMediaDao.getPinnedIds().first().toHashSet()
        val hiddenSet = hiddenMediaDao.getHiddenIds().first().toHashSet()
        val excludedSet = excludedFolderDao.getExcludedPaths().first().toHashSet()
        val folderPrefs = folderAlbumPrefDao.getAllPrefs().first()
        val hiddenBuckets = if (!includeHidden) {
            folderPrefs.filter { it.isHidden }.map { it.bucketId }.toHashSet()
        } else {
            emptySet()
        }
        val recentIdsOrdered = recentlyViewedDao.getRecent(100).first().map { it.mediaId }
        return RoomVisibilitySnapshot(
            favSet = favSet,
            pinSet = pinSet,
            hiddenSet = hiddenSet,
            excludedSet = excludedSet,
            hiddenBuckets = hiddenBuckets,
            recentIdsOrdered = recentIdsOrdered
        )
    }

    private fun isItemVisible(item: MediaItem, snapshot: RoomVisibilitySnapshot, includeHidden: Boolean): Boolean {
        if (!includeHidden && item.isHidden) return false
        if (!includeHidden && item.bucketId in snapshot.hiddenBuckets) return false
        val folderPath = item.path.substringBeforeLast('/', "")
        if (folderPath in snapshot.excludedSet || item.relativePath in snapshot.excludedSet) return false
        return true
    }

    private fun queryMediaItemsByIdsFromStore(
        ids: Collection<Long>,
        extraSpec: MediaStoreQuerySpec,
        snapshot: RoomVisibilitySnapshot,
        includeHidden: Boolean
    ): List<MediaItem> {
        if (ids.isEmpty() || !hasMediaPermission()) return emptyList()
        val filesUri = MediaStore.Files.getContentUri("external")
        val projection = mediaProjection()
        val results = mutableListOf<MediaItem>()
        ids.chunked(400).forEach { chunk ->
            val placeholders = chunk.joinToString(",") { "?" }
            val selection = "${MediaStore.Files.FileColumns._ID} IN ($placeholders) AND (${extraSpec.selection})"
            val args = Array(chunk.size + extraSpec.selectionArgs.size) { idx ->
                if (idx < chunk.size) chunk[idx].toString() else extraSpec.selectionArgs[idx - chunk.size]
            }
            runCatching {
                context.contentResolver.query(
                    filesUri,
                    projection,
                    selection,
                    args,
                    extraSpec.sortOrder
                )?.use { cursor ->
                    val cols = MediaCursorIndices(cursor)
                    while (cursor.moveToNext()) {
                        val item = readMediaItemFromCursor(
                            cursor = cursor,
                            cols = cols,
                            favSet = snapshot.favSet,
                            pinSet = snapshot.pinSet,
                            hiddenSet = snapshot.hiddenSet
                        ) ?: continue
                        if (isItemVisible(item, snapshot, includeHidden)) {
                            results.add(item)
                        }
                    }
                }
            }
        }
        return results
    }

    private fun queryMediaWindowPage(
        offset: Int,
        loadSize: Int,
        filter: MediaFilter,
        sortOrder: MediaSortOrder,
        searchQuery: String,
        includeHidden: Boolean,
        snapshot: RoomVisibilitySnapshot,
        contentMatchIds: Set<Long> = emptySet(),
        matchIdsOnly: Boolean = false
    ): MediaWindowPage {
        if (!hasMediaPermission()) return MediaWindowPage(emptyList(), null)
        if (matchIdsOnly && contentMatchIds.isEmpty()) return MediaWindowPage(emptyList(), null)
        val useSqlContentMerge = contentMatchIds.size <= MAX_SQL_IN_IDS
        val spec = buildMediaStoreQuerySpec(
            filter = filter,
            sortOrder = sortOrder,
            searchQuery = searchQuery,
            sdkInt = Build.VERSION.SDK_INT,
            contentMatchIds = if (useSqlContentMerge) contentMatchIds else emptySet(),
            matchIdsOnly = matchIdsOnly
        )

        // Small ID-driven filters (Favorites / Pinned / Recently Viewed) query only those IDs.
        if (filter == MediaFilter.FAVORITES || filter == MediaFilter.PINNED || filter == MediaFilter.RECENTLY_VIEWED) {
            val targetIds = when (filter) {
                MediaFilter.FAVORITES -> snapshot.favSet.toList()
                MediaFilter.PINNED -> snapshot.pinSet.toList()
                MediaFilter.RECENTLY_VIEWED -> snapshot.recentIdsOrdered
                else -> emptyList()
            }
            if (targetIds.isEmpty()) return MediaWindowPage(emptyList(), null)
            val allMatching = queryMediaItemsByIdsFromStore(targetIds, spec, snapshot, includeHidden).toMutableList()
            if (!useSqlContentMerge && (matchIdsOnly || searchQuery.isNotBlank())) {
                val baseNoSearchSpec = buildMediaStoreQuerySpec(
                    filter = filter,
                    sortOrder = sortOrder,
                    searchQuery = "",
                    sdkInt = Build.VERSION.SDK_INT
                )
                val extraIds = targetIds.filter { it in contentMatchIds }
                if (extraIds.isNotEmpty()) {
                    allMatching.addAll(queryMediaItemsByIdsFromStore(extraIds, baseNoSearchSpec, snapshot, includeHidden))
                }
            }
            val deduped = allMatching.distinctBy { it.id }
            val ordered = if (filter == MediaFilter.RECENTLY_VIEWED) {
                val orderMap = targetIds.mapIndexed { idx, id -> id to idx }.toMap()
                deduped.sortedBy { orderMap[it.id] ?: Int.MAX_VALUE }
            } else {
                sortMediaList(deduped, sortOrder)
            }
            if (offset >= ordered.size) return MediaWindowPage(emptyList(), null)
            val end = (offset + loadSize).coerceAtMost(ordered.size)
            val next = if (end < ordered.size) end else null
            return MediaWindowPage(ordered.subList(offset, end).toList(), next)
        }

        val pageItems = mutableListOf<MediaItem>()
        val seenIds = HashSet<Long>()
        val seenPaths = HashSet<String>()
        val needsChunkedContentMerge = matchIdsOnly || searchQuery.isNotBlank()
        if (offset == 0 && !useSqlContentMerge && needsChunkedContentMerge) {
            val baseNoSearchSpec = buildMediaStoreQuerySpec(
                filter = filter,
                sortOrder = sortOrder,
                searchQuery = "",
                sdkInt = Build.VERSION.SDK_INT
            )
            val extraMatches = queryMediaItemsByIdsFromStore(contentMatchIds, baseNoSearchSpec, snapshot, includeHidden)
            sortMediaList(extraMatches, sortOrder).forEach { item ->
                addDeduplicatedItem(item, pageItems, seenIds, seenPaths)
            }
        }
        if (offset == 0 && snapshot.pinSet.isNotEmpty()) {
            val pinned = queryMediaItemsByIdsFromStore(snapshot.pinSet, spec, snapshot, includeHidden)
            sortMediaList(pinned, sortOrder).forEach { pinnedItem ->
                addDeduplicatedItem(pinnedItem, pageItems, seenIds, seenPaths)
            }
        }

        val filesUri = MediaStore.Files.getContentUri("external")
        val projection = mediaProjection()
        var cursorOffset = offset
        var reachedEnd = false
        val windowBatchSize = maxOf(loadSize, 90)

        while (pageItems.size < loadSize && !reachedEnd) {
            var rowsReadInBatch = 0
            val queryCursor = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    context.contentResolver.query(
                        filesUri,
                        projection,
                        buildApi30WindowArgs(spec, limit = windowBatchSize, offset = cursorOffset),
                        null
                    )
                } else {
                    context.contentResolver.query(
                        filesUri,
                        projection,
                        spec.selection,
                        spec.selectionArgs,
                        spec.sortOrder
                    )
                }
            }.getOrNull()

            if (queryCursor == null) {
                reachedEnd = true
                break
            }

            queryCursor.use { cursor ->
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R && cursorOffset > 0) {
                    if (!cursor.moveToPosition(cursorOffset - 1)) {
                        reachedEnd = true
                        return@use
                    }
                }
                val cols = MediaCursorIndices(cursor)
                while (rowsReadInBatch < windowBatchSize && cursor.moveToNext()) {
                    rowsReadInBatch++
                    val item = readMediaItemFromCursor(
                        cursor = cursor,
                        cols = cols,
                        favSet = snapshot.favSet,
                        pinSet = snapshot.pinSet,
                        hiddenSet = snapshot.hiddenSet
                    ) ?: continue
                    if (item.id in snapshot.pinSet) continue
                    if (isItemVisible(item, snapshot, includeHidden)) {
                        addDeduplicatedItem(item, pageItems, seenIds, seenPaths)
                    }
                }
                if (rowsReadInBatch < windowBatchSize) {
                    reachedEnd = true
                }
            }
            cursorOffset += rowsReadInBatch
            if (rowsReadInBatch == 0) {
                reachedEnd = true
            }
        }

        val scanVideos = (filter == MediaFilter.ALL || filter == MediaFilter.VIDEOS) && hasAllFilesAccess()
        if (offset == 0 && scanVideos) {
            val cleanQuery = searchQuery.trim().lowercase(Locale.getDefault())
            val unindexed = scanUnindexedVideoFiles(seenPaths).filter { item ->
                val matchesSearch = cleanQuery.isEmpty() ||
                    item.name.lowercase(Locale.getDefault()).contains(cleanQuery) ||
                    item.bucketName.lowercase(Locale.getDefault()).contains(cleanQuery) ||
                    item.mimeType.lowercase(Locale.getDefault()).contains(cleanQuery) ||
                    item.id in contentMatchIds
                matchesSearch && isItemVisible(item, snapshot, includeHidden)
            }
            unindexed.forEach { item ->
                addDeduplicatedItem(item, pageItems, seenIds, seenPaths)
            }
        }

        val nextOffset = if (reachedEnd) null else cursorOffset
        return MediaWindowPage(pageItems, nextOffset)
    }

    override fun getPagedMedia(
        filter: MediaFilter,
        sortOrder: MediaSortOrder,
        searchQuery: String,
        includeHidden: Boolean,
        contentMatchIds: Set<Long>,
        matchIdsOnly: Boolean
    ): Flow<PagingData<MediaItem>> {
        return Pager(
            config = PagingConfig(
                pageSize = 90,
                prefetchDistance = 45,
                initialLoadSize = 180,
                enablePlaceholders = false
            ),
            pagingSourceFactory = {
                var snapshotCache: RoomVisibilitySnapshot? = null
                val source = MediaWindowPagingSource { offset, loadSize ->
                    withContext(ioDispatcher) {
                        val snap = snapshotCache ?: captureRoomSnapshot(includeHidden).also { snapshotCache = it }
                        queryMediaWindowPage(
                            offset = offset,
                            loadSize = loadSize,
                            filter = filter,
                            sortOrder = sortOrder,
                            searchQuery = searchQuery,
                            includeHidden = includeHidden,
                            snapshot = snap,
                            contentMatchIds = contentMatchIds,
                            matchIdsOnly = matchIdsOnly
                        )
                    }
                }
                activePagingSources.add(WeakReference(source))
                source
            }
        ).flow
    }

    override suspend fun getFilteredMediaIds(
        filter: MediaFilter,
        sortOrder: MediaSortOrder,
        searchQuery: String,
        includeHidden: Boolean,
        contentMatchIds: Set<Long>,
        matchIdsOnly: Boolean
    ): List<Long> = withContext(ioDispatcher) {
        if (!hasMediaPermission()) return@withContext emptyList()
        if (matchIdsOnly && contentMatchIds.isEmpty()) return@withContext emptyList()
        val snap = captureRoomSnapshot(includeHidden)
        val useSqlContentMerge = contentMatchIds.size <= MAX_SQL_IN_IDS
        val spec = buildMediaStoreQuerySpec(
            filter = filter,
            sortOrder = sortOrder,
            searchQuery = searchQuery,
            sdkInt = Build.VERSION.SDK_INT,
            contentMatchIds = if (useSqlContentMerge) contentMatchIds else emptySet(),
            matchIdsOnly = matchIdsOnly
        )
        if (filter == MediaFilter.FAVORITES || filter == MediaFilter.PINNED || filter == MediaFilter.RECENTLY_VIEWED) {
            val ids = when (filter) {
                MediaFilter.FAVORITES -> snap.favSet.toList()
                MediaFilter.PINNED -> snap.pinSet.toList()
                MediaFilter.RECENTLY_VIEWED -> snap.recentIdsOrdered
                else -> emptyList()
            }
            val matched = queryMediaItemsByIdsFromStore(ids, spec, snap, includeHidden).map { it.id }.toMutableList()
            if (!useSqlContentMerge && (matchIdsOnly || searchQuery.isNotBlank())) {
                val baseNoSearchSpec = buildMediaStoreQuerySpec(
                    filter = filter,
                    sortOrder = sortOrder,
                    searchQuery = "",
                    sdkInt = Build.VERSION.SDK_INT
                )
                val extraIds = ids.filter { it in contentMatchIds }
                if (extraIds.isNotEmpty()) {
                    matched.addAll(queryMediaItemsByIdsFromStore(extraIds, baseNoSearchSpec, snap, includeHidden).map { it.id })
                }
            }
            return@withContext matched.distinct()
        }

        val filesUri = MediaStore.Files.getContentUri("external")
        val idProj = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.MEDIA_TYPE,
            MediaStore.MediaColumns.BUCKET_ID,
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.RELATIVE_PATH
        )
        val pinnedFirst = mutableListOf<Long>()
        val unpinnedIds = mutableListOf<Long>()
        val seenIds = HashSet<Long>()
        val seenPaths = HashSet<String>()
        runCatching {
            context.contentResolver.query(
                filesUri,
                idProj,
                spec.selection,
                spec.selectionArgs,
                spec.sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)
                val mediaTypeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.MEDIA_TYPE)
                val bucketCol = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_ID)
                val dataCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                val relCol = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    if (!includeHidden && id in snap.hiddenSet) continue
                    val bucketId = if (bucketCol >= 0) cursor.getLong(bucketCol) else 0L
                    if (!includeHidden && bucketId in snap.hiddenBuckets) continue
                    val name = cursor.getString(nameCol) ?: ""
                    val rawMime = if (mimeCol >= 0) cursor.getString(mimeCol)?.trim().orEmpty() else ""
                    val mediaType = if (mediaTypeCol >= 0) cursor.getInt(mediaTypeCol) else MediaStore.Files.FileColumns.MEDIA_TYPE_NONE
                    val path = if (dataCol >= 0) cursor.getString(dataCol).orEmpty() else ""
                    val isImg = mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE ||
                        (mediaType != MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO && rawMime.startsWith("image/", ignoreCase = true))
                    val isVid = mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO ||
                        (!isImg && isVideoMediaFile(name = name, path = path, mimeType = rawMime))
                    if (!isImg && !isVid) continue
                    val relPath = if (relCol >= 0) cursor.getString(relCol).orEmpty() else ""
                    if (isExcludedRecoveryFile(name = name, relativePath = relPath, path = path)) continue
                    val folderPath = path.substringBeforeLast('/', "")
                    if (folderPath in snap.excludedSet || relPath in snap.excludedSet) continue
                    if (!seenIds.add(id)) continue
                    val normPath = normalizeMediaPathKey(path)
                    if (normPath != null && !seenPaths.add(normPath)) continue
                    if (id in snap.pinSet) pinnedFirst.add(id) else unpinnedIds.add(id)
                }
            }
        }
        if (!useSqlContentMerge && searchQuery.isNotBlank()) {
            val baseNoSearchSpec = buildMediaStoreQuerySpec(
                filter = filter,
                sortOrder = sortOrder,
                searchQuery = "",
                sdkInt = Build.VERSION.SDK_INT
            )
            val extraItems = queryMediaItemsByIdsFromStore(contentMatchIds, baseNoSearchSpec, snap, includeHidden)
            extraItems.forEach { item ->
                if (!seenIds.add(item.id)) return@forEach
                val normPath = normalizeMediaPathKey(item.path)
                if (normPath != null && !seenPaths.add(normPath)) return@forEach
                if (item.id in snap.pinSet) pinnedFirst.add(item.id) else unpinnedIds.add(item.id)
            }
        }
        val emptyIndexed = pinnedFirst.isEmpty() && unpinnedIds.isEmpty()
        val scanVideos = (filter == MediaFilter.ALL || filter == MediaFilter.VIDEOS) && hasAllFilesAccess()
        if (emptyIndexed && scanVideos) {
            val cleanQuery = searchQuery.trim().lowercase(Locale.getDefault())
            val unindexed = scanUnindexedVideoFiles(seenPaths).filter { item ->
                val matchesSearch = cleanQuery.isEmpty() ||
                    item.name.lowercase(Locale.getDefault()).contains(cleanQuery) ||
                    item.bucketName.lowercase(Locale.getDefault()).contains(cleanQuery) ||
                    item.mimeType.lowercase(Locale.getDefault()).contains(cleanQuery) ||
                    item.id in contentMatchIds
                matchesSearch && isItemVisible(item, snap, includeHidden)
            }
            return@withContext unindexed.map { it.id }
        }
        pinnedFirst + unpinnedIds
    }

    override suspend fun getMediaItemsByIds(ids: Set<Long>): List<MediaItem> = withContext(ioDispatcher) {
        if (ids.isEmpty() || !hasMediaPermission()) return@withContext emptyList()
        val snap = captureRoomSnapshot(includeHidden = true)
        val spec = buildMediaStoreQuerySpec(
            filter = MediaFilter.ALL,
            sortOrder = MediaSortOrder.DATE_DESC,
            searchQuery = "",
            sdkInt = Build.VERSION.SDK_INT
        )
        val positiveIds = ids.filter { it >= 0L }
        val results = queryMediaItemsByIdsFromStore(positiveIds, spec, snap, includeHidden = true).toMutableList()
        val negativeIds = ids.filterTo(HashSet()) { it < 0L }
        if (negativeIds.isNotEmpty() && hasAllFilesAccess()) {
            ensureRawMediaLoaded()
            results.addAll(rawMediaFlow.value.filter { it.id in negativeIds })
        }
        results
    }

    override fun getMedia(filter: MediaFilter, sortOrder: MediaSortOrder, includeHidden: Boolean): Flow<List<MediaItem>> {
        return combine(
            enrichedMediaFlow(includeHidden),
            recentlyViewedDao.getRecent(100),
            folderAlbumPrefDao.getAllPrefs()
        ) { items, recentList, folderPrefs ->
            val hiddenBuckets = if (!includeHidden) {
                folderPrefs.filter { it.isHidden }.map { it.bucketId }.toHashSet()
            } else {
                emptySet()
            }
            val visibleItems = if (hiddenBuckets.isEmpty()) items else items.filterNot { it.bucketId in hiddenBuckets }

            val recentOrderMap = recentList.mapIndexed { idx, rec -> rec.mediaId to idx }.toMap()
            val recentThresholdMillis = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(14)

            val filtered = when (filter) {
                MediaFilter.ALL -> visibleItems
                MediaFilter.PHOTOS -> visibleItems.filter { it.isImage }
                MediaFilter.VIDEOS -> visibleItems.filter { it.isVideo }
                MediaFilter.FAVORITES -> visibleItems.filter { it.isFavorite }
                MediaFilter.PINNED -> visibleItems.filter { it.isPinned }
                MediaFilter.RECENTLY_ADDED -> visibleItems.filter { it.effectiveTimestampMillis >= recentThresholdMillis }
                MediaFilter.RECENTLY_VIEWED ->
                    visibleItems
                        .filter { it.id in recentOrderMap }
                        .sortedBy { recentOrderMap[it.id] ?: Int.MAX_VALUE }
            }

            if (filter == MediaFilter.RECENTLY_VIEWED) {
                filtered
            } else {
                sortMediaList(filtered, sortOrder)
            }
        }.flowOn(ioDispatcher)
    }

    private fun sortMediaList(items: List<MediaItem>, sortOrder: MediaSortOrder): List<MediaItem> {
        val sorted = when (sortOrder) {
            MediaSortOrder.DATE_DESC -> items.sortedByDescending { it.effectiveTimestampMillis }
            MediaSortOrder.DATE_ASC -> items.sortedBy { it.effectiveTimestampMillis }
            MediaSortOrder.NAME_ASC -> items.sortedBy { it.name.lowercase(Locale.getDefault()) }
            MediaSortOrder.NAME_DESC -> items.sortedByDescending { it.name.lowercase(Locale.getDefault()) }
            MediaSortOrder.SIZE_DESC -> items.sortedByDescending { it.size }
            MediaSortOrder.SIZE_ASC -> items.sortedBy { it.size }
        }
        // Pinned items float gracefully when browsing normally
        return sorted.sortedByDescending { it.isPinned }
    }

    override fun getMediaById(id: Long): Flow<MediaItem?> {
        return enrichedMediaFlow(includeHidden = true).map { list ->
            list.firstOrNull { it.id == id }
        }
    }

    override fun getMediaByAlbum(albumId: String, sortOrder: MediaSortOrder, includeHidden: Boolean): Flow<List<MediaItem>> {
        if (albumId == HIDDEN_FILES_ALBUM_ID) {
            return enrichedMediaFlow(includeHidden = true).map { list ->
                sortMediaList(list.filter { it.isHidden }, sortOrder)
            }.flowOn(ioDispatcher)
        }
        if (albumId.startsWith("custom_")) {
            val customId = albumId.removePrefix("custom_").toLongOrNull() ?: -1L
            return combine(
                enrichedMediaFlow(includeHidden),
                customAlbumMediaDao.getMediaForAlbum(customId)
            ) { allItems, refs ->
                val refIds = refs.map { it.mediaId }.toHashSet()
                sortMediaList(allItems.filter { it.id in refIds }, sortOrder)
            }.flowOn(ioDispatcher)
        }
        val bucketId = albumId.removePrefix("bucket_").toLongOrNull() ?: albumId.toLongOrNull() ?: 0L
        return enrichedMediaFlow(includeHidden).map { list ->
            sortMediaList(list.filter { it.bucketId == bucketId }, sortOrder)
        }.flowOn(ioDispatcher)
    }

    override fun searchMedia(query: String, includeHidden: Boolean): Flow<List<MediaItem>> {
        val q = query.trim().lowercase(Locale.getDefault())
        return enrichedMediaFlow(includeHidden).map { list ->
            if (q.isEmpty()) {
                emptyList()
            } else {
                list.filter {
                    it.name.lowercase(Locale.getDefault()).contains(q) ||
                        it.bucketName.lowercase(Locale.getDefault()).contains(q) ||
                        it.mimeType.lowercase(Locale.getDefault()).contains(q)
                }
            }
        }.flowOn(ioDispatcher)
    }

    override fun getAlbums(sortOrder: AlbumSortOrder, includeHidden: Boolean): Flow<List<Album>> {
        return combine(
            enrichedMediaFlow(includeHidden),
            albumDao.getAllAlbums(),
            folderAlbumPrefDao.getAllPrefs(),
            customAlbumMediaDao.getAllEntries()
        ) { mediaItems, customAlbums, folderPrefs, customEntries ->
            val prefByBucket = folderPrefs.associateBy { it.bucketId }
            val mediaById = mediaItems.associateBy { it.id }
            val customEntriesByAlbum = customEntries.groupBy { it.albumId }

            val folderAlbums = mediaItems.groupBy { it.bucketId }.mapNotNull { (bucketId, items) ->
                val pref = prefByBucket[bucketId]
                val isHidden = pref?.isHidden ?: false
                if (isHidden && !includeHidden) return@mapNotNull null

                val first = items.maxByOrNull { it.effectiveTimestampMillis } ?: items.first()
                val rawCustomCover = pref?.customCoverUri?.takeIf { it.isNotBlank() }
                val validCustomCover = rawCustomCover?.takeIf { uriStr ->
                    items.any { it.uri.toString() == uriStr }
                }
                val coverUri = validCustomCover?.let { Uri.parse(it) } ?: first.uri
                Album(
                    id = "bucket_$bucketId",
                    bucketId = bucketId,
                    name = first.bucketName.ifBlank { "Folder $bucketId" },
                    folderPath = first.path.substringBeforeLast('/', first.relativePath),
                    coverUri = coverUri,
                    mediaCount = items.size,
                    photoCount = items.count { it.isImage },
                    videoCount = items.count { it.isVideo },
                    totalSizeBytes = items.sumOf { it.size },
                    lastModified = items.maxOfOrNull { it.effectiveTimestampMillis } ?: 0L,
                    isPinned = pref?.isPinned ?: false,
                    isHidden = isHidden,
                    isCustom = false,
                    hasCustomCover = rawCustomCover != null
                )
            }

            val customAlbumModels = customAlbums.mapNotNull { entity ->
                if (entity.isHidden && !includeHidden) return@mapNotNull null
                val entries = customEntriesByAlbum[entity.id].orEmpty()
                val albumMediaItems = entries.mapNotNull { mediaById[it.mediaId] }
                val count = if (albumMediaItems.isNotEmpty()) albumMediaItems.size else entries.size
                val fallbackCover = albumMediaItems
                    .maxByOrNull { it.effectiveTimestampMillis }
                    ?.uri
                    ?: entries.firstOrNull()?.uri?.let { Uri.parse(it) }
                val rawCustomCover = entity.coverUri?.takeIf { it.isNotBlank() }
                val validCustomCover = rawCustomCover?.takeIf { uriStr ->
                    albumMediaItems.isEmpty() || albumMediaItems.any { it.uri.toString() == uriStr }
                }
                val cover = validCustomCover?.let { Uri.parse(it) } ?: fallbackCover
                Album(
                    id = "custom_${entity.id}",
                    customAlbumId = entity.id,
                    parentAlbumId = entity.parentAlbumId,
                    name = entity.name,
                    coverUri = cover,
                    mediaCount = count,
                    photoCount = albumMediaItems.count { it.isImage }.takeIf { albumMediaItems.isNotEmpty() } ?: count,
                    videoCount = albumMediaItems.count { it.isVideo },
                    totalSizeBytes = albumMediaItems.sumOf { it.size },
                    lastModified = albumMediaItems.maxOfOrNull { it.effectiveTimestampMillis } ?: entity.dateCreated,
                    isPinned = entity.isPinned,
                    isHidden = entity.isHidden,
                    isCustom = true,
                    hasCustomCover = rawCustomCover != null
                )
            }

            val combined = folderAlbums + customAlbumModels
            val sorted = when (sortOrder) {
                AlbumSortOrder.NAME_ASC -> combined.sortedBy { it.name.lowercase(Locale.getDefault()) }
                AlbumSortOrder.NAME_DESC -> combined.sortedByDescending { it.name.lowercase(Locale.getDefault()) }
                AlbumSortOrder.COUNT_DESC -> combined.sortedByDescending { it.mediaCount }
                AlbumSortOrder.DATE_DESC -> combined.sortedByDescending { it.lastModified }
            }
            sorted.sortedByDescending { it.isPinned }
        }.flowOn(ioDispatcher)
    }

    override fun getAlbumById(albumId: String): Flow<Album?> {
        return getAlbums(includeHidden = true).map { albums ->
            albums.firstOrNull { it.id == albumId }
        }
    }

    override fun getExcludedFolders(): Flow<List<ExcludedFolderEntity>> = excludedFolderDao.getAllExcluded()

    override fun getRecentlyDeleted(): Flow<List<RecentlyDeletedEntity>> = recentlyDeletedDao.getAllTrashed()

    override suspend fun recordViewed(item: MediaItem) = withContext(ioDispatcher) {
        recentlyViewedDao.upsert(
            RecentlyViewedEntity(
                mediaId = item.id,
                uri = item.uri.toString(),
                lastViewed = System.currentTimeMillis()
            )
        )
        recentlyViewedDao.pruneOld(100)
    }

    override suspend fun toggleFavorite(item: MediaItem) = withContext(ioDispatcher) {
        if (item.isFavorite) {
            favoriteDao.deleteById(item.id)
        } else {
            favoriteDao.insert(
                FavoriteEntity(
                    mediaId = item.id,
                    uri = item.uri.toString(),
                    dateAdded = System.currentTimeMillis()
                )
            )
        }
    }

    override suspend fun togglePinned(item: MediaItem) = withContext(ioDispatcher) {
        if (item.isPinned) {
            pinnedMediaDao.deleteById(item.id)
        } else {
            pinnedMediaDao.insert(
                PinnedMediaEntity(
                    mediaId = item.id,
                    uri = item.uri.toString(),
                    pinnedAt = System.currentTimeMillis()
                )
            )
        }
    }

    override suspend fun setMediaHidden(items: List<MediaItem>, hidden: Boolean): Unit = withContext(ioDispatcher) {
        items.forEach { item ->
            if (hidden) {
                hiddenMediaDao.insert(
                    HiddenMediaEntity(
                        mediaId = item.id,
                        originalPath = item.path,
                        uri = item.uri.toString(),
                        hiddenDate = System.currentTimeMillis()
                    )
                )
            } else {
                hiddenMediaDao.deleteById(item.id)
            }
        }
        if (hidden) {
            encryptedOcrTextStore?.deleteByMediaIds(items.map { it.id })
        } else if (encryptedOcrTextStore != null && items.isNotEmpty()) {
            OcrSearchIndexer.scheduleBackgroundIndexing(context, delaySeconds = 2L)
        }
    }

    override suspend fun createCustomAlbum(name: String, parentAlbumId: Long?): Long = withContext(ioDispatcher) {
        albumDao.insertAlbum(
            AlbumEntity(
                name = name.trim(),
                parentAlbumId = parentAlbumId,
                dateCreated = System.currentTimeMillis()
            )
        )
    }

    override suspend fun renameCustomAlbum(albumId: Long, newName: String) = withContext(ioDispatcher) {
        albumDao.renameAlbum(albumId, newName.trim())
    }

    override suspend fun deleteCustomAlbum(albumId: Long) = withContext(ioDispatcher) {
        customAlbumMediaDao.clearAlbum(albumId)
        albumDao.deleteAlbum(albumId)
    }

    override suspend fun addMediaToCustomAlbum(albumId: Long, items: List<MediaItem>) = withContext(ioDispatcher) {
        val entities = items.map {
            CustomAlbumMediaEntity(
                albumId = albumId,
                mediaId = it.id,
                uri = it.uri.toString()
            )
        }
        customAlbumMediaDao.insertAll(entities)
    }

    override suspend fun removeMediaFromCustomAlbum(albumId: Long, mediaId: Long) = withContext(ioDispatcher) {
        customAlbumMediaDao.removeFromAlbum(albumId, mediaId)
    }

    override suspend fun setAlbumPinned(album: Album, pinned: Boolean) = withContext(ioDispatcher) {
        if (album.isCustom && album.customAlbumId != null) {
            albumDao.setPinned(album.customAlbumId, pinned)
        } else if (album.bucketId != null) {
            val current = folderAlbumPrefDao.getPref(album.bucketId)
                ?: FolderAlbumPrefEntity(bucketId = album.bucketId)
            folderAlbumPrefDao.upsert(current.copy(isPinned = pinned))
        }
    }

    override suspend fun setAlbumHidden(album: Album, hidden: Boolean) = withContext(ioDispatcher) {
        if (album.isCustom && album.customAlbumId != null) {
            albumDao.setHidden(album.customAlbumId, hidden)
        } else if (album.bucketId != null) {
            val current = folderAlbumPrefDao.getPref(album.bucketId)
                ?: FolderAlbumPrefEntity(bucketId = album.bucketId)
            folderAlbumPrefDao.upsert(current.copy(isHidden = hidden))
        }
    }

    override suspend fun setAlbumCover(album: Album, coverUri: String?) = withContext(ioDispatcher) {
        if (album.isCustom && album.customAlbumId != null) {
            albumDao.setCoverUri(album.customAlbumId, coverUri)
        } else if (album.bucketId != null) {
            val current = folderAlbumPrefDao.getPref(album.bucketId)
                ?: FolderAlbumPrefEntity(bucketId = album.bucketId)
            folderAlbumPrefDao.upsert(current.copy(customCoverUri = coverUri))
        }
    }

    override suspend fun excludeFolder(path: String, bucketId: Long?) = withContext(ioDispatcher) {
        if (path.isNotBlank()) {
            excludedFolderDao.insert(ExcludedFolderEntity(path = path, bucketId = bucketId))
            if (encryptedOcrTextStore != null) {
                OcrSearchIndexer.scheduleBackgroundIndexing(context, delaySeconds = 1L)
            }
        }
    }

    override suspend fun includeFolder(path: String) = withContext(ioDispatcher) {
        excludedFolderDao.deleteByPath(path)
        if (encryptedOcrTextStore != null) {
            OcrSearchIndexer.scheduleBackgroundIndexing(context, delaySeconds = 2L)
        }
    }

    override suspend fun copyMediaToFolder(items: List<MediaItem>, targetRelativeFolder: String, stripGps: Boolean): Result<Int> =
        withContext(ioDispatcher) {
            runCatching {
                val cleanFolder = targetRelativeFolder.trim().trim('/')
                var copied = 0
                items.forEach { item ->
                    val baseDir = if (item.isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
                    val relPath = if (cleanFolder.isEmpty()) baseDir else "$baseDir/$cleanFolder"
                    val collection = if (item.isVideo) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                        } else {
                            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                        }
                    } else {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                        } else {
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                        }
                    }

                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, item.name)
                        put(MediaStore.MediaColumns.MIME_TYPE, item.mimeType)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                            put(MediaStore.MediaColumns.IS_PENDING, 1)
                        }
                    }
                    val outUri = context.contentResolver.insert(collection, values)
                        ?: error("Could not allocate destination MediaStore entry for ${item.name}")
                    copyUriToDestination(
                        sourceUri = item.uri,
                        targetUri = outUri,
                        stripGps = stripGps && item.isImage,
                        fileExtension = item.name.getFileExtension()
                    )

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        values.clear()
                        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                        context.contentResolver.update(outUri, values, null, null)
                    }
                    copied++
                }
                refreshMedia()
                copied
            }
        }

    private fun hasAllFilesAccess(): Boolean = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
            runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
        Build.VERSION.SDK_INT == Build.VERSION_CODES.Q ->
            runCatching { Environment.isExternalStorageLegacy() }.getOrDefault(false)
        else -> true
    }

    private fun deleteDirectOrCollectRemaining(items: List<MediaItem>): Pair<Int, List<MediaItem>> {
        var deleted = 0
        val remaining = mutableListOf<MediaItem>()
        items.forEach { item ->
            var removed = false
            if (hasAllFilesAccess()) {
                val fileRemoved = if (item.path.isNotBlank()) {
                    val f = File(item.path)
                    !f.exists() || f.delete()
                } else {
                    false
                }
                val resolverRows = try {
                    context.contentResolver.delete(item.uri, null, null)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    0
                }
                if (fileRemoved || resolverRows > 0) {
                    removed = true
                    deleted++
                    if (item.path.isNotBlank()) {
                        runCatching { MediaScannerConnection.scanFile(context, arrayOf(item.path), null, null) }
                    }
                }
            }
            if (!removed) {
                remaining.add(item)
            }
        }
        return deleted to remaining
    }

    private suspend fun processApi29UriDeletes(uris: List<Uri>, initialDeletedCount: Int = 0): DeleteRequestOutcome {
        var deletedCount = initialDeletedCount
        var lastDeleteError: Throwable? = null
        for (index in uris.indices) {
            val uri = uris[index]
            try {
                val rows = context.contentResolver.delete(uri, null, null)
                if (rows > 0) deletedCount++
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && t is RecoverableSecurityException) {
                    pendingApi29DeleteUris = uris.drop(index)
                    pendingRenameRequest = null
                    return DeleteRequestOutcome.RequiresConfirmation(t.userAction.actionIntent.intentSender)
                }
                lastDeleteError = t
                AppLogger.w("MediaRepo", "Fallback media delete failed", t)
            }
        }
        pendingApi29DeleteUris = emptyList()
        refreshMedia()
        return if (deletedCount > 0 || lastDeleteError == null) {
            DeleteRequestOutcome.Completed(deletedCount)
        } else {
            DeleteRequestOutcome.Failed(
                UiText.StringResource(R.string.repo_delete_failed_type, lastDeleteError.javaClass.simpleName)
            )
        }
    }

    override suspend fun moveMediaToFolder(items: List<MediaItem>, targetRelativeFolder: String): MoveOutcome = withContext(ioDispatcher) {
        val copyResult = copyMediaToFolder(items, targetRelativeFolder, stripGps = false)
        if (copyResult.isFailure) {
            val detail = copyResult.exceptionOrNull()?.message
            return@withContext MoveOutcome.Failed(
                if (detail != null) {
                    UiText.DynamicString(detail)
                } else {
                    UiText.StringResource(R.string.repo_copy_step_failed)
                }
            )
        }
        val copiedCount = copyResult.getOrDefault(0)
        val (directDeleted, remaining) = deleteDirectOrCollectRemaining(items)
        if (remaining.isEmpty()) {
            clearPendingSystemConfirmation()
            refreshMedia()
            return@withContext MoveOutcome.Completed(directDeleted.coerceAtLeast(copiedCount))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            clearPendingSystemConfirmation()
            val pendingIntent = MediaStore.createDeleteRequest(
                context.contentResolver,
                remaining.map { it.uri }
            )
            MoveOutcome.CopiedPendingSourceDelete(copiedCount, pendingIntent.intentSender)
        } else {
            when (val step = processApi29UriDeletes(remaining.map { it.uri }, directDeleted)) {
                is DeleteRequestOutcome.RequiresConfirmation ->
                    MoveOutcome.CopiedPendingSourceDelete(copiedCount, step.intentSender)
                is DeleteRequestOutcome.Completed ->
                    MoveOutcome.Completed(step.deletedCount.coerceAtLeast(copiedCount))
                is DeleteRequestOutcome.Failed ->
                    MoveOutcome.CopiedPendingSourceDelete(copiedCount, null)
            }
        }
    }

    override suspend fun renameMediaItem(item: MediaItem, newName: String): RenameOutcome = withContext(ioDispatcher) {
        val rawTrimmed = newName.trim()
        if (rawTrimmed.isBlank()) {
            return@withContext RenameOutcome.Failed(UiText.StringResource(R.string.repo_filename_empty))
        }
        val ext = item.name.getFileExtension()
        val withExt = if (rawTrimmed.contains('.') || ext.isBlank()) rawTrimmed else "$rawTrimmed.$ext"
        val finalName = sanitizeFileName(withExt, fallback = "renamed_media")
        return@withContext try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, finalName)
            }
            val updated = context.contentResolver.update(item.uri, values, null, null)
            if (updated > 0) {
                refreshMedia()
                RenameOutcome.Success
            } else if (hasAllFilesAccess() && item.path.isNotBlank()) {
                val src = File(item.path)
                val parent = src.parentFile
                    ?: return@withContext RenameOutcome.Failed(UiText.StringResource(R.string.repo_invalid_parent_dir))
                val dst = resolveSafeChildFile(parent, finalName)
                if (src.exists() && src.renameTo(dst)) {
                    MediaScannerConnection.scanFile(context, arrayOf(src.absolutePath, dst.absolutePath), null, null)
                    refreshMedia()
                    RenameOutcome.Success
                } else {
                    RenameOutcome.Failed(UiText.StringResource(R.string.repo_rename_rejected))
                }
            } else {
                RenameOutcome.Failed(UiText.StringResource(R.string.repo_rename_rejected))
            }
        } catch (se: SecurityException) {
            if (hasAllFilesAccess() && item.path.isNotBlank()) {
                val src = File(item.path)
                val parent = src.parentFile
                val dst = parent?.let { resolveSafeChildFile(it, finalName) }
                if (src.exists() && dst != null && src.renameTo(dst)) {
                    MediaScannerConnection.scanFile(context, arrayOf(src.absolutePath, dst.absolutePath), null, null)
                    refreshMedia()
                    return@withContext RenameOutcome.Success
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                pendingApi29DeleteUris = emptyList()
                pendingRenameRequest = item.uri to finalName
                val pi = MediaStore.createWriteRequest(context.contentResolver, listOf(item.uri))
                RenameOutcome.RequiresWritePermission(pi.intentSender)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && se is RecoverableSecurityException) {
                pendingApi29DeleteUris = emptyList()
                pendingRenameRequest = item.uri to finalName
                RenameOutcome.RequiresWritePermission(se.userAction.actionIntent.intentSender)
            } else {
                val detail = se.message
                RenameOutcome.Failed(
                    if (detail != null) {
                        UiText.DynamicString(detail)
                    } else {
                        UiText.StringResource(R.string.repo_rename_permission)
                    }
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            AppLogger.w("MediaRepo", "renameMediaItem failed", e)
            val detail = e.message
            RenameOutcome.Failed(
                if (detail != null) {
                    UiText.DynamicString(detail)
                } else {
                    UiText.StringResource(R.string.repo_rename_failed)
                }
            )
        }
    }

    override fun getTrashQuotaBytes(): Long = TrashCryptoEnvelope.computeTrashQuotaBytes(
        totalStorageBytes = TrashCryptoEnvelope.queryTotalBytes(trashDir),
        overrideBytes = trashQuotaBytesOverride
    )

    override suspend fun backupToLocalTrashAndCreateDeleteIntent(items: List<MediaItem>, moveToTrash: Boolean): DeleteRequestOutcome =
        withContext(ioDispatcher) {
            if (items.isEmpty()) return@withContext DeleteRequestOutcome.Completed(0)
            var deleteCandidates = items
            if (moveToTrash) {
                val effectiveQuota = getTrashQuotaBytes()
                val currentTrashUsage = trashDir.listFiles()
                    ?.filter { it.isFile }
                    ?.sumOf { it.length() }
                    ?: 0L
                val batchEstimatedBytes = items.sumOf { maxOf(it.size, 0L) }
                val requiredBuffer = TrashCryptoEnvelope.computeRequiredFreeBufferBytes(batchEstimatedBytes)
                val availableBytes = availableTrashStorageProvider?.invoke()
                    ?: TrashCryptoEnvelope.queryAvailableBytes(trashDir)
                val projectedUsage = currentTrashUsage + batchEstimatedBytes
                if (projectedUsage > effectiveQuota) {
                    return@withContext DeleteRequestOutcome.Failed(
                        UiText.StringResource(
                            R.string.repo_trash_quota_exceeded_detail,
                            projectedUsage.formatFileSize(),
                            effectiveQuota.formatFileSize()
                        )
                    )
                }
                val requiredFree = batchEstimatedBytes + requiredBuffer
                if (availableBytes < requiredFree) {
                    return@withContext DeleteRequestOutcome.Failed(
                        UiText.StringResource(
                            R.string.repo_trash_free_space_exceeded,
                            requiredFree.formatFileSize(),
                            availableBytes.formatFileSize()
                        )
                    )
                }

                // Step 1: Retain encrypted local backup copies safely before removing public MediaStore copies
                val backedUpItems = mutableListOf<MediaItem>()
                val insertedTrashIds = mutableListOf<Long>()
                var lastBackupError: Throwable? = null
                items.forEach { item ->
                    val encName = "${UUID.randomUUID()}.nzlt"
                    val trashFile = File(trashDir, encName)
                    val tmpFile = File(trashDir, "$encName.tmp")
                    var committed = false
                    val backedUpId = try {
                        val plainWritten = context.contentResolver.openInputStream(item.uri)?.use { rawIn ->
                            BufferedInputStream(rawIn, 65_536).use { input ->
                                TrashCryptoEnvelope.encryptStreamToFile(input, tmpFile)
                            }
                        } ?: error("Cannot read source media stream")
                        if (!tmpFile.renameTo(trashFile)) {
                            tmpFile.copyTo(trashFile, overwrite = true)
                            TrashCryptoEnvelope.secureDeleteFile(tmpFile)
                        }
                        if (trashFile.exists() && trashFile.length() > 16L) {
                            if (item.isVideo) {
                                extractAndEncryptVideoTrashThumbnail(item.uri, trashFile)
                            }
                            val rowId = recentlyDeletedDao.insert(
                                RecentlyDeletedEntity(
                                    displayName = item.name,
                                    originalPath = item.path,
                                    trashFilePath = trashFile.absolutePath,
                                    mimeType = item.mimeType,
                                    sizeBytes = maxOf(item.size, plainWritten),
                                    isVideo = item.isVideo
                                )
                            )
                            committed = true
                            rowId
                        } else {
                            null
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (err: Throwable) {
                        lastBackupError = err
                        AppLogger.w("MediaRepo", "Trash encryption backup failed", err)
                        null
                    } finally {
                        if (!committed) {
                            TrashCryptoEnvelope.secureDeleteFile(tmpFile)
                            deleteTrashFileAndSidecar(trashFile)
                        }
                    }
                    if (backedUpId != null) {
                        backedUpItems.add(item)
                        insertedTrashIds.add(backedUpId)
                    }
                }
                if (backedUpItems.isEmpty()) {
                    val detail = lastBackupError?.message?.let { ": $it" }.orEmpty()
                    return@withContext DeleteRequestOutcome.Failed(
                        UiText.StringResource(R.string.repo_trash_encrypt_failed, detail)
                    )
                }
                if (backedUpItems.size < items.size) {
                    // Roll back partial backups if any selected item failed so originals stay consistent
                    insertedTrashIds.forEach { id ->
                        runCatching {
                            recentlyDeletedDao.getById(id)?.let { entity ->
                                deleteTrashFileAndSidecar(File(entity.trashFilePath))
                            }
                            recentlyDeletedDao.deleteById(id)
                        }
                    }
                    val detail = lastBackupError?.message?.let { ": $it" }.orEmpty()
                    return@withContext DeleteRequestOutcome.Failed(
                        UiText.StringResource(R.string.repo_trash_encrypt_failed, detail)
                    )
                }
                deleteCandidates = backedUpItems

                val (directDeleted, remaining) = deleteDirectOrCollectRemaining(deleteCandidates)
                if (remaining.isEmpty()) {
                    pendingTrashRollbackIds = emptyList()
                    pendingOcrDeleteIds = emptyList()
                    encryptedOcrTextStore?.deleteByMediaIds(deleteCandidates.map { it.id })
                    clearPendingSystemConfirmation()
                    refreshMedia()
                    return@withContext DeleteRequestOutcome.Completed(directDeleted)
                }

                return@withContext if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    clearPendingSystemConfirmation()
                    pendingTrashRollbackIds = insertedTrashIds
                    pendingOcrDeleteIds = remaining.map { it.id }
                    val pi = MediaStore.createDeleteRequest(
                        context.contentResolver,
                        remaining.map { it.uri }
                    )
                    DeleteRequestOutcome.RequiresConfirmation(pi.intentSender)
                } else {
                    pendingTrashRollbackIds = insertedTrashIds
                    pendingOcrDeleteIds = remaining.map { it.id }
                    val outcome = processApi29UriDeletes(remaining.map { it.uri }, directDeleted)
                    if (outcome is DeleteRequestOutcome.Completed) {
                        val toPurge = pendingOcrDeleteIds
                        pendingOcrDeleteIds = emptyList()
                        encryptedOcrTextStore?.deleteByMediaIds(toPurge)
                        pendingTrashRollbackIds = emptyList()
                    }
                    outcome
                }
            }

            val (directDeleted, remaining) = deleteDirectOrCollectRemaining(deleteCandidates)
            if (remaining.isEmpty()) {
                pendingOcrDeleteIds = emptyList()
                encryptedOcrTextStore?.deleteByMediaIds(deleteCandidates.map { it.id })
                clearPendingSystemConfirmation()
                refreshMedia()
                return@withContext DeleteRequestOutcome.Completed(directDeleted)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                clearPendingSystemConfirmation()
                pendingOcrDeleteIds = remaining.map { it.id }
                val pi = MediaStore.createDeleteRequest(
                    context.contentResolver,
                    remaining.map { it.uri }
                )
                DeleteRequestOutcome.RequiresConfirmation(pi.intentSender)
            } else {
                pendingOcrDeleteIds = remaining.map { it.id }
                val outcome = processApi29UriDeletes(remaining.map { it.uri }, directDeleted)
                if (outcome is DeleteRequestOutcome.Completed) {
                    val toPurge = pendingOcrDeleteIds
                    pendingOcrDeleteIds = emptyList()
                    encryptedOcrTextStore?.deleteByMediaIds(toPurge)
                }
                outcome
            }
        }

    override suspend fun completePendingSystemConfirmation(): DeleteRequestOutcome = withContext(ioDispatcher) {
        val renameReq = pendingRenameRequest
        if (renameReq != null) {
            pendingRenameRequest = null
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, renameReq.second)
            }
            return@withContext try {
                val updated = context.contentResolver.update(renameReq.first, values, null, null)
                if (updated > 0) {
                    refreshMedia()
                    DeleteRequestOutcome.Completed(updated)
                } else {
                    DeleteRequestOutcome.Failed(UiText.StringResource(R.string.repo_rename_rejected))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (se: SecurityException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && se is RecoverableSecurityException) {
                    pendingRenameRequest = renameReq
                    DeleteRequestOutcome.RequiresConfirmation(se.userAction.actionIntent.intentSender)
                } else {
                    val detail = se.message
                    DeleteRequestOutcome.Failed(
                        if (detail != null) {
                            UiText.DynamicString(detail)
                        } else {
                            UiText.StringResource(R.string.repo_rename_permission)
                        }
                    )
                }
            }
        }

        val queuedUris = pendingApi29DeleteUris
        if (queuedUris.isNotEmpty()) {
            pendingApi29DeleteUris = emptyList()
            val outcome = processApi29UriDeletes(queuedUris)
            if (outcome is DeleteRequestOutcome.Completed) {
                val toPurge = pendingOcrDeleteIds
                pendingOcrDeleteIds = emptyList()
                encryptedOcrTextStore?.deleteByMediaIds(toPurge)
                pendingTrashRollbackIds = emptyList()
            }
            return@withContext outcome
        }

        val toPurge = pendingOcrDeleteIds
        pendingOcrDeleteIds = emptyList()
        if (toPurge.isNotEmpty()) {
            encryptedOcrTextStore?.deleteByMediaIds(toPurge)
        }
        pendingTrashRollbackIds = emptyList()
        refreshMedia()
        DeleteRequestOutcome.Completed(0)
    }

    override fun clearPendingSystemConfirmation() {
        pendingApi29DeleteUris = emptyList()
        pendingRenameRequest = null
        pendingOcrDeleteIds = emptyList()
        val toRollback = pendingTrashRollbackIds
        pendingTrashRollbackIds = emptyList()
        if (toRollback.isNotEmpty()) {
            repoScope.launch {
                toRollback.forEach { id ->
                    runCatching {
                        recentlyDeletedDao.getById(id)?.let { entity ->
                            deleteTrashFileAndSidecar(File(entity.trashFilePath))
                        }
                        recentlyDeletedDao.deleteById(id)
                    }
                }
            }
        }
    }

    override suspend fun restoreFromLocalTrash(entity: RecentlyDeletedEntity): Result<Uri> = withContext(ioDispatcher) {
        suspendRunCatching {
            val file = File(entity.trashFilePath)
            require(file.exists()) { "Retained backup file not found" }

            val normalizedMime = if (entity.isVideo) {
                resolveVideoMimeType(entity.mimeType, entity.displayName, entity.originalPath)
            } else {
                entity.mimeType.ifBlank { "image/jpeg" }
            }

            var outUri: Uri? = null
            try {
                val collection = if (entity.isVideo) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    } else {
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    }
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    } else {
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    }
                }
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, entity.displayName)
                    put(MediaStore.MediaColumns.MIME_TYPE, normalizedMime)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val base = if (entity.isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "$base/NizhalRestored")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                }
                outUri = context.contentResolver.insert(collection, values)
                    ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        context.contentResolver.insert(
                            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                            values
                        )
                    } else {
                        null
                    }
                    ?: error("Unable to restore into MediaStore")

                context.contentResolver.openOutputStream(outUri)?.use { out ->
                    BufferedOutputStream(out, 65_536).use { bos ->
                        TrashCryptoEnvelope.decryptFileToStream(file, bos)
                        bos.flush()
                    }
                } ?: error("Failed writing restored bytes")

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    context.contentResolver.update(outUri, values, null, null)
                }
                deleteTrashFileAndSidecar(file)
                recentlyDeletedDao.deleteById(entity.id)
                refreshMedia()
                outUri
            } catch (t: Throwable) {
                outUri?.let { runCatching { context.contentResolver.delete(it, null, null) } }
                throw t
            }
        }
    }

    override suspend fun permanentlyRemoveTrashItem(entity: RecentlyDeletedEntity) = withContext(ioDispatcher) {
        deleteTrashFileAndSidecar(File(entity.trashFilePath))
        recentlyDeletedDao.deleteById(entity.id)
    }

    override suspend fun decryptTrashThumbnailBytes(entity: RecentlyDeletedEntity, maxDim: Int): ByteArray? = withContext(ioDispatcher) {
        val trashFile = File(entity.trashFilePath)
        if (!trashFile.isFile) return@withContext null
        val safeMaxDim = maxDim.coerceIn(96, 1024)
        runCatching {
            if (entity.isVideo) {
                val sidecarFile = TrashCryptoEnvelope.sidecarThumbFileFor(trashFile)
                if (sidecarFile.isFile) {
                    val sidecarBytes = java.io.ByteArrayOutputStream().use { out ->
                        TrashCryptoEnvelope.decryptFileToStream(sidecarFile, out)
                        out.toByteArray()
                    }
                    if (sidecarBytes.isNotEmpty()) {
                        return@runCatching decodeScaledJpegFromBytes(sidecarBytes, safeMaxDim) ?: sidecarBytes
                    }
                }
                // Never decrypt multi-GB videos to disk merely to render a grid or card thumbnail
                if (entity.sizeBytes > TrashCryptoEnvelope.MAX_INLINE_VIDEO_THUMB_DECRYPT_BYTES ||
                    trashFile.length() > TrashCryptoEnvelope.MAX_INLINE_VIDEO_THUMB_DECRYPT_BYTES
                ) {
                    return@runCatching null
                }
                val tmpDir = File(context.cacheDir, "trash_preview_tmp").apply { mkdirs() }
                val available = TrashCryptoEnvelope.queryAvailableBytes(tmpDir)
                if (available < trashFile.length() + TrashCryptoEnvelope.MIN_TRASH_FREE_BUFFER_BYTES) {
                    return@runCatching null
                }
                val tmpFile = File(tmpDir, "thumb_${entity.id}_${System.nanoTime()}.tmp")
                try {
                    tmpFile.outputStream().buffered().use { out ->
                        TrashCryptoEnvelope.decryptFileToStream(trashFile, out)
                    }
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(tmpFile.absolutePath)
                        val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            ?: return@runCatching null
                        try {
                            encodeScaledJpeg(frame, safeMaxDim)
                        } finally {
                            if (!frame.isRecycled) frame.recycle()
                        }
                    } finally {
                        runCatching { retriever.release() }
                    }
                } finally {
                    TrashCryptoEnvelope.secureDeleteFile(tmpFile)
                }
            } else {
                // Decrypt image bytes into RAM (avoid writing decrypted photos to disk cache)
                val plainBytes = java.io.ByteArrayOutputStream().use { out ->
                    TrashCryptoEnvelope.decryptFileToStream(trashFile, out)
                    out.toByteArray()
                }
                decodeScaledJpegFromBytes(plainBytes, safeMaxDim)
            }
        }.getOrNull()
    }

    private fun decodeScaledJpegFromBytes(plainBytes: ByteArray, safeMaxDim: Int): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(plainBytes, 0, plainBytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= safeMaxDim) {
            sample *= 2
        }
        val decoded = BitmapFactory.decodeByteArray(
            plainBytes,
            0,
            plainBytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return null
        val exifDegrees = runCatching {
            val exif = ExifInterface(java.io.ByteArrayInputStream(plainBytes))
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        val oriented = if (exifDegrees != 0f) {
            val matrix = android.graphics.Matrix().apply { postRotate(exifDegrees) }
            runCatching {
                android.graphics.Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            }.getOrDefault(decoded)
        } else {
            decoded
        }
        return try {
            encodeScaledJpeg(oriented, safeMaxDim)
        } finally {
            if (!oriented.isRecycled) oriented.recycle()
        }
    }

    private fun extractAndEncryptVideoTrashThumbnail(uri: Uri, trashFile: File) {
        runCatching {
            val retriever = MediaMetadataRetriever()
            val jpegBytes = try {
                retriever.setDataSource(context, uri)
                val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return@runCatching
                try {
                    encodeScaledJpeg(frame, TRASH_VIDEO_THUMB_MAX_DIM)
                } finally {
                    if (!frame.isRecycled) frame.recycle()
                }
            } finally {
                runCatching { retriever.release() }
            }
            if (jpegBytes.isNotEmpty()) {
                val sidecarFile = TrashCryptoEnvelope.sidecarThumbFileFor(trashFile)
                val tmpThumb = File("${sidecarFile.absolutePath}.tmp")
                try {
                    TrashCryptoEnvelope.encryptStreamToFile(jpegBytes.inputStream(), tmpThumb)
                    if (!tmpThumb.renameTo(sidecarFile)) {
                        tmpThumb.copyTo(sidecarFile, overwrite = true)
                        TrashCryptoEnvelope.secureDeleteFile(tmpThumb)
                    }
                } catch (err: Throwable) {
                    TrashCryptoEnvelope.secureDeleteFile(tmpThumb)
                    TrashCryptoEnvelope.secureDeleteFile(sidecarFile)
                    throw err
                }
            }
        }
    }

    private fun deleteTrashFileAndSidecar(trashFile: File) {
        TrashCryptoEnvelope.secureDeleteFile(trashFile)
        TrashCryptoEnvelope.secureDeleteFile(TrashCryptoEnvelope.sidecarThumbFileFor(trashFile))
    }

    private fun encodeScaledJpeg(source: android.graphics.Bitmap, maxDim: Int): ByteArray {
        val largest = maxOf(source.width, source.height)
        val scaled = if (largest > maxDim && largest > 0) {
            val factor = maxDim.toFloat() / largest.toFloat()
            val targetW = (source.width * factor).toInt().coerceAtLeast(1)
            val targetH = (source.height * factor).toInt().coerceAtLeast(1)
            android.graphics.Bitmap.createScaledBitmap(source, targetW, targetH, true)
        } else {
            source
        }
        return try {
            java.io.ByteArrayOutputStream().use { out ->
                scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, out)
                out.toByteArray()
            }
        } finally {
            if (scaled !== source && !scaled.isRecycled) scaled.recycle()
        }
    }

    override suspend fun decryptTrashToTempFile(entity: RecentlyDeletedEntity, targetFile: File): Result<File> = withContext(ioDispatcher) {
        runCatching {
            val trashFile = File(entity.trashFilePath)
            check(trashFile.isFile) { "Trash file missing" }
            val targetDir = targetFile.parentFile ?: context.cacheDir
            targetDir.mkdirs()
            val estimatedPlain = maxOf(entity.sizeBytes, trashFile.length())
            val requiredBuffer = TrashCryptoEnvelope.computeRequiredFreeBufferBytes(estimatedPlain)
            val requiredFree = estimatedPlain + requiredBuffer
            val availableBytes = availableTrashStorageProvider?.invoke()
                ?: TrashCryptoEnvelope.queryAvailableBytes(targetDir)
            check(availableBytes >= requiredFree) {
                context.getString(
                    R.string.repo_trash_free_space_exceeded,
                    requiredFree.formatFileSize(),
                    availableBytes.formatFileSize()
                )
            }
            targetFile.outputStream().buffered().use { out ->
                TrashCryptoEnvelope.decryptFileToStream(trashFile, out)
            }
            targetFile
        }
    }

    override suspend fun secureDeleteTrashTempFile(file: File) = withContext(ioDispatcher) {
        TrashCryptoEnvelope.secureDeleteFile(file)
        Unit
    }

    override suspend fun purgeExpiredTrash(nowMs: Long, maxAgeDays: Int): Int = withContext(ioDispatcher) {
        val cutoffMs = nowMs - TimeUnit.DAYS.toMillis(maxAgeDays.coerceAtLeast(0).toLong())
        val allTrashed = recentlyDeletedDao.getAllTrashed().first()
        var purgedCount = 0
        val activePaths = HashSet<String>()
        for (entity in allTrashed) {
            val trashFile = File(entity.trashFilePath)
            if (entity.deletedAt <= cutoffMs) {
                deleteTrashFileAndSidecar(trashFile)
                recentlyDeletedDao.deleteById(entity.id)
                purgedCount++
            } else {
                activePaths.add(trashFile.absolutePath)
                activePaths.add(TrashCryptoEnvelope.sidecarThumbFileFor(trashFile).absolutePath)
            }
        }
        // Clean up any orphaned files inside nizhal_trash older than cutoff
        trashDir.listFiles()?.forEach { candidate ->
            if (candidate.isFile &&
                candidate.absolutePath !in activePaths &&
                candidate.lastModified() <= cutoffMs
            ) {
                if (TrashCryptoEnvelope.secureDeleteFile(candidate)) {
                    purgedCount++
                }
            }
        }
        purgedCount
    }

    override suspend fun createGpsStrippedCopy(item: MediaItem): Result<Uri> = withContext(ioDispatcher) {
        suspendRunCatching {
            require(item.isImage) { "GPS stripping applies to image files" }
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }

            val cleanName = "Safe_${item.name}"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, cleanName)
                put(MediaStore.MediaColumns.MIME_TYPE, item.mimeType)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/NizhalSafe")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }
            val outUri = context.contentResolver.insert(collection, values)
                ?: error("Failed to allocate output image")
            copyUriToDestination(
                sourceUri = item.uri,
                targetUri = outUri,
                stripGps = true,
                fileExtension = item.name.getFileExtension()
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                context.contentResolver.update(outUri, values, null, null)
            }
            refreshMedia()
            outUri
        }
    }

    override suspend fun createShareableUri(item: MediaItem, stripGps: Boolean): Result<Uri> = withContext(ioDispatcher) {
        suspendRunCatching {
            ShareFileHelper.prepareShareUri(
                context = context,
                sourceUri = item.uri,
                displayName = item.name,
                afterCopyTransform = { shareFile ->
                    if (stripGps && item.isImage) {
                        stripGpsAttributes(shareFile)
                    }
                }
            )
        }
    }

    private fun copyUriToDestination(sourceUri: Uri, targetUri: Uri, stripGps: Boolean, fileExtension: String) {
        if (!stripGps) {
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                context.contentResolver.openOutputStream(targetUri)?.use { output ->
                    input.copyTo(output)
                } ?: error("Cannot write destination stream")
            } ?: error("Cannot read source stream")
            return
        }

        val suffix = fileExtension.trim('.').ifBlank { "img" }
        val tempFile = File.createTempFile("nizhal_exif_", ".$suffix", context.cacheDir)
        try {
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                tempFile.outputStream().use { out ->
                    input.copyTo(out)
                }
            } ?: error("Cannot read source stream")
            stripGpsAttributes(tempFile)
            tempFile.inputStream().use { input ->
                context.contentResolver.openOutputStream(targetUri)?.use { output ->
                    input.copyTo(output)
                } ?: error("Cannot write destination stream")
            }
        } finally {
            tempFile.delete()
        }
    }

    private fun stripGpsAttributes(file: File) {
        runCatching {
            val exif = ExifInterface(file)
            gpsExifTags.forEach { exif.setAttribute(it, null) }
            exif.saveAttributes()
        }
    }

    private val gpsExifTags = listOf(
        ExifInterface.TAG_GPS_LATITUDE,
        ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE,
        ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE,
        ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP,
        ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_PROCESSING_METHOD,
        ExifInterface.TAG_GPS_AREA_INFORMATION,
        ExifInterface.TAG_GPS_SPEED,
        ExifInterface.TAG_GPS_DEST_LATITUDE,
        ExifInterface.TAG_GPS_DEST_LONGITUDE
    )

    override suspend fun extractMetadata(item: MediaItem): MediaMetadataInfo = withContext(ioDispatcher) {
        val ext = item.name.getFileExtension().uppercase(Locale.US).ifBlank { "—" }
        val ratio = item.width.aspectRatioLabel(item.height)

        if (item.isVideo) {
            var videoCodec: String? = null
            var audioCodec: String? = null
            var audioChannels: String? = null
            var audioSampleRate: String? = null
            var frameRate: String? = null
            var bitrate: String? = null
            var videoRotation: String? = null
            var mediaTitle: String? = null
            var vRes: String? = if (item.width > 0 && item.height > 0) "${item.width} × ${item.height}" else null

            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, item.uri)
                val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                if (w != null && h != null && w > 0 && h > 0) {
                    vRes = "$w × $h"
                }
                val br = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()
                if (br != null && br > 0) {
                    bitrate = if (br >= 1_000_000L) {
                        String.format(Locale.US, "%.2f Mbps (%d kbps)", br / 1_000_000.0, br / 1000L)
                    } else {
                        "${br / 1000} kbps"
                    }
                }
                val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                if (!rot.isNullOrBlank()) {
                    videoRotation = "$rot°"
                }
                mediaTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.trim()?.takeIf { it.isNotBlank() }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    val fps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
                    if (!fps.isNullOrBlank()) {
                        frameRate = "$fps fps"
                    }
                }
            } catch (_: Exception) {
            } finally {
                runCatching { retriever.release() }
            }

            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(context, item.uri, null)
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("video/") && videoCodec == null) {
                        videoCodec = mime.substringAfter('/')
                        if (frameRate == null && fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                            frameRate = "${fmt.getInteger(MediaFormat.KEY_FRAME_RATE)} fps"
                        }
                    } else if (mime.startsWith("audio/") && audioCodec == null) {
                        audioCodec = mime.substringAfter('/')
                        if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            val ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            audioChannels = when (ch) {
                                1 -> "Mono (1 ch)"
                                2 -> "Stereo (2 ch)"
                                else -> "$ch channels"
                            }
                        }
                        if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            val hz = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            audioSampleRate = String.format(Locale.US, "%.1f kHz (%d Hz)", hz / 1000.0, hz)
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                runCatching { extractor.release() }
            }

            return@withContext MediaMetadataInfo(
                mediaItem = item,
                fileExtension = ext,
                aspectRatio = ratio,
                videoResolution = vRes,
                videoCodec = videoCodec,
                frameRate = frameRate,
                bitrate = bitrate,
                videoRotation = videoRotation,
                mediaTitle = mediaTitle,
                audioCodec = audioCodec,
                audioChannels = audioChannels,
                audioSampleRate = audioSampleRate
            )
        }

        var make: String? = null
        var model: String? = null
        var lens: String? = null
        var iso: String? = null
        var exposure: String? = null
        var aperture: String? = null
        var focal: String? = null
        var focal35: String? = null
        var flashMode: String? = null
        var whiteBalance: String? = null
        var meteringMode: String? = null
        var exposureBias: String? = null
        var software: String? = null
        var artist: String? = null
        var gps: String? = null
        var gpsAltitude: String? = null
        var orientLabel: String? = null
        var colorSpaceName: String? = null

        val readUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val hasLoc = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_MEDIA_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
            if (hasLoc) MediaStore.setRequireOriginal(item.uri) else item.uri
        } else {
            item.uri
        }

        runCatching {
            context.contentResolver.openInputStream(readUri)?.use { stream ->
                val exif = ExifInterface(stream)
                make = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim()?.takeIf { it.isNotBlank() }
                model = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim()?.takeIf { it.isNotBlank() }
                val lensMake = exif.getAttribute(ExifInterface.TAG_LENS_MAKE)?.trim()?.takeIf { it.isNotBlank() }
                val lensModelRaw = exif.getAttribute(ExifInterface.TAG_LENS_MODEL)?.trim()?.takeIf { it.isNotBlank() }
                lens = listOfNotNull(lensMake, lensModelRaw).distinct().joinToString(" ").takeIf { it.isNotBlank() }
                iso = exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)
                    ?.let { "ISO $it" }
                exposure = exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)
                    ?.toDoubleOrNull()
                    ?.let { sec -> if (sec < 1.0 && sec > 0.0) "1/${(1.0 / sec).toInt()} s" else "$sec s" }
                aperture = exif.getAttribute(ExifInterface.TAG_F_NUMBER)?.let { "f/$it" }
                focal = exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)
                    ?.let { raw ->
                        val parts = raw.split("/")
                        val mm = if (parts.size == 2 && parts[1].toDoubleOrNull() != 0.0) {
                            (parts[0].toDouble() / parts[1].toDouble())
                        } else {
                            raw.toDoubleOrNull()
                        }
                        if (mm != null) String.format(Locale.US, "%.1f mm", mm) else raw
                    }
                focal35 = exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM)
                    ?.takeIf { it.isNotBlank() }
                    ?.let { "$it mm (35mm eq.)" }
                val flashInt = exif.getAttributeInt(ExifInterface.TAG_FLASH, -1)
                if (flashInt >= 0) {
                    flashMode = if ((flashInt and 1) != 0) "Fired" else "Did not fire"
                }
                val wbInt = exif.getAttributeInt(ExifInterface.TAG_WHITE_BALANCE, -1)
                if (wbInt >= 0) {
                    whiteBalance = if (wbInt == ExifInterface.WHITE_BALANCE_MANUAL.toInt()) "Manual" else "Auto"
                }
                val meterInt = exif.getAttributeInt(ExifInterface.TAG_METERING_MODE, -1)
                if (meterInt >= 0) {
                    meteringMode = when (meterInt) {
                        1 -> "Average"
                        2 -> "Center-weighted"
                        3 -> "Spot"
                        4 -> "Multi-spot"
                        5 -> "Pattern / Matrix"
                        6 -> "Partial"
                        else -> "Other ($meterInt)"
                    }
                }
                val biasRaw = exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_BIAS_VALUE, Double.NaN)
                if (!biasRaw.isNaN()) {
                    exposureBias = String.format(Locale.US, "%+.2f EV", biasRaw)
                }
                software = exif.getAttribute(ExifInterface.TAG_SOFTWARE)?.trim()?.takeIf { it.isNotBlank() }
                artist = exif.getAttribute(ExifInterface.TAG_ARTIST)?.trim()?.takeIf { it.isNotBlank() }
                val latLong = exif.latLong
                if (latLong != null) {
                    gps = String.format(Locale.US, "%.6f, %.6f", latLong[0], latLong[1])
                }
                val alt = exif.getAltitude(Double.NaN)
                if (!alt.isNaN()) {
                    gpsAltitude = String.format(Locale.US, "%.1f m", alt)
                }
                val orientInt = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                orientLabel = when (orientInt) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> "Rotated 90°"
                    ExifInterface.ORIENTATION_ROTATE_180 -> "Rotated 180°"
                    ExifInterface.ORIENTATION_ROTATE_270 -> "Rotated 270°"
                    ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> "Flipped Horizontal"
                    ExifInterface.ORIENTATION_FLIP_VERTICAL -> "Flipped Vertical"
                    else -> "Normal (0°)"
                }
            }
        }

        runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(item.uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            }
            colorSpaceName = opts.outColorSpace?.name
        }

        MediaMetadataInfo(
            mediaItem = item,
            fileExtension = ext,
            aspectRatio = ratio,
            cameraMake = make,
            cameraModel = model,
            lensModel = lens,
            iso = iso,
            exposureTime = exposure,
            aperture = aperture,
            focalLength = focal,
            focalLength35mm = focal35,
            flashMode = flashMode,
            whiteBalance = whiteBalance,
            meteringMode = meteringMode,
            exposureBias = exposureBias,
            software = software,
            artist = artist,
            gpsCoordinates = gps,
            gpsAltitude = gpsAltitude,
            orientationLabel = orientLabel,
            colorSpace = colorSpaceName
        )
    }

    override suspend fun computeFileHashes(uri: Uri): FileHashInfo? = withContext(ioDispatcher) {
        runCatching {
            val md5 = MessageDigest.getInstance("MD5")
            val sha1 = MessageDigest.getInstance("SHA-1")
            val sha256 = MessageDigest.getInstance("SHA-256")
            val sha512 = MessageDigest.getInstance("SHA-512")
            val buffer = ByteArray(65_536)
            context.contentResolver.openInputStream(uri)?.use { rawIn ->
                BufferedInputStream(rawIn, 65_536).use { input ->
                    var read = input.read(buffer)
                    while (read > 0) {
                        md5.update(buffer, 0, read)
                        sha1.update(buffer, 0, read)
                        sha256.update(buffer, 0, read)
                        sha512.update(buffer, 0, read)
                        read = input.read(buffer)
                    }
                }
            } ?: return@withContext null

            FileHashInfo(
                md5 = md5.digest().toHexString(),
                sha1 = sha1.digest().toHexString(),
                sha256 = sha256.digest().toHexString(),
                sha512 = sha512.digest().toHexString()
            )
        }.getOrNull()
    }

    override suspend fun computeFileHash(uri: Uri, algorithm: com.nizhal.gallery.core.media.model.HashAlgorithm): String? =
        withContext(ioDispatcher) {
            runCatching {
                val digest = MessageDigest.getInstance(algorithm.jcaName)
                val buffer = ByteArray(65_536)
                context.contentResolver.openInputStream(uri)?.use { rawIn ->
                    BufferedInputStream(rawIn, 65_536).use { input ->
                        var read = input.read(buffer)
                        while (read > 0) {
                            digest.update(buffer, 0, read)
                            read = input.read(buffer)
                        }
                    }
                } ?: return@withContext null
                digest.digest().toHexString()
            }.getOrNull()
        }

    private fun ByteArray.toHexString(): String = joinToString("") { "%02x".format(it) }

    companion object {
        private const val MEDIA_OBSERVER_DEBOUNCE_MS = 800L
        private const val OCR_OBSERVER_DEBOUNCE_MS = 4_000L
        private const val TRASH_VIDEO_THUMB_MAX_DIM = 360

        internal fun isExcludedRecoveryFile(name: String, relativePath: String, path: String): Boolean {
            if (!name.startsWith("nizhal_recovery_", ignoreCase = true)) return false
            val normRel = relativePath.replace('\\', '/')
            val normPath = path.replace('\\', '/')
            val inPicturesNizhalRel = normRel.equals("Pictures/Nizhal", ignoreCase = true) ||
                normRel.startsWith("Pictures/Nizhal/", ignoreCase = true)
            val inPicturesNizhalPath = normPath.contains("/Pictures/Nizhal/", ignoreCase = true)
            return inPicturesNizhalRel || inPicturesNizhalPath || (normRel.isBlank() && normPath.isBlank())
        }
    }
}
