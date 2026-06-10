package com.photolens.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.photolens.MainActivity
import com.photolens.data.local.LiteRtLmManager
import com.photolens.data.local.ModelDownloadService
import com.photolens.data.local.SettingsDataStore
import com.photolens.data.model.AppSettings
import com.photolens.ui.components.MarkdownContent
import com.photolens.ui.theme.PhotoLensTheme
import com.photolens.util.loadModels
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@AndroidEntryPoint
class PhotoLensAccessibilityActivity : ComponentActivity() {

    @Inject lateinit var liteRtLmManager: LiteRtLmManager
    @Inject lateinit var settingsDataStore: SettingsDataStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val imagePath = intent.getStringExtra("image_path") ?: ""
        val isOcr = intent.getBooleanExtra("is_ocr", false)

        if (imagePath.isEmpty() || !File(imagePath).exists()) {
            Toast.makeText(this, "Error: Screenshot missing", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        setContent {
            val settingsState by settingsDataStore.settings.collectAsState(initial = null)
            val settings = settingsState ?: AppSettings()

            PhotoLensTheme(
                appTheme = settings.theme,
                accentColor = settings.accentColor
            ) {
                var isDownloaded by remember { mutableStateOf<Boolean?>(null) }
                var modelName by remember { mutableStateOf("") }
                
                LaunchedEffect(settings.currentModelId) {
                    val models = loadModels(this@PhotoLensAccessibilityActivity)
                    val currentModel = models.find { it.id == settings.currentModelId } ?: models.firstOrNull()
                    if (currentModel != null) {
                        modelName = currentModel.name
                        isDownloaded = ModelDownloadService.isModelDownloaded(this@PhotoLensAccessibilityActivity, currentModel.filename)
                    } else {
                        isDownloaded = false
                    }
                }

                if (isDownloaded == null) {
                    // Loading model status
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else if (isDownloaded == false) {
                    // Model needs download
                    ModelDownloadWarningSheet(modelName)
                } else {
                    // Analyze screenshot
                    AnalysisOverlaySheet(imagePath, isOcr, settings)
                }
            }
        }
    }

    @Composable
    private fun ModelDownloadWarningSheet(modelName: String) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight(),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 8.dp
            ) {
                Column(
                    modifier = Modifier
                        .padding(24.dp)
                        .fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Model Download Required",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    Text(
                        text = "To describe images, PhotoLens needs to download the model: $modelName. Please open app settings to download it.",
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(bottom = 24.dp)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        OutlinedButton(
                            onClick = { finish() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Cancel")
                        }
                        Button(
                            onClick = {
                                val intent = Intent(this@PhotoLensAccessibilityActivity, MainActivity::class.java).apply {
                                    putExtra("navigate_to_model_config", true)
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                }
                                startActivity(intent)
                                finish()
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Go to Settings")
                        }
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun AnalysisOverlaySheet(
        imagePath: String,
        isOcr: Boolean,
        settings: AppSettings
    ) {
        var streamingText by remember { mutableStateOf("") }
        var isGenerating by remember { mutableStateOf(true) }
        var errorOccurred by remember { mutableStateOf<String?>(null) }

        val title = if (isOcr) "PhotoLens Text Recognition" else "PhotoLens Image Description"
        val prompt = if (isOcr) {
            "Detect and return all text visible in this image (OCR). Preserve the original layout as much as possible. If no text is found, say 'No text detected'."
        } else {
            "Describe this photo in detail."
        }

        fun runAnalysis() {
            streamingText = ""
            isGenerating = true
            errorOccurred = null

            lifecycleScope.launch {
                try {
                    if (!liteRtLmManager.isReady()) {
                        liteRtLmManager.initialize(settings)
                    }
                    val photoUri = Uri.fromFile(File(imagePath))
                    liteRtLmManager.streamFromDescriptionSession(photoUri, prompt, settings).collect { result ->
                        if (!result.isDone) {
                            streamingText += result.text
                        } else {
                            isGenerating = false
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                    errorOccurred = e.message ?: "Failed to generate description"
                    isGenerating = false
                }
            }
        }

        LaunchedEffect(Unit) {
            runAnalysis()
        }

        ModalBottomSheet(
            onDismissRequest = { finish() },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    IconButton(onClick = { finish() }) {
                        Icon(Icons.Default.Close, contentDescription = "Close overlay")
                    }
                }

                // Progress Indicator
                if (isGenerating) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp)
                    )
                } else {
                    Spacer(modifier = Modifier.height(16.dp))
                }

                // Error or Content View
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .padding(vertical = 8.dp)
                ) {
                    if (errorOccurred != null) {
                        Text(
                            text = errorOccurred ?: "",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(16.dp)
                        )
                    } else {
                        MarkdownContent(
                            contentText = streamingText,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 350.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Actions below text: Copy, Share, Regenerate
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    TextButton(
                        onClick = {
                            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("PhotoLens", streamingText))
                            Toast.makeText(this@PhotoLensAccessibilityActivity, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                        },
                        enabled = streamingText.isNotEmpty()
                    ) {
                        Icon(Icons.Default.ContentCopy, null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Copy")
                    }

                    TextButton(
                        onClick = {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, streamingText)
                            }
                            startActivity(Intent.createChooser(intent, "Share Text"))
                        },
                        enabled = streamingText.isNotEmpty()
                    ) {
                        Icon(Icons.Default.Share, null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Share")
                    }

                    TextButton(
                        onClick = { runAnalysis() },
                        enabled = !isGenerating
                    ) {
                        Icon(Icons.Default.Refresh, null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Regenerate")
                    }
                }

                Divider(modifier = Modifier.padding(vertical = 12.dp))

                // Bottom actions: Ask Questions, Close PhotoLens
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    OutlinedButton(
                        onClick = { finish() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Close PhotoLens")
                    }

                    Button(
                        onClick = {
                            val file = File(imagePath)
                            val fileUri = Uri.fromFile(file)
                            val intent = Intent(this@PhotoLensAccessibilityActivity, MainActivity::class.java).apply {
                                action = Intent.ACTION_SEND
                                type = "image/jpeg"
                                putExtra(Intent.EXTRA_STREAM, fileUri)
                                putExtra("navigate_to_ask", true)
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            }
                            startActivity(intent)
                            finish()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.QuestionAnswer, null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Ask questions")
                    }
                }
            }
        }
    }
}
