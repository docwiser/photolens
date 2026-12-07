package com.photolens.ui.screens.home

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.photolens.data.local.ModelDownloadService
import com.photolens.data.model.*
import com.photolens.ui.Screen
import com.photolens.ui.components.MarkdownBody
import com.photolens.ui.components.PhotoList
import com.photolens.ui.components.parseMarkdown
import com.photolens.ui.screens.onboarding.OnboardingScreen
import com.photolens.ui.screens.vault.VaultUnlockPrompt
import com.photolens.util.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private enum class AlbumPickMode { MOVE, COPY }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onPhotoClick: (Long) -> Unit,
    onNavigate: (String) -> Unit,
    onAsk: (List<Long>) -> Unit,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val vaultUnlocked by viewModel.vaultUnlocked.collectAsStateWithLifecycle()
    val onboardingCompleted by viewModel.onboardingCompleted.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var showMoreMenu by remember { mutableStateOf(false) }
    var showSearchBar by remember { mutableStateOf(false) }
    var actionPhoto by remember { mutableStateOf<Photo?>(null) }
    var actionCollection by remember { mutableStateOf<Album?>(null) }
    var showNewPhotoSheet by remember { mutableStateOf(false) }
    var showModelDownloadDialog by remember { mutableStateOf(false) }
    var deleteTargets by remember { mutableStateOf<List<Long>>(emptyList()) }
    var showSortSheet by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf<Album?>(null) }
    var unlockTarget by remember { mutableStateOf<Album?>(null) }
    var showAlbumPickerForCopy by remember { mutableStateOf<Album?>(null) }
    var bulkPickMode by remember { mutableStateOf<AlbumPickMode?>(null) }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is HomeEvent.Message -> Toast.makeText(context, event.text, Toast.LENGTH_SHORT).show()
                is HomeEvent.Share -> launchShare(context, event.uris)
                is HomeEvent.OpenPhoto -> onPhotoClick(event.id)
            }
        }
    }

    LaunchedEffect(onboardingCompleted) {
        if (onboardingCompleted == true) {
            val anyModel = withContext(Dispatchers.IO) {
                loadModels(context).any { ModelDownloadService.isModelDownloaded(context, it.filename) }
            }
            if (!anyModel) showModelDownloadDialog = true
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        uri?.let(viewModel::onPhotoPicked)
    }
    // Survives process death while the camera app is in front.
    var cameraFilePath by rememberSaveable { mutableStateOf<String?>(null) }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success: Boolean ->
        val file = cameraFilePath?.let(::File)
        cameraFilePath = null
        if (file != null) {
            if (success) viewModel.onCameraCaptured(file) else file.delete()
        }
    }

    Box(Modifier.fillMaxSize()) {
    Scaffold(
        topBar = {
            if (uiState.isSelectionMode) {
                SelectionTopBar(
                    selectedCount = uiState.selectedPhotoIds.size,
                    vaultEnabled = settings.enableSecureCollections,
                    onClearSelection = viewModel::clearSelection,
                    onFavorite = { viewModel.bulkFavorite(true) },
                    onGenerate = viewModel::bulkGenerateDescriptions,
                    onShare = viewModel::bulkShare,
                    onDelete = { deleteTargets = uiState.selectedPhotoIds.toList() },
                    onMoveToAlbum = { bulkPickMode = AlbumPickMode.MOVE },
                    onCopyToAlbum = { bulkPickMode = AlbumPickMode.COPY },
                    onAsk = { onAsk(uiState.selectedPhotoIds.take(MAX_CHAT_PHOTOS)); viewModel.clearSelection() },
                    onRecognizeText = viewModel::bulkRecognizeText,
                    onSecure = viewModel::bulkSecure
                )
            } else {
                HomeTopBar(
                    showSearch = showSearchBar,
                    searchQuery = uiState.searchQuery,
                    viewMode = uiState.viewMode,
                    selectedTab = uiState.selectedTab,
                    onSearchToggle = {
                        if (showSearchBar) viewModel.onSearch("")
                        showSearchBar = !showSearchBar
                    },
                    onSearchChange = viewModel::onSearch,
                    onToggleView = viewModel::toggleViewMode,
                    onMoreClick = { showMoreMenu = true }
                )
            }
        },
        bottomBar = {
            HomeBottomBar(selectedTab = uiState.selectedTab, onTabSelected = viewModel::setTab)
        },
        floatingActionButton = {
            if (!uiState.isSelectionMode) {
                FloatingActionButton(onClick = { showNewPhotoSheet = true }) {
                    Icon(Icons.Default.Add, contentDescription = "New photo")
                }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding)) {
            if (uiState.isLoading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                when (uiState.selectedTab) {
                    0, 2 -> {
                        if (uiState.filteredPhotos.isEmpty()) {
                            EmptyGallery(
                                text = when {
                                    uiState.searchQuery.isNotBlank() -> "No photos match \"${uiState.searchQuery}\""
                                    uiState.selectedTab == 2 -> "No favorites yet"
                                    else -> "No photos found"
                                }
                            )
                        } else {
                            PhotoList(
                                photos = uiState.filteredPhotos,
                                viewMode = uiState.viewMode,
                                gridColumns = uiState.gridColumns,
                                showDescriptionInGallery = uiState.showDescriptionInGallery,
                                isSelectionMode = uiState.isSelectionMode,
                                selectedPhotoIds = uiState.selectedPhotoIds,
                                onPhotoClick = { id ->
                                    if (uiState.isSelectionMode) viewModel.togglePhotoSelection(id) else onPhotoClick(id)
                                },
                                onPhotoLongClick = { photo ->
                                    if (uiState.isSelectionMode) viewModel.togglePhotoSelection(photo.id) else actionPhoto = photo
                                },
                                onVisibleChanged = viewModel::onVisiblePhotosChanged,
                                onActiveChanged = viewModel::onGalleryActiveChanged
                            )
                        }
                    }
                    1 -> {
                        CollectionsContent(
                            albums = uiState.albums,
                            smartCollections = uiState.smartCollections,
                            hasAnyDescriptions = uiState.hasAnyDescriptions,
                            onAlbumClick = { album ->
                                if (album.isSecure && !vaultUnlocked) unlockTarget = album
                                else onNavigate(Screen.List.createRoute(album.name, secure = album.isSecure))
                            },
                            onSmartClick = { name -> onNavigate(Screen.List.createRoute(name)) },
                            onRefreshSmart = viewModel::loadSmartCollections,
                            onAlbumLongClick = { actionCollection = it },
                            onSmartLongClick = { actionCollection = it },
                            onGoGenerateDescriptions = { onNavigate(Screen.Settings.route) }
                        )
                    }
                }
            }

            if (showMoreMenu) {
                MoreOptionsMenu(
                    onDismiss = { showMoreMenu = false },
                    onNavigate = { route -> showMoreMenu = false; onNavigate(route) },
                    onSort = { showMoreMenu = false; showSortSheet = true },
                    onFilter = { showMoreMenu = false; showFilterSheet = true }
                )
            }

            if (showSortSheet) {
                SortBottomSheet(
                    currentOption = settings.sortOption,
                    onDismiss = { showSortSheet = false },
                    onSortChange = { option -> viewModel.updateSort(option); showSortSheet = false }
                )
            }

            if (showFilterSheet) {
                FilterBottomSheet(
                    settings = settings,
                    onDismiss = { showFilterSheet = false },
                    onFilterChange = viewModel::updateFilters
                )
            }

            actionCollection?.let { album ->
                CollectionActionsSheet(
                    album = album,
                    vaultEnabled = settings.enableSecureCollections,
                    isSmart = uiState.smartCollections.any { it.id == album.id && it.name == album.name },
                    onDismiss = { actionCollection = null },
                    onShare = { viewModel.shareCollection(album) },
                    onCopyAll = { showAlbumPickerForCopy = album },
                    onRename = { showRenameDialog = album },
                    onSecure = { viewModel.toggleCollectionSecurity(album, true) },
                    onUnsecure = { viewModel.toggleCollectionSecurity(album, false) }
                )
            }

            showAlbumPickerForCopy?.let { source ->
                AlbumPickerSheet(
                    title = "Copy ${source.name} to…",
                    albums = uiState.albums.filter { !it.isSecure && it.name != source.name },
                    onDismiss = { showAlbumPickerForCopy = null },
                    onAlbumSelected = { name ->
                        viewModel.copyCollectionTo(source, name)
                        showAlbumPickerForCopy = null
                    }
                )
            }

            bulkPickMode?.let { mode ->
                AlbumPickerSheet(
                    title = if (mode == AlbumPickMode.MOVE) "Move to album" else "Copy to album",
                    albums = uiState.albums.filter { !it.isSecure },
                    onDismiss = { bulkPickMode = null },
                    onAlbumSelected = { name ->
                        viewModel.bulkAddToCollection(name, copy = mode == AlbumPickMode.COPY)
                        bulkPickMode = null
                    }
                )
            }

            showRenameDialog?.let { album ->
                var newName by remember { mutableStateOf(album.name) }
                AlertDialog(
                    onDismissRequest = { showRenameDialog = null },
                    title = { Text("Rename album") },
                    text = {
                        OutlinedTextField(value = newName, onValueChange = { newName = it }, label = { Text("Album name") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    },
                    confirmButton = {
                        Button(onClick = { viewModel.renameCollection(album, newName); showRenameDialog = null }, enabled = newName.isNotBlank() && newName.trim() != album.name) { Text("Rename") }
                    },
                    dismissButton = { TextButton(onClick = { showRenameDialog = null }) { Text("Cancel") } }
                )
            }

            unlockTarget?.let { album ->
                VaultUnlockPrompt(
                    title = "Unlock ${album.name}",
                    onUnlocked = { unlockTarget = null; onNavigate(Screen.List.createRoute(album.name, secure = true)) },
                    onDismiss = { unlockTarget = null }
                )
            }

            if (showNewPhotoSheet) {
                NewPhotoBottomSheet(
                    onDismiss = { showNewPhotoSheet = false },
                    onTakePhoto = {
                        showNewPhotoSheet = false
                        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
                        val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
                        cameraFilePath = file.absolutePath
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
                        try {
                            cameraLauncher.launch(uri)
                        } catch (e: android.content.ActivityNotFoundException) {
                            cameraFilePath = null
                            Toast.makeText(context, "No camera app found", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onUploadPhoto = {
                        showNewPhotoSheet = false
                        photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                )
            }

            if (showModelDownloadDialog) {
                AlertDialog(
                    onDismissRequest = { showModelDownloadDialog = false },
                    title = { Text("No AI model yet") },
                    text = { Text("PhotoLens works as a normal gallery without a model. To describe photos and ask questions about them offline, download an AI model. Download one now?") },
                    confirmButton = { Button(onClick = { showModelDownloadDialog = false; onNavigate(Screen.ModelConfig.route) }) { Text("Choose a model") } },
                    dismissButton = { TextButton(onClick = { showModelDownloadDialog = false }) { Text("Not now") } }
                )
            }

            actionPhoto?.let { photo ->
                PhotoActionsSheet(
                    onDismiss = { actionPhoto = null },
                    onPhotoClick = { onPhotoClick(photo.id); actionPhoto = null },
                    onGenerate = { viewModel.requestManualGeneration(photo.id) },
                    onAsk = { actionPhoto = null; onAsk(listOf(photo.id)) },
                    onShare = { viewModel.sharePhoto(photo) },
                    onRecognizeText = { actionPhoto = null; viewModel.recognizeText(photo) },
                    onDelete = { deleteTargets = listOf(photo.id) },
                    onSelect = { viewModel.togglePhotoSelection(photo.id); actionPhoto = null }
                )
            }

            if (deleteTargets.isNotEmpty()) {
                val count = deleteTargets.size
                AlertDialog(
                    onDismissRequest = { deleteTargets = emptyList() },
                    title = { Text(if (count == 1) "Delete photo?" else "Delete $count photos?") },
                    text = { Text(if (count == 1) "This photo will be deleted from your device." else "These photos will be deleted from your device.") },
                    confirmButton = {
                        TextButton(onClick = {
                            if (uiState.isSelectionMode && deleteTargets.toSet() == uiState.selectedPhotoIds) viewModel.bulkDelete()
                            else deleteTargets.forEach(viewModel::deletePhoto)
                            deleteTargets = emptyList()
                            actionPhoto = null
                        }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                    },
                    dismissButton = { TextButton(onClick = { deleteTargets = emptyList() }) { Text("Cancel") } }
                )
            }

            if (uiState.ocrText != null || uiState.isOcrLoading) {
                OcrBottomSheet(text = uiState.ocrText, isLoading = uiState.isOcrLoading, onDismiss = viewModel::clearOcr, context = context)
            }

            uiState.busyLabel?.let { BusySheet(label = it, progress = uiState.busyProgress) }
        }
    }
    if (onboardingCompleted == false) {
        OnboardingScreen(onComplete = viewModel::markOnboardingCompleted)
    }
    } // end outer Box
}

/** Most photos attached to one chat. */
const val MAX_CHAT_PHOTOS = 5

@Composable
private fun EmptyGallery(text: String) {
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

// ─── Top bars ────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeTopBar(
    showSearch: Boolean, searchQuery: String, viewMode: ViewMode, selectedTab: Int,
    onSearchToggle: () -> Unit, onSearchChange: (String) -> Unit,
    onToggleView: () -> Unit, onMoreClick: () -> Unit
) {
    if (showSearch) {
        SearchBar(
            query = searchQuery, onQueryChange = onSearchChange, onSearch = {},
            active = false, onActiveChange = {},
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            leadingIcon = { IconButton(onClick = onSearchToggle) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close search") } },
            trailingIcon = { if (searchQuery.isNotEmpty()) IconButton(onClick = { onSearchChange("") }) { Icon(Icons.Default.Clear, contentDescription = "Clear search") } },
            placeholder = { Text("Search photos, text and descriptions") }
        ) {}
    } else {
        TopAppBar(
            title = {
                Text(
                    text = when (selectedTab) { 1 -> "Collections"; 2 -> "Favorites"; else -> "PhotoLens" },
                    style = MaterialTheme.typography.titleLarge
                )
            },
            actions = {
                IconButton(onClick = onSearchToggle) { Icon(Icons.Default.Search, contentDescription = "Search") }
                if (selectedTab != 1) {
                    IconButton(onClick = onToggleView) {
                        Icon(if (viewMode == ViewMode.GRID) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView,
                            contentDescription = if (viewMode == ViewMode.GRID) "List view" else "Grid view")
                    }
                }
                IconButton(onClick = onMoreClick) { Icon(Icons.Default.MoreVert, contentDescription = "More options") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionTopBar(
    selectedCount: Int, vaultEnabled: Boolean, onClearSelection: () -> Unit, onFavorite: () -> Unit,
    onGenerate: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit,
    onMoveToAlbum: () -> Unit, onCopyToAlbum: () -> Unit, onAsk: () -> Unit,
    onRecognizeText: () -> Unit, onSecure: () -> Unit
) {
    var showMoreActions by remember { mutableStateOf(false) }
    TopAppBar(
        title = { Text("$selectedCount selected") },
        navigationIcon = { IconButton(onClick = onClearSelection) { Icon(Icons.Default.Close, contentDescription = "Clear selection") } },
        actions = {
            IconButton(onClick = onShare) { Icon(Icons.Default.Share, contentDescription = "Share") }
            IconButton(onClick = onAsk) { Icon(Icons.Default.QuestionAnswer, contentDescription = "Ask AI about selected photos") }
            IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, contentDescription = "Delete") }
            Box {
                IconButton(onClick = { showMoreActions = true }) { Icon(Icons.Default.MoreVert, contentDescription = "More actions") }
                DropdownMenu(expanded = showMoreActions, onDismissRequest = { showMoreActions = false }) {
                    DropdownMenuItem(text = { Text("Add to favorites") }, onClick = { onFavorite(); showMoreActions = false }, leadingIcon = { Icon(Icons.Default.Favorite, null) })
                    DropdownMenuItem(text = { Text("Move to album") }, onClick = { onMoveToAlbum(); showMoreActions = false }, leadingIcon = { Icon(Icons.Default.DriveFileMove, null) })
                    DropdownMenuItem(text = { Text("Copy to album") }, onClick = { onCopyToAlbum(); showMoreActions = false }, leadingIcon = { Icon(Icons.Default.ContentCopy, null) })
                    DropdownMenuItem(text = { Text("Generate descriptions") }, onClick = { onGenerate(); showMoreActions = false }, leadingIcon = { Icon(Icons.Default.AutoAwesome, null) })
                    if (selectedCount == 1) {
                        DropdownMenuItem(text = { Text("Recognize text") }, onClick = { onRecognizeText(); showMoreActions = false }, leadingIcon = { Icon(Icons.Default.TextFields, null) })
                    }
                    if (vaultEnabled) {
                        DropdownMenuItem(text = { Text("Move to vault") }, onClick = { onSecure(); showMoreActions = false }, leadingIcon = { Icon(Icons.Default.Lock, null) })
                    }
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.primaryContainer, titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer)
    )
}

@Composable
private fun HomeBottomBar(selectedTab: Int, onTabSelected: (Int) -> Unit) {
    NavigationBar {
        NavigationBarItem(selected = selectedTab == 0, onClick = { onTabSelected(0) }, icon = { Icon(if (selectedTab == 0) Icons.Default.Photo else Icons.Outlined.Photo, null) }, label = { Text("Photos") })
        NavigationBarItem(selected = selectedTab == 1, onClick = { onTabSelected(1) }, icon = { Icon(if (selectedTab == 1) Icons.Default.Collections else Icons.Outlined.Collections, null) }, label = { Text("Collections") })
        NavigationBarItem(selected = selectedTab == 2, onClick = { onTabSelected(2) }, icon = { Icon(if (selectedTab == 2) Icons.Default.Favorite else Icons.Outlined.FavoriteBorder, null) }, label = { Text("Favorites") })
    }
}

// ─── Collections ─────────────────────────────────────────────────────────────

@Composable
private fun CollectionsContent(
    albums: List<Album>,
    smartCollections: List<Album>,
    hasAnyDescriptions: Boolean,
    onAlbumClick: (Album) -> Unit,
    onSmartClick: (String) -> Unit,
    onRefreshSmart: () -> Unit,
    onAlbumLongClick: (Album) -> Unit,
    onSmartLongClick: (Album) -> Unit,
    onGoGenerateDescriptions: () -> Unit
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Smart collections", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                IconButton(onClick = onRefreshSmart) { Icon(Icons.Default.Refresh, contentDescription = "Refresh smart collections") }
            }
        }

        if (smartCollections.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                SmartCollectionsEmptyState(
                    hasAnyDescriptions = hasAnyDescriptions,
                    onGoGenerate = onGoGenerateDescriptions
                )
            }
        } else {
            items(smartCollections) { album ->
                SmartCollectionCard(album, onClick = { onSmartClick(album.name) }, onLongClick = { onSmartLongClick(album) })
            }
        }

        item(span = { GridItemSpan(maxLineSpan) }) {
            Text("Albums", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 16.dp))
        }

        items(albums) { album ->
            AlbumCard(album, onClick = { onAlbumClick(album) }, onLongClick = { onAlbumLongClick(album) })
        }
    }
}

@Composable
private fun SmartCollectionsEmptyState(hasAnyDescriptions: Boolean, onGoGenerate: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
            Text(
                text = if (hasAnyDescriptions) "No categories found yet" else "No AI descriptions yet",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Text(
                text = if (hasAnyDescriptions) {
                    "Categorise photos (or turn on auto-categorise in Settings) to build smart collections."
                } else {
                    "Describe and categorise your photos with AI and they'll be grouped into smart collections here."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (!hasAnyDescriptions) {
                Button(onClick = onGoGenerate) {
                    Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Open AI settings")
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SmartCollectionCard(album: Album, onClick: () -> Unit, onLongClick: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        Column {
            Box {
                AsyncImage(model = album.coverUri, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
                Surface(color = MaterialTheme.colorScheme.primary, shape = RoundedCornerShape(0.dp, 0.dp, 0.dp, 8.dp), modifier = Modifier.align(Alignment.TopEnd)) {
                    Text("AI", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
            Column(Modifier.padding(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(text = album.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (album.isSecure) Icon(Icons.Default.Lock, contentDescription = "Vault album", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                }
                Text(text = "${album.photoCount} photos", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumCard(album: Album, onClick: () -> Unit, onLongClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        Column {
            AsyncImage(model = album.coverUri, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
            Column(Modifier.padding(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(text = album.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (album.isSecure) Icon(Icons.Default.Lock, contentDescription = "Vault album", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                }
                Text(text = "${album.photoCount} photos", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

// ─── Bottom sheets / Menus ───────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CollectionActionsSheet(album: Album, vaultEnabled: Boolean, isSmart: Boolean, onDismiss: () -> Unit, onShare: () -> Unit, onCopyAll: () -> Unit, onRename: () -> Unit, onSecure: () -> Unit, onUnsecure: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle = null) {
        Column(Modifier.padding(bottom = 32.dp)) {
            Text(album.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(16.dp))
            MoreMenuItem(Icons.Default.Share, "Share all") { onShare(); onDismiss() }
            MoreMenuItem(Icons.Default.ContentCopy, "Copy all to another album") { onCopyAll(); onDismiss() }
            if (!isSmart && !album.isSecure) MoreMenuItem(Icons.Default.Edit, "Rename album") { onRename(); onDismiss() }
            if (album.isSecure) MoreMenuItem(Icons.Default.LockOpen, "Restore to gallery") { onUnsecure(); onDismiss() }
            else if (vaultEnabled) MoreMenuItem(Icons.Default.Lock, "Move to vault") { onSecure(); onDismiss() }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoreOptionsMenu(onDismiss: () -> Unit, onNavigate: (String) -> Unit, onSort: () -> Unit, onFilter: () -> Unit) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle = null) {
        Column(Modifier.padding(bottom = 32.dp)) {
            MoreMenuItem(Icons.AutoMirrored.Filled.Sort, "Sort by") { onSort() }
            MoreMenuItem(Icons.Default.FilterList, "Filter") { onFilter() }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            MoreMenuItem(Icons.Default.Settings, "Settings") { onNavigate("settings") }
            MoreMenuItem(Icons.Default.Psychology, "AI models") { onNavigate("model_config") }
            MoreMenuItem(Icons.AutoMirrored.Filled.Help, "Help & Support") { onNavigate("help_support") }
            MoreMenuItem(Icons.Default.Info, "About PhotoLens") { onNavigate("about") }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            MoreMenuItem(Icons.Default.Share, "Share PhotoLens") {
                val shareText = "PhotoLens is a free photo gallery with an offline AI assistant: it describes photos, " +
                    "reads text in them, sorts them into smart collections and answers questions — all on your device.\n\n" +
                    "Download it free: https://photolens.susantswain.com/download"
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, shareText)
                }, "Share PhotoLens"))
                onDismiss()
            }
            MoreMenuItem(Icons.Default.PrivacyTip, "Privacy Policy") { onNavigate("privacy_policy"); onDismiss() }
            MoreMenuItem(Icons.Default.Description, "Terms of Use") { onNavigate("terms"); onDismiss() }
            MoreMenuItem(Icons.AutoMirrored.Filled.LibraryBooks, "Open-source licenses") { onNavigate("oss_licenses"); onDismiss() }
            MoreMenuItem(Icons.Default.Language, "PhotoLens Website") {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://photolens.susantswain.com")))
                onDismiss()
            }
            MoreMenuItem(Icons.Default.Person, "Developer Website") {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://susantswain.com")))
                onDismiss()
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MoreMenuItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    ListItem(headlineContent = { Text(label) }, leadingContent = { Icon(icon, null) }, modifier = Modifier.fillMaxWidth().clickable { onClick() })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SortBottomSheet(currentOption: SortOption, onDismiss: () -> Unit, onSortChange: (SortOption) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle = null) {
        Column(Modifier.padding(bottom = 32.dp)) {
            Text("Sort Photos By", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp))
            SortOption.entries.forEach { option ->
                val label = when (option) {
                    SortOption.DATE_TAKEN_DESC -> "Date taken (newest first)"
                    SortOption.DATE_TAKEN_ASC -> "Date taken (oldest first)"
                    SortOption.DATE_ADDED_DESC -> "Date added (newest first)"
                    SortOption.DATE_ADDED_ASC -> "Date added (oldest first)"
                    SortOption.FILE_NAME_ASC -> "File name (A-Z)"
                    SortOption.FILE_NAME_DESC -> "File name (Z-A)"
                    SortOption.FILE_SIZE_DESC -> "File size (largest first)"
                    SortOption.FILE_SIZE_ASC -> "File size (smallest first)"
                }
                ListItem(headlineContent = { Text(label) }, trailingContent = { RadioButton(selected = currentOption == option, onClick = null) }, modifier = Modifier.clickable { onSortChange(option) })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FilterBottomSheet(settings: AppSettings, onDismiss: () -> Unit, onFilterChange: ((AppSettings) -> AppSettings) -> Unit) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle = null) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 32.dp).verticalScroll(rememberScrollState())) {
            Text("Filter", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 16.dp))
            FilterToggleRow("Show videos", settings.showVideos) { v -> onFilterChange { it.copy(showVideos = v) } }
            FilterToggleRow("Show screenshots", settings.showScreenshots) { v -> onFilterChange { it.copy(showScreenshots = v) } }
            FilterToggleRow("Show RAW photos", settings.showRawPhotos) { v -> onFilterChange { it.copy(showRawPhotos = v) } }
            FilterToggleRow("Show hidden files", settings.showHiddenFiles) { v -> onFilterChange { it.copy(showHiddenFiles = v) } }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("Dimensions", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = if (settings.minWidth > 0) settings.minWidth.toString() else "", onValueChange = { v -> onFilterChange { it.copy(minWidth = v.filter(Char::isDigit).toIntOrNull() ?: 0) } }, label = { Text("Min Width") }, modifier = Modifier.weight(1f), singleLine = true, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                OutlinedTextField(value = if (settings.maxWidth < Int.MAX_VALUE) settings.maxWidth.toString() else "", onValueChange = { v -> onFilterChange { it.copy(maxWidth = v.filter(Char::isDigit).toIntOrNull() ?: Int.MAX_VALUE) } }, label = { Text("Max Width") }, modifier = Modifier.weight(1f), singleLine = true, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = if (settings.minHeight > 0) settings.minHeight.toString() else "", onValueChange = { v -> onFilterChange { it.copy(minHeight = v.filter(Char::isDigit).toIntOrNull() ?: 0) } }, label = { Text("Min Height") }, modifier = Modifier.weight(1f), singleLine = true, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                OutlinedTextField(value = if (settings.maxHeight < Int.MAX_VALUE) settings.maxHeight.toString() else "", onValueChange = { v -> onFilterChange { it.copy(maxHeight = v.filter(Char::isDigit).toIntOrNull() ?: Int.MAX_VALUE) } }, label = { Text("Max Height") }, modifier = Modifier.weight(1f), singleLine = true, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("Date Range", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedCard(onClick = { val c = java.util.Calendar.getInstance(); if (settings.fromDate > 0) c.timeInMillis = settings.fromDate; android.app.DatePickerDialog(context, { _, y, m, d -> val cal = java.util.Calendar.getInstance().apply { set(y, m, d, 0, 0, 0) }; onFilterChange { it.copy(fromDate = cal.timeInMillis) } }, c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH)).show() }, modifier = Modifier.weight(1f)) { Column(Modifier.padding(12.dp)) { Text("From Date", style = MaterialTheme.typography.labelSmall); Text(if (settings.fromDate > 0) formatDateShort(settings.fromDate) else "Any", style = MaterialTheme.typography.bodyMedium) } }
                OutlinedCard(onClick = { val c = java.util.Calendar.getInstance(); if (settings.toDate < Long.MAX_VALUE) c.timeInMillis = settings.toDate; android.app.DatePickerDialog(context, { _, y, m, d -> val cal = java.util.Calendar.getInstance().apply { set(y, m, d, 23, 59, 59) }; onFilterChange { it.copy(toDate = cal.timeInMillis) } }, c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH)).show() }, modifier = Modifier.weight(1f)) { Column(Modifier.padding(12.dp)) { Text("To Date", style = MaterialTheme.typography.labelSmall); Text(if (settings.toDate < Long.MAX_VALUE) formatDateShort(settings.toDate) else "Any", style = MaterialTheme.typography.bodyMedium) } }
            }
            if (settings.fromDate > 0 || settings.toDate < Long.MAX_VALUE) { TextButton(onClick = { onFilterChange { it.copy(fromDate = 0, toDate = Long.MAX_VALUE) } }) { Text("Clear dates") } }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("Photo type", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            val commonMimeTypes = listOf("image/jpeg", "image/png", "image/webp", "image/heif", "image/heic", "image/gif")
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                commonMimeTypes.forEach { mime ->
                    val isSelected = settings.mimeTypes.contains(mime)
                    FilterChip(selected = isSelected, onClick = { onFilterChange { it.copy(mimeTypes = if (mime in it.mimeTypes) it.mimeTypes - mime else it.mimeTypes + mime) } }, label = { Text(mime.split("/").last().uppercase()) })
                }
            }
            Spacer(Modifier.height(16.dp))
            Button(onClick = { onFilterChange { it.withDefaultFilters() } }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer)) { Text("Reset all filters") }
        }
    }
}

@Composable
private fun FilterToggleRow(label: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    ListItem(headlineContent = { Text(label) }, trailingContent = { Switch(checked = checked, onCheckedChange = null) }, modifier = Modifier.clickable(role = Role.Switch) { onToggle(!checked) })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AlbumPickerSheet(title: String, albums: List<Album>, onDismiss: () -> Unit, onAlbumSelected: (String) -> Unit) {
    var showNewAlbum by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle = null) {
        Column(Modifier.padding(bottom = 32.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(16.dp))
            LazyColumn {
                item {
                    ListItem(headlineContent = { Text("New album…") }, leadingContent = { Icon(Icons.Default.CreateNewFolder, null, Modifier.size(40.dp).padding(8.dp)) }, modifier = Modifier.clickable { showNewAlbum = true })
                }
                items(albums) { album ->
                    ListItem(headlineContent = { Text(album.name) }, supportingContent = { Text("${album.photoCount} photos") }, leadingContent = { AsyncImage(model = album.coverUri, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(40.dp).clip(MaterialTheme.shapes.extraSmall)) }, modifier = Modifier.clickable { onAlbumSelected(album.name) })
                }
            }
        }
    }
    if (showNewAlbum) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewAlbum = false },
            title = { Text("New album") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Album name") }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { Button(onClick = { showNewAlbum = false; onAlbumSelected(name.trim()) }, enabled = name.isNotBlank()) { Text("Create") } },
            dismissButton = { TextButton(onClick = { showNewAlbum = false }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewPhotoBottomSheet(onDismiss: () -> Unit, onTakePhoto: () -> Unit, onUploadPhoto: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle = null) {
        Column(Modifier.padding(bottom = 32.dp)) {
            ListItem(headlineContent = { Text("Take photo") }, leadingContent = { Icon(Icons.Default.PhotoCamera, null) }, modifier = Modifier.clickable { onTakePhoto() })
            ListItem(headlineContent = { Text("Open a photo") }, leadingContent = { Icon(Icons.Default.FileOpen, null) }, modifier = Modifier.clickable { onUploadPhoto() })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhotoActionsSheet(onDismiss: () -> Unit, onPhotoClick: () -> Unit, onGenerate: () -> Unit, onAsk: () -> Unit, onShare: () -> Unit, onRecognizeText: () -> Unit, onDelete: () -> Unit, onSelect: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle = null) {
        Column(Modifier.padding(bottom = 32.dp)) {
            MoreMenuItem(Icons.Default.OpenInFull, "Open") { onPhotoClick() }
            MoreMenuItem(Icons.Default.CheckCircle, "Select") { onSelect(); onDismiss() }
            MoreMenuItem(Icons.Default.Share, "Share") { onShare(); onDismiss() }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), thickness = 0.5.dp)
            MoreMenuItem(Icons.Default.AutoAwesome, "Describe with AI") { onGenerate(); onDismiss() }
            MoreMenuItem(Icons.Default.TextFields, "Recognize text") { onRecognizeText(); onDismiss() }
            MoreMenuItem(Icons.Default.QuestionAnswer, "Ask about this photo") { onAsk(); onDismiss() }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), thickness = 0.5.dp)
            ListItem(headlineContent = { Text("Delete", color = MaterialTheme.colorScheme.error) }, leadingContent = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) }, modifier = Modifier.clickable { onDelete(); onDismiss() })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OcrBottomSheet(text: String?, isLoading: Boolean, onDismiss: () -> Unit, context: Context) {
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle = null) {
        Column(Modifier.fillMaxWidth().padding(16.dp).padding(bottom = 32.dp)) {
            Text("Recognized text", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            if (isLoading && text == null) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            else {
                val displayText = text ?: ""
                Box(Modifier.fillMaxWidth().heightIn(max = 300.dp).verticalScroll(rememberScrollState()).background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.small).padding(12.dp)) {
                    val elements = remember(displayText) { parseMarkdown(displayText) }
                    MarkdownBody(elements = elements)
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Recognized text", displayText)); Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show() }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.ContentCopy, null); Spacer(Modifier.width(8.dp)); Text("Copy") }
                    Button(onClick = { shareText(context, displayText) }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.Share, null); Spacer(Modifier.width(8.dp)); Text("Share") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BusySheet(label: String, progress: Float?) {
    ModalBottomSheet(
        onDismissRequest = {},
        dragHandle = null,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { false })
    ) {
        Column(Modifier.fillMaxWidth().padding(24.dp).padding(bottom = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            if (progress != null) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape))
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape))
            }
        }
    }
}
