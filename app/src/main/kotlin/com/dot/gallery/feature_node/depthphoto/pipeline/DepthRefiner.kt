package com.dot.gallery.feature_node.depthphoto.pipeline

import kotlin.math.exp

/** Pluggable boundary-aware refinement between raw depth normalization and layer decomposition. */
interface DepthRefiner {
    suspend fun refine(
        image: NormalizedImage,
        depth: NormalizedDepth,
        profile: DepthPhotoQualityProfile,
    ): NormalizedDepth
}

/**
 * Small deterministic joint-bilateral refiner suitable for Preview quality.
 *
 * This is intentionally a classical fallback, not a substitute for a future
 * higher-quality tiled or learned refiner. It never increases confidence.
 */
class EdgeAwareDepthRefiner(
    private val radius: Int = 1,
    private val spatialSigma: Float = 1f,
    private val colorSigma: Float = .08f,
) : DepthRefiner {
    init {
        require(radius > 0)
        require(spatialSigma > 0f && spatialSigma.isFinite())
        require(colorSigma > 0f && colorSigma.isFinite())
    }

    override suspend fun refine(
        image: NormalizedImage,
        depth: NormalizedDepth,
        profile: DepthPhotoQualityProfile,
    ): NormalizedDepth {
        require(profile == DepthPhotoQualityProfile.PREVIEW) {
            "EdgeAwareDepthRefiner only implements the Preview profile."
        }
        require(image.width == depth.width && image.height == depth.height) {
            "RGB and depth dimensions must match."
        }
        require(depth.inverseDepth.all { it.isFinite() && it in 0f..1f }) {
            "Refinement requires normalized inverse depth."
        }
        require(depth.confidence.all { it.isFinite() && it in 0f..1f }) {
            "Refinement requires normalized confidence."
        }
        val result = FloatArray(depth.inverseDepth.size)
        val width = depth.width
        val height = depth.height
        for (y in 0 until height) {
            for (x in 0 until width) {
                val center = y * width + x
                var weightSum = 0f
                var valueSum = 0f
                for (offsetY in -radius..radius) {
                    val neighborY = y + offsetY
                    if (neighborY !in 0 until height) continue
                    for (offsetX in -radius..radius) {
                        val neighborX = x + offsetX
                        if (neighborX !in 0 until width) continue
                        val neighbor = neighborY * width + neighborX
                        val spatialDistanceSquared = (offsetX * offsetX + offsetY * offsetY).toFloat()
                        val colorDistanceSquared = colorDistanceSquared(image, center, neighbor)
                        val weight = exp(
                            -spatialDistanceSquared / (2f * spatialSigma * spatialSigma) -
                                colorDistanceSquared / (2f * colorSigma * colorSigma),
                        ) * depth.confidence[neighbor]
                        weightSum += weight
                        valueSum += weight * depth.inverseDepth[neighbor]
                    }
                }
                result[center] = if (weightSum == 0f) depth.inverseDepth[center] else (valueSum / weightSum).coerceIn(0f, 1f)
            }
        }
        return NormalizedDepth(width, height, result, depth.confidence.copyOf())
    }

    private fun colorDistanceSquared(image: NormalizedImage, first: Int, second: Int): Float {
        val firstOffset = first * NormalizedImage.CHANNEL_COUNT
        val secondOffset = second * NormalizedImage.CHANNEL_COUNT
        var distance = 0f
        repeat(NormalizedImage.CHANNEL_COUNT) { channel ->
            val difference = image.sRgb[firstOffset + channel] - image.sRgb[secondOffset + channel]
            distance += difference * difference
        }
        return distance
    }
}
