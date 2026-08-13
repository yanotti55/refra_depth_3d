package com.dot.gallery.feature_node.depthphoto.renderer

object LayerMeshFactory {
    data class Mesh(val vertices: FloatArray, val indices: IntArray)

    fun create(columns: Int, rows: Int, aspectRatio: Float): Mesh {
        require(columns >= 2 && rows >= 2)
        require(aspectRatio > 0f && aspectRatio.isFinite())
        val vertices = FloatArray(columns * rows * FLOATS_PER_VERTEX)
        var cursor = 0
        for (row in 0 until rows) {
            val v = row.toFloat() / (rows - 1)
            for (column in 0 until columns) {
                val u = column.toFloat() / (columns - 1)
                vertices[cursor++] = (u - .5f) * aspectRatio
                vertices[cursor++] = .5f - v
                vertices[cursor++] = 0f
                vertices[cursor++] = u
                // Android bitmap rows start at the top, while Filament texture
                // coordinates start at the bottom. Keep the photo upright.
                vertices[cursor++] = 1f - v
            }
        }
        val indices = IntArray((columns - 1) * (rows - 1) * INDICES_PER_CELL)
        cursor = 0
        for (row in 0 until rows - 1) for (column in 0 until columns - 1) {
            val topLeft = row * columns + column
            val topRight = topLeft + 1
            val bottomLeft = topLeft + columns
            val bottomRight = bottomLeft + 1
            indices[cursor++] = topLeft; indices[cursor++] = bottomLeft; indices[cursor++] = topRight
            indices[cursor++] = topRight; indices[cursor++] = bottomLeft; indices[cursor++] = bottomRight
        }
        return Mesh(vertices, indices)
    }

    const val FLOATS_PER_VERTEX = 5
    const val INDICES_PER_CELL = 6
}
