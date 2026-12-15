package com.nizhal.gallery.core.common.download

import android.os.StatFs
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class NetworkTransport {
    OFFLINE,
    UNMETERED,
    METERED
}

enum class DownloadFailureReason {
    OFFLINE,
    WIFI_REQUIRED,
    MOBILE_DATA_CONFIRMATION_REQUIRED,
    INSUFFICIENT_STORAGE,
    CHECKSUM_MISMATCH,
    NETWORK_ERROR,
    INVALID_URL
}

sealed interface DownloadItemState {
    data object NotInstalled : DownloadItemState
    data object Queued : DownloadItemState
    data class Downloading(val bytesDownloaded: Long, val totalBytes: Long) : DownloadItemState {
        val progress: Float
            get() = if (totalBytes > 0L) {
                (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
    }

    data class Paused(val bytesDownloaded: Long, val totalBytes: Long) : DownloadItemState {
        val progress: Float
            get() = if (totalBytes > 0L) {
                (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
    }

    data class Failed(
        val reason: DownloadFailureReason,
        val bytesDownloaded: Long = 0L,
        val totalBytes: Long = 0L,
        val statusCode: Int? = null,
        val detail: String? = null
    ) : DownloadItemState

    data class Installed(val file: File, val sizeBytes: Long) : DownloadItemState
}

data class DownloadableAssetSpec(
    val id: String,
    val url: String,
    val destinationFile: File,
    val expectedBytes: Long,
    val expectedSha256: String,
    val largeDownloadThresholdBytes: Long = DEFAULT_LARGE_DOWNLOAD_THRESHOLD_BYTES
) {
    val partFile: File
        get() = File(destinationFile.parentFile, "${destinationFile.name}.part")

    companion object {
        const val DEFAULT_LARGE_DOWNLOAD_THRESHOLD_BYTES = 5L * 1024L * 1024L
    }
}

interface OpenedDownloadStream : AutoCloseable {
    val statusCode: Int
    val contentLength: Long
    val isPartialContent: Boolean
    val inputStream: InputStream
}

interface DownloadTransport {
    @Throws(IOException::class)
    fun open(url: String, rangeStartBytes: Long): OpenedDownloadStream
}

class HttpsDownloadTransport(private val userAgent: String = "Nizhal-Android") : DownloadTransport {
    override fun open(url: String, rangeStartBytes: Long): OpenedDownloadStream {
        var currentUrl = url
        for (hop in 0..MAX_REDIRECTS) {
            if (!currentUrl.startsWith("https://", ignoreCase = true)) {
                throw IOException("Only HTTPS downloads are permitted")
            }
            val conn = (URL(currentUrl).openConnection() as? HttpsURLConnection)
                ?: throw IOException("Expected HttpsURLConnection")
            conn.instanceFollowRedirects = false
            conn.requestMethod = "GET"
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.setRequestProperty("User-Agent", userAgent)
            if (rangeStartBytes > 0L) {
                conn.setRequestProperty("Range", "bytes=$rangeStartBytes-")
            }
            val status = conn.responseCode
            if (status in 300..399) {
                val location = conn.getHeaderField("Location")?.trim()
                conn.disconnect()
                if (!location.isNullOrEmpty() && hop < MAX_REDIRECTS) {
                    if (!location.startsWith("https://", ignoreCase = true)) {
                        throw IOException("Cleartext redirect rejected")
                    }
                    currentUrl = location
                    continue
                }
                throw IOException("Redirect limit exceeded")
            }
            if (status != HTTP_OK && status != HTTP_PARTIAL_CONTENT) {
                conn.disconnect()
                throw HttpStatusException(status)
            }
            val isPartial = status == HTTP_PARTIAL_CONTENT
            val contentLength = conn.contentLengthLong
            val stream = conn.inputStream
            return object : OpenedDownloadStream {
                override val statusCode: Int = status
                override val contentLength: Long = contentLength
                override val isPartialContent: Boolean = isPartial
                override val inputStream: InputStream = stream
                override fun close() {
                    runCatching { stream.close() }
                    conn.disconnect()
                }
            }
        }
        throw IOException("Too many redirects")
    }

    companion object {
        private const val HTTP_OK = 200
        private const val HTTP_PARTIAL_CONTENT = 206
        private const val MAX_REDIRECTS = 5
        private const val CONNECT_TIMEOUT_MS = 12_000
        private const val READ_TIMEOUT_MS = 20_000
    }
}

class HttpStatusException(val statusCode: Int) : IOException("HTTP $statusCode")

/**
 * Single reusable HTTPS resumable file downloader shared by OCR language packs (Phase 3)
 * and on-device ML models (Phase 4). Supports progress streaming, cancel, HTTP Range resume,
 * retry, SHA-256 checksum verification, Wi-Fi-only gating, mobile-data large download checks,
 * low-storage checks, and `.part` recovery across process death.
 */
class ResumableDownloader(
    private val networkProvider: () -> NetworkTransport,
    private val transport: DownloadTransport = HttpsDownloadTransport(),
    private val availableStorageProvider: (File) -> Long = ::defaultAvailableBytes,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val _states = MutableStateFlow<Map<String, DownloadItemState>>(emptyMap())
    val states: StateFlow<Map<String, DownloadItemState>> = _states.asStateFlow()

    fun refreshStates(specs: Collection<DownloadableAssetSpec>) {
        _states.update { current ->
            val next = current.toMutableMap()
            for (spec in specs) {
                if (activeJobs[spec.id]?.isActive == true) continue
                next[spec.id] = inspectDiskState(spec)
            }
            next
        }
    }

    fun inspectDiskState(spec: DownloadableAssetSpec): DownloadItemState {
        val dest = spec.destinationFile
        if (dest.isFile && dest.length() > 0L) {
            return DownloadItemState.Installed(dest, dest.length())
        }
        val part = spec.partFile
        if (part.isFile && part.length() > 0L) {
            return DownloadItemState.Paused(part.length(), spec.expectedBytes)
        }
        return DownloadItemState.NotInstalled
    }

    fun enqueue(spec: DownloadableAssetSpec, requireWifiOnly: Boolean, allowMobileDataConfirmed: Boolean): DownloadItemState? {
        if (activeJobs[spec.id]?.isActive == true) {
            return _states.value[spec.id]
        }
        if (!spec.url.startsWith("https://", ignoreCase = true)) {
            val failed = DownloadItemState.Failed(DownloadFailureReason.INVALID_URL)
            setState(spec.id, failed)
            return failed
        }
        val currentDisk = inspectDiskState(spec)
        if (currentDisk is DownloadItemState.Installed) {
            setState(spec.id, currentDisk)
            return currentDisk
        }

        val existingPartBytes = if (spec.partFile.isFile) spec.partFile.length() else 0L
        val remainingBytes = (spec.expectedBytes - existingPartBytes).coerceAtLeast(0L)

        val transportKind = networkProvider()
        if (transportKind == NetworkTransport.OFFLINE) {
            val failed = DownloadItemState.Failed(
                reason = DownloadFailureReason.OFFLINE,
                bytesDownloaded = existingPartBytes,
                totalBytes = spec.expectedBytes
            )
            setState(spec.id, failed)
            return failed
        }
        if (requireWifiOnly && transportKind == NetworkTransport.METERED) {
            val failed = DownloadItemState.Failed(
                reason = DownloadFailureReason.WIFI_REQUIRED,
                bytesDownloaded = existingPartBytes,
                totalBytes = spec.expectedBytes
            )
            setState(spec.id, failed)
            return failed
        }
        val checkSize = if (remainingBytes > 0L) remainingBytes else spec.expectedBytes
        if (transportKind == NetworkTransport.METERED &&
            !allowMobileDataConfirmed &&
            checkSize >= spec.largeDownloadThresholdBytes
        ) {
            val failed = DownloadItemState.Failed(
                reason = DownloadFailureReason.MOBILE_DATA_CONFIRMATION_REQUIRED,
                bytesDownloaded = existingPartBytes,
                totalBytes = spec.expectedBytes
            )
            setState(spec.id, failed)
            return failed
        }

        val parentDir = spec.destinationFile.parentFile
        if (parentDir != null) {
            parentDir.mkdirs()
            val freeBytes = availableStorageProvider(parentDir)
            if (freeBytes in 0L until (checkSize + MIN_FREE_SPACE_BUFFER_BYTES)) {
                val failed = DownloadItemState.Failed(
                    reason = DownloadFailureReason.INSUFFICIENT_STORAGE,
                    bytesDownloaded = existingPartBytes,
                    totalBytes = spec.expectedBytes
                )
                setState(spec.id, failed)
                return failed
            }
        }

        setState(spec.id, DownloadItemState.Queued)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            runDownload(spec)
        }
        activeJobs[spec.id] = job
        job.start()
        return null
    }

    fun cancel(spec: DownloadableAssetSpec) {
        val job = activeJobs.remove(spec.id)
        job?.cancel()
        val partLen = if (spec.partFile.isFile) spec.partFile.length() else 0L
        setState(
            spec.id,
            if (partLen > 0L) {
                DownloadItemState.Paused(partLen, spec.expectedBytes)
            } else {
                DownloadItemState.NotInstalled
            }
        )
    }

    fun delete(spec: DownloadableAssetSpec) {
        activeJobs.remove(spec.id)?.cancel()
        spec.partFile.delete()
        spec.destinationFile.delete()
        setState(spec.id, DownloadItemState.NotInstalled)
    }

    private suspend fun runDownload(spec: DownloadableAssetSpec) {
        val partFile = spec.partFile
        spec.destinationFile.parentFile?.mkdirs()
        try {
            var existingLen = if (partFile.isFile) partFile.length() else 0L
            if (spec.expectedBytes > 0L && existingLen > spec.expectedBytes) {
                partFile.delete()
                existingLen = 0L
            }

            var opened = try {
                transport.open(spec.url, existingLen)
            } catch (httpErr: HttpStatusException) {
                if (httpErr.statusCode == HTTP_RANGE_NOT_SATISFIABLE && existingLen > 0L) {
                    partFile.delete()
                    existingLen = 0L
                    transport.open(spec.url, 0L)
                } else {
                    throw httpErr
                }
            }

            opened.use { response ->
                val append = response.isPartialContent && existingLen > 0L
                if (!append && partFile.exists()) {
                    partFile.delete()
                    existingLen = 0L
                }
                val totalBytes = when {
                    spec.expectedBytes > 0L -> spec.expectedBytes
                    response.contentLength > 0L -> existingLen + response.contentLength
                    else -> 0L
                }
                var downloaded = existingLen
                var lastReportedBytes = -1L
                setState(spec.id, DownloadItemState.Downloading(downloaded, totalBytes))

                FileOutputStream(partFile, append).use { output ->
                    val buffer = ByteArray(STREAM_BUFFER_BYTES)
                    while (true) {
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        val read = response.inputStream.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (downloaded - lastReportedBytes >= PROGRESS_EMIT_INTERVAL_BYTES) {
                            lastReportedBytes = downloaded
                            setState(spec.id, DownloadItemState.Downloading(downloaded, totalBytes))
                        }
                    }
                    output.flush()
                    runCatching { output.fd.sync() }
                }
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                setState(spec.id, DownloadItemState.Downloading(downloaded, totalBytes))
            }

            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (spec.expectedBytes > 0L && partFile.length() != spec.expectedBytes) {
                partFile.delete()
                setState(
                    spec.id,
                    DownloadItemState.Failed(
                        reason = DownloadFailureReason.CHECKSUM_MISMATCH,
                        totalBytes = spec.expectedBytes,
                        detail = "Size mismatch"
                    )
                )
                return
            }

            if (spec.expectedSha256.isNotBlank()) {
                val actualSha = computeSha256Hex(partFile)
                if (!actualSha.equals(spec.expectedSha256, ignoreCase = true)) {
                    partFile.delete()
                    setState(
                        spec.id,
                        DownloadItemState.Failed(
                            reason = DownloadFailureReason.CHECKSUM_MISMATCH,
                            totalBytes = spec.expectedBytes,
                            detail = "SHA-256 verification failed"
                        )
                    )
                    return
                }
            }

            if (!partFile.renameTo(spec.destinationFile)) {
                partFile.copyTo(spec.destinationFile, overwrite = true)
                partFile.delete()
            }
            setState(spec.id, DownloadItemState.Installed(spec.destinationFile, spec.destinationFile.length()))
        } catch (ce: CancellationException) {
            val partialLen = if (partFile.isFile) partFile.length() else 0L
            setState(
                spec.id,
                if (partialLen > 0L) {
                    DownloadItemState.Paused(partialLen, spec.expectedBytes)
                } else {
                    DownloadItemState.NotInstalled
                }
            )
            throw ce
        } catch (httpErr: HttpStatusException) {
            val partialLen = if (partFile.isFile) partFile.length() else 0L
            setState(
                spec.id,
                DownloadItemState.Failed(
                    reason = DownloadFailureReason.NETWORK_ERROR,
                    bytesDownloaded = partialLen,
                    totalBytes = spec.expectedBytes,
                    statusCode = httpErr.statusCode,
                    detail = httpErr.message
                )
            )
        } catch (io: IOException) {
            val partialLen = if (partFile.isFile) partFile.length() else 0L
            val reason = if (networkProvider() == NetworkTransport.OFFLINE) {
                DownloadFailureReason.OFFLINE
            } else {
                DownloadFailureReason.NETWORK_ERROR
            }
            setState(
                spec.id,
                DownloadItemState.Failed(
                    reason = reason,
                    bytesDownloaded = partialLen,
                    totalBytes = spec.expectedBytes,
                    detail = io.localizedMessage
                )
            )
        } finally {
            kotlinx.coroutines.currentCoroutineContext()[Job]?.let { job ->
                activeJobs.remove(spec.id, job)
            }
        }
    }

    private fun setState(id: String, state: DownloadItemState) {
        _states.update { current ->
            current + (id to state)
        }
    }

    companion object {
        private const val HTTP_RANGE_NOT_SATISFIABLE = 416
        private const val STREAM_BUFFER_BYTES = 16 * 1024
        private const val PROGRESS_EMIT_INTERVAL_BYTES = 64 * 1024L
        private const val MIN_FREE_SPACE_BUFFER_BYTES = 4L * 1024L * 1024L

        fun computeSha256Hex(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buf = ByteArray(STREAM_BUFFER_BYTES)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    digest.update(buf, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        fun defaultAvailableBytes(dir: File): Long {
            return runCatching {
                dir.mkdirs()
                StatFs(dir.absolutePath).availableBytes
            }.getOrDefault(Long.MAX_VALUE)
        }
    }
}
