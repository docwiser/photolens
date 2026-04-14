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
import com.photolens.data.model.*
import com.photolens.util.*
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import javax.inject.Inject

data class ModelConfigUiState(
    val models: List<ModelStatus> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val downloadProgress: DownloadProgress = DownloadProgress(),
    val systemRamMb: Int = 0
)

@HiltViewModel
class ModelConfigViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsDataStore: SettingsDataStore,
    private val liteRtLmManager: LiteRtLmManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(ModelConfigUiState(systemRamMb = getSystemRam(context)))
    val uiState: StateFlow<ModelConfigUiState> = _uiState.asStateFlow()

    private var downloadService: ModelDownloadService? = null
    private var bound = false
    private var selectModelJob: Job? = null
    private val updateTasks = mutableMapOf<String, Job>()

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val service = (binder as LocalBinder).getService()
            downloadService = service
            bound = true
            viewModelScope.launch {
                service.progress.collect { progress ->
                    updateModelsWithProgress(progress)
                    _uiState.update { it.copy(downloadProgress = progress) }
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            bound = false
            downloadService = null
        }
    }

    init {
        loadModelsAndCheckStatus()
        bindService()
        viewModelScope.launch {
            settingsDataStore.settings.collect { settings ->
                _uiState.update { it.copy(settings = settings) }
            }
        }
    }

    private fun loadModelsAndCheckStatus() {
        val jsonModels = loadModels(context)
        val statuses = jsonModels.map { model ->
            val isDownloaded = ModelDownloadService.isModelDownloaded(context, model.filename)
            ModelStatus(
                model = model,
                downloadStatus = if (isDownloaded) ModelDownloadStatus.DOWNLOADED else ModelDownloadStatus.NOT_DOWNLOADED
            )
        }
        _uiState.update { it.copy(models = statuses) }
    }

    private fun updateModelsWithProgress(progress: DownloadProgress) {
        _uiState.update { state ->
            val updatedModels = state.models.map { status ->
                if (status.model.id == progress.modelId) {
                    val downloadStatus = when {
                        progress.isComplete -> ModelDownloadStatus.DOWNLOADED
                        progress.isDownloading -> ModelDownloadStatus.DOWNLOADING
                        progress.error != null -> ModelDownloadStatus.ERROR
                        else -> status.downloadStatus
                    }
                    status.copy(
                        downloadStatus = downloadStatus,
                        downloadedBytes = progress.downloadedBytes,
                        totalBytes = progress.totalBytes,
                        downloadSpeedBps = progress.speedBps,
                        estimatedSecondsRemaining = progress.estimatedSecondsRemaining,
                        errorMessage = progress.error
                    )
                } else {
                    // Re-check status for others just in case
                    val isDownloaded = ModelDownloadService.isModelDownloaded(context, status.model.filename)
                    status.copy(downloadStatus = if (isDownloaded) ModelDownloadStatus.DOWNLOADED else ModelDownloadStatus.NOT_DOWNLOADED)
                }
            }
            state.copy(models = updatedModels)
        }
    }

    private fun bindService() {
        val intent = Intent(context, ModelDownloadService::class.java)
        context.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
    }

    fun startDownload(model: JsonModel) {
        downloadService?.startDownload(model) ?: run {
             val intent = Intent(context, ModelDownloadService::class.java)
             context.startForegroundService(intent)
             // We'll need to wait for bind or try again. 
             // Simplest is to assume service starts and bind works.
        }
    }

    fun cancelDownload() {
        downloadService?.cancelDownload()
    }

    fun deleteModel(model: JsonModel) {
        downloadService?.deleteModel(model) ?: run {
            ModelDownloadService.getModelFile(context, model.filename).delete()
            loadModelsAndCheckStatus()
        }
    }

    fun selectModel(modelId: String) {
        selectModelJob?.cancel()
        selectModelJob = viewModelScope.launch {
            val currentSettings = _uiState.value.settings
            val newSettings = currentSettings.copy(currentModelId = modelId)
            
            // 1. Update settings
            settingsDataStore.updateSettings(newSettings)
            
            // 2. Re-initialize engine if downloaded
            val model = loadModels(context).find { it.id == modelId }
            if (model != null && ModelDownloadService.isModelDownloaded(context, model.filename)) {
                try {
                    liteRtLmManager.shutdown()
                    // Small delay to allow native resources to settle
                    delay(500)
                    liteRtLmManager.initialize(newSettings)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    fun setBackend(backend: Backend) {
        viewModelScope.launch {
            settingsDataStore.updateSettings(_uiState.value.settings.copy(aiBackend = backend))
        }
    }

    private fun debounceUpdate(key: String, update: suspend () -> Unit) {
        updateTasks[key]?.cancel()
        updateTasks[key] = viewModelScope.launch {
            delay(500)
            update()
        }
    }

    fun setTemperature(value: Float) {
        _uiState.update { it.copy(settings = it.settings.copy(temperature = value)) }
        debounceUpdate("temperature") {
            settingsDataStore.updateSettings(_uiState.value.settings)
        }
    }

    fun setTopP(value: Float) {
        _uiState.update { it.copy(settings = it.settings.copy(topP = value)) }
        debounceUpdate("top_p") {
            settingsDataStore.updateSettings(_uiState.value.settings)
        }
    }

    fun setTopK(value: Int) {
        _uiState.update { it.copy(settings = it.settings.copy(topK = value)) }
        debounceUpdate("top_k") {
            settingsDataStore.updateSettings(_uiState.value.settings)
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
