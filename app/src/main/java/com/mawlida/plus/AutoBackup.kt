package com.mawlida.plus

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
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
import androidx.work.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Daily automatic backup, per phone: a file in a folder the owner picks and/or a copy sent to the owner's Telegram.
 * Everything is read from this phone's own data, so it also covers the years that are no longer kept online.
 */
object AutoBackup {
    private const val WORK = "gp_auto_backup"
    private const val KEEP_FILES = 7
    private fun sp(c: Context) = c.getSharedPreferences("gp_autobackup", Context.MODE_PRIVATE)

    fun enabled(c: Context) = sp(c).getBoolean("on", false)
    fun setEnabled(c: Context, v: Boolean) { sp(c).edit().putBoolean("on", v).apply(); if (v) schedule(c) else WorkManager.getInstance(c).cancelUniqueWork(WORK) }
    fun hour(c: Context) = sp(c).getInt("hour", 3)
    fun setHour(c: Context, h: Int) { sp(c).edit().putInt("hour", ((h % 24) + 24) % 24).apply(); schedule(c) }
    fun folder(c: Context): String = sp(c).getString("folder", "") ?: ""
    fun setFolder(c: Context, v: String) = sp(c).edit().putString("folder", v).apply()
    fun telegramOn(c: Context) = sp(c).getBoolean("tg", true)
    fun setTelegramOn(c: Context, v: Boolean) = sp(c).edit().putBoolean("tg", v).apply()
    fun status(c: Context): String = sp(c).getString("status", "") ?: ""
    fun setOwner(c: Context, id: String) {
        val old = sp(c).getString("owner", "") ?: ""
        if (old.isNotEmpty() && old != id) stop(c)   // another account on this phone never inherits the previous owner's backup settings
        sp(c).edit().putString("owner", id).apply()
    }
    private fun owner(c: Context) = sp(c).getString("owner", "") ?: ""
    /** Cancels the queued run only (sign-out): the owner's own settings stay, and the next sign-in of the same owner queues it again. */
    fun pause(c: Context) { try { WorkManager.getInstance(c).cancelUniqueWork(WORK) } catch (_: Exception) { } }
    /** Stops the daily backup and forgets whose phone data it was for (sign-out, account switch, account deletion). */
    fun stop(c: Context) {
        try { WorkManager.getInstance(c).cancelUniqueWork(WORK) } catch (_: Exception) { }
        sp(c).edit().clear().apply()
    }
    /** The login saved on this phone belongs to the account this backup was made for. */
    private fun sessionOwner(c: Context): String = c.getSharedPreferences("auth", Context.MODE_PRIVATE).getString("uid", "") ?: ""
    private fun setStatus(c: Context, v: String) = sp(c).edit().putString("status", v).apply()

    /** Queues the next run at the chosen hour (the worker queues the following one when it finishes). */
    fun schedule(c: Context) {
        if (!enabled(c)) return
        val now = Calendar.getInstance()
        val next = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour(c)); set(Calendar.MINUTE, (0..9).random()); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= now.timeInMillis + 60_000) add(Calendar.DAY_OF_YEAR, 1)
        }
        val req = OneTimeWorkRequestBuilder<BackupWorker>()
            .setInitialDelay(next.timeInMillis - now.timeInMillis, TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (telegramOn(c)) NetworkType.CONNECTED else NetworkType.NOT_REQUIRED).build())
            .build()
        WorkManager.getInstance(c).enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, req)
    }

    private suspend fun buildJson(c: Context, ownerId: String): String {
        val db = AppDb.open(c, ownerId)
        try {
            val dao = db.dao()
            val b = Book(dao.types().first(), dao.subscribers().first(), dao.payments().first(), currentMonth(), dao.resources().first(),
                dao.wallet().first(), dao.ampPrices().first(), dao.manualDebts().first(), dao.boards().first(), dao.fuses().first())
            return backupJson(b)
        } finally { db.close() }
    }

    /** Returns a short result text for the screen. Used by the daily worker and by the "backup now" button. */
    suspend fun runNow(c: Context): String = withContext(Dispatchers.IO) {
        val id = owner(c)
        if (id.isEmpty()) return@withContext "سجّل الدخول أولاً"
        if (sessionOwner(c) != id) { stop(c); return@withContext "سجّل الدخول أولاً" }
        if (Frozen.on) return@withContext "انتهى الاشتراك، لا تعمل النسخة الاحتياطية"
        val lic = c.getSharedPreferences("auth", Context.MODE_PRIVATE).getString("c_lic", null)?.split("|")
        if (lic != null && lic.size >= 4 && lic[3] == "true" && lic[2].toLongOrNull()?.let { it < ServerClock.now() } == true) return@withContext "انتهى الاشتراك، لا تعمل النسخة الاحتياطية"
        val parts = ArrayList<String>()
        try {
            val bytes = buildJson(c, id).toByteArray(Charsets.UTF_8)
            val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(java.util.Date())
            val name = "GeneratorPlus_auto_$stamp.$BACKUP_EXT"
            val f = folder(c)
            if (f.isNotEmpty()) parts.add(try { writeToFolder(c, f, name, bytes); "حُفظت في المجلد" } catch (e: Exception) { "تعذّر الحفظ في المجلد" })
            if (telegramOn(c)) parts.add(sendTelegram(c, name, bytes))
            if (parts.isEmpty()) parts.add("لم تُحدَّد وجهة للنسخة")
        } catch (e: Exception) { parts.add("تعذّر إنشاء النسخة") }
        val stamp = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).format(java.util.Date())
        val res = "$stamp: " + parts.joinToString("، ")
        setStatus(c, res); res
    }

    private fun writeToFolder(c: Context, treeStr: String, name: String, bytes: ByteArray) {
        val tree = Uri.parse(treeStr); val r = c.contentResolver
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, rootId)
        val doc = DocumentsContract.createDocument(r, parent, "application/octet-stream", name) ?: throw IllegalStateException("create")
        r.openOutputStream(doc, "wt")!!.use { it.write(bytes) }
        // keep only the newest files made by this feature
        val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, rootId)
        val old = ArrayList<Pair<String, String>>()
        r.query(kids, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { q ->
            while (q.moveToNext()) { val n = q.getString(1) ?: continue; if (n.startsWith("GeneratorPlus_auto_")) old.add(n to q.getString(0)) }
        }
        old.sortedByDescending { it.first }.drop(KEEP_FILES).forEach {
            try { DocumentsContract.deleteDocument(r, DocumentsContract.buildDocumentUriUsingTree(tree, it.second)) } catch (_: Exception) { }
        }
    }

    private val http = OkHttpClient.Builder().callTimeout(120, TimeUnit.SECONDS).build()

    /** Refreshes the saved login (the refresh code changes every time, so the new one is saved right away). */
    private fun freshToken(c: Context): String? {
        val p = c.getSharedPreferences("auth", Context.MODE_PRIVATE)
        val rt = p.getString("refresh", null) ?: return null
        val req = Request.Builder().url("$SUPABASE_URL/auth/v1/token?grant_type=refresh_token").header("apikey", SUPABASE_KEY)
            .post(JSONObject().put("refresh_token", rt).toString().toRequestBody("application/json".toMediaType())).build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            val o = JSONObject(r.body?.string().orEmpty())
            // If the user signed out (or another account signed in) while this ran, the new token must not bring the old login back.
            synchronized(AutoBackup) {
                if (p.getString("refresh", null) != rt) return null
                p.edit().putString("refresh", o.getString("refresh_token")).apply()
            }
            return o.getString("access_token")
        }
    }

    private fun sendTelegram(c: Context, name: String, raw: ByteArray): String {
        var data = raw; var fname = name
        if (raw.size > 40_000_000) {
            val bo = java.io.ByteArrayOutputStream(); java.util.zip.GZIPOutputStream(bo).use { it.write(raw) }
            data = bo.toByteArray(); fname = "$name.gz"
        }
        val tok = try { freshToken(c) } catch (e: Exception) { null } ?: return "تعذّر الإرسال إلى تليجرام (لا يوجد اتصال)"
        val cap = "نسخة احتياطية - " + SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).format(java.util.Date())
        val req = Request.Builder().url("$SUPABASE_URL/functions/v1/tg-send")
            .header("apikey", SUPABASE_KEY).header("Authorization", "Bearer $tok")
            .header("x-filename", fname).header("x-caption", java.net.URLEncoder.encode(cap, "UTF-8"))
            .post(data.toRequestBody("application/octet-stream".toMediaType())).build()
        return try {
            http.newCall(req).execute().use { r ->
                val t = r.body?.string().orEmpty()
                when {
                    r.isSuccessful -> "أُرسلت إلى تليجرام"
                    t.contains("not_linked") -> "حسابك غير مربوط بتليجرام"
                    t.contains("too_soon") -> "أُرسلت نسخة قبل قليل"
                    else -> "تعذّر الإرسال إلى تليجرام"
                }
            }
        } catch (e: Exception) { "تعذّر الإرسال إلى تليجرام (لا يوجد اتصال)" }
    }
}

class BackupWorker(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result {
        try { AutoBackup.runNow(applicationContext) } catch (_: Exception) { }
        if (!Frozen.on) AutoBackup.schedule(applicationContext)
        return Result.success()
    }
}

private fun hourLabel(h: Int): String {
    val ap = if (h < 12) "ص" else "م"
    val x = if (h % 12 == 0) 12 else h % 12
    return "$x:00 $ap"
}

@Composable
fun AutoBackupCard(scope: CoroutineScope) {
    val ctx = LocalContext.current
    val api = Me.api
    if (Me.accountant || api == null) return
    var on by remember { mutableStateOf(AutoBackup.enabled(ctx)) }
    var hour by remember { mutableStateOf(AutoBackup.hour(ctx)) }
    var folder by remember { mutableStateOf(AutoBackup.folder(ctx)) }
    var tg by remember { mutableStateOf(AutoBackup.telegramOn(ctx)) }
    var status by remember { mutableStateOf(AutoBackup.status(ctx)) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var tgs by remember { mutableStateOf<Api.TgStatus?>(null) }
    var ret by remember { mutableStateOf<Api.Retention?>(null) }
    var tick by remember { mutableStateOf(0) }
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val ob = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(ob); onDispose { owner.lifecycle.removeObserver(ob) }
    }
    LaunchedEffect(tick) {
        try { tgs = api.tgStatus() } catch (e: Exception) { }
        try { ret = api.myRetention() } catch (e: Exception) { }
    }
    DisposableEffect(Unit) {
        FilePick.tree = { uri ->
            try {
                ctx.contentResolver.takePersistableUriPermission(uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                AutoBackup.setFolder(ctx, uri.toString()); folder = uri.toString()
            } catch (e: Exception) { msg = "تعذّر استخدام هذا المجلد" }
        }
        onDispose { FilePick.tree = null }
    }
    fun monthsLabel(m: Int) = when (m) { 12 -> "سنة"; 6 -> "6 أشهر"; 1 -> "شهر"; 2 -> "شهران"; else -> "$m شهراً" }
    var customMonths by remember { mutableStateOf("") }

    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("☁️", fontSize = 34.sp)
            Text("النسخ الاحتياطي التلقائي اليومي", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text("تُؤخذ نسخة كاملة من بيانات هذا الهاتف كل يوم في الساعة التي تحددها، وتُحفظ في مجلد على الهاتف و/أو تُرسل إلى تليجرام. تعمل عندما يكون الهاتف مفتوحاً أو متصلاً بالإنترنت، وقد تتأخر قليلاً حسب نظام الهاتف.",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("تشغيل النسخ اليومي", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                Switch(on, { on = it; AutoBackup.setEnabled(ctx, it) })
            }
            if (on) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("وقت النسخ", Modifier.weight(1f))
                    OutlinedButton({ hour = (hour + 23) % 24; AutoBackup.setHour(ctx, hour) }) { Text("−") }
                    Text(hourLabel(hour), Modifier.padding(horizontal = 10.dp), fontWeight = FontWeight.Bold)
                    OutlinedButton({ hour = (hour + 1) % 24; AutoBackup.setHour(ctx, hour) }) { Text("+") }
                }
                HorizontalDivider()
                Text("مجلد على الهاتف", fontWeight = FontWeight.Bold)
                Text(if (folder.isEmpty()) "لم يُحدَّد مجلد" else "تم تحديد المجلد (يُحتفظ بآخر 7 نسخ)", fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ (ctx as? android.app.Activity)?.startActivityForResult(
                        android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
                            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                                android.content.Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or android.content.Intent.FLAG_GRANT_PREFIX_URI_PERMISSION), PICK_TREE_CODE) },
                        Modifier.weight(1f)) { Text(if (folder.isEmpty()) "اختيار مجلد" else "تغيير المجلد") }
                    if (folder.isNotEmpty()) OutlinedButton({ AutoBackup.setFolder(ctx, ""); folder = "" }) { Text("إزالة") }
                }
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("إرسال نسخة إلى تليجرام", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                    Switch(tg, { tg = it; AutoBackup.setTelegramOn(ctx, it); AutoBackup.schedule(ctx) })
                }
            }
            val s = tgs
            if (tg || !on) {
                when {
                    s == null -> {}
                    !s.available -> Text("الإرسال إلى تليجرام غير متاح حالياً", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    s.linked -> {
                        Text("✓ حسابك مربوط بتليجرام", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        OutlinedButton({ scope.launch { try { api.tgUnlink(); tick++ } catch (e: Exception) { msg = "تعذّر فصل الربط" } } },
                            Modifier.fillMaxWidth()) { Text("فصل الربط") }
                    }
                    else -> {
                        Text("اربط حسابك بتليجرام: اضغط الزر، ثم اضغط «ابدأ / Start» داخل البوت.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button({ scope.launch { try { openLink(ctx, api.tgLinkUrl()) } catch (e: Exception) { msg = e.message ?: "تعذّر إنشاء رابط الربط" } } },
                            Modifier.fillMaxWidth()) { Text("ربط تليجرام") }
                    }
                }
            }
            Button({
                scope.launch { busy = true; status = AutoBackup.runNow(ctx); busy = false }
            }, Modifier.fillMaxWidth().height(50.dp), enabled = !busy, shape = RoundedCornerShape(25.dp)) { Text(if (busy) "جارٍ النسخ..." else "أخذ نسخة الآن") }
            if (status.isNotEmpty()) Text("آخر نسخة — $status", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (msg.isNotEmpty()) Text(msg, fontSize = 13.sp, color = MaterialTheme.colorScheme.error)

            val r = ret
            if (r != null) {
                HorizontalDivider()
                Text("مدة بقاء البيانات القديمة على الإنترنت", fontWeight = FontWeight.Bold)
                Text("المدة الحالية: ${monthsLabel(r.months)}. ما يزيد على ذلك يُطوى في رصيد مرحّل ولا يضيع منك شيء، وتبقى بياناتك كاملة في هاتفك وفي نسخ تليجرام.",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (r.pending > 0) Text("طلبك لتغيير المدة إلى ${monthsLabel(r.pending)} بانتظار الموافقة", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(6, 12, 18).filter { it != r.months && it != r.pending }.forEach { m ->
                        OutlinedButton({ scope.launch { try { api.requestRetention(m); tick++; msg = "أُرسل الطلب إلى الإدارة" } catch (e: Exception) { msg = "تعذّر إرسال الطلب" } } },
                            Modifier.weight(1f)) { Text("طلب ${monthsLabel(m)}", fontSize = 13.sp) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(customMonths, { customMonths = it.filter { c -> c.isDigit() }.take(2) }, Modifier.weight(1f), singleLine = true,
                        label = { Text("مدة أخرى بالأشهر (1 إلى 60)") })
                    val cm = customMonths.toIntOrNull() ?: 0
                    Button({ scope.launch { try { api.requestRetention(cm); customMonths = ""; tick++; msg = "أُرسل الطلب إلى الإدارة" } catch (e: Exception) { msg = "تعذّر إرسال الطلب" } } },
                        enabled = cm in 1..60 && cm != r.months && cm != r.pending) { Text("طلب") }
                }
            }
        }
    }
}
