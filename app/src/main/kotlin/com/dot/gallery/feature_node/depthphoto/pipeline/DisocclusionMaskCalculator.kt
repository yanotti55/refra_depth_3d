package com.dot.gallery.feature_node.depthphoto.pipeline

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Computes background coverage required for the supported parallax range, not only current holes. */
interface DisocclusionMaskCalculator {
    fun calculate(input: DisocclusionMaskInput): DisocclusionMask
}

data class DisocclusionMaskInput(
    val width: Int,
    val height: Int,
    val foregroundMask: BooleanArray,
    val foregroundInverseDepth: FloatArray,
    val backgroundInverseDepth: FloatArray,
    val maximumTranslationX: Float,
    val maximumTranslationY: Float,
    val safetyMarginPixels: Int = 1,
) {
    init {
        require(width > 0 && height > 0)
        val pixelCount = width * height
        require(foregroundMask.size == pixelCount)
        require(foregroundInverseDepth.size == pixelCount && backgroundInverseDepth.size == pixelCount)
        require(foregroundInverseDepth.all { it.isFinite() && it in 0f..1f })
        require(backgroundInverseDepth.all { it.isFinite() && it in 0f..1f })
        require(maximumTranslationX.isFinite() && maximumTranslationY.isFinite())
        require(safetyMarginPixels >= 0)
    }
}

data class DisocclusionMask(
    val width: Int,
    val height: Int,
    val requiredMask: BooleanArray,
    val maximumDisparityPixelsX: Int,
    val maximumDisparityPixelsY: Int,
) {
    init {
        require(width > 0 && height > 0 && requiredMask.size == width * height)
        require(maximumDisparityPixelsX >= 0 && maximumDisparityPixelsY >= 0)
    }
}

/** Conservative rectangular expansion for independent X/Y camera movement. */
class ConservativeDisocclusionMaskCalculator : DisocclusionMaskCalculator {
    override fun calculate(input: DisocclusionMaskInput): DisocclusionMask {
        val required = BooleanArray(input.foregroundMask.size)
        var maximumX = 0
        var maximumY = 0
        input.foregroundMask.indices.forEach { pixel ->
            if (!input.foregroundMask[pixel]) return@forEach
            val relativeInverseDepth = max(0f, input.foregroundInverseDepth[pixel] - input.backgroundInverseDepth[pixel])
            val disparityX = ceil(abs(input.maximumTranslationX) * input.width * relativeInverseDepth).toInt()
            val disparityY = ceil(abs(input.maximumTranslationY) * input.height * relativeInverseDepth).toInt()
            if (disparityX == 0 && disparityY == 0) return@forEach
            maximumX = max(maximumX, disparityX)
            maximumY = max(maximumY, disparityY)
            val x = pixel % input.width
            val y = pixel / input.width
            val left = max(0, x - disparityX - input.safetyMarginPixels)
            val right = min(input.width - 1, x + disparityX + input.safetyMarginPixels)
            val top = max(0, y - disparityY - input.safetyMarginPixels)
            val bottom = min(input.height - 1, y + disparityY + input.safetyMarginPixels)
            for (targetY in top..bottom) {
                for (targetX in left..right) {
                    required[targetY * input.width + targetX] = true
                }
            }
        }
        return DisocclusionMask(input.width, input.height, required, maximumX, maximumY)
    }
}
