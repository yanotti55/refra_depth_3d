package com.dot.gallery.feature_node.depthphoto.pipeline

import java.io.File
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Cancellation-aware Preview pipeline that keeps model inference independent
 * from the validated, atomically published LDI package boundary.
 */
class PreviewDepthPhotoGenerator(
    private val estimator: DepthEstimator,
    private val refiner: DepthRefiner = EdgeAwareDepthRefiner(),
    private val decomposer: LayerDecomposer = PreviewLayerDecomposer(),
    private val disocclusionMaskCalculator: DisocclusionMaskCalculator = ConservativeDisocclusionMaskCalculator(),
    private val completer: LayerDepthCompleter = PreviewLayerDepthCompleter(),
    private val stager: LayeredDepthScalarPackageStager = LayeredDepthScalarPackageStager(),
    private val finalizer: LayeredDepthRenderablePackageFinalizer = LayeredDepthRenderablePackageFinalizer(),
    private val publisher: LayeredDepthPackagePublisher = LayeredDepthPackagePublisher(),
    private val validator: LayeredDepthPackageValidator = LayeredDepthPackageValidator(),
) {
    suspend fun generate(input: PreviewDepthPhotoGenerationInput): PreviewDepthPhotoGenerationResult {
        require(input.cacheParent.isDirectory)
        require(!input.destinationDirectory.exists()) { "Refusing to overwrite an existing depth package." }
        val startedAt = System.nanoTime()
        var temporary: File? = null
        try {
            coroutineContext.ensureActive()
            val raw = estimator.estimate(input.image, DepthPhotoQualityProfile.PREVIEW)
            require(raw.width == input.image.width && raw.height == input.image.height) {
                "Depth estimator must restore output to canonical oriented image coordinates."
            }
            val normalized = DepthNormalization.normalize(raw, estimator.descriptor.rawDepthDirection)
            val refined = refiner.refine(input.image, normalized, DepthPhotoQualityProfile.PREVIEW)
            coroutineContext.ensureActive()
            val decomposition = decomposer.decompose(input.image, refined, DepthPhotoQualityProfile.PREVIEW)
            val metadata = LayeredDepthScalarPackageMetadata(
                generatorVersion = GENERATOR_VERSION,
                sourceFingerprint = input.sourceFingerprint,
                modelId = estimator.descriptor.id,
                modelSha256 = estimator.descriptor.artifactSha256,
                pipelineConfigurationHash = input.pipelineConfigurationHash,
                qualityProfile = DepthPhotoQualityProfile.PREVIEW,
                recommendedCamera = input.recommendedCamera,
                generationDurationMillis = null,
                warnings = input.warnings,
            )
            temporary = stager.stage(input.cacheParent, input.temporaryName, refined, decomposition, metadata)
            val completed = decomposition.layers.map { layer ->
                coroutineContext.ensureActive()
                completeLayer(input.image, layer, decomposition, refined, input.recommendedCamera)
            }
            val finalized = finalizer.finalize(temporary, completed)
            validator.writeManifest(
                temporary,
                finalized.copy(generationDurationMillis = (System.nanoTime() - startedAt) / NANOS_PER_MILLISECOND),
            )
            validator.readAndValidate(temporary)
            val manifest = publisher.publish(temporary, input.destinationDirectory)
            temporary = null
            return PreviewDepthPhotoGenerationResult(
                packageDirectory = input.destinationDirectory,
                manifest = manifest,
                generationDurationMillis = (System.nanoTime() - startedAt) / NANOS_PER_MILLISECOND,
            )
        } finally {
            temporary?.takeIf(File::exists)?.deleteRecursively()
        }
    }

    private suspend fun completeLayer(
        image: NormalizedImage,
        layer: DepthLayer,
        decomposition: LayerDecomposition,
        depth: NormalizedDepth,
        camera: LayeredDepthCameraParameters,
    ): CompletedDepthLayer {
        val foregroundLayers = decomposition.layers.filter { it.zOrder < layer.zOrder }
        val required = BooleanArray(layer.observedMask.size)
        var maximumX = 0
        var maximumY = 0
        foregroundLayers.forEach { foreground ->
            val mask = disocclusionMaskCalculator.calculate(
                DisocclusionMaskInput(
                    width = layer.width,
                    height = layer.height,
                    foregroundMask = foreground.observedMask,
                    foregroundInverseDepth = foreground.inverseDepth,
                    backgroundInverseDepth = depth.inverseDepth,
                    maximumTranslationX = camera.maxTranslationX,
                    maximumTranslationY = camera.maxTranslationY,
                ),
            )
            mask.requiredMask.indices.forEach { index -> required[index] = required[index] || mask.requiredMask[index] }
            maximumX = maxOf(maximumX, mask.maximumDisparityPixelsX)
            maximumY = maxOf(maximumY, mask.maximumDisparityPixelsY)
        }
        val maxGeneratedDepth = foregroundLayers
            .flatMap { foreground -> foreground.observedMask.indices.filter { foreground.observedMask[it] }.map(foreground.inverseDepth::get) }
            .minOrNull()
            ?: 1f
        return completer.complete(
            LayerCompletionInput(
                image = image,
                layer = layer,
                disocclusionMask = DisocclusionMask(layer.width, layer.height, required, maximumX, maximumY),
                maximumGeneratedInverseDepth = maxGeneratedDepth,
                // A complete far backdrop prevents transparent mesh gaps from exposing the clear color.
                coverEntireImage = layer.zOrder == decomposition.layers.maxOf { it.zOrder },
            ),
            DepthPhotoQualityProfile.PREVIEW,
        )
    }

    private companion object {
        const val GENERATOR_VERSION = "preview-depth-photo-generator-v2-complete-backdrop"
        const val NANOS_PER_MILLISECOND = 1_000_000L
    }
}

data class PreviewDepthPhotoGenerationInput(
    val image: NormalizedImage,
    val sourceFingerprint: String,
    val pipelineConfigurationHash: String,
    val cacheParent: File,
    val temporaryName: String,
    val destinationDirectory: File,
    val recommendedCamera: LayeredDepthCameraParameters = LayeredDepthCameraParameters(.03f, .03f, .1f, 10f),
    val warnings: List<String> = emptyList(),
) {
    init {
        require(sourceFingerprint.isNotBlank() && pipelineConfigurationHash.matches(Regex("[0-9a-f]{64}")))
        require(temporaryName.startsWith(".tmp-") && temporaryName.none { it == '/' || it == '\\' })
        require(destinationDirectory.parentFile?.canonicalFile == cacheParent.canonicalFile)
    }
}

data class PreviewDepthPhotoGenerationResult(
    val packageDirectory: File,
    val manifest: LayeredDepthManifest,
    val generationDurationMillis: Long,
)
