package com.dot.gallery.feature_node.depthphoto.pipeline

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LayeredDepthPackageCacheTest {
    @Test fun cleansOnlyStaleOwnedTemporaryDirectories() {
        val root = Files.createTempDirectory("ldi-cache").toFile()
        try {
            val stale = File(root, ".tmp-stale").also { assertTrue(it.mkdir()); assertTrue(it.setLastModified(1_000L)) }
            val current = File(root, ".tmp-current").also { assertTrue(it.mkdir()); assertTrue(it.setLastModified(9_900L)) }
            val unrelated = File(root, "other").also { assertTrue(it.mkdir()); assertTrue(it.setLastModified(1_000L)) }
            val cache = LayeredDepthPackageCache(root)

            assertEquals(1, cache.cleanAbandonedTemporaryPackages(nowMillis = 10_000L, minimumAgeMillis = 1_000L))
            assertFalse(stale.exists())
            assertTrue(current.exists())
            assertTrue(unrelated.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun rejectsNonHashDestinationKeys() {
        val root = Files.createTempDirectory("ldi-cache").toFile()
        try {
            assertThrows(IllegalArgumentException::class.java) {
                LayeredDepthPackageCache(root).destinationFor("../not-a-cache-key")
            }
        } finally {
            root.deleteRecursively()
        }
    }
}
