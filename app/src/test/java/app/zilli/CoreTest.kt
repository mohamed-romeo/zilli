package app.zilli

import app.zilli.core.*
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class CoreTest {
    private val W = 1080.0; private val H = 2200.0

    /** Synthetic user: iris features follow the target linearly, with noise; every other feature is junk. */
    private fun synth(noise: Double, pts: List<Pair<Double, Double>>, reps: Int = 12, seed: Long = 5): List<GazeSample> {
        val rnd = java.util.Random(seed)
        val out = mutableListOf<GazeSample>()
        pts.forEachIndexed { id, (ux, uy) ->
            repeat(reps) {
                val f = DoubleArray(GazeMath.N_FEATURES) { rnd.nextGaussian() * 0.01 }
                f[0] = 0.3 + 0.4 * ux + rnd.nextGaussian() * noise
                f[1] = 0.3 + 0.4 * uy + rnd.nextGaussian() * noise
                f[GazeMath.F_VROT] = 0.1 * uy + rnd.nextGaussian() * noise
                f[3] = 0.5 + 0.02 * ux + rnd.nextGaussian() * noise
                f[4] = 0.5 + 0.02 * uy + rnd.nextGaussian() * noise
                f[5] = 0.3
                f[GazeMath.F_LID] = 0.3
                out += GazeSample(f, W * ux, H * uy, id)
            }
        }
        return out
    }

    private val grid = (0 until 5).flatMap { gy -> (0 until 5).map { gx -> (0.08 + 0.84 * gx / 4) to (0.1 + 0.8 * gy / 4) } }
    /** The feature vector of a look at the exact centre (the synth relation above, without noise). */
    private fun centreFeatures(): DoubleArray = DoubleArray(GazeMath.N_FEATURES).also {
        it[0] = 0.3 + 0.4 * 0.5; it[1] = 0.3 + 0.4 * 0.5; it[GazeMath.F_VROT] = 0.1 * 0.5
        it[3] = 0.5 + 0.02 * 0.5; it[4] = 0.5 + 0.02 * 0.5; it[5] = 0.3; it[GazeMath.F_LID] = 0.3
    }

    @Test fun fitRecoversMappingAndSerializes() {
        val fit = GazeMath.fit(synth(0.002, grid), W, H)!!
        assertTrue("train " + fit.trainPx, fit.trainPx < 60)
        assertTrue("cv " + fit.cvPx, fit.cvPx < 120)
        val round = GazeModel.parse(fit.model.serialize())!!
        val a = fit.model.predict(grid.let { synth(0.002, grid)[0].f })
        val b = round.predict(synth(0.002, grid)[0].f)
        assertEquals(a.first, b.first, 1e-6); assertEquals(a.second, b.second, 1e-6)
    }

    /** The point of the rebuild: a centre look must land on the centre, whatever the fit's own average is. */
    @Test fun centreLookLandsOnCentreAfterAnchoring() {
        // targets sit lower on the screen than the centre (mean y ≈ 0.55), which is what pulled the old map down
        val lowGrid = (0 until 5).flatMap { gy -> (0 until 5).map { gx -> (0.08 + 0.84 * gx / 4) to (0.2 + 0.7 * gy / 4) } }
        val s = synth(0.002, lowGrid)
        val plain = GazeMath.fit(s, W, H)!!
        val cf = centreFeatures()
        val before = plain.model.predict(cf)
        // the plain fit misses the centre by a real margin
        assertTrue("plain centre error ${hypot(before.first - W / 2, before.second - H / 2)}px",
            hypot(before.first - W / 2, before.second - H / 2) > 20)
        // measure the centre the way the app does, then anchor on it
        val p0 = plain.model.raw(cf)
        val anchored = GazeMath.reanchor(plain.model, s, p0, W, H)
        val after = anchored.predict(cf)
        assertEquals(W / 2, after.first, 0.5)
        assertEquals(H / 2, after.second, 0.5)
    }

    @Test fun withAnchorMovesThePointToTheCentre() {
        val m = GazeMath.fit(synth(0.002, grid), W, H)!!.model
        val cf = centreFeatures()
        val off = m.predict(cf)
        // simulate a 90 px error measured by the centre check
        val shifted = m.withAnchor(m.p0x + (off.first - W / 2) / m.sx, m.p0y + (off.second - H / 2) / m.sy)
        val p = shifted.predict(cf)
        assertEquals(W / 2, p.first, 1.0); assertEquals(H / 2, p.second, 1.0)
    }

    @Test fun heldOutErrorStaysSmall() {
        val m = GazeMath.fit(synth(0.003, grid), W, H)!!.model
        val held = listOf(0.2 to 0.25, 0.8 to 0.3, 0.5 to 0.5, 0.3 to 0.8, 0.7 to 0.75)
        val t = synth(0.003, held, 20, seed = 99)
        val med = held.indices.map { i ->
            val ts = t.filter { it.pointId == i }
            val px = ts.map { m.predict(it.f).first }.average(); val py = ts.map { m.predict(it.f).second }.average()
            hypot(px - ts[0].x, py - ts[0].y) / W * 100
        }.sorted()
        assertTrue("held-out median ${med[med.size / 2]}%", med[med.size / 2] < 3.0)
    }

    @Test fun vrotIsRollInvariant() {
        fun lm(theta: Double, irisDy: Double): List<Pair<Float, Float>> {
            val pts = MutableList(478) { Pair(0.5f, 0.5f) }
            val base = HashMap<Int, Pair<Double, Double>>()
            base[33] = 0.40 to 0.45; base[133] = 0.46 to 0.45; base[159] = 0.43 to 0.435; base[145] = 0.43 to 0.465; base[468] = 0.43 to 0.45 + irisDy
            base[362] = 0.54 to 0.45; base[263] = 0.60 to 0.45; base[386] = 0.57 to 0.435; base[374] = 0.57 to 0.465; base[473] = 0.57 to 0.45 + irisDy
            base[1] = 0.5 to 0.55; base[234] = 0.3 to 0.5; base[454] = 0.7 to 0.5
            val c = cos(theta); val sn = sin(theta)
            for ((k, v) in base) { val x = v.first - 0.5; val y = v.second - 0.5; pts[k] = Pair((0.5 + x * c - y * sn).toFloat(), (0.5 + x * sn + y * c).toFloat()) }
            return pts
        }
        val a = GazeMath.features(lm(0.0, 0.01), DoubleArray(8), null, 0.3)
        val b = GazeMath.features(lm(0.35, 0.01), DoubleArray(8), null, 0.3)
        assertEquals(a[GazeMath.F_VROT], b[GazeMath.F_VROT], 1e-3)
        assertTrue(a.all { it.isFinite() } && b.all { it.isFinite() } && a.size == GazeMath.N_FEATURES)
    }

    @Test fun fitRejectsTooFewSamples() { assertNull(GazeMath.fit(synth(0.01, listOf(0.5 to 0.5), 4), W, H)) }

    @Test fun smootherReducesNoise() {
        val s = GazeSmoother(); val rnd = java.util.Random(3)
        var raw = 0.0; var sm = 0.0
        for (i in 0 until 300) {
            val z = 0.5 + rnd.nextGaussian() * 0.05
            val o = s.update(z, i * 33L)
            if (i > 50) { raw += (z - 0.5) * (z - 0.5); sm += (o - 0.5) * (o - 0.5) }
        }
        assertTrue("smoothed $sm raw $raw", sm < raw)
    }

    @Test fun dwellSelectsAfterTime() {
        val d = DwellSelector(2000, 350, 2500)
        assertEquals(-1, d.update(1, true, 0)); assertEquals(-1, d.update(1, true, 1000))
        assertEquals(1, d.update(1, true, 2000))
    }
    @Test fun dwellGracePeriodKeepsProgress() {
        val d = DwellSelector(2000, 350, 2500)
        d.update(1, true, 0); d.update(-1, true, 1000)
        assertEquals(-1, d.current)
        d.update(2, true, 2000); d.update(-1, true, 2200); d.update(2, true, 2300)
        assertEquals(2, d.current)
    }
    @Test fun dwellIgnoredWhenUnreliable() {
        val d = DwellSelector(2000, 350, 2500)
        d.update(1, true, 0)
        assertEquals(-1, d.update(1, false, 5000)); assertEquals(-1, d.current)
    }
    @Test fun dwellNoDuplicateWithinCooldown() {
        val d = DwellSelector(1000, 350, 2500)
        d.update(1, true, 0); assertEquals(1, d.update(1, true, 1000))
        assertEquals(-1, d.update(1, true, 2000)); assertEquals(-1, d.update(1, true, 3400))
    }
    @Test fun earOpenVsClosed() {
        fun pts(gap: Float): List<Pair<Float, Float>> {
            val l = MutableList(478) { 0.5f to 0.5f }
            l[33] = 0.40f to 0.5f; l[133] = 0.46f to 0.5f; l[362] = 0.54f to 0.5f; l[263] = 0.60f to 0.5f
            l[160] = 0.42f to 0.5f - gap; l[144] = 0.42f to 0.5f + gap; l[158] = 0.44f to 0.5f - gap; l[153] = 0.44f to 0.5f + gap
            l[385] = 0.56f to 0.5f - gap; l[380] = 0.56f to 0.5f + gap; l[387] = 0.58f to 0.5f - gap; l[373] = 0.58f to 0.5f + gap
            return l
        }
        assertTrue(Blink.ear(pts(0.012f), 640, 480) > Blink.EAR_THRESHOLD)
        assertTrue(Blink.ear(pts(0.001f), 640, 480) < Blink.EAR_THRESHOLD)
    }

    @Test fun hitTestPicksTileUnderGazeNotMirrored() {
        fun R(l: Float, tp: Float, r: Float, b: Float) = androidx.compose.ui.geometry.Rect(l, tp, r, b)
        fun O(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(x, y)
        val r = mapOf(0 to R(540f, 0f, 1080f, 500f), 1 to R(540f, 510f, 1080f, 1000f), 2 to R(0f, 0f, 530f, 500f), 3 to R(0f, 510f, 530f, 1000f))
        assertEquals(3, app.zilli.ui.HitTest.pick(r, O(200f, 800f), -1, 40f))
        assertEquals(3, app.zilli.ui.HitTest.pick(r, O(200f, 800f), 1, 40f))
        assertEquals(1, app.zilli.ui.HitTest.pick(r, O(800f, 800f), 3, 40f))
        assertEquals(-1, app.zilli.ui.HitTest.pick(r, O(535f, 1400f), -1, 40f))
        assertEquals(0, app.zilli.ui.HitTest.pick(r, O(535f, 505f), 0, 40f))
    }

    @Test fun allCalibrationPointsInsideScreenAndNotMirrored() {
        for (full in listOf(true, false)) {
            val pts = app.zilli.ui.gridPoints(if (full) 25 else 9, 847f, 1356f)
            assertEquals(if (full) 25 else 9, pts.size)
            assertTrue(pts.all { it.x in 0f..847f && it.y in 0f..1356f })
            assertTrue(pts.map { it.x }.distinct().size == (if (full) 5 else 3))
            assertTrue(pts.first().x < 847f / 2)
        }
    }
}
