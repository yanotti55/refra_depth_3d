package com.dot.gallery.feature_node.depthphoto.renderer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import java.io.File

/** Loads the explicitly transferred, non-user test fixture from this app's private files directory. */
object DeviceFixtureLoader {
    private const val FIXTURE_DIRECTORY = "depth-photo-fixtures"
    private const val RGB_FILE = "image.jpg"
    private const val DEPTH_FILE = "image_depth.jpg"

    fun load(context: Context): LoadedFixture? {
        val directory = File(context.filesDir, FIXTURE_DIRECTORY)
        Log.i("DepthPhotoFixture", "looking for fixtures in ${directory.absolutePath}")
        val rgbFile = File(directory, RGB_FILE)
        val depthFile = File(directory, DEPTH_FILE)
        Log.i("DepthPhotoFixture", "rgb exists=${rgbFile.isFile}, readable=${rgbFile.canRead()}; depth exists=${depthFile.isFile}, readable=${depthFile.canRead()}")
        val rgb = decode(rgbFile) ?: return null
        val depthBitmap = decode(depthFile) ?: return null
        return LoadedFixture(rgb, inverseDepth(depthBitmap, rgb.width, rgb.height))
    }

    private fun decode(file: File): Bitmap? = if (file.isFile) {
        BitmapFactory.decodeFile(file.absolutePath)?.copy(Bitmap.Config.ARGB_8888, false)
    } else null

    /** The supplied depth JPEG is a visual grayscale reference: white is near, black is far. */
    private fun inverseDepth(depth: Bitmap, outputWidth: Int, outputHeight: Int): FloatArray =
        FloatArray(outputWidth * outputHeight) { index ->
            val x = index % outputWidth
            val y = index / outputWidth
            val sourceX = x * depth.width / outputWidth
            val sourceY = y * depth.height / outputHeight
            val color = depth.getPixel(sourceX.coerceAtMost(depth.width - 1), sourceY.coerceAtMost(depth.height - 1))
            val luminance = (android.graphics.Color.red(color) * 0.2126f +
                android.graphics.Color.green(color) * 0.7152f +
                android.graphics.Color.blue(color) * 0.0722f) / 255f
            luminance.coerceIn(0f, 1f)
        }

    data class LoadedFixture(val bitmap: Bitmap, val inverseDepth: FloatArray)
}
