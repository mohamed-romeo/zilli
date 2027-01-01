package app.zilli.core

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File

/**
 * Local diagnostics log for accuracy problems. Numbers only (gaze points, head angles, tile ids): no camera images, no phrases text.
 * Kept in memory (last ~12 minutes), written to a file only when the user taps "send diagnostics", and shared through the Android share sheet,
 * so the user decides where it goes.
 */
object DiagLog {
    private const val MAX_ROWS = 7000
    private val rows = ArrayDeque<String>()
    private val notes = ArrayList<String>()
    @Volatile private var lastFrameAt = 0L
    @Volatile private var lastHitAt = 0L
    private val t0 = System.currentTimeMillis()

    @Synchronized private fun add(s: String) { rows.addLast(s); while (rows.size > MAX_ROWS) rows.removeFirst() }
    private fun f(d: Double) = "%.3f".format(d)

    /** Calibration/validation summary, shown at the top of the file. */
    @Synchronized fun note(s: String) { notes += "${(System.currentTimeMillis() - t0) / 1000}s " + s; while (notes.size > 60) notes.removeAt(0) }

    /** One row per ~100 ms from the gaze engine. */
    fun frame(tMs: Long, rawX: Double, rawY: Double, offX: Double, offY: Double, gx: Double, gy: Double, fr: TrackFrame, tilt: Double, drift: String, bright: Int) {
        if (tMs - lastFrameAt < 100) return
        lastFrameAt = tMs
        val ft = fr.features
        add("F,${tMs - t0},${f(rawX)},${f(rawY)},${f(offX)},${f(offY)},${f(gx)},${f(gy)},${f(ft[GazeMath.F_YAW])},${f(ft[GazeMath.F_PITCH])},${f(ft[GazeMath.F_ROLL])}," +
            "${f(ft[3])},${f(ft[4])},${f(ft[5])},${f(fr.ear)},$bright,${f(tilt)},$drift,${f(fr.yawLm)},${f(fr.pitchLm)}")
    }
    /** Which tile the gaze is on and the dwell state, ~100 ms. */
    fun hit(tMs: Long, hit: Int, dwellTarget: Int, progress: Float, gx: Float, gy: Float, reliable: Boolean) {
        if (tMs - lastHitAt < 100) return
        lastHitAt = tMs
        add("H,${tMs - t0},$hit,$dwellTarget,${"%.2f".format(progress)},${gx.toInt()},${gy.toInt()},${if (reliable) 1 else 0}")
    }
    /** A confirmed selection: which tile, its centre, and where the gaze was. */
    fun selected(tMs: Long, id: Int, cx: Float, cy: Float, gx: Float, gy: Float) = add("S,${tMs - t0},$id,${cx.toInt()},${cy.toInt()},${gx.toInt()},${gy.toInt()}")
    fun tile(id: Int, l: Float, t: Float, r: Float, b: Float) = add("T,$id,${l.toInt()},${t.toInt()},${r.toInt()},${b.toInt()}")

    @Synchronized fun text(ctx: Context, extra: String): String {
        val sb = StringBuilder()
        sb.append("Zilli diagnostics ").append(java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())).append('\n')
        sb.append("device=").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" android=").append(Build.VERSION.SDK_INT).append('\n')
        runCatching { val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0); sb.append("app=").append(pi.versionName).append(" (").append(pi.longVersionCode).append(")\n") }
        sb.append(extra).append('\n')
        for (n in notes) sb.append("# ").append(n).append('\n')
        sb.append("columns F: t_ms,rawX,rawY,offX,offY,gazeX,gazeY,yaw,pitch,roll,noseX,noseY,faceW,ear,brightness,phoneTiltDeg,drift,yawLandmark,pitchLandmark\n")
        sb.append("columns H: t_ms,hitTile,dwellTile,progress,gazeX,gazeY,reliable   S: t_ms,tile,tileCx,tileCy,gazeX,gazeY   T: tile,l,t,r,b\n")
        for (r in rows) sb.append(r).append('\n')
        return sb.toString()
    }

    /** Writes the log to the app cache and opens the Android share sheet. */
    fun share(ctx: Context, extra: String) {
        val dir = File(ctx.cacheDir, "diag").apply { mkdirs() }
        val file = File(dir, "zilli-diagnostics.txt")
        file.writeText(text(ctx, extra))
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".diag", file)
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"; putExtra(Intent.EXTRA_STREAM, uri); putExtra(Intent.EXTRA_SUBJECT, "Zilli diagnostics")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(i, "إرسال سجل التشخيص").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
