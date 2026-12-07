package com.photolens.ui.screens.modelconfig

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photolens.data.model.*
import com.photolens.ui.Screen
import com.photolens.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelConfigScreen(
    onBack: () -> Unit,
    onNavigate: (String) -> Unit,
    viewModel: ModelConfigViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scrollState = rememberScrollState()

    var modelToImport by remember { mutableStateOf<JsonModel?>(null) }
    var modelToDelete by remember { mutableStateOf<JsonModel?>(null) }
    var pendingDownload by remember { mutableStateOf<JsonModel?>(null) }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val model = modelToImport
        modelToImport = null
        if (uri != null && model != null) viewModel.importModel(model, uri)
    }

    // The download shows progress in a notification, which needs permission on Android 13+.
    // The download starts either way.
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pendingDownload?.let(viewModel::startDownload)
        pendingDownload = null
    }
    fun download(model: JsonModel) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            pendingDownload = model
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.startDownload(model)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("AI models") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(scrollState)
                .padding(bottom = 32.dp)
        ) {
            SectionHeader("On-device models")
            Text(
                "Models run entirely on your phone. Photos never leave the device. Models are stored privately inside the app and verified after download.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)
            )
            if (uiState.switchingModel) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))

            uiState.models.forEach { modelStatus ->
                ModelItem(
                    status = modelStatus,
                    currentModelId = uiState.settings.currentModelId,
                    systemRamMb = uiState.systemRamMb,
                    onDownload = { download(modelStatus.model) },
                    onCancel = { viewModel.cancelDownload() },
                    onDelete = { modelToDelete = modelStatus.model },
                    onSelect = { viewModel.selectModel(modelStatus.model.id) },
                    onVisitRepo = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(modelStatus.model.baseUrl)))
                    },
                    onContactSupport = { onNavigate(Screen.HelpSupport.route) },
                    onImport = {
                        modelToImport = modelStatus.model
                        filePickerLauncher.launch(arrayOf("*/*"))
                    }
                )
                Spacer(Modifier.height(12.dp))
            }

            modelToDelete?.let { model ->
                AlertDialog(
                    onDismissRequest = { modelToDelete = null },
                    title = { Text("Delete ${model.name}?") },
                    text = { Text("This frees ${model.size}. You can download it again later.") },
                    confirmButton = { TextButton(onClick = { viewModel.deleteModel(model); modelToDelete = null }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
                    dismissButton = { TextButton(onClick = { modelToDelete = null }) { Text("Cancel") } }
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 16.dp))

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.SettingsSuggest, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Text("AI settings", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Response language, length, creativity and other options are in Settings.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { onNavigate(Screen.Settings.route) }, modifier = Modifier.align(Alignment.End)) {
                        Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Go to Settings")
                    }
                }
            }
        }
    }
}

enum class RamWarningType { MINIMUM, RECOMMENDED }

@Composable
fun ModelItem(
    status: ModelStatus,
    currentModelId: String,
    systemRamMb: Int,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onSelect: () -> Unit,
    onVisitRepo: () -> Unit,
    onContactSupport: () -> Unit,
    onImport: () -> Unit
) {
    val model = status.model
    val isSelected = currentModelId == model.id
    val isDownloaded = status.downloadStatus == ModelDownloadStatus.DOWNLOADED
    var showRamWarning by remember { mutableStateOf<RamWarningType?>(null) }

    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        border = if (isSelected) ButtonDefaults.outlinedButtonBorder.copy(
            brush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
            width = 2.dp
        ) else null
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (model.visionSupport) Icons.Default.Image else Icons.Default.Psychology,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(model.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Version: ${model.version} • Size: ${model.size}", style = MaterialTheme.typography.bodySmall)
                }
                if (isDownloaded) {
                    RadioButton(selected = isSelected, onClick = onSelect)
                } else if (isSelected) {
                    Text("Selected", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(model.description, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))

            when (status.downloadStatus) {
                ModelDownloadStatus.DOWNLOADING -> {
                    if (status.isVerifying) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text("Verifying…", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
                    } else {
                        val fraction = if (status.totalBytes > 0) status.downloadedBytes.toFloat() / status.totalBytes else 0f
                        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                        Text(
                            "${formatBytes(status.downloadedBytes)} / ${formatBytes(status.totalBytes)} • ${formatSpeed(status.downloadSpeedBps)} • ${formatEta(status.estimatedSecondsRemaining)}",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
                ModelDownloadStatus.ERROR -> {
                    Text(
                        "Error: ${status.errorMessage}",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                else -> {}
            }

            Spacer(Modifier.height(12.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onVisitRepo, modifier = Modifier.weight(1f)) {
                    Text("Model page", style = MaterialTheme.typography.labelSmall)
                }

                when (status.downloadStatus) {
                    ModelDownloadStatus.NOT_DOWNLOADED, ModelDownloadStatus.ERROR -> {
                        OutlinedButton(
                            onClick = onImport,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Import", style = MaterialTheme.typography.labelSmall)
                        }

                        Button(
                            onClick = {
                                when {
                                    systemRamMb < model.memoryMinRequired -> showRamWarning = RamWarningType.MINIMUM
                                    systemRamMb < model.memoryRecommended -> showRamWarning = RamWarningType.RECOMMENDED
                                    else -> onDownload()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Download", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    ModelDownloadStatus.DOWNLOADING -> {
                        Button(
                            onClick = onCancel,
                            enabled = !status.isVerifying,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                        ) {
                            Text("Cancel", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    ModelDownloadStatus.DOWNLOADED -> {
                        OutlinedButton(
                            onClick = onDelete,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) {
                            Text("Delete", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }

    if (showRamWarning == RamWarningType.MINIMUM) {
        AlertDialog(
            onDismissRequest = { showRamWarning = null },
            title = { Text("Not enough memory") },
            text = { Text("This phone has less memory (RAM) than this model needs, so it would likely crash. Try a smaller model.") },
            confirmButton = { TextButton(onClick = { showRamWarning = null; onContactSupport() }) { Text("Contact Us") } },
            dismissButton = { TextButton(onClick = { showRamWarning = null }) { Text("Understood") } }
        )
    } else if (showRamWarning == RamWarningType.RECOMMENDED) {
        AlertDialog(
            onDismissRequest = { showRamWarning = null },
            title = { Text("Low memory") },
            text = { Text("This phone has less memory than recommended for this model. It may run slowly.") },
            confirmButton = { Button(onClick = { showRamWarning = null; onDownload() }) { Text("Download anyway") } },
            dismissButton = { TextButton(onClick = { showRamWarning = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
    )
}
