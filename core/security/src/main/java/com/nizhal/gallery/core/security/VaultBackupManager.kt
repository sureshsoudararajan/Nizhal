package com.nizhal.gallery.core.security

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.annotation.VisibleForTesting
import com.nizhal.gallery.core.common.suspendRunCatching
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class VaultBackupSummary(val entryCount: Int, val totalPlainBytes: Long)

data class VaultBackupInspection(
    val formatVersion: Int,
    val entryCount: Int,
    val totalPlainBytes: Long,
    val existingVaultCount: Int,
    val availableStorageBytes: Long,
    val requiredStorageBytes: Long,
    val createdAtEpochMs: Long
) {
    val hasSufficientStorage: Boolean
        get() = availableStorageBytes >= requiredStorageBytes
}

/**
 * Self-contained passphrase-protected encrypted vault backup and restore engine (`NZLB` v1).
 *
 * Security properties:
 * - Never relies on Android Keystore (survives app uninstall / reinstall / device change).
 * - Derives an AES-256 Key Encryption Key from user passphrase via PBKDF2-HMAC-SHA256 + 16-byte random salt.
 * - Protects a fresh random 256-bit Backup Master Key (`BMK`) inside the header with authenticated AES-GCM.
 * - Streams media payloads in 1 MiB AES-256-GCM chunks with entry/chunk/final AAD tags (~1 MiB heap).
 * - Verifies trailing EOF authentication before finalizing restore; rolls back partial entries on failure.
 */
@Singleton
class VaultBackupManager internal constructor(
    private val context: Context,
    private val vaultManager: VaultManager,
    private val appLockManager: AppLockManager,
    private val kdfIterations: Int = DEFAULT_PBKDF2_ITERATIONS
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        vaultManager: VaultManager,
        appLockManager: AppLockManager
    ) : this(
        context = context,
        vaultManager = vaultManager,
        appLockManager = appLockManager,
        kdfIterations = DEFAULT_PBKDF2_ITERATIONS
    )

    suspend fun exportBackup(destinationUri: Uri, passphrase: CharArray): Result<VaultBackupSummary> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            require(!appLockManager.isStoreCorrupted()) { "Lock store verification required before backup" }
            require(!appLockManager.hasPinConfigured() || appLockManager.isVaultUnlocked.value) {
                "Unlock Private Vault with your PIN or passphrase before exporting a backup"
            }
            require(passphrase.size >= MIN_BACKUP_PASSPHRASE_LENGTH) {
                "Backup passphrase must be at least $MIN_BACKUP_PASSPHRASE_LENGTH characters"
            }
            val items = vaultManager.listVaultEntitiesSnapshot()
            require(items.isNotEmpty()) { "Private Vault is empty; add media before exporting a backup" }

            var wroteCleanly = false
            try {
                val summary = context.contentResolver.openOutputStream(destinationUri, "w")?.use { rawOut ->
                    BufferedOutputStream(rawOut, STREAM_IO_BUFFER_BYTES).use { bos ->
                        val exported = writeEncryptedBackupStream(passphrase, bos)
                        bos.flush()
                        exported
                    }
                } ?: error("Unable to open backup destination")
                wroteCleanly = true
                summary
            } finally {
                passphrase.fill('\u0000')
                if (!wroteCleanly) {
                    runCatching { DocumentsContract.deleteDocument(context.contentResolver, destinationUri) }
                }
            }
        }
    }

    suspend fun inspectBackup(sourceUri: Uri, passphrase: CharArray): Result<VaultBackupInspection> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            try {
                require(passphrase.size >= MIN_BACKUP_PASSPHRASE_LENGTH) {
                    "Backup passphrase must be at least $MIN_BACKUP_PASSPHRASE_LENGTH characters"
                }
                context.contentResolver.openInputStream(sourceUri)?.use { rawIn ->
                    BufferedInputStream(rawIn, STREAM_IO_BUFFER_BYTES).use { bis ->
                        val header = readAndAuthenticateHeader(DataInputStream(bis), passphrase)
                        val existingCount = vaultManager.listVaultEntitiesSnapshot().size
                        val available = vaultManager.checkAvailableRestoreStorageBytes()
                        val required = estimateRequiredRestoreBytes(header.totalPlainBytes, header.entryCount)
                        VaultBackupInspection(
                            formatVersion = header.version,
                            entryCount = header.entryCount,
                            totalPlainBytes = header.totalPlainBytes,
                            existingVaultCount = existingCount,
                            availableStorageBytes = available,
                            requiredStorageBytes = required,
                            createdAtEpochMs = header.createdAtEpochMs
                        )
                    }
                } ?: error("Unable to read selected backup file")
            } finally {
                passphrase.fill('\u0000')
            }
        }
    }

    suspend fun restoreBackup(sourceUri: Uri, passphrase: CharArray): Result<VaultBackupSummary> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            require(!appLockManager.isStoreCorrupted()) { "Lock store verification required before restore" }
            require(!appLockManager.hasPinConfigured() || appLockManager.isVaultUnlocked.value) {
                "Unlock Private Vault with your PIN or passphrase before restoring a backup"
            }
            require(passphrase.size >= MIN_BACKUP_PASSPHRASE_LENGTH) {
                "Backup passphrase must be at least $MIN_BACKUP_PASSPHRASE_LENGTH characters"
            }

            try {
                context.contentResolver.openInputStream(sourceUri)?.use { rawIn ->
                    BufferedInputStream(rawIn, STREAM_IO_BUFFER_BYTES).use { bis ->
                        restoreFromStreamInternal(DataInputStream(bis), passphrase)
                    }
                } ?: error("Unable to open backup file")
            } finally {
                passphrase.fill('\u0000')
            }
        }
    }

    @VisibleForTesting
    internal suspend fun writeEncryptedBackupStream(passphrase: CharArray, output: OutputStream): VaultBackupSummary {
        val items = vaultManager.listVaultEntitiesSnapshot()
        require(items.isNotEmpty()) { "Private Vault is empty; add media before exporting a backup" }

        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val bmkBytes = ByteArray(BMK_BYTES).also { random.nextBytes(it) }
        val bmk: SecretKey = SecretKeySpec(bmkBytes, "AES")
        val wrapIv = ByteArray(GCM_IV_BYTES).also { random.nextBytes(it) }
        val manifestIv = ByteArray(GCM_IV_BYTES).also { random.nextBytes(it) }
        val eofIv = ByteArray(GCM_IV_BYTES).also { random.nextBytes(it) }

        val kekBytes = derivePassphraseKek(passphrase, salt, kdfIterations)
        val totalPlainBytes = items.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        val createdAt = System.currentTimeMillis()
        try {
            val wrapCipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
                init(Cipher.ENCRYPT_MODE, SecretKeySpec(kekBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, wrapIv))
                updateAAD(buildKeyWrapAad(FORMAT_VERSION_V1, kdfIterations, salt))
            }
            val wrappedBmk = wrapCipher.doFinal(bmkBytes)

            val manifestPlain = ByteArrayOutputStream(32).apply {
                DataOutputStream(this).use { mdos ->
                    mdos.writeInt(items.size)
                    mdos.writeLong(totalPlainBytes)
                    mdos.writeLong(createdAt)
                }
            }.toByteArray()
            val manifestCipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
                init(Cipher.ENCRYPT_MODE, bmk, GCMParameterSpec(GCM_TAG_BITS, manifestIv))
                updateAAD(buildManifestAad(salt))
            }
            val encryptedManifest = manifestCipher.doFinal(manifestPlain)

            val dos = DataOutputStream(output)
            dos.write(BACKUP_MAGIC)
            dos.writeInt(FORMAT_VERSION_V1)
            dos.writeInt(kdfIterations)
            dos.write(salt)
            dos.writeInt(wrapIv.size)
            dos.write(wrapIv)
            dos.writeInt(wrappedBmk.size)
            dos.write(wrappedBmk)
            dos.write(manifestIv)
            dos.writeInt(encryptedManifest.size)
            dos.write(encryptedManifest)

            var actualExportedPlainBytes = 0L
            for ((entryIndex, item) in items.withIndex()) {
                currentCoroutineContext().ensureActive()
                val thumbBytes = vaultManager.readDecryptedThumbForBackup(item)
                val metaPlain = encodeEntryMeta(item, thumbBytes)
                val metaIv = ByteArray(GCM_IV_BYTES).also { random.nextBytes(it) }
                val metaCipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
                    init(Cipher.ENCRYPT_MODE, bmk, GCMParameterSpec(GCM_TAG_BITS, metaIv))
                    updateAAD(buildMetaAad(salt, entryIndex))
                }
                val metaEnc = metaCipher.doFinal(metaPlain)
                dos.write(metaIv)
                dos.writeInt(metaEnc.size)
                dos.write(metaEnc)

                val entryNonce = ByteArray(BASE_NONCE_BYTES).also { random.nextBytes(it) }
                dos.write(entryNonce)

                val chunkOut = BackupChunkEncryptingOutputStream(
                    dos = dos,
                    bmk = bmk,
                    salt = salt,
                    entryIndex = entryIndex,
                    baseNonce = entryNonce
                )
                vaultManager.streamDecryptedItemForBackup(item, chunkOut)
                chunkOut.finishEntry()
                actualExportedPlainBytes += chunkOut.totalPlainBytes
            }

            val eofCipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
                init(Cipher.ENCRYPT_MODE, bmk, GCMParameterSpec(GCM_TAG_BITS, eofIv))
                updateAAD(buildEofAad(salt, items.size, totalPlainBytes))
            }
            val eofEnc = eofCipher.doFinal(EOF_MARKER)
            dos.write(eofIv)
            dos.writeInt(eofEnc.size)
            dos.write(eofEnc)
            dos.flush()

            return VaultBackupSummary(
                entryCount = items.size,
                totalPlainBytes = actualExportedPlainBytes
            )
        } finally {
            kekBytes.fill(0)
            bmkBytes.fill(0)
        }
    }

    @VisibleForTesting
    internal suspend fun restoreFromStreamInternal(dis: DataInputStream, passphrase: CharArray): VaultBackupSummary {
        val header = readAndAuthenticateHeader(dis, passphrase)
        val requiredBytes = estimateRequiredRestoreBytes(header.totalPlainBytes, header.entryCount)
        val availableBytes = vaultManager.checkAvailableRestoreStorageBytes()
        check(availableBytes >= requiredBytes) {
            "Insufficient free storage to restore backup (need ${requiredBytes / 1024} KB, ${availableBytes / 1024} KB free)"
        }

        val restoredIds = mutableListOf<Long>()
        var restoredPlainBytes = 0L
        try {
            for (entryIndex in 0 until header.entryCount) {
                currentCoroutineContext().ensureActive()
                val metaIv = ByteArray(GCM_IV_BYTES)
                dis.readFully(metaIv)
                val metaLen = dis.readInt()
                require(metaLen in 17..MAX_META_CIPHERTEXT_BYTES) {
                    "Corrupt backup metadata length at entry $entryIndex"
                }
                val metaEnc = ByteArray(metaLen)
                dis.readFully(metaEnc)
                val metaPlain = try {
                    Cipher.getInstance(AES_GCM_TRANSFORMATION).run {
                        init(Cipher.DECRYPT_MODE, header.bmk, GCMParameterSpec(GCM_TAG_BITS, metaIv))
                        updateAAD(buildMetaAad(header.salt, entryIndex))
                        doFinal(metaEnc)
                    }
                } catch (e: AEADBadTagException) {
                    throw GeneralSecurityException("Backup metadata integrity verification failed", e)
                }
                val (metadata, thumbBytes) = decodeEntryMeta(metaPlain)
                val entryNonce = ByteArray(BASE_NONCE_BYTES)
                dis.readFully(entryNonce)

                val chunkStream = BackupChunkDecryptingInputStream(
                    dis = dis,
                    bmk = header.bmk,
                    salt = header.salt,
                    entryIndex = entryIndex,
                    baseNonce = entryNonce
                )
                val restoredEntity = vaultManager.restoreStreamedItemFromBackup(
                    plainInput = chunkStream,
                    thumbBytes = thumbBytes,
                    metadata = metadata
                )
                require(chunkStream.sawFinalChunk) {
                    "Backup entry $entryIndex terminated unexpectedly before final authenticated chunk"
                }
                restoredIds.add(restoredEntity.id)
                restoredPlainBytes += restoredEntity.sizeBytes
            }

            // Authenticate trailing EOF footer so dropped or truncated trailing entries fail closed
            val eofIv = ByteArray(GCM_IV_BYTES)
            dis.readFully(eofIv)
            val eofLen = dis.readInt()
            require(eofLen == EOF_MARKER.size + 16) { "Corrupt backup trailer" }
            val eofEnc = ByteArray(eofLen)
            dis.readFully(eofEnc)
            val eofPlain = try {
                Cipher.getInstance(AES_GCM_TRANSFORMATION).run {
                    init(Cipher.DECRYPT_MODE, header.bmk, GCMParameterSpec(GCM_TAG_BITS, eofIv))
                    updateAAD(buildEofAad(header.salt, header.entryCount, header.totalPlainBytes))
                    doFinal(eofEnc)
                }
            } catch (e: AEADBadTagException) {
                throw GeneralSecurityException("Backup trailer authentication failed; file may be truncated or tampered", e)
            }
            require(eofPlain.contentEquals(EOF_MARKER)) { "Invalid backup EOF marker" }
            return VaultBackupSummary(entryCount = restoredIds.size, totalPlainBytes = restoredPlainBytes)
        } catch (t: Throwable) {
            // Roll back only entries created during this failed restore attempt
            restoredIds.forEach { id -> runCatching { vaultManager.deleteVaultItem(id) } }
            throw t
        } finally {
            header.clear()
        }
    }

    private data class ParsedBackupHeader(
        val version: Int,
        val salt: ByteArray,
        val bmkBytes: ByteArray,
        val bmk: SecretKey,
        val entryCount: Int,
        val totalPlainBytes: Long,
        val createdAtEpochMs: Long
    ) {
        fun clear() {
            bmkBytes.fill(0)
        }
    }

    private fun readAndAuthenticateHeader(dis: DataInputStream, passphrase: CharArray): ParsedBackupHeader {
        val magic = ByteArray(BACKUP_MAGIC.size)
        runCatching { dis.readFully(magic) }.onFailure {
            throw IllegalArgumentException("Not a valid Nizhal vault backup file", it)
        }
        require(magic.contentEquals(BACKUP_MAGIC)) {
            "Not a valid Nizhal vault backup file"
        }
        val version = dis.readInt()
        require(version == FORMAT_VERSION_V1) {
            "Unsupported backup format version: v$version. Please update Nizhal to restore."
        }
        val iterations = dis.readInt()
        require(iterations in 10_000..2_000_000) { "Invalid backup KDF iteration count" }
        val salt = ByteArray(SALT_BYTES)
        dis.readFully(salt)
        val wrapIvLen = dis.readInt()
        require(wrapIvLen == GCM_IV_BYTES) { "Invalid backup header IV" }
        val wrapIv = ByteArray(wrapIvLen)
        dis.readFully(wrapIv)
        val wrappedLen = dis.readInt()
        require(wrappedLen == BMK_BYTES + 16) { "Invalid backup key envelope length" }
        val wrappedBmk = ByteArray(wrappedLen)
        dis.readFully(wrappedBmk)

        val kekBytes = derivePassphraseKek(passphrase, salt, iterations)
        val bmkBytes = try {
            Cipher.getInstance(AES_GCM_TRANSFORMATION).run {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(kekBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, wrapIv))
                updateAAD(buildKeyWrapAad(version, iterations, salt))
                doFinal(wrappedBmk)
            }
        } catch (e: AEADBadTagException) {
            throw GeneralSecurityException("Incorrect backup passphrase or corrupted backup file", e)
        } finally {
            kekBytes.fill(0)
        }

        val bmk: SecretKey = SecretKeySpec(bmkBytes, "AES")
        val manifestIv = ByteArray(GCM_IV_BYTES)
        dis.readFully(manifestIv)
        val manifestLen = dis.readInt()
        require(manifestLen in 36..1024) { "Invalid backup manifest length" }
        val encryptedManifest = ByteArray(manifestLen)
        dis.readFully(encryptedManifest)

        val manifestPlain = try {
            Cipher.getInstance(AES_GCM_TRANSFORMATION).run {
                init(Cipher.DECRYPT_MODE, bmk, GCMParameterSpec(GCM_TAG_BITS, manifestIv))
                updateAAD(buildManifestAad(salt))
                doFinal(encryptedManifest)
            }
        } catch (e: AEADBadTagException) {
            bmkBytes.fill(0)
            throw GeneralSecurityException("Backup manifest integrity verification failed", e)
        }

        DataInputStream(ByteArrayInputStream(manifestPlain)).use { mdis ->
            val entryCount = mdis.readInt()
            val totalPlainBytes = mdis.readLong()
            val createdAtEpochMs = mdis.readLong()
            require(entryCount > 0 && totalPlainBytes >= 0L) { "Empty or invalid backup manifest" }
            return ParsedBackupHeader(
                version = version,
                salt = salt,
                bmkBytes = bmkBytes,
                bmk = bmk,
                entryCount = entryCount,
                totalPlainBytes = totalPlainBytes,
                createdAtEpochMs = createdAtEpochMs
            )
        }
    }

    private fun derivePassphraseKek(passphrase: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(passphrase, salt, iterations, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun encodeEntryMeta(item: com.nizhal.gallery.core.database.entity.VaultMediaEntity, thumbBytes: ByteArray?): ByteArray {
        val baos = ByteArrayOutputStream(512)
        DataOutputStream(baos).use { dos ->
            dos.writeLong(item.originalMediaId ?: -1L)
            dos.writeUTF(item.originalPath)
            dos.writeUTF(item.displayName)
            dos.writeUTF(item.mimeType)
            dos.writeLong(item.sizeBytes)
            dos.writeBoolean(item.isVideo)
            dos.writeLong(item.dateAdded)
            val thumb = thumbBytes ?: ByteArray(0)
            dos.writeInt(thumb.size)
            if (thumb.isNotEmpty()) dos.write(thumb)
        }
        return baos.toByteArray()
    }

    private fun decodeEntryMeta(plain: ByteArray): Pair<VaultArchiveMetadata, ByteArray?> {
        DataInputStream(ByteArrayInputStream(plain)).use { dis ->
            val origId = dis.readLong().takeIf { it >= 0L }
            val origPath = dis.readUTF()
            val displayName = dis.readUTF()
            val mimeType = dis.readUTF()
            val sizeBytes = dis.readLong()
            val isVideo = dis.readBoolean()
            val dateAdded = dis.readLong()
            val thumbLen = dis.readInt()
            val thumb = if (thumbLen > 0) {
                require(thumbLen <= MAX_THUMB_BYTES) { "Corrupt thumbnail size in backup" }
                ByteArray(thumbLen).also { dis.readFully(it) }
            } else {
                null
            }
            return VaultArchiveMetadata(
                originalMediaId = origId,
                originalPath = origPath,
                displayName = displayName,
                mimeType = mimeType,
                sizeBytes = sizeBytes,
                isVideo = isVideo,
                dateAdded = dateAdded
            ) to thumb
        }
    }

    private class BackupChunkEncryptingOutputStream(
        private val dos: DataOutputStream,
        private val bmk: SecretKey,
        private val salt: ByteArray,
        private val entryIndex: Int,
        private val baseNonce: ByteArray
    ) : OutputStream() {
        private val buffer = ByteArray(BACKUP_CHUNK_BYTES)
        private val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        private var pos = 0
        private var chunkIndex = 0L
        private var finished = false
        var totalPlainBytes: Long = 0L
            private set

        override fun write(b: Int) {
            buffer[pos++] = b.toByte()
            if (pos == buffer.size) {
                flushChunk(isFinal = false)
            }
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (len <= 0) return
            var offset = off
            var remaining = len
            while (remaining > 0) {
                val space = buffer.size - pos
                val take = minOf(space, remaining)
                System.arraycopy(b, offset, buffer, pos, take)
                pos += take
                offset += take
                remaining -= take
                if (pos == buffer.size) {
                    flushChunk(isFinal = false)
                }
            }
        }

        fun finishEntry() {
            if (finished) return
            finished = true
            try {
                flushChunk(isFinal = true)
            } finally {
                buffer.fill(0)
            }
        }

        private fun flushChunk(isFinal: Boolean) {
            val nonce = deriveBackupNonce(baseNonce, chunkIndex)
            cipher.init(Cipher.ENCRYPT_MODE, bmk, GCMParameterSpec(GCM_TAG_BITS, nonce))
            cipher.updateAAD(buildChunkAad(salt, entryIndex, chunkIndex, isFinal))
            val encrypted = cipher.doFinal(buffer, 0, pos)
            dos.writeInt(encrypted.size)
            dos.writeBoolean(isFinal)
            dos.write(encrypted)
            totalPlainBytes += pos.toLong()
            pos = 0
            chunkIndex += 1L
        }
    }

    private class BackupChunkDecryptingInputStream(
        private val dis: DataInputStream,
        private val bmk: SecretKey,
        private val salt: ByteArray,
        private val entryIndex: Int,
        private val baseNonce: ByteArray
    ) : InputStream() {
        private val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        private var plainBuf = ByteArray(0)
        private var plainPos = 0
        private var plainLimit = 0
        private var chunkIndex = 0L
        var sawFinalChunk = false
            private set

        override fun read(): Int {
            if (!ensurePlainAvailable()) return -1
            return plainBuf[plainPos++].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len <= 0) return 0
            if (!ensurePlainAvailable()) return -1
            val avail = plainLimit - plainPos
            val take = minOf(avail, len)
            System.arraycopy(plainBuf, plainPos, b, off, take)
            plainPos += take
            return take
        }

        private fun ensurePlainAvailable(): Boolean {
            while (plainPos >= plainLimit) {
                if (sawFinalChunk) return false
                val cipherLen = try {
                    dis.readInt()
                } catch (e: EOFException) {
                    throw GeneralSecurityException("Truncated backup entry before final chunk", e)
                }
                require(cipherLen in 16..(BACKUP_CHUNK_BYTES + 32)) {
                    "Corrupt backup chunk size: $cipherLen"
                }
                val isFinalFlag = dis.readBoolean()
                val cipherBytes = ByteArray(cipherLen)
                dis.readFully(cipherBytes)

                val nonce = deriveBackupNonce(baseNonce, chunkIndex)
                val decrypted = try {
                    cipher.init(Cipher.DECRYPT_MODE, bmk, GCMParameterSpec(GCM_TAG_BITS, nonce))
                    cipher.updateAAD(buildChunkAad(salt, entryIndex, chunkIndex, isFinalFlag))
                    cipher.doFinal(cipherBytes)
                } catch (e: AEADBadTagException) {
                    throw GeneralSecurityException(
                        "Backup payload chunk #$chunkIndex authentication failed (corrupted or tampered)",
                        e
                    )
                }
                plainBuf.fill(0)
                plainBuf = decrypted
                plainPos = 0
                plainLimit = decrypted.size
                chunkIndex += 1L
                if (isFinalFlag) {
                    sawFinalChunk = true
                    if (plainLimit == 0) return false
                }
            }
            return true
        }

        override fun close() {
            plainBuf.fill(0)
            super.close()
        }
    }

    private fun buildKeyWrapAad(version: Int, iterations: Int, salt: ByteArray): ByteArray = ByteBuffer.allocate(16 + 4 + 4 + salt.size)
        .put("NZLB_V1_KEYWRAP!".toByteArray(Charsets.US_ASCII))
        .putInt(version)
        .putInt(iterations)
        .put(salt)
        .array()

    private fun buildManifestAad(salt: ByteArray): ByteArray = ByteBuffer.allocate(16 + salt.size)
        .put("NZLB_V1_MANIFEST".toByteArray(Charsets.US_ASCII))
        .put(salt)
        .array()

    private fun buildMetaAad(salt: ByteArray, entryIndex: Int): ByteArray = ByteBuffer.allocate(12 + 4 + salt.size)
        .put("NZLB_V1_META".toByteArray(Charsets.US_ASCII))
        .putInt(entryIndex)
        .put(salt)
        .array()

    private fun buildEofAad(salt: ByteArray, entryCount: Int, totalPlainBytes: Long): ByteArray =
        ByteBuffer.allocate(12 + 4 + 8 + salt.size)
            .put("NZLB_V1_EOF!".toByteArray(Charsets.US_ASCII))
            .putInt(entryCount)
            .putLong(totalPlainBytes)
            .put(salt)
            .array()

    private fun estimateRequiredRestoreBytes(totalPlainBytes: Long, entryCount: Int): Long =
        totalPlainBytes + entryCount.toLong() * 512L * 1024L + 4L * 1024L * 1024L

    companion object {
        const val MIN_BACKUP_PASSPHRASE_LENGTH = 8
        internal const val DEFAULT_PBKDF2_ITERATIONS = 120_000
        internal const val FORMAT_VERSION_V1 = 1
        private const val BACKUP_CHUNK_BYTES = 1_048_576
        private const val STREAM_IO_BUFFER_BYTES = 65_536
        private const val SALT_BYTES = 16
        private const val BMK_BYTES = 32
        private const val GCM_IV_BYTES = 12
        private const val BASE_NONCE_BYTES = 8
        private const val GCM_TAG_BITS = 128
        private const val MAX_META_CIPHERTEXT_BYTES = 1_048_576
        private const val MAX_THUMB_BYTES = 512 * 1024
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private val BACKUP_MAGIC = byteArrayOf('N'.code.toByte(), 'Z'.code.toByte(), 'L'.code.toByte(), 'B'.code.toByte())
        private val EOF_MARKER = "NZLB_EOF_OK".toByteArray(Charsets.US_ASCII)

        private fun deriveBackupNonce(baseNonce: ByteArray, chunkIndex: Long): ByteArray {
            val idxBytes = ByteBuffer.allocate(4).putInt((chunkIndex and 0xFFFFFFFFL).toInt()).array()
            val out = ByteArray(GCM_IV_BYTES)
            System.arraycopy(baseNonce, 0, out, 0, BASE_NONCE_BYTES)
            System.arraycopy(idxBytes, 0, out, BASE_NONCE_BYTES, 4)
            return out
        }

        private fun buildChunkAad(salt: ByteArray, entryIndex: Int, chunkIndex: Long, isFinal: Boolean): ByteArray =
            ByteBuffer.allocate(12 + 4 + 8 + 1 + salt.size)
                .put("NZLB_V1_DATA".toByteArray(Charsets.US_ASCII))
                .putInt(entryIndex)
                .putLong(chunkIndex)
                .put(if (isFinal) 1.toByte() else 0.toByte())
                .put(salt)
                .array()
    }
}
