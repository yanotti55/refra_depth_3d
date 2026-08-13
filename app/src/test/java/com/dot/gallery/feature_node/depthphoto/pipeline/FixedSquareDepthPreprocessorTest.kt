package com.dot.gallery.feature_node.depthphoto.pipeline

import org.junit.Assert.assertEquals
import org.junit.Test

class FixedSquareDepthPreprocessorTest {
    @Test fun landscapeInputIsLetterboxedWithoutAspectDistortion() {
        val prepared = FixedSquareDepthPreprocessor.prepare(
            NormalizedImage(260, 195, FloatArray(260 * 195 * 3) { .5f }),
        )

        assertEquals(518, prepared.contentWidth)
        assertEquals(389, prepared.contentHeight)
        assertEquals(0, prepared.offsetX)
        assertEquals(64, prepared.offsetY)
        assertEquals(3 * 518 * 518, prepared.nchw.size)
    }

    @Test fun restoreMapsConstantSquareDepthToEverySourcePixel() {
        val prepared = FixedSquareDepthPreprocessor.prepare(
            NormalizedImage(3, 2, FloatArray(3 * 2 * 3) { .25f }),
        )
        val restored = FixedSquareDepthPreprocessor.restoreDepth(
            FloatArray(518 * 518) { .75f },
            prepared,
        )

        assertEquals(6, restored.size)
        restored.forEach { assertEquals(.75f, it, 0f) }
    }
}
