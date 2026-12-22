package com.mawlida.admin

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val api = Api(applicationContext)
        val themePrefs = ThemePrefs(applicationContext)
        setContent {
            var mode by remember { mutableStateOf(themePrefs.get()) }
            AdminTheme(mode) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Root(api, mode) { m -> themePrefs.set(m); mode = m }
                    }
                }
            }
        }
    }
}

@Composable
fun Root(api: Api, mode: ThemeMode, onMode: (ThemeMode) -> Unit) {
    var state by remember { mutableStateOf(0) } // 0 loading, 1 login, 2 main
    LaunchedEffect(Unit) {
        state = try { if (api.restore()) 2 else 1 } catch (e: Exception) { 1 }
    }
    when (state) {
        0 -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        1 -> LoginScreen(api) { state = 2 }
        else -> MainScreen(api, mode, onMode) { api.logout(); state = 1 }
    }
}

@Composable
fun Header(title: String) {
    Column(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(BlueDeep, Blue)),
                RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp))
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("إدارة مولدة بلس", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(title, color = Gold, fontSize = 14.sp)
    }
}

@Composable
fun LoginScreen(api: Api, onDone: () -> Unit) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Header("تسجيل الدخول")
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(email, { email = it.trim() }, Modifier.fillMaxWidth(),
                label = { Text("البريد الإلكتروني") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
            OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(),
                label = { Text("كلمة المرور") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            Button({
                busy = true; error = ""
                scope.launch {
                    try { api.login(email, password); onDone() }
                    catch (e: ApiException) { error = e.message ?: "حدث خطأ" }
                    busy = false
                }
            }, Modifier.fillMaxWidth().height(52.dp), enabled = !busy && email.contains("@") && password.isNotEmpty(),
                shape = RoundedCornerShape(14.dp)) {
                if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary) else Text("دخول", fontSize = 16.sp)
            }
        }
    }
}

@Composable
fun MainScreen(api: Api, mode: ThemeMode, onMode: (ThemeMode) -> Unit, onLogout: () -> Unit) {
    var tab by remember { mutableStateOf(0) }
    var owners by remember { mutableStateOf<List<Owner>>(emptyList()) }
    var loadError by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun reload() {
        scope.launch {
            try { owners = api.owners(); loadError = "" }
            catch (e: ApiException) { loadError = e.message ?: "حدث خطأ" }
        }
    }
    LaunchedEffect(Unit) { reload() }

    val titles = listOf("الحسابات", "إشعار", "الإعدادات", "حسابي")
    Column(Modifier.fillMaxSize()) {
        Header(titles[tab])
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            titles.forEachIndexed { i, t ->
                if (i == tab) Button({ tab = i }, Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp)) { Text(t, fontSize = 13.sp) }
                else OutlinedButton({ tab = i }, Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp)) { Text(t, fontSize = 13.sp) }
            }
        }
        Box(Modifier.weight(1f)) {
            when (tab) {
                0 -> OwnersTab(api, owners, loadError, scope, ::reload)
                1 -> SendTab(api, owners, scope)
                2 -> SettingsTab(api, scope)
                else -> AccountTab(api, mode, onMode, scope, onLogout)
            }
        }
    }
}

private val dateFmt = SimpleDateFormat("yyyy/MM/dd", Locale.US)
fun fmtDate(ms: Long) = if (ms <= 0) "-" else dateFmt.format(Date(ms))

@Composable
fun OwnersTab(api: Api, owners: List<Owner>, error: String, scope: CoroutineScope, reload: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf<Owner?>(null) }
    var showTrash by remember { mutableStateOf(false) }
    val trashCount = owners.count { it.trashed }
    val shown = owners.filter { it.trashed == showTrash }.filter {
        query.isBlank() || it.generatorName.contains(query, true) || it.ownerName.contains(query, true) ||
            it.phone.contains(query) || it.email.contains(query, true)
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("بحث بالاسم أو المولدة أو الهاتف أو البريد") })
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!showTrash) Button({ }, Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) { Text("الحسابات (${owners.size - trashCount})", fontSize = 13.sp) }
            else OutlinedButton({ showTrash = false }, Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) { Text("الحسابات (${owners.size - trashCount})", fontSize = 13.sp) }
            if (showTrash) Button({ }, Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) { Text("🗑 سلة المحذوفات ($trashCount)", fontSize = 13.sp) }
            else OutlinedButton({ showTrash = true }, Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) { Text("🗑 سلة المحذوفات ($trashCount)", fontSize = 13.sp) }
        }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        shown.forEach { o ->
            Card(Modifier.fillMaxWidth().clickable { picked = o }, shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(14.dp)) {
                    Text(o.generatorName.ifBlank { "بدون اسم" }, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("${o.ownerName} · ${o.phone}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (o.email.isNotBlank()) Text(o.email, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    Text("${o.governorate} ${o.area}".trim(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                    val status = when {
                        o.trashed -> "في السلة · يُحذف نهائياً بعد ${o.trashDaysLeft()} يوم"
                        !o.hasLicense -> "بلا اشتراك"
                        !o.active -> "موقوف"
                        o.expiresAt <= System.currentTimeMillis() -> "منتهي"
                        else -> "فعّال · متبقي ${o.daysLeft()} يوم"
                    }
                    Text("${planName(o.plan)} · $status", color = MaterialTheme.colorScheme.secondary,
                        fontWeight = FontWeight.Bold)
                }
            }
        }
    }
    picked?.let { o -> OwnerDialog(api, o, scope, { picked = null }, reload) }
}

fun planName(p: String) = when (p) {
    "trial" -> "تجربة"
    "monthly" -> "شهري"
    "yearly" -> "سنوي"
    "" -> "-"
    else -> p
}

@Composable
fun OwnerDialog(api: Api, o: Owner, scope: CoroutineScope, onClose: () -> Unit, reload: () -> Unit) {
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var pwd by remember { mutableStateOf(false) }
    var askTrash by remember { mutableStateOf(false) }
    var askPurge by remember { mutableStateOf(false) }

    fun run(block: suspend () -> Unit) {
        busy = true; error = ""
        scope.launch {
            try { block(); reload(); onClose() }
            catch (e: ApiException) { error = e.message ?: "حدث خطأ"; busy = false }
        }
    }

    fun apply(plan: String, starts: Long, expires: Long, active: Boolean) {
        busy = true; error = ""
        scope.launch {
            try { api.saveLicense(o.id, plan, starts, expires, active); reload(); onClose() }
            catch (e: ApiException) { error = e.message ?: "حدث خطأ"; busy = false }
        }
    }
    val now = System.currentTimeMillis()
    val base = if (o.expiresAt > now) o.expiresAt else now
    val day = 86_400_000L

    if (pwd) SetOwnerPasswordDialog(api, o, scope) { pwd = false }
    if (askTrash) TrashDialog(api, o, onCancel = { askTrash = false }) { days -> askTrash = false; run { api.trashOwner(o.id, days) } }
    if (askPurge) AlertDialog(
        onDismissRequest = { askPurge = false },
        title = { Text("حذف نهائي") },
        text = { Text("سيُحذف حساب «${o.generatorName.ifBlank { o.ownerName }}» وكل بياناته فوراً ولا يمكن استرجاعه. هل أنت متأكد؟") },
        confirmButton = { TextButton({ askPurge = false; run { api.purgeOwner(o.id) } }) { Text("نعم، احذف نهائياً", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ askPurge = false }) { Text("إلغاء") } }
    )
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text(o.generatorName.ifBlank { o.ownerName }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${o.ownerName} · ${o.phone}")
                if (o.email.isNotBlank()) {
                    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(o.email, Modifier.weight(1f), fontSize = 14.sp)
                        TextButton({ clip.setText(androidx.compose.ui.text.AnnotatedString(o.email)) }) { Text("نسخ", fontSize = 12.sp) }
                    }
                }
                if (o.trashed) {
                    Text("🗑 الحساب في سلة المحذوفات منذ ${fmtDate(o.deletedAt)} ويُحذف نهائياً في ${fmtDate(o.purgeAt)} (بعد ${o.trashDaysLeft()} يوم). لا يستطيع صاحبه الدخول حالياً.",
                        color = MaterialTheme.colorScheme.error)
                    Button({ run { api.restoreOwner(o.id) } }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("استرجاع الحساب") }
                    OutlinedButton({ askPurge = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text("حذف نهائي الآن", color = MaterialTheme.colorScheme.error)
                    }
                    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                    return@Column
                }
                Text("النوع: ${planName(o.plan)}")
                Text("البداية: ${fmtDate(o.startsAt)}  ·  النهاية: ${fmtDate(o.expiresAt)}")
                Text("الحالة: " + if (o.active) "مفعّل" else "موقوف")
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                Text("تمديد الاشتراك", fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton({ apply("monthly", if (o.startsAt > 0) minOf(o.startsAt, now) else now, base + 30 * day, true) },
                        enabled = !busy, modifier = Modifier.weight(1f)) { Text("+30 يوم", fontSize = 12.sp) }
                    OutlinedButton({ apply("monthly", if (o.startsAt > 0) minOf(o.startsAt, now) else now, base + 90 * day, true) },
                        enabled = !busy, modifier = Modifier.weight(1f)) { Text("+90 يوم", fontSize = 12.sp) }
                    OutlinedButton({ apply("yearly", if (o.startsAt > 0) minOf(o.startsAt, now) else now, base + 365 * day, true) },
                        enabled = !busy, modifier = Modifier.weight(1f)) { Text("+سنة", fontSize = 12.sp) }
                }
                OutlinedButton({ pwd = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("تعيين كلمة مرور جديدة") }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton({ apply(o.plan.ifBlank { "trial" }, o.startsAt.takeIf { it > 0 } ?: now,
                        if (o.expiresAt > 0) o.expiresAt else now + 15 * day, !o.active) },
                        enabled = !busy && o.hasLicense, modifier = Modifier.weight(1f)) {
                        Text(if (o.active) "إيقاف الحساب" else "تفعيل الحساب", fontSize = 12.sp)
                    }
                    OutlinedButton({ apply(o.plan.ifBlank { "trial" }, o.startsAt.takeIf { it > 0 } ?: now, now, o.active) },
                        enabled = !busy && o.hasLicense, modifier = Modifier.weight(1f)) {
                        Text("إنهاء الآن", fontSize = 12.sp)
                    }
                }
                OutlinedButton({ askTrash = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("🗑 حذف الحساب", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { TextButton(enabled = !busy, onClick = onClose) { Text("إغلاق") } }
    )
}

@Composable
fun TrashDialog(api: Api, o: Owner, onCancel: () -> Unit, onConfirm: (Int) -> Unit) {
    var days by remember { mutableStateOf("3") }
    LaunchedEffect(Unit) {
        try { (api.config()["trash_days"] as? Number)?.toInt()?.let { days = it.toString() } } catch (e: Exception) { }
    }
    val n = days.toIntOrNull()
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("حذف الحساب") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("سيُنقل «${o.generatorName.ifBlank { o.ownerName }}» إلى سلة المحذوفات ويُمنع صاحبه ومحاسبوه من الدخول فوراً. تبقى بياناته محفوظة طوال المدة التالية ويمكنك استرجاعه، ثم يُحذف نهائياً تلقائياً.")
                OutlinedTextField(days, { days = it.filter { c -> c.isDigit() }.take(3) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("مدة البقاء في السلة (أيام)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                if (n == null || n !in 1..365) Text("المدة يجب أن تكون بين 1 و 365", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(enabled = n != null && n in 1..365, onClick = { onConfirm(n!!) }) { Text("نقل إلى السلة", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onCancel) { Text("إلغاء") } }
    )
}

@Composable
fun SendTab(api: Api, owners: List<Owner>, scope: CoroutineScope) {
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var link by remember { mutableStateOf("") }
    var target by remember { mutableStateOf<Owner?>(null) }
    var menu by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box {
            OutlinedButton({ menu = true }, Modifier.fillMaxWidth()) {
                Text("المستلم: " + (target?.generatorName?.ifBlank { target?.ownerName } ?: "كل الحسابات"))
            }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text("كل الحسابات") }, onClick = { target = null; menu = false })
                owners.forEach { o ->
                    DropdownMenuItem(text = { Text(o.generatorName.ifBlank { o.ownerName }) },
                        onClick = { target = o; menu = false })
                }
            }
        }
        OutlinedTextField(title, { title = it.take(120) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("العنوان") })
        OutlinedTextField(body, { body = it.take(1000) }, Modifier.fillMaxWidth().height(140.dp),
            label = { Text("نص الإشعار") })
        OutlinedTextField(link, { link = it.trim() }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("رابط اختياري (يبدأ بـ https)") })
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        if (result.isNotEmpty()) Text(result, color = MaterialTheme.colorScheme.primary)
        Button({
            busy = true; error = ""; result = ""
            scope.launch {
                try {
                    val r = api.send(title.trim(), body.trim(), link, target?.id)
                    result = when (r.push) {
                        "sent" -> "تم الحفظ والإرسال إلى ${r.sent} جهاز" + if (r.failed > 0) " (فشل ${r.failed})" else ""
                        "not_configured" -> "تم الحفظ وسيظهر داخل التطبيق. الإرسال للهاتف غير مفعّل بعد."
                        else -> "تم الحفظ وسيظهر داخل التطبيق. تعذر الإرسال للهاتف: ${r.push}"
                    }
                    title = ""; body = ""; link = ""
                } catch (e: ApiException) { error = e.message ?: "حدث خطأ" }
                busy = false
            }
        }, Modifier.fillMaxWidth().height(52.dp), enabled = !busy && title.isNotBlank() && body.isNotBlank(),
            shape = RoundedCornerShape(14.dp)) { Text("إرسال") }
    }
}

@Composable
fun SettingsTab(api: Api, scope: CoroutineScope) {
    val keys = listOf(
        "contact_whatsapp" to "رقم واتساب للتواصل (أرقام فقط، مثال 9647701234567)",
        "link_whatsapp" to "رابط واتساب (اختياري)",
        "link_telegram" to "رابط قناة تليجرام",
        "link_support" to "رابط الدعم الفني",
        "link_website" to "رابط الموقع",
        "notice" to "إشعار عام يظهر في الرئيسية"
    )
    val values = remember { mutableStateOf(mapOf<String, String>()) }
    var trial by remember { mutableStateOf("15") }
    var trashDays by remember { mutableStateOf("3") }
    var maintenance by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        try {
            val c = api.config()
            values.value = keys.associate { (k, _) -> k to ((c[k] as? String) ?: "") }
            trial = ((c["trial_days"] as? Number)?.toInt() ?: 15).toString()
            trashDays = ((c["trash_days"] as? Number)?.toInt() ?: 3).toString()
            maintenance = (c["maintenance"] as? Boolean) ?: false
            loaded = true
        } catch (e: ApiException) { error = e.message ?: "حدث خطأ" }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        keys.forEach { (k, label) ->
            OutlinedTextField(values.value[k] ?: "", { values.value = values.value + (k to it.trim().take(500)) },
                Modifier.fillMaxWidth(), label = { Text(label) }, enabled = loaded,
                singleLine = k != "notice")
        }
        OutlinedTextField(trial, { trial = it.filter { c -> c.isDigit() }.take(3) }, Modifier.fillMaxWidth(),
            singleLine = true, label = { Text("مدة التجربة بالأيام للحسابات الجديدة") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), enabled = loaded)
        OutlinedTextField(trashDays, { trashDays = it.filter { c -> c.isDigit() }.take(3) }, Modifier.fillMaxWidth(),
            singleLine = true, label = { Text("المدة الافتراضية لبقاء الحساب المحذوف في السلة (أيام)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), enabled = loaded)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("وضع الصيانة (يوقف التطبيق للجميع مؤقتاً)", Modifier.weight(1f))
            Switch(maintenance, { maintenance = it }, enabled = loaded)
        }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        if (msg.isNotEmpty()) Text(msg, color = MaterialTheme.colorScheme.primary)
        Button({
            busy = true; error = ""; msg = ""
            scope.launch {
                try {
                    keys.forEach { (k, _) -> api.setConfig(k, values.value[k] ?: "") }
                    val days = trial.toIntOrNull()
                    if (days == null || days !in 1..365) throw ApiException("مدة التجربة يجب أن تكون بين 1 و 365")
                    api.setConfig("trial_days", days)
                    val td = trashDays.toIntOrNull()
                    if (td == null || td !in 1..365) throw ApiException("مدة السلة يجب أن تكون بين 1 و 365")
                    api.setConfig("trash_days", td)
                    api.setConfig("maintenance", maintenance)
                    msg = "تم الحفظ"
                } catch (e: ApiException) { error = e.message ?: "حدث خطأ" }
                busy = false
            }
        }, Modifier.fillMaxWidth().height(52.dp), enabled = loaded && !busy, shape = RoundedCornerShape(14.dp)) {
            Text("حفظ الإعدادات")
        }
    }
}

@Composable
fun AccountTab(api: Api, mode: ThemeMode, onMode: (ThemeMode) -> Unit, scope: CoroutineScope, onLogout: () -> Unit) {
    var showPassword by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(api.email, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("المظهر", fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(ThemeMode.SYSTEM to "تلقائي", ThemeMode.LIGHT to "فاتح", ThemeMode.DARK to "داكن").forEach { (m, label) ->
                if (m == mode) Button({ onMode(m) }, shape = RoundedCornerShape(12.dp)) { Text(label) }
                else OutlinedButton({ onMode(m) }, shape = RoundedCornerShape(12.dp)) { Text(label) }
            }
        }
        OutlinedButton({ showPassword = true }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
            Text("تغيير كلمة المرور")
        }
        TextButton(onLogout, Modifier.fillMaxWidth()) { Text("تسجيل الخروج") }
    }
    if (showPassword) PasswordDialog(api, scope) { showPassword = false }
}

@Composable
fun PasswordDialog(api: Api, scope: CoroutineScope, onClose: () -> Unit) {
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var changed by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf("") }

    if (done.isNotEmpty()) {
        AlertDialog(onDismissRequest = onClose, title = { Text("تم") }, text = { Text(done) },
            confirmButton = { TextButton(onClose) { Text("حسناً") } })
        return
    }
    if (changed) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("تم تغيير كلمة المرور") },
            text = { Text("هل تريد تسجيل الخروج من باقي الجلسات والهواتف المسجّل بها هذا الحساب؟") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        done = try { api.signOutOthers(); "تم تسجيل الخروج من باقي الأجهزة." }
                        catch (e: ApiException) { "تعذر تسجيل الخروج من باقي الأجهزة، حاول لاحقاً." }
                        busy = false
                    }
                }) { Text("نعم، سجّل خروج الباقي") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text("لا، أبقِ الباقي") } }
        )
        return
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("تغيير كلمة المرور") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(current, { current = it }, label = { Text("كلمة المرور الحالية" ) },
                    singleLine = true, visualTransformation = PasswordVisualTransformation())
                OutlinedTextField(next, { next = it }, label = { Text("كلمة المرور الجديدة") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation())
                OutlinedTextField(again, { again = it }, label = { Text("تأكيد كلمة المرور الجديدة") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation())
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                error = when {
                    current.isEmpty() -> "اكتب كلمة المرور الحالية"
                    next.length < 8 -> "كلمة المرور الجديدة يجب أن تكون 8 أحرف أو أكثر"
                    next != again -> "تأكيد كلمة المرور غير مطابق"
                    next == current -> "اختر كلمة مرور مختلفة عن الحالية"
                    else -> ""
                }
                if (error.isEmpty()) {
                    busy = true
                    scope.launch {
                        try { api.changePassword(current, next); changed = true }
                        catch (e: ApiException) { error = e.message ?: "حدث خطأ" }
                        busy = false
                    }
                }
            }) { Text("حفظ") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text("إلغاء") } }
    )
}


@Composable
fun SetOwnerPasswordDialog(api: Api, o: Owner, scope: CoroutineScope, onClose: () -> Unit) {
    var pw by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var done by remember { mutableStateOf<String?>(null) }   // null = not done; "" = done with a typed password
    val ctx = androidx.compose.ui.platform.LocalContext.current

    if (done != null) {
        AlertDialog(onDismissRequest = onClose, title = { Text("تم تغيير كلمة المرور") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (done!!.isNotEmpty()) {
                        Text("كلمة المرور الجديدة (تظهر مرة واحدة فقط):")
                        Text(done!!, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        Text("سلّمها لصاحب المولدة ليغيّرها بنفسه بعد الدخول. لا تُحفظ في أي مكان.", fontSize = 12.sp)
                    } else Text("تم تعيين كلمة المرور التي كتبتها.")
                }
            },
            confirmButton = { TextButton(onClose) { Text("إغلاق") } },
            dismissButton = if (done!!.isNotEmpty()) ({
                TextButton({
                    val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("pw", done))
                }) { Text("نسخ") }
            }) else null)
        return
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("كلمة مرور جديدة") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("لا يمكن عرض كلمة المرور القديمة، فهي محفوظة مشفّرة. اكتب كلمة جديدة (8 أحرف على الأقل) أو اتركها فارغة ليولّد التطبيق كلمة قوية.", fontSize = 13.sp)
                OutlinedTextField(pw, { pw = it }, label = { Text("كلمة المرور الجديدة (اختياري)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                if (pw.isNotEmpty() && pw.length < 8) { error = "كلمة المرور أقل من 8 أحرف"; return@TextButton }
                busy = true; error = ""
                scope.launch {
                    try { done = api.setOwnerPassword(o.id, pw) ?: "" }
                    catch (e: ApiException) { error = e.message ?: "حدث خطأ"; busy = false }
                }
            }) { Text("تعيين") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text("إلغاء") } }
    )
}
