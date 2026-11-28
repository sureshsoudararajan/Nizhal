package com.nizhal.gallery.core.security

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.common.resolveSafeChildFile
import com.nizhal.gallery.core.common.sanitizeFileExtension
import com.nizhal.gallery.core.common.sanitizeFileName
import com.nizhal.gallery.core.database.dao.VaultMediaDao
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
class PathSanitizationTest {

    private class MemoryVaultDao : VaultMediaDao {
        private val items = mutableListOf<VaultMediaEntity>()
        private val flow = MutableStateFlow<List<VaultMediaEntity>>(emptyList())
        private var nextId = 1L

        override fun getAllVaultMedia(): Flow<List<VaultMediaEntity>> = flow
        override suspend fun getById(id: Long): VaultMediaEntity? = items.find { it.id == id }
        override suspend fun insert(item: VaultMediaEntity): Long {
            val id = nextId++
            val stored = item.copy(id = id)
            items.add(stored)
            flow.value = items.toList()
            return id
        }
        override suspend fun deleteById(id: Long) {
            items.removeAll { it.id == id }
            flow.value = items.toList()
        }
    }

    private fun testKey(): SecretKey = SecretKeySpec(ByteArray(32) { (it + 55).toByte() }, "AES")

    @Test
    fun `sanitizeFileName and resolveSafeChildFile neutralize traversal slashes null bytes and 300-char names`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val targetDir = File(context.cacheDir, "sanitize_root").apply { mkdirs() }
        val canonicalRoot = targetDir.canonicalPath

        val maliciousInputs = listOf(
            "../../x",
            "..\\..\\x",
            "a/b",
            "../sub/dir/photo\u0000name.jpg",
            "..",
            ".",
            "///",
            "a".repeat(300) + ".jpg",
            "b".repeat(300)
        )

        for (raw in maliciousInputs) {
            val cleaned = sanitizeFileName(raw)
            assertFalse("Cleaned name '$cleaned' must not contain '/'", cleaned.contains('/'))
            assertFalse("Cleaned name '$cleaned' must not contain '\\'", cleaned.contains('\\'))
            assertFalse("Cleaned name '$cleaned' must not contain '..'", cleaned.contains(".."))
            assertFalse("Cleaned name '$cleaned' must not contain NUL", cleaned.contains('\u0000'))
            assertTrue("Length must be <= 120 for $raw", cleaned.length in 1..120)

            val resolved = resolveSafeChildFile(targetDir, raw)
            assertTrue(
                "Resolved canonical path '${resolved.canonicalPath}' escaped '$canonicalRoot'",
                resolved.canonicalPath.startsWith(canonicalRoot + File.separator)
            )
        }

        val longWithExt = sanitizeFileName("c".repeat(300) + ".webp")
        assertTrue(longWithExt.length <= 120)
        assertTrue(longWithExt.endsWith(".webp"))
        assertTrue(sanitizeFileExtension("../../evil\u0000.png", "image/png", false) == "png")
        assertTrue(sanitizeFileExtension("noext", "image/jpeg", false) == "jpeg")
        assertTrue(sanitizeFileExtension("archive.nzl", "video/mp4", true) == "mp4")
    }

    @Test
    fun `vault decryptToPreviewFile stays strictly inside vault_preview for malicious displayNames`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        VaultManager.wipePreviewCaches(context)
        val previewDir = File(context.cacheDir, "vault_preview").apply { mkdirs() }
        val canonicalPreviewRoot = previewDir.canonicalPath

        val plain = ByteArray(1024) { (it % 241).toByte() }
        val src = File(context.cacheDir, "malicious_names_src.jpg").apply { writeBytes(plain) }
        val dao = MemoryVaultDao()
        val vault = VaultManager(context, dao, testKey())

        val trickyNames = listOf(
            "../../x",
            "a/b",
            "prefix\u0000../../escape.png",
            "long_" + "y".repeat(300) + ".jpg"
        )
        for (name in trickyNames) {
            val stored = vault.encryptAndStore(
                sourceUri = Uri.fromFile(src),
                originalMediaId = 100L,
                originalPath = "/sdcard/DCIM/safe.jpg",
                displayName = name,
                mimeType = "image/jpeg",
                sizeBytes = plain.size.toLong(),
                isVideo = false
            ).getOrThrow()

            val previewFile = vault.decryptToPreviewFile(stored).getOrThrow()
            assertTrue(
                "Preview file escaped previewCacheDir: ${previewFile.canonicalPath}",
                previewFile.canonicalPath.startsWith(canonicalPreviewRoot + File.separator)
            )
            assertTrue(previewFile.name.startsWith("${stored.id}."))
            assertTrue(previewFile.name.length <= 24)
            assertArrayEquals(plain, previewFile.readBytes())
            assertFalse(File(context.cacheDir, "x").exists())
            assertFalse(File(previewDir, "a").exists())

            vault.deleteVaultItem(stored.id)
        }
        src.delete()
        VaultManager.wipePreviewCaches(context)
    }
}
