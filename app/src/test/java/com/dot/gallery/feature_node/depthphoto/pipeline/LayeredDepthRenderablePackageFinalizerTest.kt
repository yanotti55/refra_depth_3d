package com.dot.gallery.feature_node.depthphoto.pipeline

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayeredDepthRenderablePackageFinalizerTest {
    @Test fun finalizesCompletedPixelsAndEnablesAtomicPublication() {
        val root = Files.createTempDirectory("ldi-renderable-finalize").toFile()
        try {
            val depth = NormalizedDepth(2, 1, floatArrayOf(.2f, .2f), floatArrayOf(.8f, .8f))
            val layer = DepthLayer(
                id = "background",
                zOrder = 0,
                width = 2,
                height = 1,
                observedMask = booleanArrayOf(true, false),
                inverseDepth = depth.inverseDepth.copyOf(),
                confidence = depth.confidence.copyOf(),
                bounds = NormalizedBounds(0f, 0f, 1f, 1f),
            )
            val staged = LayeredDepthScalarPackageStager().stage(
                root,
                ".tmp-renderable",
                depth,
                LayerDecomposition(listOf(layer), OcclusionGraph(emptyList())),
                metadata(),
            )
            val completed = CompletedDepthLayer(
                id = "background",
                zOrder = 0,
                bounds = layer.bounds,
                content = InpaintedLayer(
                    width = 2,
                    height = 1,
                    premultipliedSrgb = floatArrayOf(.5f, 0f, 0f, 0f, 0f, 0f),
                    alpha = floatArrayOf(.5f, 0f),
                    inverseDepth = floatArrayOf(.2f, 0f),
                    confidence = floatArrayOf(.8f, 0f),
                    generatedMask = booleanArrayOf(false, true),
                ),
            )

            val manifest = LayeredDepthRenderablePackageFinalizer().finalize(staged, listOf(completed))
            val published = LayeredDepthPackagePublisher().publish(staged, File(root, "published"))

            assertEquals(LayeredDepthAssetCompleteness.RENDERABLE, manifest.assetCompleteness)
            assertEquals(LayeredDepthAssetCompleteness.RENDERABLE, published.assetCompleteness)
            assertTrue(manifest.assets.any { it.path == "layers/background/color.rgb8" })
            assertArrayEquals(byteArrayOf(-128, 0), File(root, "published/layers/background/alpha.r8").readBytes())
            assertArrayEquals(byteArrayOf(-128, 0, 0, 0, 0, 0), File(root, "published/layers/background/color.rgb8").readBytes())
        } finally {
            root.deleteRecursively()
        }
    }

    private fun metadata() = LayeredDepthScalarPackageMetadata(
        generatorVersion = "test-generator",
        sourceFingerprint = "source-fingerprint",
        modelId = "model-id",
        modelSha256 = null,
        pipelineConfigurationHash = hash("config"),
        qualityProfile = DepthPhotoQualityProfile.PREVIEW,
        recommendedCamera = LayeredDepthCameraParameters(.02f, .02f, .1f, 10f),
    )

    private fun hash(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
}
