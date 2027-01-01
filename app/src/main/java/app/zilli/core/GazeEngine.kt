package app.zilli.core

import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/**
 * The one tracking path: camera frame -> model -> screen point -> one smoother -> selection.
 *
 * Nothing else maps features to the screen. There is no second filter, no per-selection nudging and no
 * manual offset: the mapping's centre is measured during calibration (see GazeModel.p0x/p0y) and the
 * engine only applies the model.
 */
private const val HEAD_MIN_TOL_DEG = 4.0
private const val HEAD_EXTRA_DEG = 3.0
private const val EDGE_DROP = 0.30
private const val JUMP_RESET = 0.12

class GazeEngine(private val tracker: EyeTracker, scope: CoroutineScope) {
    /** Setting a model (new calibration or a loaded one) restarts the drift baseline. */
    @Volatile var model: GazeModel? = null
        set(v) {
            field = v
            base = v?.faceBase()
            poseBase = v?.let { doubleArrayOf(it.yawMean, it.pitchMean, maxOf(HEAD_MIN_TOL_DEG, 1.5 * it.yawStd), maxOf(HEAD_MIN_TOL_DEG, 1.5 * it.pitchStd)) }
            motion?.detector?.setReference()
            driftSince = 0L; drifted.value = false; driftReason.value = ""
        }

    /** Phone motion sensors (set by the app). While the phone is moving the gaze point is held; a changed phone angle flags drift. */
    @Volatile var motion: DeviceMotion? = null
    @Volatile private var poseBase: DoubleArray? = null
    @Volatile var base: DoubleArray? = null
    /** Why [drifted] is true: "position" (face moved), "head" (head angle outside the calibrated range), "device" (phone angle changed). */
    val driftReason = MutableStateFlow("")
    val drifted = MutableStateFlow(false)
    private var driftSince = 0L
    private var wasMoving = false

    @Volatile var width = 1f
    @Volatile var height = 1f
    /** Snap radius around tiles in pixels, set from the measured accuracy; 0 = default. */
    @Volatile var snapPx = 0f
    /** Touch-simulation mode (no camera): gaze follows the finger. For testing only. */
    @Volatile var simulated = false
    val gaze = MutableStateFlow<Offset?>(null)
    /** Last model output before smoothing, used by the accuracy check and the diagnostics dot. */
    @Volatile var lastRaw: Pair<Double, Double>? = null
    @Volatile var outliers = 0
    private val sx = GazeSmoother(); private val sy = GazeSmoother()
    private var blinkStart = 0L
    private var jumpFrames = 0

    /** How long the eyes have been closed right now, in ms (0 when open). */
    fun blinkHeldMs(now: Long = System.currentTimeMillis()): Long {
        val f = tracker.frame.value
        return if (blinkStart != 0L && f != null && f.blinking && now - f.timeMs < 600) now - blinkStart else 0L
    }

    /** After a quick fix or a centre check: the current face position, head angle and phone angle become the drift reference. */
    fun rebase(nose: DoubleArray, yaw: Double, pitch: Double) {
        base = nose
        poseBase = poseBase?.let { doubleArrayOf(yaw, pitch, it[2], it[3]) }
        motion?.detector?.setReference()
        drifted.value = false; driftReason.value = ""
    }

    init {
        scope.launch {
            tracker.frame.collect { fr ->
                val m = model
                if (simulated) return@collect
                if (fr == null || m == null) { sx.reset(); sy.reset(); gaze.value = null; lastRaw = null; return@collect }
                // hold the last gaze point during a real blink only (max 400 ms)
                if (fr.blinking) { if (blinkStart == 0L) blinkStart = fr.timeMs; if (fr.timeMs - blinkStart < 400) return@collect } else blinkStart = 0L
                // the phone itself is moving: hold the point, restart the filter once it settles
                val md = motion?.detector
                if (md != null && md.moving(fr.timeMs)) { wasMoving = true; return@collect }
                if (wasMoving) { wasMoving = false; sx.reset(); sy.reset() }
                val (rx, ry) = m.predict(fr.features)
                lastRaw = rx to ry
                checkDrift(fr, md)
                var ux = rx / width; var uy = ry / height
                // a linear model can overshoot at the screen edge; far outliers are held, mild overshoot is compressed
                if (ux < -EDGE_DROP || ux > 1 + EDGE_DROP || uy < -EDGE_DROP || uy > 1 + EDGE_DROP) {
                    outliers++; DiagLog.note("outlier raw=(${rx.toInt()},${ry.toInt()}) ear=${"%.2f".format(fr.ear)}"); return@collect
                }
                fun soft(v: Double) = if (v < 0) -0.05 * kotlin.math.tanh(-v / 0.15) else if (v > 1) 1 + 0.05 * kotlin.math.tanh((v - 1) / 0.15) else v
                ux = soft(ux).coerceIn(-0.1, 1.1); uy = soft(uy).coerceIn(-0.1, 1.1)
                // a large sustained jump restarts the filter at the new point (cuts about 0.5 s of lag); small moves stay smoothed
                val pg = gaze.value
                if (pg != null) {
                    val jump = kotlin.math.hypot(ux - pg.x / width, uy - pg.y / height)
                    if (jump > JUMP_RESET) jumpFrames++ else jumpFrames = 0
                    if (jumpFrames >= 3) { sx.reset(); sy.reset(); jumpFrames = 0 }
                }
                val ox = sx.update(ux, fr.timeMs); val oy = sy.update(uy, fr.timeMs)
                val go = Offset((ox * width).toFloat().coerceIn(0f, width), (oy * height).toFloat().coerceIn(0f, height))
                gaze.value = go
                DiagLog.frame(fr.timeMs, rx, ry, 0.0, 0.0, go.x.toDouble(), go.y.toDouble(), fr, md?.tiltFromRefDeg() ?: 0.0, driftReason.value, tracker.brightness.value)
            }
        }
    }

    private fun checkDrift(fr: TrackFrame, md: MotionDetector?) {
        val b = base ?: return
        val f = fr.features
        val posFar = kotlin.math.hypot(f[3] - b[0], f[4] - b[1]) > 0.05 || kotlin.math.abs(f[5] / b[2] - 1.0) > 0.12
        val pb = poseBase
        val headFar = pb != null && f[GazeMath.F_YAW] != 0.0 &&
            (kotlin.math.abs(f[GazeMath.F_YAW] - pb[0]) > pb[2] + HEAD_EXTRA_DEG || kotlin.math.abs(f[GazeMath.F_PITCH] - pb[1]) > pb[3] + HEAD_EXTRA_DEG)
        val devFar = md?.shifted() == true
        if (posFar || headFar || devFar) {
            if (driftSince == 0L) driftSince = fr.timeMs
            if (fr.timeMs - driftSince > 1500) {
                drifted.value = true
                driftReason.value = if (devFar) "device" else if (headFar) "head" else "position"
            }
        } else { driftSince = 0L; drifted.value = false; driftReason.value = "" }
    }

    fun simulate(o: Offset?) { if (simulated) gaze.value = o }

    /** True only when the signal is trustworthy enough to execute a selection. */
    fun reliable(now: Long = System.currentTimeMillis()): Boolean =
        motion?.detector?.moving(now) != true && gaze.value != null && (simulated || (model != null && tracker.faceRecentlyVisible(now)))
}
