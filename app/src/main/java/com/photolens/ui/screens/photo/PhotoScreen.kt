package com.photolens.ui.screens.photo

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import com.photolens.data.model.*
import com.photolens.ui.components.MarkdownBody
import com.photolens.ui.components.parseMarkdown
import com.photolens.ui.screens.vault.VaultLockedContent
import com.photolens.ui.screens.vault.VaultUnlockPrompt
import com.photolens.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoScreen(
    onBack: () -> Unit,
    onAsk: (List<Long>) -> Unit,
    onPhotoClick: (Long) -> Unit,
    viewModel: PhotoViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showMoreMenu by remember { mutableStateOf(false) }
    var showDetailsSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var albumPickCopy by remember { mutableStateOf<Boolean?>(null) }
    var showUnlock by remember { mutableStateOf(false) }

    val photo = uiState.photo?.takeIf { !uiState.locked }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is PhotoEvent.Message -> Toast.makeText(context, event.text, Toast.LENGTH_SHORT).show()
                is PhotoEvent.Share -> launchShare(context, event.uris)
                PhotoEvent.Closed -> onBack()
            }
        }
    }

    DisposableEffect(settings.keepScreenAwake) {
        val window = (context as? android.app.Activity)?.window
        if (settings.keepScreenAwake) window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    Scaffold(
        topBar = {
            photo?.let {
                PhotoTopBar(
                    photo = it,
                    isFavorite = it.isFavorite,
                    onBack = onBack,
                    onShare = viewModel::share,
                    onFavorite = viewModel::toggleFavorite,
                    onRotate = viewModel::rotate,
                    onMore = { showMoreMenu = true }
                )
            }
        },
        floatingActionButton = {
            if (photo != null) {
                FloatingActionButton(
                    onClick = { onAsk(listOf(photo.id)) },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ) {
                    Icon(Icons.Default.SmartToy, contentDescription = "Ask AI about this photo")
                }
            }
        },
        containerColor = Color.Black
    ) { padding ->
        if (uiState.locked) {
            Surface(Modifier.fillMaxSize().padding(padding)) {
                Column {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                    VaultLockedContent(onUnlock = { showUnlock = true })
                }
            }
            if (showUnlock) VaultUnlockPrompt(onUnlocked = { showUnlock = false }, onDismiss = { showUnlock = false })
        } else if (uiState.notFound) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("This photo is no longer available", color = Color.White)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = onBack) { Text("Go back") }
                }
            }
        } else if (uiState.isLoading || photo == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White)
            }
        } else {
            Column(Modifier.fillMaxSize().padding(padding)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    var scale by remember { mutableFloatStateOf(1f) }
                    var offset by remember { mutableStateOf(Offset.Zero) }
                    val state = rememberTransformableState { zoomChange, offsetChange, _ ->
                        scale *= zoomChange
                        offset += offsetChange
                    }

                    LaunchedEffect(state.isTransformInProgress) {
                        if (!state.isTransformInProgress) {
                            launch { animate(scale, 1f) { value, _ -> scale = value } }
                            launch { animate(offset.x, 0f) { value, _ -> offset = offset.copy(x = value) } }
                            launch { animate(offset.y, 0f) { value, _ -> offset = offset.copy(y = value) } }
                        }
                    }

                    if (photo.isVideo) {
                        Icon(Icons.Default.PlayCircle, contentDescription = null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(64.dp).zIndex(1f))
                    }
                    AsyncImage(
                        model = photo.uri,
                        contentDescription = photoLabel(photo),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offset.x,
                                translationY = offset.y,
                                rotationZ = uiState.rotation
                            )
                            .transformable(state = state)
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 8.dp,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 450.dp)
                ) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        DescriptionPanel(
                            photo = photo,
                            context = context,
                            isCategorizing = uiState.isCategorizing,
                            onGenerate = viewModel::generateDescription,
                            onRegenerate = viewModel::regenerateDescription,
                            onCancel = viewModel::cancelGeneration,
                            onCategorize = viewModel::categorizePhoto
                        )

                        if (!photo.ocrText.isNullOrBlank()) {
                            OcrPanel(text = photo.ocrText, context = context)
                        }

                        if (uiState.similarPhotos.isNotEmpty()) {
                            SimilarPhotosSection(
                                photos = uiState.similarPhotos,
                                onPhotoClick = onPhotoClick
                            )
                        }

                        Spacer(Modifier.height(32.dp))
                    }
                }
            }

            if (showMoreMenu) {
                PhotoMoreMenu(
                    photo = photo,
                    vaultEnabled = settings.enableSecureCollections,
                    onDismiss = { showMoreMenu = false },
                    onDetails = { showMoreMenu = false; showDetailsSheet = true },
                    onAsk = { showMoreMenu = false; onAsk(listOf(photo.id)) },
                    onShare = { showMoreMenu = false; viewModel.share() },
                    onRecogniseText = { showMoreMenu = false; viewModel.recognizeText() },
                    onMoveToAlbum = { showMoreMenu = false; albumPickCopy = false },
                    onCopyToAlbum = { showMoreMenu = false; albumPickCopy = true },
                    onVault = {
                        showMoreMenu = false
                        if (photo.isSecure) viewModel.restoreFromVault() else viewModel.moveToVault()
                    },
                    onDelete = { showMoreMenu = false; showDeleteConfirm = true }
                )
            }

            var albums by remember { mutableStateOf<List<Album>>(emptyList()) }
            LaunchedEffect(albumPickCopy) {
                if (albumPickCopy != null) albums = viewModel.getAlbums().filter { it.name != photo.bucketName }
            }

            albumPickCopy?.let { copy ->
                AlbumPickerSheet(
                    title = if (copy) "Copy to album" else "Move to album",
                    albums = albums,
                    onDismiss = { albumPickCopy = null },
                    onAlbumSelected = { albumName ->
                        viewModel.addToAlbum(albumName, copy)
                        albumPickCopy = null
                    }
                )
            }

            if (uiState.busy) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }

            if (showDeleteConfirm) {
                AlertDialog(
                    onDismissRequest = { showDeleteConfirm = false },
                    title = { Text("Delete photo?") },
                    text = { Text("This photo will be deleted from your device.") },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                showDeleteConfirm = false
                                viewModel.deletePhoto()
                            }
                        ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
                    }
                )
            }

            if (showDetailsSheet) {
                PhotoDetailsSheet(photo = photo, onDismiss = { showDetailsSheet = false })
            }

            if (uiState.ocrText != null || uiState.isOcrLoading) {
                OcrBottomSheet(
                    text = uiState.ocrText,
                    isLoading = uiState.isOcrLoading,
                    onDismiss = viewModel::clearOcr,
                    context = context
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhotoTopBar(
    photo: Photo,
    isFavorite: Boolean,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onFavorite: () -> Unit,
    onRotate: () -> Unit,
    onMore: () -> Unit
) {
    val dateStr = formatPhotoDate(photo.dateTaken)
    TopAppBar(
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
        },
        title = {
            Column {
                Text(text = dateStr, style = MaterialTheme.typography.bodyMedium, color = Color.White)
                photo.bucketName.takeIf { it.isNotBlank() }?.let {
                    Text(text = it, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.7f))
                }
            }
        },
        actions = {
            IconButton(onClick = onShare) {
                Icon(Icons.Default.Share, contentDescription = "Share", tint = Color.White)
            }
            IconButton(onClick = onFavorite) {
                Icon(
                    if (isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    contentDescription = if (isFavorite) "Remove from favorites" else "Add to favorites",
                    tint = if (isFavorite) Color.Red else Color.White
                )
            }
            IconButton(onClick = onRotate) {
                Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = "Rotate", tint = Color.White)
            }
            IconButton(onClick = onMore) {
                Icon(Icons.Default.MoreVert, contentDescription = "More options", tint = Color.White)
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black.copy(alpha = 0.7f))
    )
}

@Composable
private fun DescriptionPanel(
    photo: Photo,
    context: Context,
    isCategorizing: Boolean,
    onGenerate: () -> Unit,
    onRegenerate: () -> Unit,
    onCancel: () -> Unit,
    onCategorize: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        when (photo.descriptionState) {
            DescriptionState.NOT_GENERATED -> {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("No AI description yet", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Button(onClick = onGenerate) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Describe")
                    }
                }
            }

            DescriptionState.GENERATING -> {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Generating description…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        TextButton(onClick = onCancel) { Text("Cancel") }
                    }
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            DescriptionState.GENERATED -> {
                val description = photo.description ?: ""
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp).padding(top = 2.dp))
                        Spacer(Modifier.width(8.dp))
                        val elements = remember(description) { parseMarkdown(description) }
                        MarkdownBody(elements = elements, modifier = Modifier.weight(1f))
                    }

                    if (photo.categories.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(modifier = Modifier.padding(start = 28.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            photo.categories.forEach { category ->
                                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.extraSmall) {
                                    Text(text = category, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.onSecondaryContainer)
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Description", description))
                                Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 4.dp)
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Copy", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { shareText(context, description) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 4.dp)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Share", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onRegenerate,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 4.dp)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Redo", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onCategorize,
                            enabled = !isCategorizing,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 4.dp)
                        ) {
                            if (isCategorizing) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Category, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Categorize", maxLines = 1)
                            }
                        }
                    }
                }
            }

            DescriptionState.ERROR -> {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Description failed", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        OutlinedButton(onClick = onRegenerate) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Retry")
                        }
                    }
                    photo.error?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error.copy(alpha = 0.8f), modifier = Modifier.padding(start = 28.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SimilarPhotosSection(photos: List<Photo>, onPhotoClick: (Long) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Icon(Icons.Default.Collections, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Similar photos", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        }
        androidx.compose.foundation.lazy.LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(photos.size) { index ->
                val photo = photos[index]
                SimilarPhotoItem(photo = photo, onClick = { onPhotoClick(photo.id) })
            }
        }
    }
}

@Composable
private fun OcrPanel(text: String, context: Context) {
    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.TextFields, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Text in photo", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))
        Box(modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.small).padding(12.dp)) {
            val elements = remember(text) { parseMarkdown(text) }
            MarkdownBody(elements = elements)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Text in photo", text))
                    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 4.dp)
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Copy text", maxLines = 1)
            }
            OutlinedButton(
                onClick = { shareText(context, text) },
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 4.dp)
            ) {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Share text", maxLines = 1)
            }
        }
    }
}

@Composable
private fun SimilarPhotoItem(photo: Photo, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.size(100.dp).clip(MaterialTheme.shapes.small)) {
        AsyncImage(
            model = photo.uri,
            contentDescription = photoLabel(photo),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhotoMoreMenu(
    photo: Photo,
    vaultEnabled: Boolean,
    onDismiss: () -> Unit,
    onDetails: () -> Unit,
    onAsk: () -> Unit,
    onShare: () -> Unit,
    onRecogniseText: () -> Unit,
    onMoveToAlbum: () -> Unit,
    onCopyToAlbum: () -> Unit,
    onVault: () -> Unit,
    onDelete: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle = null) {
        Column(Modifier.padding(bottom = 32.dp)) {
            MoreItem(Icons.Default.QuestionAnswer, "Ask AI about this photo") { onAsk() }
            MoreItem(Icons.Default.Share, "Share") { onShare() }
            MoreItem(Icons.Default.TextFields, "Recognize text") { onRecogniseText() }
            if (!photo.isSecure && photo.id >= 0) {
                MoreItem(Icons.Default.DriveFileMove, "Move to album") { onMoveToAlbum() }
            }
            MoreItem(Icons.Default.ContentCopy, "Copy to album") { onCopyToAlbum() }
            if (photo.isSecure) MoreItem(Icons.Default.LockOpen, "Restore to gallery") { onVault() }
            else if (vaultEnabled && photo.id >= 0) MoreItem(Icons.Default.Lock, "Move to vault") { onVault() }
            MoreItem(Icons.Default.Info, "Details") { onDetails() }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), thickness = 0.5.dp)
            ListItem(
                headlineContent = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                leadingContent = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                modifier = Modifier.clickable { onDelete() }
            )
        }
    }
}

@Composable
private fun MoreItem(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        leadingContent = { Icon(icon, contentDescription = null) },
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhotoDetailsSheet(photo: Photo, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle = null) {
        Column(Modifier.padding(16.dp).padding(bottom = 32.dp).verticalScroll(rememberScrollState())) {
            Text("Details", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            DetailRow("File name", photo.displayName)
            DetailRow("Date taken", formatPhotoDate(photo.dateTaken))
            DetailRow("Album", photo.bucketName.ifBlank { "Unknown" })
            DetailRow("Dimensions", if (photo.width > 0) "${photo.width} × ${photo.height}" else "Unknown")
            DetailRow("Type", photo.mimeType.ifBlank { "Unknown" })
            if (photo.size > 0) DetailRow("Size", formatBytes(photo.size))
            photo.relativePath?.let { DetailRow("Folder", it.trimEnd('/')) }
            if (photo.isSecure) DetailRow("Storage", "Encrypted vault")
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(110.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
    HorizontalDivider(thickness = 0.5.dp)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OcrBottomSheet(text: String?, isLoading: Boolean, onDismiss: () -> Unit, context: Context) {
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle = null) {
        Column(Modifier.fillMaxWidth().padding(16.dp).padding(bottom = 32.dp)) {
            Text("Recognized text", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))

            if (isLoading && text == null) {
                Box(Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                val displayText = text ?: ""
                Box(modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp).verticalScroll(rememberScrollState()).background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.small).padding(12.dp)) {
                    val elements = remember(displayText) { parseMarkdown(displayText) }
                    MarkdownBody(elements = elements)
                }

                if (isLoading) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }

                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Recognized text", displayText))
                            Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                        },
                        enabled = displayText.isNotBlank(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Copy")
                    }
                    Button(
                        onClick = { shareText(context, displayText) },
                        enabled = displayText.isNotBlank(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Share")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AlbumPickerSheet(
    title: String,
    albums: List<Album>,
    onDismiss: () -> Unit,
    onAlbumSelected: (String) -> Unit
) {
    var showNewAlbumDialog by remember { mutableStateOf(false) }
    var newAlbumName by remember { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(bottom = 32.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(16.dp))

            LazyColumn {
                item {
                    ListItem(
                        headlineContent = { Text("New album…", color = MaterialTheme.colorScheme.primary) },
                        leadingContent = { Icon(Icons.Default.CreateNewFolder, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.clickable { showNewAlbumDialog = true }
                    )
                }

                items(albums) { album ->
                    ListItem(
                        headlineContent = { Text(album.name) },
                        supportingContent = { Text("${album.photoCount} photos") },
                        leadingContent = {
                            AsyncImage(
                                model = album.coverUri,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(40.dp).clip(MaterialTheme.shapes.extraSmall)
                            )
                        },
                        modifier = Modifier.clickable { onAlbumSelected(album.name) }
                    )
                }
            }
        }
    }

    if (showNewAlbumDialog) {
        AlertDialog(
            onDismissRequest = { showNewAlbumDialog = false },
            title = { Text("New album") },
            text = {
                OutlinedTextField(
                    value = newAlbumName,
                    onValueChange = { newAlbumName = it },
                    label = { Text("Album name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = { onAlbumSelected(newAlbumName.trim()); showNewAlbumDialog = false },
                    enabled = newAlbumName.isNotBlank()
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewAlbumDialog = false }) { Text("Cancel") }
            }
        )
    }
}
