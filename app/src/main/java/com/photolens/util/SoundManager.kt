package com.photolens.util

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.photolens.data.local.SettingsDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SoundManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsDataStore: SettingsDataStore
) {
    private var mediaPlayer: MediaPlayer? = null
    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(5)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        ).build()

    private val sounds = mutableMapOf<String, Int>()

    init {
        loadSounds()
    }

    private fun loadSounds() {
        loadSound("reply", "sounds/reply.mp3")
        loadSound("success", "sounds/success.mp3")
        loadSound("delete", "sounds/delete.mp3")
        loadSound("page", "sounds/page.mp3")
    }

    private fun loadSound(name: String, path: String) {
        try {
            sounds[name] = soundPool.load(context.assets.openFd(path), 1)
        } catch (e: Exception) {
            android.util.Log.w("SoundManager", "Failed to load sound: $path - ${e.message}")
        }
    }

    fun playSound(name: String) {
        val soundId = sounds[name] ?: return
        
        CoroutineScope(Dispatchers.IO).launch {
            val settings = settingsDataStore.settings.first()
            val shouldPlay = when(name) {
                "reply" -> settings.playSoundOnReply
                "success" -> settings.playSoundOnGenerated
                "delete" -> settings.playSoundOnDelete
                "page" -> true // Always play page turn if requested by reader
                else -> true
            }
            
            if (shouldPlay) {
                soundPool.play(soundId, 1f, 1f, 1, 0, 1f)
            }
        }
    }

    fun startProcessingLoop() {
        stopProcessingLoop()
        CoroutineScope(Dispatchers.IO).launch {
            val settings = settingsDataStore.settings.first()
            if (settings.playLoopDuringGeneration) {
                try {
                    val afd = context.assets.openFd("sounds/processing.mp3")
                    withContext(Dispatchers.Main) {
                        mediaPlayer = MediaPlayer().apply {
                            setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                            isLooping = true
                            prepare()
                            start()
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    fun stopProcessingLoop() {
        mediaPlayer?.stop()
        mediaPlayer?.release()
        mediaPlayer = null
    }

    fun performHapticFeedback() {
        CoroutineScope(Dispatchers.IO).launch {
            val settings = settingsDataStore.settings.first()
            if (!settings.enableHapticFeedback) return@launch

            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vibratorManager.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }

            if (vibrator.hasVibrator()) {
                val amplitude = (settings.hapticSensitivity * 255).toInt().coerceIn(1, 255)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createOneShot(50, amplitude))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(50)
                }
            }
        }
    }
}