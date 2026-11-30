package com.obscura.gallery.ui.screens.gallery

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.obscura.gallery.ObscuraApp
import com.obscura.gallery.data.model.Album
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.data.model.VaultSession
import com.obscura.gallery.data.repository.VaultPreferences
import com.obscura.gallery.data.repository.VaultRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class GalleryViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as ObscuraApp
    val repository: VaultRepository = app.repository
    val preferences: VaultPreferences = app.preferences

    val mediaList: StateFlow<List<EncryptedMedia>> = repository.mediaList
    val albums: StateFlow<List<Album>> = repository.albums

    private val _selectedAlbumId = MutableStateFlow<String?>(null)
    val selectedAlbumId: StateFlow<String?> = _selectedAlbumId.asStateFlow()

    private val _gridColumns = MutableStateFlow(3)
    val gridColumns: StateFlow<Int> = _gridColumns.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedMediaIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedMediaIds: StateFlow<Set<String>> = _selectedMediaIds.asStateFlow()

    private val _isImporting = MutableStateFlow(false)
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()

    private val _importMessage = MutableStateFlow<String?>(null)
    val importMessage: StateFlow<String?> = _importMessage.asStateFlow()

    val isSelectionMode: StateFlow<Boolean> = combine(_selectedMediaIds) { selected ->
        selected.isNotEmpty()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    // Filtered media list based on album selection and search query
    val filteredMedia: StateFlow<List<EncryptedMedia>> = combine(
        mediaList,
        _selectedAlbumId,
        _searchQuery
    ) { list, albumId, query ->
        list.filter { item ->
            val matchesAlbum = when (albumId) {
                null, EncryptedMedia.DEFAULT_ALBUM_ID -> true
                EncryptedMedia.FAVORITES_ALBUM_ID -> item.isFavorite
                else -> item.albumId == albumId
            }
            val matchesQuery = if (query.isBlank()) true else {
                item.mimeType.contains(query, ignoreCase = true) ||
                        item.blobFileName.contains(query, ignoreCase = true)
            }
            matchesAlbum && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun selectAlbum(albumId: String?) {
        _selectedAlbumId.value = albumId
    }

    fun setGridColumns(cols: Int) {
        _gridColumns.value = cols.coerceIn(2, 5)
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun clearImportMessage() {
        _importMessage.value = null
    }

    fun toggleMediaSelection(id: String) {
        val current = _selectedMediaIds.value.toMutableSet()
        if (current.contains(id)) {
            current.remove(id)
        } else {
            current.add(id)
        }
        _selectedMediaIds.value = current
    }

    fun clearSelection() {
        _selectedMediaIds.value = emptySet()
    }

    fun importUris(uris: List<Uri>, albumId: String = EncryptedMedia.DEFAULT_ALBUM_ID) {
        viewModelScope.launch {
            _isImporting.value = true
            var importedCount = 0
            val contentResolver = app.contentResolver

            for (uri in uris) {
                try {
                    val mimeType = contentResolver.getType(uri) ?: "image/jpeg"
                    contentResolver.openInputStream(uri)?.use { stream ->
                        val result = repository.importImage(stream, mimeType, albumId)
                        if (result != null) importedCount++
                    }
                } catch (e: Exception) {
                    _importMessage.value = "Error reading photo: ${e.message}"
                }
            }

            _isImporting.value = false
            VaultSession.isPickerActive = false
            VaultSession.updateInteraction()

            if (importedCount > 0) {
                _importMessage.value = "Successfully encrypted & secured $importedCount items"
            } else if (_importMessage.value == null) {
                _importMessage.value = "No photos were imported"
            }
        }
    }

    fun generateSampleMedia() {
        viewModelScope.launch {
            _isImporting.value = true
            try {
                repository.generateSampleMedia()
                _importMessage.value = "Generated 3 encrypted sample photos in vault"
            } catch (e: Exception) {
                _importMessage.value = "Error generating sample media: ${e.message}"
            } finally {
                _isImporting.value = false
            }
        }
    }

    fun deleteSelected() {
        viewModelScope.launch {
            val toDelete = _selectedMediaIds.value
            val currentMedia = mediaList.value
            for (item in currentMedia) {
                if (toDelete.contains(item.id)) {
                    repository.deleteMedia(item)
                }
            }
            clearSelection()
        }
    }

    fun toggleFavorite(mediaId: String) {
        viewModelScope.launch {
            repository.toggleFavorite(mediaId)
        }
    }

    fun moveSelectedToAlbum(targetAlbumId: String) {
        viewModelScope.launch {
            val toMove = _selectedMediaIds.value
            for (id in toMove) {
                repository.moveMediaToAlbum(id, targetAlbumId)
            }
            clearSelection()
        }
    }

    fun lockVault() {
        VaultSession.lock(force = true)
        repository.purgeMemoryCache()
    }
}
