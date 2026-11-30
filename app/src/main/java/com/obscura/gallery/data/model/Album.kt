package com.obscura.gallery.data.model

import org.json.JSONObject

/**
 * Album entity representing custom and system-defined media collections.
 */
data class Album(
    val id: String,
    val name: String,
    val coverMediaId: String? = null,
    val itemCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val isSystem: Boolean = false,
    val isDecoy: Boolean = false
) {
    companion object {
        fun fromJson(json: JSONObject): Album {
            return Album(
                id = json.getString("id"),
                name = json.getString("name"),
                coverMediaId = if (json.has("coverMediaId") && !json.isNull("coverMediaId")) json.getString("coverMediaId") else null,
                itemCount = json.optInt("itemCount", 0),
                createdAt = json.optLong("createdAt", System.currentTimeMillis()),
                isSystem = json.optBoolean("isSystem", false),
                isDecoy = json.optBoolean("isDecoy", false)
            )
        }
    }

    fun toJson(): JSONObject {
        return JSONObject().apply {
            put("id", id)
            put("name", name)
            put("coverMediaId", coverMediaId)
            put("itemCount", itemCount)
            put("createdAt", createdAt)
            put("isSystem", isSystem)
            put("isDecoy", isDecoy)
        }
    }
}
