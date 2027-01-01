package app.zilli.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zilli.ZilliApp
import app.zilli.core.Cloud
import app.zilli.data.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun HistoryScreen(app: ZilliApp, back: () -> Unit) {
    val all by app.db.requests().all().collectAsState(initial = emptyList())
    val top by app.db.requests().top().collectAsState(initial = emptyList())
    var q by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val fmt = remember { SimpleDateFormat("yyyy/MM/dd HH:mm", Locale("ar", "EG")) }
    Screen("سجل الطلبات", back) {
        Note("السجل محفوظ على هذا الهاتف فقط. لا تُحفظ صور الكاميرا. تنبيهات الطوارئ وفقدان التتبع والتقليب تُرسل لمقدم الرعاية إذا كان الإرسال مفعّلًا في الإعدادات.")
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(vertical = 8.dp), label = { Text("بحث") }, singleLine = true)
        if (top.isNotEmpty()) Text("الأكثر طلبًا: " + top.joinToString("، ") { "${it.text} (${it.n})" }, fontSize = 14.sp)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(all.filter { q.isBlank() || it.text.contains(q) }) { r ->
                Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(10.dp)) {
                    Text(r.text, fontSize = 18.sp)
                    Text(fmt.format(Date(r.createdAt)) + " • " + (if (r.source == "gaze") "بالنظر" else "باللمس"), fontSize = 12.sp)
                } }
            }
        }
        OutlinedButton(onClick = { scope.launch { app.db.requests().clear() } }, Modifier.fillMaxWidth()) { Text("حذف كل السجل") }
    }
}

@Composable
fun SettingsScreen(app: ZilliApp, back: () -> Unit, onCaregiver: () -> Unit) {
    val s by app.prefs.settings.collectAsState()
    val tts by app.speaker.status.collectAsState()
    Screen("الإعدادات", back) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionBar("التتبع")
            ZCard {
                Text("مدة النظر للاختيار: ${s.dwellMs / 1000.0} ثانية", fontSize = 15.sp)
                Slider(s.dwellMs.toFloat(), { app.prefs.update { p -> p.copy(dwellMs = (it / 100).toLong() * 100) } }, valueRange = 500f..8000f)
                Text("فترة السماح عند خروج النظر: ${s.graceMs} م.ث", fontSize = 15.sp)
                Slider(s.graceMs.toFloat(), { app.prefs.update { p -> p.copy(graceMs = (it / 50).toLong() * 50) } }, valueRange = 100f..1000f)
                ToggleRow("وضع الإيماءات (نظر جانبي للتحريك، غمضة طويلة للتأكيد)", s.gestureMode) { v -> app.prefs.update { it.copy(gestureMode = v) } }
            }
            SectionBar("الصوت")
            ZCard {
                Text("سرعة النطق: ${"%.1f".format(s.speechRate)}", fontSize = 15.sp)
                Slider(s.speechRate, { app.prefs.update { p -> p.copy(speechRate = it) } }, valueRange = 0.4f..1.6f)
                Text("درجة الصوت: ${"%.1f".format(s.pitch)}", fontSize = 15.sp)
                Slider(s.pitch, { app.prefs.update { p -> p.copy(pitch = it) } }, valueRange = 0.6f..1.6f)
                Text("حالة الصوت: $tts", fontSize = 13.sp, color = Muted)
                OutlinedButton(onClick = { app.speaker.speak("أنا عطشان", s.speechRate, s.pitch) }, Modifier.fillMaxWidth()) { Text("تجربة الصوت") }
            }
            SectionBar("مقدم الرعاية")
            ZCard {
                ToggleRow("إنذار عالٍ إذا ضاع التتبع 10 ثوان", s.lostAlarm) { v -> app.prefs.update { it.copy(lostAlarm = v) } }
                Text(if (s.repositionMin == 0) "مؤقت تغيير الوضعية: مغلق" else "مؤقت تغيير الوضعية: كل ${s.repositionMin / 60.0} ساعة", fontSize = 15.sp)
                Slider(s.repositionMin.toFloat(), { app.prefs.update { p -> p.copy(repositionMin = (it / 30).toInt() * 30) }; app.prefs.setLastReposition(System.currentTimeMillis()) }, valueRange = 0f..240f, steps = 7)
                Text("الإنذار والمؤقت يعملان والشاشة مفتوحة فقط.", fontSize = 13.sp, color = Muted)
                OutlinedButton(onClick = onCaregiver, Modifier.fillMaxWidth()) { Text("تنبيهات مقدم الرعاية والكود") }
            }
            SectionBar("أخرى")
            ZCard {
                ToggleRow("خطوة تأكيد قبل إرسال الطلب", s.confirmStep) { v -> app.prefs.update { it.copy(confirmStep = v) } }
                ToggleRow("اهتزاز عند الاختيار", s.haptic) { v -> app.prefs.update { it.copy(haptic = v) } }
                ToggleRow("المظهر الداكن", s.darkTheme) { v -> app.prefs.update { it.copy(darkTheme = v) } }
                OutlinedButton(onClick = { app.prefs.clearCalibration(); app.gaze.model = null }, Modifier.fillMaxWidth()) { Text("حذف ملف المعايرة المحفوظ") }
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, v: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 16.sp, modifier = Modifier.weight(1f)); Switch(v, onChange)
    }
}

@Composable
fun PhrasesScreen(app: ZilliApp, back: () -> Unit) {
    val list by app.db.phrases().all().collectAsState(initial = emptyList())
    var text by remember { mutableStateOf("") }
    var cat by remember { mutableStateOf("basic") }
    val scope = rememberCoroutineScope()
    Screen("تعديل العبارات", back) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            DefaultPhrases.categories.forEach { (k, n) -> FilterChip(cat == k, { cat = k }, { Text(n, fontSize = 11.sp) }) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(text, { text = it }, Modifier.weight(1f), label = { Text("عبارة جديدة") }, singleLine = true)
            Spacer(Modifier.width(8.dp))
            Button(onClick = { if (text.isNotBlank()) scope.launch { app.db.phrases().upsert(PhraseEntity(UUID.randomUUID().toString(), cat, text.trim(), list.count { it.category == cat } + 1)); text = "" } }) { Text("إضافة") }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(list.filter { it.category == cat }) { p ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Switch(p.enabled, { v -> scope.launch { app.db.phrases().upsert(p.copy(enabled = v)) } })
                    Spacer(Modifier.width(8.dp))
                    Text(p.text, Modifier.weight(1f), fontSize = 18.sp)
                    TextButton(onClick = { scope.launch { app.db.phrases().delete(p.id) } }) { Text("حذف") }
                }
            }
        }
    }
}

@Composable
fun CaregiverScreen(app: ZilliApp, back: () -> Unit) {
    val s by app.prefs.settings.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val code = remember { app.prefs.patientCode() }
    val sent by Cloud.lastResult.collectAsState()
    Screen("تنبيهات مقدم الرعاية", back) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ZCard {
                Text("كود المريض", fontSize = 14.sp, color = Muted)
                Text(code, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = Navy)
                Spacer(Modifier.height(4.dp))
                Text("اكتب هذا الكود في صفحة المتابعة:", fontSize = 14.sp, color = Muted)
                Text(Cloud.PAGE, fontSize = 14.sp, color = Navy)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    try {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Zilli", code))
                    } catch (e: Throwable) { }
                }, modifier = Modifier.weight(1f)) { Text("نسخ الكود", fontSize = 14.sp) }
                OutlinedButton(onClick = {
                    try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Cloud.PAGE)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Throwable) { }
                }, modifier = Modifier.weight(1f)) { Text("فتح الصفحة", fontSize = 14.sp) }
            }
            ToggleRow("إرسال التنبيهات (يحتاج إنترنت)", s.alertsOn) { v -> app.prefs.update { it.copy(alertsOn = v) } }
            Text(sent?.let { "آخر إرسال: $it" } ?: "لم يُرسل أي تنبيه بعد", fontSize = 14.sp, color = Muted)
            OutlinedButton(onClick = { scope.launch { Cloud.send(app.prefs, "info", "تنبيه تجريبي من الإعدادات") } }, Modifier.fillMaxWidth()) { Text("إرسال تنبيه تجريبي") }
            Note("يُرسل الكود ونوع التنبيه واسم الجهاز فقط. لا صور ولا فيديو ولا بيانات تتبع العين. يعمل والشاشة مفتوحة وعلى إنترنت، وقد يتأخر أو لا يصل.")
        }
    }
}

@Composable
fun MoreScreen(go: (Dest) -> Unit) = Screen("المزيد", { go(Dest.Home) }) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BigButton("طريقة بديلة لطلب المساعدة", color = Navy) { go(Dest.Alt) }
        BigButton("المساعدة والتعليمات", color = Navy) { go(Dest.Help) }
        BigButton("عن التطبيق والتنبيهات", outline = true) { go(Dest.About) }
    }
}

@Composable
fun AboutScreen(back: () -> Unit) = Screen("عن التطبيق", back) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionBar("ما هو ظلّي")
        ZCard { Text("تطبيق مساعد للتواصل: تنظر إلى الزر المطلوب، فيُنطق الطلب بصوت عالٍ.", fontSize = 16.sp) }
        SectionBar("حدود النسخة")
        Note("نموذج أولي للتجربة. لم تُقس دقة تتبع العين على مرضى ولا على مستخدمين حقيقيين، والتطبيق ليس جهازًا طبيًا ولا بديلًا عن الطوارئ أو عن مقدم الرعاية. تنبيهات مقدم الرعاية تعمل فقط عندما تكون الشاشة مفتوحة وعلى إنترنت متاح، وقد تتأخر أو لا تصل.", warn = true)
        SectionBar("الخصوصية")
        ZCard { Text("الكاميرا تعمل على الهاتف فقط: لا تُرسل ولا تُحفظ أي صورة أو فيديو. يُحفظ على الهاتف سجل الطلبات النصي وأرقام المعايرة. تنبيهات مقدم الرعاية تُرسل عبر خدمة سحابية خاصة بظلّي، وتحتوي على الكود ونوع التنبيه واسم الجهاز فقط.", fontSize = 16.sp) }
        SectionBar("الطوارئ")
        ZCard { Text("في الحالات الطارئة اتصل بالإسعاف في مصر: 123.", fontSize = 16.sp) }
    }
}

@Composable
fun HelpScreen(back: () -> Unit) = Screen("المساعدة", back) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionBar("الاستخدام")
        ZCard {
            Text("1. ثبّت الهاتف على حامل ووجهك في منتصف الكاميرا.", fontSize = 16.sp)
            Text("2. اعمل معايرة مرة واحدة لكل مكان.", fontSize = 16.sp)
            Text("3. انظر إلى الزر حتى يمتلئ المؤشر، فيُنطق الطلب.", fontSize = 16.sp)
        }
        SectionBar("لو ضعفت الدقة")
        ZCard {
            Text("• أعد المعايرة، وبإضاءة أمامية أفضل.", fontSize = 16.sp)
            Text("• لا تحرّك الهاتف أو وضع جلستك بعد المعايرة.", fontSize = 16.sp)
            Text("• استخدم «تصحيح» داخل اللوحة عند ظهور تنبيه تحرّك الوجه.", fontSize = 16.sp)
        }
        SectionBar("لو توقفت الكاميرا")
        ZCard {
            Text("• اطلب من أي شخص قريب أن يلمس الشاشة.", fontSize = 16.sp)
            Text("• استخدم «طريقة بديلة لطلب المساعدة» من «المزيد».", fontSize = 16.sp)
        }
    }
}

@Composable
fun AltScreen(back: () -> Unit) = Screen("طريقة بديلة لطلب المساعدة", back) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("إذا توقفت الكاميرا أو لم يعمل تتبع العين:", fontSize = 20.sp)
        Text("• اطلب من أي شخص قريب أن يلمس الشاشة لاختيار الطلب.", fontSize = 18.sp)
        Text("• استخدم صوتًا أو إشارة متفقًا عليها مع مقدم الرعاية.", fontSize = 18.sp)
        Text("• في الحالات الطارئة اتصل بالإسعاف في مصر: 123.", fontSize = 18.sp)
        Note("ظِلّي ليس بديلًا عن خدمات الطوارئ ولا عن رعاية الأشخاص، ولا يضمن وصول أي إشعار.", warn = true)
        
    }
}
