package com.dot.gallery.feature_node.depthphoto.renderer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DepthPhotoPrototypeTest {
    @Test fun gridHasExpectedVerticesIndicesAndBounds() {
        val mesh = LayerMeshFactory.create(3, 2, 2f)
        assertEquals(30, mesh.vertices.size); assertEquals(12, mesh.indices.size)
        assertEquals(-1f, mesh.vertices[0]); assertEquals(.5f, mesh.vertices[1]); assertTrue(mesh.indices.all { it in 0 until 6 })
    }
    @Test fun sweepIsDeterministicAndVisitsAllExtremes() {
        val controller = ParallaxCameraController(.02f)
        assertEquals(0f, controller.sweepPose(0).x); assertEquals(-.02f, controller.sweepPose(20).x)
        assertEquals(0f, controller.sweepPose(40).x); assertEquals(.02f, controller.sweepPose(60).x); assertEquals(0f, controller.sweepPose(80).x)
    }
    @Test fun cameraTranslationIsConservativelyClamped() { assertEquals(CameraTranslation(.02f, -.02f), ParallaxCameraController(.02f).clamp(1f, -1f)) }
    @Test fun sweepHasExactly81TimestampedFrames() {
        val frames = DeterministicRenderSweep(ParallaxCameraController(.02f)).frames()
        assertEquals(81, frames.size); assertEquals(0L, frames.first().frameTimeNanos)
        assertEquals(80L * DeterministicRenderSweep.DEFAULT_FRAME_INTERVAL_NANOS, frames.last().frameTimeNanos)
        assertEquals(-.02f, frames[20].translation.x); assertEquals(.02f, frames[60].translation.x)
    }
    @Test fun resourcesCloseInReverseCreationOrder() {
        val order = mutableListOf<Int>(); FilamentResourceRegistry().use { registry -> registry.register { order += 1 }; registry.register { order += 2 }; registry.register { order += 3 } }
        assertArrayEquals(intArrayOf(3, 2, 1), order.toIntArray())
    }
}
