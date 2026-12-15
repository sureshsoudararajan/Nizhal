package com.nizhal.gallery.update

import android.content.Context
import com.nizhal.gallery.BuildConfig
import com.nizhal.gallery.core.common.update.AppUpdateController
import com.nizhal.gallery.core.common.update.AppUpdateUiState
import com.nizhal.gallery.core.common.update.GitHubUpdateClient
import com.nizhal.gallery.core.common.update.SemanticVersion
import com.nizhal.gallery.core.common.update.UpdateCheckResult
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Singleton
class AppUpdateControllerImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesRepository: UserPreferencesRepository
) : AppUpdateController {

    private val client = GitHubUpdateClient(
        isOnline = { AppUpdateNotifier.isNetworkConnected(context) }
    )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val checkMutex = Mutex()
    private val installedVersion = BuildConfig.VERSION_NAME

    private val _updateUiState = MutableStateFlow(
        AppUpdateUiState(currentVersionName = installedVersion)
    )
    override val updateUiState: StateFlow<AppUpdateUiState> = _updateUiState.asStateFlow()

    init {
        scope.launch {
            preferencesRepository.userPreferences.collect { prefs ->
                val pending = prefs.pendingUpdateRelease
                val validPending = if (pending != null && isNewerThanInstalled(pending.tagName)) {
                    pending
                } else {
                    if (pending != null) {
                        preferencesRepository.updatePendingUpdateRelease(null)
                    }
                    null
                }
                _updateUiState.update { state ->
                    state.copy(
                        currentVersionName = installedVersion,
                        backgroundAvailableUpdate = validPending
                    )
                }
            }
        }
    }

    override suspend fun checkForUpdates(isBackground: Boolean): UpdateCheckResult = checkMutex.withLock {
        _updateUiState.update { it.copy(isChecking = true) }
        val result = client.checkLatestRelease(installedVersion)
        when (result) {
            is UpdateCheckResult.UpdateAvailable -> {
                preferencesRepository.updateLastUpdateCheckTimestampMs(System.currentTimeMillis())
                if (isBackground) {
                    preferencesRepository.updatePendingUpdateRelease(result.release)
                }
                _updateUiState.update {
                    it.copy(
                        isChecking = false,
                        backgroundAvailableUpdate = if (isBackground) result.release else it.backgroundAvailableUpdate,
                        lastResult = result
                    )
                }
            }
            is UpdateCheckResult.UpToDate -> {
                preferencesRepository.updateLastUpdateCheckTimestampMs(System.currentTimeMillis())
                preferencesRepository.updatePendingUpdateRelease(null)
                _updateUiState.update {
                    it.copy(
                        isChecking = false,
                        backgroundAvailableUpdate = null,
                        lastResult = result
                    )
                }
            }
            is UpdateCheckResult.Failure -> {
                _updateUiState.update {
                    it.copy(
                        isChecking = false,
                        lastResult = result
                    )
                }
            }
        }
        result
    }

    override suspend fun setAutomaticChecksEnabled(enabled: Boolean) {
        preferencesRepository.updateAutoUpdateCheckEnabled(enabled)
        AppUpdateScheduler.syncPeriodicSchedule(context, enabled)
    }

    override suspend fun dismissBackgroundAvailableUpdate() {
        _updateUiState.update { it.copy(backgroundAvailableUpdate = null) }
        preferencesRepository.updatePendingUpdateRelease(null)
    }

    private fun isNewerThanInstalled(candidateTag: String): Boolean {
        val normalized = SemanticVersion.normalizeInstalledVersion(installedVersion)
        return SemanticVersion.isNewerVersion(normalized, candidateTag)
    }
}
