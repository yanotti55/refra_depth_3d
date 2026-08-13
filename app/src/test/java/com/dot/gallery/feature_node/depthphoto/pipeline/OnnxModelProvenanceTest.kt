package com.dot.gallery.feature_node.depthphoto.pipeline

import org.junit.Assert.assertThrows
import org.junit.Test

class OnnxModelProvenanceTest {
    private val sourceRevision = "a561b849ebae10a6f5ef49e26c83cbbcd36c71bf"
    private val artifact = ModelArtifactSpec("depth.onnx", 1, "a".repeat(64), sourceRevision)
    private val descriptor = DepthModelDescriptor(
        id = "depth-anything-v2-small",
        version = "vits",
        sourceUrl = "https://github.com/DepthAnything/Depth-Anything-V2",
        sourceRevision = sourceRevision,
        codeLicense = "Apache-2.0",
        weightLicense = "Apache-2.0",
        artifactFileName = artifact.fileName,
        artifactSha256 = artifact.sha256,
        rawDepthDirection = RawDepthDirection.LARGER_IS_NEARER,
    )

    @Test fun variableAspectArtifactIsAccepted() {
        OnnxModelProvenanceValidator.validate(provenance(dynamicHeight = true, dynamicWidth = true), descriptor)
    }

    @Test fun staticSpatialExportIsRejected() {
        assertThrows(InvalidOnnxModelProvenanceException::class.java) {
            OnnxModelProvenanceValidator.validate(provenance(dynamicHeight = true, dynamicWidth = false), descriptor)
        }
    }

    @Test fun mismatchedArtifactHashIsRejected() {
        assertThrows(InvalidOnnxModelProvenanceException::class.java) {
            OnnxModelProvenanceValidator.validate(
                provenance(dynamicHeight = true, dynamicWidth = true).copy(onnx = artifact.copy(sha256 = "b".repeat(64))),
                descriptor,
            )
        }
    }

    private fun provenance(dynamicHeight: Boolean, dynamicWidth: Boolean) = OnnxModelProvenance(
        sourceRevision = sourceRevision,
        checkpoint = artifact.copy(fileName = "depth.pth"),
        onnx = artifact,
        opset = 18,
        inputName = "image",
        inputDimensions = listOf(
            OnnxDimension(fixedSize = 1), OnnxDimension(fixedSize = 3),
            if (dynamicHeight) OnnxDimension(symbol = "height") else OnnxDimension(fixedSize = 518),
            if (dynamicWidth) OnnxDimension(symbol = "width") else OnnxDimension(fixedSize = 518),
        ),
        outputName = "relative_depth",
    )
}
