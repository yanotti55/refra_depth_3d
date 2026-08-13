package com.dot.gallery.feature_node.depthphoto.pipeline

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LayeredDepthScalarPackageStagerTest {
    @Test fun stagesValidatedScalarAssetsButPreventsPrematurePublication() {
        val root = Files.createTempDirectory("ldi-scalar-stage").toFile()
        try {
            val depth = NormalizedDepth(2, 1, floatArrayOf(.2f, .8f), floatArrayOf(.6f, 1f))
            val decomposition = LayerDecomposition(
                layers = listOf(
                    DepthLayer(
                        id = "near",
                        zOrder = 0,
                        width = 2,
                        height = 1,
                        observedMask = booleanArrayOf(false, true),
                        inverseDepth = depth.inverseDepth.copyOf(),
                        confidence = depth.confidence.copyOf(),
                        bounds = NormalizedBounds(0f, 0f, 1f, 1f),
                    ),
                ),
                occlusionGraph = OcclusionGraph(emptyList()),
            )

            val staged = LayeredDepthScalarPackageStager().stage(root, ".tmp-scalar", depth, decomposition, metadata())
            val manifest = LayeredDepthPackageValidator().readAndValidate(staged)

            assertEquals(LayeredDepthAssetCompleteness.SCALAR_ONLY, manifest.assetCompleteness)
            assertEquals(5, manifest.assets.size)
            assertEquals(4, File(staged, "global-depth.r16f").length())
            assertEquals(2, File(staged, "layers/near/observed-alpha.r8").length())
            assertTrue(manifest.warnings.any { it.contains("RGB completion") })
            assertThrows(IllegalArgumentException::class.java) {
                LayeredDepthPackagePublisher().publish(staged, File(root, "published"))
            }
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
