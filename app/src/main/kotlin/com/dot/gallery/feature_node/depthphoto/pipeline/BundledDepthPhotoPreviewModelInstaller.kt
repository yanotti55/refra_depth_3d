package com.dot.gallery.feature_node.depthphoto.pipeline

import android.content.Context
import java.io.File

/** Installs the hash-pinned debug APK asset without exposing a writable model path to UI code. */
object BundledDepthPhotoPreviewModelInstaller {
    // The generated debug asset directory itself is registered as an asset root.
    private const val ASSET_PATH = "depth_anything_v2_vits.onnx"
    private const val DESTINATION_DIRECTORY = "depth-photo-models"

    fun installIfAvailable(context: Context): Boolean {
        val destination = File(context.filesDir, DESTINATION_DIRECTORY)
        val installed = File(destination, DepthAnythingV2SmallPreviewArtifact.spec.fileName)
        if (runCatching { ModelArtifactVerifier.verify(installed, DepthAnythingV2SmallPreviewArtifact.spec) }.isSuccess) return true
        val candidate = File(context.cacheDir, ".${DepthAnythingV2SmallPreviewArtifact.spec.fileName}.asset")
        return try {
            context.assets.open(ASSET_PATH).use { input ->
                candidate.outputStream().use { output -> input.copyTo(output) }
            }
            DepthAnythingV2SmallPreviewArtifact.install(candidate, destination)
            true
        } catch (_: Exception) {
            false
        } finally {
            candidate.delete()
        }
    }
}
