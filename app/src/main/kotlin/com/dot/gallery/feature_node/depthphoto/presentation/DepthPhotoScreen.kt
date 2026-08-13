package com.dot.gallery.feature_node.depthphoto.presentation

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dot.gallery.feature_node.depthphoto.pipeline.DepthPhotoUiState
import com.dot.gallery.feature_node.depthphoto.pipeline.DepthPhotoViewModel
import com.dot.gallery.feature_node.depthphoto.renderer.DepthPhotoLayeredSurface
import com.dot.gallery.feature_node.depthphoto.renderer.rememberDepthPhotoSurfaceController

@Composable
fun DepthPhotoScreen(
    mediaUri: String,
    viewerSession: String,
    onBack: () -> Unit,
    viewModel: DepthPhotoViewModel = hiltViewModel(),
) {
    val surfaceController = rememberDepthPhotoSurfaceController(viewerSession)
    BackHandler {
        // Finish all native rendering while the Surface is still attached,
        // then remove the navigation entry and its AndroidView.
        surfaceController.close()
        onBack()
    }
    val state = viewModel.state.collectAsStateWithLifecycle().value
    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::installVerifiedPreviewModel)
    }
    LaunchedEffect(mediaUri) { viewModel.prepare(Uri.parse(mediaUri), generateImmediately = true) }
    Box(modifier = Modifier.fillMaxSize()) {
        when (state) {
            DepthPhotoUiState.Idle, DepthPhotoUiState.Preparing -> {
                CircularProgressIndicator(); Text("Preparing 3D photo…")
            }
            DepthPhotoUiState.ModelMissing -> {
                Text("The 3D photo model is not installed.")
                Text("Choose the verified Preview ONNX file to install it locally.", style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { modelPicker.launch(arrayOf("application/octet-stream", "application/onnx", "*/*")) }) {
                    Text("Install verified Preview model")
                }
            }
            DepthPhotoUiState.ModelInstalling -> {
                CircularProgressIndicator()
                Text("Verifying and installing the Preview model…")
            }
            DepthPhotoUiState.ReadyToGenerate -> Button(onClick = viewModel::generate) { Text("Create 3D photo") }
            DepthPhotoUiState.Generating -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.padding(24.dp),
                    ) {
                        CircularProgressIndicator()
                        Text("Generating depth, layers, and hidden content…")
                        OutlinedButton(onClick = viewModel::cancel) { Text("Cancel") }
                    }
                }
            }
            is DepthPhotoUiState.Ready -> DepthPhotoLayeredSurface(
                packageDirectory = state.packageDirectory,
                viewerSession = viewerSession,
                controller = surfaceController,
                modifier = Modifier.fillMaxSize(),
                onRendererFailure = { },
            )
            is DepthPhotoUiState.Failed -> {
                Text(state.message, color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { viewModel.prepare(Uri.parse(mediaUri), generateImmediately = true) }) { Text("Retry") }
            }
        }
    }
}
