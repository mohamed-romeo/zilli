package app.zilli.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import android.view.SurfaceView
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/** [yawLm]/[pitchLm]: head yaw (deg, rough) and pitch (nose position ratio x100) from landmarks alone. Logged only, to cross-check the transform-matrix angles. */
class TrackFrame(val features: DoubleArray, val timeMs: Long, val ear: Double = 1.0, val blinking: Boolean = false, val yawLm: Double = 0.0, val pitchLm: Double = 0.0)

/** Diagnostics-only copy of the last analyzed frame (small, in memory, never written to disk) with its face landmarks. */
class DebugFrame(val bmp: Bitmap, val pts: List<Pair<Float, Float>>?)

enum class TrackerState { STOPPED, STARTING, RUNNING, ERROR }

/** CameraX front camera + MediaPipe Face Landmarker. All processing is on device; frames are never stored. */
class EyeTracker(private val context: Context) {
    private val exec = Executors.newSingleThreadExecutor()
    private var landmarker: FaceLandmarker? = null
    private var provider: ProcessCameraProvider? = null

    val frame = MutableStateFlow<TrackFrame?>(null)
    val state = MutableStateFlow(TrackerState.STOPPED)
    val error = MutableStateFlow<String?>(null)
    val latencyMs = MutableStateFlow(0L)
    private val lastFaceAt = AtomicLong(0)
    /** Diagnostics. [debugOn] is true only while the diagnostics screen is open. */
    @Volatile var debugOn = false
    val debug = MutableStateFlow<DebugFrame?>(null)
    @Volatile var rotationDeg = 0
    @Volatile var sensorRotDeg = -1
    @Volatile var imgW = 0
    @Volatile var imgH = 0
    @Volatile var rawW = 0
    @Volatile var rawH = 0
    val fps = MutableStateFlow(0.0)
    /** Average brightness (0..255) of a coarse grid over the camera image, refreshed about twice a second. Low values mean the face is poorly lit. */
    val brightness = MutableStateFlow(0)
    private var frameCount = 0
    private var lastT = 0L
    private var earBase = 0.0
    /** Which camera to use: index into [cameras] (front-facing first). Set before [start]. */
    @Volatile var cameraIndex = 0
    val cameraCount = MutableStateFlow(1)
    val cameraLabel = MutableStateFlow("")
    /** External USB (UVC) webcam source; null until the USB camera is chosen. */
    private var uvc: UvcCamera? = null
    /** Human readable USB camera state, shown in the camera bar. */
    val uvcStatus = MutableStateFlow("")
    /** Which source is driving tracking: "phone" or "usb". */
    val source = MutableStateFlow("phone")
    private val uvcBusy = java.util.concurrent.atomic.AtomicBoolean(false)
    val frameFlow: StateFlow<TrackFrame?> get() = frame

    fun faceRecentlyVisible(now: Long = System.currentTimeMillis(), withinMs: Long = 600) =
        state.value == TrackerState.RUNNING && now - lastFaceAt.get() <= withinMs

    private fun buildLandmarker(delegate: Delegate): FaceLandmarker {
        val base = BaseOptions.builder().setModelAssetPath("face_landmarker.task").setDelegate(delegate).build()
        val opts = FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(base).setRunningMode(RunningMode.VIDEO).setNumFaces(1).setOutputFaceBlendshapes(true).setOutputFacialTransformationMatrixes(true).setMinFaceDetectionConfidence(0.5f).setMinFacePresenceConfidence(0.5f).setMinTrackingConfidence(0.5f).build()
        return FaceLandmarker.createFromOptions(context, opts)
    }

    fun start(owner: LifecycleOwner, preview: Preview.SurfaceProvider?) {
        state.value = TrackerState.STARTING; error.value = null
        val fut = ProcessCameraProvider.getInstance(context)
        fut.addListener({
            try {
                if (landmarker == null) {
                    landmarker = try { buildLandmarker(Delegate.GPU) } catch (e: Throwable) { buildLandmarker(Delegate.CPU) }
                }
                val p = fut.get(); provider = p
                val analysis = ImageAnalysis.Builder()
                    .setTargetResolution(android.util.Size(640, 480))
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                analysis.setAnalyzer(exec) { proxy -> analyze(proxy) }
                val useCases = mutableListOf<androidx.camera.core.UseCase>(analysis)
                if (preview != null) useCases += Preview.Builder().build().also { it.setSurfaceProvider(preview) }
                p.unbindAll()
val infos = p.availableCameraInfos
                val ordered = infos.sortedBy { if (it.lensFacing == CameraSelector.LENS_FACING_FRONT) 0 else 1 }
                val idx = if (ordered.isEmpty()) 0 else cameraIndex.coerceIn(0, ordered.size - 1)
                cameraCount.value = ordered.size.coerceAtLeast(1)
                val chosen = ordered.getOrNull(idx)
                val front = chosen?.lensFacing != CameraSelector.LENS_FACING_BACK
                cameraLabel.value = "${idx + 1}/${ordered.size.coerceAtLeast(1)} " + (if (front) "أمامية" else "خلفية")
                val selector = if (chosen == null) CameraSelector.DEFAULT_FRONT_CAMERA
                    else CameraSelector.Builder().addCameraFilter { l -> l.filter { it == chosen } }.build()
                earBase = 0.0
                val cam = p.bindToLifecycle(owner, selector, *useCases.toTypedArray())
                sensorRotDeg = cam.cameraInfo.sensorRotationDegrees
                state.value = TrackerState.RUNNING
            } catch (e: Throwable) {
                Log.e("EyeTracker", "start failed", e)
                error.value = "تعذّر تشغيل الكاميرا: ${e.message}"
                state.value = TrackerState.ERROR
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun analyze(proxy: ImageProxy) {
        try {
            val raw = proxy.toBitmap()
            val rot = proxy.imageInfo.rotationDegrees
            val bmp = if (rot != 0) Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(rot.toFloat()) }, true) else raw
            analyzeBitmap(bmp, rot, raw.width, raw.height)
        } catch (e: Throwable) {
            Log.w("EyeTracker", "frame error", e)
        } finally { proxy.close() }
    }

    /** Runs the landmarker on one upright frame. Shared by the phone camera and the USB webcam. */
    private fun analyzeBitmap(bmp: Bitmap, rot: Int = 0, rawWidth: Int = 0, rawHeight: Int = 0) {
        try {
            val t0 = System.nanoTime()
            rotationDeg = rot; rawW = rawWidth; rawH = rawHeight; imgW = bmp.width; imgH = bmp.height
            if (++frameCount % 10 == 0) {
                var sum = 0L; var cnt = 0
                for (gy in 1..8) for (gx in 1..8) { val c = bmp.getPixel(bmp.width * gx / 9, bmp.height * gy / 9); sum += (299 * ((c shr 16) and 255) + 587 * ((c shr 8) and 255) + 114 * (c and 255)) / 1000; cnt++ }
                brightness.value = (sum / cnt).toInt()
            }
            val nowT = System.currentTimeMillis()
            if (lastT > 0 && nowT > lastT) fps.value = fps.value * 0.8 + (1000.0 / (nowT - lastT)) * 0.2
            lastT = nowT
            val res = landmarker?.detectForVideo(BitmapImageBuilder(bmp).build(), System.currentTimeMillis())
            val lm = res?.faceLandmarks()?.firstOrNull()
            if (lm != null && lm.size > 470) {
                val pts = lm.map { it.x() to it.y() }
                val now = System.currentTimeMillis()
                lastFaceAt.set(now)
                val bs = DoubleArray(8)
                val cats = res.faceBlendshapes().orElse(null)?.firstOrNull()
                if (cats != null) {
                    val names = listOf("eyeLookInLeft", "eyeLookOutLeft", "eyeLookUpLeft", "eyeLookDownLeft", "eyeLookInRight", "eyeLookOutRight", "eyeLookUpRight", "eyeLookDownRight")
                    for (c in cats) { val i = names.indexOf(c.categoryName()); if (i >= 0) bs[i] = c.score().toDouble() }
                }
                val pose = res.facialTransformationMatrixes().orElse(null)?.firstOrNull()
                val e = Blink.ear(pts, bmp.width, bmp.height)
                // Blink = eye much more closed than this user's own open-eye level (looking down narrows the eyes too, so a fixed threshold froze the dot).
                earBase = if (earBase <= 0.0) e else if (e > earBase) earBase + (e - earBase) * 0.2 else earBase * 0.998 + e * 0.002
                val cw = Math.hypot((pts[234].first - pts[454].first).toDouble(), (pts[234].second - pts[454].second).toDouble()).coerceAtLeast(1e-6)
                val ratioX = ((pts[1].first - (pts[234].first + pts[454].first) / 2.0) / cw)
                val yawLm = Math.toDegrees(Math.asin((ratioX / 0.45).coerceIn(-1.0, 1.0)))
                val eyeY = (pts[33].second + pts[263].second) / 2.0
                val pitchLm = ((pts[1].second - eyeY) / (pts[152].second - eyeY).coerceAtLeast(1e-6)) * 100.0
                frame.value = TrackFrame(GazeMath.features(pts, bs, pose, e), now, e, e < Blink.EAR_THRESHOLD, yawLm, pitchLm)
                if (debugOn) debug.value = DebugFrame(Bitmap.createScaledBitmap(bmp, 240, (240f * bmp.height / bmp.width).toInt().coerceAtLeast(1), true), pts)
            } else {
                frame.value = null
                if (debugOn) debug.value = DebugFrame(Bitmap.createScaledBitmap(bmp, 240, (240f * bmp.height / bmp.width).toInt().coerceAtLeast(1), true), null)
            }
            latencyMs.value = (System.nanoTime() - t0) / 1_000_000
        } catch (e: Throwable) {
            Log.w("EyeTracker", "frame error", e)
        }
    }

    /** One frame from the USB webcam (NV21). Frames are dropped, not queued, while the previous one is still being analysed. */
    private fun onUvcFrame(data: ByteArray, w: Int, h: Int) {
        if (!uvcBusy.compareAndSet(false, true)) return
        try {
            exec.execute {
                try {
                    if (state.value != TrackerState.RUNNING) state.value = TrackerState.RUNNING
                    analyzeBitmap(Nv21.toBitmap(data, w, h), 0, w, h)
                } catch (t: Throwable) {
                    Log.w("EyeTracker", "uvc frame error", t)
                } finally { uvcBusy.set(false) }
            }
        } catch (t: Throwable) { uvcBusy.set(false) }
    }

    /** Starts the external USB webcam as the tracking source, previewing on [v]. */
    fun startUvc(ctx: Context, v: SurfaceView) {
        stop()
        error.value = null
        state.value = TrackerState.STARTING
        source.value = "usb"
        earBase = 0.0
        uvcStatus.value = "بندور على كاميرا USB…"
        if (landmarker == null) landmarker = try { buildLandmarker(Delegate.GPU) } catch (e: Throwable) { buildLandmarker(Delegate.CPU) }
        val u = UvcCamera(
            ctx,
            { msg -> uvcStatus.value = msg; DiagLog.note("uvc: $msg") },
            { data, w, h -> onUvcFrame(data, w, h) },
            { msg -> error.value = msg; uvcStatus.value = msg; DiagLog.note("uvc error: $msg") }
        )
        uvc = u
        u.start(v)
    }

    fun stop() {
        provider?.unbindAll()
        runCatching { uvc?.stop() }
        uvc = null
        state.value = TrackerState.STOPPED
        frame.value = null; debug.value = null
    }

    fun release() { stop(); landmarker?.close(); landmarker = null; exec.shutdown() }
}
