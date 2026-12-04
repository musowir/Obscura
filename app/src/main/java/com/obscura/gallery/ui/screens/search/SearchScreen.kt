package com.obscura.gallery.ui.screens.search

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.obscura.gallery.R
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.data.repository.VaultRepository
import com.obscura.gallery.ui.components.EncryptedThumbnail
import com.obscura.gallery.ui.designsystem.ControlShape
import com.obscura.gallery.ui.designsystem.FunctionalFavoriteDark
import com.obscura.gallery.ui.designsystem.ObscuraIcons
import com.obscura.gallery.ui.designsystem.ObscuraMotion
import com.obscura.gallery.ui.designsystem.PhotoTileShape
import com.obscura.gallery.ui.designsystem.TabularFigures
import com.obscura.gallery.ui.designsystem.obscuraSharedMedia
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class SearchFilter(val label: String) {
    ALL("All"),
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    FAVORITES("Favorites"),
    ANNOTATED("Notes & tags"),
    PORTRAIT("Portrait"),
    LANDSCAPE("Landscape"),
    JPEG("JPEG"),
    PNG("PNG")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchScreen(
    repository: VaultRepository,
    onPhotoClick: (EncryptedMedia, List<EncryptedMedia>) -> Unit,
    modifier: Modifier = Modifier
) {
    val mediaList by repository.mediaList.collectAsState()
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(SearchFilter.ALL) }
    val monthFormat = remember { SimpleDateFormat("MMMM yyyy", Locale.getDefault()) }

    val filteredList = remember(mediaList, searchQuery, selectedFilter) {
        val cleanQuery = searchQuery.trim().removePrefix("#")
        mediaList.filter { media ->
            val matchesFilter = when (selectedFilter) {
                SearchFilter.ALL -> true
                SearchFilter.PHOTOS -> !media.isVideo
                SearchFilter.VIDEOS -> media.isVideo
                SearchFilter.FAVORITES -> media.isFavorite
                SearchFilter.ANNOTATED -> media.notes.isNotEmpty() || media.tags.isNotEmpty()
                SearchFilter.PORTRAIT -> media.height > media.width && media.width > 0
                SearchFilter.LANDSCAPE -> media.width > media.height && media.height > 0
                SearchFilter.JPEG -> media.mimeType.contains("jpeg", ignoreCase = true) || media.mimeType.contains("jpg", ignoreCase = true)
                SearchFilter.PNG -> media.mimeType.contains("png", ignoreCase = true)
            }

            val matchesQuery = if (cleanQuery.isBlank()) {
                true
            } else {
                val monthStr = monthFormat.format(Date(media.dateAdded))
                val kind = if (media.isVideo) "video" else "photo"
                val orientation = when {
                    media.height > media.width && media.width > 0 -> "portrait"
                    media.width > media.height && media.height > 0 -> "landscape"
                    else -> ""
                }
                val is4k = maxOf(media.width, media.height) >= 3840
                val isHd = maxOf(media.width, media.height) >= 1280
                media.notes.contains(cleanQuery, ignoreCase = true) ||
                    media.tags.any { it.contains(cleanQuery, ignoreCase = true) } ||
                    media.mimeType.contains(cleanQuery, ignoreCase = true) ||
                    kind.contains(cleanQuery, ignoreCase = true) ||
                    orientation.contains(cleanQuery, ignoreCase = true) ||
                    (is4k && cleanQuery.equals("4k", ignoreCase = true)) ||
                    (isHd && cleanQuery.equals("hd", ignoreCase = true)) ||
                    (media.isFavorite && cleanQuery.contains("fav", ignoreCase = true)) ||
                    monthStr.contains(cleanQuery, ignoreCase = true) ||
                    "${media.width}x${media.height}".contains(cleanQuery, ignoreCase = true)
            }

            matchesFilter && matchesQuery
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            Text(
                text = stringResource(R.string.search_title),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.search_placeholder)) },
                leadingIcon = {
                    Icon(ObscuraIcons.Search, contentDescription = null, modifier = Modifier.size(20.dp))
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(ObscuraIcons.Close, contentDescription = "Clear", modifier = Modifier.size(18.dp))
                        }
                    }
                },
                singleLine = true,
                shape = ControlShape,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(10.dp))

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(SearchFilter.entries) { filter ->
                    FilterChip(
                        selected = selectedFilter == filter,
                        onClick = { selectedFilter = filter },
                        label = { Text(filter.label) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "${filteredList.size} matching items",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TabularFigures),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        AnimatedContent(
            targetState = filteredList.isEmpty(),
            transitionSpec = {
                fadeIn(tween(ObscuraMotion.DurationShort)) togetherWith fadeOut(tween(ObscuraMotion.DurationShort))
            },
            label = "SearchResultState"
        ) { isEmpty ->
            if (isEmpty) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = 96.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = if (mediaList.isEmpty()) "Your vault is empty" else "No matching items",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 112.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    items(filteredList, key = { it.id }) { item ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .animateItem()
                                .clip(PhotoTileShape)
                                .clickable { onPhotoClick(item, filteredList) }
                        ) {
                            EncryptedThumbnail(
                                media = item,
                                repository = repository,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .obscuraSharedMedia(item.id)
                            )
                            if (item.notes.isNotEmpty() || item.tags.isNotEmpty()) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.StickyNote2,
                                    contentDescription = null,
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
                                    contentDescription = null,
                                    tint = FunctionalFavoriteDark,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(6.dp)
                                        .size(14.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
