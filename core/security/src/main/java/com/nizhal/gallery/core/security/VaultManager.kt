package com.nizhal.gallery.core.security

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import androidx.annotation.VisibleForTesting
import com.nizhal.gallery.core.common.AppLogger
import com.nizhal.gallery.core.common.resolveSafeChildFile
import com.nizhal.gallery.core.common.sanitizeFileExtension
import com.nizhal.gallery.core.common.sanitizeFileName
import com.nizhal.gallery.core.common.suspendRunCatching
import com.nizhal.gallery.core.database.dao.VaultMediaDao
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.DigestInputStream
import java.security.DigestOutputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

data class VaultThumbnailRequest(val entity: VaultMediaEntity)

data class VaultSourceDescriptor(
    val sourceUri: Uri,
    val originalMediaId: Long,
    val originalPath: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val isVideo: Boolean,
    val originalTimestampMs: Long? = null
)

data class VaultRebuildSummary(val scannedArchives: Int, val restoredCount: Int, val alreadyIndexedCount: Int)

data class VaultBatchOutcome(val succeededIds: List<Long>, val failures: Map<Long, String>)

internal data class WrittenArchiveSpec(val expectedFileLength: Long, val plainBytes: Long)

internal data class VaultArchiveMetadata(
    val originalMediaId: Long?,
    val originalPath: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val isVideo: Boolean,
    val dateAdded: Long
)

private data class ParsedNzl4Header(
    val dataKey: SecretKeySpec,
    val baseNonce: ByteArray,
    val chunkPlainSize: Int,
    val headerLength: Long,
    val headerHash: ByteArray,
    val metadata: VaultArchiveMetadata
)

private data class ParsedNzl4Footer(val totalPlainSize: Long, val chunkCount: Long, val totalCipherPayloadBytes: Long)

/**
 * Random-access authenticated reader for `NZL3` and `NZL4` chunked AES-256-GCM vault archives.
 * Allows ExoPlayer to seek and stream multi-GB encrypted videos with ~1 MB memory overhead
 * and zero plaintext temp files on disk.
 */
class VaultRandomAccessReader internal constructor(
    private val raf: RandomAccessFile,
    private val dataKey: SecretKeySpec,
    private val baseNonce: ByteArray,
    private val chunkPlainSize: Int,
    val totalPlainSize: Long,
    private val headerLength: Long,
    private val headerHash: ByteArray? = null,
    private val chunkCount: Long = if (totalPlainSize == 0L) 0L else (totalPlainSize + chunkPlainSize - 1L) / chunkPlainSize.toLong()
) : Closeable {
    private val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    private val cipherBuf = ByteArray(chunkPlainSize + 16)
    private val plainBuf = ByteArray(chunkPlainSize + 32)
    private var cachedChunkIndex = -1L
    private var cachedChunkLen = 0
    private var closed = false

    @Synchronized
    internal fun verifyFinalChunkIfV4() {
        val hash = headerHash ?: return
        check(chunkCount >= 1L) { "NZL4 archive has zero chunks" }
        val finalChunkIndex = chunkCount - 1L
        val plainStart = finalChunkIndex * chunkPlainSize.toLong()
        val plainLen = if (totalPlainSize == 0L) 0 else minOf(chunkPlainSize.toLong(), totalPlainSize - plainStart).toInt()
        val cipherLen = plainLen + 16
        val fileOffset = headerLength + finalChunkIndex * (chunkPlainSize.toLong() + 16L)
        raf.seek(fileOffset)
        raf.readFully(cipherBuf, 0, cipherLen)
        decryptNzl4ChunkInto(
            cipher = cipher,
            dataKey = dataKey,
            baseNonce = baseNonce,
            headerHash = hash,
            chunkIndex = finalChunkIndex,
            isFinalChunk = true,
            cipherBuf = cipherBuf,
            cipherLen = cipherLen,
            plainOutBuf = plainBuf
        )
        plainBuf.fill(0)
        cachedChunkIndex = -1L
        cachedChunkLen = 0
    }

    @Synchronized
    fun readAt(position: Long, dst: ByteArray, dstOffset: Int, length: Int): Int {
        if (closed || length <= 0) return 0
        if (position < 0L || position >= totalPlainSize) return -1

        val chunkIndex = position / chunkPlainSize.toLong()
        if (cachedChunkIndex != chunkIndex) {
            val plainStart = chunkIndex * chunkPlainSize.toLong()
            val plainLen = minOf(chunkPlainSize.toLong(), totalPlainSize - plainStart).toInt()
            val cipherLen = plainLen + 16
            val fileOffset = headerLength + chunkIndex * (chunkPlainSize.toLong() + 16L)
            raf.seek(fileOffset)
            raf.readFully(cipherBuf, 0, cipherLen)

            val hash = headerHash
            val decryptedLen = if (hash != null) {
                val isFinal = chunkIndex == chunkCount - 1L
                decryptNzl4ChunkInto(
                    cipher = cipher,
                    dataKey = dataKey,
                    baseNonce = baseNonce,
                    headerHash = hash,
                    chunkIndex = chunkIndex,
                    isFinalChunk = isFinal,
                    cipherBuf = cipherBuf,
                    cipherLen = cipherLen,
                    plainOutBuf = plainBuf
                )
            } else {
                decryptV3ChunkInto(
                    cipher = cipher,
                    dataKey = dataKey,
                    baseNonce = baseNonce,
                    chunkIndex = chunkIndex,
                    cipherBuf = cipherBuf,
                    cipherLen = cipherLen,
                    plainOutBuf = plainBuf
                )
            }
            cachedChunkIndex = chunkIndex
            cachedChunkLen = decryptedLen
        }

        val offsetInChunk = (position % chunkPlainSize.toLong()).toInt()
        val available = cachedChunkLen - offsetInChunk
        if (available <= 0) return -1
        val toCopy = minOf(length, available)
        System.arraycopy(plainBuf, offsetInChunk, dst, dstOffset, toCopy)
        return toCopy
    }

    @Synchronized
    override fun close() {
        if (!closed) {
            closed = true
            runCatching { raf.close() }
            plainBuf.fill(0)
            cipherBuf.fill(0)
        }
    }
}

internal interface VaultMasterKeyStore {
    fun getExistingKey(alias: String): SecretKey?
    fun generateKey(spec: KeyGenParameterSpec): SecretKey
}

private object AndroidVaultMasterKeyStore : VaultMasterKeyStore {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"

    override fun getExistingKey(alias: String): SecretKey? {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return keyStore.getKey(alias, null) as? SecretKey
    }

    override fun generateKey(spec: KeyGenParameterSpec): SecretKey {
        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }
}

@Singleton
class VaultManager internal constructor(
    private val context: Context,
    private val vaultMediaDao: VaultMediaDao,
    private val keyOverride: SecretKey?,
    private val masterKeyStore: VaultMasterKeyStore,
    private val sdkIntProvider: () -> Int,
    private val availableStorageBytesProvider: () -> Long = {
        queryAvailableStorageBytes(File(context.filesDir, "nizhal_vault"))
    },
    private val appLockManager: AppLockManager? = null
) {
    @VisibleForTesting
    internal constructor(
        context: Context,
        vaultMediaDao: VaultMediaDao,
        keyOverride: SecretKey?
    ) : this(
        context = context,
        vaultMediaDao = vaultMediaDao,
        keyOverride = keyOverride,
        masterKeyStore = AndroidVaultMasterKeyStore,
        sdkIntProvider = { Build.VERSION.SDK_INT },
        appLockManager = null
    )

    @VisibleForTesting
    internal var postWriteTestHook: ((File) -> Unit)? = null

    @VisibleForTesting
    internal var midEncryptTestHook: (() -> Unit)? = null

    @Inject
    constructor(
        @ApplicationContext context: Context,
        vaultMediaDao: VaultMediaDao,
        appLockManager: AppLockManager
    ) : this(
        context = context,
        vaultMediaDao = vaultMediaDao,
        keyOverride = null,
        masterKeyStore = AndroidVaultMasterKeyStore,
        sdkIntProvider = { Build.VERSION.SDK_INT },
        appLockManager = appLockManager
    )

    @VisibleForTesting(otherwise = VisibleForTesting.NONE)
    constructor(
        context: Context,
        vaultMediaDao: VaultMediaDao
    ) : this(
        context = context,
        vaultMediaDao = vaultMediaDao,
        keyOverride = null,
        masterKeyStore = AndroidVaultMasterKeyStore,
        sdkIntProvider = { Build.VERSION.SDK_INT },
        appLockManager = null
    )

    private val vaultDir: File by lazy {
        File(context.filesDir, "nizhal_vault").apply { mkdirs() }
    }

    private val previewCacheDir: File by lazy {
        File(context.cacheDir, "vault_preview").apply { mkdirs() }
    }

    private val previewThumbDir: File by lazy {
        File(context.cacheDir, "vault_thumb").apply { mkdirs() }
    }

    private val previewMutexes = ConcurrentHashMap<Long, Mutex>()
    private val thumbMutexes = ConcurrentHashMap<Long, Mutex>()
    private val secureRandom = SecureRandom()

    val vaultItems: Flow<List<VaultMediaEntity>> = vaultMediaDao.getAllVaultMedia()

    private fun requireVaultUnlockedForCrypto() {
        val lock = appLockManager ?: return
        check(!lock.isStoreCorrupted()) { "Vault lock store is locked due to verification error" }
        check(lock.isVaultUnlocked.value) { "Vault is locked; authenticate with PIN or biometric first" }
    }

    /**
     * Returns the active master key used to wrap new vault archives.
     *
     * When bound to [AppLockManager], returns the session Vault Master Key (VMK) unwrapped
     * via the user's PIN/passphrase/recovery/biometric slot and fails closed if locked.
     */
    internal fun getOrCreateMasterKey(): SecretKey {
        if (keyOverride != null) return keyOverride
        if (appLockManager != null) {
            requireVaultUnlockedForCrypto()
            return appLockManager.getActiveVaultMasterKey()
                ?: error("Vault Master Key unavailable; verify PIN to unlock vault")
        }
        masterKeyStore.getExistingKey(VAULT_KEY_ALIAS_V2)?.let { return it }
        return generateHardenedMasterKeyV2()
    }

    internal fun getLegacyMasterKeyOrNull(): SecretKey? {
        if (keyOverride != null) return keyOverride
        return masterKeyStore.getExistingKey(VAULT_KEY_ALIAS_V1)
    }

    private fun generateHardenedMasterKeyV2(): SecretKey {
        val sdkInt = sdkIntProvider()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && sdkInt >= Build.VERSION_CODES.P) {
            try {
                val strongBoxSpec = buildHardenedKeyGenSpec(
                    alias = VAULT_KEY_ALIAS_V2,
                    useStrongBox = true,
                    sdkInt = sdkInt
                )
                return masterKeyStore.generateKey(strongBoxSpec)
            } catch (e: Throwable) {
                if (!isStrongBoxUnavailable(e)) throw e
            }
        }
        val teeSpec = buildHardenedKeyGenSpec(
            alias = VAULT_KEY_ALIAS_V2,
            useStrongBox = false,
            sdkInt = sdkInt
        )
        return masterKeyStore.generateKey(teeSpec)
    }

    private fun isStrongBoxUnavailable(error: Throwable): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        var current: Throwable? = error
        while (current != null) {
            if (current is StrongBoxUnavailableException) return true
            current = current.cause
        }
        return false
    }

    internal fun buildHardenedKeyGenSpec(
        alias: String = VAULT_KEY_ALIAS_V2,
        useStrongBox: Boolean,
        sdkInt: Int = sdkIntProvider()
    ): KeyGenParameterSpec {
        val builder = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && sdkInt >= Build.VERSION_CODES.P) {
            builder.setUnlockedDeviceRequired(true)
            if (useStrongBox) {
                builder.setIsStrongBoxBacked(true)
            }
        }
        return builder.build()
    }

    private fun thumbArchiveFile(encryptedFileName: String): File = File(vaultDir, "$encryptedFileName.thumb")

    private fun metaArchiveFile(encryptedFileName: String): File = File(vaultDir, "$encryptedFileName.meta")

    suspend fun encryptAndStore(
        sourceUri: Uri,
        originalMediaId: Long?,
        originalPath: String,
        displayName: String,
        mimeType: String,
        sizeBytes: Long,
        isVideo: Boolean,
        originalTimestampMs: Long? = null
    ): Result<VaultMediaEntity> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val requiredSpace = estimateRequiredVaultBytes(sizeBytes, isVideo)
            val availableSpace = availableStorageBytesProvider()
            check(availableSpace >= requiredSpace) {
                "Insufficient free storage space to safely encrypt file (need ${requiredSpace / 1024} KB, ${availableSpace / 1024} KB free)"
            }

            val encryptedFileName = "${UUID.randomUUID()}.nzl"
            val destFile = File(vaultDir, encryptedFileName)
            val tmpFile = File(vaultDir, "$encryptedFileName.tmp")
            val encThumbFile = thumbArchiveFile(encryptedFileName)
            val encMetaFile = metaArchiveFile(encryptedFileName)

            val writtenSpec: WrittenArchiveSpec
            val sourceDigest: ByteArray
            val thumbBytes: ByteArray?
            val now = resolveSourceTimestampMillis(sourceUri, originalTimestampMs)
            val initialMetadata = VaultArchiveMetadata(
                originalMediaId = originalMediaId,
                originalPath = originalPath,
                displayName = displayName,
                mimeType = mimeType,
                sizeBytes = sizeBytes,
                isVideo = isVideo,
                dateAdded = now
            )
            try {
                currentCoroutineContext().ensureActive()
                val shaDigest = MessageDigest.getInstance("SHA-256")
                writtenSpec = context.contentResolver.openInputStream(sourceUri)?.use { rawIn ->
                    DigestInputStream(BufferedInputStream(rawIn, SOFTWARE_BUFFER_SIZE), shaDigest).use { digestIn ->
                        encryptNzl4ToFile(digestIn, tmpFile, initialMetadata)
                    }
                } ?: error("Cannot read source media URI")
                midEncryptTestHook?.invoke()
                currentCoroutineContext().ensureActive()
                sourceDigest = shaDigest.digest()

                if (!tmpFile.renameTo(destFile)) {
                    tmpFile.copyTo(destFile, overwrite = true)
                    tmpFile.delete()
                }
                postWriteTestHook?.invoke(destFile)
                currentCoroutineContext().ensureActive()
                verifyWrittenArchive(
                    encryptedFile = destFile,
                    expectedFileLength = writtenSpec.expectedFileLength,
                    expectedPlainBytes = writtenSpec.plainBytes,
                    expectedSha256 = sourceDigest
                )

                // Pre-extract small 360px JPEG thumbnail from original URI AFTER verifying archive integrity
                thumbBytes = try {
                    extractThumbnailJpegBytesFromUri(sourceUri, isVideo)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    AppLogger.w("VaultManager", "Thumbnail pre-extraction failed", t)
                    null
                }
                if (thumbBytes != null && thumbBytes.isNotEmpty()) {
                    try {
                        encryptBytesToFile(thumbBytes, encThumbFile)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        AppLogger.w("VaultManager", "Encrypted thumbnail sidecar write failed", t)
                    }
                }

                val finalMetadata = initialMetadata.copy(sizeBytes = writtenSpec.plainBytes)
                try {
                    encryptBytesToFile(encodeVaultMetadata(finalMetadata), encMetaFile)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    AppLogger.w("VaultManager", "Encrypted metadata sidecar write failed", t)
                }

                currentCoroutineContext().ensureActive()
                val entity = VaultMediaEntity(
                    originalMediaId = originalMediaId,
                    originalPath = originalPath,
                    encryptedFileName = encryptedFileName,
                    displayName = displayName,
                    mimeType = mimeType,
                    sizeBytes = writtenSpec.plainBytes,
                    isVideo = isVideo,
                    dateAdded = now
                )
                val insertedId = vaultMediaDao.insert(entity)
                entity.copy(id = insertedId)
            } catch (t: Throwable) {
                tmpFile.delete()
                destFile.delete()
                encThumbFile.delete()
                encMetaFile.delete()
                if (t !is CancellationException) {
                    AppLogger.w("VaultManager", "encryptAndStore aborted", t)
                }
                throw t
            }
        }
    }

    /**
     * Encrypts multiple source media descriptors concurrently with bounded parallelism and returns
     * the [VaultSourceDescriptor.originalMediaId] values that passed integrity verification.
     */
    suspend fun encryptBatch(items: List<VaultSourceDescriptor>, maxConcurrency: Int = 2): List<Long> =
        encryptBatchDetailed(items, maxConcurrency).succeededIds

    /**
     * Encrypts and verifies a batch of source media items, reporting both verified IDs (safe to
     * remove public copies for) and per-item failure reasons.
     */
    suspend fun encryptBatchDetailed(items: List<VaultSourceDescriptor>, maxConcurrency: Int = 2): VaultBatchOutcome {
        if (items.isEmpty()) return VaultBatchOutcome(emptyList(), emptyMap())

        val totalRequiredSpace = items.sumOf {
            estimateRequiredVaultBytes(it.sizeBytes, it.isVideo) - 1_179_648L
        } + 1_179_648L
        val availableSpace = availableStorageBytesProvider()
        if (availableSpace < totalRequiredSpace) {
            val msg = "Insufficient free storage space to safely encrypt ${items.size} file(s)"
            return VaultBatchOutcome(
                succeededIds = emptyList(),
                failures = items.associate { it.originalMediaId to msg }
            )
        }

        val semaphore = Semaphore(maxConcurrency.coerceAtLeast(1))
        val results = coroutineScope {
            items.map { item ->
                async {
                    semaphore.withPermit {
                        val res = encryptAndStore(
                            sourceUri = item.sourceUri,
                            originalMediaId = item.originalMediaId,
                            originalPath = item.originalPath,
                            displayName = item.displayName,
                            mimeType = item.mimeType,
                            sizeBytes = item.sizeBytes,
                            isVideo = item.isVideo,
                            originalTimestampMs = item.originalTimestampMs
                        )
                        item.originalMediaId to res
                    }
                }
            }.awaitAll()
        }
        val succeeded = mutableListOf<Long>()
        val failures = LinkedHashMap<Long, String>()
        for ((id, res) in results) {
            res.onSuccess {
                succeeded.add(id)
            }.onFailure { err ->
                failures[id] = err.message ?: "Archive verification failed"
            }
        }
        return VaultBatchOutcome(succeededIds = succeeded, failures = failures)
    }

    /**
     * Decrypts [item]'s thumbnail directly into memory without persisting plaintext thumbnails
     * in [previewThumbDir]. Legacy items lacking an encrypted `.thumb` sidecar generate one
     * once via an ephemeral temp file inside [previewCacheDir] and delete that temp file before
     * returning.
     */
    suspend fun decryptThumbnailBytes(item: VaultMediaEntity): Result<ByteArray> = withContext(Dispatchers.IO) {
        val lock = thumbMutexes.computeIfAbsent(item.id) { Mutex() }
        lock.lock()
        try {
            suspendRunCatching {
                val encThumb = thumbArchiveFile(item.encryptedFileName)
                if (encThumb.exists() && encThumb.length() > 16L) {
                    val decryptedThumb = try {
                        decryptFileToBytes(encThumb)
                    } catch (t: Throwable) {
                        AppLogger.w("VaultManager", "Existing thumbnail sidecar decrypt failed; regenerating", t)
                        null
                    }
                    if (decryptedThumb != null && decryptedThumb.isNotEmpty()) {
                        return@suspendRunCatching decryptedThumb
                    }
                }

                // If an unlocked-session full preview already exists, reuse it in-memory to build the sidecar.
                val existingPreview = previewFileFor(item)
                if (existingPreview.exists() && existingPreview.length() > 0L) {
                    val jpegBytes = extractThumbnailJpegBytesFromFile(existingPreview, item.isVideo)
                        ?: if (!item.isVideo) existingPreview.readBytes() else error("Unable to extract video thumbnail")
                    try {
                        encryptBytesToFile(jpegBytes, encThumb)
                    } catch (t: Throwable) {
                        AppLogger.w("VaultManager", "Failed to save regenerated thumbnail sidecar", t)
                    }
                    return@suspendRunCatching jpegBytes
                }

                // Legacy item fallback: decrypt to a short-lived temp file, extract JPEG, save .thumb, then delete temp.
                val encryptedFile = File(vaultDir, item.encryptedFileName)
                require(encryptedFile.exists()) { "Encrypted vault file missing" }
                val tempPlain = File(previewCacheDir, ".thumbgen_${item.id}_${UUID.randomUUID()}")
                try {
                    BufferedOutputStream(FileOutputStream(tempPlain), SOFTWARE_BUFFER_SIZE).use { fos ->
                        decryptAnyVersionToStream(encryptedFile, fos)
                    }
                    val jpegBytes = extractThumbnailJpegBytesFromFile(tempPlain, item.isVideo)
                        ?: if (!item.isVideo) tempPlain.readBytes() else error("Unable to extract video thumbnail")
                    try {
                        encryptBytesToFile(jpegBytes, encThumb)
                    } catch (t: Throwable) {
                        AppLogger.w("VaultManager", "Failed to persist legacy thumbnail sidecar", t)
                    }
                    jpegBytes
                } finally {
                    tempPlain.delete()
                }
            }
        } finally {
            lock.unlock()
        }
    }

    private fun extractThumbnailJpegBytesFromUri(sourceUri: Uri, isVideo: Boolean): ByteArray? {
        val rawBmp = if (isVideo) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, sourceUri)
                retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.frameAtTime
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        } else {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(sourceUri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            if (opts.outWidth > 0 && opts.outHeight > 0) {
                var sample = 1
                while ((opts.outWidth / sample) > 360 || (opts.outHeight / sample) > 360) {
                    sample *= 2
                }
                context.contentResolver.openInputStream(sourceUri)?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                }
            } else {
                null
            }
        } ?: return null
        return compressScaledThumbnailJpeg(rawBmp)
    }

    private fun extractThumbnailJpegBytesFromFile(fullFile: File, isVideo: Boolean): ByteArray? {
        val bmp = if (isVideo) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(fullFile.absolutePath)
                retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.frameAtTime
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        } else {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(fullFile.absolutePath, opts)
            if (opts.outWidth > 0 && opts.outHeight > 0) {
                var sample = 1
                while ((opts.outWidth / sample) > 360 || (opts.outHeight / sample) > 360) {
                    sample *= 2
                }
                BitmapFactory.decodeFile(
                    fullFile.absolutePath,
                    BitmapFactory.Options().apply { inSampleSize = sample }
                )
            } else {
                null
            }
        } ?: return null

        return compressScaledThumbnailJpeg(bmp)
    }

    private fun compressScaledThumbnailJpeg(source: Bitmap): ByteArray {
        val maxSide = maxOf(source.width, source.height).coerceAtLeast(1)
        val scaled = if (maxSide > 360) {
            val scale = 360f / maxSide.toFloat()
            Bitmap.createScaledBitmap(
                source,
                (source.width * scale).toInt().coerceAtLeast(1),
                (source.height * scale).toInt().coerceAtLeast(1),
                true
            ).also {
                if (it !== source) source.recycle()
            }
        } else {
            source
        }
        val baos = ByteArrayOutputStream(16_384)
        scaled.compress(Bitmap.CompressFormat.JPEG, 80, baos)
        scaled.recycle()
        return baos.toByteArray()
    }

    fun isSeekableEncrypted(item: VaultMediaEntity): Boolean {
        val archive = File(vaultDir, item.encryptedFileName)
        if (!archive.exists() || archive.length() < 4L) return false
        return runCatching {
            FileInputStream(archive).use { fis ->
                val magic = ByteArray(4)
                fis.read(magic) == 4 &&
                    (magic.contentEquals(ENVELOPE_MAGIC_V3) || magic.contentEquals(ENVELOPE_MAGIC_V4))
            }
        }.getOrDefault(false)
    }

    fun openRandomAccessReader(item: VaultMediaEntity): Result<VaultRandomAccessReader> = runCatching {
        val archive = File(vaultDir, item.encryptedFileName)
        require(archive.exists()) { "Encrypted vault file missing" }
        val raf = RandomAccessFile(archive, "r")
        try {
            val magic = ByteArray(4)
            raf.readFully(magic)
            when {
                magic.contentEquals(ENVELOPE_MAGIC_V4) -> {
                    val parsedHeader = readAndVerifyNzl4Header(alreadyConsumedMagic = magic) { dst, off, len ->
                        raf.readFully(dst, off, len)
                    }
                    val fileLength = raf.length()
                    val minSize = parsedHeader.headerLength + NZL4_FOOTER_SIZE + 16L
                    require(fileLength >= minSize) { "Corrupt or truncated NZL4 archive" }

                    raf.seek(fileLength - NZL4_FOOTER_SIZE)
                    val footerBytes = ByteArray(NZL4_FOOTER_SIZE)
                    raf.readFully(footerBytes)
                    val footer = parseAndVerifyNzl4Footer(
                        footerBytes = footerBytes,
                        dataKey = parsedHeader.dataKey,
                        headerHash = parsedHeader.headerHash,
                        chunkPlainSize = parsedHeader.chunkPlainSize
                    )
                    val actualCipherPayload = fileLength - parsedHeader.headerLength - NZL4_FOOTER_SIZE
                    require(actualCipherPayload == footer.totalCipherPayloadBytes) {
                        "NZL4 payload size mismatch (truncated or modified archive)"
                    }
                    VaultRandomAccessReader(
                        raf = raf,
                        dataKey = parsedHeader.dataKey,
                        baseNonce = parsedHeader.baseNonce,
                        chunkPlainSize = parsedHeader.chunkPlainSize,
                        totalPlainSize = footer.totalPlainSize,
                        headerLength = parsedHeader.headerLength,
                        headerHash = parsedHeader.headerHash,
                        chunkCount = footer.chunkCount
                    ).also { reader ->
                        reader.verifyFinalChunkIfV4()
                    }
                }
                magic.contentEquals(ENVELOPE_MAGIC_V3) -> {
                    val wrapIvLen = raf.readUnsignedByte()
                    require(wrapIvLen in 12..16) { "Corrupt v3 wrap IV" }
                    val wrapIv = ByteArray(wrapIvLen)
                    raf.readFully(wrapIv)

                    val wrappedLen = raf.readUnsignedShort()
                    require(wrappedLen in 32..128) { "Corrupt v3 wrapped key length" }
                    val wrappedKey = ByteArray(wrappedLen)
                    raf.readFully(wrappedKey)

                    val dataKey = unwrapEnvelopeDataKey(wrapIv, wrappedKey)
                    val baseNonce = ByteArray(12)
                    raf.readFully(baseNonce)
                    val chunkPlainSize = raf.readInt()
                    require(chunkPlainSize in 65_536..4_194_304) { "Invalid chunk size" }
                    val totalPlainSize = raf.readLong()
                    require(totalPlainSize >= 0L) { "Invalid plaintext size" }
                    val headerLength = raf.filePointer
                    val fileLength = raf.length()
                    val availablePayloadBytes = fileLength - headerLength
                    require(availablePayloadBytes >= 0L && totalPlainSize <= availablePayloadBytes) {
                        "Corrupt or truncated v3 payload length"
                    }
                    val chunkCount = if (totalPlainSize == 0L) 0L else ((totalPlainSize - 1L) / chunkPlainSize.toLong()) + 1L
                    val expectedLength = headerLength + totalPlainSize + (chunkCount * 16L)
                    require(fileLength == expectedLength) { "Corrupt or truncated v3 archive length" }

                    VaultRandomAccessReader(
                        raf = raf,
                        dataKey = dataKey,
                        baseNonce = baseNonce,
                        chunkPlainSize = chunkPlainSize,
                        totalPlainSize = totalPlainSize,
                        headerLength = headerLength
                    )
                }
                else -> error("Vault archive is not seekable NZL3/NZL4 format")
            }
        } catch (t: Throwable) {
            runCatching { raf.close() }
            throw t
        }
    }

    private fun unwrapEnvelopeDataKey(wrapIv: ByteArray, wrappedKey: ByteArray): SecretKeySpec {
        if (keyOverride != null) {
            val rawDataKey = unwrapWithKey(keyOverride, wrapIv, wrappedKey)
            return try {
                SecretKeySpec(rawDataKey, "AES")
            } finally {
                rawDataKey.fill(0)
            }
        }
        if (appLockManager != null) {
            requireVaultUnlockedForCrypto()
            val vmk = appLockManager.getActiveVaultMasterKey()
            val legacyV2Key = runCatching { masterKeyStore.getExistingKey(VAULT_KEY_ALIAS_V2) }.getOrNull()
            val legacyV1Key = runCatching { getLegacyMasterKeyOrNull() }.getOrNull()
            val candidates = listOfNotNull(vmk, legacyV2Key, legacyV1Key).distinct()
            var lastAuthError: Throwable? = null
            for (candidate in candidates) {
                try {
                    val rawDataKey = unwrapWithKey(candidate, wrapIv, wrappedKey)
                    return try {
                        SecretKeySpec(rawDataKey, "AES")
                    } finally {
                        rawDataKey.fill(0)
                    }
                } catch (e: AEADBadTagException) {
                    lastAuthError = e
                }
            }
            throw (lastAuthError ?: IllegalStateException("No valid master key available to unwrap vault archive"))
        }

        val v2Key = masterKeyStore.getExistingKey(VAULT_KEY_ALIAS_V2)
        val legacyKey = getLegacyMasterKeyOrNull()
        val primaryKey = v2Key ?: legacyKey ?: getOrCreateMasterKey()
        val rawDataKey = try {
            unwrapWithKey(primaryKey, wrapIv, wrappedKey)
        } catch (e: AEADBadTagException) {
            if (v2Key != null && legacyKey != null && v2Key !== legacyKey) {
                unwrapWithKey(legacyKey, wrapIv, wrappedKey)
            } else {
                throw e
            }
        }
        return try {
            SecretKeySpec(rawDataKey, "AES")
        } finally {
            rawDataKey.fill(0)
        }
    }

    private fun unwrapWithKey(masterKey: SecretKey, wrapIv: ByteArray, wrappedKey: ByteArray): ByteArray {
        val unwrapCipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, masterKey, GCMParameterSpec(128, wrapIv))
        }
        return unwrapCipher.doFinal(wrappedKey)
    }

    private fun wrapNewEnvelopeDataKey(): Triple<SecretKeySpec, ByteArray, ByteArray> {
        val rawDataKey = ByteArray(32).also { secureRandom.nextBytes(it) }
        val dataKey = SecretKeySpec(rawDataKey, "AES")
        val wrapCipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey())
        }
        val wrapIv = wrapCipher.iv
        val wrappedKeyBytes = wrapCipher.doFinal(rawDataKey)
        rawDataKey.fill(0)
        return Triple(dataKey, wrapIv, wrappedKeyBytes)
    }

    private fun verifyWrittenArchive(encryptedFile: File, expectedFileLength: Long, expectedPlainBytes: Long, expectedSha256: ByteArray) {
        require(encryptedFile.exists()) { "Encrypted archive missing after write" }
        val actualLength = encryptedFile.length()
        require(actualLength == expectedFileLength) {
            "Encrypted archive verification failed: expected $expectedFileLength bytes, found $actualLength bytes"
        }
        val verifyDigest = MessageDigest.getInstance("SHA-256")
        var decryptedPlainBytes = 0L
        val sink = object : OutputStream() {
            override fun write(b: Int) {
                verifyDigest.update(b.toByte())
                decryptedPlainBytes += 1L
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                if (len <= 0) return
                verifyDigest.update(b, off, len)
                decryptedPlainBytes += len.toLong()
            }
        }
        decryptAnyVersionToStream(encryptedFile, sink)
        require(decryptedPlainBytes == expectedPlainBytes) {
            "Encrypted archive plaintext length mismatch: expected $expectedPlainBytes, decrypted $decryptedPlainBytes"
        }
        val actualSha256 = verifyDigest.digest()
        require(MessageDigest.isEqual(actualSha256, expectedSha256)) {
            "Encrypted archive SHA-256 checksum mismatch"
        }
    }

    private fun estimateRequiredVaultBytes(plainBytes: Long, isVideo: Boolean): Long {
        val safePlain = plainBytes.coerceAtLeast(0L)
        val chunkOverhead = if (isVideo) {
            val chunks = ((safePlain + SEEKABLE_CHUNK_PLAIN_SIZE - 1L) / SEEKABLE_CHUNK_PLAIN_SIZE).coerceAtLeast(1L)
            chunks * 16L
        } else {
            16L
        }
        return safePlain + chunkOverhead + 1_179_648L
    }

    internal fun encryptNzl4ToFile(
        input: InputStream,
        destFile: File,
        metadata: VaultArchiveMetadata,
        chunkPlainSize: Int = SEEKABLE_CHUNK_PLAIN_SIZE
    ): WrittenArchiveSpec {
        require(chunkPlainSize in 65_536..4_194_304) { "Invalid NZL4 chunk size" }
        val (dataKey, wrapIv, wrappedKeyBytes) = wrapNewEnvelopeDataKey()
        val baseNonce = ByteArray(12).also { secureRandom.nextBytes(it) }
        val metaNonce = ByteArray(12).also { secureRandom.nextBytes(it) }
        val footerNonce = ByteArray(12).also { secureRandom.nextBytes(it) }

        val plainMetaBytes = encodeVaultMetadata(metadata)
        val expectedEncMetaLen = plainMetaBytes.size + 16
        val prefixBaos = ByteArrayOutputStream(128 + expectedEncMetaLen)
        DataOutputStream(prefixBaos).use { hdos ->
            hdos.write(ENVELOPE_MAGIC_V4)
            hdos.writeByte(NZL4_FORMAT_VERSION)
            hdos.writeByte(wrapIv.size)
            hdos.write(wrapIv)
            hdos.writeShort(wrappedKeyBytes.size)
            hdos.write(wrappedKeyBytes)
            hdos.write(baseNonce)
            hdos.writeInt(chunkPlainSize)
            hdos.write(metaNonce)
            hdos.writeInt(expectedEncMetaLen)
        }
        val headerPrefixBytes = prefixBaos.toByteArray()
        val metaCipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, dataKey, GCMParameterSpec(128, metaNonce))
            updateAAD(headerPrefixBytes)
        }
        val encMetaBytes = metaCipher.doFinal(plainMetaBytes)
        require(encMetaBytes.size == expectedEncMetaLen) { "Unexpected NZL4 encrypted metadata length" }

        val headerBytes = ByteArray(headerPrefixBytes.size + encMetaBytes.size)
        System.arraycopy(headerPrefixBytes, 0, headerBytes, 0, headerPrefixBytes.size)
        System.arraycopy(encMetaBytes, 0, headerBytes, headerPrefixBytes.size, encMetaBytes.size)
        val headerHash = MessageDigest.getInstance("SHA-256").digest(headerBytes)

        var totalPlainSize = 0L
        var totalCipherPayloadBytes = 0L
        var chunkCount = 0L

        var curBuf = ByteArray(chunkPlainSize)
        var nextBuf = ByteArray(chunkPlainSize)
        val cipherOut = ByteArray(chunkPlainSize + 32)
        val chunkCipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        try {
            BufferedOutputStream(FileOutputStream(destFile), SOFTWARE_BUFFER_SIZE).use { bos ->
                bos.write(headerBytes)
                var curLen = readChunkFully(input, curBuf)
                var chunkIndex = 0L
                while (true) {
                    val nextLen = if (curLen > 0) readChunkFully(input, nextBuf) else 0
                    val isFinalChunk = nextLen <= 0
                    val nonce = deriveChunkNonce(baseNonce, chunkIndex)
                    val aad = buildNzl4ChunkAad(headerHash, chunkIndex, isFinalChunk)
                    chunkCipher.init(Cipher.ENCRYPT_MODE, dataKey, GCMParameterSpec(128, nonce))
                    chunkCipher.updateAAD(aad)
                    val written = chunkCipher.doFinal(curBuf, 0, curLen, cipherOut, 0)
                    bos.write(cipherOut, 0, written)
                    totalPlainSize += curLen.toLong()
                    totalCipherPayloadBytes += written.toLong()
                    chunkCount += 1L
                    if (isFinalChunk) break
                    val tmp = curBuf
                    curBuf = nextBuf
                    nextBuf = tmp
                    curLen = nextLen
                    chunkIndex += 1L
                }

                val footerPlain = ByteBuffer.allocate(24)
                    .putLong(totalPlainSize)
                    .putLong(chunkCount)
                    .putLong(totalCipherPayloadBytes)
                    .array()
                val footerCipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
                    init(Cipher.ENCRYPT_MODE, dataKey, GCMParameterSpec(128, footerNonce))
                    updateAAD(buildNzl4FooterAad(headerHash))
                }
                val footerEnc = footerCipher.doFinal(footerPlain)
                require(footerEnc.size == 40) { "Unexpected NZL4 footer ciphertext size" }
                bos.write(NZL4_FOOTER_MAGIC)
                bos.write(footerNonce)
                bos.write(footerEnc)
                bos.flush()
            }
        } finally {
            curBuf.fill(0)
            nextBuf.fill(0)
            cipherOut.fill(0)
        }

        return WrittenArchiveSpec(
            expectedFileLength = headerBytes.size.toLong() + totalCipherPayloadBytes + NZL4_FOOTER_SIZE,
            plainBytes = totalPlainSize
        )
    }

    internal fun encryptSeekableV3ToFile(
        input: InputStream,
        destFile: File,
        chunkPlainSize: Int = SEEKABLE_CHUNK_PLAIN_SIZE
    ): WrittenArchiveSpec {
        val (dataKey, wrapIv, wrappedKeyBytes) = wrapNewEnvelopeDataKey()
        val baseNonce = ByteArray(12).also { secureRandom.nextBytes(it) }
        val headerLength: Long
        val totalSizeOffset: Long
        var totalPlainSize = 0L
        var chunkCount = 0L

        BufferedOutputStream(FileOutputStream(destFile), SOFTWARE_BUFFER_SIZE).use { bos ->
            val dos = DataOutputStream(bos)
            dos.write(ENVELOPE_MAGIC_V3)
            dos.writeByte(wrapIv.size)
            dos.write(wrapIv)
            dos.writeShort(wrappedKeyBytes.size)
            dos.write(wrappedKeyBytes)
            dos.write(baseNonce)
            dos.writeInt(chunkPlainSize)
            dos.flush()
            totalSizeOffset = 4L + 1L + wrapIv.size + 2L + wrappedKeyBytes.size + 12L + 4L
            headerLength = totalSizeOffset + 8L
            dos.writeLong(0L)
            dos.flush()

            val plainChunk = ByteArray(chunkPlainSize)
            val cipherOut = ByteArray(chunkPlainSize + 32)
            val chunkCipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            var chunkIndex = 0L
            while (true) {
                val filled = readChunkFully(input, plainChunk)
                if (filled <= 0) break
                val nonce = deriveChunkNonce(baseNonce, chunkIndex)
                val aad = chunkIndexToBytes(chunkIndex)
                chunkCipher.init(Cipher.ENCRYPT_MODE, dataKey, GCMParameterSpec(128, nonce))
                chunkCipher.updateAAD(aad)
                val written = chunkCipher.doFinal(plainChunk, 0, filled, cipherOut, 0)
                bos.write(cipherOut, 0, written)
                totalPlainSize += filled.toLong()
                chunkIndex += 1L
                chunkCount += 1L
            }
            plainChunk.fill(0)
            bos.flush()
        }

        RandomAccessFile(destFile, "rw").use { raf ->
            raf.seek(totalSizeOffset)
            raf.writeLong(totalPlainSize)
        }
        return WrittenArchiveSpec(
            expectedFileLength = headerLength + totalPlainSize + (chunkCount * 16L),
            plainBytes = totalPlainSize
        )
    }

    private fun readChunkFully(input: InputStream, dst: ByteArray): Int {
        var total = 0
        while (total < dst.size) {
            val r = input.read(dst, total, dst.size - total)
            if (r < 0) break
            total += r
        }
        return total
    }

    internal fun encryptEnvelopeStreamToFile(input: InputStream, destFile: File): WrittenArchiveSpec {
        val (dataKey, wrapIv, wrappedKeyBytes) = wrapNewEnvelopeDataKey()

        val payloadCipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, dataKey)
        }
        val dataIv = payloadCipher.iv
        val headerLength = 4L + 1L + wrapIv.size + 2L + wrappedKeyBytes.size + 1L + dataIv.size
        var totalPlainBytes = 0L

        BufferedOutputStream(FileOutputStream(destFile), SOFTWARE_BUFFER_SIZE).use { bos ->
            val dos = DataOutputStream(bos)
            dos.write(ENVELOPE_MAGIC_V2)
            dos.writeByte(wrapIv.size)
            dos.write(wrapIv)
            dos.writeShort(wrappedKeyBytes.size)
            dos.write(wrappedKeyBytes)
            dos.writeByte(dataIv.size)
            dos.write(dataIv)
            dos.flush()
            totalPlainBytes = streamCipherTransform(input, bos, payloadCipher, SOFTWARE_BUFFER_SIZE)
        }
        return WrittenArchiveSpec(
            expectedFileLength = headerLength + totalPlainBytes + 16L,
            plainBytes = totalPlainBytes
        )
    }

    private fun encryptBytesToFile(plainBytes: ByteArray, destFile: File) {
        val tmp = File(destFile.parentFile, "${destFile.name}.tmp_${UUID.randomUUID()}")
        try {
            encryptEnvelopeStreamToFile(plainBytes.inputStream(), tmp)
            if (!tmp.renameTo(destFile)) {
                tmp.copyTo(destFile, overwrite = true)
            }
        } finally {
            tmp.delete()
        }
    }

    private fun decryptFileToBytes(encryptedFile: File): ByteArray {
        val baos = ByteArrayOutputStream(16_384)
        decryptAnyVersionToStream(encryptedFile, baos)
        return baos.toByteArray()
    }

    private fun previewFileFor(item: VaultMediaEntity): File {
        val safeExt = sanitizeFileExtension(item.displayName, item.mimeType, item.isVideo)
        return resolveSafeChildFile(previewCacheDir, "${item.id}.$safeExt")
    }

    suspend fun decryptToPreviewFile(item: VaultMediaEntity): Result<File> = withContext(Dispatchers.IO) {
        val lock = previewMutexes.computeIfAbsent(item.id) { Mutex() }
        lock.lock()
        try {
            suspendRunCatching {
                val encryptedFile = File(vaultDir, item.encryptedFileName)
                require(encryptedFile.exists()) { "Encrypted vault file missing" }
                val outFile = previewFileFor(item)
                if (outFile.exists() && outFile.length() > 0L) return@suspendRunCatching outFile

                val tmpOut = File(previewCacheDir, "${item.id}_${UUID.randomUUID()}.tmp")
                val wasLegacy: Boolean
                try {
                    BufferedOutputStream(FileOutputStream(tmpOut), SOFTWARE_BUFFER_SIZE).use { fos ->
                        wasLegacy = decryptAnyVersionToStream(encryptedFile, fos)
                    }
                    if (!tmpOut.renameTo(outFile)) {
                        tmpOut.copyTo(outFile, overwrite = true)
                    }
                } catch (t: Throwable) {
                    tmpOut.delete()
                    outFile.delete()
                    if (t !is CancellationException) {
                        AppLogger.w("VaultManager", "decryptToPreviewFile failed", t)
                    }
                    throw t
                } finally {
                    tmpOut.delete()
                }
                if (wasLegacy && outFile.exists()) {
                    upgradeLegacyArchiveAtomically(outFile, encryptedFile, item.isVideo)
                }
                outFile
            }
        } finally {
            lock.unlock()
        }
    }

    @VisibleForTesting
    internal var upgradeLegacyPreMoveHookForTest: (() -> Unit)? = null

    private fun moveAtomically(source: File, target: File) {
        try {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING
            )
        }
    }

    private fun upgradeLegacyArchiveAtomically(verifiedPlainFile: File, legacyArchive: File, isVideo: Boolean) {
        val v2Tmp = File(vaultDir, "${legacyArchive.name}.v2tmp_${UUID.randomUUID()}")
        val bakFile = File(vaultDir, "${legacyArchive.name}.bak_${UUID.randomUUID()}")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val spec = BufferedInputStream(FileInputStream(verifiedPlainFile), SOFTWARE_BUFFER_SIZE).use { rawIn ->
                val dis = DigestInputStream(rawIn, digest)
                if (isVideo) {
                    encryptSeekableV3ToFile(dis, v2Tmp)
                } else {
                    encryptEnvelopeStreamToFile(dis, v2Tmp)
                }
            }
            val expectedSha256 = digest.digest()
            verifyWrittenArchive(
                encryptedFile = v2Tmp,
                expectedFileLength = spec.expectedFileLength,
                expectedPlainBytes = spec.plainBytes,
                expectedSha256 = expectedSha256
            )

            upgradeLegacyPreMoveHookForTest?.invoke()

            moveAtomically(legacyArchive, bakFile)
            try {
                moveAtomically(v2Tmp, legacyArchive)
                verifyWrittenArchive(
                    encryptedFile = legacyArchive,
                    expectedFileLength = spec.expectedFileLength,
                    expectedPlainBytes = spec.plainBytes,
                    expectedSha256 = expectedSha256
                )
            } catch (swapError: Throwable) {
                if (bakFile.exists() && !legacyArchive.exists()) {
                    runCatching { moveAtomically(bakFile, legacyArchive) }
                }
                throw swapError
            }
            bakFile.delete()
        } catch (t: Throwable) {
            AppLogger.w("VaultManager", "Legacy archive atomic upgrade skipped; original retained", t)
            // Keep original archive byte-identical if encryption, verification, or atomic move fails
            if (!legacyArchive.exists() && bakFile.exists()) {
                runCatching { moveAtomically(bakFile, legacyArchive) }
            }
        } finally {
            v2Tmp.delete()
            if (legacyArchive.exists()) {
                bakFile.delete()
            }
        }
    }

    private fun readAndVerifyNzl4Header(alreadyConsumedMagic: ByteArray, readFully: (ByteArray, Int, Int) -> Unit): ParsedNzl4Header {
        require(alreadyConsumedMagic.contentEquals(ENVELOPE_MAGIC_V4)) { "Not an NZL4 archive" }
        val headerBaos = ByteArrayOutputStream(256)
        val hdos = DataOutputStream(headerBaos)
        hdos.write(alreadyConsumedMagic)

        fun readAndRecord(dst: ByteArray, off: Int = 0, len: Int = dst.size) {
            readFully(dst, off, len)
            hdos.write(dst, off, len)
        }

        val oneByte = ByteArray(1)
        val twoBytes = ByteArray(2)
        val fourBytes = ByteArray(4)

        readAndRecord(oneByte)
        val formatVersion = oneByte[0].toInt() and 0xFF
        require(formatVersion == NZL4_FORMAT_VERSION) { "Unsupported NZL4 format version: $formatVersion" }

        readAndRecord(oneByte)
        val wrapIvLen = oneByte[0].toInt() and 0xFF
        require(wrapIvLen in 12..16) { "Corrupt NZL4 wrap IV" }
        val wrapIv = ByteArray(wrapIvLen)
        readAndRecord(wrapIv)

        readAndRecord(twoBytes)
        val wrappedLen = ByteBuffer.wrap(twoBytes).short.toInt() and 0xFFFF
        require(wrappedLen in 32..128) { "Corrupt NZL4 wrapped key length" }
        val wrappedKey = ByteArray(wrappedLen)
        readAndRecord(wrappedKey)

        val baseNonce = ByteArray(12)
        readAndRecord(baseNonce)

        readAndRecord(fourBytes)
        val chunkPlainSize = ByteBuffer.wrap(fourBytes).int
        require(chunkPlainSize in 65_536..4_194_304) { "Corrupt NZL4 chunk size" }

        val metaNonce = ByteArray(12)
        readAndRecord(metaNonce)

        readAndRecord(fourBytes)
        val encMetaLen = ByteBuffer.wrap(fourBytes).int
        require(encMetaLen in 17..65_536) { "Corrupt NZL4 metadata length" }

        hdos.flush()
        val headerPrefixBytes = headerBaos.toByteArray()
        val encMetaBytes = ByteArray(encMetaLen)
        readAndRecord(encMetaBytes)
        hdos.flush()
        val fullHeaderBytes = headerBaos.toByteArray()
        val headerHash = MessageDigest.getInstance("SHA-256").digest(fullHeaderBytes)

        val dataKey = unwrapEnvelopeDataKey(wrapIv, wrappedKey)
        val metaPlain = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, dataKey, GCMParameterSpec(128, metaNonce))
            updateAAD(headerPrefixBytes)
        }.doFinal(encMetaBytes)
        val metadata = decodeVaultMetadata(metaPlain)
            ?: error("Corrupt NZL4 encrypted metadata payload")

        return ParsedNzl4Header(
            dataKey = dataKey,
            baseNonce = baseNonce,
            chunkPlainSize = chunkPlainSize,
            headerLength = fullHeaderBytes.size.toLong(),
            headerHash = headerHash,
            metadata = metadata
        )
    }

    private fun parseAndVerifyNzl4Footer(
        footerBytes: ByteArray,
        dataKey: SecretKeySpec,
        headerHash: ByteArray,
        chunkPlainSize: Int
    ): ParsedNzl4Footer {
        require(footerBytes.size == NZL4_FOOTER_SIZE) { "Truncated NZL4 footer" }
        val footerMagic = footerBytes.copyOfRange(0, 4)
        require(footerMagic.contentEquals(NZL4_FOOTER_MAGIC)) { "Missing authenticated NZL4 EOF footer" }
        val footerNonce = footerBytes.copyOfRange(4, 16)
        val footerCipher = footerBytes.copyOfRange(16, NZL4_FOOTER_SIZE)
        val plain = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, dataKey, GCMParameterSpec(128, footerNonce))
            updateAAD(buildNzl4FooterAad(headerHash))
        }.doFinal(footerCipher)
        require(plain.size == 24) { "Invalid NZL4 footer payload size" }
        val bb = ByteBuffer.wrap(plain)
        val totalPlainSize = bb.long
        val chunkCount = bb.long
        val totalCipherPayloadBytes = bb.long
        require(totalPlainSize >= 0L && chunkCount >= 1L) { "Invalid NZL4 footer totals" }
        val expectedChunks = if (totalPlainSize == 0L) 1L else (totalPlainSize + chunkPlainSize - 1L) / chunkPlainSize.toLong()
        require(chunkCount == expectedChunks) { "NZL4 chunk count mismatch" }
        require(totalCipherPayloadBytes == totalPlainSize + chunkCount * 16L) {
            "NZL4 ciphertext byte count mismatch"
        }
        return ParsedNzl4Footer(
            totalPlainSize = totalPlainSize,
            chunkCount = chunkCount,
            totalCipherPayloadBytes = totalCipherPayloadBytes
        )
    }

    private fun decryptAnyVersionToStream(encryptedFile: File, output: OutputStream): Boolean {
        BufferedInputStream(FileInputStream(encryptedFile), SOFTWARE_BUFFER_SIZE).use { bis ->
            val firstByte = bis.read()
            if (firstByte < 0) throw EOFException("Empty encrypted vault file")

            if (firstByte == ENVELOPE_MAGIC_V2[0].toInt() and 0xFF) {
                val m1 = bis.read()
                val m2 = bis.read()
                val versionByte = bis.read()
                require(
                    m1 == (ENVELOPE_MAGIC_V2[1].toInt() and 0xFF) &&
                        m2 == (ENVELOPE_MAGIC_V2[2].toInt() and 0xFF)
                ) { "Corrupt vault archive magic" }

                val dis = DataInputStream(bis)

                if (versionByte == ENVELOPE_MAGIC_V4[3].toInt() and 0xFF) {
                    val parsedHeader = readAndVerifyNzl4Header(ENVELOPE_MAGIC_V4) { dst, off, len ->
                        dis.readFully(dst, off, len)
                    }
                    val fileLength = encryptedFile.length()
                    require(fileLength >= parsedHeader.headerLength + NZL4_FOOTER_SIZE + 16L) {
                        "Truncated NZL4 archive missing footer"
                    }
                    val eofFooterBytes = ByteArray(NZL4_FOOTER_SIZE)
                    RandomAccessFile(encryptedFile, "r").use { raf ->
                        raf.seek(fileLength - NZL4_FOOTER_SIZE)
                        raf.readFully(eofFooterBytes)
                    }
                    val footer = parseAndVerifyNzl4Footer(
                        footerBytes = eofFooterBytes,
                        dataKey = parsedHeader.dataKey,
                        headerHash = parsedHeader.headerHash,
                        chunkPlainSize = parsedHeader.chunkPlainSize
                    )
                    val actualPayloadBytes = fileLength - parsedHeader.headerLength - NZL4_FOOTER_SIZE
                    require(actualPayloadBytes == footer.totalCipherPayloadBytes) {
                        "NZL4 archive length mismatch (truncated or modified archive)"
                    }

                    val cipherBuf = ByteArray(parsedHeader.chunkPlainSize + 16)
                    val plainOutBuf = ByteArray(parsedHeader.chunkPlainSize + 32)
                    val chunkCipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                    var sawFinalChunk = false
                    var writtenPlainBytes = 0L
                    try {
                        for (chunkIndex in 0L until footer.chunkCount) {
                            val isFinal = chunkIndex == footer.chunkCount - 1L
                            val plainStart = chunkIndex * parsedHeader.chunkPlainSize.toLong()
                            val plainLen = if (footer.totalPlainSize == 0L) {
                                0
                            } else {
                                minOf(parsedHeader.chunkPlainSize.toLong(), footer.totalPlainSize - plainStart).toInt()
                            }
                            val cipherLen = plainLen + 16
                            dis.readFully(cipherBuf, 0, cipherLen)
                            val written = decryptNzl4ChunkInto(
                                cipher = chunkCipher,
                                dataKey = parsedHeader.dataKey,
                                baseNonce = parsedHeader.baseNonce,
                                headerHash = parsedHeader.headerHash,
                                chunkIndex = chunkIndex,
                                isFinalChunk = isFinal,
                                cipherBuf = cipherBuf,
                                cipherLen = cipherLen,
                                plainOutBuf = plainOutBuf
                            )
                            if (written > 0) {
                                output.write(plainOutBuf, 0, written)
                                writtenPlainBytes += written.toLong()
                            }
                            if (isFinal) {
                                sawFinalChunk = true
                            }
                        }
                        require(sawFinalChunk) { "NZL4 stream did not terminate with an authenticated final chunk" }
                        require(writtenPlainBytes == footer.totalPlainSize) {
                            "NZL4 decrypted byte count mismatch"
                        }
                        val streamFooter = ByteArray(NZL4_FOOTER_SIZE)
                        dis.readFully(streamFooter)
                        require(streamFooter.contentEquals(eofFooterBytes)) { "NZL4 trailing footer mismatch" }
                        require(bis.read() < 0) { "Unexpected trailing bytes after NZL4 footer" }
                    } finally {
                        plainOutBuf.fill(0)
                        cipherBuf.fill(0)
                    }
                    return false
                }

                val wrapIvLen = dis.readUnsignedByte()
                require(wrapIvLen in 12..16) { "Corrupt envelope wrap IV" }
                val wrapIv = ByteArray(wrapIvLen)
                dis.readFully(wrapIv)

                val wrappedLen = dis.readUnsignedShort()
                require(wrappedLen in 32..128) { "Corrupt envelope wrapped key length" }
                val wrappedKey = ByteArray(wrappedLen)
                dis.readFully(wrappedKey)

                val dataKey = unwrapEnvelopeDataKey(wrapIv, wrappedKey)

                if (versionByte == ENVELOPE_MAGIC_V2[3].toInt() and 0xFF) {
                    val dataIvLen = dis.readUnsignedByte()
                    require(dataIvLen in 12..16) { "Corrupt v2 data IV" }
                    val dataIv = ByteArray(dataIvLen)
                    dis.readFully(dataIv)

                    val payloadCipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
                        init(Cipher.DECRYPT_MODE, dataKey, GCMParameterSpec(128, dataIv))
                    }
                    streamCipherTransform(bis, output, payloadCipher, SOFTWARE_BUFFER_SIZE)
                    return false
                } else if (versionByte == ENVELOPE_MAGIC_V3[3].toInt() and 0xFF) {
                    val baseNonce = ByteArray(12)
                    dis.readFully(baseNonce)
                    val chunkPlainSize = dis.readInt()
                    require(chunkPlainSize in 65_536..4_194_304) { "Corrupt v3 chunk size" }
                    val totalPlainSize = dis.readLong()
                    require(totalPlainSize >= 0L) { "Corrupt v3 total size" }

                    val cipherBuf = ByteArray(chunkPlainSize + 16)
                    val plainOutBuf = ByteArray(chunkPlainSize + 32)
                    val chunkCipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                    var remaining = totalPlainSize
                    var chunkIndex = 0L
                    while (remaining > 0L) {
                        val plainLen = minOf(chunkPlainSize.toLong(), remaining).toInt()
                        val cipherLen = plainLen + 16
                        dis.readFully(cipherBuf, 0, cipherLen)
                        val written = decryptV3ChunkInto(
                            cipher = chunkCipher,
                            dataKey = dataKey,
                            baseNonce = baseNonce,
                            chunkIndex = chunkIndex,
                            cipherBuf = cipherBuf,
                            cipherLen = cipherLen,
                            plainOutBuf = plainOutBuf
                        )
                        output.write(plainOutBuf, 0, written)
                        remaining -= plainLen.toLong()
                        chunkIndex += 1L
                    }
                    plainOutBuf.fill(0)
                    return false
                } else {
                    error("Unsupported vault archive version: $versionByte")
                }
            } else {
                requireVaultUnlockedForCrypto()
                // Legacy v1 format (direct Android Keystore key): use direct 64KB chunked update() instead of 512B CipherInputStream
                val ivLen = firstByte
                require(ivLen in 12..16) { "Corrupt vault file header" }
                val iv = ByteArray(ivLen)
                DataInputStream(bis).readFully(iv)
                val legacyKey = getLegacyMasterKeyOrNull() ?: getOrCreateMasterKey()
                val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
                    init(Cipher.DECRYPT_MODE, legacyKey, GCMParameterSpec(128, iv))
                }
                streamCipherTransform(bis, output, cipher, KEYSTORE_CHUNK_SIZE)
                return true
            }
        }
    }

    private fun streamCipherTransform(input: InputStream, output: OutputStream, cipher: Cipher, chunkSize: Int): Long {
        var totalInputBytes = 0L
        val inBuf = ByteArray(chunkSize)
        var outBuf = ByteArray(maxOf(cipher.getOutputSize(chunkSize), chunkSize + 64))
        while (true) {
            val read = input.read(inBuf)
            if (read < 0) break
            if (read == 0) continue
            totalInputBytes += read.toLong()
            val needed = maxOf(cipher.getOutputSize(read), read + 64)
            if (outBuf.size < needed) outBuf = ByteArray(needed)
            val written = cipher.update(inBuf, 0, read, outBuf, 0)
            if (written > 0) {
                output.write(outBuf, 0, written)
            }
        }
        val tailNeeded = maxOf(cipher.getOutputSize(0), 64)
        if (outBuf.size < tailNeeded) outBuf = ByteArray(tailNeeded)
        val tailWritten = cipher.doFinal(outBuf, 0)
        if (tailWritten > 0) {
            output.write(outBuf, 0, tailWritten)
        }
        return totalInputBytes
    }

    suspend fun exportBackToGallery(item: VaultMediaEntity): Result<Uri> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val encryptedFile = File(vaultDir, item.encryptedFileName)
            require(encryptedFile.exists()) { "Encrypted vault file missing" }

            // Decrypt and authenticate completely in a private staging file BEFORE inserting into MediaStore
            val stagedPlainTmp = File(previewCacheDir, ".restore_${item.id}_${UUID.randomUUID()}.tmp")
            var outUri: Uri? = null
            var restoredAndVerified = false
            try {
                val decryptDigest = MessageDigest.getInstance("SHA-256")
                BufferedOutputStream(
                    DigestOutputStream(FileOutputStream(stagedPlainTmp), decryptDigest),
                    SOFTWARE_BUFFER_SIZE
                ).use { out ->
                    decryptAnyVersionToStream(encryptedFile, out)
                    out.flush()
                }
                val expectedSha256 = decryptDigest.digest()
                val expectedSize = stagedPlainTmp.length()

                val collection = if (item.isVideo) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    } else {
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    }
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    } else {
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    }
                }
                val targetRelativeDir = resolveRestoredRelativeDir(item.originalPath, item.isVideo)
                val restoredTimestampMs = normalizeEpochMillis(item.dateAdded) ?: System.currentTimeMillis()
                val restoredTimestampSec = restoredTimestampMs / 1000L
                val uniqueDisplayName = resolveNonCollidingDisplayName(
                    collection = collection,
                    relativeDir = targetRelativeDir,
                    desiredName = item.displayName
                )

                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, uniqueDisplayName)
                    put(MediaStore.MediaColumns.MIME_TYPE, item.mimeType)
                    put(MediaStore.MediaColumns.DATE_TAKEN, restoredTimestampMs)
                    put(MediaStore.MediaColumns.DATE_ADDED, restoredTimestampSec)
                    put(MediaStore.MediaColumns.DATE_MODIFIED, restoredTimestampSec)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.MediaColumns.RELATIVE_PATH, targetRelativeDir)
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    } else {
                        @Suppress("DEPRECATION")
                        val legacyDir = File(Environment.getExternalStorageDirectory(), targetRelativeDir).apply {
                            mkdirs()
                        }
                        @Suppress("DEPRECATION")
                        put(MediaStore.MediaColumns.DATA, resolveSafeChildFile(legacyDir, uniqueDisplayName).absolutePath)
                    }
                }
                outUri = runCatching {
                    context.contentResolver.insert(collection, values)
                }.getOrNull() ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    context.contentResolver.insert(
                        MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                        values
                    )
                } else {
                    null
                } ?: error("Failed to create MediaStore entry")

                context.contentResolver.openOutputStream(outUri)?.use { rawOut ->
                    BufferedOutputStream(rawOut, SOFTWARE_BUFFER_SIZE).use { out ->
                        BufferedInputStream(FileInputStream(stagedPlainTmp), SOFTWARE_BUFFER_SIZE).use { input ->
                            input.copyTo(out, SOFTWARE_BUFFER_SIZE)
                        }
                        out.flush()
                    }
                } ?: error("Failed to write restored media")

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    values.put(MediaStore.MediaColumns.DATE_TAKEN, restoredTimestampMs)
                    values.put(MediaStore.MediaColumns.DATE_ADDED, restoredTimestampSec)
                    values.put(MediaStore.MediaColumns.DATE_MODIFIED, restoredTimestampSec)
                    context.contentResolver.update(outUri, values, null, null)
                }
                applyFileLastModifiedIfWritable(outUri, restoredTimestampMs)

                // Verify the published public copy matches expected byte length and SHA-256 before removing vault entry
                val verifyDigest = MessageDigest.getInstance("SHA-256")
                var actualRestoredSize = 0L
                val buf = ByteArray(SOFTWARE_BUFFER_SIZE)
                context.contentResolver.openInputStream(outUri)?.use { rawIn ->
                    while (true) {
                        val r = rawIn.read(buf)
                        if (r < 0) break
                        if (r > 0) {
                            verifyDigest.update(buf, 0, r)
                            actualRestoredSize += r.toLong()
                        }
                    }
                } ?: error("Failed to read back restored MediaStore entry for verification")

                require(actualRestoredSize == expectedSize) {
                    "Restored file size mismatch (expected $expectedSize, got $actualRestoredSize)"
                }
                require(MessageDigest.isEqual(verifyDigest.digest(), expectedSha256)) {
                    "Restored file SHA-256 verification failed"
                }
                restoredAndVerified = true

                val vaultDeleted = deleteVaultItem(item.id)
                check(vaultDeleted) { "Restored file confirmed, but failed removing vault entry ${item.id}" }
                outUri
            } catch (t: Throwable) {
                if (!restoredAndVerified && outUri != null) {
                    runCatching { context.contentResolver.delete(outUri, null, null) }
                }
                throw t
            } finally {
                stagedPlainTmp.delete()
            }
        }
    }

    private fun resolveNonCollidingDisplayName(collection: Uri, relativeDir: String, desiredName: String): String {
        val cleanDesired = sanitizeFileName(desiredName, fallback = "restored_media")
        val dotIdx = cleanDesired.lastIndexOf('.')
        val stem = if (dotIdx > 0) cleanDesired.substring(0, dotIdx) else cleanDesired
        val ext = if (dotIdx in 1 until cleanDesired.lastIndex) cleanDesired.substring(dotIdx) else ""

        for (attempt in 0..999) {
            val suffix = if (attempt == 0) "" else " ($attempt)"
            val trimmedStem = stem.take((120 - ext.length - suffix.length).coerceAtLeast(1))
            val candidate = sanitizeFileName("$trimmedStem$suffix$ext", fallback = "restored_media")
            if (!mediaStoreEntryExists(collection, relativeDir, candidate)) {
                return candidate
            }
        }
        return sanitizeFileName("${stem.take(64)}_${System.currentTimeMillis()}$ext", fallback = "restored_media")
    }

    internal fun resolveRestoredRelativeDir(originalPath: String, isVideo: Boolean): String {
        val fallback = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        val normalized = originalPath.trim().replace('\\', '/')
        if (normalized.isEmpty()) return fallback
        val lastSlash = normalized.lastIndexOf('/')
        val parent = if (lastSlash > 0) normalized.substring(0, lastSlash) else return fallback

        val stripped = when {
            parent.startsWith("/storage/emulated/") -> {
                val remainder = parent.removePrefix("/storage/emulated/")
                val userSlash = remainder.indexOf('/')
                if (userSlash >= 0) remainder.substring(userSlash + 1) else ""
            }
            parent.startsWith("/storage/") -> {
                val remainder = parent.removePrefix("/storage/")
                val volSlash = remainder.indexOf('/')
                if (volSlash >= 0) remainder.substring(volSlash + 1) else ""
            }
            parent.startsWith("/sdcard/") -> parent.removePrefix("/sdcard/")
            parent.startsWith("/mnt/sdcard/") -> parent.removePrefix("/mnt/sdcard/")
            else -> parent.trimStart('/')
        }.trim('/')

        val isInternalAppPath = stripped.isEmpty() ||
            stripped.startsWith("data/", ignoreCase = true) ||
            stripped.startsWith("tmp/", ignoreCase = true) ||
            stripped.startsWith("var/", ignoreCase = true) ||
            stripped.startsWith("Users/", ignoreCase = true) ||
            stripped.contains("/cache/", ignoreCase = true)
        return if (isInternalAppPath) fallback else stripped
    }

    private fun resolveSourceTimestampMillis(sourceUri: Uri, explicitTimestampMs: Long?): Long {
        normalizeEpochMillis(explicitTimestampMs)?.let { return it }
        if ("content".equals(sourceUri.scheme, ignoreCase = true)) {
            runCatching {
                val cols = arrayOf(
                    MediaStore.MediaColumns.DATE_TAKEN,
                    MediaStore.MediaColumns.DATE_MODIFIED,
                    MediaStore.MediaColumns.DATE_ADDED
                )
                context.contentResolver.query(sourceUri, cols, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val takenIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
                        val modIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                        val addIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
                        val taken = if (takenIdx >= 0) normalizeEpochMillis(cursor.getLong(takenIdx)) else null
                        if (taken != null) return taken
                        val modified = if (modIdx >= 0) normalizeEpochMillis(cursor.getLong(modIdx)) else null
                        if (modified != null) return modified
                        val added = if (addIdx >= 0) normalizeEpochMillis(cursor.getLong(addIdx)) else null
                        if (added != null) return added
                    }
                }
            }
        } else if ("file".equals(sourceUri.scheme, ignoreCase = true)) {
            sourceUri.path?.let { path ->
                val lastMod = File(path).lastModified()
                normalizeEpochMillis(lastMod)?.let { return it }
            }
        }
        return System.currentTimeMillis()
    }

    private fun normalizeEpochMillis(raw: Long?): Long? {
        if (raw == null || raw <= 0L) return null
        return if (raw < 10_000_000_000L) raw * 1000L else raw
    }

    private fun applyFileLastModifiedIfWritable(uri: Uri, timestampMs: Long) {
        if (timestampMs <= 0L) return
        runCatching {
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(MediaStore.MediaColumns.DATA)
                    if (idx >= 0) {
                        val path = c.getString(idx)
                        if (!path.isNullOrBlank()) {
                            val file = File(path)
                            if (file.exists() && file.canWrite()) {
                                file.setLastModified(timestampMs)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun mediaStoreEntryExists(collection: Uri, relativeDir: String, displayName: String): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val found = runCatching {
                val projection = arrayOf(MediaStore.MediaColumns._ID)
                val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND " +
                    "(${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} = ?)"
                val args = arrayOf(displayName, "$relativeDir/", relativeDir)
                context.contentResolver.query(collection, projection, selection, args, null)?.use { cursor ->
                    cursor.count > 0
                } ?: false
            }.getOrDefault(false)
            if (found) return true
        } else {
            @Suppress("DEPRECATION")
            val legacyDir = File(Environment.getExternalStorageDirectory(), relativeDir)
            if (resolveSafeChildFile(legacyDir, displayName).exists()) return true
        }
        return false
    }

    suspend fun deleteVaultItem(id: Long): Boolean = withContext(Dispatchers.IO) {
        val item = vaultMediaDao.getById(id) ?: return@withContext false
        File(vaultDir, item.encryptedFileName).delete()
        thumbArchiveFile(item.encryptedFileName).delete()
        metaArchiveFile(item.encryptedFileName).delete()
        previewFileFor(item).delete()
        File(previewThumbDir, "thumb_${item.id}.jpg").delete()
        vaultMediaDao.deleteById(id)
        true
    }

    /**
     * Scans `filesDir/nizhal_vault` for `.nzl` archives that are missing from Room (for example,
     * after DB corruption or missing migration) and reconstructs index entries from encrypted
     * self-describing metadata sidecars (and fallback archive inspection for legacy files).
     */
    suspend fun rebuildVaultIndex(): Result<VaultRebuildSummary> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val existingNames = vaultMediaDao.getAllVaultMedia().first()
                .mapTo(HashSet()) { it.encryptedFileName }
            val archives = vaultDir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".nzl", ignoreCase = true) }
                ?.sortedBy { it.lastModified() }
                ?: emptyList()

            var restored = 0
            var skipped = 0
            for (archive in archives) {
                if (archive.name in existingNames) {
                    skipped++
                    continue
                }
                val meta = readSelfDescribingMetadata(archive)
                val restoredEntity = VaultMediaEntity(
                    originalMediaId = meta.originalMediaId,
                    originalPath = meta.originalPath,
                    encryptedFileName = archive.name,
                    displayName = meta.displayName,
                    mimeType = meta.mimeType,
                    sizeBytes = meta.sizeBytes,
                    isVideo = meta.isVideo,
                    dateAdded = meta.dateAdded
                )
                vaultMediaDao.insert(restoredEntity)
                existingNames.add(archive.name)
                restored++
            }
            if (restored > 0) {
                wipePreviewCaches(context)
            }
            VaultRebuildSummary(
                scannedArchives = archives.size,
                restoredCount = restored,
                alreadyIndexedCount = skipped
            )
        }
    }

    private fun readSelfDescribingMetadata(archiveFile: File): VaultArchiveMetadata {
        val magic = ByteArray(4)
        val hasMagic = runCatching {
            FileInputStream(archiveFile).use { fis -> fis.read(magic) == 4 }
        }.getOrDefault(false)
        if (hasMagic && magic.contentEquals(ENVELOPE_MAGIC_V4)) {
            runCatching {
                RandomAccessFile(archiveFile, "r").use { raf ->
                    raf.seek(4L)
                    val header = readAndVerifyNzl4Header(magic) { dst, off, len ->
                        raf.readFully(dst, off, len)
                    }
                    val fileLen = raf.length()
                    if (header.metadata.sizeBytes <= 0L && fileLen >= header.headerLength + NZL4_FOOTER_SIZE + 16L) {
                        raf.seek(fileLen - NZL4_FOOTER_SIZE)
                        val footerBytes = ByteArray(NZL4_FOOTER_SIZE)
                        raf.readFully(footerBytes)
                        val footer = parseAndVerifyNzl4Footer(
                            footerBytes = footerBytes,
                            dataKey = header.dataKey,
                            headerHash = header.headerHash,
                            chunkPlainSize = header.chunkPlainSize
                        )
                        return@use header.metadata.copy(sizeBytes = footer.totalPlainSize)
                    }
                    header.metadata
                }
            }.getOrNull()?.let { return it }
        }
        val encMeta = metaArchiveFile(archiveFile.name)
        if (encMeta.exists() && encMeta.length() > 16L) {
            runCatching { decryptFileToBytes(encMeta) }.getOrNull()?.let { plainMeta ->
                decodeVaultMetadata(plainMeta)?.let { return it }
            }
        }
        val isSeekableVideo = hasMagic && magic.contentEquals(ENVELOPE_MAGIC_V3)
        val ext = if (isSeekableVideo) "mp4" else "jpg"
        val shortStem = archiveFile.name.removeSuffix(".nzl").take(8).ifBlank { "item" }
        return VaultArchiveMetadata(
            originalMediaId = null,
            originalPath = "",
            displayName = "Recovered_$shortStem.$ext",
            mimeType = if (isSeekableVideo) "video/mp4" else "image/jpeg",
            sizeBytes = archiveFile.length(),
            isVideo = isSeekableVideo,
            dateAdded = archiveFile.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
        )
    }

    internal fun encodeVaultMetadata(meta: VaultArchiveMetadata): ByteArray {
        val baos = ByteArrayOutputStream(256)
        DataOutputStream(baos).use { dos ->
            dos.write(VAULT_META_MAGIC)
            dos.writeByte(VAULT_META_VERSION)
            dos.writeBoolean(meta.originalMediaId != null)
            if (meta.originalMediaId != null) {
                dos.writeLong(meta.originalMediaId)
            }
            dos.writeUTF(meta.originalPath)
            dos.writeUTF(meta.displayName)
            dos.writeUTF(meta.mimeType)
            dos.writeLong(meta.sizeBytes)
            dos.writeBoolean(meta.isVideo)
            dos.writeLong(meta.dateAdded)
        }
        return baos.toByteArray()
    }

    internal fun decodeVaultMetadata(bytes: ByteArray): VaultArchiveMetadata? = runCatching {
        DataInputStream(bytes.inputStream()).use { dis ->
            val magic = ByteArray(4)
            dis.readFully(magic)
            if (!magic.contentEquals(VAULT_META_MAGIC)) return null
            val version = dis.readUnsignedByte()
            if (version != VAULT_META_VERSION) return null
            val hasOrigId = dis.readBoolean()
            val origId = if (hasOrigId) dis.readLong() else null
            val origPath = dis.readUTF()
            val displayName = dis.readUTF()
            val mimeType = dis.readUTF()
            val sizeBytes = dis.readLong()
            val isVideo = dis.readBoolean()
            val dateAdded = dis.readLong()
            VaultArchiveMetadata(
                originalMediaId = origId,
                originalPath = origPath,
                displayName = displayName,
                mimeType = mimeType,
                sizeBytes = sizeBytes,
                isVideo = isVideo,
                dateAdded = dateAdded
            )
        }
    }.getOrNull()

    fun clearFullPreviewsOnly() {
        previewCacheDir.listFiles()?.forEach { it.deleteRecursively() }
    }

    fun clearDecryptedPreviews() {
        wipePreviewCaches(context)
    }

    /**
     * Safely migrates legacy Keystore-wrapped archives (`v1`, `NZL2`, `NZL3`, `NZL4`, `.thumb`, `.meta`)
     * to the active PIN-bound Vault Master Key (VMK) while unlocked, using atomic staging + SHA-256
     * verification so original archives are never lost on interruption.
     */
    suspend fun migrateLegacyArchivesToActiveKey(): Int = withContext(Dispatchers.IO) {
        val lock = appLockManager ?: return@withContext 0
        if (!lock.isVaultUnlocked.value || lock.isStoreCorrupted()) return@withContext 0
        val activeVmk = lock.getActiveVaultMasterKey() ?: return@withContext 0
        val files = vaultDir.listFiles()?.filter { it.isFile && !it.name.contains(".tmp") && !it.name.contains(".bak") }
            ?: return@withContext 0
        var migratedCount = 0
        for (file in files) {
            currentCoroutineContext().ensureActive()
            if (isFileWrappedWithKey(file, activeVmk)) continue
            val isSidecar = file.name.endsWith(".thumb") || file.name.endsWith(".meta")
            val isNzlArchive = file.name.endsWith(".nzl", ignoreCase = true)
            if (!isSidecar && !isNzlArchive) continue

            val migrated = runCatching {
                val tmp = File(vaultDir, "${file.name}.vmkmig_${UUID.randomUUID()}")
                val bak = File(vaultDir, "${file.name}.vmkbak_${UUID.randomUUID()}")
                try {
                    if (isSidecar) {
                        val plainBytes = decryptFileToBytes(file)
                        encryptBytesToFile(plainBytes, tmp)
                        val verifyBytes = decryptFileToBytes(tmp)
                        require(plainBytes.contentEquals(verifyBytes)) { "Sidecar migration verification failed" }
                    } else {
                        val meta = readSelfDescribingMetadata(file)
                        val plainTmp = File(previewCacheDir, ".mig_${UUID.randomUUID()}")
                        try {
                            val sha = MessageDigest.getInstance("SHA-256")
                            BufferedOutputStream(
                                DigestOutputStream(FileOutputStream(plainTmp), sha),
                                SOFTWARE_BUFFER_SIZE
                            ).use { out ->
                                decryptAnyVersionToStream(file, out)
                                out.flush()
                            }
                            val expectedHash = sha.digest()
                            val spec = BufferedInputStream(FileInputStream(plainTmp), SOFTWARE_BUFFER_SIZE).use { inp ->
                                encryptNzl4ToFile(inp, tmp, meta)
                            }
                            verifyWrittenArchive(tmp, spec.expectedFileLength, spec.plainBytes, expectedHash)
                        } finally {
                            plainTmp.delete()
                        }
                    }
                    moveAtomically(file, bak)
                    try {
                        moveAtomically(tmp, file)
                        bak.delete()
                    } catch (swapErr: Throwable) {
                        if (!file.exists() && bak.exists()) {
                            runCatching { moveAtomically(bak, file) }
                        }
                        throw swapErr
                    }
                    true
                } finally {
                    tmp.delete()
                    if (file.exists()) bak.delete()
                }
            }.getOrDefault(false)
            if (migrated) migratedCount++
        }
        migratedCount
    }

    private fun isFileWrappedWithKey(file: File, key: SecretKey): Boolean {
        return runCatching {
            FileInputStream(file).use { fis ->
                val dis = DataInputStream(fis)
                val magic = ByteArray(4)
                if (fis.read(magic) != 4) return false
                if (!magic.contentEquals(ENVELOPE_MAGIC_V2) &&
                    !magic.contentEquals(ENVELOPE_MAGIC_V3) &&
                    !magic.contentEquals(ENVELOPE_MAGIC_V4)
                ) {
                    return false
                }
                if (magic.contentEquals(ENVELOPE_MAGIC_V4)) {
                    dis.readUnsignedByte() // version
                }
                val wrapIvLen = dis.readUnsignedByte()
                if (wrapIvLen !in 12..16) return false
                val wrapIv = ByteArray(wrapIvLen)
                dis.readFully(wrapIv)
                val wrappedLen = dis.readUnsignedShort()
                if (wrappedLen !in 32..128) return false
                val wrappedKey = ByteArray(wrappedLen)
                dis.readFully(wrappedKey)
                val raw = unwrapWithKey(key, wrapIv, wrappedKey)
                raw.fill(0)
                true
            }
        }.getOrDefault(false)
    }

    /**
     * Permanently wipes all encrypted vault files, sidecars, previews, and DB rows.
     * ONLY called after explicit user confirmation on a corrupted lock-store reset screen.
     */
    suspend fun wipeAllVaultDataForConfirmedReset() = withContext(Dispatchers.IO) {
        val items = runCatching { vaultMediaDao.getAllVaultMedia().first() }.getOrDefault(emptyList())
        items.forEach { runCatching { vaultMediaDao.deleteById(it.id) } }
        vaultDir.listFiles()?.forEach { it.deleteRecursively() }
        wipePreviewCaches(context)
    }

    internal suspend fun listVaultEntitiesSnapshot(): List<VaultMediaEntity> = withContext(Dispatchers.IO) {
        vaultMediaDao.getAllVaultMedia().first()
    }

    internal fun checkAvailableRestoreStorageBytes(): Long = availableStorageBytesProvider()

    internal fun streamDecryptedItemForBackup(item: VaultMediaEntity, output: OutputStream) {
        val archive = File(vaultDir, item.encryptedFileName)
        require(archive.exists()) { "Encrypted vault archive missing: ${item.displayName}" }
        decryptAnyVersionToStream(archive, output)
    }

    internal fun readDecryptedThumbForBackup(item: VaultMediaEntity): ByteArray? {
        val encThumb = thumbArchiveFile(item.encryptedFileName)
        if (!encThumb.exists()) return null
        return runCatching { decryptFileToBytes(encThumb) }.getOrNull()
    }

    internal suspend fun restoreStreamedItemFromBackup(
        plainInput: InputStream,
        thumbBytes: ByteArray?,
        metadata: VaultArchiveMetadata
    ): VaultMediaEntity = withContext(Dispatchers.IO) {
        val encryptedFileName = "${UUID.randomUUID()}.nzl"
        val destFile = File(vaultDir, encryptedFileName)
        val tmpFile = File(vaultDir, "$encryptedFileName.tmp")
        val encThumbFile = thumbArchiveFile(encryptedFileName)
        val encMetaFile = metaArchiveFile(encryptedFileName)
        try {
            currentCoroutineContext().ensureActive()
            val shaDigest = MessageDigest.getInstance("SHA-256")
            val writtenSpec = DigestInputStream(
                BufferedInputStream(plainInput, SOFTWARE_BUFFER_SIZE),
                shaDigest
            ).use { digestIn ->
                encryptNzl4ToFile(digestIn, tmpFile, metadata)
            }
            val sourceDigest = shaDigest.digest()
            if (!tmpFile.renameTo(destFile)) {
                tmpFile.copyTo(destFile, overwrite = true)
                tmpFile.delete()
            }
            verifyWrittenArchive(
                encryptedFile = destFile,
                expectedFileLength = writtenSpec.expectedFileLength,
                expectedPlainBytes = writtenSpec.plainBytes,
                expectedSha256 = sourceDigest
            )
            if (thumbBytes != null && thumbBytes.isNotEmpty()) {
                runCatching { encryptBytesToFile(thumbBytes, encThumbFile) }
            }
            val finalMeta = metadata.copy(sizeBytes = writtenSpec.plainBytes)
            runCatching { encryptBytesToFile(encodeVaultMetadata(finalMeta), encMetaFile) }
            val entity = VaultMediaEntity(
                originalMediaId = finalMeta.originalMediaId,
                originalPath = finalMeta.originalPath,
                encryptedFileName = encryptedFileName,
                displayName = finalMeta.displayName,
                mimeType = finalMeta.mimeType,
                sizeBytes = writtenSpec.plainBytes,
                isVideo = finalMeta.isVideo,
                dateAdded = finalMeta.dateAdded
            )
            val insertedId = vaultMediaDao.insert(entity)
            entity.copy(id = insertedId)
        } catch (t: Throwable) {
            tmpFile.delete()
            destFile.delete()
            encThumbFile.delete()
            encMetaFile.delete()
            throw t
        }
    }

    companion object {
        private const val VAULT_KEY_ALIAS_V1 = "nizhal_vault_aes256_gcm_key"
        private const val VAULT_KEY_ALIAS_V2 = "nizhal_vault_aes256_gcm_key_v2"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IO_BUFFER_SIZE = 65_536
        private const val KEYSTORE_CHUNK_SIZE = 65_536
        private const val SOFTWARE_BUFFER_SIZE = 262_144
        private const val SEEKABLE_CHUNK_PLAIN_SIZE = 1_048_576
        private val ENVELOPE_MAGIC_V2 = byteArrayOf('N'.code.toByte(), 'Z'.code.toByte(), 'L'.code.toByte(), '2'.code.toByte())
        private val ENVELOPE_MAGIC_V3 = byteArrayOf('N'.code.toByte(), 'Z'.code.toByte(), 'L'.code.toByte(), '3'.code.toByte())
        private val ENVELOPE_MAGIC_V4 = byteArrayOf('N'.code.toByte(), 'Z'.code.toByte(), 'L'.code.toByte(), '4'.code.toByte())
        private const val NZL4_FORMAT_VERSION = 1
        private val NZL4_FOOTER_MAGIC = byteArrayOf('N'.code.toByte(), 'Z'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte())
        private val NZL4_FOOTER_LABEL = "NZL4_FOOTER".toByteArray(Charsets.US_ASCII)
        private const val NZL4_FOOTER_SIZE = 56
        private val VAULT_META_MAGIC = byteArrayOf('N'.code.toByte(), 'Z'.code.toByte(), 'L'.code.toByte(), 'M'.code.toByte())
        private const val VAULT_META_VERSION = 1

        @JvmStatic
        private fun queryAvailableStorageBytes(targetDir: File): Long = runCatching {
            val dir = if (targetDir.exists()) targetDir else targetDir.parentFile ?: targetDir
            dir.mkdirs()
            val statBytes = StatFs(dir.absolutePath).availableBytes
            if ("robolectric".equals(Build.FINGERPRINT, ignoreCase = true) && statBytes == 0L) {
                dir.usableSpace.takeIf { it > 0L } ?: Long.MAX_VALUE
            } else {
                statBytes
            }
        }.getOrDefault(Long.MAX_VALUE)

        @JvmStatic
        @VisibleForTesting
        fun createForTesting(context: Context, vaultMediaDao: VaultMediaDao, keyOverride: SecretKey): VaultManager =
            VaultManager(context, vaultMediaDao, keyOverride)

        @JvmStatic
        fun wipePreviewCaches(context: Context) {
            listOf("vault_preview", "vault_thumb").forEach { dirName ->
                val dir = File(context.cacheDir, dirName)
                if (dir.exists()) {
                    dir.listFiles()?.forEach { child ->
                        child.deleteRecursively()
                    }
                }
            }
        }
    }
}

private fun chunkIndexToBytes(chunkIndex: Long): ByteArray = ByteBuffer.allocate(8).putLong(chunkIndex).array()

private fun deriveChunkNonce(baseNonce: ByteArray, chunkIndex: Long): ByteArray {
    val nonce = baseNonce.copyOf(12)
    val idxBytes = chunkIndexToBytes(chunkIndex)
    for (i in 0 until 8) {
        nonce[4 + i] = (nonce[4 + i].toInt() xor idxBytes[i].toInt()).toByte()
    }
    return nonce
}

private fun buildNzl4ChunkAad(headerHash: ByteArray, chunkIndex: Long, isFinalChunk: Boolean): ByteArray =
    ByteBuffer.allocate(headerHash.size + 9)
        .put(headerHash)
        .putLong(chunkIndex)
        .put(if (isFinalChunk) 1.toByte() else 0.toByte())
        .array()

private fun buildNzl4FooterAad(headerHash: ByteArray): ByteArray = headerHash + "NZL4_FOOTER".toByteArray(Charsets.US_ASCII)

private fun decryptNzl4ChunkInto(
    cipher: Cipher,
    dataKey: SecretKeySpec,
    baseNonce: ByteArray,
    headerHash: ByteArray,
    chunkIndex: Long,
    isFinalChunk: Boolean,
    cipherBuf: ByteArray,
    cipherLen: Int,
    plainOutBuf: ByteArray
): Int {
    val nonce = deriveChunkNonce(baseNonce, chunkIndex)
    val aad = buildNzl4ChunkAad(headerHash, chunkIndex, isFinalChunk)
    cipher.init(Cipher.DECRYPT_MODE, dataKey, GCMParameterSpec(128, nonce))
    cipher.updateAAD(aad)
    return cipher.doFinal(cipherBuf, 0, cipherLen, plainOutBuf, 0)
}

private fun decryptV3ChunkInto(
    cipher: Cipher,
    dataKey: SecretKeySpec,
    baseNonce: ByteArray,
    chunkIndex: Long,
    cipherBuf: ByteArray,
    cipherLen: Int,
    plainOutBuf: ByteArray
): Int {
    val nonce = deriveChunkNonce(baseNonce, chunkIndex)
    val aad = chunkIndexToBytes(chunkIndex)
    cipher.init(Cipher.DECRYPT_MODE, dataKey, GCMParameterSpec(128, nonce))
    cipher.updateAAD(aad)
    return cipher.doFinal(cipherBuf, 0, cipherLen, plainOutBuf, 0)
}
