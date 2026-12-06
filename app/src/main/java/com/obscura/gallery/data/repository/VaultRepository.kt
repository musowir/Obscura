package com.obscura.gallery.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Base64
import android.util.LruCache
import com.obscura.gallery.ObscuraApp
import com.obscura.gallery.core.crypto.DuplicateDetector
import com.obscura.gallery.core.crypto.EncryptedMediaDataSource
import com.obscura.gallery.core.crypto.IntruderLogManager
import com.obscura.gallery.core.crypto.KeyHierarchy
import com.obscura.gallery.core.crypto.VaultBackupManager
import com.obscura.gallery.core.crypto.VaultContainerManager
import com.obscura.gallery.core.session.VaultSessionManager
import com.obscura.gallery.crypto.SecureMemory
import com.obscura.gallery.data.blobs.BlobStore
import com.obscura.gallery.data.db.AlbumRecord
import com.obscura.gallery.data.db.CatalogDatabase
import com.obscura.gallery.data.db.CatalogRecoveryManager
import com.obscura.gallery.data.db.MediaRecord
import com.obscura.gallery.data.db.ThumbnailRecord
import com.obscura.gallery.data.model.Album
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.data.model.VaultSession
import com.obscura.gallery.ui.screens.editor.ImageEditEngine
import com.obscura.gallery.ui.screens.editor.ImageEditState
import com.obscura.gallery.util.DebugLogger
import com.obscura.gallery.util.ExifStripper
import com.obscura.gallery.util.ImageOrientationUtil
import com.obscura.gallery.util.MediaTagExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.io.SequenceInputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Primary repository managing isolated primary/decoy encrypted vaults, sharded BlobStore,
 * SQLCipher catalog, micro-thumbnail caching, streaming video playback, intruder logs,
 * and one-time recovery key backups.
 */
class VaultRepository(private val context: Context) {

    private val containerManager: VaultContainerManager by lazy {
        (context.applicationContext as ObscuraApp).containerManager
    }

    @Volatile
    private var activeVaultDir: File = File(context.noBackupFilesDir, "vaults/${VaultContainerManager.VAULT_PRIMARY_DIR}")

    @Volatile
    var blobStore: BlobStore = BlobStore(File(activeVaultDir, VaultContainerManager.BLOBS_DIR_NAME))
        private set

    private var recoveryManager: CatalogRecoveryManager = CatalogRecoveryManager(
        dbDir = File(activeVaultDir, VaultContainerManager.DB_DIR_NAME),
        snapshotsDir = File(activeVaultDir, "snapshots")
    )

    private val catalogLock = Any()

    @Volatile
    private var catalogDb: CatalogDatabase? = null

    val intruderSealDir: File
        get() = File(context.noBackupFilesDir, "intruder_seal")

    val intruderEventsDir: File
        get() = File(context.noBackupFilesDir, "intruder_events")

    val cameraTempDir: File
        get() = File(context.noBackupFilesDir, "cam_tmp").apply { mkdirs() }

    // In-memory decrypted thumbnail cache (1/8th of available app memory)
    private val maxMemory = (Runtime.getRuntime().maxMemory() / 1024).toInt()
    private val cacheSize = maxOf(4096, maxMemory / 8)
    private val thumbnailCache = object : LruCache<String, Bitmap>(cacheSize) {
        override fun sizeOf(key: String, bitmap: Bitmap): Int {
            return bitmap.byteCount / 1024
        }
    }

    private val _mediaList = MutableStateFlow<List<EncryptedMedia>>(emptyList())
    val mediaList: StateFlow<List<EncryptedMedia>> = _mediaList.asStateFlow()

    private val _recentlyDeletedList = MutableStateFlow<List<EncryptedMedia>>(emptyList())
    val recentlyDeletedList: StateFlow<List<EncryptedMedia>> = _recentlyDeletedList.asStateFlow()

    private val _albums = MutableStateFlow<List<Album>>(emptyList())
    val albums: StateFlow<List<Album>> = _albums.asStateFlow()

    private val _recoveryRequired = MutableStateFlow<String?>(null)
    val recoveryRequired: StateFlow<String?> = _recoveryRequired.asStateFlow()

    fun dismissRecoveryNotice() {
        _recoveryRequired.value = null
    }

    private val perFileKeys = ConcurrentHashMap<String, ByteArray>()
    private val mediaWrappedKeys = ConcurrentHashMap<String, ByteArray>()

    init {
        VaultSessionManager.registerMemoryCleaner {
            purgeMemoryCache()
        }
    }

    /**
     * Loads the isolated catalog for either Primary (`vault_0`) or Decoy (`vault_1`).
     */
    suspend fun loadCatalog(isDecoy: Boolean) = withContext(Dispatchers.IO) {
        val vaultDir = containerManager.getVaultDir(isPrimary = !isDecoy)

        // One-time seamless migration of top-level blobs/catalog into vault_0 for Primary vault
        if (!isDecoy) {
            migrateLegacyTopLevelPrimaryIfNeeded(vaultDir)
        }

        // Switch active storage targets atomically
        synchronized(catalogLock) {
            try {
                catalogDb?.close()
            } catch (_: Exception) {}
            catalogDb = null
        }
        thumbnailCache.evictAll()
        _recoveryRequired.value = null

        activeVaultDir = vaultDir
        blobStore = BlobStore(File(vaultDir, VaultContainerManager.BLOBS_DIR_NAME)).apply {
            sweepStaleTempFiles()
        }
        recoveryManager = CatalogRecoveryManager(
            dbDir = File(vaultDir, VaultContainerManager.DB_DIR_NAME),
            snapshotsDir = File(vaultDir, "snapshots")
        )

        val material = VaultSessionManager.keyMaterial
        val passphrase = material?.withSqlCipherPassphrase { it.clone() }

        // Initialize hybrid RSA sealing keypair for break-in logs (Primary Vault only)
        if (!isDecoy && material != null && material.isAlive) {
            val logKey = material.withIntruderLogKey { it.clone() }
            try {
                IntruderLogManager.ensureSealingKeys(intruderSealDir, logKey)
            } catch (e: Exception) {
                DebugLogger.w("VaultRepo", "Could not initialize intruder sealing keys: ${e.message}")
            } finally {
                SecureMemory.wipe(logKey)
            }
        }

        try {
            openCatalogWithPassphrase(vaultDir, passphrase, "Catalog database opened")

            // Auto-purge expired tombstones (> 30 days old)
            val thirtyDaysAgo = System.currentTimeMillis() - (30L * 24 * 60 * 60 * 1000)
            val expiredTombstones = catalogDb?.getExpiredTombstones(thirtyDaysAgo) ?: emptyList()
            for ((expId, expBlobId) in expiredTombstones) {
                DebugLogger.i("VaultRepo", "Auto-purging expired 30-day tombstone: id=$expId, blob=$expBlobId")
                perFileKeys.remove(expId)?.let { SecureMemory.wipe(it) }
                mediaWrappedKeys.remove(expId)
                blobStore.cryptoErase(expBlobId, null)
                catalogDb?.permanentlyDeleteMedia(expId)
                thumbnailCache.remove(expId)
            }
            if (expiredTombstones.isNotEmpty()) {
                catalogDb?.flushAndPurgeDeletedPages()
            }

            val albumMap = catalogDb?.getMediaAlbumMap() ?: emptyMap()
            val records = catalogDb?.getActiveMedia() ?: emptyList()
            val deletedRecords = catalogDb?.getRecentlyDeletedMedia() ?: emptyList()
            DebugLogger.i("VaultRepo", "Loaded ${records.size} active media and ${deletedRecords.size} deleted records")

            val dbMediaList = records.map { record ->
                record.wrappedFileKey?.let { mediaWrappedKeys[record.id] = it }
                EncryptedMedia(
                    id = record.id,
                    blobFileName = record.blobId,
                    dateAdded = record.addedAt,
                    originalDate = record.takenAt,
                    width = record.width,
                    height = record.height,
                    sizeBytes = record.sizeBytes,
                    mimeType = record.mime,
                    albumId = albumMap[record.id] ?: EncryptedMedia.DEFAULT_ALBUM_ID,
                    isFavorite = record.isFavorite,
                    isDecoy = isDecoy,
                    deletedAt = null,
                    durationMs = record.durationMs,
                    tags = EncryptedMedia.parseTags(record.tags),
                    notes = record.notes,
                    wrappedFileKeyBase64 = record.wrappedFileKey?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
                )
            }

            val dbDeletedList = deletedRecords.map { record ->
                record.wrappedFileKey?.let { mediaWrappedKeys[record.id] = it }
                EncryptedMedia(
                    id = record.id,
                    blobFileName = record.blobId,
                    dateAdded = record.addedAt,
                    originalDate = record.takenAt,
                    width = record.width,
                    height = record.height,
                    sizeBytes = record.sizeBytes,
                    mimeType = record.mime,
                    albumId = EncryptedMedia.TRASH_ALBUM_ID,
                    isFavorite = record.isFavorite,
                    isDecoy = isDecoy,
                    deletedAt = record.deletedAt ?: System.currentTimeMillis(),
                    durationMs = record.durationMs,
                    tags = EncryptedMedia.parseTags(record.tags),
                    notes = record.notes,
                    wrappedFileKeyBase64 = record.wrappedFileKey?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
                )
            }

            val (mediaListToSet, deletedListToSet) = if (dbMediaList.isNotEmpty() || dbDeletedList.isNotEmpty()) {
                dbMediaList to dbDeletedList
            } else {
                val backup = loadCatalogJsonBackup()
                val activeBackup = backup.filter { it.deletedAt == null }
                val deletedBackup = backup.filter { it.deletedAt != null }
                backup.forEach { item ->
                    item.wrappedFileKeyBase64?.let { b64 ->
                        try {
                            mediaWrappedKeys[item.id] = Base64.decode(b64, Base64.NO_WRAP)
                        } catch (_: Exception) {}
                    }
                }
                if (backup.isNotEmpty() && catalogDb != null) {
                    DebugLogger.i("VaultRepo", "Syncing ${backup.size} items from backup JSON into catalogDb")
                    for (item in backup) {
                        try {
                            catalogDb?.insertMedia(
                                MediaRecord(
                                    id = item.id,
                                    blobId = item.blobFileName,
                                    type = if (item.isVideo) "VIDEO" else "IMAGE",
                                    mime = item.mimeType,
                                    width = item.width,
                                    height = item.height,
                                    durationMs = item.durationMs,
                                    takenAt = item.originalDate,
                                    addedAt = item.dateAdded,
                                    sizeBytes = item.sizeBytes,
                                    isFavorite = item.isFavorite,
                                    deletedAt = item.deletedAt,
                                    tags = EncryptedMedia.serializeTags(item.tags),
                                    notes = item.notes,
                                    wrappedFileKey = mediaWrappedKeys[item.id]
                                )
                            )
                            if (item.albumId != EncryptedMedia.DEFAULT_ALBUM_ID && item.albumId != EncryptedMedia.TRASH_ALBUM_ID) {
                                catalogDb?.addMediaToAlbum(item.albumId, item.id, item.dateAdded)
                            }
                        } catch (_: Exception) {}
                    }
                }
                activeBackup to deletedBackup
            }

            // Load persisted custom albums
            val customAlbums = loadCustomAlbums(isDecoy)
            _albums.value = getDefaultAlbums(isDecoy) + customAlbums

            _mediaList.value = mediaListToSet
            _recentlyDeletedList.value = deletedListToSet
            persistJsonSnapshots()
        } catch (e: Exception) {
            DebugLogger.e("VaultRepo", "Error opening/loading catalog", e)
            val backup = loadCatalogJsonBackup()
            _mediaList.value = backup.filter { it.deletedAt == null }
            _recentlyDeletedList.value = backup.filter { it.deletedAt != null }
            _albums.value = getDefaultAlbums(isDecoy) + loadAlbumsJsonBackup(isDecoy)
        } finally {
            if (passphrase != null) {
                SecureMemory.wipe(passphrase)
            }
        }

        refreshAlbumCounts()
    }

    private fun migrateLegacyTopLevelPrimaryIfNeeded(primaryDir: File) {
        val legacyBlobs = File(context.noBackupFilesDir, "blobs")
        val legacyCatalog = File(context.noBackupFilesDir, "catalog.json")
        val legacyDb = File(context.noBackupFilesDir, "database")
        val targetBlobs = File(primaryDir, VaultContainerManager.BLOBS_DIR_NAME)
        val targetCatalog = File(primaryDir, "catalog.json")
        val targetCatalogEnc = File(primaryDir, "catalog.enc")

        val hasLegacy = (legacyBlobs.exists() && (legacyBlobs.list()?.isNotEmpty() == true)) || legacyCatalog.exists()
        val targetEmpty = !targetCatalog.exists() && !targetCatalogEnc.exists() && (targetBlobs.list()?.isEmpty() != false)

        if (hasLegacy && targetEmpty) {
            DebugLogger.i("VaultRepo", "Migrating legacy top-level vault files into isolated vault_0")
            try {
                if (legacyBlobs.exists()) {
                    legacyBlobs.copyRecursively(targetBlobs, overwrite = false)
                    legacyBlobs.deleteRecursively()
                }
                if (legacyCatalog.exists()) {
                    legacyCatalog.copyTo(targetCatalog, overwrite = false)
                    legacyCatalog.delete()
                }
                if (legacyDb.exists()) {
                    val targetDb = File(primaryDir, VaultContainerManager.DB_DIR_NAME)
                    legacyDb.copyRecursively(targetDb, overwrite = false)
                    legacyDb.deleteRecursively()
                }
                val legacySnap = File(context.noBackupFilesDir, "snapshots")
                if (legacySnap.exists()) {
                    val targetSnap = File(primaryDir, "snapshots")
                    legacySnap.copyRecursively(targetSnap, overwrite = false)
                    legacySnap.deleteRecursively()
                }
            } catch (e: Exception) {
                DebugLogger.w("VaultRepo", "Legacy migration partial error: ${e.message}")
            }
        }
    }

    private fun loadCustomAlbums(isDecoy: Boolean): List<Album> {
        val dbAlbums = try {
            catalogDb?.getAlbums()?.map { rec ->
                Album(
                    id = rec.id,
                    name = rec.name,
                    createdAt = rec.createdAt,
                    coverMediaId = rec.coverMediaId,
                    isSystem = false,
                    isDecoy = isDecoy
                )
            } ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        if (dbAlbums.isNotEmpty()) return dbAlbums

        val jsonAlbums = loadAlbumsJsonBackup(isDecoy)
        if (jsonAlbums.isNotEmpty() && catalogDb != null) {
            for (alb in jsonAlbums) {
                try {
                    catalogDb?.insertAlbum(AlbumRecord(alb.id, alb.name, alb.createdAt, alb.coverMediaId))
                } catch (_: Exception) {}
            }
        }
        return jsonAlbums
    }

    private fun persistJsonSnapshots() {
        saveCatalogJsonBackup(_mediaList.value + _recentlyDeletedList.value)
        saveAlbumsJsonBackup(_albums.value.filter { !it.isSystem })
    }

    private fun writeEncryptedMetadataFile(fileName: String, aad: String, content: String) {
        val material = VaultSessionManager.keyMaterial ?: return
        if (!material.isAlive) return
        val key = material.withSqlCipherPassphrase { it.clone() }
        val file = File(activeVaultDir, fileName)
        val tempFile = File(activeVaultDir, "$fileName.tmp")
        try {
            val plainBytes = content.toByteArray(Charsets.UTF_8)
            java.io.FileOutputStream(tempFile).use { rawOut ->
                com.obscura.gallery.core.crypto.StreamingContainerV2.createEncryptingStream(rawOut, key, aad).use { encOut ->
                    encOut.write(plainBytes)
                    encOut.flush()
                }
            }
            SecureMemory.wipe(plainBytes)
            if (!tempFile.renameTo(file)) {
                tempFile.copyTo(file, overwrite = true)
                tempFile.delete()
            }
        } catch (e: Exception) {
            DebugLogger.e("VaultRepo", "Failed to save encrypted metadata $fileName", e)
            if (tempFile.exists()) tempFile.delete()
        } finally {
            SecureMemory.wipe(key)
        }
    }

    private fun readEncryptedMetadataFile(fileName: String, legacyPlainName: String, aad: String): String? {
        val encFile = File(activeVaultDir, fileName)
        val legacyFile = File(activeVaultDir, legacyPlainName)
        val material = VaultSessionManager.keyMaterial

        if (encFile.exists() && material != null && material.isAlive) {
            val key = material.withSqlCipherPassphrase { it.clone() }
            try {
                return java.io.FileInputStream(encFile).use { rawIn ->
                    com.obscura.gallery.core.crypto.StreamingContainerV2.createDecryptingStream(rawIn, key, aad).use { decIn ->
                        decIn.bufferedReader(Charsets.UTF_8).readText()
                    }
                }
            } catch (e: Exception) {
                DebugLogger.e("VaultRepo", "Failed to read encrypted metadata $fileName", e)
            } finally {
                SecureMemory.wipe(key)
            }
        }

        if (legacyFile.exists()) {
            val text = try { legacyFile.readText(Charsets.UTF_8) } catch (_: Exception) { null }
            legacyFile.delete()
            return text
        }
        return null
    }

    private fun saveCatalogJsonBackup(list: List<EncryptedMedia>) {
        try {
            val array = JSONArray()
            for (item in list) {
                array.put(item.toJson())
            }
            writeEncryptedMetadataFile("catalog.enc", "obscura:catalog-snapshot:v2", array.toString())
            // Ensure zero plaintext JSON residue remains
            File(activeVaultDir, "catalog.json").let { if (it.exists()) it.delete() }
        } catch (e: Exception) {
            DebugLogger.e("VaultRepo", "Failed to save catalog snapshot", e)
        }
    }

    private fun loadCatalogJsonBackup(): List<EncryptedMedia> {
        try {
            val text = readEncryptedMetadataFile("catalog.enc", "catalog.json", "obscura:catalog-snapshot:v2")
                ?: return emptyList()
            return EncryptedMedia.parseCatalogSnapshotJson(text)
        } catch (e: Exception) {
            DebugLogger.e("VaultRepo", "Failed to load catalog snapshot", e)
            return emptyList()
        }
    }

    private fun saveAlbumsJsonBackup(customAlbums: List<Album>) {
        try {
            val array = JSONArray()
            for (alb in customAlbums) {
                array.put(
                    JSONObject().apply {
                        put("id", alb.id)
                        put("name", alb.name)
                        put("createdAt", alb.createdAt)
                        if (alb.coverMediaId != null) put("coverMediaId", alb.coverMediaId)
                    }
                )
            }
            writeEncryptedMetadataFile("albums.enc", "obscura:albums-snapshot:v2", array.toString())
            File(activeVaultDir, "albums.json").let { if (it.exists()) it.delete() }
        } catch (e: Exception) {
            DebugLogger.e("VaultRepo", "Failed to save albums snapshot", e)
        }
    }

    private fun loadAlbumsJsonBackup(isDecoy: Boolean): List<Album> {
        try {
            val text = readEncryptedMetadataFile("albums.enc", "albums.json", "obscura:albums-snapshot:v2")
                ?: return emptyList()
            val array = JSONArray(text)
            val list = mutableListOf<Album>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                list.add(
                    Album(
                        id = obj.getString("id"),
                        name = obj.getString("name"),
                        createdAt = obj.optLong("createdAt", obj.optLong("createdDate", System.currentTimeMillis())),
                        coverMediaId = if (obj.has("coverMediaId")) obj.getString("coverMediaId") else null,
                        isSystem = false,
                        isDecoy = isDecoy
                    )
                )
            }
            return list
        } catch (_: Exception) {
            return emptyList()
        }
    }

    private fun getDefaultAlbums(isDecoy: Boolean): List<Album> {
        return listOf(
            Album(id = EncryptedMedia.DEFAULT_ALBUM_ID, name = "All Media", isSystem = true, isDecoy = isDecoy),
            Album(id = EncryptedMedia.FAVORITES_ALBUM_ID, name = "Favorites", isSystem = true, isDecoy = isDecoy),
            Album(id = EncryptedMedia.TRASH_ALBUM_ID, name = "Recently Deleted", isSystem = true, isDecoy = isDecoy)
        )
    }

    /**
     * Generates a fresh random 256-bit per-file key and wraps it under the VMK blob-wrap key (S-03),
     * or unwraps the persisted per-file key from the catalog (with legacy HKDF fallback for pre-v2.1 items).
     */
    private fun acquireFileKey(mediaId: String, allowGenerateIfMissing: Boolean): ByteArray? {
        val material = VaultSessionManager.keyMaterial
        if (material != null && material.isAlive) {
            val wrappedBytes = mediaWrappedKeys[mediaId]
            if (wrappedBytes != null) {
                return try {
                    material.withBlobWrapKey { wrapKey ->
                        KeyHierarchy.unwrapFileKey(
                            wrapKey,
                            KeyHierarchy.WrappedFileKey.fromByteArray(wrappedBytes),
                            mediaId
                        )
                    }
                } catch (e: Exception) {
                    DebugLogger.e("VaultRepo", "Failed unwrapping per-file key for mediaId=$mediaId", e)
                    null
                }
            }

            if (allowGenerateIfMissing) {
                val freshKey = KeyHierarchy.generateFileKey()
                val wrapped = material.withBlobWrapKey { wrapKey ->
                    KeyHierarchy.wrapFileKey(wrapKey, freshKey, mediaId)
                }
                mediaWrappedKeys[mediaId] = wrapped.toByteArray()
                return freshKey
            }

            // Legacy migration fallback for items stored before per-file random key wrapping
            return material.withBlobWrapKey { wrapKey ->
                KeyHierarchy.deriveFileKey(wrapKey, mediaId)
            }
        }

        return if (allowGenerateIfMissing) {
            KeyHierarchy.generateFileKey().also { perFileKeys[mediaId] = it }
        } else {
            perFileKeys[mediaId]
        }
    }

    private fun releaseTemporaryKey(fileKey: ByteArray) {
        val material = VaultSessionManager.keyMaterial
        if (material != null && material.isAlive) {
            java.util.Arrays.fill(fileKey, 0.toByte())
        }
    }

    /**
     * Imports an image using StreamingContainerV2 segmented AEAD into the active vault's BlobStore.
     */
    suspend fun importImage(
        inputStream: InputStream,
        originalMimeType: String = "image/jpeg",
        albumId: String = EncryptedMedia.DEFAULT_ALBUM_ID
    ): EncryptedMedia? = withContext(Dispatchers.IO) {
        val isDecoy = VaultSession.isDecoyMode.value
        val mediaId = UUID.randomUUID().toString()
        val blobId = UUID.randomUUID().toString().replace("-", "")

        val headerBuf = ByteArray(EXIF_PEEK_BYTES)
        val headerLen = readAtMost(inputStream, headerBuf)
        if (headerLen <= 0) {
            DebugLogger.w("VaultRepo", "rawImageBytes is 0 bytes! Cannot import empty stream.")
            return@withContext null
        }

        val orientation = ImageOrientationUtil.readExifOrientation(headerBuf, headerLen)
        val needsNormalization = ImageOrientationUtil.needsJpegOrientationNormalization(orientation, originalMimeType)
        val fileKey = acquireFileKey(mediaId, allowGenerateIfMissing = true)!!

        val width: Int
        val height: Int
        val writtenSize: Long
        val thumbBitmap: Bitmap?

        try {
            if (needsNormalization) {
                // Stage encrypted bytes first in O(1) RAM, then decode boundedly & stream normalized JPEG (A6).
                val tempBlobId = UUID.randomUUID().toString().replace("-", "")
                val tempFileKey = KeyHierarchy.generateFileKey()
                val combinedStream = SequenceInputStream(ByteArrayInputStream(headerBuf, 0, headerLen), inputStream)
                var normalizedBmp: Bitmap? = null
                try {
                    val tempSize = blobStore.writeBlobWithByteCount(
                        blobId = tempBlobId,
                        sourceStream = combinedStream,
                        fileKey = tempFileKey,
                        mediaId = tempBlobId
                    ).second
                    normalizedBmp = decodeOrientedBitmapWithOomFallback(
                        blobId = tempBlobId,
                        fileKey = tempFileKey,
                        mediaId = tempBlobId,
                        sizeBytes = tempSize
                    ) ?: throw IllegalStateException("Failed decoding normalized JPEG")
                    width = normalizedBmp.width
                    height = normalizedBmp.height
                    writtenSize = blobStore.writeEncryptedStreamBlob(
                        blobId = blobId,
                        fileKey = fileKey,
                        mediaId = mediaId
                    ) { encOut ->
                        normalizedBmp.compress(Bitmap.CompressFormat.JPEG, 95, encOut)
                    }.second
                    thumbBitmap = createBoundedThumbnail(normalizedBmp, 360)
                } finally {
                    normalizedBmp?.recycle()
                    blobStore.cryptoErase(tempBlobId, tempFileKey)
                }
            } else {
                // Stream upright/non-JPEG files directly into AEAD BlobStore in O(1) RAM (S-06).
                val combinedStream = SequenceInputStream(ByteArrayInputStream(headerBuf, 0, headerLen), inputStream)
                writtenSize = blobStore.writeBlobWithByteCount(
                    blobId = blobId,
                    sourceStream = combinedStream,
                    fileKey = fileKey,
                    mediaId = mediaId
                ).second
                val (w, h, thumb) = decodeDownsampledFromBlob(
                    blobId = blobId,
                    fileKey = fileKey,
                    mediaId = mediaId,
                    sizeBytes = writtenSize,
                    maxDimension = 360
                )
                width = w
                height = h
                thumbBitmap = thumb
            }
        } catch (t: Throwable) {
            mediaWrappedKeys.remove(mediaId)
            blobStore.cryptoErase(blobId, null)
            thumbnailCache.remove(mediaId)
            DebugLogger.e("VaultRepo", "Error importing image for mediaId=$mediaId", t)
            throw t
        } finally {
            SecureMemory.wipe(headerBuf)
            releaseTemporaryKey(fileKey)
        }

        val finalThumb = thumbBitmap ?: createFallbackThumbnailBitmap()
        thumbnailCache.put(mediaId, finalThumb)

        val now = System.currentTimeMillis()
        val wrappedBase64 = mediaWrappedKeys[mediaId]?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
        val offlineTags = MediaTagExtractor.extractOfflineTags(
            bitmap = thumbBitmap,
            width = width,
            height = height,
            isVideo = false,
            durationMs = 0L
        )
        val item = EncryptedMedia(
            id = mediaId,
            blobFileName = blobId,
            dateAdded = now,
            originalDate = now,
            width = width,
            height = height,
            sizeBytes = writtenSize,
            mimeType = originalMimeType,
            albumId = albumId,
            isDecoy = isDecoy,
            durationMs = 0L,
            tags = offlineTags,
            wrappedFileKeyBase64 = wrappedBase64
        )

        persistImportedMedia(item, finalThumb)
        item
    }

    /**
     * Imports a video stream from a SAF/PhotoPicker [uri] using O(1) streaming encryption.
     * Never loads the full video into RAM or writes temporary plaintext video copies.
     */
    suspend fun importVideoFromUri(
        uri: Uri,
        inputStream: InputStream,
        originalMimeType: String = "video/mp4",
        albumId: String = EncryptedMedia.DEFAULT_ALBUM_ID
    ): EncryptedMedia? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        var width = 0
        var height = 0
        var durationMs = 0L
        var frameBmp: Bitmap? = null

        try {
            retriever.setDataSource(context, uri)
            width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            frameBmp = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (e: Exception) {
            DebugLogger.w("VaultRepo", "MediaMetadataRetriever failed on video uri: ${e.message}")
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {}
        }

        importVideoStreamInternal(
            inputStream = inputStream,
            mimeType = originalMimeType,
            width = width,
            height = height,
            durationMs = durationMs,
            rawThumb = frameBmp,
            albumId = albumId
        )
    }

    /**
     * Imports a freshly captured video from a private camera temporary file,
     * encrypts it with constant memory, and securely deletes the temporary file.
     */
    suspend fun importCapturedVideoFile(
        tempVideoFile: File,
        mimeType: String = "video/mp4",
        albumId: String = EncryptedMedia.DEFAULT_ALBUM_ID
    ): EncryptedMedia? = withContext(Dispatchers.IO) {
        if (!tempVideoFile.exists() || tempVideoFile.length() == 0L) return@withContext null

        val retriever = MediaMetadataRetriever()
        var width = 0
        var height = 0
        var durationMs = 0L
        var frameBmp: Bitmap? = null

        try {
            retriever.setDataSource(tempVideoFile.absolutePath)
            width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            frameBmp = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (e: Exception) {
            DebugLogger.w("VaultRepo", "Retriever failed on captured video file: ${e.message}")
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {}
        }

        try {
            FileInputStream(tempVideoFile).use { stream ->
                importVideoStreamInternal(
                    inputStream = stream,
                    mimeType = mimeType,
                    width = width,
                    height = height,
                    durationMs = durationMs,
                    rawThumb = frameBmp,
                    albumId = albumId
                )
            }
        } finally {
            if (tempVideoFile.exists()) {
                tempVideoFile.delete()
            }
        }
    }

    private fun importVideoStreamInternal(
        inputStream: InputStream,
        mimeType: String,
        width: Int,
        height: Int,
        durationMs: Long,
        rawThumb: Bitmap?,
        albumId: String
    ): EncryptedMedia? {
        val isDecoy = VaultSession.isDecoyMode.value
        val mediaId = UUID.randomUUID().toString()
        val blobId = UUID.randomUUID().toString().replace("-", "")

        val scaledThumb = if (rawThumb != null) {
            val scale = minOf(360f / maxOf(1, rawThumb.width), 360f / maxOf(1, rawThumb.height), 1f)
            val tw = maxOf(1, (rawThumb.width * scale).toInt())
            val th = maxOf(1, (rawThumb.height * scale).toInt())
            val scaled = Bitmap.createScaledBitmap(rawThumb, tw, th, true)
            if (scaled !== rawThumb) rawThumb.recycle()
            scaled
        } else {
            createFallbackThumbnailBitmap()
        }
        thumbnailCache.put(mediaId, scaledThumb)

        val fileKey = acquireFileKey(mediaId, allowGenerateIfMissing = true)!!
        val plaintextBytesWritten: Long = try {
            val (_, count) = blobStore.writeBlobWithByteCount(
                blobId = blobId,
                sourceStream = inputStream,
                fileKey = fileKey,
                mediaId = mediaId
            )
            count
        } finally {
            releaseTemporaryKey(fileKey)
        }

        if (plaintextBytesWritten == 0L) {
            blobStore.cryptoErase(blobId, null)
            thumbnailCache.remove(mediaId)
            return null
        }

        val now = System.currentTimeMillis()
        val wrappedBase64 = mediaWrappedKeys[mediaId]?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
        val offlineTags = MediaTagExtractor.extractOfflineTags(
            bitmap = scaledThumb,
            width = width,
            height = height,
            isVideo = true,
            durationMs = durationMs
        )
        val item = EncryptedMedia(
            id = mediaId,
            blobFileName = blobId,
            dateAdded = now,
            originalDate = now,
            width = width,
            height = height,
            sizeBytes = plaintextBytesWritten,
            mimeType = mimeType,
            albumId = albumId,
            isDecoy = isDecoy,
            durationMs = durationMs,
            tags = offlineTags,
            wrappedFileKeyBase64 = wrappedBase64
        )

        persistImportedMedia(item, scaledThumb)
        return item
    }

    private fun openCatalogWithPassphrase(
        vaultDir: File,
        passphrase: ByteArray?,
        logAction: String
    ): CatalogDatabase? {
        return try {
            synchronized(catalogLock) {
                when (val result = recoveryManager.openOrRecover(passphrase)) {
                    is CatalogRecoveryManager.OpenResult.Success -> {
                        catalogDb = result.database
                        DebugLogger.i("VaultRepo", "$logAction for ${vaultDir.name}")
                        result.database
                    }
                    is CatalogRecoveryManager.OpenResult.RecoveryRequired -> {
                        _recoveryRequired.value = result.errorMessage
                        DebugLogger.e("VaultRepo", "Catalog database recovery required: ${result.errorMessage}")
                        null
                    }
                }
            }
        } finally {
            passphrase?.let { SecureMemory.wipe(it) }
        }
    }

    private fun ensureCatalogOpen(): CatalogDatabase? {
        catalogDb?.let { return it }
        if (!VaultSessionManager.isUnlocked.value || _recoveryRequired.value != null) {
            return null
        }
        val material = VaultSessionManager.keyMaterial ?: return null
        if (!material.isAlive) return null
        synchronized(catalogLock) {
            catalogDb?.let { return it }
            if (!VaultSessionManager.isUnlocked.value || _recoveryRequired.value != null || !material.isAlive) {
                return null
            }
            val vaultDir = containerManager.getVaultDir(isPrimary = !VaultSessionManager.isDecoyMode.value)
            activeVaultDir = vaultDir
            recoveryManager = CatalogRecoveryManager(
                dbDir = File(vaultDir, VaultContainerManager.DB_DIR_NAME),
                snapshotsDir = File(vaultDir, "snapshots")
            )
            val passphrase = material.withSqlCipherPassphrase { it.clone() }
            return openCatalogWithPassphrase(vaultDir, passphrase, "Reopened catalog database on demand")
        }
    }

    private fun persistImportedMedia(item: EncryptedMedia, thumbBitmap: Bitmap) {
        val db = ensureCatalogOpen() ?: run {
            mediaWrappedKeys.remove(item.id)
            blobStore.cryptoErase(item.blobFileName, null)
            throw IllegalStateException("Catalog database unavailable; rolled back blob to prevent orphan")
        }
        val wrappedBytes = mediaWrappedKeys[item.id] ?: item.wrappedFileKeyBase64?.let {
            try { Base64.decode(it, Base64.NO_WRAP) } catch (_: Exception) { null }
        }
        val thumbBaos = ByteArrayOutputStream()
        thumbBitmap.compress(Bitmap.CompressFormat.JPEG, 82, thumbBaos)
        val thumbBytes = thumbBaos.toByteArray()
        try {
            db.insertMediaTransaction {
                db.insertMedia(
                    MediaRecord(
                        id = item.id,
                        blobId = item.blobFileName,
                        type = if (item.isVideo) "VIDEO" else "IMAGE",
                        mime = item.mimeType,
                        width = item.width,
                        height = item.height,
                        durationMs = item.durationMs,
                        takenAt = item.originalDate,
                        addedAt = item.dateAdded,
                        sizeBytes = item.sizeBytes,
                        isFavorite = item.isFavorite,
                        deletedAt = item.deletedAt,
                        tags = EncryptedMedia.serializeTags(item.tags),
                        notes = item.notes,
                        wrappedFileKey = wrappedBytes
                    )
                )

                if (item.albumId != EncryptedMedia.DEFAULT_ALBUM_ID && item.albumId != EncryptedMedia.TRASH_ALBUM_ID) {
                    db.addMediaToAlbum(item.albumId, item.id, item.dateAdded)
                }

                db.insertThumbnail(
                    ThumbnailRecord(item.id, thumbBytes, "image/jpeg")
                )
            }
        } catch (e: Exception) {
            mediaWrappedKeys.remove(item.id)
            blobStore.cryptoErase(item.blobFileName, null)
            thumbnailCache.remove(item.id)
            DebugLogger.e("VaultRepo", "Rolled back blob after atomic catalog failure for ${item.id}", e)
            throw e
        }

        _mediaList.value = listOf(item) + _mediaList.value
        persistJsonSnapshots()
        refreshAlbumCounts()
    }

    private fun createFallbackThumbnailBitmap(): Bitmap {
        return Bitmap.createBitmap(360, 360, Bitmap.Config.ARGB_8888).apply {
            val canvas = android.graphics.Canvas(this)
            val paint = android.graphics.Paint().apply {
                color = android.graphics.Color.parseColor("#141716")
            }
            canvas.drawRect(0f, 0f, 360f, 360f, paint)
        }
    }

    /**
     * Retrieves or decrypts a thumbnail Bitmap for the given media item.
     */
    suspend fun getThumbnail(media: EncryptedMedia): Bitmap? = withContext(Dispatchers.IO) {
        thumbnailCache.get(media.id)?.let { return@withContext it }

        try {
            val record = catalogDb?.getThumbnail(media.id)
            if (record != null && record.thumbnailBytes.isNotEmpty()) {
                val bmp = BitmapFactory.decodeByteArray(record.thumbnailBytes, 0, record.thumbnailBytes.size)
                if (bmp != null) {
                    thumbnailCache.put(media.id, bmp)
                    return@withContext bmp
                }
            }
        } catch (_: Exception) {}

        if (media.isVideo) {
            // Avoid reading giant videos just for missing DB thumbnails; return darkroom fallback
            return@withContext createFallbackThumbnailBitmap()
        }

        val fileKey = acquireFileKey(media.id, allowGenerateIfMissing = false) ?: return@withContext null
        val blobFile = blobStore.resolveBlobFile(media.blobFileName)
        if (!blobFile.exists()) {
            releaseTemporaryKey(fileKey)
            return@withContext null
        }

        try {
            val (_, _, bitmap) = decodeDownsampledFromBlob(
                blobId = media.blobFileName,
                fileKey = fileKey,
                mediaId = media.id,
                sizeBytes = media.sizeBytes,
                maxDimension = 360
            )
            if (bitmap != null) {
                thumbnailCache.put(media.id, bitmap)
                try {
                    val baos = ByteArrayOutputStream()
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 82, baos)
                    catalogDb?.insertThumbnail(ThumbnailRecord(media.id, baos.toByteArray(), "image/jpeg"))
                } catch (_: Exception) {}
            }
            bitmap
        } catch (e: Exception) {
            DebugLogger.e("VaultRepo", "Failed to decode thumbnail for media ${media.id}", e)
            null
        } finally {
            releaseTemporaryKey(fileKey)
        }
    }

    /**
     * Creates a random-access [EncryptedMediaDataSource] for encrypted streaming video playback.
     */
    suspend fun createEncryptedMediaDataSource(media: EncryptedMedia): EncryptedMediaDataSource? =
        withContext(Dispatchers.IO) {
            val fileKey = acquireFileKey(media.id, allowGenerateIfMissing = false) ?: return@withContext null
            val blobFile = blobStore.resolveBlobFile(media.blobFileName)
            if (!blobFile.exists()) {
                releaseTemporaryKey(fileKey)
                return@withContext null
            }
            try {
                EncryptedMediaDataSource(
                    blobFile = blobFile,
                    fileKey = fileKey,
                    mediaId = media.id,
                    exactSizeBytes = media.sizeBytes
                )
            } catch (e: Exception) {
                DebugLogger.e("VaultRepo", "Failed to open EncryptedMediaDataSource for ${media.id}", e)
                null
            } finally {
                releaseTemporaryKey(fileKey)
            }
        }

    /**
     * Exports a decrypted copy to a user-selected SAF Uri using bounded O(1) streaming RAM,
     * stripping EXIF/XMP/IPTC/Comment segments by default (A6).
     */
    suspend fun exportMedia(
        media: EncryptedMedia,
        destinationUri: Uri,
        stripExif: Boolean = true
    ): Boolean = withContext(Dispatchers.IO) {
        val fileKey = acquireFileKey(media.id, allowGenerateIfMissing = false) ?: return@withContext false
        val blobFile = blobStore.resolveBlobFile(media.blobFileName)
        if (!blobFile.exists()) {
            releaseTemporaryKey(fileKey)
            return@withContext false
        }
        try {
            val outStream = context.contentResolver.openOutputStream(destinationUri) ?: return@withContext false
            outStream.use { dest ->
                openBoundedDecryptStream(media.blobFileName, fileKey, media.id, media.sizeBytes).use { decIn ->
                    if (media.isVideo || !stripExif) {
                        val buffer = ByteArray(32768)
                        var n: Int
                        while (decIn.read(buffer).also { n = it } != -1) {
                            dest.write(buffer, 0, n)
                        }
                    } else {
                        ExifStripper.stripMetadataStream(decIn, dest, media.mimeType)
                    }
                    dest.flush()
                }
            }
            true
        } catch (e: Exception) {
            DebugLogger.e("VaultRepo", "Streaming export failed", e)
            false
        } finally {
            releaseTemporaryKey(fileKey)
        }
    }

    /**
     * Soft-deletes media by moving it to Recently Deleted with a 30-day tombstone retention.
     */
    suspend fun softDeleteMedia(media: EncryptedMedia) = withContext(Dispatchers.IO) {
        val deletedAt = System.currentTimeMillis()
        try {
            catalogDb?.markDeleted(media.id, deletedAt)
        } catch (e: Exception) {
            DebugLogger.e("VaultRepo", "Failed to mark deleted in catalogDb", e)
        }

        val updated = media.copy(deletedAt = deletedAt, albumId = EncryptedMedia.TRASH_ALBUM_ID)
        _mediaList.value = _mediaList.value.filter { it.id != media.id }
        _recentlyDeletedList.value = listOf(updated) + _recentlyDeletedList.value.filter { it.id != media.id }
        persistJsonSnapshots()
        refreshAlbumCounts()
    }

    /**
     * Restores media from Recently Deleted back to the active vault.
     */
    suspend fun restoreMedia(media: EncryptedMedia) = withContext(Dispatchers.IO) {
        try {
            catalogDb?.restoreMedia(media.id)
        } catch (e: Exception) {
            DebugLogger.e("VaultRepo", "Failed to restore media in catalogDb", e)
        }

        val restored = media.copy(deletedAt = null, albumId = EncryptedMedia.DEFAULT_ALBUM_ID)
        _recentlyDeletedList.value = _recentlyDeletedList.value.filter { it.id != media.id }
        _mediaList.value = listOf(restored) + _mediaList.value.filter { it.id != media.id }
        persistJsonSnapshots()
        refreshAlbumCounts()
    }

    /**
     * Crypto-erases media blob and permanently destroys the wrapped per-file encryption key record (S-03).
     */
    suspend fun permanentlyDeleteMedia(media: EncryptedMedia) = withContext(Dispatchers.IO) {
        val key = perFileKeys.remove(media.id)
        mediaWrappedKeys.remove(media.id)
        blobStore.cryptoErase(media.blobFileName, key)

        try {
            catalogDb?.permanentlyDeleteMedia(media.id)
            catalogDb?.flushAndPurgeDeletedPages()
        } catch (e: Exception) {
            DebugLogger.e("VaultRepo", "Failed to delete media from catalogDb", e)
        }

        thumbnailCache.remove(media.id)
        _mediaList.value = _mediaList.value.filter { it.id != media.id }
        _recentlyDeletedList.value = _recentlyDeletedList.value.filter { it.id != media.id }
        persistJsonSnapshots()
        refreshAlbumCounts()
    }

    suspend fun deleteMedia(media: EncryptedMedia) = withContext(Dispatchers.IO) {
        if (media.deletedAt != null || media.albumId == EncryptedMedia.TRASH_ALBUM_ID) {
            permanentlyDeleteMedia(media)
        } else {
            softDeleteMedia(media)
        }
    }

    suspend fun emptyTrash() = withContext(Dispatchers.IO) {
        val toErase = _recentlyDeletedList.value
        for (item in toErase) {
            val key = perFileKeys.remove(item.id)
            mediaWrappedKeys.remove(item.id)
            blobStore.cryptoErase(item.blobFileName, key)
            try {
                catalogDb?.permanentlyDeleteMedia(item.id)
            } catch (_: Exception) {}
            thumbnailCache.remove(item.id)
        }
        try {
            catalogDb?.flushAndPurgeDeletedPages()
        } catch (_: Exception) {}
        _recentlyDeletedList.value = emptyList()
        persistJsonSnapshots()
        refreshAlbumCounts()
    }

    suspend fun toggleFavorite(mediaId: String) = withContext(Dispatchers.IO) {
        val target = _mediaList.value.find { it.id == mediaId }
        val newFav = if (target != null) !target.isFavorite else false
        try {
            catalogDb?.setFavorite(mediaId, newFav)
        } catch (_: Exception) {}

        _mediaList.value = _mediaList.value.map {
            if (it.id == mediaId) it.copy(isFavorite = newFav) else it
        }
        persistJsonSnapshots()
        refreshAlbumCounts()
    }

    suspend fun createAlbum(name: String): Album = withContext(Dispatchers.IO) {
        val isDecoy = VaultSession.isDecoyMode.value
        val now = System.currentTimeMillis()
        val album = Album(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            createdAt = now,
            isSystem = false,
            isDecoy = isDecoy
        )
        try {
            catalogDb?.insertAlbum(AlbumRecord(album.id, album.name, album.createdAt, null))
        } catch (_: Exception) {}

        _albums.value = _albums.value + album
        persistJsonSnapshots()
        refreshAlbumCounts()
        album
    }

    suspend fun deleteAlbum(albumId: String) = withContext(Dispatchers.IO) {
        try {
            catalogDb?.deleteAlbum(albumId)
        } catch (_: Exception) {}

        _albums.value = _albums.value.filter { it.id != albumId }
        _mediaList.value = _mediaList.value.map {
            if (it.albumId == albumId) it.copy(albumId = EncryptedMedia.DEFAULT_ALBUM_ID) else it
        }
        persistJsonSnapshots()
        refreshAlbumCounts()
    }

    suspend fun moveMediaToAlbum(mediaId: String, newAlbumId: String) = withContext(Dispatchers.IO) {
        try {
            if (newAlbumId == EncryptedMedia.DEFAULT_ALBUM_ID) {
                catalogDb?.removeMediaFromAlbum(mediaId)
            } else {
                catalogDb?.addMediaToAlbum(newAlbumId, mediaId)
            }
        } catch (_: Exception) {}

        _mediaList.value = _mediaList.value.map {
            if (it.id == mediaId) it.copy(albumId = newAlbumId) else it
        }
        persistJsonSnapshots()
        refreshAlbumCounts()
    }

    suspend fun removeMediaFromAlbum(mediaId: String) {
        moveMediaToAlbum(mediaId, EncryptedMedia.DEFAULT_ALBUM_ID)
    }

    suspend fun renameAlbum(albumId: String, newName: String) = withContext(Dispatchers.IO) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return@withContext
        try {
            catalogDb?.renameAlbum(albumId, trimmed)
        } catch (_: Exception) {}
        _albums.value = _albums.value.map {
            if (it.id == albumId) it.copy(name = trimmed) else it
        }
        persistJsonSnapshots()
        refreshAlbumCounts()
    }

    suspend fun setAlbumCover(albumId: String, coverMediaId: String?) = withContext(Dispatchers.IO) {
        try {
            catalogDb?.setAlbumCover(albumId, coverMediaId)
        } catch (_: Exception) {}
        _albums.value = _albums.value.map {
            if (it.id == albumId) it.copy(coverMediaId = coverMediaId) else it
        }
        persistJsonSnapshots()
        refreshAlbumCounts()
    }

    suspend fun updateMediaAnnotation(
        mediaId: String,
        notes: String,
        tags: List<String>
    ) = withContext(Dispatchers.IO) {
        val cleanNotes = notes.trim()
        val cleanTags = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val serializedTags = EncryptedMedia.serializeTags(cleanTags)
        try {
            catalogDb?.updateMediaNotesAndTags(mediaId, cleanNotes, serializedTags)
        } catch (_: Exception) {}

        _mediaList.value = _mediaList.value.map {
            if (it.id == mediaId) it.copy(notes = cleanNotes, tags = cleanTags) else it
        }
        persistJsonSnapshots()
    }

    /**
     * Applies [editState] by streaming source decoding (with automatic OOM sample fallback)
     * and writing edited JPEG bytes directly into [StreamingContainerV2] without full-image RAM buffers (A6).
     */
    suspend fun applyEditsStreaming(
        original: EncryptedMedia,
        editState: ImageEditState,
        replaceOriginal: Boolean
    ): EncryptedMedia? = withContext(Dispatchers.IO) {
        val isDecoy = VaultSession.isDecoyMode.value
        val origFileKey = acquireFileKey(original.id, allowGenerateIfMissing = false) ?: return@withContext null
        val sourceBitmap = try {
            decodeOrientedBitmapWithOomFallback(
                blobId = original.blobFileName,
                fileKey = origFileKey,
                mediaId = original.id,
                sizeBytes = original.sizeBytes
            )
        } finally {
            releaseTemporaryKey(origFileKey)
        } ?: return@withContext null

        val targetId = if (replaceOriginal) original.id else UUID.randomUUID().toString()
        val newBlobId = UUID.randomUUID().toString().replace("-", "")
        if (replaceOriginal) {
            // Rotate to a fresh random per-file key when replacing blob so superseded blob cannot decrypt (S-03)
            mediaWrappedKeys.remove(targetId)
            perFileKeys.remove(targetId)?.let { SecureMemory.wipe(it) }
        }
        val fileKey = acquireFileKey(targetId, allowGenerateIfMissing = true) ?: run {
            sourceBitmap.recycle()
            return@withContext null
        }
        val wrappedBytes = mediaWrappedKeys[targetId]
        val wrappedBase64 = wrappedBytes?.let { Base64.encodeToString(it, Base64.NO_WRAP) }

        var renderResult: Triple<Int, Int, Bitmap>? = null
        val writtenSize: Long = try {
            blobStore.writeEncryptedStreamBlob(
                blobId = newBlobId,
                fileKey = fileKey,
                mediaId = targetId
            ) { encOut ->
                renderResult = ImageEditEngine.renderEditedToStream(
                    original = sourceBitmap,
                    state = editState,
                    outputStream = encOut
                )
                if (renderResult == null) {
                    throw IllegalStateException("Edited bitmap rendering failed")
                }
            }.second
        } catch (t: Throwable) {
            blobStore.cryptoErase(newBlobId, null)
            DebugLogger.e("VaultRepo", "Streaming edit render failed for ${original.id}", t)
            return@withContext null
        } finally {
            releaseTemporaryKey(fileKey)
        }

        val (width, height, thumbBitmap) = renderResult ?: return@withContext null
        thumbnailCache.put(targetId, thumbBitmap)

        if (replaceOriginal) {
            val updated = original.copy(
                blobFileName = newBlobId,
                width = width,
                height = height,
                sizeBytes = writtenSize,
                mimeType = "image/jpeg",
                wrappedFileKeyBase64 = wrappedBase64
            )
            try {
                catalogDb?.insertMedia(
                    MediaRecord(
                        id = updated.id,
                        blobId = updated.blobFileName,
                        type = "IMAGE",
                        mime = updated.mimeType,
                        width = updated.width,
                        height = updated.height,
                        durationMs = 0L,
                        takenAt = updated.originalDate,
                        addedAt = updated.dateAdded,
                        sizeBytes = updated.sizeBytes,
                        isFavorite = updated.isFavorite,
                        deletedAt = null,
                        tags = EncryptedMedia.serializeTags(updated.tags),
                        notes = updated.notes,
                        wrappedFileKey = wrappedBytes
                    )
                )
                val thumbBaos = ByteArrayOutputStream()
                thumbBitmap.compress(Bitmap.CompressFormat.JPEG, 82, thumbBaos)
                catalogDb?.insertThumbnail(ThumbnailRecord(updated.id, thumbBaos.toByteArray(), "image/jpeg"))
            } catch (e: Exception) {
                DebugLogger.e("VaultRepo", "Failed updating replaced edited media", e)
            }
            // Securely erase the superseded encrypted blob after catalog metadata points to newBlobId
            blobStore.cryptoErase(original.blobFileName, null)
            _mediaList.value = _mediaList.value.map { if (it.id == original.id) updated else it }
            persistJsonSnapshots()
            refreshAlbumCounts()
            return@withContext updated
        } else {
            val now = System.currentTimeMillis()
            val copyItem = EncryptedMedia(
                id = targetId,
                blobFileName = newBlobId,
                dateAdded = now,
                originalDate = now,
                width = width,
                height = height,
                sizeBytes = writtenSize,
                mimeType = "image/jpeg",
                albumId = if (original.albumId == EncryptedMedia.TRASH_ALBUM_ID) {
                    EncryptedMedia.DEFAULT_ALBUM_ID
                } else {
                    original.albumId
                },
                isFavorite = false,
                isDecoy = isDecoy,
                durationMs = 0L,
                tags = original.tags,
                notes = original.notes,
                wrappedFileKeyBase64 = wrappedBase64
            )
            persistImportedMedia(copyItem, thumbBitmap)
            return@withContext copyItem
        }
    }

    // --- Encrypted Backup & Restore (Phase 4) ---

    suspend fun exportEncryptedBackupToUri(
        destinationUri: Uri,
        recoveryKeyFormatted: String
    ): Result<Int> = withContext(Dispatchers.IO) {
        val material = VaultSessionManager.keyMaterial
            ?: return@withContext Result.failure(IllegalStateException("Vault is locked"))
        val vmk = material.withVmk { it.clone() }
        try {
            catalogDb?.checkpointWal()
            val out = context.contentResolver.openOutputStream(destinationUri)
                ?: return@withContext Result.failure(IllegalStateException("Cannot write backup destination"))
            val count = out.use { stream ->
                VaultBackupManager.exportEncryptedBackup(activeVaultDir, vmk, recoveryKeyFormatted, stream)
            }
            Result.success(count)
        } catch (t: Throwable) {
            DebugLogger.e("VaultRepo", "Backup export failed", t)
            Result.failure(t)
        } finally {
            SecureMemory.wipe(vmk)
        }
    }

    // --- Encrypted Intruder Log Access (Primary Vault Only) ---

    suspend fun loadIntruderEvents(): List<IntruderLogManager.IntruderEvent> = withContext(Dispatchers.IO) {
        if (VaultSession.isDecoyMode.value) return@withContext emptyList()
        val material = VaultSessionManager.keyMaterial ?: return@withContext emptyList()
        val key = material.withIntruderLogKey { it.clone() }
        try {
            IntruderLogManager.loadIntruderEvents(intruderSealDir, intruderEventsDir, key)
        } catch (e: Exception) {
            DebugLogger.e("VaultRepo", "Failed to load intruder events", e)
            emptyList()
        } finally {
            SecureMemory.wipe(key)
        }
    }

    suspend fun deleteIntruderEvent(eventId: String) = withContext(Dispatchers.IO) {
        if (!VaultSession.isDecoyMode.value) {
            IntruderLogManager.deleteEvent(intruderEventsDir, eventId)
        }
    }

    suspend fun clearAllIntruderEvents() = withContext(Dispatchers.IO) {
        if (!VaultSession.isDecoyMode.value) {
            IntruderLogManager.clearAllEvents(intruderEventsDir)
        }
    }

    private fun refreshAlbumCounts() {
        val allCount = _mediaList.value.size
        val favCount = _mediaList.value.count { it.isFavorite }
        val trashCount = _recentlyDeletedList.value.size
        val countsByAlbum = _mediaList.value.groupingBy { it.albumId }.eachCount()

        _albums.value = _albums.value.map { album ->
            val count = when (album.id) {
                EncryptedMedia.DEFAULT_ALBUM_ID -> allCount
                EncryptedMedia.FAVORITES_ALBUM_ID -> favCount
                EncryptedMedia.TRASH_ALBUM_ID -> trashCount
                else -> countsByAlbum[album.id] ?: 0
            }
            album.copy(itemCount = count)
        }
    }

    /**
     * Populates the decoy workspace with realistic non-sensitive encrypted placeholder notes/cards
     * so inspecting a decoy session does not reveal an abnormally empty container.
     * Strictly gated on active decoy mode; never executes in primary mode.
     */
    suspend fun seedNeutralDecoySamples(): Int = withContext(Dispatchers.IO) {
        if (!VaultSession.isDecoyMode.value) return@withContext 0
        val notesAlbum = createAlbum("Receipts & Notes")
        val samples = listOf(
            "Hardware Store\nItems: Wall Anchors, Tape\nTotal: $18.40" to listOf("receipt", "errands"),
            "Parking Garage\nLevel P2 · Bay 14\nExit near North Lift" to listOf("parking", "note")
        )
        var added = 0
        for ((caption, tags) in samples) {
            val bmp = Bitmap.createBitmap(720, 960, Bitmap.Config.ARGB_8888).apply {
                val canvas = android.graphics.Canvas(this)
                canvas.drawColor(android.graphics.Color.parseColor("#1D2220"))
                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.parseColor("#E0E3E1")
                    textSize = 34f
                }
                var y = 180f
                caption.lines().forEach { line ->
                    canvas.drawText(line, 64f, y, paint)
                    y += 58f
                }
            }
            val baos = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 88, baos)
            bmp.recycle()
            val bytes = baos.toByteArray()
            val item = ByteArrayInputStream(bytes).use { ins ->
                importImage(ins, "image/jpeg", notesAlbum.id)
            }
            SecureMemory.wipe(bytes)
            if (item != null) {
                updateMediaAnnotation(item.id, caption.replace("\n", " · "), tags)
                added++
            }
        }
        added
    }

    fun sweepCameraTempDir() {
        try {
            val dir = File(context.noBackupFilesDir, "cam_tmp")
            if (dir.exists()) {
                dir.listFiles()?.forEach { f ->
                    if (f.isFile) {
                        f.delete()
                    }
                }
            }
        } catch (_: Exception) {}
    }

    /**
     * Decodes a memory-bounded display bitmap (up to [maxDimension]px on long side) using streaming
     * decryption for bounds probing and downsampled decode so large photos never OOM (S-06).
     */
    suspend fun decodeDisplayBitmap(media: EncryptedMedia, maxDimension: Int = 2048): Bitmap? =
        withContext(Dispatchers.IO) {
            val fileKey = acquireFileKey(media.id, allowGenerateIfMissing = false) ?: return@withContext null
            val blobFile = blobStore.resolveBlobFile(media.blobFileName)
            if (!blobFile.exists()) {
                releaseTemporaryKey(fileKey)
                return@withContext null
            }
            try {
                decodeDownsampledFromBlob(
                    blobId = media.blobFileName,
                    fileKey = fileKey,
                    mediaId = media.id,
                    sizeBytes = media.sizeBytes,
                    maxDimension = maxDimension
                ).third
            } catch (e: Exception) {
                DebugLogger.e("VaultRepo", "decodeDisplayBitmap failed for ${media.id}", e)
                null
            } finally {
                releaseTemporaryKey(fileKey)
            }
        }

    /**
     * Opens a [BitmapRegionDecoder] backed by a bounded streaming decryption pass when the image is
     * high-resolution and upright (allowing memory-safe deep-zoom tile decoding in the viewer).
     */
    @Suppress("DEPRECATION")
    suspend fun openRegionDecoder(media: EncryptedMedia): BitmapRegionDecoder? =
        withContext(Dispatchers.IO) {
            if (media.isVideo || maxOf(media.width, media.height) <= 2048) return@withContext null
            val fileKey = acquireFileKey(media.id, allowGenerateIfMissing = false) ?: return@withContext null
            val blobFile = blobStore.resolveBlobFile(media.blobFileName)
            if (!blobFile.exists()) {
                releaseTemporaryKey(fileKey)
                return@withContext null
            }
            try {
                val header = ByteArray(EXIF_PEEK_BYTES)
                val headerLen = openBoundedDecryptStream(media.blobFileName, fileKey, media.id, media.sizeBytes).use {
                    readAtMost(it, header)
                }
                val orientation = ImageOrientationUtil.readExifOrientation(header, headerLen)
                SecureMemory.wipe(header)
                if (orientation != ExifInterface.ORIENTATION_NORMAL &&
                    orientation != ExifInterface.ORIENTATION_UNDEFINED
                ) {
                    return@withContext null
                }
                openBoundedDecryptStream(media.blobFileName, fileKey, media.id, media.sizeBytes).use { stream ->
                    BitmapRegionDecoder.newInstance(stream, false)
                }
            } catch (e: Exception) {
                DebugLogger.w("VaultRepo", "BitmapRegionDecoder unavailable for ${media.id}: ${e.message}")
                null
            } finally {
                releaseTemporaryKey(fileKey)
            }
        }

    private fun openBoundedDecryptStream(
        blobId: String,
        fileKey: ByteArray,
        mediaId: String,
        sizeBytes: Long
    ): InputStream {
        val decIn = blobStore.openDecryptingStream(blobId, fileKey, mediaId)
        return if (sizeBytes > 0L) BoundedInputStream(decIn, sizeBytes) else decIn
    }

    private fun decodeDownsampledFromBlob(
        blobId: String,
        fileKey: ByteArray,
        mediaId: String,
        sizeBytes: Long,
        maxDimension: Int
    ): Triple<Int, Int, Bitmap?> {
        val header = ByteArray(EXIF_PEEK_BYTES)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }

        val orientation = openBoundedDecryptStream(blobId, fileKey, mediaId, sizeBytes).use { stream ->
            val headerLen = readAtMost(stream, header)
            val exifOrientation = ImageOrientationUtil.readExifOrientation(header, headerLen)
            SequenceInputStream(ByteArrayInputStream(header, 0, headerLen), stream).use { combined ->
                BitmapFactory.decodeStream(combined, null, bounds)
            }
            exifOrientation
        }
        SecureMemory.wipe(header)

        val rawW = bounds.outWidth.coerceAtLeast(0)
        val rawH = bounds.outHeight.coerceAtLeast(0)
        val swaps = ImageOrientationUtil.swapsDimensions(orientation)
        val finalW = if (swaps) rawH else rawW
        val finalH = if (swaps) rawW else rawH

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds, maxDimension, maxDimension)
        }
        val decoded = openBoundedDecryptStream(blobId, fileKey, mediaId, sizeBytes).use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        }
        val oriented = decoded?.let { ImageOrientationUtil.applyExifOrientation(it, orientation) }
        return Triple(finalW, finalH, oriented)
    }

    private fun decodeOrientedBitmapWithOomFallback(
        blobId: String,
        fileKey: ByteArray,
        mediaId: String,
        sizeBytes: Long
    ): Bitmap? {
        for (maxDim in intArrayOf(4096, 2048, 1024)) {
            try {
                val (_, _, bmp) = decodeDownsampledFromBlob(
                    blobId = blobId,
                    fileKey = fileKey,
                    mediaId = mediaId,
                    sizeBytes = sizeBytes,
                    maxDimension = maxDim
                )
                if (bmp != null) return bmp
            } catch (_: OutOfMemoryError) {
                System.gc()
            }
        }
        return null
    }

    private fun createBoundedThumbnail(source: Bitmap, maxEdge: Int): Bitmap {
        val longEdge = maxOf(source.width, source.height)
        if (longEdge <= maxEdge) {
            return source.copy(Bitmap.Config.ARGB_8888, false)
        }
        val scale = maxEdge.toFloat() / longEdge.toFloat()
        return Bitmap.createScaledBitmap(
            source,
            (source.width * scale).toInt().coerceAtLeast(1),
            (source.height * scale).toInt().coerceAtLeast(1),
            true
        )
    }

    private fun readAtMost(input: InputStream, dest: ByteArray): Int {
        var total = 0
        while (total < dest.size) {
            val n = input.read(dest, total, dest.size - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    private class BoundedInputStream(
        delegate: InputStream,
        private var remaining: Long
    ) : FilterInputStream(delegate) {
        override fun read(): Int {
            if (remaining <= 0L) return -1
            val b = super.read()
            if (b != -1) remaining--
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0L) return -1
            val allowed = minOf(remaining, len.toLong()).toInt()
            val n = super.read(b, off, allowed)
            if (n > 0) remaining -= n
            return n
        }
    }

    companion object {
        private const val EXIF_PEEK_BYTES = 65536
    }

    /**
     * Scans active encrypted media for byte-identical duplicate items using size pre-filtering
     * and O(1)-RAM SHA-256 streaming digests.
     */
    suspend fun findDuplicates(): List<DuplicateDetector.DuplicateGroup> =
        withContext(Dispatchers.IO) {
            val activeItems = _mediaList.value
            val tempKeys = mutableListOf<ByteArray>()
            try {
                DuplicateDetector.findDuplicates(activeItems) { media ->
                    val fileKey = acquireFileKey(media.id, allowGenerateIfMissing = false) ?: return@findDuplicates null
                    tempKeys.add(fileKey)
                    val blobFile = blobStore.resolveBlobFile(media.blobFileName)
                    if (!blobFile.exists()) return@findDuplicates null
                    openBoundedDecryptStream(media.blobFileName, fileKey, media.id, media.sizeBytes)
                }
            } finally {
                tempKeys.forEach { releaseTemporaryKey(it) }
            }
        }

    /**
     * Permanently crypto-erases redundant copies in each duplicate group while keeping the first original item.
     */
    suspend fun removeDuplicateCopies(groups: List<DuplicateDetector.DuplicateGroup>): Int {
        var deleted = 0
        for (group in groups) {
            for (copy in group.items.drop(1)) {
                permanentlyDeleteMedia(copy)
                deleted++
            }
        }
        return deleted
    }

    /**
     * Releases decoded thumbnail bitmaps under UI-hidden memory pressure without tearing down
     * the open catalog database or session key caches while the vault remains unlocked.
     */
    fun evictThumbnailCache() {
        thumbnailCache.evictAll()
    }

    fun purgeMemoryCache() {
        thumbnailCache.evictAll()
        for ((_, key) in perFileKeys) {
            SecureMemory.wipe(key)
        }
        perFileKeys.clear()
        mediaWrappedKeys.clear()
        _mediaList.value = emptyList()
        _recentlyDeletedList.value = emptyList()
        _albums.value = emptyList()
        synchronized(catalogLock) {
            try {
                catalogDb?.close()
            } catch (_: Exception) {}
            catalogDb = null
        }
    }

    private fun calculateInSampleSize(options: BitmapFactory.Options, reqWidth: Int, reqHeight: Int): Int {
        val (height: Int, width: Int) = options.run { outHeight to outWidth }
        var inSampleSize = 1
        if (height > reqHeight || width > reqWidth) {
            val halfHeight: Int = height / 2
            val halfWidth: Int = width / 2
            while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }
}
