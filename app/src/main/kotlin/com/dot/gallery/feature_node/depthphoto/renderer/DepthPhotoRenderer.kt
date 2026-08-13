package com.dot.gallery.feature_node.depthphoto.renderer

/** ML/package-independent rendering boundary for the Gate 1 prototype. */
interface DepthPhotoRenderer : AutoCloseable {
    fun setInput(input: PrototypeRendererInput)
    fun setCameraTranslation(translation: CameraTranslation)
    fun renderFrame(frameTimeNanos: Long)
}

data class PrototypeRendererInput(
    val width: Int,
    val height: Int,
    val inverseDepth: FloatArray,
    val gridColumns: Int = 96,
    val gridRows: Int = 96,
) {
    init {
        require(width > 0 && height > 0)
        require(inverseDepth.size == width * height)
        require(inverseDepth.all(Float::isFinite))
        require(gridColumns >= 2 && gridRows >= 2)
    }
}

data class CameraTranslation(val x: Float, val y: Float)
