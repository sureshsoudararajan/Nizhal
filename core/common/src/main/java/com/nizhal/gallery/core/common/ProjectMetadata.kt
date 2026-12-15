package com.nizhal.gallery.core.common

/**
 * Project metadata and links for Nizhal.
 * Donation handles can be injected at build time via `-PnizhalDeveloperUpiId=...`
 * or the `NIZHAL_DEVELOPER_UPI_ID` environment variable so forks do not inherit
 * another maintainer's payment address.
 */
object ProjectMetadata {
    const val DEVELOPER_NAME = "Suresh Soundararajan"
    val DEVELOPER_UPI_ID: String = BuildConfig.DEVELOPER_UPI_ID
    const val SPONSOR_URL = "https://github.com/sponsors/sureshsoudararajan"
    const val REPOSITORY_GIT_URL = "git@github.com:sureshsoudararajan/Nizhal.git"
    const val REPOSITORY_URL = "https://github.com/sureshsoudararajan/Nizhal"
    const val GITHUB_LATEST_RELEASE_API_URL = "https://api.github.com/repos/sureshsoudararajan/Nizhal/releases/latest"
    const val GITHUB_RELEASES_URL = "https://github.com/sureshsoudararajan/Nizhal/releases"
    const val BUG_REPORT_URL = "https://github.com/sureshsoudararajan/Nizhal/issues/new?template=bug_report.md"
    const val FEATURE_REQUEST_URL = "https://github.com/sureshsoudararajan/Nizhal/issues/new?template=feature_request.md"
    const val CONTRIBUTE_URL = "https://github.com/sureshsoudararajan/Nizhal/blob/main/CONTRIBUTING.md"
    const val LICENSE_NAME = "Apache License 2.0"
    const val LICENSE_URL = "https://github.com/sureshsoudararajan/Nizhal/blob/main/LICENSE"
}
