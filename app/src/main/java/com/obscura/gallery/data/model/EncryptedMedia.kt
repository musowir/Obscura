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
        const val MAX_SNAPSHOT_JSON_CHARS = 16_000_000
        const val MAX_CATALOG_ENTRIES = 100_000
        const val MAX_JSON_DEPTH = 16

        fun parseTags(raw: String): List<String> {
            return raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        }

        fun serializeTags(tags: List<String>): String {
            return tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(",")
        }

        /**
         * Validates raw catalog snapshot JSON length and structural nesting before [JSONArray] parsing (A8).
         */
        fun validateSnapshotJsonStructure(rawJson: String) {
            require(rawJson.length <= MAX_SNAPSHOT_JSON_CHARS) { "Catalog snapshot exceeds maximum size" }
            val trimmed = rawJson.trimStart()
            require(trimmed.startsWith("[")) { "Catalog snapshot must start with '['" }
            var depth = 0
            var inString = false
            var escaped = false
            for (ch in trimmed) {
                if (escaped) {
                    escaped = false
                    continue
                }
                if (inString) {
                    if (ch == '\\') {
                        escaped = true
                    } else if (ch == '"') {
                        inString = false
                    }
                    continue
                }
                when (ch) {
                    '"' -> inString = true
                    '[', '{' -> {
                        depth++
                        require(depth <= MAX_JSON_DEPTH) { "Catalog snapshot nesting exceeds depth limit" }
                    }
                    ']', '}' -> {
                        depth--
                        require(depth >= 0) { "Unbalanced JSON brackets in catalog snapshot" }
                    }
                }
            }
            require(!inString && depth == 0) { "Unterminated JSON structure in catalog snapshot" }
        }

        fun parseCatalogSnapshotJson(rawJson: String): List<EncryptedMedia> {
            validateSnapshotJsonStructure(rawJson)
            val array = JSONArray(rawJson)
            require(array.length() <= MAX_CATALOG_ENTRIES) { "Catalog entry count exceeds limit: ${array.length()}" }
            val list = ArrayList<EncryptedMedia>(minOf(array.length(), 1024))
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i)
                    ?: throw IllegalArgumentException("Catalog entry #$i is not a JSON object")
                list.add(fromJson(obj))
            }
            return list
        }

        fun fromJson(json: JSONObject): EncryptedMedia {
            val id = json.optString("id", "").trim()
            val blobFileName = json.optString("blobFileName", "").trim()
            require(id.isNotEmpty() && blobFileName.isNotEmpty()) { "Catalog record missing id or blobFileName" }
            val parsedTags = mutableListOf<String>()
            val jsonTags = json.optJSONArray("tags")
            if (jsonTags != null) {
                val tagCap = minOf(jsonTags.length(), 256)
                for (i in 0 until tagCap) {
                    val tag = jsonTags.optString(i, "").trim()
                    if (tag.isNotEmpty()) parsedTags.add(tag)
                }
            }
            return EncryptedMedia(
                id = id,
                blobFileName = blobFileName,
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
                    json.optString("wrappedFileKey", "")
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
