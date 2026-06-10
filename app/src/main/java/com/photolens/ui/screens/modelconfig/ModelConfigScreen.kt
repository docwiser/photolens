package com.photolens.ui.screens.modelconfig

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photolens.data.model.*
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
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null && modelToImport != null) {
            viewModel.importModel(modelToImport!!, uri)
            modelToImport = null
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Models manager") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.semantics { contentDescription = "Back" }
                    ) {
                        Icon(Icons.Default.ArrowBack, contentDescription = null)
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
            SectionHeader("Available AI Models")

            uiState.models.forEach { modelStatus ->
                ModelItem(
                    status = modelStatus,
                    currentModelId = uiState.settings.currentModelId,
                    systemRamMb = uiState.systemRamMb,
                    onDownload = { viewModel.startDownload(modelStatus.model) },
                    onCancel = { viewModel.cancelDownload() },
                    onDelete = { viewModel.deleteModel(modelStatus.model) },
                    onSelect = { viewModel.selectModel(modelStatus.model.id) },
                    onVisitRepo = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(modelStatus.model.baseUrl)))
                    },
                    onContactSupport = { onNavigate("help_support") },
                    onImport = {
                        modelToImport = modelStatus.model
                        filePickerLauncher.launch("*/*")
                    }
                )
                Spacer(Modifier.height(12.dp))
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
                        Text("AI Parameters & Configurations", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("To manage AI parameters like temperature, top-p, and top-k, please go to Settings > AI settings.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { onNavigate("settings") }, modifier = Modifier.align(Alignment.End)) {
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
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(model.description, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))

            // FIX: Download progress now has a Polite live region so TalkBack announces
            // the percentage, speed, and ETA as they update — without the user having to
            // navigate focus to the progress indicator manually.
            when (status.downloadStatus) {
                ModelDownloadStatus.DOWNLOADING -> {
                    val fraction = if (status.totalBytes > 0) status.downloadedBytes.toFloat() / status.totalBytes else 0f
                    val pct = (fraction * 100).toInt()
                    val speedStr = formatSpeed(status.downloadSpeedBps)
                    val etaStr = formatEta(status.estimatedSecondsRemaining)
                    val progressLabel = "$pct% downloaded. $speedStr. $etaStr"

                    Column(
                        modifier = Modifier.semantics {
                            // FIX: Live region — TalkBack reads this automatically on update.
                            liveRegion = LiveRegionMode.Polite
                            contentDescription = progressLabel
                        }
                    ) {
                        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                        Text(
                            "${formatBytes(status.downloadedBytes)} / ${formatBytes(status.totalBytes)} • $speedStr",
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
                    Text("Visit Repo", style = MaterialTheme.typography.labelSmall)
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
            title = { Text("Insufficient RAM") },
            text = { Text("Your device doesn't have enough RAM to run this model. Please try a smaller model or contact us for support.") },
            confirmButton = { TextButton(onClick = { showRamWarning = null; onContactSupport() }) { Text("Contact Us") } },
            dismissButton = { TextButton(onClick = { showRamWarning = null }) { Text("Understood") } }
        )
    } else if (showRamWarning == RamWarningType.RECOMMENDED) {
        AlertDialog(
            onDismissRequest = { showRamWarning = null },
            title = { Text("Low RAM Warning") },
            text = { Text("Your device has low RAM recommended for this model. If you download and run this model, your device may slow down.") },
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
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() }
    )
}
