package com.dot.gallery.feature_node.depthphoto.renderer

import android.graphics.Bitmap
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier

/** Standalone fixture verification entry point; it never reads or uploads user media. */
class DepthPhotoPrototypeActivity : ComponentActivity() {
    private val initialTranslation = mutableStateOf(CameraTranslation(0f, 0f))
    private val sweepPoseReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            initialTranslation.value = translationFrom(intent.extras)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        initialTranslation.value = translationFrom(intent.extras)
        setContent {
            val fixture = remember { DeviceFixtureLoader.load(this@DepthPhotoPrototypeActivity) }
            Log.i("DepthPhotoFixture", if (fixture == null) "fixture unavailable; using synthetic fallback" else "loaded device image and depth fixture")
            val input = remember(fixture) { fixture?.let(::fixtureInput) ?: syntheticInput() }
            val bitmap = remember(fixture, input) { fixture?.bitmap ?: syntheticBitmap(input.width, input.height) }
            DepthPhotoPrototypeSurface(
                bitmap = bitmap,
                input = input,
                initialCameraTranslation = initialTranslation.value,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        initialTranslation.value = translationFrom(intent.extras)
    }

    override fun onStart() {
        super.onStart()
        registerReceiver(
            sweepPoseReceiver,
            IntentFilter(ACTION_SET_SWEEP_POSE),
            Context.RECEIVER_EXPORTED,
        )
    }

    override fun onStop() {
        unregisterReceiver(sweepPoseReceiver)
        super.onStop()
    }

    private fun translationFrom(extras: Bundle?) = CameraTranslation(
        extras?.getFloat(EXTRA_TRANSLATION_X, 0f) ?: 0f,
        extras?.getFloat(EXTRA_TRANSLATION_Y, 0f) ?: 0f,
    )

    private fun fixtureInput(fixture: DeviceFixtureLoader.LoadedFixture) = PrototypeRendererInput(
        width = fixture.bitmap.width,
        height = fixture.bitmap.height,
        inverseDepth = fixture.inverseDepth,
        gridColumns = 96,
        gridRows = 72,
    )

    private fun syntheticInput(): PrototypeRendererInput {
        val width = 320; val height = 240
        val depth = FloatArray(width * height) { index ->
            val x = (index % width).toFloat() / (width - 1)
            .15f + x * .85f
        }
        return PrototypeRendererInput(width, height, depth, gridColumns = 96, gridRows = 72)
    }

    private fun syntheticBitmap(width: Int, height: Int): Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
        val pixels = IntArray(width * height) { index ->
            val x = index % width; val y = index / width
            val red = x * 255 / (width - 1); val green = y * 255 / (height - 1)
            (0xFF shl 24) or (red shl 16) or (green shl 8) or 0x60
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
    }

    companion object {
        const val EXTRA_TRANSLATION_X = "depth_photo_translation_x"
        const val EXTRA_TRANSLATION_Y = "depth_photo_translation_y"
        const val ACTION_SET_SWEEP_POSE = "com.dot.gallery.action.DEPTH_PHOTO_SET_SWEEP_POSE"
    }
}
