package com.nizhal.gallery

import com.nizhal.gallery.core.datastore.BottomNavTab
import com.nizhal.gallery.navigation.Screen
import com.nizhal.gallery.navigation.buildNavItems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationTest {

    @Test
    fun `route creation and decoding preserve special characters`() {
        val uri = "content://media/external/images/media/123?param=a&b=c%20+100%"
        val encodedRoute = Screen.PhotoEditor.createRoute(uri)
        val arg = encodedRoute.removePrefix("photo_editor/")
        assertEquals(uri, Screen.PhotoEditor.decodeUri(arg))

        val albumRoute = Screen.AlbumDetail.createRoute("bucket_99", "Camera & Trips 100%")
        val parts = albumRoute.removePrefix("album_detail/").split("/")
        assertEquals("bucket_99", Screen.AlbumDetail.decode(parts[0]))
        assertEquals("Camera & Trips 100%", Screen.AlbumDetail.decode(parts[1]))
    }

    @Test
    fun `buildNavItems respects custom order and manage tab visibility`() {
        val ordered = listOf(
            BottomNavTab.SETTINGS,
            BottomNavTab.PHOTOS,
            BottomNavTab.VAULT,
            BottomNavTab.FILES,
            BottomNavTab.ALBUMS
        )
        val allVisible = buildNavItems(ordered, showManageTab = true, showVaultTab = true)
        assertEquals(5, allVisible.size)
        assertEquals(Screen.Settings.route, allVisible.first().route)
        assertTrue(allVisible.any { it.tab == BottomNavTab.VAULT })

        val hiddenManageAndVault = buildNavItems(ordered, showManageTab = false, showVaultTab = false)
        assertEquals(3, hiddenManageAndVault.size)
        assertFalse(hiddenManageAndVault.any { it.tab == BottomNavTab.FILES })
        assertFalse(hiddenManageAndVault.any { it.tab == BottomNavTab.VAULT })
    }
}
