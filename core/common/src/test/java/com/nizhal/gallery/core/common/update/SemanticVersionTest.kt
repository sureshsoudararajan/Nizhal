package com.nizhal.gallery.core.common.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SemanticVersionTest {

    @Test
    fun `parses standard versions with optional v prefix and pre-release suffixes`() {
        val v1 = SemanticVersion.parse("v1.2.0")
        assertNotNull(v1)
        assertEquals(SemanticVersion(1, 2, 0), v1)

        val v2 = SemanticVersion.parse("V2.10.3-rc.1+build.42")
        assertEquals(SemanticVersion(2, 10, 3, listOf("rc", "1")), v2)

        val vShort = SemanticVersion.parse("v1.3")
        assertEquals(SemanticVersion(1, 3, 0), vShort)

        assertNull(SemanticVersion.parse(""))
        assertNull(SemanticVersion.parse("invalid"))
        assertNull(SemanticVersion.parse("v1.2.3-"))
        assertNull(SemanticVersion.parse("1.2.3-alpha..1"))
    }

    @Test
    fun `compares major minor patch and pre-release precedence accurately`() {
        assertTrue(SemanticVersion.isNewerVersion("1.2.0", "v1.2.1"))
        assertTrue(SemanticVersion.isNewerVersion("1.2.0", "v1.3.0"))
        assertTrue(SemanticVersion.isNewerVersion("1.2.9", "2.0.0"))
        assertFalse(SemanticVersion.isNewerVersion("1.2.0", "v1.2.0"))
        assertFalse(SemanticVersion.isNewerVersion("v1.3.0", "1.2.9"))

        // Pre-release versions are older than final release
        assertTrue(SemanticVersion.isNewerVersion("1.3.0-rc.1", "v1.3.0"))
        assertFalse(SemanticVersion.isNewerVersion("1.3.0", "v1.3.0-rc.1"))

        // Pre-release ordering: numeric < alpha, numeric compared as integers
        assertTrue(SemanticVersion.isNewerVersion("1.3.0-alpha.2", "1.3.0-alpha.10"))
        assertTrue(SemanticVersion.isNewerVersion("1.3.0-alpha.1", "1.3.0-beta.1"))
        assertTrue(SemanticVersion.isNewerVersion("1.3.0-1", "1.3.0-alpha"))
        assertTrue(SemanticVersion.isNewerVersion("1.3.0-alpha", "1.3.0-alpha.1"))

        // Build metadata does not affect precedence
        assertFalse(SemanticVersion.isNewerVersion("1.2.0+build1", "v1.2.0+build2"))
    }

    @Test
    fun `normalizeInstalledVersion strips Gradle debug build suffix only`() {
        val normalized = SemanticVersion.normalizeInstalledVersion("1.2.0-debug")
        assertEquals("1.2.0", normalized)
        assertFalse(SemanticVersion.isNewerVersion(normalized, "v1.2.0"))
        assertTrue(SemanticVersion.isNewerVersion(normalized, "v1.2.1"))
        assertTrue(SemanticVersion.isNewerVersion(normalized, "v1.3.0"))

        // Real pre-release tags remain intact
        val rcVersion = SemanticVersion.normalizeInstalledVersion("1.3.0-rc1")
        assertEquals("1.3.0-rc1", rcVersion)
        assertTrue(SemanticVersion.isNewerVersion(rcVersion, "v1.3.0"))
    }
}
