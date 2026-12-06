package com.obscura.gallery.workers

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.obscura.gallery.ObscuraApp
import com.obscura.gallery.core.session.ExemptionType
import com.obscura.gallery.core.session.VaultSessionManager
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.data.model.VaultSession
import com.obscura.gallery.util.DebugLogger
import com.obscura.gallery.util.LauncherAliasManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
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
        val importedUris: List<Uri>,
        val totalCount: Int = importedCount + errorCount,
        val wasInterrupted: Boolean = false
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
 * Persisted integer-only progress state codec so a process kill mid-import never leaves the
 * user guessing while never persisting picker URIs or filenames to disk (A5).
 */
object ImportProgressStateCodec {
    fun encode(batchId: String, importedCount: Int, totalCount: Int): String =
        "$batchId:$importedCount:$totalCount"

    fun decode(raw: String?): Triple<String, Int, Int>? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.split(":")
        if (parts.size != 3) return null
        val imported = parts[1].toIntOrNull() ?: return null
        val total = parts[2].toIntOrNull() ?: return null
        return Triple(parts[0], imported.coerceAtLeast(0), total.coerceAtLeast(0))
    }

    fun formatInterruptedMessage(importedCount: Int, totalCount: Int): String =
        "$importedCount of $totalCount imported, reselect the remaining"
}

/**
 * Observes a non-completing WorkInfo stream until a terminal emission without hanging in
 * `takeWhile` waiting for an extra post-terminal emission that WorkManager never sends.
 */
object ImportWorkObserver {
    suspend fun <T> awaitTerminal(
        stream: Flow<T?>,
        onUpdate: (T) -> Unit,
        isTerminal: (T) -> Boolean
    ) {
        stream.firstOrNull { item ->
            if (item == null) return@firstOrNull true
            onUpdate(item)
            isTerminal(item)
        }
    }
}

/**
 * Durable WorkManager worker that runs as a foreground dataSync service with a neutral
 * notification honoring [LauncherAliasManager] (D3), streaming items into [VaultRepository]
 * with atomic catalog/blob guarantees and interruption reporting (A5).
 */
class MediaImportWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val batchId = inputData.getString(KEY_BATCH_ID) ?: return Result.failure()
        val app = applicationContext as? ObscuraApp ?: return Result.failure()
        val preferences = app.preferences
        val repository = app.repository
        val payload = ImportBatchRegistry.takeBatch(batchId)

        if (payload == null) {
            // Process was killed and WorkManager restarted this work without ephemeral RAM URIs.
            val interrupted = ImportProgressStateCodec.decode(preferences.activeImportBatchState)
            preferences.activeImportBatchState = null
            if (interrupted != null && interrupted.first == batchId) {
                preferences.interruptedImportNotice =
                    ImportProgressStateCodec.formatInterruptedMessage(interrupted.second, interrupted.third)
            }
            return Result.failure()
        }

        val total = payload.uris.size
        val activeAlias = LauncherAliasManager.fromId(preferences.discreetAlias)
        try {
            setForeground(createForegroundInfo(0, total, activeAlias))
        } catch (t: Throwable) {
            DebugLogger.w("MediaImportWorker", "Could not promote import worker to foreground: ${t.message}")
        }

        if (!VaultSession.isUnlocked.value) {
            preferences.activeImportBatchState = null
            preferences.interruptedImportNotice = ImportProgressStateCodec.formatInterruptedMessage(0, total)
            ImportBatchRegistry.recordOutcome(
                batchId,
                ImportBatchRegistry.BatchOutcome(
                    importedCount = 0,
                    errorCount = total,
                    firstError = ImportProgressStateCodec.formatInterruptedMessage(0, total),
                    importedUris = emptyList(),
                    totalCount = total,
                    wasInterrupted = true
                )
            )
            return Result.failure()
        }

        val exemption = VaultSessionManager.acquireExemption(ExemptionType.BACKGROUND_IMPORT)
        preferences.activeImportBatchState = ImportProgressStateCodec.encode(batchId, 0, total)

        var importedCount = 0
        var errorCount = 0
        var firstError: String? = null
        var interrupted = false
        val importedUris = mutableListOf<Uri>()

        try {
            val contentResolver = applicationContext.contentResolver
            withContext(Dispatchers.IO) {
                for ((index, uri) in payload.uris.withIndex()) {
                    if (isStopped || !VaultSession.isUnlocked.value) {
                        interrupted = true
                        DebugLogger.w("MediaImportWorker", "Aborting import batch cleanly at $importedCount/$total (stopped=$isStopped)")
                        break
                    }
                    setProgressAsync(
                        workDataOf(
                            KEY_CURRENT to (index + 1),
                            KEY_TOTAL to total
                        )
                    )
                    try {
                        setForegroundAsync(createForegroundInfo(index + 1, total, activeAlias))
                    } catch (_: Throwable) {}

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
                            preferences.activeImportBatchState =
                                ImportProgressStateCodec.encode(batchId, importedCount, total)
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
            VaultSession.updateInteraction()
            preferences.activeImportBatchState = null
            if (interrupted || isStopped) {
                preferences.interruptedImportNotice =
                    ImportProgressStateCodec.formatInterruptedMessage(importedCount, total)
            }
        }

        ImportBatchRegistry.recordOutcome(
            batchId,
            ImportBatchRegistry.BatchOutcome(
                importedCount = importedCount,
                errorCount = errorCount,
                firstError = firstError,
                importedUris = importedUris,
                totalCount = total,
                wasInterrupted = interrupted || isStopped
            )
        )

        return Result.success(
            workDataOf(
                KEY_IMPORTED_COUNT to importedCount,
                KEY_ERROR_COUNT to errorCount
            )
        )
    }

    private fun createForegroundInfo(
        current: Int,
        total: Int,
        alias: LauncherAliasManager.AliasOption
    ): ForegroundInfo {
        ensureNotificationChannel()
        val progressText = if (total > 0) "${alias.notificationBody} ($current/$total)" else alias.notificationBody
        val notification: Notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(alias.notificationTitle)
            .setContentText(progressText)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(total.coerceAtLeast(1), current.coerceAtMost(total), total <= 0)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = applicationContext.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Background tasks",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Ongoing local processing notifications"
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_SECRET
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    companion object {
        private const val CHANNEL_ID = "obscura_background_tasks"
        private const val NOTIFICATION_ID = 4102
        const val KEY_BATCH_ID = "batch_id"
        const val KEY_CURRENT = "current"
        const val KEY_TOTAL = "total"
        const val KEY_IMPORTED_COUNT = "imported_count"
        const val KEY_ERROR_COUNT = "error_count"
    }
}
