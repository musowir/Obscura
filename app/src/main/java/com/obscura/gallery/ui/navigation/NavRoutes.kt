package com.obscura.gallery.ui.navigation

import com.obscura.gallery.data.model.Album
import com.obscura.gallery.data.model.EncryptedMedia

sealed class Screen {
    object Lock : Screen()
    object Calculator : Screen()
    object Gallery : Screen()
    object Albums : Screen()
    data class AlbumDetail(val album: Album) : Screen()
    data class Viewer(val media: EncryptedMedia) : Screen()
    object Search : Screen()
    object Settings : Screen()
}

enum class BottomTab {
    PHOTOS,
    ALBUMS,
    SEARCH,
    SETTINGS
}
