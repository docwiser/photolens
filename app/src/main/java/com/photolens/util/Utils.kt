package com.photolens.util

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.photolens.data.model.AppSettings
import com.photolens.data.model.DescriptionState
import com.photolens.data.model.JsonModel
import com.photolens.data.model.Photo
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*

fun formatPhotoDate(timestamp: Long): String {
    val sdf = SimpleDateFormat("MMMM d, yyyy 'at' h:mm a", Locale.getDefault())
    return sdf.format(Date(timestamp))
}

fun formatDateShort(timestamp: Long): String {
    val sdf = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
    return sdf.format(Date(timestamp))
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

fun stripMarkdown(text: String?): String {
    if (text.isNullOrBlank()) return ""
    var result = text
    
    // Remove code blocks
    result = result.replace(Regex("""```[a-zA-Z]*\n?([\s\S]*?)```"""), "$1")
    
    // Remove accordions: {(Title)(Content)} -> Title: Content
    result = result.replace(Regex("""\{\((.*?)\)\((.*?)\)\}""", RegexOption.DOT_MATCHES_ALL), "$1: $2")
    
    // Remove images: ![alt](url) -> alt
    result = result.replace(Regex("""!\[(.*?)]\((.*?)\)"""), "$1")
    
    // Remove links: [text](url) -> text
    result = result.replace(Regex("""\[(.*?)]\((.*?)\)"""), "$1")
    
    // Remove headers: # text -> text
    result = result.replace(Regex("""(?m)^#{1,6}\s+(.*)"""), "$1")
    
    // Remove list markers at the start of lines: - item or * item or 1. item
    result = result.replace(Regex("""(?m)^[\s]*[-*+]\s+(.*)"""), "$1")
    result = result.replace(Regex("""(?m)^[\s]*\d+\.\s+(.*)"""), "$1")
    
    // Remove bold/italic: **text** or __text__ -> text, *text* or _text_ -> text
    result = result.replace(Regex("""\*\*(.*?)\*\*"""), "$1")
    result = result.replace(Regex("""__(.*?)__"""), "$1")
    result = result.replace(Regex("""\*(.*?)\*"""), "$1")
    result = result.replace(Regex("""_(.*?)_"""), "$1")
    
    // Remove strikethrough: ~~text~~ -> text
    result = result.replace(Regex("""~~(.*?)~~"""), "$1")
    
    // Remove inline code: `text` -> text
    result = result.replace(Regex("""`(.*?)`"""), "$1")
    
    // Remove horizontal rules
    result = result.replace(Regex("""(?m)^[\s]*[-*_]{3,}[\s]*$"""), "")
    
    return result.trim()
}

fun buildPhotoContentDescription(photo: Photo): String {
    val datetime = formatPhotoDate(photo.dateTaken)
    val collectionOrDevice = if (photo.bucketName.isNotBlank()) photo.bucketName else android.os.Build.MODEL
    val location = buildLocationString(photo.latitude, photo.longitude)
    val locationPart = if (location.isNotEmpty()) " at $location" else ""
    
    return when (photo.descriptionState) {
        DescriptionState.NOT_GENERATED -> 
            "Photo taken at $datetime in $collectionOrDevice$locationPart. description not generated"
        DescriptionState.GENERATING -> {
            val partial = stripMarkdown(photo.description ?: "")
            if (partial.isNotBlank()) "Photo taken at $datetime in $collectionOrDevice$locationPart. description generating: $partial"
            else "Photo taken at $datetime in $collectionOrDevice$locationPart. description generating"
        }
        DescriptionState.ERROR -> 
            "Photo taken at $datetime in $collectionOrDevice$locationPart. error"
        DescriptionState.GENERATED -> {
            val desc = stripMarkdown(photo.description ?: "")
            "photo. $desc $datetime in $collectionOrDevice$locationPart"
        }
    }
}

fun buildLocationString(lat: Double?, lon: Double?): String {
    return if (lat != null && lon != null) "location available" else ""
}

fun localizeUri(context: Context, uri: Uri): Uri {
    if (uri.scheme == "file") return uri
    
    try {
        val tempFile = File(context.cacheDir, "local_${System.currentTimeMillis()}_${uri.lastPathSegment ?: "image"}.jpg")
        context.contentResolver.openInputStream(uri)?.use { input ->
            tempFile.outputStream().use { output ->
                input.copyTo(output)
            }
        }
        return Uri.fromFile(tempFile)
    } catch (e: Exception) {
        e.printStackTrace()
        return uri
    }
}

fun sharePhoto(context: Context, uri: Uri, settings: AppSettings? = null) {
    val needsProcessing = settings != null && (
            settings.removeLocationOnShare || 
            settings.removeMetadataOnShare || 
            (settings.convertHeifToJpeg && isHeif(context, uri))
    )

    val finalUri = if (needsProcessing) {
        prepareSecurePhoto(context, uri, settings!!)
    } else {
        uri
    }

    val intent = Intent(Intent.ACTION_SEND).apply {
        type = if (needsProcessing || isHeif(context, uri)) "image/jpeg" else "image/*"
        putExtra(Intent.EXTRA_STREAM, finalUri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Share photo"))
}

fun sharePhotos(context: Context, uris: List<Uri>, settings: AppSettings? = null) {
    if (uris.isEmpty()) return
    if (uris.size == 1) {
        sharePhoto(context, uris[0], settings)
        return
    }

    val anyHeif = uris.any { isHeif(context, it) }
    val needsProcessing = settings != null && (
            settings.removeLocationOnShare || 
            settings.removeMetadataOnShare || 
            (settings.convertHeifToJpeg && anyHeif)
    )

    val finalUris = if (needsProcessing) {
        uris.map { 
            if (settings!!.removeLocationOnShare || settings.removeMetadataOnShare || (settings.convertHeifToJpeg && isHeif(context, it))) {
                prepareSecurePhoto(context, it, settings)
            } else {
                it
            }
        }
    } else {
        uris
    }

    val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
        type = "image/*"
        putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(finalUris))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Share ${uris.size} photos"))
}

private fun isHeif(context: Context, uri: Uri): Boolean {
    val type = context.contentResolver.getType(uri) ?: ""
    return type.contains("heif", ignoreCase = true) || type.contains("heic", ignoreCase = true)
}

private fun prepareSecurePhoto(context: Context, uri: Uri, settings: AppSettings): Uri {
    try {
        val tempFile = File(context.cacheDir, "shared_${System.currentTimeMillis()}_${uri.lastPathSegment}.jpg")
        val options = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        context.contentResolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, options)
        }

        val maxDimension = 1024
        var inSampleSize = 1
        if (options.outHeight > maxDimension || options.outWidth > maxDimension) {
            val halfHeight = options.outHeight / 2
            val halfWidth = options.outWidth / 2
            while (halfHeight / inSampleSize >= maxDimension && halfWidth / inSampleSize >= maxDimension) {
                inSampleSize *= 2
            }
        }

        val decodeOptions = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
        }
        val bitmap = context.contentResolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, decodeOptions)
        }

        if (bitmap != null) {
            FileOutputStream(tempFile).use { output ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, output)
            }
        } else {
            return uri
        }

        val exif = try { ExifInterface(tempFile.absolutePath) } catch (e: Exception) { null }
        
        if (exif != null) {
            if (settings.removeLocationOnShare) {
                exif.setLatLong(0.0, 0.0)
                exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE, null)
                exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE, null)
                exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, null)
                exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, null)
            }
            
            if (settings.removeMetadataOnShare) {
                exif.setAttribute(ExifInterface.TAG_MAKE, null)
                exif.setAttribute(ExifInterface.TAG_MODEL, null)
                exif.setAttribute(ExifInterface.TAG_SOFTWARE, null)
                exif.setAttribute(ExifInterface.TAG_ARTIST, null)
                exif.setAttribute(ExifInterface.TAG_COPYRIGHT, null)
                exif.setAttribute(ExifInterface.TAG_EXPOSURE_TIME, null)
                exif.setAttribute(ExifInterface.TAG_F_NUMBER, null)
                exif.setAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS, null)
                exif.setAttribute(ExifInterface.TAG_DATETIME, null)
                exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, null)
                exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, null)
            }
            
            exif.saveAttributes()
        }
        return FileProvider.getUriForFile(context, "${context.packageName}.provider", tempFile)
    } catch (e: Exception) {
        e.printStackTrace()
        return uri
    }
}

fun shareText(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "Share description"))
}

fun loadModels(context: Context): List<JsonModel> {
    val jsonString = context.assets.open("models.json").bufferedReader().use { it.readText() }
    val jsonArray = JSONArray(jsonString)
    val models = mutableListOf<JsonModel>()
    for (i in 0 until jsonArray.length()) {
        val obj = jsonArray.getJSONObject(i)
        models.add(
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
        )
    }
    return models
}

fun getSystemRam(context: Context): Int {
    val actManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val memInfo = ActivityManager.MemoryInfo()
    actManager.getMemoryInfo(memInfo)
    return (memInfo.totalMem / (1024 * 1024)).toInt() // MB
}
