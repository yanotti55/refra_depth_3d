package com.dot.gallery.feature_node.depthphoto.pipeline

import java.io.File

/** Immutable validated package view for a future renderer adapter. */
data class RenderableLayeredDepthPackage(
    val rootDirectory: File,
    val manifest: LayeredDepthManifest,
    val globalInverseDepth: File,
    val globalConfidence: File,
    val layers: List<RenderableDepthLayerAssets>,
)

data class RenderableDepthLayerAssets(
    val id: String,
    val zOrder: Int,
    val colorRgb: File,
    val alpha: File,
    val inverseDepth: File,
    val confidence: File,
)

/** Revalidates hashes and byte layouts before returning files for renderer upload. */
class LayeredDepthPackageReader(
    private val validator: LayeredDepthPackageValidator = LayeredDepthPackageValidator(),
) {
    fun open(directory: File): RenderableLayeredDepthPackage {
        val manifest = validator.readAndValidate(directory)
        require(manifest.assetCompleteness == LayeredDepthAssetCompleteness.RENDERABLE) {
            "Only renderable LDI packages may be opened by a renderer."
        }
        val assetsByPath = manifest.assets.associateBy { it.path }
        val pixelCount = manifest.width.toLong() * manifest.height
        val globalDepth = requireAsset(directory, assetsByPath, "global-depth.r16f", pixelCount * R16F_BYTES)
        val globalConfidence = requireAsset(directory, assetsByPath, "confidence.r8", pixelCount)
        val layers = manifest.layers.sortedBy { it.zOrder }.map { layer ->
            val prefix = "layers/${layer.id}"
            RenderableDepthLayerAssets(
                id = layer.id,
                zOrder = layer.zOrder,
                colorRgb = requireAsset(directory, assetsByPath, "$prefix/color.rgb8", pixelCount * RGB8_BYTES),
                alpha = requireAsset(directory, assetsByPath, "$prefix/alpha.r8", pixelCount),
                inverseDepth = requireAsset(directory, assetsByPath, "$prefix/depth.r16f", pixelCount * R16F_BYTES),
                confidence = requireAsset(directory, assetsByPath, "$prefix/confidence.r8", pixelCount),
            )
        }
        return RenderableLayeredDepthPackage(directory.canonicalFile, manifest, globalDepth, globalConfidence, layers)
    }

    private fun requireAsset(
        directory: File,
        assetsByPath: Map<String, LayeredDepthAsset>,
        path: String,
        expectedByteSize: Long,
    ): File {
        val asset = assetsByPath[path] ?: throw LayeredDepthPackageValidationException("Renderable package is missing $path")
        if (asset.byteSize != expectedByteSize) {
            throw LayeredDepthPackageValidationException("Renderable package has invalid byte size for $path")
        }
        return File(directory, path)
    }

    private companion object {
        const val R16F_BYTES = 2L
        const val RGB8_BYTES = 3L
    }
}
