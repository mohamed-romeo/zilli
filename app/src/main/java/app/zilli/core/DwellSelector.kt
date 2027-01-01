package app.zilli.core

/**
 * Dwell logic: gaze must stay on one target for [dwellMs]. Leaving the target for less than [graceMs]
 * does not reset progress. After a selection there is a [cooldownMs] lockout (duplicate prevention).
 * Pure Kotlin so it is unit-testable.
 */
class DwellSelector(var dwellMs: Long = 5000, var graceMs: Long = 350, var cooldownMs: Long = 2500) {
    var current: Int = -1; private set
    var progress: Float = 0f; private set
    private var startedAt = 0L
    private var lastInside = 0L
    private var lockedUntil = 0L

    fun reset() { current = -1; progress = 0f }

    /** @param hit target id under the gaze or -1; @param reliable false when tracking is unreliable. Returns selected id or -1. */
    fun update(hit: Int, reliable: Boolean, now: Long): Int {
        if (!reliable) { reset(); return -1 }
        if (now < lockedUntil) { reset(); return -1 }
        if (hit >= 0) {
            lastInside = now
            if (hit != current) { current = hit; startedAt = now; progress = 0f }
            progress = ((now - startedAt).toFloat() / dwellMs).coerceIn(0f, 1f)
            if (progress >= 1f) {
                val sel = current
                lockedUntil = now + cooldownMs
                reset()
                return sel
            }
        } else if (current >= 0 && now - lastInside > graceMs) {
            reset()
        }
        return -1
    }
}

/**
 * Target hysteresis: once a target is being dwelled on, a different target takes over only if the gaze has been on it
 * for [switchMs] in a row. A one-frame jump across a tile border (noise) no longer restarts the dwell timer.
 * Pure Kotlin so it is unit-testable.
 */
class TargetHysteresis(var switchMs: Long = 250) {
    private var pending = -1
    private var pendingSince = 0L
    fun reset() { pending = -1 }
    /** [raw] = target under the gaze now (or -1), [current] = target currently being dwelled on (or -1). Returns the target to feed the dwell selector. */
    fun filter(raw: Int, current: Int, now: Long): Int {
        if (current < 0 || raw == current) { pending = -1; return raw }
        if (raw < 0) { pending = -1; return raw }          // left the current target: the dwell's own grace time handles it
        if (raw != pending) { pending = raw; pendingSince = now }
        return if (now - pendingSince >= switchMs) { pending = -1; raw } else current
    }
}
