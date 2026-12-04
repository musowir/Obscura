package com.obscura.gallery.ui.screens.viewer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.layout.offset
import com.obscura.gallery.ObscuraApp
import com.obscura.gallery.core.crypto.EncryptedMediaDataSource
import com.obscura.gallery.crypto.SecureMemory
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.data.model.VaultSession
import com.obscura.gallery.data.repository.VaultRepository
import com.obscura.gallery.ui.components.ApertureSpinner
import com.obscura.gallery.ui.designsystem.FunctionalFavoriteDark
import com.obscura.gallery.ui.designsystem.ObscuraIcons
import com.obscura.gallery.ui.designsystem.TabularFigures
import com.obscura.gallery.ui.designsystem.TrueDarkBackground
import com.obscura.gallery.ui.designsystem.obscuraSharedMedia
import com.obscura.gallery.util.DebugLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaViewerScreen(
    mediaId: String,
    repository: VaultRepository,
    onBack: () -> Unit,
    orderedIds: List<String> = emptyList(),
    isTrashViewer: Boolean = false,
    modifier: Modifier = Modifier,
    onEdit: (EncryptedMedia) -> Unit = {}
) {
    val context = LocalContext.current
    val preferences = (context.applicationContext as ObscuraApp).preferences
    val scope = rememberCoroutineScope()
    val albums by repository.albums.collectAsState()
    val liveMedia by repository.mediaList.collectAsState()
    val liveDeleted by repository.recentlyDeletedList.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    var removedIds by remember(mediaId) { mutableStateOf<Set<String>>(emptySet()) }

    val itemsList = remember(orderedIds, liveMedia, liveDeleted, mediaId, isTrashViewer, removedIds) {
        val livePool = if (isTrashViewer) liveDeleted else liveMedia
        val liveById = livePool.associateBy { it.id }
        val base = if (orderedIds.isNotEmpty()) orderedIds.mapNotNull { liveById[it] } else livePool
        base.filter { it.id !in removedIds }
    }
    if (itemsList.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val initialIndex = remember(mediaId) {
        itemsList.indexOfFirst { it.id == mediaId }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(initialPage = initialIndex) { itemsList.size }
    val filmstripListState = rememberLazyListState()
    val currentMedia = itemsList[pagerState.currentPage.coerceIn(0, itemsList.lastIndex)]

    var showHud by remember { mutableStateOf(true) }
    var showMetadataSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showAlbumPicker by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var isSlideshowActive by remember { mutableStateOf(false) }
    var isCurrentZoomed by remember { mutableStateOf(false) }
    val dismissDragOffsetY = remember { Animatable(0f) }

    LaunchedEffect(pagerState.currentPage) {
        isCurrentZoomed = false
    }

    val dateFormat = remember { SimpleDateFormat("MMM d, yyyy", Locale.getDefault()) }

    LaunchedEffect(pagerState.currentPage) {
        if (itemsList.size > 1) {
            filmstripListState.animateScrollToItem(
                index = (pagerState.currentPage - 2).coerceAtLeast(0)
            )
        }
    }

    LaunchedEffect(isSlideshowActive, itemsList.size) {
        if (!isSlideshowActive || itemsList.size <= 1) return@LaunchedEffect
        var isFirstStep = true
        while (isSlideshowActive && itemsList.size > 1) {
            delay(if (isFirstStep) 1200L else 3200L)
            isFirstStep = false
            val curr = pagerState.currentPage
            val nextPage = (curr + 1) % itemsList.size
            if (nextPage == 0) {
                pagerState.scrollToPage(0)
            } else {
                pagerState.animateScrollToPage(
                    page = nextPage,
                    animationSpec = tween(durationMillis = 550)
                )
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(currentMedia.mimeType)
    ) { destinationUri: Uri? ->
        VaultSession.isPickerActive = false
        if (destinationUri != null) {
            scope.launch {
                val ok = repository.exportMedia(
                    media = currentMedia,
                    destinationUri = destinationUri,
                    stripExif = preferences.isExifStripOnExport
                )
                snackbarHostState.showSnackbar(
                    message = if (ok) {
                        if (preferences.isExifStripOnExport) "Exported with EXIF stripped" else "Exported copy saved"
                    } else {
                        "Export failed"
                    },
                    duration = SnackbarDuration.Short
                )
            }
        }
    }

    val dragY = dismissDragOffsetY.value
    val swipeAlpha = (1f - (dragY.coerceAtLeast(0f) / 480f)).coerceIn(0.25f, 1f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(TrueDarkBackground.copy(alpha = swipeAlpha))
            .graphicsLayer {
                translationY = dragY.coerceAtLeast(0f)
                alpha = swipeAlpha
            }
            .pointerInput(isCurrentZoomed) {
                if (!isCurrentZoomed) {
                    detectVerticalDragGestures(
                        onDragEnd = {
                            val currentOffset = dismissDragOffsetY.value
                            when {
                                currentOffset > 200f -> onBack()
                                currentOffset < -140f -> {
                                    scope.launch { dismissDragOffsetY.snapTo(0f) }
                                    showMetadataSheet = true
                                }
                                else -> {
                                    scope.launch {
                                        dismissDragOffsetY.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                                stiffness = Spring.StiffnessMediumLow
                                            )
                                        )
                                    }
                                }
                            }
                        },
                        onDragCancel = {
                            scope.launch {
                                dismissDragOffsetY.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMediumLow
                                    )
                                )
                            }
                        },
                        onVerticalDrag = { _, dragAmount ->
                            scope.launch {
                                val next = (dismissDragOffsetY.value + dragAmount).coerceIn(-300f, 520f)
                                dismissDragOffsetY.snapTo(next)
                            }
                        }
                    )
                }
            }
    ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !isCurrentZoomed,
                key = { page -> itemsList[page].id },
                modifier = Modifier.fillMaxSize()
            ) { page ->
                val pageMedia = itemsList[page]
                if (pageMedia.isVideo) {
                    EncryptedVideoPage(
                        media = pageMedia,
                        repository = repository,
                        isActivePage = (page == pagerState.currentPage),
                        showControls = showHud,
                        hasFilmstrip = itemsList.size > 1,
                        onToggleHud = { showHud = !showHud },
                        onBack = onBack
                    )
                } else {
                    EncryptedImagePage(
                        media = pageMedia,
                        repository = repository,
                        isActivePage = (page == pagerState.currentPage),
                        onToggleHud = { showHud = !showHud },
                        onZoomChanged = { zoomed ->
                            if (page == pagerState.currentPage) {
                                isCurrentZoomed = zoomed
                            }
                        },
                        onBack = onBack
                    )
                }
            }

            // Top Gradient Scrim HUD
            AnimatedVisibility(
                visible = showHud,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.78f),
                                    Color.Black.copy(alpha = 0.35f),
                                    Color.Transparent
                                )
                            )
                        )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = ObscuraIcons.ArrowBack,
                                contentDescription = "Back",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = dateFormat.format(Date(currentMedia.dateAdded)),
                                style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = TabularFigures),
                                color = Color.White
                            )
                            if (itemsList.size > 1) {
                                Text(
                                    text = if (isSlideshowActive) {
                                        "Slideshow · ${pagerState.currentPage + 1} / ${itemsList.size}"
                                    } else {
                                        "${pagerState.currentPage + 1} / ${itemsList.size}"
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TabularFigures),
                                    color = if (isSlideshowActive) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.75f)
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (itemsList.size > 1 && currentMedia.deletedAt == null) {
                                IconButton(onClick = {
                                    val nextState = !isSlideshowActive
                                    isSlideshowActive = nextState
                                    if (nextState) showHud = false
                                }) {
                                    Icon(
                                        imageVector = if (isSlideshowActive) Icons.Rounded.Pause else Icons.Rounded.Slideshow,
                                        contentDescription = if (isSlideshowActive) "Pause slideshow" else "Start slideshow",
                                        tint = if (isSlideshowActive) MaterialTheme.colorScheme.primary else Color.White
                                    )
                                }
                            }
                            IconButton(onClick = { showMetadataSheet = true }) {
                                Icon(
                                    imageVector = ObscuraIcons.Info,
                                    contentDescription = "Details",
                                    tint = Color.White,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                            if (currentMedia.deletedAt == null &&
                                currentMedia.albumId != EncryptedMedia.DEFAULT_ALBUM_ID &&
                                currentMedia.albumId != EncryptedMedia.FAVORITES_ALBUM_ID
                            ) {
                                Box {
                                    IconButton(onClick = { showOverflowMenu = true }) {
                                        Icon(
                                            imageVector = Icons.Rounded.MoreVert,
                                            contentDescription = "More options",
                                            tint = Color.White
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = showOverflowMenu,
                                        onDismissRequest = { showOverflowMenu = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Set as album cover") },
                                            leadingIcon = {
                                                Icon(Icons.Rounded.PhotoLibrary, contentDescription = null)
                                            },
                                            onClick = {
                                                showOverflowMenu = false
                                                scope.launch {
                                                    repository.setAlbumCover(currentMedia.albumId, currentMedia.id)
                                                    snackbarHostState.showSnackbar("Album cover updated")
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Gradient Scrim + Interactive Filmstrip + Action Bar
            AnimatedVisibility(
                visible = showHud,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.55f),
                                    Color.Black.copy(alpha = 0.88f)
                                )
                            )
                        )
                        .navigationBarsPadding()
                ) {
                    if (itemsList.size > 1) {
                        LazyRow(
                            state = filmstripListState,
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp, bottom = 6.dp)
                        ) {
                            itemsIndexed(itemsList, key = { _, item -> item.id }) { index, stripItem ->
                                FilmstripThumbnail(
                                    media = stripItem,
                                    repository = repository,
                                    isSelected = index == pagerState.currentPage,
                                    onClick = {
                                        isSlideshowActive = false
                                        scope.launch {
                                            pagerState.animateScrollToPage(index)
                                        }
                                    }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceAround,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (currentMedia.deletedAt != null) {
                            IconButton(onClick = {
                                scope.launch {
                                    repository.restoreMedia(currentMedia)
                                    onBack()
                                }
                            }) {
                                Icon(
                                    imageVector = Icons.Rounded.RestoreFromTrash,
                                    contentDescription = "Restore",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        } else {
                            // Favorite Toggle
                            IconButton(onClick = {
                                scope.launch {
                                    repository.toggleFavorite(currentMedia.id)
                                }
                            }) {
                                Icon(
                                    imageVector = if (currentMedia.isFavorite) ObscuraIcons.HeartFilled else ObscuraIcons.HeartOutline,
                                    contentDescription = "Favorite",
                                    tint = if (currentMedia.isFavorite) FunctionalFavoriteDark else Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            // Edit Photo (Images only)
                            if (!currentMedia.isVideo) {
                                IconButton(onClick = {
                                    isSlideshowActive = false
                                    onEdit(currentMedia)
                                }) {
                                    Icon(
                                        imageVector = ObscuraIcons.Edit,
                                        contentDescription = "Edit photo",
                                        tint = Color.White,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                            }

                            // Move to Album
                            IconButton(onClick = { showAlbumPicker = true }) {
                                Icon(
                                    imageVector = ObscuraIcons.FolderMove,
                                    contentDescription = "Move to album",
                                    tint = Color.White,
                                    modifier = Modifier.size(21.dp)
                                )
                            }

                            // Export Decrypted (with EXIF stripped)
                            IconButton(onClick = {
                                VaultSession.isPickerActive = true
                                val extension = when {
                                    currentMedia.isVideo -> "mp4"
                                    currentMedia.mimeType.contains("png") -> "png"
                                    else -> "jpg"
                                }
                                exportLauncher.launch("obscura_${System.currentTimeMillis()}.$extension")
                            }) {
                                Icon(
                                    imageVector = ObscuraIcons.Export,
                                    contentDescription = "Export",
                                    tint = Color.White,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                        }

                        // Soft delete or delete forever
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(
                                imageVector = ObscuraIcons.Trash,
                                contentDescription = if (currentMedia.deletedAt != null) "Delete forever" else "Delete",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                }
            }

            // Discreet theater pill when slideshow is running with HUD hidden
            AnimatedVisibility(
                visible = isSlideshowActive && !showHud,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 12.dp, end = 16.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable {
                            isSlideshowActive = false
                            showHud = true
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Pause,
                            contentDescription = "Pause slideshow",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Slideshow ${pagerState.currentPage + 1}/${itemsList.size}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TabularFigures),
                            color = Color.White
                        )
                    }
                }
            }

            if (showMetadataSheet) {
                MetadataSheet(
                    media = currentMedia,
                    onDismiss = { showMetadataSheet = false },
                    onSaveAnnotation = { newNotes, newTags ->
                        scope.launch {
                            repository.updateMediaAnnotation(currentMedia.id, newNotes, newTags)
                            snackbarHostState.showSnackbar("Private details updated")
                        }
                    }
                )
            }

            if (showAlbumPicker) {
                val assignableAlbums = albums.filter {
                    it.id != EncryptedMedia.TRASH_ALBUM_ID && it.id != EncryptedMedia.FAVORITES_ALBUM_ID
                }
                AlertDialog(
                    onDismissRequest = { showAlbumPicker = false },
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    title = {
                        Text(
                            "Move to album",
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    text = {
                        LazyColumn(modifier = Modifier.fillMaxWidth()) {
                            items(assignableAlbums) { album ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            scope.launch {
                                                repository.moveMediaToAlbum(currentMedia.id, album.id)
                                                showAlbumPicker = false
                                                snackbarHostState.showSnackbar("Moved to ${album.name}")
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
                                    Column {
                                        Text(
                                            album.name,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            style = MaterialTheme.typography.bodyLarge
                                        )
                                        Text(
                                            "${album.itemCount} items",
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {},
                    dismissButton = {
                        TextButton(onClick = { showAlbumPicker = false }) {
                            Text("Cancel")
                        }
                    }
                )
            }

            if (showDeleteConfirm) {
                val isAlreadyInTrash = currentMedia.deletedAt != null
                fun performDelete(permanent: Boolean) {
                    val target = currentMedia
                    val remainingCount = itemsList.size - 1
                    val shouldPopBack = remainingCount <= 0
                    showDeleteConfirm = false
                    scope.launch {
                        if (permanent) {
                            repository.permanentlyDeleteMedia(target)
                        } else {
                            repository.softDeleteMedia(target)
                        }
                        if (shouldPopBack) {
                            onBack()
                        } else {
                            removedIds = removedIds + target.id
                            if (!permanent && !isAlreadyInTrash) {
                                val res = snackbarHostState.showSnackbar(
                                    message = "Moved to Recently deleted",
                                    actionLabel = "Undo",
                                    duration = SnackbarDuration.Short
                                )
                                if (res == SnackbarResult.ActionPerformed) {
                                    repository.restoreMedia(target)
                                    removedIds = removedIds - target.id
                                }
                            }
                        }
                    }
                }
                AlertDialog(
                    onDismissRequest = { showDeleteConfirm = false },
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    title = {
                        Text(
                            if (isAlreadyInTrash) "Delete forever?" else "Delete item?",
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    text = {
                        if (isAlreadyInTrash) {
                            Text(
                                "This item and its encryption key will be permanently erased.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    "Move to Recently deleted for 30 days, or permanently erase the file and encryption key now.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                OutlinedButton(
                                    onClick = { performDelete(permanent = false) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Move to Recently deleted")
                                }
                                Button(
                                    onClick = { performDelete(permanent = true) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error,
                                        contentColor = MaterialTheme.colorScheme.onError
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Delete forever")
                                }
                            }
                        }
                    },
                    confirmButton = {
                        if (isAlreadyInTrash) {
                            Button(
                                onClick = { performDelete(permanent = true) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError
                                )
                            ) {
                                Text("Delete forever")
                            }
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showDeleteConfirm = false }) {
                            Text("Cancel")
                        }
                    }
                )
            }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 76.dp)
        )
    }
}

@Composable
private fun EncryptedImagePage(
    media: EncryptedMedia,
    repository: VaultRepository,
    isActivePage: Boolean,
    onToggleHud: () -> Unit,
    onZoomChanged: (Boolean) -> Unit,
    onBack: () -> Unit
) {
    var fullBitmap by remember(media.id, media.blobFileName) { mutableStateOf<Bitmap?>(null) }
    var regionDecoder by remember(media.id, media.blobFileName) { mutableStateOf<BitmapRegionDecoder?>(null) }
    var tileBitmap by remember(media.id, media.blobFileName) { mutableStateOf<Bitmap?>(null) }
    var tileRect by remember(media.id, media.blobFileName) { mutableStateOf<Rect?>(null) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var isLoading by remember(media.id, media.blobFileName) { mutableStateOf(true) }
    var scale by remember(media.id, media.blobFileName) { mutableFloatStateOf(1f) }
    var offset by remember(media.id, media.blobFileName) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(scale) {
        onZoomChanged(scale > 1.05f)
    }

    LaunchedEffect(media.id, media.blobFileName) {
        isLoading = true
        val bmp = repository.decodeDisplayBitmap(media)
        if (bmp != null) {
            fullBitmap = bmp
        }
        isLoading = false
        regionDecoder = repository.openRegionDecoder(media)
    }

    LaunchedEffect(scale, offset, boxSize, regionDecoder) {
        val decoder = regionDecoder
        if (decoder == null || scale <= 1.8f || boxSize.width <= 0 || boxSize.height <= 0 || media.width <= 0 || media.height <= 0) {
            tileBitmap?.recycle()
            tileBitmap = null
            tileRect = null
            return@LaunchedEffect
        }
        delay(60)
        val imgW = media.width
        val imgH = media.height
        val fitScale = minOf(boxSize.width.toFloat() / imgW, boxSize.height.toFloat() / imgH)
        val totalScale = fitScale * scale
        val left = floor((-boxSize.width / 2f - offset.x) / totalScale + imgW / 2f).toInt().coerceIn(0, imgW - 1)
        val right = ceil((boxSize.width / 2f - offset.x) / totalScale + imgW / 2f).toInt().coerceIn(left + 1, imgW)
        val top = floor((-boxSize.height / 2f - offset.y) / totalScale + imgH / 2f).toInt().coerceIn(0, imgH - 1)
        val bottom = ceil((boxSize.height / 2f - offset.y) / totalScale + imgH / 2f).toInt().coerceIn(top + 1, imgH)
        val targetRect = Rect(left, top, right, bottom)
        val sample = if (scale > 3.2f) 1 else 2
        val decodedTile = withContext(Dispatchers.IO) {
            try {
                synchronized(decoder) {
                    if (!decoder.isRecycled) {
                        decoder.decodeRegion(targetRect, BitmapFactory.Options().apply { inSampleSize = sample })
                    } else null
                }
            } catch (_: Throwable) {
                null
            }
        }
        if (decodedTile != null) {
            val prev = tileBitmap
            tileBitmap = decodedTile
            tileRect = targetRect
            if (prev != null && prev !== decodedTile) prev.recycle()
        }
    }

    DisposableEffect(media.id, media.blobFileName) {
        onDispose {
            fullBitmap?.recycle()
            fullBitmap = null
            tileBitmap?.recycle()
            tileBitmap = null
            try {
                regionDecoder?.recycle()
            } catch (_: Exception) {}
            regionDecoder = null
        }
    }

    when {
        fullBitmap != null -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { boxSize = it }
                    .pointerInput(media.id, media.blobFileName) {
                        detectTapGestures(
                            onTap = { onToggleHud() },
                            onDoubleTap = {
                                if (scale > 1.2f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.5f
                                }
                            }
                        )
                    }
                    .pointerInput(media.id, media.blobFileName) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                val pressedCount = event.changes.count { it.pressed }
                                if (pressedCount >= 2) {
                                    val zoomChange = event.calculateZoom()
                                    val panChange = event.calculatePan()
                                    val newScale = (scale * zoomChange).coerceIn(1f, 5f)
                                    scale = newScale
                                    if (newScale > 1.02f) {
                                        val maxX = ((fullBitmap?.width ?: 0) * (newScale - 1f)) / 2f
                                        val maxY = ((fullBitmap?.height ?: 0) * (newScale - 1f)) / 2f
                                        offset = Offset(
                                            x = (offset.x + panChange.x).coerceIn(-maxX, maxX),
                                            y = (offset.y + panChange.y).coerceIn(-maxY, maxY)
                                        )
                                    } else {
                                        offset = Offset.Zero
                                    }
                                    event.changes.forEach { it.consume() }
                                } else if (pressedCount == 1 && scale > 1.05f) {
                                    val pan = event.calculatePan()
                                    if (pan != Offset.Zero) {
                                        val maxX = ((fullBitmap?.width ?: 0) * (scale - 1f)) / 2f
                                        val maxY = ((fullBitmap?.height ?: 0) * (scale - 1f)) / 2f
                                        val prevX = offset.x
                                        val nextX = (prevX + pan.x).coerceIn(-maxX, maxX)
                                        val nextY = (offset.y + pan.y).coerceIn(-maxY, maxY)
                                        offset = Offset(nextX, nextY)
                                        val hitHorizontalEdge = (pan.x > 0f && prevX >= maxX - 1f) ||
                                            (pan.x < 0f && prevX <= -maxX + 1f)
                                        if (!hitHorizontalEdge || abs(pan.y) > abs(pan.x)) {
                                            event.changes.forEach { it.consume() }
                                        }
                                    }
                                }
                                // When at 1x zoom with 1 finger, leave pointer events unconsumed
                                // so HorizontalPager swipes smoothly and vertical drag dismisses/opens info.
                            } while (event.changes.any { it.pressed })
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Image(
                    bitmap = fullBitmap!!.asImageBitmap(),
                    contentDescription = "Encrypted photo",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .obscuraSharedMedia(media.id, enabled = isActivePage)
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y
                        )
                )
                val activeTile = tileBitmap
                val activeRect = tileRect
                if (activeTile != null && activeRect != null && scale > 1.8f && boxSize.width > 0 && boxSize.height > 0 && media.width > 0 && media.height > 0) {
                    val imgW = media.width.toFloat()
                    val imgH = media.height.toFloat()
                    val fitScale = minOf(boxSize.width.toFloat() / imgW, boxSize.height.toFloat() / imgH)
                    val totalScale = fitScale * scale
                    val screenLeft = (boxSize.width / 2f + (activeRect.left - imgW / 2f) * totalScale + offset.x).roundToInt()
                    val screenTop = (boxSize.height / 2f + (activeRect.top - imgH / 2f) * totalScale + offset.y).roundToInt()
                    val screenW = with(androidx.compose.ui.platform.LocalDensity.current) {
                        (activeRect.width() * totalScale).toDp()
                    }
                    val screenH = with(androidx.compose.ui.platform.LocalDensity.current) {
                        (activeRect.height() * totalScale).toDp()
                    }
                    Image(
                        bitmap = activeTile.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .offset { IntOffset(screenLeft, screenTop) }
                            .size(width = screenW, height = screenH)
                    )
                }
            }
        }
        isLoading -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ApertureSpinner(
                    size = 32.dp,
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
        else -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Text(
                        text = "Unable to decrypt photo",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "The encrypted container could not be verified.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.65f),
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(onClick = onBack) {
                        Text("Back to photos")
                    }
                }
            }
        }
    }
}

@Composable
private fun EncryptedVideoPage(
    media: EncryptedMedia,
    repository: VaultRepository,
    isActivePage: Boolean,
    showControls: Boolean,
    hasFilmstrip: Boolean,
    onToggleHud: () -> Unit,
    onBack: () -> Unit
) {
    var dataSource by remember(media.id) { mutableStateOf<EncryptedMediaDataSource?>(null) }
    var mediaPlayer by remember(media.id) { mutableStateOf<MediaPlayer?>(null) }
    var isPrepared by remember(media.id) { mutableStateOf(false) }
    var isPlaying by remember(media.id) { mutableStateOf(false) }
    var isMuted by remember(media.id) { mutableStateOf(false) }
    var playbackSpeed by remember(media.id) { mutableFloatStateOf(1.0f) }
    var loadError by remember(media.id) { mutableStateOf(false) }
    var durationMs by remember(media.id) { mutableIntStateOf(media.durationMs.toInt()) }
    var positionMs by remember(media.id) { mutableIntStateOf(0) }
    var videoAspect by remember(media.id) {
        val ratio = if (media.width > 0 && media.height > 0) media.width.toFloat() / media.height.toFloat() else 16f / 9f
        mutableFloatStateOf(ratio)
    }

    LaunchedEffect(media.id) {
        val source = repository.createEncryptedMediaDataSource(media)
        if (source == null) {
            loadError = true
        } else {
            dataSource = source
        }
    }

    LaunchedEffect(isActivePage) {
        if (!isActivePage && mediaPlayer?.isPlaying == true) {
            mediaPlayer?.pause()
            isPlaying = false
        }
    }

    LaunchedEffect(isPlaying, isPrepared) {
        while (isPlaying && isPrepared) {
            try {
                positionMs = mediaPlayer?.currentPosition ?: positionMs
            } catch (_: Exception) {}
            delay(250L)
        }
    }

    DisposableEffect(media.id) {
        onDispose {
            try {
                mediaPlayer?.stop()
            } catch (_: Exception) {}
            try {
                mediaPlayer?.release()
            } catch (_: Exception) {}
            mediaPlayer = null
            try {
                dataSource?.close()
            } catch (_: Exception) {}
            dataSource = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(media.id) {
                detectTapGestures(onTap = { onToggleHud() })
            },
        contentAlignment = Alignment.Center
    ) {
        when {
            loadError -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Text("Unable to decrypt video", color = Color.White, style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(onClick = onBack) { Text("Back to photos") }
                }
            }
            dataSource != null -> {
                val source = dataSource!!
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).apply {
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                    val surface = Surface(st)
                                    val player = MediaPlayer()
                                    try {
                                        player.setDataSource(source)
                                        player.setSurface(surface)
                                        player.setOnPreparedListener { mp ->
                                            isPrepared = true
                                            durationMs = mp.duration.coerceAtLeast(1)
                                            if (mp.videoWidth > 0 && mp.videoHeight > 0) {
                                                videoAspect = mp.videoWidth.toFloat() / mp.videoHeight.toFloat()
                                            }
                                            if (isActivePage) {
                                                mp.start()
                                                isPlaying = true
                                            }
                                        }
                                        player.setOnCompletionListener {
                                            isPlaying = false
                                            positionMs = durationMs
                                        }
                                        player.setOnErrorListener { _, what, extra ->
                                            DebugLogger.e("VideoPlayer", "MediaPlayer error what=$what extra=$extra")
                                            loadError = true
                                            true
                                        }
                                        player.prepareAsync()
                                        mediaPlayer = player
                                    } catch (e: Exception) {
                                        DebugLogger.e("VideoPlayer", "Failed preparing EncryptedMediaDataSource", e)
                                        loadError = true
                                    }
                                }

                                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean = true
                                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(videoAspect.coerceIn(0.4f, 2.5f))
                )

                // Center Play/Pause button + Scrubber HUD
                AnimatedVisibility(
                    visible = showControls && isPrepared,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        IconButton(
                            onClick = {
                                val mp = mediaPlayer ?: return@IconButton
                                if (isPlaying) {
                                    mp.pause()
                                    isPlaying = false
                                } else {
                                    mp.start()
                                    isPlaying = true
                                }
                            },
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.6f))
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                tint = Color.White,
                                modifier = Modifier.size(36.dp)
                            )
                        }

                        // Scrubber bar above filmstrip & bottom toolbar
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(
                                    start = 16.dp,
                                    end = 16.dp,
                                    bottom = if (hasFilmstrip) 136.dp else 78.dp
                                )
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.Black.copy(alpha = 0.65f))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = formatVideoTime(positionMs),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TabularFigures),
                                color = Color.White
                            )
                            Slider(
                                value = positionMs.toFloat().coerceIn(0f, durationMs.toFloat().coerceAtLeast(1f)),
                                onValueChange = { newPos ->
                                    positionMs = newPos.toInt()
                                    mediaPlayer?.seekTo(positionMs)
                                },
                                valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    activeTrackColor = MaterialTheme.colorScheme.primary,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 8.dp)
                            )
                            Text(
                                text = formatVideoTime(durationMs),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TabularFigures),
                                color = Color.White
                            )
                            TextButton(
                                onClick = {
                                    val nextSpeed = when (playbackSpeed) {
                                        1.0f -> 1.5f
                                        1.5f -> 2.0f
                                        2.0f -> 0.5f
                                        else -> 1.0f
                                    }
                                    playbackSpeed = nextSpeed
                                    try {
                                        val mp = mediaPlayer
                                        if (mp != null && isPrepared) {
                                            mp.playbackParams = mp.playbackParams.setSpeed(nextSpeed)
                                        }
                                    } catch (_: Exception) {}
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier.height(30.dp)
                            ) {
                                Text(
                                    text = if (playbackSpeed == 1.0f) "1x" else "${playbackSpeed}x",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TabularFigures),
                                    color = if (playbackSpeed != 1.0f) MaterialTheme.colorScheme.primary else Color.White
                                )
                            }
                            IconButton(
                                onClick = {
                                    val nextMute = !isMuted
                                    isMuted = nextMute
                                    val vol = if (nextMute) 0f else 1f
                                    mediaPlayer?.setVolume(vol, vol)
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                    contentDescription = if (isMuted) "Unmute" else "Mute",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
            else -> {
                ApertureSpinner(
                    size = 28.dp,
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

private fun formatVideoTime(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val mins = totalSec / 60
    val secs = totalSec % 60
    return "%d:%02d".format(mins, secs)
}

@Composable
private fun FilmstripThumbnail(
    media: EncryptedMedia,
    repository: VaultRepository,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    var thumb by remember(media.id, media.blobFileName) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(media.id, media.blobFileName) {
        thumb = repository.getThumbnail(media)
    }

    val boxSize = if (isSelected) 50.dp else 42.dp
    Box(
        modifier = Modifier
            .size(boxSize)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .then(
                if (isSelected) {
                    Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (thumb != null) {
            Image(
                bitmap = thumb!!.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
