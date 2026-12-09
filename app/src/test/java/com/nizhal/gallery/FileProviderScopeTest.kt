package com.nizhal.gallery

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.common.ShareFileHelper
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FileProviderScopeTest {

    @Test
    fun `file_paths xml restricts FileProvider strictly to cache share folder and rejects vault or trash`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val authority = "${context.packageName}.provider"

        val xmlParser = context.resources.getXml(R.xml.file_paths)
        val pathTags = mutableListOf<Pair<String, String>>()
        var eventType = xmlParser.eventType
        while (eventType != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            if (eventType == org.xmlpull.v1.XmlPullParser.START_TAG && xmlParser.name != "paths") {
                val pathAttr = xmlParser.getAttributeValue(null, "path") ?: ""
                pathTags.add(xmlParser.name to pathAttr)
            }
            eventType = xmlParser.next()
        }
        assertEquals(listOf("cache-path" to "share/"), pathTags)

        val forbiddenFiles = listOf(
            File(File(context.filesDir, "nizhal_vault"), "secret.nzl"),
            File(File(context.filesDir, "nizhal_trash"), "trashed.nzlt"),
            File(File(context.cacheDir, "vault_preview"), "preview.jpg"),
            File(context.cacheDir, "root_leak.jpg"),
            File(context.filesDir, "root_files_leak.txt")
        )
        for (forbidden in forbiddenFiles) {
            forbidden.parentFile?.mkdirs()
            forbidden.writeText("sensitive")
            var threw = false
            try {
                FileProvider.getUriForFile(context, authority, forbidden)
            } catch (_: IllegalArgumentException) {
                threw = true
            }
            assertTrue("FileProvider must reject ${forbidden.path}", threw)
        }

        // Direct share helper rejects protected internal URIs and isolates shares inside cache/share/
        val protectedVaultFile = File(File(context.filesDir, "nizhal_vault"), "secret.nzl")
        var blockedDirectVault = false
        try {
            ShareFileHelper.prepareShareUri(context, Uri.fromFile(protectedVaultFile), "secret.jpg")
        } catch (_: IllegalArgumentException) {
            blockedDirectVault = true
        }
        assertTrue(blockedDirectVault)

        val publicSrc = File(context.cacheDir, "source_photo.jpg").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4))
        }
        val shareUri = ShareFileHelper.prepareShareUri(context, Uri.fromFile(publicSrc), "../../escape/photo.jpg")
        assertEquals("content", shareUri.scheme)
        assertEquals(authority, shareUri.authority)
        assertTrue(shareUri.path?.startsWith("/share/") == true)
        assertFalse(shareUri.path?.contains("..") == true)
        val shareFiles = ShareFileHelper.shareDirectory(context).listFiles().orEmpty()
        assertEquals(1, shareFiles.size)
        assertTrue(shareFiles.first().readBytes().contentEquals(byteArrayOf(1, 2, 3, 4)))
    }
}
