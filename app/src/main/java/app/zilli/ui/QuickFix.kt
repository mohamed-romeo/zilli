package app.zilli.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zilli.ZilliApp
import app.zilli.core.DiagLog
import app.zilli.core.GazeMath
import kotlinx.coroutines.delay

private val FIX_PTS = listOf(0.5f to 0.5f, 0.2f to 0.3f, 0.8f to 0.3f, 0.2f to 0.75f, 0.8f to 0.75f)

private fun median(l: List<Double>): Double = l.sorted().let { it[it.size / 2] }

/**
 * Quick fix (about 7 seconds): look at 5 dots. The average gap between where the model puts the gaze and where the dots are
 * becomes a shift added to the mapping, so a moved phone or head does not need a full calibration. Also re-bases the drift warning.
 */
@Composable
fun BoxScope.QuickFix(app: ZilliApp, onDone: () -> Unit) {
    var idx by remember { mutableIntStateOf(0) }
    var msg by remember { mutableStateOf("") }
    val W = app.gaze.width; val H = app.gaze.height
    LaunchedEffect(Unit) {
        val m = app.gaze.model
        if (m == null) { msg = "لا توجد معايرة. اعمل معايرة كاملة أولًا."; delay(2500); onDone(); return@LaunchedEffect }
        val rx = mutableListOf<Double>(); val ry = mutableListOf<Double>()
        val nose = mutableListOf<DoubleArray>(); val yawL = mutableListOf<Double>(); val pitL = mutableListOf<Double>()
        for ((i, p) in FIX_PTS.withIndex()) {
            idx = i
            delay(650)
            val xs = mutableListOf<Double>(); val ys = mutableListOf<Double>()
            val t0 = System.currentTimeMillis()
            while (System.currentTimeMillis() - t0 < 900) {
                delay(33)
                val fr = app.tracker.frame.value
                if (fr != null && !fr.blinking && System.currentTimeMillis() - fr.timeMs < 150) {
                    val (px, py) = m.predict(fr.features)
                    xs += px; ys += py; nose += doubleArrayOf(fr.features[3], fr.features[4], fr.features[5]); yawL += fr.features[GazeMath.F_YAW]; pitL += fr.features[GazeMath.F_PITCH]
                }
            }
            if (xs.size >= 5) { rx += p.first * W - median(xs); ry += p.second * H - median(ys) }
        }
        if (rx.size < 3) { msg = "لم يُرَ الوجه بوضوح. حاول مرة أخرى."; delay(2500); onDone(); return@LaunchedEffect }
        // one measured shift, applied by moving the model's centre anchor (no separate offset layer)
        val dx = median(rx).coerceIn(-0.35 * W, 0.35 * W)
        val dy = median(ry).coerceIn(-0.35 * H, 0.35 * H)
        val m2 = m.withAnchor(m.p0x + dx / m.sx, m.p0y + dy / m.sy)
        app.gaze.model = m2
        app.prefs.saveCalibration(m2, W.toInt(), H.toInt())
        DiagLog.note("quick fix: shift=(${"%.0f".format(dx)},${"%.0f".format(dy)})px -> anchor moved")
        app.gaze.rebase(doubleArrayOf(median(nose.map { it[0] }), median(nose.map { it[1] }), median(nose.map { it[2] })), median(yawL), median(pitL))
        onDone()
    }
    Box(Modifier.fillMaxSize().background(Color(0xFFF4EFE8)).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}) {
        Text(if (msg.isNotEmpty()) msg else "تصحيح سريع: انظر إلى النقطة (${idx + 1} من ${FIX_PTS.size})", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Navy,
            textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 16.dp, start = 16.dp, end = 16.dp))
        if (msg.isEmpty()) {
            val p = FIX_PTS[idx.coerceIn(0, FIX_PTS.size - 1)]
            val r = with(androidx.compose.ui.platform.LocalDensity.current) { 22.dp.toPx() }
            AbsAt(p.first * W - r, p.second * H - r) {
                Box(Modifier.size(44.dp).background(Color(0xFFB3261E), CircleShape).border(3.dp, Color.White, CircleShape))
            }
        }
    }
}
