package com.obscura.gallery.util

import android.net.Uri
import java.net.URI
import java.net.URLDecoder

/**
 * Resolves canonical MediaStore content URIs from Android Photo Picker and MediaDocumentsProvider
 * URIs so `MediaStore.createDeleteRequest` can remove originals on Android 11+ (Move Mode).
 */
object MediaStoreDeleteHelper {

    const val MEDIA_AUTHORITY = "media"
    const val PHOTO_PICKER_AUTHORITY = "com.android.providers.media.photopicker"
    const val MEDIA_DOCUMENTS_AUTHORITY = "com.android.providers.media.documents"

    fun isCanonicalMediaStoreUri(uriString: String): Boolean {
        val parsed = runCatching { URI(uriString) }.getOrNull() ?: return false
        if (parsed.scheme != "content" || parsed.authority != MEDIA_AUTHORITY) return false
        val path = parsed.path ?: return false
        return path.startsWith("/external/images/media/") ||
            path.startsWith("/external/video/media/") ||
            path.startsWith("/external/audio/media/") ||
            path.startsWith("/external/file/")
    }

    /**
     * Pure JVM-testable candidate resolver returning canonical MediaStore URI strings ordered by
     * likelihood from [mimeType], [uriString], and optional SAF [documentId].
     */
    fun resolveCandidateMediaStoreUriStrings(
        uriString: String,
        mimeType: String? = null,
        documentId: String? = null
    ): List<String> {
        val out = LinkedHashSet<String>()
        if (isCanonicalMediaStoreUri(uriString)) {
            out.add(uriString)
            return out.toList()
        }

        val parsed = runCatching { URI(uriString) }.getOrNull() ?: return emptyList()
        if (parsed.scheme != "content") return emptyList()

        val authority = parsed.authority.orEmpty()
        val rawPath = parsed.path.orEmpty()
        val segments = rawPath.split('/').filter { it.isNotEmpty() }

        // Case 1: MediaDocumentsProvider ("image:1000807248", "video:1000807248", etc.)
        if (authority == MEDIA_DOCUMENTS_AUTHORITY) {
            val effectiveDocId = documentId ?: extractDocumentIdFromPath(segments)
            if (!effectiveDocId.isNullOrBlank()) {
                val colonIdx = effectiveDocId.indexOf(':')
                if (colonIdx > 0 && colonIdx < effectiveDocId.length - 1) {
                    val kind = effectiveDocId.substring(0, colonIdx).lowercase()
                    val id = effectiveDocId.substring(colonIdx + 1).toLongOrNull()
                    if (id != null && id > 0) {
                        addOrderedCandidatesForId(out, id, kind, mimeType)
                    }
                }
            }
            return out.toList()
        }

        // Case 2: Android Photo Picker URIs
        // e.g. content://media/picker/0/com.android.providers.media.photopicker/media/1000807248
        //      content://media/picker_get_content/0/com.android.providers.media.photopicker/media/1000807248
        //      content://com.android.providers.media.photopicker/media/1000807248
        val isMediaPicker = authority == MEDIA_AUTHORITY &&
            (segments.firstOrNull() == "picker" || segments.firstOrNull() == "picker_get_content")
        val isStandalonePicker = authority == PHOTO_PICKER_AUTHORITY
        if (isMediaPicker || isStandalonePicker) {
            val containsCloudProvider = segments.any { it.contains("cloud", ignoreCase = true) }
            val hasLocalPickerOrPlain = !containsCloudProvider && (
                isStandalonePicker ||
                    segments.contains(PHOTO_PICKER_AUTHORITY) ||
                    (segments.size >= 2 && segments[segments.size - 2] == "media")
                )
            if (hasLocalPickerOrPlain && segments.size >= 2 && segments[segments.size - 2] == "media") {
                val id = segments.last().toLongOrNull()
                if (id != null && id > 0) {
                    addOrderedCandidatesForId(out, id, kindHint = null, mimeType = mimeType)
                }
            }
        }

        return out.toList()
    }

    fun resolveCandidateMediaStoreUris(
        uri: Uri,
        mimeType: String? = null,
        documentId: String? = null
    ): List<Uri> {
        return resolveCandidateMediaStoreUriStrings(uri.toString(), mimeType, documentId)
            .mapNotNull { runCatching { Uri.parse(it) }.getOrNull() }
    }

    private fun extractDocumentIdFromPath(segments: List<String>): String? {
        if (segments.size < 2) return null
        val idx = segments.lastIndexOf("document")
        if (idx < 0 || idx + 1 >= segments.size) return null
        return runCatching { URLDecoder.decode(segments[idx + 1], "UTF-8") }.getOrNull()
    }

    private fun addOrderedCandidatesForId(
        out: MutableSet<String>,
        id: Long,
        kindHint: String?,
        mimeType: String?
    ) {
        val normalizedKind = when {
            kindHint == "image" -> "image"
            kindHint == "video" -> "video"
            kindHint == "audio" -> "audio"
            mimeType?.startsWith("video/", ignoreCase = true) == true -> "video"
            mimeType?.startsWith("audio/", ignoreCase = true) == true -> "audio"
            mimeType?.startsWith("image/", ignoreCase = true) == true -> "image"
            else -> "image"
        }

        when (normalizedKind) {
            "video" -> {
                out.add("content://media/external/video/media/$id")
                out.add("content://media/external/images/media/$id")
                out.add("content://media/external/file/$id")
            }
            "audio" -> {
                out.add("content://media/external/audio/media/$id")
                out.add("content://media/external/file/$id")
            }
            else -> {
                out.add("content://media/external/images/media/$id")
                out.add("content://media/external/video/media/$id")
                out.add("content://media/external/file/$id")
            }
        }
    }
}
