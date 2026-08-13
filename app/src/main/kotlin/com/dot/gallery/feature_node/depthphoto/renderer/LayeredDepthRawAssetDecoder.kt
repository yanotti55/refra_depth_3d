package com.dot.gallery.feature_node.depthphoto.renderer

import java.io.File
import kotlin.math.pow

/** Decodes the fixed raw scalar formats admitted by [com.dot.gallery.feature_node.depthphoto.pipeline.LayeredDepthPackageReader]. */
object LayeredDepthRawAssetDecoder {
    fun decodeR16f(file: File, pixelCount: Int): FloatArray = decodeR16f(file.readBytes(), pixelCount)

    fun decodeR16f(bytes: ByteArray, pixelCount: Int): FloatArray {
        require(bytes.size == pixelCount * R16F_BYTES)
        return FloatArray(pixelCount) { pixel ->
            val offset = pixel * R16F_BYTES
            halfToFloat((u8(bytes[offset]) or (u8(bytes[offset + 1]) shl 8)).toShort())
        }.also { values -> require(values.all { it.isFinite() && it in 0f..1f }) }
    }

    fun decodeR8(file: File, pixelCount: Int): FloatArray {
        val bytes = file.readBytes()
        require(bytes.size == pixelCount)
        return FloatArray(pixelCount) { index -> u8(bytes[index]) / 255f }
    }

    private fun halfToFloat(bits: Short): Float {
        val value = bits.toInt() and 0xffff
        val sign = if ((value and 0x8000) == 0) 1f else -1f
        val exponent = (value ushr 10) and 0x1f
        val fraction = value and 0x03ff
        return when (exponent) {
            0 -> sign * fraction * HALF_SUBNORMAL_SCALE
            31 -> Float.NaN
            else -> sign * (1f + fraction / 1024f) * 2.0.pow(exponent - 15).toFloat()
        }
    }

    private fun u8(value: Byte): Int = value.toInt() and 0xff

    private const val R16F_BYTES = 2
    private const val HALF_SUBNORMAL_SCALE = 0.000000059604645f
}
