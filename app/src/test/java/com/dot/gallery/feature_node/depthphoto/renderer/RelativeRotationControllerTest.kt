package com.dot.gallery.feature_node.depthphoto.renderer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class RelativeRotationControllerTest {
    @Test fun referenceQuaternionMakesStationaryPoseZero() {
        val controller = RelativeRotationController()
        controller.onRotation(yaw(0f), 1L)
        controller.onRotation(yaw(0f), 20_000_000L)
        assertEquals(CameraTranslation(0f, 0f), controller.translationAt(20_000_000L))
    }

    @Test fun relativeYawIsBoundedAndDoesNotUseEulerSubtraction() {
        val controller = RelativeRotationController()
        controller.onRotation(yaw(179f), 1L)
        controller.onRotation(yaw(-179f), 2_000_000_000L)
        // Crossing the +/-180 degree representation boundary is a two-degree motion.
        assertTrue(kotlin.math.abs(controller.translationAt(2_000_000_000L).x) < .012f)
    }

    @Test fun touchWinsThenSmoothlyHandsBackToSensor() {
        val controller = RelativeRotationController()
        controller.onRotation(yaw(0f), 1L)
        controller.onRotation(yaw(5f), 1_000_000_000L)
        controller.beginTouch(CameraTranslation(.01f, 0f))
        controller.updateTouch(CameraTranslation(-.015f, .005f))
        assertEquals(CameraTranslation(-.015f, .005f), controller.translationAt(1_000_000_000L))
        controller.endTouch(1_000_000_000L)
        assertEquals(CameraTranslation(-.015f, .005f), controller.translationAt(1_000_000_000L))
        assertTrue(controller.translationAt(1_200_000_000L).x > -.015f)
    }

    @Test fun disabledMotionReturnsCenterPose() {
        val controller = RelativeRotationController()
        controller.onRotation(yaw(0f), 1L); controller.onRotation(yaw(5f), 1_000_000_000L)
        controller.enabled = false
        assertEquals(CameraTranslation(0f, 0f), controller.translationAt(1_000_000_000L))
    }

    @Test fun longPressRecenteringClearsActiveTouchAndUsesNextSensorPoseAsReference() {
        val controller = RelativeRotationController()
        controller.onRotation(yaw(0f), 1L)
        controller.beginTouch(CameraTranslation(0f, 0f))
        controller.updateTouch(CameraTranslation(.2f, -.2f))

        // Mirrors the long-press action used by DepthPhotoLayeredSurface.
        controller.recenter()
        controller.updateTouch(CameraTranslation(0f, 0f))
        assertEquals(CameraTranslation(0f, 0f), controller.translationAt(1_000_000_000L))

        controller.endTouch(1_000_000_000L)
        controller.onRotation(yaw(8f), 1_100_000_000L)
        assertEquals(CameraTranslation(0f, 0f), controller.translationAt(1_300_000_000L))
    }

    private fun yaw(degrees: Float): RotationQuaternion {
        val radians = Math.toRadians(degrees.toDouble()).toFloat() / 2f
        return RotationQuaternion(0f, sin(radians), 0f, cos(radians))
    }
}
