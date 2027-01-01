package app.zilli.core

import android.content.Context
import java.io.File

/** Local-only crash/exception log (no network). Last uncaught crash and last caught errors, shown on the diagnostics screen. */
object CrashLog {
    private var dir: File? = null
    private val recent = ArrayDeque<String>()
    fun install(c: Context) {
        dir = c.filesDir
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { File(c.filesDir, "last_crash.txt").writeText(stamp() + " thread=" + t.name + "\n" + android.util.Log.getStackTraceString(e)) }
            prev?.uncaughtException(t, e)
        }
    }
    private fun stamp() = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())
    /** Record an error that was caught and handled so the app kept running. */
    @Synchronized fun caught(where: String, e: Throwable) {
        recent.addLast(stamp() + " " + where + ": " + e.javaClass.simpleName + " " + (e.message ?: ""))
        while (recent.size > 8) recent.removeFirst()
        android.util.Log.w("Zilli", where, e)
    }
    @Synchronized fun summary(): String {
        val crash = runCatching { File(dir, "last_crash.txt").takeIf { it.exists() }?.readText()?.take(1500) }.getOrNull()
        return (if (crash != null) "آخر انهيار:\n$crash\n\n" else "لا انهيار مسجل.\n") + (if (recent.isEmpty()) "لا أخطاء ملتقطة." else "أخطاء ملتقطة:\n" + recent.joinToString("\n"))
    }
    fun clear() { recent.clear(); runCatching { File(dir, "last_crash.txt").delete() } }
}
