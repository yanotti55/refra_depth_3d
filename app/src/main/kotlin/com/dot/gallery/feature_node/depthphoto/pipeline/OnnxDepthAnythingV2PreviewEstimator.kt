package com.dot.gallery.feature_node.depthphoto.pipeline

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.FloatBuffer
import java.util.Collections
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Local-only ONNX Runtime adapter for the verified fixed-518 Depth Anything V2
 * Small export. It is deliberately Preview-only: High and Ultra require a
 * variable-aspect-ratio model that has passed their separate admission gate.
 */
class OnnxDepthAnythingV2PreviewEstimator(
    private val modelFile: File,
    override val descriptor: DepthModelDescriptor = DepthAnythingV2SmallCandidate.descriptor,
    private val environment: OrtEnvironment = OrtEnvironment.getEnvironment(),
) : DepthEstimator {
    private val session: OrtSession

    init {
        val hash = requireNotNull(descriptor.artifactSha256) { "An ONNX estimator requires a pinned artifact hash." }
        require(descriptor == DepthAnythingV2SmallCandidate.descriptor) { "Only the pinned Preview model descriptor is supported." }
        check(hash == DepthAnythingV2SmallPreviewArtifact.spec.sha256)
        ModelArtifactVerifier.verifyInstalledOnce(modelFile, DepthAnythingV2SmallPreviewArtifact.spec)
        session = OrtSession.SessionOptions().use { options ->
            // CPU inference is deterministic across this setting; let ORT use the
            // device's available worker threads instead of the serial default.
            options.setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
            options.setInterOpNumThreads(1)
            environment.createSession(modelFile.absolutePath, options)
        }
        val shape = session.inputInfo.values.singleOrNull()?.info?.let { it as? ai.onnxruntime.TensorInfo }?.shape
            ?: throw IllegalStateException("Depth ONNX model must expose exactly one tensor input.")
        check(shape.size == 4 && shape[0] == 1L && shape[1] == 3L &&
            (shape[2] == FixedSquareDepthPreprocessor.INPUT_SIZE.toLong() || shape[2] < 0L) &&
            (shape[3] == FixedSquareDepthPreprocessor.INPUT_SIZE.toLong() || shape[3] < 0L)) {
            "Preview ONNX model must accept NCHW 1x3x518x518 input."
        }
    }

    override suspend fun estimate(input: NormalizedImage, profile: DepthPhotoQualityProfile): RawDepthEstimate =
        withContext(Dispatchers.Default) {
            require(profile == DepthPhotoQualityProfile.PREVIEW) {
                "The fixed-square ONNX export supports Preview only; $profile requires an eligible variable-aspect model."
            }
            coroutineContext.ensureActive()
            val prepared = FixedSquareDepthPreprocessor.prepare(input)
            val rawSquare = OnnxTensor.createTensor(
                environment,
                FloatBuffer.wrap(prepared.nchw),
                longArrayOf(1, 3, FixedSquareDepthPreprocessor.INPUT_SIZE.toLong(), FixedSquareDepthPreprocessor.INPUT_SIZE.toLong()),
            ).use { tensor ->
                session.run(Collections.singletonMap(session.inputNames.single(), tensor)).use { results ->
                    val output = results[0] as? OnnxTensor ?: error("Depth ONNX output must be a tensor.")
                    output.floatBuffer.let { buffer ->
                        buffer.rewind()
                        FloatArray(buffer.remaining()).also(buffer::get)
                    }
                }
            }
            coroutineContext.ensureActive()
            RawDepthEstimate(
                width = input.width,
                height = input.height,
                values = FixedSquareDepthPreprocessor.restoreDepth(rawSquare, prepared),
                confidence = null,
            )
        }

    override fun close() = session.close()
}

/** Local installation entry point; callers supply a user-approved, staged model file. */
object DepthAnythingV2SmallPreviewArtifact {
    val spec = ModelArtifactSpec(
        fileName = "depth_anything_v2_vits.onnx",
        byteSize = 98_990_827L,
        sha256 = "a0a8cbee1915ec139efd02bb5703572ff1a3f585d6ee6e64ad368ffbd2eba19e",
        sourceRevision = "a561b849ebae10a6f5ef49e26c83cbbcd36c71bf",
    )

    fun install(candidate: File, destinationDirectory: File): File =
        ModelArtifactVerifier.installAtomically(candidate, destinationDirectory, spec)
}
