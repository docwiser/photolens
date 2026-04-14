package com.photolens.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.photolens.data.model.DescriptionState
import com.photolens.data.model.Photo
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

fun buildPhotoContentDescription(photo: Photo): String {
    val dateStr = formatPhotoDate(photo.dateTaken)
    val locationStr = buildLocationString(photo.latitude, photo.longitude)
    val locationPart = if (locationStr.isNotEmpty()) ", $locationStr" else ""
    val categories = if (photo.categories.isNotEmpty()) "Categories: ${photo.categories.joinToString()}. " else ""

    return when (photo.descriptionState) {
        DescriptionState.NOT_GENERATED ->
            "Photo taken on $dateStr$locationPart. Description not generated"
        DescriptionState.GENERATING ->
            "Photo taken on $dateStr$locationPart. Description generating"
        DescriptionState.GENERATED -> {
            val mainDesc = photo.description ?: ""
            if (mainDesc.isNotBlank()) {
                "Photo. $mainDesc $categories$dateStr$locationPart"
            } else {
                "Photo. $categories$dateStr$locationPart"
            }
        }
        DescriptionState.ERROR ->
            "Photo taken on $dateStr$locationPart. Description failed"
    }
}

fun buildLocationString(lat: Double?, lon: Double?): String {
    // For actual reverse geocoding you'd use a Geocoder, but keep it lightweight
    return if (lat != null && lon != null) "Location available" else ""
}

fun sharePhoto(context: Context, uri: Uri) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/*"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Share photo"))
}

fun sharePhotos(context: Context, uris: List<Uri>) {
    if (uris.isEmpty()) return
    if (uris.size == 1) {
        sharePhoto(context, uris[0])
        return
    }
    val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
        type = "image/*"
        putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Share ${uris.size} photos"))
}

fun shareText(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "Share description"))
}
