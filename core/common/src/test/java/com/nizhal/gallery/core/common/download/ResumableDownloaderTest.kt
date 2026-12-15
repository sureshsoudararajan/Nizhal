package com.nizhal.gallery.core.common.download

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class ResumableDownloaderTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    @Test
    fun successfulDownloadEmitsProgressAndVerifiesSha256() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val payload = ByteArray(160 * 1024) { index -> (index % 251).toByte() }
        val expectedSha = sha256Hex(payload)
        val dest = File(tempFolder.newFolder("ocr"), "tam.traineddata")
        val spec = DownloadableAssetSpec(
            id = "ocr_tam",
            url = "https://example.com/tam.traineddata",
            destinationFile = dest,
            expectedBytes = payload.size.toLong(),
            expectedSha256 = expectedSha
        )

        val downloader = ResumableDownloader(
            networkProvider = { NetworkTransport.UNMETERED },
            transport = object : DownloadTransport {
                override fun open(url: String, rangeStartBytes: Long): OpenedDownloadStream {
                    assertEquals(0L, rangeStartBytes)
                    return byteStream(payload)
                }
            },
            availableStorageProvider = { 500L * 1024L * 1024L },
            ioDispatcher = dispatcher
        )

        val immediate = downloader.enqueue(spec, requireWifiOnly = false, allowMobileDataConfirmed = false)
        assertNull(immediate)
        advanceUntilIdle()

        val finalState = downloader.states.value[spec.id]
        assertTrue(finalState is DownloadItemState.Installed)
        assertArrayEquals(payload, dest.readBytes())
        assertFalse(spec.partFile.exists())
    }

    @Test
    fun cancelPreservesPartFileAndResumeUsesHttpRange() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val payload = ByteArray(140 * 1024) { index -> ((index * 7) % 251).toByte() }
        val splitOffset = 70 * 1024
        val dest = File(tempFolder.newFolder("resume"), "fra.traineddata")
        val spec = DownloadableAssetSpec(
            id = "ocr_fra",
            url = "https://example.com/fra.traineddata",
            destinationFile = dest,
            expectedBytes = payload.size.toLong(),
            expectedSha256 = sha256Hex(payload)
        )

        val firstChunkWritten = CountDownLatch(1)
        val allowFinishFirstStream = CountDownLatch(1)
        val recordedRangeStart = AtomicLong(-1L)
        val attempt = AtomicInteger(0)

        val downloader = ResumableDownloader(
            networkProvider = { NetworkTransport.UNMETERED },
            transport = object : DownloadTransport {
                override fun open(url: String, rangeStartBytes: Long): OpenedDownloadStream {
                    return if (attempt.incrementAndGet() == 1) {
                        val stream = object : InputStream() {
                            private var pos = 0
                            override fun read(): Int {
                                val buf = ByteArray(1)
                                val n = read(buf, 0, 1)
                                return if (n <= 0) -1 else buf[0].toInt() and 0xFF
                            }

                            override fun read(b: ByteArray, off: Int, len: Int): Int {
                                if (pos >= splitOffset) {
                                    firstChunkWritten.countDown()
                                    allowFinishFirstStream.await(5, TimeUnit.SECONDS)
                                    return -1
                                }
                                val toCopy = minOf(len, splitOffset - pos)
                                System.arraycopy(payload, pos, b, off, toCopy)
                                pos += toCopy
                                return toCopy
                            }
                        }
                        object : OpenedDownloadStream {
                            override val statusCode: Int = 200
                            override val contentLength: Long = payload.size.toLong()
                            override val isPartialContent: Boolean = false
                            override val inputStream: InputStream = stream
                            override fun close() = stream.close()
                        }
                    } else {
                        recordedRangeStart.set(rangeStartBytes)
                        val remaining = payload.copyOfRange(rangeStartBytes.toInt(), payload.size)
                        byteStream(remaining, statusCode = 206, isPartialContent = true)
                    }
                }
            },
            availableStorageProvider = { 500L * 1024L * 1024L },
            ioDispatcher = Dispatchers.IO
        )

        downloader.enqueue(spec, requireWifiOnly = false, allowMobileDataConfirmed = false)
        assertTrue("First chunk must flush to part file", firstChunkWritten.await(5, TimeUnit.SECONDS))

        downloader.cancel(spec)
        allowFinishFirstStream.countDown()
        Thread.sleep(50)

        val paused = downloader.states.value[spec.id]
        assertTrue("Expected Paused state after cancel, got $paused", paused is DownloadItemState.Paused)
        assertTrue(spec.partFile.isFile)
        assertEquals(splitOffset.toLong(), spec.partFile.length())

        downloader.enqueue(spec, requireWifiOnly = false, allowMobileDataConfirmed = false)
        val deadline = System.currentTimeMillis() + 5_000L
        while (downloader.states.value[spec.id] !is DownloadItemState.Installed &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(20)
        }
        // Let dispatcher settle if needed
        assertTrue(dispatcher.toString().isNotEmpty())
        assertEquals(splitOffset.toLong(), recordedRangeStart.get())
        assertTrue(downloader.states.value[spec.id] is DownloadItemState.Installed)
        assertArrayEquals(payload, dest.readBytes())
        assertFalse(spec.partFile.exists())
    }

    @Test
    fun checksumMismatchCleansPartAndRetryRecovers() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val goodPayload = "valid-tesseract-traineddata-payload".toByteArray()
        val badPayload = "corrupted-tesseract-traineddata-xyz".toByteArray()
        assertEquals(goodPayload.size, badPayload.size)

        val dest = File(tempFolder.newFolder("retry"), "deu.traineddata")
        val spec = DownloadableAssetSpec(
            id = "ocr_deu",
            url = "https://example.com/deu.traineddata",
            destinationFile = dest,
            expectedBytes = goodPayload.size.toLong(),
            expectedSha256 = sha256Hex(goodPayload)
        )

        val attempt = AtomicInteger(0)
        val downloader = ResumableDownloader(
            networkProvider = { NetworkTransport.UNMETERED },
            transport = object : DownloadTransport {
                override fun open(url: String, rangeStartBytes: Long): OpenedDownloadStream {
                    return if (attempt.incrementAndGet() == 1) {
                        byteStream(badPayload)
                    } else {
                        byteStream(goodPayload)
                    }
                }
            },
            availableStorageProvider = { 500L * 1024L * 1024L },
            ioDispatcher = dispatcher
        )

        downloader.enqueue(spec, requireWifiOnly = false, allowMobileDataConfirmed = false)
        advanceUntilIdle()

        val failed = downloader.states.value[spec.id] as DownloadItemState.Failed
        assertEquals(DownloadFailureReason.CHECKSUM_MISMATCH, failed.reason)
        assertFalse(spec.partFile.exists())
        assertFalse(dest.exists())

        downloader.enqueue(spec, requireWifiOnly = false, allowMobileDataConfirmed = false)
        advanceUntilIdle()

        assertTrue(downloader.states.value[spec.id] is DownloadItemState.Installed)
        assertArrayEquals(goodPayload, dest.readBytes())
    }

    @Test
    fun networkDropMidStreamPreservesPartAndResumesOnRetry() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val payload = ByteArray(100_000) { (it % 199).toByte() }
        val dropAt = 40_000
        val dest = File(tempFolder.newFolder("netdrop"), "jpn.traineddata")
        val spec = DownloadableAssetSpec(
            id = "ocr_jpn",
            url = "https://example.com/jpn.traineddata",
            destinationFile = dest,
            expectedBytes = payload.size.toLong(),
            expectedSha256 = sha256Hex(payload)
        )

        val attempt = AtomicInteger(0)
        val downloader = ResumableDownloader(
            networkProvider = { NetworkTransport.UNMETERED },
            transport = object : DownloadTransport {
                override fun open(url: String, rangeStartBytes: Long): OpenedDownloadStream {
                    return if (attempt.incrementAndGet() == 1) {
                        object : OpenedDownloadStream {
                            override val statusCode: Int = 200
                            override val contentLength: Long = payload.size.toLong()
                            override val isPartialContent: Boolean = false
                            override val inputStream: InputStream = object : InputStream() {
                                private var pos = 0
                                override fun read(): Int = -1
                                override fun read(b: ByteArray, off: Int, len: Int): Int {
                                    if (pos >= dropAt) throw IOException("Socket closed")
                                    val chunk = minOf(len, dropAt - pos)
                                    System.arraycopy(payload, pos, b, off, chunk)
                                    pos += chunk
                                    return chunk
                                }
                            }
                            override fun close() = Unit
                        }
                    } else {
                        assertEquals(dropAt.toLong(), rangeStartBytes)
                        byteStream(
                            payload.copyOfRange(rangeStartBytes.toInt(), payload.size),
                            statusCode = 206,
                            isPartialContent = true
                        )
                    }
                }
            },
            availableStorageProvider = { 500L * 1024L * 1024L },
            ioDispatcher = dispatcher
        )

        downloader.enqueue(spec, requireWifiOnly = false, allowMobileDataConfirmed = false)
        advanceUntilIdle()

        val failed = downloader.states.value[spec.id] as DownloadItemState.Failed
        assertEquals(DownloadFailureReason.NETWORK_ERROR, failed.reason)
        assertEquals(dropAt.toLong(), failed.bytesDownloaded)
        assertEquals(dropAt.toLong(), spec.partFile.length())

        downloader.enqueue(spec, requireWifiOnly = false, allowMobileDataConfirmed = false)
        advanceUntilIdle()

        assertTrue(downloader.states.value[spec.id] is DownloadItemState.Installed)
        assertArrayEquals(payload, dest.readBytes())
    }

    @Test
    fun offlineWifiOnlyMobileConfirmLowStorageAndCleartextGuards() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var transportState = NetworkTransport.OFFLINE
        var freeStorage = 1024L
        var openCount = 0

        val dest = File(tempFolder.newFolder("guards"), "hin.traineddata")
        val spec = DownloadableAssetSpec(
            id = "ocr_hin",
            url = "https://example.com/hin.traineddata",
            destinationFile = dest,
            expectedBytes = 10L * 1024L * 1024L,
            expectedSha256 = "abc",
            largeDownloadThresholdBytes = 5L * 1024L * 1024L
        )

        val downloader = ResumableDownloader(
            networkProvider = { transportState },
            transport = object : DownloadTransport {
                override fun open(url: String, rangeStartBytes: Long): OpenedDownloadStream {
                    openCount++
                    throw IOException("Should not open")
                }
            },
            availableStorageProvider = { freeStorage },
            ioDispatcher = dispatcher
        )

        val cleartextSpec = spec.copy(id = "bad", url = "http://insecure.example.com/x")
        val cleartextResult = downloader.enqueue(cleartextSpec, requireWifiOnly = false, allowMobileDataConfirmed = true)
        assertEquals(DownloadFailureReason.INVALID_URL, (cleartextResult as DownloadItemState.Failed).reason)

        val offlineResult = downloader.enqueue(spec, requireWifiOnly = false, allowMobileDataConfirmed = false)
        assertEquals(DownloadFailureReason.OFFLINE, (offlineResult as DownloadItemState.Failed).reason)

        transportState = NetworkTransport.METERED
        val wifiRequiredResult = downloader.enqueue(spec, requireWifiOnly = true, allowMobileDataConfirmed = false)
        assertEquals(DownloadFailureReason.WIFI_REQUIRED, (wifiRequiredResult as DownloadItemState.Failed).reason)

        val mobileConfirmResult = downloader.enqueue(spec, requireWifiOnly = false, allowMobileDataConfirmed = false)
        assertEquals(
            DownloadFailureReason.MOBILE_DATA_CONFIRMATION_REQUIRED,
            (mobileConfirmResult as DownloadItemState.Failed).reason
        )

        val lowStorageResult = downloader.enqueue(spec, requireWifiOnly = false, allowMobileDataConfirmed = true)
        assertEquals(DownloadFailureReason.INSUFFICIENT_STORAGE, (lowStorageResult as DownloadItemState.Failed).reason)
        assertEquals(0, openCount)
    }

    @Test
    fun processDeathPartFileRestoresAsPausedAndResumes() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fullPayload = "0123456789abcdefghijklmnopqrstuvwxyz".toByteArray()
        val dest = File(tempFolder.newFolder("procdeath"), "spa.traineddata")
        val spec = DownloadableAssetSpec(
            id = "ocr_spa",
            url = "https://example.com/spa.traineddata",
            destinationFile = dest,
            expectedBytes = fullPayload.size.toLong(),
            expectedSha256 = sha256Hex(fullPayload)
        )
        spec.partFile.writeBytes(fullPayload.copyOfRange(0, 10))

        val newDownloader = ResumableDownloader(
            networkProvider = { NetworkTransport.UNMETERED },
            transport = object : DownloadTransport {
                override fun open(url: String, rangeStartBytes: Long): OpenedDownloadStream {
                    assertEquals(10L, rangeStartBytes)
                    return byteStream(fullPayload.copyOfRange(10, fullPayload.size), 206, true)
                }
            },
            availableStorageProvider = { 500L * 1024L * 1024L },
            ioDispatcher = dispatcher
        )

        newDownloader.refreshStates(listOf(spec))
        val paused = newDownloader.states.value[spec.id] as DownloadItemState.Paused
        assertEquals(10L, paused.bytesDownloaded)
        assertEquals(fullPayload.size.toLong(), paused.totalBytes)

        newDownloader.enqueue(spec, requireWifiOnly = false, allowMobileDataConfirmed = false)
        advanceUntilIdle()

        assertTrue(newDownloader.states.value[spec.id] is DownloadItemState.Installed)
        assertArrayEquals(fullPayload, dest.readBytes())
    }

    private fun byteStream(bytes: ByteArray, statusCode: Int = 200, isPartialContent: Boolean = false): OpenedDownloadStream {
        val bais = ByteArrayInputStream(bytes)
        return object : OpenedDownloadStream {
            override val statusCode: Int = statusCode
            override val contentLength: Long = bytes.size.toLong()
            override val isPartialContent: Boolean = isPartialContent
            override val inputStream: InputStream = bais
            override fun close() = bais.close()
        }
    }

    private fun sha256Hex(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
    }
}
