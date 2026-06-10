package com.photolens.data.local

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.photolens.data.model.JsonModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import okhttp3.*
import java.io.File
import javax.inject.Inject

data class DownloadProgress(
    val isDownloading: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBps: Long = 0L,
    val estimatedSecondsRemaining: Long = 0L,
    val error: String? = null,
    val isComplete: Boolean = false,
    val modelId: String? = null
)

@AndroidEntryPoint
class ModelDownloadService : Service() {

    @Inject lateinit var okHttpClient: OkHttpClient

    inner class LocalBinder : Binder() {
        fun getService(): ModelDownloadService = this@ModelDownloadService
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var downloadJob: Job? = null
    private var downloadCall: Call? = null

    private val _progress = MutableStateFlow(DownloadProgress())
    val progress: StateFlow<DownloadProgress> = _progress

    companion object {
        const val CHANNEL_ID = "model_download_channel"
        const val NOTIFICATION_ID = 1001

        fun getModelDir(context: Context): File {
            val downloadsDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
            val publicDir = File(downloadsDir, "PhotoLens/models")
            return try {
                if (!publicDir.exists()) {
                    publicDir.mkdirs()
                }
                if (publicDir.exists() && publicDir.canWrite()) {
                    publicDir
                } else {
                    context.filesDir
                }
            } catch (e: Exception) {
                context.filesDir
            }
        }

        fun getModelFile(context: Context, filename: String): File =
            File(getModelDir(context), filename)

        fun getTempFile(context: Context, filename: String): File =
            File(getModelDir(context), "$filename.tmp")

        fun isModelDownloaded(context: Context, filename: String): Boolean =
            getModelFile(context, filename).exists() && getModelFile(context, filename).length() > 1_000_000L && !getTempFile(context, filename).exists()
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "CANCEL_DOWNLOAD" -> cancelDownload()
            "START_DOWNLOAD" -> {
                val modelId = intent.getStringExtra("model_id")
                if (modelId != null) {
                    val models = com.photolens.util.loadModels(this)
                    val model = models.find { it.id == modelId }
                    if (model != null) {
                        startDownload(model)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    fun startDownload(model: JsonModel) {
        if (_progress.value.isDownloading) return
        _progress.value = DownloadProgress(isDownloading = true, modelId = model.id)
        startForeground(NOTIFICATION_ID, buildNotification(0, 0, model.name))

        downloadJob = serviceScope.launch {

            try {
                val destFile = getTempFile(this@ModelDownloadService, model.filename)
                val finalFile = getModelFile(this@ModelDownloadService, model.filename)
                
                if (finalFile.exists() && finalFile.length() > 1_000_000L && !destFile.exists()) {
                     _progress.value = DownloadProgress(isComplete = true, modelId = model.id)
                     return@launch
                }

                val resumeBytes = if (destFile.exists()) destFile.length() else 0L

                val requestBuilder = Request.Builder().url(model.downloadUrl)
                if (resumeBytes > 0) {
                    requestBuilder.header("Range", "bytes=$resumeBytes-")
                }

                val call = okHttpClient.newCall(requestBuilder.build())
                downloadCall = call
                val response = call.execute()

                if (!response.isSuccessful && response.code != 206) {
                    throw Exception("HTTP ${response.code}")
                }

                val body = response.body ?: throw Exception("Empty response body")
                val totalBytes = body.contentLength() + resumeBytes
                val outStream = if (resumeBytes > 0 && response.code == 206) {
                    destFile.outputStream().also { it.channel.position(resumeBytes) }
                } else {
                    destFile.outputStream()
                }

                val buffer = ByteArray(8192)
                var downloadedBytes = resumeBytes
                var lastSpeedCheck = System.currentTimeMillis()
                var bytesAtLastCheck = resumeBytes

                body.byteStream().use { input ->
                    outStream.use { output ->
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            if (!isActive) break
                            output.write(buffer, 0, read)
                            downloadedBytes += read

                            val now = System.currentTimeMillis()
                            if (now - lastSpeedCheck >= 1000) {
                                val elapsed = (now - lastSpeedCheck) / 1000.0
                                val speedBps = ((downloadedBytes - bytesAtLastCheck) / elapsed).toLong()
                                val remaining = if (speedBps > 0) (totalBytes - downloadedBytes) / speedBps else 0L
                                _progress.value = DownloadProgress(
                                    isDownloading = true,
                                    downloadedBytes = downloadedBytes,
                                    totalBytes = totalBytes,
                                    speedBps = speedBps,
                                    estimatedSecondsRemaining = remaining,
                                    modelId = model.id
                                )
                                updateNotification(downloadedBytes, totalBytes, model.name)
                                lastSpeedCheck = now
                                bytesAtLastCheck = downloadedBytes
                            }
                        }
                    }
                }

                if (isActive) {
                    delay(1000) 
                    if (destFile.exists()) {
                        if (finalFile.exists()) finalFile.delete()
                        if (!destFile.renameTo(finalFile)) {
                            throw Exception("Failed to finalize model file")
                        }
                    }
                    _progress.value = DownloadProgress(isComplete = true, downloadedBytes = totalBytes, totalBytes = totalBytes, modelId = model.id)
                }
            } catch (e: Exception) {
                if (e !is CancellationException) {
                    _progress.value = DownloadProgress(error = e.message ?: "Download failed", modelId = model.id)
                }
            } finally {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    fun cancelDownload() {
        downloadCall?.cancel()
        downloadJob?.cancel()
        _progress.value = DownloadProgress()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    fun deleteModel(model: JsonModel) {
        getModelFile(this, model.filename).delete()
        getTempFile(this, model.filename).delete()
        _progress.value = DownloadProgress()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Model Download",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(downloaded: Long, total: Long, modelName: String): Notification {
        val progress = if (total > 0) ((downloaded.toDouble() / total) * 100).toInt() else 0
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Downloading $modelName")
            .setContentText("${formatBytes(downloaded)} / ${formatBytes(total)}")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setProgress(100, progress, total == 0L)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(downloaded: Long, total: Long, modelName: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(downloaded, total, modelName))
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes >= 1_073_741_824L -> "%.1f GB".format(bytes / 1_073_741_824.0)
        bytes >= 1_048_576L -> "%.1f MB".format(bytes / 1_048_576.0)
        bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
        else -> "$bytes B"
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
