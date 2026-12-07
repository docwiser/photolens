package com.photolens.ui.screens.modelconfig

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.photolens.data.local.*
import com.photolens.data.local.ModelDownloadService.LocalBinder
import com.photolens.data.model.*
import com.photolens.util.*
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import javax.inject.Inject

data class ModelConfigUiState(
    val models: List<ModelStatus> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val downloadProgress: DownloadProgress = DownloadProgress(),
    val systemRamMb: Int = 0,
    val switchingModel: Boolean = false
)

@HiltViewModel
class ModelConfigViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsDataStore: SettingsDataStore,
    private val liteRtLmManager: LiteRtLmManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(ModelConfigUiState(systemRamMb = getSystemRam(context)))
    val uiState: StateFlow<ModelConfigUiState> = _uiState.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    private var downloadService: ModelDownloadService? = null
    private var bound = false
    private var progressJob: Job? = null
    /** Per-model import status (the download service only tracks downloads). */
    private val importing = MutableStateFlow<Map<String, ModelStatus>>(emptyMap())

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val service = (binder as LocalBinder).getService()
            downloadService = service
            bound = true
            progressJob?.cancel()
            progressJob = viewModelScope.launch {
                service.progress.collect { progress ->
                    _uiState.update { it.copy(downloadProgress = progress) }
                    refreshStatuses()
                    if (progress.isComplete && progress.modelId == _uiState.value.settings.currentModelId) {
                        // The engine may have failed earlier for lack of a model; let it load fresh.
                        liteRtLmManager.reinitialize()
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
        refreshStatuses()
        context.bindService(Intent(context, ModelDownloadService::class.java), serviceConnection, Context.BIND_AUTO_CREATE)
        viewModelScope.launch {
            settingsDataStore.settings.collect { settings -> _uiState.update { it.copy(settings = settings) } }
        }
        viewModelScope.launch { importing.collect { refreshStatuses() } }
    }

    private fun refreshStatuses() {
        val progress = _uiState.value.downloadProgress
        val imports = importing.value
        val statuses = loadModels(context).map { model ->
            imports[model.id]?.let { return@map it }
            val downloaded = ModelDownloadService.isModelDownloaded(context, model.filename)
            if (progress.modelId == model.id && !progress.isComplete) {
                ModelStatus(
                    model = model,
                    downloadStatus = when {
                        progress.isDownloading || progress.isVerifying -> ModelDownloadStatus.DOWNLOADING
                        progress.error != null -> ModelDownloadStatus.ERROR
                        downloaded -> ModelDownloadStatus.DOWNLOADED
                        else -> ModelDownloadStatus.NOT_DOWNLOADED
                    },
                    downloadedBytes = progress.downloadedBytes,
                    totalBytes = progress.totalBytes,
                    downloadSpeedBps = progress.speedBps,
                    estimatedSecondsRemaining = progress.estimatedSecondsRemaining,
                    isVerifying = progress.isVerifying,
                    errorMessage = progress.error
                )
            } else {
                ModelStatus(model = model, downloadStatus = if (downloaded) ModelDownloadStatus.DOWNLOADED else ModelDownloadStatus.NOT_DOWNLOADED)
            }
        }
        _uiState.update { it.copy(models = statuses) }
    }

    fun startDownload(model: JsonModel) {
        val intent = Intent(context, ModelDownloadService::class.java)
            .setAction(ModelDownloadService.ACTION_START)
            .putExtra(ModelDownloadService.EXTRA_MODEL_ID, model.id)
        try {
            ContextCompat.startForegroundService(context, intent)
        } catch (e: Exception) {
            Log.e("ModelConfig", "Couldn't start download", e)
            _messages.trySend("Couldn't start the download: ${e.localizedMessage}")
        }
    }

    fun cancelDownload() { downloadService?.cancelDownload() }

    fun deleteModel(model: JsonModel) {
        viewModelScope.launch {
            // Never leave a loaded engine pointing at a deleted file.
            if (liteRtLmManager.loadedModelId() == model.id || _uiState.value.settings.currentModelId == model.id) {
                liteRtLmManager.shutdown()
            }
            withContext(Dispatchers.IO) {
                downloadService?.deleteModel(model) ?: ModelDownloadService.deleteModelFiles(context, model.filename)
            }
            refreshStatuses()
            _messages.send("${model.name} deleted")
        }
    }

    fun selectModel(modelId: String) {
        if (_uiState.value.settings.currentModelId == modelId) return
        viewModelScope.launch {
            _uiState.update { it.copy(switchingModel = true) }
            try {
                settingsDataStore.updateSettings { it.copy(currentModelId = modelId) }
                // The new model is loaded on first use.
                withContext(NonCancellable) { liteRtLmManager.shutdown() }
            } catch (e: Exception) {
                _messages.send("Couldn't switch models: ${e.localizedMessage}")
            } finally {
                _uiState.update { it.copy(switchingModel = false) }
            }
        }
    }

    fun importModel(model: JsonModel, uri: Uri) {
        viewModelScope.launch {
            importing.update { it + (model.id to ModelStatus(model, ModelDownloadStatus.DOWNLOADING, isVerifying = true)) }
            try {
                withContext(Dispatchers.IO) {
                    val dest = java.io.File(ModelDownloadService.getModelDir(context), model.filename)
                    val temp = ModelDownloadService.getTempFile(context, model.filename)
                    temp.delete()
                    (context.contentResolver.openInputStream(uri) ?: throw java.io.IOException("Can't read the selected file")).use { input ->
                        temp.outputStream().use { input.copyTo(it, 1 shl 20) }
                    }
                    val magicOk = temp.inputStream().use { s ->
                        val head = ByteArray(8); s.read(head) == 8
                    }
                    if (!magicOk || temp.length() < 1_000_000L) {
                        temp.delete()
                        throw java.io.IOException("That file doesn't look like a model")
                    }
                    if (dest.exists()) dest.delete()
                    if (!temp.renameTo(dest)) throw java.io.IOException("Couldn't save the model file")
                    ModelDownloadService.markImported(context, model.filename)
                }
                if (liteRtLmManager.loadedModelId() == model.id) liteRtLmManager.shutdown()
                _messages.send("${model.name} imported")
            } catch (e: Exception) {
                _messages.send("Import failed: ${e.localizedMessage}")
            } finally {
                importing.update { it - model.id }
            }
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
