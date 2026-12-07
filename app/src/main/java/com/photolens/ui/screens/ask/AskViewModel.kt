package com.photolens.ui.screens.ask

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.photolens.data.local.ChatSessionLostException
import com.photolens.data.local.LiteRtLmManager
import com.photolens.data.local.MediaFiles
import com.photolens.data.local.ModelNotDownloadedException
import com.photolens.data.local.SettingsDataStore
import com.photolens.data.local.VaultSession
import com.photolens.data.model.AppSettings
import com.photolens.data.model.Photo
import com.photolens.data.repository.PhotoRepository
import com.photolens.ui.screens.home.MAX_CHAT_PHOTOS
import com.photolens.util.SoundManager
import com.photolens.util.VoiceToTextParser
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import javax.inject.Inject

data class Message(
    val content: String,
    val isUser: Boolean,
    val isStreaming: Boolean = false,
    val isError: Boolean = false
)

data class AskUiState(
    val photos: List<Photo> = emptyList(),
    val messages: List<Message> = emptyList(),
    val isSending: Boolean = false,
    val isListening: Boolean = false,
    val isSessionReady: Boolean = false,
    /** Set when the chat can't start (e.g. no model downloaded). */
    val setupError: String? = null,
    val needsModel: Boolean = false,
    val voiceError: String? = null,
    val currentInput: String = ""
)

@HiltViewModel
class AskViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val photoRepository: PhotoRepository,
    private val liteRtLmManager: LiteRtLmManager,
    private val mediaFiles: MediaFiles,
    private val voiceToTextParser: VoiceToTextParser,
    private val soundManager: SoundManager,
    private val settingsDataStore: SettingsDataStore,
    private val vaultSession: VaultSession
) : ViewModel() {

    private val initialIds: List<Long> = savedStateHandle.get<String>("ids").orEmpty()
        .split(',').mapNotNull { it.trim().toLongOrNull() }

    private val _uiState = MutableStateFlow(AskUiState())
    val uiState: StateFlow<AskUiState> = _uiState.asStateFlow()

    val settings: StateFlow<AppSettings> = settingsDataStore.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    private var chatToken: Long? = null
    private var currentJob: Job? = null

    init {
        viewModelScope.launch {
            val unlocked = vaultSession.unlocked.value
            val photos = initialIds.take(MAX_CHAT_PHOTOS).mapNotNull { photoRepository.getPhoto(it) }
                .filter { !it.isSecure || unlocked }
            _uiState.update { it.copy(photos = photos) }
        }
        viewModelScope.launch { prepareSession() }
        viewModelScope.launch {
            voiceToTextParser.state.collect { state ->
                _uiState.update { it.copy(isListening = state.isSpeaking, voiceError = state.error) }
                if (state.spokenText.isNotEmpty()) onInputChange(state.spokenText)
            }
        }
    }

    private suspend fun prepareSession(): Boolean = try {
        val token = liteRtLmManager.prepareChatSession(settingsDataStore.settings.first())
        chatToken = token
        _uiState.update { it.copy(isSessionReady = true, setupError = null, needsModel = false) }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: ModelNotDownloadedException) {
        _uiState.update { it.copy(isSessionReady = false, setupError = e.message, needsModel = true) }
        false
    } catch (e: Exception) {
        _uiState.update { it.copy(isSessionReady = false, setupError = "The AI model couldn't start: ${e.localizedMessage ?: e.javaClass.simpleName}") }
        false
    }

    fun retrySetup() {
        _uiState.update { it.copy(setupError = null) }
        viewModelScope.launch { prepareSession() }
    }

    fun startListening() {
        val lang = settings.value.responseLanguage
        val device = Locale.getDefault()
        voiceToTextParser.startListening(if (device.language == lang) device.toLanguageTag() else lang)
    }

    fun stopListening() = voiceToTextParser.stopListening()
    fun destroyVoiceParser() = voiceToTextParser.destroy()

    fun onInputChange(input: String) = _uiState.update { it.copy(currentInput = input) }
    fun clearInput() = _uiState.update { it.copy(currentInput = "") }

    /** Adds a photo picked from another app to the chat. */
    fun addPickedPhoto(uri: Uri) {
        if (_uiState.value.photos.size >= MAX_CHAT_PHOTOS) return
        viewModelScope.launch {
            val local = mediaFiles.copyIncoming(uri) ?: return@launch
            val photo = photoRepository.addTransientPhoto(local)
            _uiState.update { it.copy(photos = it.photos + photo) }
        }
    }

    /** Adds a camera capture (kept private, not saved to the gallery). */
    fun addCapturedPhoto(file: File) {
        if (!file.exists() || file.length() == 0L) { file.delete(); return }
        val photo = photoRepository.addTransientPhoto(Uri.fromFile(file), "image/jpeg")
        _uiState.update { it.copy(photos = it.photos + photo) }
    }

    fun removePhoto(photo: Photo) = _uiState.update { it.copy(photos = it.photos - photo) }

    fun sendMessage() {
        val prompt = _uiState.value.currentInput.trim()
        if (prompt.isEmpty() || _uiState.value.isSending || !_uiState.value.isSessionReady) return
        _uiState.update { it.copy(messages = it.messages + Message(prompt, isUser = true), currentInput = "") }
        streamReply(prompt)
    }

    /** Re-asks the question before the reply at [index] in a fresh conversation. */
    fun regenerateMessage(index: Int) {
        val state = _uiState.value
        if (index <= 0 || state.isSending || !state.isSessionReady) return
        val question = state.messages.getOrNull(index - 1)?.takeIf { it.isUser } ?: return
        _uiState.update { it.copy(messages = it.messages.take(index)) }
        streamReply(question.content, resetFirst = true)
    }

    private fun streamReply(prompt: String, resetFirst: Boolean = false) {
        val photoIds = _uiState.value.photos.map { it.id }
        currentJob = viewModelScope.launch {
            _uiState.update { it.copy(isSending = true, messages = it.messages + Message("", isUser = false, isStreaming = true)) }
            var reply = ""
            var error: String? = null
            var attempt = 0
            while (true) {
                try {
                    val token = chatToken ?: throw ChatSessionLostException()
                    if (resetFirst && attempt == 0) liteRtLmManager.resetChat(token, settings.value)
                    reply = ""
                    photoRepository.askQuestion(token, photoIds, prompt).collect { res ->
                        if (res.isDone) return@collect
                        reply += res.text
                        updateLast(Message(reply, isUser = false, isStreaming = true))
                    }
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ChatSessionLostException) {
                    // Another screen took the engine (or it was released). Reclaim it once.
                    if (attempt++ == 0 && prepareSession()) continue
                    error = e.message
                    break
                } catch (e: Exception) {
                    error = e.localizedMessage ?: "Something went wrong"
                    break
                }
            }
            if (error != null) {
                updateLast(Message(if (reply.isBlank()) "Error: $error" else "$reply\n\n_(Stopped: $error)_", isUser = false, isError = true))
            } else {
                updateLast(Message(reply.trim(), isUser = false))
                soundManager.playSound("reply")
            }
            _uiState.update { it.copy(isSending = false) }
        }
    }

    private fun updateLast(message: Message) = _uiState.update { state ->
        if (state.messages.isEmpty()) state
        else state.copy(messages = state.messages.dropLast(1) + message)
    }

    fun stopResponse() {
        currentJob?.cancel()
        _uiState.update { state ->
            val last = state.messages.lastOrNull()
            val msgs = if (last != null && last.isStreaming) {
                if (last.content.isBlank()) state.messages.dropLast(1) else state.messages.dropLast(1) + last.copy(isStreaming = false)
            } else state.messages
            state.copy(messages = msgs, isSending = false)
        }
    }

    fun clearMessages() {
        stopResponse()
        _uiState.update { it.copy(messages = emptyList()) }
        viewModelScope.launch {
            val token = chatToken
            try {
                if (token != null) liteRtLmManager.resetChat(token, settings.value) else prepareSession()
            } catch (e: ChatSessionLostException) {
                prepareSession()
            } catch (_: Exception) {
            }
        }
    }

    fun exportChat(): String = _uiState.value.messages.joinToString("\n\n") { msg ->
        "${if (msg.isUser) "You" else "PhotoLens AI"}: ${msg.content}"
    }

    override fun onCleared() {
        super.onCleared()
        voiceToTextParser.destroy()
        chatToken?.let { liteRtLmManager.endChatSessionAsync(it) }
    }
}
