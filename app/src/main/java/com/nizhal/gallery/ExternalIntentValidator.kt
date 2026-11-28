package com.nizhal.gallery

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.nizhal.gallery.core.common.ShareFileHelper

internal data class ValidatedExternalView(
    val uri: Uri,
    val mimeType: String
)

/**
 * Validates untrusted external ACTION_VIEW intents before Nizhal renders their target URI.
 */
internal object ExternalIntentValidator {

    fun validate(context: Context, intent: Intent?): ValidatedExternalView? {
        if (intent?.action != Intent.ACTION_VIEW) return null
        val data = intent.data ?: return null

        // Allow only content:// URIs; block file://, http(s)://, vault://, and arbitrary schemes
        if (!"content".equals(data.scheme, ignoreCase = true)) return null
        if (ShareFileHelper.isProtectedInternalPath(context, data)) return null

        val ownProviderAuthority = "${context.packageName}.provider"
        if (data.authority.equals(ownProviderAuthority, ignoreCase = true)) {
            val providerPath = data.path.orEmpty()
            if (!providerPath.startsWith("/share/")) return null
        }

        val resolverMime = runCatching { context.contentResolver.getType(data) }.getOrNull()
            ?.lowercase()
            ?.trim()
            ?.substringBefore(';')
        val intentMime = intent.type
            ?.lowercase()
            ?.trim()
            ?.substringBefore(';')

        if (resolverMime != null && !isSupportedMediaMime(resolverMime)) {
            return null
        }
        val effectiveMime = when {
            resolverMime != null -> resolverMime
            intentMime != null && isSupportedMediaMime(intentMime) -> intentMime
            else -> null
        } ?: return null

        return ValidatedExternalView(uri = data, mimeType = effectiveMime)
    }

    private fun isSupportedMediaMime(mime: String): Boolean {
        return mime.startsWith("image/") || mime.startsWith("video/")
    }
}
