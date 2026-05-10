package com.photolens.ui.screens.photo

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.WindowManager.LayoutParams as WindowParams
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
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
import kotlinx.coroutines.launch
import java.util.Locale
import com.photolens.data.model.*
import com.photolens.ui.components.ReasoningBlock
import com.photolens.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoScreen(
    onBack: () -> Unit,
    onAsk: (String) -> Unit,
    onPhotoClick: (Long) -> Unit,
    viewModel: PhotoViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showMoreMenu by remember { mutableStateOf(false) }
    var showDetailsSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showAlbumPicker by remember { mutableStateOf(false) }

    val photo = uiState.photo

    // Keep screen awake
    DisposableEffect(settings.keepScreenAwake) {
        val window = (context as? android.app.Activity)?.window
        if (settings.keepScreenAwake) {
            window?.addFlags(0x00000080) // WindowManager.LayoutParams.FLAG_KEEP_SCREEN_AWAKE
        }
        onDispose {
            window?.clearFlags(0x00000080)
        }
    }

    Scaffold(
        topBar = {
            photo?.let {
                PhotoTopBar(
                    photo = it,
                    isFavorite = it.isFavorite,
                    onBack = onBack,
                    onShare = { sharePhoto(context, it.uri, settings) },
                    onFavorite = viewModel::toggleFavorite,
                    onRotate = viewModel::rotate,
                    onMore = { showMoreMenu = true }
                )
            }
        },
        floatingActionButton = {
            if (photo != null) {
                FloatingActionButton(
                    onClick = { onAsk(photo.uri.toString()) },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.semantics { contentDescription = "Ask about this photo" }
                ) {
                    Icon(Icons.Default.SmartToy, contentDescription = null)
                }
            }
        },
        containerColor = Color.Black
    ) { padding ->
        if (uiState.isLoading || photo == null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    color = Color.White,
                    modifier = Modifier.semantics { contentDescription = "Loading photo" }
                )
            }
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                // Full screen image
                Box(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .semantics {
                            contentDescription = buildPhotoContentDescription(photo)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    var scale by remember { mutableFloatStateOf(1f) }
                    var offset by remember { mutableStateOf(Offset.Zero) }
                    val state = rememberTransformableState { zoomChange, offsetChange, _ ->
                        scale *= zoomChange
                        offset += offsetChange
                    }

                    // Spring back animation
                    LaunchedEffect(state.isTransformInProgress) {
                        if (!state.isTransformInProgress) {
                            launch {
                                animate(scale, 1f) { value, _ -> scale = value }
                            }
                            launch {
                                animate(offset.x, 0f) { value, _ -> offset = offset.copy(x = value) }
                            }
                            launch {
                                animate(offset.y, 0f) { value, _ -> offset = offset.copy(y = value) }
                            }
                        }
                    }

                    AsyncImage(
                        model = photo.uri,
                        contentDescription = null, // parent Box has the description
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

                // Description panel
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 8.dp
                ) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        DescriptionPanel(
                            photo = photo,
                            context = context,
                            settings = settings,
                            viewModel = viewModel,
                            onGenerate = viewModel::generateDescription,
                            onRegenerate = viewModel::regenerateDescription,
                            onCancel = viewModel::cancelGeneration
                        )

                        if (!photo.ocrText.isNullOrBlank()) {
                            OcrPanel(
                                text = photo.ocrText,
                                context = context
                            )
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
// More menu
if (showMoreMenu) {
    PhotoMoreMenu(
        photo = photo,
        context = context,
        settings = settings,
        onDismiss = { showMoreMenu = false },
        onDetails = { showMoreMenu = false; showDetailsSheet = true },
        onAsk = { showMoreMenu = false; onAsk(photo.uri.toString()) },
        onRecogniseText = { showMoreMenu = false; viewModel.recognizeText() },
        onAddToAlbum = { showMoreMenu = false; showAlbumPicker = true },
        onDelete = { showMoreMenu = false; showDeleteConfirm = true }
    )
}

var albums by remember { mutableStateOf<List<Album>>(emptyList()) }
LaunchedEffect(showAlbumPicker) {
    if (showAlbumPicker) {
        albums = viewModel.getAlbums()
    }
}

if (showAlbumPicker) {
    AlbumPickerSheet(
        albums = albums,
        onDismiss = { showAlbumPicker = false },
        onAlbumSelected = { album ->
            viewModel.addToAlbum(album)
            showAlbumPicker = false
        }
    )
}
if (showDeleteConfirm) {
    AlertDialog(
        onDismissRequest = { showDeleteConfirm = false },
        title = { Text("Delete Photo?") },
        text = { Text("Are you sure you want to delete this photo from your device?") },
        confirmButton = {
            TextButton(
                onClick = {
                    viewModel.deletePhoto {
                        showDeleteConfirm = false
                        onBack()
                    }
                }
            ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = {
            TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
        }
    )
}

// Details sheet
if (showDetailsSheet) {
    PhotoDetailsSheet(
        photo = photo,
        onDismiss = { showDetailsSheet = false }
    )
}

// OCR Bottom Sheet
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
            IconButton(
                onClick = onBack,
                modifier = Modifier.semantics { contentDescription = "Back" }
            ) {
                Icon(Icons.Default.ArrowBack, contentDescription = null, tint = Color.White)
            }
        },
        title = {
            Column {
                Text(
                    text = dateStr,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    modifier = Modifier
                )
                photo.bucketName.takeIf { it.isNotBlank() }?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.7f)
                    )
                }
            }
        },
        actions = {
            IconButton(
                onClick = onShare,
                modifier = Modifier.semantics { contentDescription = "Send" }
            ) {
                Icon(Icons.Default.Share, contentDescription = null, tint = Color.White)
            }
            IconButton(
                onClick = onFavorite,
                modifier = Modifier.semantics {
                    contentDescription = if (isFavorite) "Remove from favorites" else "Add to favorites"
                }
            ) {
                Icon(
                    if (isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    contentDescription = null,
                    tint = if (isFavorite) Color.Red else Color.White
                )
            }
            IconButton(
                onClick = onRotate,
                modifier = Modifier.semantics { contentDescription = "Rotate" }
            ) {
                Icon(Icons.Default.RotateRight, contentDescription = null, tint = Color.White)
            }
            IconButton(
                onClick = onMore,
                modifier = Modifier.semantics { contentDescription = "More options" }
            ) {
                Icon(Icons.Default.MoreVert, contentDescription = null, tint = Color.White)
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black.copy(alpha = 0.7f))
    )
}

@Composable
private fun DescriptionPanel(
    photo: Photo,
    context: Context,
    settings: AppSettings,
    viewModel: PhotoViewModel,
    onGenerate: () -> Unit,
    onRegenerate: () -> Unit,
    onCancel: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
    ) {
        when (photo.descriptionState) {
            DescriptionState.NOT_GENERATED -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "No AI description yet",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = onGenerate,
                        modifier = Modifier
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Describe")
                    }
                }
            }

            DescriptionState.GENERATING -> {
                Column(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Generating description…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onCancel) {
                            Text("Cancel")
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
            DescriptionState.GENERATED -> {
                val description = photo.description ?: ""
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .size(20.dp)
                                .padding(top = 2.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = description,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    com.photolens.ui.components.ReaderComponent(
                        text = description,
                        settings = settings,
                        ttsManager = viewModel.ttsManager,
                        onOpenSettings = { /* No-op or navigate */ },
                        modifier = Modifier.padding(top = 8.dp, start = 28.dp)
                    )
                    
                    if (photo.categories.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.padding(start = 28.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            photo.categories.forEach { category ->
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = MaterialTheme.shapes.extraSmall
                                ) {
                                    Text(
                                        text = category,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                    }

                    if (!photo.thoughts.isNullOrEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        ReasoningBlock(
                            thoughts = photo.thoughts,
                            modifier = Modifier.padding(start = 28.dp)
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Description", description))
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
                            Text("Retry", maxLines = 1)
                        }
                    }
                }
            }

            DescriptionState.ERROR -> {
                Column(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Description failed",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = onRegenerate,
                            modifier = Modifier
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Retry")
                        }
                    }
                    photo.error?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.8f),
                            modifier = Modifier.padding(start = 28.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SimilarPhotosSection(
    photos: List<Photo>,
    onPhotoClick: (Long) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Icon(
                Icons.Default.Collections,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "Similar Photos",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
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
private fun OcrPanel(
    text: String,
    context: Context
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .padding(top = 0.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                Icons.Default.TextFields,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "Text in Photo",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.small)
                .padding(12.dp)
        ) {
            Text(text, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("OCR Text", text))
                },
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 4.dp)
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Copy Text", maxLines = 1)
            }
            OutlinedButton(
                onClick = { shareText(context, text) },
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 4.dp)
            ) {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Share Text", maxLines = 1)
            }
        }
    }
}

@Composable
private fun SimilarPhotoItem(
    photo: Photo,
    onClick: () -> Unit
) {
    androidx.compose.material3.Card(
        onClick = onClick,
        modifier = Modifier
            .size(100.dp)
            .clip(MaterialTheme.shapes.small)
    ) {
        AsyncImage(
            model = photo.uri,
            contentDescription = "Similar photo. ${buildPhotoContentDescription(photo)}",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhotoMoreMenu(
    photo: Photo,
    context: Context,
    settings: AppSettings,
    onDismiss: () -> Unit,
    onDetails: () -> Unit,
    onAsk: () -> Unit,
    onRecogniseText: () -> Unit,
    onAddToAlbum: () -> Unit,
    onDelete: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle = null) {
        Column(Modifier.padding(bottom = 32.dp)) {
            MoreItem(Icons.Default.QuestionAnswer, "Ask about this photo") { onAsk() }
            MoreItem(Icons.Default.ContentCopy, "Copy Image") { onDismiss() }
            MoreItem(Icons.Default.Share, "Send") {
                sharePhoto(context, photo.uri, settings)
                onDismiss()
            }
            MoreItem(Icons.Default.TextFields, "Recognise Text") { onRecogniseText() }
            MoreItem(Icons.Default.AddPhotoAlternate, "Add to Album") {
                onAddToAlbum()
            }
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
private fun MoreItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    ListItem(
        headlineContent = { Text(label) },
        leadingContent = { Icon(icon, contentDescription = null) },
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                onClick = onClick,
                onClickLabel = label
            )
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhotoDetailsSheet(
    photo: Photo,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle = null) {
        Column(
            Modifier
                .padding(16.dp)
                .padding(bottom = 32.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                "Photo Details",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() }
            )
            Spacer(Modifier.height(16.dp))
            DetailRow("File name", photo.displayName)
            DetailRow("Date taken", formatPhotoDate(photo.dateTaken))
            DetailRow("Album", photo.bucketName.ifBlank { "Unknown" })
            DetailRow("Dimensions", if (photo.width > 0) "${photo.width} × ${photo.height}" else "Unknown")
            DetailRow("Type", photo.mimeType.ifBlank { "Unknown" })
            photo.latitude?.let { lat ->
                photo.longitude?.let { lon ->
                    DetailRow("Location", "%.4f, %.4f".format(lat, lon))
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .semantics(mergeDescendants = true) {}
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(110.dp)
        )
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
    HorizontalDivider(thickness = 0.5.dp)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OcrBottomSheet(
    text: String?,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    context: Context
) {
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle = null) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .padding(bottom = 32.dp)
        ) {
            Text(
                "Recognised Text",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(16.dp))

            if (isLoading && text == null) {
                Box(Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                val displayText = text ?: ""
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp)
                        .verticalScroll(rememberScrollState())
                        .background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.small)
                        .padding(12.dp)
                ) {
                    Text(displayText, style = MaterialTheme.typography.bodyMedium)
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
                            clipboard.setPrimaryClip(ClipData.newPlainText("OCR Text", displayText))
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
    albums: List<Album>,
    onDismiss: () -> Unit,
    onAlbumSelected: (String) -> Unit // Changed to String to handle both existing and new names
) {
    var showNewAlbumDialog by remember { mutableStateOf(false) }
    var newAlbumName by remember { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(bottom = 32.dp)) {
            Text(
                "Add to Album",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(16.dp)
            )
            
            LazyColumn {
                item {
                    ListItem(
                        headlineContent = { Text("Create New Album", color = MaterialTheme.colorScheme.primary) },
                        leadingContent = { 
                            Icon(
                                Icons.Default.CreateNewFolder, 
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            ) 
                        },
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
            title = { Text("New Album") },
            text = {
                OutlinedTextField(
                    value = newAlbumName,
                    onValueChange = { newAlbumName = it },
                    label = { Text("Album Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAlbumSelected(newAlbumName)
                        showNewAlbumDialog = false
                    },
                    enabled = newAlbumName.isNotBlank()
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewAlbumDialog = false }) { Text("Cancel") }
            }
        )
    }
}
