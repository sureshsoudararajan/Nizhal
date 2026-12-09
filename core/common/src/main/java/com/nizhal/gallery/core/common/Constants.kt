package com.nizhal.gallery.core.common

object Constants {

    // Grid
    const val DEFAULT_GRID_COLUMNS = 3
    const val MIN_GRID_COLUMNS = 2
    const val MAX_GRID_COLUMNS = 6

    // Thumbnail sizes (dp)
    const val THUMBNAIL_SIZE_SMALL = 80
    const val THUMBNAIL_SIZE_MEDIUM = 120
    const val THUMBNAIL_SIZE_LARGE = 160

    // Thumbnail quality
    const val THUMBNAIL_QUALITY_LOW = 512
    const val THUMBNAIL_QUALITY_MEDIUM = 768
    const val THUMBNAIL_QUALITY_HIGH = 1024

    // Sort orders
    const val SORT_DATE_DESC = 0
    const val SORT_DATE_ASC = 1
    const val SORT_NAME_ASC = 2
    const val SORT_NAME_DESC = 3
    const val SORT_SIZE_ASC = 4
    const val SORT_SIZE_DESC = 5

    // Date formats
    const val DATE_FORMAT_DEFAULT = "MMM dd, yyyy"
    const val DATE_FORMAT_SHORT = "MM/dd/yy"
    const val DATE_FORMAT_ISO = "yyyy-MM-dd"
    const val DATE_FORMAT_FULL = "EEEE, MMMM dd, yyyy"

    // Time formats
    const val TIME_FORMAT_12H = "hh:mm a"
    const val TIME_FORMAT_24H = "HH:mm"

    // Media types
    const val MEDIA_TYPE_ALL = 0
    const val MEDIA_TYPE_IMAGES = 1
    const val MEDIA_TYPE_VIDEOS = 2

    // Layout types
    const val LAYOUT_GRID = 0
    const val LAYOUT_LIST = 1
    const val LAYOUT_STAGGERED = 2

    // Pagination
    const val PAGE_SIZE = 100
    const val INITIAL_LOAD_SIZE = 200

    // Recently viewed
    const val MAX_RECENTLY_VIEWED = 50

    // Vault directory
    const val VAULT_DIR = ".nizhal_vault"

    // Preferences
    const val PREFERENCES_NAME = "nizhal_preferences"

    // Supported mime types
    val SUPPORTED_IMAGE_MIME_TYPES = setOf(
        "image/jpeg",
        "image/png",
        "image/gif",
        "image/webp",
        "image/bmp",
        "image/heif",
        "image/heic",
        "image/avif",
        "image/x-adobe-dng",
        "image/svg+xml"
    )

    val SUPPORTED_VIDEO_MIME_TYPES = setOf(
        "video/mp4",
        "video/m4v",
        "video/3gpp",
        "video/3gpp2",
        "video/avi",
        "video/msvideo",
        "video/x-msvideo",
        "video/mkv",
        "video/x-matroska",
        "video/webm",
        "video/quicktime",
        "video/mp2t",
        "video/x-flv",
        "video/x-ms-wmv",
        "video/x-ms-asf",
        "video/mpeg",
        "video/ogg"
    )

    val VIDEO_CONTAINER_MIME_ALIASES = setOf(
        "application/x-matroska",
        "application/matroska",
        "application/mp4",
        "application/ogg"
    )

    val SUPPORTED_VIDEO_EXTENSIONS = setOf(
        "mkv",
        "mk3d",
        "mp4",
        "m4v",
        "webm",
        "avi",
        "mov",
        "3gp",
        "3gpp",
        "3g2",
        "ts",
        "m2ts",
        "mts",
        "flv",
        "wmv",
        "asf",
        "mpg",
        "mpeg",
        "vob",
        "ogv",
        "divx"
    )

    val NON_VIDEO_EXTENSIONS = setOf(
        "mka",
        "mp3",
        "aac",
        "flac",
        "wav",
        "ogg",
        "oga",
        "opus",
        "m4a",
        "wma"
    )

    val SUPPORTED_IMAGE_EXTENSIONS = setOf(
        "jpg",
        "jpeg",
        "png",
        "gif",
        "webp",
        "bmp",
        "heif",
        "heic",
        "avif",
        "dng",
        "svg"
    )
}
