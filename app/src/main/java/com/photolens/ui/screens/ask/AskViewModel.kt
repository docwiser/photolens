package com.photolens.ui.screens.ask

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.photolens.data.repository.PhotoRepository
import com.photolens.util.VoiceToTextParser
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import javax.inject.Inject

data class Message(
    val content: String,
    val isUser: Boolean,
    val isStreaming: Boolean = false
)

data class AskUiState(
    val photoUri: Uri? = null,
    val messages: List<Message> = emptyList(),
    val isSending: Boolean = false,
    val isListening: Boolean = false,
    val currentInput: String = ""
)

@HiltViewModel
class AskViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val photoRepository: PhotoRepository,
    private val voiceToTextParser: VoiceToTextParser
) : ViewModel() {

    private val encodedUri: String? = savedStateHandle.get<String>("uri")
    private val _uiState = MutableStateFlow(AskUiState())
    val uiState: StateFlow<AskUiState> = _uiState.asStateFlow()

    private var currentJob: Job? = null

    init {
        encodedUri?.let {
            val decodedUri = URLDecoder.decode(it, StandardCharsets.UTF_8.toString())
            _uiState.update { state -> state.copy(photoUri = Uri.parse(decodedUri)) }
        }

        // Observe voice to text state
        viewModelScope.launch {
            voiceToTextParser.state.collect { state ->
                _uiState.update { it.copy(isListening = state.isSpeaking) }
                if (state.spokenText.isNotEmpty()) {
                    onInputChange(state.spokenText)
                }
            }
        }
    }

    fun startListening() {
        voiceToTextParser.startListening()
    }

    fun stopListening() {
        voiceToTextParser.stopListening()
    }

    fun onInputChange(input: String) {
        _uiState.update { it.copy(currentInput = input) }
    }

    fun clearInput() {
        _uiState.update { it.copy(currentInput = "") }
    }

    fun sendMessage() {
        val prompt = _uiState.value.currentInput.trim()
        val photoUri = _uiState.value.photoUri ?: return
        if (prompt.isEmpty() || _uiState.value.isSending) return

        currentJob = viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    messages = state.messages + Message(prompt, isUser = true),
                    currentInput = "",
                    isSending = true
                )
            }

            // Add placeholder for assistant response
            _uiState.update { state ->
                state.copy(
                    messages = state.messages + Message("", isUser = false, isStreaming = true)
                )
            }

            var fullResponse = ""
            
            // Handle HEIC/HEIF conversion for Ask screen
            val isHeic = photoUri.lastPathSegment?.lowercase()?.let { 
                it.endsWith(".heic") || it.endsWith(".heif") 
            } ?: false
            
            val processedUri = if (isHeic) {
                photoRepository.convertToJpeg(photoUri, photoUri.toString().hashCode().toLong()) ?: photoUri
            } else {
                photoUri
            }

            photoRepository.askQuestion(processedUri, prompt)
                .catch { e ->
                    _uiState.update { state ->
                        val updatedMessages = state.messages.dropLast(1) + 
                            Message("Error: ${e.localizedMessage}", isUser = false, isStreaming = false)
                        state.copy(messages = updatedMessages, isSending = false)
                    }
                }
                .collect { chunk ->
                    fullResponse += chunk
                    _uiState.update { state ->
                        val updatedMessages = state.messages.toMutableList()
                        if (updatedMessages.isNotEmpty()) {
                            updatedMessages[updatedMessages.lastIndex] = 
                                Message(fullResponse, isUser = false, isStreaming = true)
                        }
                        state.copy(messages = updatedMessages)
                    }
                }

            _uiState.update { state ->
                val updatedMessages = state.messages.toMutableList()
                if (updatedMessages.isNotEmpty()) {
                    updatedMessages[updatedMessages.lastIndex] = 
                        Message(fullResponse, isUser = false, isStreaming = false)
                }
                state.copy(messages = updatedMessages, isSending = false)
            }
        }
    }

    fun stopResponse() {
        currentJob?.cancel()
        _uiState.update { state ->
            val updatedMessages = state.messages.toMutableList()
            if (updatedMessages.isNotEmpty() && updatedMessages.last().isStreaming) {
                updatedMessages[updatedMessages.lastIndex] = 
                    updatedMessages.last().copy(isStreaming = false)
            }
            state.copy(messages = updatedMessages, isSending = false)
        }
    }

    fun clearMessages() {
        stopResponse()
        _uiState.update { it.copy(messages = emptyList()) }
    }

    fun exportChat(): String {
        return _uiState.value.messages.joinToString("\n\n") { 
            val role = if (it.isUser) "User" else "Assistant"
            "[$role]: ${it.content}"
        }
    }
}
