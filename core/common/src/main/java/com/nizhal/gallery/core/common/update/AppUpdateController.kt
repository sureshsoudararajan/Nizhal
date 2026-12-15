package com.nizhal.gallery.core.common.update

import kotlinx.coroutines.flow.StateFlow

data class AppUpdateUiState(
    val currentVersionName: String = "",
    val isChecking: Boolean = false,
    val backgroundAvailableUpdate: GitHubReleaseInfo? = null,
    val lastResult: UpdateCheckResult? = null
)

/**
 * Abstraction exposed to Settings and MainActivity so update checking and
 * 24-hour WorkManager scheduling remain cleanly decoupled across modules.
 */
interface AppUpdateController {
    val updateUiState: StateFlow<AppUpdateUiState>
    suspend fun checkForUpdates(isBackground: Boolean = false): UpdateCheckResult
    suspend fun setAutomaticChecksEnabled(enabled: Boolean)
    suspend fun dismissBackgroundAvailableUpdate()
}
