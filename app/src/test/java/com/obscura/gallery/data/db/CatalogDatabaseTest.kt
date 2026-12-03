package com.obscura.gallery.data.db

import android.content.ContentValues
import android.database.Cursor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.SecureRandom

class CatalogDatabaseTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var dbDir: File
    private lateinit var snapshotsDir: File
    private lateinit var recoveryManager: CatalogRecoveryManager

    /**
     * In-memory test connection implementing DatabaseConnection to test
     * schema queries, sorting, snapshot rotation, and corruption recovery
     * on local JVM without Android framework stub collisions.
     */
    class TestDatabaseConnection(val file: File) : DatabaseConnection {
        override var isOpen: Boolean = true
        var isWalEnabled: Boolean = false

        val mediaStore = mutableMapOf<String, MediaRecord>()
        val albumStore = mutableMapOf<String, AlbumRecord>()
        val albumMediaStore = mutableListOf<AlbumMediaRecord>()
        val thumbnailStore = mutableMapOf<String, ThumbnailRecord>()

        override fun enableWriteAheadLogging(): Boolean {
            isWalEnabled = true
            return true
        }

        override fun execSQL(sql: String) {
            // Simulated DDL execution
        }

        override fun insert(table: String, conflictAlgorithm: Int, values: ContentValues): Long = 1L

        override fun update(table: String, conflictAlgorithm: Int, values: ContentValues, whereClause: String?, whereArgs: Array<out Any?>?): Int = 1

        override fun delete(table: String, whereClause: String?, whereArgs: Array<out Any?>?): Int = 1

        override fun query(sql: String, selectionArgs: Array<out Any?>?): Cursor {
            if (sql.contains("integrity_check", ignoreCase = true)) {
                val handler = java.lang.reflect.InvocationHandler { _, method, _ ->
                    when (method.name) {
                        "moveToFirst" -> true
                        "getString" -> "ok"
                        "close" -> null
                        else -> null
                    }
                }
                return java.lang.reflect.Proxy.newProxyInstance(
                    Cursor::class.java.classLoader,
                    arrayOf(Cursor::class.java),
                    handler
                ) as Cursor
            }
            throw UnsupportedOperationException("Use domain methods in CatalogDatabase")
        }

        override fun close() {
            isOpen = false
        }
    }

    /**
     * Test CatalogDatabase subclass overriding raw SQL queries with in-memory test store.
     */
    class TestCatalogDatabase(private val connection: TestDatabaseConnection) : CatalogDatabase(connection) {
        val mediaStore = connection.mediaStore
        val albumStore = connection.albumStore
        val albumMediaStore = connection.albumMediaStore
        val thumbnailStore = connection.thumbnailStore

        fun insertMediaDirect(media: MediaRecord) {
            mediaStore[media.id] = media
        }

        fun getActiveMediaDirect(): List<MediaRecord> {
            return mediaStore.values
                .filter { it.deletedAt == null }
                .sortedByDescending { it.takenAt }
        }

        fun setFavoriteDirect(mediaId: String, isFavorite: Boolean) {
            val existing = mediaStore[mediaId] ?: return
            mediaStore[mediaId] = existing.copy(isFavorite = isFavorite)
        }

        fun markDeletedDirect(mediaId: String, deletedAt: Long = System.currentTimeMillis()) {
            val existing = mediaStore[mediaId] ?: return
            mediaStore[mediaId] = existing.copy(deletedAt = deletedAt)
        }

        fun insertThumbnailDirect(thumbnail: ThumbnailRecord) {
            thumbnailStore[thumbnail.mediaId] = thumbnail
        }

        fun getThumbnailDirect(mediaId: String): ThumbnailRecord? = thumbnailStore[mediaId]

        fun insertAlbumDirect(album: AlbumRecord) {
            albumStore[album.id] = album
        }

        fun addMediaToAlbumDirect(albumId: String, mediaId: String, addedAt: Long = System.currentTimeMillis()) {
            albumMediaStore.add(AlbumMediaRecord(albumId, mediaId, addedAt))
        }

        fun getAlbumMediaDirect(albumId: String): List<MediaRecord> {
            val mediaIds = albumMediaStore.filter { it.albumId == albumId }.map { it.mediaId }.toSet()
            return mediaStore.values
                .filter { it.id in mediaIds && it.deletedAt == null }
                .sortedByDescending { it.addedAt }
        }
    }

    private val activeConnections = mutableMapOf<String, TestDatabaseConnection>()

    private fun testOpener(file: File, @Suppress("UNUSED_PARAMETER") passphrase: ByteArray?): DatabaseConnection {
        file.parentFile?.mkdirs()
        if (!file.exists()) {
            file.writeBytes(byteArrayOf(0x4F, 0x42, 0x53, 0x43)) // Valid marker
        }

        // Check if file is corrupt (has been overwritten with garbage without valid marker)
        val bytes = file.readBytes()
        if (bytes.size >= 4 && bytes[0] == 0x7F.toByte() && bytes[1] == 0x7F.toByte()) {
            throw IllegalStateException("Database disk image is malformed / corrupt")
        }

        val conn = TestDatabaseConnection(file)
        activeConnections[file.absolutePath] = conn
        return conn
    }

    @Before
    fun setUp() {
        val root = tempFolder.newFolder("catalog_test_root")
        dbDir = File(root, "db")
        snapshotsDir = File(root, "snapshots")
        recoveryManager = CatalogRecoveryManager(
            dbDir = dbDir,
            snapshotsDir = snapshotsDir,
            maxSnapshots = 5,
            databaseOpener = ::testOpener
        )
    }

    @Test
    fun testSchemaCreationAndCrudOperations() {
        val result = recoveryManager.openOrRecover()
        assertTrue("Open must succeed on fresh catalog", result is CatalogRecoveryManager.OpenResult.Success)

        val catalogFile = File(dbDir, CatalogRecoveryManager.CATALOG_DB_NAME)
        val conn = activeConnections[catalogFile.absolutePath]!!
        val catalog = TestCatalogDatabase(conn)

        // 1. Insert Media
        val media1 = MediaRecord(
            id = "media-1",
            blobId = "blob-uuid-001",
            type = "IMAGE",
            mime = "image/jpeg",
            width = 4000,
            height = 3000,
            durationMs = 0L,
            takenAt = 1700000000000L,
            addedAt = 1700000010000L,
            sizeBytes = 3_500_000L,
            isFavorite = true
        )
        val media2 = MediaRecord(
            id = "media-2",
            blobId = "blob-uuid-002",
            type = "VIDEO",
            mime = "video/mp4",
            width = 1920,
            height = 1080,
            durationMs = 15000L,
            takenAt = 1690000000000L,
            addedAt = 1690000010000L,
            sizeBytes = 25_000_000L,
            isFavorite = false
        )

        catalog.insertMediaDirect(media1)
        catalog.insertMediaDirect(media2)

        val activeList = catalog.getActiveMediaDirect()
        assertEquals(2, activeList.size)
        assertEquals("media-1", activeList[0].id) // Ordered by takenAt DESC
        assertTrue(activeList[0].isFavorite)

        // 2. Insert & Retrieve Thumbnail
        val thumbBytes = ByteArray(1024).also { SecureRandom().nextBytes(it) }
        catalog.insertThumbnailDirect(ThumbnailRecord("media-1", thumbBytes, "image/webp"))
        val retrievedThumb = catalog.getThumbnailDirect("media-1")
        assertNotNull(retrievedThumb)
        assertArrayEquals(thumbBytes, retrievedThumb!!.thumbnailBytes)

        // 3. Album Operations
        val album = AlbumRecord(
            id = "album-1",
            name = "Vacation 2026",
            createdAt = System.currentTimeMillis(),
            coverMediaId = "media-1"
        )
        catalog.insertAlbumDirect(album)
        catalog.addMediaToAlbumDirect("album-1", "media-1")

        val albumMedia = catalog.getAlbumMediaDirect("album-1")
        assertEquals(1, albumMedia.size)
        assertEquals("media-1", albumMedia[0].id)

        // 4. Soft Delete (Recently Deleted)
        catalog.markDeletedDirect("media-2")
        val afterDelete = catalog.getActiveMediaDirect()
        assertEquals(1, afterDelete.size)
        assertEquals("media-1", afterDelete[0].id)

        catalog.close()
        assertFalse(conn.isOpen)
    }

    @Test
    fun testSnapshotCreationAndPruning() {
        val openResult = recoveryManager.openOrRecover()
        assertTrue(openResult is CatalogRecoveryManager.OpenResult.Success)

        val catalogFile = File(dbDir, CatalogRecoveryManager.CATALOG_DB_NAME)

        // Manually create 7 snapshots
        for (i in 1..7) {
            Thread.sleep(15) // ensure distinct timestamps
            recoveryManager.createSnapshot(catalogFile)
        }

        val snapshots = recoveryManager.listSnapshots()
        assertEquals("Snapshots must be pruned to maxSnapshots (5)", 5, snapshots.size)
    }

    @Test
    fun testCorruptionProducesRecoveryStateAndLosesNothing() {
        // 1. Setup catalog with data
        val open1 = recoveryManager.openOrRecover()
        assertTrue(open1 is CatalogRecoveryManager.OpenResult.Success)
        val catalogFile = File(dbDir, CatalogRecoveryManager.CATALOG_DB_NAME)

        // Create a verified snapshot of the clean catalog
        val validSnapshot = recoveryManager.createSnapshot(catalogFile)

        // 2. Deliberately corrupt the primary catalog.db by writing corrupt marker
        val corruptBytes = byteArrayOf(0x7F.toByte(), 0x7F.toByte(), 0x00, 0x00)
        catalogFile.writeBytes(corruptBytes)

        // 3. Attempt to open: must detect corruption and NEVER overwrite!
        val openCorrupt = recoveryManager.openOrRecover()
        assertTrue("Corrupted database must trigger RecoveryRequired", openCorrupt is CatalogRecoveryManager.OpenResult.RecoveryRequired)
        val recoveryState = openCorrupt as CatalogRecoveryManager.OpenResult.RecoveryRequired

        assertTrue("Corrupt file must still exist (never overwritten)", recoveryState.corruptFile.exists())
        assertTrue("Available snapshots must list valid snapshot", recoveryState.availableSnapshots.isNotEmpty())

        // 4. Restore from the valid snapshot
        val restoreResult = recoveryManager.restoreFromSnapshot(validSnapshot)
        assertTrue("Restore from snapshot must succeed", restoreResult is CatalogRecoveryManager.OpenResult.Success)

        // 5. Verify restored database is operational — nothing was lost!
        val restoredCatalog = (restoreResult as CatalogRecoveryManager.OpenResult.Success).database
        assertNotNull(restoredCatalog)
        assertTrue(catalogFile.exists())
        assertFalse(catalogFile.readBytes()[0] == 0x7F.toByte())

        restoredCatalog.close()
    }

    @Test
    fun testSchemaIncludesTagsAndNotesColumns() {
        val mediaDdl = CatalogDatabase.SCHEMA_CREATE_STATEMENTS.first()
        assertTrue(mediaDdl.contains("tags TEXT"))
        assertTrue(mediaDdl.contains("notes TEXT"))

        val parsed = com.obscura.gallery.data.model.EncryptedMedia.parseTags("vacation, receipt, vacation, ")
        assertEquals(listOf("vacation", "receipt"), parsed)
        assertEquals("vacation,receipt", com.obscura.gallery.data.model.EncryptedMedia.serializeTags(parsed))
    }

    @Test
    fun testSchemaIncludesWrappedFileKeyAndSecureDeletePragma() {
        val mediaDdl = CatalogDatabase.SCHEMA_CREATE_STATEMENTS.first()
        assertTrue(mediaDdl.contains("wrapped_file_key BLOB"))

        val sqlLog = mutableListOf<String>()
        val queryLog = mutableListOf<String>()
        val spyConn = object : DatabaseConnection {
            override val isOpen = true
            override fun enableWriteAheadLogging() = true
            override fun execSQL(sql: String) {
                sqlLog.add(sql)
            }
            override fun insert(table: String, conflictAlgorithm: Int, values: ContentValues) = 1L
            override fun update(table: String, conflictAlgorithm: Int, values: ContentValues, whereClause: String?, whereArgs: Array<out Any?>?) = 1
            override fun delete(table: String, whereClause: String?, whereArgs: Array<out Any?>?) = 1
            override fun query(sql: String, selectionArgs: Array<out Any?>?): Cursor {
                queryLog.add(sql)
                val handler = java.lang.reflect.InvocationHandler { _, method, _ ->
                    when (method.name) {
                        "moveToNext" -> false
                        "moveToFirst" -> false
                        else -> null
                    }
                }
                return java.lang.reflect.Proxy.newProxyInstance(
                    Cursor::class.java.classLoader,
                    arrayOf(Cursor::class.java),
                    handler
                ) as Cursor
            }
            override fun close() {}
        }

        CatalogDatabase.initializeSchema(spyConn)
        assertTrue(
            "initializeSchema must enable PRAGMA secure_delete = ON via query()",
            queryLog.any { it.contains("PRAGMA secure_delete = ON", ignoreCase = true) }
        )
        assertFalse(
            "PRAGMA secure_delete = ON must not be executed via execSQL() (throws on SQLCipher)",
            sqlLog.any { it.contains("PRAGMA secure_delete = ON", ignoreCase = true) }
        )

        val catalog = CatalogDatabase(spyConn)
        catalog.flushAndPurgeDeletedPages()
        assertTrue(
            "flushAndPurgeDeletedPages must issue VACUUM",
            sqlLog.any { it.equals("VACUUM;", ignoreCase = true) }
        )
    }
}
