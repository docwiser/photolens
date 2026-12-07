package com.photolens.ui.screens.home

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.photolens.data.local.MediaFiles
import com.photolens.data.local.SettingsDataStore
import com.photolens.data.local.VaultSession
import com.photolens.data.model.*
import com.photolens.data.repository.PhotoRepository
import com.photolens.util.SoundManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class HomeUiState(
    val photos: List<Photo> = emptyList(),
    val filteredPhotos: List<Photo> = emptyList(),
    val albums: List<Album> = emptyList(),
    val smartCollections: List<Album> = emptyList(),
    val searchQuery: String = "",
    val viewMode: ViewMode = ViewMode.GRID,
    val gridColumns: Int = 3,
    val showDescriptionInGallery: Boolean = true,
    val isLoading: Boolean = true,
    val selectedTab: Int = 0,
    val isSelectionMode: Boolean = false,
    val selectedPhotoIds: Set<Long> = emptySet(),
    val isOcrLoading: Boolean = false,
    val ocrText: String? = null,
    val ocrPhoto: Photo? = null,
    /** Label of a long-running batch operation (securing, moving…), or null when idle. */
    val busyLabel: String? = null,
    /** 0..1 for work with a known size; null shows an indeterminate bar. */
    val busyProgress: Float? = null,
    val hasAnyDescriptions: Boolean = false
)

/** One-off things the screen should do. */
sealed interface HomeEvent {
    data class Message(val text: String) : HomeEvent
    data class Share(val uris: List<Uri>) : HomeEvent
    data class OpenPhoto(val id: Long) : HomeEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val photoRepository: PhotoRepository,
    private val settingsDataStore: SettingsDataStore,
    private val soundManager: SoundManager,
    private val mediaFiles: MediaFiles,
    vaultSession: VaultSession
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val _events = Channel<HomeEvent>(Channel.BUFFERED)
    val events: Flow<HomeEvent> = _events.receiveAsFlow()

    val settings: StateFlow<AppSettings> = settingsDataStore.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val vaultUnlocked: StateFlow<Boolean> = vaultSession.unlocked

    val onboardingCompleted: StateFlow<Boolean?> = settingsDataStore.onboardingCompleted
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun markOnboardingCompleted() {
        viewModelScope.launch { settingsDataStore.markOnboardingCompleted() }
    }

    init {
        viewModelScope.launch {
            val initialTab = when (settingsDataStore.settings.first().startupScreen) {
                StartupScreen.GALLERY -> 0
                StartupScreen.COLLECTIONS -> 1
                StartupScreen.FAVORITES -> 2
            }
            _uiState.update { it.copy(selectedTab = initialTab) }
        }
        // Filtering, album grouping and smart collections run on a background thread. mapLatest drops a
        // rebuild that's overtaken by newer data, so bulk changes never pile up work on the UI thread.
        viewModelScope.launch {
            combine(
                photoRepository.getPhotos(),
                settingsDataStore.settings,
                _uiState.map { it.selectedTab to it.searchQuery }.distinctUntilChanged()
            ) { photos, s, (tab, query) -> Triple(photos, s, tab to query) }
                .mapLatest { (photos, s, tq) -> buildLists(photos, s, tq.first, tq.second) }
                .flowOn(Dispatchers.Default)
                .collect { lists ->
                    _uiState.update {
                        it.copy(
                            photos = lists.photos,
                            viewMode = lists.settings.viewMode,
                            gridColumns = lists.settings.gridColumns,
                            showDescriptionInGallery = lists.settings.showDescriptionInGallery,
                            isLoading = false,
                            hasAnyDescriptions = lists.hasAnyDescriptions,
                            filteredPhotos = lists.filtered,
                            albums = lists.albums,
                            smartCollections = lists.smart
                        )
                    }
                }
        }
    }

    private class Lists(
        val photos: List<Photo>, val settings: AppSettings, val filtered: List<Photo>,
        val albums: List<Album>, val smart: List<Album>, val hasAnyDescriptions: Boolean
    )

    /**
     * Builds the visible lists. Vault photos never appear in the gallery, favorites, search or smart
     * collections; they're only reachable through their (locked) vault album. Runs off the main thread.
     */
    private fun buildLists(photos: List<Photo>, s: AppSettings, tab: Int, query: String): Lists {
        val publicPhotos = photos.filter { !it.isSecure }
        val tabPhotos = if (tab == 2) publicPhotos.filter { it.isFavorite } else publicPhotos
        val filtered = filterPhotosBySearch(tabPhotos, query)

        val albums = PhotoRepository.buildAlbums(photos).filter { album ->
            val matches = query.isBlank() || album.name.contains(query, ignoreCase = true)
            when {
                !album.isSecure -> matches
                !s.enableSecureCollections -> false
                s.showSecureCollectionsInList -> matches
                else -> query.isNotBlank() && album.name.equals(query.trim(), ignoreCase = true)
            }
        }

        // One pass over the photos instead of one pass per category.
        val byCategory = LinkedHashMap<String, MutableList<Photo>>()
        publicPhotos.forEach { p -> p.categories.forEach { c -> byCategory.getOrPut(c) { mutableListOf() }.add(p) } }
        val smart = byCategory.entries.sortedBy { it.key }.map { (category, inCategory) ->
            Album(id = category.hashCode().toLong(), name = category, coverUri = inCategory.firstOrNull()?.uri, photoCount = inCategory.size)
        }.filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }

        return Lists(photos, s, filtered, albums, smart, photos.any { it.descriptionState == DescriptionState.GENERATED })
    }

    fun onSearch(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun onVisiblePhotosChanged(ids: List<Long>) = photoRepository.setVisiblePhotos(GALLERY_KEY, ids)

    fun onGalleryActiveChanged(active: Boolean) = photoRepository.setGalleryActive(GALLERY_KEY, active)

    fun requestManualGeneration(photoId: Long) {
        viewModelScope.launch { photoRepository.generateDescription(photoId) }
    }

    /** Kept for the "Refresh" button; collections are rebuilt automatically as data changes. */
    fun loadSmartCollections() = Unit

    fun setTab(tab: Int) {
        _uiState.update { it.copy(selectedTab = tab, searchQuery = "", isSelectionMode = false, selectedPhotoIds = emptySet()) }
    }

    fun togglePhotoSelection(photoId: Long) {
        _uiState.update { state ->
            val selection = if (photoId in state.selectedPhotoIds) state.selectedPhotoIds - photoId else state.selectedPhotoIds + photoId
            state.copy(selectedPhotoIds = selection, isSelectionMode = selection.isNotEmpty())
        }
    }

    fun clearSelection() = _uiState.update { it.copy(isSelectionMode = false, selectedPhotoIds = emptySet()) }

    private fun selectedPhotos(): List<Photo> = _uiState.value.let { s -> s.photos.filter { it.id in s.selectedPhotoIds } }

    private fun message(text: String) { _events.trySend(HomeEvent.Message(text)) }

    private fun plural(n: Int, word: String = "photo") = "$n $word${if (n == 1) "" else "s"}"

    // ── Bulk actions ──────────────────────────────────────────────────────────

    fun bulkFavorite(favorite: Boolean) {
        val ids = _uiState.value.selectedPhotoIds
        viewModelScope.launch {
            photoRepository.setFavorite(ids, favorite)
            soundManager.performHapticFeedback()
            clearSelection()
        }
    }

    fun bulkGenerateDescriptions() {
        val ids = _uiState.value.selectedPhotoIds
        viewModelScope.launch {
            photoRepository.generateDescriptions(ids.toList())
            message("Queued ${plural(ids.size)} for description")
            clearSelection()
        }
    }

    fun bulkDelete() = deletePhotos(_uiState.value.selectedPhotoIds.toList())

    fun deletePhoto(id: Long) = deletePhotos(listOf(id))

    private fun deletePhotos(ids: List<Long>) {
        if (ids.isEmpty()) return
        runBusy("Deleting ${plural(ids.size)}…") {
            val deleted = photoRepository.deletePhotos(ids)
            if (deleted > 0) {
                soundManager.playSound("delete")
                soundManager.performHapticFeedback()
                message("Deleted ${plural(deleted)}")
            } else {
                message("Nothing was deleted")
            }
            clearSelection()
        }
    }

    fun bulkAddToCollection(collectionName: String, copy: Boolean) {
        val ids = _uiState.value.selectedPhotoIds
        clearSelection()
        runBusy(if (copy) "Copying to $collectionName…" else "Moving to $collectionName…") {
            val n = if (copy) photoRepository.copyToAlbum(ids, collectionName) else photoRepository.moveToAlbum(ids, collectionName)
            message(if (copy) "Copied ${plural(n)} to $collectionName" else "Moved ${plural(n)} to $collectionName")
        }
    }

    fun bulkShare() = sharePhotos(selectedPhotos()).also { clearSelection() }

    fun sharePhoto(photo: Photo) = sharePhotos(listOf(photo))

    private fun sharePhotos(photos: List<Photo>) {
        if (photos.isEmpty()) return
        runBusy("Preparing ${plural(photos.size)} to share…") {
            val uris = photoRepository.prepareShare(photos) { done, total ->
                if (total > 1) _uiState.update { it.copy(busyProgress = done.toFloat() / total) }
            }
            if (uris.isEmpty()) message("Couldn't prepare the photos for sharing") else _events.send(HomeEvent.Share(uris))
        }
    }

    fun bulkRecognizeText() {
        val photo = selectedPhotos().firstOrNull() ?: return
        clearSelection()
        recognizeText(photo)
    }

    fun toggleViewMode() {
        viewModelScope.launch {
            settingsDataStore.updateSettings { it.copy(viewMode = if (it.viewMode == ViewMode.GRID) ViewMode.LIST else ViewMode.GRID) }
        }
    }

    private fun filterPhotosBySearch(photos: List<Photo>, query: String): List<Photo> {
        if (query.isBlank()) return photos
        val q = query.trim().lowercase()
        return photos.filter {
            it.displayName.lowercase().contains(q) ||
                it.description?.lowercase()?.contains(q) == true ||
                it.ocrText?.lowercase()?.contains(q) == true ||
                it.categories.any { cat -> cat.lowercase().contains(q) } ||
                it.bucketName.lowercase().contains(q)
        }
    }

    fun recognizeText(photo: Photo) {
        viewModelScope.launch {
            _uiState.update { it.copy(isOcrLoading = true, ocrText = null, ocrPhoto = photo) }
            photoRepository.recognizeText(photo.id)
                .catch { e -> _uiState.update { it.copy(ocrText = "Error: ${e.localizedMessage ?: "text recognition failed"}") } }
                .collect { text -> _uiState.update { it.copy(ocrText = text) } }
            _uiState.update { it.copy(isOcrLoading = false) }
        }
    }

    fun clearOcr() = _uiState.update { it.copy(ocrText = null, isOcrLoading = false, ocrPhoto = null) }

    fun updateSort(option: SortOption) {
        viewModelScope.launch { settingsDataStore.updateSettings { it.copy(sortOption = option) } }
    }

    /** Applies a filter change atomically on top of the latest stored settings. */
    fun updateFilters(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { settingsDataStore.updateSettings(transform) }
    }

    // ── Collection actions ────────────────────────────────────────────────────

    private fun photosOf(album: Album): List<Photo> = _uiState.value.photos.filter {
        if (album.isSecure) it.isSecure && it.bucketName == album.name
        else !it.isSecure && (it.bucketName == album.name || album.name in it.categories)
    }

    fun shareCollection(album: Album) = sharePhotos(photosOf(album))

    fun renameCollection(album: Album, newName: String) {
        runBusy("Renaming ${album.name}…") {
            val n = photoRepository.renameCollection(album.name, newName.trim())
            message(if (n > 0) "Renamed to ${newName.trim()}" else "Couldn't rename ${album.name}")
        }
    }

    fun copyCollectionTo(album: Album, targetAlbumName: String) {
        val ids = photosOf(album).map { it.id }
        runBusy("Copying to $targetAlbumName…") {
            message("Copied ${plural(photoRepository.copyToAlbum(ids, targetAlbumName))} to $targetAlbumName")
        }
    }

    fun toggleCollectionSecurity(album: Album, secure: Boolean) {
        val ids = photosOf(album).map { it.id }
        if (ids.isEmpty()) return
        runBusy(if (secure) "Moving ${album.name} to the vault…" else "Restoring ${album.name}…") {
            val n = if (secure) photoRepository.securePhotos(ids) else photoRepository.restorePhotos(ids)
            message(if (secure) "Moved ${plural(n)} to the vault" else "Restored ${plural(n)} to the gallery")
        }
    }

    fun bulkSecure() {
        val ids = _uiState.value.selectedPhotoIds
        clearSelection()
        runBusy("Moving to the vault…") { message("Moved ${plural(photoRepository.securePhotos(ids))} to the vault") }
    }

    /** Saves a camera capture to the gallery and opens it. */
    fun onCameraCaptured(file: File) {
        viewModelScope.launch {
            val uri = photoRepository.importCameraCapture(file)
            if (uri == null) { message("Couldn't save the photo"); return@launch }
            val id = android.content.ContentUris.parseId(uri)
            _events.send(HomeEvent.OpenPhoto(id))
        }
    }

    /** Opens a photo picked from another app (photo picker / file manager) without adding it to the gallery. */
    fun onPhotoPicked(uri: Uri) {
        viewModelScope.launch {
            val local = mediaFiles.copyIncoming(uri)
            if (local == null) { message("Couldn't open that file"); return@launch }
            val photo = photoRepository.addTransientPhoto(local)
            _events.send(HomeEvent.OpenPhoto(photo.id))
        }
    }

    /**
     * Runs a bulk action and shows the progress sheet if it takes longer than [BUSY_SHOW_DELAY_MS],
     * so quick actions don't flash a sheet. The work itself runs off the main thread in the repository.
     */
    private fun runBusy(label: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            val show = launch { delay(BUSY_SHOW_DELAY_MS); _uiState.update { it.copy(busyLabel = label) } }
            try {
                block()
            } finally {
                show.cancel()
                _uiState.update { it.copy(busyLabel = null, busyProgress = null) }
            }
        }
    }
}

private const val GALLERY_KEY = "home"
private const val BUSY_SHOW_DELAY_MS = 250L
