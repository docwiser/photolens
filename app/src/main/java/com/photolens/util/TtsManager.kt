package com.photolens.util

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.photolens.data.local.SettingsDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TtsManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsDataStore: SettingsDataStore
) : TextToSpeech.OnInitListener {

    // All TTS work runs on this scope — never blocks the Main/UI thread.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var tts: TextToSpeech? = null
    private val _isReady = MutableStateFlow(false)
    val isReady = _isReady.asStateFlow()

    // onFinish is invoked on the Main thread (via mainHandler) so Compose state
    // mutations inside the callback are safe.
    private var onFinishListener: (() -> Unit)? = null
    private var currentEngine: String? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    // Cache last-applied values to skip redundant JNI calls.
    @Volatile private var lastAppliedLanguage: String? = null
    @Volatile private var lastAppliedPitch: Float? = null
    @Volatile private var lastAppliedRate: Float? = null
    @Volatile private var lastAppliedVoice: String? = null

    init {
        scope.launch {
            val settings = settingsDataStore.settings.first()
            // TextToSpeech constructor must be called on a Looper thread (Main).
            withContext(Dispatchers.Main) { initialize(settings.ttsEngine) }
        }
    }

    // Must be called on Main thread.
    private fun initialize(engineName: String? = null) {
        _isReady.value = false
        tts?.shutdown()
        currentEngine = engineName
        tts = if (engineName != null) TextToSpeech(context, this, engineName)
               else TextToSpeech(context, this)
    }

    // Called on Main thread by the TTS framework.
    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    // onDone fires on a binder thread — post to Main so any Compose
                    // state mutations inside the listener are always on the right thread.
                    mainHandler.post { onFinishListener?.invoke() }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {}
            })
            _isReady.value = true
            scope.launch { applyCurrentSettings() }
        } else {
            Log.e("TtsManager", "TTS init failed for engine: $currentEngine")
            _isReady.value = false
        }
    }

    fun setOnFinishListener(listener: (() -> Unit)?) {
        onFinishListener = listener
    }

    // Public — can be called from any thread. Schedules settings application on IO.
    fun updateSettings() {
        scope.launch { applyCurrentSettings() }
    }

    private suspend fun applyCurrentSettings() {
        val settings = settingsDataStore.settings.first()

        if (settings.ttsEngine != currentEngine) {
            withContext(Dispatchers.Main) { initialize(settings.ttsEngine) }
            return
        }
        if (!_isReady.value) return

        // Diff against last-applied values — skip unnecessary JNI work.
        val lang  = settings.ttsLanguage
        val pitch = settings.ttsPitch
        val rate  = settings.ttsRate
        val voice = settings.ttsVoice

        withContext(Dispatchers.Main) {
            tts?.apply {
                if (lang != lastAppliedLanguage) {
                    language = try { Locale.forLanguageTag(lang) } catch (_: Exception) { Locale.US }
                    lastAppliedLanguage = lang
                }
                if (pitch != lastAppliedPitch) { setPitch(pitch); lastAppliedPitch = pitch }
                if (rate  != lastAppliedRate)  { setSpeechRate(rate); lastAppliedRate = rate }
                if (voice != lastAppliedVoice) {
                    voice?.let { id -> voices?.find { it.name == id }?.let { v -> this.voice = v } }
                    lastAppliedVoice = voice
                }
            }
        }
    }

    /**
     * Non-blocking. Reads settings on IO, then calls tts.speak() on Main.
     * TextToSpeech.speak() itself returns immediately — it just enqueues the utterance.
     * The UI thread is never held waiting.
     */
    fun speak(text: String, utteranceId: String = "photolens_tts") {
        if (text.isBlank()) return
        scope.launch {
            applyCurrentSettings()
            if (!_isReady.value) return@launch
            withContext(Dispatchers.Main) {
                val params = android.os.Bundle().apply {
                    putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
                }
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
            }
        }
    }

    /** Non-blocking stop. Safe to call from any thread. */
    fun stop() {
        scope.launch { withContext(Dispatchers.Main) { tts?.stop() } }
    }

    suspend fun getEngines(): List<TextToSpeech.EngineInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val intent = android.content.Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE)
        val resolveInfos = pm.queryIntentServices(
            intent, android.content.pm.PackageManager.MATCH_ALL
        )
        val engines = mutableListOf<TextToSpeech.EngineInfo>()
        for (info in resolveInfos) {
            val ei = TextToSpeech.EngineInfo()
            ei.name = info.serviceInfo.packageName
            ei.label = info.loadLabel(pm).toString()
            engines.add(ei)
        }
        withContext(Dispatchers.Main) { tts?.engines ?: emptyList() }.forEach { te ->
            if (engines.none { it.name == te.name }) engines.add(te)
        }
        engines
    }

    suspend fun getLanguagesForEngine(engineName: String? = null): List<Locale> =
        withContext(Dispatchers.IO) {
            if (engineName == currentEngine && _isReady.value) {
                return@withContext withContext(Dispatchers.Main) {
                    tts?.availableLanguages?.toList() ?: emptyList()
                }
            }
            Locale.getAvailableLocales()
                .filter { it.language.length == 2 }
                .distinctBy { it.language }
                .toList()
        }

    suspend fun getVoicesForLanguage(locale: Locale): List<Voice> =
        withContext(Dispatchers.IO) {
            if (!_isReady.value) return@withContext emptyList()
            withContext(Dispatchers.Main) {
                tts?.voices?.filter { it.locale.language == locale.language } ?: emptyList()
            }
        }

    fun shutdown() {
        scope.launch {
            withContext(Dispatchers.Main) { tts?.shutdown() }
            scope.cancel()
        }
    }
}
