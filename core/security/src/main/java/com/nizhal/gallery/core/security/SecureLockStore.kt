package com.nizhal.gallery.core.security

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.annotation.VisibleForTesting
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private val dataStoreRegistry = ConcurrentHashMap<String, DataStore<Preferences>>()

private fun lockStoreFor(context: Context): DataStore<Preferences> {
    val file = context.applicationContext.preferencesDataStoreFile("nizhal_lock_secure").canonicalFile
    return dataStoreRegistry.computeIfAbsent(file.path) {
        PreferenceDataStoreFactory.create(
            produceFile = { file }
        )
    }
}

/**
 * Crash-safe lock credential store backed by Jetpack Preferences DataStore + an AndroidKeyStore
 * AES-256-GCM key, with a one-time migration from legacy [EncryptedSharedPreferences] and automatic
 * recovery ("needs re-setup" notice instead of startup crash loop) if Keystore material is invalidated.
 */
internal class SecureLockStore(
    private val context: Context
) : SharedPreferences {

    @VisibleForTesting
    internal var legacyPrefsProvider: ((Context, String) -> SharedPreferences)? = null

    @VisibleForTesting
    internal var storeKeyProvider: (() -> SecretKey)? = null

    private val appContext: Context = context.applicationContext
    private val cache = ConcurrentHashMap<String, Any>()
    private val listeners = CopyOnWriteArraySet<SharedPreferences.OnSharedPreferenceChangeListener>()
    private val initLock = Any()
    private val persistMutex = Mutex()
    private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var loaded: Boolean = false

    private val _lockResetRequiredNotice = MutableStateFlow(false)
    val lockResetRequiredNotice: StateFlow<Boolean> = _lockResetRequiredNotice.asStateFlow()

    @VisibleForTesting
    internal fun resetInMemoryStateForTest() {
        synchronized(initLock) {
            cache.clear()
            loaded = false
            _lockResetRequiredNotice.value = false
        }
    }

    private val dataStore: DataStore<Preferences>
        get() = lockStoreFor(appContext)

    suspend fun warmUp() {
        if (!loaded) {
            loadOrRecover()
        }
    }

    fun acknowledgeResetNotice() {
        ensureLoaded()
        _lockResetRequiredNotice.value = false
        persistScope.launch {
            persistMutex.withLock {
                runCatching {
                    dataStore.edit { prefs ->
                        prefs[KEY_RESET_NOTICE] = false
                    }
                }
            }
        }
    }

    private fun ensureLoaded() {
        if (!loaded) {
            loadOrRecover()
        }
    }

    private fun loadOrRecover() {
        synchronized(initLock) {
            if (loaded) return
            val dataStorePrefs = try {
                runBlocking(Dispatchers.IO) {
                    dataStore.data
                        .catch { err ->
                            if (err is CorruptionException) emit(emptyPreferences()) else throw err
                        }
                        .first()
                }
            } catch (_: Throwable) {
                recoverFromCorruptionLocked(clearResetNotice = false)
                loaded = true
                return
            }

            if (dataStorePrefs[KEY_RESET_NOTICE] == true) {
                _lockResetRequiredNotice.value = true
            }

            val existingBlob = dataStorePrefs[KEY_SECURE_BLOB]
            if (!existingBlob.isNullOrBlank()) {
                try {
                    val decodedMap = decryptMapBlob(existingBlob)
                    cache.clear()
                    cache.putAll(decodedMap)
                    loaded = true
                    return
                } catch (_: Throwable) {
                    recoverFromCorruptionLocked(clearResetNotice = false)
                    loaded = true
                    return
                }
            }

            val legacyFile = legacySharedPrefsFile()
            if (legacyFile.exists() || legacyPrefsProvider != null) {
                try {
                    val factory = legacyPrefsProvider ?: ::openLegacyEncryptedSharedPrefs
                    val legacyPrefs = factory(appContext, LEGACY_PREFS_NAME)
                    val migrated = HashMap<String, Any>()
                    legacyPrefs.all.forEach { (k, v) ->
                        if (v != null && (v is String || v is Int || v is Long || v is Boolean || v is Float)) {
                            migrated[k] = v
                        }
                    }
                    cache.clear()
                    cache.putAll(migrated)
                    if (migrated.isNotEmpty()) {
                        runBlocking(Dispatchers.IO) { persistSnapshotLocked() }
                    }
                    deleteLegacyPrefsFiles()
                    loaded = true
                    return
                } catch (_: Throwable) {
                    recoverFromCorruptionLocked(clearResetNotice = false)
                    loaded = true
                    return
                }
            }

            loaded = true
        }
    }

    private fun recoverFromCorruptionLocked(clearResetNotice: Boolean) {
        cache.clear()
        deleteLegacyPrefsFiles()
        deleteKeystoreAlias(LOCK_STORE_KEY_ALIAS)
        deleteKeystoreAlias(LEGACY_MASTER_KEY_ALIAS)
        runCatching {
            runBlocking(Dispatchers.IO) {
                persistMutex.withLock {
                    dataStore.edit { prefs ->
                        prefs.remove(KEY_SECURE_BLOB)
                        prefs[KEY_RESET_NOTICE] = !clearResetNotice
                    }
                }
            }
        }
        _lockResetRequiredNotice.value = !clearResetNotice
    }

    private fun legacySharedPrefsFile(): File {
        val dataRoot = appContext.applicationInfo?.dataDir?.let { File(it) }
            ?: appContext.filesDir.parentFile
            ?: appContext.filesDir
        return File(File(dataRoot, "shared_prefs"), "$LEGACY_PREFS_NAME.xml")
    }

    private fun deleteLegacyPrefsFiles() {
        val xml = legacySharedPrefsFile()
        runCatching { xml.delete() }
        runCatching { File("${xml.path}.bak").delete() }
    }

    private fun deleteKeystoreAlias(alias: String) {
        runCatching {
            if ("robolectric".equals(Build.FINGERPRINT, ignoreCase = true)) return@runCatching
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(alias)) {
                ks.deleteEntry(alias)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun openLegacyEncryptedSharedPrefs(ctx: Context, name: String): SharedPreferences {
        val masterKey = MasterKey.Builder(ctx)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            ctx,
            name,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private fun getOrCreateStoreKey(): SecretKey {
        storeKeyProvider?.let { return it() }
        if ("robolectric".equals(Build.FINGERPRINT, ignoreCase = true)) {
            return robolectricFallbackKey
        }
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(LOCK_STORE_KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            LOCK_STORE_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun encryptMapBlob(snapshot: Map<String, Any>): String {
        val root = JSONObject()
        val types = JSONObject()
        val values = JSONObject()
        snapshot.forEach { (k, v) ->
            when (v) {
                is String -> {
                    types.put(k, "s")
                    values.put(k, v)
                }
                is Int -> {
                    types.put(k, "i")
                    values.put(k, v)
                }
                is Long -> {
                    types.put(k, "l")
                    values.put(k, v)
                }
                is Boolean -> {
                    types.put(k, "b")
                    values.put(k, v)
                }
                is Float -> {
                    types.put(k, "f")
                    values.put(k, v.toDouble())
                }
            }
        }
        root.put("t", types)
        root.put("v", values)
        val plain = root.toString().toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, getOrCreateStoreKey())
        }
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plain)
        val packed = ByteBuffer.allocate(1 + iv.size + ciphertext.size)
            .put(iv.size.toByte())
            .put(iv)
            .put(ciphertext)
            .array()
        return Base64.encodeToString(packed, Base64.NO_WRAP)
    }

    private fun decryptMapBlob(encoded: String): Map<String, Any> {
        val packed = Base64.decode(encoded, Base64.NO_WRAP)
        require(packed.size > 16) { "Corrupt lock blob size" }
        val ivLen = packed[0].toInt() and 0xFF
        require(ivLen in 12..16 && packed.size > 1 + ivLen + 16) { "Corrupt lock blob IV" }
        val iv = packed.copyOfRange(1, 1 + ivLen)
        val ciphertext = packed.copyOfRange(1 + ivLen, packed.size)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, getOrCreateStoreKey(), GCMParameterSpec(128, iv))
        }
        val plain = cipher.doFinal(ciphertext)
        val root = JSONObject(String(plain, Charsets.UTF_8))
        val types = root.getJSONObject("t")
        val values = root.getJSONObject("v")
        val out = HashMap<String, Any>()
        val keys = types.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            when (types.getString(k)) {
                "s" -> out[k] = values.getString(k)
                "i" -> out[k] = values.getInt(k)
                "l" -> out[k] = values.getLong(k)
                "b" -> out[k] = values.getBoolean(k)
                "f" -> out[k] = values.getDouble(k).toFloat()
            }
        }
        return out
    }

    private suspend fun persistSnapshotLocked() {
        val snapshot = HashMap(cache)
        val resetFlag = _lockResetRequiredNotice.value
        persistMutex.withLock {
            if (snapshot.isEmpty()) {
                dataStore.edit { prefs ->
                    prefs.remove(KEY_SECURE_BLOB)
                    prefs[KEY_RESET_NOTICE] = resetFlag
                }
            } else {
                val blob = encryptMapBlob(snapshot)
                dataStore.edit { prefs ->
                    prefs[KEY_SECURE_BLOB] = blob
                    prefs[KEY_RESET_NOTICE] = resetFlag
                }
            }
        }
    }

    override fun getAll(): MutableMap<String, *> {
        ensureLoaded()
        return HashMap(cache)
    }

    override fun getString(key: String?, defValue: String?): String? {
        if (key == null) return defValue
        ensureLoaded()
        return cache[key] as? String ?: defValue
    }

    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues

    override fun getInt(key: String?, defValue: Int): Int {
        if (key == null) return defValue
        ensureLoaded()
        return (cache[key] as? Number)?.toInt() ?: defValue
    }

    override fun getLong(key: String?, defValue: Long): Long {
        if (key == null) return defValue
        ensureLoaded()
        return (cache[key] as? Number)?.toLong() ?: defValue
    }

    override fun getFloat(key: String?, defValue: Float): Float {
        if (key == null) return defValue
        ensureLoaded()
        return (cache[key] as? Number)?.toFloat() ?: defValue
    }

    override fun getBoolean(key: String?, defValue: Boolean): Boolean {
        if (key == null) return defValue
        ensureLoaded()
        return cache[key] as? Boolean ?: defValue
    }

    override fun contains(key: String?): Boolean {
        if (key == null) return false
        ensureLoaded()
        return cache.containsKey(key)
    }

    override fun edit(): SharedPreferences.Editor = EditorImpl()

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
        if (listener != null) listeners.add(listener)
    }

    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
        if (listener != null) listeners.remove(listener)
    }

    private inner class EditorImpl : SharedPreferences.Editor {
        private val pending = HashMap<String, Any?>()
        private var clearRequested = false

        override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }

        override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = this

        override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }

        override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }

        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }

        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }

        override fun remove(key: String?): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = null
        }

        override fun clear(): SharedPreferences.Editor = apply {
            clearRequested = true
        }

        private fun applyToCache(): List<String> {
            ensureLoaded()
            val changed = ArrayList<String>(pending.size)
            synchronized(initLock) {
                if (clearRequested) {
                    changed.addAll(cache.keys)
                    cache.clear()
                }
                pending.forEach { (k, v) ->
                    if (v == null) {
                        if (cache.remove(k) != null && k !in changed) changed.add(k)
                    } else {
                        cache[k] = v
                        if (k !in changed) changed.add(k)
                    }
                }
                if (cache.containsKey("pin_hash")) {
                    _lockResetRequiredNotice.value = false
                }
            }
            return changed
        }

        override fun commit(): Boolean {
            val changed = applyToCache()
            val persisted = runCatching {
                runBlocking(Dispatchers.IO) { persistSnapshotLocked() }
                true
            }.getOrDefault(false)
            changed.forEach { key ->
                listeners.forEach { it.onSharedPreferenceChanged(this@SecureLockStore, key) }
            }
            return persisted
        }

        override fun apply() {
            val changed = applyToCache()
            persistScope.launch {
                runCatching { persistSnapshotLocked() }
            }
            changed.forEach { key ->
                listeners.forEach { it.onSharedPreferenceChanged(this@SecureLockStore, key) }
            }
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        internal const val LEGACY_PREFS_NAME = "nizhal_secure_lock_prefs"
        private const val LEGACY_MASTER_KEY_ALIAS = "_androidx_security_master_key_"
        private const val LOCK_STORE_KEY_ALIAS = "nizhal_lock_store_aes256_gcm_key"

        internal val KEY_SECURE_BLOB = stringPreferencesKey("secure_lock_blob")
        internal val KEY_RESET_NOTICE = booleanPreferencesKey("lock_reset_notice")

        private val robolectricFallbackKey: SecretKey by lazy {
            SecretKeySpec(ByteArray(32) { (it * 7 + 31).toByte() }, "AES")
        }
    }
}
