package com.dot.gallery.feature_node.depthphoto.renderer

import com.dot.gallery.feature_node.depthphoto.pipeline.RenderableLayeredDepthPackage

/** Builds independent mesh plans only from a validated renderable LDI package. */
object LayeredDepthPackageMeshPlanner {
    data class PlannedLayer(val id: String, val zOrder: Int, val mesh: LayeredDepthMeshPlanner.Plan)

    fun create(packageInput: RenderableLayeredDepthPackage, gridLongAxis: Int = 96): List<PlannedLayer> {
        val metadataById = packageInput.manifest.layers.associateBy { it.id }
        val pixelCount = packageInput.manifest.width * packageInput.manifest.height
        val farthestZOrder = packageInput.layers.maxOf { it.zOrder }
        return packageInput.layers.sortedByDescending { it.zOrder }.map { layer ->
            val metadata = requireNotNull(metadataById[layer.id])
            PlannedLayer(
                id = layer.id,
                zOrder = layer.zOrder,
                mesh = LayeredDepthMeshPlanner.create(
                    LayeredDepthMeshPlanner.Input(
                        width = packageInput.manifest.width,
                        height = packageInput.manifest.height,
                        bounds = metadata.bounds,
                        inverseDepth = LayeredDepthRawAssetDecoder.decodeR16f(layer.inverseDepth, pixelCount),
                        alpha = LayeredDepthRawAssetDecoder.decodeR8(layer.alpha, pixelCount),
                        gridLongAxis = gridLongAxis,
                        // The fully completed far backdrop must remain continuous even across
                        // a scene-depth edge; nearer layers cover any visible discontinuity.
                        maximumDepthGap = if (layer.zOrder == farthestZOrder) 1f else .15f,
                    ),
                ),
            )
        }
    }
}
