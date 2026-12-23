package com.nizhal.gallery

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nizhal.gallery.core.datastore.UserPreferences
import com.nizhal.gallery.core.ui.R as UiR
import com.nizhal.gallery.feature.albums.AlbumsScreen
import com.nizhal.gallery.feature.albums.smart.SmartHubScreen
import com.nizhal.gallery.feature.home.HomeScreen
import com.nizhal.gallery.feature.privacy.VaultScreen
import com.nizhal.gallery.feature.settings.SettingsScreen
import com.nizhal.gallery.navigation.NizhalBottomNavigation
import com.nizhal.gallery.navigation.NizhalNavigationRail
import com.nizhal.gallery.navigation.Screen
import com.nizhal.gallery.navigation.buildNavItems

@Composable
fun MainScreen(
    hasStoragePermission: Boolean,
    isLimitedMediaAccess: Boolean,
    userPreferences: UserPreferences,
    onRequestPermission: () -> Unit,
    onNavigateToMediaViewer: (Long) -> Unit,
    onNavigateToAlbumDetail: (String, String) -> Unit,
    onNavigateToAppearance: () -> Unit,
    onNavigateToOcrLanguages: () -> Unit,
    onNavigateToSmartFeatures: () -> Unit,
    onNavigateToMlModels: () -> Unit,
    onNavigateToPeople: () -> Unit,
    onNavigateToDuplicates: () -> Unit,
    onNavigateToSmartReview: () -> Unit,
    onNavigateToTrash: () -> Unit,
    onNavigateToExternalDrive: () -> Unit,
    onNavigateToAbout: () -> Unit,
    onNavigateToDeviceInfo: () -> Unit,
    onNavigateToVault: () -> Unit,
    onToggleBottomBar: (Boolean) -> Unit = {}
) {
    val navItems = remember(
        userPreferences.bottomNavOrder,
        userPreferences.showVaultTab,
        userPreferences.showSmartTab
    ) {
        buildNavItems(
            order = userPreferences.bottomNavOrder,
            showVaultTab = userPreferences.showVaultTab,
            showSmartTab = userPreferences.showSmartTab
        )
    }
    var currentTab by rememberSaveable { mutableStateOf(Screen.Photos.route) }
    val effectiveTab = if (navItems.any { it.route == currentTab }) currentTab else Screen.Photos.route

    BackHandler(enabled = effectiveTab != Screen.Photos.route) {
        currentTab = Screen.Photos.route
    }

    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val useNavigationRail = screenWidthDp >= 600

    Scaffold(
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (!useNavigationRail && userPreferences.showBottomBar) {
                NizhalBottomNavigation(
                    items = navItems,
                    currentRoute = effectiveTab,
                    onItemSelected = { item -> currentTab = item.route }
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (useNavigationRail && userPreferences.showBottomBar) {
                NizhalNavigationRail(
                    items = navItems,
                    currentRoute = effectiveTab,
                    onItemSelected = { item -> currentTab = item.route }
                )
            }

            Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                AnimatedContent(
                    targetState = effectiveTab,
                    transitionSpec = {
                        if (userPreferences.reduceAnimations) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                            fadeIn(tween(140)) togetherWith fadeOut(tween(110))
                        }
                    },
                    label = "TabContent"
                ) { route ->
                    when (route) {
                        Screen.Photos.route -> HomeScreen(
                            hasStoragePermission = hasStoragePermission,
                            isLimitedMediaAccess = isLimitedMediaAccess,
                            onRequestPermission = onRequestPermission,
                            onOpenMedia = onNavigateToMediaViewer,
                            onNavigateToMlModels = onNavigateToMlModels
                        )

                        Screen.Albums.route -> AlbumsScreen(
                            onOpenAlbum = onNavigateToAlbumDetail,
                            onNavigateToPeople = onNavigateToPeople,
                            onNavigateToDuplicates = onNavigateToDuplicates,
                            onNavigateToSmartReview = onNavigateToSmartReview,
                            onNavigateToSmartFeatures = onNavigateToSmartFeatures,
                            onNavigateToTrash = onNavigateToTrash,
                            onNavigateToExternalDrive = onNavigateToExternalDrive
                        )

                        Screen.SmartTab.route -> SmartHubScreen(
                            onOpenMedia = onNavigateToMediaViewer,
                            onNavigateToPeople = onNavigateToPeople,
                            onNavigateToDuplicates = onNavigateToDuplicates,
                            onNavigateToSmartReview = onNavigateToSmartReview,
                            onNavigateToSmartFeatures = onNavigateToSmartFeatures,
                            onNavigateToMlModels = onNavigateToMlModels
                        )

                        Screen.VaultTab.route -> VaultScreen(
                            onBack = { currentTab = Screen.Photos.route },
                            showNavigateBack = false
                        )

                        Screen.Settings.route -> SettingsScreen(
                            onNavigateToAppearance = onNavigateToAppearance,
                            onNavigateToVault = onNavigateToVault,
                            onNavigateToAbout = onNavigateToAbout,
                            onNavigateToDeviceInfo = onNavigateToDeviceInfo,
                            onNavigateToOcrLanguages = onNavigateToOcrLanguages,
                            onNavigateToSmartFeatures = onNavigateToSmartFeatures,
                            onNavigateToMlModels = onNavigateToMlModels
                        )
                    }
                }

                if (!userPreferences.showBottomBar) {
                    SmallFloatingActionButton(
                        onClick = { onToggleBottomBar(true) },
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowUp,
                                contentDescription = stringResource(UiR.string.unhide_bottom_bar),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(UiR.string.unhide_bottom_bar),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }
        }
    }
}
