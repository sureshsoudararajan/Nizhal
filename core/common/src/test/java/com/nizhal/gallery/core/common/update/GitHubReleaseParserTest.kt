package com.nizhal.gallery.core.common.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubReleaseParserTest {

    @Test
    fun `parses valid GitHub latest release payload with escaped release notes`() {
        val json = """
            {
              "url": "https://api.github.com/repos/sureshsoudararajan/Nizhal/releases/123",
              "html_url": "https://github.com/sureshsoudararajan/Nizhal/releases/tag/v1.3.0",
              "tag_name": "v1.3.0",
              "name": "Nizhal v1.3.0",
              "draft": false,
              "prerelease": false,
              "published_at": "2026-12-15T10:00:00Z",
              "body": "## Highlights\n- Added update checker\u2022 On-device ML",
              "assets": [{"name": "nizhal-v1.3.0-universal.apk", "size": 12345}]
            }
        """.trimIndent()

        val info = GitHubReleaseParser.parseLatestReleaseJson(json)
        assertNotNull(info)
        assertEquals("v1.3.0", info?.tagName)
        assertEquals("Nizhal v1.3.0", info?.releaseName)
        assertEquals("https://github.com/sureshsoudararajan/Nizhal/releases/tag/v1.3.0", info?.htmlUrl)
        assertEquals("## Highlights\n- Added update checker\u2022 On-device ML", info?.releaseNotes)
        assertEquals("2026-12-15T10:00:00Z", info?.publishedAt)
        assertFalse(info?.isDraft ?: true)
        assertFalse(info?.isPrerelease ?: true)
    }

    @Test
    fun `falls back releaseName to tagName when name is missing or blank`() {
        val json = """
            {
              "tag_name": "v1.3.0-beta.1",
              "name": "",
              "html_url": "https://github.com/sureshsoudararajan/Nizhal/releases/tag/v1.3.0-beta.1",
              "prerelease": true
            }
        """.trimIndent()

        val info = GitHubReleaseParser.parseLatestReleaseJson(json)
        assertNotNull(info)
        assertEquals("v1.3.0-beta.1", info?.releaseName)
        assertEquals("", info?.releaseNotes)
        assertTrue(info?.isPrerelease == true)
    }

    @Test
    fun `rejects cleartext non-https urls invalid tags and malformed json`() {
        assertNull(GitHubReleaseParser.parseLatestReleaseJson(""))
        assertNull(GitHubReleaseParser.parseLatestReleaseJson("[]"))
        assertNull(GitHubReleaseParser.parseLatestReleaseJson("{"))
        assertNull(GitHubReleaseParser.parseLatestReleaseJson("""{"tag_name":"v1.3.0"} trailing"""))
        assertNull(
            GitHubReleaseParser.parseLatestReleaseJson(
                """{"tag_name":"not-semver","html_url":"https://github.com/x/y"}"""
            )
        )
        assertNull(
            GitHubReleaseParser.parseLatestReleaseJson(
                """{"tag_name":"v1.3.0","html_url":"http://github.com/sureshsoudararajan/Nizhal/releases/tag/v1.3.0"}"""
            )
        )
    }
}
