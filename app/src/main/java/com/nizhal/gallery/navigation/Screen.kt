package com.nizhal.gallery.navigation

import java.nio.charset.StandardCharsets
import java.util.Base64

sealed class Screen(val route: String) {

    data object Main : Screen("main")

    // Bottom-nav tabs
    data object Photos : Screen("photos")
    data object Albums : Screen("albums")
    data object SmartTab : Screen("smart_grouping")
    data object VaultTab : Screen("vault_tab")
    data object Settings : Screen("settings")

    data object MediaViewer : Screen("media_viewer/{mediaId}") {
        const val ARG_MEDIA_ID = "mediaId"
        fun createRoute(mediaId: Long): String = "media_viewer/$mediaId"
    }

    data object PhotoEditor : Screen("photo_editor/{mediaUri}") {
        const val ARG_MEDIA_URI = "mediaUri"
        fun createRoute(mediaUri: String): String = "photo_editor/${encodeRouteArg(mediaUri)}"

        fun decodeUri(encoded: String): String = decodeRouteArg(encoded)
    }

    data object AlbumDetail : Screen("album_detail/{albumId}/{albumName}") {
        const val ARG_ALBUM_ID = "albumId"
        const val ARG_ALBUM_NAME = "albumName"
        fun createRoute(albumId: String, albumName: String): String = "album_detail/${encodeRouteArg(albumId)}/${encodeRouteArg(albumName)}"

        fun decode(encoded: String): String = decodeRouteArg(encoded)
    }

    data object MediaInfo : Screen("media_info/{mediaId}") {
        const val ARG_MEDIA_ID = "mediaId"
        fun createRoute(mediaId: Long): String = "media_info/$mediaId"
    }

    data object Trash : Screen("trash")
    data object ExternalDrive : Screen("external_drive")
    data object Appearance : Screen("appearance")
    data object OcrLanguages : Screen("ocr_languages")
    data object SmartFeatures : Screen("smart_features")
    data object MlModels : Screen("ml_models")
    data object People : Screen("smart_people")
    data object Duplicates : Screen("smart_duplicates")
    data object SmartReview : Screen("smart_review")
    data object About : Screen("about")
    data object DeviceInfo : Screen("device_info")
    data object AppLock : Screen("app_lock")
    data object Vault : Screen("vault")
}

private fun encodeRouteArg(raw: String): String =
    Base64.getUrlEncoder().withoutPadding().encodeToString(raw.toByteArray(StandardCharsets.UTF_8))

private fun decodeRouteArg(encoded: String): String = runCatching {
    String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8)
}.getOrElse { encoded }
