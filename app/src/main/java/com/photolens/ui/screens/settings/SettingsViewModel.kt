package com.photolens.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.photolens.data.local.SettingsDataStore
import com.photolens.data.model.*
import com.photolens.util.PasswordHasher
import com.photolens.util.TtsManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsDataStore: SettingsDataStore,
    private val ttsManager: TtsManager
) : ViewModel() {

    val settings: StateFlow<AppSettings> = settingsDataStore.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    val availableEngines: StateFlow<List<android.speech.tts.TextToSpeech.EngineInfo>> = flow {
        emit(withContext(Dispatchers.IO) { ttsManager.getEngines() })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val availableLanguages: StateFlow<List<Locale>> = settings
        .map { it.ttsEngine }
        .distinctUntilChanged()
        .combine(ttsManager.isReady) { engine, _ -> engine }
        .flatMapLatest { engine -> flow { emit(ttsManager.getLanguagesForEngine(engine)) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val availableVoices: StateFlow<List<android.speech.tts.Voice>> = settings
        .map { it.ttsLanguage to it.ttsEngine }
        .distinctUntilChanged()
        .combine(ttsManager.isReady) { pair, _ -> pair }
        .flatMapLatest { (lang, _) ->
            flow {
                val locale = try { Locale.forLanguageTag(lang) } catch (_: Exception) { Locale.US }
                emit(ttsManager.getVoicesForLanguage(locale))
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun testTts() {
        ttsManager.speak("This is a test of the PhotoLens text to speech engine. Everything seems to be working correctly.")
    }

    private fun updateSettings(newSettings: AppSettings) {
        viewModelScope.launch { settingsDataStore.updateSettings(newSettings) }
    }

    // ── Gallery ───────────────────────────────────────────────────────────────
    fun setViewMode(viewMode: ViewMode) = updateSettings(settings.value.copy(viewMode = viewMode))
    fun toggleViewMode() = setViewMode(if (settings.value.viewMode == ViewMode.GRID) ViewMode.LIST else ViewMode.GRID)
    fun setGridColumns(columns: Int) = updateSettings(settings.value.copy(gridColumns = columns))
    fun setShowDescriptionInGallery(enabled: Boolean) = updateSettings(settings.value.copy(showDescriptionInGallery = enabled))
    fun setAutoRefreshCollections(enabled: Boolean) = updateSettings(settings.value.copy(autoRefreshCollections = enabled))
    fun setConvertHeifToJpeg(enabled: Boolean) = updateSettings(settings.value.copy(convertHeifToJpeg = enabled))
    fun setTheme(theme: AppTheme) = updateSettings(settings.value.copy(theme = theme))
    fun setAccentColor(accent: AccentColor) = updateSettings(settings.value.copy(accentColor = accent))
    fun setStartupScreen(screen: StartupScreen) = updateSettings(settings.value.copy(startupScreen = screen))
    fun setKeepScreenAwake(enabled: Boolean) = updateSettings(settings.value.copy(keepScreenAwake = enabled))
    fun setSortOption(option: SortOption) = updateSettings(settings.value.copy(sortOption = option))
    fun setGroupSimilar(enabled: Boolean) = updateSettings(settings.value.copy(groupSimilar = enabled))
    fun setStackBurst(enabled: Boolean) = updateSettings(settings.value.copy(stackBurst = enabled))
    fun setShowScreenshots(enabled: Boolean) = updateSettings(settings.value.copy(showScreenshots = enabled))
    fun setShowHiddenFiles(enabled: Boolean) = updateSettings(settings.value.copy(showHiddenFiles = enabled))
    fun setShowRawPhotos(enabled: Boolean) = updateSettings(settings.value.copy(showRawPhotos = enabled))
    fun setShowVideos(enabled: Boolean) = updateSettings(settings.value.copy(showVideos = enabled))

    // ── AI ────────────────────────────────────────────────────────────────────
    fun setBackend(backend: Backend) = updateSettings(settings.value.copy(aiBackend = backend))
    fun setCurrentModel(modelId: String) = updateSettings(settings.value.copy(currentModelId = modelId))
    fun setResponseMode(mode: ResponseMode) = updateSettings(settings.value.copy(responseMode = mode))
    fun setThinkingBudget(budget: Int) = updateSettings(settings.value.copy(thinkingBudget = budget))
    fun setResponseLanguage(lang: String) = updateSettings(settings.value.copy(responseLanguage = lang))
    fun setResponseLength(length: ResponseLength) = updateSettings(settings.value.copy(responseLength = length))
    fun setProvideTechnicalDetails(enabled: Boolean) = updateSettings(settings.value.copy(provideTechnicalDetails = enabled))
    fun setEnableStreaming(enabled: Boolean) = updateSettings(settings.value.copy(enableStreaming = enabled))
    fun setAutoGenerateDescriptions(enabled: Boolean) = updateSettings(settings.value.copy(autoGenerateDescriptions = enabled))
    fun setAutoRunClassifier(enabled: Boolean) = updateSettings(settings.value.copy(autoRunClassifier = enabled))
    fun setTemperature(value: Float) = updateSettings(settings.value.copy(temperature = value))
    fun setTopP(value: Float) = updateSettings(settings.value.copy(topP = value))
    fun setTopK(value: Int) = updateSettings(settings.value.copy(topK = value))

    // ── Sound ─────────────────────────────────────────────────────────────────
    fun setPlayLoopDuringGeneration(enabled: Boolean) = updateSettings(settings.value.copy(playLoopDuringGeneration = enabled))
    fun setPlaySoundOnGenerated(enabled: Boolean) = updateSettings(settings.value.copy(playSoundOnGenerated = enabled))
    fun setPlaySoundOnReply(enabled: Boolean) = updateSettings(settings.value.copy(playSoundOnReply = enabled))
    fun setPlaySoundOnDelete(enabled: Boolean) = updateSettings(settings.value.copy(playSoundOnDelete = enabled))
    fun setEnableHapticFeedback(enabled: Boolean) = updateSettings(settings.value.copy(enableHapticFeedback = enabled))
    fun setHapticSensitivity(value: Float) = updateSettings(settings.value.copy(hapticSensitivity = value))

    // ── Secure sharing ────────────────────────────────────────────────────────
    fun setRemoveLocationOnShare(enabled: Boolean) = updateSettings(settings.value.copy(removeLocationOnShare = enabled))
    fun setRemoveMetadataOnShare(enabled: Boolean) = updateSettings(settings.value.copy(removeMetadataOnShare = enabled))

    // ── Security ──────────────────────────────────────────────────────────────
    fun setEnableSecureCollections(enabled: Boolean) = updateSettings(settings.value.copy(enableSecureCollections = enabled))
    fun setShowSecureCollectionsInList(enabled: Boolean) = updateSettings(settings.value.copy(showSecureCollectionsInList = enabled))
    fun setEncryptionMode(mode: EncryptionMode) = updateSettings(settings.value.copy(encryptionMode = mode))

    /**
     * FIX: Hash the password on a background thread before storing.
     * The plaintext is never written to DataStore or AppSettings.
     * Passing null clears the stored hash and salt (removes the password).
     */
    fun setCustomPassword(plaintext: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            if (plaintext.isNullOrBlank()) {
                updateSettings(settings.value.copy(customPasswordHash = null, customPasswordSalt = null))
            } else {
                val hashed = PasswordHasher.hash(plaintext)
                updateSettings(settings.value.copy(
                    customPasswordHash = hashed.hash,
                    customPasswordSalt = hashed.salt
                ))
            }
        }
    }

    /**
     * Verify a plaintext password against the stored hash.
     * Returns true if it matches, false otherwise.
     * Call on a background thread — hashing takes ~5ms.
     */
    suspend fun verifyCustomPassword(plaintext: String): Boolean = withContext(Dispatchers.IO) {
        val current = settings.value
        val hash = current.customPasswordHash ?: return@withContext false
        val salt = current.customPasswordSalt ?: return@withContext false
        PasswordHasher.verify(plaintext, PasswordHasher.HashedPassword(hash, salt))
    }

    // ── TTS ───────────────────────────────────────────────────────────────────
    fun setTtsEngine(engine: String?) {
        updateSettings(settings.value.copy(ttsEngine = engine, ttsLanguage = "en-US", ttsVoice = null))
        ttsManager.updateSettings()
    }
    fun setTtsLanguage(lang: String) {
        updateSettings(settings.value.copy(ttsLanguage = lang, ttsVoice = null))
        ttsManager.updateSettings()
    }
    fun setTtsPitch(pitch: Float) { updateSettings(settings.value.copy(ttsPitch = pitch)); ttsManager.updateSettings() }
    fun setTtsRate(rate: Float)   { updateSettings(settings.value.copy(ttsRate = rate));   ttsManager.updateSettings() }
    fun setTtsVoice(voice: String?) { updateSettings(settings.value.copy(ttsVoice = voice)); ttsManager.updateSettings() }

    // ── Reader ────────────────────────────────────────────────────────────────
    fun setReadMode(mode: ReadMode) = updateSettings(settings.value.copy(readMode = mode))
    fun setAutoplayOnLoad(enabled: Boolean) = updateSettings(settings.value.copy(autoplayOnLoad = enabled))
    fun setStopOnBackground(enabled: Boolean) = updateSettings(settings.value.copy(stopOnBackground = enabled))
    fun setCharChunkSize(size: Int) = updateSettings(settings.value.copy(charChunkSize = size))
}
