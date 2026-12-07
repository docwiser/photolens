package com.photolens.util

import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Shows the system biometric / screen-lock prompt.
 *
 * BIOMETRIC_STRONG | DEVICE_CREDENTIAL is not supported on Android 9–10 (it throws), so older
 * versions use BIOMETRIC_WEAK | DEVICE_CREDENTIAL, which every API level accepts.
 */
fun authenticate(
    activity: FragmentActivity,
    title: String = "Authentication Required",
    subtitle: String = "Confirm your identity to proceed",
    onSuccess: () -> Unit,
    onError: (String) -> Unit = {}
) {
    val authenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        BIOMETRIC_STRONG or DEVICE_CREDENTIAL
    } else {
        BIOMETRIC_WEAK or DEVICE_CREDENTIAL
    }

    when (BiometricManager.from(activity).canAuthenticate(authenticators)) {
        BiometricManager.BIOMETRIC_SUCCESS -> Unit
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED ->
            return onError("Set up a screen lock on your device, or choose a PhotoLens password in Settings, to use the vault.")
        else -> return onError("Device authentication is not available on this device.")
    }

    val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                onError(errString.toString())
            }

            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onSuccess()
            }
        })

    val promptInfo = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setSubtitle(subtitle)
        .setAllowedAuthenticators(authenticators)
        .build()

    prompt.authenticate(promptInfo)
}
