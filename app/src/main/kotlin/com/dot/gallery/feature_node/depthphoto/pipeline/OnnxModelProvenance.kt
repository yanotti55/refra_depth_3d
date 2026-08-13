package com.dot.gallery.feature_node.depthphoto.pipeline

/** Metadata extracted from an ONNX graph before Android accepts it for inference. */
data class OnnxModelProvenance(
    val sourceRevision: String,
    val checkpoint: ModelArtifactSpec,
    val onnx: ModelArtifactSpec,
    val opset: Int,
    val inputName: String,
    val inputDimensions: List<OnnxDimension>,
    val outputName: String,
) {
    init {
        require(sourceRevision.matches(Regex("[0-9a-f]{40}")))
        require(opset >= MINIMUM_SUPPORTED_OPSET)
        require(inputName.isNotBlank() && outputName.isNotBlank())
        require(inputDimensions.size == INPUT_RANK)
    }

    companion object {
        const val INPUT_RANK = 4
        const val MINIMUM_SUPPORTED_OPSET = 18
    }
}

/** Exactly one form must be present: an ONNX fixed dimension or a symbolic dynamic dimension. */
data class OnnxDimension(val fixedSize: Long? = null, val symbol: String? = null) {
    init {
        require((fixedSize != null) xor (symbol != null))
        require(fixedSize == null || fixedSize > 0)
        require(symbol == null || symbol.isNotBlank())
    }

    val isDynamic: Boolean get() = symbol != null
}

class InvalidOnnxModelProvenanceException(message: String) : IllegalArgumentException(message)

/** Prevents a static export from silently replacing the variable-aspect-ratio model contract. */
object OnnxModelProvenanceValidator {
    fun validate(provenance: OnnxModelProvenance, descriptor: DepthModelDescriptor) {
        if (provenance.sourceRevision != descriptor.sourceRevision) {
            throw InvalidOnnxModelProvenanceException("ONNX provenance does not match the pinned model source revision.")
        }
        if (provenance.onnx.fileName != descriptor.artifactFileName || provenance.onnx.sha256 != descriptor.artifactSha256) {
            throw InvalidOnnxModelProvenanceException("ONNX provenance does not match the selected artifact.")
        }
        val dimensions = provenance.inputDimensions
        if (dimensions[0].fixedSize != 1L || dimensions[1].fixedSize != 3L) {
            throw InvalidOnnxModelProvenanceException("Depth model input must be NCHW with batch 1 and three channels.")
        }
        if (!dimensions[2].isDynamic || !dimensions[3].isDynamic) {
            throw InvalidOnnxModelProvenanceException("Depth model input height and width must remain dynamic.")
        }
    }
}
