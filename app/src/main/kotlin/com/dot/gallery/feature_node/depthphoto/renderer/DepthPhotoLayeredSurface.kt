package com.dot.gallery.feature_node.depthphoto.renderer

import android.content.Context
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import java.io.File

/** Explicit close boundary used before the navigation entry is popped. */
class DepthPhotoSurfaceController internal constructor() : AutoCloseable {
    private var host: DepthPhotoSurfaceHost? = null

    internal fun attach(host: DepthPhotoSurfaceHost) {
        this.host?.release()
        this.host = host
    }

    internal fun detach(host: DepthPhotoSurfaceHost) {
        if (this.host === host) this.host = null
    }

    override fun close() {
        host?.release()
        host = null
    }
}

@Composable
fun rememberDepthPhotoSurfaceController(viewerSession: String): DepthPhotoSurfaceController {
    val controller = remember(viewerSession) { DepthPhotoSurfaceController() }
    DisposableEffect(controller) { onDispose(controller::close) }
    return controller
}

/** Compose host for a validated renderable LDI package. */
@Composable
fun DepthPhotoLayeredSurface(
    packageDirectory: File,
    viewerSession: String,
    controller: DepthPhotoSurfaceController,
    modifier: Modifier = Modifier,
    onRendererFailure: (Throwable) -> Unit = {},
) {
    // Every navigation entry owns one host and one complete native resource
    // graph. Nothing from a closed viewer is remembered by Compose.
    val surfaceKey = "${packageDirectory.absolutePath}:$viewerSession"
    key(surfaceKey) {
        AndroidView(
            modifier = modifier,
            factory = { context ->
                DepthPhotoSurfaceHost(
                    context = context,
                    packageDirectory = packageDirectory,
                    onRendererFailure = onRendererFailure,
                ).also(controller::attach)
            },
            onRelease = { host ->
                host.release()
                controller.detach(host)
            },
            update = { },
        )
    }
}

/**
 * Sole owner of the Surface, sensor input, gesture state and Filament graph.
 * Releasing or detaching this view tears down the whole graph exactly once.
 */
internal class DepthPhotoSurfaceHost(
    context: Context,
    packageDirectory: File,
    onRendererFailure: (Throwable) -> Unit,
) : FrameLayout(context), AutoCloseable {
    private val renderer = FilamentDepthPhotoRenderer()
    private val camera = ParallaxCameraController()
    private val rotation = AndroidRotationInputSource(context.applicationContext)
    // SurfaceView is a separate native window. Compose/Navigator can detach it
    // after the renderer is already gone, leaving a stale BufferQueue that
    // surfaces as a black second viewer. TextureView is composited inside this
    // host and is destroyed atomically with it.
    private val textureView = TextureView(context)
    private var released = false

    init {
        addView(
            textureView,
            LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        textureView.setOnTouchListener(createTouchListener(context))
        rotation.start()
        rotation.setEnabled(true)
        renderer.setCameraTranslationProvider(rotation::translationAt)
        renderer.attach(textureView)
        runCatching { renderer.setLayeredDepthPackage(packageDirectory) }
            .onFailure(onRendererFailure)
    }

    private fun createTouchListener(context: Context): View.OnTouchListener {
        val gestureDetector = GestureDetector(
            context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(event: MotionEvent): Boolean = true

                override fun onLongPress(event: MotionEvent) {
                    rotation.recenter()
                    rotation.updateTouch(CameraTranslation(0f, 0f))
                    textureView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    Toast.makeText(context, "View recentered", Toast.LENGTH_SHORT).show()
                }
            },
        )
        return object : View.OnTouchListener {
            private var pointerId = MotionEvent.INVALID_POINTER_ID
            private var originX = 0f
            private var originY = 0f
            private var touchStart = CameraTranslation(0f, 0f)

            override fun onTouch(view: View, event: MotionEvent): Boolean {
                if (released) return false
                gestureDetector.onTouchEvent(event)
                return when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        pointerId = event.getPointerId(0)
                        originX = event.x
                        originY = event.y
                        touchStart = rotation.translationAt(System.nanoTime())
                        rotation.beginTouch(touchStart)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val index = event.findPointerIndex(pointerId)
                        if (index < 0) false else {
                            val pose = camera.clamp(
                                touchStart.x + (event.getX(index) - originX) /
                                    view.width.coerceAtLeast(1) *
                                    ParallaxCameraController.DEFAULT_MAX_TRANSLATION *
                                    ParallaxCameraController.HORIZONTAL_TOUCH_DRAG_MULTIPLIER,
                                touchStart.y - (event.getY(index) - originY) /
                                    view.height.coerceAtLeast(1) *
                                    ParallaxCameraController.DEFAULT_MAX_TRANSLATION *
                                    ParallaxCameraController.VERTICAL_TOUCH_DRAG_MULTIPLIER,
                            )
                            rotation.updateTouch(pose)
                            true
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        pointerId = MotionEvent.INVALID_POINTER_ID
                        rotation.endTouch()
                        true
                    }
                    else -> true
                }
            }
        }
    }

    override fun onDetachedFromWindow() {
        // AndroidView release can occur after native-window detachment. Tear
        // down here as well so the old Engine never overlaps the next entry.
        release()
        super.onDetachedFromWindow()
    }

    fun release() {
        if (released) return
        released = true
        textureView.setOnTouchListener(null)
        rotation.close()
        renderer.setCameraTranslationProvider(null)
        renderer.close()
        removeAllViews()
    }

    override fun close() = release()
}
