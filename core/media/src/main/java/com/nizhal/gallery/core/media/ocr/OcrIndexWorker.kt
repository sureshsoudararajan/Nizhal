package com.nizhal.gallery.core.media.ocr

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException

@EntryPoint
@InstallIn(SingletonComponent::class)
interface OcrIndexWorkerEntryPoint {
    fun ocrSearchIndexer(): OcrSearchIndexer
}

class OcrIndexWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val entryPoint = EntryPointAccessors.fromApplication(
                applicationContext,
                OcrIndexWorkerEntryPoint::class.java
            )
            val forceRescan = inputData.getBoolean(KEY_FORCE_RESCAN, false)
            val succeeded = entryPoint.ocrSearchIndexer().runIncrementalIndexing(
                forceRescan = forceRescan
            ) { processed, total ->
                setProgress(
                    workDataOf(
                        KEY_PROCESSED to processed,
                        KEY_TOTAL to total
                    )
                )
            }
            if (succeeded) Result.success() else Result.retry()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            Result.retry()
        }
    }

    companion object {
        const val KEY_PROCESSED = "ocr_processed"
        const val KEY_TOTAL = "ocr_total"
        const val KEY_FORCE_RESCAN = "ocr_force_rescan"
    }
}
