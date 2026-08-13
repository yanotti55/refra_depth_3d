package com.dot.gallery.feature_node.depthphoto.pipeline

/** A compact sRGB preview image for evaluation artifacts; it is not depth storage. */
data class DepthVisualizationImage(
    val width: Int,
    val height: Int,
    /** Opaque sRGB ARGB pixels in canonical oriented image coordinates. */
    val argb: IntArray,
) {
    init {
        require(width > 0 && height > 0) { "Visualization dimensions must be positive." }
        require(argb.size == width * height) { "Expected one pixel per visualization coordinate." }
    }
}

/**
 * Deterministic visualizations for the evaluation loop.
 *
 * White means nearer for inverse depth and more reliable for confidence. These
 * previews intentionally do not change the linear depth/confidence data used by
 * later stages or renderer textures.
 */
object DepthVisualization {
    fun inverseDepthWhiteNear(depth: NormalizedDepth): DepthVisualizationImage =
        grayscale(depth.width, depth.height, depth.inverseDepth, "Inverse depth")

    fun confidenceWhiteHigh(depth: NormalizedDepth): DepthVisualizationImage =
        grayscale(depth.width, depth.height, depth.confidence, "Confidence")

    private fun grayscale(
        width: Int,
        height: Int,
        values: FloatArray,
        label: String,
    ): DepthVisualizationImage {
        require(values.all { it.isFinite() && it in 0f..1f }) {
            "$label visualization requires finite values in 0..1."
        }
        val pixels = IntArray(values.size) { index ->
            val channel = (values[index] * 255f).toInt().coerceIn(0, 255)
            0xff000000.toInt() or (channel shl 16) or (channel shl 8) or channel
        }
        return DepthVisualizationImage(width, height, pixels)
    }
}
