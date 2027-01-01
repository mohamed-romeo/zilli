package app.zilli.data

import android.content.Context
import app.zilli.core.GazeModel
import kotlinx.coroutines.flow.MutableStateFlow

data class Settings(
    val dwellMs: Long = 1000,
    val graceMs: Long = 350,
    val confirmStep: Boolean = false,
    val haptic: Boolean = true,
    val darkTheme: Boolean = false,
    val speechRate: Float = 0.9f,
    val pitch: Float = 1.0f,
    val gridColumns: Int = 2,
    val onboarded: Boolean = false,
    /** 0 = off; else moving average over this many output frames (applied after the tracker, never to calibration). */
    val smoothFrames: Int = 0,
    /** Gesture mode: look strongly left/right to move the highlight, long blink to confirm. */
    val gestureMode: Boolean = false,
    /** Loud local alarm when no face is seen for 10 s while the board is open. */
    val lostAlarm: Boolean = true,
    /** Caregiver repositioning reminder every N minutes (0 = off). */
    val repositionMin: Int = 0,
    /** One Euro filter instead of the Kalman filter on the gaze point. */
    val oneEuro: Boolean = false,
    /** Send caregiver alerts to the Zilli cloud (needs internet; off = nothing leaves the phone). */
    val alertsOn: Boolean = true
)

class Prefs(c: Context) {
    private val sp = c.getSharedPreferences("zilli", Context.MODE_PRIVATE)
    val settings = MutableStateFlow(load())
    private fun load() = Settings(
        sp.getLong("dwell", 1000), sp.getLong("grace", 350), sp.getBoolean("confirm", false),
        sp.getBoolean("haptic", true), sp.getBoolean("dark", false), sp.getFloat("rate", 0.9f),
        sp.getFloat("pitch", 1f), sp.getInt("cols", 2), sp.getBoolean("onboarded", false),
        sp.getInt("smoothN", 0), sp.getBoolean("gesture", false),
        sp.getBoolean("lostAlarm", true), sp.getInt("repoMin", 0), sp.getBoolean("oneEuro", false),
        sp.getBoolean("alertsOn", true)
    )
    fun update(f: (Settings) -> Settings) {
        val s = f(settings.value); settings.value = s
        sp.edit().putLong("dwell", s.dwellMs).putLong("grace", s.graceMs).putBoolean("confirm", s.confirmStep)
            .putBoolean("haptic", s.haptic).putBoolean("dark", s.darkTheme).putFloat("rate", s.speechRate)
            .putFloat("pitch", s.pitch).putInt("cols", s.gridColumns).putBoolean("onboarded", s.onboarded)
            .putInt("smoothN", s.smoothFrames).putBoolean("gesture", s.gestureMode)
            .putBoolean("lostAlarm", s.lostAlarm).putInt("repoMin", s.repositionMin).putBoolean("oneEuro", s.oneEuro)
            .putBoolean("alertsOn", s.alertsOn).apply()
    }
    /** Calibration is a local gaze mapping only (10 numbers + screen size); no images are kept. */
    fun saveCalibration(m: GazeModel, w: Int, h: Int) =
        sp.edit().putString("cal4", m.serialize()).putInt("calW", w).putInt("calH", h).apply()
    fun loadCalibration(w: Int, h: Int): GazeModel? =
        if (sp.getInt("calW", -1) == w && sp.getInt("calH", -1) == h) sp.getString("cal4", null)?.let { GazeModel.parse(it) } else null
    fun saveValidation(medianPct: Double, meanPct: Double, maxPct: Double, n: Int, calMode: String) =
        sp.edit().putFloat("vMed", medianPct.toFloat()).putFloat("vMean", meanPct.toFloat()).putFloat("vMax", maxPct.toFloat())
            .putInt("vN", n).putLong("vAt", System.currentTimeMillis()).putString("vMode", calMode).apply()
    /** Returns "median|mean|max|n|mode" of the last on-device accuracy check, or null. */
    fun lastValidation(): List<String>? = if (sp.contains("vMed"))
        listOf(sp.getFloat("vMed", 0f).toString(), sp.getFloat("vMean", 0f).toString(), sp.getFloat("vMax", 0f).toString(), sp.getInt("vN", 0).toString(), sp.getString("vMode", "") ?: "") else null
    /** "auto" picks the best of legacy / iris+head / full by cross-validation; or force one by name. */
    fun modelMode(): String = sp.getString("modelMode", "auto") ?: "auto"
    fun setModelMode(m: String) = sp.edit().putString("modelMode", m).apply()
    /** Index into the tracker's camera list (front cameras first, then back); 0 = first front camera. */
    fun cameraIndex(): Int = sp.getInt("camIdx", 0)
    fun setCameraIndex(i: Int) = sp.edit().putInt("camIdx", i).apply()
    /** True when the external USB webcam is the tracking camera instead of the phone camera. */
    fun useUvc(): Boolean = sp.getBoolean("useUvc", false)
    fun setUseUvc(v: Boolean) = sp.edit().putBoolean("useUvc", v).apply()
    /** Time (ms) the patient was last repositioned; 0 = not set. */
    fun lastReposition(): Long = sp.getLong("lastRepo", 0L)
    fun setLastReposition(t: Long) = sp.edit().putLong("lastRepo", t).apply()
    fun clearCalibration() = sp.edit().remove("cal4").apply()
    /** Code the caregiver types on the caregiver page. Generated once on this phone and kept here. */
    fun patientCode(): String {
        val saved = sp.getString("patientCode", null)
        if (saved != null && saved.length >= 6) return saved
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val c = "ZILLI-" + (1..6).map { chars.random() }.joinToString("")
        sp.edit().putString("patientCode", c).apply()
        return c
    }
}
