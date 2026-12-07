package com.photolens.ui.screens.list

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.photolens.data.local.SettingsDataStore
import com.photolens.data.local.VaultSession
import com.photolens.data.model.AppSettings
import com.photolens.data.model.Photo
import com.photolens.data.model.ViewMode
import com.photolens.data.repository.PhotoRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ListUiState(
    val title: String = "",
    val photos: List<Photo> = emptyList(),
    val isSecure: Boolean = false,
    val locked: Boolean = false,
    val isLoading: Boolean = true
)

/** Photos of one album, smart collection, vault album, or the "Shared Photos" set. */
@HiltViewModel
class ListViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val photoRepository: PhotoRepository,
    private val settingsDataStore: SettingsDataStore,
    vaultSession: VaultSession
) : ViewModel() {
    private val name: String = savedStateHandle.get<String>("collectionName").orEmpty()
    private val secure: Boolean = savedStateHandle.get<Boolean>("secure") ?: false

    val settings: StateFlow<AppSettings> = settingsDataStore.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    private val source: Flow<List<Photo>> =
        if (name == PhotoRepository.SHARED_BUCKET && !secure) photoRepository.getTransientPhotos()
        else photoRepository.getPhotos().map { photos ->
            photos.filter {
                if (secure) it.isSecure && it.bucketName == name
                else !it.isSecure && (it.bucketName == name || name in it.categories)
            }
        }.flowOn(Dispatchers.Default) // filtering a large library stays off the main thread

    val uiState: StateFlow<ListUiState> = combine(source, vaultSession.unlocked) { photos, unlocked ->
        val locked = secure && !unlocked
        ListUiState(title = name, photos = if (locked) emptyList() else photos, isSecure = secure, locked = locked, isLoading = false)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ListUiState(title = name, isSecure = secure, locked = secure))

    private val galleryKey = "list:$name:$secure"

    fun onVisiblePhotosChanged(ids: List<Long>) = photoRepository.setVisiblePhotos(galleryKey, ids)

    fun onGalleryActiveChanged(active: Boolean) = photoRepository.setGalleryActive(galleryKey, active)

    fun toggleViewMode() {
        viewModelScope.launch {
            settingsDataStore.updateSettings { it.copy(viewMode = if (it.viewMode == ViewMode.GRID) ViewMode.LIST else ViewMode.GRID) }
        }
    }
}
