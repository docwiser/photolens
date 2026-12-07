package com.photolens.data.local

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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

    // Metadata used to rebuild vault photos (their MediaStore row no longer exists)
    val displayName: String? = null,
    val dateTaken: Long? = null,
    val width: Int? = null,
    val height: Int? = null,
    val mimeType: String? = null,
    val bucketName: String? = null,
    val rotation: Float = 0f,
    /** MediaStore RELATIVE_PATH the photo came from, so it can be restored to the same folder. */
    val originalRelativePath: String? = null
)

@Dao
interface PhotoDescriptionDao {
    @Query("SELECT * FROM photo_descriptions WHERE photoId = :photoId")
    suspend fun getDescription(photoId: Long): PhotoDescriptionEntity?

    @Query("SELECT * FROM photo_descriptions WHERE photoId = :photoId")
    fun observeDescription(photoId: Long): Flow<PhotoDescriptionEntity?>

    @Query("SELECT * FROM photo_descriptions WHERE photoId IN (:ids)")
    suspend fun getDescriptionsOnce(ids: List<Long>): List<PhotoDescriptionEntity>

    @Query("SELECT * FROM photo_descriptions")
    fun getAllDescriptions(): Flow<List<PhotoDescriptionEntity>>

    @Query("SELECT * FROM photo_descriptions WHERE isSecure = 1")
    suspend fun getSecureEntities(): List<PhotoDescriptionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PhotoDescriptionEntity)

    @Query("DELETE FROM photo_descriptions WHERE photoId = :photoId")
    suspend fun delete(photoId: Long)

    /** One write (and one change notification) for many rows. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<PhotoDescriptionEntity>)

    @Query("DELETE FROM photo_descriptions WHERE photoId IN (:ids)")
    suspend fun deleteAll(ids: List<Long>)

    @Transaction
    suspend fun move(oldId: Long, updated: PhotoDescriptionEntity) {
        delete(oldId)
        upsert(updated)
    }

    /** Rows for transient (shared-in) photos use negative ids and are meaningless after a restart. */
    @Query("DELETE FROM photo_descriptions WHERE photoId < 0")
    suspend fun deleteTransient()

    @Query("UPDATE photo_descriptions SET state = 'NOT_GENERATED', description = NULL, error = NULL WHERE state = 'GENERATING'")
    suspend fun resetStuckGenerating()
}

@Database(entities = [PhotoDescriptionEntity::class], version = 10, exportSchema = true)
abstract class PhotoLensDatabase : RoomDatabase() {
    abstract fun photoDescriptionDao(): PhotoDescriptionDao

    companion object {
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE photo_descriptions ADD COLUMN originalRelativePath TEXT")
            }
        }
    }
}
