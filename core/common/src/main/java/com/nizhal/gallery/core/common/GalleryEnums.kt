package com.nizhal.gallery.core.common

enum class MediaFilterType {
    ALL,
    PHOTOS,
    VIDEOS,
    FAVORITES,
    RECENTLY_ADDED,
    RECENTLY_VIEWED,
    PINNED
}

enum class MediaSortOrder {
    DATE_DESC,
    DATE_ASC,
    NAME_ASC,
    NAME_DESC,
    SIZE_DESC,
    SIZE_ASC
}

enum class AlbumSortOrder {
    NAME_ASC,
    NAME_DESC,
    COUNT_DESC,
    DATE_DESC
}

enum class TimelineGrouping {
    DAY,
    MONTH,
    YEAR
}

enum class LayoutType {
    GRID,
    LIST
}

enum class ThumbnailSize(val dpSize: Int) {
    SMALL(88),
    MEDIUM(120),
    LARGE(160)
}

enum class DateFormatOption(val pattern: String) {
    SYSTEM("MMM dd, yyyy"),
    ISO("yyyy-MM-dd"),
    US("MM/dd/yyyy"),
    EU("dd/MM/yyyy"),
    READABLE("dd MMM yyyy")
}

enum class TimeFormatOption {
    SYSTEM,
    TWELVE_HOUR,
    TWENTY_FOUR_HOUR
}

enum class SubtitleBackground {
    TRANSPARENT,
    BLACK,
    WHITE
}

enum class VideoAspectMode {
    FIT,
    FILL,
    CROP,
    RATIO_16_9,
    RATIO_4_3,
    RATIO_1_1,
    ORIGINAL;

    fun next(): VideoAspectMode {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}
