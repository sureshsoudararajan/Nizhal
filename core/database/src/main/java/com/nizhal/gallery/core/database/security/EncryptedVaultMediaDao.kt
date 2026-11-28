package com.nizhal.gallery.core.database.security

import com.nizhal.gallery.core.database.dao.VaultMediaDao
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal class EncryptedVaultMediaDao(
    private val delegate: VaultMediaDao
) : VaultMediaDao {

    override fun getAllVaultMedia(): Flow<List<VaultMediaEntity>> =
        delegate.getAllVaultMedia().map { rows -> rows.map(::decryptEntity) }

    override suspend fun getById(id: Long): VaultMediaEntity? =
        delegate.getById(id)?.let(::decryptEntity)

    override suspend fun insert(item: VaultMediaEntity): Long =
        delegate.insert(encryptEntity(item))

    override suspend fun deleteById(id: Long) = delegate.deleteById(id)

    private fun encryptEntity(item: VaultMediaEntity): VaultMediaEntity = item.copy(
        originalPath = VaultMetadataFieldCipher.encryptField(
            item.originalPath,
            VaultMetadataFieldCipher.AAD_ORIGINAL_PATH
        ),
        displayName = VaultMetadataFieldCipher.encryptField(
            item.displayName,
            VaultMetadataFieldCipher.AAD_DISPLAY_NAME
        )
    )

    private fun decryptEntity(item: VaultMediaEntity): VaultMediaEntity = item.copy(
        originalPath = VaultMetadataFieldCipher.decryptField(
            item.originalPath,
            VaultMetadataFieldCipher.AAD_ORIGINAL_PATH
        ),
        displayName = VaultMetadataFieldCipher.decryptField(
            item.displayName,
            VaultMetadataFieldCipher.AAD_DISPLAY_NAME
        )
    )
}
