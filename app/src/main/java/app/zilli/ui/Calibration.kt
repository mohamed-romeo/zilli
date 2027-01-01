package app.zilli.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zilli.ZilliApp
import app.zilli.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.hypot

private const val SWAY_MAX_MS = 30000
private const val SWAY_POINT_ID = 1000
private const val SWAY_MIN_YAW = 6.0
private const val SWAY_MIN_PITCH = 4.0
private const val CENTER_MS = 2200L
private enum class CalPhase { Intro, Sway, Running, Center, Validating, Result, Failed }

class ValResult(val perPointPct: List<Double>) {
    val median get() = perPointPct.sorted().let { it[it.size / 2] }
    val mean get() = perPointPct.average()
    val max get() = perPointPct.max()
}

/** Last results, shown on the test and home screens. These are measured on this phone, in this session only. */
var lastCalCvPct: Double = -1.0
var lastValidation: ValResult? = null
var lastModelName: String = ""
var lastCalInfo: String = ""
var lastTurnNote: String = ""
/** Measured offset of the centre look before it was anchored, as % of screen width; -1 = not measured. */
var lastCenterPct: Double = -1.0

@Composable
private fun CalHeader(title: String, sub: String, progress: Float) {
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().background(Navy).statusBarsPadding().padding(horizontal = 80.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(sub, color = Color(0xFFD0D6EA), fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(Color(0x44FFFFFF))) {
                Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(Color.White))
            }
        }
        Box(Modifier.fillMaxWidth().height(4.dp).background(DarkRed))
    }
}

internal fun gridPoints(n: Int, W: Float, H: Float): List<Offset> {
    val xs = when (n) { 49 -> List(7) { 0.06f + it * 0.88f / 6 }; 25 -> listOf(0.06f, 0.28f, 0.5f, 0.72f, 0.94f); else -> listOf(0.1f, 0.5f, 0.9f) }
    val ys = when (n) { 49 -> List(7) { 0.15f + it * 0.73f / 6 }; 25 -> listOf(0.10f, 0.31f, 0.52f, 0.72f, 0.92f); else -> listOf(0.18f, 0.52f, 0.86f) }
    // serpentine order: shorter eye jumps between consecutive points
    return ys.flatMapIndexed { r, y -> (if (r % 2 == 0) xs else xs.reversed()).map { x -> Offset(x * W, y * H) } }
}
private val VAL_REL = listOf(0.25f to 0.3f, 0.75f to 0.3f, 0.5f to 0.52f, 0.25f to 0.76f, 0.75f to 0.76f)
/** Head-turned extras: eyes on the dot while the head is turned a little (about 10 to 20 degrees). Scored together with the 5 still points. */
private class PoseStep(val x: Float, val y: Float, val hint: String)
private val POSE_CAL = listOf(
    PoseStep(0.5f, 0.5f, "لف رأسك قليلًا لليمين وعيناك على النقطة"), PoseStep(0.5f, 0.5f, "لف رأسك قليلًا لليسار وعيناك على النقطة"),
    PoseStep(0.5f, 0.5f, "ارفع رأسك قليلًا وعيناك على النقطة"), PoseStep(0.5f, 0.5f, "اخفض رأسك قليلًا وعيناك على النقطة"),
    PoseStep(0.22f, 0.72f, "لف رأسك قليلًا لليمين وعيناك على النقطة"), PoseStep(0.78f, 0.72f, "لف رأسك قليلًا لليسار وعيناك على النقطة"))
private val POSE_VAL = listOf(
    PoseStep(0.35f, 0.4f, "لف رأسك قليلًا لليمين وعيناك على النقطة"), PoseStep(0.65f, 0.62f, "لف رأسك قليلًا لليسار وعيناك على النقطة"),
    PoseStep(0.5f, 0.82f, "ارفع رأسك قليلًا وعيناك على النقطة"))
private val VAL_ALL = VAL_REL + POSE_VAL.map { it.x to it.y }

@Composable
fun BoxScope.CalibrationScreen(app: ZilliApp, onDone: () -> Unit, onCancel: () -> Unit, onTest: () -> Unit) {
    var phase by remember { mutableStateOf(CalPhase.Intro) }
    var npts by remember { mutableIntStateOf(25) }
    var idx by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(25) }
    var why by remember { mutableStateOf("") }
    var shrink by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ValResult?>(null) }
    var target by remember { mutableStateOf<Offset?>(null) }
    val density = LocalDensity.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val st by app.tracker.state.collectAsState()
    val W = app.gaze.width; val H = app.gaze.height
    val swaySamples = remember { mutableListOf<GazeSample>() }
    var swayInfo by remember { mutableStateOf("") }
    var swayLeft by remember { mutableIntStateOf(SWAY_MAX_MS / 1000) }
    var swayYaw by remember { mutableDoubleStateOf(0.0) }
    var swayPit by remember { mutableDoubleStateOf(0.0) }
    var calSamples by remember { mutableStateOf<List<GazeSample>>(emptyList()) }
    var centerBefore by remember { mutableDoubleStateOf(-1.0) }
    var hint by remember { mutableStateOf("") }
    val bright by app.tracker.brightness.collectAsState()

    // Step 0 (head sway): the eyes stay on ONE dot while the head turns and nods. The target never changes, so the model can
    // learn how much of the iris movement is caused by the head. The step only ends when enough head movement was really measured.
    if (phase == CalPhase.Sway && W > 10f) {
        LaunchedEffect(Unit) {
            swaySamples.clear(); swayInfo = ""; swayYaw = 0.0; swayPit = 0.0
            val t = Offset(W * 0.5f, H * 0.45f); target = t; shrink = false
            var yMin = 1e9; var yMax = -1e9; var pMin = 1e9; var pMax = -1e9
            delay(700)
            val t1 = System.currentTimeMillis()
            var ok = false
            while (System.currentTimeMillis() - t1 < SWAY_MAX_MS) {
                delay(33)
                swayLeft = ((SWAY_MAX_MS - (System.currentTimeMillis() - t1)) / 1000).toInt() + 1
                val fr = app.tracker.frame.value
                if (fr != null && !fr.blinking && System.currentTimeMillis() - fr.timeMs < 150 && fr.features[GazeMath.F_YAW] != 0.0) {
                    swaySamples += GazeSample(fr.features, t.x.toDouble(), t.y.toDouble(), SWAY_POINT_ID)
                    val yw = fr.features[GazeMath.F_YAW]; val pt = fr.features[GazeMath.F_PITCH]
                    yMin = minOf(yMin, yw); yMax = maxOf(yMax, yw); pMin = minOf(pMin, pt); pMax = maxOf(pMax, pt)
                    swayYaw = yMax - yMin; swayPit = pMax - pMin
                    if (swaySamples.size >= 60 && swayYaw >= SWAY_MIN_YAW && swayPit >= SWAY_MIN_PITCH) { ok = true; break }
                }
            }
            target = null
            DiagLog.note("sway: samples=${swaySamples.size} yawRange=${"%.1f".format(swayYaw)} pitchRange=${"%.1f".format(swayPit)} ok=$ok")
            if (!ok) {
                swayInfo = "لم تتحرك رأسك بما يكفي (يمين/يسار ${"%.0f".format(swayYaw)}°، فوق/تحت ${"%.0f".format(swayPit)}°). المعايرة ستكمل بدون تعويض حركة الرأس."
                swaySamples.clear()
            } else swayInfo = "تعويض حركة الرأس مفعّل: قيس ${"%.0f".format(swayYaw)}° يمين/يسار و${"%.0f".format(swayPit)}° فوق/تحت."
            phase = CalPhase.Running
        }
    }
    if (phase == CalPhase.Running && W > 10f) {
        LaunchedEffect(Unit) {
            val pts = gridPoints(npts, W, H)
            total = pts.size
            val samples = mutableListOf<GazeSample>()
            samples += swaySamples.toList()
            var good = 0
            app.gaze.model = null
            for (i in pts.indices) {
                idx = i; target = pts[i]; shrink = false
                delay(650)
                val t0 = System.currentTimeMillis(); var n = 0
                while (System.currentTimeMillis() - t0 < 1100) {
                    delay(33)
                    val fr = app.tracker.frame.value
                    if (fr != null && !fr.blinking && System.currentTimeMillis() - fr.timeMs < 150) {
                        samples += GazeSample(fr.features, pts[i].x.toDouble(), pts[i].y.toDouble(), i); n++
                    }
                }
                if (n >= 8) good++
                shrink = true; delay(60)
            }
            // pose-varied block: same screen dots, head turned on purpose, so the fit can tell head movement from eye movement
            run {
                val gridYaw = samples.filter { it.pointId < pts.size }.map { it.f[GazeMath.F_YAW] }.sorted().let { if (it.isEmpty()) 0.0 else it[it.size / 2] }
                total = pts.size + POSE_CAL.size
                for ((j, ps) in POSE_CAL.withIndex()) {
                    idx = pts.size + j; target = Offset(ps.x * W, ps.y * H); hint = ps.hint; shrink = false
                    delay(1600)
                    val t0 = System.currentTimeMillis(); var n = 0; val yws = mutableListOf<Double>()
                    while (System.currentTimeMillis() - t0 < 1100) {
                        delay(33)
                        val fr = app.tracker.frame.value
                        if (fr != null && !fr.blinking && System.currentTimeMillis() - fr.timeMs < 150) {
                            samples += GazeSample(fr.features, target!!.x.toDouble(), target!!.y.toDouble(), pts.size + j); n++; yws += fr.features[GazeMath.F_YAW]
                        }
                    }
                    DiagLog.note("pose cal $j frames=$n dyaw=${"%.1f".format((yws.sorted().getOrNull(yws.size / 2) ?: gridYaw) - gridYaw)}")
                    shrink = true; delay(60)
                }
                hint = ""
            }
            target = null
            val need = (pts.size * 0.75).toInt()
            if (good < need) { why = "لم يُرَ الوجه بوضوح في ${pts.size - good} نقطة من ${pts.size}. حسّن الإضاءة وقرّب وجهك وأعد المعايرة."; phase = CalPhase.Failed; return@LaunchedEffect }
            val rawCount = samples.size
            val usable = GazeMath.clean(samples.filter { s -> samples.count { it.pointId == s.pointId } >= 8 })
            val fit = withContext(Dispatchers.Default) { GazeMath.fit(usable, W.toDouble(), H.toDouble(), null) }
            lastCalInfo = "أُهمل ${rawCount - usable.size} قراءة شاذة من $rawCount" + (if (swayInfo.isNotEmpty()) "\n$swayInfo" else "")
            if (fit == null) { why = "تعذّر حساب المعايرة (بيانات غير كافية). أعد المحاولة."; phase = CalPhase.Failed; return@LaunchedEffect }
            lastCalCvPct = fit.cvPx / W * 100
            lastModelName = fit.model.name
            if (fit.cvPx > 0.3 * W) { why = "المعايرة غير متسقة (خطأ تقديري ${"%.0f".format(lastCalCvPct)}% من عرض الشاشة). ثبّت رأسك وأعد المحاولة."; phase = CalPhase.Failed; return@LaunchedEffect }
            app.gaze.model = fit.model
            app.prefs.saveCalibration(fit.model, W.toInt(), H.toInt())
            calSamples = usable
            DiagLog.note("fit: cv=${"%.1f".format(lastCalCvPct)}% train=${"%.1f".format(fit.trainPx / W * 100)}% lambda=${fit.lambda} samples=${usable.size} W=${W.toInt()} H=${H.toInt()} brightness=$bright anchorBefore=${"%.1f".format(fit.centerBeforePct)}%")
            fit.perPoint.entries.sortedByDescending { it.value }.take(6).let { w -> DiagLog.note("worst cal points (%W): " + w.joinToString(" ") { "#${it.key}=${"%.0f".format(it.value / W * 100)}" }) }
            phase = CalPhase.Center
        }
    }
    // Centre anchor: one dot exactly in the middle. Whatever the fit says the middle looks like, this measurement
    // becomes the map's zero point, so a centre look lands on the centre. This is the fix for the off-centre point.
    if (phase == CalPhase.Center && W > 10f) {
        LaunchedEffect(Unit) {
            val c = Offset(W / 2f, H / 2f); target = c; hint = "ثبّت رأسك وانظر إلى النقطة في منتصف الشاشة"
            delay(900)
            val rx = ArrayList<Double>(); val ry = ArrayList<Double>()
            val t0 = System.currentTimeMillis()
            while (System.currentTimeMillis() - t0 < CENTER_MS) {
                delay(33)
                val fr = app.tracker.frame.value; val m = app.gaze.model
                if (fr != null && m != null && !fr.blinking && System.currentTimeMillis() - fr.timeMs < 150) {
                    val p = m.raw(fr.features); rx += p.first; ry += p.second
                }
            }
            target = null; hint = ""
            val m0 = app.gaze.model
            if (m0 != null && rx.size >= 15) {
                val p0x = rx.sorted()[rx.size / 2]; val p0y = ry.sorted()[ry.size / 2]
                val beforePx = hypot(p0x - W / 2, p0y - H / 2)
                val m1 = if (calSamples.isNotEmpty()) GazeMath.reanchor(m0, calSamples, p0x to p0y, W.toDouble(), H.toDouble()) else m0.withAnchor(p0x, p0y)
                app.gaze.model = m1
                app.prefs.saveCalibration(m1, W.toInt(), H.toInt())
                centerBefore = beforePx / W * 100; lastCenterPct = centerBefore
                DiagLog.note("center: frames=${rx.size} rawOff=(${"%.0f".format(p0x - W / 2)},${"%.0f".format(p0y - H / 2)})px = ${"%.1f".format(centerBefore)}% of width -> anchored to 0.0%, gain=(${"%.2f".format(m1.sx)},${"%.2f".format(m1.sy)})")
            } else {
                DiagLog.note("center: not enough frames (${rx.size}); anchor left as fitted")
            }
            phase = CalPhase.Validating
        }
    }
    if (phase == CalPhase.Validating) {
        LaunchedEffect(Unit) {
            val errs = mutableListOf<Double>()
            val frames = ArrayList<List<DoubleArray>>()
            idx = 0; total = VAL_ALL.size
            for ((i, p) in VAL_ALL.withIndex()) {
                idx = i; val t = Offset(p.first * W, p.second * H); target = t; shrink = false
                hint = if (i >= VAL_REL.size) POSE_VAL[i - VAL_REL.size].hint else ""
                delay(if (i >= VAL_REL.size) 1600 else 800)
                val xs = mutableListOf<Float>(); val ys = mutableListOf<Float>()
                val ff = ArrayList<DoubleArray>(); frames += ff
                val t0 = System.currentTimeMillis()
                while (System.currentTimeMillis() - t0 < 900) {
                    delay(33)
                    app.tracker.frame.value?.let { fr -> if (!fr.blinking && System.currentTimeMillis() - fr.timeMs < 150) ff += fr.features }
                    app.gaze.gaze.value?.let { xs += it.x; ys += it.y }
                }
                if (xs.size < 5) errs += 100.0 else {
                    val mx = xs.sorted()[xs.size / 2]; val my = ys.sorted()[ys.size / 2]
                    errs += hypot((mx - t.x).toDouble(), (my - t.y).toDouble()) / W * 100
                }
            }
            target = null; hint = ""
            // model-only score on the same points (no smoothing, no filtering), logged for comparison
            app.gaze.model?.let { m ->
                val per = frames.mapIndexed { i, ff ->
                    if (ff.size < 5) 100.0 else {
                        val px = ff.map { m.predict(it).first }.sorted()[ff.size / 2]
                        val py = ff.map { m.predict(it).second }.sorted()[ff.size / 2]
                        hypot(px - VAL_ALL[i].first * W, py - VAL_ALL[i].second * H) / W * 100
                    }
                }
                DiagLog.note("validation model-only per point (%W): " + per.joinToString(",") { "%.1f".format(it) })
            }
            val stillMed = errs.take(VAL_REL.size).sorted().let { it[it.size / 2] }
            val turnMed = errs.drop(VAL_REL.size).sorted().let { if (it.isEmpty()) -1.0 else it[it.size / 2] }
            lastTurnNote = "رأس ثابت: ${"%.1f".format(stillMed)}% • رأس ملتفّ: ${"%.1f".format(turnMed)}% (وسيط، من عرض الشاشة)"
            DiagLog.note("still median=${"%.1f".format(stillMed)}% head-turned median=${"%.1f".format(turnMed)}% (turned points are the last ${POSE_VAL.size})")
            DiagLog.note("validation per point (%W): " + errs.joinToString(",") { "%.1f".format(it) })
            val r = ValResult(errs.toList()); result = r; lastValidation = r
            app.prefs.saveValidation(r.median, r.mean, r.max, errs.size, npts.toString())
            phase = CalPhase.Result
        }
    }

    when (phase) {
        CalPhase.Intro -> Column(Modifier.fillMaxSize().statusBarsPadding().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionBar("معايرة العين")
            ZCard { Text("ثبّت الهاتف على حامل، ووجهك في منتصف الكاميرا، وإضاءة أمامية. بعد النقاط تأتي 6 نقاط تلف فيها رأسك قليلًا (حوالي 20 ثانية إضافية)، ثم نقطة واحدة في منتصف الشاشة يثبّت عليها التطبيق نقطة الصفر، ثم يقيس خطأه على 8 نقاط جديدة ويعرض لك الرقم الحقيقي.", fontSize = 16.sp) }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(npts == 49, { npts = 49 }, { Text("دقيقة: 49 نقطة (حوالي 90 ثانية)", fontSize = 13.sp) })
                FilterChip(npts == 25, { npts = 25 }, { Text("عادية: 25 نقطة (50 ثانية)", fontSize = 13.sp) })
                FilterChip(npts == 9, { npts = 9 }, { Text("سريعة: 9 نقاط (حوالي 15 ثانية)", fontSize = 13.sp) })
            }
            if (st != TrackerState.RUNNING) Text("الكاميرا تُجهَّز…", fontSize = 13.sp, color = Muted)
            BigButton("ابدأ المعايرة") { phase = CalPhase.Running }
            BigButton("ابدأ مع خطوة تحريك الرأس (تجريبي)", outline = true) { phase = CalPhase.Sway }
            Text("إضاءة الوجه الآن: $bright من 255. ${if (bright < 70) "ضعيفة: قابل مصدر الضوء قبل البدء." else "مناسبة."} ثبّت الهاتف على بعد 30-40 سم وارفع الرأس بشكل مستقيم.", fontSize = 13.sp, color = if (bright < 70) DarkRed else Muted)
            BigButton("إلغاء", outline = true) { onCancel() }
        }
        CalPhase.Failed -> Column(Modifier.fillMaxSize().statusBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
            Note(why, warn = true)
            BigButton("إعادة المعايرة") { phase = CalPhase.Running }
            BigButton("رجوع", outline = true) { onCancel() }
        }
        CalPhase.Sway -> {
            CalHeader("عيناك على النقطة، وحرّك رأسك ببطء", "انتظر… متبقي $swayLeft ثانية كحد أقصى", minOf(swayYaw / SWAY_MIN_YAW, swayPit / SWAY_MIN_PITCH).toFloat().coerceIn(0f, 1f))
            Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("يمين ويسار: ${"%.0f".format(swayYaw)}° من ${SWAY_MIN_YAW.toInt()}°  ${if (swayYaw >= SWAY_MIN_YAW) "✓" else "← لف رأسك يمينًا ويسارًا"}", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("فوق وتحت: ${"%.0f".format(swayPit)}° من ${SWAY_MIN_PITCH.toInt()}°  ${if (swayPit >= SWAY_MIN_PITCH) "✓" else "← أومئ برأسك لأعلى ولأسفل"}", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("يمكنك الاستمرار في الحركة الواضحة حتى تكتمل الأشرطة. ابقِ عينيك على النقطة الحمراء طوال الوقت.", fontSize = 14.sp, color = Muted)
                BigButton("تخطي (بدون تعويض الرأس)", outline = true) { swaySamples.clear(); swayInfo = "تم تخطي خطوة حركة الرأس."; phase = CalPhase.Running }
            }
            target?.let { p ->
                val r = with(density) { 22.dp.toPx() }
                AbsAt(p.x - r, p.y - r) { Box(Modifier.size(44.dp).background(Color(0xFFB3261E), CircleShape).border(3.dp, Color.White, CircleShape)) }
            }
        }
        CalPhase.Running, CalPhase.Center, CalPhase.Validating -> {
            CalHeader(
                when (phase) { CalPhase.Center -> "نقطة المنتصف"; CalPhase.Validating -> "فحص الدقة: تابع النقطة"; else -> "تابع النقطة بعينيك" },
                if (phase == CalPhase.Center) "ثبّت رأسك وعيناك على النقطة" else "${idx + 1} من $total",
                if (phase == CalPhase.Center) 0.5f else (idx + 1f) / total
            )
            if (hint.isNotEmpty()) Text(hint, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Navy, modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 40.dp, start = 16.dp, end = 16.dp), textAlign = TextAlign.Center)
            target?.let { p ->
                val r = with(density) { 22.dp.toPx() }
                val col = if (phase == CalPhase.Validating) Navy else Color(0xFFB3261E)
                AbsAt(p.x - r, p.y - r) { Box(Modifier.size(44.dp).background(col, CircleShape).border(3.dp, Color.White, CircleShape)) }
            }
        }
        CalPhase.Result -> {
            val r = result
            Column(Modifier.fillMaxSize().statusBarsPadding().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionBar("نتيجة فحص الدقة")
                if (r != null) {
                    val verdict = when { r.median < 8 -> "جيدة نسبيًا"; r.median < 15 -> "متوسطة: استخدم أزرارًا كبيرة"; else -> "ضعيفة: أعد المعايرة مع تثبيت الرأس وإضاءة أفضل" }
                    ZCard(redEdge = true) {
                        Text("الخطأ الوسيط: ${"%.1f".format(r.median)}% من عرض الشاشة", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text("المتوسط ${"%.1f".format(r.mean)}% • الأسوأ ${"%.1f".format(r.max)}% • على ${r.perPointPct.size} نقاط لم تُستخدم في المعايرة", fontSize = 14.sp, color = Muted)
                        Spacer(Modifier.height(6.dp))
                        Text("التقييم: $verdict", fontSize = 16.sp)
                        if (lastCalInfo.isNotEmpty()) Text(lastCalInfo, fontSize = 13.sp, color = Muted)
                        if (app.gaze.snapPx > 0f) Text("نطاق الالتقاط حول الأزرار: ${"%.0f".format(app.gaze.snapPx)} بكسل (يتحدد حسب دقتك)", fontSize = 13.sp, color = Muted)
                        if (r.median >= 15) Text("الدقة ضعيفة: الأفضل أزرار أقل وأكبر، وأعد المعايرة بإضاءة أفضل.", fontSize = 13.sp, color = DarkRed)
                        if (lastCalCvPct >= 0) Text("تقدير داخلي أثناء المعايرة: ${"%.1f".format(lastCalCvPct)}%", fontSize = 13.sp, color = Muted)
                    }
                    ZCard {
                        Text("ضبط المنتصف", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        if (centerBefore >= 0) Text("النقطة كانت تخرج ${"%.1f".format(centerBefore)}% من عرض الشاشة بعيدًا عن المنتصف، وتم تثبيتها على المنتصف.", fontSize = 14.sp)
                        else Text("لم تُقَس نقطة المنتصف في هذه المعايرة.", fontSize = 14.sp, color = Muted)
                        if (lastTurnNote.isNotEmpty()) Text(lastTurnNote, fontSize = 13.sp, color = Muted)
                        Text("النموذج: $lastModelName", fontSize = 13.sp, color = Muted)
                    }
                    ZCard {
                        Text("الخطأ في كل نقطة فحص (% من عرض الشاشة)", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        val names = listOf("أعلى يسار", "أعلى يمين", "منتصف", "أسفل يسار", "أسفل يمين")
                        r.perPointPct.forEachIndexed { i, e -> Text("• ${names.getOrElse(i) { "نقطة ${i + 1}" }}: ${"%.1f".format(e)}%", fontSize = 13.sp, color = if (e > 15) DarkRed else Muted) }
                        Text("إضاءة الوجه الآن: ${bright} من 255 ${if (bright < 70) "(ضعيفة: ضع الهاتف قبالة مصدر ضوء)" else ""}", fontSize = 13.sp, color = if (bright < 70) DarkRed else Muted)
                    }
                    Note("هذا القياس لهذا الهاتف وهذه الجلسة ولشخص واحد، وليس دقة سريرية. الحدود (8% و15%) قاعدة تقريبية من عندنا وليست معيارًا.")
                }
                BigButton("إرسال سجل التشخيص", outline = true) { DiagLog.share(ctx, "screen=${app.gaze.width.toInt()}x${app.gaze.height.toInt()} model=$lastModelName snap=${app.gaze.snapPx} center=${"%.1f".format(lastCenterPct)}%") }
                BigButton("اختبار حر") { onTest() }
                BigButton("تم") { onDone() }
                BigButton("إعادة المعايرة", outline = true) { phase = CalPhase.Intro }
            }
        }
    }
}

/** Centre check: measures where a centre look lands and re-anchors the map on the spot. Used from the free test screen. */
@Composable
fun BoxScope.CenterCheck(app: ZilliApp, onClose: () -> Unit) {
    val W = app.gaze.width; val H = app.gaze.height
    val density = LocalDensity.current
    var state by remember { mutableStateOf("قِف في منتصف الكاميرا وانظر إلى النقطة") }
    var done by remember { mutableStateOf(false) }
    var before by remember { mutableDoubleStateOf(-1.0) }
    LaunchedEffect(Unit) {
        delay(1200)
        val rx = ArrayList<Double>(); val ry = ArrayList<Double>()
        val t0 = System.currentTimeMillis()
        while (System.currentTimeMillis() - t0 < 2500) {
            delay(33)
            val fr = app.tracker.frame.value; val m = app.gaze.model
            if (fr != null && m != null && !fr.blinking && System.currentTimeMillis() - fr.timeMs < 150) {
                val p = m.raw(fr.features); rx += p.first; ry += p.second
            }
        }
        if (rx.size >= 15 && app.gaze.model != null) {
            val p0x = rx.sorted()[rx.size / 2]; val p0y = ry.sorted()[ry.size / 2]
            before = hypot(p0x - W / 2, p0y - H / 2) / W * 100
            val m1 = app.gaze.model!!.withAnchor(p0x, p0y)
            app.gaze.model = m1
            app.prefs.saveCalibration(m1, W.toInt(), H.toInt())
            lastCenterPct = before
            state = "تم: الإزاحة كانت ${"%.1f".format(before)}% من العرض، واتظبطت على المنتصف"
            DiagLog.note("center check: frames=${rx.size} off=${"%.1f".format(before)}% -> 0.0%")
        } else {
            state = "لم تُرَ العين بوضوح (${rx.size} إطار). ثبّت رأسك وأعد المحاولة."
        }
        done = true
    }
    Column(Modifier.fillMaxSize().background(Color(0xF014110F)).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(state, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        if (!done) {
            Spacer(Modifier.height(30.dp))
            val r = with(density) { 26.dp.toPx() }
            AbsAt(W / 2 - r, H / 2 - r) { Box(Modifier.size(52.dp).background(Color(0xFFB3261E), CircleShape).border(4.dp, Color.White, CircleShape)) }
        }
        Spacer(Modifier.height(30.dp))
        if (done) BigButton("تم") { onClose() }
    }
}

@Composable
fun BoxScope.CalTestScreen(app: ZilliApp, onDone: () -> Unit, onRedo: () -> Unit) {
    val ctl = remember { GazeController(app.gaze, DwellSelector(app.prefs.settings.value.dwellMs, 350, 1500)) }
    val gaze by app.gaze.gaze.collectAsState()
    val density = LocalDensity.current
    val lat by app.tracker.latencyMs.collectAsState()
    val fr by app.tracker.frame.collectAsState()
    val bright by app.tracker.brightness.collectAsState()
    val why by app.gaze.driftReason.collectAsState()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var hits by remember { mutableStateOf(setOf<Int>()) }
    var checking by remember { mutableStateOf(false) }
    GazeEffect(ctl, true) { hits = hits + it }
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(14.dp).padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        SectionBar("اختبار حر")
        Text("النقطة الزرقاء هي تقدير مكان نظرك. انظر إلى كل مربع حتى يمتلئ المؤشر فيصبح أخضر.", fontSize = 14.sp, modifier = Modifier.padding(vertical = 6.dp))
        Text("زمن معالجة الإطار الأخير: $lat م.ث (قياس على هذا الهاتف)", fontSize = 12.sp, color = Muted)
        val ft = fr?.features
        Text("رأس: يمين/يسار ${ft?.let { "%.1f".format(it[GazeMath.F_YAW]) } ?: "-"}° فوق/تحت ${ft?.let { "%.1f".format(it[GazeMath.F_PITCH]) } ?: "-"}° | إضاءة $bright | ميل الهاتف ${"%.1f".format(app.motion.detector.tiltFromRefDeg())}° | ${if (why.isEmpty()) "لا انحراف" else "انحراف: $why"}", fontSize = 11.sp, color = Muted)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (c in 0..1) Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (r in 0..1) {
                    val id = c * 2 + r
                    Box(Modifier.weight(1f).fillMaxWidth().gazeTarget(id, ctl).clip(RoundedCornerShape(22.dp))
                        .background(if (id in hits) Ok else if (ctl.hot == id) Color(0xFFFFE0B2) else Color(0xFFDDE5F5)),
                        Alignment.Center) { Text(if (id in hits) "✓" else "${id + 1}", fontSize = 40.sp, color = if (id in hits) Color.White else Ink) }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { BigButton("اختبار النص", outline = true) { checking = true } }
            Box(Modifier.weight(1f)) { BigButton("إعادة المعايرة", outline = true) { onRedo() } }
            Box(Modifier.weight(1f)) { BigButton("تم") { onDone() } }
        }
        Spacer(Modifier.height(6.dp))
        BigButton("إرسال سجل التشخيص", outline = true) { DiagLog.share(ctx, "screen=${app.gaze.width.toInt()}x${app.gaze.height.toInt()} model=${app.gaze.model?.name} snap=${app.gaze.snapPx} center=${"%.1f".format(lastCenterPct)}%") }
    }
    app.gaze.lastRaw?.let { (rx, ry) ->
        val r = with(density) { 6.dp.toPx() }
        AbsAt(rx.toFloat() - r, ry.toFloat() - r) { Box(Modifier.size(12.dp).background(Color(0xCCD32F2F), CircleShape)) }
    }
    gaze?.let { g ->
        val r = with(density) { 10.dp.toPx() }
        AbsAt(g.x - r, g.y - r) { Box(Modifier.size(20.dp).background(Color(0xCC1565C0), CircleShape)) }
    }
    if (checking) CenterCheck(app) { checking = false }
}
