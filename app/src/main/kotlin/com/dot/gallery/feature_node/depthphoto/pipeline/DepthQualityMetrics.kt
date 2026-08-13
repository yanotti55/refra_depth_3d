package com.dot.gallery.feature_node.depthphoto.pipeline

/** Metrics are review signals; callers must not collapse them into a quality claim. */
data class DepthEdgeAlignment(
    /** RGB edge support weighted by inverse-depth discontinuity, or null when depth has no edges. */
    val score: Float?,
    /** Sum of normalized inverse-depth edge magnitudes used as the score denominator. */
    val depthEdgeEnergy: Float,
)

/** Deterministic, renderer-independent quality measurements for a normalized depth result. */
object DepthQualityMetrics {
    /**
     * Measures whether inverse-depth discontinuities occur on RGB luminance edges.
     *
     * Each pixel contributes the larger of its right/down edge magnitudes. The
     * score is depth-edge-weighted RGB edge strength in 0..1. A flat depth map
     * has no meaningful boundary-alignment score and therefore returns null.
     */
    fun edgeAlignment(image: NormalizedImage, depth: NormalizedDepth): DepthEdgeAlignment {
        require(image.width == depth.width && image.height == depth.height) {
            "RGB and depth dimensions must match."
        }
        require(depth.inverseDepth.all { it.isFinite() && it in 0f..1f }) {
            "Edge alignment requires finite normalized inverse depth."
        }
        val width = image.width
        val height = image.height
        var weightedRgbEdges = 0f
        var depthEdgeEnergy = 0f
        for (y in 0 until height) {
            for (x in 0 until width) {
                val index = y * width + x
                var depthEdge = 0f
                var rgbEdge = 0f
                if (x + 1 < width) {
                    depthEdge = kotlin.math.abs(depth.inverseDepth[index] - depth.inverseDepth[index + 1])
                    rgbEdge = kotlin.math.abs(luminance(image, index) - luminance(image, index + 1))
                }
                if (y + 1 < height) {
                    val below = index + width
                    val verticalDepthEdge = kotlin.math.abs(depth.inverseDepth[index] - depth.inverseDepth[below])
                    val verticalRgbEdge = kotlin.math.abs(luminance(image, index) - luminance(image, below))
                    if (verticalDepthEdge > depthEdge) {
                        depthEdge = verticalDepthEdge
                        rgbEdge = verticalRgbEdge
                    }
                }
                depthEdgeEnergy += depthEdge
                weightedRgbEdges += depthEdge * rgbEdge
            }
        }
        return DepthEdgeAlignment(
            score = if (depthEdgeEnergy == 0f) null else (weightedRgbEdges / depthEdgeEnergy).coerceIn(0f, 1f),
            depthEdgeEnergy = depthEdgeEnergy,
        )
    }

    private fun luminance(image: NormalizedImage, pixel: Int): Float {
        val offset = pixel * NormalizedImage.CHANNEL_COUNT
        return image.sRgb[offset] * .2126f + image.sRgb[offset + 1] * .7152f + image.sRgb[offset + 2] * .0722f
    }
}
