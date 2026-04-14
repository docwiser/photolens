package com.photolens.ui.screens.photo

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.photolens.data.model.*
import com.photolens.data.repository.PhotoRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PhotoUiState(
    val photo: Photo? = null,
    val isLoading: Boolean = true,
    val showDetails: Boolean = false,
    val rotation: Float = 0f,
    val isOcrLoading: Boolean = false,
    val ocrText: String? = null,
    val similarPhotos: List<Photo> = emptyList()
)

@HiltViewModel
class PhotoViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val photoRepository: PhotoRepository
) : ViewModel() {

    private val photoId: Long = savedStateHandle.get<Long>("photoId") ?: -1L
    private val uriStr: String? = savedStateHandle.get<String>("uri")

    private val _uiState = MutableStateFlow(PhotoUiState())
    val uiState: StateFlow<PhotoUiState> = _uiState.asStateFlow()

    init {
        loadPhoto()
        observePhoto()
    }

    private fun loadPhoto() {
        viewModelScope.launch {
            val photo = when {
                photoId != -1L -> photoRepository.getPhoto(photoId)
                !uriStr.isNullOrBlank() -> photoRepository.getPhotoFromUri(Uri.parse(uriStr))
                else -> null
            }
            _uiState.update { it.copy(photo = photo, isLoading = false) }
            photo?.let { loadSimilarPhotos(it) }
        }
    }

    private fun observePhoto() {
        viewModelScope.launch {
            // Wait for initial photo load to get the stable ID
            _uiState.filter { it.photo != null }.first()
            val idToObserve = _uiState.value.photo?.id ?: return@launch

            photoRepository.observePhoto(idToObserve)
                .collect { updatedPhoto ->
                    if (updatedPhoto != null) {
                        _uiState.update { it.copy(photo = updatedPhoto) }
                        loadSimilarPhotos(updatedPhoto)
                    }
                }
        }
    }

    private fun loadSimilarPhotos(photo: Photo) {
        if (photo.categories.isEmpty()) return
        viewModelScope.launch {
            val allPhotos = photoRepository.getPhotosOnce()
            val similar = allPhotos
                .filter { it.id != photo.id && it.categories.any { cat -> photo.categories.contains(cat) } }
                .take(10)
            _uiState.update { it.copy(similarPhotos = similar) }
        }
    }

    fun generateDescription() {
        val photo = _uiState.value.photo ?: return
        viewModelScope.launch {
            photoRepository.generateDescription(photo)
        }
    }

    fun cancelGeneration() {
        val photo = _uiState.value.photo ?: return
        viewModelScope.launch {
            photoRepository.cancelGeneration(photo.id)
        }
    }

    fun regenerateDescription() {
        val photo = _uiState.value.photo ?: return
        viewModelScope.launch {
            photoRepository.clearDescription(photo.id)
            photoRepository.generateDescription(photo)
        }
    }

    fun toggleFavorite() {
        val photo = _uiState.value.photo ?: return
        viewModelScope.launch {
            photoRepository.toggleFavorite(photo.id, !photo.isFavorite)
        }
    }

    fun rotate() {
        _uiState.update { it.copy(rotation = (it.rotation + 90f) % 360f) }
    }

    fun toggleDetails() {
        _uiState.update { it.copy(showDetails = !it.showDetails) }
    }

    fun deletePhoto(onDeleted: () -> Unit) {
        val photo = _uiState.value.photo ?: return
        viewModelScope.launch {
            photoRepository.deletePhotos(listOf(photo.id))
            onDeleted()
        }
    }

    fun recognizeText() {
        val photo = _uiState.value.photo ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isOcrLoading = true, ocrText = null) }
            var fullText = ""
            photoRepository.askQuestion(photo.id, photo.uri, "Detect and return all text written in this image (OCR). If no text is found, say 'No text detected'.")
                .catch { e ->
                    _uiState.update { it.copy(isOcrLoading = false, ocrText = "Error: ${e.localizedMessage}") }
                }
                .collect { chunk ->
                    fullText += chunk
                    _uiState.update { it.copy(ocrText = fullText) }
                }

            if (fullText.isNotBlank() && !fullText.contains("No text detected")) {
                photoRepository.saveOcrText(photo.id, fullText)
            }
            _uiState.update { it.copy(isOcrLoading = false) }
        }
    }

    fun clearOcr() {
        _uiState.update { it.copy(ocrText = null, isOcrLoading = false) }
    }
}
