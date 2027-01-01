package app.zilli.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import app.zilli.ZilliApp
import app.zilli.core.TrackerState
import app.zilli.core.UsbCameras
import kotlinx.coroutines.delay

enum class Dest { Splash, Onboarding, Permission, Home, Calibration, CalTest, Comm, History, Settings, Phrases, Help, Alt, More, About, Caregiver }

@Composable
fun Root(app: ZilliApp) {
    val ctx = LocalContext.current
    val settings by app.prefs.settings.collectAsState()
    var dest by remember { mutableStateOf(Dest.Splash) }
    fun hasCam() = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var camOk by remember { mutableStateOf(hasCam()) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { camOk = it; if (it) dest = Dest.Home }

    LaunchedEffect(Unit) { delay(1200); dest = if (!settings.onboarded) Dest.Onboarding else if (!camOk) Dest.Permission else Dest.Home }

    fun needCalThen(target: Dest) {
        dest = if (!camOk) Dest.Permission else if (app.gaze.model == null && !app.gaze.simulated) Dest.Calibration else target
    }

    when (dest) {
        Dest.Splash -> Box(Modifier.fillMaxSize().background(Cream), Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                BrandHeader("ظلّي", "ZILLI")
                Spacer(Modifier.height(12.dp))
                Text("لأن التواصل حق لكل إنسان", fontSize = 20.sp, color = Navy, fontWeight = FontWeight.Bold)
            }
        }
        Dest.Onboarding -> Screen("مرحبًا بك في ظِلّي", null) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("ظِلّي تطبيق مساعد للتواصل: تنظر إلى الزر المطلوب لمدة 5 ثوانٍ تقريبًا (قابلة للتعديل) فيُنطق الطلب بصوت عالٍ.", fontSize = 18.sp)
                Text("1. تسمح للتطبيق بالكاميرا الأمامية. المعالجة كلها على الهاتف ولا تُحفظ أي صورة أو فيديو.", fontSize = 17.sp)
                Text("2. معايرة من 9 نقاط: تنظر إلى كل نقطة حتى تنتقل.", fontSize = 17.sp)
                Text("3. تنظر إلى الطلب المطلوب، فيظهر مؤشر تقدم ثم يُنطق.", fontSize = 17.sp)
                Note("تنبيه صريح: هذه نسخة أولية. لم تُقَس دقة تتبع العين على مستخدمين حقيقيين ولا على مرضى، والتطبيق ليس جهازًا طبيًا ولا بديلًا عن الطوارئ أو عن مقدم الرعاية. ميزات مقدم الرعاية والتذكيرات والاقتراحات لم تُبنَ بعد.", warn = true)
            }
            BigButton("ابدأ") { app.prefs.update { it.copy(onboarded = true) }; dest = if (camOk) Dest.Home else Dest.Permission }
        }
        Dest.Permission -> Screen("إذن الكاميرا", null) {
            Text("نحتاج الكاميرا الأمامية لتتبع حركة العين فقط. تعمل الكاميرا على الهاتف نفسه، ولا يُرسَل أو يُحفظ أي فيديو أو صورة. يظهر مؤشر أحمر وزر إيقاف كلما كانت الكاميرا تعمل.", fontSize = 18.sp)
            Spacer(Modifier.weight(1f))
            BigButton("السماح بالكاميرا") { launcher.launch(Manifest.permission.CAMERA) }
            Spacer(Modifier.height(8.dp))
            BigButton("المتابعة بدون كاميرا (لمس فقط)", color = MaterialTheme.colorScheme.secondary) { dest = Dest.Home }
        }
        Dest.Home -> Home(app, camOk, onGo = { needCalThen(it) }, go = { dest = it })
        Dest.Calibration -> WithCamera(app, camOk) { CalibrationScreen(app, onDone = { dest = Dest.Home }, onCancel = { dest = Dest.Home }, onTest = { dest = Dest.CalTest }) }
        Dest.CalTest -> WithCamera(app, camOk) { CalTestScreen(app, onDone = { dest = Dest.Home }, onRedo = { dest = Dest.Calibration }) }
        Dest.Comm -> WithCamera(app, camOk, showPreview = false) { CommScreen(app, onExit = { dest = Dest.Home }, onRecal = { dest = Dest.Calibration }, onAlt = { dest = Dest.Alt }) }
        Dest.History -> HistoryScreen(app) { dest = Dest.Home }
        Dest.Settings -> SettingsScreen(app, { dest = Dest.Home }, { dest = Dest.Caregiver })
        Dest.Phrases -> PhrasesScreen(app) { dest = Dest.Home }
        Dest.Help -> HelpScreen { dest = Dest.More }
        Dest.Alt -> AltScreen { dest = Dest.More }
        Dest.More -> MoreScreen { dest = it }
        Dest.About -> AboutScreen { dest = Dest.More }
        Dest.Caregiver -> CaregiverScreen(app) { dest = Dest.Settings }
    }
}

@Composable
fun Home(app: ZilliApp, camOk: Boolean, onGo: (Dest) -> Unit, go: (Dest) -> Unit) =
    HomeView(app.gaze.simulated, camOk, app.prefs.lastValidation(), onGo, go)

/** Home layout without the app object, so it can be rendered off-device for design review. */
@Composable
fun HomeView(sim: Boolean, camOk: Boolean, v: List<String>?, onGo: (Dest) -> Unit, go: (Dest) -> Unit) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopBar("ظلّي", "لوحة اختيار الاحتياج بالنظر")
        Column(Modifier.weight(1f).navigationBarsPadding().padding(14.dp)) {
            HeroCard("ظلّي", "لوحة اختيار الاحتياج بالنظر — من غير ما تلمس", "تجريبي")
            Spacer(Modifier.height(12.dp))
            BigButton("ابدأ", Modifier.heightIn(min = 84.dp)) { if (sim) go(Dest.Comm) else onGo(Dest.Comm) }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) { BigButton("معايرة", color = Navy) { if (camOk) go(Dest.Calibration) else go(Dest.Permission) } }
                Box(Modifier.weight(1f)) { BigButton("السجل", color = Navy) { go(Dest.History) } }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) { BigButton("الإعدادات", outline = true) { go(Dest.Settings) } }
                Box(Modifier.weight(1f)) { BigButton("العبارات", outline = true) { go(Dest.Phrases) } }
                Box(Modifier.weight(1f)) { BigButton("المزيد", outline = true) { go(Dest.More) } }
            }
            Spacer(Modifier.height(10.dp))
            BigButton("تنبيهات الأهل", outline = true) { go(Dest.Caregiver) }
            Spacer(Modifier.weight(1f))
            Text(if (v != null) "دقة آخر فحص: ${"%.1f".format(v[0].toFloat())}% من عرض الشاشة" else "لم يُجرَ فحص دقة بعد",
                fontSize = 13.sp, color = Muted, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            Text("نموذج أولي — ليس جهازًا طبيًا. التفاصيل في «عن التطبيق».",
                fontSize = 12.sp, color = Muted, modifier = Modifier.fillMaxWidth().padding(top = 4.dp), textAlign = TextAlign.Center)
        }
    }
}

/** Starts the phone camera or the external USB webcam for gaze screens, shows a small preview and a red "camera on" indicator with a stop button. */
@Composable
fun WithCamera(app: ZilliApp, camOk: Boolean, showPreview: Boolean = true, content: @Composable BoxScope.() -> Unit) {
    val owner = LocalLifecycleOwner.current
    val ctx = LocalContext.current
    val st by app.tracker.state.collectAsState()
    val err by app.tracker.error.collectAsState()
    val sim = app.gaze.simulated
    var stopped by remember { mutableStateOf(false) }
    var camIdx by remember { mutableIntStateOf(app.prefs.cameraIndex()) }
    var useUsb by remember { mutableStateOf(app.prefs.useUvc()) }
    var usbCount by remember { mutableIntStateOf(UsbCameras.count(ctx)) }
    val camCount by app.tracker.cameraCount.collectAsState()
    val camLabel by app.tracker.cameraLabel.collectAsState()
    val uvcStatus by app.tracker.uvcStatus.collectAsState()
    DisposableEffect(camOk, stopped, camIdx, useUsb) { onDispose { app.tracker.stop() } }
    DisposableEffect(Unit) { app.motion.start(); onDispose { app.motion.stop() } }
    LaunchedEffect(Unit) { while (true) { usbCount = UsbCameras.count(ctx); delay(2000) } }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
        .androidx_onSize { w, h -> app.gaze.width = w; app.gaze.height = h; if (app.gaze.model == null && !app.gaze.simulated) app.prefs.loadCalibration(w.toInt(), h.toInt())?.let { app.gaze.model = it } }
        .pointerInput(sim) { if (sim) awaitPointerEventScope { while (true) { val e = awaitPointerEvent(); app.gaze.simulate(e.changes.firstOrNull()?.position) } } }) {
        content()
        if (camOk && !sim) {
            if (!stopped) {
                if (useUsb) {
                    AndroidView(factory = { c ->
                        SurfaceView(c).also { sv ->
                            sv.holder.addCallback(object : SurfaceHolder.Callback {
                                override fun surfaceCreated(h: SurfaceHolder) { app.tracker.startUvc(c, sv) }
                                override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) {}
                                override fun surfaceDestroyed(h: SurfaceHolder) { app.tracker.stop() }
                            })
                        }
                    }, modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(6.dp).size(if (showPreview) 56.dp else 40.dp, if (showPreview) 74.dp else 30.dp))
                } else key(camIdx) {
                    AndroidView(factory = { c ->
                        PreviewView(c).also { pv ->
                            pv.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            app.tracker.cameraIndex = camIdx
                            app.tracker.start(owner, pv.surfaceProvider)
                        }
                    }, modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(6.dp).size(if (showPreview) 56.dp else 1.dp, if (showPreview) 74.dp else 1.dp))
                }
            }
            Row(Modifier.align(Alignment.TopStart).statusBarsPadding().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).background(if (st == TrackerState.RUNNING && !stopped) androidx.compose.ui.graphics.Color.Red else androidx.compose.ui.graphics.Color.Gray, androidx.compose.foundation.shape.CircleShape))
                Spacer(Modifier.width(4.dp))
                Text(if (stopped) "الكاميرا متوقفة" else if (useUsb) "كاميرا USB" else "الكاميرا تعمل", fontSize = 12.sp)
                Spacer(Modifier.width(4.dp))
                if (!stopped && (usbCount > 0 || useUsb)) TextButton(onClick = {
                    // A different camera sees the face differently, so the old calibration no longer applies.
                    useUsb = !useUsb; app.prefs.setUseUvc(useUsb); app.prefs.clearCalibration(); app.gaze.model = null
                }) { Text(if (useUsb) "كاميرا الموبايل" else "كاميرا USB", fontSize = 12.sp) }
                if (camCount > 1 && !stopped && !useUsb) TextButton(onClick = {
                    val n = (camIdx + 1) % camCount; app.prefs.setCameraIndex(n); app.prefs.clearCalibration(); app.gaze.model = null; camIdx = n
                }) { Text("كاميرا $camLabel", fontSize = 12.sp) }
                TextButton(onClick = { if (stopped) { stopped = false } else { app.tracker.stop(); stopped = true } }) { Text(if (stopped) "تشغيل" else "إيقاف", fontSize = 12.sp) }
            }
            if (useUsb && uvcStatus.isNotEmpty()) Text(uvcStatus, fontSize = 11.sp, color = Muted, modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 6.dp), textAlign = TextAlign.Center)
            err?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.align(Alignment.TopCenter).padding(top = 40.dp), fontSize = 13.sp, textAlign = TextAlign.Center) }
        }
    }
}

fun Modifier.androidx_onSize(f: (Float, Float) -> Unit): Modifier =
    this.then(Modifier.onSizeChanged { f(it.width.toFloat(), it.height.toFloat()) })
