package com.photolens.ui.screens.ask

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.photolens.data.local.LiteRtLmManager
import com.photolens.data.local.SettingsDataStore
import com.photolens.data.repository.PhotoRepository
import com.photolens.util.SoundManager
import com.photolens.util.VoiceToTextParser
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import javax.inject.Inject

data class Message(
    val content: String,
    val isUser: Boolean,
    val isStreaming: Boolean = false,
    val thoughts: String? = null
)

data class AskUiState(
    val photoUris: List<Uri> = emptyList(),
    val messages: List<Message> = emptyList(),
    val isSending: Boolean = false,
    val isListening: Boolean = false,
    val isSessionReady: Boolean = false,
    val currentInput: String = ""
)

@HiltViewModel
class AskViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val photoRepository: PhotoRepository,
    private val liteRtLmManager: LiteRtLmManager,
    private val voiceToTextParser: VoiceToTextParser,
    private val soundManager: SoundManager,
    private val settingsDataStore: SettingsDataStore,
    val ttsManager: com.photolens.util.TtsManager
) : ViewModel() {

    private val encodedUri: String? = savedStateHandle.get<String>("uri")
    private val _uiState = MutableStateFlow(AskUiState())
    val uiState: StateFlow<AskUiState> = _uiState.asStateFlow()

    val settings: StateFlow<com.photolens.data.model.AppSettings> = settingsDataStore.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.photolens.data.model.AppSettings())

    private var currentJob: Job? = null

    init {
        encodedUri?.let {
            val decodedUri = URLDecoder.decode(it, StandardCharsets.UTF_8.toString())
            _uiState.update { state -> state.copy(photoUris = listOf(Uri.parse(decodedUri))) }
        }

        viewModelScope.launch {
            val s = settings.filter { it.currentModelId.isNotBlank() }.first()
            // prepareChatSession now closes the description session and opens a chat session —
            // exactly one Conversation alive at all times.
            val success = liteRtLmManager.prepareChatSession(s)
            _uiState.update { it.copy(isSessionReady = success) }
        }

        viewModelScope.launch {
            voiceToTextParser.state.collect { state ->
                _uiState.update { it.copy(isListening = state.isSpeaking) }
                if (state.spokenText.isNotEmpty()) onInputChange(state.spokenText)
            }
        }
    }

    fun startListening() { voiceToTextParser.startListening() }
    fun stopListening() { voiceToTextParser.stopListening() }
    fun destroyVoiceParser() { voiceToTextParser.destroy() }

    fun onInputChange(input: String) { _uiState.update { it.copy(currentInput = input) } }
    fun clearInput() { _uiState.update { it.copy(currentInput = "") } }
    fun addPhoto(uri: Uri) { _uiState.update { it.copy(photoUris = it.photoUris + uri) } }
    fun removePhoto(uri: Uri) { _uiState.update { it.copy(photoUris = it.photoUris - uri) } }

    fun sendMessage() {
        val prompt = _uiState.value.currentInput.trim()
        val photoUris = _uiState.value.photoUris
        if (prompt.isEmpty() || _uiState.value.isSending || !_uiState.value.isSessionReady) return

        currentJob = viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    messages = state.messages + Message(prompt, isUser = true),
                    currentInput = "",
                    isSending = true
                )
            }
            _uiState.update { state ->
                state.copy(messages = state.messages + Message("", isUser = false, isStreaming = true))
            }

            if (photoUris.isEmpty()) {
                _uiState.update { state ->
                    val msgs = state.messages.dropLast(1) +
                            Message("Error: No photos selected for chat.", isUser = false)
                    state.copy(messages = msgs, isSending = false)
                }
                return@launch
            }

            val primaryUri = photoUris.first()
            val photoId = primaryUri.toString().hashCode().toLong()
            val effectivePrompt = if (photoUris.size > 1) "[${photoUris.size} photos] $prompt" else prompt

            var fullResponse = ""
            var currentThoughts: String? = null

            photoRepository.askQuestionWithThoughts(photoId, primaryUri, effectivePrompt)
                .catch { e ->
                    _uiState.update { state ->
                        val msgs = state.messages.dropLast(1) +
                                Message("Error: ${e.localizedMessage}", isUser = false)
                        state.copy(messages = msgs, isSending = false)
                    }
                }
                .collect { res ->
                    if (res.isDone) return@collect
                    fullResponse += res.text
                    currentThoughts = res.thoughts
                    _uiState.update { state ->
                        val msgs = state.messages.toMutableList()
                        if (msgs.isNotEmpty()) msgs[msgs.lastIndex] =
                            Message(fullResponse, isUser = false, isStreaming = true, thoughts = currentThoughts)
                        state.copy(messages = msgs)
                    }
                }

            _uiState.update { state ->
                val msgs = state.messages.toMutableList()
                if (msgs.isNotEmpty()) msgs[msgs.lastIndex] =
                    Message(fullResponse, isUser = false, isStreaming = false, thoughts = currentThoughts)
                state.copy(messages = msgs, isSending = false)
            }
            soundManager.playSound("reply")
        }
    }

    fun playPageSound() { soundManager.playSound("page") }

    fun stopResponse() {
        currentJob?.cancel()
        _uiState.update { state ->
            val msgs = state.messages.toMutableList()
            if (msgs.isNotEmpty() && msgs.last().isStreaming)
                msgs[msgs.lastIndex] = msgs.last().copy(isStreaming = false)
            state.copy(messages = msgs, isSending = false)
        }
    }

    fun clearMessages() {
        stopResponse()
        _uiState.update { it.copy(messages = emptyList()) }
    }

    fun regenerateMessage(index: Int) {
        if (index <= 0 || _uiState.value.isSending || !_uiState.value.isSessionReady) return
        val userMessage = _uiState.value.messages[index - 1]
        if (!userMessage.isUser) return
        val photoUris = _uiState.value.photoUris
        if (photoUris.isEmpty()) return
        val primaryUri = photoUris.first()
        val prompt = userMessage.content

        currentJob = viewModelScope.launch {
            _uiState.update { state ->
                val newMsgs = state.messages.take(index).toMutableList()
                newMsgs.add(Message("", isUser = false, isStreaming = true))
                state.copy(messages = newMsgs, isSending = true)
            }

            var fullResponse = ""
            var currentThoughts: String? = null
            val photoId = primaryUri.toString().hashCode().toLong()

            photoRepository.askQuestionWithThoughts(photoId, primaryUri, prompt)
                .catch { e ->
                    _uiState.update { state ->
                        val msgs = state.messages.dropLast(1) +
                                Message("Error: ${e.localizedMessage}", isUser = false)
                        state.copy(messages = msgs, isSending = false)
                    }
                }
                .collect { res ->
                    if (res.isDone) return@collect
                    fullResponse += res.text
                    currentThoughts = res.thoughts
                    _uiState.update { state ->
                        val msgs = state.messages.toMutableList()
                        if (msgs.isNotEmpty()) msgs[msgs.lastIndex] =
                            Message(fullResponse, isUser = false, isStreaming = true, thoughts = currentThoughts)
                        state.copy(messages = msgs)
                    }
                }

            _uiState.update { state ->
                val msgs = state.messages.toMutableList()
                if (msgs.isNotEmpty()) msgs[msgs.lastIndex] =
                    Message(fullResponse, isUser = false, isStreaming = false, thoughts = currentThoughts)
                state.copy(messages = msgs, isSending = false)
            }
            soundManager.playSound("reply")
        }
    }

    fun exportChat(): String = _uiState.value.messages.joinToString("\n\n") { msg ->
        val role = if (msg.isUser) "User" else "Assistant"
        "[$role]: ${msg.content}"
    }

    override fun onCleared() {
        super.onCleared()
        voiceToTextParser.destroy()

        // endChatSession is suspend — must run in a coroutine.
        // NonCancellable ensures it completes even though the ViewModel scope
        // is being torn down at this point.
        viewModelScope.launch {
            withContext(NonCancellable) {
                // Closes the CHAT session and re-opens a DESCRIPTION session so
                // background photo generation can resume immediately.
                liteRtLmManager.endChatSession()
            }
        }
    }
}
