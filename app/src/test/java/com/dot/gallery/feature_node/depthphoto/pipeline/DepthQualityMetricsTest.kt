package com.dot.gallery.feature_node.depthphoto.pipeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class DepthQualityMetricsTest {
    @Test fun matchingBlackWhiteAndNearFarEdgeScoresOne() {
        val image = DepthPreprocessing.fromSrgb8(2, 1, byteArrayOf(0, 0, 0, -1, -1, -1))
        val depth = NormalizedDepth(2, 1, floatArrayOf(0f, 1f), floatArrayOf(1f, 1f))

        val result = DepthQualityMetrics.edgeAlignment(image, depth)

        assertEquals(1f, result.score!!, 0f)
        assertEquals(1f, result.depthEdgeEnergy, 0f)
    }

    @Test fun depthEdgeWithoutRgbEdgeScoresZero() {
        val image = DepthPreprocessing.fromSrgb8(2, 1, byteArrayOf(100, 100, 100, 100, 100, 100))
        val depth = NormalizedDepth(2, 1, floatArrayOf(0f, 1f), floatArrayOf(1f, 1f))

        assertEquals(0f, DepthQualityMetrics.edgeAlignment(image, depth).score!!, 0f)
    }

    @Test fun flatDepthIsNotReportedAsAQualityScore() {
        val image = DepthPreprocessing.fromSrgb8(2, 1, byteArrayOf(0, 0, 0, -1, -1, -1))
        val depth = NormalizedDepth(2, 1, floatArrayOf(.5f, .5f), floatArrayOf(1f, 1f))

        assertNull(DepthQualityMetrics.edgeAlignment(image, depth).score)
    }

    @Test fun mismatchedCoordinatesAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            DepthQualityMetrics.edgeAlignment(
                DepthPreprocessing.fromSrgb8(2, 1, byteArrayOf(0, 0, 0, 0, 0, 0)),
                NormalizedDepth(1, 1, floatArrayOf(0f), floatArrayOf(1f)),
            )
        }
    }
}
