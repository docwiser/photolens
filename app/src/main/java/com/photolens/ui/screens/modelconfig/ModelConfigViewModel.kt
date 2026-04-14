package com.photolens.ui.screens.modelconfig

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.photolens.data.local.*
import com.photolens.data.local.ModelDownloadService.LocalBinder
import com.photolens.data.model.AppSettings
import com.photolens.data.model.Backend
import com.photolens.data.model.ModelDownloadStatus
import com.photolens.data.model.ModelInfo
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ModelConfigUiState(
    val modelInfo: ModelInfo = ModelInfo(),
    val settings: AppSettings = AppSettings(),
    val downloadProgress: DownloadProgress = DownloadProgress()
)

@HiltViewModel
class ModelConfigViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsDataStore: SettingsDataStore,
    private val liteRtLmManager: LiteRtLmManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(ModelConfigUiState())
    val uiState: StateFlow<ModelConfigUiState> = _uiState.asStateFlow()

    private var downloadService: ModelDownloadService? = null
    private var bound = false

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val service = (binder as LocalBinder).getService()
            downloadService = service
            bound = true
            viewModelScope.launch {
                service.progress.collect { progress ->
                    if (progress.isComplete) {
                        try {
                            val settings = _uiState.value.settings
                            liteRtLmManager.initialize(
                                settings.aiBackend,
                                settings.temperature,
                                settings.topP,
                                settings.topK
                            )
                        } catch (e: Exception) {
                            e.printStackTrace()
                            // If initialization fails, update status to reflect error
                            _uiState.update { state ->
                                state.copy(
                                    modelInfo = state.modelInfo.copy(
                                        downloadStatus = ModelDownloadStatus.ERROR,
                                        errorMessage = "Initialization failed: ${e.message}"
                                    )
                                )
                            }
                        }
                    }
                    val status = when {
                        progress.isComplete -> ModelDownloadStatus.DOWNLOADED
                        progress.isDownloading -> ModelDownloadStatus.DOWNLOADING
                        progress.error != null -> ModelDownloadStatus.ERROR
                        else -> if (ModelDownloadService.isModelDownloaded(context))
                            ModelDownloadStatus.DOWNLOADED else ModelDownloadStatus.NOT_DOWNLOADED
                    }
                    _uiState.update { state ->
                        state.copy(
                            modelInfo = state.modelInfo.copy(
                                downloadStatus = status,
                                downloadedBytes = progress.downloadedBytes,
                                downloadSpeedBps = progress.speedBps,
                                estimatedSecondsRemaining = progress.estimatedSecondsRemaining,
                                errorMessage = progress.error
                            ),
                            downloadProgress = progress
                        )
                    }
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            bound = false
            downloadService = null
        }
    }

    init {
        checkModelStatus()
        bindService()
        viewModelScope.launch {
            settingsDataStore.settings.collect { settings ->
                _uiState.update { it.copy(settings = settings) }
            }
        }
    }

    private fun checkModelStatus() {
        val isDownloaded = ModelDownloadService.isModelDownloaded(context)
        _uiState.update { state ->
            state.copy(
                modelInfo = state.modelInfo.copy(
                    downloadStatus = if (isDownloaded) ModelDownloadStatus.DOWNLOADED
                    else ModelDownloadStatus.NOT_DOWNLOADED
                )
            )
        }
    }

    private fun bindService() {
        val intent = Intent(context, ModelDownloadService::class.java)
        context.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
    }

    fun startDownload() {
        val intent = Intent(context, ModelDownloadService::class.java).apply {
            action = "START_DOWNLOAD"
        }
        context.startForegroundService(intent)
        if (!bound) bindService()
    }

    fun cancelDownload() {
        downloadService?.cancelDownload()
    }

    fun deleteModel() {
        downloadService?.deleteModel() ?: run {
            ModelDownloadService.getModelFile(context).delete()
            checkModelStatus()
        }
    }

    fun setBackend(backend: Backend) {
        viewModelScope.launch {
            settingsDataStore.updateSettings(_uiState.value.settings.copy(aiBackend = backend))
        }
    }

    fun setTemperature(value: Float) {
        viewModelScope.launch {
            settingsDataStore.updateSettings(_uiState.value.settings.copy(temperature = value))
        }
    }

    fun setTopP(value: Float) {
        viewModelScope.launch {
            settingsDataStore.updateSettings(_uiState.value.settings.copy(topP = value))
        }
    }

    fun setTopK(value: Int) {
        viewModelScope.launch {
            settingsDataStore.updateSettings(_uiState.value.settings.copy(topK = value))
        }
    }

    override fun onCleared() {
        super.onCleared()
        if (bound) {
            context.unbindService(serviceConnection)
            bound = false
        }
    }
}
