package app.zilli.core

import android.content.Context
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.Locale

class Speaker(context: Context) {
    val status = MutableStateFlow("جاري تجهيز الصوت…")
    val ready = MutableStateFlow(false)
    private var tts: TextToSpeech? = null
    private var last = ""

    init {
        tts = TextToSpeech(context.applicationContext) { code ->
            if (code != TextToSpeech.SUCCESS) { status.value = "محرك الصوت غير متاح على هذا الجهاز"; return@TextToSpeech }
            val t = tts ?: return@TextToSpeech
            val order = listOf(Locale("ar", "EG"), Locale("ar"), Locale("ar", "SA"))
            val chosen = order.firstOrNull {
                val r = t.isLanguageAvailable(it); r == TextToSpeech.LANG_AVAILABLE || r == TextToSpeech.LANG_COUNTRY_AVAILABLE || r == TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE
            }
            if (chosen == null) {
                status.value = "لا توجد بيانات صوت عربي مثبتة. ثبّتها من إعدادات تحويل النص إلى كلام في الهاتف."
            } else {
                t.language = chosen; ready.value = true; status.value = "الصوت جاهز (${chosen.displayName})"
            }
        }
    }
    fun speak(text: String, rate: Float, pitch: Float) {
        last = text
        val t = tts ?: return
        try {
            t.setSpeechRate(rate); t.setPitch(pitch)
            val r = t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "zilli")
            if (r != TextToSpeech.SUCCESS) status.value = "تعذّر النطق: يظهر النص فقط"
        } catch (e: Throwable) { CrashLog.caught("tts.speak", e); status.value = "تعذّر النطق: يظهر النص فقط" }
    }
    fun repeat(rate: Float, pitch: Float) { if (last.isNotEmpty()) speak(last, rate, pitch) }
    fun stop() { runCatching { tts?.stop() } }
    fun shutdown() { runCatching { tts?.shutdown() } }
}
