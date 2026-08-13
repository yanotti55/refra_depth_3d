package com.dot.gallery.feature_node.depthphoto.pipeline

import android.content.Context
import java.io.File
import org.json.JSONObject

/** Durable media-URI index for validated cache packages. */
class DepthPhotoCacheIndex(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val cache = LayeredDepthPackageCache(File(context.cacheDir, "depth-photo-packages"))

    fun markReady(mediaUri: String, cacheKey: String) {
        val entries = entries()
        entries.put(mediaUri, cacheKey)
        save(entries)
    }

    /**
     * Cheap list-cell check. Full manifest/hash validation stays in the viewer
     * path, avoiding costly package reads while a gallery grid is scrolling.
     */
    fun hasPublishedPackage(mediaUri: String): Boolean {
        val entries = entries()
        val cacheKey = entries.optString(mediaUri)
        if (cacheKey.isBlank()) return false
        return if (runCatching { cache.destinationFor(cacheKey).isDirectory }.getOrDefault(false)) {
            true
        } else {
            entries.remove(mediaUri)
            save(entries)
            false
        }
    }

    private fun entries(): JSONObject = runCatching {
        JSONObject(preferences.getString(KEY_ENTRIES, "{}").orEmpty())
    }.getOrDefault(JSONObject())

    private fun save(entries: JSONObject) {
        preferences.edit().putString(KEY_ENTRIES, entries.toString()).apply()
    }

    private companion object {
        const val PREFERENCES = "depth_photo_cache_index"
        const val KEY_ENTRIES = "entries"
    }
}
