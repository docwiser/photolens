package com.photolens.data.local

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * In-memory vault lock state. The vault starts locked on every process start and re-locks
 * after the app has been in the background for [AUTO_LOCK_MS].
 */
@Singleton
class VaultSession @Inject constructor() {
    private val _unlocked = MutableStateFlow(false)
    val unlocked: StateFlow<Boolean> = _unlocked.asStateFlow()

    private var backgroundedAt = 0L

    fun unlock() { _unlocked.value = true }
    fun lock() { _unlocked.value = false }

    fun onAppBackgrounded() { backgroundedAt = SystemClock.elapsedRealtime() }

    fun onAppForegrounded() {
        if (backgroundedAt != 0L && SystemClock.elapsedRealtime() - backgroundedAt > AUTO_LOCK_MS) lock()
        backgroundedAt = 0L
    }

    companion object { const val AUTO_LOCK_MS = 60_000L }
}
