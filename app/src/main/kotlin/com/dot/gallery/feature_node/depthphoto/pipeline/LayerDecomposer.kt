package com.dot.gallery.feature_node.depthphoto.pipeline

/** Pluggable adaptive layer decomposition; implementations combine depth, edges, and regions. */
interface LayerDecomposer {
    suspend fun decompose(
        image: NormalizedImage,
        depth: NormalizedDepth,
        profile: DepthPhotoQualityProfile,
    ): LayerDecomposition
}

/** Canonical image-coordinate bounds for a layer's expanded mesh and completion region. */
data class NormalizedBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    init {
        require(left.isFinite() && top.isFinite() && right.isFinite() && bottom.isFinite())
        require(left in 0f..1f && top in 0f..1f && right in 0f..1f && bottom in 0f..1f)
        require(left < right && top < bottom) { "Layer bounds must have positive area." }
    }
}

/**
 * Per-layer observed-pixel ownership before disocclusion completion.
 *
 * `observedMask` does not include generated pixels. The later package stage is
 * responsible for RGB/alpha assets; depth and confidence stay linear.
 */
data class DepthLayer(
    val id: String,
    val zOrder: Int,
    val width: Int,
    val height: Int,
    val observedMask: BooleanArray,
    val inverseDepth: FloatArray,
    val confidence: FloatArray,
    val bounds: NormalizedBounds,
) {
    init {
        require(id.isNotBlank())
        require(width > 0 && height > 0)
        val pixelCount = width * height
        require(observedMask.size == pixelCount && inverseDepth.size == pixelCount && confidence.size == pixelCount)
        require(inverseDepth.all { it.isFinite() && it in 0f..1f })
        require(confidence.all { it.isFinite() && it in 0f..1f })
    }
}

/** A directed foreground-to-background relation with decomposition confidence. */
data class OcclusionRelation(
    val foregroundLayerId: String,
    val backgroundLayerId: String,
    val confidence: Float,
) {
    init {
        require(foregroundLayerId.isNotBlank() && backgroundLayerId.isNotBlank())
        require(foregroundLayerId != backgroundLayerId)
        require(confidence.isFinite() && confidence in 0f..1f)
    }
}

/** Explicit acyclic occlusion graph. Cycle resolution belongs to a decomposer, never a renderer. */
data class OcclusionGraph(
    val relations: List<OcclusionRelation>,
) {
    fun requireAcyclic(layerIds: Set<String>) {
        require(relations.all { it.foregroundLayerId in layerIds && it.backgroundLayerId in layerIds }) {
            "Occlusion relations must refer to declared layers."
        }
        val successors = relations.groupBy { it.foregroundLayerId }.mapValues { (_, edges) ->
            edges.map { it.backgroundLayerId }.toSet()
        }
        val visiting = mutableSetOf<String>()
        val visited = mutableSetOf<String>()
        fun visit(layerId: String) {
            if (layerId in visited) return
            check(layerId !in visiting) { "Occlusion graph contains a cycle at $layerId." }
            visiting += layerId
            successors[layerId].orEmpty().forEach(::visit)
            visiting -= layerId
            visited += layerId
        }
        layerIds.forEach(::visit)
    }
}

data class LayerDecomposition(
    val layers: List<DepthLayer>,
    val occlusionGraph: OcclusionGraph,
) {
    init {
        require(layers.isNotEmpty())
        require(layers.map { it.id }.toSet().size == layers.size) { "Layer IDs must be unique." }
        require(layers.map { it.zOrder }.toSet().size == layers.size) { "Layer z-order values must be unique." }
        val width = layers.first().width
        val height = layers.first().height
        require(layers.all { it.width == width && it.height == height }) { "Layer dimensions must match." }
        occlusionGraph.requireAcyclic(layers.map { it.id }.toSet())
    }
}
