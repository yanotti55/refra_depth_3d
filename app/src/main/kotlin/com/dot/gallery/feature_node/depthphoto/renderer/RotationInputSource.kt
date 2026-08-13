package com.dot.gallery.feature_node.depthphoto.renderer

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import android.view.WindowManager
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.exp

/** Thread-safe pose boundary: sensor callbacks publish, Filament consumes once per frame. */
interface RotationInputSource : AutoCloseable {
    val isAvailable: Boolean
    fun start()
    fun stop()
    fun setEnabled(enabled: Boolean)
    fun recenter()
    fun beginTouch(current: CameraTranslation)
    fun updateTouch(translation: CameraTranslation)
    fun endTouch()
    fun translationAt(frameTimeNanos: Long): CameraTranslation
}

data class RotationQuaternion(val x: Float, val y: Float, val z: Float, val w: Float) {
    fun normalized(): RotationQuaternion {
        val length = kotlin.math.sqrt(x * x + y * y + z * z + w * w)
        return if (length > 0f && length.isFinite()) RotationQuaternion(x / length, y / length, z / length, w / length) else IDENTITY
    }
    fun inverse() = RotationQuaternion(-x, -y, -z, w).normalized()
    operator fun times(other: RotationQuaternion) = RotationQuaternion(
        w * other.x + x * other.w + y * other.z - z * other.y,
        w * other.y - x * other.z + y * other.w + z * other.x,
        w * other.z + x * other.y - y * other.x + z * other.w,
        w * other.w - x * other.x - y * other.y - z * other.z,
    ).normalized()
    companion object { val IDENTITY = RotationQuaternion(0f, 0f, 0f, 1f) }
}

/** Android-free relative-quaternion and time-aware filtering logic. */
class RelativeRotationController(
    private val maxTranslation: Float = ParallaxCameraController.DEFAULT_MAX_TRANSLATION,
    private val maxAngleRadians: Float = (10.0 * PI / 180.0).toFloat(),
) {
    private var reference: RotationQuaternion? = null
    private var lastSensorTime = Long.MIN_VALUE
    private var filtered = CameraTranslation(0f, 0f)
    private var touch: CameraTranslation? = null
    private var handoffStart = Long.MIN_VALUE
    private var handoffFrom = CameraTranslation(0f, 0f)
    private val sensorPose = AtomicReference(CameraTranslation(0f, 0f))
    private val latest = AtomicReference(CameraTranslation(0f, 0f))
    var enabled = true

    fun recenter() {
        reference = null
        filtered = CameraTranslation(0f, 0f)
        sensorPose.set(CameraTranslation(0f, 0f))
        latest.set(CameraTranslation(0f, 0f))
    }

    fun onRotation(current: RotationQuaternion, timestampNanos: Long) {
        if (!enabled) return
        val normalized = current.normalized()
        val origin = reference ?: normalized.also { reference = it }
        val relative = origin.inverse() * normalized
        val raw = translation(relative)
        val dt = if (lastSensorTime == Long.MIN_VALUE) 0f else ((timestampNanos - lastSensorTime).coerceAtLeast(0L) / 1_000_000_000f)
        lastSensorTime = timestampNanos
        // Time-aware low pass (tau=90ms), avoiding callback-rate-dependent jitter.
        val alpha = if (dt <= 0f) 1f else 1f - exp(-dt / .09f)
        filtered = CameraTranslation(
            filtered.x + (raw.x - filtered.x) * alpha,
            filtered.y + (raw.y - filtered.y) * alpha,
        )
        sensorPose.set(filtered)
        if (touch == null) latest.set(filtered)
    }

    fun beginTouch(current: CameraTranslation) { touch = current; handoffStart = Long.MIN_VALUE; latest.set(current) }
    fun updateTouch(value: CameraTranslation) { touch = value; latest.set(value) }
    fun endTouch(timestampNanos: Long) { handoffFrom = latest.get(); touch = null; handoffStart = timestampNanos }
    fun translationAt(frameTimeNanos: Long): CameraTranslation {
        if (!enabled) return CameraTranslation(0f, 0f)
        touch?.let { return it }
        if (handoffStart == Long.MIN_VALUE) return sensorPose.get()
        val fraction = ((frameTimeNanos - handoffStart).coerceAtLeast(0L) / 180_000_000f).coerceIn(0f, 1f)
        val target = sensorPose.get()
        return CameraTranslation(handoffFrom.x + (target.x - handoffFrom.x) * fraction, handoffFrom.y + (target.y - handoffFrom.y) * fraction)
    }

    private fun translation(q: RotationQuaternion): CameraTranslation {
        val yaw = atan2(2f * (q.w * q.y + q.x * q.z), 1f - 2f * (q.y * q.y + q.z * q.z))
        val pitch = asin((2f * (q.w * q.x - q.y * q.z)).coerceIn(-1f, 1f))
        fun map(value: Float): Float = if (abs(value) < .007f) 0f else (value / maxAngleRadians * maxTranslation).coerceIn(-maxTranslation, maxTranslation)
        return CameraTranslation(map(yaw), map(-pitch))
    }
}

/** Uses game rotation vector first, then the standard rotation-vector fallback. */
class AndroidRotationInputSource(context: Context) : RotationInputSource, SensorEventListener {
    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val display = context.getSystemService(WindowManager::class.java).defaultDisplay
    private val sensor = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        ?: sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val controller = RelativeRotationController()
    override val isAvailable get() = sensor != null
    private var running = false

    override fun start() { if (!running && sensor != null) { running = sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME); controller.recenter() } }
    override fun stop() { if (running) sensorManager.unregisterListener(this); running = false }
    override fun setEnabled(enabled: Boolean) { controller.enabled = enabled; if (!enabled) controller.recenter() }
    override fun recenter() = controller.recenter()
    override fun beginTouch(current: CameraTranslation) = controller.beginTouch(current)
    override fun updateTouch(translation: CameraTranslation) = controller.updateTouch(translation)
    override fun endTouch() = controller.endTouch(System.nanoTime())
    override fun translationAt(frameTimeNanos: Long) = controller.translationAt(frameTimeNanos)
    override fun close() = stop()

    override fun onSensorChanged(event: SensorEvent) {
        val matrix = FloatArray(9)
        SensorManager.getRotationMatrixFromVector(matrix, event.values)
        val remapped = FloatArray(9)
        val axes = when (display.rotation) {
            Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
            Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
            Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
            else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
        }
        SensorManager.remapCoordinateSystem(matrix, axes.first, axes.second, remapped)
        controller.onRotation(quaternionFromMatrix(remapped), event.timestamp)
    }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun quaternionFromMatrix(m: FloatArray): RotationQuaternion {
        val trace = m[0] + m[4] + m[8]
        return if (trace > 0f) {
            val s = kotlin.math.sqrt(trace + 1f) * 2f
            RotationQuaternion((m[7] - m[5]) / s, (m[2] - m[6]) / s, (m[3] - m[1]) / s, .25f * s)
        } else if (m[0] > m[4] && m[0] > m[8]) {
            val s = kotlin.math.sqrt(1f + m[0] - m[4] - m[8]) * 2f
            RotationQuaternion(.25f * s, (m[1] + m[3]) / s, (m[2] + m[6]) / s, (m[7] - m[5]) / s)
        } else if (m[4] > m[8]) {
            val s = kotlin.math.sqrt(1f + m[4] - m[0] - m[8]) * 2f
            RotationQuaternion((m[1] + m[3]) / s, .25f * s, (m[5] + m[7]) / s, (m[2] - m[6]) / s)
        } else {
            val s = kotlin.math.sqrt(1f + m[8] - m[0] - m[4]) * 2f
            RotationQuaternion((m[2] + m[6]) / s, (m[5] + m[7]) / s, .25f * s, (m[3] - m[1]) / s)
        }.normalized()
    }
}
