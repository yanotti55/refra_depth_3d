package com.dot.gallery.feature_node.depthphoto.pipeline

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.dot.gallery.core.ml.ModelGroup
import com.dot.gallery.core.ml.ModelManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class DepthPhotoViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val workManager: WorkManager,
    private val modelManager: ModelManager,
) : ViewModel() {
    private val cache = LayeredDepthPackageCache(File(context.cacheDir, "depth-photo-packages"))
    private val cacheIndex = DepthPhotoCacheIndex(context)
    private val _state = MutableStateFlow<DepthPhotoUiState>(DepthPhotoUiState.Idle)
    val state: StateFlow<DepthPhotoUiState> = _state.asStateFlow()
    private var request: DepthPhotoGenerationWorkData? = null
    private var sourceUri: Uri? = null

    fun prepare(uri: Uri, generateImmediately: Boolean = false) = viewModelScope.launch {
        sourceUri = uri
        _state.value = DepthPhotoUiState.Preparing
        runCatching { createRequest(uri) }.onSuccess { created ->
            request = created
            _state.value = when (val cached = cache.lookup(created.cacheKey)) {
                is LayeredDepthPackageCache.LayeredDepthCacheLookup.Valid -> {
                    cacheIndex.markReady(uri.toString(), created.cacheKey)
                    DepthPhotoUiState.Ready(cached.packageData.rootDirectory)
                }
                is LayeredDepthPackageCache.LayeredDepthCacheLookup.Corrupt -> DepthPhotoUiState.Failed(cached.reason)
                LayeredDepthPackageCache.LayeredDepthCacheLookup.Missing -> if (modelInstalled()) DepthPhotoUiState.ReadyToGenerate else DepthPhotoUiState.ModelMissing
            }
            if (generateImmediately && _state.value == DepthPhotoUiState.ReadyToGenerate) generate()
        }.onFailure { _state.value = DepthPhotoUiState.Failed(it.message ?: "Unable to prepare 3D photo") }
    }

    fun generate() {
        val pending = request ?: return
        val id = workManager.enqueueDepthPhotoGeneration(pending)
        _state.value = DepthPhotoUiState.Generating
        viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                val info = workManager.getWorkInfoById(id).get()
                    ?: run { _state.value = DepthPhotoUiState.Failed("Generation work disappeared"); return@launch }
                when (info.state) {
                    WorkInfo.State.SUCCEEDED -> {
                        _state.value = when (val cached = cache.lookup(pending.cacheKey)) {
                            is LayeredDepthPackageCache.LayeredDepthCacheLookup.Valid -> {
                                cacheIndex.markReady(pending.mediaUri, pending.cacheKey)
                                DepthPhotoUiState.Ready(cached.packageData.rootDirectory)
                            }
                            is LayeredDepthPackageCache.LayeredDepthCacheLookup.Corrupt -> DepthPhotoUiState.Failed(cached.reason)
                            LayeredDepthPackageCache.LayeredDepthCacheLookup.Missing -> DepthPhotoUiState.Failed("Generation completed without a package")
                        }; return@launch
                    }
                    WorkInfo.State.FAILED, WorkInfo.State.CANCELLED -> { _state.value = DepthPhotoUiState.Failed(info.outputData.getString(DepthPhotoGenerationWorker.KEY_ERROR) ?: "3D photo generation failed"); return@launch }
                    else -> delay(500)
                }
            }
        }
    }

    fun cancel() { request?.let { workManager.cancelUniqueWork(it.uniqueWorkName()) } }

    /** Installs only a user-selected file that exactly matches the pinned Preview descriptor. */
    fun installVerifiedPreviewModel(uri: Uri) = viewModelScope.launch {
        _state.value = DepthPhotoUiState.ModelInstalling
        runCatching {
            withContext(Dispatchers.IO) {
                val staged = File.createTempFile("depth-photo-model-", ".onnx", context.cacheDir)
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        staged.outputStream().use(input::copyTo)
                    } ?: error("Unable to read the selected model")
                    DepthAnythingV2SmallPreviewArtifact.install(
                        staged,
                        modelManager.getDestinationFile(DepthAnythingV2SmallPreviewArtifact.spec.fileName).parentFile
                            ?: error("Unable to create the depth model directory"),
                    )
                    modelManager.refreshInstallation(ModelGroup.DEPTH_PHOTO)
                } finally {
                    staged.delete()
                }
            }
        }.onSuccess {
            sourceUri?.let { prepare(it, generateImmediately = true) }
                ?: run { _state.value = DepthPhotoUiState.Idle }
        }.onFailure { error ->
            _state.value = DepthPhotoUiState.Failed(error.message ?: "The selected model could not be verified")
        }
    }

    private suspend fun createRequest(uri: Uri): DepthPhotoGenerationWorkData = withContext(Dispatchers.IO) {
        val source = context.contentResolver.openInputStream(uri)?.use(::sha256) ?: error("Unable to read image")
        val config = sha256("preview-depth-photo-generator-v4-full-bounds-backdrop-gamma-safe".toByteArray())
        val key = LayeredDepthCacheKey.create(LayeredDepthCacheKeyInput(source, DepthAnythingV2SmallCandidate.descriptor.id, DepthAnythingV2SmallCandidate.descriptor.artifactSha256, "letterbox-518-v1", "edge-aware-v1", "preview-components-v4-full-bounds-backdrop", "nearest-observed-v1", LayeredDepthManifest.CURRENT_SCHEMA_VERSION, DepthPhotoQualityProfile.PREVIEW))
        DepthPhotoGenerationWorkData(uri.toString(), source, key, config)
    }

    private suspend fun modelInstalled(): Boolean = withContext(Dispatchers.IO) {
        modelManager.checkModelsPresent(ModelGroup.DEPTH_PHOTO) ||
            modelManager.installBundledModels(ModelGroup.DEPTH_PHOTO)
    }

    private fun sha256(stream: java.io.InputStream): String = MessageDigest.getInstance("SHA-256").also { digest -> stream.copyTo(java.security.DigestOutputStream(java.io.OutputStream.nullOutputStream(), digest)) }.digest().joinToString("") { "%02x".format(it) }
    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

sealed interface DepthPhotoUiState {
    data object Idle : DepthPhotoUiState
    data object Preparing : DepthPhotoUiState
    data object ModelMissing : DepthPhotoUiState
    data object ModelInstalling : DepthPhotoUiState
    data object ReadyToGenerate : DepthPhotoUiState
    data object Generating : DepthPhotoUiState
    data class Ready(val packageDirectory: File) : DepthPhotoUiState
    data class Failed(val message: String) : DepthPhotoUiState
}
