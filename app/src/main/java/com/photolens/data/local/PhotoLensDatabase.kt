package com.photolens.data.local

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "photo_descriptions")
data class PhotoDescriptionEntity(
    @PrimaryKey val photoId: Long,
    val description: String?,
    val thoughts: String? = null,
    val state: String, // "NOT_GENERATED" | "GENERATING" | "GENERATED" | "ERROR"
    val ocrText: String? = null,
    val categories: String? = null,
    val error: String? = null,
    val generatedAt: Long = System.currentTimeMillis(),
    val isFavorite: Boolean = false,
    val isSecure: Boolean = false,
    val originalUri: String? = null,
    val securePath: String? = null,
    
    // Metadata for reconstruction
    val displayName: String? = null,
    val dateTaken: Long? = null,
    val width: Int? = null,
    val height: Int? = null,
    val mimeType: String? = null,
    val bucketName: String? = null,
    val rotation: Float = 0f
)

@Dao
interface PhotoDescriptionDao {
    @Query("SELECT * FROM photo_descriptions WHERE photoId = :photoId")
    suspend fun getDescription(photoId: Long): PhotoDescriptionEntity?

    @Query("SELECT * FROM photo_descriptions WHERE photoId IN (:ids)")
    fun getDescriptions(ids: List<Long>): Flow<List<PhotoDescriptionEntity>>

    @Query("SELECT * FROM photo_descriptions")
    fun getAllDescriptions(): Flow<List<PhotoDescriptionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PhotoDescriptionEntity)

    @Query("UPDATE photo_descriptions SET isFavorite = :isFavorite WHERE photoId = :photoId")
    suspend fun updateFavorite(photoId: Long, isFavorite: Boolean)

    @Query("UPDATE photo_descriptions SET isSecure = :isSecure WHERE photoId = :photoId")
    suspend fun updateSecure(photoId: Long, isSecure: Boolean)

    @Query("UPDATE photo_descriptions SET rotation = :rotation WHERE photoId = :photoId")
    suspend fun updateRotation(photoId: Long, rotation: Float)

    @Query("UPDATE photo_descriptions SET ocrText = :ocrText WHERE photoId = :photoId")
    suspend fun updateOcrText(photoId: Long, ocrText: String)

    @Query("UPDATE photo_descriptions SET categories = :categories WHERE photoId = :photoId")
    suspend fun updateCategories(photoId: Long, categories: String)

    @Query("DELETE FROM photo_descriptions WHERE photoId = :photoId")
    suspend fun delete(photoId: Long)

    @Query("UPDATE photo_descriptions SET state = 'NOT_GENERATED', description = NULL, error = NULL WHERE state = 'GENERATING'")
    suspend fun resetStuckGenerating()
}

@Database(entities = [PhotoDescriptionEntity::class], version = 9, exportSchema = false)
abstract class PhotoLensDatabase : RoomDatabase() {
    abstract fun photoDescriptionDao(): PhotoDescriptionDao
}