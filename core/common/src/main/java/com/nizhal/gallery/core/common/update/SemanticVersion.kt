package com.nizhal.gallery.core.common.update

/**
 * Semantic Version parser and comparator supporting an optional leading `v`/`V`,
 * pre-release identifiers (e.g. `-alpha.1`, `-rc1`), and ignored `+build` metadata.
 */
data class SemanticVersion(val major: Int, val minor: Int, val patch: Int, val preRelease: List<String> = emptyList()) :
    Comparable<SemanticVersion> {

    override fun compareTo(other: SemanticVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)

        if (preRelease.isEmpty() && other.preRelease.isEmpty()) return 0
        if (preRelease.isEmpty()) return 1
        if (other.preRelease.isEmpty()) return -1

        val maxLen = maxOf(preRelease.size, other.preRelease.size)
        for (i in 0 until maxLen) {
            val left = preRelease.getOrNull(i) ?: return -1
            val right = other.preRelease.getOrNull(i) ?: return 1
            val cmp = comparePreReleaseIdentifier(left, right)
            if (cmp != 0) return cmp
        }
        return 0
    }

    companion object {
        private val SEMVER_REGEX = Regex(
            """^[vV]?(\d+)\.(\d+)(?:\.(\d+))?(?:-([0-9A-Za-z.-]+))?(?:\+([0-9A-Za-z.-]+))?$"""
        )

        fun parse(raw: String): SemanticVersion? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            val match = SEMVER_REGEX.matchEntire(trimmed) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: return null
            val patchStr = match.groupValues[3]
            val patch = if (patchStr.isEmpty()) 0 else patchStr.toIntOrNull() ?: return null
            val preStr = match.groupValues[4]
            val preParts = if (preStr.isEmpty()) {
                emptyList()
            } else {
                val split = preStr.split('.')
                if (split.any { it.isEmpty() }) return null
                split
            }
            return SemanticVersion(major = major, minor = minor, patch = patch, preRelease = preParts)
        }

        /**
         * Strips Gradle's debug build suffix (`-debug`) from [BuildConfig.VERSION_NAME]
         * so local debug builds of release X.Y.Z compare properly against tag vX.Y.Z.
         */
        fun normalizeInstalledVersion(versionName: String): String {
            val trimmed = versionName.trim()
            return if (trimmed.endsWith("-debug", ignoreCase = true)) {
                trimmed.dropLast("-debug".length)
            } else {
                trimmed
            }
        }

        fun isNewerVersion(currentVersion: String, candidateTag: String): Boolean {
            val current = parse(currentVersion) ?: return false
            val candidate = parse(candidateTag) ?: return false
            return candidate > current
        }

        private fun comparePreReleaseIdentifier(left: String, right: String): Int {
            val leftNum = left.toLongOrNull()
            val rightNum = right.toLongOrNull()
            return when {
                leftNum != null && rightNum != null -> leftNum.compareTo(rightNum)
                leftNum != null && rightNum == null -> -1
                leftNum == null && rightNum != null -> 1
                else -> left.compareTo(right)
            }
        }
    }
}
