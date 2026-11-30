package com.obscura.gallery.ui.screens.gallery

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obscura.gallery.BuildConfig
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.data.model.VaultSession
import com.obscura.gallery.ui.components.DebugLogsDialog
import com.obscura.gallery.ui.components.EncryptedThumbnail
import com.obscura.gallery.ui.theme.DangerCoral
import com.obscura.gallery.ui.theme.HairlineBorder
import com.obscura.gallery.ui.theme.MidnightCanvas
import com.obscura.gallery.ui.theme.MidnightCard
import com.obscura.gallery.ui.theme.MidnightCardElevated
import com.obscura.gallery.ui.theme.MidnightSurface
import com.obscura.gallery.ui.theme.PearlBlue
import com.obscura.gallery.ui.theme.PearlWhite
import com.obscura.gallery.ui.theme.SlateDark
import com.obscura.gallery.ui.theme.SlateMuted
import com.obscura.gallery.util.DebugLogger
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GalleryScreen(
    viewModel: GalleryViewModel,
    onPhotoClick: (EncryptedMedia) -> Unit,
    onLockRequested: () -> Unit,
    onLaunchPicker: () -> Unit = {},
    onLaunchDocPicker: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val mediaList by viewModel.filteredMedia.collectAsState()
    val selectedMediaIds by viewModel.selectedMediaIds.collectAsState()
    val isSelectionMode by viewModel.isSelectionMode.collectAsState()
    val isImporting by viewModel.isImporting.collectAsState()
    val importMessage by viewModel.importMessage.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var showDebugLogsDialog by remember { mutableStateOf(false) }
    var showAddMenu by remember { mutableStateOf(false) }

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
        containerColor = MidnightCanvas,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MidnightCanvas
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
                            text = if (isSelectionMode) "${selectedMediaIds.size} Selected" else "Photos",
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            color = PearlWhite,
                            letterSpacing = (-0.5).sp
                        )
                        if (!isSelectionMode) {
                            Text(
                                text = "${mediaList.size} items • Encrypted",
                                fontSize = 12.sp,
                                color = SlateMuted
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isSelectionMode) {
                            IconButton(
                                onClick = { viewModel.deleteSelected() },
                                enabled = selectedMediaIds.isNotEmpty()
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Delete",
                                    tint = if (selectedMediaIds.isNotEmpty()) DangerCoral else SlateMuted
                                )
                            }
                            TextButton(onClick = { viewModel.clearSelection() }) {
                                Text("Done", color = PearlWhite, fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            if (BuildConfig.DEBUG) {
                                IconButton(onClick = { showDebugLogsDialog = true }) {
                                    Icon(
                                        imageVector = Icons.Default.BugReport,
                                        contentDescription = "Debug Logs",
                                        tint = PearlBlue
                                    )
                                }
                            }

                            // Add Photos
                            Box {
                                IconButton(onClick = { showAddMenu = true }) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = "Add Photos",
                                        tint = PearlWhite
                                    )
                                }
                                DropdownMenu(
                                    expanded = showAddMenu,
                                    onDismissRequest = { showAddMenu = false },
                                    modifier = Modifier.background(MidnightSurface)
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Photo Gallery", color = PearlWhite) },
                                        leadingIcon = { Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = PearlBlue) },
                                        onClick = {
                                            showAddMenu = false
                                            onLaunchPicker()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Choose from files", color = PearlWhite) },
                                        leadingIcon = { Icon(Icons.Default.Folder, contentDescription = null, tint = PearlBlue) },
                                        onClick = {
                                            showAddMenu = false
                                            onLaunchDocPicker()
                                        }
                                    )
                                }
                            }

                            // Lock Vault
                            IconButton(onClick = {
                                viewModel.lockVault()
                                onLockRequested()
                            }) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = "Lock",
                                    tint = SlateMuted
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
            // Visible notification / status / error banner
            if (importMessage != null) {
                Surface(
                    color = MidnightCard,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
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
                            fontSize = 13.sp,
                            color = PearlWhite,
                            modifier = Modifier.weight(1f)
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (BuildConfig.DEBUG) {
                                TextButton(onClick = { showDebugLogsDialog = true }) {
                                    Text("Logs", color = PearlBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            IconButton(
                                onClick = { viewModel.clearImportMessage() },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = SlateMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }

            // Importing indicator
            if (isImporting) {
                Surface(
                    color = MidnightCard,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(
                            color = PearlBlue,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Encrypting photos into private storage...",
                            fontSize = 12.sp,
                            color = PearlWhite
                        )
                    }
                }
            }

            // Main Content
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
                            text = "No photos in vault",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontSize = 20.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = PearlWhite
                            )
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = "Photos you import are encrypted locally with authenticated streaming encryption and hidden from other apps.",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                color = SlateMuted,
                                lineHeight = 20.sp
                            ),
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(28.dp))

                        Button(
                            onClick = { onLaunchPicker() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MidnightCanvas
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Text(
                                text = "Import photos",
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.sp
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedButton(
                            onClick = { onLaunchDocPicker() },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Text(
                                text = "Choose from files",
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.sp,
                                color = PearlWhite
                            )
                        }
                    }
                }
            } else {
                // Fluid Photo Grid
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(mediaList, key = { it.id }) { item ->
                        val isSelected = selectedMediaIds.contains(item.id)

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .border(
                                    width = if (isSelected) 3.dp else 0.dp,
                                    color = if (isSelected) PearlBlue else Color.Transparent,
                                    shape = RoundedCornerShape(6.dp)
                                )
                                .combinedClickable(
                                    onClick = {
                                        DebugLogger.i("GalleryScreen", "Grid photo clicked: id=${item.id}, isSelectionMode=$isSelectionMode")
                                        if (isSelectionMode) {
                                            viewModel.toggleMediaSelection(item.id)
                                        } else {
                                            DebugLogger.i("GalleryScreen", "Invoking onPhotoClick for media id=${item.id}")
                                            onPhotoClick(item)
                                        }
                                    },
                                    onLongClick = {
                                        DebugLogger.i("GalleryScreen", "Grid photo long-clicked: unlocking selection for id=${item.id}")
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
                                        .background(PearlBlue),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "Selected",
                                        tint = MidnightCanvas,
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
