package com.mawlida.plus

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import kotlinx.coroutines.launch

val Governorates = listOf(
    "بغداد", "نينوى", "البصرة", "ذي قار", "أربيل", "السليمانية", "دهوك", "كركوك", "الأنبار",
    "ديالى", "صلاح الدين", "النجف", "كربلاء", "بابل", "واسط", "ميسان", "المثنى", "القادسية", "حلبجة"
)

class MainActivity : androidx.fragment.app.FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep the reason of any crash so it can be shown on the next start (helps fix problems quickly).
        val crashPrefs = getSharedPreferences("gp_crash", MODE_PRIVATE)
        val oldHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { crashPrefs.edit().putString("trace", android.util.Log.getStackTraceString(e).take(6000)).commit() } catch (x: Throwable) { }
            oldHandler?.uncaughtException(t, e)
        }
        val api = Api(applicationContext)
        val themePrefs = ThemePrefs(applicationContext)
        ensureChannel(applicationContext)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
        }
        setContent {
            var mode by remember { mutableStateOf(themePrefs.get()) }
            var crash by remember { mutableStateOf(crashPrefs.getString("trace", null)) }
            GeneratorTheme(mode) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        val c = crash
                        if (c != null) {
                            Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
                                Text("توقف التطبيق في المرة السابقة", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                Spacer(Modifier.height(8.dp))
                                Text("اضغط «مشاركة» وأرسل النص للمطوّر ليُصلح المشكلة، ثم «متابعة».", fontSize = 13.sp)
                                Spacer(Modifier.height(8.dp))
                                Text(c.take(1500), fontSize = 11.sp)
                                Spacer(Modifier.height(12.dp))
                                Button({ shareText(this@MainActivity, c) }, Modifier.fillMaxWidth()) { Text("مشاركة") }
                                OutlinedButton({ crashPrefs.edit().remove("trace").commit(); crash = null }, Modifier.fillMaxWidth()) { Text("متابعة") }
                            }
                        } else {
                            AppRoot(api, mode) { m -> themePrefs.set(m); mode = m }
                        }
                    }
                }
            }
        }
    }
}

sealed class Screen {
    object Loading : Screen()
    object Auth : Screen()
    object Maintenance : Screen()
    data class Locked(val settings: RemoteSettings) : Screen()
    data class Home(val profile: Profile?, val license: License, val settings: RemoteSettings) : Screen()
}

@Composable
fun AppRoot(api: Api, mode: ThemeMode, onMode: (ThemeMode) -> Unit) {
    var screen by remember { mutableStateOf<Screen>(Screen.Loading) }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    suspend fun enter() {
        try {
            val settings = try { api.settings() } catch (e: Exception) { RemoteSettings() }
            if (settings.maintenance) { screen = Screen.Maintenance; return }
            val license = api.myLicense()
            if (license == null) {
                api.logout()
                message = "هذا الحساب غير مخصص لهذا التطبيق"
                screen = Screen.Auth
                return
            }
            if (!license.isValid()) {
                // An accountant works under the owner's subscription, so their own trial ending must not lock them out.
                val acc = try { api.myAccountantInfo() } catch (e: Exception) { null }
                if (acc == null || !acc.optBoolean("active", true)) { screen = Screen.Locked(settings); return }
            }
            screen = Screen.Home(api.myProfile(), license, settings)
            scope.launch {
                try { pushTokenOrNull()?.let { api.registerDevice(it) } } catch (e: Exception) { }
            }
        } catch (e: ApiException) {
            message = e.message ?: "حدث خطأ"
            screen = Screen.Auth
        }
    }

    suspend fun signOut() {
        try { pushTokenOrNull()?.let { api.unregisterDevice(it) } } catch (e: Exception) { }
        api.logout(); message = ""; screen = Screen.Auth
    }

    LaunchedEffect(Unit) {
        if (api.restore()) enter() else screen = Screen.Auth
    }

    when (val s = screen) {
        Screen.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        Screen.Auth -> AuthScreen(api, message, onDone = { scope.launch { enter() } })
        Screen.Maintenance -> NoticeScreen(
            "التطبيق في صيانة مؤقتة", "نعمل على تحسين الخدمة، يرجى المحاولة بعد قليل.",
            onRetry = { scope.launch { screen = Screen.Loading; enter() } }
        )
        is Screen.Locked -> LockedScreen(
            s.settings,
            onRetry = { scope.launch { screen = Screen.Loading; enter() } },
            onLogout = { scope.launch { signOut() } }
        )
        is Screen.Home -> OwnerShell(
            api, s, mode, onMode,
            onRefresh = { scope.launch { enter() } },
            onLogout = { scope.launch { signOut() } }
        )
    }
}

@Composable
fun BrandHeader(subtitle: String) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val colors = if (dark) listOf(Color(0xFF1C1708), Color(0xFF0A0A0A)) else listOf(BlueDeep, Blue)
    val titleColor = if (dark) Gold else Color.White
    Column(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(colors), RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))
            .padding(horizontal = 24.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("مولدة بلس", color = titleColor, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(subtitle, color = if (dark) Color(0xFFE6C75A) else Gold, fontSize = 14.sp)
    }
}

@Composable
fun AuthScreen(api: Api, initialMessage: String, onDone: () -> Unit) {
    var register by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPass by remember { mutableStateOf(false) }
    var ownerName by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var generatorName by remember { mutableStateOf("") }
    var governorate by remember { mutableStateOf("") }
    var area by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var acc by remember { mutableStateOf(false) }
    var accCode by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(initialMessage) }
    var info by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val ctxA = androidx.compose.ui.platform.LocalContext.current

    // Back from "create account" returns to login instead of closing the app.
    BackHandler(enabled = register) { register = false; error = ""; info = "" }

    fun validate(): String? = when {
        register && (!email.contains("@") || email.length < 5) -> "اكتب بريداً إلكترونياً صحيحاً"
        !register && !email.contains("@") && email.count { it.isDigit() } < 9 -> "اكتب بريدك الإلكتروني أو رقم هاتفك"
        !register && email.contains("@") && email.length < 5 -> "اكتب بريداً إلكترونياً صحيحاً"
        password.length < 8 -> "كلمة المرور يجب أن تكون 8 أحرف أو أكثر"
        register && ownerName.isBlank() -> "اكتب اسمك"
        register && phone.isBlank() -> "اكتب رقم هاتفك"
        register && !acc && generatorName.isBlank() -> "اكتب اسم المولدة"
        register && !acc && governorate.isBlank() -> "اختر المحافظة"
        acc && accCode.length < 6 -> "اكتب رمز المحاسب الذي أرسله لك صاحب المولدة"
        else -> null
    }

    suspend fun linkAccountant() {
        if (!acc) return
        try {
            api.redeemInvite(accCode)
            val o = api.myAccountantInfo()?.getString("owner_id") ?: throw ApiException("تعذر الربط")
            ctxA.getSharedPreferences("gp_role", android.content.Context.MODE_PRIVATE).edit().putString("acc_" + api.userId, o).apply()
        } catch (e: ApiException) {
            throw ApiException(if (e.message?.contains("invalid code") == true) "رمز المحاسب غير صحيح أو منتهي" else (e.message ?: "تعذر الربط"))
        }
    }

    fun submit() {
        if (busy) return
        val v = validate()
        if (v != null) { error = v; info = ""; return }
        focus.clearFocus()
        busy = true; error = ""; info = ""
        scope.launch {
            try {
                if (register) {
                    val ready = api.signUp(email, password,
                        Profile(ownerName.trim(), phone.trim(), if (acc) "محاسب" else generatorName.trim(),
                            if (acc) "—" else governorate, area.trim()))
                    if (ready) { linkAccountant(); onDone() } else {
                        info = (if (acc) "بعد تأكيد بريدك سجّل الدخول وأدخل رمز المحاسب مرة أخرى. " else "") + "تم إنشاء حسابك. تفقّد بريدك الإلكتروني (وصندوق الرسائل غير المرغوبة) واضغط على رابط التأكيد الذي وصلك، ثم عُد وسجّل الدخول."
                        register = false
                    }
                } else {
                    api.login(email, password); linkAccountant(); onDone()
                }
            } catch (e: ApiException) { error = e.message ?: "حدث خطأ" }
            busy = false
        }
    }

    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val accent = if (dark) Gold else Blue
    val fieldShape = RoundedCornerShape(16.dp)
    val next = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Next) })

    BoxWithConstraints(Modifier.fillMaxSize().background(
        Brush.verticalGradient(
            if (dark) listOf(Color(0xFF17130A), Color(0xFF0A0A0A), Color(0xFF0A0A0A))
            else listOf(Color(0xFFE3EEF9), Color(0xFFF5F8FC), Color(0xFFF5F8FC))
        )
    )) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier.size(84.dp).clip(CircleShape).background(
                    Brush.linearGradient(
                        if (dark) listOf(Color(0xFFF1D977), Color(0xFFB8901C)) else listOf(Blue, BlueDeep)
                    )
                ),
                contentAlignment = Alignment.Center
            ) { Text("⚡", fontSize = 40.sp, color = if (dark) Color(0xFF1A1400) else Color.White) }
            Spacer(Modifier.height(16.dp))
            Text("مولدة بلس", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = accent)
            Spacer(Modifier.height(4.dp))
            Text(if (register) "أنشئ حسابك وابدأ تجربتك المجانية" else "أهلاً بعودتك، سجّل دخولك للمتابعة",
                fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(24.dp))

            Card(
                Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = if (dark) 0.dp else 6.dp)
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (register) {
                        OutlinedTextField(ownerName, { ownerName = it }, Modifier.fillMaxWidth(), shape = fieldShape,
                            label = { Text("اسم صاحب المولدة") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next), keyboardActions = next)
                        OutlinedTextField(phone, { phone = it.filter { c -> c.isDigit() || c == '+' } },
                            Modifier.fillMaxWidth(), shape = fieldShape, label = { Text("رقم الهاتف") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next),
                            keyboardActions = next)
                        if (!acc) OutlinedTextField(generatorName, { generatorName = it }, Modifier.fillMaxWidth(), shape = fieldShape,
                            label = { Text("اسم المولدة") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next), keyboardActions = next)
                        if (!acc) Box {
                            OutlinedButton({ menu = true }, Modifier.fillMaxWidth().height(56.dp), shape = fieldShape) {
                                Text(if (governorate.isEmpty()) "اختر المحافظة" else governorate)
                            }
                            DropdownMenu(menu, { menu = false }) {
                                Governorates.forEach { g ->
                                    DropdownMenuItem(text = { Text(g) }, onClick = { governorate = g; menu = false })
                                }
                            }
                        }
                        if (!acc) OutlinedTextField(area, { area = it }, Modifier.fillMaxWidth(), shape = fieldShape,
                            label = { Text("المنطقة") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next), keyboardActions = next)
                    }
                    // Enter on the email field moves to the password field.
                    OutlinedTextField(email, { email = it.trim() }, Modifier.fillMaxWidth(), shape = fieldShape,
                        label = { Text(if (register) "البريد الإلكتروني" else "البريد الإلكتروني أو رقم الهاتف") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                        keyboardActions = next)
                    // Enter on the password field submits the form.
                    OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), shape = fieldShape,
                        label = { Text("كلمة المرور") }, singleLine = true,
                        visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = { TextButton({ showPass = !showPass }) { Text(if (showPass) "إخفاء" else "إظهار", fontSize = 12.sp) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submit() }))

                    Row(Modifier.fillMaxWidth().clickable { acc = !acc }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(acc, { acc = it })
                        Text("لدي رمز محاسب", fontSize = 14.sp)
                    }
                    if (acc) OutlinedTextField(accCode, { accCode = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(16) },
                        Modifier.fillMaxWidth(), shape = fieldShape, label = { Text("رمز المحاسب") }, singleLine = true)
                    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
                    if (info.isNotEmpty()) Text(info, color = MaterialTheme.colorScheme.primary, fontSize = 14.sp)

                    Button(
                        onClick = { submit() },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary)
                        else Text(if (register) "إنشاء الحساب" else "دخول", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            TextButton({ register = !register; error = ""; info = "" }) {
                Text(if (register) "لدي حساب، تسجيل الدخول" else "ليس لدي حساب؟ أنشئ حساباً جديداً (تجربة مجانية)",
                    color = accent)
            }
        }
    }
}

fun openLink(ctx: Context, url: String) {
    if (!url.startsWith("https://")) return
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) { }
}

fun whatsappUrl(s: RemoteSettings): String {
    val digits = s.whatsappNumber.filter { it.isDigit() }
    return when {
        digits.length >= 6 -> "https://wa.me/$digits"
        s.whatsappLink.isNotEmpty() -> s.whatsappLink
        else -> ""
    }
}

@Composable
fun ContactButtons(s: RemoteSettings) {
    val ctx = LocalContext.current
    val wa = whatsappUrl(s)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (wa.isNotEmpty()) Button({ openLink(ctx, wa) }, Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(14.dp)) { Text("تواصل عبر واتساب") }
        if (s.telegramLink.isNotEmpty()) OutlinedButton({ openLink(ctx, s.telegramLink) },
            Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) { Text("قناتنا على تليجرام") }
        if (s.supportLink.isNotEmpty()) OutlinedButton({ openLink(ctx, s.supportLink) },
            Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) { Text("الدعم الفني") }
        if (s.websiteLink.isNotEmpty()) TextButton({ openLink(ctx, s.websiteLink) },
            Modifier.fillMaxWidth()) { Text("موقعنا") }
    }
}

@Composable
fun NoticeScreen(title: String, body: String, onRetry: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Text(body, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        Button(onRetry, shape = RoundedCornerShape(14.dp)) { Text("إعادة المحاولة") }
    }
}

@Composable
fun LockedScreen(settings: RemoteSettings, onRetry: () -> Unit, onLogout: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        BrandHeader("انتهت مدة اشتراكك")
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("لمتابعة استخدام التطبيق وتفعيل اشتراكك، تواصل معنا:",
                fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
            ContactButtons(settings)
            if (whatsappUrl(settings).isEmpty() && settings.telegramLink.isEmpty() &&
                settings.supportLink.isEmpty() && settings.websiteLink.isEmpty()) {
                Text("سيتم إضافة وسيلة التواصل قريباً.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onRetry, Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                Text("تم التفعيل، تحديث")
            }
            TextButton(onLogout, Modifier.fillMaxWidth()) { Text("تسجيل الخروج") }

        }
    }
}

@Composable
fun HomeScreen(
    api: Api, s: Screen.Home, mode: ThemeMode, onMode: (ThemeMode) -> Unit,
    onRefresh: () -> Unit, onLogout: () -> Unit, limited: Boolean = false, syncSlot: @Composable () -> Unit = {}
) {
    val name = s.profile?.generatorName?.ifBlank { "مولدتي" } ?: "مولدتي"
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        BrandHeader(name)
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (s.settings.notice.isNotEmpty()) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Text(s.settings.notice, Modifier.padding(16.dp))
                }
            }
            if (limited) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.padding(18.dp)) {
                        Text("حساب محاسب", fontWeight = FontWeight.Bold)
                        Text("تعمل على بيانات صاحب المولدة: عرض المشتركين وإضافة الدفعات.", fontSize = 13.sp)
                    }
                }
            } else if (s.license.plan == "trial") {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.padding(18.dp)) {
                        Text("فترة التجربة المجانية", fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text("المتبقي ${s.license.daysLeft()} يوماً", color = MaterialTheme.colorScheme.secondary,
                            fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.padding(18.dp)) {
                        Text("اشتراكك فعّال", fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text("المتبقي ${s.license.daysLeft()} يوماً", color = MaterialTheme.colorScheme.secondary)
                    }
                }
            }

            var notes by remember { mutableStateOf<List<Note>>(emptyList()) }
            var showNotes by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { try { notes = api.notes() } catch (e: Exception) { } }
            val unread = notes.count { !it.read }
            OutlinedButton({ showNotes = true }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) {
                Text(if (unread > 0) "الإشعارات ($unread جديد)" else "الإشعارات")
            }
            val homeScope = rememberCoroutineScope()
            if (showNotes) NotesDialog(api, notes, homeScope, onUpdate = { notes = it }) { showNotes = false }
            syncSlot()

            Text("المظهر", fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(ThemeMode.SYSTEM to "تلقائي", ThemeMode.LIGHT to "فاتح", ThemeMode.DARK to "داكن").forEach { (m, label) ->
                    if (m == mode) Button({ onMode(m) }, shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors()) { Text(label) }
                    else OutlinedButton({ onMode(m) }, shape = RoundedCornerShape(12.dp)) { Text(label) }
                }
            }

            Spacer(Modifier.height(4.dp))
            Text("للتواصل والدعم", fontWeight = FontWeight.Bold)
            ContactButtons(s.settings)

            Spacer(Modifier.height(4.dp))
            var showPassword by remember { mutableStateOf(false) }
            OutlinedButton({ showPassword = true }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                Text("تغيير كلمة المرور")
            }
            if (showPassword) ChangePasswordDialog(api) { showPassword = false }

            Spacer(Modifier.height(8.dp))
            OutlinedButton(onRefresh, Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) { Text("تحديث") }
            TextButton(onLogout, Modifier.fillMaxWidth()) { Text("تسجيل الخروج") }

            var showDelete by remember { mutableStateOf(false) }
            var deleteError by remember { mutableStateOf("") }
            val deleteScope = rememberCoroutineScope()
            TextButton({ showDelete = true }, Modifier.fillMaxWidth()) {
                Text("حذف الحساب نهائياً", color = MaterialTheme.colorScheme.error)
            }
            if (showDelete) AlertDialog(
                onDismissRequest = { showDelete = false },
                title = { Text("حذف الحساب نهائياً") },
                text = {
                    Column {
                        Text("سيتم حذف حسابك وجميع بياناتك (المشتركين والديون والدفعات والمصروفات) ولا يمكن التراجع عن ذلك.")
                        if (deleteError.isNotEmpty()) Text(deleteError, color = MaterialTheme.colorScheme.error)
                    }
                },
                confirmButton = {
                    TextButton({
                        deleteScope.launch {
                            try { api.deleteMyAccount(); showDelete = false; onLogout() }
                            catch (e: Exception) { deleteError = "تعذّر حذف الحساب، حاول مرة أخرى" }
                        }
                    }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = { TextButton({ showDelete = false }) { Text("إلغاء") } }
            )
        }
    }
}

@Composable
fun ChangePasswordDialog(api: Api, onClose: () -> Unit) {
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var changed by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    if (done.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text("تم") },
            text = { Text(done) },
            confirmButton = { TextButton(onClose) { Text("حسناً") } }
        )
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
                        try { api.signOutOthers(); done = "تم تسجيل الخروج من باقي الأجهزة." }
                        catch (e: ApiException) { done = "تعذر تسجيل الخروج من باقي الأجهزة، حاول لاحقاً." }
                        busy = false
                    }
                }) { Text("نعم، سجّل خروج الباقي") }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = onClose) { Text("لا، أبقِ الباقي") }
            }
        )
        return
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("تغيير كلمة المرور") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(current, { current = it }, label = { Text("كلمة المرور الحالية") },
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
fun NotesDialog(
    api: Api, notes: List<Note>, scope: kotlinx.coroutines.CoroutineScope,
    onUpdate: (List<Note>) -> Unit, onClose: () -> Unit
) {
    val ctx = LocalContext.current
    val df = remember { java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", java.util.Locale.US) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("الإشعارات") },
        text = {
            if (notes.isEmpty()) Text("لا توجد إشعارات حالياً.")
            else Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                notes.forEach { n ->
                    Card(colors = CardDefaults.cardColors(
                        containerColor = if (n.read) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(n.title, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(4.dp))
                            Text(n.body)
                            Spacer(Modifier.height(4.dp))
                            Text(df.format(java.util.Date(n.at)), fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (n.link.isNotEmpty()) TextButton({ openLink(ctx, n.link) }) { Text("فتح الرابط") }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton({
                val unreadIds = notes.filter { !it.read }.map { it.id }
                scope.launch {
                    unreadIds.forEach { api.markRead(it) }
                    onUpdate(notes.map { it.copy(read = true) })
                }
                onClose()
            }) { Text("إغلاق") }
        }
    )
}
