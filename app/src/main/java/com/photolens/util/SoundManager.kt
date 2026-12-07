package com.photolens.util

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import com.photolens.data.local.SettingsDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SoundManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsDataStore: SettingsDataStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Only touched on the main thread. */
    private var mediaPlayer: MediaPlayer? = null

    /**
     * Bumped by every start/stop. A start whose generation is no longer current when it is about to
     * create the player (because a stop happened while settings were loading) does nothing, so the
     * loop can never outlive the operation it belongs to.
     */
    private val loopGeneration = AtomicInteger(0)

    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        ).build()

    private val sounds = mutableMapOf<String, Int>()

    init {
        loadSound("reply", "sounds/reply.mp3")
        loadSound("success", "sounds/success.mp3")
        loadSound("delete", "sounds/delete.mp3")
    }

    private fun loadSound(name: String, path: String) {
        try {
            context.assets.openFd(path).use { afd -> sounds[name] = soundPool.load(afd, 1) }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load sound $path", e)
        }
    }

    fun playSound(name: String) {
        val soundId = sounds[name] ?: return
        scope.launch {
            val settings = settingsDataStore.settings.first()
            val shouldPlay = when (name) {
                "reply" -> settings.playSoundOnReply
                "success" -> settings.playSoundOnGenerated
                "delete" -> settings.playSoundOnDelete
                else -> true
            }
            if (shouldPlay) soundPool.play(soundId, 1f, 1f, 1, 0, 1f)
        }
    }

    fun startProcessingLoop() {
        val generation = loopGeneration.incrementAndGet()
        scope.launch {
            releasePlayer()
            if (!settingsDataStore.settings.first().playLoopDuringGeneration) return@launch
            if (loopGeneration.get() != generation) return@launch
            try {
                val player = withContext(Dispatchers.IO) {
                    context.assets.openFd("sounds/processing.mp3").use { afd ->
                        MediaPlayer().apply {
                            setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                            isLooping = true
                            prepare()
                        }
                    }
                }
                if (loopGeneration.get() != generation) { player.release(); return@launch }
                mediaPlayer = player
                player.start()
            } catch (e: Exception) {
                Log.w(TAG, "Processing loop failed", e)
            }
        }
    }

    fun stopProcessingLoop() {
        loopGeneration.incrementAndGet()
        scope.launch { releasePlayer() }
    }

    private fun releasePlayer() {
        val player = mediaPlayer ?: return
        mediaPlayer = null
        try { player.stop() } catch (_: Exception) {}
        player.release()
    }

    fun performHapticFeedback() {
        scope.launch {
            val settings = settingsDataStore.settings.first()
            if (!settings.enableHapticFeedback) return@launch
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (!vibrator.hasVibrator()) return@launch
            val amplitude = (settings.hapticSensitivity * 255).toInt().coerceIn(1, 255)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(40, amplitude))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(40)
            }
        }
    }

    companion object { private const val TAG = "SoundManager" }
}
