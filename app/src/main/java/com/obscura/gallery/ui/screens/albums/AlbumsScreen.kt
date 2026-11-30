package com.obscura.gallery.ui.screens.albums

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
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obscura.gallery.data.model.Album
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.data.repository.VaultRepository
import com.obscura.gallery.ui.components.EncryptedThumbnail
import com.obscura.gallery.ui.theme.FavoriteGold
import com.obscura.gallery.ui.theme.MidnightCanvas
import com.obscura.gallery.ui.theme.MidnightCard
import com.obscura.gallery.ui.theme.MidnightCardElevated
import com.obscura.gallery.ui.theme.PearlBlue
import com.obscura.gallery.ui.theme.PearlWhite
import com.obscura.gallery.ui.theme.SlateMuted
import kotlinx.coroutines.launch

@Composable
fun AlbumsScreen(
    repository: VaultRepository,
    onAlbumClick: (Album) -> Unit,
    modifier: Modifier = Modifier
) {
    val albums by repository.albums.collectAsState()
    val mediaList by repository.mediaList.collectAsState()
    val scope = rememberCoroutineScope()

    var showCreateDialog by remember { mutableStateOf(false) }
    var newAlbumName by remember { mutableStateOf("") }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MidnightCanvas,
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
                    Text(
                        text = "Albums",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = PearlWhite,
                        letterSpacing = (-0.5).sp
                    )

                    IconButton(onClick = { showCreateDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "New Album",
                            tint = PearlWhite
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
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            items(albums, key = { it.id }) { album ->
                val coverMedia = mediaList.firstOrNull {
                    when (album.id) {
                        EncryptedMedia.DEFAULT_ALBUM_ID -> true
                        EncryptedMedia.FAVORITES_ALBUM_ID -> it.isFavorite
                        else -> it.albumId == album.id
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onAlbumClick(album) }
                ) {
                    // Album Cover Box
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MidnightCard),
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
                                imageVector = if (album.id == EncryptedMedia.FAVORITES_ALBUM_ID) Icons.Default.Favorite else Icons.Default.Folder,
                                contentDescription = null,
                                tint = if (album.id == EncryptedMedia.FAVORITES_ALBUM_ID) FavoriteGold else SlateMuted,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = album.name,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = PearlWhite,
                        maxLines = 1
                    )
                    Text(
                        text = "${album.itemCount} items",
                        fontSize = 12.sp,
                        color = SlateMuted
                    )
                }
            }
        }

        // New Album Dialog
        if (showCreateDialog) {
            AlertDialog(
                onDismissRequest = { showCreateDialog = false },
                containerColor = MidnightCardElevated,
                title = {
                    Text(
                        "New Album",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = PearlWhite
                    )
                },
                text = {
                    OutlinedTextField(
                        value = newAlbumName,
                        onValueChange = { newAlbumName = it },
                        placeholder = { Text("Album Name", color = SlateMuted) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = PearlBlue,
                            unfocusedBorderColor = MidnightCard,
                            focusedTextColor = PearlWhite,
                            unfocusedTextColor = PearlWhite
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (newAlbumName.isNotBlank()) {
                                scope.launch {
                                    repository.createAlbum(newAlbumName)
                                    newAlbumName = ""
                                    showCreateDialog = false
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PearlBlue,
                            contentColor = MidnightCanvas
                        )
                    ) {
                        Text("Create", fontWeight = FontWeight.SemiBold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showCreateDialog = false }) {
                        Text("Cancel", color = SlateMuted)
                    }
                }
            )
        }
    }
}
