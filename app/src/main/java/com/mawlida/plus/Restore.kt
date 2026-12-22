package com.mawlida.plus

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.zip.GZIPInputStream

/** Receives the file chosen from the system file picker (MainActivity forwards onActivityResult here). */
object FilePick { var cb: ((Uri) -> Unit)? = null }
const val PICK_BACKUP_CODE = 7001

class ImportResult(val owner: String, val counts: List<Pair<String, Int>>, val notes: List<String>)

/** Reads a «.moalidaty» backup (header + JSON info + gzip'd SQLite database) and merges everything into this app's data. */
object MoliImport {
    private fun uid(s: String?) = UUID.nameUUIDFromBytes(("moalida:" + s).toByteArray()).toString()

    private fun ts(s: String?, fallback: Long): Long = try {
        val f = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US); f.timeZone = java.util.TimeZone.getTimeZone("UTC")
        f.parse(s!!.take(19))!!.time
    } catch (e: Exception) { fallback }

    private fun rows(db: android.database.sqlite.SQLiteDatabase, table: String): List<Map<String, Any?>> {
        val out = ArrayList<Map<String, Any?>>()
        try {
            db.rawQuery("SELECT * FROM \"$table\"", null).use { c ->
                while (c.moveToNext()) {
                    val m = HashMap<String, Any?>()
                    for (i in 0 until c.columnCount) m[c.getColumnName(i)] = when (c.getType(i)) {
                        android.database.Cursor.FIELD_TYPE_NULL -> null
                        android.database.Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                        android.database.Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                        else -> c.getString(i)
                    }
                    out.add(m)
                }
            }
        } catch (e: Exception) { }
        return out
    }
    private fun Map<String, Any?>.s(k: String) = (this[k] as? String)?.takeIf { it.isNotBlank() }
    private fun Map<String, Any?>.l(k: String) = (this[k] as? Number)?.toLong() ?: 0L
    private fun Map<String, Any?>.b(k: String) = l(k) != 0L

    suspend fun import(ctx: Context, uri: Uri, dao: AppDao): ImportResult = withContext(Dispatchers.IO) {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw Exception("تعذّر قراءة الملف")
        if (bytes.size < 100 || String(bytes, 0, 4, Charsets.ISO_8859_1) != "MOLI") throw Exception("هذا الملف ليس نسخة احتياطية صالحة")
        val bb = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val metaLen = bb.getInt(8); val dataLen = bb.getInt(12)
        val ms = 96
        val meta = try { JSONObject(String(bytes, ms, minOf(metaLen, bytes.size - ms), Charsets.UTF_8)) } catch (e: Exception) { JSONObject() }
        fun isGz(i: Int) = i + 2 < bytes.size && bytes[i] == 0x1f.toByte() && bytes[i + 1] == 0x8b.toByte() && bytes[i + 2] == 0x08.toByte()
        var gs = ms + metaLen
        if (!isGz(gs)) { gs = -1; for (i in 16 until bytes.size - 3) if (isGz(i)) { gs = i; break } }
        if (gs < 0) throw Exception("بنية الملف غير مدعومة")
        val dbBytes = GZIPInputStream(ByteArrayInputStream(bytes, gs, minOf(dataLen, bytes.size - gs))).use { it.readBytes() }
        val f = File(ctx.cacheDir, "import_${System.nanoTime()}.db")
        f.writeBytes(dbBytes)
        val db = android.database.sqlite.SQLiteDatabase.openDatabase(f.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
        try {
            val now = System.currentTimeMillis()
            val notes = ArrayList<String>()
            val counts = ArrayList<Pair<String, Int>>()

            val subscriptions = rows(db, "Subscription")
            subscriptions.forEach { dao.put(SubTypeE(uid(it.s("id")), it.s("name") ?: "اشتراك", 0, now, null, true)) }
            counts.add("الاشتراكات" to subscriptions.size)

            val boards = rows(db, "Board").sortedBy { it.l("orderIndex") }
            boards.forEach { dao.put(BoardE(uid(it.s("id")), it.s("name") ?: "بورد", now, null, true)) }
            counts.add("البوردات" to boards.size)
            val phases = rows(db, "Phase")
            phases.forEach { dao.put(FuseE(uid(it.s("id")), uid(it.s("boardId")), it.s("name") ?: "فيز", now, null, true)) }
            counts.add("الفيزات" to phases.size)

            val rates = rows(db, "Rate")
            rates.forEach {
                dao.put(AmpPriceE(uid(it.s("id")), uid(it.s("subscriptionId")), (it.s("date") ?: "").take(10), it.l("amperCost"), now, null, true))
            }
            counts.add("التسعيرات" to rates.size)
            val rateById = rates.associateBy { it.s("id") }

            val subs = rows(db, "Subscriber")
            val subById = HashMap<String?, SubscriberE>()
            subs.forEach {
                val extra = ArrayList<String>()
                it.s("notes")?.let { n -> extra.add(n) }
                it.s("houseNumber")?.let { h -> extra.add("رقم الدار: $h") }
                if (it.l("amperDiscount") > 0) extra.add("خصم ${it.l("amperDiscount")} أمبير")
                if (it.b("isFree")) extra.add("اشتراك مجاني")
                if (it.l("fixedDueAmount") > 0) extra.add("مبلغ مقطوع ${it.l("fixedDueAmount")}")
                if (!it.b("isActive")) extra.add("غير مفعل")
                val e = SubscriberE(uid(it.s("id")), it.l("index").toInt(), it.s("name") ?: "مشترك", it.s("phoneNumber") ?: "",
                    it.l("amperCount").toInt(), uid(it.s("subscriptionId")), extra.joinToString(" | "),
                    ts(it.s("createdAt"), now), now, null, true,
                    boardId = it.s("boardId")?.let { x -> uid(x) } ?: "", fuseId = it.s("phaseId")?.let { x -> uid(x) } ?: "")
                subById[it.s("id")] = e
                dao.put(e)
            }
            counts.add("المشتركون" to subs.size)

            // Payments (non-canceled invoices)
            val invoices = rows(db, "Invoice").filter { !it.b("isCanceled") }
            invoices.forEach {
                val sub = subById[it.s("subscriberId")] ?: return@forEach
                val method = it.s("paymentMethod") ?: "CASH"
                val note = "وصل ${it.s("number") ?: ""}" + if (method != "CASH") " ($method)" else ""
                val created = ts(it.s("createdAt"), now)
                dao.put(PaymentE(uid(it.s("id")), sub.id, it.l("amount"), (it.s("rateDate") ?: "").take(7).ifEmpty { monthKeyOf(created) },
                    note.trim(), created, now, null, true))
            }
            counts.add("التسديدات" to invoices.size)

            // Dues: derived charges come from the pricing; anything beyond that becomes a manual debt
            var extraDebts = 0; var canceledDues = 0
            rows(db, "RateDue").forEach { d ->
                if (d.b("isCanceled")) { canceledDues++; return@forEach }
                val sub = subById[d.s("subscriberId")] ?: return@forEach
                val rate = rateById[d.s("rateId")]
                val since = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date(sub.createdAt))
                val rateDate = rate?.s("date")?.take(10)
                val derived = if (rate != null && rateDate != null && rateDate >= since) sub.amps.toLong() * rate.l("amperCost") else 0L
                val extra = d.l("amount") - derived
                if (extra > 0) {
                    val date = rateDate ?: (d.s("createdAt") ?: "").take(10).ifEmpty { since }
                    dao.put(DebtE(uid("due:" + d.s("id")), sub.id, extra, date, d.s("description") ?: "مستحق مستورد", now, null, true))
                    extraDebts++
                }
            }
            if (extraDebts > 0) counts.add("ديون إضافية" to extraDebts)
            if (canceledDues > 0) notes.add("تم تجاهل $canceledDues مستحق ملغي")

            val expenses = rows(db, "Expense")
            expenses.forEach {
                val t = (it.s("type") ?: "").uppercase(Locale.US)
                val kind = when {
                    t.contains("FUEL") || t.contains("GAS") || t.contains("DIESEL") -> "fuel"
                    t.contains("MAINT") || t.contains("REPAIR") -> "maintenance"
                    t.contains("SALAR") || t.contains("WAGE") -> "salary"
                    t.contains("EXPENSE") -> "expense"
                    else -> "other"
                }
                val created = ts(it.s("createdAt"), now)
                val q = if (it.l("quantity") > 0) " (الكمية ${it.l("quantity")})" else ""
                dao.put(ResourceE(uid(it.s("id")), kind, it.l("cost"), monthKeyOf(created), ((it.s("description") ?: it.s("type") ?: "") + q).trim(), created, now, null, true))
            }
            counts.add("المصاريف" to expenses.size)

            val wallet = rows(db, "WalletTransaction").filter { !it.b("isCanceled") && !it.b("isReversed") }
            wallet.forEach {
                val t = (it.s("type") ?: "").uppercase(Locale.US)
                val kind = if (t.contains("WITHDRAW") || t.contains("EXPENSE") || t.contains("SETTLE")) "withdraw" else "deposit"
                val note = it.s("description") ?: if (t.contains("INVOICE")) "تسديد فاتورة" else (it.s("type") ?: "")
                dao.put(WalletE(uid(it.s("id")), kind, it.l("amount"), note, ts(it.s("createdAt"), now), now, null, true))
            }
            counts.add("حركات المحفظة" to wallet.size)

            val credits = rows(db, "SubscriberCredit").size
            if (credits > 0) notes.add("رصيد المشتركين ($credits حركة) يُحتسب تلقائياً من التسديدات في هذا البرنامج")
            if (rows(db, "Accountant").isNotEmpty()) notes.add("حسابات المحاسبين لا تُستورد، أضفهم من «المحاسبون»")
            ActLog.add(ctx, "استعادة نسخة احتياطية (${subs.size} مشترك)")
            ImportResult(meta.optString("moalida_name", ""), counts, notes)
        } finally { db.close(); f.delete() }
    }
}

@Composable
fun RestorePage(dao: AppDao, scope: CoroutineScope, onBack: () -> Unit) {
    val ctx = LocalContext.current
    BackHandler { onBack() }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ImportResult?>(null) }
    var err by remember { mutableStateOf("") }
    DisposableEffect(Unit) {
        FilePick.cb = { uri ->
            busy = true; err = ""; result = null
            scope.launch {
                try { result = MoliImport.import(ctx, uri, dao) } catch (e: Exception) { err = e.message ?: "تعذّرت الاستعادة" }
                busy = false
            }
        }
        onDispose { FilePick.cb = null }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        PageTop("استعادة نسخة احتياطية", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("📥", fontSize = 34.sp)
                    Text("استعادة من ملف نسخة احتياطية", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("اختر ملف النسخة (بامتداد moalidaty) من برنامج آخر وسيُضاف كل ما فيه دفعة واحدة: المشتركون والاشتراكات والبوردات والفيزات والتسعيرات والتسديدات والديون والمصاريف والمحفظة.",
                        fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("بياناتك الحالية لا تُحذف. وإعادة استعادة نفس الملف لا تكرّر شيئاً.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (busy) Row(Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(28.dp)); Spacer(Modifier.width(12.dp)); Text("جارٍ الاستعادة...")
            }
            if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
            result?.let { r ->
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("✅ تمت الاستعادة" + if (r.owner.isNotBlank()) " (${r.owner})" else "", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        r.counts.forEach { (k, v) -> Row { Text(k, Modifier.weight(1f)); Text("$v", fontWeight = FontWeight.Bold) } }
                        r.notes.forEach { Text("• $it", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }
        Button({
            val i = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(android.content.Intent.CATEGORY_OPENABLE); type = "*/*" }
            (ctx as? android.app.Activity)?.startActivityForResult(i, PICK_BACKUP_CODE)
        }, Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(28.dp), enabled = !busy) {
            Text("اختيار ملف النسخة", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(12.dp))
    }
}
