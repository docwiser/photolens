package com.photolens.ui.screens.list

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photolens.data.model.ViewMode
import com.photolens.ui.components.PhotoList
import com.photolens.ui.screens.home.HomeViewModel

// Reusing HomeViewModel because it already has all the photo filtering logic, bulk actions, and settings flow
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListScreen(
    collectionName: String,
    onPhotoClick: (Long) -> Unit,
    onBack: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showMoreMenu by remember { mutableStateOf(false) }

    // Init the filter
    LaunchedEffect(collectionName) {
        viewModel.setSmartCategory(collectionName)
        // If it's a regular album, we might need a fallback or an exact match.
        // `setSmartCategory` filters by category. We can also filter by `bucketName`.
        // We will just do a generic search or rely on setAlbum/setSmartCategory correctly.
    }

    // Filter photos based on collection
    val collectionPhotos = uiState.photos.filter { it.bucketName == collectionName || it.categories.contains(collectionName) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { 
                    Column {
                        Text(collectionName)
                        Text("${collectionPhotos.size} photos", style = MaterialTheme.typography.labelSmall)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::toggleViewMode) {
                        Icon(
                            if (settings.viewMode == ViewMode.GRID) Icons.Default.ViewList else Icons.Default.GridView,
                            contentDescription = if (settings.viewMode == ViewMode.GRID) "Switch to List view" else "Switch to Grid view"
                        )
                    }
                    IconButton(onClick = { showMoreMenu = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "More")
                    }
                }
            )
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            PhotoList(
                photos = collectionPhotos,
                viewMode = settings.viewMode,
                gridColumns = settings.gridColumns,
                showDescriptionInGallery = settings.showDescriptionInGallery,
                isSelectionMode = uiState.isSelectionMode,
                selectedPhotoIds = uiState.selectedPhotoIds,
                onPhotoClick = onPhotoClick,
                onPhotoLongClick = { viewModel.togglePhotoSelection(it.id) },
                onVisibleChanged = viewModel::onVisiblePhotosChanged
            )
        }
    }
}
