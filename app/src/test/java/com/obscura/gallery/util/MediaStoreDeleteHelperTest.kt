package com.obscura.gallery.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaStoreDeleteHelperTest {

    @Test
    fun canonicalMediaStoreUriPreservedDirectly() {
        val canonical = "content://media/external/images/media/1000807248"
        assertTrue(MediaStoreDeleteHelper.isCanonicalMediaStoreUri(canonical))
        assertEquals(
            listOf(canonical),
            MediaStoreDeleteHelper.resolveCandidateMediaStoreUriStrings(canonical, "image/jpeg")
        )
    }

    @Test
    fun photoPickerImageUriResolvesToExternalImagesFirst() {
        val pickerUri = "content://media/picker/0/com.android.providers.media.photopicker/media/1000807248"
        assertFalse(MediaStoreDeleteHelper.isCanonicalMediaStoreUri(pickerUri))
        assertEquals(
            listOf(
                "content://media/external/images/media/1000807248",
                "content://media/external/video/media/1000807248",
                "content://media/external/file/1000807248"
            ),
            MediaStoreDeleteHelper.resolveCandidateMediaStoreUriStrings(pickerUri, "image/jpeg")
        )
    }

    @Test
    fun photoPickerGetContentVideoUriResolvesToExternalVideoFirst() {
        val pickerUri = "content://media/picker_get_content/0/com.android.providers.media.photopicker/media/4242"
        assertEquals(
            listOf(
                "content://media/external/video/media/4242",
                "content://media/external/images/media/4242",
                "content://media/external/file/4242"
            ),
            MediaStoreDeleteHelper.resolveCandidateMediaStoreUriStrings(pickerUri, "video/mp4")
        )
    }

    @Test
    fun cloudPickerUriIsIgnoredCleanly() {
        val cloudUri = "content://media/picker/0/com.google.android.apps.photos.cloudpicker/media/991122"
        assertEquals(
            emptyList<String>(),
            MediaStoreDeleteHelper.resolveCandidateMediaStoreUriStrings(cloudUri, "image/jpeg")
        )
    }

    @Test
    fun mediaDocumentsProviderUriResolvesImageAndVideoCandidates() {
        val docImage = "content://com.android.providers.media.documents/document/image%3A1000807248"
        assertEquals(
            listOf(
                "content://media/external/images/media/1000807248",
                "content://media/external/video/media/1000807248",
                "content://media/external/file/1000807248"
            ),
            MediaStoreDeleteHelper.resolveCandidateMediaStoreUriStrings(docImage)
        )

        val docVideo = "content://com.android.providers.media.documents/document/video%3A7788"
        assertEquals(
            listOf(
                "content://media/external/video/media/7788",
                "content://media/external/images/media/7788",
                "content://media/external/file/7788"
            ),
            MediaStoreDeleteHelper.resolveCandidateMediaStoreUriStrings(docVideo, documentId = "video:7788")
        )
    }
}
