package com.dot.gallery.feature_node.depthphoto.renderer

/** Sensor-independent Gate 1 sweep; callers capture the surface after each frame. */
class DeterministicRenderSweep(
    private val camera: ParallaxCameraController = ParallaxCameraController(),
    private val frameIntervalNanos: Long = DEFAULT_FRAME_INTERVAL_NANOS,
) {
    init { require(frameIntervalNanos > 0) }
    data class Frame(val index: Int, val frameTimeNanos: Long, val translation: CameraTranslation)
    fun frames(): List<Frame> = List(ParallaxCameraController.SWEEP_FRAME_COUNT) { index ->
        Frame(index, index * frameIntervalNanos, camera.sweepPose(index))
    }
    fun render(renderer: DepthPhotoRenderer) = frames().forEach { frame ->
        renderer.setCameraTranslation(frame.translation)
        renderer.renderFrame(frame.frameTimeNanos)
    }
    companion object { const val DEFAULT_FRAME_INTERVAL_NANOS = 16_666_667L }
}
