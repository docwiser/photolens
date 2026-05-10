package com.photolens.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.photolens.data.model.AppSettings
import com.photolens.data.model.ReadMode
import com.photolens.util.TtsManager

@Composable
fun ReaderComponent(
    text: String,
    settings: AppSettings,
    ttsManager: TtsManager,
    onOpenSettings: () -> Unit,
    onSegmentChange: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val segments = remember(text, settings.readMode, settings.charChunkSize) {
        splitByReadMode(text, settings.readMode, settings.charChunkSize)
    }
    
    var currentSegIdx by remember { mutableIntStateOf(0) }
    var isPlaying by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, settings.stopOnBackground) {
        val observer = LifecycleEventObserver { _, event ->
            if ((event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) && 
                settings.stopOnBackground && isPlaying) {
                isPlaying = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val playNext = {
        if (currentSegIdx < segments.size - 1) {
            currentSegIdx++
            onSegmentChange()
            if (isPlaying) {
                ttsManager.speak(segments[currentSegIdx])
            }
        } else {
            isPlaying = false
            ttsManager.stop()
        }
    }

    LaunchedEffect(isPlaying) {
        if (isPlaying && segments.isNotEmpty()) {
            ttsManager.setOnFinishListener {
                playNext()
            }
            ttsManager.speak(segments[currentSegIdx])
        } else {
            ttsManager.stop()
            ttsManager.setOnFinishListener(null)
        }
    }

    // Handle initial autoplay if needed (though usually it's per message)
    // The docplay had autoplayOnLoad.
    var hasAutoplayed by remember { mutableStateOf(false) }
    LaunchedEffect(text) {
        if (settings.autoplayOnLoad && !hasAutoplayed) {
            isPlaying = true
            hasAutoplayed = true
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(8.dp),
        tonalElevation = 2.dp,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val modeLabel = settings.readMode.name.lowercase().removeSuffix("s").replaceFirstChar { it.uppercase() }
            
            // Prev Segment
            ReaderButton(
                icon = Icons.Default.SkipPrevious,
                label = "Prev",
                contentDescription = "Previous $modeLabel",
                onClick = {
                    if (currentSegIdx > 0) {
                        currentSegIdx--
                        onSegmentChange()
                        if (isPlaying) ttsManager.speak(segments[currentSegIdx])
                    }
                },
                modifier = Modifier.weight(1f)
            )

            // Play/Pause
            ReaderButton(
                icon = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                label = if (isPlaying) "Pause" else "Play",
                contentDescription = if (isPlaying) "Pause" else "Play",
                onClick = { isPlaying = !isPlaying },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.weight(1f)
            )

            // Next Segment
            ReaderButton(
                icon = Icons.Default.SkipNext,
                label = "Next",
                contentDescription = "Next $modeLabel",
                onClick = {
                    if (currentSegIdx < segments.size - 1) {
                        currentSegIdx++
                        onSegmentChange()
                        if (isPlaying) ttsManager.speak(segments[currentSegIdx])
                    }
                },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
fun ReaderButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(containerColor)
            .semantics {
                this.contentDescription = contentDescription ?: label
            }
            .clickable { onClick() }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(20.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = contentColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

fun splitByReadMode(text: String, mode: ReadMode, charChunkSize: Int = 1): List<String> {
    if (text.isBlank()) return emptyList()
    return when (mode) {
        ReadMode.CHARACTERS -> {
            val chars = text.map { it.toString() }
            if (charChunkSize <= 1) chars
            else chars.chunked(charChunkSize).map { it.joinToString("") }
        }
        ReadMode.WORDS -> text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        ReadMode.SENTENCES -> {
            val regex = Regex("[^.!?]+[.!?]+[\"']?|[^.!?]+$")
            regex.findAll(text).map { it.value.trim() }.filter { it.isNotBlank() }.toList()
        }
        ReadMode.PARAGRAPHS -> text.split(Regex("\\n{2,}")).map { it.trim() }.filter { it.isNotBlank() }
        ReadMode.LINES -> text.split(Regex("\\r?\\n")).map { it.trim() }.filter { it.isNotBlank() }
    }
}
