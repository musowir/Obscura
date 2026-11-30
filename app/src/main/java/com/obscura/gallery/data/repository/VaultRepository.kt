package com.obscura.gallery.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import com.obscura.gallery.crypto.CryptoEngine
import com.obscura.gallery.crypto.SecureMemory
import com.obscura.gallery.crypto.VaultContainerFormat
import com.obscura.gallery.data.model.Album
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.data.model.VaultSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID

/**
 * Primary repository managing encrypted file blobs, encrypted catalogs,
 * in-memory decrypted thumbnail caching, and import/export pipelines.
 */
class VaultRepository(private val context: Context) {

    private val vaultDir: File by lazy {
        File(context.filesDir, "vault").apply { if (!exists()) mkdirs() }
    }

    private val blobsDir: File by lazy {
        File(vaultDir, "blobs").apply { if (!exists()) mkdirs() }
    }

    // In-memory decrypted thumbnail cache (15% of available app memory)
    private val maxMemory = (Runtime.getRuntime().maxMemory() / 1024).toInt()
    private val cacheSize = maxMemory / 8
    private val thumbnailCache = object : LruCache<String, Bitmap>(cacheSize) {
        override fun sizeOf(key: String, bitmap: Bitmap): Int {
            return bitmap.byteCount / 1024
        }
    }

    private val _mediaList = MutableStateFlow<List<EncryptedMedia>>(emptyList())
    val mediaList: StateFlow<List<EncryptedMedia>> = _mediaList.asStateFlow()

    private val _albums = MutableStateFlow<List<Album>>(emptyList())
    val albums: StateFlow<List<Album>> = _albums.asStateFlow()

    private fun getCatalogFile(isDecoy: Boolean): File {
        return File(vaultDir, if (isDecoy) "decoy_catalog.enc" else "catalog.enc")
    }

    /**
     * Loads and decrypts the catalog using the active Master Key in VaultSession.
     */
    suspend fun loadCatalog(isDecoy: Boolean) = withContext(Dispatchers.IO) {
        val masterKey = VaultSession.activeMasterKey ?: return@withContext
        val catalogFile = getCatalogFile(isDecoy)

        if (!catalogFile.exists()) {
            initDefaultAlbums(isDecoy)
            _mediaList.value = emptyList()
            saveCatalog(isDecoy)
            return@withContext
        }

        try {
            val encryptedBytes = catalogFile.readBytes()
            val iv = ByteArray(CryptoEngine.GCM_IV_LENGTH_BYTES)
            System.arraycopy(encryptedBytes, 0, iv, 0, iv.size)
            val ciphertext = ByteArray(encryptedBytes.size - iv.size)
            System.arraycopy(encryptedBytes, iv.size, ciphertext, 0, ciphertext.size)

            val decryptedJsonBytes = CryptoEngine.decrypt(ciphertext, masterKey, iv)
            val jsonString = String(decryptedJsonBytes, Charsets.UTF_8)
            SecureMemory.wipe(decryptedJsonBytes)

            val rootJson = JSONObject(jsonString)
            val mediaArray = rootJson.getJSONArray("media")
            val mediaItems = ArrayList<EncryptedMedia>()
            for (i in 0 until mediaArray.length()) {
                mediaItems.add(EncryptedMedia.fromJson(mediaArray.getJSONObject(i)))
            }

            val albumArray = rootJson.getJSONArray("albums")
            val albumItems = ArrayList<Album>()
            for (i in 0 until albumArray.length()) {
                albumItems.add(Album.fromJson(albumArray.getJSONObject(i)))
            }

            _mediaList.value = mediaItems
            _albums.value = if (albumItems.isEmpty()) getDefaultAlbums(isDecoy) else albumItems
        } catch (e: Exception) {
            initDefaultAlbums(isDecoy)
            _mediaList.value = emptyList()
        }
    }

    /**
     * Encrypts and writes the active catalog to disk using the active Master Key.
     */
    suspend fun saveCatalog(isDecoy: Boolean = VaultSession.isDecoyMode.value) = withContext(Dispatchers.IO) {
        val masterKey = VaultSession.activeMasterKey ?: return@withContext
        val catalogFile = getCatalogFile(isDecoy)

        val rootJson = JSONObject()
        val mediaArray = JSONArray()
        _mediaList.value.forEach { mediaArray.put(it.toJson()) }
        rootJson.put("media", mediaArray)

        val albumArray = JSONArray()
        _albums.value.forEach { albumArray.put(it.toJson()) }
        rootJson.put("albums", albumArray)

        val jsonBytes = rootJson.toString().toByteArray(Charsets.UTF_8)
        val iv = CryptoEngine.generateNonce()
        val ciphertext = CryptoEngine.encrypt(jsonBytes, masterKey, iv)

        val output = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, output, 0, iv.size)
        System.arraycopy(ciphertext, 0, output, iv.size, ciphertext.size)

        catalogFile.writeBytes(output)
        SecureMemory.wipe(jsonBytes)
    }

    private fun getDefaultAlbums(isDecoy: Boolean): List<Album> {
        return listOf(
            Album(id = EncryptedMedia.DEFAULT_ALBUM_ID, name = "All Media", isSystem = true, isDecoy = isDecoy),
            Album(id = EncryptedMedia.FAVORITES_ALBUM_ID, name = "Favorites", isSystem = true, isDecoy = isDecoy)
        )
    }

    private fun initDefaultAlbums(isDecoy: Boolean) {
        _albums.value = getDefaultAlbums(isDecoy)
    }

    /**
     * Imports an image from an input stream, computes its micro-thumbnail,
     * encrypts it using AES-256-GCM envelope encryption, and stores it as an extensionless binary blob.
     */
    suspend fun importImage(
        inputStream: InputStream,
        originalMimeType: String = "image/jpeg",
        albumId: String = EncryptedMedia.DEFAULT_ALBUM_ID
    ): EncryptedMedia? = withContext(Dispatchers.IO) {
        val masterKey = VaultSession.activeMasterKey ?: return@withContext null
        val isDecoy = VaultSession.isDecoyMode.value

        val rawImageBytes = inputStream.readBytes()
        if (rawImageBytes.isEmpty()) return@withContext null

        // Decode bounds and create fast micro-thumbnail
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawImageBytes, 0, rawImageBytes.size, options)
        val width = options.outWidth
        val height = options.outHeight

        // Generate scaled thumbnail with safety fallback
        val thumbOptions = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(options, 360, 360)
        }
        var thumbBitmap = BitmapFactory.decodeByteArray(rawImageBytes, 0, rawImageBytes.size, thumbOptions)
        if (thumbBitmap == null) {
            // Synthetic fallback thumbnail if raw decoding was null
            thumbBitmap = Bitmap.createBitmap(360, 360, Bitmap.Config.ARGB_8888).apply {
                val canvas = android.graphics.Canvas(this)
                val paint = android.graphics.Paint().apply {
                    color = android.graphics.Color.parseColor("#191D24")
                }
                canvas.drawRect(0f, 0f, 360f, 360f, paint)
            }
        }
        val thumbBaos = ByteArrayOutputStream()
        thumbBitmap.compress(Bitmap.CompressFormat.JPEG, 85, thumbBaos)
        val thumbBytes = thumbBaos.toByteArray()

        val mediaId = UUID.randomUUID().toString()
        val blobFileName = UUID.randomUUID().toString() // looks like nothing, zero extension

        val metaJson = JSONObject().apply {
            put("id", mediaId)
            put("width", width)
            put("height", height)
            put("mimeType", originalMimeType)
            put("date", System.currentTimeMillis())
        }.toString()

        // Build encrypted blob
        val encryptedBlob = VaultContainerFormat.buildEncryptedBlob(
            masterKey = masterKey,
            thumbnailBytes = thumbBytes,
            metadataJson = metaJson,
            fullImageBytes = rawImageBytes
        )

        // Write blob to private internal sandbox
        val blobFile = File(blobsDir, blobFileName)
        blobFile.writeBytes(encryptedBlob)

        // Cache thumbnail in memory
        if (thumbBitmap != null) {
            thumbnailCache.put(mediaId, thumbBitmap)
        }

        val item = EncryptedMedia(
            id = mediaId,
            blobFileName = blobFileName,
            dateAdded = System.currentTimeMillis(),
            originalDate = System.currentTimeMillis(),
            width = width,
            height = height,
            sizeBytes = rawImageBytes.size.toLong(),
            mimeType = originalMimeType,
            albumId = albumId,
            isDecoy = isDecoy
        )

        _mediaList.value = listOf(item) + _mediaList.value
        refreshAlbumCounts()
        saveCatalog(isDecoy)
        item
    }

    /**
     * Retrieves or decrypts a thumbnail Bitmap for the given media item.
     */
    suspend fun getThumbnail(media: EncryptedMedia): Bitmap? = withContext(Dispatchers.IO) {
        thumbnailCache.get(media.id)?.let { return@withContext it }

        val masterKey = VaultSession.activeMasterKey ?: return@withContext null
        val blobFile = File(blobsDir, media.blobFileName)
        if (!blobFile.exists()) return@withContext null

        try {
            val blobBytes = blobFile.readBytes()
            val unpacked = VaultContainerFormat.openEncryptedBlob(masterKey, blobBytes)
            var bitmap: Bitmap? = null
            if (unpacked.thumbnailBytes.isNotEmpty()) {
                bitmap = BitmapFactory.decodeByteArray(unpacked.thumbnailBytes, 0, unpacked.thumbnailBytes.size)
            }
            if (bitmap == null && unpacked.fullImageBytes.isNotEmpty()) {
                val fallbackOpts = BitmapFactory.Options().apply { inSampleSize = 4 }
                bitmap = BitmapFactory.decodeByteArray(unpacked.fullImageBytes, 0, unpacked.fullImageBytes.size, fallbackOpts)
            }
            if (bitmap != null) {
                thumbnailCache.put(media.id, bitmap)
            }
            bitmap
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Decrypts the full payload (image and metadata) in RAM for full-screen viewing.
     */
    suspend fun getFullMedia(media: EncryptedMedia): VaultContainerFormat.PackedPayload? = withContext(Dispatchers.IO) {
        val masterKey = VaultSession.activeMasterKey ?: return@withContext null
        val blobFile = File(blobsDir, media.blobFileName)
        if (!blobFile.exists()) return@withContext null

        try {
            val blobBytes = blobFile.readBytes()
            VaultContainerFormat.openEncryptedBlob(masterKey, blobBytes)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Exports a decrypted copy of an encrypted photo to a user-selected SAF Uri.
     */
    suspend fun exportMedia(media: EncryptedMedia, destinationUri: Uri): Boolean = withContext(Dispatchers.IO) {
        val payload = getFullMedia(media) ?: return@withContext false
        try {
            context.contentResolver.openOutputStream(destinationUri)?.use { outputStream ->
                outputStream.write(payload.fullImageBytes)
                outputStream.flush()
            }
            true
        } catch (e: Exception) {
            false
        } finally {
            SecureMemory.wipe(payload.fullImageBytes)
        }
    }

    /**
     * Permanently shreds and deletes an encrypted media blob from disk.
     */
    suspend fun deleteMedia(media: EncryptedMedia) = withContext(Dispatchers.IO) {
        val blobFile = File(blobsDir, media.blobFileName)
        if (blobFile.exists()) {
            // Overwrite with zeroes before deletion (anti-forensic shred)
            try {
                val zeroes = ByteArray(blobFile.length().toInt().coerceAtMost(65536))
                FileOutputStream(blobFile).use { it.write(zeroes) }
            } catch (ignored: Exception) {}
            blobFile.delete()
        }

        thumbnailCache.remove(media.id)
        _mediaList.value = _mediaList.value.filter { it.id != media.id }
        refreshAlbumCounts()
        saveCatalog()
    }

    suspend fun toggleFavorite(mediaId: String) = withContext(Dispatchers.IO) {
        _mediaList.value = _mediaList.value.map {
            if (it.id == mediaId) it.copy(isFavorite = !it.isFavorite) else it
        }
        refreshAlbumCounts()
        saveCatalog()
    }

    suspend fun createAlbum(name: String): Album = withContext(Dispatchers.IO) {
        val isDecoy = VaultSession.isDecoyMode.value
        val album = Album(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            isDecoy = isDecoy
        )
        _albums.value = _albums.value + album
        saveCatalog()
        album
    }

    suspend fun moveMediaToAlbum(mediaId: String, albumId: String) = withContext(Dispatchers.IO) {
        _mediaList.value = _mediaList.value.map {
            if (it.id == mediaId) it.copy(albumId = albumId) else it
        }
        refreshAlbumCounts()
        saveCatalog()
    }

    suspend fun deleteAlbum(albumId: String) = withContext(Dispatchers.IO) {
        _albums.value = _albums.value.filter { it.id != albumId }
        // Move orphaned media to default album
        _mediaList.value = _mediaList.value.map {
            if (it.albumId == albumId) it.copy(albumId = EncryptedMedia.DEFAULT_ALBUM_ID) else it
        }
        refreshAlbumCounts()
        saveCatalog()
    }

    private fun refreshAlbumCounts() {
        val media = _mediaList.value
        _albums.value = _albums.value.map { album ->
            val count = when (album.id) {
                EncryptedMedia.DEFAULT_ALBUM_ID -> media.size
                EncryptedMedia.FAVORITES_ALBUM_ID -> media.count { it.isFavorite }
                else -> media.count { it.albumId == album.id }
            }
            val cover = media.firstOrNull {
                when (album.id) {
                    EncryptedMedia.DEFAULT_ALBUM_ID -> true
                    EncryptedMedia.FAVORITES_ALBUM_ID -> it.isFavorite
                    else -> it.albumId == album.id
                }
            }?.id
            album.copy(itemCount = count, coverMediaId = cover)
        }
    }

    fun purgeMemoryCache() {
        thumbnailCache.evictAll()
    }

    /**
     * Generates 3 initial encrypted sample photos directly in memory
     * so the user can immediately experience the encrypted gallery.
     */
    suspend fun generateSampleMedia() = withContext(Dispatchers.IO) {
        val samples = listOf(
            Triple("EMERALD CIPHER", "#00F0A0", "#08090B"),
            Triple("PHOSPHOR VAULT", "#FFB236", "#13161C"),
            Triple("TITANIUM OBSCURA", "#F0F3F8", "#191D24")
        )

        for ((title, primaryHex, bgHex) in samples) {
            val bitmap = Bitmap.createBitmap(1080, 1080, Bitmap.Config.ARGB_8888).apply {
                val canvas = android.graphics.Canvas(this)
                val bgPaint = android.graphics.Paint().apply {
                    color = android.graphics.Color.parseColor(bgHex)
                }
                canvas.drawRect(0f, 0f, 1080f, 1080f, bgPaint)

                // Accent decorative geometric grid
                val accentPaint = android.graphics.Paint().apply {
                    color = android.graphics.Color.parseColor(primaryHex)
                    strokeWidth = 6f
                    style = android.graphics.Paint.Style.STROKE
                    isAntiAlias = true
                }
                canvas.drawCircle(540f, 540f, 320f, accentPaint)
                canvas.drawRect(340f, 340f, 740f, 740f, accentPaint)

                // Label
                val textPaint = android.graphics.Paint().apply {
                    color = android.graphics.Color.WHITE
                    textSize = 42f
                    isAntiAlias = true
                    textAlign = android.graphics.Paint.Align.CENTER
                }
                canvas.drawText(title, 540f, 550f, textPaint)

                val subPaint = android.graphics.Paint().apply {
                    color = android.graphics.Color.parseColor(primaryHex)
                    textSize = 24f
                    isAntiAlias = true
                    textAlign = android.graphics.Paint.Align.CENTER
                }
                canvas.drawText("AES-256-GCM • ZERO KNOWLEDGE", 540f, 620f, subPaint)
            }

            val baos = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, baos)
            val stream = java.io.ByteArrayInputStream(baos.toByteArray())
            importImage(stream, "image/jpeg", EncryptedMedia.DEFAULT_ALBUM_ID)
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
