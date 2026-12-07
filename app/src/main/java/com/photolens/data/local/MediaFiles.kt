package com.photolens.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.photolens.data.model.AppSettings
import com.photolens.util.sanitizeFileName
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** An image file prepared for the AI model. [temporary] files must be deleted after use. */
data class AiImage(val file: File, val temporary: Boolean) {
    val uri: Uri get() = Uri.fromFile(file)
    fun release() { if (temporary) file.delete() }
}

/**
 * All byte-level access to photos: vault-aware reading, AI image preparation, share-file
 * preparation, incoming-share copies and cache housekeeping.
 */
@Singleton
class MediaFiles @Inject constructor(
    @ApplicationContext private val context: Context,
    private val vaultCrypto: VaultCrypto
) {
    private val aiDir get() = File(context.cacheDir, "ai").apply { mkdirs() }
    private val shareDir get() = File(context.cacheDir, "share").apply { mkdirs() }
    private val incomingDir get() = File(context.cacheDir, "incoming").apply { mkdirs() }
    val cameraDir: File get() = File(context.cacheDir, "camera").apply { mkdirs() }

    /** Non-vault AI conversions, reused for the life of the process. */
    private val aiCache = ConcurrentHashMap<String, File>()

    fun isVaultUri(uri: Uri): Boolean =
        uri.scheme == "file" && uri.path?.endsWith(VaultCrypto.EXTENSION) == true

    /** Opens the photo's *plaintext* bytes, decrypting vault files transparently. */
    fun openInputStream(uri: Uri): InputStream? = when {
        isVaultUri(uri) -> vaultCrypto.openDecrypted(File(uri.path!!))
        uri.scheme == "file" -> uri.path?.let { File(it).takeIf(File::exists)?.inputStream() }
        else -> context.contentResolver.openInputStream(uri)
    }

    // ── AI input ────────────────────────────────────────────────────────────────

    /**
     * Produces a downscaled, upright JPEG the model can read directly from disk.
     * Videos contribute their first frame. Vault photos are decrypted into a temporary file that
     * the caller must [AiImage.release]; everything else is cached for the process lifetime.
     */
    suspend fun prepareAiImage(uri: Uri, mimeType: String? = null): AiImage = withContext(Dispatchers.IO) {
        val vault = isVaultUri(uri)
        val key = uri.toString()
        if (!vault) aiCache[key]?.takeIf { it.exists() }?.let { return@withContext AiImage(it, temporary = false) }

        val out = File(aiDir, "ai_${System.nanoTime()}.jpg")
        val bitmap = decodeForAi(uri, mimeType)
            ?: throw IllegalArgumentException("This file can't be read as an image.")
        try {
            out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        } finally {
            bitmap.recycle()
        }
        if (!vault) aiCache[key] = out
        AiImage(out, temporary = vault)
    }

    private fun decodeForAi(uri: Uri, mimeType: String?): Bitmap? {
        val isVideo = mimeType?.startsWith("video/") == true
        if (isVideo) return videoFrame(uri)?.let { scaleDown(it, AI_MAX_DIMENSION) }

        val bitmap = decodeSampled(uri, AI_MAX_DIMENSION) ?: return videoFrame(uri)?.let { scaleDown(it, AI_MAX_DIMENSION) }
        val orientation = try {
            openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
        } catch (_: Exception) { null } ?: ExifInterface.ORIENTATION_NORMAL
        return applyOrientation(bitmap, orientation)
    }

    private fun decodeSampled(uri: Uri, maxDimension: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxDimension && bounds.outHeight / (sample * 2) >= maxDimension) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    private fun videoFrame(uri: Uri): Bitmap? {
        val retriever = MediaMetadataRetriever()
        var temp: File? = null
        return try {
            if (isVaultUri(uri)) {
                temp = File(aiDir, "vid_${System.nanoTime()}").also { f -> f.outputStream().use { vaultCrypto.decryptTo(File(uri.path!!), it) } }
                retriever.setDataSource(temp.absolutePath)
            } else if (uri.scheme == "file") {
                retriever.setDataSource(uri.path)
            } else {
                retriever.setDataSource(context, uri)
            }
            retriever.getFrameAtTime(0)
        } catch (e: Exception) {
            Log.w(TAG, "No video frame for $uri", e)
            null
        } finally {
            retriever.release()
            temp?.delete()
        }
    }

    private fun scaleDown(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val largest = maxOf(bitmap.width, bitmap.height)
        if (largest <= maxDimension) return bitmap
        val scale = maxDimension.toFloat() / largest
        val scaled = Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true)
        if (scaled != bitmap) bitmap.recycle()
        return scaled
    }

    private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.preScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.preScale(-1f, 1f) }
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated != bitmap) bitmap.recycle()
        return rotated
    }

    fun forgetAiCache(uri: Uri) { aiCache.remove(uri.toString())?.delete() }

    // ── Sharing ─────────────────────────────────────────────────────────────────

    /**
     * Turns photo URIs into URIs another app can open. MediaStore URIs are shared as-is unless
     * metadata stripping / HEIF conversion is on. `file://` URIs (vault, incoming shares) are
     * always copied into the share cache and exposed through the FileProvider, since raw file
     * URIs crash with FileUriExposedException.
     */
    suspend fun prepareShareUris(
        uris: List<Uri>,
        settings: AppSettings?,
        mimeTypes: List<String?> = emptyList(),
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): List<Uri> =
        withContext(Dispatchers.IO) {
            uris.mapIndexedNotNull { index, uri ->
                ensureActive()
                try {
                    prepareShareUri(uri, settings, mimeTypes.getOrNull(index))
                } catch (e: Exception) {
                    Log.e(TAG, "Could not prepare $uri for sharing", e)
                    null
                } finally {
                    onProgress(index + 1, uris.size)
                }
            }
        }

    private fun prepareShareUri(uri: Uri, settings: AppSettings?, mimeType: String?): Uri {
        val type = mimeType ?: if (uri.scheme == "content") context.contentResolver.getType(uri) else null
        val isVideo = type?.startsWith("video/") == true
        val isHeif = type?.contains("heif", true) == true || type?.contains("heic", true) == true
        val stripMetadata = settings != null && (settings.removeLocationOnShare || settings.removeMetadataOnShare)
        val reencode = !isVideo && (stripMetadata || (settings?.convertHeifToJpeg == true && isHeif))

        if (!reencode && uri.scheme == "content") return uri

        val baseName = sanitizeFileName(uri.lastPathSegment?.removeSuffix(VaultCrypto.EXTENSION)?.substringAfter('_'), "photo")
        if (!reencode) {
            val out = File(shareDir, "${System.nanoTime()}_$baseName")
            openInputStream(uri)?.use { input -> out.outputStream().use { input.copyTo(it) } }
                ?: throw java.io.IOException("Cannot read $uri")
            return FileProvider.getUriForFile(context, "${context.packageName}.provider", out)
        }

        // Re-encoding at full resolution drops every EXIF tag (location, device, timestamps),
        // and orientation is baked into the pixels so the result still displays upright.
        val bitmap = decodeSampled(uri, SHARE_MAX_DIMENSION) ?: throw java.io.IOException("Cannot decode $uri")
        val orientation = try {
            openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
        } catch (_: Exception) { null } ?: ExifInterface.ORIENTATION_NORMAL
        val upright = applyOrientation(bitmap, orientation)
        val out = File(shareDir, "${System.nanoTime()}_${baseName.substringBeforeLast('.')}.jpg")
        try {
            out.outputStream().use { upright.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        } finally {
            upright.recycle()
        }
        return FileProvider.getUriForFile(context, "${context.packageName}.provider", out)
    }

    // ── Incoming shares ─────────────────────────────────────────────────────────

    /**
     * Copies an image another app shared with us into private cache (their URI grant ends with
     * the Activity). Returns null for anything that isn't a readable content:// URI.
     */
    suspend fun copyIncoming(uri: Uri): Uri? = withContext(Dispatchers.IO) {
        if (uri.scheme != "content") return@withContext null
        try {
            val name = sanitizeFileName(uri.lastPathSegment, "shared_image")
            val out = File(incomingDir, "${System.nanoTime()}_$name")
            context.contentResolver.openInputStream(uri)?.use { input -> out.outputStream().use { input.copyTo(it) } }
                ?: return@withContext null
            Uri.fromFile(out)
        } catch (e: Exception) {
            Log.w(TAG, "Could not read shared image $uri", e)
            null
        }
    }

    fun isIncomingCopy(uri: Uri): Boolean =
        uri.scheme == "file" && uri.path?.startsWith(incomingDir.absolutePath) == true

    // ── Housekeeping ────────────────────────────────────────────────────────────

    /** Deletes temporary decrypted/converted/shared files. Called once per cold start. */
    fun cleanupCaches() {
        listOf(aiDir, shareDir, incomingDir, cameraDir).forEach { dir -> dir.listFiles()?.forEach { it.deleteRecursively() } }
        // Files written by older versions directly into cacheDir.
        context.cacheDir.listFiles()?.filter {
            it.isFile && (it.name.startsWith("converted_") || it.name.startsWith("shared_") ||
                it.name.startsWith("local_") || it.name.startsWith("temp_photo_") || it.name.startsWith("temp_screenshot"))
        }?.forEach { it.delete() }
        aiCache.clear()
    }

    companion object {
        private const val TAG = "MediaFiles"
        private const val AI_MAX_DIMENSION = 1024
        private const val SHARE_MAX_DIMENSION = 4096
    }
}
