package com.dot.gallery.feature_node.depthphoto.pipeline

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.WorkManager

/** Debug-only ADB hook for exercising the persistent generation worker. */
class DepthPhotoDebugEnqueueReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val request = DepthPhotoGenerationWorkData(
            mediaUri = requireNotNull(intent.getStringExtra(EXTRA_URI)),
            sourceFingerprint = requireNotNull(intent.getStringExtra(EXTRA_SOURCE_FINGERPRINT)),
            cacheKey = requireNotNull(intent.getStringExtra(EXTRA_CACHE_KEY)),
            pipelineConfigurationHash = requireNotNull(intent.getStringExtra(EXTRA_PIPELINE_HASH)),
        )
        WorkManager.getInstance(context).enqueueDepthPhotoGeneration(request)
    }
    companion object {
        const val ACTION = "com.dot.gallery.debug.action.ENQUEUE_DEPTH_PHOTO"
        const val EXTRA_URI = "uri"
        const val EXTRA_SOURCE_FINGERPRINT = "source_fingerprint"
        const val EXTRA_CACHE_KEY = "cache_key"
        const val EXTRA_PIPELINE_HASH = "pipeline_hash"
    }
}
