package com.photolens.util

import android.content.Context
import android.speech.tts.TextToSpeech
import android.util.Log
import com.photolens.data.local.SettingsDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.*
import javax.inject.Inject
import javax.inject.Singleton

import android.os.Handler
import android.os.Looper
import android.speech.tts.Voice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

@Singleton
class TtsManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsDataStore: SettingsDataStore
) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private val _isReady = MutableStateFlow(false)
    val isReady = _isReady.asStateFlow()

    private var onFinishListener: (() -> Unit)? = null
    private var currentEngine: String? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    init {
        CoroutineScope(Dispatchers.Main).launch {
            val settings = settingsDataStore.settings.first()
            initialize(settings.ttsEngine)
        }
    }

    private suspend fun initialize(engineName: String? = null) = withContext(Dispatchers.Main) {
        _isReady.value = false
        tts?.shutdown()
        currentEngine = engineName

        tts = if (engineName != null) {
            TextToSpeech(context, this@TtsManager, engineName)
        } else {
            TextToSpeech(context, this@TtsManager)
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    mainHandler.post { onFinishListener?.invoke() }
                }
                override fun onError(utteranceId: String?) {}
            })
            _isReady.value = true
            updateSettings()
        } else {
            Log.e("TtsManager", "Initialization failed for engine: $currentEngine")
            _isReady.value = false
        }
    }

    fun setOnFinishListener(listener: (() -> Unit)?) {
        onFinishListener = listener
    }

    fun updateSettings() {
        CoroutineScope(Dispatchers.IO).launch {
            val settings = settingsDataStore.settings.first()

            // Re-init if engine changed
            if (settings.ttsEngine != currentEngine) {
                initialize(settings.ttsEngine)
                return@launch
            }

            withContext(Dispatchers.Main) {
                if (!_isReady.value) return@withContext
                tts?.apply {
                    val loc = try { Locale.forLanguageTag(settings.ttsLanguage) } catch (e: Exception) { Locale.US }
                    language = loc
                    setPitch(settings.ttsPitch)
                    setSpeechRate(settings.ttsRate)

                    settings.ttsVoice?.let { voiceId ->
                        voices?.find { it.name == voiceId }?.let { voice = it }
                    }
                }
            }
        }
    }

    suspend fun getEngines(): List<TextToSpeech.EngineInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val intent = android.content.Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE)
        val resolveInfos = pm.queryIntentServices(intent, android.content.pm.PackageManager.MATCH_ALL)

        val engines = mutableListOf<TextToSpeech.EngineInfo>()
        for (resolveInfo in resolveInfos) {
            val engineInfo = TextToSpeech.EngineInfo()
            engineInfo.name = resolveInfo.serviceInfo.packageName
            engineInfo.label = resolveInfo.loadLabel(pm).toString()
            engines.add(engineInfo)
        }

        // Fallback to tts?.engines if PackageManager returned nothing or to ensure we got everything
        val ttsEngines = tts?.engines ?: emptyList()
        for (ttsEngine in ttsEngines) {
            if (engines.none { it.name == ttsEngine.name }) {
                engines.add(ttsEngine)
            }
        }

        engines
    }

    suspend fun getLanguagesForEngine(engineName: String? = null): List<Locale> = withContext(Dispatchers.IO) {
        if (engineName == currentEngine && _isReady.value) {
            return@withContext tts?.availableLanguages?.toList() ?: Locale.getAvailableLocales().toList()
        }

        // This is still slow, but we're on IO dispatcher
        Locale.getAvailableLocales().filter { 
            // Most engines support many locales, checking availability is the slow part
            // For now return all and let the engine handle it or return a restricted set
            it.language.length == 2
        }.distinctBy { it.language }
    }

    suspend fun getVoicesForLanguage(locale: Locale): List<Voice> = withContext(Dispatchers.IO) {
        if (!_isReady.value) return@withContext emptyList()
        return@withContext tts?.voices?.filter { it.locale.language == locale.language } ?: emptyList()
    }

    fun speak(text: String, utteranceId: String = "docplay") {
        CoroutineScope(Dispatchers.Main).launch {
            if (!_isReady.value) {
                // Wait for ready or just return if not possible
                return@launch
            }
            updateSettings()
            val params = android.os.Bundle()
            params.putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        }
    }

    fun stop() {
        tts?.stop()
    }

    fun shutdown() {
        tts?.shutdown()
    }
}