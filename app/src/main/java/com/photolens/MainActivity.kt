package com.photolens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import android.os.Environment
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.photolens.data.local.LiteRtLmManager
import com.photolens.data.local.PhotoDescriptionDao
import com.photolens.data.local.SettingsDataStore
import com.photolens.data.model.AccentColor
import com.photolens.data.model.AppSettings
import com.photolens.data.model.AppTheme
import com.photolens.ui.PhotoLensNavGraph
import com.photolens.ui.theme.PhotoLensTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject lateinit var liteRtLmManager: LiteRtLmManager
    @Inject lateinit var settingsDataStore: SettingsDataStore
    // FIX: Inject DAO so we can call resetStuckGenerating on every cold start.
    // Previously this was only called inside RoomDatabase's onCreate/onOpen callback,
    // meaning photos stuck in GENERATING state after a process-kill stayed stuck
    // until the next full DB recreation (which almost never happens).
    @Inject lateinit var photoDescriptionDao: PhotoDescriptionDao

    private val _sharedUri = mutableStateOf<Uri?>(null)
    private val _sharedUris = mutableStateOf<List<Uri>>(emptyList())
    private val _navigateToAsk = mutableStateOf(false)
    private val _navigateToModelConfig = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        handleIntent(intent)

        lifecycleScope.launch {
            try {
                // FIX: Reset any rows stuck in GENERATING on every cold start.
                // If the process was killed mid-inference, those rows would otherwise
                // stay in GENERATING forever and show a spinner that never resolves.
                photoDescriptionDao.resetStuckGenerating()

                val settings = settingsDataStore.settings.first()
                liteRtLmManager.initialize(settings)
            } catch (e: Exception) {
                // Ignore init errors on startup (e.g. model not downloaded yet).
                e.printStackTrace()
            }
        }

        setContent {
            val settings by settingsDataStore.settings.collectAsState(initial = AppSettings())

            PhotoLensTheme(
                appTheme = settings?.theme ?: AppTheme.SYSTEM,
                accentColor = settings?.accentColor ?: AccentColor.DYNAMIC
            ) {
                PhotoLensPermissionGate(
                    settingsDataStore = settingsDataStore,
                    sharedUri = _sharedUri.value,
                    sharedUris = _sharedUris.value,
                    navigateToAsk = _navigateToAsk.value,
                    navigateToModelConfig = _navigateToModelConfig.value
                ) {
                    _sharedUri.value = null
                    _sharedUris.value = emptyList()
                    _navigateToAsk.value = false
                    _navigateToModelConfig.value = false
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        val toAsk = intent.getBooleanExtra("navigate_to_ask", false)
        val toModelConfig = intent.getBooleanExtra("navigate_to_model_config", false)
        _navigateToAsk.value = toAsk
        _navigateToModelConfig.value = toModelConfig

        when (intent.action) {
            Intent.ACTION_VIEW -> {
                intent.data?.let { uri ->
                    lifecycleScope.launch {
                        val localized = withContext(Dispatchers.IO) {
                            com.photolens.util.localizeUri(this@MainActivity, uri)
                        }
                        _sharedUri.value = localized
                    }
                }
            }
            Intent.ACTION_SEND -> {
                if (intent.type?.startsWith("image/") == true) {
                    val streamUri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                    val textUri = intent.getStringExtra(Intent.EXTRA_TEXT)?.let {
                        try { Uri.parse(it) } catch (e: Exception) { null }
                    }
                    (streamUri ?: textUri)?.let { uri ->
                        lifecycleScope.launch {
                            val localized = withContext(Dispatchers.IO) {
                                com.photolens.util.localizeUri(this@MainActivity, uri)
                            }
                            _sharedUri.value = localized
                        }
                    }
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                if (intent.type?.startsWith("image/") == true) {
                    val uris = intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                    if (!uris.isNullOrEmpty()) {
                        lifecycleScope.launch {
                            val localizedList = withContext(Dispatchers.IO) {
                                uris.map { com.photolens.util.localizeUri(this@MainActivity, it) }
                            }
                            _sharedUris.value = localizedList
                        }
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
    sharedUris: List<Uri>,
    navigateToAsk: Boolean,
    navigateToModelConfig: Boolean,
    onSharedUriHandled: () -> Unit
) {
    val permissions = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.READ_MEDIA_IMAGES)
            add(Manifest.permission.READ_MEDIA_VIDEO)
        } else {
            add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            add(Manifest.permission.ACCESS_MEDIA_LOCATION)
        }
    }

    val permissionState = rememberMultiplePermissionsState(permissions)
    val settings by settingsDataStore.settings.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasAllFilesAccess by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Environment.isExternalStorageManager()
            } else {
                true
            }
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasAllFilesAccess = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Environment.isExternalStorageManager()
                } else {
                    true
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(settings?.hasRequestedPermissions) {
        val hasRequested = settings?.hasRequestedPermissions ?: false
        if (!permissionState.allPermissionsGranted && !hasRequested) {
            permissionState.launchMultiplePermissionRequest()
            settingsDataStore.markPermissionRequested()
        }
    }

    val needsAllFilesAccess = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !hasAllFilesAccess

    when {
        permissionState.allPermissionsGranted && !needsAllFilesAccess -> {
            PhotoLensNavGraph(
                sharedUri = sharedUri,
                sharedUris = sharedUris,
                navigateToAsk = navigateToAsk,
                navigateToModelConfig = navigateToModelConfig,
                onSharedUriHandled = onSharedUriHandled
            )
        }
        else -> {
            val isPermanentlyDenied = settings?.hasRequestedPermissions == true &&
                    permissionState.permissions.any { it.status.isPermanentlyDenied() }

            PermissionRationaleScreen(
                isPermanentlyDenied = isPermanentlyDenied,
                needsAllFilesAccess = needsAllFilesAccess,
                onAction = {
                    if (needsAllFilesAccess) {
                        try {
                            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                            context.startActivity(intent)
                        } catch (e: Exception) {
                            val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                            context.startActivity(intent)
                        }
                    } else if (isPermanentlyDenied) {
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
    needsAllFilesAccess: Boolean,
    onAction: () -> Unit
) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(32.dp).semantics { contentDescription = "Permission required screen" },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = if (needsAllFilesAccess) Icons.Default.Folder else Icons.Default.PhotoLibrary,
                contentDescription = null,
                modifier = Modifier.size(72.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(24.dp))
            Text(
                text = if (needsAllFilesAccess) "All Files Access Needed" else "Photos Permission Needed",
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() }
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = when {
                    needsAllFilesAccess -> "PhotoLens needs All Files Access permission to move and secure photos in your collections."
                    isPermanentlyDenied -> "Photos permission was permanently denied. Please open Settings and grant the permission to use PhotoLens."
                    else -> "PhotoLens needs access to your photos to display your gallery and generate AI descriptions."
                },
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = onAction, modifier = Modifier.fillMaxWidth()) {
                Text(if (isPermanentlyDenied || needsAllFilesAccess) "Open Settings" else "Grant Permission")
            }
        }
    }
}
