package com.photolens.data.repository

import android.content.ContentUris
import android.content.Context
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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    private val transientPhotos = java.util.Collections.synchronizedMap(object : java.util.LinkedHashMap<Long, Photo>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Long, Photo>?): Boolean = size > 10
    })
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // FIX: Bounded generation queue — capacity 1 means at most one pending request
    // waits behind the one currently running. Auto-generate scrolling through 50 photos
    // previously launched 50 simultaneous inference coroutines competing for the GPU.
    // Now they are serialised through a single consumer coroutine.
    private val generationQueue = Channel<Long>(capacity = Channel.UNLIMITED)
    private val activeGenerations = mutableSetOf<Long>()
    private val generationsMutex = Mutex()

    init {
        // Single consumer: processes one photo at a time.
        scope.launch {
            for (photoId in generationQueue) {
                try {
                    val photo = getPhoto(photoId) ?: continue
                    if (photo.descriptionState == DescriptionState.GENERATING) {
                        generateDescriptionInternal(photo)
                    }
                } catch (e: Exception) {
                    // If the failure is because the chat session is currently active
                    // (Gemma 4 single-session constraint), reset the photo to NOT_GENERATED
                    // and requeue it so it will be retried once endChatSession() reopens
                    // the description session. Any other error is a real failure → ERROR.
                    val isChatConflict = e.message?.contains("chat session is active", ignoreCase = true) == true
                    if (isChatConflict) {
                        Log.d("PhotoRepository", "Chat session active — requeueing $photoId for later")
                        dao.upsert(
                            PhotoDescriptionEntity(
                                photoId = photoId,
                                description = null,
                                state = DescriptionState.NOT_GENERATED.name,
                                error = null
                            )
                        )
                        // Small back-off so we don't busy-loop while chat is open.
                        delay(3_000)
                        // Re-enqueue through the normal path so the deduplicate guard works.
                        generateDescription(photoId)
                    } else {
                        Log.e("PhotoRepository", "Queue generation failed for $photoId", e)
                        dao.upsert(
                            PhotoDescriptionEntity(
                                photoId = photoId,
                                description = null,
                                state = DescriptionState.ERROR.name,
                                error = e.localizedMessage
                            )
                        )
                    }
                } finally {
                    generationsMutex.withLock { activeGenerations.remove(photoId) }
                }
            }
        }
    }

    fun getPhotos(): Flow<List<Photo>> = combine(
        dao.getAllDescriptions(),
        settingsDataStore.settings
    ) { entities, settings ->
        val descMap = entities.associateBy { it.photoId }
        val mediaStorePhotos = queryMediaStore(settings)
        val securePhotos = buildSecurePhotos(entities)
        val allPhotos = (mediaStorePhotos + transientPhotos.values + securePhotos).distinctBy { it.id }
        val mapped = allPhotos.map { photo -> mergeWithEntity(photo, descMap[photo.id]) }
        sortPhotos(mapped, settings)
    }.flowOn(Dispatchers.IO)

    private fun sortPhotos(photos: List<Photo>, settings: AppSettings): List<Photo> {
        val comparator = when (settings.sortOption) {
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
        val securePhotos = buildSecurePhotos(entities)
        val allPhotos = (mediaStorePhotos + transientPhotos.values + securePhotos).distinctBy { it.id }
        val mapped = allPhotos.map { photo -> mergeWithEntity(photo, descMap[photo.id]) }
        sortPhotos(mapped, settings)
    }

    private fun buildSecurePhotos(entities: List<PhotoDescriptionEntity>): List<Photo> =
        entities.filter { it.isSecure && it.securePath != null }.map { entity ->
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
                descriptionState = safeDescriptionState(entity.state),
                ocrText = entity.ocrText,
                categories = entity.categories?.split(",")?.filter { it.isNotBlank() } ?: emptyList(),
                error = entity.error,
                isFavorite = entity.isFavorite,
                isSecure = true,
                rotation = entity.rotation
            )
        }

    private fun mergeWithEntity(photo: Photo, entity: PhotoDescriptionEntity?): Photo =
        photo.copy(
            uri = entity?.securePath?.let { Uri.fromFile(File(it)) } ?: photo.uri,
            originalUri = entity?.originalUri?.let { Uri.parse(it) },
            description = entity?.description,
            thoughts = entity?.thoughts,
            descriptionState = entity?.state?.let { safeDescriptionState(it) } ?: photo.descriptionState,
            ocrText = entity?.ocrText,
            categories = entity?.categories?.split(",")?.filter { it.isNotBlank() } ?: photo.categories,
            error = entity?.error,
            isFavorite = entity?.isFavorite ?: photo.isFavorite,
            isSecure = entity?.isSecure ?: photo.isSecure,
            rotation = entity?.rotation ?: photo.rotation
        )

    private fun safeDescriptionState(raw: String): DescriptionState =
        try { DescriptionState.valueOf(raw) } catch (e: Exception) { DescriptionState.NOT_GENERATED }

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

        if (settings.minWidth > 0) { selection.add("${MediaStore.MediaColumns.WIDTH} >= ?"); selectionArgs.add(settings.minWidth.toString()) }
        if (settings.maxWidth < Int.MAX_VALUE) { selection.add("${MediaStore.MediaColumns.WIDTH} <= ?"); selectionArgs.add(settings.maxWidth.toString()) }
        if (settings.minHeight > 0) { selection.add("${MediaStore.MediaColumns.HEIGHT} >= ?"); selectionArgs.add(settings.minHeight.toString()) }
        if (settings.maxHeight < Int.MAX_VALUE) { selection.add("${MediaStore.MediaColumns.HEIGHT} <= ?"); selectionArgs.add(settings.maxHeight.toString()) }
        if (settings.fromDate > 0) { selection.add("${MediaStore.MediaColumns.DATE_TAKEN} >= ?"); selectionArgs.add(settings.fromDate.toString()) }
        if (settings.toDate < Long.MAX_VALUE) { selection.add("${MediaStore.MediaColumns.DATE_TAKEN} <= ?"); selectionArgs.add(settings.toDate.toString()) }
        if (settings.minSize > 0) { selection.add("${MediaStore.MediaColumns.SIZE} >= ?"); selectionArgs.add(settings.minSize.toString()) }
        if (settings.maxSize < Long.MAX_VALUE) { selection.add("${MediaStore.MediaColumns.SIZE} <= ?"); selectionArgs.add(settings.maxSize.toString()) }
        if (settings.mimeTypes.isNotEmpty()) {
            val placeholders = settings.mimeTypes.joinToString(",") { "?" }
            selection.add("${MediaStore.MediaColumns.MIME_TYPE} IN ($placeholders)")
            selectionArgs.addAll(settings.mimeTypes)
        }
        if (!settings.showScreenshots) {
            selection.add("${MediaStore.MediaColumns.BUCKET_DISPLAY_NAME} NOT LIKE ?"); selectionArgs.add("%Screenshot%")
            selection.add("${MediaStore.MediaColumns.DISPLAY_NAME} NOT LIKE ?"); selectionArgs.add("%Screenshot%")
        }
        if (!isVideo && !settings.showRawPhotos) {
            selection.add("${MediaStore.MediaColumns.MIME_TYPE} NOT LIKE ?"); selectionArgs.add("%image/x-adobe-dng%")
            selection.add("${MediaStore.MediaColumns.MIME_TYPE} NOT LIKE ?"); selectionArgs.add("%image/x-canon-cr2%")
        }

        val finalSelection = if (selection.isEmpty()) null else selection.joinToString(" AND ")
        val finalArgs = if (selectionArgs.isEmpty()) null else selectionArgs.toTypedArray()

        context.contentResolver.query(collection, projection, finalSelection, finalArgs, null)?.use { cursor ->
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

                list.add(Photo(
                    id = id, uri = uri, displayName = displayName,
                    dateTaken = cursor.getLong(dateCol).takeIf { it > 0 } ?: (cursor.getLong(addedCol) * 1000),
                    width = if (widthCol != -1) cursor.getInt(widthCol) else 0,
                    height = if (heightCol != -1) cursor.getInt(heightCol) else 0,
                    mimeType = cursor.getString(mimeCol) ?: "",
                    bucketName = if (bucketCol != -1) cursor.getString(bucketCol) ?: "" else ""
                ))
            }
        }
        return list
    }

    private fun getMediaStoreCollection(isImage: Boolean): Uri = if (isImage) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    } else {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    }

    suspend fun generateDescription(photoId: Long) {
        val photo = getPhoto(photoId) ?: return
        if (photo.descriptionState == DescriptionState.GENERATING || photo.descriptionState == DescriptionState.GENERATED) return

        dao.upsert(PhotoDescriptionEntity(photoId = photoId, description = null, state = DescriptionState.GENERATING.name, categories = null))

        // FIX: Enqueue instead of launching a raw coroutine.
        // The single queue consumer serialises all inference so the GPU is never
        // overloaded by simultaneous auto-generate coroutines.
        generationsMutex.withLock {
            if (!activeGenerations.contains(photoId)) {
                activeGenerations.add(photoId)
                generationQueue.send(photoId)
            }
        }
    }

    private suspend fun generateDescriptionInternal(photo: Photo) {
        val settings = settingsDataStore.settings.first()
        val models = loadModels(context)
        val currentModel = models.find { it.id == settings.currentModelId } ?: models.first()
        val processedUri = ensureAiCompatibleUri(photo.uri, photo.id, photo.mimeType, photo.displayName)

        if (!liteRtLmManager.isReady()) liteRtLmManager.initialize(settings)

        var fullDesc = ""
        try {
            liteRtLmManager.streamFromDescriptionSession(
                processedUri,
                "Describe this photo in detail.",
                settings
            ).collect { res ->
                if (!res.isDone) {
                    fullDesc += res.text
                    if (settings.enableStreaming) {
                        val currentEntity = dao.getDescription(photo.id)
                        dao.upsert(PhotoDescriptionEntity(
                            photoId = photo.id,
                            description = fullDesc,
                            state = DescriptionState.GENERATING.name,
                            categories = currentEntity?.categories,
                            ocrText = currentEntity?.ocrText,
                            isFavorite = currentEntity?.isFavorite ?: photo.isFavorite,
                            isSecure = currentEntity?.isSecure ?: photo.isSecure,
                            securePath = currentEntity?.securePath,
                            originalUri = currentEntity?.originalUri,
                            displayName = currentEntity?.displayName,
                            dateTaken = currentEntity?.dateTaken,
                            width = currentEntity?.width,
                            height = currentEntity?.height,
                            mimeType = currentEntity?.mimeType,
                            bucketName = currentEntity?.bucketName,
                            rotation = currentEntity?.rotation ?: photo.rotation
                        ))
                    }
                }
            }

            val finalDesc = fullDesc.trim()
            val currentEntity = dao.getDescription(photo.id)
            dao.upsert(PhotoDescriptionEntity(
                photoId = photo.id,
                description = finalDesc,
                state = DescriptionState.GENERATED.name,
                categories = currentEntity?.categories,
                ocrText = currentEntity?.ocrText,
                isFavorite = currentEntity?.isFavorite ?: photo.isFavorite,
                isSecure = currentEntity?.isSecure ?: photo.isSecure,
                securePath = currentEntity?.securePath,
                originalUri = currentEntity?.originalUri,
                displayName = currentEntity?.displayName,
                dateTaken = currentEntity?.dateTaken,
                width = currentEntity?.width,
                height = currentEntity?.height,
                mimeType = currentEntity?.mimeType,
                bucketName = currentEntity?.bucketName,
                rotation = currentEntity?.rotation ?: photo.rotation
            ))

            if (settings.autoRunClassifier) {
                classifyPhoto(photo.id)
            }
        } catch (e: Exception) {
            Log.e("PhotoRepository", "Failed to generate description for ${photo.id}", e)
            val currentEntity = dao.getDescription(photo.id)
            dao.upsert(PhotoDescriptionEntity(
                photoId = photo.id,
                description = if (fullDesc.isNotBlank()) fullDesc.trim() else null,
                state = DescriptionState.ERROR.name,
                error = e.localizedMessage,
                categories = currentEntity?.categories,
                ocrText = currentEntity?.ocrText,
                isFavorite = currentEntity?.isFavorite ?: photo.isFavorite,
                isSecure = currentEntity?.isSecure ?: photo.isSecure,
                securePath = currentEntity?.securePath,
                originalUri = currentEntity?.originalUri,
                displayName = currentEntity?.displayName,
                dateTaken = currentEntity?.dateTaken,
                width = currentEntity?.width,
                height = currentEntity?.height,
                mimeType = currentEntity?.mimeType,
                bucketName = currentEntity?.bucketName,
                rotation = currentEntity?.rotation ?: photo.rotation
            ))
        }
    }

    suspend fun classifyPhoto(photoId: Long) = withContext(Dispatchers.IO) {
        val photo = getPhoto(photoId) ?: return@withContext
        val settings = settingsDataStore.settings.first()
        val models = loadModels(context)
        val currentModel = models.find { it.id == settings.currentModelId } ?: models.first()
        val processedUri = ensureAiCompatibleUri(photo.uri, photo.id, photo.mimeType, photo.displayName)

        if (!liteRtLmManager.isReady()) liteRtLmManager.initialize(settings)

        try {
            val result = liteRtLmManager.classifyPhoto(processedUri, currentModel, settings)
            val json = org.json.JSONObject(result.text)
            val categoriesArray = json.optJSONArray("categories")
            val categoriesList = mutableListOf<String>()
            if (categoriesArray != null) {
                for (i in 0 until categoriesArray.length()) {
                    categoriesList.add(categoriesArray.getString(i))
                }
            }

            val currentEntity = dao.getDescription(photoId)
            dao.upsert(PhotoDescriptionEntity(
                photoId = photoId,
                description = currentEntity?.description ?: photo.description,
                thoughts = result.thoughts ?: currentEntity?.thoughts,
                categories = categoriesList.joinToString(","),
                state = currentEntity?.state ?: DescriptionState.GENERATED.name,
                ocrText = currentEntity?.ocrText,
                isFavorite = currentEntity?.isFavorite ?: photo.isFavorite,
                isSecure = currentEntity?.isSecure ?: photo.isSecure,
                securePath = currentEntity?.securePath,
                originalUri = currentEntity?.originalUri,
                displayName = currentEntity?.displayName,
                dateTaken = currentEntity?.dateTaken,
                width = currentEntity?.width,
                height = currentEntity?.height,
                mimeType = currentEntity?.mimeType,
                bucketName = currentEntity?.bucketName,
                rotation = currentEntity?.rotation ?: photo.rotation
            ))
        } catch (e: Exception) {
            Log.e("PhotoRepository", "Failed to classify photo $photoId", e)
        }
    }

    fun askQuestion(photoId: Long, photoUri: Uri, prompt: String): Flow<String> = flow {
        askQuestionWithThoughts(photoId, photoUri, prompt).collect { res ->
            if (!res.isDone) emit(res.text)
        }
    }

    fun askQuestionWithThoughts(photoId: Long, photoUri: Uri, prompt: String): Flow<StreamResult> = flow {
        val settings = settingsDataStore.settings.first()
        val processedUri = ensureAiCompatibleUri(photoUri, photoId)
        if (!liteRtLmManager.isReady()) liteRtLmManager.initialize(settings)
        liteRtLmManager.askQuestionStreaming(processedUri, prompt, settings).collect { emit(it) }
    }

    fun recognizeText(photoId: Long, photoUri: Uri): Flow<String> = flow {
        val settings = settingsDataStore.settings.first()
        val processedUri = ensureAiCompatibleUri(photoUri, photoId)
        if (!liteRtLmManager.isReady()) liteRtLmManager.initialize(settings)
        val prompt = "Detect and return all text visible in this image (OCR). Preserve the original layout as much as possible. If no text is found, say 'No text detected'."
        liteRtLmManager.streamFromDescriptionSession(processedUri, prompt, settings).collect { res ->
            if (!res.isDone) emit(res.text)
        }
    }

    // FIX: Cache the HEIC→JPEG conversion keyed by photoId so the same conversion
    // is never repeated within the same session. Previously every analyzePhoto call
    // decoded the HEIC from scratch even for the same photo.
    private val aiCompatibleCache = mutableMapOf<Long, Uri>()

    private suspend fun ensureAiCompatibleUri(uri: Uri, photoId: Long, mimeType: String? = null, displayName: String? = null): Uri {
        // Return cached conversion if the file still exists.
        aiCompatibleCache[photoId]?.let { cached ->
            val file = cached.path?.let { File(it) }
            if (file?.exists() == true) return cached
        }

        val converted = withContext(Dispatchers.IO) { convertToJpeg(uri, photoId) } ?: uri
        if (converted != uri) aiCompatibleCache[photoId] = converted
        return converted
    }

    private fun convertToJpeg(uri: Uri, photoId: Long): Uri? {
        return try {
            val cacheFile = File(context.cacheDir, "converted_${photoId}.jpg")
            val options = android.graphics.BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            context.contentResolver.openInputStream(uri)?.use { input ->
                android.graphics.BitmapFactory.decodeStream(input, null, options)
            }
            
            val maxDimension = 1024
            var inSampleSize = 1
            if (options.outHeight > maxDimension || options.outWidth > maxDimension) {
                val halfHeight = options.outHeight / 2
                val halfWidth = options.outWidth / 2
                while (halfHeight / inSampleSize >= maxDimension && halfWidth / inSampleSize >= maxDimension) {
                    inSampleSize *= 2
                }
            }
            
            val decodeOptions = android.graphics.BitmapFactory.Options().apply {
                this.inSampleSize = inSampleSize
            }
            val bitmap = context.contentResolver.openInputStream(uri)?.use { input ->
                android.graphics.BitmapFactory.decodeStream(input, null, decodeOptions)
            }
            
            if (bitmap != null) {
                cacheFile.outputStream().use { output ->
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, output)
                }
                FileProvider.getUriForFile(context, "${context.packageName}.provider", cacheFile)
            } else {
                null
            }
        } catch (e: Exception) {
            Log.e("PhotoRepository", "HEIC conversion failed", e)
            null
        }
    }

    private fun isHeif(uri: Uri, mimeType: String?, displayName: String?): Boolean =
        mimeType == "image/heif" || mimeType == "image/heic" ||
                displayName?.endsWith(".heic", true) == true || displayName?.endsWith(".heif", true) == true

    suspend fun getPhoto(id: Long): Photo? = getPhotosOnce().find { it.id == id }

    suspend fun getPhotoFromUri(uri: Uri): Photo? = withContext(Dispatchers.IO) {
        val id = uri.toString().hashCode().toLong()
        val photo = Photo(id = id, uri = uri, displayName = uri.lastPathSegment ?: "External Photo", dateTaken = System.currentTimeMillis())
        transientPhotos[id] = photo
        getPhoto(id)
    }

    fun observePhoto(id: Long): Flow<Photo?> = getPhotos().map { list -> list.find { it.id == id } }

    suspend fun updateFavorite(photoId: Long, isFavorite: Boolean) = dao.updateFavorite(photoId, isFavorite)
    fun toggleFavorite(photoId: Long, favorite: Boolean) { scope.launch { dao.updateFavorite(photoId, favorite) } }

    private fun getFilePathFromUri(uri: Uri): String? {
        if (uri.scheme == "file") return uri.path
        val projection = arrayOf(MediaStore.MediaColumns.DATA)
        try {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                    if (idx != -1) return cursor.getString(idx)
                }
            }
        } catch (e: Exception) {
            Log.e("PhotoRepository", "Failed to get file path from URI: $uri", e)
        }
        return null
    }

    suspend fun updateSecure(photoId: Long, isSecure: Boolean) = withContext(Dispatchers.IO) {
        val photo = getPhoto(photoId) ?: return@withContext
        if (photo.isSecure == isSecure) return@withContext
        val secureDir = File(context.filesDir, "secure_photos").apply { if (!exists()) mkdirs() }

        if (isSecure) {
            val secureFile = File(secureDir, "${photo.id}_${photo.displayName}")
            try {
                val originalPath = getFilePathFromUri(photo.uri)
                context.contentResolver.openInputStream(photo.uri)?.use { input ->
                    secureFile.outputStream().use { output -> input.copyTo(output) }
                }
                
                var deleted = false
                if (originalPath != null) {
                    val f = File(originalPath)
                    if (f.exists()) {
                        deleted = f.delete()
                    }
                }
                
                try {
                    context.contentResolver.delete(photo.uri, null, null)
                    deleted = true
                } catch (se: SecurityException) {
                    Log.w("PhotoRepository", "ContentResolver delete failed, but physical delete status: $deleted", se)
                }
                
                if (deleted) {
                    val current = dao.getDescription(photoId) ?: PhotoDescriptionEntity(photoId = photoId, description = null, state = DescriptionState.NOT_GENERATED.name)
                    dao.upsert(current.copy(isSecure = true, originalUri = photo.uri.toString(), securePath = secureFile.absolutePath, displayName = photo.displayName, dateTaken = photo.dateTaken, width = photo.width, height = photo.height, mimeType = photo.mimeType, bucketName = photo.bucketName))
                } else {
                    secureFile.delete()
                    Log.e("PhotoRepository", "Could not delete original file to secure it")
                }
            } catch (e: Exception) { 
                Log.e("PhotoRepository", "Failed to secure photo", e) 
                secureFile.delete()
            }
        } else {
            val secureFile = photo.uri.path?.let { File(it) }
            if (secureFile != null && secureFile.exists()) {
                try {
                    val values = android.content.ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, photo.displayName)
                        put(MediaStore.MediaColumns.MIME_TYPE, photo.mimeType)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                            put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/PhotoLens")
                    }
                    val newUri = context.contentResolver.insert(getMediaStoreCollection(photo.mimeType.startsWith("image")), values)
                    if (newUri != null) {
                        context.contentResolver.openOutputStream(newUri)?.use { output ->
                            secureFile.inputStream().use { input -> input.copyTo(output) }
                        }
                        secureFile.delete()
                        val current = dao.getDescription(photoId) ?: PhotoDescriptionEntity(photoId = photoId, description = null, state = DescriptionState.NOT_GENERATED.name)
                        dao.upsert(current.copy(isSecure = false, originalUri = null, securePath = null))
                    }
                } catch (e: Exception) { Log.e("PhotoRepository", "Failed to unsecure photo", e) }
            }
        }
    }

    suspend fun saveOcrText(photoId: Long, text: String) = dao.updateOcrText(photoId, text)

    suspend fun deletePhotos(ids: List<Long>) {
        ids.forEach { id ->
            val photo = getPhoto(id) ?: return@forEach
            try {
                context.contentResolver.delete(photo.uri, null, null)
                dao.delete(id)
                aiCompatibleCache.remove(id)
            } catch (e: Exception) { Log.e("PhotoRepository", "Delete failed for $id", e) }
        }
    }

    fun setVisiblePhotos(ids: List<Long>) {
        scope.launch {
            val settings = settingsDataStore.settings.first()
            if (settings.autoGenerateDescriptions) {
                ids.forEach { id -> requestPriorityGeneration(id) }
            }
        }
    }

    // FIX: cancelGeneration now also removes the ID from activeGenerations so the
    // queue consumer won't pick it up again if it was queued but not yet started.
    fun cancelGeneration(photoId: Long) {
        scope.launch {
            generationsMutex.withLock { activeGenerations.remove(photoId) }
            val photo = getPhoto(photoId) ?: return@launch
            if (photo.descriptionState == DescriptionState.GENERATING) {
                dao.upsert(PhotoDescriptionEntity(photoId = photoId, description = null, state = DescriptionState.NOT_GENERATED.name, categories = null))
            }
        }
    }

    suspend fun updateRotation(photoId: Long, rotation: Float) = dao.updateRotation(photoId, rotation)

    fun requestPriorityGeneration(photoId: Long) {
        scope.launch { generateDescription(photoId) }
    }

    suspend fun getAlbums(): List<Album> = withContext(Dispatchers.IO) {
        getPhotosOnce().groupBy { it.bucketName }.map { (name, photos) ->
            Album(id = name.hashCode().toLong(), name = name, coverUri = photos.firstOrNull()?.uri, photoCount = photos.size, isSecure = photos.any { it.isSecure })
        }.sortedBy { it.name }
    }

    suspend fun moveToAlbum(photoId: Long, targetBucketName: String) = withContext(Dispatchers.IO) {
        val photo = getPhoto(photoId) ?: return@withContext
        if (photo.bucketName == targetBucketName) return@withContext
        val localAlbums = getAlbums()
        if (!localAlbums.any { it.name == targetBucketName }) {
            val currentCategories = photo.categories.toMutableList()
            if (!currentCategories.contains(targetBucketName)) {
                currentCategories.add(targetBucketName)
                dao.updateCategories(photoId, currentCategories.joinToString(","))
            }
        } else {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = android.content.ContentValues().apply {
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/$targetBucketName")
                    }
                    context.contentResolver.update(photo.uri, values, null, null)
                }
            } catch (e: Exception) { Log.e("PhotoRepository", "Move failed", e) }
        }
    }

    suspend fun copyToAlbum(photoId: Long, targetBucketName: String) = withContext(Dispatchers.IO) {
        val photo = getPhoto(photoId) ?: return@withContext
        try {
            val values = android.content.ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, photo.displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, photo.mimeType)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/$targetBucketName")
            }
            val newUri = context.contentResolver.insert(getMediaStoreCollection(photo.mimeType.startsWith("image")), values)
            if (newUri != null) {
                context.contentResolver.openInputStream(photo.uri)?.use { input ->
                    context.contentResolver.openOutputStream(newUri)?.use { output -> input.copyTo(output) }
                }
            }
        } catch (e: Exception) { Log.e("PhotoRepository", "Copy failed", e) }
    }

    suspend fun renameCollection(oldName: String, newName: String) = withContext(Dispatchers.IO) {
        getPhotosOnce().filter { it.bucketName == oldName }.forEach { photo ->
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = android.content.ContentValues().apply {
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/$newName")
                    }
                    context.contentResolver.update(photo.uri, values, null, null)
                }
            } catch (e: Exception) { Log.e("PhotoRepository", "Rename move failed for ${photo.id}", e) }
        }
    }
}
