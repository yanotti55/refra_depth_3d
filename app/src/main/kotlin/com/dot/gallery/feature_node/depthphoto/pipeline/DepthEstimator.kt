package com.dot.gallery.feature_node.depthphoto.pipeline

/**
 * Renderer-independent contract for a relative-depth backend.
 *
 * Pixels use EXIF-oriented image coordinates and linearized model input values;
 * no implementation may infer a physical distance from this result.
 */
interface DepthEstimator : AutoCloseable {
    val descriptor: DepthModelDescriptor

    suspend fun estimate(
        input: NormalizedImage,
        profile: DepthPhotoQualityProfile,
    ): RawDepthEstimate
}

enum class DepthPhotoQualityProfile { PREVIEW, HIGH, ULTRA }

enum class RawDepthDirection { UNKNOWN, LARGER_IS_NEARER, LARGER_IS_FARTHER }

data class DepthModelDescriptor(
    val id: String,
    val version: String,
    val sourceUrl: String,
    val sourceRevision: String,
    val codeLicense: String,
    val weightLicense: String,
    val artifactFileName: String,
    val artifactSha256: String?,
    val rawDepthDirection: RawDepthDirection,
) {
    init {
        require(sourceRevision.matches(Regex("[0-9a-f]{40}")))
    }
}

/** sRGB RGB pixels in canonical oriented coordinates, normalized to the inclusive 0..1 range. */
data class NormalizedImage(
    val width: Int,
    val height: Int,
    val sRgb: FloatArray,
) {
    init {
        require(width > 0 && height > 0) { "Image dimensions must be positive." }
        require(sRgb.size == width * height * CHANNEL_COUNT) { "Expected RGB pixels for every image pixel." }
        require(sRgb.all { it.isFinite() && it in 0f..1f }) { "sRGB values must be finite and in 0..1." }
    }

    companion object { const val CHANNEL_COUNT = 3 }
}

data class RawDepthEstimate(
    val width: Int,
    val height: Int,
    val values: FloatArray,
    val confidence: FloatArray? = null,
) {
    init {
        require(width > 0 && height > 0)
        require(values.size == width * height)
        require(confidence == null || confidence.size == values.size)
    }
}

/**
 * Preview-only, fixed-square export of the selected Depth Anything V2 Small
 * source/checkpoint. The artifact is installed locally after hash verification;
 * it is intentionally not shipped in the repository or APK.
 */
object DepthAnythingV2SmallCandidate {
    val descriptor = DepthModelDescriptor(
        id = "depth-anything-v2-small",
        version = "vits",
        sourceUrl = "https://github.com/DepthAnything/Depth-Anything-V2",
        sourceRevision = "a561b849ebae10a6f5ef49e26c83cbbcd36c71bf",
        codeLicense = "Apache-2.0",
        weightLicense = "Apache-2.0",
        artifactFileName = "depth_anything_v2_vits.onnx",
        artifactSha256 = "a0a8cbee1915ec139efd02bb5703572ff1a3f585d6ee6e64ad368ffbd2eba19e",
        rawDepthDirection = RawDepthDirection.LARGER_IS_NEARER,
    )
}
