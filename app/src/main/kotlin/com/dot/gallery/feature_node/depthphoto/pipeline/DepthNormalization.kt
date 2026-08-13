package com.dot.gallery.feature_node.depthphoto.pipeline

data class NormalizedDepth(
    val width: Int,
    val height: Int,
    /** Relative inverse depth in 0..1, where 1 is nearest. */
    val inverseDepth: FloatArray,
    /** Linear confidence in 0..1; generated/unknown regions are handled by later stages. */
    val confidence: FloatArray,
)

class InvalidDepthEstimateException(message: String) : IllegalArgumentException(message)

object DepthNormalization {
    fun normalize(
        estimate: RawDepthEstimate,
        direction: RawDepthDirection,
        lowPercentile: Float = 0.02f,
        highPercentile: Float = 0.98f,
    ): NormalizedDepth {
        require(lowPercentile in 0f..<1f && highPercentile in 0f..1f && lowPercentile < highPercentile)
        if (direction == RawDepthDirection.UNKNOWN) {
            throw InvalidDepthEstimateException("Depth direction must be verified before normalization.")
        }
        if (!estimate.values.all(Float::isFinite)) throw InvalidDepthEstimateException("Depth output contains NaN or infinity.")
        val sorted = estimate.values.copyOf().also(FloatArray::sort)
        val low = percentile(sorted, lowPercentile)
        val high = percentile(sorted, highPercentile)
        if (!low.isFinite() || !high.isFinite() || high <= low) throw InvalidDepthEstimateException("Depth output is degenerate or constant.")
        val normalized = FloatArray(estimate.values.size) { index ->
            val value = ((estimate.values[index] - low) / (high - low)).coerceIn(0f, 1f)
            if (direction == RawDepthDirection.LARGER_IS_NEARER) value else 1f - value
        }
        val confidence = estimate.confidence?.also {
            if (!it.all { value -> value.isFinite() && value in 0f..1f }) {
                throw InvalidDepthEstimateException("Confidence output must be finite and in 0..1.")
            }
        }?.copyOf() ?: FloatArray(estimate.values.size) { 1f }
        return NormalizedDepth(estimate.width, estimate.height, normalized, confidence)
    }

    private fun percentile(sorted: FloatArray, percentile: Float): Float {
        val position = percentile * (sorted.lastIndex)
        val lower = position.toInt()
        val upper = kotlin.math.ceil(position).toInt()
        val fraction = position - lower
        return sorted[lower] + (sorted[upper] - sorted[lower]) * fraction
    }
}
