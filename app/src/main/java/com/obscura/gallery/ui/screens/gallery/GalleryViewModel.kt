package com.obscura.gallery.ui.screens.gallery

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.obscura.gallery.ObscuraApp
import com.obscura.gallery.core.session.ExemptionType
import com.obscura.gallery.core.session.VaultSessionManager
import com.obscura.gallery.data.model.Album
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.data.model.VaultSession
import com.obscura.gallery.data.repository.VaultPreferences
import com.obscura.gallery.data.repository.VaultRepository
import com.obscura.gallery.util.DebugLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

enum class GallerySortOrder(val label: String) {
    NEWEST("Newest first"),
    OLDEST("Oldest first"),
    LARGEST("Largest first")
}

enum class GalleryMediaFilter(val label: String) {
    ALL("All"),
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    FAVORITES("Favorites")
}

class GalleryViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as ObscuraApp
    val repository: VaultRepository = app.repository
    val preferences: VaultPreferences = app.preferences

    val mediaList: StateFlow<List<EncryptedMedia>> = repository.mediaList
    val albums: StateFlow<List<Album>> = repository.albums

    private val _selectedAlbumId = MutableStateFlow<String?>(null)
    val selectedAlbumId: StateFlow<String?> = _selectedAlbumId.asStateFlow()

    private val _gridColumns = MutableStateFlow(preferences.gridColumns)
    val gridColumns: StateFlow<Int> = _gridColumns.asStateFlow()

    private val _sortOrder = MutableStateFlow(
        try {
            GallerySortOrder.valueOf(preferences.sortOrder)
        } catch (_: Exception) {
            GallerySortOrder.NEWEST
        }
    )
    val sortOrder: StateFlow<GallerySortOrder> = _sortOrder.asStateFlow()

    private val _mediaFilter = MutableStateFlow(GalleryMediaFilter.ALL)
    val mediaFilter: StateFlow<GalleryMediaFilter> = _mediaFilter.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedMediaIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedMediaIds: StateFlow<Set<String>> = _selectedMediaIds.asStateFlow()

    private val _isImporting = MutableStateFlow(false)
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()

    private val _importProgress = MutableStateFlow<Pair<Int, Int>?>(null)
    val importProgress: StateFlow<Pair<Int, Int>?> = _importProgress.asStateFlow()

    private val _importMessage = MutableStateFlow<String?>(null)
    val importMessage: StateFlow<String?> = _importMessage.asStateFlow()

    private val _urisPendingDeletion = MutableStateFlow<List<Uri>?>(null)
    val urisPendingDeletion: StateFlow<List<Uri>?> = _urisPendingDeletion.asStateFlow()

    fun clearUrisPendingDeletion() {
        _urisPendingDeletion.value = null
    }

    val isSelectionMode: StateFlow<Boolean> = _selectedMediaIds
        .map { it.isNotEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    // Filtered & sorted media list
    val filteredMedia: StateFlow<List<EncryptedMedia>> = combine(
        mediaList,
        _selectedAlbumId,
        _searchQuery,
        _mediaFilter,
        _sortOrder
    ) { list, albumId, query, filter, sort ->
        val filtered = list.filter { item ->
            val matchesAlbum = when (albumId) {
                null, EncryptedMedia.DEFAULT_ALBUM_ID -> true
                EncryptedMedia.FAVORITES_ALBUM_ID -> item.isFavorite
                else -> item.albumId == albumId
            }
            val matchesFilter = when (filter) {
                GalleryMediaFilter.ALL -> true
                GalleryMediaFilter.PHOTOS -> !item.isVideo
                GalleryMediaFilter.VIDEOS -> item.isVideo
                GalleryMediaFilter.FAVORITES -> item.isFavorite
            }
            val matchesQuery = if (query.isBlank()) true else {
                item.mimeType.contains(query, ignoreCase = true) ||
                    item.notes.contains(query, ignoreCase = true) ||
                    item.tags.any { it.contains(query, ignoreCase = true) } ||
                    item.blobFileName.contains(query, ignoreCase = true)
            }
            matchesAlbum && matchesFilter && matchesQuery
        }
        when (sort) {
            GallerySortOrder.NEWEST -> filtered.sortedByDescending { it.dateAdded }
            GallerySortOrder.OLDEST -> filtered.sortedBy { it.dateAdded }
            GallerySortOrder.LARGEST -> filtered.sortedByDescending { it.sizeBytes }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun selectAlbum(albumId: String?) {
        _selectedAlbumId.value = albumId
    }

    fun setGridColumns(cols: Int) {
        val clamped = cols.coerceIn(2, 6)
        _gridColumns.value = clamped
        preferences.gridColumns = clamped
    }

    fun setSortOrder(order: GallerySortOrder) {
        _sortOrder.value = order
        preferences.sortOrder = order.name
    }

    fun setMediaFilter(filter: GalleryMediaFilter) {
        _mediaFilter.value = filter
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

    fun setSelection(ids: Set<String>) {
        _selectedMediaIds.value = ids
    }

    fun selectAll(ids: Collection<String>) {
        _selectedMediaIds.value = ids.toSet()
    }

    fun clearSelection() {
        _selectedMediaIds.value = emptySet()
    }

    fun showPickerCancelledMessage() {
        DebugLogger.d("GalleryVM", "showPickerCancelledMessage called")
        _importMessage.value = "Photo picker closed without selections"
    }

    fun importUris(
        context: Context,
        uris: List<Uri>,
        albumId: String = EncryptedMedia.DEFAULT_ALBUM_ID
    ) {
        // Launch on application scope with exemption token so background switches don't drop in-flight imports (S-10)
        app.appScope.launch {
            _isImporting.value = true
            _importProgress.value = 0 to uris.size
            var importedCount = 0
            val errors = mutableListOf<String>()
            val successfullyImportedUris = mutableListOf<Uri>()

            DebugLogger.i("GalleryVM", "importUris started: received ${uris.size} URIs to import")

            VaultSession.isPickerActive = true
            val exemption = VaultSessionManager.acquireExemption(ExemptionType.SYSTEM_PICKER)

            try {
                val contentResolver = context.contentResolver

                withContext(Dispatchers.IO) {
                    for ((index, uri) in uris.withIndex()) {
                        _importProgress.value = (index + 1) to uris.size
                        DebugLogger.d("GalleryVM", "Processing URI #${index + 1}/${uris.size}: $uri (scheme=${uri.scheme}, authority=${uri.authority})")
                        try {
                            val mimeType = try {
                                contentResolver.getType(uri)
                            } catch (e: Exception) {
                                DebugLogger.w("GalleryVM", "contentResolver.getType failed for $uri: ${e.message}")
                                null
                            } ?: "image/jpeg"
                            DebugLogger.d("GalleryVM", "Resolved MIME type for URI #${index + 1}: $mimeType")

                            // Robust input stream acquisition: try openInputStream, fallback to openFileDescriptor
                            var streamMethod = "openInputStream"
                            val stream: InputStream? = try {
                                contentResolver.openInputStream(uri)
                            } catch (e: Exception) {
                                DebugLogger.w("GalleryVM", "openInputStream threw exception for $uri: ${e.javaClass.simpleName} - ${e.message}")
                                null
                            } ?: try {
                                streamMethod = "openFileDescriptor"
                                contentResolver.openFileDescriptor(uri, "r")?.let { pfd ->
                                    DebugLogger.d("GalleryVM", "openFileDescriptor succeeded for $uri, statSize=${pfd.statSize}")
                                    ParcelFileDescriptor.AutoCloseInputStream(pfd)
                                }
                            } catch (e: Exception) {
                                DebugLogger.w("GalleryVM", "openFileDescriptor also threw exception for $uri: ${e.javaClass.simpleName} - ${e.message}")
                                null
                            }

                            if (stream == null) {
                                val err = "Could not open stream for photo #${index + 1} ($uri)"
                                DebugLogger.e("GalleryVM", err)
                                errors.add(err)
                                continue
                            }

                            DebugLogger.d("GalleryVM", "Stream obtained via $streamMethod for URI #${index + 1}, passing to repository.importImage")

                            val result = stream.use { inStream ->
                                if (mimeType.startsWith("video/", ignoreCase = true)) {
                                    repository.importVideoFromUri(uri, inStream, mimeType, albumId)
                                } else {
                                    repository.importImage(inStream, mimeType, albumId)
                                }
                            }

                            if (result != null) {
                                importedCount++
                                successfullyImportedUris.add(uri)
                                DebugLogger.i("GalleryVM", "Imported photo #${index + 1} successfully: id=${result.id}, size=${result.sizeBytes}")
                            } else {
                                val err = "Encryption failed for photo #${index + 1} (repository returned null)"
                                DebugLogger.e("GalleryVM", err)
                                errors.add(err)
                            }
                        } catch (t: Throwable) {
                            val err = "Photo #${index + 1}: ${t.javaClass.simpleName} ${t.message ?: ""}".trim()
                            DebugLogger.e("GalleryVM", "Error importing photo #${index + 1}: $uri", t)
                            errors.add(err)
                        }
                    }
                }
            } finally {
                exemption.release()
                _isImporting.value = false
                _importProgress.value = null
                VaultSession.isPickerActive = false
                VaultSession.updateInteraction()
                DebugLogger.i("GalleryVM", "importUris finished: total imported=$importedCount, total failed=${errors.size}")
            }

            if (importedCount > 0) {
                val errSuffix = if (errors.isNotEmpty()) ", ${errors.size} failed" else ""
                _importMessage.value = "Moved $importedCount item${if (importedCount == 1) "" else "s"} to Obscura$errSuffix"

                if (preferences.isMoveModeEnabled && successfullyImportedUris.isNotEmpty()) {
                    _urisPendingDeletion.value = successfullyImportedUris
                }
            } else if (errors.isNotEmpty()) {
                _importMessage.value = errors.first()
            } else {
                _importMessage.value = "No media could be imported"
            }
        }
    }

    fun importUris(uris: List<Uri>, albumId: String = EncryptedMedia.DEFAULT_ALBUM_ID) {
        importUris(app, uris, albumId)
    }

    fun importCapturedPhoto(jpegBytes: ByteArray, onComplete: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            _isImporting.value = true
            try {
                val result = ByteArrayInputStream(jpegBytes).use { stream ->
                    repository.importImage(stream, "image/jpeg", EncryptedMedia.DEFAULT_ALBUM_ID)
                }
                if (result != null) {
                    _importMessage.value = "Photo encrypted directly in Obscura"
                    onComplete(true)
                } else {
                    _importMessage.value = "Could not save photo to vault"
                    onComplete(false)
                }
            } catch (t: Throwable) {
                DebugLogger.e("GalleryVM", "Camera photo import failed", t)
                _importMessage.value = "Could not save photo to vault"
                onComplete(false)
            } finally {
                com.obscura.gallery.crypto.SecureMemory.wipe(jpegBytes)
                _isImporting.value = false
            }
        }
    }

    fun importCapturedVideo(tempVideoFile: File, onComplete: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            _isImporting.value = true
            try {
                val result = repository.importCapturedVideoFile(tempVideoFile, "video/mp4", EncryptedMedia.DEFAULT_ALBUM_ID)
                if (result != null) {
                    _importMessage.value = "Video encrypted directly in Obscura"
                    onComplete(true)
                } else {
                    _importMessage.value = "Could not save video to vault"
                    onComplete(false)
                }
            } catch (t: Throwable) {
                DebugLogger.e("GalleryVM", "Camera video import failed", t)
                _importMessage.value = "Could not save video to vault"
                onComplete(false)
            } finally {
                if (tempVideoFile.exists()) tempVideoFile.delete()
                _isImporting.value = false
            }
        }
    }

    fun favoriteSelected() {
        viewModelScope.launch {
            val selected = _selectedMediaIds.value
            for (id in selected) {
                repository.toggleFavorite(id)
            }
            clearSelection()
        }
    }

    fun deleteSelected() = deleteSelectedInternal(permanent = false)

    fun permanentlyDeleteSelected() = deleteSelectedInternal(permanent = true)

    private fun deleteSelectedInternal(permanent: Boolean) {
        viewModelScope.launch {
            val toDelete = _selectedMediaIds.value
            val currentMedia = mediaList.value
            var count = 0
            for (item in currentMedia) {
                if (toDelete.contains(item.id)) {
                    if (permanent) {
                        repository.permanentlyDeleteMedia(item)
                    } else {
                        repository.softDeleteMedia(item)
                    }
                    count++
                }
            }
            clearSelection()
            if (count > 0) {
                val suffix = if (count == 1) "" else "s"
                _importMessage.value = if (permanent) {
                    "Permanently deleted $count item$suffix"
                } else {
                    "Moved $count item$suffix to Recently deleted"
                }
            }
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
