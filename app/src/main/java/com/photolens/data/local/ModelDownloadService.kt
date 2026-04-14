package com.photolens.data.local

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.photolens.R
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
    val isComplete: Boolean = false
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
        const val MODEL_URL = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm"
        const val MODEL_FILENAME = "gemma-4-E2B-it.litertlm"
        const val TEMP_FILENAME = "gemma-4-E2B-it.litertlm.tmp"
        const val CHANNEL_ID = "model_download_channel"
        const val NOTIFICATION_ID = 1001

        fun getModelFile(context: Context): File =
            File(context.filesDir, MODEL_FILENAME)

        fun getTempFile(context: Context): File =
            File(context.filesDir, TEMP_FILENAME)

        fun isModelDownloaded(context: Context): Boolean =
            getModelFile(context).exists() && getModelFile(context).length() > 1_000_000L && !getTempFile(context).exists()
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "START_DOWNLOAD" -> startDownload()
            "CANCEL_DOWNLOAD" -> cancelDownload()
        }
        return START_NOT_STICKY
    }

    fun startDownload() {
        if (_progress.value.isDownloading) return
        downloadJob = serviceScope.launch {
            _progress.value = DownloadProgress(isDownloading = true)
            startForeground(NOTIFICATION_ID, buildNotification(0, 0))

            try {
                val destFile = getTempFile(this@ModelDownloadService)
                val finalFile = getModelFile(this@ModelDownloadService)
                
                // If it was already finished and somehow we started again, just finish
                if (finalFile.exists() && finalFile.length() > 1_000_000L && !destFile.exists()) {
                     _progress.value = DownloadProgress(isComplete = true)
                     return@launch
                }

                val resumeBytes = if (destFile.exists()) destFile.length() else 0L

                val requestBuilder = Request.Builder().url(MODEL_URL)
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
                                    estimatedSecondsRemaining = remaining
                                )
                                updateNotification(downloadedBytes, totalBytes)
                                lastSpeedCheck = now
                                bytesAtLastCheck = downloadedBytes
                            }
                        }
                    }
                }

                if (isActive) {
                    // Give the file some "air to cool-down" and ensure OS flushes it properly
                    delay(3000) 
                    
                    if (destFile.exists()) {
                        if (finalFile.exists()) finalFile.delete()
                        if (!destFile.renameTo(finalFile)) {
                            throw Exception("Failed to finalize model file")
                        }
                    }
                    
                    _progress.value = DownloadProgress(isComplete = true, downloadedBytes = totalBytes, totalBytes = totalBytes)
                }
            } catch (e: Exception) {
                if (e !is CancellationException) {
                    _progress.value = DownloadProgress(error = e.message ?: "Download failed")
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
        getTempFile(this).delete()
        _progress.value = DownloadProgress()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    fun deleteModel() {
        getModelFile(this).delete()
        getTempFile(this).delete()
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

    private fun buildNotification(downloaded: Long, total: Long): Notification {
        val progress = if (total > 0) ((downloaded.toDouble() / total) * 100).toInt() else 0
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Downloading AI Model")
            .setContentText("${formatBytes(downloaded)} / ${formatBytes(total)}")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setProgress(100, progress, total == 0L)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(downloaded: Long, total: Long) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(downloaded, total))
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
