package com.obscura.gallery.ui.screens.viewer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.obscura.gallery.ObscuraApp
import com.obscura.gallery.core.crypto.EncryptedMediaDataSource
import com.obscura.gallery.crypto.SecureMemory
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.data.model.VaultSession
import com.obscura.gallery.data.repository.VaultRepository
import com.obscura.gallery.ui.designsystem.FunctionalFavoriteDark
import com.obscura.gallery.ui.designsystem.TabularFigures
import com.obscura.gallery.ui.designsystem.TrueDarkBackground
import com.obscura.gallery.util.DebugLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaViewerScreen(
    media: EncryptedMedia,
    repository: VaultRepository,
    onBack: () -> Unit,
    mediaList: List<EncryptedMedia> = listOf(media),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val preferences = (context.applicationContext as ObscuraApp).preferences
    val scope = rememberCoroutineScope()
    val albums by repository.albums.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    val itemsList = remember(mediaList, media.id) {
        if (mediaList.any { it.id == media.id }) mediaList else listOf(media)
    }
    val initialIndex = remember(itemsList, media.id) {
        itemsList.indexOfFirst { it.id == media.id }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(initialPage = initialIndex) { itemsList.size }
    val currentMedia = itemsList.getOrElse(pagerState.currentPage) { media }

    var showHud by remember { mutableStateOf(true) }
    var showMetadataSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showAlbumPicker by remember { mutableStateOf(false) }
    var isCurrentZoomed by remember { mutableStateOf(false) }
    var dismissDragOffsetY by remember { mutableFloatStateOf(0f) }

    val dateFormat = remember { SimpleDateFormat("MMM d, yyyy", Locale.getDefault()) }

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

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = TrueDarkBackground,
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { _ ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(TrueDarkBackground)
                .offset { IntOffset(0, dismissDragOffsetY.roundToInt()) }
                .pointerInput(isCurrentZoomed) {
                    if (!isCurrentZoomed) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (kotlin.math.abs(dismissDragOffsetY) > 220f) {
                                    onBack()
                                } else {
                                    dismissDragOffsetY = 0f
                                }
                            },
                            onDragCancel = { dismissDragOffsetY = 0f },
                            onVerticalDrag = { _, dragAmount ->
                                dismissDragOffsetY = (dismissDragOffsetY + dragAmount).coerceIn(-500f, 500f)
                            }
                        )
                    }
                }
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !isCurrentZoomed,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                val pageMedia = itemsList[page]
                if (pageMedia.isVideo) {
                    EncryptedVideoPage(
                        media = pageMedia,
                        repository = repository,
                        isActivePage = (page == pagerState.currentPage),
                        showControls = showHud,
                        onToggleHud = { showHud = !showHud },
                        onBack = onBack
                    )
                } else {
                    EncryptedImagePage(
                        media = pageMedia,
                        repository = repository,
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

            // Top Translucent HUD
            AnimatedVisibility(
                visible = showHud,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = Color.Black.copy(alpha = 0.65f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = Color.White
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
                                    text = "${pagerState.currentPage + 1} / ${itemsList.size}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TabularFigures),
                                    color = Color.White.copy(alpha = 0.7f)
                                )
                            }
                        }

                        IconButton(onClick = { showMetadataSheet = true }) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = "Details",
                                tint = Color.White
                            )
                        }
                    }
                }
            }

            // Bottom Action Bar
            AnimatedVisibility(
                visible = showHud,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = Color.Black.copy(alpha = 0.72f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 24.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceAround,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (currentMedia.deletedAt != null) {
                            // Restore from Recently Deleted
                            IconButton(onClick = {
                                scope.launch {
                                    repository.restoreMedia(currentMedia)
                                    onBack()
                                }
                            }) {
                                Icon(
                                    imageVector = Icons.Default.RestoreFromTrash,
                                    contentDescription = "Restore",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        } else {
                            // Favorite Toggle
                            var favState by remember(currentMedia.id) { mutableStateOf(currentMedia.isFavorite) }
                            IconButton(onClick = {
                                favState = !favState
                                scope.launch {
                                    repository.toggleFavorite(currentMedia.id)
                                }
                            }) {
                                Icon(
                                    imageVector = if (favState) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                    contentDescription = "Favorite",
                                    tint = if (favState) FunctionalFavoriteDark else Color.White
                                )
                            }

                            // Move to Album
                            IconButton(onClick = { showAlbumPicker = true }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.DriveFileMove,
                                    contentDescription = "Move to album",
                                    tint = Color.White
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
                                    imageVector = Icons.Default.FileUpload,
                                    contentDescription = "Export",
                                    tint = Color.White
                                )
                            }
                        }

                        // Soft delete or delete forever
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = if (currentMedia.deletedAt != null) "Delete forever" else "Delete",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            if (showMetadataSheet) {
                MetadataSheet(
                    media = currentMedia,
                    onDismiss = { showMetadataSheet = false }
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
                                        imageVector = Icons.Default.Folder,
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
                AlertDialog(
                    onDismissRequest = { showDeleteConfirm = false },
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    title = {
                        Text(
                            if (isAlreadyInTrash) "Delete forever?" else "Move to Recently deleted?",
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    text = {
                        Text(
                            if (isAlreadyInTrash) {
                                "This item and its encryption key will be permanently erased."
                            } else {
                                "It will stay in Recently deleted for 30 days before permanent erasure."
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                scope.launch {
                                    repository.deleteMedia(currentMedia)
                                    showDeleteConfirm = false
                                    onBack()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            )
                        ) {
                            Text(if (isAlreadyInTrash) "Delete forever" else "Move to Recently deleted")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showDeleteConfirm = false }) {
                            Text("Cancel")
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun EncryptedImagePage(
    media: EncryptedMedia,
    repository: VaultRepository,
    onToggleHud: () -> Unit,
    onZoomChanged: (Boolean) -> Unit,
    onBack: () -> Unit
) {
    var fullBitmap by remember(media.id) { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember(media.id) { mutableStateOf(true) }
    var scale by remember(media.id) { mutableFloatStateOf(1f) }
    var offset by remember(media.id) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(scale) {
        onZoomChanged(scale > 1.05f)
    }

    LaunchedEffect(media.id) {
        withContext(Dispatchers.IO) {
            val payload = repository.getFullMedia(media)
            if (payload != null) {
                val bmp = BitmapFactory.decodeByteArray(payload.fullImageBytes, 0, payload.fullImageBytes.size)
                if (bmp != null) {
                    fullBitmap = bmp
                }
                SecureMemory.wipe(payload.fullImageBytes)
            }
            isLoading = false
        }
    }

    DisposableEffect(media.id) {
        onDispose {
            fullBitmap?.recycle()
            fullBitmap = null
        }
    }

    when {
        fullBitmap != null -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(media.id) {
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
                    .pointerInput(media.id) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 5f)
                            if (scale > 1f) {
                                val maxX = (fullBitmap!!.width * (scale - 1)) / 2f
                                val maxY = (fullBitmap!!.height * (scale - 1)) / 2f
                                offset = Offset(
                                    x = (offset.x + pan.x).coerceIn(-maxX, maxX),
                                    y = (offset.y + pan.y).coerceIn(-maxY, maxY)
                                )
                            } else {
                                offset = Offset.Zero
                            }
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
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y
                        )
                )
            }
        }
        isLoading -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    color = MaterialTheme.colorScheme.primary,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(32.dp)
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
    onToggleHud: () -> Unit,
    onBack: () -> Unit
) {
    var dataSource by remember(media.id) { mutableStateOf<EncryptedMediaDataSource?>(null) }
    var mediaPlayer by remember(media.id) { mutableStateOf<MediaPlayer?>(null) }
    var isPrepared by remember(media.id) { mutableStateOf(false) }
    var isPlaying by remember(media.id) { mutableStateOf(false) }
    var isMuted by remember(media.id) { mutableStateOf(false) }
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
            .clickable { onToggleHud() },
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
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                tint = Color.White,
                                modifier = Modifier.size(36.dp)
                            )
                        }

                        // Scrubber bar just above bottom toolbar
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(start = 16.dp, end = 16.dp, bottom = 74.dp)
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
                                    imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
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
                CircularProgressIndicator(
                    color = MaterialTheme.colorScheme.primary,
                    strokeWidth = 2.dp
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
