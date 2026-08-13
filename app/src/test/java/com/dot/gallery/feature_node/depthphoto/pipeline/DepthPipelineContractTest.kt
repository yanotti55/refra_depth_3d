package com.dot.gallery.feature_node.depthphoto.pipeline

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DepthPipelineContractTest {
    @Test fun srgbInputAndNchwPreprocessingAreDeterministic() {
        val image = DepthPreprocessing.fromSrgb8(2, 1, byteArrayOf(0, 127, -1, -1, 0, 127))
        assertArrayEquals(floatArrayOf(0f, 127f / 255f, 1f, 1f, 0f, 127f / 255f), image.sRgb, 0f)
        val tensor = DepthPreprocessing.imageNetNchw(image)
        assertEquals((0f - .485f) / .229f, tensor[0], 0.00001f)
        assertEquals((1f - .485f) / .229f, tensor[1], 0.00001f)
        assertEquals((127f / 255f - .456f) / .224f, tensor[2], 0.00001f)
    }

    @Test fun dimensionsRoundUpToModelStrideWithoutCropping() {
        assertEquals(518, DepthPreprocessing.alignedDimension(518))
        assertEquals(532, DepthPreprocessing.alignedDimension(519))
    }

    @Test fun depthAnythingResizeMatchesPinnedLowerBoundAspectPolicy() {
        assertEquals(InputSize(686, 518), DepthPreprocessing.depthAnythingV2InputSize(260, 195))
        assertEquals(InputSize(518, 686), DepthPreprocessing.depthAnythingV2InputSize(195, 260))
        assertEquals(InputSize(518, 518), DepthPreprocessing.depthAnythingV2InputSize(518, 518))
    }

    @Test fun normalizerMakesLargerNearValuesInverseDepth() {
        val result = DepthNormalization.normalize(RawDepthEstimate(3, 1, floatArrayOf(0f, 5f, 10f)), RawDepthDirection.LARGER_IS_NEARER, 0f, 1f)
        assertArrayEquals(floatArrayOf(0f, .5f, 1f), result.inverseDepth, 0f)
        assertArrayEquals(floatArrayOf(1f, 1f, 1f), result.confidence, 0f)
    }

    @Test fun normalizerInvertsFartherDirectionAndRejectsInvalidValues() {
        val result = DepthNormalization.normalize(RawDepthEstimate(2, 1, floatArrayOf(0f, 10f)), RawDepthDirection.LARGER_IS_FARTHER, 0f, 1f)
        assertArrayEquals(floatArrayOf(1f, 0f), result.inverseDepth, 0f)
        assertThrows(InvalidDepthEstimateException::class.java) {
            DepthNormalization.normalize(RawDepthEstimate(2, 1, floatArrayOf(Float.NaN, 1f)), RawDepthDirection.LARGER_IS_NEARER)
        }
        assertThrows(InvalidDepthEstimateException::class.java) {
            DepthNormalization.normalize(RawDepthEstimate(2, 1, floatArrayOf(1f, 1f)), RawDepthDirection.LARGER_IS_NEARER)
        }
        assertThrows(InvalidDepthEstimateException::class.java) {
            DepthNormalization.normalize(RawDepthEstimate(2, 1, floatArrayOf(0f, 1f)), RawDepthDirection.UNKNOWN)
        }
    }

    @Test fun selectedCandidatePinsItsLocallyVerifiedPreviewArtifact() {
        val descriptor = DepthAnythingV2SmallCandidate.descriptor
        assertEquals("a0a8cbee1915ec139efd02bb5703572ff1a3f585d6ee6e64ad368ffbd2eba19e", descriptor.artifactSha256)
        assertEquals(RawDepthDirection.LARGER_IS_NEARER, descriptor.rawDepthDirection)
    }
}
