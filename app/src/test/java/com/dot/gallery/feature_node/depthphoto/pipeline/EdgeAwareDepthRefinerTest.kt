package com.dot.gallery.feature_node.depthphoto.pipeline

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeAwareDepthRefinerTest {
    private val refiner = EdgeAwareDepthRefiner(colorSigma = .08f)

    @Test fun strongRgbEdgePreventsDepthBleeding() = runBlocking {
        val image = DepthPreprocessing.fromSrgb8(3, 1, byteArrayOf(0, 0, 0, 0, 0, 0, -1, -1, -1))
        val depth = NormalizedDepth(3, 1, floatArrayOf(0f, 0f, 1f), floatArrayOf(1f, 1f, 1f))

        val result = refiner.refine(image, depth, DepthPhotoQualityProfile.PREVIEW)

        assertEquals(0f, result.inverseDepth[1], .0001f)
        assertArrayEquals(depth.confidence, result.confidence, 0f)
    }

    @Test fun uniformRgbPermitsNoiseSmoothing() = runBlocking {
        val image = DepthPreprocessing.fromSrgb8(3, 1, byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0))
        val depth = NormalizedDepth(3, 1, floatArrayOf(0f, 0f, 1f), floatArrayOf(1f, 1f, 1f))

        val result = refiner.refine(image, depth, DepthPhotoQualityProfile.PREVIEW)

        assertTrue(result.inverseDepth[1] > 0f)
        assertTrue(result.inverseDepth[1] < .5f)
    }

    @Test fun zeroConfidenceDoesNotInventAReplacementValue() = runBlocking {
        val image = DepthPreprocessing.fromSrgb8(1, 1, byteArrayOf(0, 0, 0))
        val depth = NormalizedDepth(1, 1, floatArrayOf(.4f), floatArrayOf(0f))

        val result = refiner.refine(image, depth, DepthPhotoQualityProfile.PREVIEW)

        assertArrayEquals(floatArrayOf(.4f), result.inverseDepth, 0f)
    }

    @Test fun mismatchedCoordinatesAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                refiner.refine(
                    DepthPreprocessing.fromSrgb8(2, 1, byteArrayOf(0, 0, 0, 0, 0, 0)),
                    NormalizedDepth(1, 1, floatArrayOf(0f), floatArrayOf(1f)),
                    DepthPhotoQualityProfile.PREVIEW,
                )
            }
        }
    }

    @Test fun highProfileIsNotSilentlyDowngradedToPreview() {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                refiner.refine(
                    DepthPreprocessing.fromSrgb8(1, 1, byteArrayOf(0, 0, 0)),
                    NormalizedDepth(1, 1, floatArrayOf(0f), floatArrayOf(1f)),
                    DepthPhotoQualityProfile.HIGH,
                )
            }
        }
    }
}
