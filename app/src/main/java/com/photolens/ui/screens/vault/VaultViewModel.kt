package com.photolens.ui.screens.vault

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.photolens.data.local.SettingsDataStore
import com.photolens.data.local.VaultSession
import com.photolens.data.model.AppSettings
import com.photolens.data.model.EncryptionMode
import com.photolens.util.PasswordHasher
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class VaultViewModel @Inject constructor(
    private val vaultSession: VaultSession,
    private val settingsDataStore: SettingsDataStore
) : ViewModel() {

    val unlocked: StateFlow<Boolean> = vaultSession.unlocked

    val settings: StateFlow<AppSettings?> = settingsDataStore.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** True when the vault is unlocked with the PhotoLens password rather than the device lock. */
    fun usesPassword(s: AppSettings): Boolean = s.encryptionMode == EncryptionMode.CUSTOM && s.hasCustomPassword

    fun onDeviceAuthSucceeded() = vaultSession.unlock()

    /** Checks the vault password. Old, weaker hashes are upgraded after a successful check. */
    suspend fun verifyPassword(password: CharArray): Boolean = withContext(Dispatchers.Default) {
        try {
            val s = settingsDataStore.settings.first()
            val hash = s.customPasswordHash ?: return@withContext false
            val salt = s.customPasswordSalt ?: return@withContext false
            val stored = PasswordHasher.HashedPassword(hash, salt, s.customPasswordIterations ?: PasswordHasher.LEGACY_ITERATIONS)
            if (!PasswordHasher.verify(password, stored)) return@withContext false
            if (PasswordHasher.needsRehash(stored)) {
                val upgraded = PasswordHasher.hash(password)
                settingsDataStore.updateSettings {
                    it.copy(customPasswordHash = upgraded.hash, customPasswordSalt = upgraded.salt, customPasswordIterations = upgraded.iterations)
                }
            }
            vaultSession.unlock()
            true
        } finally {
            password.fill('\u0000')
        }
    }

    fun lock() = vaultSession.lock()
}
