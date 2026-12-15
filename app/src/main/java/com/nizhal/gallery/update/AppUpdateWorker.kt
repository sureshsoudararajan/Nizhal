package com.nizhal.gallery.update

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nizhal.gallery.core.common.update.AppUpdateController
import com.nizhal.gallery.core.common.update.UpdateCheckResult
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

@EntryPoint
@InstallIn(SingletonComponent::class)
interface AppUpdateWorkerEntryPoint {
    fun preferencesRepository(): UserPreferencesRepository
    fun appUpdateController(): AppUpdateController
}

class AppUpdateWorker(appContext: Context, workerParams: WorkerParameters) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            val entryPoint = EntryPointAccessors.fromApplication(
                applicationContext,
                AppUpdateWorkerEntryPoint::class.java
            )
            val prefs = entryPoint.preferencesRepository().userPreferences.first()
            if (!prefs.autoUpdateCheckEnabled) {
                return Result.success()
            }
            val controller = entryPoint.appUpdateController()
            when (val outcome = controller.checkForUpdates(isBackground = true)) {
                is UpdateCheckResult.UpdateAvailable -> {
                    AppUpdateNotifier.showUpdateNotification(applicationContext, outcome.release)
                    Result.success()
                }
                is UpdateCheckResult.UpToDate -> Result.success()
                is UpdateCheckResult.Failure.NetworkError -> Result.retry()
                is UpdateCheckResult.Failure.Offline,
                is UpdateCheckResult.Failure.RateLimited,
                is UpdateCheckResult.Failure.MalformedResponse -> Result.success()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            Result.retry()
        }
    }
}

object AppUpdateScheduler {
    const val UPDATE_CHECK_WORK_NAME = "nizhal_app_update_check"

    fun enqueuePeriodicCheck(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<AppUpdateWorker>(24, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            UPDATE_CHECK_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    fun cancelPeriodicCheck(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UPDATE_CHECK_WORK_NAME)
    }

    fun syncPeriodicSchedule(context: Context, enabled: Boolean) {
        if (enabled) {
            enqueuePeriodicCheck(context)
        } else {
            cancelPeriodicCheck(context)
        }
    }
}
