package com.dot.gallery.feature_node.depthphoto.pipeline

import android.content.Context
import android.graphics.ImageDecoder
import android.util.Log
import android.net.Uri
import androidx.core.net.toUri
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.dot.gallery.core.ml.ModelManager
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Persistent Preview generator; source/media state is reacquired for every run. */
@HiltWorker
class DepthPhotoGenerationWorker @AssistedInject constructor(
    private val modelManager: ModelManager,
    @Assisted private val appContext: Context,
    @Assisted params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val request = DepthPhotoGenerationWorkData.from(inputData)
            ?: return@withContext failure("Invalid depth-photo generation request")
        if (request.profile != DepthPhotoQualityProfile.PREVIEW) {
            return@withContext failure("No installed generator for ${request.profile}")
        }
        val cache = LayeredDepthPackageCache(File(appContext.cacheDir, CACHE_DIRECTORY))
        when (cache.lookup(request.cacheKey)) {
            is LayeredDepthPackageCache.LayeredDepthCacheLookup.Valid -> return@withContext Result.success(workDataOf(KEY_CACHE_KEY to request.cacheKey))
            is LayeredDepthPackageCache.LayeredDepthCacheLookup.Corrupt -> return@withContext failure("Existing depth package is corrupt")
            LayeredDepthPackageCache.LayeredDepthCacheLookup.Missing -> Unit
        }
        val model = modelManager.getDestinationFile(DepthAnythingV2SmallPreviewArtifact.spec.fileName)
        if (!model.isFile) return@withContext failure("Verified Preview depth model is not installed")
        try {
            val image = decode(request.mediaUri.toUri())
            OnnxDepthAnythingV2PreviewEstimator(model).use { estimator ->
                PreviewDepthPhotoGenerator(estimator).generate(
                    PreviewDepthPhotoGenerationInput(
                        image = image,
                        sourceFingerprint = request.sourceFingerprint,
                        pipelineConfigurationHash = request.pipelineConfigurationHash,
                        cacheParent = File(appContext.cacheDir, CACHE_DIRECTORY),
                        temporaryName = ".tmp-${request.cacheKey}",
                        destinationDirectory = cache.destinationFor(request.cacheKey),
                    ),
                )
            }
            Result.success(workDataOf(KEY_CACHE_KEY to request.cacheKey))
        } catch (error: OutOfMemoryError) {
            Log.e(TAG, "Depth-photo Preview exceeded its memory budget", error)
            failure("This photo is too large to generate in Preview mode")
        } catch (error: SecurityException) {
            Log.e(TAG, "Depth-photo media access was revoked", error)
            failure("Media access was revoked")
        } catch (error: IllegalArgumentException) {
            Log.e(TAG, "Invalid depth-photo input", error)
            failure(error.message ?: "Invalid depth-photo input")
        } catch (error: Exception) {
            Log.e(TAG, "Depth-photo generation failed", error)
            failure(error.message ?: "Depth-photo generation failed")
        }
    }

    private fun decode(uri: Uri): NormalizedImage {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(appContext.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val source = info.size
            val longAxis = maxOf(source.width, source.height)
            if (longAxis > PREVIEW_MAX_LONG_AXIS) {
                val scale = PREVIEW_MAX_LONG_AXIS.toFloat() / longAxis
                decoder.setTargetSize(
                    (source.width * scale).toInt().coerceAtLeast(1),
                    (source.height * scale).toInt().coerceAtLeast(1),
                )
            }
        }
        try {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val srgb = FloatArray(pixels.size * 3)
            pixels.forEachIndexed { index, color ->
                srgb[index * 3] = ((color shr 16) and 0xff) / 255f
                srgb[index * 3 + 1] = ((color shr 8) and 0xff) / 255f
                srgb[index * 3 + 2] = (color and 0xff) / 255f
            }
            return NormalizedImage(bitmap.width, bitmap.height, srgb)
        } finally { bitmap.recycle() }
    }

    private fun failure(message: String): Result = Result.failure(workDataOf(KEY_ERROR to message))

    companion object {
        const val KEY_CACHE_KEY = "depth_photo_result_cache_key"
        const val KEY_ERROR = "depth_photo_error"
        private const val CACHE_DIRECTORY = "depth-photo-packages"
        private const val TAG = "DepthPhotoWorker"
        // Preview is intentionally bounded so camera photos cannot turn layer completion
        // into a multi-minute, multi-megabyte foreground job. High/Ultra will use their
        // own tiled paths rather than silently raising this limit.
        private const val PREVIEW_MAX_LONG_AXIS = 640
    }
}

/** Enqueues at most one active generation for a deterministic source/config cache key. */
fun WorkManager.enqueueDepthPhotoGeneration(request: DepthPhotoGenerationWorkData): UUID {
    val work = OneTimeWorkRequestBuilder<DepthPhotoGenerationWorker>()
        .setInputData(request.toData())
        .build()
    enqueueUniqueWork(request.uniqueWorkName(), ExistingWorkPolicy.KEEP, work)
    return work.id
}
