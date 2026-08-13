package com.dot.gallery.feature_node.depthphoto.pipeline

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LayeredDepthPackageTest {
    private val validator = LayeredDepthPackageValidator()

    @Test fun validPackageRequiresMatchingAssetHashes() {
        val root = Files.createTempDirectory("ldi-package-test").toFile()
        try {
            val temporary = File(root, ".tmp-valid").also(File::mkdir)
            val asset = File(temporary, "preview.webp").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            validator.writeManifest(temporary, manifest(asset))

            assertEquals(1, validator.readAndValidate(temporary).assets.size)

            asset.writeBytes(byteArrayOf(9))
            assertThrows(LayeredDepthPackageValidationException::class.java) {
                validator.readAndValidate(temporary)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun publisherMovesOnlyValidatedTemporaryPackageWithoutReplacingDestination() {
        val root = Files.createTempDirectory("ldi-package-publish").toFile()
        try {
            val temporary = File(root, ".tmp-package").also(File::mkdir)
            val asset = File(temporary, "preview.webp").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            validator.writeManifest(temporary, manifest(asset))
            val destination = File(root, "cache-key")

            val published = LayeredDepthPackagePublisher(validator).publish(temporary, destination)

            assertEquals("source-fingerprint", published.sourceFingerprint)
            assertFalse(temporary.exists())
            assertTrue(File(destination, LayeredDepthPackageValidator.MANIFEST_FILE_NAME).isFile)
            assertThrows(IllegalArgumentException::class.java) {
                LayeredDepthPackagePublisher(validator).publish(destination, destination)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun cacheKeyChangesForEveryGenerationInput() {
        val base = LayeredDepthCacheKeyInput(
            sourceFingerprint = "source-a",
            modelId = "model-a",
            modelSha256 = hash("model"),
            preprocessingVersion = "preprocessing-a",
            refinementVersion = "refinement-a",
            decompositionVersion = "decomposition-a",
            inpaintingVersion = "inpainting-a",
            schemaVersion = LayeredDepthManifest.CURRENT_SCHEMA_VERSION,
            qualityProfile = DepthPhotoQualityProfile.PREVIEW,
        )
        val original = LayeredDepthCacheKey.create(base)
        val variants = listOf(
            base.copy(sourceFingerprint = "source-b"),
            base.copy(modelId = "model-b"),
            base.copy(modelSha256 = hash("other-model")),
            base.copy(preprocessingVersion = "preprocessing-b"),
            base.copy(refinementVersion = "refinement-b"),
            base.copy(decompositionVersion = "decomposition-b"),
            base.copy(inpaintingVersion = "inpainting-b"),
            base.copy(qualityProfile = DepthPhotoQualityProfile.HIGH),
        )

        variants.forEach { variant -> assertNotEquals(original, LayeredDepthCacheKey.create(variant)) }
    }

    @Test fun cleanupOnlyRemovesExpiredTemporaryDirectChildren() {
        val root = Files.createTempDirectory("ldi-package-cleanup").toFile()
        try {
            val expired = File(root, ".tmp-expired").also(File::mkdir).apply { setLastModified(1_000L) }
            val recent = File(root, ".tmp-recent").also(File::mkdir).apply { setLastModified(9_500L) }
            val published = File(root, "published-package").also(File::mkdir).apply { setLastModified(1_000L) }

            val removed = LayeredDepthPackagePublisher(validator).cleanAbandonedTemporaryPackages(
                parentDirectory = root,
                nowMillis = 10_000L,
                minimumAgeMillis = 1_000L,
            )

            assertEquals(1, removed)
            assertFalse(expired.exists())
            assertTrue(recent.exists())
            assertTrue(published.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    private fun manifest(asset: File) = LayeredDepthManifest(
        schemaVersion = LayeredDepthManifest.CURRENT_SCHEMA_VERSION,
        generatorVersion = "test-generator",
        sourceFingerprint = "source-fingerprint",
        modelId = "model-id",
        modelSha256 = null,
        pipelineConfigurationHash = hash("config"),
        qualityProfile = DepthPhotoQualityProfile.PREVIEW,
        width = 2,
        height = 2,
        coordinateConvention = LayeredDepthManifest.ORIENTED_IMAGE_COORDINATES,
        depthConvention = LayeredDepthManifest.NORMALIZED_INVERSE_DEPTH,
        recommendedCamera = LayeredDepthCameraParameters(.02f, .02f, .1f, 10f),
        layers = listOf(LayeredDepthLayerMetadata("near", 0, LayeredDepthBounds(0f, 0f, 1f, 1f), 4)),
        assets = listOf(LayeredDepthAsset("preview.webp", asset.length(), hash(asset.readBytes()))),
    )

    private fun hash(input: String): String = hash(input.toByteArray())

    private fun hash(input: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(input).joinToString("") { "%02x".format(it) }
}
