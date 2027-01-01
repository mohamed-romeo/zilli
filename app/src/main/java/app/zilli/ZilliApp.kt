package app.zilli

import android.app.Application
import app.zilli.core.*
import app.zilli.data.*
import kotlinx.coroutines.*

class ZilliApp : Application() {
    lateinit var db: ZilliDb
    lateinit var prefs: Prefs
    lateinit var speaker: Speaker
    lateinit var tracker: EyeTracker
    lateinit var gaze: GazeEngine
    lateinit var motion: DeviceMotion
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        db = ZilliDb.build(this)
        prefs = Prefs(this)
        speaker = Speaker(this)
        tracker = EyeTracker(this)
        gaze = GazeEngine(tracker, scope)
        motion = DeviceMotion(this)
        gaze.motion = motion
        scope.launch { if (db.phrases().count() == 0) db.phrases().upsertAll(DefaultPhrases.all()) }
    }
}
