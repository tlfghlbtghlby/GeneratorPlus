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
    /**
     * Values that belong to one account (its log, generator and accountant names, receipt texts) must never show up for another account
     * that signs in on the same phone. The first account to use this phone keeps what it already has.
     */
    fun bindUser(c: Context, uid: String) {
        if (uid.isEmpty()) return
        val prev = sp(c).getString("bound_uid", "") ?: ""
        val e = sp(c).edit()
        if (prev.isNotEmpty() && prev != uid) {
            listOf("act_log", "gen_name", "acc_name", "receipt_title", "receipt_footer", "wa_template", "wa_pay_template").forEach { e.remove(it) }
        }
        e.putString("bound_uid", uid).apply()
    }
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
    fun serviceInterval(c: Context) = sp(c).getInt("service_hours", 100)
    fun setServiceInterval(c: Context, v: Int) = sp(c).edit().putInt("service_hours", v).apply()
    fun receiptFooter(c: Context) = sp(c).getString("receipt_footer", "شكراً لكم") ?: ""
    fun setReceiptFooter(c: Context, v: String) = sp(c).edit().putString("receipt_footer", v).apply()
    fun gen(c: Context) = sp(c).getString("gen_name", "") ?: ""
    fun setGen(c: Context, v: String) = sp(c).edit().putString("gen_name", v).apply()
    fun accName(c: Context) = sp(c).getString("acc_name", "") ?: ""
    fun setAccName(c: Context, v: String) = sp(c).edit().putString("acc_name", v).apply()
    fun autoSync(c: Context) = sp(c).getBoolean("auto_sync", true)
    fun setAutoSync(c: Context, v: Boolean) = sp(c).edit().putBoolean("auto_sync", v).apply()
    /** When on, a subscriber's credit balance is taken off his debt (the credit ledger itself is never touched). */
    fun creditNet(c: Context) = sp(c).getBoolean("credit_net", false)
    fun setCreditNet(c: Context, v: Boolean) = sp(c).edit().putBoolean("credit_net", v).apply()
    /** On by default as soon as a printer has been chosen, until the owner switches it off (or on) explicitly. */
    fun autoPrint(c: Context) = if (sp(c).contains("auto_print")) sp(c).getBoolean("auto_print", false) else printer(c).isNotEmpty()
    fun setAutoPrint(c: Context, v: Boolean) = sp(c).edit().putBoolean("auto_print", v).apply()
    fun waOn(c: Context) = sp(c).getBoolean("wa_on", true)
    fun setWaOn(c: Context, v: Boolean) = sp(c).edit().putBoolean("wa_on", v).apply()
    const val DEFAULT_PAY_TEMPLATE = "السلام عليكم {الاسم}، استلمنا منك {المبلغ} عن شهر {الشهر}. المتبقي عليك {المتبقي}. شكراً لك."
    fun waAfterPay(c: Context) = sp(c).getBoolean("wa_after_pay", false)
    fun setWaAfterPay(c: Context, v: Boolean) = sp(c).edit().putBoolean("wa_after_pay", v).apply()
    fun payTemplate(c: Context) = sp(c).getString("wa_pay_template", DEFAULT_PAY_TEMPLATE) ?: DEFAULT_PAY_TEMPLATE
    fun setPayTemplate(c: Context, v: String) = sp(c).edit().putString("wa_pay_template", v).apply()
    /** Which lines the receipt prints (all on by default). */
    fun rf(c: Context, k: String) = sp(c).getBoolean("rf_$k", true)
    fun setRf(c: Context, k: String, v: Boolean) = sp(c).edit().putBoolean("rf_$k", v).apply()
    /** A short id that stays the same on this phone; printed on receipts so each device can be told apart. */
    fun deviceId(c: Context): String {
        sp(c).getString("device_id", null)?.let { return it }
        val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
        val r = java.util.Random()
        val id = (1..12).map { chars[r.nextInt(chars.length)] }.joinToString("")
        sp(c).edit().putString("device_id", id).apply()
        return id
    }
}

const val STATEMENT_URL = "https://generatorplus-statement.vercel.app/s?t="

/** Statement link of a subscriber. It carries the owner id so the page can find the owner's own cloud; old links without it keep working. */
fun statementLink(token: String): String = STATEMENT_URL + token + (if (Me.owner.matches(Regex("[0-9a-fA-F-]{36}"))) "&o=" + Me.owner else "")

fun shareText(ctx: Context, text: String) {
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "مشاركة")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

fun reminderText(c: Context, name: String, amount: String, month: String) =
    LocalPrefs.template(c).replace("{الاسم}", name).replace("{المبلغ}", amount).replace("{الشهر}", month)

@SuppressLint("MissingPermission")
@Composable
fun ToolDialogs(dlg: String, setDlg: (String) -> Unit, book: Book, api: Api, dao: AppDao, scope: CoroutineScope) {
    val ctx = LocalContext.current
    when (dlg) {
        "acc" -> AccountantsDialog(api, dao, book, scope) { setDlg("") }
        "log" -> {
            val rows = remember { ActLog.all(ctx) }
            AlertDialog(scroll = false, onDismissRequest = { setDlg("") }, title = { Text("سجل النشاط") },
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
                }, confirmButton = { TextButton({ setDlg("") }) { Text("إغلاق") } })
        }
        "tpl" -> {
            var v by remember { mutableStateOf(LocalPrefs.template(ctx)) }
            AlertDialog(onDismissRequest = { setDlg("") }, title = { Text("رسالة التذكير") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("استخدم {الاسم} و{المبلغ} و{الشهر} وسيتم استبدالها تلقائياً.", fontSize = 13.sp)
                        OutlinedTextField(v, { v = it }, Modifier.fillMaxWidth(), minLines = 3)
                    }
                },
                confirmButton = { TextButton({ LocalPrefs.setTemplate(ctx, v.ifBlank { LocalPrefs.DEFAULT_TEMPLATE }); setDlg("") }) { Text("حفظ") } },
                dismissButton = { TextButton({ v = LocalPrefs.DEFAULT_TEMPLATE }) { Text("الافتراضي") } })
        }
        "printer" -> {
            var paper by remember { mutableStateOf(LocalPrefs.paper(ctx)) }
            var title by remember { mutableStateOf(LocalPrefs.receiptTitle(ctx)) }
            var foot by remember { mutableStateOf(LocalPrefs.receiptFooter(ctx)) }
            AlertDialog(onDismissRequest = { setDlg("") }, title = { Text("الطابعة والوصل") },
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
                        OutlinedButton({
                            if (Build.VERSION.SDK_INT >= 31 &&
                                ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                                (ctx as? android.app.Activity)?.requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 102)
                                status = "اسمح بالإذن ثم اضغط «بحث» مرة ثانية"
                            } else { devs = pairedPrinters(); status = "" }
                        }, Modifier.fillMaxWidth()) { Text("بحث عن الطابعات المقترنة") }
                        devs.forEach { d ->
                            val nm = try { d.name ?: d.address } catch (e: Exception) { d.address }
                            if (sel == d.address) Button({ }, Modifier.fillMaxWidth()) { Text(nm) }
                            else OutlinedButton({ sel = d.address; LocalPrefs.setPrinter(ctx, d.address) }, Modifier.fillMaxWidth()) { Text(nm) }
                        }
                        OutlinedButton({
                            LocalPrefs.setPaper(ctx, paper); LocalPrefs.setReceiptTitle(ctx, title); LocalPrefs.setReceiptFooter(ctx, foot)
                            scope.launch { status = printText(ctx, receiptText(ctx, "مولدة+", "اسم تجريبي", "10,000", "تجربة")) }
                        }, Modifier.fillMaxWidth()) { Text("طباعة تجريبية") }
                        if (status.isNotEmpty()) Text(status, fontSize = 13.sp)
                        Text("اقرن الطابعة أولاً من إعدادات بلوتوث الهاتف ثم اخترها هنا.", fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                confirmButton = { TextButton({
                    LocalPrefs.setPaper(ctx, paper); LocalPrefs.setReceiptTitle(ctx, title); LocalPrefs.setReceiptFooter(ctx, foot); setDlg("")
                }) { Text("حفظ") } },
                dismissButton = { TextButton({ setDlg("") }) { Text("إلغاء") } })
        }
        "backup" -> {
            var msg by remember { mutableStateOf("") }
            AlertDialog(onDismissRequest = { setDlg("") }, title = { Text("نسخة احتياطية") },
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
                        .putExtra(Intent.EXTRA_SUBJECT, "نسخة مولدة+")
                    ctx.startActivity(Intent.createChooser(i, "حفظ النسخة").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    ActLog.add(ctx, "إنشاء نسخة احتياطية")
                }) { Text("إنشاء ومشاركة") } },
                dismissButton = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton({
                        scope.launch {
                            msg = try {
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val t = cm.primaryClip?.getItemAt(0)?.text?.toString() ?: ""
                                restoreBackup(ctx, dao, JSONObject(t)).also { ActLog.add(ctx, "استعادة نسخة: $it") }
                            } catch (e: Exception) { "النص المنسوخ ليس نسخة صالحة" }
                        }
                    }) { Text("استعادة من المنسوخ") }
                    TextButton({ setDlg("") }) { Text("إغلاق") }
                } })
        }
        "about" -> AlertDialog(onDismissRequest = { setDlg("") }, title = { Text("مولدة+") },
            text = { Text("تطبيق لإدارة المولدة: المشتركون والمستحقات والمصروفات والمحفظة، ويعمل دون إنترنت ويزامن تلقائياً.") },
            confirmButton = { TextButton({ setDlg("") }) { Text("حسناً") } })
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

/** The app draws the receipt itself (Arabic text, boxes and the QR code) as a picture; the printer only prints that picture. */
fun renderReceipt(ctx: Context, text: String, qr: String?, widthDots: Int): android.graphics.Bitmap {
    val pad = 12
    val innerW = widthDots - pad * 2
    val base = if (widthDots >= 560) 28f else 24f
    val normal = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.BLACK; textSize = base }
    val bold = android.text.TextPaint(normal).apply { typeface = android.graphics.Typeface.DEFAULT_BOLD }
    val big = android.text.TextPaint(bold).apply { textSize = base * 1.35f }
    val frame = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.BLACK; style = android.graphics.Paint.Style.STROKE; strokeWidth = 2.5f
    }
    val rtl = android.text.TextDirectionHeuristics.RTL
    val sTART = android.text.Layout.Alignment.ALIGN_NORMAL     // right edge for Arabic
    val eND = android.text.Layout.Alignment.ALIGN_OPPOSITE     // left edge for Arabic
    val mID = android.text.Layout.Alignment.ALIGN_CENTER
    fun lay(t: String, p: android.text.TextPaint, w: Int, al: android.text.Layout.Alignment) =
        android.text.StaticLayout.Builder.obtain(t, 0, t.length, p, w.coerceAtLeast(20)).setAlignment(al).setTextDirection(rtl).build()
    fun drawLay(c: android.graphics.Canvas, l: android.text.StaticLayout, x: Float, y: Float) { c.save(); c.translate(x, y); l.draw(c); c.restore() }
    fun box(c: android.graphics.Canvas, y: Float, h: Int) {
        c.drawRoundRect(android.graphics.RectF(pad.toFloat(), y, (widthDots - pad).toFloat(), y + h), 10f, 10f, frame)
    }
    val gap = 10
    val ip = 8                       // padding inside a box
    val bx = pad + ip                // text area inside a box
    val bw = innerW - ip * 2
    class Blk(val h: Int, val draw: (android.graphics.Canvas, Float) -> Unit)
    val blocks = ArrayList<Blk>()
    val lines = text.split("\n")
    var i = 0
    val marked = text.startsWith("[")
    while (i < lines.size) {
        val l = lines[i]
        when {
            l == "[LOGO]" -> {
                val s = (widthDots * 0.42f).toInt()
                blocks.add(Blk(s + 8) { c, y ->
                    val src = android.graphics.BitmapFactory.decodeResource(ctx.resources, R.drawable.receipt_logo)
                    if (src != null) c.drawBitmap(android.graphics.Bitmap.createScaledBitmap(src, s, s, true), (widthDots - s) / 2f, y + 4, null)
                })
            }
            l.startsWith("[HEAD]") -> {
                val s = (widthDots * 0.2f).toInt()
                val t = lay(l.removePrefix("[HEAD]"), big, innerW - s - 12, mID)
                blocks.add(Blk(maxOf(s, t.height) + 6) { c, y ->
                    val src = android.graphics.BitmapFactory.decodeResource(ctx.resources, R.drawable.receipt_logo)
                    if (src != null) c.drawBitmap(android.graphics.Bitmap.createScaledBitmap(src, s, s, true), (widthDots - pad - s).toFloat(), y, null)
                    drawLay(c, t, pad.toFloat(), y + (maxOf(s, t.height) - t.height) / 2f)
                })
            }
            l.startsWith("[BOX]") -> {
                val t = lay(l.removePrefix("[BOX]"), big, bw, mID)
                blocks.add(Blk(t.height + ip * 2) { c, y -> box(c, y, t.height + ip * 2); drawLay(c, t, bx.toFloat(), y + ip) })
            }
            l.startsWith("[RECV]") -> {
                val (n, a) = l.removePrefix("[RECV]").split("|").let { it.getOrElse(0) { "" } to it.getOrElse(1) { "" } }
                val t0 = lay("استلم من السيد", normal, bw, mID); val t1 = lay(n, big, bw, mID); val t2 = lay(a, big, bw, mID)
                val h = t0.height + t1.height + t2.height + ip * 2 + 6
                blocks.add(Blk(h) { c, y ->
                    box(c, y, h)
                    var yy = y + ip
                    drawLay(c, t0, bx.toFloat(), yy); yy += t0.height + 2
                    drawLay(c, t1, bx.toFloat(), yy); yy += t1.height + 2
                    drawLay(c, t2, bx.toFloat(), yy)
                })
            }
            l == "[ROWS]" -> {
                val rows = ArrayList<Pair<android.text.StaticLayout, android.text.StaticLayout>>()
                i++
                while (i < lines.size && lines[i] != "[/ROWS]") {
                    val (lb, vl) = lines[i].split("\t").let { it.getOrElse(0) { "" } to it.getOrElse(1) { "" } }
                    val lw = android.text.StaticLayout.getDesiredWidth(lb, bold).toInt().plus(4).coerceAtMost((bw * 0.55f).toInt())
                    rows.add(lay(lb, bold, lw, sTART) to lay(vl, normal, bw - lw - 12, eND))
                    i++
                }
                val h = rows.sumOf { maxOf(it.first.height, it.second.height) + 8 } + ip * 2 - 4
                blocks.add(Blk(h) { c, y ->
                    box(c, y, h)
                    var yy = y + ip
                    rows.forEach { (a, b) ->
                        drawLay(c, a, (bx + bw - a.width).toFloat(), yy)
                        drawLay(c, b, bx.toFloat(), yy)
                        yy += maxOf(a.height, b.height) + 8
                    }
                })
            }
            l == "[NOTE]" -> {
                val sb = StringBuilder(); i++
                while (i < lines.size && lines[i] != "[/NOTE]") { if (sb.isNotEmpty()) sb.append("\n"); sb.append(lines[i]); i++ }
                val t = lay(sb.toString(), bold, bw, sTART)
                blocks.add(Blk(t.height + ip * 2) { c, y -> box(c, y, t.height + ip * 2); drawLay(c, t, bx.toFloat(), y + ip) })
            }
            l.startsWith("---") -> blocks.add(Blk(10) { c, y ->
                c.drawLine(pad.toFloat(), y + 5, (widthDots - pad).toFloat(), y + 5, android.graphics.Paint().apply { color = android.graphics.Color.BLACK; strokeWidth = 2f })
            })
            l.isNotBlank() -> {
                val first = !marked && i == 0
                val t = lay(l, if (first) big else normal, innerW, if (first) mID else sTART)
                blocks.add(Blk(t.height + 2) { c, y -> drawLay(c, t, pad.toFloat(), y) })
            }
        }
        i++
    }
    var qrBmp: android.graphics.Bitmap? = null
    var qrCap: android.text.StaticLayout? = null
    if (!qr.isNullOrEmpty()) {
        val side = minOf(widthDots - 2 * pad, 280)
        val m = com.google.zxing.qrcode.QRCodeWriter().encode(qr, com.google.zxing.BarcodeFormat.QR_CODE, side, side,
            mapOf(com.google.zxing.EncodeHintType.MARGIN to 1, com.google.zxing.EncodeHintType.ERROR_CORRECTION to com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.M))
        qrBmp = android.graphics.Bitmap.createBitmap(m.width, m.height, android.graphics.Bitmap.Config.ARGB_8888).also { bm ->
            for (x in 0 until m.width) for (y in 0 until m.height) bm.setPixel(x, y, if (m[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
        }
        qrCap = lay("امسح الرمز لعرض كشف حسابك", normal, innerW, mID)
    }
    // Plenty of white space after the last line so the cutter never slices through the QR code.
    val tail = 170
    val h = pad + blocks.sumOf { it.h + gap } + (qrBmp?.let { it.height + 12 + (qrCap?.height ?: 0) } ?: 0) + tail
    val bmp = android.graphics.Bitmap.createBitmap(widthDots, h, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp); c.drawColor(android.graphics.Color.WHITE)
    var y = pad.toFloat()
    blocks.forEach { it.draw(c, y); y += it.h + gap }
    qrBmp?.let {
        c.drawBitmap(it, (widthDots - it.width) / 2f, y + 4, null); y += it.height + 12
        qrCap?.let { cap -> drawLay(c, cap, pad.toFloat(), y) }
    }
    return bmp
}

/** Converts a picture to ESC/POS raster bands (1 bit per dot). */
fun rasterBytes(bmp: android.graphics.Bitmap): ByteArray {
    val w = bmp.width; val wb = (w + 7) / 8
    val out = java.io.ByteArrayOutputStream()
    val px = IntArray(w)
    var y = 0
    while (y < bmp.height) {
        val band = minOf(24, bmp.height - y)   // small bands: wide (80mm) printers have a small input buffer
        out.write(byteArrayOf(0x1D, 0x76, 0x30, 0, (wb and 0xFF).toByte(), (wb shr 8).toByte(), (band and 0xFF).toByte(), (band shr 8).toByte()))
        for (r in 0 until band) {
            bmp.getPixels(px, 0, w, 0, y + r, w, 1)
            for (bx in 0 until wb) {
                var v = 0
                for (bit in 0 until 8) {
                    val x = bx * 8 + bit
                    val dark = x < w && android.graphics.Color.red(px[x]) < 140
                    if (dark) v = v or (0x80 shr bit)
                }
                out.write(v)
            }
        }
        y += band
    }
    return out.toByteArray()
}

@SuppressLint("MissingPermission")
suspend fun printText(ctx: Context, text: String, qr: String? = null): String = withContext(Dispatchers.IO) {
    val addr = LocalPrefs.printer(ctx)
    if (addr.isEmpty()) return@withContext "اختر الطابعة أولاً من إعدادات الطابعة"
    try {
        val bmp = renderReceipt(ctx, text, qr, when (LocalPrefs.paper(ctx)) { "80" -> 576; "48" -> 320; else -> 384 })
        val dev = BluetoothAdapter.getDefaultAdapter()?.getRemoteDevice(addr) ?: return@withContext "البلوتوث غير متاح"
        val sock = dev.createRfcommSocketToServiceRecord(UUID.fromString("00001101-0000-1000-8000-00805F9B34FB"))
        sock.connect()
        Thread.sleep(400)   // let the printer settle after connecting, otherwise the first lines (the header) come out scrambled
        sock.outputStream.use { o ->
            o.write(byteArrayOf(0x1B, 0x40)); o.flush()
            Thread.sleep(150)
            o.write(byteArrayOf(0x1B, 0x61, 1)); o.flush()
            // the picture goes out in small pieces with short pauses so a wide printer's buffer never overflows
            val data = rasterBytes(bmp)
            val piece = if (bmp.width >= 560) 1024 else 2048
            var off = 0
            while (off < data.size) {
                val n = minOf(piece, data.size - off)
                o.write(data, off, n); o.flush()
                off += n
                Thread.sleep(if (bmp.width >= 560) 25 else 10)
            }
            o.write(byteArrayOf(0x1B, 0x64, 6)); o.flush()
        }
        Thread.sleep(800)
        sock.close()
        "تمت الطباعة"
    } catch (e: Exception) { "تعذرت الطباعة، تأكد من تشغيل الطابعة وإقرانها" }
}

private fun rcDate(t: Long) = java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.US).format(java.util.Date(t))
private fun rcTime(t: Long): String {
    val c = java.util.Calendar.getInstance().apply { timeInMillis = t }
    val h = c.get(java.util.Calendar.HOUR).let { if (it == 0) 12 else it }
    return String.format(java.util.Locale.US, "%02d:%02d %s", h, c.get(java.util.Calendar.MINUTE), if (c.get(java.util.Calendar.AM_PM) == java.util.Calendar.PM) "م" else "ص")
}

fun receiptText(
    ctx: Context, shop: String, name: String, amount: String, month: String,
    serial: Int = 0, amps: Int = 0, ampPrice: Long = 0, debt: Long = -1,
    items: List<Pair<String, String>> = emptyList(), receiptNo: String = "",
    sub: SubscriberE? = null, book: Book? = null,
    at: Long = System.currentTimeMillis(), payType: String = "", acct: String = "",
    boardName: String = "", typeName: String = ""
): String {
    val gen = LocalPrefs.gen(ctx).ifBlank { shop }
    val sb = StringBuilder("[HEAD]نظام مولدة+\n")
    if (LocalPrefs.rf(ctx, "gen") && gen.isNotBlank()) sb.append("[BOX]$gen\n")
    sb.append("[RECV]$name|$amount\n[ROWS]\n")
    fun row(l: String, v: String) { sb.append(l).append('\t').append(v).append('\n') }
    if (sub != null && book != null) {
        book.boards.firstOrNull { it.id == sub.boardId }?.let { if (LocalPrefs.rf(ctx, "board")) row("البورد", it.name) }
        book.fuses.firstOrNull { it.id == sub.fuseId }?.let { if (LocalPrefs.rf(ctx, "fuse")) row("الفيز", it.name) }
        if (LocalPrefs.rf(ctx, "type")) book.typeName(sub).takeIf { it != "—" }?.let { row("الاشتراك", it) }
    }
    if (sub == null) {
        if (boardName.isNotBlank() && LocalPrefs.rf(ctx, "board")) row("البورد", boardName)
        if (typeName.isNotBlank() && LocalPrefs.rf(ctx, "type")) row("الاشتراك", typeName)
    }
    if (serial > 0 && LocalPrefs.rf(ctx, "serial")) row("رقم الجوزة", serial.toString())
    if (sub != null && sub.houseNumber.isNotBlank() && LocalPrefs.rf(ctx, "house")) row("رقم الدار", sub.houseNumber)
    if (amps > 0 && LocalPrefs.rf(ctx, "amps")) row("عدد الأمبيرات", amps.toString())
    if (ampPrice > 0 && LocalPrefs.rf(ctx, "price")) row("سعر الأمبير", money(ampPrice))
    if (LocalPrefs.rf(ctx, "paytype")) row("نوع التسديد", payType.ifBlank { if (debt > 0) "تسديد جزئي" else "تسديد كامل" })
    if (LocalPrefs.rf(ctx, "method")) row("طريقة الدفع", "نقداً")
    if (LocalPrefs.rf(ctx, "amount")) row("المبلغ الكلي", amount)
    if (items.isNotEmpty()) items.forEach { (l, a) -> row("• $l", a) }
    else if (LocalPrefs.rf(ctx, "month") && month.isNotBlank()) row("شهر التسديد", month)
    if (debt >= 0 && LocalPrefs.rf(ctx, "debt")) row("الديون المستحقة", money(debt))
    val who = acct.ifBlank { LocalPrefs.accName(ctx) }
    if (who.isNotBlank() && LocalPrefs.rf(ctx, "acct")) row("المحاسب", who)
    if (LocalPrefs.rf(ctx, "date")) row("تاريخ التسديد", rcDate(at))
    if (LocalPrefs.rf(ctx, "time")) row("وقت التسديد", rcTime(at))
    if (LocalPrefs.rf(ctx, "device")) row("معرف الجهاز", LocalPrefs.deviceId(ctx))
    if (LocalPrefs.rf(ctx, "no")) row("رقم الوصل", receiptNo.ifBlank { receiptNoOf(at) })
    sb.append("[/ROWS]\n")
    val foot = LocalPrefs.receiptFooter(ctx)
    val phone = try { Me.api?.cachedProfile()?.phone ?: "" } catch (e: Exception) { "" }
    if (LocalPrefs.rf(ctx, "note") && (foot.isNotBlank() || phone.isNotBlank())) {
        sb.append("[NOTE]\n")
        if (foot.isNotBlank()) sb.append(foot).append('\n')
        if (phone.isNotBlank()) sb.append("رقم صاحب المولدة: $phone\n")
        sb.append("[/NOTE]\n")
    }
    return sb.toString()
}

// ---------- accountants (each has their own login, linked by an invitation code) ----------

@Composable
fun AccountantsDialog(api: Api, dao: AppDao, book: Book, scope: CoroutineScope, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var links by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var totals by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var name by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var permFor by remember { mutableStateOf("") }
    var askDel by remember { mutableStateOf("") }
    var codes by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var askRot by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }
    fun fmt(c: String) = c.chunked(4).joinToString("-")
    fun copyCode(c: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = android.content.ClipData.newPlainText("code", c)
        // The code opens an account: keep it out of clipboard previews and wipe it after 30 seconds if it is still there.
        try { clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) } } catch (e: Exception) { }
        cm.setPrimaryClip(clip)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            try {
                val cur = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
                if (cur == c) { if (android.os.Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip() else cm.setPrimaryClip(android.content.ClipData.newPlainText("", "")) }
            } catch (e: Exception) { }
        }, 30_000)
        android.widget.Toast.makeText(ctx, "تم نسخ الرمز (يُمسح بعد نصف دقيقة)", android.widget.Toast.LENGTH_SHORT).show()
    }
    fun handIn(id: String) = book.walletRows(Me.owner).filter { it.acc == id }.sumOf { it.signed }
    fun load() = scope.launch {
        try {
            val a = api.accountantLinks()
            links = (0 until a.length()).map { a.getJSONObject(it) }
            totals = api.collectedByAccountant()
        } catch (e: Exception) { msg = "تعذر التحميل، تحقق من الاتصال" }
    }
    LaunchedEffect(Unit) { load() }
    if (askDel.isNotEmpty()) AlertDialog(onDismissRequest = { askDel = "" }, title = { Text("حذف المحاسب") },
        text = { Text("سيُحذف المحاسب ويفقد دخوله فوراً. تبقى دفعاته المسجلة كما هي. هل أنت متأكد؟") },
        confirmButton = { TextButton({
            val id = askDel; askDel = ""
            scope.launch { try { api.deleteAccountant(id); permFor = ""; load() } catch (e: Exception) { msg = "تعذر الحذف" } }
        }) { Text("حذف", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ askDel = "" }) { Text("إلغاء") } })
    if (askRot.isNotEmpty()) AlertDialog(onDismissRequest = { askRot = "" }, title = { Text("تغيير رمز المحاسب") },
        text = { Text("سيتوقف الرمز القديم عن العمل ويُنشأ رمز جديد. هل تريد تسجيل خروج كل من دخل بالرمز القديم، أم إبقاءهم داخل التطبيق؟") },
        confirmButton = { TextButton({
            val id = askRot; askRot = ""
            scope.launch { try { codes = codes + (id to api.rotateAccountantCode(id, true)); msg = "تم تغيير الرمز وتسجيل خروج الجميع" } catch (e: Exception) { msg = "تعذر تغيير الرمز" } }
        }) { Text("تسجيل خروجهم") } },
        dismissButton = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TextButton({
                val id = askRot; askRot = ""
                scope.launch { try { codes = codes + (id to api.rotateAccountantCode(id, false)); msg = "تم تغيير الرمز وبقي الداخلون كما هم" } catch (e: Exception) { msg = "تعذر تغيير الرمز" } }
            }) { Text("إبقاؤهم") }
            TextButton({ askRot = "" }) { Text("إلغاء") }
        } })
    AlertDialog(onDismissRequest = onClose, title = { Text("المحاسبون") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("لكل محاسب رمز ثابت لا يتغير إلا إذا غيّرته أنت. يفتح التطبيق ويختار «لدي رمز محاسب» ثم يكتب الرمز فقط، ويمكنه الدخول من أكثر من جهاز. يرى المشتركين ويضيف الدفعات ولا يستطيع الحذف ولا التعديل. «إيقاف» يمنعه فوراً، و«تسجيل خروج» يخرجه من أجهزته دون تغيير الرمز.", fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(name, { name = it }, label = { Text("اسم المحاسب") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Button({
                    if (name.isBlank()) { msg = "اكتب الاسم"; return@Button }
                    scope.launch {
                        try { val (id, c) = api.createAccountant(name.trim()); codes = codes + (id to c); permFor = id; msg = ""; name = ""; load() }
                        catch (e: Exception) { msg = "تعذر إضافة المحاسب" }
                    }
                }, Modifier.fillMaxWidth()) { Text("إضافة محاسب") }
                if (msg.isNotEmpty()) Text(msg, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                if (links.isNotEmpty()) Text("المحاسبون الحاليون", fontWeight = FontWeight.Bold)
                tick.let { }
                links.forEach { o ->
                    val id = o.getString("accountant_id")
                    val on = o.optBoolean("active", true)
                    val pm = o.optJSONObject("perms") ?: JSONObject()
                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(o.optString("name"), fontWeight = FontWeight.Bold)
                                val inHand = handIn(id)
                                Text("المحصَّل: " + money(totals[id] ?: 0L) + if (on) "" else " • موقوف", fontSize = 12.sp)
                                Text("في محفظته: " + money(inHand), fontSize = 12.sp, fontWeight = FontWeight.Bold,
                                    color = if (inHand > 0) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton({ permFor = if (permFor == id) "" else id }) { Text("الصلاحيات", fontSize = 13.sp) }
                            TextButton({
                                scope.launch {
                                    try { api.setAccountantActive(id, !on); load() } catch (e: Exception) { msg = "تعذر التحديث" }
                                }
                            }) { Text(if (on) "إيقاف" else "تفعيل", color = if (on) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
                        }
                        if (permFor == id) {
                            ACC_PERMS.forEach { (k, label) ->
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(label, Modifier.weight(1f), fontSize = 14.sp)
                                    Switch(pm.optBoolean(k, false), { v ->
                                        val np = JSONObject(pm.toString()).put(k, v)
                                        o.put("perms", np); tick++
                                        scope.launch {
                                            try { api.setAccountantPerms(id, np); msg = "" } catch (e: Exception) { msg = "تعذر حفظ الصلاحية"; load() }
                                        }
                                    })
                                }
                            }
                            Text("البوردات التي يراها (بلا تحديد = كلها)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            val sel = pm.optJSONArray("boards")?.let { arr -> (0 until arr.length()).map { arr.getString(it) } } ?: emptyList()
                            book.boards.forEach { bd ->
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(bd.id in sel, { v ->
                                        val ns = if (v) sel + bd.id else sel - bd.id
                                        val np = JSONObject(pm.toString()).put("boards", JSONArray(ns))
                                        o.put("perms", np); tick++
                                        scope.launch { try { api.setAccountantPerms(id, np); msg = "" } catch (e: Exception) { msg = "تعذر حفظ الصلاحية"; load() } }
                                    })
                                    Text(bd.name, fontSize = 14.sp)
                                }
                            }
                            LaunchedEffect(id) { if (codes[id] == null) try { codes = codes + (id to api.accountantCode(id)) } catch (e: Exception) { } }
                            val c = codes[id]
                            Text("رمز الدخول", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(if (c == null) "جارٍ التحميل..." else fmt(c), fontWeight = FontWeight.Bold, fontSize = 17.sp, color = MaterialTheme.colorScheme.secondary)
                            if (c != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button({ copyCode(c) }, Modifier.weight(1f)) { Text("نسخ الرمز", fontSize = 13.sp) }
                                OutlinedButton({ shareText(ctx, "رمز دخولك كمحاسب في تطبيق مولدة+: ${fmt(c)}\nافتح التطبيق، اختر «لدي رمز محاسب»، واكتب الرمز فقط. لا تشاركه مع أحد.") },
                                    Modifier.weight(1f)) { Text("مشاركة", fontSize = 13.sp) }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton({
                                    scope.launch { try { api.logoutAccountant(id); msg = "سُجّل خروجه من كل أجهزته، والرمز كما هو" } catch (e: Exception) { msg = "تعذر تسجيل الخروج" } }
                                }, Modifier.weight(1f)) { Text("تسجيل خروج", fontSize = 13.sp) }
                                OutlinedButton({ askRot = id }, Modifier.weight(1f)) { Text("تغيير الرمز", fontSize = 13.sp) }
                            }
                            OutlinedButton({ askDel = id }, Modifier.fillMaxWidth()) { Text("حذف المحاسب", color = MaterialTheme.colorScheme.error) }
                            Text("تسجيل التسديدات تُفرض من الخادم نفسه، والبقية تُخفى من واجهة المحاسب. لا يستطيع المحاسب الحذف ولا التعديل في أي حال.",
                                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    HorizontalDivider()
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


/** Prints the receipt right after a payment when the owner turned this on in the settings. */
suspend fun autoPrintReceipt(ctx: Context, b: Book, s: SubscriberE, amount: Long, month: String) {
    if (!LocalPrefs.autoPrint(ctx) || LocalPrefs.printer(ctx).isEmpty()) return
    val r = printText(ctx, receiptText(ctx, "مولدة+", s.name, money(amount), monthLabel(month),
        serial = s.serial, amps = s.amps, ampPrice = b.priceAt(s.typeId, month), debt = (b.debtTotal(s) - amount).coerceAtLeast(0)),
        qr = s.token.takeIf { it.isNotEmpty() }?.let { statementLink(it) })
    android.widget.Toast.makeText(ctx, r, android.widget.Toast.LENGTH_SHORT).show()
}


/** What is erased from this phone when the account is deleted (the cloud copy is handled by the service). */
object AccountCleanup {
    fun afterDelete(c: Context, uid: String) {
        if (uid.isEmpty()) return
        AutoBackup.stop(c)
        for (n in listOf("gp_$uid.db", "gp_${uid}_acc.db")) try { c.applicationContext.deleteDatabase(n) } catch (_: Exception) { }
        try { c.getSharedPreferences("gp_role", Context.MODE_PRIVATE).edit().remove("acc_$uid").apply() } catch (_: Exception) { }
        try { SavedAccounts.removeGen(c, uid) } catch (_: Exception) { }
        try {
            c.getSharedPreferences("gp_local", Context.MODE_PRIVATE).edit()
                .remove("act_log").remove("gen_name").remove("acc_name").remove("receipt_title").remove("receipt_footer")
                .remove("wa_template").remove("wa_pay_template").remove("bound_uid").apply()
        } catch (_: Exception) { }
    }
}
