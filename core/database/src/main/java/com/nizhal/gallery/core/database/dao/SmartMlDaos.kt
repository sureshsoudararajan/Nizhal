package com.nizhal.gallery.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.nizhal.gallery.core.database.entity.MlFaceEntity
import com.nizhal.gallery.core.database.entity.MlIndexedMediaEntity
import com.nizhal.gallery.core.database.entity.MlPersonClusterEntity
import com.nizhal.gallery.core.database.entity.OcrIndexedTextEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MlIndexedMediaDao {
    @Query("SELECT * FROM ml_indexed_media ORDER BY updatedAtMs DESC")
    fun observeAllIndexed(): Flow<List<MlIndexedMediaEntity>>

    @Query("SELECT * FROM ml_indexed_media WHERE isVaultMedia = 0 ORDER BY updatedAtMs DESC")
    fun observePublicIndexed(): Flow<List<MlIndexedMediaEntity>>

    @Query("SELECT * FROM ml_indexed_media")
    suspend fun getAllIndexedSync(): List<MlIndexedMediaEntity>

    @Query("SELECT * FROM ml_indexed_media WHERE mediaKey = :mediaKey")
    suspend fun getByMediaKey(mediaKey: String): MlIndexedMediaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: MlIndexedMediaEntity)

    @Query(
        "SELECT * FROM ml_indexed_media WHERE isVaultMedia = 0 AND " +
            "(LOWER(labelsCsv) LIKE '%|' || LOWER(:query) || '|%' OR LOWER(labelsCsv) LIKE '%|' || LOWER(:query) || ' %' OR LOWER(labelsCsv) LIKE '% ' || LOWER(:query) || '|%')"
    )
    suspend fun searchPublicByLabel(query: String): List<MlIndexedMediaEntity>

    @Query("UPDATE ml_indexed_media SET suggestionDismissed = 1 WHERE mediaKey = :mediaKey")
    suspend fun markVaultSuggestionDismissed(mediaKey: String)

    @Query("DELETE FROM ml_indexed_media WHERE mediaKey = :mediaKey")
    suspend fun deleteByMediaKey(mediaKey: String)

    @Query("DELETE FROM ml_indexed_media WHERE mediaKey IN (:mediaKeys)")
    suspend fun deleteByMediaKeys(mediaKeys: List<String>)

    @Query("DELETE FROM ml_indexed_media WHERE isVaultMedia = 1")
    suspend fun deleteVaultIndexed()

    @Query("DELETE FROM ml_indexed_media")
    suspend fun clearAll()
}

@Dao
interface MlPeopleClusterDao {
    @Query("SELECT * FROM ml_people_clusters ORDER BY updatedAtMs DESC")
    fun observeAllClusters(): Flow<List<MlPersonClusterEntity>>

    @Query("SELECT * FROM ml_people_clusters ORDER BY updatedAtMs DESC")
    suspend fun getAllClustersSync(): List<MlPersonClusterEntity>

    @Query("SELECT * FROM ml_people_clusters WHERE clusterId = :clusterId")
    suspend fun getClusterById(clusterId: Long): MlPersonClusterEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(cluster: MlPersonClusterEntity): Long

    @Query("UPDATE ml_people_clusters SET name = :name, updatedAtMs = :updatedAtMs WHERE clusterId = :clusterId")
    suspend fun renameCluster(clusterId: Long, name: String, updatedAtMs: Long)

    @Query("UPDATE ml_people_clusters SET isHidden = :isHidden, updatedAtMs = :updatedAtMs WHERE clusterId = :clusterId")
    suspend fun setClusterHidden(clusterId: Long, isHidden: Boolean, updatedAtMs: Long)

    @Query("UPDATE ml_people_clusters SET coverFaceId = :coverFaceId, updatedAtMs = :updatedAtMs WHERE clusterId = :clusterId")
    suspend fun updateCoverFace(clusterId: Long, coverFaceId: Long?, updatedAtMs: Long)

    @Query("DELETE FROM ml_people_clusters WHERE clusterId = :clusterId")
    suspend fun deleteById(clusterId: Long)

    @Query("DELETE FROM ml_people_clusters")
    suspend fun clearAll()
}

@Dao
interface MlFaceDao {
    @Query("SELECT * FROM ml_faces ORDER BY createdAtMs DESC")
    fun observeAllFaces(): Flow<List<MlFaceEntity>>

    @Query("SELECT * FROM ml_faces ORDER BY createdAtMs DESC")
    suspend fun getAllFacesSync(): List<MlFaceEntity>

    @Query("SELECT * FROM ml_faces WHERE clusterId = :clusterId ORDER BY createdAtMs DESC")
    suspend fun getFacesByCluster(clusterId: Long): List<MlFaceEntity>

    @Query("SELECT * FROM ml_faces WHERE mediaKey = :mediaKey")
    suspend fun getFacesByMediaKey(mediaKey: String): List<MlFaceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(face: MlFaceEntity): Long

    @Query("UPDATE ml_faces SET clusterId = :newClusterId WHERE clusterId = :oldClusterId")
    suspend fun reassignCluster(oldClusterId: Long, newClusterId: Long)

    @Query("UPDATE ml_faces SET clusterId = :newClusterId WHERE faceId IN (:faceIds)")
    suspend fun reassignFacesCluster(faceIds: List<Long>, newClusterId: Long)

    @Query("DELETE FROM ml_faces WHERE mediaKey = :mediaKey")
    suspend fun deleteByMediaKey(mediaKey: String)

    @Query("DELETE FROM ml_faces WHERE mediaKey IN (:mediaKeys)")
    suspend fun deleteByMediaKeys(mediaKeys: List<String>)

    @Query("DELETE FROM ml_faces WHERE isVaultMedia = 1")
    suspend fun deleteVaultFaces()

    @Query("DELETE FROM ml_faces")
    suspend fun clearAll()
}

@Dao
interface OcrIndexedTextDao {
    @Query("SELECT * FROM ocr_indexed_text WHERE isVaultMedia = 0 ORDER BY updatedAtMs DESC")
    fun observeAllPublic(): Flow<List<OcrIndexedTextEntity>>

    @Query("SELECT * FROM ocr_indexed_text WHERE isVaultMedia = 0")
    suspend fun getAllPublicSync(): List<OcrIndexedTextEntity>

    @Query("SELECT * FROM ocr_indexed_text WHERE isVaultMedia = 0 AND hasText = 1")
    suspend fun getPublicWithTextSync(): List<OcrIndexedTextEntity>

    @Query("SELECT * FROM ocr_indexed_text WHERE mediaKey = :mediaKey")
    suspend fun getByMediaKey(mediaKey: String): OcrIndexedTextEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: OcrIndexedTextEntity)

    @Query("DELETE FROM ocr_indexed_text WHERE mediaKey = :mediaKey")
    suspend fun deleteByMediaKey(mediaKey: String)

    @Query("DELETE FROM ocr_indexed_text WHERE mediaId = :mediaId")
    suspend fun deleteByMediaId(mediaId: Long)

    @Query("DELETE FROM ocr_indexed_text WHERE mediaKey IN (:mediaKeys)")
    suspend fun deleteByMediaKeys(mediaKeys: List<String>)

    @Query("DELETE FROM ocr_indexed_text")
    suspend fun clearAll()
}
