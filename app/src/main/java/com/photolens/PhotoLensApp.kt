package com.photolens

import android.app.Application
import android.content.ComponentCallbacks2
import android.net.Uri
import android.webkit.MimeTypeMap
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.decode.VideoFrameDecoder
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.Options
import com.photolens.data.local.LiteRtLmManager
import com.photolens.data.local.MediaFiles
import com.photolens.data.local.VaultCrypto
import dagger.hilt.android.HiltAndroidApp
import okio.buffer
import okio.source
import java.io.File
import java.util.concurrent.Executors
import javax.inject.Inject

@HiltAndroidApp
class PhotoLensApp : Application(), ImageLoaderFactory {

    @Inject lateinit var vaultCrypto: VaultCrypto
    @Inject lateinit var liteRtLmManager: LiteRtLmManager
    @Inject lateinit var mediaFiles: MediaFiles

    override fun onCreate() {
        super.onCreate()
        // Remove decrypted/converted temporaries left by the previous run.
        Executors.newSingleThreadExecutor().execute { runCatching { mediaFiles.cleanupCaches() } }
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components {
            add(VaultFetcher.Factory(vaultCrypto))
            add(VideoFrameDecoder.Factory())
        }
        .crossfade(true)
        .build()

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // The model takes gigabytes; give it back when the app is in the background or memory is tight.
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) liteRtLmManager.releaseIfIdle()
    }
}

/** Lets Coil display encrypted vault files (`.plv` files in the vault folder), decrypting them in memory. */
private class VaultFetcher(
    private val file: File,
    private val options: Options,
    private val crypto: VaultCrypto
) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val originalName = file.name.removeSuffix(VaultCrypto.EXTENSION)
        val ext = originalName.substringAfterLast('.', "").lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        return SourceResult(
            source = ImageSource(crypto.openDecrypted(file).source().buffer(), options.context),
            mimeType = mime,
            dataSource = DataSource.DISK
        )
    }

    class Factory(private val crypto: VaultCrypto) : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            if (data.scheme != "file") return null
            val path = data.path ?: return null
            if (!path.endsWith(VaultCrypto.EXTENSION)) return null
            return VaultFetcher(File(path), options, crypto)
        }
    }
}
