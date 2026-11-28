package com.nizhal.gallery.navigation

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoAlbum
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhotoAlbum
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nizhal.gallery.core.datastore.BottomNavTab
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors

data class BottomNavItem(
    val tab: BottomNavTab,
    @StringRes val labelRes: Int,
    val route: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

private val navRegistry = mapOf(
    BottomNavTab.PHOTOS to BottomNavItem(
        tab = BottomNavTab.PHOTOS,
        labelRes = R.string.nav_photos,
        route = Screen.Photos.route,
        selectedIcon = Icons.Filled.Home,
        unselectedIcon = Icons.Outlined.Home
    ),
    BottomNavTab.ALBUMS to BottomNavItem(
        tab = BottomNavTab.ALBUMS,
        labelRes = R.string.nav_albums,
        route = Screen.Albums.route,
        selectedIcon = Icons.Filled.PhotoAlbum,
        unselectedIcon = Icons.Outlined.PhotoAlbum
    ),
    BottomNavTab.VAULT to BottomNavItem(
        tab = BottomNavTab.VAULT,
        labelRes = R.string.nav_vault,
        route = Screen.VaultTab.route,
        selectedIcon = Icons.Filled.Lock,
        unselectedIcon = Icons.Outlined.Lock
    ),
    BottomNavTab.FILES to BottomNavItem(
        tab = BottomNavTab.FILES,
        labelRes = R.string.nav_manage,
        route = Screen.FileManager.route,
        selectedIcon = Icons.Filled.Folder,
        unselectedIcon = Icons.Outlined.Folder
    ),
    BottomNavTab.SETTINGS to BottomNavItem(
        tab = BottomNavTab.SETTINGS,
        labelRes = R.string.nav_settings,
        route = Screen.Settings.route,
        selectedIcon = Icons.Filled.Settings,
        unselectedIcon = Icons.Outlined.Settings
    )
)

fun buildNavItems(
    order: List<BottomNavTab>,
    showManageTab: Boolean,
    showVaultTab: Boolean = true
): List<BottomNavItem> {
    return order.filter { tab ->
        (showManageTab || tab != BottomNavTab.FILES) &&
            (showVaultTab || tab != BottomNavTab.VAULT)
    }.mapNotNull { navRegistry[it] }
}

@Composable
fun NizhalBottomNavigation(
    items: List<BottomNavItem>,
    currentRoute: String?,
    onItemSelected: (BottomNavItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = LocalNizhalColors.current
    val containerColor = if (extended.isAmoled) Color.Black else MaterialTheme.colorScheme.surfaceContainer

    NavigationBar(
        modifier = modifier,
        containerColor = containerColor,
        tonalElevation = if (extended.isAmoled) 0.dp else 3.dp,
    ) {
        items.forEach { item ->
            val selected = currentRoute == item.route
            val label = stringResource(item.labelRes)

            val scale by animateFloatAsState(
                targetValue = if (selected && !extended.reduceAnimations) 1.08f else 1.0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessLow,
                ),
                label = "navIconScale",
            )

            val iconTint by animateColorAsState(
                targetValue = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                label = "navIconTint",
            )

            NavigationBarItem(
                selected = selected,
                onClick = { onItemSelected(item) },
                icon = {
                    Icon(
                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                        contentDescription = label,
                        tint = iconTint,
                        modifier = Modifier
                            .size(24.dp)
                            .scale(scale),
                    )
                },
                label = {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                ),
            )
        }
    }
}

@Composable
fun NizhalNavigationRail(
    items: List<BottomNavItem>,
    currentRoute: String?,
    onItemSelected: (BottomNavItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val extended = LocalNizhalColors.current
    NavigationRail(
        modifier = modifier,
        containerColor = if (extended.isAmoled) Color.Black else MaterialTheme.colorScheme.surfaceContainer
    ) {
        items.forEach { item ->
            val selected = currentRoute == item.route
            val label = stringResource(item.labelRes)
            NavigationRailItem(
                selected = selected,
                onClick = { onItemSelected(item) },
                icon = {
                    Icon(
                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                        contentDescription = label
                    )
                },
                label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer
                )
            )
        }
    }
}
