package com.dot.gallery.feature_node.depthphoto.pipeline

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Aspect-preserving letterbox conversion for a fixed-square depth export.
 *
 * Padding is ImageNet-normalized zero (the ImageNet mean in sRGB), so it does
 * not introduce an artificial high-contrast frame. The returned transform is
 * used to map model depth back into the canonical oriented source coordinates.
 */
object FixedSquareDepthPreprocessor {
    const val INPUT_SIZE = DepthPreprocessing.DEPTH_ANYTHING_V2_DEFAULT_INPUT_SIZE

    fun prepare(input: NormalizedImage): FixedSquareDepthInput {
        val scale = min(INPUT_SIZE.toFloat() / input.width, INPUT_SIZE.toFloat() / input.height)
        val contentWidth = max(1, (input.width * scale).roundToInt())
        val contentHeight = max(1, (input.height * scale).roundToInt())
        val offsetX = (INPUT_SIZE - contentWidth) / 2
        val offsetY = (INPUT_SIZE - contentHeight) / 2
        val planeSize = INPUT_SIZE * INPUT_SIZE
        val nchw = FloatArray(planeSize * NormalizedImage.CHANNEL_COUNT)
        val mean = floatArrayOf(.485f, .456f, .406f)
        val std = floatArrayOf(.229f, .224f, .225f)
        for (y in 0 until contentHeight) {
            for (x in 0 until contentWidth) {
                val targetPixel = (y + offsetY) * INPUT_SIZE + x + offsetX
                val sampleX = (x + .5f) * input.width / contentWidth - .5f
                val sampleY = (y + .5f) * input.height / contentHeight - .5f
                for (channel in 0 until NormalizedImage.CHANNEL_COUNT) {
                    nchw[channel * planeSize + targetPixel] =
                        (sampleBilinear(input.sRgb, input.width, input.height, sampleX, sampleY, channel) - mean[channel]) / std[channel]
                }
            }
        }
        return FixedSquareDepthInput(
            nchw = nchw,
            sourceWidth = input.width,
            sourceHeight = input.height,
            contentWidth = contentWidth,
            contentHeight = contentHeight,
            offsetX = offsetX,
            offsetY = offsetY,
        )
    }

    fun restoreDepth(modelDepth: FloatArray, transform: FixedSquareDepthInput): FloatArray {
        require(modelDepth.size == INPUT_SIZE * INPUT_SIZE) { "Fixed-square model must return 518x518 depth." }
        return FloatArray(transform.sourceWidth * transform.sourceHeight) { index ->
            val x = index % transform.sourceWidth
            val y = index / transform.sourceWidth
            val modelX = transform.offsetX + ((x + 0.5f) * transform.contentWidth / transform.sourceWidth) - 0.5f
            val modelY = transform.offsetY + ((y + 0.5f) * transform.contentHeight / transform.sourceHeight) - 0.5f
            sampleBilinear(modelDepth, INPUT_SIZE, INPUT_SIZE, modelX, modelY)
        }
    }

    private fun sampleBilinear(values: FloatArray, width: Int, height: Int, x: Float, y: Float, channel: Int = 0): Float {
        val x0 = floor(x).toInt().coerceIn(0, width - 1)
        val y0 = floor(y).toInt().coerceIn(0, height - 1)
        val x1 = min(x0 + 1, width - 1)
        val y1 = min(y0 + 1, height - 1)
        val fx = (x - floor(x)).coerceIn(0f, 1f)
        val fy = (y - floor(y)).coerceIn(0f, 1f)
        fun value(px: Int, py: Int): Float = values[(py * width + px) * (if (values.size == width * height) 1 else NormalizedImage.CHANNEL_COUNT) + channel]
        val top = value(x0, y0) * (1f - fx) + value(x1, y0) * fx
        val bottom = value(x0, y1) * (1f - fx) + value(x1, y1) * fx
        return top * (1f - fy) + bottom * fy
    }
}

data class FixedSquareDepthInput(
    val nchw: FloatArray,
    val sourceWidth: Int,
    val sourceHeight: Int,
    val contentWidth: Int,
    val contentHeight: Int,
    val offsetX: Int,
    val offsetY: Int,
)
