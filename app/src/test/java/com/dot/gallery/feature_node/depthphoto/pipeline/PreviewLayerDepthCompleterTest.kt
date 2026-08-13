package com.dot.gallery.feature_node.depthphoto.pipeline

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewLayerDepthCompleterTest {
    @Test fun combinesObservedOwnershipWithDisocclusionCoverageBeforeCompletion() = runBlocking {
        val layer = DepthLayer(
            id = "background",
            zOrder = 1,
            width = 3,
            height = 1,
            observedMask = booleanArrayOf(true, false, false),
            inverseDepth = floatArrayOf(.2f, .2f, .2f),
            confidence = floatArrayOf(.8f, .8f, .8f),
            bounds = NormalizedBounds(0f, 0f, 1f, 1f),
        )
        val result = PreviewLayerDepthCompleter().complete(
            LayerCompletionInput(
                image = DepthPreprocessing.fromSrgb8(3, 1, byteArrayOf(20, 20, 20, 40, 40, 40, 60, 60, 60)),
                layer = layer,
                disocclusionMask = DisocclusionMask(3, 1, booleanArrayOf(false, true, false), 1, 0),
                maximumGeneratedInverseDepth = .3f,
            ),
            DepthPhotoQualityProfile.PREVIEW,
        )

        assertEquals("background", result.id)
        assertEquals(1f, result.content.alpha[0], 0f)
        assertEquals(1f, result.content.alpha[1], 0f)
        assertEquals(0f, result.content.alpha[2], 0f)
        assertTrue(result.content.generatedMask[1])
        assertEquals(.4f, result.content.confidence[1], 0f)
    }

    @Test fun rejectsHighWithoutSilentPreviewFallback() {
        val input = LayerCompletionInput(
            image = DepthPreprocessing.fromSrgb8(1, 1, byteArrayOf(0, 0, 0)),
            layer = DepthLayer(
                id = "layer",
                zOrder = 0,
                width = 1,
                height = 1,
                observedMask = booleanArrayOf(true),
                inverseDepth = floatArrayOf(.5f),
                confidence = floatArrayOf(1f),
                bounds = NormalizedBounds(0f, 0f, 1f, 1f),
            ),
            disocclusionMask = DisocclusionMask(1, 1, booleanArrayOf(false), 0, 0),
            maximumGeneratedInverseDepth = 1f,
        )

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { PreviewLayerDepthCompleter().complete(input, DepthPhotoQualityProfile.HIGH) }
        }
    }

    @Test fun completesEveryPixelWhenBuildingTheFarSafetyBackdrop() = runBlocking {
        val layer = DepthLayer(
            id = "far", zOrder = 2, width = 3, height = 1,
            observedMask = booleanArrayOf(false, true, false),
            inverseDepth = floatArrayOf(.2f, .2f, .2f), confidence = floatArrayOf(.8f, .8f, .8f),
            bounds = NormalizedBounds(0f, 0f, 1f, 1f),
        )
        val result = PreviewLayerDepthCompleter().complete(
            LayerCompletionInput(
                image = DepthPreprocessing.fromSrgb8(3, 1, byteArrayOf(20, 20, 20, 40, 40, 40, 60, 60, 60)),
                layer = layer, disocclusionMask = DisocclusionMask(3, 1, booleanArrayOf(false, false, false), 0, 0),
                maximumGeneratedInverseDepth = .3f, coverEntireImage = true,
            ),
            DepthPhotoQualityProfile.PREVIEW,
        )

        assertTrue(result.content.alpha.all { it == 1f })
        assertTrue(result.content.generatedMask[0] && result.content.generatedMask[2])
        assertEquals(NormalizedBounds(0f, 0f, 1f, 1f), result.bounds)
    }
}
