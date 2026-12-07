package com.photolens.ui.screens.list

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photolens.data.model.ViewMode
import com.photolens.ui.components.PhotoList
import com.photolens.ui.screens.vault.VaultLockedContent
import com.photolens.ui.screens.vault.VaultUnlockPrompt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListScreen(
    onPhotoClick: (Long) -> Unit,
    onBack: () -> Unit,
    viewModel: ListViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var showUnlock by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(uiState.title)
                        if (!uiState.locked) {
                            Text("${uiState.photos.size} photo${if (uiState.photos.size == 1) "" else "s"}", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    if (!uiState.locked) {
                        IconButton(onClick = viewModel::toggleViewMode) {
                            Icon(
                                if (settings.viewMode == ViewMode.GRID) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView,
                                contentDescription = if (settings.viewMode == ViewMode.GRID) "List view" else "Grid view"
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                uiState.locked -> VaultLockedContent(onUnlock = { showUnlock = true })
                uiState.isLoading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                uiState.photos.isEmpty() -> Text(
                    "Nothing here yet",
                    modifier = Modifier.align(Alignment.Center),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                else -> PhotoList(
                    photos = uiState.photos,
                    viewMode = settings.viewMode,
                    gridColumns = settings.gridColumns,
                    showDescriptionInGallery = settings.showDescriptionInGallery,
                    isSelectionMode = false,
                    selectedPhotoIds = emptySet(),
                    onPhotoClick = onPhotoClick,
                    onPhotoLongClick = { onPhotoClick(it.id) },
                    onVisibleChanged = viewModel::onVisiblePhotosChanged,
                    onActiveChanged = viewModel::onGalleryActiveChanged
                )
            }
        }
    }

    if (showUnlock) {
        VaultUnlockPrompt(onUnlocked = { showUnlock = false }, onDismiss = { showUnlock = false })
    }
}
