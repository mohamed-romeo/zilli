package app.zilli.core

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Detects that the PHONE moved (not the head), from accelerometer + gyroscope. Pure logic, unit-testable.
 *  - [moving]: gyro rate is high right now, so gaze output should be held and filters reset after it settles.
 *  - [tiltFromRefDeg]: angle between the gravity direction now and when the calibration was done. A phone that was
 *    nudged or re-propped changes this, even when it is still again. Tilt around the vertical axis is not seen by gravity;
 *    that case is left to the face-position check.
 */
class MotionDetector(private val gyroMovingRadS: Double = 0.30, private val settleMs: Long = 500, private val tiltLimitDeg: Double = 5.0) {
    private var gx = 0.0; private var gy = 0.0; private var gz = 9.81; private var hasG = false
    private var refX = 0.0; private var refY = 0.0; private var refZ = 0.0; private var hasRef = false
    private var lastMoveAt = Long.MIN_VALUE / 2

    fun onAccel(x: Double, y: Double, z: Double) {
        if (!hasG) { gx = x; gy = y; gz = z; hasG = true } else { val a = 0.08; gx += a * (x - gx); gy += a * (y - gy); gz += a * (z - gz) }
    }
    fun onGyro(x: Double, y: Double, z: Double, tMs: Long) {
        if (sqrt(x * x + y * y + z * z) > gyroMovingRadS) lastMoveAt = tMs
    }
    /** Call when a calibration (or quick fix) is accepted: the current gravity direction becomes the reference. */
    fun setReference() { if (hasG) { refX = gx; refY = gy; refZ = gz; hasRef = true } }
    fun clearReference() { hasRef = false }
    fun moving(nowMs: Long) = nowMs - lastMoveAt < settleMs
    fun tiltFromRefDeg(): Double {
        if (!hasRef || !hasG) return 0.0
        val n1 = sqrt(gx * gx + gy * gy + gz * gz); val n2 = sqrt(refX * refX + refY * refY + refZ * refZ)
        if (n1 < 1e-6 || n2 < 1e-6) return 0.0
        val c = ((gx * refX + gy * refY + gz * refZ) / (n1 * n2)).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(c))
    }
    fun shifted() = tiltFromRefDeg() > tiltLimitDeg
    val available get() = hasG
}

/** Android sensor feed for [MotionDetector]. Runs only while the gaze screens are open. Nothing is stored. */
class DeviceMotion(private val context: Context) : SensorEventListener {
    val detector = MotionDetector()
    private var started = false
    fun start() {
        if (started) return
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        started = true
    }
    fun stop() {
        if (!started) return
        (context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager)?.unregisterListener(this)
        started = false
    }
    override fun onSensorChanged(e: SensorEvent) {
        when (e.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> detector.onAccel(e.values[0].toDouble(), e.values[1].toDouble(), e.values[2].toDouble())
            Sensor.TYPE_GYROSCOPE -> detector.onGyro(e.values[0].toDouble(), e.values[1].toDouble(), e.values[2].toDouble(), System.currentTimeMillis())
        }
    }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
