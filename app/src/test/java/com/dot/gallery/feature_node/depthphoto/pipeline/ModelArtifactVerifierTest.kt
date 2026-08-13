package com.dot.gallery.feature_node.depthphoto.pipeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ModelArtifactVerifierTest {
    @Test fun verifiedCandidateIsPublishedWithExpectedProvenance() {
        val root = Files.createTempDirectory("depth-model-test").toFile()
        try {
            val candidate = File(root, "candidate.onnx").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
            val spec = ModelArtifactSpec(
                fileName = "depth.onnx",
                byteSize = candidate.length(),
                sha256 = ModelArtifactVerifier.sha256(candidate),
                sourceRevision = "0123456789abcdef0123456789abcdef01234567",
            )
            val installed = ModelArtifactVerifier.installAtomically(candidate, File(root, "models"), spec)
            assertEquals(spec.sha256, ModelArtifactVerifier.sha256(installed))
            assertEquals("depth.onnx", installed.name)
            assertFalse(File(installed.parentFile, ".depth.onnx.installing").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun alteredOrUnpinnedArtifactsAreRejectedBeforePublication() {
        val root = Files.createTempDirectory("depth-model-test").toFile()
        try {
            val candidate = File(root, "candidate.onnx").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val spec = ModelArtifactSpec(
                fileName = "depth.onnx",
                byteSize = 3,
                sha256 = "0".repeat(64),
                sourceRevision = "0123456789abcdef0123456789abcdef01234567",
            )
            assertThrows(ModelArtifactVerificationException::class.java) {
                ModelArtifactVerifier.installAtomically(candidate, File(root, "models"), spec)
            }
            assertFalse(File(root, "models/depth.onnx").exists())
            assertThrows(IllegalArgumentException::class.java) {
                ModelArtifactSpec("depth.onnx", 1, "0".repeat(64), "main")
            }
        } finally {
            root.deleteRecursively()
        }
    }
}
