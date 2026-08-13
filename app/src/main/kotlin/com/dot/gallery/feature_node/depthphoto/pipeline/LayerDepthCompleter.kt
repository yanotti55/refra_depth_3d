package com.dot.gallery.feature_node.depthphoto.pipeline

/** Replaceable stage that turns observed layer ownership plus a disocclusion requirement into final layer pixels. */
interface LayerDepthCompleter {
    suspend fun complete(input: LayerCompletionInput, profile: DepthPhotoQualityProfile): CompletedDepthLayer
}

data class LayerCompletionInput(
    val image: NormalizedImage,
    val layer: DepthLayer,
    val disocclusionMask: DisocclusionMask,
    val maximumGeneratedInverseDepth: Float,
    /** The far layer is a safety backdrop: it must cover every source pixel. */
    val coverEntireImage: Boolean = false,
) {
    init {
        require(image.width == layer.width && image.height == layer.height)
        require(disocclusionMask.width == layer.width && disocclusionMask.height == layer.height)
        require(maximumGeneratedInverseDepth.isFinite() && maximumGeneratedInverseDepth in 0f..1f)
    }
}

data class CompletedDepthLayer(
    val id: String,
    val zOrder: Int,
    val bounds: NormalizedBounds,
    val content: InpaintedLayer,
) {
    init { require(id.isNotBlank()) }
}

/** Preview orchestration that preserves observed pixels while delegating all completion to [BackgroundInpainter]. */
class PreviewLayerDepthCompleter(
    private val backgroundInpainter: BackgroundInpainter = NearestObservedBackgroundInpainter(),
) : LayerDepthCompleter {
    override suspend fun complete(input: LayerCompletionInput, profile: DepthPhotoQualityProfile): CompletedDepthLayer {
        require(profile == DepthPhotoQualityProfile.PREVIEW) {
            "PreviewLayerDepthCompleter only implements the Preview profile."
        }
        val requiredMask = BooleanArray(input.layer.observedMask.size) { pixel ->
            input.coverEntireImage || input.layer.observedMask[pixel] || input.disocclusionMask.requiredMask[pixel]
        }
        val content = backgroundInpainter.inpaint(
            LayerInpaintingInput(
                image = input.image,
                observedMask = input.layer.observedMask,
                requiredMask = requiredMask,
                inverseDepth = input.layer.inverseDepth,
                confidence = input.layer.confidence,
                maximumGeneratedInverseDepth = input.maximumGeneratedInverseDepth,
            ),
            profile,
        )
        val bounds = if (input.coverEntireImage) {
            // The safety backdrop has generated opaque content everywhere, so its
            // mesh must also cover the whole photo rather than its observed island.
            NormalizedBounds(0f, 0f, 1f, 1f)
        } else {
            input.layer.bounds
        }
        return CompletedDepthLayer(input.layer.id, input.layer.zOrder, bounds, content)
    }
}
