package com.photolens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.photolens.data.local.MediaConsentBroker
import com.photolens.data.local.MediaFiles
import com.photolens.data.local.SettingsDataStore
import com.photolens.data.local.VaultSession
import com.photolens.data.model.AccentColor
import com.photolens.data.model.AppTheme
import com.photolens.data.repository.PhotoRepository
import com.photolens.ui.ExternalNav
import com.photolens.ui.PhotoLensNavGraph
import com.photolens.ui.theme.PhotoLensTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject lateinit var settingsDataStore: SettingsDataStore
    @Inject lateinit var consentBroker: MediaConsentBroker
    @Inject lateinit var vaultSession: VaultSession
    @Inject lateinit var mediaFiles: MediaFiles
    @Inject lateinit var photoRepository: PhotoRepository

    private val externalNav = mutableStateOf<ExternalNav?>(null)

    /** Shows MediaStore delete/write consent dialogs requested by the data layer. */
    private val consentLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        consentBroker.complete(result.resultCode == Activity.RESULT_OK)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Only a fresh launch handles the intent; after rotation/recreation it was already handled.
        if (savedInstanceState == null) handleIntent(intent)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // A request may have been issued while the activity was being recreated.
                consentBroker.pending?.let { launchConsent(it) }
                consentBroker.requests.collect { launchConsent(it) }
            }
        }

        setContent {
            val settings by settingsDataStore.settings.collectAsState(initial = null)
            PhotoLensTheme(
                appTheme = settings?.theme ?: AppTheme.SYSTEM,
                accentColor = settings?.accentColor ?: AccentColor.DYNAMIC
            ) {
                PermissionGate(settingsDataStore) {
                    PhotoLensNavGraph(
                        externalNav = externalNav.value,
                        onExternalNavHandled = { externalNav.value = null }
                    )
                }
            }
        }
    }

    private fun launchConsent(request: MediaConsentBroker.Request) {
        try {
            consentLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
        } catch (e: Exception) {
            consentBroker.complete(false)
        }
    }

    override fun onStart() {
        super.onStart()
        vaultSession.onAppForegrounded()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) vaultSession.onAppBackgrounded()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /**
     * Opens images shared with or viewed through PhotoLens. Only `content://` image URIs are accepted;
     * each one is copied into private cache right away, because the caller's permission ends with
     * this activity instance.
     */
    private fun handleIntent(intent: Intent) {
        val uris: List<Uri> = when (intent.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }.filter { it.scheme == "content" }
        if (uris.isEmpty()) {
            if (intent.action in setOf(Intent.ACTION_VIEW, Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)) {
                Toast.makeText(this, "That item can't be opened in PhotoLens", Toast.LENGTH_SHORT).show()
            }
            return
        }
        lifecycleScope.launch {
            val photos = uris.take(MAX_SHARED).mapNotNull { uri ->
                val mime = contentResolver.getType(uri)
                if (mime != null && !mime.startsWith("image/")) return@mapNotNull null
                mediaFiles.copyIncoming(uri)?.let { photoRepository.addTransientPhoto(it, mime) }
            }
            externalNav.value = when (photos.size) {
                0 -> { Toast.makeText(this@MainActivity, "Couldn't open the shared image", Toast.LENGTH_SHORT).show(); null }
                1 -> ExternalNav.OpenPhoto(photos.first().id)
                else -> ExternalNav.OpenList(PhotoRepository.SHARED_BUCKET)
            }
        }
    }

    private companion object { const val MAX_SHARED = 50 }
}

/** Media permissions this Android version needs to show the gallery. */
private fun requiredPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO
    ) + (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) arrayOf(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) else emptyArray())
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
}

/**
 * Photo access is enough to use the app: full access, or Android 14's "selected photos" access.
 * Video access is optional. Android 9 and below also need write access for moving/deleting.
 */
private fun hasPhotoAccess(context: android.content.Context): Boolean {
    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    return when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
            granted(Manifest.permission.READ_MEDIA_IMAGES) || granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> granted(Manifest.permission.READ_MEDIA_IMAGES)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> granted(Manifest.permission.READ_EXTERNAL_STORAGE)
        else -> granted(Manifest.permission.READ_EXTERNAL_STORAGE) && granted(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }
}

@Composable
private fun PermissionGate(settingsDataStore: SettingsDataStore, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val activity = context as Activity
    val settings by settingsDataStore.settings.collectAsState(initial = null)
    var hasAccess by remember { mutableStateOf(hasPhotoAccess(context)) }
    val scope = rememberCoroutineScope()

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasAccess = hasPhotoAccess(context)
        scope.launch { settingsDataStore.markPermissionRequested() }
    }

    // Permissions can change in system settings while the app is in the background.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { hasAccess = hasPhotoAccess(context) }

    val s = settings ?: return
    LaunchedEffect(s.hasRequestedPermissions) {
        if (!hasAccess && !s.hasRequestedPermissions) launcher.launch(requiredPermissions())
    }

    if (hasAccess) {
        content()
    } else {
        val permanentlyDenied = s.hasRequestedPermissions && requiredPermissions().none { activity.shouldShowRequestPermissionRationale(it) }
        PermissionRationaleScreen(
            permanentlyDenied = permanentlyDenied,
            onAction = {
                if (permanentlyDenied) {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                } else {
                    launcher.launch(requiredPermissions())
                }
            }
        )
    }
}

@Composable
private fun PermissionRationaleScreen(permanentlyDenied: Boolean, onAction: () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(24.dp))
            Text("Allow access to your photos", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Text(
                text = if (permanentlyDenied)
                    "Photo access is turned off. Open Settings → Permissions → Photos and videos to allow it."
                else
                    "PhotoLens needs access to your photos to show your gallery. You can allow all photos or only the ones you choose.",
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = onAction, modifier = Modifier.fillMaxWidth()) {
                Text(if (permanentlyDenied) "Open Settings" else "Allow access")
            }
        }
    }
}
