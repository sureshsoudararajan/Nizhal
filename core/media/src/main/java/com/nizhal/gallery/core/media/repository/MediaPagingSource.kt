package com.nizhal.gallery.core.media.repository

import android.os.Bundle
import android.provider.MediaStore
import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.nizhal.gallery.core.common.Constants
import com.nizhal.gallery.core.common.MediaSortOrder
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.media.model.MediaItem
import java.util.concurrent.TimeUnit

internal data class MediaWindowPage(val items: List<MediaItem>, val nextOffset: Int?)

internal class MediaWindowPagingSource(private val loader: suspend (offset: Int, loadSize: Int) -> MediaWindowPage) :
    PagingSource<Int, MediaItem>() {

    override fun getRefreshKey(state: PagingState<Int, MediaItem>): Int? {
        val anchor = state.anchorPosition ?: return null
        val pageSize = state.config.pageSize.coerceAtLeast(1)
        return ((anchor / pageSize) * pageSize).coerceAtLeast(0)
    }

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, MediaItem> {
        val offset = (params.key ?: 0).coerceAtLeast(0)
        return try {
            val page = loader(offset, params.loadSize.coerceAtLeast(1))
            val prevKey = if (offset == 0) null else (offset - params.loadSize).coerceAtLeast(0)
            LoadResult.Page(
                data = page.items,
                prevKey = prevKey,
                nextKey = page.nextOffset
            )
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Throwable) {
            LoadResult.Error(t)
        }
    }
}

internal class ListWindowPagingSource(private val items: List<MediaItem>) : PagingSource<Int, MediaItem>() {

    override fun getRefreshKey(state: PagingState<Int, MediaItem>): Int? {
        val anchor = state.anchorPosition ?: return null
        val pageSize = state.config.pageSize.coerceAtLeast(1)
        return ((anchor / pageSize) * pageSize).coerceAtLeast(0)
    }

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, MediaItem> {
        val offset = (params.key ?: 0).coerceAtLeast(0)
        if (offset >= items.size) {
            return LoadResult.Page(data = emptyList(), prevKey = null, nextKey = null)
        }
        val end = (offset + params.loadSize.coerceAtLeast(1)).coerceAtMost(items.size)
        val slice = items.subList(offset, end).toList()
        val prevKey = if (offset == 0) null else (offset - params.loadSize).coerceAtLeast(0)
        val nextKey = if (end < items.size) end else null
        return LoadResult.Page(
            data = slice,
            prevKey = prevKey,
            nextKey = nextKey
        )
    }
}

internal data class MediaStoreQuerySpec(val selection: String, val selectionArgs: Array<String>, val sortOrder: String)

internal fun buildMediaStoreQuerySpec(
    filter: MediaFilter,
    sortOrder: MediaSortOrder,
    searchQuery: String,
    sdkInt: Int,
    nowMillis: Long = System.currentTimeMillis(),
    contentMatchIds: Set<Long> = emptySet(),
    matchIdsOnly: Boolean = false
): MediaStoreQuerySpec {
    val clauses = mutableListOf<String>()
    val args = mutableListOf<String>()

    fun addVideoFallbackPredicate(targetClauses: MutableList<String>, targetArgs: MutableList<String>) {
        val videoParts = mutableListOf<String>()
        videoParts.add("${MediaStore.Files.FileColumns.MEDIA_TYPE} = ?")
        targetArgs.add(MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString())

        videoParts.add("${MediaStore.Files.FileColumns.MIME_TYPE} LIKE ?")
        targetArgs.add("video/%")

        Constants.VIDEO_CONTAINER_MIME_ALIASES.forEach { aliasMime ->
            videoParts.add("${MediaStore.Files.FileColumns.MIME_TYPE} = ?")
            targetArgs.add(aliasMime)
        }

        Constants.SUPPORTED_VIDEO_EXTENSIONS.forEach { ext ->
            videoParts.add("${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?")
            targetArgs.add("%.$ext")
        }
        targetClauses.add("(${videoParts.joinToString(" OR ")})")
    }

    when (filter) {
        MediaFilter.PHOTOS -> {
            clauses.add(
                "(${MediaStore.Files.FileColumns.MEDIA_TYPE} = ? OR ${MediaStore.Files.FileColumns.MIME_TYPE} LIKE ?)"
            )
            args.add(MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString())
            args.add("image/%")
        }
        MediaFilter.VIDEOS -> {
            addVideoFallbackPredicate(clauses, args)
        }
        else -> {
            val combinedParts = mutableListOf<String>()
            combinedParts.add("${MediaStore.Files.FileColumns.MEDIA_TYPE} = ?")
            args.add(MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString())
            combinedParts.add("${MediaStore.Files.FileColumns.MIME_TYPE} LIKE ?")
            args.add("image/%")

            val videoSub = mutableListOf<String>()
            addVideoFallbackPredicate(videoSub, args)
            combinedParts.add(videoSub.single())
            clauses.add("(${combinedParts.joinToString(" OR ")})")
        }
    }

    clauses.add("${MediaStore.Files.FileColumns.SIZE} > 0")
    if (sdkInt >= android.os.Build.VERSION_CODES.Q) {
        clauses.add("${MediaStore.MediaColumns.IS_PENDING} = 0")
    }
    if (sdkInt >= android.os.Build.VERSION_CODES.R) {
        clauses.add("${MediaStore.MediaColumns.IS_TRASHED} = 0")
    }

    if (filter == MediaFilter.RECENTLY_ADDED) {
        val thresholdSec = ((nowMillis - TimeUnit.DAYS.toMillis(14)).coerceAtLeast(0L)) / 1000L
        clauses.add("${MediaStore.Files.FileColumns.DATE_ADDED} >= ?")
        args.add(thresholdSec.toString())
    }

    val cleanSearch = searchQuery.trim()
    val positiveIds = contentMatchIds.filter { it >= 0L }
    if (matchIdsOnly) {
        if (positiveIds.isNotEmpty() && positiveIds.size <= MAX_SQL_IN_IDS) {
            val placeholders = positiveIds.joinToString(",") { "?" }
            clauses.add("${MediaStore.Files.FileColumns._ID} IN ($placeholders)")
            positiveIds.forEach { args.add(it.toString()) }
        } else {
            clauses.add("1 = 0")
        }
    } else if (cleanSearch.isNotEmpty()) {
        val textClause = "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? OR " +
            "${MediaStore.MediaColumns.BUCKET_DISPLAY_NAME} LIKE ? OR " +
            "${MediaStore.Files.FileColumns.MIME_TYPE} LIKE ?"
        val likeArg = "%$cleanSearch%"
        args.add(likeArg)
        args.add(likeArg)
        args.add(likeArg)
        if (positiveIds.isNotEmpty() && positiveIds.size <= MAX_SQL_IN_IDS) {
            val placeholders = positiveIds.joinToString(",") { "?" }
            clauses.add("($textClause OR ${MediaStore.Files.FileColumns._ID} IN ($placeholders))")
            positiveIds.forEach { args.add(it.toString()) }
        } else {
            clauses.add("($textClause)")
        }
    }

    val nameCol = MediaStore.Files.FileColumns.DISPLAY_NAME
    val idCol = MediaStore.Files.FileColumns._ID
    val orderSql = when (sortOrder) {
        MediaSortOrder.DATE_DESC -> "${MediaStore.Files.FileColumns.DATE_ADDED} DESC, $idCol DESC"
        MediaSortOrder.DATE_ASC -> "${MediaStore.Files.FileColumns.DATE_ADDED} ASC, $idCol ASC"
        MediaSortOrder.NAME_ASC -> "$nameCol COLLATE NOCASE ASC, $idCol ASC"
        MediaSortOrder.NAME_DESC -> "$nameCol COLLATE NOCASE DESC, $idCol DESC"
        MediaSortOrder.SIZE_DESC -> "${MediaStore.Files.FileColumns.SIZE} DESC, $idCol DESC"
        MediaSortOrder.SIZE_ASC -> "${MediaStore.Files.FileColumns.SIZE} ASC, $idCol ASC"
    }

    return MediaStoreQuerySpec(
        selection = clauses.joinToString(" AND "),
        selectionArgs = args.toTypedArray(),
        sortOrder = orderSql
    )
}

internal fun buildApi30WindowArgs(spec: MediaStoreQuerySpec, limit: Int, offset: Int): Bundle = Bundle().apply {
    putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, spec.selection)
    putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, spec.selectionArgs)
    putString(android.content.ContentResolver.QUERY_ARG_SQL_SORT_ORDER, spec.sortOrder)
    putInt(android.content.ContentResolver.QUERY_ARG_LIMIT, limit.coerceAtLeast(1))
    putInt(android.content.ContentResolver.QUERY_ARG_OFFSET, offset.coerceAtLeast(0))
}

internal const val MAX_SQL_IN_IDS = 400
