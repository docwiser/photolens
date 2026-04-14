package com.photolens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.accompanist.permissions.*
import androidx.lifecycle.lifecycleScope
import com.photolens.data.local.LiteRtLmManager
import com.photolens.data.local.SettingsDataStore
import com.photolens.ui.PhotoLensNavGraph
import com.photolens.ui.theme.PhotoLensTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var liteRtLmManager: LiteRtLmManager
    @Inject lateinit var settingsDataStore: SettingsDataStore

    private val _sharedUri = mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        handleIntent(intent)

        lifecycleScope.launch {
            try {
                val settings = settingsDataStore.settings.first()
                liteRtLmManager.initialize(
                    settings.aiBackend,
                    settings.temperature,
                    settings.topP,
                    settings.topK
                )
            } catch (e: Exception) {
                // Ignore initialization errors on startup (e.g. model not downloaded yet)
                e.printStackTrace()
            }
        }

        setContent {
            PhotoLensTheme {
                PhotoLensPermissionGate(settingsDataStore, _sharedUri.value) {
                    _sharedUri.value = null // Clear after navigation
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                intent.data?.let { _sharedUri.value = it }
            }
            Intent.ACTION_SEND -> {
                if (intent.type?.startsWith("image/") == true) {
                    (intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: 
                     intent.getParcelableExtra<Uri>(Intent.EXTRA_TEXT))?.let { 
                        _sharedUri.value = it 
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalPermissionsApi::class)
private fun PermissionStatus.isPermanentlyDenied(): Boolean {
    return this is PermissionStatus.Denied && !shouldShowRationale
}

@OptIn(ExperimentalPermissionsApi::class)
@Composable
private fun PhotoLensPermissionGate(
    settingsDataStore: SettingsDataStore,
    sharedUri: Uri?,
    onSharedUriHandled: () -> Unit
) {
    val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        listOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO
        )
    } else {
        listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    val permissionState = rememberMultiplePermissionsState(permissions)
    val settings by settingsDataStore.settings.collectAsState(initial = null)
    val scope = rememberCoroutineScope()

    // Auto-request on first launch
    LaunchedEffect(settings?.hasRequestedPermissions) {
        val hasRequested = settings?.hasRequestedPermissions ?: false
        if (!permissionState.allPermissionsGranted && !hasRequested) {
            permissionState.launchMultiplePermissionRequest()
            settingsDataStore.markPermissionRequested()
        }
    }

    when {
        permissionState.allPermissionsGranted -> {
            PhotoLensNavGraph(sharedUri, onSharedUriHandled)
        }
        else -> {
            val context = LocalContext.current
            val isPermanentlyDenied = settings?.hasRequestedPermissions == true && 
                    permissionState.permissions.any { it.status.isPermanentlyDenied() }

            PermissionRationaleScreen(
                isPermanentlyDenied = isPermanentlyDenied,
                onAction = {
                    if (isPermanentlyDenied) {
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", context.packageName, null)
                        }
                        context.startActivity(intent)
                    } else {
                        permissionState.launchMultiplePermissionRequest()
                        scope.launch { settingsDataStore.markPermissionRequested() }
                    }
                }
            )
        }
    }
}

@Composable
private fun PermissionRationaleScreen(
    isPermanentlyDenied: Boolean,
    onAction: () -> Unit
) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp)
                .semantics { contentDescription = "Permission required screen" },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                Icons.Default.PhotoLibrary,
                contentDescription = null,
                modifier = Modifier.size(72.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(24.dp))
            Text(
                "Photos Permission Needed",
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() }
            )
            Spacer(Modifier.height(12.dp))
            Text(
                if (isPermanentlyDenied) {
                    "Photos permission was permanently denied. Please open Settings and grant the permission to use PhotoLens."
                } else {
                    "PhotoLens needs access to your photos to display your gallery and generate AI descriptions."
                },
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = onAction,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (isPermanentlyDenied) "Open Settings" else "Grant Permission")
            }
        }
    }
}

