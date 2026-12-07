package com.photolens.data.repository

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.ContentObserver
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import com.photolens.data.local.AiImage
import com.photolens.data.local.ChatImage
import com.photolens.data.local.LiteRtLmManager
import com.photolens.data.local.MediaConsentBroker
import com.photolens.data.local.MediaFiles
import com.photolens.data.local.PhotoDescriptionDao
import com.photolens.data.local.PhotoDescriptionEntity
import com.photolens.data.local.SettingsDataStore
import com.photolens.data.local.StreamResult
import com.photolens.data.local.VaultCrypto
import com.photolens.data.model.*
import com.photolens.util.sanitizeAlbumName
import com.photolens.util.sanitizeFileName
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/** The subset of settings that changes which rows the MediaStore query returns. */
private data class MediaFilter(
    val showVideos: Boolean, val showScreenshots: Boolean, val showHiddenFiles: Boolean, val showRawPhotos: Boolean,
    val minWidth: Int, val maxWidth: Int, val minHeight: Int, val maxHeight: Int,
    val fromDate: Long, val toDate: Long, val minSize: Long, val maxSize: Long, val mimeTypes: Set<String>
) {
    companion object {
        fun from(s: AppSettings) = MediaFilter(
            s.showVideos, s.showScreenshots, s.showHiddenFiles, s.showRawPhotos,
            s.minWidth, s.maxWidth, s.minHeight, s.maxHeight, s.fromDate, s.toDate, s.minSize, s.maxSize, s.mimeTypes
        )
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class PhotoRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: PhotoDescriptionDao,
    private val settingsDataStore: SettingsDataStore,
    private val liteRtLmManager: LiteRtLmManager,
    private val mediaFiles: MediaFiles,
    private val vaultCrypto: VaultCrypto,
    private val consentBroker: MediaConsentBroker
) {
    private val resolver get() = context.contentResolver
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val secureDir get() = File(context.filesDir, "secure_photos").apply { mkdirs() }

    /** Serialises every read-modify-write of a description row, so concurrent updates never drop fields. */
    private val entityMutex = Mutex()

    // ── Transient (shared-in) photos ────────────────────────────────────────────
    private val transientIds = AtomicLong(-1)
    private val transientPhotos: MutableMap<Long, Photo> = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<Long, Photo>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: Map.Entry<Long, Photo>?): Boolean = size > MAX_TRANSIENT
        }
    )
    private val transientVersion = MutableStateFlow(0)

    // ── MediaStore snapshot ─────────────────────────────────────────────────────

    /** Emits once on collection and again whenever the MediaStore changes. */
    private val mediaChanges: SharedFlow<Unit> = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { trySend(Unit) }
        }
        resolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
        resolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer)
        send(Unit)
        awaitClose { resolver.unregisterContentObserver(observer) }
    }.conflate().shareIn(scope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    private val mediaSnapshot: SharedFlow<List<Photo>> =
        combine(
            mediaChanges.debounceAfterFirst(300),
            settingsDataStore.settings.map { MediaFilter.from(it) }.distinctUntilChanged()
        ) { _, filter -> filter }
            .mapLatest { queryMediaStore(it) }
            .flowOn(Dispatchers.IO)
            .shareIn(scope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    // ── Generation queue ────────────────────────────────────────────────────────
    private class Running(val job: Job) { @Volatile var preempted = false }

    private val queue = DescriptionQueue()
    /** Wakes the worker; conflated because one wake-up re-evaluates everything. */
    private val wake = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var current: Running? = null
    private var settleJob: Job? = null
    /** User-started AI work outside the queue (OCR, manual categorise); the queue waits while > 0. */
    private val userOps = MutableStateFlow(0)
    /** Partial text of the description being written, kept in memory so the gallery isn't rebuilt per token. */
    private val streaming = MutableStateFlow<Pair<Long, String>?>(null)

    init {
        scope.launch {
            runCatching {
                dao.resetStuckGenerating()
                dao.deleteTransient()
                migratePlaintextVault()
            }.onFailure { Log.e(TAG, "Startup maintenance failed", it) }
        }
        scope.launch { runWorker() }
        // Opening the chat stops whatever is running; it resumes once the chat closes.
        scope.launch { liteRtLmManager.chatActive.collect { active -> if (active) preempt(includeManual = true) } }
        // Turning auto-describe on starts work straight away.
        scope.launch {
            settingsDataStore.settings.map { it.autoGenerateDescriptions }.distinctUntilChanged().collect { wake.trySend(Unit) }
        }
    }

    private suspend fun runWorker() {
        while (true) {
            liteRtLmManager.chatActive.first { !it }
            userOps.first { it == 0 }
            val task = try { pickNext() } catch (e: CancellationException) { throw e } catch (e: Exception) {
                Log.e(TAG, "Couldn't pick the next description", e); null
            }
            if (task == null) { wake.receive(); continue }
            val running = Running(scope.launch(start = CoroutineStart.LAZY) {
                if (task.kind == DescriptionQueue.Kind.CLASSIFY) runClassify(task.id) else runGeneration(task.id)
            })
            current = running
            running.job.start()
            running.job.join()
            current = null
            queue.finish(running.preempted)
        }
    }

    private suspend fun pickNext(): DescriptionQueue.Task? {
        while (true) {
            queue.takeManual()?.let { return it }
            if (settingsDataStore.settings.first().autoGenerateDescriptions) {
                val candidates = queue.autoCandidates()
                if (candidates.isNotEmpty()) {
                    val known = dao.getDescriptionsOnce(candidates).associateBy { it.photoId }
                    val next = candidates.firstOrNull { id ->
                        val state = known[id]?.state
                        state == null || state == DescriptionState.NOT_GENERATED.name
                    }
                    if (next != null) {
                        queue.claimAuto(next)?.let { return it }
                        continue // something changed meanwhile; pick again
                    }
                }
            }
            return queue.takeClassify()
        }
    }

    /** Stops the running task so it can be resumed later. Manual work is only stopped for the chat. */
    private fun preempt(includeManual: Boolean) {
        val running = current ?: return
        val kind = queue.running?.kind ?: return
        if (kind == DescriptionQueue.Kind.MANUAL && !includeManual) return
        running.preempted = true
        running.job.cancel()
    }

    /** Runs user-started AI work ahead of the queue: pauses background work until it finishes. */
    private suspend fun <T> userOperation(block: suspend () -> T): T {
        userOps.update { it + 1 }
        preempt(includeManual = false)
        try {
            return block()
        } finally {
            userOps.update { it - 1 }
            wake.trySend(Unit)
        }
    }

    // ── Reading ─────────────────────────────────────────────────────────────────

    /** Every gallery photo (MediaStore + vault), merged with stored AI data and sorted. Shared-in photos are excluded. */
    fun getPhotos(): Flow<List<Photo>> = combine(
        mediaSnapshot,
        dao.getAllDescriptions(),
        settingsDataStore.settings.map { it.sortOption }.distinctUntilChanged()
    ) { media, entities, sort ->
        val byId = entities.associateBy { it.photoId }
        val secure = entities.filter { it.isSecure && it.securePath != null }
        val secureIds = secure.mapTo(HashSet()) { it.photoId }
        val merged = media.asSequence()
            .filter { it.id !in secureIds } // mid-move into the vault
            .map { merge(it, byId[it.id]) }
            .toList() + secure.map { securePhoto(it) }
        sortPhotos(merged, sort)
    }.flowOn(Dispatchers.Default)
        // A burst of writes (bulk actions) collapses into the latest list instead of a rebuild per write.
        .conflate()

    suspend fun getPhotosOnce(): List<Photo> = getPhotos().first()

    /** Photos shared into the app from elsewhere (not part of the gallery). */
    fun getTransientPhotos(): Flow<List<Photo>> = combine(transientVersion, dao.getAllDescriptions()) { _, entities ->
        val byId = entities.associateBy { it.photoId }
        synchronized(transientPhotos) { transientPhotos.values.toList() }.map { merge(it, byId[it.id]) }
    }.flowOn(Dispatchers.Default)

    /** Resolves one photo by id without scanning the whole library. */
    suspend fun getPhoto(id: Long): Photo? = withContext(Dispatchers.IO) { resolve(id, dao.getDescription(id)) }

    /** One photo, including the partial text of a description that is being written. */
    fun observePhoto(id: Long): Flow<Photo?> = combine(
        dao.observeDescription(id),
        mediaChanges.onStart { emit(Unit) },
        transientVersion
    ) { entity, _, _ -> entity }
        .mapLatest { resolve(id, it) }
        .combine(streaming.map { if (it?.first == id) it.second else null }.distinctUntilChanged()) { photo, partial ->
            if (photo != null && partial != null && photo.descriptionState == DescriptionState.GENERATING) photo.copy(description = partial) else photo
        }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)

    private fun resolve(id: Long, entity: PhotoDescriptionEntity?): Photo? {
        if (entity?.isSecure == true && entity.securePath != null) return securePhoto(entity)
        transientPhotos[id]?.let { return merge(it, entity) }
        if (id < 0) return null
        return queryById(id)?.let { merge(it, entity) }
    }

    private fun sortPhotos(photos: List<Photo>, sort: SortOption): List<Photo> {
        val comparator = when (sort) {
            SortOption.DATE_TAKEN_DESC -> compareByDescending<Photo> { it.dateTaken }
            SortOption.DATE_TAKEN_ASC -> compareBy { it.dateTaken }
            SortOption.DATE_ADDED_DESC -> compareByDescending { it.id }
            SortOption.DATE_ADDED_ASC -> compareBy { it.id }
            SortOption.FILE_NAME_ASC -> compareBy { it.displayName.lowercase() }
            SortOption.FILE_NAME_DESC -> compareByDescending { it.displayName.lowercase() }
            SortOption.FILE_SIZE_DESC -> compareByDescending { it.size }
            SortOption.FILE_SIZE_ASC -> compareBy { it.size }
        }
        return photos.sortedWith(comparator)
    }

    private fun securePhoto(entity: PhotoDescriptionEntity): Photo {
        val file = File(entity.securePath!!)
        return merge(
            Photo(
                id = entity.photoId,
                uri = Uri.fromFile(file),
                displayName = entity.displayName ?: file.name.substringAfter('_').removeSuffix(VaultCrypto.EXTENSION),
                dateTaken = entity.dateTaken ?: 0L,
                width = entity.width ?: 0,
                height = entity.height ?: 0,
                size = file.length(),
                mimeType = entity.mimeType ?: "image/jpeg",
                bucketName = entity.bucketName ?: "Vault",
                relativePath = entity.originalRelativePath
            ),
            entity
        )
    }

    private fun merge(photo: Photo, entity: PhotoDescriptionEntity?): Photo {
        if (entity == null) return photo
        return photo.copy(
            originalUri = entity.originalUri?.let(Uri::parse),
            description = entity.description,
            thoughts = entity.thoughts,
            descriptionState = safeState(entity.state),
            ocrText = entity.ocrText,
            categories = entity.categories?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() } ?: emptyList(),
            error = entity.error,
            isFavorite = entity.isFavorite,
            isSecure = entity.isSecure,
            rotation = entity.rotation
        )
    }

    private fun safeState(raw: String): DescriptionState =
        DescriptionState.entries.firstOrNull { it.name == raw } ?: DescriptionState.NOT_GENERATED

    // ── MediaStore queries ──────────────────────────────────────────────────────

    private fun imagesCollection(): Uri =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        else MediaStore.Images.Media.EXTERNAL_CONTENT_URI

    private fun videoCollection(): Uri =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        else MediaStore.Video.Media.EXTERNAL_CONTENT_URI

    private fun insertCollection(isVideo: Boolean): Uri = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && isVideo -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        isVideo -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        else -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    }

    @Suppress("DEPRECATION")
    private val projection: Array<String> = buildList {
        add(MediaStore.MediaColumns._ID)
        add(MediaStore.MediaColumns.DISPLAY_NAME)
        add(MediaStore.MediaColumns.DATE_TAKEN)
        add(MediaStore.MediaColumns.DATE_ADDED)
        add(MediaStore.MediaColumns.WIDTH)
        add(MediaStore.MediaColumns.HEIGHT)
        add(MediaStore.MediaColumns.SIZE)
        add(MediaStore.MediaColumns.MIME_TYPE)
        add(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) add(MediaStore.MediaColumns.RELATIVE_PATH)
        else add(MediaStore.MediaColumns.DATA)
    }.toTypedArray()

    private fun queryMediaStore(filter: MediaFilter): List<Photo> {
        val photos = queryCollection(imagesCollection(), filter, isVideo = false)
        return if (filter.showVideos) photos + queryCollection(videoCollection(), filter, isVideo = true) else photos
    }

    private fun queryCollection(collection: Uri, f: MediaFilter, isVideo: Boolean): List<Photo> {
        val selection = mutableListOf<String>()
        val args = mutableListOf<String>()
        fun add(clause: String, vararg values: Any) { selection += clause; values.forEach { args += it.toString() } }

        if (f.minWidth > 0) add("${MediaStore.MediaColumns.WIDTH} >= ?", f.minWidth)
        if (f.maxWidth < Int.MAX_VALUE) add("${MediaStore.MediaColumns.WIDTH} <= ?", f.maxWidth)
        if (f.minHeight > 0) add("${MediaStore.MediaColumns.HEIGHT} >= ?", f.minHeight)
        if (f.maxHeight < Int.MAX_VALUE) add("${MediaStore.MediaColumns.HEIGHT} <= ?", f.maxHeight)
        if (f.fromDate > 0) add("${MediaStore.MediaColumns.DATE_TAKEN} >= ?", f.fromDate)
        if (f.toDate < Long.MAX_VALUE) add("${MediaStore.MediaColumns.DATE_TAKEN} <= ?", f.toDate)
        if (f.minSize > 0) add("${MediaStore.MediaColumns.SIZE} >= ?", f.minSize)
        if (f.maxSize < Long.MAX_VALUE) add("${MediaStore.MediaColumns.SIZE} <= ?", f.maxSize)
        if (f.mimeTypes.isNotEmpty() && !isVideo) {
            add("${MediaStore.MediaColumns.MIME_TYPE} IN (${f.mimeTypes.joinToString(",") { "?" }})", *f.mimeTypes.toTypedArray())
        }
        if (!f.showScreenshots) {
            add("(${MediaStore.MediaColumns.BUCKET_DISPLAY_NAME} IS NULL OR ${MediaStore.MediaColumns.BUCKET_DISPLAY_NAME} NOT LIKE ?)", "%Screenshot%")
            add("${MediaStore.MediaColumns.DISPLAY_NAME} NOT LIKE ?", "%Screenshot%")
        }
        if (!isVideo && !f.showRawPhotos) {
            add("${MediaStore.MediaColumns.MIME_TYPE} NOT IN (?, ?, ?, ?)",
                "image/x-adobe-dng", "image/x-canon-cr2", "image/x-nikon-nef", "image/x-sony-arw")
        }
        return runQuery(collection, selection.joinToString(" AND ").ifEmpty { null }, args.toTypedArray().ifEmpty { null })
            .filter { f.showHiddenFiles || !it.displayName.startsWith(".") }
    }

    private fun queryById(id: Long): Photo? =
        runQuery(imagesCollection(), "${MediaStore.MediaColumns._ID} = ?", arrayOf(id.toString())).firstOrNull()
            ?: runQuery(videoCollection(), "${MediaStore.MediaColumns._ID} = ?", arrayOf(id.toString())).firstOrNull()

    @Suppress("DEPRECATION")
    private fun runQuery(collection: Uri, selection: String?, args: Array<String>?): List<Photo> {
        val list = mutableListOf<Photo>()
        try {
            resolver.query(collection, projection, selection, args, null)?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameCol = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val takenCol = c.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
                val addedCol = c.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
                val wCol = c.getColumnIndex(MediaStore.MediaColumns.WIDTH)
                val hCol = c.getColumnIndex(MediaStore.MediaColumns.HEIGHT)
                val sizeCol = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val mimeCol = c.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val bucketCol = c.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
                val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH) else -1
                val dataCol = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) c.getColumnIndex(MediaStore.MediaColumns.DATA) else -1
                while (c.moveToNext()) {
                    val id = c.getLong(idCol)
                    val taken = if (takenCol >= 0) c.getLong(takenCol) else 0L
                    val relativePath = when {
                        relCol >= 0 -> c.getString(relCol)
                        dataCol >= 0 -> c.getString(dataCol)?.let { legacyRelativePath(it) }
                        else -> null
                    }
                    list += Photo(
                        id = id,
                        uri = ContentUris.withAppendedId(collection, id),
                        displayName = (if (nameCol >= 0) c.getString(nameCol) else null) ?: "",
                        dateTaken = taken.takeIf { it > 0 } ?: (if (addedCol >= 0) c.getLong(addedCol) * 1000 else 0L),
                        width = if (wCol >= 0) c.getInt(wCol) else 0,
                        height = if (hCol >= 0) c.getInt(hCol) else 0,
                        size = if (sizeCol >= 0) c.getLong(sizeCol) else 0L,
                        mimeType = (if (mimeCol >= 0) c.getString(mimeCol) else null) ?: "",
                        bucketName = (if (bucketCol >= 0) c.getString(bucketCol) else null) ?: "",
                        relativePath = relativePath
                    )
                }
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "No media permission", e)
        } catch (e: Exception) {
            Log.e(TAG, "MediaStore query failed", e)
        }
        return list
    }

    @Suppress("DEPRECATION")
    private fun legacyRelativePath(dataPath: String): String? {
        val root = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/') + "/"
        if (!dataPath.startsWith(root)) return null
        return dataPath.removePrefix(root).substringBeforeLast('/', "") + "/"
    }

    // ── Simple mutations ────────────────────────────────────────────────────────

    private suspend fun mutateEntity(id: Long, transform: (PhotoDescriptionEntity) -> PhotoDescriptionEntity) =
        entityMutex.withLock {
            val current = dao.getDescription(id)
                ?: PhotoDescriptionEntity(photoId = id, description = null, state = DescriptionState.NOT_GENERATED.name)
            dao.upsert(transform(current))
        }

    /**
     * Applies [transform] to many rows in a single write, so the gallery rebuilds once instead of once
     * per photo. Chunked to stay under SQLite's bound-parameter limit.
     */
    private suspend fun mutateEntities(ids: Collection<Long>, transform: (PhotoDescriptionEntity) -> PhotoDescriptionEntity) =
        entityMutex.withLock {
            ids.distinct().chunked(SQL_CHUNK).forEach { chunk ->
                val existing = dao.getDescriptionsOnce(chunk).associateBy { it.photoId }
                dao.upsertAll(chunk.map { id ->
                    transform(existing[id] ?: PhotoDescriptionEntity(photoId = id, description = null, state = DescriptionState.NOT_GENERATED.name))
                })
            }
        }

    private suspend fun deleteEntities(ids: Collection<Long>) = entityMutex.withLock {
        ids.distinct().chunked(SQL_CHUNK).forEach { dao.deleteAll(it) }
    }

    suspend fun setFavorite(ids: Collection<Long>, favorite: Boolean) = mutateEntities(ids) { it.copy(isFavorite = favorite) }

    suspend fun updateRotation(id: Long, rotation: Float) = mutateEntity(id) { it.copy(rotation = ((rotation % 360f) + 360f) % 360f) }

    suspend fun saveOcrText(id: Long, text: String) = mutateEntity(id) { it.copy(ocrText = text) }

    // ── AI: descriptions ────────────────────────────────────────────────────────

    /**
     * Queues a description the user asked for. It runs before any automatic work, stopping a running
     * automatic description (which resumes afterwards). [front] puts it first; bulk requests append.
     */
    suspend fun generateDescription(id: Long, force: Boolean = false, front: Boolean = true) {
        val state = dao.getDescription(id)?.state?.let(::safeState) ?: DescriptionState.NOT_GENERATED
        if (!force && state == DescriptionState.GENERATED) return
        if (state != DescriptionState.GENERATING || force) {
            mutateEntity(id) { it.copy(state = DescriptionState.GENERATING.name, error = null, description = null) }
        }
        if (queue.addManual(id, front)) preempt(includeManual = false)
        wake.trySend(Unit)
    }

    /** Queues several descriptions in order, behind any single requests already waiting. One database write. */
    suspend fun generateDescriptions(ids: List<Long>) {
        val todo = dao.getDescriptionsOnce(ids).associateBy { it.photoId }.let { known ->
            ids.filter { known[it]?.state != DescriptionState.GENERATED.name && known[it]?.state != DescriptionState.GENERATING.name }
        }
        if (todo.isEmpty()) return
        mutateEntities(todo) { it.copy(state = DescriptionState.GENERATING.name, error = null, description = null) }
        var preemptNeeded = false
        todo.forEach { if (queue.addManual(it, front = false)) preemptNeeded = true }
        if (preemptNeeded) preempt(includeManual = false)
        wake.trySend(Unit)
    }

    fun cancelGeneration(id: Long) {
        if (queue.cancel(id)) current?.job?.cancel()
        scope.launch {
            mutateEntity(id) {
                if (it.state == DescriptionState.GENERATING.name) it.copy(state = DescriptionState.NOT_GENERATED.name, description = null) else it
            }
        }
        wake.trySend(Unit)
    }

    /**
     * Called by each gallery with the photo ids it shows, top first. Auto-describe starts once scrolling
     * has settled for [VISIBLE_SETTLE_MS].
     */
    fun setVisiblePhotos(gallery: String, ids: List<Long>) {
        queue.setVisible(gallery, ids)
        synchronized(this) {
            settleJob?.cancel()
            settleJob = scope.launch { delay(VISIBLE_SETTLE_MS); wake.trySend(Unit) }
        }
    }

    /** Galleries report when they are on screen; auto-describe pauses while none is. */
    fun setGalleryActive(gallery: String, active: Boolean) {
        queue.setGalleryActive(gallery, active)
        if (active) wake.trySend(Unit)
    }

    private suspend fun runGeneration(id: Long) {
        // ERROR (not NOT_GENERATED) so auto-describe doesn't keep picking a photo that has gone.
        val photo = getPhoto(id) ?: run {
            mutateEntity(id) { it.copy(state = DescriptionState.ERROR.name, error = "Photo not found") }; return
        }
        val settings = settingsDataStore.settings.first()
        mutateEntity(id) { it.copy(state = DescriptionState.GENERATING.name, error = null, description = null) }
        val text = StringBuilder()
        var image: AiImage? = null
        try {
            image = mediaFiles.prepareAiImage(photo.uri, photo.mimeType)
            var lastEmit = 0L
            liteRtLmManager.streamDescription(image.file.absolutePath, DESCRIBE_PROMPT, settings).collect { r ->
                if (r.isDone) return@collect
                text.append(r.text)
                val now = System.currentTimeMillis()
                if (settings.enableStreaming && now - lastEmit >= STREAM_EMIT_INTERVAL_MS) {
                    lastEmit = now
                    streaming.value = id to text.toString()
                }
            }
            val final = text.toString().trim()
            mutateEntity(id) {
                it.copy(description = final, state = DescriptionState.GENERATED.name, error = null, generatedAt = System.currentTimeMillis())
            }
            if (settings.autoRunClassifier) queue.addClassify(id)
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                // Shown as "not described" while paused (stops the progress sound); if it was pre-empted it
                // stays queued and runs again from the start when its turn comes.
                mutateEntity(id) { it.copy(state = DescriptionState.NOT_GENERATED.name, description = null) }
            }
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Description failed for $id", e)
            mutateEntity(id) {
                it.copy(state = DescriptionState.ERROR.name, error = e.localizedMessage ?: "Description failed",
                    description = text.toString().trim().ifBlank { null })
            }
        } finally {
            if (streaming.value?.first == id) streaming.value = null
            image?.release()
        }
    }

    private suspend fun runClassify(id: Long) {
        val photo = getPhoto(id) ?: return
        val settings = settingsDataStore.settings.first()
        val image = try { mediaFiles.prepareAiImage(photo.uri, photo.mimeType) } catch (e: Exception) { return }
        try { classifyWith(id, image, settings) } finally { image.release() }
    }

    // ── AI: classification, OCR, chat ───────────────────────────────────────────

    /** Categorises a photo and stores the categories. Returns false on failure. */
    suspend fun classifyPhoto(id: Long): Boolean = withContext(Dispatchers.IO) {
        userOperation {
            val photo = getPhoto(id) ?: return@userOperation false
            val settings = settingsDataStore.settings.first()
            val image = try { mediaFiles.prepareAiImage(photo.uri, photo.mimeType) } catch (e: Exception) { return@userOperation false }
            try { classifyWith(id, image, settings) } finally { image.release() }
        }
    }

    private suspend fun classifyWith(id: Long, image: AiImage, settings: AppSettings): Boolean = try {
        val result = liteRtLmManager.classifyPhoto(image.file.absolutePath, settings)
        val categories = parseCategories(result.text)
        mutateEntity(id) { it.copy(categories = categories.joinToString(",")) }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Classification failed for $id", e)
        false
    }

    /** Streams OCR output (cumulative text) and saves the final result on the photo. */
    fun recognizeText(id: Long): Flow<String> = flow {
        userOperation {
            val photo = getPhoto(id) ?: throw IllegalArgumentException("Photo not found")
            val settings = settingsDataStore.settings.first()
            val image = mediaFiles.prepareAiImage(photo.uri, photo.mimeType)
            try {
                val text = StringBuilder()
                liteRtLmManager.streamDescription(image.file.absolutePath, OCR_PROMPT, settings).collect { r ->
                    if (!r.isDone) { text.append(r.text); emit(text.toString()) }
                }
                saveOcrText(id, text.toString().trim())
            } finally {
                image.release()
            }
        }
    }.flowOn(Dispatchers.IO)

    /** Streams a chat answer about one or more photos within the chat session identified by [token]. */
    fun askQuestion(token: Long, photoIds: List<Long>, prompt: String): Flow<StreamResult> = flow {
        val settings = settingsDataStore.settings.first()
        val prepared = mutableListOf<AiImage>()
        try {
            val images = photoIds.mapNotNull { id ->
                val photo = getPhoto(id) ?: return@mapNotNull null
                val ai = mediaFiles.prepareAiImage(photo.uri, photo.mimeType).also { prepared += it }
                ChatImage(key = photo.uri.toString(), path = ai.file.absolutePath)
            }
            if (images.isEmpty() && photoIds.isNotEmpty()) throw IllegalArgumentException("The photo is no longer available.")
            emitAll(liteRtLmManager.askQuestionStreaming(token, images, prompt, settings))
        } finally {
            prepared.forEach { it.release() }
        }
    }.flowOn(Dispatchers.IO)

    // ── Shared-in photos ────────────────────────────────────────────────────────

    /** Registers a photo another app shared with us (already copied to private cache). */
    fun addTransientPhoto(uri: Uri, mimeType: String? = null, bucket: String = SHARED_BUCKET): Photo {
        val id = transientIds.getAndDecrement()
        val name = uri.lastPathSegment?.substringAfter('_')?.ifBlank { null } ?: "Shared photo"
        val photo = Photo(
            id = id, uri = uri, displayName = name, dateTaken = System.currentTimeMillis(),
            mimeType = mimeType ?: guessMime(name), bucketName = bucket,
            size = uri.path?.let { File(it).length() } ?: 0L
        )
        transientPhotos[id] = photo
        transientVersion.value++
        return photo
    }

    private fun guessMime(name: String): String =
        java.net.URLConnection.guessContentTypeFromName(name) ?: "image/jpeg"

    // ── Deletion ────────────────────────────────────────────────────────────────

    /** Deletes photos (asking the user for consent where Android requires it). Returns how many were deleted. */
    suspend fun deletePhotos(ids: Collection<Long>): Int = withContext(Dispatchers.IO) {
        val removed = mutableListOf<Long>()
        var transientChanged = false
        val media = mutableListOf<Photo>()
        ids.forEach { id ->
            val entity = dao.getDescription(id)
            when {
                entity?.isSecure == true && entity.securePath != null -> {
                    File(entity.securePath).delete()
                    removed += id
                }
                transientPhotos.containsKey(id) -> {
                    transientPhotos.remove(id)?.let { p -> if (mediaFiles.isIncomingCopy(p.uri)) p.uri.path?.let { File(it).delete() } }
                    removed += id
                    transientChanged = true
                }
                else -> queryById(id)?.let { media += it }
            }
        }
        if (media.isNotEmpty() && deleteMediaStoreUris(media.map { it.uri })) {
            media.forEach { p -> mediaFiles.forgetAiCache(p.uri) }
            removed += media.map { it.id }
        }
        deleteEntities(removed)
        if (transientChanged) transientVersion.value++
        removed.size
    }

    /** Deletes MediaStore items, showing the system consent dialog on Android 10+. */
    private suspend fun deleteMediaStoreUris(uris: List<Uri>): Boolean {
        if (uris.isEmpty()) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val request = MediaStore.createDeleteRequest(resolver, uris)
            return consentBroker.request(request.intentSender)
        }
        var allDeleted = true
        for (uri in uris) {
            try {
                resolver.delete(uri, null, null)
            } catch (e: SecurityException) {
                if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q && e is RecoverableSecurityException) {
                    if (!consentBroker.request(e.userAction.actionIntent.intentSender)) return false
                    if (runCatching { resolver.delete(uri, null, null) }.isFailure) allDeleted = false
                } else {
                    Log.e(TAG, "Delete failed for $uri", e)
                    allDeleted = false
                }
            }
        }
        return allDeleted
    }

    private suspend fun requestWriteAccess(uris: List<Uri>): Boolean {
        if (uris.isEmpty() || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return true
        return consentBroker.request(MediaStore.createWriteRequest(resolver, uris).intentSender)
    }

    /** Updates a MediaStore row, handling Android 10's RecoverableSecurityException. */
    private suspend fun updateWithConsent(uri: Uri, values: ContentValues): Boolean = try {
        resolver.update(uri, values, null, null) > 0
    } catch (e: SecurityException) {
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q && e is RecoverableSecurityException &&
            consentBroker.request(e.userAction.actionIntent.intentSender)
        ) {
            runCatching { resolver.update(uri, values, null, null) > 0 }.getOrDefault(false)
        } else {
            Log.e(TAG, "Update failed for $uri", e)
            false
        }
    }

    // ── Vault ───────────────────────────────────────────────────────────────────

    /**
     * Moves photos into the encrypted vault: each is encrypted into app-private storage and verified,
     * then the originals are deleted after a single consent prompt. If the user declines, the
     * encrypted copies are removed and nothing changes. Returns how many photos were secured.
     */
    suspend fun securePhotos(ids: Collection<Long>): Int = withContext(Dispatchers.IO) {
        data class Copy(val photo: Photo, val file: File)
        val copies = mutableListOf<Copy>()
        for (id in ids) {
            if (id < 0) continue
            val photo = getPhoto(id)?.takeIf { !it.isSecure } ?: continue
            val dest = File(secureDir, "${photo.id}_${sanitizeFileName(photo.displayName)}${VaultCrypto.EXTENSION}")
            try {
                val input: InputStream = resolver.openInputStream(photo.uri) ?: throw java.io.IOException("Cannot read ${photo.uri}")
                val written = input.use { vaultCrypto.encrypt(it, dest) }
                if (written <= 0 || (photo.size > 0 && written != photo.size)) throw java.io.IOException("Copy incomplete ($written of ${photo.size} bytes)")
                copies += Copy(photo, dest)
            } catch (e: Exception) {
                Log.e(TAG, "Could not secure ${photo.id}", e)
                dest.delete()
            }
        }
        if (copies.isEmpty()) return@withContext 0

        // Index first, so an interrupted run never leaves an encrypted file nobody knows about.
        copies.forEach { (photo, file) ->
            mutateEntity(photo.id) {
                it.copy(
                    isSecure = true, securePath = file.absolutePath, originalUri = photo.uri.toString(),
                    displayName = photo.displayName, dateTaken = photo.dateTaken, width = photo.width,
                    height = photo.height, mimeType = photo.mimeType, bucketName = photo.bucketName,
                    originalRelativePath = photo.relativePath
                )
            }
        }
        if (deleteMediaStoreUris(copies.map { it.photo.uri })) {
            copies.forEach { mediaFiles.forgetAiCache(it.photo.uri) }
            copies.size
        } else {
            copies.forEach { (photo, file) ->
                mutateEntity(photo.id) { it.copy(isSecure = false, securePath = null, originalUri = null, originalRelativePath = null) }
                file.delete()
            }
            0
        }
    }

    /** Decrypts vault photos back into the gallery, in their original folder. Returns how many were restored. */
    suspend fun restorePhotos(ids: Collection<Long>): Int = withContext(Dispatchers.IO) {
        var restored = 0
        for (id in ids) {
            val entity = dao.getDescription(id)?.takeIf { it.isSecure && it.securePath != null } ?: continue
            val file = File(entity.securePath!!)
            if (!file.exists()) {
                Log.w(TAG, "Vault file missing for $id")
                continue
            }
            val mime = entity.mimeType ?: "image/jpeg"
            val name = entity.displayName ?: file.name.substringAfter('_').removeSuffix(VaultCrypto.EXTENSION)
            val newUri = try {
                insertMedia(name, mime, entity.originalRelativePath ?: DEFAULT_ALBUM_PATH, entity.dateTaken) { out ->
                    if (vaultCrypto.isVaultFile(file)) vaultCrypto.decryptTo(file, out) else file.inputStream().use { it.copyTo(out) }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Restore failed for $id", e)
                null
            } ?: continue
            val newId = ContentUris.parseId(newUri)
            entityMutex.withLock {
                dao.move(id, entity.copy(
                    photoId = newId, isSecure = false, securePath = null, originalUri = null,
                    displayName = null, dateTaken = null, width = null, height = null, mimeType = null,
                    bucketName = null, originalRelativePath = null
                ))
            }
            file.delete()
            mediaFiles.forgetAiCache(Uri.fromFile(file))
            restored++
        }
        restored
    }

    /** Restores the whole vault (used when the feature is turned off). */
    suspend fun restoreAll(): Int = restorePhotos(dao.getSecureEntities().map { it.photoId })

    suspend fun hasVaultPhotos(): Boolean = dao.getSecureEntities().isNotEmpty()

    /** Older versions stored vault photos unencrypted. Encrypt them in place on first launch. */
    private suspend fun migratePlaintextVault() {
        for (entity in dao.getSecureEntities()) {
            val path = entity.securePath ?: continue
            val file = File(path)
            if (!file.exists() || vaultCrypto.isVaultFile(file)) continue
            val dest = File(secureDir, sanitizeFileName(file.name) + VaultCrypto.EXTENSION)
            try {
                val written = file.inputStream().use { vaultCrypto.encrypt(it, dest) }
                if (written != file.length()) throw java.io.IOException("Size mismatch")
                mutateEntity(entity.photoId) { it.copy(securePath = dest.absolutePath) }
                file.delete()
            } catch (e: Exception) {
                Log.e(TAG, "Vault migration failed for ${entity.photoId}", e)
                dest.delete()
            }
        }
    }

    // ── Albums ──────────────────────────────────────────────────────────────────

    private suspend fun albumPathFor(albumName: String): String {
        val existing = getPhotosOnce().firstOrNull { !it.isSecure && it.bucketName == albumName && it.relativePath != null }
        return existing?.relativePath ?: "Pictures/${sanitizeAlbumName(albumName)}/"
    }

    /** Moves photos into an album folder (existing album's folder, or Pictures/<name> for a new one). */
    suspend fun moveToAlbum(ids: Collection<Long>, albumName: String): Int = withContext(Dispatchers.IO) {
        val target = albumPathFor(albumName)
        val photos = ids.mapNotNull { getPhoto(it) }.filter { !it.isSecure && it.id >= 0 && it.relativePath != target }
        if (photos.isEmpty()) return@withContext 0
        if (!requestWriteAccess(photos.map { it.uri })) return@withContext 0
        photos.count { movePhoto(it, target) }
    }

    @Suppress("DEPRECATION")
    private suspend fun movePhoto(photo: Photo, relativePath: String): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return updateWithConsent(photo.uri, ContentValues().apply { put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath) })
        }
        // Android 9 and below: move the file and point the existing row at it, keeping its id.
        val oldPath = resolver.query(photo.uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: return false
        val dir = File(Environment.getExternalStorageDirectory(), relativePath).apply { mkdirs() }
        val dest = uniqueFile(dir, File(oldPath).name)
        if (!File(oldPath).renameTo(dest)) return false
        return try {
            resolver.update(photo.uri, ContentValues().apply { put(MediaStore.MediaColumns.DATA, dest.absolutePath) }, null, null) > 0
        } catch (e: Exception) {
            File(dest.absolutePath).renameTo(File(oldPath))
            false
        }
    }

    /** Copies photos into an album as new files. Returns how many were copied. */
    suspend fun copyToAlbum(ids: Collection<Long>, albumName: String): Int = withContext(Dispatchers.IO) {
        val target = albumPathFor(albumName)
        ids.mapNotNull { getPhoto(it) }.count { photo ->
            try {
                insertMedia(photo.displayName.ifBlank { "photo.jpg" }, photo.mimeType.ifBlank { "image/jpeg" }, target, photo.dateTaken) { out ->
                    (mediaFiles.openInputStream(photo.uri) ?: throw java.io.IOException("Cannot read")).use { it.copyTo(out) }
                } != null
            } catch (e: Exception) {
                Log.e(TAG, "Copy failed for ${photo.id}", e)
                false
            }
        }
    }

    /** Renames an album folder, keeping its parent (e.g. DCIM/Old → DCIM/New). */
    suspend fun renameCollection(oldName: String, newName: String): Int = withContext(Dispatchers.IO) {
        val safe = sanitizeAlbumName(newName)
        val photos = getPhotosOnce().filter { !it.isSecure && it.bucketName == oldName && it.relativePath != null }
        if (photos.isEmpty() || !requestWriteAccess(photos.map { it.uri })) return@withContext 0
        photos.count { photo ->
            val parent = photo.relativePath!!.trimEnd('/').substringBeforeLast('/', "")
            val target = (if (parent.isEmpty()) safe else "$parent/$safe") + "/"
            movePhoto(photo, target)
        }
    }

    // ── Writing new media ───────────────────────────────────────────────────────

    /** Saves a camera capture (written to the private camera cache) into Pictures/PhotoLens. */
    suspend fun importCameraCapture(file: File): Uri? = withContext(Dispatchers.IO) {
        try {
            if (!file.exists() || file.length() == 0L) return@withContext null
            insertMedia("PhotoLens_${System.currentTimeMillis()}.jpg", "image/jpeg", DEFAULT_ALBUM_PATH, System.currentTimeMillis()) { out ->
                file.inputStream().use { it.copyTo(out) }
            }
        } finally {
            file.delete()
        }
    }

    /**
     * Creates a new MediaStore item and fills it via [write]. On Android 10+ the item stays pending
     * (hidden) until fully written; on 9 and below the file is written to public storage and scanned.
     */
    @Suppress("DEPRECATION")
    private suspend fun insertMedia(
        displayName: String,
        mimeType: String,
        relativePath: String,
        dateTaken: Long?,
        write: (java.io.OutputStream) -> Unit
    ): Uri? {
        val isVideo = mimeType.startsWith("video/")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
                if (dateTaken != null && dateTaken > 0) put(MediaStore.MediaColumns.DATE_TAKEN, dateTaken)
            }
            val uri = resolver.insert(insertCollection(isVideo), values) ?: return null
            try {
                (resolver.openOutputStream(uri) ?: throw java.io.IOException("Cannot write $uri")).use(write)
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                return uri
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
        }
        val dir = File(Environment.getExternalStorageDirectory(), relativePath).apply { mkdirs() }
        val file = uniqueFile(dir, sanitizeFileName(displayName, "photo.jpg"))
        try {
            file.outputStream().use(write)
        } catch (e: Exception) {
            file.delete()
            throw e
        }
        return suspendCancellableCoroutine { cont ->
            MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(mimeType)) { _, uri ->
                if (cont.isActive) cont.resume(uri)
            }
        }
    }

    private fun uniqueFile(dir: File, name: String): File {
        var file = File(dir, name)
        var n = 1
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
        while (file.exists()) file = File(dir, "$base ($n)$ext").also { n++ }
        return file
    }

    // ── Sharing ─────────────────────────────────────────────────────────────────

    /** Produces shareable content:// URIs, applying the user's privacy settings. */
    suspend fun prepareShare(photos: List<Photo>, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): List<Uri> =
        mediaFiles.prepareShareUris(photos.map { it.uri }, settingsDataStore.settings.first(), onProgress = onProgress, mimeTypes = photos.map { it.mimeType.ifBlank { null } })

    companion object {
        private const val TAG = "PhotoRepository"
        const val SHARED_BUCKET = "Shared Photos"
        private const val DEFAULT_ALBUM_PATH = "Pictures/PhotoLens/"
        private const val MAX_TRANSIENT = 100
        private const val STREAM_EMIT_INTERVAL_MS = 80L
        private const val SQL_CHUNK = 500
        private const val VISIBLE_SETTLE_MS = 300L
        private const val DESCRIBE_PROMPT = "Describe this photo."
        private const val OCR_PROMPT =
            "Detect and return all text visible in this image (OCR). Preserve the original layout as much as possible. " +
                "If no text is found, reply exactly: No text detected"

        /** Pulls a clean category list out of the classifier's JSON. */
        internal fun parseCategories(json: String): List<String> = try {
            val arr = JSONObject(json).optJSONArray("categories")
            (0 until (arr?.length() ?: 0)).mapNotNull { i ->
                arr!!.optString(i).replace(",", " ").trim().takeIf { it.isNotEmpty() }
            }.distinct().ifEmpty { listOf("Other") }
        } catch (_: Exception) {
            listOf("Other")
        }

        /** Groups photos into albums by folder name, keeping vault photos in their own albums. */
        fun buildAlbums(photos: List<Photo>): List<Album> =
            photos.groupBy { it.bucketName.ifBlank { "Other" } to it.isSecure }
                .map { (key, list) ->
                    Album(
                        id = (key.first + key.second).hashCode().toLong(),
                        name = key.first,
                        coverUri = list.firstOrNull()?.uri,
                        photoCount = list.size,
                        isSecure = key.second
                    )
                }
                .sortedWith(compareBy({ it.isSecure }, { it.name.lowercase() }))
    }
}

/** Passes the first value straight through and debounces the rest (bursts of MediaStore notifications). */
@OptIn(FlowPreview::class)
private fun <T> Flow<T>.debounceAfterFirst(millis: Long): Flow<T> = flow {
    var first = true
    emitAll(debounce { if (first) { first = false; 0L } else millis })
}
