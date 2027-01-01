package app.zilli.ui

import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlinx.coroutines.delay
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import app.zilli.core.CrashLog
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zilli.ZilliApp
import app.zilli.core.DwellSelector
import app.zilli.core.Alarm
import app.zilli.core.Cloud
import app.zilli.core.TrackerState
import app.zilli.data.*
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.roundToInt

private const val T_MORE = 2005
private val Orange = Color(0xFFDD4B0F)
private class Tile(val text: String, val say: String, val color: Color, val icon: ImageVector?)
private val TILES = listOf(
    Tile("أنا عطشان", "من فضلك، أريد شرب الماء", Navy, null),
    Tile("أنا تعبان", "أنا تعبان", TileBrown, Icons.Filled.Face),
    Tile("محتاج مساعدة", "أحتاج إلى مساعدة من فضلك", DarkRed, Icons.Filled.Warning),
    Tile("غيّر وضعيتي", "من فضلك، أريد تغيير وضعيتي", Ok, Icons.Filled.Refresh),
    Tile("اتصل بحد", "من فضلك، اتصل بأحد من أجلي", TileAmber, Icons.Filled.Call),
    Tile("أنا كويس", "أنا بخير، شكراً", TileBlue, Icons.Filled.ThumbUp)
)
private const val T_CAT = 1000
private const val T_REPEAT = 2001
private const val T_BACK = 2002
private const val T_NEXT = 2003
private const val T_ALT = 2004
private const val T_OK = 3000
private const val T_NO = 3001
private const val T_FIX = 2006
private const val T_SOS = 2010
private const val T_STOP = 3002

@Composable
fun BoxScope.CommScreen(app: ZilliApp, onExit: () -> Unit, onRecal: () -> Unit, onAlt: () -> Unit) {
    val ctx = LocalContext.current
    val settings by app.prefs.settings.collectAsState()
    val phrases by app.db.phrases().all().collectAsState(initial = emptyList())
    val gaze by app.gaze.gaze.collectAsState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val ctl = remember { GazeController(app.gaze, DwellSelector()) }
    ctl.gesture = settings.gestureMode
    ctl.dwell.dwellMs = settings.dwellMs; ctl.dwell.graceMs = settings.graceMs
    var more by remember { mutableStateOf(false) }
    var cat by remember { mutableStateOf("basic") }
    var page by remember { mutableIntStateOf(0) }
    var pending by remember { mutableStateOf<PhraseEntity?>(null) }
    var fixing by remember { mutableStateOf(false) }
    var pendTile by remember { mutableIntStateOf(-1) }
    val drifted by app.gaze.drifted.collectAsState()
    val driftWhy by app.gaze.driftReason.collectAsState()
    val alarm by Alarm.kind.collectAsState()
    ctl.modal = pending != null || fixing || alarm != null
    var banner by remember { mutableStateOf("") }
    var toast by remember { mutableStateOf("") }
    var last by remember { mutableStateOf("لا يوجد بعد") }
    val fmt = remember { java.text.SimpleDateFormat("h:mm:ss a", java.util.Locale("ar", "EG")) }
    // One layout rule for the whole screen: 2 columns on a phone, 3 on a tablet in landscape.
    val swDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    val layoutCols = if (swDp > 620) 3 else 2
    val layoutRows = if (layoutCols == 3) 2 else 3
    val pageSize = layoutCols * layoutRows
    val list = phrases.filter { it.category == cat && it.enabled }
    val pageItems = list.drop(page * pageSize).take(pageSize)
    val pages = ((list.size + pageSize - 1) / pageSize).coerceAtLeast(1)

    LaunchedEffect(toast) { if (toast.isNotEmpty()) { delay(2500); toast = "" } }

    fun buzz() {
        if (!settings.haptic) return
        try {
            val v = ctx.getSystemService(Vibrator::class.java)
            v?.vibrate(VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (e: Throwable) { CrashLog.caught("vibrate", e) }
    }
    fun commit(text: String, say: String, category: String, source: String) {
        banner = text; toast = text
        last = text + " — " + fmt.format(java.util.Date())
        app.speaker.speak(say, settings.speechRate, settings.pitch)
        buzz()
        scope.launch { try { app.db.requests().insert(RequestEntity(UUID.randomUUID().toString(), category, text, System.currentTimeMillis(), source)) } catch (e: Throwable) { CrashLog.caught("db.insert", e) } }
    }
    fun chooseTile(i: Int, source: String) { val t = TILES[i]; if (source == "gaze" && settings.confirmStep) pendTile = i; if (settings.confirmStep) pending = PhraseEntity("tile$i", "main", t.say, 0) else commit(t.text, t.say, "main", source) }
    fun choosePhrase(p: PhraseEntity, source: String) { if (settings.confirmStep) pending = p else commit(p.text, p.text, p.category, source) }

    fun startAlarm(k: String) = Alarm.start(k, scope, app.speaker, settings.speechRate, settings.pitch)
    fun sos() {
        if (Alarm.kind.value != null) return
        commit("نداء طوارئ", "طوارئ", "emergency", "sos")
        startAlarm("sos")
        scope.launch { Cloud.send(app.prefs, "sos", "نداء طوارئ من المريض") }
    }
    fun stopAlarm() {
        if (Alarm.kind.value == "reposition") app.prefs.setLastReposition(System.currentTimeMillis())
        Alarm.stop(app.speaker)
    }
    // lost tracking: no face for 10 s while the board is open
    LaunchedEffect(settings.lostAlarm) {
        var missingSince = 0L; var seenSince = 0L; var latched = false
        while (settings.lostAlarm) {
            delay(1000)
            val now = System.currentTimeMillis()
            if (app.gaze.simulated || app.tracker.state.value != TrackerState.RUNNING || app.gaze.model == null) { missingSince = 0L; continue }
            if (app.tracker.faceRecentlyVisible(now, 1500)) {
                missingSince = 0L; if (seenSince == 0L) seenSince = now
                if (now - seenSince > 2000) { latched = false; if (Alarm.kind.value == "lost") Alarm.stop(app.speaker) }
            } else {
                seenSince = 0L; if (missingSince == 0L) missingSince = now
                if (!latched && now - missingSince >= 10_000 && Alarm.kind.value == null) {
                    latched = true; startAlarm("lost")
                    launch { Cloud.send(app.prefs, "lost", "توقف تتبع العين — الكاميرا لا ترى الوجه") }
                }
            }
        }
    }
    // caregiver repositioning timer
    LaunchedEffect(settings.repositionMin) {
        while (settings.repositionMin > 0) {
            delay(15_000)
            val now = System.currentTimeMillis()
            var lr = app.prefs.lastReposition(); if (lr == 0L) { app.prefs.setLastReposition(now); lr = now }
            if (now - lr >= settings.repositionMin * 60_000L && Alarm.kind.value == null) {
                startAlarm("reposition")
                launch { Cloud.send(app.prefs, "reposition", "حان وقت تغيير وضعية المريض") }
            }
        }
    }
    DisposableEffect(Unit) { onDispose { if (Alarm.kind.value != null) Alarm.stop(app.speaker) } }

    GazeEffect(ctl, true) { id ->
        val pen = pending
        when {
            alarm != null -> { if (id == T_STOP) stopAlarm() }
            id == T_SOS -> sos()
            pen != null -> { if (id == T_OK) { commit(pen.text, pen.text, pen.category, "gaze"); pendTile = -1; pending = null } else if (id == T_NO) { pending = null; pendTile = -1 } }
            !more && id in 0 until TILES.size -> chooseTile(id, "gaze")
            more && id in 0 until pageItems.size -> choosePhrase(pageItems[id], "gaze")
            more && id >= T_CAT && id < T_CAT + DefaultPhrases.categories.size -> { cat = DefaultPhrases.categories[id - T_CAT].first; page = 0 }
            id == T_REPEAT -> app.speaker.repeat(settings.speechRate, settings.pitch)
            id == T_NEXT -> page = (page + 1) % pages
            id == T_MORE -> { more = !more; page = 0 }
            id == T_ALT -> onAlt()
            id == T_FIX -> fixing = true
            id == T_BACK -> onExit()
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight < 560.dp
        val cols = layoutCols
        val rows = layoutRows
        val padH = if (compact) 18.dp else 28.dp
        val gap = if (compact) 8.dp else 10.dp
        val hCtl = if (compact) 46.dp else 58.dp
        val lblTile = if (compact) 16.sp else 22.sp
        val icoTile = if (compact) 26.dp else 38.dp
        val rTile = if (compact) 16.dp else 20.dp
        val acc = app.prefs.lastValidation()?.firstOrNull()?.toFloatOrNull()

        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding()
            .padding(start = padH, end = padH, top = if (compact) 6.dp else 10.dp, bottom = if (compact) 8.dp else 12.dp)) {
            // One status line, not a gaze target: brand on one side, camera and accuracy on the other.
            Row(Modifier.fillMaxWidth().height(if (compact) 30.dp else 38.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("ظلّي", fontSize = if (compact) 18.sp else 22.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onBackground)
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(9.dp).clip(CircleShape).background(if (ctl.reliable) Ok else DarkRed))
                Spacer(Modifier.width(6.dp))
                Text(
                    if (!ctl.reliable) "الكاميرا لا ترى وجهك"
                    else if (acc != null) "الكاميرا تعمل · دقة آخر فحص ${"%.0f".format(acc)}%"
                    else "الكاميرا تعمل",
                    fontSize = if (compact) 11.sp else 12.5.sp, color = Muted, maxLines = 1
                )
            }
            if (drifted && ctl.reliable) Box(Modifier.fillMaxWidth().padding(top = 4.dp)) { Note((when (driftWhy) { "device" -> "تغيّرت زاوية الهاتف عن وقت المعايرة"; "head" -> "رأسك مائل أكثر من المعايرة"; else -> "تحرّك وجهك عن مكان المعايرة" }) + "، فقد تكون الاختيارات غير دقيقة. اضغط «تصحيح» أو أعد وضعك الأول.", warn = true) }
            if (!ctl.reliable) Box(Modifier.fillMaxWidth().padding(top = 4.dp)) { Note("الكاميرا لا ترى وجهك بوضوح، فلا تُنفَّذ طلبات بالنظر الآن. يمكنك اللمس. غياب الطلب لا يعني عدم وجود حاجة.", warn = true) }

            if (more) {
                Spacer(Modifier.height(gap))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    DefaultPhrases.categories.forEachIndexed { i, (k, name) ->
                        val sel = k == cat
                        Box(Modifier.weight(1f).height(if (compact) 40.dp else 52.dp).gazeTarget(T_CAT + i, ctl).clip(RoundedCornerShape(12.dp))
                            .background(if (sel) Navy else MaterialTheme.colorScheme.surface).border(1.dp, Hairline, RoundedCornerShape(12.dp))
                            .clickable { cat = k; page = 0 }, Alignment.Center) {
                            FillBar(ctl.hot == T_CAT + i, ctl.progress, Modifier.matchParentSize())
                            Text(name, fontSize = if (compact) 11.sp else 13.sp, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold, maxLines = 2, color = if (sel) Color.White else Navy)
                        }
                    }
                }
            }
            Spacer(Modifier.height(gap))
            // Six big targets in the middle of the screen, never touching an edge.
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(gap)) {
                val palette = listOf(Navy, TileBrown, DarkRed, Ok, TileAmber, TileBlue)
                for (r in 0 until rows) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (cI in 0 until cols) {
                        val i = r * cols + cI
                        val hot = ctl.hot == i
                        if (!more) {
                            if (i < TILES.size) {
                                val t = TILES[i]
                                Box(Modifier.weight(1f).fillMaxHeight().gazeTarget(i, ctl)
                                    .then(if (hot) Modifier.border(if (compact) 4.dp else 6.dp, Orange, RoundedCornerShape(rTile + 6.dp)) else Modifier)
                                    .clip(RoundedCornerShape(rTile)).background(t.color).clickable { chooseTile(i, "touch") }, Alignment.Center) {
                                    FillBar(hot, ctl.progress, Modifier.matchParentSize())
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        if (t.icon != null) Icon(t.icon, null, tint = Color.White, modifier = Modifier.size(icoTile)) else DropIcon(icoTile)
                                        Spacer(Modifier.height(if (compact) 4.dp else 8.dp))
                                        Text(t.text, color = Color.White, fontSize = lblTile, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.padding(horizontal = 4.dp))
                                    }
                                }
                            } else Spacer(Modifier.weight(1f))
                        } else {
                            val k = page * pageSize + i
                            if (k < pageItems.size) {
                                val ph = pageItems[k]
                                Box(Modifier.weight(1f).fillMaxHeight().gazeTarget(i, ctl)
                                    .then(if (hot) Modifier.border(if (compact) 4.dp else 6.dp, Orange, RoundedCornerShape(rTile + 6.dp)) else Modifier)
                                    .clip(RoundedCornerShape(rTile)).background(palette[i % palette.size]).clickable { choosePhrase(ph, "touch") }, Alignment.Center) {
                                    FillBar(hot, ctl.progress, Modifier.matchParentSize())
                                    Text(ph.text, fontSize = if (compact) 15.sp else 20.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, maxLines = 3, color = Color.White, modifier = Modifier.padding(6.dp))
                                }
                            } else Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            if (more && pages > 1) {
                Spacer(Modifier.height(gap))
                Box(Modifier.fillMaxWidth().height(if (compact) 40.dp else 48.dp)) {
                    BarBtn("التالي ${page + 1}/$pages", T_NEXT, ctl, Modifier.fillMaxWidth(), compact = compact) { page = (page + 1) % pages }
                }
            }
            Spacer(Modifier.height(gap))
            // One control row at the bottom: four big targets, the emergency one in red.
            Row(Modifier.fillMaxWidth().height(hCtl), horizontalArrangement = Arrangement.spacedBy(gap)) {
                BarBtn(if (more) "الرئيسية" else "المزيد", T_MORE, ctl, Modifier.weight(1f).fillMaxHeight(), compact = compact) { more = !more; page = 0 }
                BarBtn("تصحيح", T_FIX, ctl, Modifier.weight(1f).fillMaxHeight(), outline = true, compact = compact) { fixing = true }
                if (more) {
                    GhostBtn("طلب بديل", T_ALT, ctl, Modifier.weight(1f).fillMaxHeight(), compact = compact) { onAlt() }
                    GhostBtn("القائمة", T_BACK, ctl, Modifier.weight(1f).fillMaxHeight(), compact = compact) { onExit() }
                } else {
                    BarBtn("إعادة النطق", T_REPEAT, ctl, Modifier.weight(1f).fillMaxHeight(), outline = true, compact = compact) { app.speaker.repeat(settings.speechRate, settings.pitch) }
                    Box(Modifier.weight(1.25f).fillMaxHeight().gazeTarget(T_SOS, ctl).clip(RoundedCornerShape(if (compact) 13.dp else 16.dp))
                        .background(Color(0xFFC62828)).clickable { sos() }, Alignment.Center) {
                        FillBar(ctl.hot == T_SOS, ctl.progress, Modifier.matchParentSize())
                        Text("نداء طوارئ", color = Color.White, fontSize = if (compact) 15.sp else 18.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
            // Last request: a text line, not a target.
            Spacer(Modifier.height(if (compact) 6.dp else 8.dp))
            Row(Modifier.fillMaxWidth().height(if (compact) 22.dp else 26.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.clip(RoundedCornerShape(8.dp)).background(DarkRed).padding(horizontal = 8.dp, vertical = 2.dp)) {
                    Text("آخر طلب", color = Color.White, fontSize = if (compact) 9.sp else 10.5.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(8.dp))
                Text(last, fontSize = if (compact) 11.sp else 12.5.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
        }
    }
    alarm?.let { k ->
        Column(Modifier.fillMaxSize().background(Color(0xFFB71C1C)).statusBarsPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(0.2f))
            Text(Alarm.text(k), fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, textAlign = TextAlign.Center)
            if (k == "lost") Text("يتوقف الإنذار تلقائيًا عندما يرى التطبيق الوجه من جديد.", fontSize = 16.sp, color = Color.White, textAlign = TextAlign.Center)
            Box(Modifier.fillMaxWidth().weight(1f)) {
                ConfirmBox(if (k == "reposition") "تم تغيير الوضعية" else "إيقاف الإنذار", T_STOP, ctl, Color(0xFF2E7D32), Modifier.fillMaxSize()) { stopAlarm() }
            }
        }
    }
    pending?.let { p ->
        Column(Modifier.fillMaxSize().background(Color(0xF5F4EFE8)).statusBarsPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(0.3f))
            Text("هل تريد إرسال هذا الطلب؟", fontSize = 20.sp, color = Ink)
            Text(p.text, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, color = Navy, textAlign = TextAlign.Center)
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ConfirmBox("تأكيد", T_OK, ctl, Ok, Modifier.weight(1f)) { commit(p.text, p.text, p.category, "touch"); pending = null }
                ConfirmBox("إلغاء", T_NO, ctl, DarkRed, Modifier.weight(1f)) { pending = null }
            }
        }
    }
    gaze?.let { g ->
        val r = with(density) { 24.dp.toPx() }
        AbsAt(g.x - r, g.y - r) {
            Box(Modifier.size(48.dp)
                .background(Color(0xFF3B3236), CircleShape).border(8.dp, Orange, CircleShape).padding(8.dp).border(3.dp, Color.White, CircleShape))
        }
    }
    if (fixing) QuickFix(app) { fixing = false }
}

@Composable
private fun DropIcon(dim: androidx.compose.ui.unit.Dp = 44.dp) {
    Box(Modifier.size(dim).drawBehind {
        val p = Path().apply {
            moveTo(size.width / 2, size.height * 0.06f)
            cubicTo(size.width * 0.15f, size.height * 0.45f, size.width * 0.15f, size.height * 0.95f, size.width / 2, size.height * 0.95f)
            cubicTo(size.width * 0.85f, size.height * 0.95f, size.width * 0.85f, size.height * 0.45f, size.width / 2, size.height * 0.06f)
            close()
        }
        drawPath(p, Color.White, style = Stroke(width = 4.5f * density))
    })
}

@Composable
private fun FillBar(active: Boolean, p: Float, modifier: Modifier) {
    if (active) Box(modifier) { Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().fillMaxHeight(p).background(Color(0x66FFFFFF))) }
}

@Composable
private fun BarBtn(text: String, id: Int, ctl: GazeController, m: Modifier, outline: Boolean = false, compact: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(if (compact) 12.dp else 14.dp)
    Box(m.fillMaxHeight().gazeTarget(id, ctl).clip(shape)
        .background(if (outline) Color.White else Navy).then(if (outline) Modifier.border(1.dp, Color(0xFFDED5C7), shape) else Modifier)
        .clickable { onClick() }, Alignment.Center) {
        FillBar(ctl.hot == id, ctl.progress, Modifier.matchParentSize())
        Text(text, color = if (outline) Navy else Color.White, fontSize = if (compact) 11.sp else 13.5.sp, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** Quiet secondary action: thin outline, no fill. */
@Composable
private fun GhostBtn(text: String, id: Int, ctl: GazeController, m: Modifier, compact: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(if (compact) 11.dp else 12.dp)
    Box(m.fillMaxHeight().gazeTarget(id, ctl).clip(shape).background(Color(0x00000000))
        .border(1.dp, Color(0xFFC9BFB0), shape).clickable { onClick() }, Alignment.Center) {
        FillBar(ctl.hot == id, ctl.progress, Modifier.matchParentSize())
        Text(text, color = Muted, fontSize = if (compact) 11.sp else 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun ConfirmBox(text: String, id: Int, ctl: GazeController, color: Color, m: Modifier, onClick: () -> Unit) {
    Box(m.fillMaxHeight().gazeTarget(id, ctl).clip(RoundedCornerShape(26.dp)).background(color).clickable { onClick() }, Alignment.Center) {
        FillBar(ctl.hot == id, ctl.progress, Modifier.matchParentSize())
        Text(text, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
    }
}
