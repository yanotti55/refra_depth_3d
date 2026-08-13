package com.dot.gallery.feature_node.depthphoto.pipeline

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NearestObservedBackgroundInpainterTest {
    private val inpainter = NearestObservedBackgroundInpainter()

    @Test fun fillsRgbAlphaDepthAndReducedConfidenceFromNearestObservedPixel() = runBlocking {
        val input = LayerInpaintingInput(
            image = DepthPreprocessing.fromSrgb8(3, 1, byteArrayOf(0, 0, 0, 100, 100, 100, -1, -1, -1)),
            observedMask = booleanArrayOf(true, false, true),
            requiredMask = booleanArrayOf(true, true, true),
            inverseDepth = floatArrayOf(.2f, .8f, .9f),
            confidence = floatArrayOf(.8f, 1f, 1f),
            maximumGeneratedInverseDepth = .4f,
        )

        val result = inpainter.inpaint(input, DepthPhotoQualityProfile.PREVIEW)

        assertTrue(result.generatedMask[1])
        assertEquals(0f, result.premultipliedSrgb[3], 0f)
        assertEquals(1f, result.alpha[1], 0f)
        assertEquals(.2f, result.inverseDepth[1], 0f)
        assertEquals(.4f, result.confidence[1], 0f)
        assertEquals(.9f, result.inverseDepth[2], 0f)
    }

    @Test fun rejectsUnsupportedProfilesAndMissingObservedSource() {
        val empty = LayerInpaintingInput(
            image = DepthPreprocessing.fromSrgb8(1, 1, byteArrayOf(0, 0, 0)),
            observedMask = booleanArrayOf(false),
            requiredMask = booleanArrayOf(true),
            inverseDepth = floatArrayOf(.5f),
            confidence = floatArrayOf(1f),
            maximumGeneratedInverseDepth = 1f,
        )
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { inpainter.inpaint(empty, DepthPhotoQualityProfile.PREVIEW) }
        }
        val observed = empty.copy(observedMask = booleanArrayOf(true))
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { inpainter.inpaint(observed, DepthPhotoQualityProfile.HIGH) }
        }
    }
}
