package com.dot.gallery.feature_node.depthphoto.pipeline

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class ConservativeDisocclusionMaskCalculatorTest {
    private val calculator = ConservativeDisocclusionMaskCalculator()

    @Test fun expandsCoverageByMaximumDepthDependentParallax() {
        val result = calculator.calculate(
            DisocclusionMaskInput(
                width = 5,
                height = 1,
                foregroundMask = booleanArrayOf(false, false, true, false, false),
                foregroundInverseDepth = floatArrayOf(0f, 0f, 1f, 0f, 0f),
                backgroundInverseDepth = FloatArray(5) { .2f },
                maximumTranslationX = .1f,
                maximumTranslationY = 0f,
                safetyMarginPixels = 0,
            ),
        )

        assertEquals(1, result.maximumDisparityPixelsX)
        assertEquals(0, result.maximumDisparityPixelsY)
        assertArrayEquals(booleanArrayOf(false, true, true, true, false), result.requiredMask)
    }

    @Test fun safetyMarginAndVerticalParallaxAreIncluded() {
        val result = calculator.calculate(
            DisocclusionMaskInput(
                width = 3,
                height = 3,
                foregroundMask = booleanArrayOf(false, false, false, false, true, false, false, false, false),
                foregroundInverseDepth = FloatArray(9) { .9f },
                backgroundInverseDepth = FloatArray(9) { .1f },
                maximumTranslationX = 0f,
                maximumTranslationY = .1f,
                safetyMarginPixels = 1,
            ),
        )

        assertEquals(0, result.maximumDisparityPixelsX)
        assertEquals(1, result.maximumDisparityPixelsY)
        assertArrayEquals(BooleanArray(9) { true }, result.requiredMask)
    }

    @Test fun equalOrBehindForegroundDepthDoesNotRequestCompletion() {
        val result = calculator.calculate(
            DisocclusionMaskInput(
                width = 1,
                height = 1,
                foregroundMask = booleanArrayOf(true),
                foregroundInverseDepth = floatArrayOf(.3f),
                backgroundInverseDepth = floatArrayOf(.4f),
                maximumTranslationX = .2f,
                maximumTranslationY = .2f,
            ),
        )

        assertArrayEquals(booleanArrayOf(false), result.requiredMask)
    }
}
