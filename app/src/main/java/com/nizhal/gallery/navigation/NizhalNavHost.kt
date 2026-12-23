package com.nizhal.gallery.navigation

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.nizhal.gallery.MainScreen
import com.nizhal.gallery.core.datastore.UserPreferences
import com.nizhal.gallery.feature.about.AboutScreen
import com.nizhal.gallery.feature.albums.AlbumDetailScreen
import com.nizhal.gallery.feature.albums.TrashScreen
import com.nizhal.gallery.feature.albums.external.ExternalDriveScreen
import com.nizhal.gallery.feature.albums.smart.DuplicatesScreen
import com.nizhal.gallery.feature.albums.smart.PeopleScreen
import com.nizhal.gallery.feature.albums.smart.SmartReviewScreen
import com.nizhal.gallery.feature.deviceinfo.DeviceInfoScreen
import com.nizhal.gallery.feature.editor.PhotoEditorScreen
import com.nizhal.gallery.feature.metadata.MediaInfoScreen
import com.nizhal.gallery.feature.privacy.AppLockScreen
import com.nizhal.gallery.feature.privacy.VaultScreen
import com.nizhal.gallery.feature.settings.AppearanceScreen
import com.nizhal.gallery.feature.settings.MlModelsScreen
import com.nizhal.gallery.feature.settings.OcrLanguagesScreen
import com.nizhal.gallery.feature.settings.SmartFeaturesScreen
import com.nizhal.gallery.feature.viewer.MediaViewerScreen

@Composable
fun NizhalNavHost(
    navController: NavHostController,
    hasStoragePermission: Boolean,
    isLimitedMediaAccess: Boolean,
    onRequestPermission: () -> Unit,
    userPreferences: UserPreferences,
    pendingWidgetMediaId: Long = -1L,
    onConsumeWidgetMediaId: () -> Unit = {},
    onToggleBottomBar: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    LaunchedEffect(pendingWidgetMediaId) {
        if (pendingWidgetMediaId > 0L) {
            navController.navigate(Screen.MediaViewer.createRoute(pendingWidgetMediaId)) {
                launchSingleTop = true
            }
            onConsumeWidgetMediaId()
        }
    }
    val reduceAnimations = userPreferences.reduceAnimations
    val enterDuration = if (reduceAnimations) 80 else 200
    val fadeDuration = if (reduceAnimations) 80 else 160

    NavHost(
        navController = navController,
        startDestination = Screen.Main.route,
        modifier = modifier,
        enterTransition = {
            if (reduceAnimations) {
                fadeIn(tween(fadeDuration))
            } else {
                fadeIn(tween(fadeDuration)) +
                    slideInHorizontally(tween(enterDuration, easing = FastOutSlowInEasing)) { it / 10 }
            }
        },
        exitTransition = {
            if (reduceAnimations) {
                fadeOut(tween(fadeDuration))
            } else {
                fadeOut(tween(fadeDuration)) +
                    slideOutHorizontally(tween(enterDuration, easing = FastOutSlowInEasing)) { -it / 16 }
            }
        },
        popEnterTransition = {
            if (reduceAnimations) {
                fadeIn(tween(fadeDuration))
            } else {
                fadeIn(tween(fadeDuration)) +
                    slideInHorizontally(tween(enterDuration, easing = FastOutSlowInEasing)) { -it / 16 }
            }
        },
        popExitTransition = {
            if (reduceAnimations) {
                fadeOut(tween(fadeDuration))
            } else {
                fadeOut(tween(fadeDuration)) +
                    slideOutHorizontally(tween(enterDuration, easing = FastOutSlowInEasing)) { it / 8 }
            }
        },
        predictivePopEnterTransition = {
            fadeIn(tween(fadeDuration, easing = LinearEasing))
        },
        predictivePopExitTransition = { swipeEdge ->
            if (reduceAnimations) {
                fadeOut(tween(fadeDuration, easing = LinearEasing))
            } else {
                slideOutHorizontally(tween(enterDuration, easing = LinearEasing)) { width ->
                    if (swipeEdge == 1) -width / 4 else width / 4
                } + scaleOut(
                    animationSpec = tween(enterDuration, easing = LinearEasing),
                    targetScale = 0.92f
                ) + fadeOut(tween(fadeDuration, easing = LinearEasing))
            }
        }
    ) {
        composable(route = Screen.Main.route) {
            MainScreen(
                hasStoragePermission = hasStoragePermission,
                isLimitedMediaAccess = isLimitedMediaAccess,
                userPreferences = userPreferences,
                onRequestPermission = onRequestPermission,
                onNavigateToMediaViewer = { mediaId ->
                    navController.navigate(Screen.MediaViewer.createRoute(mediaId))
                },
                onNavigateToAlbumDetail = { albumId, albumName ->
                    navController.navigate(Screen.AlbumDetail.createRoute(albumId, albumName))
                },
                onNavigateToAppearance = {
                    navController.navigate(Screen.Appearance.route)
                },
                onNavigateToOcrLanguages = {
                    navController.navigate(Screen.OcrLanguages.route)
                },
                onNavigateToSmartFeatures = {
                    navController.navigate(Screen.SmartFeatures.route)
                },
                onNavigateToMlModels = {
                    navController.navigate(Screen.MlModels.route)
                },
                onNavigateToPeople = {
                    navController.navigate(Screen.People.route)
                },
                onNavigateToDuplicates = {
                    navController.navigate(Screen.Duplicates.route)
                },
                onNavigateToSmartReview = {
                    navController.navigate(Screen.SmartReview.route)
                },
                onNavigateToTrash = {
                    navController.navigate(Screen.Trash.route)
                },
                onNavigateToExternalDrive = {
                    navController.navigate(Screen.ExternalDrive.route)
                },
                onNavigateToAbout = {
                    navController.navigate(Screen.About.route)
                },
                onNavigateToDeviceInfo = {
                    navController.navigate(Screen.DeviceInfo.route)
                },
                onNavigateToVault = {
                    navController.navigate(Screen.Vault.route)
                },
                onToggleBottomBar = onToggleBottomBar
            )
        }

        composable(
            route = Screen.MediaViewer.route,
            arguments = listOf(
                navArgument(Screen.MediaViewer.ARG_MEDIA_ID) { type = NavType.LongType }
            ),
            enterTransition = {
                if (reduceAnimations) {
                    fadeIn(tween(80))
                } else {
                    fadeIn(tween(180)) + scaleIn(
                        animationSpec = tween(180, easing = FastOutSlowInEasing),
                        initialScale = 0.96f
                    )
                }
            },
            exitTransition = {
                fadeOut(tween(140))
            },
            popEnterTransition = {
                fadeIn(tween(160))
            },
            popExitTransition = {
                if (reduceAnimations) {
                    fadeOut(tween(80))
                } else {
                    fadeOut(tween(160)) + scaleOut(
                        animationSpec = tween(160, easing = FastOutSlowInEasing),
                        targetScale = 0.96f
                    )
                }
            }
        ) { backStackEntry ->
            val mediaId = backStackEntry.arguments?.getLong(Screen.MediaViewer.ARG_MEDIA_ID) ?: 0L
            MediaViewerScreen(
                mediaId = mediaId,
                onBack = { navController.popBackStack() },
                onEdit = { uri -> navController.navigate(Screen.PhotoEditor.createRoute(uri)) },
                onInfo = { id -> navController.navigate(Screen.MediaInfo.createRoute(id)) },
                onManageOcrLanguages = { navController.navigate(Screen.OcrLanguages.route) }
            )
        }

        composable(
            route = Screen.PhotoEditor.route,
            arguments = listOf(
                navArgument(Screen.PhotoEditor.ARG_MEDIA_URI) { type = NavType.StringType }
            )
        ) { backStackEntry ->
            val encodedUri =
                backStackEntry.arguments?.getString(Screen.PhotoEditor.ARG_MEDIA_URI).orEmpty()
            val mediaUri = Screen.PhotoEditor.decodeUri(encodedUri)
            PhotoEditorScreen(
                mediaUri = mediaUri,
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.AlbumDetail.route,
            arguments = listOf(
                navArgument(Screen.AlbumDetail.ARG_ALBUM_ID) { type = NavType.StringType },
                navArgument(Screen.AlbumDetail.ARG_ALBUM_NAME) { type = NavType.StringType }
            )
        ) { backStackEntry ->
            val albumId = Screen.AlbumDetail.decode(
                backStackEntry.arguments?.getString(Screen.AlbumDetail.ARG_ALBUM_ID).orEmpty()
            )
            val albumName = Screen.AlbumDetail.decode(
                backStackEntry.arguments?.getString(Screen.AlbumDetail.ARG_ALBUM_NAME).orEmpty()
            )
            AlbumDetailScreen(
                albumId = albumId,
                albumName = albumName,
                onBack = { navController.popBackStack() },
                onOpenMedia = { id -> navController.navigate(Screen.MediaViewer.createRoute(id)) }
            )
        }

        composable(
            route = Screen.MediaInfo.route,
            arguments = listOf(
                navArgument(Screen.MediaInfo.ARG_MEDIA_ID) { type = NavType.LongType }
            )
        ) { backStackEntry ->
            val mediaId = backStackEntry.arguments?.getLong(Screen.MediaInfo.ARG_MEDIA_ID) ?: 0L
            MediaInfoScreen(
                mediaId = mediaId,
                onBack = { navController.popBackStack() }
            )
        }

        composable(route = Screen.Appearance.route) {
            AppearanceScreen(onBack = { navController.popBackStack() })
        }

        composable(route = Screen.OcrLanguages.route) {
            OcrLanguagesScreen(onBack = { navController.popBackStack() })
        }

        composable(route = Screen.SmartFeatures.route) {
            SmartFeaturesScreen(
                onBack = { navController.popBackStack() },
                onNavigateToMlModels = { navController.navigate(Screen.MlModels.route) },
                onNavigateToPeople = { navController.navigate(Screen.People.route) },
                onNavigateToDuplicates = { navController.navigate(Screen.Duplicates.route) },
                onNavigateToSmartReview = { navController.navigate(Screen.SmartReview.route) }
            )
        }

        composable(route = Screen.MlModels.route) {
            MlModelsScreen(onBack = { navController.popBackStack() })
        }

        composable(route = Screen.People.route) {
            PeopleScreen(
                onBack = { navController.popBackStack() },
                onOpenMedia = { mediaId ->
                    navController.navigate(Screen.MediaViewer.createRoute(mediaId))
                },
                onManageModels = { navController.navigate(Screen.MlModels.route) }
            )
        }

        composable(route = Screen.Duplicates.route) {
            DuplicatesScreen(
                onBack = { navController.popBackStack() },
                onOpenMedia = { mediaId ->
                    navController.navigate(Screen.MediaViewer.createRoute(mediaId))
                },
                onManageModels = { navController.navigate(Screen.MlModels.route) }
            )
        }

        composable(route = Screen.SmartReview.route) {
            SmartReviewScreen(
                onBack = { navController.popBackStack() },
                onOpenMedia = { mediaId ->
                    navController.navigate(Screen.MediaViewer.createRoute(mediaId))
                },
                onManageModels = { navController.navigate(Screen.MlModels.route) }
            )
        }

        composable(route = Screen.About.route) {
            AboutScreen(
                onBack = { navController.popBackStack() },
                onNavigateToDeviceInfo = { navController.navigate(Screen.DeviceInfo.route) }
            )
        }

        composable(route = Screen.DeviceInfo.route) {
            DeviceInfoScreen(onBack = { navController.popBackStack() })
        }

        composable(route = Screen.AppLock.route) {
            AppLockScreen(
                onUnlocked = { navController.popBackStack() },
                onBack = { navController.popBackStack() }
            )
        }

        composable(route = Screen.Trash.route) {
            TrashScreen(onBack = { navController.popBackStack() })
        }

        composable(route = Screen.ExternalDrive.route) {
            ExternalDriveScreen(onBack = { navController.popBackStack() })
        }

        composable(route = Screen.Vault.route) {
            VaultScreen(onBack = { navController.popBackStack() })
        }
    }
}
