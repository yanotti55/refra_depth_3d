package com.dot.gallery.feature_node.depthphoto.pipeline

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Versioned, renderer-independent description of a published layered-depth asset. */
@Serializable
data class LayeredDepthManifest(
    val schemaVersion: Int,
    val generatorVersion: String,
    val sourceFingerprint: String,
    val modelId: String,
    val modelSha256: String?,
    val pipelineConfigurationHash: String,
    val qualityProfile: DepthPhotoQualityProfile,
    val width: Int,
    val height: Int,
    val coordinateConvention: String,
    val depthConvention: String,
    val recommendedCamera: LayeredDepthCameraParameters,
    val layers: List<LayeredDepthLayerMetadata>,
    val assets: List<LayeredDepthAsset>,
    val generationDurationMillis: Long? = null,
    val peakMemoryBytes: Long? = null,
    val warnings: List<String> = emptyList(),
    val assetCompleteness: LayeredDepthAssetCompleteness = LayeredDepthAssetCompleteness.RENDERABLE,
) {
    init {
        require(schemaVersion == CURRENT_SCHEMA_VERSION)
        require(generatorVersion.isNotBlank() && sourceFingerprint.isNotBlank() && modelId.isNotBlank())
        require(modelSha256 == null || modelSha256.isSha256())
        require(pipelineConfigurationHash.isSha256())
        require(width > 0 && height > 0)
        require(coordinateConvention == ORIENTED_IMAGE_COORDINATES)
        require(depthConvention == NORMALIZED_INVERSE_DEPTH)
        require(layers.isNotEmpty())
        require(layers.map { it.id }.toSet().size == layers.size)
        require(assets.isNotEmpty())
        require(assets.map { it.path }.toSet().size == assets.size)
        require(generationDurationMillis == null || generationDurationMillis >= 0)
        require(peakMemoryBytes == null || peakMemoryBytes >= 0)
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        const val ORIENTED_IMAGE_COORDINATES = "exif-oriented-image-v1"
        const val NORMALIZED_INVERSE_DEPTH = "normalized-inverse-depth-v1"
    }
}

/** A scalar-only staging package cannot reach the renderer or published cache. */
@Serializable
enum class LayeredDepthAssetCompleteness { SCALAR_ONLY, RENDERABLE }

@Serializable
data class LayeredDepthCameraParameters(
    val maxTranslationX: Float,
    val maxTranslationY: Float,
    val nearClip: Float,
    val farClip: Float,
) {
    init {
        require(maxTranslationX.isFinite() && maxTranslationX >= 0f)
        require(maxTranslationY.isFinite() && maxTranslationY >= 0f)
        require(nearClip.isFinite() && farClip.isFinite() && nearClip > 0f && nearClip < farClip)
    }
}

@Serializable
data class LayeredDepthLayerMetadata(
    val id: String,
    val zOrder: Int,
    val bounds: LayeredDepthBounds,
    val observedPixelCount: Int,
) {
    init {
        require(id.isNotBlank() && zOrder >= 0 && observedPixelCount > 0)
    }
}

@Serializable
data class LayeredDepthBounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    init {
        require(left.isFinite() && top.isFinite() && right.isFinite() && bottom.isFinite())
        require(left in 0f..1f && top in 0f..1f && right in 0f..1f && bottom in 0f..1f)
        require(left < right && top < bottom)
    }
}

@Serializable
data class LayeredDepthAsset(val path: String, val byteSize: Long, val sha256: String) {
    init {
        require(path.isSafePackagePath())
        require(byteSize >= 0)
        require(sha256.isSha256())
    }
}

data class LayeredDepthCacheKeyInput(
    val sourceFingerprint: String,
    val modelId: String,
    val modelSha256: String?,
    val preprocessingVersion: String,
    val refinementVersion: String,
    val decompositionVersion: String,
    val inpaintingVersion: String,
    val schemaVersion: Int,
    val qualityProfile: DepthPhotoQualityProfile,
) {
    init {
        require(sourceFingerprint.isNotBlank() && modelId.isNotBlank())
        require(modelSha256 == null || modelSha256.isSha256())
        require(preprocessingVersion.isNotBlank() && refinementVersion.isNotBlank())
        require(decompositionVersion.isNotBlank() && inpaintingVersion.isNotBlank())
        require(schemaVersion == LayeredDepthManifest.CURRENT_SCHEMA_VERSION)
    }
}

object LayeredDepthCacheKey {
    fun create(input: LayeredDepthCacheKeyInput): String = sha256Hex(
        listOf(
            "source=${input.sourceFingerprint}",
            "model=${input.modelId}",
            "modelSha256=${input.modelSha256.orEmpty()}",
            "preprocessing=${input.preprocessingVersion}",
            "refinement=${input.refinementVersion}",
            "decomposition=${input.decompositionVersion}",
            "inpainting=${input.inpaintingVersion}",
            "schema=${input.schemaVersion}",
            "quality=${input.qualityProfile.name}",
        ).joinToString("\n").toByteArray(Charsets.UTF_8),
    )
}

class LayeredDepthPackageValidationException(message: String) : IllegalStateException(message)

/** Validates manifest conventions and every declared asset before rendering or cache publication. */
class LayeredDepthPackageValidator(
    private val json: Json = Json { ignoreUnknownKeys = false; encodeDefaults = true },
) {
    fun readAndValidate(directory: File): LayeredDepthManifest {
        require(directory.isDirectory) { "Package directory does not exist: $directory" }
        val manifestFile = File(directory, MANIFEST_FILE_NAME)
        if (!manifestFile.isFile) throw LayeredDepthPackageValidationException("Package manifest is missing.")
        val manifest = try {
            json.decodeFromString<LayeredDepthManifest>(manifestFile.readText(Charsets.UTF_8))
        } catch (error: Exception) {
            throw LayeredDepthPackageValidationException("Package manifest is invalid: ${error.message}")
        }
        validateAssets(directory, manifest)
        return manifest
    }

    fun writeManifest(directory: File, manifest: LayeredDepthManifest) {
        require(directory.isDirectory) { "Package directory must exist before writing its manifest." }
        File(directory, MANIFEST_FILE_NAME).writeText(json.encodeToString(manifest), Charsets.UTF_8)
    }

    private fun validateAssets(directory: File, manifest: LayeredDepthManifest) {
        manifest.assets.forEach { asset ->
            val assetFile = File(directory, asset.path)
            if (!assetFile.isFile || assetFile.canonicalFile.parentFile?.let { it == directory.canonicalFile } == false && !assetFile.canonicalPath.startsWith(directory.canonicalPath + File.separator)) {
                throw LayeredDepthPackageValidationException("Package asset is missing or escapes the package: ${asset.path}")
            }
            if (assetFile.length() != asset.byteSize) {
                throw LayeredDepthPackageValidationException("Package asset size mismatch: ${asset.path}")
            }
            if (sha256Hex(assetFile) != asset.sha256) {
                throw LayeredDepthPackageValidationException("Package asset SHA-256 mismatch: ${asset.path}")
            }
        }
    }

    companion object { const val MANIFEST_FILE_NAME = "manifest.json" }
}

/** Publishes only a fully validated temporary package with an atomic same-volume rename. */
class LayeredDepthPackagePublisher(
    private val validator: LayeredDepthPackageValidator = LayeredDepthPackageValidator(),
) {
    fun publish(temporaryDirectory: File, destinationDirectory: File): LayeredDepthManifest {
        require(temporaryDirectory.isDirectory && temporaryDirectory.name.startsWith(".tmp-")) {
            "Only a depth-photo temporary package may be published."
        }
        require(temporaryDirectory.parentFile?.canonicalFile == destinationDirectory.parentFile?.canonicalFile) {
            "Package publication requires temporary and destination directories to share a parent."
        }
        require(!destinationDirectory.exists()) { "Refusing to replace an existing package." }
        val manifest = validator.readAndValidate(temporaryDirectory)
        require(manifest.assetCompleteness == LayeredDepthAssetCompleteness.RENDERABLE) {
            "A scalar-only package must receive RGB completion before publication."
        }
        try {
            Files.move(temporaryDirectory.toPath(), destinationDirectory.toPath(), ATOMIC_MOVE)
        } catch (error: AtomicMoveNotSupportedException) {
            throw LayeredDepthPackageValidationException("Atomic package publication is unavailable: ${error.message}")
        }
        return manifest
    }

    /** Removes only expired, canonical direct-child temporary packages. */
    fun cleanAbandonedTemporaryPackages(parentDirectory: File, nowMillis: Long, minimumAgeMillis: Long): Int {
        require(parentDirectory.isDirectory)
        require(minimumAgeMillis >= 0)
        val canonicalParent = parentDirectory.canonicalFile
        return parentDirectory.listFiles().orEmpty()
            .filter { candidate ->
                candidate.isDirectory &&
                    candidate.name.startsWith(".tmp-") &&
                    candidate.canonicalFile.parentFile == canonicalParent &&
                    nowMillis - candidate.lastModified() >= minimumAgeMillis
            }
            .count { temporary -> temporary.deleteRecursively() }
    }
}

private fun String.isSha256(): Boolean = matches(Regex("[0-9a-f]{64}"))

private fun String.isSafePackagePath(): Boolean =
    isNotBlank() && !startsWith('/') && !startsWith('\\') && !contains("\\") &&
        split('/').all { it.isNotBlank() && it != "." && it != ".." }

private fun sha256Hex(file: File): String = file.inputStream().use { input ->
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        digest.update(buffer, 0, read)
    }
    digest.digest().joinToString("") { "%02x".format(it) }
}

private fun sha256Hex(input: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(input).joinToString("") { "%02x".format(it) }
