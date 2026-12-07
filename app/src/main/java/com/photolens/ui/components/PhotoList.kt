package com.photolens.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.photolens.data.model.DescriptionState
import com.photolens.data.model.Photo
import com.photolens.data.model.ViewMode
import com.photolens.util.formatDateShort
import com.photolens.util.photoLabel

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PhotoList(
    photos: List<Photo>,
    viewMode: ViewMode,
    gridColumns: Int,
    showDescriptionInGallery: Boolean,
    isSelectionMode: Boolean,
    selectedPhotoIds: Set<Long>,
    onPhotoClick: (Long) -> Unit,
    onPhotoLongClick: (Photo) -> Unit,
    onVisibleChanged: (List<Long>) -> Unit,
    onActiveChanged: (Boolean) -> Unit = {}
) {
    // Auto-describe works only for the gallery the user is looking at: it pauses when this screen is
    // covered (photo, chat, settings) or leaves composition (tab switch), and resumes on return.
    LifecycleResumeEffect(Unit) {
        onActiveChanged(true)
        onPauseOrDispose { onActiveChanged(false) }
    }

    if (photos.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No photos found", style = MaterialTheme.typography.bodyLarge)
        }
        return
    }

    // Date grouping of a large library is done off the main thread; the previous grouping stays on
    // screen until the new one is ready (only the very first grouping runs inline).
    val groupedPhotos by produceState(initialValue = remember { groupByDate(photos) }, photos) {
        value = withContext(Dispatchers.Default) { groupByDate(photos) }
    }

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
        modifier = Modifier.fillMaxWidth()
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
                contentDescription = photoLabel(photo)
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
        if (showDescription && !photo.description.isNullOrBlank()) {
            Text(
                text = photo.description,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f))))
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
        if (photo.isVideo) {
            Icon(Icons.Default.PlayCircle, contentDescription = null, tint = Color.White, modifier = Modifier.align(Alignment.TopStart).padding(4.dp).size(20.dp))
        }
        if (photo.isSecure) {
            Icon(Icons.Default.Lock, contentDescription = null, tint = Color.White, modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).size(16.dp))
        }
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
                contentDescription = photoLabel(photo)
                selected = isSelected
            }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(model = photo.uri, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(72.dp).clip(MaterialTheme.shapes.small))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(text = photo.displayName.ifBlank { formatDateShort(photo.dateTaken) }, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (photo.descriptionState == DescriptionState.GENERATING) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp))
                }
                if (showDescription && photo.description != null) {
                    Text(text = photo.description, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private fun groupByDate(photos: List<Photo>): Map<String, List<Photo>> = photos.groupBy { formatDateShort(it.dateTaken) }
