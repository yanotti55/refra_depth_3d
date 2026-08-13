package com.dot.gallery.feature_node.depthphoto.pipeline

import kotlin.math.min

/** Replaceable RGB, alpha, depth, and confidence completion stage for one layer. */
interface BackgroundInpainter {
    suspend fun inpaint(input: LayerInpaintingInput, profile: DepthPhotoQualityProfile): InpaintedLayer
}

/** Canonical layer input; required pixels include observed pixels and planned disocclusion coverage. */
data class LayerInpaintingInput(
    val image: NormalizedImage,
    val observedMask: BooleanArray,
    val requiredMask: BooleanArray,
    val inverseDepth: FloatArray,
    val confidence: FloatArray,
    val maximumGeneratedInverseDepth: Float,
) {
    init {
        val pixelCount = image.width * image.height
        require(observedMask.size == pixelCount && requiredMask.size == pixelCount)
        require(inverseDepth.size == pixelCount && confidence.size == pixelCount)
        require(observedMask.indices.all { !observedMask[it] || requiredMask[it] })
        require(inverseDepth.all { it.isFinite() && it in 0f..1f })
        require(confidence.all { it.isFinite() && it in 0f..1f })
        require(maximumGeneratedInverseDepth.isFinite() && maximumGeneratedInverseDepth in 0f..1f)
    }
}

/** Completed layer data in canonical coordinates; color is premultiplied sRGB and alpha/depth are linear. */
data class InpaintedLayer(
    val width: Int,
    val height: Int,
    val premultipliedSrgb: FloatArray,
    val alpha: FloatArray,
    val inverseDepth: FloatArray,
    val confidence: FloatArray,
    val generatedMask: BooleanArray,
) {
    init {
        val pixelCount = width * height
        require(width > 0 && height > 0)
        require(premultipliedSrgb.size == pixelCount * NormalizedImage.CHANNEL_COUNT)
        require(alpha.size == pixelCount && inverseDepth.size == pixelCount && confidence.size == pixelCount)
        require(generatedMask.size == pixelCount)
        require(premultipliedSrgb.all { it.isFinite() && it in 0f..1f })
        require(alpha.all { it.isFinite() && it in 0f..1f })
        require(inverseDepth.all { it.isFinite() && it in 0f..1f })
        require(confidence.all { it.isFinite() && it in 0f..1f })
    }
}

/**
 * Deterministic Preview fallback that propagates each target from its nearest observed pixel.
 *
 * It is intentionally a simple structural fallback, not a learned completion backend. Generated
 * depth is clamped behind the caller-supplied occlusion ceiling and generated confidence is reduced.
 */
class NearestObservedBackgroundInpainter(
    private val generatedConfidenceScale: Float = .5f,
) : BackgroundInpainter {
    init { require(generatedConfidenceScale.isFinite() && generatedConfidenceScale in 0f..1f) }

    override suspend fun inpaint(input: LayerInpaintingInput, profile: DepthPhotoQualityProfile): InpaintedLayer {
        require(profile == DepthPhotoQualityProfile.PREVIEW) {
            "NearestObservedBackgroundInpainter only implements the Preview profile."
        }
        val pixelCount = input.observedMask.size
        val nearestObserved = IntArray(pixelCount) { -1 }
        val queue = ArrayDeque<Int>()
        input.observedMask.indices.forEach { pixel ->
            if (input.observedMask[pixel]) {
                nearestObserved[pixel] = pixel
                queue.addLast(pixel)
            }
        }
        require(queue.isNotEmpty() || input.requiredMask.none { it }) {
            "Completion requires at least one observed pixel."
        }
        while (queue.isNotEmpty()) {
            val pixel = queue.removeFirst()
            val width = input.image.width
            val x = pixel % width
            val y = pixel / width
            fun visit(neighbor: Int) {
                if (nearestObserved[neighbor] == -1) {
                    nearestObserved[neighbor] = nearestObserved[pixel]
                    queue.addLast(neighbor)
                }
            }
            if (x > 0) visit(pixel - 1)
            if (x + 1 < width) visit(pixel + 1)
            if (y > 0) visit(pixel - width)
            if (y + 1 < input.image.height) visit(pixel + width)
        }
        val color = FloatArray(pixelCount * NormalizedImage.CHANNEL_COUNT)
        val alpha = FloatArray(pixelCount)
        val depth = FloatArray(pixelCount)
        val confidence = FloatArray(pixelCount)
        val generated = BooleanArray(pixelCount)
        input.requiredMask.indices.forEach { pixel ->
            if (!input.requiredMask[pixel]) return@forEach
            val source = nearestObserved[pixel]
            check(source >= 0) { "Required pixel has no observed completion source." }
            val isGenerated = !input.observedMask[pixel]
            val sourceOffset = source * NormalizedImage.CHANNEL_COUNT
            val outputOffset = pixel * NormalizedImage.CHANNEL_COUNT
            repeat(NormalizedImage.CHANNEL_COUNT) { channel ->
                color[outputOffset + channel] = input.image.sRgb[sourceOffset + channel]
            }
            alpha[pixel] = 1f
            depth[pixel] = if (isGenerated) {
                min(input.inverseDepth[source], input.maximumGeneratedInverseDepth)
            } else {
                input.inverseDepth[pixel]
            }
            confidence[pixel] = if (isGenerated) {
                input.confidence[source] * generatedConfidenceScale
            } else {
                input.confidence[pixel]
            }
            generated[pixel] = isGenerated
        }
        return InpaintedLayer(input.image.width, input.image.height, color, alpha, depth, confidence, generated)
    }

}
