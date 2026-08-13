package com.dot.gallery.feature_node.depthphoto.pipeline

import java.io.File
import java.security.MessageDigest
import kotlin.math.roundToInt

/** Adds completed color/final-alpha assets and replaces scalar drafts with completion-aware values. */
class LayeredDepthRenderablePackageFinalizer(
    private val validator: LayeredDepthPackageValidator = LayeredDepthPackageValidator(),
) {
    fun finalize(temporaryDirectory: File, completedLayers: List<CompletedDepthLayer>): LayeredDepthManifest {
        require(temporaryDirectory.isDirectory && temporaryDirectory.name.startsWith(".tmp-"))
        val scalarManifest = validator.readAndValidate(temporaryDirectory)
        require(scalarManifest.assetCompleteness == LayeredDepthAssetCompleteness.SCALAR_ONLY) {
            "Only scalar staging packages may be finalized."
        }
        require(completedLayers.map { it.id }.toSet() == scalarManifest.layers.map { it.id }.toSet()) {
            "Completed layers must exactly match the staged manifest."
        }
        val assets = scalarManifest.assets.toMutableList()
        completedLayers.forEach { layer ->
            require(layer.content.width == scalarManifest.width && layer.content.height == scalarManifest.height)
            val prefix = "layers/${layer.id}"
            replaceAsset(temporaryDirectory, assets, "$prefix/depth.r16f", LayeredDepthScalarAssetCodec.encodeInverseDepthR16f(layer.content.inverseDepth))
            replaceAsset(temporaryDirectory, assets, "$prefix/confidence.r8", LayeredDepthScalarAssetCodec.encodeConfidenceR8(layer.content.confidence))
            replaceAsset(temporaryDirectory, assets, "$prefix/alpha.r8", LayeredDepthScalarAssetCodec.encodeAlphaR8(layer.content.alpha))
            replaceAsset(temporaryDirectory, assets, "$prefix/color.rgb8", encodePremultipliedSrgbRgb8(layer.content))
        }
        val finalManifest = scalarManifest.copy(
            assets = assets.sortedBy { it.path },
            warnings = scalarManifest.warnings.filterNot { it.contains("Scalar-only staging package") },
            assetCompleteness = LayeredDepthAssetCompleteness.RENDERABLE,
        )
        validator.writeManifest(temporaryDirectory, finalManifest)
        return validator.readAndValidate(temporaryDirectory)
    }

    private fun replaceAsset(
        directory: File,
        assets: MutableList<LayeredDepthAsset>,
        relativePath: String,
        bytes: ByteArray,
    ) {
        val file = File(directory, relativePath)
        val parent = requireNotNull(file.parentFile)
        require(parent.isDirectory || parent.mkdirs())
        file.writeBytes(bytes)
        assets.removeAll { it.path == relativePath }
        assets += LayeredDepthAsset(relativePath, bytes.size.toLong(), sha256Hex(bytes))
    }

    private fun encodePremultipliedSrgbRgb8(content: InpaintedLayer): ByteArray =
        ByteArray(content.premultipliedSrgb.size) { index ->
            (content.premultipliedSrgb[index] * 255f).roundToInt().coerceIn(0, 255).toByte()
        }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
