package com.nizhal.gallery.core.database.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.annotation.VisibleForTesting
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal interface VaultFieldKeyProvider {
    fun getOrCreateKey(): SecretKey
}

private object AndroidVaultFieldKeyProvider : VaultFieldKeyProvider {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val ROOM_KEY_ALIAS = "nizhal_room_vault_fields_aes256_gcm_key"

    @Volatile
    private var robolectricFallbackKey: SecretKey? = null

    @Synchronized
    override fun getOrCreateKey(): SecretKey {
        if ("robolectric".equals(Build.FINGERPRINT, ignoreCase = true)) {
            robolectricFallbackKey?.let { return it }
            val key = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
            return SecretKeySpec(key, "AES").also { robolectricFallbackKey = it }
        }
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(ROOM_KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            ROOM_KEY_ALIAS,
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

internal object VaultMetadataFieldCipher {
    const val AAD_ORIGINAL_PATH = "vault_media.originalPath"
    const val AAD_DISPLAY_NAME = "vault_media.displayName"
    const val AAD_FACE_EMBEDDING = "ml_faces.embedding"
    const val AAD_OCR_TEXT = "ocr_indexed_text.text"

    private const val CIPHER_PREFIX = "NZLENC1:"
    private val BYTE_CIPHER_MAGIC = "NZLB1".toByteArray(Charsets.US_ASCII)
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_IV_BYTES = 12
    private const val GCM_TAG_BITS = 128

    @Volatile
    private var keyProvider: VaultFieldKeyProvider = AndroidVaultFieldKeyProvider

    @VisibleForTesting
    internal fun setKeyProviderForTest(provider: VaultFieldKeyProvider?) {
        keyProvider = provider ?: AndroidVaultFieldKeyProvider
    }

    fun encryptField(plaintext: String, columnAad: String): String {
        val key = keyProvider.getOrCreateKey()
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, key)
            updateAAD(columnAad.toByteArray(Charsets.UTF_8))
        }
        val iv = cipher.iv
        require(iv.size == GCM_IV_BYTES) { "Unexpected GCM IV length" }
        val cipherText = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + cipherText.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(cipherText, 0, combined, iv.size, cipherText.size)
        return CIPHER_PREFIX + Base64.getEncoder().withoutPadding().encodeToString(combined)
    }

    fun decryptField(stored: String, columnAad: String): String {
        if (!stored.startsWith(CIPHER_PREFIX)) {
            return stored
        }
        return decryptOrNull(stored, columnAad) ?: ""
    }

    fun isValidCiphertext(stored: String, columnAad: String): Boolean {
        if (!stored.startsWith(CIPHER_PREFIX)) return false
        return decryptOrNull(stored, columnAad) != null
    }

    fun encryptBytes(plainBytes: ByteArray, columnAad: String): ByteArray {
        val key = keyProvider.getOrCreateKey()
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, key)
            updateAAD(columnAad.toByteArray(Charsets.UTF_8))
        }
        val iv = cipher.iv
        require(iv.size == GCM_IV_BYTES) { "Unexpected GCM IV length" }
        val cipherText = cipher.doFinal(plainBytes)
        val out = ByteArray(BYTE_CIPHER_MAGIC.size + iv.size + cipherText.size)
        System.arraycopy(BYTE_CIPHER_MAGIC, 0, out, 0, BYTE_CIPHER_MAGIC.size)
        System.arraycopy(iv, 0, out, BYTE_CIPHER_MAGIC.size, iv.size)
        System.arraycopy(cipherText, 0, out, BYTE_CIPHER_MAGIC.size + iv.size, cipherText.size)
        return out
    }

    fun decryptBytesOrNull(stored: ByteArray, columnAad: String): ByteArray? {
        if (stored.size <= BYTE_CIPHER_MAGIC.size + GCM_IV_BYTES + 16) return null
        for (i in BYTE_CIPHER_MAGIC.indices) {
            if (stored[i] != BYTE_CIPHER_MAGIC[i]) return null
        }
        return try {
            val ivStart = BYTE_CIPHER_MAGIC.size
            val cipherStart = ivStart + GCM_IV_BYTES
            val iv = stored.copyOfRange(ivStart, cipherStart)
            val cipherText = stored.copyOfRange(cipherStart, stored.size)
            val key = keyProvider.getOrCreateKey()
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
                updateAAD(columnAad.toByteArray(Charsets.UTF_8))
            }
            cipher.doFinal(cipherText)
        } catch (_: Throwable) {
            null
        }
    }

    fun isEncryptedBytePayload(stored: ByteArray): Boolean {
        if (stored.size <= BYTE_CIPHER_MAGIC.size + GCM_IV_BYTES + 16) return false
        return BYTE_CIPHER_MAGIC.indices.all { i -> stored[i] == BYTE_CIPHER_MAGIC[i] }
    }

    fun floatArrayToBytes(values: FloatArray): ByteArray {
        val buffer = ByteBuffer.allocate(values.size * Float.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        values.forEach { buffer.putFloat(it) }
        return buffer.array()
    }

    fun bytesToFloatArray(bytes: ByteArray): FloatArray {
        if (bytes.isEmpty() || bytes.size % Float.SIZE_BYTES != 0) return FloatArray(0)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val count = bytes.size / Float.SIZE_BYTES
        return FloatArray(count) { buffer.float }
    }

    private fun decryptOrNull(stored: String, columnAad: String): String? {
        return try {
            val encoded = stored.removePrefix(CIPHER_PREFIX)
            val combined = Base64.getDecoder().decode(encoded)
            if (combined.size <= GCM_IV_BYTES + 16) return null
            val iv = combined.copyOfRange(0, GCM_IV_BYTES)
            val cipherText = combined.copyOfRange(GCM_IV_BYTES, combined.size)
            val key = keyProvider.getOrCreateKey()
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
                updateAAD(columnAad.toByteArray(Charsets.UTF_8))
            }
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        } catch (_: Throwable) {
            null
        }
    }
}
