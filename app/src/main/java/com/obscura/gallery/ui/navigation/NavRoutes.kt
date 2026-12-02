package com.obscura.gallery.ui.navigation

import com.obscura.gallery.data.model.Album
import com.obscura.gallery.data.model.EncryptedMedia

sealed class Screen {
    object Lock : Screen()
    object Gallery : Screen()
    object Albums : Screen()
    data class AlbumDetail(val album: Album) : Screen()
    data class Viewer(
        val media: EncryptedMedia,
        val sourceList: List<EncryptedMedia> = listOf(media)
    ) : Screen()
    data class Editor(val media: EncryptedMedia) : Screen()
    object Search : Screen()
    object Settings : Screen()
    object Camera : Screen()
    object IntruderLogs : Screen()
    object BackupRestore : Screen()
}

enum class BottomTab {
    PHOTOS,
    ALBUMS,
    SEARCH,
    SETTINGS
}
