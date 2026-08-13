package com.dot.gallery.feature_node.depthphoto.renderer

import com.dot.gallery.feature_node.depthphoto.pipeline.LayeredDepthPackageReader
import com.dot.gallery.feature_node.depthphoto.pipeline.RenderableLayeredDepthPackage
import java.io.File
import kotlin.math.roundToInt

/**
 * Compatibility adapter from a validated LDI package to the isolated Gate 1 single-mesh renderer.
 *
 * It composites layers for the center image and uses the package global depth. It does not replace
 * the future independent-layer Filament renderer required for full multi-layer parallax.
 */
class LayeredDepthPrototypeAdapter(
    private val packageReader: LayeredDepthPackageReader = LayeredDepthPackageReader(),
) {
    fun load(directory: File): LayeredDepthPrototypeInput = adapt(packageReader.open(directory))

    fun adapt(packageInput: RenderableLayeredDepthPackage): LayeredDepthPrototypeInput {
        val width = packageInput.manifest.width
        val height = packageInput.manifest.height
        val pixelCount = width * height
        val inverseDepth = LayeredDepthRawAssetDecoder.decodeR16f(packageInput.globalInverseDepth, pixelCount)
        val red = FloatArray(pixelCount)
        val green = FloatArray(pixelCount)
        val blue = FloatArray(pixelCount)
        val alpha = FloatArray(pixelCount)
        packageInput.layers.sortedByDescending { it.zOrder }.forEach { layer ->
            val color = layer.colorRgb.readBytes()
            val layerAlpha = layer.alpha.readBytes()
            require(color.size == pixelCount * RGB_CHANNELS && layerAlpha.size == pixelCount)
            for (pixel in 0 until pixelCount) {
                val sourceAlpha = u8(layerAlpha[pixel]) / 255f
                val colorOffset = pixel * RGB_CHANNELS
                val sourceRed = u8(color[colorOffset]) / 255f
                val sourceGreen = u8(color[colorOffset + 1]) / 255f
                val sourceBlue = u8(color[colorOffset + 2]) / 255f
                val inverseAlpha = 1f - sourceAlpha
                red[pixel] = sourceRed + red[pixel] * inverseAlpha
                green[pixel] = sourceGreen + green[pixel] * inverseAlpha
                blue[pixel] = sourceBlue + blue[pixel] * inverseAlpha
                alpha[pixel] = sourceAlpha + alpha[pixel] * inverseAlpha
            }
        }
        val argb = IntArray(pixelCount) { pixel ->
            val outputAlpha = alpha[pixel].coerceIn(0f, 1f)
            val inverseAlpha = if (outputAlpha == 0f) 0f else 1f / outputAlpha
            val outputRed = (red[pixel] * inverseAlpha).coerceIn(0f, 1f)
            val outputGreen = (green[pixel] * inverseAlpha).coerceIn(0f, 1f)
            val outputBlue = (blue[pixel] * inverseAlpha).coerceIn(0f, 1f)
            (outputAlpha * 255f).roundToInt().coerceIn(0, 255).shl(24) or
                (outputRed * 255f).roundToInt().coerceIn(0, 255).shl(16) or
                (outputGreen * 255f).roundToInt().coerceIn(0, 255).shl(8) or
                (outputBlue * 255f).roundToInt().coerceIn(0, 255)
        }
        return LayeredDepthPrototypeInput(width, height, argb, inverseDepth)
    }

    private fun u8(value: Byte): Int = value.toInt() and 0xff

    private companion object {
        const val RGB_CHANNELS = 3
    }
}

data class LayeredDepthPrototypeInput(
    val width: Int,
    val height: Int,
    val argb: IntArray,
    val inverseDepth: FloatArray,
) {
    init {
        require(width > 0 && height > 0)
        require(argb.size == width * height && inverseDepth.size == width * height)
        require(inverseDepth.all { it.isFinite() && it in 0f..1f })
    }
}
