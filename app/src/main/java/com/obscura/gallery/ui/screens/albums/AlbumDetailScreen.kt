package com.obscura.gallery.ui.screens.albums

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import com.obscura.gallery.ui.designsystem.ObscuraIcons
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obscura.gallery.ObscuraApp
import com.obscura.gallery.data.model.Album
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.data.repository.VaultRepository
import com.obscura.gallery.ui.components.EncryptedThumbnail
import com.obscura.gallery.ui.designsystem.ControlShape
import com.obscura.gallery.ui.designsystem.FunctionalFavoriteDark
import com.obscura.gallery.ui.designsystem.PhotoTileShape
import com.obscura.gallery.ui.designsystem.TabularFigures
import com.obscura.gallery.ui.designsystem.obscuraSharedMedia
import com.obscura.gallery.ui.screens.gallery.GallerySortOrder
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumDetailScreen(
    album: Album,
    repository: VaultRepository,
    onPhotoClick: (EncryptedMedia, List<EncryptedMedia>) -> Unit,
    onBack: () -> Unit,
    onImportToAlbum: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val preferences = (context.applicationContext as ObscuraApp).preferences
    val isTrash = album.id == EncryptedMedia.TRASH_ALBUM_ID
    val albums by repository.albums.collectAsState()
    val liveAlbum = albums.firstOrNull { it.id == album.id } ?: album
    val mediaList by repository.mediaList.collectAsState()
    val deletedList by repository.recentlyDeletedList.collectAsState()
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    var gridColumns by remember { mutableIntStateOf(preferences.gridColumns) }
    var sortOrder by remember {
        mutableStateOf(
            try {
                GallerySortOrder.valueOf(preferences.sortOrder)
            } catch (_: Exception) {
                GallerySortOrder.NEWEST
            }
        )
    }
    var showGridMenu by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }

    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val isSelectionMode = selectedIds.isNotEmpty()
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameDraft by remember(liveAlbum.name) { mutableStateOf(liveAlbum.name) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showEmptyTrashConfirm by remember { mutableStateOf(false) }
    var showMoveAlbumDialog by remember { mutableStateOf(false) }
    var showDeleteSelectionDialog by remember { mutableStateOf(false) }

    val albumMedia = remember(liveAlbum.id, mediaList, deletedList, sortOrder) {
        val raw = when (liveAlbum.id) {
            EncryptedMedia.DEFAULT_ALBUM_ID -> mediaList
            EncryptedMedia.FAVORITES_ALBUM_ID -> mediaList.filter { it.isFavorite }
            EncryptedMedia.TRASH_ALBUM_ID -> deletedList
            else -> mediaList.filter { it.albumId == liveAlbum.id }
        }
        when (sortOrder) {
            GallerySortOrder.NEWEST -> raw.sortedByDescending { it.dateAdded }
            GallerySortOrder.OLDEST -> raw.sortedBy { it.dateAdded }
            GallerySortOrder.LARGEST -> raw.sortedByDescending { it.sizeBytes }
        }
    }

    BackHandler(enabled = isSelectionMode) {
        selectedIds = emptySet()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                IconButton(
                    onClick = {
                        if (isSelectionMode) selectedIds = emptySet() else onBack()
                    }
                ) {
                    Icon(
                        imageVector = ObscuraIcons.ArrowBack,
                        contentDescription = if (isSelectionMode) "Cancel selection" else "Back",
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(21.dp)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Column {
                    Text(
                        text = when {
                            isSelectionMode -> "${selectedIds.size} selected"
                            isTrash -> "Recently deleted"
                            else -> liveAlbum.name
                        },
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!isSelectionMode) {
                        Text(
                            text = "${albumMedia.size} items",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFeatureSettings = TabularFigures
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (isSelectionMode) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isTrash) {
                        IconButton(onClick = {
                            val targets = albumMedia.filter { it.id in selectedIds }
                            scope.launch {
                                targets.forEach { repository.restoreMedia(it) }
                                selectedIds = emptySet()
                            }
                        }) {
                            Icon(
                                imageVector = Icons.Rounded.RestoreFromTrash,
                                contentDescription = "Restore selected",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = {
                            val targets = albumMedia.filter { it.id in selectedIds }
                            scope.launch {
                                targets.forEach { repository.permanentlyDeleteMedia(it) }
                                selectedIds = emptySet()
                            }
                        }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteForever,
                                contentDescription = "Delete forever",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    } else {
                        IconButton(onClick = {
                            val ids = selectedIds.toList()
                            scope.launch {
                                ids.forEach { repository.toggleFavorite(it) }
                                selectedIds = emptySet()
                            }
                        }) {
                            Icon(ObscuraIcons.HeartFilled, contentDescription = "Toggle favorite", modifier = Modifier.size(20.dp))
                        }
                        if (!liveAlbum.isSystem) {
                            IconButton(onClick = {
                                val ids = selectedIds.toList()
                                scope.launch {
                                    ids.forEach { repository.removeMediaFromAlbum(it) }
                                    selectedIds = emptySet()
                                }
                            }) {
                                Icon(Icons.Rounded.FolderOff, contentDescription = "Remove from album")
                            }
                        }
                        IconButton(onClick = { showMoveAlbumDialog = true }) {
                            Icon(ObscuraIcons.FolderMove, contentDescription = "Move to album", modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { showDeleteSelectionDialog = true }) {
                            Icon(
                                imageVector = ObscuraIcons.Trash,
                                contentDescription = "Delete selected",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    TextButton(onClick = { selectedIds = emptySet() }) {
                        Text("Done", fontWeight = FontWeight.SemiBold)
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        IconButton(onClick = { showGridMenu = true }) {
                            Icon(ObscuraIcons.Grid, contentDescription = "Grid columns", modifier = Modifier.size(20.dp))
                        }
                        DropdownMenu(
                            expanded = showGridMenu,
                            onDismissRequest = { showGridMenu = false }
                        ) {
                            listOf(2, 3, 4, 5, 6).forEach { cols ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = "$cols columns",
                                            color = if (cols == gridColumns) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    onClick = {
                                        gridColumns = cols
                                        preferences.gridColumns = cols
                                        showGridMenu = false
                                    }
                                )
                            }
                        }
                    }

                    if (!isTrash) {
                        Box {
                            IconButton(onClick = { showSortMenu = true }) {
                                Icon(ObscuraIcons.Sort, contentDescription = "Sort order", modifier = Modifier.size(20.dp))
                            }
                            DropdownMenu(
                                expanded = showSortMenu,
                                onDismissRequest = { showSortMenu = false }
                            ) {
                                GallerySortOrder.entries.forEach { order ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = order.label,
                                                color = if (order == sortOrder) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                            )
                                        },
                                        onClick = {
                                            sortOrder = order
                                            showSortMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    if (!isTrash && liveAlbum.id != EncryptedMedia.FAVORITES_ALBUM_ID) {
                        IconButton(onClick = { onImportToAlbum(liveAlbum.id) }) {
                            Icon(
                                imageVector = ObscuraIcons.Add,
                                contentDescription = "Add photos to album",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    if (isTrash && albumMedia.isNotEmpty()) {
                        TextButton(onClick = { showEmptyTrashConfirm = true }) {
                            Text(
                                "Empty trash",
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    } else if (!liveAlbum.isSystem) {
                        Box {
                            IconButton(onClick = { showOverflowMenu = true }) {
                                Icon(
                                    imageVector = ObscuraIcons.MoreVert,
                                    contentDescription = "Album options",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Rename album") },
                                    leadingIcon = { Icon(ObscuraIcons.Edit, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    onClick = {
                                        showOverflowMenu = false
                                        renameDraft = liveAlbum.name
                                        showRenameDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Delete album", color = MaterialTheme.colorScheme.error) },
                                    leadingIcon = {
                                        Icon(
                                            ObscuraIcons.Trash,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        showDeleteConfirm = true
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        if (isTrash && albumMedia.isNotEmpty()) {
            Surface(
                shape = ControlShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "Items stay here for 30 days before permanent erasure. Tap to inspect or long-press to select multiple.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        if (albumMedia.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(32.dp)
                ) {
                    Icon(
                        imageVector = if (isTrash) Icons.Rounded.DeleteForever else ObscuraIcons.Albums,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = if (isTrash) "Recently deleted is empty" else "This album is empty",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!isTrash && liveAlbum.id != EncryptedMedia.FAVORITES_ALBUM_ID) {
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedButton(
                            onClick = { onImportToAlbum(liveAlbum.id) },
                            shape = ControlShape
                        ) {
                            Icon(ObscuraIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Import photos here")
                        }
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(gridColumns),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(4.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                items(albumMedia, key = { it.id }) { item ->
                    val isSelected = selectedIds.contains(item.id)
                    val tileScale by animateFloatAsState(
                        targetValue = if (isSelected) 0.90f else 1f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium
                        ),
                        label = "albumTileScale"
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .animateItem()
                            .graphicsLayer {
                                scaleX = tileScale
                                scaleY = tileScale
                            }
                            .clip(PhotoTileShape)
                            .border(
                                width = if (isSelected) 2.5.dp else 0.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                shape = PhotoTileShape
                            )
                            .combinedClickable(
                                onClick = {
                                    if (isSelectionMode) {
                                        selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                                    } else {
                                        onPhotoClick(item, albumMedia)
                                    }
                                },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                                }
                            )
                    ) {
                        EncryptedThumbnail(
                            media = item,
                            repository = repository,
                            modifier = Modifier
                                .fillMaxSize()
                                .obscuraSharedMedia(item.id)
                        )

                        if (item.isFavorite && !isTrash) {
                            Icon(
                                imageVector = ObscuraIcons.HeartFilled,
                                contentDescription = null,
                                tint = FunctionalFavoriteDark,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(6.dp)
                                    .size(14.dp)
                            )
                        }

                        androidx.compose.animation.AnimatedVisibility(
                            visible = isSelected,
                            enter = scaleIn(
                                spring(dampingRatio = Spring.DampingRatioMediumBouncy)
                            ) + fadeIn(),
                            exit = scaleOut() + fadeOut(),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = ObscuraIcons.Check,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }

                        if (isTrash && item.deletedAt != null) {
                            val elapsedDays = ((System.currentTimeMillis() - item.deletedAt) / (24L * 60 * 60 * 1000)).toInt()
                            val daysLeft = (30 - elapsedDays).coerceIn(0, 30)
                            Surface(
                                color = Color.Black.copy(alpha = 0.65f),
                                shape = RoundedCornerShape(4.dp),
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(6.dp)
                            ) {
                                Text(
                                    text = "${daysLeft}d",
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFeatureSettings = TabularFigures
                                    ),
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Rename album", fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    singleLine = true,
                    shape = ControlShape,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = renameDraft.isNotBlank(),
                    onClick = {
                        scope.launch {
                            repository.renameAlbum(liveAlbum.id, renameDraft.trim())
                            showRenameDialog = false
                        }
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showDeleteSelectionDialog) {
        val count = selectedIds.size
        AlertDialog(
            onDismissRequest = { showDeleteSelectionDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = {
                Text(
                    text = "Delete $count item${if (count == 1) "" else "s"}?",
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Move to Recently deleted for 30 days, or permanently erase the files and encryption keys now.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedButton(
                        onClick = {
                            val targets = albumMedia.filter { it.id in selectedIds }
                            showDeleteSelectionDialog = false
                            scope.launch {
                                targets.forEach { repository.softDeleteMedia(it) }
                                selectedIds = emptySet()
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Move to Recently deleted")
                    }
                    Button(
                        onClick = {
                            val targets = albumMedia.filter { it.id in selectedIds }
                            showDeleteSelectionDialog = false
                            scope.launch {
                                targets.forEach { repository.permanentlyDeleteMedia(it) }
                                selectedIds = emptySet()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Delete forever")
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showDeleteSelectionDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showMoveAlbumDialog) {
        val targets = albums.filter {
            it.id != EncryptedMedia.TRASH_ALBUM_ID &&
                it.id != EncryptedMedia.FAVORITES_ALBUM_ID &&
                it.id != liveAlbum.id
        }
        AlertDialog(
            onDismissRequest = { showMoveAlbumDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Move to album") },
            text = {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    items(targets) { dest ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    val ids = selectedIds.toList()
                                    scope.launch {
                                        ids.forEach { repository.moveMediaToAlbum(it, dest.id) }
                                        selectedIds = emptySet()
                                        showMoveAlbumDialog = false
                                    }
                                }
                                .padding(vertical = 12.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = ObscuraIcons.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(dest.name, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showMoveAlbumDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Delete album?") },
            text = {
                Text(
                    "Delete '${liveAlbum.name}'? Items inside stay safely encrypted in your vault.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            repository.deleteAlbum(liveAlbum.id)
                            showDeleteConfirm = false
                            onBack()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete album")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showEmptyTrashConfirm) {
        AlertDialog(
            onDismissRequest = { showEmptyTrashConfirm = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Delete all items forever?") },
            text = {
                Text(
                    "All ${albumMedia.size} items in Recently deleted and their encryption keys will be permanently destroyed.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            repository.emptyTrash()
                            showEmptyTrashConfirm = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete forever")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEmptyTrashConfirm = false }) { Text("Cancel") }
            }
        )
    }
}
