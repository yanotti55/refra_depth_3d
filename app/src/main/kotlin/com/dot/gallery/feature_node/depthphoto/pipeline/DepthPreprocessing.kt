package com.dot.gallery.feature_node.depthphoto.pipeline

/** Pure, deterministic preprocessing shared by future on-device estimators. */
object DepthPreprocessing {
    private val imagenetMean = floatArrayOf(0.485f, 0.456f, 0.406f)
    private val imagenetStd = floatArrayOf(0.229f, 0.224f, 0.225f)

    fun fromSrgb8(width: Int, height: Int, rgb: ByteArray): NormalizedImage {
        require(rgb.size == width * height * NormalizedImage.CHANNEL_COUNT)
        return NormalizedImage(width, height, FloatArray(rgb.size) { index -> (rgb[index].toInt() and 0xff) / 255f })
    }

    /** Produces NCHW tensor data with ImageNet normalization, without resizing or orientation changes. */
    fun imageNetNchw(input: NormalizedImage): FloatArray {
        val planeSize = input.width * input.height
        return FloatArray(input.sRgb.size).also { output ->
            for (pixel in 0 until planeSize) {
                for (channel in 0 until NormalizedImage.CHANNEL_COUNT) {
                    output[channel * planeSize + pixel] =
                        (input.sRgb[pixel * NormalizedImage.CHANNEL_COUNT + channel] - imagenetMean[channel]) / imagenetStd[channel]
                }
            }
        }
    }

    /** Depth Anything V2's native stride is 14; dimensions are rounded up, never cropped. */
    fun alignedDimension(value: Int, multiple: Int = 14): Int {
        require(value > 0 && multiple > 0)
        return ((value + multiple - 1) / multiple) * multiple
    }

    /** Exact lower-bound, aspect-preserving resize geometry in Depth Anything V2's pinned source. */
    fun depthAnythingV2InputSize(
        sourceWidth: Int,
        sourceHeight: Int,
        targetSize: Int = DEPTH_ANYTHING_V2_DEFAULT_INPUT_SIZE,
    ): InputSize {
        require(sourceWidth > 0 && sourceHeight > 0 && targetSize > 0)
        var widthScale = targetSize.toDouble() / sourceWidth
        var heightScale = targetSize.toDouble() / sourceHeight
        if (widthScale > heightScale) heightScale = widthScale else widthScale = heightScale
        return InputSize(
            width = constrainLowerBound(widthScale * sourceWidth, targetSize),
            height = constrainLowerBound(heightScale * sourceHeight, targetSize),
        )
    }

    private fun constrainLowerBound(value: Double, minimum: Int): Int {
        var constrained = kotlin.math.round(value / DEPTH_ANYTHING_V2_PATCH_SIZE).toInt() * DEPTH_ANYTHING_V2_PATCH_SIZE
        if (constrained < minimum) {
            constrained = kotlin.math.ceil(value / DEPTH_ANYTHING_V2_PATCH_SIZE).toInt() * DEPTH_ANYTHING_V2_PATCH_SIZE
        }
        return constrained
    }

    const val DEPTH_ANYTHING_V2_DEFAULT_INPUT_SIZE = 518
    const val DEPTH_ANYTHING_V2_PATCH_SIZE = 14
}

data class InputSize(val width: Int, val height: Int)
