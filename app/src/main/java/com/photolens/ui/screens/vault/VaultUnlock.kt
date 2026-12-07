package com.photolens.ui.screens.vault

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photolens.util.authenticate
import kotlinx.coroutines.launch

/**
 * Unlocks the vault with whichever method the user chose: the PhotoLens password, or the device's
 * biometrics / screen lock. Calls [onUnlocked] on success and [onDismiss] otherwise.
 */
@Composable
fun VaultUnlockPrompt(
    title: String = "Unlock vault",
    onUnlocked: () -> Unit,
    onDismiss: () -> Unit,
    viewModel: VaultViewModel = hiltViewModel()
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val unlocked by viewModel.unlocked.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val s = settings ?: return

    LaunchedEffect(Unit) { if (unlocked) onUnlocked() }
    if (unlocked) return

    if (viewModel.usesPassword(s)) {
        PasswordDialog(title, viewModel, onUnlocked, onDismiss)
    } else {
        LaunchedEffect(Unit) {
            val activity = context as? FragmentActivity
            if (activity == null) { onDismiss(); return@LaunchedEffect }
            authenticate(
                activity = activity,
                title = title,
                subtitle = "Confirm it's you to view vault photos",
                onSuccess = { viewModel.onDeviceAuthSucceeded(); onUnlocked() },
                onError = { message ->
                    if (message.isNotBlank()) Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                    onDismiss()
                }
            )
        }
    }
}

@Composable
private fun PasswordDialog(title: String, viewModel: VaultViewModel, onUnlocked: () -> Unit, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun submit() {
        if (password.isEmpty() || checking) return
        checking = true
        scope.launch {
            val ok = viewModel.verifyPassword(password.toCharArray())
            checking = false
            if (ok) { password = ""; onUnlocked() } else error = "Wrong password"
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Lock, contentDescription = null) },
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = password,
                onValueChange = { password = it; error = null },
                label = { Text("Vault password") },
                singleLine = true,
                isError = error != null,
                supportingText = { error?.let { Text(it) } },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(onClick = ::submit, enabled = password.isNotEmpty() && !checking) {
                if (checking) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Text("Unlock")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Placeholder shown instead of vault content while the vault is locked. */
@Composable
fun VaultLockedContent(onUnlock: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text("This content is in your vault", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text("Unlock the vault to view it.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        Button(onClick = onUnlock) { Text("Unlock") }
    }
}
