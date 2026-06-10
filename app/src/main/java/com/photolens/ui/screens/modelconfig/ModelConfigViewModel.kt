package com.photolens.ui.screens.modelconfig

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.IBinder
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.photolens.data.local.*
import com.photolens.data.local.ModelDownloadService.LocalBinder
import android.net.Uri
import com.photolens.data.model.*
import com.photolens.util.*
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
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
            ModelStatus(
                model = model,
                downloadStatus = if (ModelDownloadService.isModelDownloaded(context, model.filename))
                    ModelDownloadStatus.DOWNLOADED else ModelDownloadStatus.NOT_DOWNLOADED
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
        val intent = Intent(context, ModelDownloadService::class.java).apply {
            action = "START_DOWNLOAD"
            putExtra("model_id", model.id)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    fun cancelDownload() { downloadService?.cancelDownload() }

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
            settingsDataStore.updateSettings(newSettings)

            val model = loadModels(context).find { it.id == modelId } ?: return@launch
            if (!ModelDownloadService.isModelDownloaded(context, model.filename)) return@launch

            // FIX: shutdown() and initialize() must not be interrupted mid-way —
            // a cancellation between them leaves the engine in a half-closed state.
            // NonCancellable ensures the hand-off completes atomically.
            withContext(NonCancellable) {
                try {
                    liteRtLmManager.shutdown()
                    delay(300) // Let native resources settle before re-init.
                    liteRtLmManager.initialize(newSettings)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    fun importModel(model: JsonModel, uri: Uri) {
        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(models = state.models.map { status ->
                    if (status.model.id == model.id) {
                        status.copy(downloadStatus = ModelDownloadStatus.DOWNLOADING, downloadedBytes = 0, totalBytes = 1)
                    } else status
                })
            }
            withContext(Dispatchers.IO) {
                try {
                    val destFile = ModelDownloadService.getModelFile(context, model.filename)
                    val tempFile = ModelDownloadService.getTempFile(context, model.filename)
                    if (destFile.exists()) destFile.delete()
                    if (tempFile.exists()) tempFile.delete()

                    context.contentResolver.openInputStream(uri)?.use { input ->
                        tempFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                    if (tempFile.exists() && tempFile.length() > 1_000_000L) {
                        if (!tempFile.renameTo(destFile)) {
                            throw java.io.IOException("Failed to finalize imported model file")
                        }
                    } else {
                        throw java.io.IOException("Imported file is too small or invalid")
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                    _uiState.update { state ->
                        state.copy(models = state.models.map { status ->
                            if (status.model.id == model.id) {
                                status.copy(downloadStatus = ModelDownloadStatus.ERROR, errorMessage = e.message ?: "Import failed")
                            } else status
                        })
                    }
                }
            }
            loadModelsAndCheckStatus()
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
        debounceUpdate("temperature") { settingsDataStore.updateSettings(_uiState.value.settings) }
    }

    fun setTopP(value: Float) {
        _uiState.update { it.copy(settings = it.settings.copy(topP = value)) }
        debounceUpdate("top_p") { settingsDataStore.updateSettings(_uiState.value.settings) }
    }

    fun setTopK(value: Int) {
        _uiState.update { it.copy(settings = it.settings.copy(topK = value)) }
        debounceUpdate("top_k") { settingsDataStore.updateSettings(_uiState.value.settings) }
    }

    override fun onCleared() {
        super.onCleared()
        if (bound) {
            context.unbindService(serviceConnection)
            bound = false
        }
    }
}
