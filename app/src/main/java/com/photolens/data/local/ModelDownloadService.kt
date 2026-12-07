package com.photolens.data.local

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.photolens.data.model.JsonModel
import com.photolens.util.formatBytes
import com.photolens.util.loadModels
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import okhttp3.*
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject

data class DownloadProgress(
    val isDownloading: Boolean = false,
    val isVerifying: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBps: Long = 0L,
    val estimatedSecondsRemaining: Long = 0L,
    val error: String? = null,
    val isComplete: Boolean = false,
    val modelId: String? = null
)

/**
 * Downloads model files into app-private storage (`files/models`), resuming interrupted downloads
 * and verifying size and SHA-256 (taken from the Hugging Face LFS headers) before the file is used.
 */
@AndroidEntryPoint
class ModelDownloadService : Service() {

    @Inject lateinit var okHttpClient: OkHttpClient

    inner class LocalBinder : Binder() {
        fun getService(): ModelDownloadService = this@ModelDownloadService
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var downloadJob: Job? = null
    @Volatile private var downloadCall: Call? = null
    @Volatile private var cancelRequested = false

    private val _progress = MutableStateFlow(DownloadProgress())
    val progress: StateFlow<DownloadProgress> = _progress

    companion object {
        private const val TAG = "ModelDownloadService"
        const val CHANNEL_ID = "model_download_channel"
        const val NOTIFICATION_ID = 1001
        const val ACTION_START = "START_DOWNLOAD"
        const val ACTION_CANCEL = "CANCEL_DOWNLOAD"
        const val EXTRA_MODEL_ID = "model_id"

        fun getModelDir(context: Context): File = File(context.filesDir, "models").apply { mkdirs() }

        /** Where versions before 1.3 saved models (public Downloads). Still used if a valid file is there. */
        @Suppress("DEPRECATION")
        private fun legacyModelFile(filename: String): File =
            File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "PhotoLens/models/$filename")

        fun getModelFile(context: Context, filename: String): File {
            val internal = File(getModelDir(context), filename)
            if (internal.exists()) return internal
            val legacy = legacyModelFile(filename)
            return if (runCatching { legacy.canRead() && legacy.length() > MIN_MODEL_BYTES }.getOrDefault(false)) legacy else internal
        }

        fun getTempFile(context: Context, filename: String): File = File(getModelDir(context), "$filename.tmp")

        private fun metaFile(context: Context, filename: String): File = File(getModelDir(context), "$filename.meta")

        private const val MIN_MODEL_BYTES = 1_000_000L

        /** True when a complete model file exists (its size matches the recorded download size, if known). */
        fun isModelDownloaded(context: Context, filename: String): Boolean {
            val file = getModelFile(context, filename)
            if (!file.exists() || file.length() < MIN_MODEL_BYTES) return false
            val expected = readMeta(context, filename)?.optLong("size", -1L) ?: -1L
            return expected <= 0 || file.length() == expected
        }

        private fun readMeta(context: Context, filename: String): JSONObject? =
            runCatching { JSONObject(metaFile(context, filename).readText()) }.getOrNull()

        private fun writeMeta(context: Context, filename: String, size: Long, sha256: String?) {
            runCatching {
                metaFile(context, filename).writeText(JSONObject().put("size", size).put("sha256", sha256 ?: JSONObject.NULL).toString())
            }
        }

        /** Records a model file the user imported themselves (no checksum is available for it). */
        fun markImported(context: Context, filename: String) {
            writeMeta(context, filename, File(getModelDir(context), filename).length(), null)
        }

        /** Removes every copy of a model (internal, temp, metadata and the pre-1.3 public copy). */
        fun deleteModelFiles(context: Context, filename: String) {
            File(getModelDir(context), filename).delete()
            getTempFile(context, filename).delete()
            metaFile(context, filename).delete()
            runCatching { legacyModelFile(filename).delete() }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> cancelDownload()
            ACTION_START -> {
                val model = intent.getStringExtra(EXTRA_MODEL_ID)?.let { id -> loadModels(this).find { it.id == id } }
                if (model != null) startDownload(model) else stopSelf(startId)
            }
            else -> stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    /** Android 15+: dataSync services get a time budget. Stop cleanly; the partial file is kept for resume. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "Foreground service timed out; pausing download")
        val modelId = _progress.value.modelId
        stopTransfer()
        _progress.value = DownloadProgress(error = "Download paused by the system. Tap Download to resume.", modelId = modelId)
        finish()
    }

    fun startDownload(model: JsonModel) {
        if (_progress.value.isDownloading || _progress.value.isVerifying) return
        cancelRequested = false
        _progress.value = DownloadProgress(isDownloading = true, modelId = model.id)
        val notification = buildNotification(0, 0, model.name)
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
            )
        } catch (e: Exception) {
            Log.e(TAG, "Cannot start foreground service", e)
            _progress.value = DownloadProgress(error = "Couldn't start the download: ${e.localizedMessage}", modelId = model.id)
            stopSelf()
            return
        }

        downloadJob = serviceScope.launch {
            try {
                download(model)
            } catch (e: CancellationException) {
                // Cancelled by the user or the system; nothing to report.
            } catch (e: Exception) {
                if (cancelRequested) {
                    _progress.value = DownloadProgress()
                } else {
                    Log.e(TAG, "Download failed", e)
                    _progress.value = DownloadProgress(error = e.message ?: "Download failed", modelId = model.id)
                }
            } finally {
                downloadCall = null
                finish()
            }
        }
    }

    private suspend fun download(model: JsonModel) {
        val temp = getTempFile(this, model.filename)
        val final = File(getModelDir(this), model.filename)
        if (isModelDownloaded(this, model.filename) && getModelFile(this, model.filename) == final) {
            _progress.value = DownloadProgress(isComplete = true, modelId = model.id)
            return
        }

        // Expected size and checksum, from the LFS pointer headers (best effort).
        val (expectedSize, expectedSha) = fetchExpected(model.downloadUrl)

        var resumeFrom = if (temp.exists()) temp.length() else 0L
        if (expectedSize > 0 && resumeFrom > expectedSize) { temp.delete(); resumeFrom = 0 }

        val request = Request.Builder().url(model.downloadUrl).apply {
            if (resumeFrom > 0) header("Range", "bytes=$resumeFrom-")
        }.build()
        val call = okHttpClient.newCall(request)
        downloadCall = call

        call.execute().use { response ->
            if (response.code == 416 && expectedSize > 0 && resumeFrom == expectedSize) {
                // Already have every byte; fall through to verification.
            } else {
                if (!response.isSuccessful) throw IOException("Server returned HTTP ${response.code}")
                // A 200 to a Range request means the server ignored it: start over instead of appending.
                val append = resumeFrom > 0 && response.code == 206
                if (!append) resumeFrom = 0
                val body = response.body ?: throw IOException("Empty response")
                val total = if (body.contentLength() > 0) body.contentLength() + resumeFrom else expectedSize

                var downloaded = resumeFrom
                var lastTick = System.currentTimeMillis()
                var bytesAtTick = downloaded
                FileOutputStream(temp, append).use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastTick >= 1000) {
                                val speed = ((downloaded - bytesAtTick) * 1000 / (now - lastTick))
                                _progress.value = DownloadProgress(
                                    isDownloading = true, downloadedBytes = downloaded, totalBytes = total, speedBps = speed,
                                    estimatedSecondsRemaining = if (speed > 0 && total > 0) (total - downloaded) / speed else 0L,
                                    modelId = model.id
                                )
                                updateNotification(downloaded, total, model.name)
                                lastTick = now
                                bytesAtTick = downloaded
                            }
                        }
                    }
                }
                if (total > 0 && downloaded != total) throw IOException("Download incomplete (${formatBytes(downloaded)} of ${formatBytes(total)}). Tap Download to resume.")
            }
        }

        // Verify before the file can ever be loaded.
        _progress.value = DownloadProgress(isVerifying = true, downloadedBytes = temp.length(), totalBytes = temp.length(), modelId = model.id)
        if (expectedSize > 0 && temp.length() != expectedSize) {
            temp.delete()
            throw IOException("Downloaded file has the wrong size. Please download again.")
        }
        if (expectedSha != null) {
            val actual = sha256(temp)
            if (!actual.equals(expectedSha, ignoreCase = true)) {
                temp.delete()
                throw IOException("Downloaded file is corrupted (checksum mismatch). Please download again.")
            }
        }
        if (final.exists()) final.delete()
        if (!temp.renameTo(final)) throw IOException("Couldn't save the model file")
        writeMeta(this, model.filename, final.length(), expectedSha)
        runCatching { legacyModelFile(model.filename).takeIf { it.exists() }?.delete() }
        _progress.value = DownloadProgress(isComplete = true, downloadedBytes = final.length(), totalBytes = final.length(), modelId = model.id)
    }

    /** Reads Hugging Face's `x-linked-size` / `x-linked-etag` (SHA-256 of the LFS object) from the redirect response. */
    private fun fetchExpected(url: String): Pair<Long, String?> = try {
        val client = okHttpClient.newBuilder().followRedirects(false).followSslRedirects(false).build()
        client.newCall(Request.Builder().url(url).head().build()).execute().use { r ->
            val size = (r.header("x-linked-size") ?: r.header("content-length").takeIf { r.isSuccessful })?.toLongOrNull() ?: -1L
            val sha = r.header("x-linked-etag")?.trim('"', ' ')?.takeIf { it.length == 64 && it.all { c -> c.isLetterOrDigit() } }
            size to sha
        }
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't read expected size/checksum", e)
        -1L to null
    }

    private suspend fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(1 shl 20).use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun stopTransfer() {
        cancelRequested = true
        downloadCall?.cancel()
        downloadJob?.cancel()
    }

    /** Cancels the download. The partial file is kept so a later download resumes. */
    fun cancelDownload() {
        stopTransfer()
        _progress.value = DownloadProgress()
        finish()
    }

    fun deleteModel(model: JsonModel) {
        if (_progress.value.modelId == model.id && (_progress.value.isDownloading || _progress.value.isVerifying)) cancelDownload()
        deleteModelFiles(this, model.filename)
        _progress.value = DownloadProgress()
    }

    private fun finish() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Model download", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(downloaded: Long, total: Long, modelName: String): Notification {
        val percent = if (total > 0) ((downloaded.toDouble() / total) * 100).toInt() else 0
        val cancelIntent = PendingIntent.getService(
            this, 0, Intent(this, ModelDownloadService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Downloading $modelName")
            .setContentText(if (total > 0) "${formatBytes(downloaded)} / ${formatBytes(total)}" else "Starting…")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setProgress(100, percent, total == 0L)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "Cancel", cancelIntent)
            .build()
    }

    private fun updateNotification(downloaded: Long, total: Long, modelName: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(downloaded, total, modelName))
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
