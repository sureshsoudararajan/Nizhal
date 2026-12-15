package com.nizhal.gallery.core.common.update

import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubUpdateClientTest {

    @Test
    fun `returns Offline immediately without invoking network when offline`() = runTest {
        var called = false
        val client = GitHubUpdateClient(
            isOnline = { false },
            httpGet = { _, _ ->
                called = true
                HttpResponseData(200, "{}")
            }
        )

        val result = client.checkLatestRelease("1.2.0")
        assertEquals(UpdateCheckResult.Failure.Offline, result)
        assertTrue(!called)
    }

    @Test
    fun `returns UpdateAvailable when latest tag is newer than installed debug or release version`() = runTest {
        val body = """
            {
              "tag_name": "v1.3.0",
              "name": "Nizhal v1.3.0",
              "html_url": "https://github.com/sureshsoudararajan/Nizhal/releases/tag/v1.3.0",
              "body": "Release notes"
            }
        """.trimIndent()
        val client = GitHubUpdateClient(
            isOnline = { true },
            httpGet = { _, _ -> HttpResponseData(200, body) }
        )

        val result = client.checkLatestRelease("1.2.0-debug")
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val available = result as UpdateCheckResult.UpdateAvailable
        assertEquals("v1.3.0", available.release.tagName)
        assertEquals("Release notes", available.release.releaseNotes)
    }

    @Test
    fun `returns UpToDate when installed version matches latest tag`() = runTest {
        val body = """
            {
              "tag_name": "v1.2.0",
              "html_url": "https://github.com/sureshsoudararajan/Nizhal/releases/tag/v1.2.0"
            }
        """.trimIndent()
        val client = GitHubUpdateClient(
            isOnline = { true },
            httpGet = { _, _ -> HttpResponseData(200, body) }
        )

        val result = client.checkLatestRelease("1.2.0-debug")
        assertTrue(result is UpdateCheckResult.UpToDate)
    }

    @Test
    fun `handles HTTP 403 rate limit malformed json and IOException cleanly`() = runTest {
        val rateLimitedClient = GitHubUpdateClient(
            isOnline = { true },
            httpGet = { _, _ ->
                HttpResponseData(
                    statusCode = 403,
                    body = """{"message":"API rate limit exceeded"}""",
                    headers = mapOf("X-RateLimit-Reset" to "1765800000")
                )
            }
        )
        val rateResult = rateLimitedClient.checkLatestRelease("1.2.0")
        assertEquals(UpdateCheckResult.Failure.RateLimited(1765800000L), rateResult)

        val malformedClient = GitHubUpdateClient(
            isOnline = { true },
            httpGet = { _, _ -> HttpResponseData(200, "{broken json") }
        )
        assertEquals(
            UpdateCheckResult.Failure.MalformedResponse,
            malformedClient.checkLatestRelease("1.2.0")
        )

        val ioClient = GitHubUpdateClient(
            isOnline = { true },
            httpGet = { _, _ -> throw IOException("timeout") }
        )
        val ioResult = ioClient.checkLatestRelease("1.2.0")
        assertTrue(ioResult is UpdateCheckResult.Failure.NetworkError)
    }

    @Test
    fun `rejects cleartext endpoint url`() = runTest {
        val client = GitHubUpdateClient(
            isOnline = { true },
            endpointUrl = "http://api.github.com/repos/sureshsoudararajan/Nizhal/releases/latest"
        )
        val result = client.checkLatestRelease("1.2.0")
        assertTrue(result is UpdateCheckResult.Failure.NetworkError)
    }
}
