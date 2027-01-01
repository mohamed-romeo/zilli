package app.zilli

import app.zilli.core.*
import org.junit.Assert.*
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Bench simulation of the 5-test plan from the Zilli tracking review (normal, head tilt, posture, phone movement, real use).
 * This is a SIMULATION with an assumed eye/head model. It checks that the new pieces behave as designed; it says nothing about
 * accuracy on a real person or phone. Real numbers come only from the in-app accuracy check on a device.
 */
class BenchTest {
    private val W = 1080.0; private val H = 2200.0
    private val KEYE = 0.012            // iris ratio change per degree of eye-in-head rotation (assumed)
    private val DEG_PER_SCREEN_X = 24.0 // horizontal gaze angle across the screen (assumed)
    private val DEG_PER_SCREEN_Y = 38.0

    /** Head state in the simulation. yaw/pitch in degrees, shift in image fraction, scale multiplier. */
    private class Head(val yaw: Double = 0.0, val pitch: Double = 0.0, val roll: Double = 0.0, val dx: Double = 0.0, val dy: Double = 0.0, val scale: Double = 1.0)

    /** Forward model with vestibulo-ocular compensation: to keep looking at a fixed screen point while the head turns, the eyes counter-rotate. */
    private fun frame(sx: Double, sy: Double, h: Head, rnd: Random, noise: Double = 0.004, phoneYaw: Double = 0.0): DoubleArray {
        val f = DoubleArray(GazeMath.N_FEATURES)
        val worldX = DEG_PER_SCREEN_X * (sx - 0.5) + phoneYaw      // phone rotated: screen appears shifted
        val worldY = DEG_PER_SCREEN_Y * (sy - 0.5)
        val eyeX = worldX - h.yaw
        val eyeY = worldY - h.pitch
        f[0] = 0.5 + KEYE * eyeX + rnd.nextGaussian() * noise
        f[1] = 0.5 + KEYE * eyeY + rnd.nextGaussian() * noise
        f[2] = 0.1 * (f[1] - 0.5) + rnd.nextGaussian() * noise
        f[3] = 0.5 + h.dx + rnd.nextGaussian() * 0.001
        f[4] = 0.5 + h.dy + rnd.nextGaussian() * 0.001
        f[5] = 0.3 * h.scale
        f[GazeMath.F_YAW] = h.yaw + rnd.nextGaussian() * 0.4
        f[GazeMath.F_PITCH] = h.pitch + rnd.nextGaussian() * 0.4
        f[GazeMath.F_ROLL] = h.roll + rnd.nextGaussian() * 0.4
        return f
    }

    private val grid = (0 until 5).flatMap { gy -> (0 until 5).map { gx -> (0.08 + 0.84 * gx / 4) to (0.12 + 0.76 * gy / 4) } }

    private fun calibrate(sway: Boolean, seed: Long = 7): FitResult {
        val rnd = Random(seed)
        val s = ArrayList<GazeSample>()
        grid.forEachIndexed { id, (x, y) -> repeat(20) { s += GazeSample(frame(x, y, Head(), rnd), x * W, y * H, id) } }
        if (sway) {
            // head sways ±8° yaw / ±5° pitch (slow sinusoids) while the eyes hold the centre dot
            for (i in 0 until 270) {
                val t = i / 30.0
                val h = Head(yaw = 8 * Math.sin(2 * Math.PI * t / 4.5), pitch = 5 * Math.sin(2 * Math.PI * t / 3.0 + 1.0))
                s += GazeSample(frame(0.5, 0.45, h, rnd), 0.5 * W, 0.45 * H, 1000)
            }
        }
        return GazeMath.fit(s, W, H)!!
    }

    /** Share of frames whose predicted point lies on the intended button of a 2x3 board (4 rows would be harder), and median error in % of width. */
    private class Res(val hit: Double, val medErrPct: Double)
    private fun evaluate(m: GazeModel, head: Head, seed: Long = 3, phoneYaw: Double = 0.0, off: Pair<Double, Double> = 0.0 to 0.0): Res {
        val rnd = Random(seed)
        val cols = 2; val rows = 3
        var ok = 0; var n = 0; val errs = ArrayList<Double>()
        for (r in 0 until rows) for (c in 0 until cols) {
            val sx = (c + 0.5) / cols; val sy = 0.15 + 0.75 * (r + 0.5) / rows
            repeat(40) {
                val (px, py) = m.predict(frame(sx, sy, head, rnd, phoneYaw = phoneYaw))
                val qx = px + off.first; val qy = py + off.second
                val cc = (qx / W * cols).toInt().coerceIn(0, cols - 1)
                val rr = (((qy / H) - 0.15) / 0.75 * rows).toInt().coerceIn(0, rows - 1)
                if (cc == c && rr == r) ok++
                n++; errs += hypot(qx - sx * W, qy - sy * H) / W * 100
            }
        }
        return Res(ok.toDouble() / n, errs.sorted()[errs.size / 2])
    }

    @Test fun plan_headTiltAndPosture() {
        val old = calibrate(false).model; val sway = calibrate(true).model
        println("models chosen: no-sway='${old.name}' with-sway='${sway.name}'")
        val cases = listOf(
            "1 normal (head as calibrated)" to Head(),
            "2 head tilt yaw +6 pitch +4" to Head(yaw = 6.0, pitch = 4.0),
            "2 head tilt yaw -8 pitch -5" to Head(yaw = -8.0, pitch = -5.0),
            "3 posture (shift 4%, closer 8%)" to Head(dx = 0.04, dy = -0.02, scale = 1.08, yaw = 3.0),
        )
        var worstOld = 1.0; var worstNew = 1.0
        for ((name, h) in cases) {
            val a = evaluate(old, h); val b = evaluate(sway, h)
            println("%-34s old: hit %.0f%% err %.1f%% | sway: hit %.0f%% err %.1f%%".format(name, a.hit * 100, a.medErrPct, b.hit * 100, b.medErrPct))
            worstOld = minOf(worstOld, a.hit); worstNew = minOf(worstNew, b.hit)
        }
        assertTrue("sway model must hit as well as old at rest", evaluate(sway, Head()).hit >= 0.9)
        assertTrue("sway model must clearly beat old under head tilt (old worst $worstOld, new worst $worstNew)", worstNew > worstOld + 0.15)
    }

    @Test fun plan_phoneMovement_detectedByMotionDetector() {
        val d = MotionDetector()
        repeat(50) { d.onAccel(0.2, 0.3, 9.7) }
        d.setReference()
        assertFalse(d.shifted()); assertFalse(d.moving(1000))
        // re-propped by about 9 degrees
        val a = Math.toRadians(9.0)
        repeat(200) { d.onAccel(0.2, 9.7 * Math.sin(a) + 0.3, 9.7 * Math.cos(a)) }
        assertTrue("tilt " + d.tiltFromRefDeg(), d.shifted())
        d.onGyro(0.0, 0.8, 0.0, 2000)
        assertTrue(d.moving(2100)); assertFalse(d.moving(2700))
    }

    @Test fun plan_phoneMovement_modelErrorWithoutAndWithQuickFix() {
        val sway = calibrate(true).model
        val shifted = evaluate(sway, Head(), phoneYaw = 3.0)
        // quick fix = constant offset from median error of a few dots
        val rnd = Random(5)
        val dx = (0 until 20).map { 0.5 * W - sway.predict(frame(0.5, 0.5, Head(), rnd, phoneYaw = 3.0)).first }.sorted()[10]
        val dy = (0 until 20).map { 0.5 * H - sway.predict(frame(0.5, 0.5, Head(), rnd, phoneYaw = 3.0)).second }.sorted()[10]
        val fixed = evaluate(sway, Head(), phoneYaw = 3.0, off = dx to dy)
        println("phone yawed 3deg: before fix hit %.0f%% err %.1f%% | after quick fix hit %.0f%% err %.1f%%".format(shifted.hit * 100, shifted.medErrPct, fixed.hit * 100, fixed.medErrPct))
        assertTrue(fixed.hit >= shifted.hit)
    }

    @Test fun hysteresisIgnoresBorderJitterButFollowsRealMove() {
        val h = TargetHysteresis(250)
        assertEquals(0, h.filter(0, -1, 0))
        // a 33 ms flicker onto tile 1 while dwelling on tile 0 is ignored
        assertEquals(0, h.filter(1, 0, 100)); assertEquals(0, h.filter(0, 0, 133))
        // a real move: stays on tile 1 for 300 ms
        var cur = 0
        for (t in 200..520 step 33) cur = h.filter(1, cur, t.toLong())
        assertEquals(1, cur)
    }

    @Test fun headAnglesFromIdentityAreZero() {
        val m = FloatArray(16); m[0] = 1f; m[5] = 1f; m[10] = 1f; m[15] = 1f
        val a = GazeMath.headAngles(m)
        assertEquals(0.0, a[0], 1e-6); assertEquals(0.0, a[1], 1e-6); assertEquals(0.0, a[2], 1e-6)
        // 20 degrees about Y
        val t = Math.toRadians(20.0).let { doubleArrayOf(Math.cos(it), Math.sin(it)) }
        val y = FloatArray(16); y[0] = t[0].toFloat(); y[2] = (-t[1]).toFloat(); y[5] = 1f; y[8] = t[1].toFloat(); y[10] = t[0].toFloat(); y[15] = 1f
        assertEquals(20.0, abs(GazeMath.headAngles(y)[0]), 1e-3)
    }
}
