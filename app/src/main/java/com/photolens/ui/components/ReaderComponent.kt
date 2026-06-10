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
import com.photolens.util.stripMarkdown

@Composable
fun ReaderComponent(
    text: String,
    settings: AppSettings,
    ttsManager: TtsManager,
    onOpenSettings: () -> Unit,
    onSegmentChange: () -> Unit = {},
    enableAutoplay: Boolean = false,
    modifier: Modifier = Modifier
) {
    val segments = remember(text, settings.readMode, settings.charChunkSize) {
        splitByReadMode(stripMarkdown(text), settings.readMode, settings.charChunkSize)
    }

    // currentSegIdx is a MutableState so lambdas that capture it always see the
    // current value via .value — fixes the stale-closure bug where playNext always
    // re-read the index that was current at the time remember() ran.
    val currentSegIdx = remember { mutableIntStateOf(0) }
    var isPlaying by remember { mutableStateOf(false) }

    // Stop and clear listener when the component leaves composition entirely
    // (e.g. user navigates away, description panel collapses).
    DisposableEffect(Unit) {
        onDispose {
            ttsManager.stop()
            ttsManager.setOnFinishListener(null)
        }
    }

    // Honour stopOnBackground setting.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, settings.stopOnBackground) {
        val observer = LifecycleEventObserver { _, event ->
            if ((event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP)
                && settings.stopOnBackground && isPlaying
            ) {
                isPlaying = false
                ttsManager.stop()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Reset position when the source text changes (e.g. new description loaded or
    // streaming adds more content). Don't auto-restart — let the autoplay effect handle that.
    LaunchedEffect(text) {
        currentSegIdx.intValue = 0
        isPlaying = false
        ttsManager.stop()
        ttsManager.setOnFinishListener(null)
    }

    // Autoplay on first load only. Guarded so re-composition after a manual pause
    // doesn't restart playback.
    var hasAutoplayed by remember { mutableStateOf(false) }
    LaunchedEffect(text) { hasAutoplayed = false }
    LaunchedEffect(hasAutoplayed) {
        if (enableAutoplay && !hasAutoplayed && segments.isNotEmpty()) {
            hasAutoplayed = true
            isPlaying = true
        }
    }

    // Core playback effect. Keys: isPlaying only.
    // NOT keyed on currentSegIdx or segments so that navigating prev/next while
    // playing doesn't restart the entire effect — speak() is called directly from
    // the button handlers in that case.
    // NOT keyed on segments.firstOrNull() so that streaming description updates
    // don't interrupt mid-playback.
    LaunchedEffect(isPlaying) {
        if (isPlaying && segments.isNotEmpty()) {
            // Register the finish listener. The lambda reads currentSegIdx.intValue
            // at call-time (not capture-time) so it always advances the real current index.
            // onDone fires on a binder thread; TtsManager posts it to Main via Handler
            // so the Compose state writes here are safe.
            ttsManager.setOnFinishListener {
                val next = currentSegIdx.intValue + 1
                if (next < segments.size) {
                    currentSegIdx.intValue = next
                    onSegmentChange()
                    ttsManager.speak(segments[next])
                } else {
                    isPlaying = false
                    ttsManager.stop()
                    ttsManager.setOnFinishListener(null)
                }
            }
            ttsManager.speak(segments[currentSegIdx.intValue])
        } else {
            ttsManager.stop()
            ttsManager.setOnFinishListener(null)
        }
    }

    val modeLabel = settings.readMode.name
        .lowercase()
        .removeSuffix("s")
        .replaceFirstChar { it.uppercase() }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(8.dp),
        tonalElevation = 2.dp,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ReaderButton(
                icon = Icons.Default.SkipPrevious,
                label = "Prev",
                contentDescription = "Previous $modeLabel",
                onClick = {
                    val prev = (currentSegIdx.intValue - 1).coerceAtLeast(0)
                    if (prev != currentSegIdx.intValue) {
                        currentSegIdx.intValue = prev
                        onSegmentChange()
                        // Stop current utterance before starting the new one to avoid overlap.
                        ttsManager.stop()
                        if (isPlaying) ttsManager.speak(segments[prev])
                    }
                },
                modifier = Modifier.weight(1f)
            )

            ReaderButton(
                icon = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                label = if (isPlaying) "Pause" else "Play",
                contentDescription = if (isPlaying) "Pause reading" else "Play reading",
                onClick = { isPlaying = !isPlaying },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.weight(1f)
            )

            ReaderButton(
                icon = Icons.Default.SkipNext,
                label = "Next",
                contentDescription = "Next $modeLabel",
                onClick = {
                    val next = (currentSegIdx.intValue + 1).coerceAtMost(segments.size - 1)
                    if (next != currentSegIdx.intValue) {
                        currentSegIdx.intValue = next
                        onSegmentChange()
                        ttsManager.stop()
                        if (isPlaying) ttsManager.speak(segments[next])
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
            .semantics { this.contentDescription = contentDescription ?: label }
            .clickable { onClick() }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(20.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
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
        ReadMode.SENTENCES ->
            Regex("[^.!?]+[.!?]+[\"']?|[^.!?]+$")
                .findAll(text).map { it.value.trim() }.filter { it.isNotBlank() }.toList()
        ReadMode.PARAGRAPHS ->
            text.split(Regex("\\n{2,}")).map { it.trim() }.filter { it.isNotBlank() }
        ReadMode.LINES ->
            text.split(Regex("\\r?\\n")).map { it.trim() }.filter { it.isNotBlank() }
    }
}
