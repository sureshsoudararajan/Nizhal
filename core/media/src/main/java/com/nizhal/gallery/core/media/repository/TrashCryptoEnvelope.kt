package com.nizhal.gallery.core.media.repository

import android.os.Build
import android.os.StatFs
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.annotation.VisibleForTesting
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.security.KeyStore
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
    const val DEFAULT_TRASH_QUOTA_BYTES = 1_073_741_824L // 1 GiB
    const val DEFAULT_TRASH_RETENTION_DAYS = 30

    private val ENVELOPE_MAGIC = byteArrayOf('N'.code.toByte(), 'Z'.code.toByte(), 'L'.code.toByte(), 'T'.code.toByte())
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val STREAM_BUFFER_SIZE = 131_072
    private const val SECURE_WIPE_BYTES = 65_536L

    private val secureRandom = SecureRandom()

    @Volatile
    private var keyProvider: TrashMasterKeyProvider = AndroidTrashMasterKeyProvider

    @VisibleForTesting
    internal fun setKeyProviderForTest(provider: TrashMasterKeyProvider?) {
        keyProvider = provider ?: AndroidTrashMasterKeyProvider
    }

    fun encryptStreamToFile(input: InputStream, destFile: File): Long {
        val rawDataKey = ByteArray(32).also { secureRandom.nextBytes(it) }
        val dataKey = SecretKeySpec(rawDataKey, "AES")
        val masterKey = keyProvider.getOrCreateKey()
        val wrapCipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, masterKey)
        }
        val wrapIv = wrapCipher.iv
        val wrappedKey = wrapCipher.doFinal(rawDataKey)
        rawDataKey.fill(0)

        val payloadCipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, dataKey)
        }
        val dataIv = payloadCipher.iv

        var plainBytesWritten = 0L
        BufferedOutputStream(FileOutputStream(destFile), STREAM_BUFFER_SIZE).use { bos ->
            val dos = DataOutputStream(bos)
            dos.write(ENVELOPE_MAGIC)
            dos.writeByte(wrapIv.size)
            dos.write(wrapIv)
            dos.writeShort(wrappedKey.size)
            dos.write(wrappedKey)
            dos.writeByte(dataIv.size)
            dos.write(dataIv)
            dos.flush()
            plainBytesWritten = transformStream(input, bos, payloadCipher)
            bos.flush()
        }
        return plainBytesWritten
    }

    fun decryptFileToStream(sourceFile: File, output: OutputStream) {
        BufferedInputStream(FileInputStream(sourceFile), STREAM_BUFFER_SIZE).use { bis ->
            val headerProbe = ByteArray(4)
            bis.mark(8)
            val probeRead = bis.read(headerProbe)
            if (probeRead == 4 && headerProbe.contentEquals(ENVELOPE_MAGIC)) {
                val dis = DataInputStream(bis)
                val wrapIvLen = dis.readUnsignedByte()
                require(wrapIvLen in 12..16) { "Corrupt trash wrap IV" }
                val wrapIv = ByteArray(wrapIvLen)
                dis.readFully(wrapIv)

                val wrappedLen = dis.readUnsignedShort()
                require(wrappedLen in 32..128) { "Corrupt trash wrapped key" }
                val wrappedKey = ByteArray(wrappedLen)
                dis.readFully(wrappedKey)

                val rawDataKey = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
                    init(Cipher.DECRYPT_MODE, keyProvider.getOrCreateKey(), GCMParameterSpec(128, wrapIv))
                }.doFinal(wrappedKey)
                val dataKey = SecretKeySpec(rawDataKey, "AES")
                rawDataKey.fill(0)

                val dataIvLen = dis.readUnsignedByte()
                require(dataIvLen in 12..16) { "Corrupt trash data IV" }
                val dataIv = ByteArray(dataIvLen)
                dis.readFully(dataIv)

                val payloadCipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
                    init(Cipher.DECRYPT_MODE, dataKey, GCMParameterSpec(128, dataIv))
                }
                transformStream(bis, output, payloadCipher)
            } else {
                // Backwards compatibility: restore legacy plaintext trash file created prior to NZLT
                bis.reset()
                bis.copyTo(output, STREAM_BUFFER_SIZE)
            }
        }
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

    fun queryAvailableBytes(dir: File): Long = runCatching {
        dir.mkdirs()
        val statBytes = StatFs(dir.absolutePath).availableBytes
        if ("robolectric".equals(Build.FINGERPRINT, ignoreCase = true) && statBytes == 0L) {
            dir.usableSpace.takeIf { it > 0L } ?: Long.MAX_VALUE
        } else {
            statBytes
        }
    }.getOrDefault(Long.MAX_VALUE)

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
