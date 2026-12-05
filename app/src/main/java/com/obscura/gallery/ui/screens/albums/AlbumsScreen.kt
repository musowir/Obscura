package com.obscura.gallery.ui.screens.albums

import com.obscura.gallery.util.ScreenSecurityHelper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.obscura.gallery.R
import com.obscura.gallery.data.model.Album
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.data.repository.VaultRepository
import com.obscura.gallery.ui.components.EncryptedThumbnail
import com.obscura.gallery.ui.designsystem.AlbumTileShape
import com.obscura.gallery.ui.designsystem.ControlShape
import com.obscura.gallery.ui.designsystem.FunctionalFavoriteDark
import com.obscura.gallery.ui.designsystem.ObscuraIcons
import com.obscura.gallery.ui.designsystem.TabularFigures
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumsScreen(
    repository: VaultRepository,
    onAlbumClick: (Album) -> Unit,
    modifier: Modifier = Modifier
) {
    val albums by repository.albums.collectAsState()
    val mediaList by repository.mediaList.collectAsState()
    val deletedList by repository.recentlyDeletedList.collectAsState()
    val scope = rememberCoroutineScope()

    var showCreateDialog by remember { mutableStateOf(false) }
    var newAlbumName by remember { mutableStateOf("") }
    var renamingAlbum by remember { mutableStateOf<Album?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var deletingAlbum by remember { mutableStateOf<Album?>(null) }

    val leadAlbum = albums.firstOrNull { it.id == EncryptedMedia.DEFAULT_ALBUM_ID }
    val otherAlbums = albums.filter { it.id != EncryptedMedia.DEFAULT_ALBUM_ID }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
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
                    text = stringResource(R.string.albums_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "${otherAlbums.count { !it.isSystem }} custom collections",
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = TabularFigures),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            FilledTonalIconButton(onClick = { showCreateDialog = true }) {
                Icon(
                    imageVector = ObscuraIcons.Add,
                    contentDescription = stringResource(R.string.albums_new),
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 4.dp,
                bottom = 112.dp
            ),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (leadAlbum != null) {
                item(
                    key = leadAlbum.id,
                    span = { GridItemSpan(maxLineSpan) }
                ) {
                    val leadCover = mediaList.firstOrNull()
                    Surface(
                        shape = AlbumTileShape,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(AlbumTileShape)
                            .clickable { onAlbumClick(leadAlbum) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(AlbumTileShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                contentAlignment = Alignment.Center
                            ) {
                                if (leadCover != null) {
                                    EncryptedThumbnail(
                                        media = leadCover,
                                        repository = repository,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(
                                        imageVector = ObscuraIcons.Folder,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "All media",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "${leadAlbum.itemCount} encrypted items",
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFeatureSettings = TabularFigures
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            items(otherAlbums, key = { it.id }) { album ->
                val isTrash = album.id == EncryptedMedia.TRASH_ALBUM_ID
                val isFav = album.id == EncryptedMedia.FAVORITES_ALBUM_ID
                var showAlbumMenu by remember { mutableStateOf(false) }

                val coverMedia = when {
                    isTrash -> deletedList.firstOrNull()
                    isFav -> mediaList.firstOrNull { it.isFavorite }
                    else -> {
                        val customCover = album.coverMediaId?.let { id ->
                            mediaList.firstOrNull { it.id == id && it.albumId == album.id }
                        }
                        customCover ?: mediaList.firstOrNull { it.albumId == album.id }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateItem()
                        .clickable { onAlbumClick(album) }
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(AlbumTileShape)
                            .background(MaterialTheme.colorScheme.surfaceContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        if (coverMedia != null) {
                            EncryptedThumbnail(
                                media = coverMedia,
                                repository = repository,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f))
                                        )
                                    )
                            )
                        } else {
                            Icon(
                                imageVector = when {
                                    isFav -> ObscuraIcons.HeartFilled
                                    isTrash -> ObscuraIcons.Trash
                                    else -> ObscuraIcons.Folder
                                },
                                contentDescription = null,
                                tint = when {
                                    isFav -> FunctionalFavoriteDark
                                    isTrash -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(32.dp)
                            )
                        }

                        if (!album.isSystem) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                            ) {
                                IconButton(
                                    onClick = { showAlbumMenu = true },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = ObscuraIcons.MoreVert,
                                        contentDescription = "Album options",
                                        tint = if (coverMedia != null) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                DropdownMenu(
                                    expanded = showAlbumMenu,
                                    onDismissRequest = { showAlbumMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Rename") },
                                        leadingIcon = { Icon(ObscuraIcons.Edit, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            showAlbumMenu = false
                                            renameDraft = album.name
                                            renamingAlbum = album
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                                        leadingIcon = {
                                            Icon(
                                                ObscuraIcons.Trash,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        },
                                        onClick = {
                                            showAlbumMenu = false
                                            deletingAlbum = album
                                        }
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Column(modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
                        Text(
                            text = if (isTrash) "Recently deleted" else album.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${album.itemCount} items",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFeatureSettings = TabularFigures
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            properties = ScreenSecurityHelper.secureDialogProperties,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("New album", fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = newAlbumName,
                    onValueChange = { newAlbumName = it },
                    placeholder = { Text("Album name") },
                    singleLine = true,
                    shape = ControlShape,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newAlbumName.isNotBlank()) {
                            scope.launch {
                                repository.createAlbum(newAlbumName.trim())
                                newAlbumName = ""
                                showCreateDialog = false
                            }
                        }
                    }
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    val targetRename = renamingAlbum
    if (targetRename != null) {
        AlertDialog(
            onDismissRequest = { renamingAlbum = null },
            properties = ScreenSecurityHelper.secureDialogProperties,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Rename album", fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    placeholder = { Text("Album name") },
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
                            repository.renameAlbum(targetRename.id, renameDraft.trim())
                            renamingAlbum = null
                        }
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingAlbum = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    val targetDelete = deletingAlbum
    if (targetDelete != null) {
        AlertDialog(
            onDismissRequest = { deletingAlbum = null },
            properties = ScreenSecurityHelper.secureDialogProperties,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Delete album?") },
            text = {
                Text(
                    "Delete '${targetDelete.name}'? Items inside remain safely encrypted in All media.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            repository.deleteAlbum(targetDelete.id)
                            deletingAlbum = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingAlbum = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}
