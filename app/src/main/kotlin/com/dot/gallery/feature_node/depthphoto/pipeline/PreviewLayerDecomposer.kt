package com.dot.gallery.feature_node.depthphoto.pipeline

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Deterministic classical layer decomposition for the Preview profile.
 *
 * Pixels first form connected regions only across both a small inverse-depth
 * change and a weak RGB edge. Small adjacent regions are then merged before
 * the remaining regions are reduced to [maxLayers]. This deliberately avoids
 * treating depth quantiles as layers: spatial continuity and visible edges
 * affect ownership before any layer is emitted.
 */
class PreviewLayerDecomposer(
    private val maxLayers: Int = 3,
    private val depthDiscontinuity: Float = .12f,
    private val rgbEdgeThreshold: Float = .18f,
    private val boundsExpansion: Float = .04f,
) : LayerDecomposer {
    init {
        require(maxLayers in 1..8)
        require(depthDiscontinuity.isFinite() && depthDiscontinuity > 0f)
        require(rgbEdgeThreshold.isFinite() && rgbEdgeThreshold > 0f)
        require(boundsExpansion.isFinite() && boundsExpansion in 0f..1f)
    }

    override suspend fun decompose(
        image: NormalizedImage,
        depth: NormalizedDepth,
        profile: DepthPhotoQualityProfile,
    ): LayerDecomposition {
        require(profile == DepthPhotoQualityProfile.PREVIEW) {
            "PreviewLayerDecomposer only implements the Preview profile."
        }
        require(image.width == depth.width && image.height == depth.height) {
            "RGB and depth dimensions must match."
        }
        val componentIds = connectedComponents(image, depth)
        val groups = componentIds.distinct().sorted().associateWith { mutableSetOf(it) }.toMutableMap()
        val componentStats = componentStats(componentIds, image, depth)
        while (groups.size > maxLayers) {
            val source = groups.entries.minWithOrNull(
                compareBy<Map.Entry<Int, MutableSet<Int>>> { groupPixelCount(it.value, componentStats) }
                    .thenBy { it.key },
            ) ?: break
            val target = mergeTarget(source.key, groups, componentIds, componentStats, depth.width, depth.height)
            groups.getValue(target).addAll(source.value)
            groups.remove(source.key)
        }

        val orderedGroups = groups.entries
            .map { entry -> Group(entry.key, entry.value, groupStats(entry.value, componentStats)) }
            .sortedWith(compareByDescending<Group> { it.stats.meanDepth }.thenBy { it.id })
        val ownership = IntArray(componentIds.size)
        orderedGroups.forEachIndexed { layerIndex, group ->
            componentIds.indices.filter { componentIds[it] in group.componentIds }.forEach { ownership[it] = layerIndex }
        }
        val layers = orderedGroups.mapIndexed { layerIndex, group ->
            DepthLayer(
                id = "preview-layer-$layerIndex",
                zOrder = layerIndex,
                width = depth.width,
                height = depth.height,
                observedMask = BooleanArray(ownership.size) { ownership[it] == layerIndex },
                // Depth and confidence are immutable after refinement; all Preview
                // layers may safely share them instead of allocating N copies.
                inverseDepth = depth.inverseDepth,
                confidence = depth.confidence,
                bounds = expandedBounds(ownership, layerIndex, depth.width, depth.height),
            )
        }
        val relations = layers.zipWithNext().mapNotNull { (foreground, background) ->
            val foregroundDepth = orderedGroups[foreground.zOrder].stats.meanDepth
            val backgroundDepth = orderedGroups[background.zOrder].stats.meanDepth
            val separation = abs(foregroundDepth - backgroundDepth)
            if (separation < depthDiscontinuity) null else {
                OcclusionRelation(
                    foregroundLayerId = foreground.id,
                    backgroundLayerId = background.id,
                    confidence = separation.coerceIn(.05f, 1f),
                )
            }
        }
        return LayerDecomposition(layers, OcclusionGraph(relations))
    }

    private fun connectedComponents(image: NormalizedImage, depth: NormalizedDepth): IntArray {
        val ids = IntArray(depth.inverseDepth.size) { -1 }
        var nextId = 0
        for (start in ids.indices) {
            if (ids[start] != -1) continue
            ids[start] = nextId
            val queue = ArrayDeque<Int>()
            queue.addLast(start)
            while (queue.isNotEmpty()) {
                val pixel = queue.removeFirst()
                neighbors(pixel, depth.width, depth.height).forEach { neighbor ->
                    if (ids[neighbor] == -1 && joins(pixel, neighbor, image, depth)) {
                        ids[neighbor] = nextId
                        queue.addLast(neighbor)
                    }
                }
            }
            nextId++
        }
        return ids
    }

    private fun joins(first: Int, second: Int, image: NormalizedImage, depth: NormalizedDepth): Boolean =
        abs(depth.inverseDepth[first] - depth.inverseDepth[second]) <= depthDiscontinuity &&
            rgbDistance(first, second, image) <= rgbEdgeThreshold

    private fun componentStats(
        componentIds: IntArray,
        image: NormalizedImage,
        depth: NormalizedDepth,
    ): Map<Int, Stats> {
        val totals = HashMap<Int, Totals>()
        componentIds.indices.forEach { pixel ->
            val totalsForComponent = totals.getOrPut(componentIds[pixel]) { Totals() }
            val offset = pixel * NormalizedImage.CHANNEL_COUNT
            totalsForComponent.count++
            totalsForComponent.depth += depth.inverseDepth[pixel]
            totalsForComponent.red += image.sRgb[offset]
            totalsForComponent.green += image.sRgb[offset + 1]
            totalsForComponent.blue += image.sRgb[offset + 2]
        }
        return totals.mapValues { (_, total) ->
            Stats(total.count, (total.depth / total.count).toFloat(), (total.red / total.count).toFloat(), (total.green / total.count).toFloat(), (total.blue / total.count).toFloat())
        }
    }

    private fun mergeTarget(
        sourceId: Int,
        groups: Map<Int, Set<Int>>,
        componentIds: IntArray,
        stats: Map<Int, Stats>,
        width: Int,
        height: Int,
    ): Int {
        val sourceComponents = groups.getValue(sourceId)
        val adjacentGroups = mutableSetOf<Int>()
        componentIds.indices.forEach { pixel ->
            if (componentIds[pixel] !in sourceComponents) return@forEach
            neighbors(pixel, width, height).forEach { neighbor ->
                val neighborComponent = componentIds[neighbor]
                groups.entries.firstOrNull { neighborComponent in it.value }?.key
                    ?.takeIf { it != sourceId }
                    ?.let(adjacentGroups::add)
            }
        }
        val candidates = if (adjacentGroups.isNotEmpty()) adjacentGroups else groups.keys - sourceId
        val sourceStats = groupStats(sourceComponents, stats)
        return candidates.minWithOrNull(compareBy<Int> { targetId ->
            val targetStats = groupStats(groups.getValue(targetId), stats)
            abs(sourceStats.meanDepth - targetStats.meanDepth) + rgbDistance(sourceStats, targetStats)
        }.thenBy { it }) ?: error("A second group is required for merging.")
    }

    private fun groupPixelCount(componentIds: Set<Int>, stats: Map<Int, Stats>): Int =
        componentIds.sumOf { stats.getValue(it).pixelCount }

    private fun groupStats(componentIds: Set<Int>, stats: Map<Int, Stats>): Stats {
        val total = groupPixelCount(componentIds, stats)
        fun weighted(selector: (Stats) -> Float): Float =
            componentIds.sumOf { (selector(stats.getValue(it)) * stats.getValue(it).pixelCount).toDouble() }.toFloat() / total
        return Stats(total, weighted { it.meanDepth }, weighted { it.meanRed }, weighted { it.meanGreen }, weighted { it.meanBlue })
    }

    private fun expandedBounds(ownership: IntArray, layer: Int, width: Int, height: Int): NormalizedBounds {
        var left = width
        var top = height
        var right = -1
        var bottom = -1
        ownership.indices.filter { ownership[it] == layer }.forEach { pixel ->
            val x = pixel % width
            val y = pixel / width
            left = min(left, x)
            top = min(top, y)
            right = max(right, x)
            bottom = max(bottom, y)
        }
        val normalizedLeft = (left.toFloat() / width - boundsExpansion).coerceIn(0f, 1f)
        val normalizedTop = (top.toFloat() / height - boundsExpansion).coerceIn(0f, 1f)
        val normalizedRight = ((right + 1).toFloat() / width + boundsExpansion).coerceIn(0f, 1f)
        val normalizedBottom = ((bottom + 1).toFloat() / height + boundsExpansion).coerceIn(0f, 1f)
        return NormalizedBounds(normalizedLeft, normalizedTop, normalizedRight, normalizedBottom)
    }

    private fun neighbors(pixel: Int, width: Int, height: Int): List<Int> = buildList(4) {
        val x = pixel % width
        val y = pixel / width
        if (x > 0) add(pixel - 1)
        if (x + 1 < width) add(pixel + 1)
        if (y > 0) add(pixel - width)
        if (y + 1 < height) add(pixel + width)
    }

    private fun rgbDistance(first: Int, second: Int, image: NormalizedImage): Float {
        val firstOffset = first * NormalizedImage.CHANNEL_COUNT
        val secondOffset = second * NormalizedImage.CHANNEL_COUNT
        val red = image.sRgb[firstOffset] - image.sRgb[secondOffset]
        val green = image.sRgb[firstOffset + 1] - image.sRgb[secondOffset + 1]
        val blue = image.sRgb[firstOffset + 2] - image.sRgb[secondOffset + 2]
        return kotlin.math.sqrt(red * red + green * green + blue * blue)
    }

    private fun rgbDistance(first: Stats, second: Stats): Float {
        val red = first.meanRed - second.meanRed
        val green = first.meanGreen - second.meanGreen
        val blue = first.meanBlue - second.meanBlue
        return kotlin.math.sqrt(red * red + green * green + blue * blue)
    }

    private data class Group(val id: Int, val componentIds: Set<Int>, val stats: Stats)
    private data class Totals(var count: Int = 0, var depth: Double = 0.0, var red: Double = 0.0, var green: Double = 0.0, var blue: Double = 0.0)
    private data class Stats(
        val pixelCount: Int,
        val meanDepth: Float,
        val meanRed: Float,
        val meanGreen: Float,
        val meanBlue: Float,
    )
}
