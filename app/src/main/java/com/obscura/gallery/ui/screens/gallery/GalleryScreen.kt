package com.obscura.gallery.ui.screens.gallery

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obscura.gallery.BuildConfig
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.ui.components.DebugLogsDialog
import com.obscura.gallery.ui.components.EncryptedThumbnail
import com.obscura.gallery.ui.designsystem.ControlShape
import com.obscura.gallery.ui.designsystem.PhotoTileShape
import com.obscura.gallery.ui.designsystem.TabularFigures
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GalleryScreen(
    viewModel: GalleryViewModel,
    onPhotoClick: (EncryptedMedia, List<EncryptedMedia>) -> Unit,
    onLockRequested: () -> Unit,
    onLaunchPicker: () -> Unit = {},
    onLaunchDocPicker: () -> Unit = {},
    onLaunchCamera: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val mediaList by viewModel.filteredMedia.collectAsState()
    val albums by viewModel.albums.collectAsState()
    val gridColumns by viewModel.gridColumns.collectAsState()
    val selectedMediaIds by viewModel.selectedMediaIds.collectAsState()
    val isSelectionMode by viewModel.isSelectionMode.collectAsState()
    val isImporting by viewModel.isImporting.collectAsState()
    val importMessage by viewModel.importMessage.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var showDebugLogsDialog by remember { mutableStateOf(false) }
    var showAddMenu by remember { mutableStateOf(false) }
    var showMoveAlbumDialog by remember { mutableStateOf(false) }

    val groupedMedia = remember(mediaList) {
        groupMediaByTimelineSection(mediaList)
    }

    LaunchedEffect(importMessage) {
        importMessage?.let {
            snackbarHostState.showSnackbar(it, duration = SnackbarDuration.Short)
            viewModel.clearImportMessage()
        }
    }

    BackHandler(enabled = isSelectionMode) {
        viewModel.clearSelection()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.background
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = if (isSelectionMode) "${selectedMediaIds.size} selected" else "Photos",
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontFeatureSettings = TabularFigures
                            ),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        if (!isSelectionMode) {
                            Text(
                                text = "${mediaList.size} encrypted items",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFeatureSettings = TabularFigures
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isSelectionMode) {
                            IconButton(
                                onClick = { viewModel.favoriteSelected() },
                                enabled = selectedMediaIds.isNotEmpty()
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Favorite,
                                    contentDescription = "Favorite selected",
                                    tint = MaterialTheme.colorScheme.onBackground
                                )
                            }
                            IconButton(
                                onClick = { showMoveAlbumDialog = true },
                                enabled = selectedMediaIds.isNotEmpty()
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.DriveFileMove,
                                    contentDescription = "Move to album",
                                    tint = MaterialTheme.colorScheme.onBackground
                                )
                            }
                            IconButton(
                                onClick = { viewModel.deleteSelected() },
                                enabled = selectedMediaIds.isNotEmpty()
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Move to Recently deleted",
                                    tint = if (selectedMediaIds.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { viewModel.clearSelection() }) {
                                Text("Done", fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            if (BuildConfig.DEBUG) {
                                IconButton(onClick = { showDebugLogsDialog = true }) {
                                    Icon(
                                        imageVector = Icons.Default.BugReport,
                                        contentDescription = "Debug logs",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }

                            Box {
                                IconButton(onClick = { showAddMenu = true }) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = "Add media",
                                        tint = MaterialTheme.colorScheme.onBackground
                                    )
                                }
                                DropdownMenu(
                                    expanded = showAddMenu,
                                    onDismissRequest = { showAddMenu = false },
                                    modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Take photo or video") },
                                        leadingIcon = {
                                            Icon(Icons.Default.CameraAlt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        },
                                        onClick = {
                                            showAddMenu = false
                                            onLaunchCamera()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Import from gallery") },
                                        leadingIcon = {
                                            Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        },
                                        onClick = {
                                            showAddMenu = false
                                            onLaunchPicker()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Choose from files") },
                                        leadingIcon = {
                                            Icon(Icons.Default.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        },
                                        onClick = {
                                            showAddMenu = false
                                            onLaunchDocPicker()
                                        }
                                    )
                                }
                            }

                            IconButton(onClick = {
                                viewModel.lockVault()
                                onLockRequested()
                            }) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = "Lock vault",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (importMessage != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = ControlShape,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = importMessage ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (BuildConfig.DEBUG) {
                                TextButton(onClick = { showDebugLogsDialog = true }) {
                                    Text("Logs", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            IconButton(
                                onClick = { viewModel.clearImportMessage() },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Dismiss",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (isImporting) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Encrypting into private storage...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            if (mediaList.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "No photos or videos yet",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = "Media imported or captured here stays encrypted in private storage and hidden from other apps.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(28.dp))

                        Button(
                            onClick = { onLaunchPicker() },
                            shape = ControlShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Text("Import from gallery", fontWeight = FontWeight.Medium)
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        OutlinedButton(
                            onClick = { onLaunchCamera() },
                            shape = ControlShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Text("Take private photo or video", fontWeight = FontWeight.Medium)
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        TextButton(
                            onClick = { onLaunchDocPicker() },
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("Choose from files", fontWeight = FontWeight.Medium)
                        }
                    }
                }
            } else {
                val currentColsState by rememberUpdatedState(gridColumns)

                LazyVerticalGrid(
                    columns = GridCells.Fixed(gridColumns),
                    modifier = Modifier
                        .fillMaxSize()
                        .pinchGridColumns(
                            getCurrentColumns = { currentColsState },
                            onColumnsChanged = { cols -> viewModel.setGridColumns(cols) }
                        ),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    groupedMedia.forEach { section ->
                        item(
                            key = "header_${section.label}",
                            span = { GridItemSpan(maxLineSpan) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = section.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = "${section.items.size}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFeatureSettings = TabularFigures
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        items(section.items, key = { it.id }) { item ->
                            val isSelected = selectedMediaIds.contains(item.id)

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .clip(PhotoTileShape)
                                    .border(
                                        width = if (isSelected) 3.dp else 0.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                        shape = PhotoTileShape
                                    )
                                    .combinedClickable(
                                        onClick = {
                                            if (isSelectionMode) {
                                                viewModel.toggleMediaSelection(item.id)
                                            } else {
                                                onPhotoClick(item, mediaList)
                                            }
                                        },
                                        onLongClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            viewModel.toggleMediaSelection(item.id)
                                        }
                                    )
                            ) {
                                EncryptedThumbnail(
                                    media = item,
                                    repository = viewModel.repository,
                                    modifier = Modifier.fillMaxSize()
                                )

                                if (isSelected) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(6.dp)
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = "Selected",
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMoveAlbumDialog) {
        val targetAlbums = albums.filter {
            it.id != EncryptedMedia.TRASH_ALBUM_ID && it.id != EncryptedMedia.FAVORITES_ALBUM_ID
        }
        AlertDialog(
            onDismissRequest = { showMoveAlbumDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Move to album") },
            text = {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    items(targetAlbums) { album ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    viewModel.moveSelectedToAlbum(album.id)
                                    showMoveAlbumDialog = false
                                }
                                .padding(vertical = 12.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(album.name, style = MaterialTheme.typography.bodyLarge)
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

    if (showDebugLogsDialog) {
        DebugLogsDialog(
            onDismiss = { showDebugLogsDialog = false },
            onShowMessage = { msg ->
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
                }
            }
        )
    }
}

private data class TimelineSection(
    val label: String,
    val items: List<EncryptedMedia>
)

private fun groupMediaByTimelineSection(items: List<EncryptedMedia>): List<TimelineSection> {
    if (items.isEmpty()) return emptyList()

    val nowCal = Calendar.getInstance()
    val todayYear = nowCal.get(Calendar.YEAR)
    val todayDay = nowCal.get(Calendar.DAY_OF_YEAR)

    val yestCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    val yestYear = yestCal.get(Calendar.YEAR)
    val yestDay = yestCal.get(Calendar.DAY_OF_YEAR)

    val monthYearFmt = SimpleDateFormat("MMMM yyyy", Locale.getDefault())
    val itemCal = Calendar.getInstance()

    val orderedMap = LinkedHashMap<String, MutableList<EncryptedMedia>>()
    for (media in items) {
        itemCal.timeInMillis = media.dateAdded
        val y = itemCal.get(Calendar.YEAR)
        val d = itemCal.get(Calendar.DAY_OF_YEAR)
        val label = when {
            y == todayYear && d == todayDay -> "Today"
            y == yestYear && d == yestDay -> "Yesterday"
            else -> monthYearFmt.format(Date(media.dateAdded))
        }
        orderedMap.getOrPut(label) { mutableListOf() }.add(media)
    }

    return orderedMap.entries.map { TimelineSection(it.key, it.value) }
}

/**
 * Multi-touch pinch gesture detector that scales grid density between 2 and 6 columns
 * without interfering with single-finger vertical scrolling.
 */
private fun Modifier.pinchGridColumns(
    getCurrentColumns: () -> Int,
    onColumnsChanged: (Int) -> Unit
): Modifier = this.pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var cumulativeZoom = 1f
        do {
            val event = awaitPointerEvent()
            val pressedCount = event.changes.count { it.pressed }
            if (pressedCount >= 2) {
                val zoomChange = event.calculateZoom()
                if (zoomChange != 1f) {
                    cumulativeZoom *= zoomChange
                    if (cumulativeZoom > 1.22f) {
                        val next = (getCurrentColumns() - 1).coerceIn(2, 6)
                        onColumnsChanged(next)
                        cumulativeZoom = 1f
                    } else if (cumulativeZoom < 0.80f) {
                        val next = (getCurrentColumns() + 1).coerceIn(2, 6)
                        onColumnsChanged(next)
                        cumulativeZoom = 1f
                    }
                    event.changes.forEach { it.consume() }
                }
            }
        } while (event.changes.any { it.pressed })
    }
}
