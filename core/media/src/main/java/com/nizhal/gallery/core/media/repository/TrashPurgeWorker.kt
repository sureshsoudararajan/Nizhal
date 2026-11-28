package com.nizhal.gallery.core.media.repository

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

@EntryPoint
@InstallIn(SingletonComponent::class)
interface TrashPurgeEntryPoint {
    fun mediaRepository(): MediaRepository
}

class TrashPurgeWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return runCatching {
            val entryPoint = EntryPointAccessors.fromApplication(
                applicationContext,
                TrashPurgeEntryPoint::class.java
            )
            entryPoint.mediaRepository().purgeExpiredTrash()
            Result.success()
        }.getOrElse { Result.retry() }
    }
}

object TrashPurgeScheduler {
    const val TRASH_PURGE_WORK_NAME = "nizhal_trash_auto_purge"

    fun enqueuePeriodicPurge(context: Context) {
        val request = PeriodicWorkRequestBuilder<TrashPurgeWorker>(1, TimeUnit.DAYS).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            TRASH_PURGE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }
}
