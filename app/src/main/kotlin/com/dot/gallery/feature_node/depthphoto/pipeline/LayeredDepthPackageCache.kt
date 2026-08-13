package com.dot.gallery.feature_node.depthphoto.pipeline

import java.io.File

/**
 * Filesystem boundary for published LDI packages. It never exposes an
 * unvalidated package and only deletes direct, owned temporary directories.
 */
class LayeredDepthPackageCache(
    private val rootDirectory: File,
    private val reader: LayeredDepthPackageReader = LayeredDepthPackageReader(),
) {
    init { require(rootDirectory.isDirectory || rootDirectory.mkdirs()) { "Unable to create depth-photo cache." } }

    fun destinationFor(cacheKey: String): File {
        require(cacheKey.matches(CACHE_KEY)) { "Depth package cache key must be a SHA-256 hex value." }
        return File(rootDirectory, cacheKey)
    }

    fun lookup(cacheKey: String): LayeredDepthCacheLookup {
        val directory = destinationFor(cacheKey)
        if (!directory.exists()) return LayeredDepthCacheLookup.Missing
        if (!directory.isDirectory) return LayeredDepthCacheLookup.Corrupt("Cache path is not a directory.")
        return try {
            LayeredDepthCacheLookup.Valid(reader.open(directory))
        } catch (error: Exception) {
            LayeredDepthCacheLookup.Corrupt(error.message ?: "Package validation failed.")
        }
    }

    /**
     * Removes only stale `.tmp-` siblings created by the package stager. A
     * current generation is never removed because its directory is newer than
     * the caller-selected threshold.
     */
    fun cleanAbandonedTemporaryPackages(nowMillis: Long, minimumAgeMillis: Long): Int {
        require(minimumAgeMillis >= 0L)
        return rootDirectory.listFiles()
            .orEmpty()
            .filter { file -> file.isDirectory && file.parentFile?.canonicalFile == rootDirectory.canonicalFile && file.name.startsWith(TEMPORARY_PREFIX) }
            .filter { file -> nowMillis - file.lastModified() >= minimumAgeMillis }
            .count { temporary -> temporary.deleteRecursively() }
    }

    sealed interface LayeredDepthCacheLookup {
        data object Missing : LayeredDepthCacheLookup
        data class Valid(val packageData: RenderableLayeredDepthPackage) : LayeredDepthCacheLookup
        data class Corrupt(val reason: String) : LayeredDepthCacheLookup
    }

    companion object {
        private val CACHE_KEY = Regex("[0-9a-f]{64}")
        private const val TEMPORARY_PREFIX = ".tmp-"
    }
}
