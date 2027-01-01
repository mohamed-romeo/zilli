package app.zilli.core

import android.os.Build
import app.zilli.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Caregiver alerts through Zilli's own Supabase project (separate project and tables, nothing shared
 * with any other app). The phone only inserts rows; the caregiver page reads them through a
 * restricted database function with the patient code.
 *
 * Everything here is best effort: with no internet, or if the server refuses, the local alarm still
 * works and the failure is only shown in Settings. No photos, video or gaze data is ever sent.
 */
object Cloud {
    const val PAGE = "https://zilli-caregiver.pages.dev"
    private const val BASE = "https://khkahbsvwysilqhyrdlg.supabase.co"
    /** Publishable key: safe in a client because every table is behind row-level security. */
    private const val KEY = "sb_publishable_rS2ynb9MW_BrKfVeaeqHHA_2GS9ncIy"

    /** Short status for the settings screen ("تم الإرسال" / "تعذر الإرسال"). */
    val lastResult = MutableStateFlow<String?>(null)
    val lastAt = MutableStateFlow(0L)

    private fun deviceLabel(): String {
        val m = (Build.MANUFACTURER ?: "").trim()
        val d = (Build.MODEL ?: "").trim()
        val s = if (m.isBlank()) d else if (d.startsWith(m, true)) d else "$m $d"
        return s.take(40)
    }

    suspend fun send(prefs: Prefs, kind: String, message: String): Boolean = withContext(Dispatchers.IO) {
        val s = prefs.settings.value
        if (!s.alertsOn) return@withContext false
        val code = prefs.patientCode()
        try {
            val c = URL("$BASE/rest/v1/alerts").openConnection() as HttpURLConnection
            c.requestMethod = "POST"
            c.connectTimeout = 8000
            c.readTimeout = 8000
            c.doOutput = true
            c.setRequestProperty("apikey", KEY)
            c.setRequestProperty("Authorization", "Bearer $KEY")
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Prefer", "return=minimal")
            val body = JSONObject()
                .put("patient_code", code)
                .put("kind", kind)
                .put("message", message.take(400))
                .put("device", deviceLabel())
                .toString()
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val http = c.responseCode
            try { c.inputStream?.close() } catch (_: Throwable) {}
            c.disconnect()
            val ok = http in 200..299
            lastResult.value = if (ok) "تم إرسال التنبيه" else "لم يُرسل (خطأ " + http + ")"
            lastAt.value = System.currentTimeMillis()
            ok
        } catch (e: Throwable) {
            CrashLog.caught("cloud.send", e)
            lastResult.value = "لم يُرسل — تحقق من الإنترنت"
            lastAt.value = System.currentTimeMillis()
            false
        }
    }
}
