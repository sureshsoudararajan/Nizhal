package com.nizhal.gallery.core.common

import android.util.Log
import kotlinx.coroutines.CancellationException

/**
 * Structured-concurrency safe replacement for [runCatching] inside `suspend` blocks:
 * always rethrows [CancellationException] so caller cancellation propagates cleanly.
 */
suspend inline fun <T> suspendRunCatching(block: () -> T): kotlin.Result<T> {
    return try {
        kotlin.Result.success(block())
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        kotlin.Result.failure(t)
    }
}

/**
 * Debug-only logger wrapper (no-op in release builds via [BuildConfig.DEBUG] and R8
 * `-assumenosideeffects`). Callers must never pass file names, file paths, or other PII.
 */
object AppLogger {
    private const val PREFIX = "Nizhal"

    fun d(tag: String, operation: String) {
        if (!BuildConfig.DEBUG) return
        runCatching { Log.d("$PREFIX/$tag", operation) }
    }

    fun w(tag: String, operation: String, error: Throwable? = null) {
        if (!BuildConfig.DEBUG) return
        val suffix = error?.javaClass?.simpleName?.let { " ($it)" }.orEmpty()
        runCatching { Log.w("$PREFIX/$tag", "$operation$suffix") }
    }
}
