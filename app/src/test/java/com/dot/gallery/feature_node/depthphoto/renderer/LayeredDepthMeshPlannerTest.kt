package com.dot.gallery.feature_node.depthphoto.renderer

import com.dot.gallery.feature_node.depthphoto.pipeline.LayeredDepthBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayeredDepthMeshPlannerTest {
    @Test fun plansMeshInsideExpandedLayerBounds() {
        val plan = LayeredDepthMeshPlanner.create(
            LayeredDepthMeshPlanner.Input(
                width = 4,
                height = 2,
                bounds = LayeredDepthBounds(.25f, 0f, .75f, 1f),
                inverseDepth = FloatArray(8) { .5f },
                alpha = FloatArray(8) { 1f },
                gridLongAxis = 4,
            ),
        )

        assertEquals(2, plan.columns)
        assertEquals(2, plan.rows)
        assertEquals(6, plan.indices.size)
        // The camera faces the image from +Z, so larger inverse depth must
        // displace a vertex toward +Z to create visible foreground parallax.
        assertEquals(.275f, plan.vertices[2], .0001f)
        assertEquals(.275f, plan.vertices[LayerMeshFactory.FLOATS_PER_VERTEX + 2], .0001f)
    }

    @Test fun discardsTrianglesAcrossTransparentAndLargeDepthGaps() {
        val transparent = LayeredDepthMeshPlanner.create(
            LayeredDepthMeshPlanner.Input(2, 2, LayeredDepthBounds(0f, 0f, 1f, 1f), FloatArray(4) { .5f }, floatArrayOf(1f, 0f, 1f, 1f), gridLongAxis = 2),
        )
        val discontinuous = LayeredDepthMeshPlanner.create(
            LayeredDepthMeshPlanner.Input(2, 2, LayeredDepthBounds(0f, 0f, 1f, 1f), floatArrayOf(0f, 1f, 0f, 1f), FloatArray(4) { 1f }, gridLongAxis = 2, maximumDepthGap = .1f),
        )

        assertTrue(transparent.indices.size < 6)
        assertEquals(0, discontinuous.indices.size)
    }
}
