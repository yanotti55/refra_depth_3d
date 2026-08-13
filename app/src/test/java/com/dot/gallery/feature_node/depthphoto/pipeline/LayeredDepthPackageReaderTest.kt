package com.dot.gallery.feature_node.depthphoto.pipeline

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LayeredDepthPackageReaderTest {
    @Test fun opensOnlyValidatedRenderablePackagesWithExpectedRawLayouts() {
        val root = Files.createTempDirectory("ldi-reader").toFile()
        try {
            val depth = NormalizedDepth(1, 1, floatArrayOf(.2f), floatArrayOf(.8f))
            val layer = DepthLayer(
                id = "background",
                zOrder = 0,
                width = 1,
                height = 1,
                observedMask = booleanArrayOf(true),
                inverseDepth = depth.inverseDepth.copyOf(),
                confidence = depth.confidence.copyOf(),
                bounds = NormalizedBounds(0f, 0f, 1f, 1f),
            )
            val staged = LayeredDepthScalarPackageStager().stage(
                root,
                ".tmp-reader",
                depth,
                LayerDecomposition(listOf(layer), OcclusionGraph(emptyList())),
                metadata(),
            )
            val completed = CompletedDepthLayer(
                "background",
                0,
                layer.bounds,
                InpaintedLayer(1, 1, floatArrayOf(.2f, .3f, .4f), floatArrayOf(1f), floatArrayOf(.2f), floatArrayOf(.8f), booleanArrayOf(false)),
            )
            LayeredDepthRenderablePackageFinalizer().finalize(staged, listOf(completed))
            val published = File(root, "published")
            LayeredDepthPackagePublisher().publish(staged, published)

            val result = LayeredDepthPackageReader().open(published)

            assertEquals(1, result.layers.size)
            assertEquals(2L, result.globalInverseDepth.length())
            assertEquals(3L, result.layers.single().colorRgb.length())
            assertTrue(result.layers.single().alpha.isFile)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun rejectsScalarOnlyDrafts() {
        val root = Files.createTempDirectory("ldi-reader-scalar").toFile()
        try {
            val depth = NormalizedDepth(1, 1, floatArrayOf(.2f), floatArrayOf(.8f))
            val layer = DepthLayer("background", 0, 1, 1, booleanArrayOf(true), depth.inverseDepth, depth.confidence, NormalizedBounds(0f, 0f, 1f, 1f))
            val staged = LayeredDepthScalarPackageStager().stage(
                root,
                ".tmp-scalar",
                depth,
                LayerDecomposition(listOf(layer), OcclusionGraph(emptyList())),
                metadata(),
            )

            assertThrows(IllegalArgumentException::class.java) { LayeredDepthPackageReader().open(staged) }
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
