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
    fun `buildNavItems respects custom order and tab visibility`() {
        val ordered = listOf(
            BottomNavTab.SETTINGS,
            BottomNavTab.PHOTOS,
            BottomNavTab.SMART,
            BottomNavTab.VAULT,
            BottomNavTab.ALBUMS
        )
        val allVisible = buildNavItems(ordered, showVaultTab = true, showSmartTab = true)
        assertEquals(5, allVisible.size)
        assertEquals(Screen.Settings.route, allVisible.first().route)
        assertTrue(allVisible.any { it.tab == BottomNavTab.SMART })
        assertTrue(allVisible.any { it.tab == BottomNavTab.VAULT })

        val hiddenVaultSmart = buildNavItems(
            ordered,
            showVaultTab = false,
            showSmartTab = false
        )
        assertEquals(3, hiddenVaultSmart.size)
        assertFalse(hiddenVaultSmart.any { it.tab == BottomNavTab.VAULT })
        assertFalse(hiddenVaultSmart.any { it.tab == BottomNavTab.SMART })

        // Existing saved order with legacy FILES and missing SMART migrates cleanly before SETTINGS
        val migrated = BottomNavTab.parseOrder("PHOTOS,ALBUMS,VAULT,FILES,SETTINGS")
        assertTrue(BottomNavTab.SMART in migrated)
        assertEquals(5, migrated.size)
        assertEquals(BottomNavTab.SETTINGS, migrated.last())
    }
}
