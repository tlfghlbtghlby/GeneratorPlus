package com.mawlida.admin

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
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
        Text("إدارة مولدة+", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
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
    var page by remember { mutableStateOf("home") } // home | send | settings
    var owners by remember { mutableStateOf<List<Owner>>(emptyList()) }
    var loadError by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var showPassword by remember { mutableStateOf(false) }
    var showTheme by remember { mutableStateOf(false) }
    var showChannel by remember { mutableStateOf(false) }
    var showBot by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun reload() {
        scope.launch {
            loading = true
            try { owners = api.owners(); loadError = "" }
            catch (e: ApiException) { loadError = e.message ?: "حدث خطأ" }
            loading = false
        }
    }
    LaunchedEffect(Unit) { reload() }
    androidx.activity.compose.BackHandler(page != "home") { page = "home" }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (page != "home") {
                TextButton({ page = "home" }) { Text("‹ رجوع", fontSize = 15.sp) }
            }
            Text(when (page) { "send" -> "إرسال إشعار"; "settings" -> "الإعدادات"; "storage" -> "مساحة التخزين"; "ret" -> "طلبات مدة الحفظ"; else -> "المولدات" },
                Modifier.weight(1f), fontSize = 26.sp, fontWeight = FontWeight.Bold)
            if (page == "home") {
                if (loading) CircularProgressIndicator(Modifier.size(22.dp).padding(end = 2.dp), strokeWidth = 2.dp)
                else TextButton({ reload() }) { Text("⟳", fontSize = 24.sp) }
                Box {
                    TextButton({ menu = true }) { Text("⋮", fontSize = 26.sp, fontWeight = FontWeight.Bold) }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text("إرسال إشعار") }, onClick = { menu = false; page = "send" })
                        DropdownMenuItem(text = { Text("مساحة التخزين") }, onClick = { menu = false; page = "storage" })
                        DropdownMenuItem(text = { Text("طلبات مدة الحفظ") }, onClick = { menu = false; page = "ret" })
                        DropdownMenuItem(text = { Text("بوت النسخ الاحتياطي") }, onClick = { menu = false; showBot = true })
                        DropdownMenuItem(text = { Text("قناة التليكرام") }, onClick = { menu = false; showChannel = true })
                        DropdownMenuItem(text = { Text("الإعدادات") }, onClick = { menu = false; page = "settings" })
                        DropdownMenuItem(text = { Text("المظهر") }, onClick = { menu = false; showTheme = true })
                        DropdownMenuItem(text = { Text("تغيير كلمة المرور") }, onClick = { menu = false; showPassword = true })
                        DropdownMenuItem(text = { Text("تسجيل الخروج") }, onClick = { menu = false; onLogout() })
                    }
                }
            }
        }
        Box(Modifier.weight(1f)) {
            when (page) {
                "send" -> SendTab(api, owners, scope)
                "settings" -> SettingsTab(api, scope)
                "storage" -> StorageTab(api, owners)
                "ret" -> RetentionTab(api, owners, scope)
                else -> OwnersTab(api, owners, loadError, scope, ::reload)
            }
        }
    }
    if (showPassword) PasswordDialog(api, scope) { showPassword = false }
    if (showBot) BotDialog(api, scope) { showBot = false }
    if (showChannel) {
        var url by remember { mutableStateOf("") }
        var err by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(true) }
        LaunchedEffect(Unit) {
            try { url = (api.config()["link_telegram"] as? String) ?: "" } catch (e: ApiException) { err = e.message ?: "حدث خطأ" }
            busy = false
        }
        AlertDialog(
            onDismissRequest = { showChannel = false },
            title = { Text("قناة التليكرام") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("الرابط الذي يفتحه أصحاب المولدات من الإعدادات. اتركه فارغاً لإخفاء الزر.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(url, { url = it; err = "" }, Modifier.fillMaxWidth(), singleLine = true, enabled = !busy,
                        label = { Text("رابط القناة") }, placeholder = { Text("https://t.me/...") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                    if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    val t = url.trim()
                    if (t.isNotEmpty() && !Regex("^https://(t|telegram)\\.me/[A-Za-z0-9_+/-]{3,64}$").matches(t)) { err = "الرابط غير صحيح، مثال: https://t.me/اسم_القناة"; return@TextButton }
                    scope.launch {
                        busy = true
                        try { api.setConfig("link_telegram", t); showChannel = false } catch (e: ApiException) { err = e.message ?: "حدث خطأ"; busy = false }
                    }
                }) { Text("حفظ") }
            },
            dismissButton = { TextButton({ showChannel = false }) { Text("إلغاء") } }
        )
    }
    if (showTheme) AlertDialog(
        onDismissRequest = { showTheme = false },
        title = { Text("المظهر") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(ThemeMode.SYSTEM to "تلقائي", ThemeMode.LIGHT to "فاتح", ThemeMode.DARK to "داكن").forEach { (m, label) ->
                    if (m == mode) Button({ onMode(m); showTheme = false }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) { Text(label) }
                    else OutlinedButton({ onMode(m); showTheme = false }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) { Text(label) }
                }
            }
        },
        confirmButton = { TextButton({ showTheme = false }) { Text("إغلاق") } }
    )
}

private val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
private val dateTimeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
fun fmtDate(ms: Long) = if (ms <= 0) "-" else dateFmt.format(Date(ms))
fun fmtDateTime(ms: Long) = if (ms <= 0) "-" else dateTimeFmt.format(Date(ms))

private val GreenC = Color(0xFF22C55E)
private val AmberC = Color(0xFFF59E0B)
private val RedC = Color(0xFFEF4444)
private val PurpleC = Color(0xFF8B5CF6)

@Composable
fun StatCard(n: Int, label: String, color: Color, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(color.copy(alpha = if (selected) 0.28f else 0.13f))
        .clickable(onClick = onClick).padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$n", color = color, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(color.copy(alpha = 0.16f)).padding(horizontal = 12.dp, vertical = 6.dp)) {
        Text(text, color = color, fontSize = 13.sp)
    }
}

private fun ownerState(o: Owner, now: Long = System.currentTimeMillis()): String = when {
    o.trashed -> "trash"
    !o.hasLicense -> "none"
    !o.active -> "stopped"
    o.expiresAt <= now -> "expired"
    o.daysLeft(now) <= 7 -> "soon"
    else -> "active"
}

@Composable
fun OwnersTab(api: Api, owners: List<Owner>, error: String, scope: CoroutineScope, reload: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var pickedId by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf("all") } // all | active | soon | expired | trash
    val live = owners.filter { !it.trashed }
    val trashCount = owners.size - live.size
    val activeN = live.count { ownerState(it) in listOf("active", "soon") }
    val soonN = live.count { ownerState(it) == "soon" }
    val expiredN = live.count { ownerState(it) in listOf("expired", "stopped", "none") }
    val shown = owners.filter {
        when (filter) {
            "trash" -> it.trashed
            "active" -> ownerState(it) in listOf("active", "soon")
            "soon" -> ownerState(it) == "soon"
            "expired" -> ownerState(it) in listOf("expired", "stopped", "none")
            else -> !it.trashed
        }
    }.filter {
        query.isBlank() || it.generatorName.contains(query, true) || it.ownerName.contains(query, true) ||
            it.phone.contains(query) || it.email.contains(query, true)
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard(live.size, "الكل", PurpleC, filter == "all", Modifier.weight(1f)) { filter = "all" }
            StatCard(activeN, "فعّال", GreenC, filter == "active", Modifier.weight(1f)) { filter = "active" }
            StatCard(soonN, "ينتهي قريباً", AmberC, filter == "soon", Modifier.weight(1f)) { filter = "soon" }
            StatCard(expiredN, "منتهٍ", RedC, filter == "expired", Modifier.weight(1f)) { filter = "expired" }
        }
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(18.dp),
            placeholder = { Text("بحث بالاسم أو المولدة أو الهاتف أو البريد") },
            leadingIcon = { Text("🔍") })
        if (trashCount > 0 || filter == "trash") {
            if (filter == "trash") Button({ filter = "all" }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) { Text("🗑 سلة المحذوفات ($trashCount) — اضغط للعودة") }
            else OutlinedButton({ filter = "trash" }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) { Text("🗑 سلة المحذوفات ($trashCount)") }
        }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        if (shown.isEmpty() && error.isEmpty()) Text("لا توجد حسابات", Modifier.fillMaxWidth().padding(24.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        shown.forEach { o ->
            val st = ownerState(o)
            val (badge, bcolor) = when (st) {
                "trash" -> "${o.trashDaysLeft()} يوم" to RedC
                "active" -> "${o.daysLeft()} يوم" to GreenC
                "soon" -> "${o.daysLeft()} يوم" to AmberC
                "stopped" -> "موقوف" to RedC
                "none" -> "بلا اشتراك" to RedC
                else -> "منتهٍ" to RedC
            }
            Card(Modifier.fillMaxWidth().clickable { pickedId = o.id }, shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            Text(o.generatorName.ifBlank { o.ownerName.ifBlank { "بدون اسم" } }, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                            Text(listOf(o.ownerName, o.phone).filter { it.isNotBlank() }.joinToString(" · "),
                                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                        }
                        Pill(badge, bcolor)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill(planName(o.plan), if (o.plan == "trial") AmberC else PurpleC)
                        val place = "${o.governorate} ${o.area}".trim()
                        if (place.isNotEmpty()) Pill(place, MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
    owners.firstOrNull { it.id == pickedId }?.let { o -> OwnerSheet(api, o, scope, { pickedId = null }, reload) }
}

fun planName(p: String) = when (p) {
    "trial" -> "تجريبي"
    "monthly" -> "شهري"
    "yearly" -> "سنوي"
    "" -> "-"
    else -> p
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(0.4f), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
        Text(value.ifBlank { "-" }, Modifier.weight(0.6f), fontSize = 16.sp)
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun OwnerSheet(api: Api, o: Owner, scope: CoroutineScope, onClose: () -> Unit, reload: () -> Unit) {
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var pwd by remember { mutableStateOf(false) }
    var askTrash by remember { mutableStateOf(false) }
    var askPurge by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf("") }
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current

    fun run(close: Boolean = true, block: suspend () -> Unit) {
        busy = true; error = ""
        scope.launch {
            try { block(); reload(); if (close) onClose() }
            catch (e: ApiException) { error = e.message ?: "حدث خطأ" }
            busy = false
        }
    }
    val now = System.currentTimeMillis()
    val base = if (o.expiresAt > now) o.expiresAt else now
    val day = 86_400_000L
    fun apply(plan: String, starts: Long, expires: Long, active: Boolean) = run(false) { api.saveLicense(o.id, plan, starts, expires, active) }
    fun extend(days: Int) = apply(if (days >= 365) "yearly" else "monthly",
        if (o.startsAt > 0) minOf(o.startsAt, now) else now, base + days * day, true)

    if (pwd) SetOwnerPasswordDialog(api, o, scope) { pwd = false }
    if (askTrash) TrashDialog(api, o, onCancel = { askTrash = false }) { days -> askTrash = false; run { api.trashOwner(o.id, days) } }
    if (askPurge) AlertDialog(
        onDismissRequest = { askPurge = false },
        title = { Text("حذف نهائي") },
        text = { Text("سيُحذف حساب «${o.generatorName.ifBlank { o.ownerName }}» وكل بياناته فوراً ولا يمكن استرجاعه. هل أنت متأكد؟") },
        confirmButton = { TextButton({ askPurge = false; run { api.purgeOwner(o.id) } }) { Text("نعم، احذف نهائياً", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ askPurge = false }) { Text("إلغاء") } }
    )
    val st = ownerState(o, now)
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = { if (!busy) onClose() },
        containerColor = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
            Text(o.generatorName.ifBlank { o.ownerName }, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            InfoRow("الاسم", o.ownerName)
            InfoRow("الهاتف", o.phone)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { InfoRow("الدخول", o.email) }
                if (o.email.isNotBlank()) TextButton({ clip.setText(androidx.compose.ui.text.AnnotatedString(o.email)) }) { Text("نسخ") }
            }
            InfoRow("المنطقة", "${o.governorate} ${o.area}".trim())
            androidx.compose.material3.Divider(Modifier.padding(vertical = 12.dp))
            if (error.isNotEmpty()) { Text(error, color = MaterialTheme.colorScheme.error); Spacer(Modifier.height(8.dp)) }
            if (o.trashed) {
                Text((if (o.deletedByOwner) "🗑 صاحب الحساب حذف حسابه بنفسه. " else "") + "🗑 الحساب في سلة المحذوفات منذ ${fmtDate(o.deletedAt)} ويُحذف نهائياً في ${fmtDate(o.purgeAt)} (بعد ${o.trashDaysLeft()} يوم). لا يستطيع صاحبه الدخول حالياً.",
                    color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(12.dp))
                Button({ run { api.restoreOwner(o.id) } }, enabled = !busy, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) { Text("استرجاع الحساب") }
                Spacer(Modifier.height(8.dp))
                OutlinedButton({ askPurge = true }, enabled = !busy, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) {
                    Text("حذف نهائي الآن", color = MaterialTheme.colorScheme.error)
                }
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("الاشتراك", Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                when (st) {
                    "active", "soon" -> Pill("يتبقى ${o.daysLeft(now)} يوم", if (st == "soon") AmberC else GreenC)
                    "stopped" -> Pill("موقوف", RedC)
                    "none" -> Pill("بلا اشتراك", RedC)
                    else -> Pill("منتهٍ", RedC)
                }
            }
            InfoRow("ينتهي في", fmtDate(o.expiresAt))
            InfoRow("النوع", planName(o.plan))
            InfoRow("بدأ في", fmtDate(o.startsAt))
            Spacer(Modifier.height(8.dp))
            Text("تمديد الاشتراك", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30, 90, 180, 365).forEach { d ->
                    Box(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable(enabled = !busy) { extend(d) }.padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
                        Text("$d+", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(custom, { custom = it.filter { c -> c.isDigit() }.take(4) }, Modifier.weight(1f), singleLine = true,
                    shape = RoundedCornerShape(14.dp), placeholder = { Text("عدد أيام") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Button({ custom.toIntOrNull()?.takeIf { it > 0 }?.let { extend(it); custom = "" } },
                    enabled = !busy && (custom.toIntOrNull() ?: 0) > 0, modifier = Modifier.height(56.dp), shape = RoundedCornerShape(14.dp)) { Text("تمديد") }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ apply(o.plan.ifBlank { "trial" }, o.startsAt.takeIf { it > 0 } ?: now,
                    if (o.expiresAt > 0) o.expiresAt else now + 15 * day, !o.active) },
                    enabled = !busy && o.hasLicense, modifier = Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(14.dp)) {
                    Text(if (o.active) "إيقاف الحساب" else "تفعيل الحساب")
                }
                OutlinedButton({ apply(o.plan.ifBlank { "trial" }, o.startsAt.takeIf { it > 0 } ?: now, now, o.active) },
                    enabled = !busy && o.hasLicense, modifier = Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(14.dp)) {
                    Text("إنهاء الاشتراك الآن", color = MaterialTheme.colorScheme.error)
                }
            }
            androidx.compose.material3.Divider(Modifier.padding(vertical = 16.dp))
            Text("إدارة الحساب", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            OutlinedButton({ pwd = true }, enabled = !busy, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) { Text("تعيين كلمة مرور جديدة") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton({ askTrash = true }, enabled = !busy, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) {
                Text("🗑 حذف الحساب", color = MaterialTheme.colorScheme.error)
            }
            androidx.compose.material3.Divider(Modifier.padding(vertical = 16.dp))
            CloudSection(api, o, scope)
        }
    }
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


private fun fmtBytes(b: Long): String = when {
    b >= 1_048_576 -> String.format(java.util.Locale.US, "%.1f MB", b / 1_048_576.0)
    b >= 1024 -> String.format(java.util.Locale.US, "%.0f KB", b / 1024.0)
    else -> "$b B"
}

@Composable
fun StorageTab(api: Api, owners: List<Owner>) {
    var st by remember { mutableStateOf<Api.StorageStats?>(null) }
    var err by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { try { st = api.storageStats() } catch (e: ApiException) { err = e.message ?: "حدث خطأ" } }
    val s = st
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (s == null) {
            if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error) else CircularProgressIndicator()
            return@Column
        }
        val frac = (s.dbBytes.toFloat() / s.limitBytes).coerceIn(0f, 1f)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("تخزين السحابة كاملة", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                LinearProgressIndicator(progress = { frac }, Modifier.fillMaxWidth().height(10.dp),
                    color = if (frac > 0.8f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                Text("${fmtBytes(s.dbBytes)} من ${fmtBytes(s.limitBytes)} (${(frac * 100).toInt()}%)")
                Text("المتبقي ${fmtBytes((s.limitBytes - s.dbBytes).coerceAtLeast(0))}", fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val names = owners.associate { it.id to (it.generatorName.ifBlank { it.ownerName }.ifBlank { it.email }) }
        Text("حجم بيانات كل مالك (تقريبي)", fontWeight = FontWeight.Bold)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(s.owners) { u ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(names[u.ownerId] ?: "حساب محذوف", fontWeight = FontWeight.Bold)
                            Text("${u.rows} سجل", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(fmtBytes(u.bytes), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}


@Composable
fun BotDialog(api: Api, scope: kotlinx.coroutines.CoroutineScope, onClose: () -> Unit) {
    var st by remember { mutableStateOf<Api.BotStatus?>(null) }
    var token by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    fun load() { scope.launch { try { st = api.botStatus() } catch (e: ApiException) { err = e.message ?: "حدث خطأ" } } }
    LaunchedEffect(Unit) { load() }
    AlertDialog(onDismissRequest = onClose, title = { Text("بوت النسخ الاحتياطي (تليجرام)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val s = st
                if (s != null) {
                    Text(if (s.connected) "مفعّل: @${s.username}\nالمالكون المرتبطون: ${s.linkedOwners}" else "غير مفعّل",
                        fontWeight = FontWeight.Bold)
                }
                Text("الصق توكن البوت هنا لتفعيله. يُحفظ بشكل سري ولا يظهر لأحد بعد الحفظ.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(token, { token = it.trim(); err = "" }, Modifier.fillMaxWidth(), singleLine = true, enabled = !busy,
                    label = { Text("توكن البوت") })
                if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && token.isNotEmpty(), onClick = {
                scope.launch {
                    busy = true
                    try { api.botSetToken(token); token = ""; load() } catch (e: ApiException) { err = e.message ?: "حدث خطأ" }
                    busy = false
                }
            }) { Text("حفظ وتفعيل") }
        },
        dismissButton = {
            Row {
                if (st?.connected == true) TextButton(enabled = !busy, onClick = {
                    scope.launch { busy = true; try { api.botRemove(); load() } catch (e: ApiException) { err = e.message ?: "حدث خطأ" }; busy = false }
                }) { Text("إيقاف", color = MaterialTheme.colorScheme.error) }
                TextButton(onClose) { Text("إغلاق") }
            }
        })
}

@Composable
fun RetentionTab(api: Api, owners: List<Owner>, scope: kotlinx.coroutines.CoroutineScope) {
    var list by remember { mutableStateOf<List<Api.RetentionReq>?>(null) }
    var err by remember { mutableStateOf("") }
    fun load() { scope.launch { try { list = api.retentionRequests() } catch (e: ApiException) { err = e.message ?: "حدث خطأ" } } }
    LaunchedEffect(Unit) { load() }
    val names = owners.associate { it.id to (it.generatorName.ifBlank { it.ownerName }.ifBlank { it.email }) }
    fun label(m: Int) = if (m == 12) "سنة" else "$m شهراً"
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val l = list
        if (l == null) { if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error) else CircularProgressIndicator(); return@Column }
        if (l.isEmpty()) Text("لا توجد طلبات معلّقة", color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(l) { r ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(names[r.ownerId] ?: "مالك", fontWeight = FontWeight.Bold)
                        Text("المدة الحالية: ${label(r.months)}  ←  المطلوبة: ${label(r.pending)}")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button({ scope.launch { try { api.decideRetention(r.ownerId, true, r.pending); load() } catch (e: ApiException) { err = e.message ?: ""; load() } } },
                                Modifier.weight(1f)) { Text("موافقة") }
                            OutlinedButton({ scope.launch { try { api.decideRetention(r.ownerId, false, r.pending); load() } catch (e: ApiException) { err = e.message ?: "" } } },
                                Modifier.weight(1f)) { Text("رفض") }
                        }
                    }
                }
            }
        }
    }
}


/** Private cloud of one owner: connect a project, push the pending changes, then move the data. */
@Composable
fun CloudSection(api: Api, o: Owner, scope: CoroutineScope) {
    var info by remember { mutableStateOf<Api.CloudInfo?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var tok by remember { mutableStateOf("") }
    var askMove by remember { mutableStateOf(false) }
    var askPurge by remember { mutableStateOf(false) }
    var purgeWord by remember { mutableStateOf("") }

    fun load() { scope.launch { try { info = api.cloudStatus(o.id) } catch (e: ApiException) { err = e.message ?: "" }; loaded = true } }
    LaunchedEffect(o.id) { load() }
    fun act(ok: String, block: suspend () -> Unit) {
        busy = true; err = ""; msg = ""
        scope.launch {
            try { block(); msg = ok } catch (e: ApiException) { err = e.message ?: "حدث خطأ" }
            try { info = api.cloudStatus(o.id) } catch (_: Exception) { }
            busy = false
        }
    }

    if (askMove) AlertDialog(
        onDismissRequest = { askMove = false },
        title = { Text("اعتماد النقل") },
        text = { Text("سيُمنع تطبيق هذا المالك القديم من الكتابة على السحابة المركزية، وتنتقل بياناته إلى سحابته. إذا لم تتطابق الأعداد يتراجع النقل تلقائياً ولا يُفقد شيء.") },
        confirmButton = { TextButton({ askMove = false; act("تم النقل. الحساب الآن على سحابته الخاصة.") { api.cloudActivate(o.id) } }) { Text("اعتماد") } },
        dismissButton = { TextButton({ askMove = false }) { Text("إلغاء") } })

    if (askPurge) AlertDialog(
        onDismissRequest = { askPurge = false; purgeWord = "" },
        title = { Text("حذف البيانات من السحابة المركزية") },
        text = { Column {
            Text("سيُحذف نهائياً كل ما لهذا المالك على السحابة المركزية: المشتركون والدفعات واللوحات والمحفظة وغيرها. لا يمكن التراجع.\n\n" +
                "قبل الحذف يتأكد الخادم أن كل صف موجود في سحابته الخاصة، وإن نقص أي شيء لا يُحذف شيء.\n\n" +
                "يبقى كما هو: تسجيل الدخول والاشتراك وحسابات المحاسبين. وقد تتوقف روابط كشف الحساب العامة للمشتركين.", fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(purgeWord, { purgeWord = it.trim() }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("اكتب كلمة: احذف") })
        } },
        confirmButton = { TextButton({ askPurge = false; purgeWord = ""; act("تم حذف بياناته من السحابة المركزية.") { api.cloudPurgeCentral(o.id) } },
            enabled = purgeWord == "احذف") { Text("حذف نهائي", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ askPurge = false; purgeWord = "" }) { Text("إلغاء") } })

    Text("السحابة الخاصة", fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(8.dp))
    if (!loaded) { Text("جارٍ التحميل…"); return }
    val c = info
    if (c == null) {
        Text("هذا الحساب على السحابة المركزية (الفترة التجريبية). لنقله اربطه بمشروع Supabase فارغ.", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(url, { url = it.trim() }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("رابط المشروع") }, placeholder = { Text("https://xxxxxxxxxxxxxxxxxxxx.supabase.co") })
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(tok, { tok = it.trim() }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("مفتاح الوصول للمشروع") },
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
        Spacer(Modifier.height(8.dp))
        Button({ act("تم الربط. الآن اضغط «رفع التعديلات».") { api.cloudSave(o.id, url, tok); tok = "" } },
            enabled = !busy && url.startsWith("https://") && tok.length >= 20, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) { Text("ربط السحابة") }
    } else if (c.mode == "private") {
        Pill("على سحابته الخاصة", GreenC)
        Spacer(Modifier.height(8.dp))
        Button({ act(if (c.pending > 0) "تم رفع التعديلات" else "لا توجد تعديلات جديدة") { api.cloudApply(o.id) } },
            enabled = !busy, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) {
            Text(if (c.pending > 0) "رفع التعديلات (${c.pending})" else "رفع التعديلات")
        }
        Spacer(Modifier.height(8.dp))
        if (c.purged) Text("بيانات هذا الحساب محذوفة من السحابة المركزية.", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else OutlinedButton({ askPurge = true }, enabled = !busy, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) {
            Text("حذف بياناته من السحابة المركزية", color = MaterialTheme.colorScheme.error)
        }
    } else {
        Text(when {
            c.pending > 0 -> "مرتبط. ينتظر رفع ${c.pending} تعديل قبل نقل البيانات."
            c.dataMoved -> "البيانات منسوخة ومطابقة. اضغط «اعتماد النقل» لتحويل الحساب."
            else -> "مرتبط والتعديلات مرفوعة. يمكنك الآن نقل بياناته."
        }, fontSize = 14.sp)
        Spacer(Modifier.height(8.dp))
        Button({ act("تم رفع التعديلات") { api.cloudApply(o.id) } }, enabled = !busy,
            modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) { Text("رفع التعديلات" + if (c.pending > 0) " (${c.pending})" else "") }
        Spacer(Modifier.height(8.dp))
        OutlinedButton({ act("تم نسخ البيانات وتطابقت الأعداد") { api.cloudCopyData(o.id) { s -> msg = "جارٍ النسخ… $s" } } },
            enabled = !busy && c.pending == 0, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) { Text("نقل بياناته") }
        if (c.dataMoved) {
            Spacer(Modifier.height(8.dp))
            Button({ askMove = true }, enabled = !busy, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) { Text("اعتماد النقل") }
        }
        Spacer(Modifier.height(8.dp))
        TextButton({ act("تم فصل السحابة") { api.cloudForget(o.id) } }, enabled = !busy) { Text("فصل السحابة", color = MaterialTheme.colorScheme.error) }
    }
    if (busy) { Spacer(Modifier.height(8.dp)); androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth()) }
    if (msg.isNotEmpty()) { Spacer(Modifier.height(6.dp)); Text(msg, fontSize = 14.sp) }
    if (err.isNotEmpty()) { Spacer(Modifier.height(6.dp)); Text(err, color = MaterialTheme.colorScheme.error, fontSize = 14.sp) }
}
