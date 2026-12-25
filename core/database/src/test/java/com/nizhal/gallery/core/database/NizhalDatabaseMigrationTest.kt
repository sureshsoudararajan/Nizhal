package com.nizhal.gallery.core.database

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import com.nizhal.gallery.core.database.security.EncryptedMlFaceStore
import com.nizhal.gallery.core.database.security.VaultFieldKeyProvider
import com.nizhal.gallery.core.database.security.VaultMetadataFieldCipher
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NizhalDatabaseMigrationTest {

    @get:Rule
    val migrationHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        NizhalDatabase::class.java
    )

    @Before
    fun setupCipherKey() {
        VaultMetadataFieldCipher.setKeyProviderForTest(
            object : VaultFieldKeyProvider {
                private val key = SecretKeySpec(ByteArray(32) { (it + 31).toByte() }, "AES")
                override fun getOrCreateKey(): SecretKey = key
            }
        )
    }

    @After
    fun resetCipherKey() {
        VaultMetadataFieldCipher.setKeyProviderForTest(null)
    }

    @Test
    fun `migration 1 to 2 encrypts existing plaintext rows and stores new rows encrypted in sqlite`(): Unit = runBlocking {
        val dbName = "migration-v1-to-v2-test.db"
        migrationHelper.createDatabase(dbName, 1).apply {
            execSQL(
                """
                INSERT INTO vault_media (
                    originalMediaId, originalPath, encryptedFileName, displayName,
                    mimeType, sizeBytes, isVideo, dateAdded
                ) VALUES (77, '/sdcard/DCIM/top_secret_passport.jpg', 'keep.nzl', 'top_secret_passport.jpg', 'image/jpeg', 4096, 0, 1700000000)
                """.trimIndent()
            )
            close()
        }

        val migratedDb = migrationHelper.runMigrationsAndValidate(
            dbName,
            2,
            true,
            *NizhalDatabase.MIGRATIONS
        )
        migratedDb.query("SELECT originalPath, displayName FROM vault_media").use { cursor ->
            assertTrue(cursor.moveToFirst())
            val rawPath = cursor.getString(0)
            val rawName = cursor.getString(1)
            assertTrue("Migrated path must be ciphertext", rawPath.startsWith("NZLENC1:"))
            assertTrue("Migrated name must be ciphertext", rawName.startsWith("NZLENC1:"))
            assertFalse(rawPath.contains("top_secret_passport"))
            assertFalse(rawPath.contains("/sdcard/DCIM"))
            assertFalse(rawName.contains("top_secret_passport"))
        }
        migratedDb.close()

        val context = ApplicationProvider.getApplicationContext<Context>()
        val reopened = Room.databaseBuilder(context, NizhalDatabase::class.java, dbName)
            .addMigrations(*NizhalDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            reopened.vaultMediaDao().insert(
                VaultMediaEntity(
                    originalMediaId = 88L,
                    originalPath = "/sdcard/Documents/new_secret_doc.png",
                    encryptedFileName = "doc88.nzl",
                    displayName = "new_secret_doc.png",
                    mimeType = "image/png",
                    sizeBytes = 8192L,
                    isVideo = false,
                    dateAdded = 1700000500L
                )
            )

            // Raw SQLite DB dump must contain zero readable file names or original paths for any row
            reopened.openHelper.readableDatabase
                .query("SELECT originalPath, displayName FROM vault_media ORDER BY id ASC")
                .use { rawCursor ->
                    var rowCount = 0
                    while (rawCursor.moveToNext()) {
                        rowCount++
                        val rawPath = rawCursor.getString(0)
                        val rawName = rawCursor.getString(1)
                        assertTrue(rawPath.startsWith("NZLENC1:"))
                        assertTrue(rawName.startsWith("NZLENC1:"))
                        assertFalse(rawPath.contains("passport") || rawPath.contains("new_secret_doc"))
                        assertFalse(rawName.contains("passport") || rawName.contains("new_secret_doc"))
                    }
                    assertEquals(2, rowCount)
                }

            val rows: List<VaultMediaEntity> = reopened.vaultMediaDao().getAllVaultMedia().first()
            assertEquals(2, rows.size)
            assertEquals("new_secret_doc.png", rows[0].displayName)
            assertEquals("/sdcard/Documents/new_secret_doc.png", rows[0].originalPath)
            assertEquals("top_secret_passport.jpg", rows[1].displayName)
            assertEquals("/sdcard/DCIM/top_secret_passport.jpg", rows[1].originalPath)
            assertNotNull(rows[1].encryptedFileName)
        } finally {
            reopened.close()
        }
    }

    @Test
    fun `migration 2 to 3 creates smart ML tables and encrypts face embeddings`(): Unit = runBlocking {
        val dbName = "migration-v2-to-v3-test.db"
        migrationHelper.createDatabase(dbName, 2).close()

        val migratedDb = migrationHelper.runMigrationsAndValidate(
            dbName,
            3,
            true,
            *NizhalDatabase.MIGRATIONS
        )
        migratedDb.close()

        val context = ApplicationProvider.getApplicationContext<Context>()
        val reopened = Room.databaseBuilder(context, NizhalDatabase::class.java, dbName)
            .addMigrations(*NizhalDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val faceStore = EncryptedMlFaceStore(reopened.mlFaceDao())
            val embedding = FloatArray(192) { index -> (index + 1) * 0.005f }
            val plainBytes = VaultMetadataFieldCipher.floatArrayToBytes(embedding)

            faceStore.insertFace(
                mediaKey = "pub:42",
                mediaId = 42L,
                isVaultMedia = false,
                clusterId = 1L,
                confidence = 0.94f,
                boxLeft = 0.1f,
                boxTop = 0.2f,
                boxRight = 0.6f,
                boxBottom = 0.8f,
                embedding = embedding,
                thumbnailPath = null,
                createdAtMs = 1_700_000_000L
            )

            reopened.openHelper.readableDatabase
                .query("SELECT encryptedEmbedding FROM ml_faces WHERE mediaId = 42")
                .use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    val stored = cursor.getBlob(0)
                    assertTrue(VaultMetadataFieldCipher.isEncryptedBytePayload(stored))
                    assertFalse(stored.contentEquals(plainBytes))
                }

            val decrypted = faceStore.getAllDecryptedFaces()
            assertEquals(1, decrypted.size)
            assertEquals(embedding.size, decrypted.first().embedding.size)
            for (i in embedding.indices) {
                assertEquals(embedding[i], decrypted.first().embedding[i], 1e-6f)
            }
        } finally {
            reopened.close()
        }
    }

    @Test
    fun `migration 3 to 4 creates encrypted ocr index and supports search and delete`(): Unit = runBlocking {
        val dbName = "migration-v3-to-v4-test.db"
        migrationHelper.createDatabase(dbName, 3).close()

        val migratedDb = migrationHelper.runMigrationsAndValidate(
            dbName,
            4,
            true,
            *NizhalDatabase.MIGRATIONS
        )
        migratedDb.close()

        val context = ApplicationProvider.getApplicationContext<Context>()
        val reopened = Room.databaseBuilder(context, NizhalDatabase::class.java, dbName)
            .addMigrations(*NizhalDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val ocrStore = com.nizhal.gallery.core.database.security.EncryptedOcrTextStore(reopened.ocrIndexedTextDao())
            ocrStore.savePublicOcrText(
                mediaKey = "pub:101",
                mediaId = 101L,
                contentSignature = "500_1700|lang=eng|v=1",
                plainText = "Confidential Invoice #2026 Total INR 4500"
            )
            ocrStore.savePublicOcrText(
                mediaKey = "pub:102",
                mediaId = 102L,
                contentSignature = "500_1701|lang=eng|v=1",
                plainText = ""
            )

            // Verify raw SQLite stores AES-256-GCM ciphertext and never plaintext OCR text
            reopened.openHelper.readableDatabase
                .query("SELECT encryptedText, hasText FROM ocr_indexed_text WHERE mediaId = 101")
                .use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    val raw = cursor.getString(0)
                    assertTrue(raw.startsWith("NZLENC1:"))
                    assertFalse(raw.contains("Invoice", ignoreCase = true))
                    assertFalse(raw.contains("4500"))
                    assertEquals(1, cursor.getInt(1))
                }

            assertEquals(setOf(101L), ocrStore.searchPublicMediaIds("invoice 4500"))
            assertEquals(emptySet<Long>(), ocrStore.searchPublicMediaIds("passport"))

            // Deleting media removes OCR row and search results immediately
            ocrStore.deleteByMediaId(101L)
            assertEquals(emptySet<Long>(), ocrStore.searchPublicMediaIds("invoice"))
        } finally {
            reopened.close()
        }
    }
}
