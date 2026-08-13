package com.dot.gallery.feature_node.depthphoto.pipeline

import androidx.work.Data
import androidx.work.workDataOf

/**
 * Process-recreation-safe request payload for the future Hilt WorkManager
 * worker. It carries no bitmap bytes, model paths, or mutable UI state.
 */
data class DepthPhotoGenerationWorkData(
    val mediaUri: String,
    val sourceFingerprint: String,
    val cacheKey: String,
    val pipelineConfigurationHash: String,
    val profile: DepthPhotoQualityProfile = DepthPhotoQualityProfile.PREVIEW,
) {
    init {
        require(mediaUri.isNotBlank())
        require(sourceFingerprint.isNotBlank())
        require(cacheKey.matches(SHA_256))
        require(pipelineConfigurationHash.matches(SHA_256))
    }

    fun toData(): Data = workDataOf(
        KEY_MEDIA_URI to mediaUri,
        KEY_SOURCE_FINGERPRINT to sourceFingerprint,
        KEY_CACHE_KEY to cacheKey,
        KEY_PIPELINE_CONFIGURATION_HASH to pipelineConfigurationHash,
        KEY_PROFILE to profile.name,
    )

    /** One unique work name per source/config/profile, retaining an active job. */
    fun uniqueWorkName(): String = "DepthPhoto_${cacheKey}_${profile.name}"

    companion object {
        private val SHA_256 = Regex("[0-9a-f]{64}")
        const val KEY_MEDIA_URI = "depth_photo_media_uri"
        const val KEY_SOURCE_FINGERPRINT = "depth_photo_source_fingerprint"
        const val KEY_CACHE_KEY = "depth_photo_cache_key"
        const val KEY_PIPELINE_CONFIGURATION_HASH = "depth_photo_pipeline_configuration_hash"
        const val KEY_PROFILE = "depth_photo_profile"

        fun from(data: Data): DepthPhotoGenerationWorkData? = try {
            DepthPhotoGenerationWorkData(
                mediaUri = data.getString(KEY_MEDIA_URI).orEmpty(),
                sourceFingerprint = data.getString(KEY_SOURCE_FINGERPRINT).orEmpty(),
                cacheKey = data.getString(KEY_CACHE_KEY).orEmpty(),
                pipelineConfigurationHash = data.getString(KEY_PIPELINE_CONFIGURATION_HASH).orEmpty(),
                profile = data.getString(KEY_PROFILE)?.let(DepthPhotoQualityProfile::valueOf) ?: return null,
            )
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
