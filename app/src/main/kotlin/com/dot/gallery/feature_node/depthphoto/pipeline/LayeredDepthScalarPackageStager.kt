package com.dot.gallery.feature_node.depthphoto.pipeline

import java.io.File
import java.security.MessageDigest

/** Metadata known before RGB/alpha completion; the resulting package remains unpublished. */
data class LayeredDepthScalarPackageMetadata(
    val generatorVersion: String,
    val sourceFingerprint: String,
    val modelId: String,
    val modelSha256: String?,
    val pipelineConfigurationHash: String,
    val qualityProfile: DepthPhotoQualityProfile,
    val recommendedCamera: LayeredDepthCameraParameters,
    val generationDurationMillis: Long? = null,
    val peakMemoryBytes: Long? = null,
    val warnings: List<String> = emptyList(),
)

/** Writes only validated linear scalar assets into a new same-parent `.tmp-` package. */
class LayeredDepthScalarPackageStager(
    private val validator: LayeredDepthPackageValidator = LayeredDepthPackageValidator(),
) {
    fun stage(
        cacheParent: File,
        temporaryName: String,
        depth: NormalizedDepth,
        decomposition: LayerDecomposition,
        metadata: LayeredDepthScalarPackageMetadata,
    ): File {
        require(cacheParent.isDirectory)
        require(temporaryName.startsWith(".tmp-") && temporaryName.none { it == '/' || it == '\\' })
        require(decomposition.layers.all { it.width == depth.width && it.height == depth.height })
        val temporary = File(cacheParent, temporaryName)
        require(!temporary.exists()) { "Temporary package already exists." }
        require(temporary.mkdir()) { "Unable to create temporary package." }
        try {
            val assets = mutableListOf<LayeredDepthAsset>()
            writeAsset(temporary, "global-depth.r16f", LayeredDepthScalarAssetCodec.encodeInverseDepthR16f(depth.inverseDepth), assets)
            writeAsset(temporary, "confidence.r8", LayeredDepthScalarAssetCodec.encodeConfidenceR8(depth.confidence), assets)
            decomposition.layers.forEach { layer ->
                val prefix = "layers/${layer.id}"
                writeAsset(temporary, "$prefix/depth.r16f", LayeredDepthScalarAssetCodec.encodeInverseDepthR16f(layer.inverseDepth), assets)
                writeAsset(temporary, "$prefix/confidence.r8", LayeredDepthScalarAssetCodec.encodeConfidenceR8(layer.confidence), assets)
                writeAsset(temporary, "$prefix/observed-alpha.r8", LayeredDepthScalarAssetCodec.encodeObservedAlphaR8(layer.observedMask), assets)
            }
            val manifest = LayeredDepthManifest(
                schemaVersion = LayeredDepthManifest.CURRENT_SCHEMA_VERSION,
                generatorVersion = metadata.generatorVersion,
                sourceFingerprint = metadata.sourceFingerprint,
                modelId = metadata.modelId,
                modelSha256 = metadata.modelSha256,
                pipelineConfigurationHash = metadata.pipelineConfigurationHash,
                qualityProfile = metadata.qualityProfile,
                width = depth.width,
                height = depth.height,
                coordinateConvention = LayeredDepthManifest.ORIENTED_IMAGE_COORDINATES,
                depthConvention = LayeredDepthManifest.NORMALIZED_INVERSE_DEPTH,
                recommendedCamera = metadata.recommendedCamera,
                layers = decomposition.layers.map { layer ->
                    LayeredDepthLayerMetadata(
                        id = layer.id,
                        zOrder = layer.zOrder,
                        bounds = LayeredDepthBounds(layer.bounds.left, layer.bounds.top, layer.bounds.right, layer.bounds.bottom),
                        observedPixelCount = layer.observedMask.count { it },
                    )
                },
                assets = assets,
                generationDurationMillis = metadata.generationDurationMillis,
                peakMemoryBytes = metadata.peakMemoryBytes,
                warnings = metadata.warnings + "Scalar-only staging package; RGB completion is required before publication.",
                assetCompleteness = LayeredDepthAssetCompleteness.SCALAR_ONLY,
            )
            validator.writeManifest(temporary, manifest)
            validator.readAndValidate(temporary)
            return temporary
        } catch (error: Exception) {
            temporary.deleteRecursively()
            throw error
        }
    }

    private fun writeAsset(directory: File, relativePath: String, bytes: ByteArray, assets: MutableList<LayeredDepthAsset>) {
        val file = File(directory, relativePath)
        val parent = requireNotNull(file.parentFile)
        require(parent.isDirectory || parent.mkdirs()) { "Unable to create package asset directory." }
        file.writeBytes(bytes)
        assets += LayeredDepthAsset(relativePath, bytes.size.toLong(), sha256Hex(bytes))
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
