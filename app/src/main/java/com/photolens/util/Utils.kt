package com.photolens.util

import android.app.ActivityManager
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.photolens.data.model.JsonModel
import com.photolens.data.model.Photo
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.*

fun formatPhotoDate(timestamp: Long): String {
    val sdf = SimpleDateFormat("MMMM d, yyyy 'at' h:mm a", Locale.getDefault())
    return sdf.format(Date(timestamp))
}

/** SimpleDateFormat is costly to create and not thread-safe: keep one per thread (and locale). */
private val shortDateFormat = object : ThreadLocal<Pair<Locale, SimpleDateFormat>>() {}

fun formatDateShort(timestamp: Long): String {
    val locale = Locale.getDefault()
    val cached = shortDateFormat.get()?.takeIf { it.first == locale }
        ?: (locale to SimpleDateFormat("MMM d, yyyy", locale)).also { shortDateFormat.set(it) }
    return cached.second.format(Date(timestamp))
}

fun formatSpeed(bps: Long): String = when {
    bps >= 1_000_000L -> "%.1f MB/s".format(bps / 1_000_000.0)
    bps >= 1_000L -> "%.1f KB/s".format(bps / 1_000.0)
    else -> "$bps B/s"
}

fun formatBytes(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> "%.2f GB".format(bytes / 1_073_741_824.0)
    bytes >= 1_048_576L -> "%.1f MB".format(bytes / 1_048_576.0)
    bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

fun formatEta(seconds: Long): String = when {
    seconds <= 0L -> "Calculating…"
    seconds < 60 -> "${seconds}s remaining"
    seconds < 3600 -> "${seconds / 60}m ${seconds % 60}s remaining"
    else -> "${seconds / 3600}h ${(seconds % 3600) / 60}m remaining"
}

/** Short label for a photo thumbnail. */
fun photoLabel(photo: Photo): String =
    (if (photo.isVideo) "Video" else "Photo") + ", " + formatDateShort(photo.dateTaken)

/**
 * Makes an untrusted name (from MediaStore or another app's content URI) safe to use as a
 * single file-name component: no path separators, no leading dots, bounded length.
 */
fun sanitizeFileName(raw: String?, fallback: String = "image"): String {
    val cleaned = (raw ?: "")
        .substringAfterLast('/')
        .substringAfterLast('\\')
        .replace(Regex("[^A-Za-z0-9._ -]"), "_")
        .trimStart('.', ' ')
        .take(100)
        .trim()
    return cleaned.ifEmpty { fallback }
}

/** Makes a user-typed album name safe to use as a single folder name. */
fun sanitizeAlbumName(raw: String): String =
    raw.replace(Regex("[/\\\\:*?\"<>|]"), "_").trim().trimStart('.').take(64).ifBlank { "Album" }

fun shareText(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "Share"))
}

/** Starts the system share sheet for already-prepared, shareable `content://` URIs. */
fun launchShare(context: Context, uris: List<Uri>) {
    if (uris.isEmpty()) return
    val intent = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).apply {
            type = context.contentResolver.getType(uris[0]) ?: "image/*"
            putExtra(Intent.EXTRA_STREAM, uris[0])
        }
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
    }
    intent.clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    val chooser = Intent.createChooser(intent, if (uris.size == 1) "Share photo" else "Share ${uris.size} photos")
    if (context !is android.app.Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(chooser)
}

@Volatile private var cachedModels: List<JsonModel>? = null

/** The bundled model catalogue (parsed once per process). */
fun loadModels(context: Context): List<JsonModel> {
    cachedModels?.let { return it }
    val jsonString = context.assets.open("models.json").bufferedReader().use { it.readText() }
    val jsonArray = JSONArray(jsonString)
    val models = (0 until jsonArray.length()).map { i ->
        val obj = jsonArray.getJSONObject(i)
        JsonModel(
            id = obj.getString("id"),
            name = obj.getString("name"),
            version = obj.getString("version"),
            size = obj.getString("size"),
            downloadUrl = obj.getString("downloadUrl"),
            baseUrl = obj.getString("baseUrl"),
            description = obj.getString("description"),
            visionSupport = obj.getBoolean("visionSupport"),
            toolCall = obj.getBoolean("toolCall"),
            memoryMinRequired = obj.getInt("memoryMinRequired"),
            memoryRecommended = obj.getInt("memoryRecommended"),
            preferredBackend = obj.getString("preferredBackend"),
            filename = obj.getString("filename"),
            adapter = obj.optString("adapter", "gemma")
        )
    }
    cachedModels = models
    return models
}

fun currentModel(context: Context, modelId: String): JsonModel {
    val models = loadModels(context)
    return models.find { it.id == modelId } ?: models.first()
}

fun getSystemRam(context: Context): Int {
    val actManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val memInfo = ActivityManager.MemoryInfo()
    actManager.getMemoryInfo(memInfo)
    return (memInfo.totalMem / (1024 * 1024)).toInt() // MB
}
