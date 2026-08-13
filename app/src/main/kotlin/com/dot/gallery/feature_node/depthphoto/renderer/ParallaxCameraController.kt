package com.dot.gallery.feature_node.depthphoto.renderer

class ParallaxCameraController(maxTranslation: Float = DEFAULT_MAX_TRANSLATION) {
    private val limit = maxTranslation.coerceIn(0f, ABSOLUTE_MAX_TRANSLATION)
    fun clamp(x: Float, y: Float) = CameraTranslation(x.coerceIn(-limit, limit), y.coerceIn(-limit, limit))
    fun sweepPose(frame: Int): CameraTranslation {
        require(frame in 0 until SWEEP_FRAME_COUNT)
        val x = when (frame) {
            in 0..20 -> lerp(0f, -limit, frame / 20f)
            in 21..40 -> lerp(-limit, 0f, (frame - 20) / 20f)
            in 41..60 -> lerp(0f, limit, (frame - 40) / 20f)
            else -> lerp(limit, 0f, (frame - 60) / 20f)
        }
        return CameraTranslation(x, 0f)
    }
    private fun lerp(start: Float, end: Float, fraction: Float) = start + (end - start) * fraction
    companion object {
        const val SWEEP_FRAME_COUNT = 81
        // One full-width or full-height drag maps directly to this amount. Keeping
        // X and Y identical makes the requested 20% range predictable to operate.
        const val DEFAULT_MAX_TRANSLATION = .20f
        const val ABSOLUTE_MAX_TRANSLATION = .20f
        /** A short horizontal drag should still reach the supported view range comfortably. */
        const val HORIZONTAL_TOUCH_DRAG_MULTIPLIER = 3f
        /** Vertical parallax needs a stronger response to be clearly perceptible. */
        const val VERTICAL_TOUCH_DRAG_MULTIPLIER = 6f
    }
}
