package com.photolens.ui.screens.home

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.photolens.data.local.ModelDownloadService
import com.photolens.data.model.*
import com.photolens.util.*
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onPhotoClick: (Long) -> Unit,
    onNavigate: (String) -> Unit,
    onAsk: (String) -> Unit,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showMoreMenu by remember { mutableStateOf(false) }
    var showSearchBar by remember { mutableStateOf(false) }
    var actionPhoto by remember { mutableStateOf<Photo?>(null) }
    var showNewPhotoSheet by remember { mutableStateOf(false) }
    var showModelDownloadDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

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
                        sharePhotos(context, selectedPhotos.map { it.uri })
                    }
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
                        PhotosContent(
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
                            onAlbumClick = viewModel::setAlbum,
                            onSmartClick = viewModel::setSmartCategory,
                            onRefreshSmart = viewModel::loadSmartCollections
                        )
                    }
                }
            }

            // More menu
            if (showMoreMenu) {
                MoreOptionsMenu(
                    onDismiss = { showMoreMenu = false },
                    onNavigate = { route ->
                        showMoreMenu = false
                        onNavigate(route)
                    }
                )
            }
        }
    }

    // New Photo Bottom Sheet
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

    // Model Download Dialog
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

    // Long press actions bottom sheet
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
            context = context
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
                .padding(horizontal = 8.dp)
                .semantics { contentDescription = "Search photos" },
            leadingIcon = {
                IconButton(
                    onClick = onSearchToggle,
                    modifier = Modifier.semantics { contentDescription = "Back" }
                ) {
                    Icon(Icons.Default.ArrowBack, contentDescription = null)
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
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge
                    )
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
                if (selectedTab != 1) { // Hide search and view toggle for collections
                    IconButton(
                        onClick = onSearchToggle,
                        modifier = Modifier.semantics { contentDescription = "Search" }
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null)
                    }
                    IconButton(
                        onClick = onToggleView,
                        modifier = Modifier.semantics {
                            contentDescription = if (viewMode == ViewMode.GRID) "Switch to list view" else "Switch to grid view"
                        }
                    ) {
                        Icon(
                            if (viewMode == ViewMode.GRID) Icons.Default.ViewList else Icons.Default.GridView,
                            contentDescription = null
                        )
                    }
                }
                IconButton(
                    onClick = onMoreClick,
                    modifier = Modifier.semantics { contentDescription = "More options" }
                ) {
                    Icon(Icons.Default.MoreVert, contentDescription = null)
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
    onShare: () -> Unit
) {
    TopAppBar(
        title = { Text("$selectedCount selected") },
        navigationIcon = {
            IconButton(onClick = onClearSelection) {
                Icon(Icons.Default.Close, contentDescription = "Clear selection")
            }
        },
        actions = {
            IconButton(onClick = onFavorite) {
                Icon(Icons.Default.Favorite, contentDescription = "Add all to favorites")
            }
            IconButton(onClick = onGenerate) {
                Icon(Icons.Default.AutoAwesome, contentDescription = "Generate descriptions for all")
            }
            IconButton(onClick = onShare) {
                Icon(Icons.Default.Share, contentDescription = "Share all")
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            actionIconContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            navigationIconContentColor = MaterialTheme.colorScheme.onPrimaryContainer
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
private fun PhotosContent(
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
            Text(
                "No photos found",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.semantics { contentDescription = "No photos found" }
            )
        }
        return
    }

    // Group photos by date
    val groupedPhotos = remember(photos) {
        photos.groupBy { formatDateShort(it.dateTaken) }
    }

    if (viewMode == ViewMode.GRID) {
        val gridState = rememberLazyGridState()
        val visibleItems by remember {
            derivedStateOf {
                gridState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? Long }
            }
        }
        LaunchedEffect(visibleItems) { onVisibleChanged(visibleItems) }

        LazyVerticalGrid(
            columns = GridCells.Fixed(gridColumns),
            state = gridState,
            contentPadding = PaddingValues(2.dp),
            modifier = Modifier
                .fillMaxSize()
                .semantics {
                    collectionInfo = CollectionInfo(rowCount = -1, columnCount = gridColumns)
                }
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
                        onLongClick = { onPhotoLongClick(photo) },
                        onShowActions = { onPhotoLongClick(photo) }
                    )
                }
            }
        }
    } else {
        val listState = rememberLazyListState()
        val visibleItems by remember {
            derivedStateOf {
                listState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? Long }
            }
        }
        LaunchedEffect(visibleItems) { onVisibleChanged(visibleItems) }
        
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .fillMaxSize()
                .semantics {
                    collectionInfo = CollectionInfo(rowCount = photos.size, columnCount = 1)
                }
        ) {
            groupedPhotos.forEach { (date, photosInDate) ->
                stickyHeader(key = "header_$date") {
                    DateHeader(date, isSticky = true)
                }
                items(photosInDate, key = { it.id }) { photo ->
                    ListPhotoItem(
                        photo = photo,
                        showDescription = showDescriptionInGallery,
                        isSelected = selectedPhotoIds.contains(photo.id),
                        isSelectionMode = isSelectionMode,
                        onClick = { onPhotoClick(photo.id) },
                        onLongClick = { onPhotoLongClick(photo) },
                        onShowActions = { onPhotoLongClick(photo) }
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
        modifier = Modifier
            .fillMaxWidth()
            .semantics { heading() }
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
    onLongClick: () -> Unit,
    onShowActions: () -> Unit
) {
    val contentDesc = if (showDescription) buildPhotoContentDescription(photo)
    else "Photo taken on ${formatPhotoDate(photo.dateTaken)}"

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .padding(1.dp)
            .clip(MaterialTheme.shapes.small)
            .border(
                width = if (isSelected) 3.dp else 0.dp,
                color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                shape = MaterialTheme.shapes.small
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                onClickLabel = if (isSelectionMode) "Select" else "Open photo",
                onLongClickLabel = "Show actions"
            )
            .semantics(mergeDescendants = true) {
                contentDescription = if (isSelected) "Selected, $contentDesc" else contentDesc
                role = Role.Button
                customActions = listOf(
                    CustomAccessibilityAction("Actions for this photo") {
                        onShowActions()
                        true
                    }
                )
            }
    ) {
        AsyncImage(
            model = photo.uri,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .alpha(if (isSelected) 0.7f else 1.0f)
        )
        
        if (isSelected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
                contentAlignment = Alignment.TopEnd
            ) {
                Icon(
                    Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(4.dp)
                )
            }
        }

        // Action button for each photo
        if (!isSelectionMode) {
            IconButton(
                onClick = onShowActions,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(32.dp)
                    .padding(4.dp)
                    .background(Color.Black.copy(alpha = 0.3f), CircleShape)
            ) {
                Icon(
                    Icons.Default.MoreVert,
                    contentDescription = "Actions for this photo",
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        
        // Generating indicator
        if (photo.descriptionState == DescriptionState.GENERATING) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.3f)),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp).semantics { contentDescription = "Generating description" },
                    color = MaterialTheme.colorScheme.onPrimary,
                    strokeWidth = 2.dp
                )
            }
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
    onLongClick: () -> Unit,
    onShowActions: () -> Unit
) {
    val contentDesc = if (showDescription) buildPhotoContentDescription(photo)
    else "Photo taken on ${formatPhotoDate(photo.dateTaken)}"

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
        ),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                onClickLabel = if (isSelectionMode) "Select" else "Open photo",
                onLongClickLabel = "Show actions"
            )
            .semantics(mergeDescendants = true) {
                contentDescription = if (isSelected) "Selected, $contentDesc" else contentDesc
                role = Role.Button
                customActions = listOf(
                    CustomAccessibilityAction("Actions for this photo") {
                        onShowActions()
                        true
                    }
                )
            }
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                AsyncImage(
                    model = photo.uri,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(MaterialTheme.shapes.small)
                        .alpha(if (isSelected) 0.7f else 1.0f)
                )
                if (isSelected) {
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(2.dp)
                            .size(20.dp)
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = formatDateShort(photo.dateTaken),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (showDescription && photo.description != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = photo.description,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (photo.descriptionState == DescriptionState.GENERATING) {
                    LinearProgressIndicator(
                        Modifier.fillMaxWidth().padding(top = 4.dp)
                            .semantics { contentDescription = "Generating description" }
                    )
                }
            }
            
            if (!isSelectionMode) {
                IconButton(onClick = onShowActions) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Actions for this photo")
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
    onRefreshSmart: () -> Unit
) {
    if (albums.isEmpty() && smartCollections.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Spacer(Modifier.height(8.dp))
                Text("Loading collections…", style = MaterialTheme.typography.bodyMedium)
            }
        }
        return
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxSize()
            .semantics {
                collectionInfo = CollectionInfo(rowCount = -1, columnCount = 2)
            }
    ) {
        // AI Smart Collections Header
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
            ) {
                Text(
                    "AI Smart Collections",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onRefreshSmart) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh smart collections", modifier = Modifier.size(20.dp))
                }
            }
        }

        if (smartCollections.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    "AI hasn't categorised any photos yet. Open photos to generate descriptions.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            }
        } else {
            items(smartCollections, key = { "smart_${it.name}" }) { album ->
                SmartCollectionCard(album, onClick = { onSmartClick(album.name) })
            }
        }

        // Standard Albums Header
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text(
                "Local Albums",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)
            )
        }

        items(albums, key = { "album_${it.id}" }) { album ->
            Card(
                onClick = { onAlbumClick(album) },
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) { 
                        contentDescription = "${album.name}, ${album.photoCount} photos. Click to view." 
                        role = Role.Button
                    }
            ) {
                Column {
                    AsyncImage(
                        model = album.coverUri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                    )
                    Column(Modifier.padding(8.dp)) {
                        Text(
                            text = album.name,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${album.photoCount} photos",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartCollectionCard(album: Album, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        ),
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { 
                contentDescription = "AI Category: ${album.name}, ${album.photoCount} photos. Click to view." 
                role = Role.Button
            }
    ) {
        Column {
            Box {
                AsyncImage(
                    model = album.coverUri,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                )
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    shape = RoundedCornerShape(0.dp, 0.dp, 0.dp, 8.dp),
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Text(
                        "AI",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Column(Modifier.padding(8.dp)) {
                Text(
                    text = album.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${album.photoCount} photos",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewPhotoBottomSheet(
    onDismiss: () -> Unit,
    onTakePhoto: () -> Unit,
    onUploadPhoto: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle = null) {
        Column(Modifier.padding(bottom = 32.dp)) {
            ListItem(
                headlineContent = { Text("Take Photo") },
                leadingContent = { Icon(Icons.Default.PhotoCamera, contentDescription = null) },
                modifier = Modifier.clickable { onTakePhoto() }
            )
            ListItem(
                headlineContent = { Text("Upload Photo") },
                leadingContent = { Icon(Icons.Default.FileUpload, contentDescription = null) },
                modifier = Modifier.clickable { onUploadPhoto() }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoreOptionsMenu(
    onDismiss: () -> Unit,
    onNavigate: (String) -> Unit
) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle = null) {
        Column(Modifier.padding(bottom = 32.dp)) {
            MoreMenuItem(Icons.Default.Settings, "General Settings") { onNavigate("settings") }
            MoreMenuItem(Icons.Default.Psychology, "AI Model Configuration") { onNavigate("model_config") }
            MoreMenuItem(Icons.Default.Help, "Help & Support") { onNavigate("help_support") }
            MoreMenuItem(Icons.Default.Info, "About PhotoLens") { onNavigate("about") }
            MoreMenuItem(Icons.Default.Share, "Share This App") {
                val shareText = "Hey! I've just started using PhotoLens to explore my photos. It uses advanced AI to describe images and answer questions completely offline—no internet required, totally private, and free. It's a game-changer for accessibility! Check it out here: https://susantswain.com/blog/photolens"
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, shareText)
                }
                context.startActivity(Intent.createChooser(intent, "Share PhotoLens"))
                onDismiss()
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MoreMenuItem(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        leadingContent = { Icon(icon, contentDescription = null) },
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onClickLabel = label
            )
    )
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
    context: Context
) {
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle = null) {
        Column(Modifier.padding(bottom = 32.dp)) {
            MoreMenuItem(Icons.Default.OpenInFull, "Open Photo") { onPhotoClick() }
            MoreMenuItem(Icons.Default.Share, "Send") {
                sharePhoto(context, photo.uri)
                onDismiss()
            }
            MoreMenuItem(Icons.Default.ContentCopy, "Copy Photo") {
                onDismiss()
            }
            
            HorizontalDivider(Modifier.padding(vertical = 8.dp), thickness = 0.5.dp)

            when (photo.descriptionState) {
                DescriptionState.NOT_GENERATED, DescriptionState.ERROR -> {
                    MoreMenuItem(
                        icon = Icons.Default.AutoAwesome,
                        label = if (photo.descriptionState == DescriptionState.ERROR) "Retry Description" else "Generate Description",
                        onClick = { onGenerate() }
                    )
                }
                DescriptionState.GENERATING -> {
                    ListItem(
                        headlineContent = { Text("Generating Description...") },
                        leadingContent = { CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp) },
                        modifier = Modifier.fillMaxWidth().alpha(0.6f)
                    )
                }
                DescriptionState.GENERATED -> {
                    MoreMenuItem(Icons.Default.ContentCopy, "Copy Description") {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Description", photo.description ?: ""))
                        onDismiss()
                    }
                    MoreMenuItem(Icons.Default.Share, "Share Description") {
                        shareText(context, photo.description ?: "")
                        onDismiss()
                    }
                    MoreMenuItem(Icons.Default.Refresh, "Regenerate Description") {
                        onGenerate()
                    }
                    MoreMenuItem(Icons.Default.QuestionAnswer, "Ask about this photo") {
                        onAsk()
                    }
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp), thickness = 0.5.dp)

            MoreMenuItem(Icons.Default.TextFields, "Recognise Text") {
                onRecognizeText()
            }
            MoreMenuItem(Icons.Default.Info, "Details") {
                onPhotoClick()
            }
            
            HorizontalDivider(Modifier.padding(vertical = 8.dp), thickness = 0.5.dp)
            
            ListItem(
                headlineContent = { Text("Delete Photo", color = MaterialTheme.colorScheme.error) },
                leadingContent = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                modifier = Modifier.clickable { onDelete() }
            )
        }
    }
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
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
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
