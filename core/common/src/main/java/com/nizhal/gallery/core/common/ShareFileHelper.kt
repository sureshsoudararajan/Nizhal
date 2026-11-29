package com.nizhal.gallery.core.common

import android.content.Context
import android.net.Uri
import androidx.annotation.VisibleForTesting
import androidx.core.content.FileProvider
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

/**
 * Isolates outgoing share files strictly inside [Context.getCacheDir]/share and serves them
 * through [FileProvider] under `<cache-path name="share" path="share/"/>`.
 */
object ShareFileHelper {

    const val SHARE_DIR_NAME = "share"
    const val DEFAULT_MAX_SHARE_AGE_MS = 30L * 60L * 1000L

    @Volatile
    private var testUriProvider: ((Context, String, File) -> Uri)? = null

    @VisibleForTesting(otherwise = VisibleForTesting.NONE)
    fun setUriProviderForTesting(provider: ((Context, String, File) -> Uri)?) {
        testUriProvider = provider
    }

    fun shareDirectory(context: Context): File =
        File(context.cacheDir, SHARE_DIR_NAME).apply { mkdirs() }

    fun cleanupShareDir(context: Context, maxAgeMs: Long = DEFAULT_MAX_SHARE_AGE_MS) {
        val dir = File(context.cacheDir, SHARE_DIR_NAME)
        if (!dir.exists()) return
        val cutoff = System.currentTimeMillis() - maxAgeMs.coerceAtLeast(0L)
        dir.listFiles()?.forEach { child ->
            if (maxAgeMs <= 0L || child.lastModified() <= cutoff) {
                runCatching { child.deleteRecursively() }
            }
        }
    }

    fun isProtectedInternalPath(context: Context, uri: Uri): Boolean {
        val path = uri.path ?: return false
        val protectedDirs = listOf(
            File(context.filesDir, "nizhal_vault"),
            File(context.filesDir, "nizhal_trash"),
            File(context.cacheDir, "vault_preview"),
            File(context.cacheDir, "vault_thumb")
        )
        if ("file".equals(uri.scheme, ignoreCase = true)) {
            val canonical = runCatching { File(path).canonicalPath }.getOrNull() ?: return true
            return protectedDirs.any { dir ->
                val prefix = runCatching { dir.canonicalPath }.getOrNull()?.let {
                    if (it.endsWith(File.separator)) it else it + File.separator
                } ?: return@any false
                canonical.startsWith(prefix) || canonical == dir.canonicalPath
            }
        }
        val lower = path.lowercase()
        return lower.contains("nizhal_vault") ||
            lower.contains("nizhal_trash") ||
            lower.contains("vault_preview") ||
            lower.contains("vault_thumb")
    }

    fun prepareShareUri(
        context: Context,
        sourceUri: Uri,
        displayName: String,
        afterCopyTransform: (File) -> Unit = {}
    ): Uri {
        require(!isProtectedInternalPath(context, sourceUri)) {
            "Direct sharing of protected vault or trash files is not allowed"
        }
        cleanupShareDir(context)
        val dir = shareDirectory(context)
        val safeName = "${UUID.randomUUID().toString().take(8)}_${sanitizeFileName(displayName)}"
        val targetFile = resolveSafeChildFile(dir, safeName)

        try {
            val input = if ("file".equals(sourceUri.scheme, ignoreCase = true)) {
                val srcFile = File(requireNotNull(sourceUri.path) { "Missing source file path" })
                BufferedInputStream(FileInputStream(srcFile), 65_536)
            } else {
                val raw = context.contentResolver.openInputStream(sourceUri)
                    ?: error("Cannot open source media stream for sharing")
                BufferedInputStream(raw, 65_536)
            }
            input.use { streamIn ->
                BufferedOutputStream(FileOutputStream(targetFile), 65_536).use { streamOut ->
                    streamIn.copyTo(streamOut)
                    streamOut.flush()
                }
            }
            afterCopyTransform(targetFile)
        } catch (t: Throwable) {
            targetFile.delete()
            throw t
        }
        val provider = testUriProvider
        return if (provider != null) {
            provider(context, "${context.packageName}.provider", targetFile)
        } else {
            FileProvider.getUriForFile(context, "${context.packageName}.provider", targetFile)
        }
    }
}
