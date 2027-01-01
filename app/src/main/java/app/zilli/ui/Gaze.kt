package app.zilli.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import app.zilli.core.DiagLog
import app.zilli.core.DwellSelector
import app.zilli.core.TargetHysteresis
import app.zilli.core.GazeEngine
import kotlinx.coroutines.delay

/** Two gaze loops running at once fired the same selection twice 12 ms apart in a 0.2.2 log; any second selection within 800 ms is dropped. */
@Volatile private var lastSelectionAt = 0L

/** Registry of on-screen gaze targets plus the dwell loop. */
class GazeController(val engine: GazeEngine, val dwell: DwellSelector) {
    val rects = mutableStateMapOf<Int, Rect>()
    val hyst = TargetHysteresis()
    var hot by mutableIntStateOf(-1)
    var progress by mutableFloatStateOf(0f)
    var reliable by mutableStateOf(true)
    var modal by mutableStateOf(false)
    /** Gesture mode: strong left/right gaze moves the highlight, a long blink confirms. */
    var gesture by mutableStateOf(false)
    var gCursor = -1
    var gSide = 0; var gSideSince = 0L; var gLockedUntil = 0L; var gBlinkDone = false
}

fun Modifier.gazeTarget(id: Int, c: GazeController): Modifier = composed {
    DisposableEffect(id) { onDispose { c.rects.remove(id) } }
    Modifier.onGloballyPositioned { c.rects[id] = it.boundsInRoot() }
}

object HitTest {
    fun dist(r: Rect, p: androidx.compose.ui.geometry.Offset): Float {
        val dx = maxOf(r.left - p.x, 0f, p.x - r.right); val dy = maxOf(r.top - p.y, 0f, p.y - r.bottom)
        return kotlin.math.hypot(dx, dy)
    }
    /** Target under gaze [g]; keeps [current] while gaze is within a slightly larger area; else snaps to the nearest within [snap] px; else -1. */
    fun pick(rects: Map<Int, Rect>, g: androidx.compose.ui.geometry.Offset, current: Int, snap: Float): Int {
        var hit = rects.entries.firstOrNull { it.value.contains(g) }?.key ?: -1
        if (current >= 0 && hit < 0) rects[current]?.let { if (it.inflate(snap * 1.5f).contains(g)) hit = current }
        if (hit < 0) hit = rects.map { it.key to dist(it.value, g) }.filter { it.second <= snap }.minByOrNull { it.second }?.first ?: -1
        return hit
    }
}

@Composable
fun GazeEffect(c: GazeController, enabled: Boolean, onSelect: (Int) -> Unit) {
    val cb by rememberUpdatedState(onSelect)
    LaunchedEffect(enabled) {
        c.dwell.reset()
        var tilesLogged = false; val startedAt = System.currentTimeMillis()
        while (enabled) {
            delay(33)
            val now = System.currentTimeMillis()
            if (!tilesLogged && now - startedAt > 800) { tilesLogged = true; c.rects.forEach { (id, r) -> DiagLog.tile(id, r.left, r.top, r.right, r.bottom) } }
            val g = c.engine.gaze.value
            val rel = c.engine.reliable(now)
            c.reliable = rel
            var hit = -1
            if (g != null) {
                val cand = c.rects.filter { !c.modal || it.key >= 3000 }
                hit = HitTest.pick(cand, g, c.dwell.current, if (c.engine.snapPx > 0f) c.engine.snapPx else 0.04f * minOf(c.engine.width, c.engine.height))
            }
            if (c.gesture) {
                val sel = gestureStep(c, rel, now)
                if (sel >= 0) cb(sel)
            } else {
                val sel = c.dwell.update(c.hyst.filter(hit, c.dwell.current, now), rel, now)
                if (g != null) DiagLog.hit(now, hit, c.dwell.current, c.dwell.progress, g.x, g.y, rel)
                if (sel >= 0 && now - lastSelectionAt < 800) { DiagLog.note("duplicate selection ignored tile=$sel"); c.dwell.reset(); continue }
                if (sel >= 0) lastSelectionAt = now
                if (sel >= 0) { c.rects[sel]?.let { r -> DiagLog.selected(now, sel, r.center.x, r.center.y, g?.x ?: -1f, g?.y ?: -1f) } }
                c.hot = c.dwell.current
                c.progress = c.dwell.progress
                if (sel >= 0) cb(sel)
            }
        }
        c.hot = -1; c.progress = 0f
    }
}

private const val GESTURE_SIDE_MS = 500L
private const val GESTURE_BLINK_MS = 800L
private const val GESTURE_COOLDOWN_MS = 1500L

/** Gesture mode step: returns a selected target id or -1. Does not touch the calibration or tracking path. */
private fun gestureStep(c: GazeController, rel: Boolean, now: Long): Int {
    val e = c.engine
    val ids = c.rects.filter { !c.modal || it.key >= 3000 }.entries
        .sortedWith(compareBy({ Math.round(it.value.center.y / 40f) }, { it.value.center.x })).map { it.key }
    if (ids.isEmpty() || !rel) { c.hot = -1; c.progress = 0f; return -1 }
    if (c.gCursor !in ids) c.gCursor = ids.first()
    c.hot = c.gCursor
    if (now < c.gLockedUntil) { c.progress = 0f; return -1 }
    val held = e.blinkHeldMs(now)
    c.progress = (held.toFloat() / GESTURE_BLINK_MS).coerceIn(0f, 1f)
    if (held >= GESTURE_BLINK_MS) {
        c.gLockedUntil = now + GESTURE_COOLDOWN_MS; c.progress = 0f
        return c.gCursor
    }
    if (held > 0) { c.gSide = 0; return -1 }
    val g = e.gaze.value ?: return -1
    val side = when { g.x < 0.25f * e.width -> -1; g.x > 0.75f * e.width -> 1; else -> 0 }
    if (side == 0 || side != c.gSide) { c.gSide = side; c.gSideSince = now; return -1 }
    if (now - c.gSideSince >= GESTURE_SIDE_MS) {
        val i = ids.indexOf(c.gCursor)
        c.gCursor = ids[(i + side + ids.size) % ids.size]
        c.gSideSince = now; c.gLockedUntil = now + 700
    }
    return -1
}

/** Places [content] with its top-left corner at (x, y) screen pixels of the parent, regardless of RTL layout direction. */
@Composable
fun AbsAt(x: Float, y: Float, content: @Composable BoxScope.() -> Unit) {
    // The wrapper must be LTR too: a child of an RTL parent is placed at the right edge first, and the offset then pushes it off screen.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.align(androidx.compose.ui.Alignment.TopStart).offset { IntOffset(Math.round(x), Math.round(y)) }, content = content)
        }
    }
}
