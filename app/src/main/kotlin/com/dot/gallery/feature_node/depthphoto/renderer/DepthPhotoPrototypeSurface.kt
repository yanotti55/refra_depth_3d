package com.dot.gallery.feature_node.depthphoto.renderer

import android.graphics.Bitmap
import android.view.MotionEvent
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Isolated Gate 1 preview surface. It is intentionally not wired into the gallery UI
 * until generation/package loading is available in Gate 6.
 */
@Composable
fun DepthPhotoPrototypeSurface(
    bitmap: Bitmap,
    input: PrototypeRendererInput,
    initialCameraTranslation: CameraTranslation = CameraTranslation(0f, 0f),
    modifier: Modifier = Modifier,
) {
    val renderer = remember { FilamentDepthPhotoRenderer() }
    val camera = remember { ParallaxCameraController() }
    DisposableEffect(renderer) { onDispose(renderer::close) }
    SideEffect { renderer.setCameraTranslation(camera.clamp(initialCameraTranslation.x, initialCameraTranslation.y)) }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            TextureView(context).apply {
                setOnTouchListener(object : android.view.View.OnTouchListener {
                    private var activePointerId = MotionEvent.INVALID_POINTER_ID
                    private var originX = 0f
                    private var originY = 0f
                    override fun onTouch(view: android.view.View, event: MotionEvent): Boolean = when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            activePointerId = event.getPointerId(0)
                            originX = event.x
                            originY = event.y
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val index = event.findPointerIndex(activePointerId)
                            if (index < 0) return false
                            val width = view.width.coerceAtLeast(1)
                            val height = view.height.coerceAtLeast(1)
                            renderer.setCameraTranslation(camera.clamp(
                                x = (event.getX(index) - originX) / width * ParallaxCameraController.DEFAULT_MAX_TRANSLATION,
                                y = -(event.getY(index) - originY) / height * ParallaxCameraController.DEFAULT_MAX_TRANSLATION,
                            ))
                            true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            activePointerId = MotionEvent.INVALID_POINTER_ID
                            true
                        }
                        else -> true
                    }
                })
                renderer.attach(this)
            }
        },
        update = {
            renderer.setBitmap(bitmap)
            renderer.setInput(input)
        },
        onRelease = { surfaceView ->
            surfaceView.setOnTouchListener(null)
            renderer.close()
        },
    )
}
