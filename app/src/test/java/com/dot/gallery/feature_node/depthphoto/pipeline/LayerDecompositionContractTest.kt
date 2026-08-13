package com.dot.gallery.feature_node.depthphoto.pipeline

import org.junit.Assert.assertThrows
import org.junit.Test

class LayerDecompositionContractTest {
    @Test fun acceptsAcyclicForegroundToBackgroundGraph() {
        LayerDecomposition(
            layers = listOf(layer("near", 0), layer("far", 1)),
            occlusionGraph = OcclusionGraph(listOf(OcclusionRelation("near", "far", .9f))),
        )
    }

    @Test fun rejectsIndirectOcclusionCycles() {
        assertThrows(IllegalStateException::class.java) {
            LayerDecomposition(
                layers = listOf(layer("near", 0), layer("middle", 1), layer("far", 2)),
                occlusionGraph = OcclusionGraph(
                    listOf(
                        OcclusionRelation("near", "middle", 1f),
                        OcclusionRelation("middle", "far", 1f),
                        OcclusionRelation("far", "near", .1f),
                    ),
                ),
            )
        }
    }

    @Test fun rejectsRelationsToUnknownLayers() {
        assertThrows(IllegalArgumentException::class.java) {
            LayerDecomposition(
                layers = listOf(layer("near", 0)),
                occlusionGraph = OcclusionGraph(listOf(OcclusionRelation("near", "missing", .5f))),
            )
        }
    }

    @Test fun rejectsDuplicateLayerOrdersAndInvalidBounds() {
        assertThrows(IllegalArgumentException::class.java) {
            LayerDecomposition(
                layers = listOf(layer("near", 0), layer("far", 0)),
                occlusionGraph = OcclusionGraph(emptyList()),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            NormalizedBounds(0f, 0f, 0f, 1f)
        }
    }

    private fun layer(id: String, zOrder: Int) = DepthLayer(
        id = id,
        zOrder = zOrder,
        width = 1,
        height = 1,
        observedMask = booleanArrayOf(true),
        inverseDepth = floatArrayOf(1f),
        confidence = floatArrayOf(1f),
        bounds = NormalizedBounds(0f, 0f, 1f, 1f),
    )
}
