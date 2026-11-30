package com.obscura.gallery.ui.screens.search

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.data.repository.VaultRepository
import com.obscura.gallery.ui.components.EncryptedThumbnail
import com.obscura.gallery.ui.theme.HairlineBorder
import com.obscura.gallery.ui.theme.MidnightCanvas
import com.obscura.gallery.ui.theme.MidnightCard
import com.obscura.gallery.ui.theme.PearlBlue
import com.obscura.gallery.ui.theme.PearlWhite
import com.obscura.gallery.ui.theme.SlateMuted

enum class SearchFilter(val label: String) {
    ALL("All"),
    FAVORITES("Favorites"),
    JPEG("JPEG"),
    PNG("PNG")
}

@Composable
fun SearchScreen(
    repository: VaultRepository,
    onPhotoClick: (EncryptedMedia) -> Unit,
    modifier: Modifier = Modifier
) {
    val mediaList by repository.mediaList.collectAsState()
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(SearchFilter.ALL) }

    val filteredList = remember(mediaList, searchQuery, selectedFilter) {
        mediaList.filter { media ->
            val matchesFilter = when (selectedFilter) {
                SearchFilter.ALL -> true
                SearchFilter.FAVORITES -> media.isFavorite
                SearchFilter.JPEG -> media.mimeType.contains("jpeg", ignoreCase = true) || media.mimeType.contains("jpg", ignoreCase = true)
                SearchFilter.PNG -> media.mimeType.contains("png", ignoreCase = true)
            }

            val matchesQuery = if (searchQuery.isBlank()) {
                true
            } else {
                media.cipherMode.contains(searchQuery, ignoreCase = true) ||
                media.mimeType.contains(searchQuery, ignoreCase = true) ||
                "${media.width}x${media.height}".contains(searchQuery, ignoreCase = true)
            }

            matchesFilter && matchesQuery
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MidnightCanvas,
        topBar = {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MidnightCanvas
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                ) {
                    Text(
                        text = "Search & Filter",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = PearlWhite,
                        letterSpacing = (-0.5).sp
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Filter by format, resolution...", color = SlateMuted, fontSize = 14.sp) },
                        leadingIcon = {
                            Icon(Icons.Default.Search, contentDescription = null, tint = SlateMuted)
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Default.Clear, contentDescription = "Clear", tint = SlateMuted)
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MidnightCard,
                            unfocusedContainerColor = MidnightCard,
                            focusedBorderColor = PearlBlue,
                            unfocusedBorderColor = HairlineBorder,
                            focusedTextColor = PearlWhite,
                            unfocusedTextColor = PearlWhite
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(SearchFilter.values()) { filter ->
                            FilterChip(
                                selected = selectedFilter == filter,
                                onClick = { selectedFilter = filter },
                                label = {
                                    Text(
                                        text = filter.label,
                                        fontSize = 13.sp,
                                        fontWeight = if (selectedFilter == filter) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = PearlBlue,
                                    selectedLabelColor = MidnightCanvas,
                                    containerColor = MidnightCard,
                                    labelColor = PearlWhite
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    borderColor = HairlineBorder,
                                    selectedBorderColor = PearlBlue,
                                    enabled = true,
                                    selected = selectedFilter == filter
                                )
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        if (filteredList.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Default.FilterList,
                        contentDescription = null,
                        tint = SlateMuted,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = if (mediaList.isEmpty()) "Your vault is empty" else "No matching photos found",
                        color = SlateMuted,
                        fontSize = 14.sp
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(filteredList, key = { it.id }) { item ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(4.dp))
                            .clickable { onPhotoClick(item) }
                    ) {
                        EncryptedThumbnail(
                            media = item,
                            repository = repository,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}
