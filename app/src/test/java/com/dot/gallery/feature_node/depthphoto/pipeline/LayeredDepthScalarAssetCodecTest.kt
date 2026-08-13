package com.dot.gallery.feature_node.depthphoto.pipeline

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LayeredDepthScalarAssetCodecTest {
    @Test fun inverseDepthUsesLittleEndianIeeeBinary16() {
        val encoded = LayeredDepthScalarAssetCodec.encodeInverseDepthR16f(floatArrayOf(0f, .5f, 1f))
        val values = ByteBuffer.wrap(encoded).order(ByteOrder.LITTLE_ENDIAN)

        assertEquals(0x0000, values.short.toInt() and 0xffff)
        assertEquals(0x3800, values.short.toInt() and 0xffff)
        assertEquals(0x3c00, values.short.toInt() and 0xffff)
    }

    @Test fun confidenceAndObservedAlphaRemainLinearUnsignedBytes() {
        assertArrayEquals(
            byteArrayOf(0, -128, -1),
            LayeredDepthScalarAssetCodec.encodeConfidenceR8(floatArrayOf(0f, .5f, 1f)),
        )
        assertArrayEquals(
            byteArrayOf(-1, 0, -1),
            LayeredDepthScalarAssetCodec.encodeObservedAlphaR8(booleanArrayOf(true, false, true)),
        )
    }

    @Test fun nonFiniteAndOutOfRangeScalarsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            LayeredDepthScalarAssetCodec.encodeInverseDepthR16f(floatArrayOf(Float.NaN))
        }
        assertThrows(IllegalArgumentException::class.java) {
            LayeredDepthScalarAssetCodec.encodeConfidenceR8(floatArrayOf(1.1f))
        }
    }
}
