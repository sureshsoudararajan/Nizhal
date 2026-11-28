package com.nizhal.gallery.core.database

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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

    @Test
    fun `exported v1 schema loads via MigrationTestHelper and preserves vault rows without destructive wipe`(): Unit = runBlocking {
        val dbName = "migration-scaffold-test.db"
        migrationHelper.createDatabase(dbName, 1).apply {
            execSQL(
                """
                INSERT INTO vault_media (
                    originalMediaId, originalPath, encryptedFileName, displayName,
                    mimeType, sizeBytes, isVideo, dateAdded
                ) VALUES (77, '/sdcard/DCIM/keep.jpg', 'keep.nzl', 'keep.jpg', 'image/jpeg', 4096, 0, 1700000000)
                """.trimIndent()
            )
            close()
        }

        val validated = migrationHelper.runMigrationsAndValidate(
            dbName,
            1,
            true,
            *NizhalDatabase.MIGRATIONS
        )
        validated.close()

        val context = ApplicationProvider.getApplicationContext<Context>()
        val reopened = Room.databaseBuilder(context, NizhalDatabase::class.java, dbName)
            .addMigrations(*NizhalDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val rows: List<VaultMediaEntity> = reopened.vaultMediaDao().getAllVaultMedia().first()
            assertEquals(1, rows.size)
            assertEquals("keep.jpg", rows.first().displayName)
            assertNotNull(rows.first().encryptedFileName)
        } finally {
            reopened.close()
        }
    }
}
