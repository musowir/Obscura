package com.obscura.gallery.ui.screens.gallery

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.obscura.gallery.ObscuraApp
import com.obscura.gallery.data.model.Album
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.data.model.VaultSession
import com.obscura.gallery.data.repository.VaultPreferences
import com.obscura.gallery.data.repository.VaultRepository
import com.obscura.gallery.util.DebugLogger
import com.obscura.gallery.workers.ImportBatchRegistry
import com.obscura.gallery.workers.ImportProgressStateCodec
import com.obscura.gallery.workers.ImportWorkObserver
import com.obscura.gallery.workers.MediaImportWorker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.io.File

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

    init {
        consumeInterruptedImportNotice()
    }

    fun consumeInterruptedImportNotice() {
        val pendingNotice = preferences.interruptedImportNotice
        if (!pendingNotice.isNullOrBlank()) {
            preferences.interruptedImportNotice = null
            _importMessage.value = pendingNotice
        } else {
            val staleBatch = ImportProgressStateCodec.decode(preferences.activeImportBatchState)
            if (staleBatch != null && !_isImporting.value) {
                preferences.activeImportBatchState = null
                _importMessage.value = ImportProgressStateCodec.formatInterruptedMessage(staleBatch.second, staleBatch.third)
            }
        }
    }

    fun clearUrisPendingDeletion() {
        _urisPendingDeletion.value = null
    }

    fun notifyOriginalsKept() {
        _importMessage.value = "Imported to Obscura; originals kept in system gallery"
    }

    fun notifyOriginalsNotRemoved() {
        _importMessage.value = "Imported to Obscura; originals could not be removed from this source"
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
        @Suppress("UNUSED_PARAMETER") context: Context,
        uris: List<Uri>,
        albumId: String = EncryptedMedia.DEFAULT_ALBUM_ID
    ) {
        if (uris.isEmpty()) return
        val batchId = ImportBatchRegistry.enqueue(uris, albumId)
        val workRequest = OneTimeWorkRequestBuilder<MediaImportWorker>()
            .setInputData(workDataOf(MediaImportWorker.KEY_BATCH_ID to batchId))
            .build()

        val workManager = WorkManager.getInstance(app)
        _isImporting.value = true
        _importProgress.value = 0 to uris.size
        VaultSession.isPickerActive = true
        DebugLogger.i("GalleryVM", "Enqueued MediaImportWorker batch=$batchId (${uris.size} URIs)")

        workManager.enqueue(workRequest)

        app.appScope.launch {
            try {
                ImportWorkObserver.awaitTerminal(
                    stream = workManager.getWorkInfoByIdFlow(workRequest.id),
                    onUpdate = { info ->
                        val cur = info.progress.getInt(MediaImportWorker.KEY_CURRENT, 0)
                        val tot = info.progress.getInt(MediaImportWorker.KEY_TOTAL, uris.size)
                        if (cur > 0) {
                            _importProgress.value = cur to tot
                        }
                    },
                    isTerminal = { info -> info.state.isFinished }
                )
            } finally {
                _isImporting.value = false
                _importProgress.value = null
                VaultSession.isPickerActive = false
                val pendingNotice = preferences.interruptedImportNotice
                if (!pendingNotice.isNullOrBlank()) {
                    preferences.interruptedImportNotice = null
                }
                val outcome = ImportBatchRegistry.takeOutcome(batchId)
                if (outcome != null && outcome.wasInterrupted) {
                    _importMessage.value = ImportProgressStateCodec.formatInterruptedMessage(
                        outcome.importedCount,
                        outcome.totalCount
                    )
                    if (preferences.isMoveModeEnabled && outcome.importedUris.isNotEmpty()) {
                        DebugLogger.i("GalleryVM", "Requesting original removal for ${outcome.importedUris.size} imported URIs")
                        _urisPendingDeletion.value = outcome.importedUris
                    }
                } else if (!pendingNotice.isNullOrBlank()) {
                    _importMessage.value = pendingNotice
                } else if (outcome != null && outcome.importedCount > 0) {
                    val errSuffix = if (outcome.errorCount > 0) ", ${outcome.errorCount} failed" else ""
                    _importMessage.value =
                        "Moved ${outcome.importedCount} item${if (outcome.importedCount == 1) "" else "s"} to Obscura$errSuffix"
                    if (preferences.isMoveModeEnabled && outcome.importedUris.isNotEmpty()) {
                        DebugLogger.i("GalleryVM", "Requesting original removal for ${outcome.importedUris.size} imported URIs")
                        _urisPendingDeletion.value = outcome.importedUris
                    }
                } else if (outcome?.firstError != null) {
                    _importMessage.value = outcome.firstError
                } else {
                    _importMessage.value = "No media could be imported"
                }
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
