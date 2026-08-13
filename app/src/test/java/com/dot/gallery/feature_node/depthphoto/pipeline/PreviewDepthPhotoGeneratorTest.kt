package com.dot.gallery.feature_node.depthphoto.pipeline

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewDepthPhotoGeneratorTest {
    @Test fun publishesOnlyFinalizedPreviewPackage() = runBlocking {
        val root = Files.createTempDirectory("preview-depth-generator").toFile()
        try {
            val generator = PreviewDepthPhotoGenerator(
                estimator = object : DepthEstimator {
                    override val descriptor = DepthAnythingV2SmallCandidate.descriptor
                    override suspend fun estimate(input: NormalizedImage, profile: DepthPhotoQualityProfile) =
                        RawDepthEstimate(2, 1, floatArrayOf(.1f, .9f))
                    override fun close() = Unit
                },
                refiner = object : DepthRefiner {
                    override suspend fun refine(image: NormalizedImage, depth: NormalizedDepth, profile: DepthPhotoQualityProfile) = depth
                },
                decomposer = object : LayerDecomposer {
                    override suspend fun decompose(image: NormalizedImage, depth: NormalizedDepth, profile: DepthPhotoQualityProfile) =
                        LayerDecomposition(
                            layers = listOf(
                                DepthLayer(
                                    id = "background",
                                    zOrder = 0,
                                    width = 2,
                                    height = 1,
                                    observedMask = booleanArrayOf(true, true),
                                    inverseDepth = depth.inverseDepth.copyOf(),
                                    confidence = depth.confidence.copyOf(),
                                    bounds = NormalizedBounds(0f, 0f, 1f, 1f),
                                ),
                            ),
                            occlusionGraph = OcclusionGraph(emptyList()),
                        )
                },
            )

            val result = generator.generate(
                PreviewDepthPhotoGenerationInput(
                    image = DepthPreprocessing.fromSrgb8(2, 1, byteArrayOf(20, 40, 60, 80, 100, 120)),
                    sourceFingerprint = "fixture",
                    pipelineConfigurationHash = "f".repeat(64),
                    cacheParent = root,
                    temporaryName = ".tmp-preview",
                    destinationDirectory = File(root, "published"),
                ),
            )

            assertTrue(result.packageDirectory.isDirectory)
            assertEquals(LayeredDepthAssetCompleteness.RENDERABLE, result.manifest.assetCompleteness)
            assertTrue(File(result.packageDirectory, "layers/background/color.rgb8").isFile)
            assertFalse(File(root, ".tmp-preview").exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
