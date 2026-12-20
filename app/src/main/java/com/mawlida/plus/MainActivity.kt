package com.mawlida.plus

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val Gold = Color(0xFFC8960C)
private val Scheme = lightColorScheme(
    primary = Color(0xFF0B5FA5), secondary = Gold, tertiary = Gold,
    secondaryContainer = Color(0xFFDCEAF8)
)

fun money(v: Double) = String.format(Locale.US, "%,.0f", v) + " د.ع"
fun num(v: Double) = if (v % 1.0 == 0.0) v.toLong().toString() else v.toString()

class Store(val api: Api, private val scope: CoroutineScope, private val toast: (String) -> Unit) {
    var stage by mutableStateOf("loading")
    var profile by mutableStateOf<Profile?>(null)
    var normalPrice by mutableStateOf(0.0)
    var goldPrice by mutableStateOf(0.0)
    var subs by mutableStateOf<List<Subscriber>>(emptyList())
    var paid by mutableStateOf<Map<String, Double>>(emptyMap())
    var owners by mutableStateOf<List<Profile>>(emptyList())
    var busy by mutableStateOf(false)
    val period: String = SimpleDateFormat("yyyy-MM", Locale.US).format(Date())

    fun due(s: Subscriber) = s.amps * (if (s.gold) goldPrice else normalPrice)

    fun run(after: (suspend () -> Unit)? = null, block: suspend () -> Unit) {
        scope.launch {
            busy = true
            try { block(); after?.invoke() } catch (e: Exception) { toast(e.message ?: "خطأ") }
            busy = false
        }
    }

    suspend fun loadAll() {
        profile = api.myProfile()
        val p = api.prices(); normalPrice = p.first; goldPrice = p.second
        refreshSubs()
        if (profile?.role == "admin") owners = api.owners()
        stage = "main"
    }

    suspend fun refreshSubs() {
        subs = api.subscribers()
        paid = api.paymentsOfPeriod(period).groupBy { it.subscriberId }.mapValues { e -> e.value.sumOf { it.amount } }
    }

    fun start() {
        scope.launch {
            if (api.restore()) {
                try { loadAll() } catch (e: Exception) { stage = "login" }
            } else stage = "login"
        }
    }

    fun login(id: String, pw: String) = run { api.login(id, pw); loadAll() }

    fun logout() {
        api.logout(); profile = null; subs = emptyList(); owners = emptyList(); stage = "login"
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val scope = rememberCoroutineScope()
            val store = remember {
                Store(Api(applicationContext), scope) { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
            }
            LaunchedEffect(Unit) { store.start() }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme(colorScheme = Scheme) {
                    Surface(Modifier.fillMaxSize()) {
                        when (store.stage) {
                            "loading" -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                            "login" -> LoginScreen(store)
                            else -> MainScreen(store)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LoginScreen(s: Store) {
    var id by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().padding(28.dp).imePadding(),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Default.Star, null, tint = Gold, modifier = Modifier.size(56.dp))
        Text("مولدة بلس", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary)
        Text("إدارة المشتركين والتسديد", color = Color.Gray)
        Spacer(Modifier.height(32.dp))
        OutlinedTextField(id, { id = it }, label = { Text("اسم المستخدم أو البريد الإلكتروني") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(pw, { pw = it }, label = { Text("كلمة المرور") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = { s.login(id, pw) }, enabled = !s.busy && id.isNotBlank() && pw.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(50.dp)
        ) { if (s.busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) else Text("تسجيل الدخول") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(s: Store) {
    var tab by remember { mutableIntStateOf(0) }
    val isAdmin = s.profile?.role == "admin"
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("مولدة بلس", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary, titleContentColor = Color.White)
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Default.Person, null) }, label = { Text("المشتركون") })
                NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Default.Settings, null) }, label = { Text("الإعدادات") })
                if (isAdmin) NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Default.Lock, null) }, label = { Text("الأدمن") })
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> SubscribersScreen(s)
                1 -> SettingsScreen(s)
                else -> AdminScreen(s)
            }
            if (s.busy) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
        }
    }
}

@Composable
fun SubscribersScreen(s: Store) {
    var q by remember { mutableStateOf("") }
    var form by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Subscriber?>(null) }
    var selected by remember { mutableStateOf<Subscriber?>(null) }
    val list = s.subs.filter { it.name.contains(q, true) || it.phone.contains(q) }
    val totalDue = s.subs.sumOf { s.due(it) }
    val totalPaid = s.subs.sumOf { s.paid[it.id] ?: 0.0 }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Card(Modifier.fillMaxWidth().padding(12.dp), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.secondaryContainer)) {
                Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Stat("المشتركون", s.subs.size.toString())
                    Stat("المطلوب", money(totalDue))
                    Stat("المسدد", money(totalPaid))
                    Stat("المتبقي", money((totalDue - totalPaid).coerceAtLeast(0.0)))
                }
            }
            OutlinedTextField(q, { q = it }, placeholder = { Text("بحث بالاسم أو الهاتف") },
                leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp))
            LazyColumn(contentPadding = PaddingValues(12.dp, 8.dp, 12.dp, 90.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (list.isEmpty()) item { Text("لا يوجد مشتركون بعد. اضغط + للإضافة.", color = Color.Gray, modifier = Modifier.padding(20.dp)) }
                items(list, key = { it.id }) { sub ->
                    val due = s.due(sub); val p = s.paid[sub.id] ?: 0.0
                    Card(Modifier.fillMaxWidth().clickableCard { selected = sub }) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(sub.name, fontWeight = FontWeight.Bold)
                                    if (sub.gold) { Spacer(Modifier.width(6.dp)); Icon(Icons.Default.Star, null, tint = Gold, modifier = Modifier.size(18.dp)) }
                                }
                                Text("${num(sub.amps)} أمبير • ${if (sub.gold) "ذهبي" else "عادي"}", color = Color.Gray)
                            }
                            val rest = due - p
                            Column(horizontalAlignment = Alignment.End) {
                                Text(money(due), fontWeight = FontWeight.Bold)
                                Text(if (rest <= 0) "مسدد ✓" else "متبقي ${money(rest)}",
                                    color = if (rest <= 0) Color(0xFF2E7D32) else Color(0xFFC62828))
                            }
                        }
                    }
                }
            }
        }
        FloatingActionButton(
            onClick = { editing = null; form = true },
            modifier = Modifier.align(Alignment.BottomStart).padding(16.dp)
        ) { Icon(Icons.Default.Add, "إضافة") }
    }

    if (form) SubscriberForm(editing, onDismiss = { form = false }) { name, phone, amps, gold ->
        form = false
        s.run { s.api.saveSubscriber(editing?.id, name, phone, amps, gold); s.refreshSubs() }
    }
    selected?.let { sub ->
        val cur = s.subs.find { it.id == sub.id }
        if (cur == null) selected = null else SubscriberDetails(s, cur, onClose = { selected = null },
            onEdit = { editing = cur; selected = null; form = true })
    }
}

@Composable
fun Modifier.clickableCard(onClick: () -> Unit): Modifier =
    this.then(Modifier.clickable(onClick = onClick))

@Composable
fun RowScope.Stat(label: String, value: String) {
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
        Text(label, color = Color.Gray, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
fun SubscriberForm(sub: Subscriber?, onDismiss: () -> Unit, onSave: (String, String, Double, Boolean) -> Unit) {
    var name by remember { mutableStateOf(sub?.name ?: "") }
    var phone by remember { mutableStateOf(sub?.phone ?: "") }
    var amps by remember { mutableStateOf(sub?.amps?.let { num(it) } ?: "") }
    var gold by remember { mutableStateOf(sub?.gold ?: false) }
    val a = amps.toDoubleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (sub == null) "إضافة مشترك" else "تعديل مشترك") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("الاسم") }, singleLine = true)
                OutlinedTextField(phone, { phone = it }, label = { Text("رقم الهاتف (اختياري)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                OutlinedTextField(amps, { amps = it }, label = { Text("عدد الأمبيرات") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!gold, { gold = false }, { Text("عادي") })
                    FilterChip(gold, { gold = true }, { Text("ذهبي") }, leadingIcon = { Icon(Icons.Default.Star, null, tint = Gold) })
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name.trim(), phone.trim(), a!!, gold) },
                enabled = name.isNotBlank() && a != null && a > 0) { Text("حفظ") }
        },
        dismissButton = { TextButton(onDismiss) { Text("إلغاء") } }
    )
}

@Composable
fun SubscriberDetails(s: Store, sub: Subscriber, onClose: () -> Unit, onEdit: () -> Unit) {
    var history by remember { mutableStateOf<List<Payment>>(emptyList()) }
    var paying by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val due = s.due(sub); val p = s.paid[sub.id] ?: 0.0
    LaunchedEffect(sub.id, p) { history = try { s.api.paymentsOf(sub.id) } catch (e: Exception) { emptyList() } }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(sub.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (sub.phone.isNotBlank()) Text("الهاتف: ${sub.phone}")
                Text("${num(sub.amps)} أمبير • ${if (sub.gold) "ذهبي" else "عادي"}")
                Text("مطلوب هذا الشهر: ${money(due)}")
                Text("المسدد: ${money(p)}")
                Text("المتبقي: ${money((due - p).coerceAtLeast(0.0))}", fontWeight = FontWeight.Bold)
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Text("آخر التسديدات", fontWeight = FontWeight.Bold)
                if (history.isEmpty()) Text("لا توجد تسديدات", color = Color.Gray)
                LazyColumn(Modifier.heightIn(max = 160.dp)) {
                    items(history, key = { it.id }) { h ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("${h.period} • ${money(h.amount)}", style = MaterialTheme.typography.bodySmall)
                            IconButton({ s.run { s.api.deletePayment(h.id); s.refreshSubs() } }) {
                                Icon(Icons.Default.Close, "حذف", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { Button({ paying = true }) { Text("تسديد") } },
        dismissButton = {
            Row {
                TextButton(onEdit) { Text("تعديل") }
                TextButton({ confirmDelete = true }) { Text("حذف", color = Color(0xFFC62828)) }
            }
        }
    )
    if (paying) PayDialog(s, sub, (due - p).coerceAtLeast(0.0)) { paying = false }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("حذف المشترك؟") }, text = { Text("سيتم حذف ${sub.name} وكل تسديداته نهائياً.") },
        confirmButton = { TextButton({ confirmDelete = false; onClose(); s.run { s.api.deleteSubscriber(sub.id); s.refreshSubs() } }) { Text("حذف") } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("إلغاء") } }
    )
}

@Composable
fun PayDialog(s: Store, sub: Subscriber, suggested: Double, onClose: () -> Unit) {
    var amount by remember { mutableStateOf(if (suggested > 0) num(suggested) else "") }
    var note by remember { mutableStateOf("") }
    val a = amount.toDoubleOrNull()
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("تسديد - ${sub.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("الشهر: ${s.period}", color = Color.Gray)
                OutlinedTextField(amount, { amount = it }, label = { Text("المبلغ") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(note, { note = it }, label = { Text("ملاحظة (اختياري)") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(enabled = a != null && a > 0, onClick = {
                onClose(); s.run { s.api.addPayment(sub.id, a!!, s.period, note.trim()); s.refreshSubs() }
            }) { Text("تأكيد") }
        },
        dismissButton = { TextButton(onClose) { Text("إلغاء") } }
    )
}

@Composable
fun SettingsScreen(s: Store) {
    var normal by remember(s.normalPrice) { mutableStateOf(num(s.normalPrice)) }
    var gold by remember(s.goldPrice) { mutableStateOf(num(s.goldPrice)) }
    val n = normal.toDoubleOrNull(); val g = gold.toDoubleOrNull()
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("أسعار الأمبير (شهرياً)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        OutlinedTextField(normal, { normal = it }, label = { Text("سعر الأمبير العادي") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        OutlinedTextField(gold, { gold = it }, label = { Text("سعر الأمبير الذهبي") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        Button(
            onClick = { s.run { s.api.savePrices(n!!, g!!); s.normalPrice = n; s.goldPrice = g } },
            enabled = n != null && g != null && !s.busy, modifier = Modifier.fillMaxWidth()
        ) { Text("حفظ الأسعار") }
        Spacer(Modifier.weight(1f))
        Text("الحساب: ${s.profile?.email ?: ""}", color = Color.Gray)
        OutlinedButton({ s.logout() }, Modifier.fillMaxWidth()) { Text("تسجيل الخروج") }
    }
}

@Composable
fun AdminScreen(s: Store) {
    var adding by remember { mutableStateOf(false) }
    var resetFor by remember { mutableStateOf<Profile?>(null) }
    var deleteFor by remember { mutableStateOf<Profile?>(null) }
    val reload: suspend () -> Unit = { s.owners = s.api.owners() }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(12.dp, 12.dp, 12.dp, 90.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text("حسابات أصحاب المولدات", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
            if (s.owners.isEmpty()) item { Text("لا توجد حسابات. اضغط + لإنشاء حساب.", color = Color.Gray) }
            items(s.owners, key = { it.id }) { o ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(o.fullName.ifBlank { o.username.ifBlank { o.email } }, fontWeight = FontWeight.Bold)
                                Text(o.email, color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                                if (o.username.isNotBlank()) Text("المستخدم: ${o.username}", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(o.active, { v ->
                                s.run(reload) { s.api.admin(JSONObject().put("action", "set_active").put("id", o.id).put("active", v)) }
                            })
                        }
                        Row {
                            TextButton({ resetFor = o }) { Text("كلمة مرور جديدة") }
                            TextButton({ deleteFor = o }) { Text("حذف", color = Color(0xFFC62828)) }
                        }
                    }
                }
            }
        }
        FloatingActionButton({ adding = true }, Modifier.align(Alignment.BottomStart).padding(16.dp)) { Icon(Icons.Default.Add, "إضافة") }
    }

    if (adding) {
        var email by remember { mutableStateOf("") }; var user by remember { mutableStateOf("") }
        var name by remember { mutableStateOf("") }; var pw by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { adding = false }, title = { Text("حساب صاحب مولدة") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("الاسم") }, singleLine = true)
                    OutlinedTextField(user, { user = it }, label = { Text("اسم المستخدم") }, singleLine = true)
                    OutlinedTextField(email, { email = it }, label = { Text("البريد الإلكتروني") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                    OutlinedTextField(pw, { pw = it }, label = { Text("كلمة المرور (6 أحرف فأكثر)") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(enabled = email.contains("@") && pw.length >= 6, onClick = {
                    adding = false
                    s.run(reload) { s.api.admin(JSONObject().put("action", "create").put("email", email.trim())
                        .put("password", pw).put("username", user.trim()).put("full_name", name.trim())) }
                }) { Text("إنشاء") }
            },
            dismissButton = { TextButton({ adding = false }) { Text("إلغاء") } }
        )
    }
    resetFor?.let { o ->
        var pw by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { resetFor = null }, title = { Text("كلمة مرور جديدة") },
            text = { OutlinedTextField(pw, { pw = it }, label = { Text("كلمة المرور") }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = pw.length >= 6, onClick = {
                    resetFor = null
                    s.run { s.api.admin(JSONObject().put("action", "reset_password").put("id", o.id).put("password", pw)) }
                }) { Text("حفظ") }
            },
            dismissButton = { TextButton({ resetFor = null }) { Text("إلغاء") } }
        )
    }
    deleteFor?.let { o ->
        AlertDialog(
            onDismissRequest = { deleteFor = null }, title = { Text("حذف الحساب؟") },
            text = { Text("سيتم حذف ${o.email} وكل مشتركيه وبياناته نهائياً.") },
            confirmButton = {
                TextButton({ deleteFor = null; s.run(reload) { s.api.admin(JSONObject().put("action", "delete").put("id", o.id)) } }) { Text("حذف") }
            },
            dismissButton = { TextButton({ deleteFor = null }) { Text("إلغاء") } }
        )
    }
}
