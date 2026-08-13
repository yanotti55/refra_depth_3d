package com.dot.gallery.feature_node.depthphoto.pipeline

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DepthVisualizationTest {
    @Test fun inverseDepthUsesWhiteNearAndOpaqueSrgbPixels() {
        val depth = NormalizedDepth(
            width = 3,
            height = 1,
            inverseDepth = floatArrayOf(0f, .5f, 1f),
            confidence = floatArrayOf(1f, 1f, 1f),
        )

        assertArrayEquals(
            intArrayOf(0xff000000.toInt(), 0xff7f7f7f.toInt(), 0xffffffff.toInt()),
            DepthVisualization.inverseDepthWhiteNear(depth).argb,
        )
    }

    @Test fun confidenceUsesWhiteForObservedAndBlackForUnknown() {
        val depth = NormalizedDepth(
            width = 2,
            height = 1,
            inverseDepth = floatArrayOf(0f, 1f),
            confidence = floatArrayOf(0f, 1f),
        )

        assertArrayEquals(
            intArrayOf(0xff000000.toInt(), 0xffffffff.toInt()),
            DepthVisualization.confidenceWhiteHigh(depth).argb,
        )
    }

    @Test fun visualizationRejectsNonLinearOrNonFiniteValues() {
        val invalid = NormalizedDepth(
            width = 1,
            height = 1,
            inverseDepth = floatArrayOf(Float.NaN),
            confidence = floatArrayOf(1f),
        )

        assertThrows(IllegalArgumentException::class.java) {
            DepthVisualization.inverseDepthWhiteNear(invalid)
        }
    }
}
