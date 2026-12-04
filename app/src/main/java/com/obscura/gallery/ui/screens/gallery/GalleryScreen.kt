package com.obscura.gallery.ui.screens.gallery

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import com.obscura.gallery.ui.designsystem.ObscuraIcons
import com.obscura.gallery.ui.designsystem.obscuraSharedMedia
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obscura.gallery.BuildConfig
import com.obscura.gallery.R
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.ui.components.DebugLogsDialog
import com.obscura.gallery.ui.components.EncryptedThumbnail
import com.obscura.gallery.ui.designsystem.ControlShape
import com.obscura.gallery.ui.designsystem.FunctionalFavoriteDark
import com.obscura.gallery.ui.designsystem.PhotoTileShape
import com.obscura.gallery.ui.designsystem.TabularFigures
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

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
    val allMedia by viewModel.mediaList.collectAsState()
    val mediaList by viewModel.filteredMedia.collectAsState()
    val albums by viewModel.albums.collectAsState()
    val gridColumns by viewModel.gridColumns.collectAsState()
    val sortOrder by viewModel.sortOrder.collectAsState()
    val mediaFilter by viewModel.mediaFilter.collectAsState()
    val selectedMediaIds by viewModel.selectedMediaIds.collectAsState()
    val isSelectionMode by viewModel.isSelectionMode.collectAsState()
    val isImporting by viewModel.isImporting.collectAsState()
    val importProgress by viewModel.importProgress.collectAsState()
    val importMessage by viewModel.importMessage.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val gridState = rememberLazyGridState()

    var showDebugLogsDialog by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showGridMenu by remember { mutableStateOf(false) }
    var showMoveAlbumDialog by remember { mutableStateOf(false) }
    var showDeleteSelectionDialog by remember { mutableStateOf(false) }

    val groupedMedia = remember(mediaList, sortOrder) {
        if (sortOrder == GallerySortOrder.LARGEST) {
            listOf(TimelineSection("Sorted by size", mediaList))
        } else {
            groupMediaByTimelineSection(mediaList)
        }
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

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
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
                            onClick = {
                                if (selectedMediaIds.size == mediaList.size && mediaList.isNotEmpty()) {
                                    viewModel.clearSelection()
                                } else {
                                    viewModel.selectAll(mediaList.map { it.id })
                                }
                            },
                            enabled = mediaList.isNotEmpty()
                        ) {
                            Icon(
                                imageVector = ObscuraIcons.SelectAll,
                                contentDescription = "Toggle select all",
                                tint = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(
                            onClick = { viewModel.favoriteSelected() },
                            enabled = selectedMediaIds.isNotEmpty()
                        ) {
                            Icon(
                                imageVector = ObscuraIcons.HeartFilled,
                                contentDescription = "Favorite selected",
                                tint = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(
                            onClick = { showMoveAlbumDialog = true },
                            enabled = selectedMediaIds.isNotEmpty()
                        ) {
                            Icon(
                                imageVector = ObscuraIcons.FolderMove,
                                contentDescription = "Move to album",
                                tint = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(
                            onClick = { showDeleteSelectionDialog = true },
                            enabled = selectedMediaIds.isNotEmpty()
                        ) {
                            Icon(
                                imageVector = ObscuraIcons.Trash,
                                contentDescription = "Delete selected",
                                tint = if (selectedMediaIds.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        TextButton(onClick = { viewModel.clearSelection() }) {
                            Text("Done", fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        if (BuildConfig.DEBUG) {
                            IconButton(onClick = { showDebugLogsDialog = true }) {
                                Icon(
                                    imageVector = Icons.Rounded.BugReport,
                                    contentDescription = "Debug logs",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        // Grid Column Density Switcher
                        Box {
                            IconButton(onClick = { showGridMenu = true }) {
                                Icon(
                                    imageVector = ObscuraIcons.Grid,
                                    contentDescription = "Grid columns",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            DropdownMenu(
                                expanded = showGridMenu,
                                onDismissRequest = { showGridMenu = false },
                                modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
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
                                            viewModel.setGridColumns(cols)
                                            showGridMenu = false
                                        }
                                    )
                                }
                            }
                        }

                        // Sort Menu
                        Box {
                            IconButton(onClick = { showSortMenu = true }) {
                                Icon(
                                    imageVector = ObscuraIcons.Sort,
                                    contentDescription = "Sort order",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            DropdownMenu(
                                expanded = showSortMenu,
                                onDismissRequest = { showSortMenu = false },
                                modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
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
                                            viewModel.setSortOrder(order)
                                            showSortMenu = false
                                        }
                                    )
                                }
                            }
                        }

                        IconButton(onClick = {
                            viewModel.lockVault()
                            onLockRequested()
                        }) {
                            Icon(
                                imageVector = ObscuraIcons.Lock,
                                contentDescription = "Lock vault",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            // Quick Filter Chips Strip
            if (allMedia.isNotEmpty() && !isSelectionMode) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                ) {
                    items(GalleryMediaFilter.entries) { filter ->
                        FilterChip(
                            selected = mediaFilter == filter,
                            onClick = { viewModel.setMediaFilter(filter) },
                            label = { Text(filter.label) }
                        )
                    }
                }
            }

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
                                    ObscuraIcons.Close,
                                    contentDescription = "Dismiss",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = isImporting,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        com.obscura.gallery.ui.components.ApertureSpinner(
                            size = 18.dp,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        val progressText = importProgress?.let { (done, total) ->
                            if (total > 1) "Encrypting $done of $total into private storage..." else "Encrypting into private storage..."
                        } ?: "Encrypting into private storage..."
                        Text(
                            text = progressText,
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
                        .padding(horizontal = 32.dp, vertical = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (allMedia.isNotEmpty() && mediaFilter != GalleryMediaFilter.ALL) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "No ${mediaFilter.label.lowercase()} found",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            OutlinedButton(
                                onClick = { viewModel.setMediaFilter(GalleryMediaFilter.ALL) },
                                shape = ControlShape
                            ) {
                                Text(stringResource(R.string.gallery_show_all_items))
                            }
                        }
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = stringResource(R.string.gallery_empty_title),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.gallery_empty_body),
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
                }
            } else {
                val currentColsState by rememberUpdatedState(gridColumns)
                val orderedIds = remember(groupedMedia) {
                    groupedMedia.flatMap { section -> section.items.map { it.id } }
                }
                val idToIndex = remember(orderedIds) {
                    orderedIds.withIndex().associate { (index, id) -> id to index }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(gridColumns),
                        modifier = Modifier
                            .fillMaxSize()
                            .pinchGridColumns(
                                getCurrentColumns = { currentColsState },
                                onColumnsChanged = { cols -> viewModel.setGridColumns(cols) }
                            )
                            .dragSelectGrid(
                                gridState = gridState,
                                orderedIds = orderedIds,
                                idToIndex = idToIndex,
                                currentSelection = { viewModel.selectedMediaIds.value },
                                onSelectionChanged = { updated -> viewModel.setSelection(updated) },
                                onDragActivated = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                            ),
                        contentPadding = PaddingValues(
                            start = 4.dp,
                            end = 4.dp,
                            top = 4.dp,
                            bottom = 112.dp
                        ),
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
                                val tileScale by animateFloatAsState(
                                    targetValue = if (isSelected) 0.90f else 1f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMedium
                                    ),
                                    label = "tileScale"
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
                                        .clickable {
                                            if (isSelectionMode) {
                                                viewModel.toggleMediaSelection(item.id)
                                            } else {
                                                onPhotoClick(item, mediaList)
                                            }
                                        }
                                ) {
                                    EncryptedThumbnail(
                                        media = item,
                                        repository = viewModel.repository,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .obscuraSharedMedia(item.id)
                                    )

                                    if (item.notes.isNotEmpty() || item.tags.isNotEmpty()) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.StickyNote2,
                                            contentDescription = "Has private note or tags",
                                            tint = Color.White.copy(alpha = 0.85f),
                                            modifier = Modifier
                                                .align(Alignment.BottomStart)
                                                .padding(6.dp)
                                                .size(14.dp)
                                        )
                                    }

                                    if (item.isFavorite) {
                                        Icon(
                                            imageVector = ObscuraIcons.HeartFilled,
                                            contentDescription = "Favorite",
                                            tint = FunctionalFavoriteDark,
                                            modifier = Modifier
                                                .align(Alignment.TopStart)
                                                .padding(6.dp)
                                                .size(14.dp)
                                        )
                                    }

                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = isSelected,
                                        enter = fadeIn(),
                                        exit = fadeOut()
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(Color.Black.copy(alpha = 0.25f))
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
                                }
                            }
                        }
                    }

                    // Fast Timeline Date Scrubber
                    if (mediaList.size >= 15) {
                        FastTimelineScrollbar(
                            gridState = gridState,
                            sections = groupedMedia,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(top = 12.dp, bottom = 112.dp, end = 4.dp)
                        )
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 96.dp)
        )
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
                                imageVector = ObscuraIcons.Folder,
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

    if (showDeleteSelectionDialog) {
        val count = selectedMediaIds.size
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
                            showDeleteSelectionDialog = false
                            viewModel.deleteSelected()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Move to Recently deleted")
                    }
                    Button(
                        onClick = {
                            showDeleteSelectionDialog = false
                            viewModel.permanentlyDeleteSelected()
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

@Composable
private fun FastTimelineScrollbar(
    gridState: LazyGridState,
    sections: List<TimelineSection>,
    modifier: Modifier = Modifier
) {
    val totalGridSlots = remember(sections) {
        sections.sumOf { 1 + it.items.size }
    }
    if (totalGridSlots <= 1) return

    // Flatten slot -> section label lookup
    val slotLabels = remember(sections) {
        buildList {
            for (section in sections) {
                add(section.label)
                repeat(section.items.size) { add(section.label) }
            }
        }
    }

    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()

    val scrollFraction = if (isDragging) {
        dragFraction
    } else {
        (gridState.firstVisibleItemIndex.toFloat() / max(1, totalGridSlots - 1).toFloat()).coerceIn(0f, 1f)
    }

    val activeSlot = (scrollFraction * (slotLabels.size - 1)).roundToInt().coerceIn(0, slotLabels.lastIndex)
    val bubbleLabel = slotLabels.getOrElse(activeSlot) { "" }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxHeight()
            .width(180.dp),
        contentAlignment = Alignment.TopEnd
    ) {
        val density = LocalDensity.current
        val trackHeightPx = with(density) { (maxHeight - 44.dp).toPx().coerceAtLeast(1f) }
        val thumbOffsetY = (scrollFraction * trackHeightPx).roundToInt()

        if (isDragging && bubbleLabel.isNotEmpty()) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 6.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .padding(end = 34.dp)
                    .offset { IntOffset(0, thumbOffsetY) }
            ) {
                Text(
                    text = bubbleLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }

        // Thumb track
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(28.dp)
                .pointerInput(totalGridSlots, trackHeightPx) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            val frac = (offset.y / trackHeightPx).coerceIn(0f, 1f)
                            dragFraction = frac
                            val targetIdx = (frac * (totalGridSlots - 1)).roundToInt().coerceIn(0, totalGridSlots - 1)
                            scope.launch { gridState.scrollToItem(targetIdx) }
                        },
                        onDragEnd = { isDragging = false },
                        onDragCancel = { isDragging = false },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            val frac = (change.position.y / trackHeightPx).coerceIn(0f, 1f)
                            dragFraction = frac
                            val targetIdx = (frac * (totalGridSlots - 1)).roundToInt().coerceIn(0, totalGridSlots - 1)
                            scope.launch { gridState.scrollToItem(targetIdx) }
                        }
                    )
                }
        ) {
            Surface(
                shape = CircleShape,
                color = if (isDragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f),
                shadowElevation = 3.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(0, thumbOffsetY) }
                    .size(width = 18.dp, height = 38.dp)
            ) {}
        }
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

private fun LazyGridState.hitTestMediaIndex(
    pointer: Offset,
    idToIndex: Map<String, Int>
): Int? {
    for (itemInfo in layoutInfo.visibleItemsInfo) {
        val key = itemInfo.key as? String ?: continue
        val mediaIndex = idToIndex[key] ?: continue
        val left = itemInfo.offset.x.toFloat()
        val top = itemInfo.offset.y.toFloat()
        val right = left + itemInfo.size.width.toFloat()
        val bottom = top + itemInfo.size.height.toFloat()
        if (pointer.x in left..right && pointer.y in top..bottom) {
            return mediaIndex
        }
    }
    return null
}

private fun Modifier.dragSelectGrid(
    gridState: LazyGridState,
    orderedIds: List<String>,
    idToIndex: Map<String, Int>,
    currentSelection: () -> Set<String>,
    onSelectionChanged: (Set<String>) -> Unit,
    onDragActivated: () -> Unit
): Modifier = this.pointerInput(orderedIds) {
    var anchorIndex: Int? = null
    var baseSelection: Set<String> = emptySet()
    var togglingOffAnchor = false

    detectDragGesturesAfterLongPress(
        onDragStart = { startOffset ->
            val hit = gridState.hitTestMediaIndex(startOffset, idToIndex)
            if (hit != null) {
                anchorIndex = hit
                baseSelection = currentSelection()
                val hitId = orderedIds[hit]
                togglingOffAnchor = hitId in baseSelection
                val next = if (togglingOffAnchor) baseSelection - hitId else baseSelection + hitId
                onSelectionChanged(next)
                onDragActivated()
            }
        },
        onDrag = { change, _ ->
            val anchor = anchorIndex ?: return@detectDragGesturesAfterLongPress
            change.consume()
            val hit = gridState.hitTestMediaIndex(change.position, idToIndex) ?: return@detectDragGesturesAfterLongPress
            val low = min(anchor, hit)
            val high = max(anchor, hit)
            val rangeIds = orderedIds.subList(low, high + 1).toSet()
            val next = if (togglingOffAnchor && hit == anchor) {
                baseSelection - orderedIds[anchor]
            } else {
                baseSelection + rangeIds
            }
            onSelectionChanged(next)
        },
        onDragEnd = {
            anchorIndex = null
            togglingOffAnchor = false
        },
        onDragCancel = {
            anchorIndex = null
            togglingOffAnchor = false
        }
    )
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
