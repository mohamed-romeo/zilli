package app.zilli.core

import android.media.AudioManager
import android.media.ToneGenerator
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

/** Local loud alarm (alarm audio stream beeps + spoken Arabic text), used for emergency calls, lost tracking and the repositioning timer. */
object Alarm {
    /** "sos", "lost", "reposition" or null when quiet. */
    val kind = MutableStateFlow<String?>(null)
    private var job: Job? = null
    private var tone: ToneGenerator? = null

    fun text(k: String) = when (k) {
        "sos" -> "طوارئ! المريض يحتاج مساعدة فورًا"
        "lost" -> "تنبيه: توقف تتبع العين، قد يحتاج المريض مساعدة"
        else -> "حان وقت تغيير وضعية المريض"
    }

    fun start(k: String, scope: CoroutineScope, speaker: Speaker, rate: Float, pitch: Float) {
        if (kind.value != null) return
        kind.value = k
        tone = try { ToneGenerator(AudioManager.STREAM_ALARM, 100) } catch (e: Throwable) { CrashLog.caught("tone", e); null }
        job = scope.launch {
            var i = 0
            val t0 = System.currentTimeMillis()
            while (isActive && System.currentTimeMillis() - t0 < 180_000) {
                try { tone?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 600) } catch (e: Throwable) { CrashLog.caught("tone.start", e) }
                if (i % 5 == 0) speaker.speak(text(k), rate, pitch)
                i++
                delay(1500)
            }
            stop(speaker)
        }
    }

    fun stop(speaker: Speaker? = null) {
        job?.cancel(); job = null
        try { tone?.stopTone(); tone?.release() } catch (_: Throwable) {}
        tone = null
        speaker?.stop()
        kind.value = null
    }
}
