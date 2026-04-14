package com.photolens.ui.screens.modelconfig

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
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photolens.data.model.Backend
import com.photolens.data.model.ModelDownloadStatus
import com.photolens.util.*
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelConfigScreen(
    onBack: () -> Unit,
    viewModel: ModelConfigViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val model = uiState.modelInfo
    val settings = uiState.settings
    val progress = uiState.downloadProgress

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("AI Model Configuration") },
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
                .verticalScroll(rememberScrollState())
                .padding(bottom = 32.dp)
        ) {

            // ---- Model Info Card ----
            ModelInfoCard(model = model)

            Spacer(Modifier.height(16.dp))

            // ---- Download Section ----
            when (model.downloadStatus) {
                ModelDownloadStatus.NOT_DOWNLOADED -> PreDownloadSection(onDownload = viewModel::startDownload)
                ModelDownloadStatus.DOWNLOADING -> DownloadingSection(
                    progress = progress,
                    onCancel = viewModel::cancelDownload
                )
                ModelDownloadStatus.DOWNLOADED -> DownloadedSection(onDelete = viewModel::deleteModel)
                ModelDownloadStatus.ERROR -> ErrorSection(
                    error = model.errorMessage ?: "Unknown error",
                    onRetry = viewModel::startDownload
                )
            }

            // ---- AI Settings (only shown when model downloaded) ----
            if (model.downloadStatus == ModelDownloadStatus.DOWNLOADED) {
                HorizontalDivider(Modifier.padding(vertical = 16.dp))
                SectionHeader("Inference Settings")

                // Backend selector
                BackendSelector(
                    selected = settings.aiBackend,
                    onSelect = viewModel::setBackend
                )

                Spacer(Modifier.height(8.dp))

                // Temperature
                AiSlider(
                    label = "Temperature",
                    value = settings.temperature,
                    range = 0f..2f,
                    description = "Controls randomness. Lower = more focused, higher = more creative.",
                    format = { "%.2f".format(it) },
                    onValueChange = viewModel::setTemperature
                )

                // Top-P
                AiSlider(
                    label = "Top-P",
                    value = settings.topP,
                    range = 0f..1f,
                    description = "Nucleus sampling probability threshold.",
                    format = { "%.2f".format(it) },
                    onValueChange = viewModel::setTopP
                )

                // Top-K
                AiSlider(
                    label = "Top-K",
                    value = settings.topK.toFloat(),
                    range = 1f..100f,
                    steps = 98,
                    description = "Number of top tokens to consider during generation.",
                    format = { it.roundToInt().toString() },
                    onValueChange = { viewModel.setTopK(it.roundToInt()) }
                )
            }
        }
    }
}

@Composable
private fun ModelInfoCard(model: com.photolens.data.model.ModelInfo) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .semantics(mergeDescendants = true) {}) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Psychology,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(model.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        model.version,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(model.description, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Chip("Multimodal", Icons.Default.Image)
                Chip("On-device", Icons.Default.Lock)
                Chip(formatBytes(model.sizeBytes), Icons.Default.Storage)
            }
        }
    }
}

@Composable
private fun Chip(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    AssistChip(
        onClick = {},
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp)) }
    )
}

@Composable
private fun PreDownloadSection(onDownload: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        ) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Default.CloudDownload, contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer)
                Spacer(Modifier.width(8.dp))
                Text(
                    "The AI model needs to be downloaded once (2.58 GB). It runs fully on-device — no internet required for descriptions after download.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = onDownload,
            modifier = Modifier
                .fillMaxWidth()
        ) {
            Icon(Icons.Default.Download, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Download Model (2.58 GB)")
        }
    }
}

@Composable
private fun DownloadingSection(
    progress: com.photolens.data.local.DownloadProgress,
    onCancel: () -> Unit
) {
    var showCancelConfirm by remember { mutableStateOf(false) }
    val fraction = if (progress.totalBytes > 0)
        progress.downloadedBytes.toFloat() / progress.totalBytes else 0f
    val percent = (fraction * 100).roundToInt()

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .semantics(mergeDescendants = true) {
            }
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Downloading Model…", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                Text("$percent%", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    "${formatBytes(progress.downloadedBytes)} / ${formatBytes(progress.totalBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    formatSpeed(progress.speedBps),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                formatEta(progress.estimatedSecondsRemaining),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = { showCancelConfirm = true },
                modifier = Modifier
                    .fillMaxWidth()
            ) {
                Icon(Icons.Default.Cancel, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Cancel Download")
            }
        }
    }

    if (showCancelConfirm) {
        AlertDialog(
            onDismissRequest = { showCancelConfirm = false },
            title = { Text("Cancel Download?") },
            text = { Text("Are you sure you want to cancel? Any progress will be lost.") },
            confirmButton = {
                TextButton(
                    onClick = { onCancel(); showCancelConfirm = false },
                    modifier = Modifier.semantics { contentDescription = "Confirm cancel download" }
                ) { Text("Yes, Cancel", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showCancelConfirm = false }) { Text("No, Continue") }
            }
        )
    }
}

@Composable
private fun DownloadedSection(onDelete: () -> Unit) {
    var showDeleteConfirm by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        ) {
            Row(
                Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "Model downloaded and ready for on-device AI descriptions.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = { showDeleteConfirm = true },
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = "Delete model from device" }
        ) {
            Icon(Icons.Default.Delete, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Delete Model")
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete AI Model?") },
            text = { Text("This will remove the model from your device. You can re-download it at any time.") },
            confirmButton = {
                TextButton(
                    onClick = { onDelete(); showDeleteConfirm = false },
                    modifier = Modifier.semantics { contentDescription = "Confirm delete model" }
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ErrorSection(error: String, onRetry: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Default.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(8.dp))
                Text("Download failed: $error", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = onRetry,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Retry download" }
        ) {
            Icon(Icons.Default.Refresh, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Retry Download")
        }
    }
}

@Composable
private fun BackendSelector(selected: Backend, onSelect: (Backend) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "Inference backend. Selected: ${selected.name}"
            }
    ) {
        Text(
            "Inference Backend",
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium
        )
        Text(
            "GPU is recommended for faster generation",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Backend.entries.forEach { backend ->
                FilterChip(
                    selected = selected == backend,
                    onClick = { onSelect(backend) },
                    label = { Text(backend.name) },
                    leadingIcon = if (selected == backend) {
                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    } else null
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics { heading() }
    )
}

@Composable
private fun AiSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    description: String,
    format: (Float) -> String,
    steps: Int = 0,
    onValueChange: (Float) -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                format(value),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
