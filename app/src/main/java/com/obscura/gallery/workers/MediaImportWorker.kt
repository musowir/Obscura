package com.obscura.gallery.workers

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.obscura.gallery.ObscuraApp
import com.obscura.gallery.core.session.ExemptionType
import com.obscura.gallery.core.session.VaultSessionManager
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.data.model.VaultSession
import com.obscura.gallery.util.DebugLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Ephemeral in-memory registry for queued picker URIs so [MediaImportWorker] avoids
 * serializing large URI lists in WorkManager Data (10 KB limit) and never writes URIs to disk.
 */
object ImportBatchRegistry {

    data class BatchPayload(
        val uris: List<Uri>,
        val albumId: String
    )

    data class BatchOutcome(
        val importedCount: Int,
        val errorCount: Int,
        val firstError: String?,
        val importedUris: List<Uri>
    )

    private val batches = ConcurrentHashMap<String, BatchPayload>()
    private val outcomes = ConcurrentHashMap<String, BatchOutcome>()

    fun enqueue(uris: List<Uri>, albumId: String): String {
        val batchId = UUID.randomUUID().toString()
        batches[batchId] = BatchPayload(uris = uris.toList(), albumId = albumId)
        return batchId
    }

    fun takeBatch(batchId: String): BatchPayload? = batches.remove(batchId)

    fun peekBatch(batchId: String): BatchPayload? = batches[batchId]

    fun recordOutcome(batchId: String, outcome: BatchOutcome) {
        outcomes[batchId] = outcome
    }

    fun takeOutcome(batchId: String): BatchOutcome? = outcomes.remove(batchId)

    fun clearAll() {
        batches.clear()
        outcomes.clear()
    }
}

/**
 * Durable WorkManager worker that streams & encrypts imported media into [VaultRepository]
 * with live progress reporting and lock-time cancellation safety (S-10).
 */
class MediaImportWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val batchId = inputData.getString(KEY_BATCH_ID) ?: return Result.failure()
        val payload = ImportBatchRegistry.takeBatch(batchId) ?: return Result.failure()
        val app = applicationContext as? ObscuraApp ?: return Result.failure()
        val repository = app.repository

        if (!VaultSession.isUnlocked.value) {
            ImportBatchRegistry.recordOutcome(
                batchId,
                ImportBatchRegistry.BatchOutcome(0, payload.uris.size, "Vault locked before import", emptyList())
            )
            return Result.failure()
        }

        val exemption = VaultSessionManager.acquireExemption(ExemptionType.SYSTEM_PICKER)
        VaultSession.isPickerActive = true

        var importedCount = 0
        var errorCount = 0
        var firstError: String? = null
        val importedUris = mutableListOf<Uri>()
        val total = payload.uris.size

        try {
            val contentResolver = applicationContext.contentResolver
            withContext(Dispatchers.IO) {
                for ((index, uri) in payload.uris.withIndex()) {
                    if (isStopped || !VaultSession.isUnlocked.value) {
                        DebugLogger.w("MediaImportWorker", "Aborting import batch cleanly at $index/$total (stopped=$isStopped)")
                        break
                    }
                    setProgressAsync(
                        workDataOf(
                            KEY_CURRENT to (index + 1),
                            KEY_TOTAL to total
                        )
                    )
                    try {
                        val mimeType = try {
                            contentResolver.getType(uri)
                        } catch (_: Exception) {
                            null
                        } ?: "image/jpeg"

                        val stream: InputStream? = try {
                            contentResolver.openInputStream(uri)
                        } catch (_: Exception) {
                            null
                        } ?: try {
                            contentResolver.openFileDescriptor(uri, "r")?.let { pfd ->
                                ParcelFileDescriptor.AutoCloseInputStream(pfd)
                            }
                        } catch (_: Exception) {
                            null
                        }

                        if (stream == null) {
                            errorCount++
                            if (firstError == null) {
                                firstError = "Could not open stream for item #${index + 1}"
                            }
                            continue
                        }

                        val result = stream.use { inStream ->
                            if (mimeType.startsWith("video/", ignoreCase = true)) {
                                repository.importVideoFromUri(uri, inStream, mimeType, payload.albumId)
                            } else {
                                repository.importImage(inStream, mimeType, payload.albumId)
                            }
                        }

                        if (result != null) {
                            importedCount++
                            importedUris.add(uri)
                        } else {
                            errorCount++
                            if (firstError == null) {
                                firstError = "Encryption returned empty result for item #${index + 1}"
                            }
                        }
                    } catch (t: Throwable) {
                        errorCount++
                        if (firstError == null) {
                            firstError = "Item #${index + 1}: ${t.javaClass.simpleName} ${t.message ?: ""}".trim()
                        }
                        DebugLogger.e("MediaImportWorker", "Error importing item #${index + 1}: $uri", t)
                    }
                }
            }
        } finally {
            exemption.release()
            VaultSession.isPickerActive = false
            VaultSession.updateInteraction()
        }

        ImportBatchRegistry.recordOutcome(
            batchId,
            ImportBatchRegistry.BatchOutcome(
                importedCount = importedCount,
                errorCount = errorCount,
                firstError = firstError,
                importedUris = importedUris
            )
        )

        return Result.success(
            workDataOf(
                KEY_IMPORTED_COUNT to importedCount,
                KEY_ERROR_COUNT to errorCount
            )
        )
    }

    companion object {
        const val KEY_BATCH_ID = "batch_id"
        const val KEY_CURRENT = "current"
        const val KEY_TOTAL = "total"
        const val KEY_IMPORTED_COUNT = "imported_count"
        const val KEY_ERROR_COUNT = "error_count"
    }
}
