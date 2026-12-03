package com.obscura.gallery.data.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * Metadata record for an encrypted media item in the Obscura vault.
 */
data class EncryptedMedia(
    val id: String,
    val blobFileName: String,
    val dateAdded: Long,
    val originalDate: Long,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val mimeType: String,
    val albumId: String = DEFAULT_ALBUM_ID,
    val isFavorite: Boolean = false,
    val cipherMode: String = "AES-256-GCM (AEAD)",
    val isDecoy: Boolean = false,
    val deletedAt: Long? = null,
    val durationMs: Long = 0L,
    val tags: List<String> = emptyList(),
    val notes: String = "",
    val wrappedFileKeyBase64: String? = null
) {
    val isVideo: Boolean
        get() = mimeType.startsWith("video/", ignoreCase = true)

    companion object {
        const val DEFAULT_ALBUM_ID = "album_all"
        const val FAVORITES_ALBUM_ID = "album_favorites"
        const val TRASH_ALBUM_ID = "album_trash"

        fun parseTags(raw: String): List<String> {
            return raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        }

        fun serializeTags(tags: List<String>): String {
            return tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(",")
        }

        fun fromJson(json: JSONObject): EncryptedMedia {
            val parsedTags = mutableListOf<String>()
            val jsonTags = json.optJSONArray("tags")
            if (jsonTags != null) {
                for (i in 0 until jsonTags.length()) {
                    val tag = jsonTags.optString(i, "").trim()
                    if (tag.isNotEmpty()) parsedTags.add(tag)
                }
            }
            return EncryptedMedia(
                id = json.getString("id"),
                blobFileName = json.getString("blobFileName"),
                dateAdded = json.optLong("dateAdded", System.currentTimeMillis()),
                originalDate = json.optLong("originalDate", System.currentTimeMillis()),
                width = json.optInt("width", 0),
                height = json.optInt("height", 0),
                sizeBytes = json.optLong("sizeBytes", 0L),
                mimeType = json.optString("mimeType", "image/jpeg"),
                albumId = json.optString("albumId", DEFAULT_ALBUM_ID),
                isFavorite = json.optBoolean("isFavorite", false),
                cipherMode = json.optString("cipherMode", "AES-256-GCM (AEAD)"),
                isDecoy = json.optBoolean("isDecoy", false),
                deletedAt = if (json.has("deletedAt") && !json.isNull("deletedAt")) json.getLong("deletedAt") else null,
                durationMs = json.optLong("durationMs", 0L),
                tags = parsedTags.distinct(),
                notes = json.optString("notes", ""),
                wrappedFileKeyBase64 = if (json.has("wrappedFileKey") && !json.isNull("wrappedFileKey")) {
                    json.getString("wrappedFileKey")
                } else null
            )
        }
    }

    fun toJson(): JSONObject {
        return JSONObject().apply {
            put("id", id)
            put("blobFileName", blobFileName)
            put("dateAdded", dateAdded)
            put("originalDate", originalDate)
            put("width", width)
            put("height", height)
            put("sizeBytes", sizeBytes)
            put("mimeType", mimeType)
            put("albumId", albumId)
            put("isFavorite", isFavorite)
            put("cipherMode", cipherMode)
            put("isDecoy", isDecoy)
            if (deletedAt != null) {
                put("deletedAt", deletedAt)
            }
            if (durationMs > 0L) {
                put("durationMs", durationMs)
            }
            if (tags.isNotEmpty()) {
                put("tags", JSONArray(tags))
            }
            if (notes.isNotEmpty()) {
                put("notes", notes)
            }
            if (wrappedFileKeyBase64 != null) {
                put("wrappedFileKey", wrappedFileKeyBase64)
            }
        }
    }
}
