package com.nizhal.gallery.core.media.repository

import android.os.Build
import android.os.StatFs
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.annotation.VisibleForTesting
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal interface TrashMasterKeyProvider {
    fun getOrCreateKey(): SecretKey
}

private object AndroidTrashMasterKeyProvider : TrashMasterKeyProvider {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val TRASH_KEY_ALIAS = "nizhal_trash_aes256_gcm_key"

    @Volatile
    private var robolectricFallbackKey: SecretKey? = null

    @Synchronized
    override fun getOrCreateKey(): SecretKey {
        if ("robolectric".equals(Build.FINGERPRINT, ignoreCase = true)) {
            robolectricFallbackKey?.let { return it }
            val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
            return SecretKeySpec(raw, "AES").also { robolectricFallbackKey = it }
        }
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(TRASH_KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            TRASH_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }
}

internal object TrashCryptoEnvelope {
    const val DEFAULT_TRASH_QUOTA_BYTES = 1_073_741_824L // 1 GiB minimum default
    const val MAX_TRASH_QUOTA_BYTES = 17_179_869_184L // 16 GiB upper cap
    const val MIN_TRASH_FREE_BUFFER_BYTES = 524_288L // 512 KiB
    const val LARGE_TRASH_FREE_BUFFER_BYTES = 134_217_728L // 128 MiB
    const val LARGE_MEDIA_THRESHOLD_BYTES = 52_428_800L // 50 MiB
    const val MAX_INLINE_VIDEO_THUMB_DECRYPT_BYTES = 67_108_864L // 64 MiB
    const val DEFAULT_TRASH_RETENTION_DAYS = 30

    private val ENVELOPE_MAGIC = byteArrayOf('N'.code.toByte(), 'Z'.code.toByte(), 'L'.code.toByte(), 'T'.code.toByte())
    private val FOOTER_MAGIC = byteArrayOf('N'.code.toByte(), 'Z'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte())
    private val FOOTER_AAD_TAG = "NZLT_V2_FOOTER".toByteArray(Charsets.US_ASCII)
    private val KEY_WRAP_AAD_V2 = "NZLT_V2_KEY".toByteArray(Charsets.US_ASCII)

    private const val CHUNKED_VERSION_2 = 2
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val GCM_TAG_BYTES = 16
    private const val GCM_NONCE_BYTES = 12
    internal const val CHUNK_PLAIN_SIZE = 1_048_576 // 1 MiB fixed streaming chunk buffer
    private const val STREAM_BUFFER_SIZE = 131_072
    private const val SECURE_WIPE_BYTES = 65_536L
    private const val FOOTER_SENTINEL = -1

    private val secureRandom = SecureRandom()

    @Volatile
    private var keyProvider: TrashMasterKeyProvider = AndroidTrashMasterKeyProvider

    @VisibleForTesting
    internal fun setKeyProviderForTest(provider: TrashMasterKeyProvider?) {
        keyProvider = provider ?: AndroidTrashMasterKeyProvider
    }

    /**
     * Streams [input] into [destFile] using chunked NZLT v2 authenticated encryption (1 MiB AES-256-GCM chunks)
     * so multi-gigabyte videos encrypt with constant ~2 MiB heap overhead.
     */
    fun encryptStreamToFile(input: InputStream, destFile: File): Long {
        val rawDataKey = ByteArray(32).also { secureRandom.nextBytes(it) }
        val dataKey = SecretKeySpec(rawDataKey, "AES")
        val wrappedKey: ByteArray
        val wrapIv: ByteArray
        try {
            val masterKey = keyProvider.getOrCreateKey()
            val wrapCipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
                init(Cipher.ENCRYPT_MODE, masterKey)
                updateAAD(KEY_WRAP_AAD_V2)
            }
            wrapIv = wrapCipher.iv
            wrappedKey = wrapCipher.doFinal(rawDataKey)
        } finally {
            rawDataKey.fill(0)
        }

        val baseNonce = ByteArray(GCM_NONCE_BYTES).also { secureRandom.nextBytes(it) }
        val headerBytes = ByteArrayOutputStream().apply {
            DataOutputStream(this).use { hdr ->
                hdr.write(ENVELOPE_MAGIC)
                hdr.writeByte(CHUNKED_VERSION_2)
                hdr.writeByte(wrapIv.size)
                hdr.write(wrapIv)
                hdr.writeShort(wrappedKey.size)
                hdr.write(wrappedKey)
                hdr.write(baseNonce)
                hdr.writeInt(CHUNK_PLAIN_SIZE)
                hdr.flush()
            }
        }.toByteArray()
        val headerHash = MessageDigest.getInstance("SHA-256").digest(headerBytes)

        val plainBuf = ByteArray(CHUNK_PLAIN_SIZE)
        val cipherBuf = ByteArray(CHUNK_PLAIN_SIZE + GCM_TAG_BYTES + 32)
        val chunkCipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        var totalPlainBytes = 0L
        var chunkIndex = 0L

        try {
            BufferedOutputStream(FileOutputStream(destFile), STREAM_BUFFER_SIZE).use { bos ->
                val dos = DataOutputStream(bos)
                dos.write(headerBytes)

                // Read with 1-chunk lookahead so we authenticate isFinalChunk before writing EOF sentinel
                var currentRead = readFullChunk(input, plainBuf)
                if (currentRead == 0) {
                    val chunkNonce = deriveChunkNonce(baseNonce, 0L)
                    chunkCipher.init(Cipher.ENCRYPT_MODE, dataKey, GCMParameterSpec(GCM_TAG_BITS, chunkNonce))
                    chunkCipher.updateAAD(buildChunkAad(headerHash, 0L, isFinal = true))
                    val written = chunkCipher.doFinal(plainBuf, 0, 0, cipherBuf, 0)
                    dos.writeInt(0)
                    dos.write(cipherBuf, 0, written)
                    chunkIndex = 1L
                } else {
                    val nextBuf = ByteArray(CHUNK_PLAIN_SIZE)
                    try {
                        while (currentRead > 0) {
                            val nextRead = if (currentRead == CHUNK_PLAIN_SIZE) {
                                readFullChunk(input, nextBuf)
                            } else {
                                0
                            }
                            val isFinal = nextRead == 0
                            val chunkNonce = deriveChunkNonce(baseNonce, chunkIndex)
                            chunkCipher.init(Cipher.ENCRYPT_MODE, dataKey, GCMParameterSpec(GCM_TAG_BITS, chunkNonce))
                            chunkCipher.updateAAD(buildChunkAad(headerHash, chunkIndex, isFinal))
                            val written = chunkCipher.doFinal(plainBuf, 0, currentRead, cipherBuf, 0)
                            dos.writeInt(currentRead)
                            dos.write(cipherBuf, 0, written)
                            totalPlainBytes += currentRead.toLong()
                            chunkIndex += 1L

                            if (nextRead > 0) {
                                System.arraycopy(nextBuf, 0, plainBuf, 0, nextRead)
                            }
                            currentRead = nextRead
                        }
                    } finally {
                        nextBuf.fill(0)
                    }
                }

                // Authenticated footer binds totalPlainBytes and chunkCount to prevent truncation/extension
                val footerNonce = ByteArray(GCM_NONCE_BYTES).also { secureRandom.nextBytes(it) }
                val footerPayload = ByteBuffer.allocate(16)
                    .putLong(totalPlainBytes)
                    .putLong(chunkIndex)
                    .array()
                val footerAad = ByteArray(headerHash.size + FOOTER_AAD_TAG.size).apply {
                    System.arraycopy(headerHash, 0, this, 0, headerHash.size)
                    System.arraycopy(FOOTER_AAD_TAG, 0, this, headerHash.size, FOOTER_AAD_TAG.size)
                }
                chunkCipher.init(Cipher.ENCRYPT_MODE, dataKey, GCMParameterSpec(GCM_TAG_BITS, footerNonce))
                chunkCipher.updateAAD(footerAad)
                val sealedFooter = chunkCipher.doFinal(footerPayload)

                dos.writeInt(FOOTER_SENTINEL)
                dos.write(FOOTER_MAGIC)
                dos.write(footerNonce)
                dos.writeShort(sealedFooter.size)
                dos.write(sealedFooter)
                dos.flush()
            }
        } finally {
            plainBuf.fill(0)
            cipherBuf.fill(0)
        }
        return totalPlainBytes
    }

    fun decryptFileToStream(sourceFile: File, output: OutputStream) {
        BufferedInputStream(FileInputStream(sourceFile), STREAM_BUFFER_SIZE).use { bis ->
            val headerProbe = ByteArray(4)
            bis.mark(16)
            val probeRead = bis.read(headerProbe)
            if (probeRead == 4 && headerProbe.contentEquals(ENVELOPE_MAGIC)) {
                val marker = bis.read()
                require(marker >= 0) { "Corrupt trash header marker" }
                if (marker == CHUNKED_VERSION_2) {
                    decryptChunkedV2(bis, output)
                } else {
                    decryptLegacyV1(bis, marker, output)
                }
            } else {
                // Backwards compatibility: restore legacy plaintext trash file created prior to NZLT
                bis.reset()
                bis.copyTo(output, STREAM_BUFFER_SIZE)
            }
        }
    }

    private fun decryptChunkedV2(bis: BufferedInputStream, output: OutputStream) {
        val dis = DataInputStream(bis)
        val wrapIvLen = dis.readUnsignedByte()
        require(wrapIvLen in 12..16) { "Corrupt trash v2 wrap IV" }
        val wrapIv = ByteArray(wrapIvLen)
        dis.readFully(wrapIv)

        val wrappedLen = dis.readUnsignedShort()
        require(wrappedLen in 32..128) { "Corrupt trash v2 wrapped key" }
        val wrappedKey = ByteArray(wrappedLen)
        dis.readFully(wrappedKey)

        val baseNonce = ByteArray(GCM_NONCE_BYTES)
        dis.readFully(baseNonce)
        val chunkPlainSize = dis.readInt()
        require(chunkPlainSize in 4096..4_194_304) { "Invalid trash chunk size: $chunkPlainSize" }

        val headerBytes = ByteArrayOutputStream().apply {
            DataOutputStream(this).use { hdr ->
                hdr.write(ENVELOPE_MAGIC)
                hdr.writeByte(CHUNKED_VERSION_2)
                hdr.writeByte(wrapIvLen)
                hdr.write(wrapIv)
                hdr.writeShort(wrappedLen)
                hdr.write(wrappedKey)
                hdr.write(baseNonce)
                hdr.writeInt(chunkPlainSize)
                hdr.flush()
            }
        }.toByteArray()
        val headerHash = MessageDigest.getInstance("SHA-256").digest(headerBytes)

        val rawDataKey = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, keyProvider.getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, wrapIv))
            updateAAD(KEY_WRAP_AAD_V2)
        }.doFinal(wrappedKey)
        val dataKey = SecretKeySpec(rawDataKey, "AES")
        rawDataKey.fill(0)

        val cipherBuf = ByteArray(chunkPlainSize + GCM_TAG_BYTES)
        val plainBuf = ByteArray(chunkPlainSize + 32)
        val chunkCipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        var chunkIndex = 0L
        var totalPlainBytes = 0L

        try {
            var pendingPlainLen = dis.readInt()
            if (pendingPlainLen == FOOTER_SENTINEL) {
                throw IllegalArgumentException("Truncated NZLT v2 archive with zero chunks")
            }
            while (pendingPlainLen != FOOTER_SENTINEL) {
                require(pendingPlainLen in 0..chunkPlainSize) { "Corrupt NZLT v2 chunk length: $pendingPlainLen" }
                val cipherLen = pendingPlainLen + GCM_TAG_BYTES
                dis.readFully(cipherBuf, 0, cipherLen)

                val nextMarker = dis.readInt()
                val isFinal = nextMarker == FOOTER_SENTINEL

                val chunkNonce = deriveChunkNonce(baseNonce, chunkIndex)
                chunkCipher.init(Cipher.DECRYPT_MODE, dataKey, GCMParameterSpec(GCM_TAG_BITS, chunkNonce))
                chunkCipher.updateAAD(buildChunkAad(headerHash, chunkIndex, isFinal))
                val decryptedLen = chunkCipher.doFinal(cipherBuf, 0, cipherLen, plainBuf, 0)
                require(decryptedLen == pendingPlainLen) { "Unexpected decrypted chunk size" }
                if (decryptedLen > 0) {
                    output.write(plainBuf, 0, decryptedLen)
                    totalPlainBytes += decryptedLen.toLong()
                }
                chunkIndex += 1L
                pendingPlainLen = nextMarker
            }

            val footerMagic = ByteArray(FOOTER_MAGIC.size)
            dis.readFully(footerMagic)
            require(footerMagic.contentEquals(FOOTER_MAGIC)) { "Invalid NZLT v2 footer magic" }
            val footerNonce = ByteArray(GCM_NONCE_BYTES)
            dis.readFully(footerNonce)
            val sealedFooterLen = dis.readUnsignedShort()
            require(sealedFooterLen in 32..128) { "Invalid NZLT v2 footer length" }
            val sealedFooter = ByteArray(sealedFooterLen)
            dis.readFully(sealedFooter)

            val footerAad = ByteArray(headerHash.size + FOOTER_AAD_TAG.size).apply {
                System.arraycopy(headerHash, 0, this, 0, headerHash.size)
                System.arraycopy(FOOTER_AAD_TAG, 0, this, headerHash.size, FOOTER_AAD_TAG.size)
            }
            chunkCipher.init(Cipher.DECRYPT_MODE, dataKey, GCMParameterSpec(GCM_TAG_BITS, footerNonce))
            chunkCipher.updateAAD(footerAad)
            val footerPlain = chunkCipher.doFinal(sealedFooter)
            require(footerPlain.size == 16) { "Invalid NZLT v2 footer payload" }
            val buf = ByteBuffer.wrap(footerPlain)
            val expectedTotalPlain = buf.long
            val expectedChunkCount = buf.long
            require(expectedTotalPlain == totalPlainBytes && expectedChunkCount == chunkIndex) {
                "NZLT v2 archive length or chunk count mismatch"
            }
        } finally {
            cipherBuf.fill(0)
            plainBuf.fill(0)
        }
    }

    private fun decryptLegacyV1(bis: BufferedInputStream, wrapIvLen: Int, output: OutputStream) {
        val dis = DataInputStream(bis)
        require(wrapIvLen in 12..16) { "Corrupt trash wrap IV" }
        val wrapIv = ByteArray(wrapIvLen)
        dis.readFully(wrapIv)

        val wrappedLen = dis.readUnsignedShort()
        require(wrappedLen in 32..128) { "Corrupt trash wrapped key" }
        val wrappedKey = ByteArray(wrappedLen)
        dis.readFully(wrappedKey)

        val rawDataKey = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, keyProvider.getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, wrapIv))
        }.doFinal(wrappedKey)
        val dataKey = SecretKeySpec(rawDataKey, "AES")
        rawDataKey.fill(0)

        val dataIvLen = dis.readUnsignedByte()
        require(dataIvLen in 12..16) { "Corrupt trash data IV" }
        val dataIv = ByteArray(dataIvLen)
        dis.readFully(dataIv)

        val payloadCipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, dataKey, GCMParameterSpec(GCM_TAG_BITS, dataIv))
        }
        transformStream(bis, output, payloadCipher)
    }

    fun secureDeleteFile(file: File): Boolean {
        if (!file.exists()) return true
        if (file.isFile) {
            runCatching {
                val len = file.length()
                if (len > 0L) {
                    val wipeLen = minOf(len, SECURE_WIPE_BYTES).toInt()
                    val zeros = ByteArray(wipeLen)
                    RandomAccessFile(file, "rw").use { raf ->
                        raf.seek(0L)
                        raf.write(zeros)
                        raf.fd.sync()
                        raf.setLength(0L)
                    }
                }
            }
        }
        return file.delete()
    }

    fun sidecarThumbFileFor(trashFile: File): File = File("${trashFile.absolutePath}.thumb")

    fun computeTrashQuotaBytes(totalStorageBytes: Long, overrideBytes: Long? = null): Long {
        if (overrideBytes != null) return overrideBytes
        if (totalStorageBytes <= 0L) return DEFAULT_TRASH_QUOTA_BYTES
        return (totalStorageBytes / 4L).coerceIn(DEFAULT_TRASH_QUOTA_BYTES, MAX_TRASH_QUOTA_BYTES)
    }

    fun computeRequiredFreeBufferBytes(batchBytes: Long): Long = if (batchBytes >= LARGE_MEDIA_THRESHOLD_BYTES) {
        LARGE_TRASH_FREE_BUFFER_BYTES
    } else {
        MIN_TRASH_FREE_BUFFER_BYTES
    }

    fun queryTotalBytes(dir: File): Long = runCatching {
        dir.mkdirs()
        val statBytes = StatFs(dir.absolutePath).totalBytes
        if ("robolectric".equals(Build.FINGERPRINT, ignoreCase = true) && statBytes == 0L) {
            dir.totalSpace.takeIf { it > 0L } ?: 0L
        } else {
            statBytes
        }
    }.getOrDefault(0L)

    fun queryAvailableBytes(dir: File): Long = runCatching {
        dir.mkdirs()
        val statBytes = StatFs(dir.absolutePath).availableBytes
        if ("robolectric".equals(Build.FINGERPRINT, ignoreCase = true) && statBytes == 0L) {
            dir.usableSpace.takeIf { it > 0L } ?: Long.MAX_VALUE
        } else {
            statBytes
        }
    }.getOrDefault(Long.MAX_VALUE)

    private fun readFullChunk(input: InputStream, dst: ByteArray): Int {
        var total = 0
        while (total < dst.size) {
            val read = input.read(dst, total, dst.size - total)
            if (read < 0) break
            total += read
        }
        return total
    }

    private fun deriveChunkNonce(baseNonce: ByteArray, chunkIndex: Long): ByteArray {
        val nonce = baseNonce.copyOf()
        for (i in 0 until 8) {
            val shift = (7 - i) * 8
            nonce[4 + i] = (nonce[4 + i].toInt() xor ((chunkIndex ushr shift).toInt() and 0xFF)).toByte()
        }
        return nonce
    }

    private fun buildChunkAad(headerHash: ByteArray, chunkIndex: Long, isFinal: Boolean): ByteArray {
        return ByteBuffer.allocate(headerHash.size + 9)
            .put(headerHash)
            .putLong(chunkIndex)
            .put(if (isFinal) 1.toByte() else 0.toByte())
            .array()
    }

    private fun transformStream(input: InputStream, output: OutputStream, cipher: Cipher): Long {
        var total = 0L
        val inBuf = ByteArray(STREAM_BUFFER_SIZE)
        var outBuf = ByteArray(maxOf(cipher.getOutputSize(STREAM_BUFFER_SIZE), STREAM_BUFFER_SIZE + 64))
        while (true) {
            val read = input.read(inBuf)
            if (read < 0) break
            if (read == 0) continue
            total += read.toLong()
            val needed = maxOf(cipher.getOutputSize(read), read + 64)
            if (outBuf.size < needed) outBuf = ByteArray(needed)
            val written = cipher.update(inBuf, 0, read, outBuf, 0)
            if (written > 0) output.write(outBuf, 0, written)
        }
        val tailNeeded = maxOf(cipher.getOutputSize(0), 64)
        if (outBuf.size < tailNeeded) outBuf = ByteArray(tailNeeded)
        val tailWritten = cipher.doFinal(outBuf, 0)
        if (tailWritten > 0) output.write(outBuf, 0, tailWritten)
        return total
    }
}
