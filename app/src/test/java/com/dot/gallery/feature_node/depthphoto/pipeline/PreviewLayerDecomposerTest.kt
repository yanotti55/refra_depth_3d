package com.dot.gallery.feature_node.depthphoto.pipeline

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewLayerDecomposerTest {
    private val decomposer = PreviewLayerDecomposer()

    @Test fun depthDiscontinuitiesProduceOrderedAcyclicPreviewLayers() = runBlocking {
        val image = image(6, 1, IntArray(6) { 80 })
        val depth = depth(.1f, .1f, .5f, .5f, .9f, .9f)

        val result = decomposer.decompose(image, depth, DepthPhotoQualityProfile.PREVIEW)

        assertEquals(3, result.layers.size)
        assertEquals(listOf(0, 1, 2), result.layers.map { it.zOrder })
        assertTrue(result.layers[0].observedMask[4])
        assertTrue(result.layers[0].observedMask[5])
        assertEquals(2, result.occlusionGraph.relations.size)
        assertEquals("preview-layer-0", result.occlusionGraph.relations[0].foregroundLayerId)
        assertEquals("preview-layer-1", result.occlusionGraph.relations[0].backgroundLayerId)
        assertEquals(6, result.layers.sumOf { layer -> layer.observedMask.count { it } })
    }

    @Test fun rgbEdgeSeparatesOtherwiseContinuousDepthRegions() = runBlocking {
        val image = image(4, 1, intArrayOf(0, 0, 255, 255))
        val depth = depth(.5f, .5f, .5f, .5f)

        val result = decomposer.decompose(image, depth, DepthPhotoQualityProfile.PREVIEW)

        assertEquals(2, result.layers.size)
        assertTrue(result.layers.all { it.observedMask.count { pixel -> pixel } == 2 })
    }

    @Test fun smallConnectedRegionsAreMergedToPreviewLayerLimit() = runBlocking {
        val image = image(7, 1, IntArray(7) { 80 })
        val depth = depth(.1f, .1f, .4f, .4f, .7f, .7f, .95f)

        val result = decomposer.decompose(image, depth, DepthPhotoQualityProfile.PREVIEW)

        assertEquals(3, result.layers.size)
        assertEquals(7, result.layers.sumOf { layer -> layer.observedMask.count { it } })
    }

    @Test fun repeatedInputKeepsLayerOwnershipStable() = runBlocking {
        val image = image(6, 1, intArrayOf(0, 0, 120, 120, 255, 255))
        val depth = depth(.1f, .1f, .5f, .5f, .9f, .9f)

        val first = decomposer.decompose(image, depth, DepthPhotoQualityProfile.PREVIEW)
        val second = decomposer.decompose(image, depth, DepthPhotoQualityProfile.PREVIEW)

        assertEquals(first.occlusionGraph, second.occlusionGraph)
        first.layers.zip(second.layers).forEach { (firstLayer, secondLayer) ->
            assertTrue(firstLayer.observedMask.contentEquals(secondLayer.observedMask))
            assertEquals(firstLayer.bounds, secondLayer.bounds)
        }
    }

    @Test fun highProfileIsExplicitlyUnsupported() {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                decomposer.decompose(image(1, 1, intArrayOf(0)), depth(.5f), DepthPhotoQualityProfile.HIGH)
            }
        }
    }

    private fun image(width: Int, height: Int, grays: IntArray): NormalizedImage =
        DepthPreprocessing.fromSrgb8(
            width,
            height,
            ByteArray(grays.size * NormalizedImage.CHANNEL_COUNT) { index -> grays[index / 3].toByte() },
        )

    private fun depth(vararg values: Float) = NormalizedDepth(
        width = values.size,
        height = 1,
        inverseDepth = values,
        confidence = FloatArray(values.size) { 1f },
    )
}
