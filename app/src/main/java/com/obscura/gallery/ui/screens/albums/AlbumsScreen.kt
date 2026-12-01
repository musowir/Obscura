package com.obscura.gallery.ui.screens.albums

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.obscura.gallery.data.model.Album
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.data.repository.VaultRepository
import com.obscura.gallery.ui.components.EncryptedThumbnail
import com.obscura.gallery.ui.designsystem.AlbumTileShape
import com.obscura.gallery.ui.designsystem.ControlShape
import com.obscura.gallery.ui.designsystem.FunctionalFavoriteDark
import com.obscura.gallery.ui.designsystem.TabularFigures
import kotlinx.coroutines.launch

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

    val leadAlbum = albums.firstOrNull { it.id == EncryptedMedia.DEFAULT_ALBUM_ID }
    val otherAlbums = albums.filter { it.id != EncryptedMedia.DEFAULT_ALBUM_ID }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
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
                    Text(
                        text = "Albums",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )

                    IconButton(onClick = { showCreateDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "New album",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Wide lead card for All Media (varying cover hierarchy per Brief §6.5)
            if (leadAlbum != null) {
                item(
                    key = leadAlbum.id,
                    span = { GridItemSpan(maxLineSpan) }
                ) {
                    val leadCover = mediaList.firstOrNull()
                    Surface(
                        shape = AlbumTileShape,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                                        imageVector = Icons.Default.Folder,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(30.dp)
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
                                    text = "${leadAlbum.itemCount} items",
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

                val coverMedia = when {
                    isTrash -> deletedList.firstOrNull()
                    isFav -> mediaList.firstOrNull { it.isFavorite }
                    else -> mediaList.firstOrNull { it.albumId == album.id }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(AlbumTileShape)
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
                        } else {
                            Icon(
                                imageVector = when {
                                    isFav -> Icons.Default.Favorite
                                    isTrash -> Icons.Default.DeleteOutline
                                    else -> Icons.Default.Folder
                                },
                                contentDescription = null,
                                tint = when {
                                    isFav -> FunctionalFavoriteDark
                                    isTrash -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = when {
                            isTrash -> "Recently deleted"
                            else -> album.name
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1
                    )
                    Text(
                        text = "${album.itemCount} items",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFeatureSettings = TabularFigures
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (showCreateDialog) {
            AlertDialog(
                onDismissRequest = { showCreateDialog = false },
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
    }
}
