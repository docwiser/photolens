package com.photolens.ui.screens.home

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.photolens.data.local.ModelDownloadService
import com.photolens.data.model.*
import com.photolens.ui.components.PhotoList
import com.photolens.ui.Screen
import com.photolens.util.*
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    onPhotoClick: (Long) -> Unit,
    onNavigate: (String) -> Unit,
    onAsk: (String) -> Unit,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    
    // State for Sheets and Dialogs
    var showMoreMenu by remember { mutableStateOf(false) }
    var showSearchBar by remember { mutableStateOf(false) }
    var actionPhoto by remember { mutableStateOf<Photo?>(null) }
    var actionCollection by remember { mutableStateOf<Album?>(null) }
    var showNewPhotoSheet by remember { mutableStateOf(false) }
    var showModelDownloadDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showSortSheet by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf<Album?>(null) }
    var showAuthPrompt by remember { mutableStateOf<Album?>(null) }
    var showAlbumPickerForCopy by remember { mutableStateOf<Album?>(null) }
    var showAlbumPickerForBulk by remember { mutableStateOf(false) }

    // Check model download on start
    LaunchedEffect(Unit) {
        val models = loadModels(context)
        if (!models.any { ModelDownloadService.isModelDownloaded(context, it.filename) }) {
            showModelDownloadDialog = true
        }
    }

    // Photo picker and camera launchers
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { onNavigate("photo/-1?uri=${it}") }
    }

    var tempPhotoUri by remember { mutableStateOf<Uri?>(null) }
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        if (success) {
            tempPhotoUri?.let { onNavigate("photo/-1?uri=${it}") }
        }
    }

    Scaffold(
        topBar = {
            if (uiState.isSelectionMode) {
                SelectionTopBar(
                    selectedCount = uiState.selectedPhotoIds.size,
                    onClearSelection = viewModel::clearSelection,
                    onFavorite = { viewModel.bulkFavorite(true) },
                    onGenerate = { viewModel.bulkGenerateDescriptions() },
                    onShare = {
                        val selectedPhotos = uiState.photos.filter { uiState.selectedPhotoIds.contains(it.id) }
                        sharePhotos(context, selectedPhotos.map { it.uri }, settings)
                    },
                    onDelete = { showDeleteConfirm = true },
                    onAddToCollection = { showAlbumPickerForBulk = true },
                    onRecognizeText = viewModel::bulkRecognizeText
                )
            } else {
                HomeTopBar(
                    showSearch = showSearchBar,
                    searchQuery = uiState.searchQuery,
                    viewMode = uiState.viewMode,
                    currentAlbum = uiState.currentAlbum,
                    currentSmartCategory = uiState.currentSmartCategory,
                    selectedTab = uiState.selectedTab,
                    onSearchToggle = { showSearchBar = !showSearchBar },
                    onSearchChange = viewModel::onSearch,
                    onToggleView = viewModel::toggleViewMode,
                    onMoreClick = { showMoreMenu = true },
                    onClearFilter = { 
                        viewModel.setAlbum(null)
                        viewModel.setSmartCategory(null)
                    }
                )
            }
        },
        bottomBar = {
            HomeBottomBar(
                selectedTab = uiState.selectedTab,
                onTabSelected = viewModel::setTab
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showNewPhotoSheet = true },
                modifier = Modifier.semantics { contentDescription = "New Photo" }
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding)) {
            if (uiState.isLoading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        modifier = Modifier.semantics { contentDescription = "Loading photos" }
                    )
                }
            } else {
                when (uiState.selectedTab) {
                    0, 2 -> { // Photos or Favorites
                        PhotoList(
                            photos = uiState.filteredPhotos,
                            viewMode = uiState.viewMode,
                            gridColumns = uiState.gridColumns,
                            showDescriptionInGallery = uiState.showDescriptionInGallery,
                            isSelectionMode = uiState.isSelectionMode,
                            selectedPhotoIds = uiState.selectedPhotoIds,
                            onPhotoClick = { id ->
                                if (uiState.isSelectionMode) viewModel.togglePhotoSelection(id)
                                else onPhotoClick(id)
                            },
                            onPhotoLongClick = { photo ->
                                if (uiState.isSelectionMode) viewModel.togglePhotoSelection(photo.id)
                                else actionPhoto = photo
                            },
                            onVisibleChanged = viewModel::onVisiblePhotosChanged
                        )
                    }
                    1 -> { // Collections
                        CollectionsContent(
                            albums = uiState.albums,
                            smartCollections = uiState.smartCollections,
                            onAlbumClick = { album ->
                                if (album.isSecure) showAuthPrompt = album
                                else onNavigate(Screen.List.createRoute(album.name))
                            },
                            onSmartClick = { name ->
                                val album = uiState.smartCollections.find { it.name == name }
                                if (album?.isSecure == true) showAuthPrompt = album
                                else onNavigate(Screen.List.createRoute(name))
                            },
                            onRefreshSmart = viewModel::loadSmartCollections,
                            onAlbumLongClick = { actionCollection = it },
                            onSmartLongClick = { actionCollection = it },
                            autoRefresh = settings.autoRefreshCollections
                        )
                    }
                }
            }

            // Sheets and Dialogs
            if (showMoreMenu) {
                MoreOptionsMenu(
                    onDismiss = { showMoreMenu = false },
                    onNavigate = { route ->
                        showMoreMenu = false
                        onNavigate(route)
                    },
                    onSort = { showMoreMenu = false; showSortSheet = true },
                    onFilter = { showMoreMenu = false; showFilterSheet = true }
                )
            }

            if (showSortSheet) {
                SortBottomSheet(
                    currentOption = settings.sortOption,
                    onDismiss = { showSortSheet = false },
                    onSortChange = { option ->
                        viewModel.updateSort(option)
                        showSortSheet = false
                    }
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
                    isSecure = album.isSecure,
                    onDismiss = { actionCollection = null },
                    onShare = { viewModel.shareCollection(album) },
                    onCopyAll = { showAlbumPickerForCopy = album },
                    onRename = { showRenameDialog = album },
                    onSecure = { viewModel.toggleCollectionSecurity(album, true) },
                    onUnsecure = { viewModel.toggleCollectionSecurity(album, false) }
                )
            }

            if (showAlbumPickerForCopy != null) {
                AlbumPickerSheet(
                    albums = uiState.albums,
                    onDismiss = { showAlbumPickerForCopy = null },
                    onAlbumSelected = { targetAlbum ->
                        showAlbumPickerForCopy?.let { sourceAlbum ->
                            viewModel.copyCollectionTo(sourceAlbum, targetAlbum.name)
                        }
                        showAlbumPickerForCopy = null
                    }
                )
            }

            if (showAlbumPickerForBulk) {
                AlbumPickerSheet(
                    albums = uiState.albums,
                    onDismiss = { showAlbumPickerForBulk = false },
                    onAlbumSelected = { album ->
                        viewModel.bulkAddToCollection(album.name)
                        showAlbumPickerForBulk = false
                    }
                )
            }

            showRenameDialog?.let { album ->
                var newName by remember { mutableStateOf(album.name) }
                AlertDialog(
                    onDismissRequest = { showRenameDialog = null },
                    title = { Text("Rename Collection") },
                    text = {
                        OutlinedTextField(
                            value = newName,
                            onValueChange = { newName = it },
                            label = { Text("Collection Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                        )
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                viewModel.renameCollection(album, newName)
                                showRenameDialog = null
                            },
                            enabled = newName.isNotBlank() && newName != album.name
                        ) { Text("Rename") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showRenameDialog = null }) { Text("Cancel") }
                    }
                )
            }

            showAuthPrompt?.let { album ->
                val activity = context as? FragmentActivity
                if (activity != null) {
                    LaunchedEffect(album) {
                        authenticate(
                            activity = activity,
                            title = "Unlock ${album.name}",
                            onSuccess = {
                                onNavigate(Screen.List.createRoute(album.name))
                                showAuthPrompt = null
                            },
                            onError = {
                                showAuthPrompt = null
                            }
                        )
                    }
                } else {
                    LaunchedEffect(album) {
                        onNavigate(Screen.List.createRoute(album.name))
                        showAuthPrompt = null
                    }
                }
            }

            if (showNewPhotoSheet) {
                NewPhotoBottomSheet(
                    onDismiss = { showNewPhotoSheet = false },
                    onTakePhoto = {
                        showNewPhotoSheet = false
                        val file = File(context.cacheDir, "temp_photo_${System.currentTimeMillis()}.jpg")
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
                        tempPhotoUri = uri
                        cameraLauncher.launch(uri)
                    },
                    onUploadPhoto = {
                        showNewPhotoSheet = false
                        photoPickerLauncher.launch("image/*")
                    }
                )
            }

            if (showModelDownloadDialog) {
                AlertDialog(
                    onDismissRequest = { showModelDownloadDialog = false },
                    title = { Text("Model not downloaded") },
                    text = { Text("An offline AI Model isn't downloaded on your device. Without it, you'll be able to browse photos like a normal gallery. For offline image description and question-answering, a model needs to be downloaded. Would you want to download a model now?") },
                    confirmButton = {
                        Button(onClick = {
                            showModelDownloadDialog = false
                            onNavigate("model_config")
                        }) {
                            Text("Yes")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showModelDownloadDialog = false }) {
                            Text("No")
                        }
                    }
                )
            }

            actionPhoto?.let { photo ->
                PhotoActionsSheet(
                    photo = photo,
                    onDismiss = { actionPhoto = null },
                    onPhotoClick = { onPhotoClick(photo.id); actionPhoto = null },
                    onGenerate = { viewModel.requestManualGeneration(photo.id) },
                    onAsk = { actionPhoto = null; onAsk(photo.uri.toString()) },
                    onRecognizeText = { 
                        actionPhoto = null
                        viewModel.recognizeText(photo)
                    },
                    onDelete = {
                        showDeleteConfirm = true
                    },
                    onSelect = {
                        viewModel.togglePhotoSelection(photo.id)
                        actionPhoto = null
                    },
                    context = context,
                    settings = settings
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
                                actionPhoto?.let { viewModel.deletePhoto(it.id) }
                                showDeleteConfirm = false
                                actionPhoto = null
                            }
                        ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
                    }
                )
            }

            if (uiState.ocrText != null || uiState.isOcrLoading) {
                OcrBottomSheet(
                    text = uiState.ocrText,
                    isLoading = uiState.isOcrLoading,
                    onDismiss = viewModel::clearOcr,
                    context = context,
                    settings = settings,
                    viewModel = viewModel
                )
            }

            uiState.securityProgress?.let { progress ->
                SecurityProgressBottomSheet(
                    label = uiState.securityOperationLabel,
                    progress = progress
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeTopBar(
    showSearch: Boolean,
    searchQuery: String,
    viewMode: ViewMode,
    currentAlbum: Album?,
    currentSmartCategory: String?,
    selectedTab: Int,
    onSearchToggle: () -> Unit,
    onSearchChange: (String) -> Unit,
    onToggleView: () -> Unit,
    onMoreClick: () -> Unit,
    onClearFilter: () -> Unit
) {
    if (showSearch) {
        SearchBar(
            query = searchQuery,
            onQueryChange = onSearchChange,
            onSearch = {},
            active = false,
            onActiveChange = {},
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            leadingIcon = {
                IconButton(onClick = onSearchToggle) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                }
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(Icons.Default.Clear, contentDescription = "Clear search")
                    }
                }
            },
            placeholder = { Text("Search photos") }
        ) {}
    } else {
        TopAppBar(
            title = {
                val title = when {
                    currentAlbum != null -> currentAlbum.name
                    currentSmartCategory != null -> currentSmartCategory
                    selectedTab == 1 -> "Collections"
                    selectedTab == 2 -> "Favorites"
                    else -> "PhotoLens"
                }
                Column {
                    Text(text = title, style = MaterialTheme.typography.titleLarge)
                    if (currentAlbum != null || currentSmartCategory != null) {
                        val count = currentAlbum?.photoCount ?: 0
                        Text(
                            if (count > 0) "$count photos" else "AI Collection",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            navigationIcon = {
                if (currentAlbum != null || currentSmartCategory != null) {
                    IconButton(onClick = onClearFilter) {
                        Icon(Icons.Default.Close, contentDescription = "Clear filter")
                    }
                }
            },
            actions = {
                IconButton(onClick = onSearchToggle) {
                    Icon(Icons.Default.Search, contentDescription = "Search")
                }
                if (selectedTab != 1) {
                    IconButton(onClick = onToggleView) {
                        Icon(
                            if (viewMode == ViewMode.GRID) Icons.Default.ViewList else Icons.Default.GridView,
                            contentDescription = if (viewMode == ViewMode.GRID) "Switch to list view" else "Switch to grid view"
                        )
                    }
                }
                IconButton(onClick = onMoreClick) {
                    Icon(Icons.Default.MoreVert, contentDescription = "More options")
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionTopBar(
    selectedCount: Int,
    onClearSelection: () -> Unit,
    onFavorite: () -> Unit,
    onGenerate: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onAddToCollection: () -> Unit,
    onRecognizeText: () -> Unit
) {
    var showMoreActions by remember { mutableStateOf(false) }

    TopAppBar(
        title = { Text("$selectedCount photo${if (selectedCount > 1) "s" else ""} selected") },
        navigationIcon = {
            IconButton(onClick = onClearSelection) {
                Icon(Icons.Default.Close, contentDescription = "Clear selection")
            }
        },
        actions = {
            IconButton(onClick = onShare) {
                Icon(Icons.Default.Share, contentDescription = "Share")
            }
            IconButton(onClick = onAddToCollection) {
                Icon(Icons.Default.CreateNewFolder, contentDescription = "Add to collection")
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Delete")
            }
            Box {
                IconButton(onClick = { showMoreActions = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "More bulk actions")
                }
                DropdownMenu(
                    expanded = showMoreActions,
                    onDismissRequest = { showMoreActions = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Add to favorites") },
                        onClick = { onFavorite(); showMoreActions = false },
                        leadingIcon = { Icon(Icons.Default.Favorite, null) }
                    )
                    DropdownMenuItem(
                        text = { Text("Generate descriptions") },
                        onClick = { onGenerate(); showMoreActions = false },
                        leadingIcon = { Icon(Icons.Default.AutoAwesome, null) }
                    )
                    DropdownMenuItem(
                        text = { Text("Recognize text") },
                        onClick = { onRecognizeText(); showMoreActions = false },
                        leadingIcon = { Icon(Icons.Default.TextFields, null) }
                    )
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer
        )
    )
}

@Composable
private fun HomeBottomBar(
    selectedTab: Int,
    onTabSelected: (Int) -> Unit
) {
    NavigationBar {
        NavigationBarItem(
            selected = selectedTab == 0,
            onClick = { onTabSelected(0) },
            icon = { Icon(if (selectedTab == 0) Icons.Default.Photo else Icons.Outlined.Photo, contentDescription = null) },
            label = { Text("Photos") }
        )
        NavigationBarItem(
            selected = selectedTab == 1,
            onClick = { onTabSelected(1) },
            icon = { Icon(if (selectedTab == 1) Icons.Default.Collections else Icons.Outlined.Collections, contentDescription = null) },
            label = { Text("Collections") }
        )
        NavigationBarItem(
            selected = selectedTab == 2,
            onClick = { onTabSelected(2) },
            icon = { Icon(if (selectedTab == 2) Icons.Default.Favorite else Icons.Outlined.FavoriteBorder, contentDescription = null) },
            label = { Text("Favorites") }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoList(
    photos: List<Photo>,
    viewMode: ViewMode,
    gridColumns: Int,
    showDescriptionInGallery: Boolean,
    isSelectionMode: Boolean,
    selectedPhotoIds: Set<Long>,
    onPhotoClick: (Long) -> Unit,
    onPhotoLongClick: (Photo) -> Unit,
    onVisibleChanged: (List<Long>) -> Unit
) {
    if (photos.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No photos found", style = MaterialTheme.typography.bodyLarge)
        }
        return
    }

    val groupedPhotos = remember(photos) { photos.groupBy { formatDateShort(it.dateTaken) } }

    if (viewMode == ViewMode.GRID) {
        val gridState = rememberLazyGridState()
        val visibleItems by remember { derivedStateOf { gridState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? Long } } }
        LaunchedEffect(visibleItems) { onVisibleChanged(visibleItems) }

        LazyVerticalGrid(
            columns = GridCells.Fixed(gridColumns),
            state = gridState,
            contentPadding = PaddingValues(2.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            groupedPhotos.forEach { (date, photosInDate) ->
                item(span = { GridItemSpan(maxLineSpan) }, key = "header_$date") {
                    DateHeader(date)
                }
                items(photosInDate, key = { it.id }) { photo ->
                    GridPhotoItem(
                        photo = photo,
                        showDescription = showDescriptionInGallery,
                        isSelected = selectedPhotoIds.contains(photo.id),
                        isSelectionMode = isSelectionMode,
                        onClick = { onPhotoClick(photo.id) },
                        onLongClick = { onPhotoLongClick(photo) }
                    )
                }
            }
        }
    } else {
        val listState = rememberLazyListState()
        val visibleItems by remember { derivedStateOf { listState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? Long } } }
        LaunchedEffect(visibleItems) { onVisibleChanged(visibleItems) }

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            groupedPhotos.forEach { (date, photosInDate) ->
                stickyHeader(key = "header_$date") { DateHeader(date, isSticky = true) }
                items(photosInDate, key = { it.id }) { photo ->
                    ListPhotoItem(
                        photo = photo,
                        showDescription = showDescriptionInGallery,
                        isSelected = selectedPhotoIds.contains(photo.id),
                        isSelectionMode = isSelectionMode,
                        onClick = { onPhotoClick(photo.id) },
                        onLongClick = { onPhotoLongClick(photo) }
                    )
                }
            }
        }
    }
}

@Composable
private fun DateHeader(date: String, isSticky: Boolean = false) {
    Surface(
        color = if (isSticky) MaterialTheme.colorScheme.surface.copy(alpha = 0.95f) else Color.Transparent,
        modifier = Modifier.fillMaxWidth().semantics { heading() }
    ) {
        Text(
            text = date,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridPhotoItem(
    photo: Photo,
    showDescription: Boolean,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .padding(1.dp)
            .clip(MaterialTheme.shapes.small)
            .semantics {
                contentDescription = buildPhotoContentDescription(photo)
                selected = isSelected
            }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        AsyncImage(
            model = photo.uri,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().alpha(if (isSelected) 0.7f else 1.0f)
        )
        if (isSelected) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))) {
                Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp))
            }
        }
        if (photo.descriptionState == DescriptionState.GENERATING) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).size(24.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ListPhotoItem(
    photo: Photo,
    showDescription: Boolean,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = buildPhotoContentDescription(photo)
                selected = isSelected
            }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(model = photo.uri, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(72.dp).clip(MaterialTheme.shapes.small))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(text = formatDateShort(photo.dateTaken), style = MaterialTheme.typography.labelMedium)
                if (showDescription && photo.description != null) {
                    Text(text = photo.description, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun CollectionsContent(
    albums: List<Album>,
    smartCollections: List<Album>,
    onAlbumClick: (Album) -> Unit,
    onSmartClick: (String) -> Unit,
    onRefreshSmart: () -> Unit,
    onAlbumLongClick: (Album) -> Unit,
    onSmartLongClick: (Album) -> Unit,
    autoRefresh: Boolean = true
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
                Text("AI Smart Collections", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f).semantics { heading() })
                IconButton(onClick = onRefreshSmart) { Icon(Icons.Default.Refresh, contentDescription = "Refresh smart collections") }
            }
        }
        items(smartCollections) { album ->
            SmartCollectionCard(album, onClick = { onSmartClick(album.name) }, onLongClick = { onSmartLongClick(album) })
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text("Local Albums", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 16.dp).semantics { heading() })
        }
        items(albums) { album ->
            AlbumCard(album, onClick = { onAlbumClick(album) }, onLongClick = { onAlbumLongClick(album) })
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SmartCollectionCard(album: Album, onClick: () -> Unit, onLongClick: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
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
                    if (album.isSecure) Icon(Icons.Default.Lock, contentDescription = "Secure collection", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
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
                    if (album.isSecure) Icon(Icons.Default.Lock, contentDescription = "Secure collection", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                }
                Text(text = "${album.photoCount} photos", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CollectionActionsSheet(
    album: Album,
    isSecure: Boolean,
    onDismiss: () -> Unit,
    onShare: () -> Unit,
    onCopyAll: () -> Unit,
    onRename: () -> Unit,
    onSecure: () -> Unit,
    onUnsecure: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle=null) {
        Column(Modifier.padding(bottom = 32.dp)) {
            Text(album.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(16.dp).semantics { heading() })
            MoreMenuItem(Icons.Default.Share, "Share all images") { onShare(); onDismiss() }
            MoreMenuItem(Icons.Default.ContentCopy, "Copy all to another collection") { onCopyAll(); onDismiss() }
            MoreMenuItem(Icons.Default.Edit, "Rename collection") { onRename(); onDismiss() }
            if (isSecure) MoreMenuItem(Icons.Default.LockOpen, "Make collection public") { onUnsecure(); onDismiss() }
            else MoreMenuItem(Icons.Default.Security, "Make collection secure") { onSecure(); onDismiss() }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoreOptionsMenu(
    onDismiss: () -> Unit,
    onNavigate: (String) -> Unit,
    onSort: () -> Unit,
    onFilter: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle = null) {
        Column(Modifier.padding(bottom = 32.dp)) {
            MoreMenuItem(Icons.Default.Sort, "Sort by") { onSort() }
            MoreMenuItem(Icons.Default.FilterList, "Filter") { onFilter() }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            MoreMenuItem(Icons.Default.Settings, "Settings") { onNavigate("settings") }
            MoreMenuItem(Icons.Default.Psychology, "Models manager") { onNavigate("model_config") }
            MoreMenuItem(Icons.Default.Help, "Help & Support") { onNavigate("help_support") }
            MoreMenuItem(Icons.Default.Info, "About PhotoLens") { onNavigate("about") }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MoreMenuItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        leadingContent = { Icon(icon, null) },
        modifier = Modifier.fillMaxWidth().clickable(onClickLabel = label) { onClick() }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SortBottomSheet(
    currentOption: SortOption,
    onDismiss: () -> Unit,
    onSortChange: (SortOption) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle=null) {
        Column(Modifier.padding(bottom = 32.dp)) {
            Text("Sort Photos By", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp).semantics { heading() })
            SortOption.values().forEach { option ->
                val label = when(option) {
                    SortOption.DATE_TAKEN_DESC -> "Date taken (newest first)"
                    SortOption.DATE_TAKEN_ASC -> "Date taken (oldest first)"
                    SortOption.DATE_ADDED_DESC -> "Date added (newest first)"
                    SortOption.DATE_ADDED_ASC -> "Date added (oldest first)"
                    SortOption.FILE_NAME_ASC -> "File Name (A-Z)"
                    SortOption.FILE_NAME_DESC -> "File name (Z-A)"
                    SortOption.FILE_SIZE_DESC -> "File size (largest first)"
                    SortOption.FILE_SIZE_ASC -> "File size (smallest first)"
                }
                ListItem(
                    headlineContent = { Text(label) },
                    trailingContent = { RadioButton(selected = currentOption == option, onClick = null) },
                    modifier = Modifier.clickable { onSortChange(option) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FilterBottomSheet(
    settings: AppSettings,
    onDismiss: () -> Unit,
    onFilterChange: (AppSettings) -> Unit
) {
    val context = LocalContext.current

    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle=null) {
        Column(
            Modifier
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text("Filter Media", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 16.dp).semantics { heading() })
            
            FilterToggleRow("Show Videos", settings.showVideos) { onFilterChange(settings.copy(showVideos = it)) }
            FilterToggleRow("Show Screenshots", settings.showScreenshots) { onFilterChange(settings.copy(showScreenshots = it)) }
            FilterToggleRow("Show RAW Photos", settings.showRawPhotos) { onFilterChange(settings.copy(showRawPhotos = it)) }
            FilterToggleRow("Show Hidden Files", settings.showHiddenFiles) { onFilterChange(settings.copy(showHiddenFiles = it)) }
            FilterToggleRow("Group Similar Photos", settings.groupSimilar) { onFilterChange(settings.copy(groupSimilar = it)) }
            
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("Dimensions", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = if (settings.minWidth > 0) settings.minWidth.toString() else "",
                    onValueChange = { onFilterChange(settings.copy(minWidth = it.toIntOrNull() ?: 0)) },
                    label = { Text("Min Width") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                )
                OutlinedTextField(
                    value = if (settings.maxWidth < Int.MAX_VALUE) settings.maxWidth.toString() else "",
                    onValueChange = { onFilterChange(settings.copy(maxWidth = it.toIntOrNull() ?: Int.MAX_VALUE)) },
                    label = { Text("Max Width") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = if (settings.minHeight > 0) settings.minHeight.toString() else "",
                    onValueChange = { onFilterChange(settings.copy(minHeight = it.toIntOrNull() ?: 0)) },
                    label = { Text("Min Height") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                )
                OutlinedTextField(
                    value = if (settings.maxHeight < Int.MAX_VALUE) settings.maxHeight.toString() else "",
                    onValueChange = { onFilterChange(settings.copy(maxHeight = it.toIntOrNull() ?: Int.MAX_VALUE)) },
                    label = { Text("Max Height") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("Date Range", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedCard(
                    onClick = {
                        val calendar = java.util.Calendar.getInstance()
                        if (settings.fromDate > 0) calendar.timeInMillis = settings.fromDate
                        android.app.DatePickerDialog(context, { _, y, m, d ->
                            val cal = java.util.Calendar.getInstance().apply { set(y, m, d, 0, 0, 0) }
                            onFilterChange(settings.copy(fromDate = cal.timeInMillis))
                        }, calendar.get(java.util.Calendar.YEAR), calendar.get(java.util.Calendar.MONTH), calendar.get(java.util.Calendar.DAY_OF_MONTH)).show()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text("From Date", style = MaterialTheme.typography.labelSmall)
                        Text(if (settings.fromDate > 0) formatDateShort(settings.fromDate) else "Any", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                OutlinedCard(
                    onClick = {
                        val calendar = java.util.Calendar.getInstance()
                        if (settings.toDate < Long.MAX_VALUE) calendar.timeInMillis = settings.toDate
                        android.app.DatePickerDialog(context, { _, y, m, d ->
                            val cal = java.util.Calendar.getInstance().apply { set(y, m, d, 23, 59, 59) }
                            onFilterChange(settings.copy(toDate = cal.timeInMillis))
                        }, calendar.get(java.util.Calendar.YEAR), calendar.get(java.util.Calendar.MONTH), calendar.get(java.util.Calendar.DAY_OF_MONTH)).show()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text("To Date", style = MaterialTheme.typography.labelSmall)
                        Text(if (settings.toDate < Long.MAX_VALUE) formatDateShort(settings.toDate) else "Any", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            
            if (settings.fromDate > 0 || settings.toDate < Long.MAX_VALUE) {
                TextButton(onClick = { onFilterChange(settings.copy(fromDate = 0, toDate = Long.MAX_VALUE)) }) {
                    Text("Clear Dates")
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("File Type", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            val commonMimeTypes = listOf("image/jpeg", "image/png", "image/webp", "image/heif", "image/gif", "video/mp4", "video/webm")
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                commonMimeTypes.forEach { mime ->
                    val isSelected = settings.mimeTypes.contains(mime)
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            val newMimes = if (isSelected) settings.mimeTypes - mime else settings.mimeTypes + mime
                            onFilterChange(settings.copy(mimeTypes = newMimes))
                        },
                        label = { Text(mime.split("/").last().uppercase()) }
                    )
                }
            }
            
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = { 
                    onFilterChange(AppSettings().copy(
                        viewMode = settings.viewMode,
                        gridColumns = settings.gridColumns,
                        sortOption = settings.sortOption
                    )) 
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer)
            ) {
                Text("Reset All Filters")
            }
        }
    }
}

@Composable
private fun FilterToggleRow(label: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        modifier = Modifier.clickable(role = Role.Switch) { onToggle(!checked) }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AlbumPickerSheet(
    albums: List<Album>,
    onDismiss: () -> Unit,
    onAlbumSelected: (Album) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle=null) {
        Column(Modifier.padding(bottom = 32.dp)) {
            Text("Select Target Album", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(16.dp).semantics { heading() })
            LazyColumn {
                items(albums) { album ->
                    ListItem(
                        headlineContent = { Text(album.name) },
                        supportingContent = { Text("${album.photoCount} photos") },
                        leadingContent = { AsyncImage(model = album.coverUri, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(40.dp).clip(MaterialTheme.shapes.extraSmall)) },
                        modifier = Modifier.clickable { onAlbumSelected(album) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewPhotoBottomSheet(onDismiss: () -> Unit, onTakePhoto: () -> Unit, onUploadPhoto: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle = null) {
        Column(Modifier.padding(bottom = 32.dp)) {
            ListItem(headlineContent = { Text("Take Photo") }, leadingContent = { Icon(Icons.Default.PhotoCamera, null) }, modifier = Modifier.clickable { onTakePhoto() })
            ListItem(headlineContent = { Text("Upload Photo") }, leadingContent = { Icon(Icons.Default.FileUpload, null) }, modifier = Modifier.clickable { onUploadPhoto() })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhotoActionsSheet(
    photo: Photo,
    onDismiss: () -> Unit,
    onPhotoClick: () -> Unit,
    onGenerate: () -> Unit,
    onAsk: () -> Unit,
    onRecognizeText: () -> Unit,
    onDelete: () -> Unit,
    onSelect: () -> Unit,
    context: Context,
    settings: AppSettings? = null
) {
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle = null) {
        Column(Modifier.padding(bottom = 32.dp)) {
            MoreMenuItem(Icons.Default.OpenInFull, "Open Photo") { onPhotoClick() }
            MoreMenuItem(Icons.Default.CheckCircle, "Select") { onSelect(); onDismiss() }
            MoreMenuItem(Icons.Default.Share, "Send") { sharePhoto(context, photo.uri, settings); onDismiss() }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), thickness = 0.5.dp)
            MoreMenuItem(Icons.Default.AutoAwesome, "Generate Description") { onGenerate(); onDismiss() }
            MoreMenuItem(Icons.Default.TextFields, "Recognise Text") { onRecognizeText(); onDismiss() }
            MoreMenuItem(Icons.Default.QuestionAnswer, "Ask about this photo") { onAsk(); onDismiss() }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), thickness = 0.5.dp)
            ListItem(headlineContent = { Text("Delete Photo", color = MaterialTheme.colorScheme.error) }, leadingContent = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) }, modifier = Modifier.clickable { onDelete(); onDismiss() })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OcrBottomSheet(
    text: String?,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    context: Context,
    settings: AppSettings,
    viewModel: HomeViewModel
) {
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle = null) {
        Column(Modifier.fillMaxWidth().padding(16.dp).padding(bottom = 32.dp)) {
            Text("Recognised Text", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(16.dp))
            if (isLoading && text == null) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            else {
                val displayText = text ?: ""
                Box(Modifier.fillMaxWidth().heightIn(max = 300.dp).verticalScroll(rememberScrollState()).background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.small).padding(12.dp)) {
                    Text(displayText, style = MaterialTheme.typography.bodyMedium)
                }
                
                if (!isLoading && displayText.isNotBlank()) {
                    com.photolens.ui.components.ReaderComponent(
                        text = displayText,
                        settings = settings,
                        ttsManager = viewModel.ttsManager,
                        onOpenSettings = { /* navigate("settings") */ },
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }

                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("OCR Text", displayText)) }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.ContentCopy, contentDescription = null); Spacer(Modifier.width(8.dp)); Text("Copy") }
                    Button(onClick = { shareText(context, displayText) }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.Share, contentDescription = null); Spacer(Modifier.width(8.dp)); Text("Share") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SecurityProgressBottomSheet(
    label: String,
    progress: Float
) {
    ModalBottomSheet(onDismissRequest = {}, dragHandle = null) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(24.dp)
                .padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape)
            )
            Spacer(Modifier.height(8.dp))
            Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
        }
    }
}
