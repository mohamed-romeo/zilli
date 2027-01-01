package app.zilli.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/** One calibration sample: feature vector [f] (size [GazeMath.N_FEATURES]) and the screen point the user was asked to look at. */
class GazeSample(val f: DoubleArray, val x: Double, val y: Double, val pointId: Int = 0)

/**
 * The one gaze model.
 *
 *   raw(f)     = ridge regression on the seven chosen features, z-scored
 *   predict(f) = screen centre + gain * (raw(f) - p0)
 *
 * [p0] is the raw value measured while the user looks at the exact centre of the screen, so the map is
 * anchored there by construction: a centre look lands on the centre. The gain only stretches the map away
 * from that anchor, so stretching to reach the edges cannot move the centre. Older builds anchored the map
 * on the average of the calibration targets, which sits below the centre, and nothing corrected it.
 */
class GazeModel(
    val mean: DoubleArray, val std: DoubleArray,
    val wx: DoubleArray, val wy: DoubleArray,
    val p0x: Double, val p0y: Double,
    val sx: Double, val sy: Double,
    val cx: Double, val cy: Double,
    val yawMean: Double = 0.0, val pitchMean: Double = 0.0,
    val yawStd: Double = 4.0, val pitchStd: Double = 4.0,
    val name: String = "one"
) {
    fun raw(f: DoubleArray): Pair<Double, Double> {
        var px = wx[0]; var py = wy[0]
        for (i in GazeMath.SEL.indices) {
            val j = GazeMath.SEL[i]
            val z = (f[j] - mean[i]) / std[i]
            px += wx[i + 1] * z; py += wy[i + 1] * z
        }
        return px to py
    }

    fun predict(f: DoubleArray): Pair<Double, Double> {
        val (px, py) = raw(f)
        return (cx + sx * (px - p0x)) to (cy + sy * (py - p0y))
    }

    /** Same fit with a new centre anchor (used by the centre check when the calibration samples are gone). */
    fun withAnchor(px: Double, py: Double): GazeModel =
        GazeModel(mean, std, wx, wy, px, py, sx, sy, cx, cy, yawMean, pitchMean, yawStd, pitchStd, name)

    /** Face position at calibration (nose x, nose y, face width), for the drift check. */
    fun faceBase(): DoubleArray? = if (mean.size >= 6) doubleArrayOf(mean[3], mean[4], mean[5]) else null

    fun serialize(): String = listOf(
        "v3", name, mean.joinToString(","), std.joinToString(","), wx.joinToString(","), wy.joinToString(","),
        listOf(p0x, p0y, sx, sy, cx, cy, yawMean, pitchMean, yawStd, pitchStd).joinToString(",")
    ).joinToString("|")

    companion object {
        fun parse(s: String): GazeModel? = runCatching {
            val p = s.split("|")
            if (p[0] != "v3") return null
            fun d(x: String) = x.split(",").map { it.toDouble() }.toDoubleArray()
            val g = d(p[6])
            val m = GazeModel(d(p[2]), d(p[3]), d(p[4]), d(p[5]), g[0], g[1], g[2], g[3], g[4], g[5], g[6], g[7], g[8], g[9], p[1])
            if (m.mean.size != GazeMath.SEL.size) null else m
        }.getOrNull()
    }
}

/** A fitted model plus the numbers that describe how well it fits. All distances are screen pixels unless the name says %. */
class FitResult(
    val model: GazeModel,
    val cvPx: Double,
    val trainPx: Double,
    val lambda: Double,
    /** Distance of the raw centre prediction from the true centre before anchoring, as % of screen width. */
    val centerBeforePct: Double,
    val perPoint: Map<Int, Double> = emptyMap()
)

object GazeMath {
    const val N_FEATURES = 48
    const val F_LID = 6
    const val F_YAW = 29
    const val F_PITCH = 30
    const val F_ROLL = 31
    const val F_VROT = 33

    /**
     * The nine features the model uses: iris x/y of both eyes, the roll-invariant vertical offset, eyelid openness,
     * and head yaw/pitch so a head turn can be cancelled instead of being read as eye movement.
     */
    val SEL = intArrayOf(0, 1, F_VROT, 3, 4, 5, F_LID, F_YAW, F_PITCH)
    private val LAMBDAS = doubleArrayOf(0.03, 0.1, 0.3)

    private fun stats(samples: List<GazeSample>): Pair<DoubleArray, DoubleArray> {
        val n = SEL.size
        val mean = DoubleArray(n); val std = DoubleArray(n)
        for (s in samples) for (i in 0 until n) mean[i] += s.f[SEL[i]]
        for (i in 0 until n) mean[i] /= samples.size.toDouble()
        for (s in samples) for (i in 0 until n) { val d = s.f[SEL[i]] - mean[i]; std[i] += d * d }
        for (i in 0 until n) { std[i] = sqrt(std[i] / samples.size); if (std[i] < 1e-9) std[i] = 1.0 }
        return mean to std
    }

    private fun design(f: DoubleArray, mean: DoubleArray, std: DoubleArray): DoubleArray {
        val r = DoubleArray(SEL.size + 1)
        r[0] = 1.0
        for (i in SEL.indices) r[i + 1] = (f[SEL[i]] - mean[i]) / std[i]
        return r
    }

    private fun solveRidge(X: List<DoubleArray>, y: List<Double>, lambda: Double): DoubleArray? {
        val k = X[0].size
        val a = Array(k) { DoubleArray(k) }
        val b = DoubleArray(k)
        for (i in X.indices) {
            val r = X[i]
            for (p in 0 until k) { b[p] += r[p] * y[i]; for (q in 0 until k) a[p][q] += r[p] * r[q] }
        }
        // the intercept is never penalised: penalising it is what pulled the old map off the centre
        for (p in 1 until k) a[p][p] += lambda * X.size
        for (i in 0 until k) {
            var m = i
            for (j in i + 1 until k) if (abs(a[j][i]) > abs(a[m][i])) m = j
            val t = a[i]; a[i] = a[m]; a[m] = t
            val tb = b[i]; b[i] = b[m]; b[m] = tb
            if (abs(a[i][i]) < 1e-12) return null
            for (j in i + 1 until k) {
                val f = a[j][i] / a[i][i]
                for (c in i until k) a[j][c] -= f * a[i][c]
                b[j] -= f * b[i]
            }
        }
        val w = DoubleArray(k)
        for (i in k - 1 downTo 0) {
            var s = b[i]
            for (c in i + 1 until k) s -= a[i][c] * w[c]
            w[i] = s / a[i][i]
        }
        return w
    }

    private fun weights(samples: List<GazeSample>, lambda: Double): Pair<DoubleArray, DoubleArray>? {
        val (mean, std) = stats(samples)
        val X = samples.map { design(it.f, mean, std) }
        return (solveRidge(X, samples.map { it.x }, lambda) ?: return null) to
            (solveRidge(X, samples.map { it.y }, lambda) ?: return null)
    }

    /** Leave-one-point-out error: fit without one target, predict it. Returns average error in px. */
    private fun cv(samples: List<GazeSample>, lambda: Double): Double {
        val ids = samples.map { it.pointId }.distinct()
        if (ids.size < 5) return Double.MAX_VALUE
        var total = 0.0; var n = 0
        for (id in ids) {
            val train = samples.filter { it.pointId != id }
            val test = samples.filter { it.pointId == id }
            if (train.size < 20 || test.isEmpty()) continue
            val w = weights(train, lambda) ?: continue
            val (mean, std) = stats(train)
            val m = GazeModel(mean, std, w.first, w.second, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0)
            val p = test.map { m.raw(it.f) }
            total += hypot(p.map { it.first }.average() - test[0].x, p.map { it.second }.average() - test[0].y)
            n++
        }
        return if (n == 0) Double.MAX_VALUE else total / n
    }

    /**
     * Fits the model. [centerRaw] is the raw prediction measured at the screen centre; when it is null the
     * centre anchor falls back to the prediction at the average features, which is the best guess available.
     */
    fun fit(samples: List<GazeSample>, W: Double, H: Double, centerRaw: Pair<Double, Double>? = null): FitResult? {
        if (samples.size < 20) return null
        var best = Double.MAX_VALUE; var bestL = 0.1
        for (l in LAMBDAS) { val e = cv(samples, l); if (e < best) { best = e; bestL = l } }
        val w = weights(samples, bestL) ?: return null
        val (mean, std) = stats(samples)
        val probe = GazeModel(mean, std, w.first, w.second, 0.0, 0.0, 1.0, 1.0, W / 2, H / 2,
            mean[SEL.indexOf(F_YAW)], mean[SEL.indexOf(F_PITCH)], std[SEL.indexOf(F_YAW)], std[SEL.indexOf(F_PITCH)])
        val p0 = centerRaw ?: probe.raw(DoubleArray(N_FEATURES) { mean.getOrElse(it) { 0.0 } }.also { arr -> for (i in SEL.indices) arr[SEL[i]] = mean[i] })
        val m = anchor(probe, samples, p0, W, H)
        val rc = probe.raw(centerFeatures(samples, mean))
        val before = hypot(rc.first - W / 2, rc.second - H / 2)
        return FitResult(m, best, selfError(m, samples), bestL, before / W * 100, perPoint(m, samples))
    }

    private fun centerFeatures(samples: List<GazeSample>, mean: DoubleArray): DoubleArray =
        DoubleArray(N_FEATURES).also { arr -> for (i in SEL.indices) arr[SEL[i]] = mean[i] }

    /** Re-anchors an existing fit on a freshly measured centre prediction. Used by the centre check. */
    fun reanchor(m: GazeModel, samples: List<GazeSample>, centerRaw: Pair<Double, Double>, W: Double, H: Double): GazeModel =
        anchor(m, samples, centerRaw, W, H)

    /** Per-axis gain from the anchor, fitted on the per-target mean predictions and limited to a sane range. */
    private fun anchor(base: GazeModel, samples: List<GazeSample>, p0: Pair<Double, Double>, W: Double, H: Double): GazeModel {
        val cx = W / 2; val cy = H / 2
        val groups = samples.groupBy { it.pointId }.values.filter { it.isNotEmpty() }
        val px = ArrayList<Double>(); val py = ArrayList<Double>(); val tx = ArrayList<Double>(); val ty = ArrayList<Double>()
        for (g in groups) {
            val p = g.map { base.raw(it.f) }
            px += p.map { it.first }.average(); py += p.map { it.second }.average(); tx += g[0].x; ty += g[0].y
        }
        fun gain(p: List<Double>, t: List<Double>, a0: Double, c0: Double): Double {
            var num = 0.0; var den = 0.0
            for (i in p.indices) { val dp = p[i] - a0; num += dp * (t[i] - c0); den += dp * dp }
            return if (den < 1e-9) 1.0 else (num / den).coerceIn(0.6, 2.4)
        }
        val sx = gain(px, tx, p0.first, cx); val sy = gain(py, ty, p0.second, cy)
        return GazeModel(base.mean, base.std, base.wx, base.wy, p0.first, p0.second, sx, sy, cx, cy,
            base.yawMean, base.pitchMean, base.yawStd, base.pitchStd, base.name)
    }

    fun selfError(m: GazeModel, samples: List<GazeSample>): Double =
        samples.map { val (px, py) = m.predict(it.f); hypot(px - it.x, py - it.y) }.average()

    private fun perPoint(m: GazeModel, samples: List<GazeSample>): Map<Int, Double> =
        samples.groupBy { it.pointId }.mapValues { (_, g) ->
            val p = g.map { m.predict(it.f) }
            hypot(p.map { it.first }.average() - g[0].x, p.map { it.second }.average() - g[0].y)
        }

    /** Drops frames far from their target's own median (blinks, saccades, tracker glitches). */
    fun clean(samples: List<GazeSample>): List<GazeSample> {
        val out = ArrayList<GazeSample>()
        for ((_, g) in samples.groupBy { it.pointId }) {
            if (g.size < 8) { out += g; continue }
            val keep = BooleanArray(g.size) { true }
            for (j in intArrayOf(0, 1, 3, 4, F_VROT)) {
                val v = g.map { it.f[j] }.sorted(); val med = v[v.size / 2]
                val mad = (g.map { abs(it.f[j] - med) }.sorted()[g.size / 2] * 1.4826).coerceAtLeast(1e-6)
                g.forEachIndexed { i, s -> if (abs(s.f[j] - med) > 3.5 * mad) keep[i] = false }
            }
            val kept = g.filterIndexed { i, _ -> keep[i] }
            out += if (kept.size >= 8) kept else g
        }
        return out
    }

    /** Head yaw, pitch, roll in degrees from the column-major 4x4 face transform (rotation entries only). */
    fun headAngles(m: FloatArray): DoubleArray {
        val r00 = m[0].toDouble(); val r10 = m[1].toDouble()
        val r11 = m[5].toDouble(); val r12 = m[9].toDouble()
        val r02 = m[8].toDouble(); val r22 = m[10].toDouble()
        val yaw = Math.toDegrees(Math.atan2(r02, r22))
        val pitch = Math.toDegrees(Math.atan2(-r12, hypot(r02, r22)))
        val roll = Math.toDegrees(Math.atan2(r10, r11))
        return doubleArrayOf(yaw, pitch, roll)
    }

    /** Features from Face Landmarker output. [blend] = 8 eye-look blendshape scores, [pose] = 4x4 transform (16 floats) or null. */
    fun features(l: List<Pair<Float, Float>>, blend: DoubleArray, pose: FloatArray?, ear: Double = 0.0): DoubleArray {
        fun eye(c1: Int, c2: Int, up: Int, lo: Int, ir: Int): DoubleArray {
            val a = l[c1]; val b = l[c2]; val p = l[ir]
            val vx = (b.first - a.first).toDouble(); val vy = (b.second - a.second).toDouble()
            val n2 = vx * vx + vy * vy
            val hx = ((p.first - a.first) * vx + (p.second - a.second) * vy) / n2
            val u = l[up]; val lw = l[lo]
            val d = (lw.second - u.second).toDouble().let { if (it == 0.0) 1e-6 else it }
            val midY = (a.second + b.second) / 2.0
            val vw = (p.second - midY) / sqrt(n2).coerceAtLeast(1e-6)
            val sg = if (vx < 0) -1.0 else 1.0
            val len = sqrt(n2).coerceAtLeast(1e-6)
            val nx = -vy * sg / len; val ny = vx * sg / len
            val vr = ((p.first - (a.first + b.first) / 2.0) * nx + (p.second - midY) * ny) / len
            return doubleArrayOf(hx, (p.second - u.second) / d, vw, vr)
        }
        val r = eye(33, 133, 159, 145, 468)
        val le = eye(362, 263, 386, 374, 473)
        val nose = l[1]
        val w = hypot((l[234].first - l[454].first).toDouble(), (l[234].second - l[454].second).toDouble()).let { if (it == 0.0) 1.0 else it }
        val out = DoubleArray(N_FEATURES)
        out[F_LID] = ear
        out[F_VROT] = (r[3] + le[3]) / 2
        for (i in 0..2) out[i] = (r[i] + le[i]) / 2
        out[3] = nose.first.toDouble(); out[4] = nose.second.toDouble(); out[5] = w
        for (i in 0 until 8) out[6 + i] = blend.getOrElse(i) { 0.0 }
        if (pose != null && pose.size >= 15) {
            for (i in 0 until 15) out[14 + i] = pose[i].toDouble()
            val a = headAngles(pose); out[F_YAW] = a[0]; out[F_PITCH] = a[1]; out[F_ROLL] = a[2]
        }
        return out
    }
}

object Blink {
    const val EAR_THRESHOLD = 0.16  // literature-style value; NOT validated on this app's users or devices
    fun ear(l: List<Pair<Float, Float>>, w: Int, h: Int): Double {
        fun d(a: Int, b: Int) = hypot((l[a].first - l[b].first).toDouble() * w, (l[a].second - l[b].second).toDouble() * h)
        val r = (d(160, 144) + d(158, 153)) / (2 * d(33, 133).coerceAtLeast(1e-6))
        val le = (d(385, 380) + d(387, 373)) / (2 * d(362, 263).coerceAtLeast(1e-6))
        return (r + le) / 2
    }
}

/** The one smoother: One Euro, smooth when the gaze is still, responsive when it moves. Works on normalized coordinates. */
class GazeSmoother(private val minCutoff: Double = 0.8, private val beta: Double = 2.0, private val dCutoff: Double = 1.0) {
    private var x = 0.0; private var dx = 0.0; private var t = 0L; private var has = false
    fun reset() { has = false }
    private fun alpha(cut: Double, dt: Double) = 1.0 / (1.0 + (1.0 / (2 * Math.PI * cut)) / dt)
    fun update(z: Double, tMs: Long): Double {
        if (!has || tMs <= t) { x = z; dx = 0.0; t = tMs; has = true; return x }
        val dt = ((tMs - t) / 1000.0).coerceIn(0.005, 0.5); t = tMs
        dx += alpha(dCutoff, dt) * ((z - x) / dt - dx)
        x += alpha(minCutoff + beta * abs(dx), dt) * (z - x)
        return x
    }
}
