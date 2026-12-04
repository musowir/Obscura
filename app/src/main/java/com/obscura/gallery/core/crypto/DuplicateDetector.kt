package com.obscura.gallery.core.crypto

import com.obscura.gallery.data.model.EncryptedMedia
import java.io.InputStream
import java.security.MessageDigest

/**
 * Streaming duplicate-media detector that groups items by exact plaintext byte size first
 * (avoiding disk I/O for uniquely sized items) and then compares SHA-256 digests using 32 KiB
 * buffers without buffering whole files in memory.
 */
object DuplicateDetector {

    data class DuplicateGroup(
        val contentHashHex: String,
        val items: List<EncryptedMedia>
    ) {
        val reclaimableBytes: Long
            get() = if (items.size <= 1) 0L else items.drop(1).sumOf { it.sizeBytes.coerceAtLeast(0L) }
    }

    fun findDuplicates(
        items: List<EncryptedMedia>,
        openPlaintextStream: (EncryptedMedia) -> InputStream?
    ): List<DuplicateGroup> {
        val candidateBuckets = items
            .filter { it.sizeBytes > 0L && it.deletedAt == null }
            .groupBy { it.sizeBytes }
            .values
            .filter { it.size > 1 }

        if (candidateBuckets.isEmpty()) return emptyList()

        val duplicateGroups = mutableListOf<DuplicateGroup>()
        val buffer = ByteArray(32768)

        for (bucket in candidateBuckets) {
            val byHash = linkedMapOf<String, MutableList<EncryptedMedia>>()
            for (item in bucket) {
                val stream = openPlaintextStream(item) ?: continue
                val digestHex = try {
                    stream.use { input ->
                        val md = MessageDigest.getInstance("SHA-256")
                        var remaining = item.sizeBytes
                        while (remaining > 0L) {
                            val toRead = minOf(remaining, buffer.size.toLong()).toInt()
                            val n = input.read(buffer, 0, toRead)
                            if (n <= 0) break
                            md.update(buffer, 0, n)
                            remaining -= n
                        }
                        md.digest().joinToString("") { "%02x".format(it) }
                    }
                } catch (_: Exception) {
                    null
                }
                if (digestHex != null) {
                    byHash.getOrPut(digestHex) { mutableListOf() }.add(item)
                }
            }
            for ((hash, matched) in byHash) {
                if (matched.size > 1) {
                    duplicateGroups.add(
                        DuplicateGroup(
                            contentHashHex = hash,
                            items = matched.sortedBy { it.dateAdded }
                        )
                    )
                }
            }
        }
        return duplicateGroups.sortedByDescending { it.reclaimableBytes }
    }
}
