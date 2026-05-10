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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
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

private fun buildPhotoContentDescription(photo: Photo): String {
    val prefix = if (photo.isFavorite) "Favorite photo, " else "Photo, "
    val date = formatDateShort(photo.dateTaken)
    val desc = photo.description ?: "No description available"
    return "$prefix taken on $date. $desc"
}
