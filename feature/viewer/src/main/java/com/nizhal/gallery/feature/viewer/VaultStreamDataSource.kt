package com.nizhal.gallery.feature.viewer

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import com.nizhal.gallery.core.security.VaultRandomAccessReader
import java.io.IOException

/**
 * Media3 [BaseDataSource] that streams `NZL3` and `NZL4` encrypted vault videos via
 * [VaultRandomAccessReader] without writing plaintext video files to disk.
 */
@OptIn(UnstableApi::class)
internal class VaultStreamDataSource(
    private val opener: () -> VaultRandomAccessReader?
) : BaseDataSource(/* isNetwork = */ false) {
    private var reader: VaultRandomAccessReader? = null
    private var openedUri: Uri? = null
    private var readPos: Long = 0L
    private var bytesRemaining: Long = 0L
    private var opened: Boolean = false

    override fun open(dataSpec: DataSpec): Long {
        openedUri = dataSpec.uri
        transferInitializing(dataSpec)
        val r = opener() ?: throw IOException("Unable to open encrypted vault video stream")
        reader = r
        readPos = dataSpec.position
        if (readPos < 0L || readPos > r.totalPlainSize) {
            runCatching { r.close() }
            reader = null
            throw IOException("Seek offset out of range for encrypted vault stream: $readPos")
        }
        val available = r.totalPlainSize - readPos
        bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            minOf(dataSpec.length, available)
        } else {
            available
        }
        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, readLength: Int): Int {
        if (readLength == 0) return 0
        if (bytesRemaining <= 0L) return C.RESULT_END_OF_INPUT
        val r = reader ?: return C.RESULT_END_OF_INPUT
        val toRead = minOf(readLength.toLong(), bytesRemaining).toInt()
        val n = try {
            r.readAt(readPos, buffer, offset, toRead)
        } catch (t: Throwable) {
            throw IOException("Failed to decrypt video chunk", t)
        }
        if (n < 0) {
            throw IOException("Unexpected end of authenticated vault video stream")
        }
        readPos += n.toLong()
        bytesRemaining -= n.toLong()
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = openedUri

    override fun close() {
        openedUri = null
        try {
            reader?.close()
        } finally {
            reader = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }
}
