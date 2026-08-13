package com.dot.gallery.feature_node.depthphoto.pipeline

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * Binary encodings for linear LDI scalar assets.
 *
 * Depth uses little-endian IEEE 754 binary16 values and confidence/alpha use
 * unsigned normalized 8-bit values. These files are never display previews.
 */
object LayeredDepthScalarAssetCodec {
    fun encodeInverseDepthR16f(values: FloatArray): ByteArray {
        requireNormalized(values, "Inverse depth")
        return ByteBuffer.allocate(values.size * HALF_FLOAT_BYTES)
            .order(ByteOrder.LITTLE_ENDIAN)
            .apply { values.forEach { putShort(floatToHalfBits(it)) } }
            .array()
    }

    fun encodeConfidenceR8(values: FloatArray): ByteArray {
        requireNormalized(values, "Confidence")
        return ByteArray(values.size) { index -> (values[index] * U8_MAX).roundToInt().toByte() }
    }

    fun encodeAlphaR8(values: FloatArray): ByteArray {
        requireNormalized(values, "Alpha")
        return ByteArray(values.size) { index -> (values[index] * U8_MAX).roundToInt().toByte() }
    }

    fun encodeObservedAlphaR8(observedMask: BooleanArray): ByteArray =
        ByteArray(observedMask.size) { index -> if (observedMask[index]) U8_MAX.toInt().toByte() else 0 }

    private fun requireNormalized(values: FloatArray, name: String) {
        require(values.all { it.isFinite() && it in 0f..1f }) { "$name values must be finite and in 0..1." }
    }

    private fun floatToHalfBits(value: Float): Short {
        val bits = value.toRawBits()
        val sign = (bits ushr 16) and 0x8000
        val exponent = ((bits ushr 23) and 0xff) - 127 + 15
        val mantissa = bits and 0x7fffff
        val half = when {
            exponent <= 0 -> {
                if (exponent < -10) 0 else {
                    val shifted = (mantissa or 0x800000) shr (14 - exponent)
                    (shifted + 1) ushr 1
                }
            }
            exponent >= 31 -> 0x7c00
            else -> (exponent shl 10) or ((mantissa shr 13) + ((mantissa shr 12) and 1))
        }
        return (sign or half).toShort()
    }

    private const val HALF_FLOAT_BYTES = 2
    private const val U8_MAX = 255f
}
