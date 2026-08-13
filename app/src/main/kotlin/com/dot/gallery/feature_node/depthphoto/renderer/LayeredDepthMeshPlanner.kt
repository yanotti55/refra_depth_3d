package com.dot.gallery.feature_node.depthphoto.renderer

import com.dot.gallery.feature_node.depthphoto.pipeline.LayeredDepthBounds
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/** CPU-side independent-layer mesh planning before Filament resources are allocated. */
object LayeredDepthMeshPlanner {
    data class Input(
        val width: Int,
        val height: Int,
        val bounds: LayeredDepthBounds,
        val inverseDepth: FloatArray,
        val alpha: FloatArray,
        val gridLongAxis: Int = 96,
        val alphaThreshold: Float = 1f / 255f,
        val maximumDepthGap: Float = .15f,
    ) {
        init {
            require(width > 0 && height > 0 && inverseDepth.size == width * height && alpha.size == inverseDepth.size)
            require(inverseDepth.all { it.isFinite() && it in 0f..1f })
            require(alpha.all { it.isFinite() && it in 0f..1f })
            require(gridLongAxis >= 2 && alphaThreshold in 0f..1f && maximumDepthGap.isFinite() && maximumDepthGap >= 0f)
        }
    }

    data class Plan(
        val columns: Int,
        val rows: Int,
        val vertices: FloatArray,
        val indices: IntArray,
    )

    /** Coordinates are in the canonical photo plane; UV V is flipped for Filament texture orientation. */
    fun create(input: Input): Plan {
        val aspect = input.width.toFloat() / input.height
        val baseColumns = if (input.width >= input.height) input.gridLongAxis else max(2, (input.gridLongAxis * aspect).roundToInt())
        val baseRows = if (input.height >= input.width) input.gridLongAxis else max(2, (input.gridLongAxis / aspect).roundToInt())
        val columns = max(2, ceil(baseColumns * (input.bounds.right - input.bounds.left)).toInt())
        val rows = max(2, ceil(baseRows * (input.bounds.bottom - input.bounds.top)).toInt())
        val vertices = FloatArray(columns * rows * LayerMeshFactory.FLOATS_PER_VERTEX)
        val sampledDepth = FloatArray(columns * rows)
        val sampledAlpha = FloatArray(columns * rows)
        var cursor = 0
        for (row in 0 until rows) {
            val normalizedRow = row.toFloat() / (rows - 1)
            val v = lerp(input.bounds.top, input.bounds.bottom, normalizedRow)
            for (column in 0 until columns) {
                val u = lerp(input.bounds.left, input.bounds.right, column.toFloat() / (columns - 1))
                val sourceX = (u * (input.width - 1)).roundToInt().coerceIn(0, input.width - 1)
                val sourceY = (v * (input.height - 1)).roundToInt().coerceIn(0, input.height - 1)
                val source = sourceY * input.width + sourceX
                val vertex = row * columns + column
                sampledDepth[vertex] = input.inverseDepth[source]
                sampledAlpha[vertex] = input.alpha[source]
                vertices[cursor++] = (u - .5f) * aspect
                vertices[cursor++] = .5f - v
                // Inverse depth grows toward the viewer. The camera is on +Z, so near
                // samples must move toward +Z rather than away from it.
                vertices[cursor++] = sampledDepth[vertex] * DEPTH_DISPLACEMENT
                vertices[cursor++] = u
                vertices[cursor++] = 1f - v
            }
        }
        val indices = ArrayList<Int>((columns - 1) * (rows - 1) * LayerMeshFactory.INDICES_PER_CELL)
        for (row in 0 until rows - 1) for (column in 0 until columns - 1) {
            val topLeft = row * columns + column
            val topRight = topLeft + 1
            val bottomLeft = topLeft + columns
            val bottomRight = bottomLeft + 1
            addIfValid(indices, topLeft, bottomLeft, topRight, sampledDepth, sampledAlpha, input)
            addIfValid(indices, topRight, bottomLeft, bottomRight, sampledDepth, sampledAlpha, input)
        }
        return Plan(columns, rows, vertices, indices.toIntArray())
    }

    private fun addIfValid(
        indices: MutableList<Int>,
        first: Int,
        second: Int,
        third: Int,
        depth: FloatArray,
        alpha: FloatArray,
        input: Input,
    ) {
        if (alpha[first] < input.alphaThreshold || alpha[second] < input.alphaThreshold || alpha[third] < input.alphaThreshold) return
        val minimum = minOf(depth[first], depth[second], depth[third])
        val maximum = maxOf(depth[first], depth[second], depth[third])
        if (maximum - minimum > input.maximumDepthGap) return
        indices += first; indices += second; indices += third
    }

    private fun lerp(start: Float, end: Float, fraction: Float): Float = start + (end - start) * fraction
    // Preview is a limited-view 2.5D effect. A modest range keeps walls and
    // image edges stable while still separating foreground during a drag.
    private const val DEPTH_DISPLACEMENT = .12f
}
