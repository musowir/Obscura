package com.obscura.gallery.data.db

/**
 * Data entities representing the Obscura encrypted SQLCipher catalog schema per Agent Brief §5 (P1-5).
 */

data class MediaRecord(
    val id: String,
    val blobId: String,
    val type: String, // "IMAGE" or "VIDEO"
    val mime: String,
    val width: Int,
    val height: Int,
    val durationMs: Long = 0L,
    val takenAt: Long,
    val addedAt: Long,
    val sizeBytes: Long,
    val isFavorite: Boolean = false,
    val deletedAt: Long? = null, // null if active, timestamp if recently deleted
    val tags: String = "",
    val notes: String = "",
    val wrappedFileKey: ByteArray? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as MediaRecord
        if (id != other.id || blobId != other.blobId || type != other.type || mime != other.mime) return false
        if (width != other.width || height != other.height || durationMs != other.durationMs) return false
        if (takenAt != other.takenAt || addedAt != other.addedAt || sizeBytes != other.sizeBytes) return false
        if (isFavorite != other.isFavorite || deletedAt != other.deletedAt) return false
        if (tags != other.tags || notes != other.notes) return false
        return wrappedFileKey.contentEquals(other.wrappedFileKey)
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + blobId.hashCode()
        result = 31 * result + wrappedFileKey.contentHashCode()
        return result
    }
}

data class AlbumRecord(
    val id: String,
    val name: String,
    val createdAt: Long,
    val coverMediaId: String? = null
)

data class AlbumMediaRecord(
    val albumId: String,
    val mediaId: String,
    val addedAt: Long
)

data class ThumbnailRecord(
    val mediaId: String,
    val thumbnailBytes: ByteArray,
    val format: String = "image/webp"
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as ThumbnailRecord
        if (mediaId != other.mediaId) return false
        if (!thumbnailBytes.contentEquals(other.thumbnailBytes)) return false
        return format == other.format
    }

    override fun hashCode(): Int {
        var result = mediaId.hashCode()
        result = 31 * result + thumbnailBytes.contentHashCode()
        result = 31 * result + format.hashCode()
        return result
    }
}

data class TombstoneRecord(
    val id: String,
    val blobId: String,
    val deletedAt: Long,
    val expiresAt: Long
)
