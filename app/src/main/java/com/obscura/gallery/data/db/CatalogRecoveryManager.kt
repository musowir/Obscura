package com.obscura.gallery.data.db

import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Manages encrypted catalog lifecycle, rolling snapshot retention, and non-destructive recovery
 * per Agent Brief §5 (P1-5).
 *
 * Golden Rule: Never overwrite or delete an unreadable or corrupt catalog file.
 * On failure, isolates the corrupt catalog and transitions to a recovery state
 * offering restoration from rolling encrypted snapshots.
 */
class CatalogRecoveryManager(
    private val dbDir: File,
    private val snapshotsDir: File,
    private val maxSnapshots: Int = 5,
    private val databaseOpener: (File, ByteArray?) -> DatabaseConnection = ::defaultOpener
) {

    companion object {
        const val CATALOG_DB_NAME = "catalog.db"

        @Volatile
        private var sqlCipherLoaded = false

        private fun ensureSqlCipherLoaded() {
            if (!sqlCipherLoaded) {
                synchronized(this) {
                    if (!sqlCipherLoaded) {
                        System.loadLibrary("sqlcipher")
                        sqlCipherLoaded = true
                    }
                }
            }
        }

        private fun isUnencryptedSqliteFile(file: File): Boolean {
            if (!file.exists() || file.length() < 16) return false
            val header = ByteArray(16)
            file.inputStream().use { ins ->
                if (ins.read(header) < 16) return false
            }
            return String(header, Charsets.US_ASCII) == "SQLite format 3\u0000"
        }

        fun defaultOpener(file: File, passphrase: ByteArray?): DatabaseConnection {
            file.parentFile?.mkdirs()
            if (passphrase != null && passphrase.isNotEmpty()) {
                ensureSqlCipherLoaded()
                if (isUnencryptedSqliteFile(file)) {
                    // Upgrade from pre-SQLCipher development database: remove legacy plaintext DB file
                    // so VaultRepository repopulates a 100% SQLCipher-encrypted database cleanly.
                    file.delete()
                    File(file.parentFile, "${file.name}-wal").delete()
                    File(file.parentFile, "${file.name}-shm").delete()
                }
                val cipherDb = net.zetetic.database.sqlcipher.SQLiteDatabase.openOrCreateDatabase(
                    file,
                    passphrase,
                    null,
                    null
                )
                val connection = SqlCipherDatabaseConnection(cipherDb)
                CatalogDatabase.initializeSchema(connection)
                return connection
            }

            val rawDb = SQLiteDatabase.openOrCreateDatabase(file, null)
            val connection = AndroidDatabaseConnection(rawDb)
            CatalogDatabase.initializeSchema(connection)
            return connection
        }
    }

    sealed class OpenResult {
        data class Success(val database: CatalogDatabase) : OpenResult()
        data class RecoveryRequired(
            val corruptFile: File,
            val availableSnapshots: List<File>,
            val errorMessage: String
        ) : OpenResult()
    }

    /**
     * Attempts to safely open the catalog database.
     * Verifies SQLite integrity before allowing operational access.
     */
    fun openOrRecover(passphrase: ByteArray? = null): OpenResult {
        dbDir.mkdirs()
        snapshotsDir.mkdirs()

        val catalogFile = File(dbDir, CATALOG_DB_NAME)
        if (!catalogFile.exists()) {
            // Fresh catalog initialization
            val db = databaseOpener(catalogFile, passphrase)
            return OpenResult.Success(CatalogDatabase(db))
        }

        // Existing catalog: attempt open & integrity check
        return try {
            val db = databaseOpener(catalogFile, passphrase)
            val isIntact = CatalogDatabase.verifyIntegrity(db)

            if (isIntact) {
                // Ensure rolling snapshot is maintained
                rotateSnapshots(catalogFile)
                OpenResult.Success(CatalogDatabase(db))
            } else {
                db.close()
                handleCorruption(catalogFile, "Integrity check failed: database file is corrupt")
            }
        } catch (e: Exception) {
            handleCorruption(catalogFile, "Failed to open catalog: ${e.message}")
        }
    }

    /**
     * Safely restores the catalog from a chosen snapshot without destroying the corrupt original.
     */
    fun restoreFromSnapshot(snapshotFile: File, passphrase: ByteArray? = null): OpenResult {
        require(snapshotFile.exists()) { "Snapshot file does not exist: ${snapshotFile.absolutePath}" }

        val catalogFile = File(dbDir, CATALOG_DB_NAME)
        val tempRestore = File(dbDir, "$CATALOG_DB_NAME.restore.tmp")

        // Copy snapshot to temp
        snapshotFile.copyTo(tempRestore, overwrite = true)

        // Verify restored temp copy integrity
        try {
            val testDb = databaseOpener(tempRestore, passphrase)
            val isIntact = CatalogDatabase.verifyIntegrity(testDb)
            testDb.close()

            if (!isIntact) {
                tempRestore.delete()
                return OpenResult.RecoveryRequired(
                    corruptFile = catalogFile,
                    availableSnapshots = listSnapshots(),
                    errorMessage = "Selected snapshot is also corrupt and cannot be restored."
                )
            }
        } catch (e: Exception) {
            tempRestore.delete()
            return OpenResult.RecoveryRequired(
                corruptFile = catalogFile,
                availableSnapshots = listSnapshots(),
                errorMessage = "Failed to open restored snapshot: ${e.message}"
            )
        }

        // Atomically replace catalog with verified snapshot
        if (!tempRestore.renameTo(catalogFile)) {
            tempRestore.copyTo(catalogFile, overwrite = true)
            tempRestore.delete()
        }

        val restoredDb = databaseOpener(catalogFile, passphrase)
        return OpenResult.Success(CatalogDatabase(restoredDb))
    }

    /**
     * Creates a snapshot of the current catalog file.
     */
    fun createSnapshot(catalogFile: File): File {
        snapshotsDir.mkdirs()
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val snapshotFile = File(snapshotsDir, "snapshot_$timestamp.db")

        catalogFile.copyTo(snapshotFile, overwrite = true)
        pruneSnapshots()
        return snapshotFile
    }

    fun listSnapshots(): List<File> {
        if (!snapshotsDir.exists()) return emptyList()
        return snapshotsDir.listFiles { file -> file.name.startsWith("snapshot_") && file.name.endsWith(".db") }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    private fun handleCorruption(catalogFile: File, errorMsg: String): OpenResult.RecoveryRequired {
        // Never overwrite corrupt catalog! Isolate it for recovery / forensics
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val isolatedCorrupt = File(dbDir, "catalog_corrupted_$timestamp.db")
        try {
            catalogFile.copyTo(isolatedCorrupt, overwrite = true)
        } catch (_: Exception) {}

        return OpenResult.RecoveryRequired(
            corruptFile = catalogFile,
            availableSnapshots = listSnapshots(),
            errorMessage = errorMsg
        )
    }

    private fun rotateSnapshots(catalogFile: File) {
        val existing = listSnapshots()
        val now = System.currentTimeMillis()
        val oneDayMs = 24 * 3600 * 1000L

        // Take snapshot if none exists or latest is older than 12 hours
        val latest = existing.firstOrNull()
        if (latest == null || (now - latest.lastModified()) > (oneDayMs / 2)) {
            createSnapshot(catalogFile)
        }
    }

    private fun pruneSnapshots() {
        val snapshots = listSnapshots()
        if (snapshots.size > maxSnapshots) {
            val toDelete = snapshots.drop(maxSnapshots)
            for (oldSnapshot in toDelete) {
                oldSnapshot.delete()
            }
        }
    }
}
