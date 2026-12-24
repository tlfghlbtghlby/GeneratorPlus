package com.mawlida.plus

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private fun fmtCode(c: String) = c.chunked(4).joinToString("-")

/** Accountants as a full page: a card per accountant (name + details) and an add button at the bottom. */
@Composable
fun AccountantsPage(api: Api, book: Book, scope: CoroutineScope, onBack: () -> Unit) {
    var view by remember { mutableStateOf("list") } // list | add | detail
    var curId by remember { mutableStateOf("") }
    var links by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var totals by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var msg by remember { mutableStateOf("") }
    fun load() {
        scope.launch {
            try {
                val a = api.accountantLinks()
                links = (0 until a.length()).map { a.getJSONObject(it) }
                totals = api.collectedByAccountant()
                msg = ""
            } catch (e: Exception) { msg = "تعذر التحميل، تحقق من الاتصال" }
        }
    }
    LaunchedEffect(Unit) { load() }
    BackHandler { if (view == "list") onBack() else { view = "list"; load() } }

    val cur = links.firstOrNull { it.getString("accountant_id") == curId }
    when {
        view == "add" -> AccountantAddPage(api, book, scope, onBack = { view = "list" }) { id -> curId = id; view = "detail"; load() }
        view == "detail" && cur != null -> AccountantDetailPage(api, book, scope, cur, totals[curId] ?: 0L,
            onBack = { view = "list"; load() }, reload = { load() })
        else -> Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
            PageTop("المحاسبون", onBack)
            if (msg.isNotEmpty()) Text(msg, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            if (links.isEmpty() && msg.isEmpty()) Text("لا يوجد محاسبون بعد. أضف محاسباً ليدخل بالرمز أو برقم هاتفه وكلمة مرور.",
                Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                items(links, key = { it.getString("accountant_id") }) { o ->
                    val id = o.getString("accountant_id")
                    val on = o.optBoolean("active", true)
                    val inHand = book.walletRows(Me.owner).filter { it.acc == id }.sumOf { it.signed }
                    ActionCard("💼", o.optString("name") + if (on) "" else " (موقوف)",
                        "المحصَّل: ${money(totals[id] ?: 0L)} • في محفظته: ${money(inHand)}") { curId = id; view = "detail" }
                }
            }
            Button({ view = "add" }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(28.dp)) { Text("إضافة محاسب", fontSize = 17.sp) }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun CheckRow(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }, shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Checkbox(checked, { onChange(it) }, enabled = enabled)
        }
    }
}

@Composable
private fun PhoneField(value: String, onChange: (String) -> Unit) {
    val bad = value.isNotEmpty() && value.length != phoneLen(value)
    OutlinedTextField(value, { onChange(it.filter { c -> c.isDigit() }.let { d -> d.take(phoneLen(d)) }) }, Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp), label = { Text("رقم هاتف المحاسب") }, singleLine = true, isError = bad,
        supportingText = { Row(Modifier.fillMaxWidth()) {
            if (bad) Text(PHONE_RULE, Modifier.weight(1f), color = MaterialTheme.colorScheme.error, fontSize = 12.sp) else Spacer(Modifier.weight(1f))
            Text("${value.length}/${phoneLen(value)}")
        } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
}

@Composable
private fun PasswordFields(pw: String, pw2: String, onPw: (String) -> Unit, onPw2: (String) -> Unit) {
    var show by remember { mutableStateOf(false) }
    val tr = if (show) VisualTransformation.None else PasswordVisualTransformation()
    OutlinedTextField(pw, onPw, Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), label = { Text("كلمة السر") }, singleLine = true,
        visualTransformation = tr, trailingIcon = { TextButton({ show = !show }) { Text(if (show) "إخفاء" else "إظهار", fontSize = 12.sp) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
    OutlinedTextField(pw2, onPw2, Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), label = { Text("تأكيد كلمة السر") }, singleLine = true,
        visualTransformation = tr, isError = pw2.isNotEmpty() && pw != pw2,
        supportingText = if (pw2.isNotEmpty() && pw != pw2) ({ Text("كلمتا السر غير متطابقتين", color = MaterialTheme.colorScheme.error) }) else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
}

/** Same checks the server makes. Returns an error text or null. */
private fun checkPhonePass(phone: String, pw: String, pw2: String): String? = when {
    phone.isNotEmpty() && phone.length != phoneLen(phone) -> PHONE_RULE
    pw.isNotEmpty() && phone.isEmpty() -> "اكتب رقم الهاتف، فهو مع كلمة السر طريقة دخول المحاسب"
    pw.isNotEmpty() && pw.length < 8 -> "كلمة السر 8 أحرف أو أكثر"
    pw != pw2 -> "كلمتا السر غير متطابقتين"
    else -> null
}

@Composable
fun AccountantAddPage(api: Api, book: Book, scope: CoroutineScope, onBack: () -> Unit, onCreated: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var manager by remember { mutableStateOf(false) }
    var perms by remember { mutableStateOf(setOf("pay")) }
    var boards by remember { mutableStateOf(setOf<String>()) }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    BackHandler { onBack() }
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        PageTop("إضافة محاسب", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(name, { name = it.take(120) }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                label = { Text("اسم المحاسب") }, singleLine = true)
            PhoneField(phone) { phone = it }
            PasswordFields(pw, pw2, { pw = it }, { pw2 = it })
            Text("رقم الهاتف وكلمة السر إجباريان: يدخل بهما المحاسب من شاشة الحسابات المحفوظة، ويبقى رمزه متاحاً للدخول من الواجهة الأولى.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("صلاحيات المحاسب", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
            CheckRow("تفعيل كمدير (كل الصلاحيات)", manager) { manager = it }
            if (!manager) {
                if (book.boards.isNotEmpty()) {
                    Text("البوردات التي يراها (بلا تحديد = كلها)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    book.boards.forEach { bd -> CheckRow(bd.name, bd.id in boards) { v -> boards = if (v) boards + bd.id else boards - bd.id } }
                }
                ACC_PERMS.forEach { (k, label) -> CheckRow(label, k in perms) { v -> perms = if (v) perms + k else perms - k } }
            }
            if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))
        Button({
            val e = when {
                name.isBlank() -> "اكتب اسم المحاسب"
                phone.isEmpty() -> "اكتب رقم هاتف المحاسب، فهو إجباري"
                pw.isEmpty() -> "اكتب كلمة سر المحاسب، فهي إجبارية"
                else -> checkPhonePass(phone, pw, pw2)
            }
            if (e != null) { err = e; return@Button }
            busy = true; err = ""
            scope.launch {
                try {
                    val (id, _) = api.createAccountant(name.trim(), phone, pw, manager, if (manager) emptySet() else perms, if (manager) emptyList() else boards.toList())
                    onCreated(id)
                } catch (ex: Exception) { err = "تعذر إضافة المحاسب، تحقق من الاتصال والبيانات" }
                busy = false
            }
        }, Modifier.fillMaxWidth().height(54.dp), enabled = !busy, shape = RoundedCornerShape(28.dp)) { Text("إضافة محاسب", fontSize = 17.sp) }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
fun AccountantDetailPage(api: Api, book: Book, scope: CoroutineScope, o: JSONObject, collected: Long, onBack: () -> Unit, reload: () -> Unit) {
    val ctx = LocalContext.current
    val id = o.getString("accountant_id")
    var on by remember(id) { mutableStateOf(o.optBoolean("active", true)) }
    var pm by remember(id) { mutableStateOf(o.optJSONObject("perms") ?: JSONObject()) }
    var phone by remember(id) { mutableStateOf(o.optString("phone")) }
    var hasPw by remember(id) { mutableStateOf(o.optBoolean("has_password", false)) }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var code by remember(id) { mutableStateOf<String?>(null) }
    var msg by remember { mutableStateOf("") }
    var askDel by remember { mutableStateOf(false) }
    var askRot by remember { mutableStateOf(false) }
    val manager = pm.optBoolean("manager", false)
    val inHand = book.walletRows(Me.owner).filter { it.acc == id }.sumOf { it.signed }
    LaunchedEffect(id) { try { code = api.accountantCode(id) } catch (e: Exception) { } }
    BackHandler { onBack() }

    fun savePerms(np: JSONObject) {
        pm = np
        scope.launch { try { api.setAccountantPerms(id, np); msg = "" } catch (e: Exception) { msg = "تعذر حفظ الصلاحية" } }
    }

    if (askDel) AlertDialog(onDismissRequest = { askDel = false }, title = { Text("حذف المحاسب") },
        text = { Text("سيُحذف المحاسب ويفقد دخوله فوراً. تبقى دفعاته المسجلة كما هي. هل أنت متأكد؟") },
        confirmButton = { TextButton({
            askDel = false
            scope.launch { try { api.deleteAccountant(id); onBack() } catch (e: Exception) { msg = "تعذر الحذف" } }
        }) { Text("حذف", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ askDel = false }) { Text("إلغاء") } })
    if (askRot) AlertDialog(onDismissRequest = { askRot = false }, title = { Text("تغيير رمز المحاسب") },
        text = { Text("سيتوقف الرمز القديم ويُنشأ رمز جديد. هل تريد تسجيل خروج كل من دخل بالرمز القديم، أم إبقاءهم داخل التطبيق؟") },
        confirmButton = { TextButton({
            askRot = false
            scope.launch { try { code = api.rotateAccountantCode(id, true); msg = "تم تغيير الرمز وتسجيل خروج الجميع" } catch (e: Exception) { msg = "تعذر تغيير الرمز" } }
        }) { Text("تسجيل خروجهم") } },
        dismissButton = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TextButton({
                askRot = false
                scope.launch { try { code = api.rotateAccountantCode(id, false); msg = "تم تغيير الرمز وبقي الداخلون كما هم" } catch (e: Exception) { msg = "تعذر تغيير الرمز" } }
            }) { Text("إبقاؤهم") }
            TextButton({ askRot = false }) { Text("إلغاء") }
        } })

    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        PageTop(o.optString("name"), onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("المحصَّل: ${money(collected)} • في محفظته: ${money(inHand)}", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (msg.isNotEmpty()) Text(msg, color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)

            CheckRow("المحاسب فعّال", on) { v ->
                on = v
                scope.launch { try { api.setAccountantActive(id, v); msg = "" } catch (e: Exception) { on = !v; msg = "تعذر التحديث" } }
            }

            Text("الدخول", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
            PhoneField(phone) { phone = it }
            OutlinedButton({
                if (phone.isNotEmpty() && phone.length != phoneLen(phone)) { msg = PHONE_RULE; return@OutlinedButton }
                scope.launch { try { api.setAccountantPhone(id, phone); msg = "تم حفظ الرقم"; reload() } catch (e: Exception) { msg = "تعذر حفظ الرقم" } }
            }, Modifier.fillMaxWidth()) { Text("حفظ الرقم") }
            Text(if (hasPw) "كلمة السر مفعّلة: يدخل بالرقم وكلمة السر أو بالرمز. اكتب كلمة جديدة لتغييرها (يخرج من أجهزته)." else "بلا كلمة سر: يدخل بالرمز فقط. اكتب كلمة سر ليتمكن من الدخول برقم هاتفه.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            PasswordFields(pw, pw2, { pw = it }, { pw2 = it })
            OutlinedButton({
                val e = if (pw.isEmpty()) "اكتب كلمة السر" else checkPhonePass(phone, pw, pw2)
                if (e != null) { msg = e; return@OutlinedButton }
                scope.launch {
                    try { api.setAccountantPhone(id, phone); api.setAccountantPassword(id, pw); hasPw = true; pw = ""; pw2 = ""; msg = "تم تعيين كلمة السر"; reload() }
                    catch (ex: Exception) { msg = "تعذر تعيين كلمة السر" }
                }
            }, Modifier.fillMaxWidth()) { Text("تعيين كلمة السر") }

            Text("الصلاحيات", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
            CheckRow("تفعيل كمدير (كل الصلاحيات)", manager) { v ->
                val np = JSONObject(pm.toString()).put("manager", v)
                if (v) ACC_PERMS.forEach { np.put(it.first, true) }
                savePerms(np)
            }
            ACC_PERMS.forEach { (k, label) ->
                CheckRow(label, manager || pm.optBoolean(k, false), enabled = !manager) { v -> savePerms(JSONObject(pm.toString()).put(k, v)) }
            }
            if (!manager && book.boards.isNotEmpty()) {
                Text("البوردات التي يراها (بلا تحديد = كلها)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                val sel = pm.optJSONArray("boards")?.let { arr -> (0 until arr.length()).map { arr.getString(it) } } ?: emptyList()
                book.boards.forEach { bd ->
                    CheckRow(bd.name, bd.id in sel) { v ->
                        val ns = if (v) sel + bd.id else sel - bd.id
                        savePerms(JSONObject(pm.toString()).put("boards", JSONArray(ns)))
                    }
                }
            }

            Text("رمز الدخول", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
            val c = code
            Text(if (c == null) "جارٍ التحميل..." else fmtCode(c), fontWeight = FontWeight.Bold, fontSize = 18.sp, color = MaterialTheme.colorScheme.secondary)
            if (c != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({
                    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("code", c))
                    android.widget.Toast.makeText(ctx, "تم نسخ الرمز", android.widget.Toast.LENGTH_SHORT).show()
                }, Modifier.weight(1f)) { Text("نسخ الرمز", fontSize = 13.sp) }
                OutlinedButton({ shareText(ctx, "رمز دخولك كمحاسب في تطبيق مولدة بلس: ${fmtCode(c)}\nافتح التطبيق، اختر «أنا محاسب»، ثم «الرمز»، واكتب الرمز فقط. لا تشاركه مع أحد.") },
                    Modifier.weight(1f)) { Text("مشاركة", fontSize = 13.sp) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({
                    scope.launch { try { api.logoutAccountant(id); msg = "سُجّل خروجه من كل أجهزته، والرمز كما هو" } catch (e: Exception) { msg = "تعذر تسجيل الخروج" } }
                }, Modifier.weight(1f)) { Text("تسجيل خروج", fontSize = 13.sp) }
                OutlinedButton({ askRot = true }, Modifier.weight(1f)) { Text("تغيير الرمز", fontSize = 13.sp) }
            }
            OutlinedButton({ askDel = true }, Modifier.fillMaxWidth()) { Text("حذف المحاسب", color = MaterialTheme.colorScheme.error) }
            Text("تسجيل الدفعات وكل الصلاحيات تُفرض من الخادم نفسه، لا من واجهة المحاسب فقط. المدير وحده يستطيع الحذف، ولا يستطيع إدارة المحاسبين أو حذف الحساب.",
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
        }
    }
}
