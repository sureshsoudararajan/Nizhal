package com.nizhal.gallery.core.common.update

import com.nizhal.gallery.core.common.ProjectMetadata
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class HttpResponseData(val statusCode: Int, val body: String, val headers: Map<String, String> = emptyMap())

sealed interface UpdateCheckResult {
    data class UpdateAvailable(val currentVersion: String, val release: GitHubReleaseInfo) : UpdateCheckResult

    data class UpToDate(val currentVersion: String, val latestTag: String?) : UpdateCheckResult

    sealed interface Failure : UpdateCheckResult {
        data object Offline : Failure
        data class RateLimited(val resetEpochSeconds: Long? = null) : Failure
        data object MalformedResponse : Failure
        data class NetworkError(val statusCode: Int? = null, val detail: String? = null) : Failure
    }
}

/**
 * HTTPS-only client querying GitHub Releases `/releases/latest` without sending personal data.
 */
class GitHubUpdateClient(
    private val isOnline: () -> Boolean,
    private val httpGet: suspend (url: String, userAgent: String) -> HttpResponseData = ::defaultHttpsGet,
    private val endpointUrl: String = ProjectMetadata.GITHUB_LATEST_RELEASE_API_URL
) {

    suspend fun checkLatestRelease(currentVersionName: String): UpdateCheckResult {
        if (!endpointUrl.startsWith("https://", ignoreCase = true)) {
            return UpdateCheckResult.Failure.NetworkError(detail = "HTTPS required")
        }
        if (!isOnline()) {
            return UpdateCheckResult.Failure.Offline
        }

        val normalizedCurrent = SemanticVersion.normalizeInstalledVersion(currentVersionName)
        val userAgent = "Nizhal-Android/$normalizedCurrent"
        val response = try {
            httpGet(endpointUrl, userAgent)
        } catch (ce: CancellationException) {
            throw ce
        } catch (io: IOException) {
            return if (!isOnline()) {
                UpdateCheckResult.Failure.Offline
            } else {
                UpdateCheckResult.Failure.NetworkError(detail = io.localizedMessage)
            }
        } catch (t: Throwable) {
            return UpdateCheckResult.Failure.NetworkError(detail = t.localizedMessage)
        }

        return evaluateResponse(currentVersionName, normalizedCurrent, response)
    }

    internal fun evaluateResponse(
        displayCurrentVersion: String,
        normalizedCurrentVersion: String,
        response: HttpResponseData
    ): UpdateCheckResult {
        return when (response.statusCode) {
            HTTP_OK -> {
                val release = GitHubReleaseParser.parseLatestReleaseJson(response.body)
                    ?: return UpdateCheckResult.Failure.MalformedResponse
                if (release.isDraft) {
                    return UpdateCheckResult.UpToDate(displayCurrentVersion, release.tagName)
                }
                if (SemanticVersion.isNewerVersion(normalizedCurrentVersion, release.tagName)) {
                    UpdateCheckResult.UpdateAvailable(
                        currentVersion = displayCurrentVersion,
                        release = release
                    )
                } else {
                    UpdateCheckResult.UpToDate(
                        currentVersion = displayCurrentVersion,
                        latestTag = release.tagName
                    )
                }
            }
            HTTP_FORBIDDEN, HTTP_TOO_MANY_REQUESTS -> {
                val resetSeconds = response.headers.entries
                    .firstOrNull { it.key.equals("X-RateLimit-Reset", ignoreCase = true) }
                    ?.value
                    ?.trim()
                    ?.toLongOrNull()
                UpdateCheckResult.Failure.RateLimited(resetSeconds)
            }
            else -> UpdateCheckResult.Failure.NetworkError(statusCode = response.statusCode)
        }
    }

    companion object {
        private const val HTTP_OK = 200
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_TOO_MANY_REQUESTS = 429
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 15_000
        private const val MAX_REDIRECTS = 3
        private const val MAX_BODY_BYTES = 1024 * 1024

        suspend fun defaultHttpsGet(url: String, userAgent: String): HttpResponseData = withContext(Dispatchers.IO) {
            var currentUrl = url
            for (hop in 0..MAX_REDIRECTS) {
                require(currentUrl.startsWith("https://", ignoreCase = true)) {
                    "Only HTTPS URLs are permitted"
                }
                val conn = (URL(currentUrl).openConnection() as? HttpsURLConnection)
                    ?: error("Expected HttpsURLConnection")
                conn.instanceFollowRedirects = false
                conn.requestMethod = "GET"
                conn.connectTimeout = CONNECT_TIMEOUT_MS
                conn.readTimeout = READ_TIMEOUT_MS
                conn.setRequestProperty("Accept", "application/vnd.github+json")
                conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                conn.setRequestProperty("User-Agent", userAgent)

                try {
                    val status = conn.responseCode
                    if (status in 300..399) {
                        val location = conn.getHeaderField("Location")?.trim()
                        if (!location.isNullOrEmpty() && hop < MAX_REDIRECTS) {
                            require(location.startsWith("https://", ignoreCase = true)) {
                                "Cleartext redirect rejected"
                            }
                            currentUrl = location
                            continue
                        }
                    }
                    val stream = if (status in 200..299) conn.inputStream else conn.errorStream
                    val bodyBytes = ByteArrayOutputStream()
                    if (stream != null) {
                        stream.use { input ->
                            val buf = ByteArray(8192)
                            var total = 0
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                total += read
                                if (total > MAX_BODY_BYTES) {
                                    throw IOException("Response body exceeded maximum allowed size")
                                }
                                bodyBytes.write(buf, 0, read)
                            }
                        }
                    }
                    val headers = buildMap {
                        conn.getHeaderField("X-RateLimit-Reset")?.let { put("X-RateLimit-Reset", it) }
                        conn.getHeaderField("Retry-After")?.let { put("Retry-After", it) }
                    }
                    return@withContext HttpResponseData(
                        statusCode = status,
                        body = bodyBytes.toString(Charsets.UTF_8.name()),
                        headers = headers
                    )
                } finally {
                    conn.disconnect()
                }
            }
            HttpResponseData(HttpURLConnection.HTTP_INTERNAL_ERROR, "")
        }
    }
}
