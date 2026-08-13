package com.dot.gallery.feature_node.depthphoto.pipeline

import androidx.work.workDataOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DepthPhotoGenerationWorkDataTest {
    private val hash = "a".repeat(64)

    @Test fun roundTripsStablePreviewRequestAndDedupeName() {
        val request = DepthPhotoGenerationWorkData("content://media/42", "source", hash, "b".repeat(64))
        assertEquals(request, DepthPhotoGenerationWorkData.from(request.toData()))
        assertEquals("DepthPhoto_${hash}_PREVIEW", request.uniqueWorkName())
    }

    @Test fun rejectsMissingOrUnknownPersistedFields() {
        assertNull(DepthPhotoGenerationWorkData.from(workDataOf(DepthPhotoGenerationWorkData.KEY_MEDIA_URI to "content://x")))
        assertNull(DepthPhotoGenerationWorkData.from(workDataOf(
            DepthPhotoGenerationWorkData.KEY_MEDIA_URI to "content://x",
            DepthPhotoGenerationWorkData.KEY_SOURCE_FINGERPRINT to "source",
            DepthPhotoGenerationWorkData.KEY_CACHE_KEY to hash,
            DepthPhotoGenerationWorkData.KEY_PIPELINE_CONFIGURATION_HASH to hash,
            DepthPhotoGenerationWorkData.KEY_PROFILE to "UNKNOWN",
        )))
    }
}
