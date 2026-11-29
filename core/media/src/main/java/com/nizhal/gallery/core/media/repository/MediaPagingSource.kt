package com.nizhal.gallery.core.media.repository

import android.os.Bundle
import android.provider.MediaStore
import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.nizhal.gallery.core.common.MediaSortOrder
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.media.model.MediaItem
import java.util.concurrent.TimeUnit

internal data class MediaWindowPage(
    val items: List<MediaItem>,
    val nextOffset: Int?
)

internal class MediaWindowPagingSource(
    private val loader: suspend (offset: Int, loadSize: Int) -> MediaWindowPage
) : PagingSource<Int, MediaItem>() {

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

internal class ListWindowPagingSource(
    private val items: List<MediaItem>
) : PagingSource<Int, MediaItem>() {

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

internal data class MediaStoreQuerySpec(
    val selection: String,
    val selectionArgs: Array<String>,
    val sortOrder: String
)

internal fun buildMediaStoreQuerySpec(
    filter: MediaFilter,
    sortOrder: MediaSortOrder,
    searchQuery: String,
    sdkInt: Int,
    nowMillis: Long = System.currentTimeMillis()
): MediaStoreQuerySpec {
    val clauses = mutableListOf<String>()
    val args = mutableListOf<String>()

    when (filter) {
        MediaFilter.PHOTOS -> {
            clauses.add("${MediaStore.Files.FileColumns.MEDIA_TYPE} = ?")
            args.add(MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString())
        }
        MediaFilter.VIDEOS -> {
            clauses.add("${MediaStore.Files.FileColumns.MEDIA_TYPE} = ?")
            args.add(MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString())
        }
        else -> {
            clauses.add("(${MediaStore.Files.FileColumns.MEDIA_TYPE} = ? OR ${MediaStore.Files.FileColumns.MEDIA_TYPE} = ?)")
            args.add(MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString())
            args.add(MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString())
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
    if (cleanSearch.isNotEmpty()) {
        clauses.add(
            "(${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? OR " +
                "${MediaStore.MediaColumns.BUCKET_DISPLAY_NAME} LIKE ? OR " +
                "${MediaStore.Files.FileColumns.MIME_TYPE} LIKE ?)"
        )
        val likeArg = "%$cleanSearch%"
        args.add(likeArg)
        args.add(likeArg)
        args.add(likeArg)
    }

    val orderSql = when (sortOrder) {
        MediaSortOrder.DATE_DESC -> "${MediaStore.Files.FileColumns.DATE_ADDED} DESC, ${MediaStore.Files.FileColumns._ID} DESC"
        MediaSortOrder.DATE_ASC -> "${MediaStore.Files.FileColumns.DATE_ADDED} ASC, ${MediaStore.Files.FileColumns._ID} ASC"
        MediaSortOrder.NAME_ASC -> "${MediaStore.Files.FileColumns.DISPLAY_NAME} COLLATE NOCASE ASC, ${MediaStore.Files.FileColumns._ID} ASC"
        MediaSortOrder.NAME_DESC -> "${MediaStore.Files.FileColumns.DISPLAY_NAME} COLLATE NOCASE DESC, ${MediaStore.Files.FileColumns._ID} DESC"
        MediaSortOrder.SIZE_DESC -> "${MediaStore.Files.FileColumns.SIZE} DESC, ${MediaStore.Files.FileColumns._ID} DESC"
        MediaSortOrder.SIZE_ASC -> "${MediaStore.Files.FileColumns.SIZE} ASC, ${MediaStore.Files.FileColumns._ID} ASC"
    }

    return MediaStoreQuerySpec(
        selection = clauses.joinToString(" AND "),
        selectionArgs = args.toTypedArray(),
        sortOrder = orderSql
    )
}

internal fun buildApi30WindowArgs(
    spec: MediaStoreQuerySpec,
    limit: Int,
    offset: Int
): Bundle = Bundle().apply {
    putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, spec.selection)
    putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, spec.selectionArgs)
    putString(android.content.ContentResolver.QUERY_ARG_SQL_SORT_ORDER, spec.sortOrder)
    putInt(android.content.ContentResolver.QUERY_ARG_LIMIT, limit.coerceAtLeast(1))
    putInt(android.content.ContentResolver.QUERY_ARG_OFFSET, offset.coerceAtLeast(0))
}
