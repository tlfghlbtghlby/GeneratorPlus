package com.mawlida.plus

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.ClipboardManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** Small per-device settings (never uploaded). */
object LocalPrefs {
    private fun sp(c: Context) = c.getSharedPreferences("gp_local", Context.MODE_PRIVATE)
    const val DEFAULT_TEMPLATE = "السلام عليكم {الاسم}، نذكّرك بأن المتبقي عليك {المبلغ} عن شهر {الشهر}. شكراً لك."
    fun template(c: Context) = sp(c).getString("wa_template", DEFAULT_TEMPLATE) ?: DEFAULT_TEMPLATE
    fun setTemplate(c: Context, v: String) = sp(c).edit().putString("wa_template", v).apply()
    fun paper(c: Context) = sp(c).getString("paper", "58") ?: "58"
    fun setPaper(c: Context, v: String) = sp(c).edit().putString("paper", v).apply()
    fun receiptTitle(c: Context) = sp(c).getString("receipt_title", "") ?: ""
    fun setReceiptTitle(c: Context, v: String) = sp(c).edit().putString("receipt_title", v).apply()
    fun guardOn(c: Context) = sp(c).getBoolean("guard", false)
    fun setGuard(c: Context, v: Boolean) = sp(c).edit().putBoolean("guard", v).apply()
    fun printer(c: Context) = sp(c).getString("printer", "") ?: ""
    fun setPrinter(c: Context, v: String) = sp(c).edit().putString("printer", v).apply()
    fun getLog(c: Context) = sp(c).getString("act_log", "[]") ?: "[]"
    fun setLog(c: Context, v: String) = sp(c).edit().putString("act_log", v).apply()
    fun receiptFooter(c: Context) = sp(c).getString("receipt_footer", "شكراً لكم") ?: ""
    fun setReceiptFooter(c: Context, v: String) = sp(c).edit().putString("receipt_footer", v).apply()
}

fun reminderText(c: Context, name: String, amount: String, month: String) =
    LocalPrefs.template(c).replace("{الاسم}", name).replace("{المبلغ}", amount).replace("{الشهر}", month)

@SuppressLint("MissingPermission")
@Composable
fun ToolsSection(book: Book, api: Api, dao: AppDao, scope: CoroutineScope) {
    val ctx = LocalContext.current
    var dlg by remember { mutableStateOf("") }
    Text("الأدوات والإعدادات", fontWeight = FontWeight.Bold)
    var guardOn by remember { mutableStateOf(LocalPrefs.guardOn(ctx)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("طلب البصمة أو قفل الشاشة قبل الحذف", Modifier.weight(1f))
        Switch(guardOn, { guardOn = it; LocalPrefs.setGuard(ctx, it) })
    }
    listOf("tpl" to "رسالة تذكير واتساب", "printer" to "إعدادات الطابعة والوصل", "acc" to "المحاسبون",
        "log" to "سجل النشاط", "backup" to "نسخة احتياطية واستعادة", "about" to "حول التطبيق").forEach { (k, t) ->
        OutlinedButton({ dlg = k }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) { Text(t) }
    }
    when (dlg) {
        "acc" -> AccountantsDialog(api, scope) { dlg = "" }
        "log" -> {
            val rows = remember { ActLog.all(ctx) }
            AlertDialog(onDismissRequest = { dlg = "" }, title = { Text("سجل النشاط") },
                text = {
                    if (rows.isEmpty()) Text("لا توجد عمليات مسجلة بعد")
                    else LazyColumn(Modifier.heightIn(max = 380.dp)) {
                        items(rows) { (t, x) ->
                            Column(Modifier.padding(vertical = 4.dp)) {
                                Text(x, fontSize = 14.sp)
                                Text(java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", java.util.Locale.US).format(t), fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }, confirmButton = { TextButton({ dlg = "" }) { Text("إغلاق") } })
        }
        "tpl" -> {
            var v by remember { mutableStateOf(LocalPrefs.template(ctx)) }
            AlertDialog(onDismissRequest = { dlg = "" }, title = { Text("رسالة التذكير") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("استخدم {الاسم} و{المبلغ} و{الشهر} وسيتم استبدالها تلقائياً.", fontSize = 13.sp)
                        OutlinedTextField(v, { v = it }, Modifier.fillMaxWidth(), minLines = 3)
                    }
                },
                confirmButton = { TextButton({ LocalPrefs.setTemplate(ctx, v.ifBlank { LocalPrefs.DEFAULT_TEMPLATE }); dlg = "" }) { Text("حفظ") } },
                dismissButton = { TextButton({ v = LocalPrefs.DEFAULT_TEMPLATE }) { Text("الافتراضي") } })
        }
        "printer" -> {
            var paper by remember { mutableStateOf(LocalPrefs.paper(ctx)) }
            var title by remember { mutableStateOf(LocalPrefs.receiptTitle(ctx)) }
            var foot by remember { mutableStateOf(LocalPrefs.receiptFooter(ctx)) }
            AlertDialog(onDismissRequest = { dlg = "" }, title = { Text("الطابعة والوصل") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("58", "80").forEach { p ->
                                if (paper == p) Button({ paper = p }) { Text("$p ملم") } else OutlinedButton({ paper = p }) { Text("$p ملم") }
                            }
                        }
                        OutlinedTextField(title, { title = it }, label = { Text("عنوان الوصل") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(foot, { foot = it }, label = { Text("ذيل الوصل") }, modifier = Modifier.fillMaxWidth())
                        var devs by remember { mutableStateOf(pairedPrinters()) }
                        var status by remember { mutableStateOf("") }
                        var sel by remember { mutableStateOf(LocalPrefs.printer(ctx)) }
                        val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { devs = pairedPrinters() }
                        OutlinedButton({
                            if (Build.VERSION.SDK_INT >= 31) perm.launch(Manifest.permission.BLUETOOTH_CONNECT) else devs = pairedPrinters()
                        }, Modifier.fillMaxWidth()) { Text("بحث عن الطابعات المقترنة") }
                        devs.forEach { d ->
                            val nm = try { d.name ?: d.address } catch (e: Exception) { d.address }
                            if (sel == d.address) Button({ }, Modifier.fillMaxWidth()) { Text(nm) }
                            else OutlinedButton({ sel = d.address; LocalPrefs.setPrinter(ctx, d.address) }, Modifier.fillMaxWidth()) { Text(nm) }
                        }
                        OutlinedButton({
                            LocalPrefs.setPaper(ctx, paper); LocalPrefs.setReceiptTitle(ctx, title); LocalPrefs.setReceiptFooter(ctx, foot)
                            scope.launch { status = printText(ctx, receiptText(ctx, "مولدة بلس", "اسم تجريبي", "10,000", "تجربة")) }
                        }, Modifier.fillMaxWidth()) { Text("طباعة تجريبية") }
                        if (status.isNotEmpty()) Text(status, fontSize = 13.sp)
                        Text("اقرن الطابعة أولاً من إعدادات بلوتوث الهاتف ثم اخترها هنا.", fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                confirmButton = { TextButton({
                    LocalPrefs.setPaper(ctx, paper); LocalPrefs.setReceiptTitle(ctx, title); LocalPrefs.setReceiptFooter(ctx, foot); dlg = ""
                }) { Text("حفظ") } },
                dismissButton = { TextButton({ dlg = "" }) { Text("إلغاء") } })
        }
        "backup" -> {
            var msg by remember { mutableStateOf("") }
            AlertDialog(onDismissRequest = { dlg = "" }, title = { Text("نسخة احتياطية") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("أنشئ نسخة وأرسلها لنفسك. للاستعادة: انسخ نص النسخة ثم اضغط استعادة (لا تتأثر بياناتك الحالية، تُضاف المفقودة فقط).", fontSize = 13.sp)
                        if (msg.isNotEmpty()) Text(msg, fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                    }
                },
                confirmButton = { TextButton({
                    val j = JSONObject()
                    j.put("v", 1)
                    j.put("types", JSONArray(book.types.map { JSONObject().put("id", it.id).put("name", it.name).put("price", it.ampPrice) }))
                    j.put("subs", JSONArray(book.subs.map { JSONObject().put("id", it.id).put("serial", it.serial).put("name", it.name)
                        .put("phone", it.phone).put("amps", it.amps).put("type", it.typeId).put("note", it.note).put("c", it.createdAt) }))
                    j.put("pays", JSONArray(book.pays.map { JSONObject().put("id", it.id).put("sub", it.subscriberId)
                        .put("amount", it.amount).put("month", it.month).put("note", it.note).put("c", it.createdAt) }))
                    j.put("res", JSONArray(book.res.map { JSONObject().put("id", it.id).put("kind", it.kind).put("amount", it.amount)
                        .put("month", it.month).put("note", it.note).put("c", it.createdAt) }))
                    j.put("wal", JSONArray(book.wallet.map { JSONObject().put("id", it.id).put("kind", it.kind).put("amount", it.amount)
                        .put("note", it.note).put("c", it.createdAt) }))
                    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, j.toString())
                        .putExtra(Intent.EXTRA_SUBJECT, "نسخة مولدة بلس")
                    ctx.startActivity(Intent.createChooser(i, "حفظ النسخة").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    ActLog.add(ctx, "إنشاء نسخة احتياطية")
                }) { Text("إنشاء ومشاركة") } },
                dismissButton = { Row {
                    TextButton({
                        scope.launch {
                            msg = try {
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val t = cm.primaryClip?.getItemAt(0)?.text?.toString() ?: ""
                                restoreBackup(ctx, dao, JSONObject(t)).also { ActLog.add(ctx, "استعادة نسخة: $it") }
                            } catch (e: Exception) { "النص المنسوخ ليس نسخة صالحة" }
                        }
                    }) { Text("استعادة من المنسوخ") }
                    TextButton({ dlg = "" }) { Text("إغلاق") }
                } })
        }
        "about" -> AlertDialog(onDismissRequest = { dlg = "" }, title = { Text("مولدة بلس") },
            text = { Text("تطبيق لإدارة المولدة: المشتركون والمستحقات والمصروفات والمحفظة، ويعمل دون إنترنت ويزامن تلقائياً.") },
            confirmButton = { TextButton({ dlg = "" }) { Text("حسناً") } })
    }
}


/** Local activity log (latest 150 actions, kept on this device). */
object ActLog {
    fun add(c: Context, text: String) {
        try {
            val arr = JSONArray(LocalPrefs.getLog(c))
            val o = JSONObject().put("t", System.currentTimeMillis()).put("x", text)
            val out = JSONArray().put(o)
            for (i in 0 until minOf(arr.length(), 149)) out.put(arr.get(i))
            LocalPrefs.setLog(c, out.toString())
        } catch (e: Exception) { }
    }
    fun all(c: Context): List<Pair<Long, String>> = try {
        val a = JSONArray(LocalPrefs.getLog(c)); (0 until a.length()).map { a.getJSONObject(it).let { o -> o.getLong("t") to o.getString("x") } }
    } catch (e: Exception) { emptyList() }
}

/** Asks for fingerprint / screen lock before a critical delete, when the owner turned that on. */
fun guard(ctx: Context, title: String, action: () -> Unit) {
    val act = ctx as? FragmentActivity
    if (act == null || !LocalPrefs.guardOn(ctx)) { action(); return }
    val auth = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    if (BiometricManager.from(ctx).canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) { action(); return }
    val prompt = BiometricPrompt(act, ContextCompat.getMainExecutor(ctx), object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { action() }
    })
    prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title).setSubtitle("أكّد هويتك لإتمام الحذف")
        .setAllowedAuthenticators(auth).build())
}

// ---------- Bluetooth receipt printing (ESC/POS over SPP) ----------

@SuppressLint("MissingPermission")
fun pairedPrinters(): List<BluetoothDevice> = try {
    BluetoothAdapter.getDefaultAdapter()?.bondedDevices?.toList() ?: emptyList()
} catch (e: Exception) { emptyList() }

@SuppressLint("MissingPermission")
suspend fun printText(ctx: Context, text: String): String = withContext(Dispatchers.IO) {
    val addr = LocalPrefs.printer(ctx)
    if (addr.isEmpty()) return@withContext "اختر الطابعة أولاً من إعدادات الطابعة"
    try {
        val dev = BluetoothAdapter.getDefaultAdapter()?.getRemoteDevice(addr) ?: return@withContext "البلوتوث غير متاح"
        val sock = dev.createRfcommSocketToServiceRecord(UUID.fromString("00001101-0000-1000-8000-00805F9B34FB"))
        sock.connect()
        sock.outputStream.use { o ->
            o.write(byteArrayOf(0x1B, 0x40))
            o.write(byteArrayOf(0x1B, 0x74, 22)) // Arabic code page (CP864 on most printers)
            o.write(text.toByteArray(charset("Cp864")))
            o.write("\n\n\n".toByteArray())
            o.flush()
        }
        sock.close()
        "تمت الطباعة"
    } catch (e: Exception) { "تعذرت الطباعة، تأكد من تشغيل الطابعة وإقرانها" }
}

fun receiptText(ctx: Context, shop: String, name: String, amount: String, month: String): String {
    val title = LocalPrefs.receiptTitle(ctx).ifBlank { shop }
    val w = if (LocalPrefs.paper(ctx) == "80") 48 else 32
    val line = "-".repeat(w)
    return "$title\n$line\nالمشترك: $name\nالشهر: $month\nالمبلغ: $amount\n$line\n${LocalPrefs.receiptFooter(ctx)}\n"
}

// ---------- accountants (list kept in the owner's account) ----------

@Composable
fun AccountantsDialog(api: Api, scope: CoroutineScope, onClose: () -> Unit) {
    var list by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    fun load() = scope.launch {
        try {
            val a = api.pull("accountants", null, 0, 200)
            list = (0 until a.length()).map { a.getJSONObject(it) }.filter { it.isNull("deleted_at") }
        } catch (e: Exception) { msg = "تعذر التحميل، تحقق من الاتصال" }
    }
    LaunchedEffect(Unit) { load() }
    AlertDialog(onDismissRequest = onClose, title = { Text("المحاسبون") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("الاسم") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(phone, { phone = it }, label = { Text("الهاتف") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Button({
                    if (name.isBlank()) { msg = "اكتب الاسم"; return@Button }
                    scope.launch {
                        try {
                            api.insertRow("accountants", JSONObject().put("id", UUID.randomUUID().toString()).put("owner_id", api.userId)
                                .put("name", name.trim()).put("phone", phone.trim()))
                            name = ""; phone = ""; msg = ""; load()
                        } catch (e: Exception) { msg = "تعذرت الإضافة، تحقق من الاتصال" }
                    }
                }, Modifier.fillMaxWidth()) { Text("إضافة محاسب") }
                if (msg.isNotEmpty()) Text(msg, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                LazyColumn(Modifier.heightIn(max = 220.dp)) {
                    items(list) { o ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(o.optString("name"), fontWeight = FontWeight.Bold)
                                Text(o.optString("phone"), fontSize = 12.sp)
                            }
                            TextButton({
                                scope.launch {
                                    try {
                                        api.patchRow("accountants", o.getString("id"),
                                            JSONObject().put("deleted_at", java.time.Instant.now().toString())); load()
                                    } catch (e: Exception) { msg = "تعذر الحذف" }
                                }
                            }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text("إغلاق") } })
}

/** Adds back anything from a backup that is missing here; never overwrites existing rows. */
suspend fun restoreBackup(ctx: Context, dao: AppDao, j: JSONObject): String {
    val now = System.currentTimeMillis()
    var n = 0
    val ex = dao.existingIdsList().toSet()
    fun arr(k: String) = j.optJSONArray(k) ?: JSONArray()
    for (i in 0 until arr("types").length()) arr("types").getJSONObject(i).let { o ->
        if (o.getString("id") !in ex) { dao.put(SubTypeE(o.getString("id"), o.getString("name"), o.optLong("price"), now, null, true)); n++ } }
    for (i in 0 until arr("subs").length()) arr("subs").getJSONObject(i).let { o ->
        if (o.getString("id") !in ex) { dao.put(SubscriberE(o.getString("id"), o.optInt("serial"), o.getString("name"), o.optString("phone"),
            o.optInt("amps"), o.optString("type"), o.optString("note"), o.optLong("c", now), now, null, true)); n++ } }
    for (i in 0 until arr("pays").length()) arr("pays").getJSONObject(i).let { o ->
        if (o.getString("id") !in ex) { dao.put(PaymentE(o.getString("id"), o.getString("sub"), o.getLong("amount"), o.getString("month"),
            o.optString("note"), o.optLong("c", now), now, null, true)); n++ } }
    for (i in 0 until arr("res").length()) arr("res").getJSONObject(i).let { o ->
        if (o.getString("id") !in ex) { dao.put(ResourceE(o.getString("id"), o.getString("kind"), o.getLong("amount"), o.getString("month"),
            o.optString("note"), o.optLong("c", now), now, null, true)); n++ } }
    for (i in 0 until arr("wal").length()) arr("wal").getJSONObject(i).let { o ->
        if (o.getString("id") !in ex) { dao.put(WalletE(o.getString("id"), o.getString("kind"), o.getLong("amount"),
            o.optString("note"), o.optLong("c", now), now, null, true)); n++ } }
    return if (n == 0) "لا يوجد جديد للاستعادة" else "تمت استعادة $n عنصر"
}
