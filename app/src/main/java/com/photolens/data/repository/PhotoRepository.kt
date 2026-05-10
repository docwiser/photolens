package com.photolens.data.repository

import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import com.photolens.data.local.AnalysisResult
import com.photolens.data.local.LiteRtLmManager
import com.photolens.data.local.PhotoDescriptionDao
import com.photolens.data.local.PhotoDescriptionEntity
import com.photolens.data.local.SettingsDataStore
import com.photolens.data.local.StreamResult
import com.photolens.data.model.*
import com.photolens.util.*
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PhotoRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: PhotoDescriptionDao,
    private val settingsDataStore: SettingsDataStore,
    private val liteRtLmManager: LiteRtLmManager
) {
    private val transientPhotos = mutableMapOf<Long, Photo>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun getPhotos(): Flow<List<Photo>> = combine(
        dao.getAllDescriptions(),
        settingsDataStore.settings
    ) { entities, settings ->
        val descMap = entities.associateBy { it.photoId }
        val mediaStorePhotos = queryMediaStore(settings)
        
        val securePhotos = entities.filter { it.isSecure && it.securePath != null }.map { entity ->
            Photo(
                id = entity.photoId,
                uri = Uri.fromFile(File(entity.securePath!!)),
                originalUri = entity.originalUri?.let { Uri.parse(it) },
                displayName = entity.displayName ?: File(entity.securePath!!).name.substringAfter("_"),
                dateTaken = entity.dateTaken ?: 0L,
                width = entity.width ?: 0,
                height = entity.height ?: 0,
                mimeType = entity.mimeType ?: "image/*",
                bucketName = entity.bucketName ?: "Secure",
                description = entity.description,
                thoughts = entity.thoughts,
                descriptionState = entity.state.let {
                    try { DescriptionState.valueOf(it) } catch (e: Exception) { DescriptionState.NOT_GENERATED }
                },
                ocrText = entity.ocrText,
                categories = entity.categories?.split(",")?.filter { it.isNotBlank() } ?: emptyList(),
                error = entity.error,
                isFavorite = entity.isFavorite,
                isSecure = true,
                rotation = entity.rotation
            )
        }

        val allPhotos = (mediaStorePhotos + transientPhotos.values + securePhotos).distinctBy { it.id }
        
        val mapped = allPhotos.map { photo ->
            val entity = descMap[photo.id]
            photo.copy(
                uri = entity?.securePath?.let { Uri.fromFile(File(it)) } ?: photo.uri,
                originalUri = entity?.originalUri?.let { Uri.parse(it) },
                description = entity?.description,
                thoughts = entity?.thoughts,
                descriptionState = entity?.state?.let {
                    try { DescriptionState.valueOf(it) } catch (e: Exception) { DescriptionState.NOT_GENERATED }
                } ?: photo.descriptionState,
                ocrText = entity?.ocrText,
                categories = entity?.categories?.split(",")?.filter { it.isNotBlank() } ?: photo.categories,
                error = entity?.error,
                isFavorite = entity?.isFavorite ?: photo.isFavorite,
                isSecure = entity?.isSecure ?: photo.isSecure,
                rotation = entity?.rotation ?: photo.rotation
            )
        }

        // Apply Sorting
        sortPhotos(mapped, settings)
    }

    private fun sortPhotos(photos: List<Photo>, settings: AppSettings): List<Photo> {
        val comparator = when(settings.sortOption) {
            SortOption.DATE_TAKEN_DESC -> compareByDescending<Photo> { it.dateTaken }
            SortOption.DATE_TAKEN_ASC -> compareBy<Photo> { it.dateTaken }
            SortOption.DATE_ADDED_DESC -> compareByDescending<Photo> { it.id }
            SortOption.DATE_ADDED_ASC -> compareBy<Photo> { it.id }
            SortOption.FILE_NAME_ASC -> compareBy<Photo> { it.displayName.lowercase() }
            SortOption.FILE_NAME_DESC -> compareByDescending<Photo> { it.displayName.lowercase() }
            SortOption.FILE_SIZE_DESC -> compareByDescending<Photo> { it.width * it.height }
            SortOption.FILE_SIZE_ASC -> compareBy<Photo> { it.width * it.height }
        }
        return photos.sortedWith(comparator)
    }

    suspend fun getPhotosOnce(): List<Photo> = withContext(Dispatchers.IO) {
        val settings = settingsDataStore.settings.first()
        val entities = dao.getAllDescriptions().first()
        val descMap = entities.associateBy { it.photoId }
        val mediaStorePhotos = queryMediaStore(settings)
        
        val securePhotos = entities.filter { it.isSecure && it.securePath != null }.map { entity ->
            Photo(
                id = entity.photoId,
                uri = Uri.fromFile(File(entity.securePath!!)),
                originalUri = entity.originalUri?.let { Uri.parse(it) },
                displayName = entity.displayName ?: File(entity.securePath!!).name.substringAfter("_"),
                dateTaken = entity.dateTaken ?: 0L,
                width = entity.width ?: 0,
                height = entity.height ?: 0,
                mimeType = entity.mimeType ?: "image/*",
                bucketName = entity.bucketName ?: "Secure",
                description = entity.description,
                thoughts = entity.thoughts,
                descriptionState = entity.state.let {
                    try { DescriptionState.valueOf(it) } catch (e: Exception) { DescriptionState.NOT_GENERATED }
                },
                ocrText = entity.ocrText,
                categories = entity.categories?.split(",")?.filter { it.isNotBlank() } ?: emptyList(),
                error = entity.error,
                isFavorite = entity.isFavorite,
                isSecure = true,
                rotation = entity.rotation
            )
        }

        val allPhotos = (mediaStorePhotos + transientPhotos.values + securePhotos).distinctBy { it.id }
        
        val mapped = allPhotos.map { photo ->
            val entity = descMap[photo.id]
            photo.copy(
                uri = entity?.securePath?.let { Uri.fromFile(File(it)) } ?: photo.uri,
                originalUri = entity?.originalUri?.let { Uri.parse(it) },
                description = entity?.description,
                thoughts = entity?.thoughts,
                descriptionState = entity?.state?.let {
                    try { DescriptionState.valueOf(it) } catch (e: Exception) { DescriptionState.NOT_GENERATED }
                } ?: photo.descriptionState,
                ocrText = entity?.ocrText,
                categories = entity?.categories?.split(",")?.filter { it.isNotBlank() } ?: photo.categories,
                error = entity?.error,
                isFavorite = entity?.isFavorite ?: photo.isFavorite,
                isSecure = entity?.isSecure ?: photo.isSecure,
                rotation = entity?.rotation ?: photo.rotation
            )
        }
        sortPhotos(mapped, settings)
    }

    private fun queryMediaStore(settings: AppSettings): List<Photo> {
        val photos = mutableListOf<Photo>()
        photos.addAll(queryCollection(getMediaStoreCollection(true), settings, false))
        if (settings.showVideos) {
            photos.addAll(queryCollection(getMediaStoreCollection(false), settings, true))
        }
        return photos
    }

    private fun queryCollection(collection: Uri, settings: AppSettings, isVideo: Boolean): List<Photo> {
        val list = mutableListOf<Photo>()
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
            MediaStore.MediaColumns.DATE_ADDED
        )

        val selection = mutableListOf<String>()
        val selectionArgs = mutableListOf<String>()

        // Advanced Filters
        if (settings.minWidth > 0) {
            selection.add("${MediaStore.MediaColumns.WIDTH} >= ?")
            selectionArgs.add(settings.minWidth.toString())
        }
        if (settings.maxWidth < Int.MAX_VALUE) {
            selection.add("${MediaStore.MediaColumns.WIDTH} <= ?")
            selectionArgs.add(settings.maxWidth.toString())
        }
        if (settings.minHeight > 0) {
            selection.add("${MediaStore.MediaColumns.HEIGHT} >= ?")
            selectionArgs.add(settings.minHeight.toString())
        }
        if (settings.maxHeight < Int.MAX_VALUE) {
            selection.add("${MediaStore.MediaColumns.HEIGHT} <= ?")
            selectionArgs.add(settings.maxHeight.toString())
        }
        if (settings.fromDate > 0) {
            selection.add("${MediaStore.MediaColumns.DATE_TAKEN} >= ?")
            selectionArgs.add(settings.fromDate.toString())
        }
        if (settings.toDate < Long.MAX_VALUE) {
            selection.add("${MediaStore.MediaColumns.DATE_TAKEN} <= ?")
            selectionArgs.add(settings.toDate.toString())
        }
        if (settings.minSize > 0) {
            selection.add("${MediaStore.MediaColumns.SIZE} >= ?")
            selectionArgs.add(settings.minSize.toString())
        }
        if (settings.maxSize < Long.MAX_VALUE) {
            selection.add("${MediaStore.MediaColumns.SIZE} <= ?")
            selectionArgs.add(settings.maxSize.toString())
        }
        if (settings.mimeTypes.isNotEmpty()) {
            val placeholders = settings.mimeTypes.joinToString(",") { "?" }
            selection.add("${MediaStore.MediaColumns.MIME_TYPE} IN ($placeholders)")
            selectionArgs.addAll(settings.mimeTypes)
        }

        if (!settings.showScreenshots) {
            selection.add("${MediaStore.MediaColumns.BUCKET_DISPLAY_NAME} NOT LIKE ?")
            selectionArgs.add("%Screenshot%")
            selection.add("${MediaStore.MediaColumns.DISPLAY_NAME} NOT LIKE ?")
            selectionArgs.add("%Screenshot%")
        }
        
        if (!isVideo && !settings.showRawPhotos) {
            selection.add("${MediaStore.MediaColumns.MIME_TYPE} NOT LIKE ?")
            selectionArgs.add("%image/x-adobe-dng%")
            selection.add("${MediaStore.MediaColumns.MIME_TYPE} NOT LIKE ?")
            selectionArgs.add("%image/x-canon-cr2%")
        }

        val finalSelection = if (selection.isEmpty()) null else selection.joinToString(" AND ")
        val finalArgs = if (selectionArgs.isEmpty()) null else selectionArgs.toTypedArray()

        context.contentResolver.query(
            collection,
            projection,
            finalSelection,
            finalArgs,
            null
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val dateCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_TAKEN)
            val widthCol = cursor.getColumnIndex(MediaStore.MediaColumns.WIDTH)
            val heightCol = cursor.getColumnIndex(MediaStore.MediaColumns.HEIGHT)
            val mimeCol = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
            val bucketCol = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            val addedCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val uri = ContentUris.withAppendedId(collection, id)
                val displayName = cursor.getString(nameCol) ?: ""

                if (!settings.showHiddenFiles && displayName.startsWith(".")) continue

                list.add(
                    Photo(
                        id = id,
                        uri = uri,
                        displayName = displayName,
                        dateTaken = cursor.getLong(dateCol).takeIf { it > 0 } ?: (cursor.getLong(addedCol) * 1000),
                        width = if (widthCol != -1) cursor.getInt(widthCol) else 0,
                        height = if (heightCol != -1) cursor.getInt(heightCol) else 0,
                        mimeType = cursor.getString(mimeCol) ?: "",
                        bucketName = if (bucketCol != -1) cursor.getString(bucketCol) ?: "" else ""
                    )
                )
            }
        }
        return list
    }

    private fun getMediaStoreCollection(isImage: Boolean): Uri {
        return if (isImage) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
        }
    }

    suspend fun generateDescription(photoId: Long) {
        val photo = getPhoto(photoId) ?: return
        if (photo.descriptionState == DescriptionState.GENERATING) return

        dao.upsert(
            PhotoDescriptionEntity(
                photoId = photoId,
                description = null,
                state = DescriptionState.GENERATING.name,
                categories = null
            )
        )

        scope.launch {
            try {
                generateDescriptionInternal(photo)
            } catch (e: Exception) {
                Log.e("PhotoRepository", "Generation failed", e)
                dao.upsert(
                    PhotoDescriptionEntity(
                        photoId = photoId,
                        description = null,
                        state = DescriptionState.ERROR.name,
                        error = e.localizedMessage
                    )
                )
            }
        }
    }

    private suspend fun generateDescriptionInternal(photo: Photo) {
        val settings = settingsDataStore.settings.first()
        val models = loadModels(context)
        val currentModel = models.find { it.id == settings.currentModelId } ?: models.first()

        val processedUri = ensureAiCompatibleUri(photo.uri, photo.id, photo.mimeType, photo.displayName)

        if (!liteRtLmManager.isReady()) {
            liteRtLmManager.initialize(settings)
        }

        val result = liteRtLmManager.analyzePhoto(processedUri, currentModel, settings)

        try {
            val json = org.json.JSONObject(result.text)
            var description = json.optString("description")
            val categoriesArray = json.optJSONArray("categories")
            val categoriesList = mutableListOf<String>()
            if (categoriesArray != null) {
                for (i in 0 until categoriesArray.length()) {
                    categoriesList.add(categoriesArray.getString(i))
                }
            }
            
            if (description.isBlank()) {
                var fallbackDesc = ""
                liteRtLmManager.askQuestionStreaming(processedUri, "Describe this photo concisely.", settings).collect { res ->
                    if (!res.isDone) {
                        fallbackDesc += res.text
                        if (settings.enableStreaming) {
                            dao.upsert(
                                PhotoDescriptionEntity(
                                    photoId = photo.id,
                                    description = fallbackDesc,
                                    state = DescriptionState.GENERATING.name
                                )
                            )
                        }
                    }
                }
                description = fallbackDesc.trim()
            }

            dao.upsert(
                PhotoDescriptionEntity(
                    photoId = photo.id,
                    description = description,
                    thoughts = result.thoughts,
                    categories = categoriesList.joinToString(","),
                    state = DescriptionState.GENERATED.name
                )
            )
        } catch (e: Exception) {
            dao.upsert(
                PhotoDescriptionEntity(
                    photoId = photo.id,
                    description = result.text,
                    thoughts = result.thoughts,
                    state = DescriptionState.GENERATED.name
                )
            )
        }
    }

    fun askQuestion(photoId: Long, photoUri: Uri, prompt: String): Flow<String> = flow {
        askQuestionWithThoughts(photoId, photoUri, prompt).collect { res ->
            if (!res.isDone) emit(res.text)
        }
    }

    fun askQuestionWithThoughts(
        photoId: Long,
        photoUri: Uri,
        prompt: String
    ): Flow<StreamResult> = flow {
        val settings = settingsDataStore.settings.first()
        val processedUri = ensureAiCompatibleUri(photoUri, photoId)

        if (!liteRtLmManager.isReady()) {
            liteRtLmManager.initialize(settings)
        }
        liteRtLmManager.askQuestionStreaming(processedUri, prompt, settings).collect { emit(it) }
    }

    private suspend fun ensureAiCompatibleUri(uri: Uri, photoId: Long, mimeType: String? = null, displayName: String? = null): Uri {
        val actualMimeType = mimeType ?: context.contentResolver.getType(uri)
        val actualDisplayName = displayName ?: uri.lastPathSegment
        val isHeic = isHeif(uri, actualMimeType, actualDisplayName)
        return if (isHeic) convertToJpeg(uri, photoId) ?: uri else uri
    }

    private fun convertToJpeg(uri: Uri, photoId: Long): Uri? {
        try {
            val cacheFile = File(context.cacheDir, "converted_${photoId}.jpg")
            context.contentResolver.openInputStream(uri)?.use { input ->
                val bitmap = android.graphics.BitmapFactory.decodeStream(input)
                cacheFile.outputStream().use { output ->
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, output)
                }
                return FileProvider.getUriForFile(context, "${context.packageName}.provider", cacheFile)
            }
        } catch (e: Exception) {
            Log.e("PhotoRepository", "HEIC conversion failed", e)
        }
        return null
    }

    private fun isHeif(uri: Uri, mimeType: String?, displayName: String?): Boolean {
        return mimeType == "image/heif" || mimeType == "image/heic" || 
               displayName?.endsWith(".heic", true) == true || displayName?.endsWith(".heif", true) == true
    }

    suspend fun getPhoto(id: Long): Photo? {
        val photos = getPhotosOnce()
        return photos.find { it.id == id }
    }

    suspend fun getPhotoFromUri(uri: Uri): Photo? = withContext(Dispatchers.IO) {
        // Create a transient photo for external URIs
        val id = uri.toString().hashCode().toLong()
        val photo = Photo(
            id = id,
            uri = uri,
            displayName = uri.lastPathSegment ?: "External Photo",
            dateTaken = System.currentTimeMillis()
        )
        transientPhotos[id] = photo
        return@withContext getPhoto(id)
    }

    fun observePhoto(id: Long): Flow<Photo?> = getPhotos().map { list -> list.find { it.id == id } }

    suspend fun updateFavorite(photoId: Long, isFavorite: Boolean) {
        dao.updateFavorite(photoId, isFavorite)
    }

    suspend fun updateSecure(photoId: Long, isSecure: Boolean) = withContext(Dispatchers.IO) {
        val photo = getPhoto(photoId) ?: return@withContext
        if (photo.isSecure == isSecure) return@withContext

        val secureDir = File(context.filesDir, "secure_photos").apply { if (!exists()) mkdirs() }
        
        if (isSecure) {
            // Move to secure storage
            val secureFile = File(secureDir, "${photo.id}_${photo.displayName}")
            try {
                context.contentResolver.openInputStream(photo.uri)?.use { input ->
                    secureFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                
                // Remove from MediaStore
                context.contentResolver.delete(photo.uri, null, null)
                
                // Update DB
                val current = dao.getDescription(photoId) ?: PhotoDescriptionEntity(photoId = photoId, description = null, state = DescriptionState.NOT_GENERATED.name)
                dao.upsert(current.copy(
                    isSecure = true,
                    originalUri = photo.uri.toString(),
                    securePath = secureFile.absolutePath,
                    displayName = photo.displayName,
                    dateTaken = photo.dateTaken,
                    width = photo.width,
                    height = photo.height,
                    mimeType = photo.mimeType,
                    bucketName = photo.bucketName
                ))
            } catch (e: Exception) {
                Log.e("PhotoRepository", "Failed to secure photo", e)
            }
        } else {
            // Restore to public storage
            val secureFile = photo.uri.path?.let { File(it) }
            if (secureFile != null && secureFile.exists()) {
                try {
                    val values = android.content.ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, photo.displayName)
                        put(MediaStore.MediaColumns.MIME_TYPE, photo.mimeType)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/PhotoLens")
                        }
                    }
                    
                    val collection = getMediaStoreCollection(photo.mimeType.startsWith("image"))
                    val newUri = context.contentResolver.insert(collection, values)
                    
                    if (newUri != null) {
                        context.contentResolver.openOutputStream(newUri)?.use { output ->
                            secureFile.inputStream().use { input ->
                                input.copyTo(output)
                            }
                        }
                        secureFile.delete()
                        
                        // Update DB
                        val current = dao.getDescription(photoId) ?: PhotoDescriptionEntity(photoId = photoId, description = null, state = DescriptionState.NOT_GENERATED.name)
                        dao.upsert(current.copy(
                            isSecure = false,
                            originalUri = null,
                            securePath = null
                        ))
                    }
                } catch (e: Exception) {
                    Log.e("PhotoRepository", "Failed to unsecure photo", e)
                }
            }
        }
    }

    suspend fun saveOcrText(photoId: Long, text: String) {
        dao.updateOcrText(photoId, text)
    }

    suspend fun deletePhotos(ids: List<Long>) {
        ids.forEach { id ->
            val photo = getPhoto(id) ?: return@forEach
            try {
                context.contentResolver.delete(photo.uri, null, null)
                dao.delete(id)
            } catch (e: Exception) {
                Log.e("PhotoRepository", "Delete failed for $id", e)
            }
        }
    }

    fun setVisiblePhotos(ids: List<Long>) {
        val settings = runBlocking { settingsDataStore.settings.first() }
        if (settings.autoGenerateDescriptions) {
            ids.forEach { id -> requestPriorityGeneration(id) }
        }
    }

    private val generationJobs = mutableMapOf<Long, Job>()

    fun cancelGeneration(photoId: Long) {
        generationJobs[photoId]?.cancel()
        generationJobs.remove(photoId)
        scope.launch {
            val photo = getPhoto(photoId) ?: return@launch
            if (photo.descriptionState == DescriptionState.GENERATING) {
                dao.upsert(
                    PhotoDescriptionEntity(
                        photoId = photoId,
                        description = null,
                        state = DescriptionState.NOT_GENERATED.name,
                        categories = null
                    )
                )
            }
        }
    }

    suspend fun updateRotation(photoId: Long, rotation: Float) {
        dao.updateRotation(photoId, rotation)
    }

    fun requestPriorityGeneration(photoId: Long) {
        if (generationJobs[photoId]?.isActive == true) return
        generationJobs[photoId] = scope.launch {
            generateDescription(photoId)
            generationJobs.remove(photoId)
        }
    }

    suspend fun getAlbums(): List<Album> = withContext(Dispatchers.IO) {
        val photos = getPhotosOnce()
        val albums = photos.groupBy { it.bucketName }.map { (name, photosInAlbum) ->
            Album(
                id = name.hashCode().toLong(),
                name = name,
                coverUri = photosInAlbum.firstOrNull()?.uri,
                photoCount = photosInAlbum.size,
                isSecure = photosInAlbum.any { it.isSecure }
            )
        }.sortedBy { it.name }
        return@withContext albums
    }

    fun toggleFavorite(photoId: Long, favorite: Boolean) {
        scope.launch {
            dao.updateFavorite(photoId, favorite)
        }
    }

    suspend fun moveToAlbum(photoId: Long, targetBucketName: String) = withContext(Dispatchers.IO) {
        val photo = getPhoto(photoId) ?: return@withContext
        if (photo.bucketName == targetBucketName) return@withContext

        // If it's a smart category (not a local bucket), we just add it to categories
        val localAlbums = getAlbums()
        val isLocalAlbum = localAlbums.any { it.name == targetBucketName }

        if (!isLocalAlbum) {
            val currentCategories = photo.categories.toMutableList()
            if (!currentCategories.contains(targetBucketName)) {
                currentCategories.add(targetBucketName)
                dao.updateCategories(photoId, currentCategories.joinToString(","))
            }
        } else {
            // Real MediaStore Move
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = android.content.ContentValues().apply {
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/$targetBucketName")
                    }
                    context.contentResolver.update(photo.uri, values, null, null)
                } else {
                    // Pre-Q move involves File.renameTo
                    Log.d("PhotoRepository", "Pre-Q move not fully implemented for prototype")
                }
            } catch (e: Exception) {
                Log.e("PhotoRepository", "Move failed", e)
            }
        }
    }

    suspend fun copyToAlbum(photoId: Long, targetBucketName: String) = withContext(Dispatchers.IO) {
        val photo = getPhoto(photoId) ?: return@withContext
        try {
            val values = android.content.ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, photo.displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, photo.mimeType)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/$targetBucketName")
                }
            }
            val collection = getMediaStoreCollection(photo.mimeType.startsWith("image"))
            val newUri = context.contentResolver.insert(collection, values)
            if (newUri != null) {
                context.contentResolver.openInputStream(photo.uri)?.use { input ->
                    context.contentResolver.openOutputStream(newUri)?.use { output ->
                        input.copyTo(output)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("PhotoRepository", "Copy failed", e)
        }
    }

    suspend fun renameCollection(oldName: String, newName: String) = withContext(Dispatchers.IO) {
        val photos = getPhotosOnce().filter { it.bucketName == oldName }
        photos.forEach { photo ->
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = android.content.ContentValues().apply {
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/$newName")
                    }
                    context.contentResolver.update(photo.uri, values, null, null)
                }
            } catch (e: Exception) {
                Log.e("PhotoRepository", "Rename move failed for ${photo.id}", e)
            }
        }
    }
}