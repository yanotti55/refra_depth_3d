package com.dot.gallery.feature_node.depthphoto.renderer

import com.dot.gallery.feature_node.depthphoto.pipeline.CompletedDepthLayer
import com.dot.gallery.feature_node.depthphoto.pipeline.DepthPhotoQualityProfile
import com.dot.gallery.feature_node.depthphoto.pipeline.DepthLayer
import com.dot.gallery.feature_node.depthphoto.pipeline.InpaintedLayer
import com.dot.gallery.feature_node.depthphoto.pipeline.LayerDecomposition
import com.dot.gallery.feature_node.depthphoto.pipeline.LayeredDepthCameraParameters
import com.dot.gallery.feature_node.depthphoto.pipeline.LayeredDepthPackagePublisher
import com.dot.gallery.feature_node.depthphoto.pipeline.LayeredDepthPackageReader
import com.dot.gallery.feature_node.depthphoto.pipeline.LayeredDepthRenderablePackageFinalizer
import com.dot.gallery.feature_node.depthphoto.pipeline.LayeredDepthScalarPackageMetadata
import com.dot.gallery.feature_node.depthphoto.pipeline.LayeredDepthScalarPackageStager
import com.dot.gallery.feature_node.depthphoto.pipeline.NormalizedBounds
import com.dot.gallery.feature_node.depthphoto.pipeline.NormalizedDepth
import com.dot.gallery.feature_node.depthphoto.pipeline.OcclusionGraph
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Test

class LayeredDepthPrototypeAdapterTest {
    @Test fun compositesFarToNearPremultipliedLayersAndDecodesGlobalDepth() {
        val root = Files.createTempDirectory("ldi-prototype-adapter").toFile()
        try {
            val depth = NormalizedDepth(1, 1, floatArrayOf(.2f), floatArrayOf(1f))
            val near = layer("near", 0, depth)
            val far = layer("far", 1, depth)
            val staged = LayeredDepthScalarPackageStager().stage(
                root,
                ".tmp-adapter",
                depth,
                LayerDecomposition(listOf(near, far), OcclusionGraph(emptyList())),
                metadata(),
            )
            LayeredDepthRenderablePackageFinalizer().finalize(
                staged,
                listOf(
                    completed(near, floatArrayOf(.5f, 0f, 0f), .5f),
                    completed(far, floatArrayOf(0f, 0f, 1f), 1f),
                ),
            )
            val published = File(root, "published")
            LayeredDepthPackagePublisher().publish(staged, published)

            val result = LayeredDepthPrototypeAdapter().load(published)
            val meshPlans = LayeredDepthPackageMeshPlanner.create(LayeredDepthPackageReader().open(published), gridLongAxis = 2)

            assertEquals(0xff80007f.toInt(), result.argb.single())
            assertEquals(.2f, result.inverseDepth.single(), .001f)
            assertEquals(listOf("far", "near"), meshPlans.map { it.id })
            assertEquals(6, meshPlans.first().mesh.indices.size)
        } finally {
            root.deleteRecursively()
        }
    }

    private fun layer(id: String, zOrder: Int, depth: NormalizedDepth) = DepthLayer(
        id = id,
        zOrder = zOrder,
        width = 1,
        height = 1,
        observedMask = booleanArrayOf(true),
        inverseDepth = depth.inverseDepth.copyOf(),
        confidence = depth.confidence.copyOf(),
        bounds = NormalizedBounds(0f, 0f, 1f, 1f),
    )

    private fun completed(layer: DepthLayer, color: FloatArray, alpha: Float) = CompletedDepthLayer(
        layer.id,
        layer.zOrder,
        layer.bounds,
        InpaintedLayer(1, 1, color, floatArrayOf(alpha), layer.inverseDepth.copyOf(), layer.confidence.copyOf(), booleanArrayOf(false)),
    )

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
