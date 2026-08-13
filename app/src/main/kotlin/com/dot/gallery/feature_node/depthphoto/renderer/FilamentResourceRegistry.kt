package com.dot.gallery.feature_node.depthphoto.renderer

/** Closes registered native resources in reverse creation order. */
class FilamentResourceRegistry : AutoCloseable {
    private val resources = ArrayDeque<AutoCloseable>()
    private var closed = false
    fun register(resource: AutoCloseable) { check(!closed); resources.addLast(resource) }
    override fun close() {
        if (closed) return
        closed = true
        var failure: Throwable? = null
        while (resources.isNotEmpty()) try { resources.removeLast().close() } catch (error: Throwable) {
            if (failure == null) failure = error else failure.addSuppressed(error)
        }
        if (failure != null) throw failure
    }
}
