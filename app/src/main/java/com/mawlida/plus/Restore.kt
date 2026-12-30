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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.zip.GZIPInputStream

/** Receives the file chosen from the system file picker (MainActivity forwards onActivityResult here). */
object FilePick { var tree: ((Uri) -> Unit)? = null; var cb: ((Uri) -> Unit)? = null; var save: ((Uri) -> Unit)? = null; var csv: ((Uri) -> Unit)? = null }
const val PICK_BACKUP_CODE = 7001
const val SAVE_BACKUP_CODE = 7002
const val SAVE_CSV_CODE = 7003
const val PICK_TREE_CODE = 7004
const val BACKUP_EXT = "generatorplus"

class ImportResult(val owner: String, val counts: List<Pair<String, Int>>, val notes: List<String>)

/** Reads a backup file from another program (header + JSON info + gzip'd SQLite database) and merges everything into this app's data. */
/** Writes rows in chunks (one database transaction per chunk) so a big restore stays fast and the screens do not rebuild after every single row. */
private suspend fun <T> bulk(list: List<T>, put: suspend (List<T>) -> Unit) {
    list.chunked(400).forEach { put(it); repeat(it.size) { RestoreJob.tick() } }
}

object MoliImport {
    private fun uid(s: String?) = UUID.nameUUIDFromBytes(("moalida:" + s).toByteArray()).toString()

    private fun ts(s: String?, fallback: Long): Long = try {
        val f = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US); f.timeZone = java.util.TimeZone.getTimeZone("UTC")
        f.parse(s!!.trim().take(19).replace(' ', 'T'))!!.time   // the backup writes "2024-12-21 10:16:53" with a space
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
        RestoreJob.stage("قراءة الملف", 2)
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
        RestoreJob.stage("فك الضغط", 8)
        val dbBytes = GZIPInputStream(ByteArrayInputStream(bytes, gs, minOf(dataLen, bytes.size - gs))).use { it.readBytes() }
        val f = File(ctx.cacheDir, "import_${System.nanoTime()}.db")
        f.writeBytes(dbBytes)
        val db = android.database.sqlite.SQLiteDatabase.openDatabase(f.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
        try {
            RestoreJob.stage("تحليل الملف", 18)
            val total = listOf("Subscription", "Board", "Phase", "Rate", "Subscriber", "Invoice", "Expense", "WalletTransaction").sumOf {
                try { android.database.DatabaseUtils.queryNumEntries(db, it).toInt() } catch (e: Exception) { 0 } }
            RestoreJob.begin(total, 20)
            val now = System.currentTimeMillis()
            val notes = ArrayList<String>()
            val counts = ArrayList<Pair<String, Int>>()

            val subscriptions = rows(db, "Subscription")
            bulk(subscriptions.map { SubTypeE(uid(it.s("id")), it.s("name") ?: "اشتراك", 0, now, null, true) }) { dao.putTypes(it) }
            counts.add("الاشتراكات" to subscriptions.size)

            val boards = rows(db, "Board").sortedBy { it.l("orderIndex") }
            bulk(boards.map { BoardE(uid(it.s("id")), it.s("name") ?: "بورد", now, null, true) }) { dao.putBoards(it) }
            counts.add("البوردات" to boards.size)
            val phases = rows(db, "Phase")
            bulk(phases.map { FuseE(uid(it.s("id")), uid(it.s("boardId")), it.s("name") ?: "فيز", now, null, true) }) { dao.putFuses(it) }
            counts.add("الفيزات" to phases.size)

            val rates = rows(db, "Rate")
            bulk(rates.map { AmpPriceE(uid(it.s("id")), uid(it.s("subscriptionId")), (it.s("date") ?: "").take(10), it.l("amperCost"), now, null, true) }) { dao.putAmps(it) }
            counts.add("التسعيرات" to rates.size)
            val rateById = rates.associateBy { it.s("id") }

            // every due of the backup is saved as it was issued; automatic charges only begin the month after the last one
            var lastDue = ""
            rows(db, "RateDue").forEach { d ->
                if (d.b("isCanceled") || d.s("type") != "SUBSCRIPTION") return@forEach
                val m = rateById[d.s("rateId")]?.s("date")?.take(7) ?: ""
                if (m > lastDue) lastDue = m
            }
            val autoMonth = if (lastDue.isNotEmpty()) shiftMonth(lastDue, 1) else ""
            val subs = rows(db, "Subscriber")
            val subById = HashMap<String?, SubscriberE>()
            val subRows = ArrayList<SubscriberE>()
            subs.forEach {
                val extra = ArrayList<String>()
                it.s("notes")?.let { n -> extra.add(n) }
                if (it.l("amperDiscount") > 0) extra.add("خصم ${it.l("amperDiscount")} أمبير")
                val inactive = !it.b("isActive")
                val e = SubscriberE(uid(it.s("id")), it.l("index").toInt(), it.s("name") ?: "مشترك", it.s("phoneNumber") ?: "",
                    it.l("amperCount").toInt(), uid(it.s("subscriptionId")), withOff((if (autoMonth.isNotEmpty() && !it.b("isFree")) "⏩$autoMonth⏩ " else "") + extra.joinToString(" | "), inactive),
                    ts(it.s("createdAt"), now), now, null, true,   // inactive subscribers stay in the list (grey, marked): not counted, not charged
                    boardId = it.s("boardId")?.let { x -> uid(x) } ?: "", fuseId = it.s("phaseId")?.let { x -> uid(x) } ?: "",
                    fixedAmount = it.l("fixedDueAmount"), isFree = it.b("isFree"), houseNumber = it.s("houseNumber") ?: "")
                subById[it.s("id")] = e
                subRows.add(e)
            }
            bulk(subRows) { dao.putSubs(it) }
            counts.add("المشتركون" to subs.size)

            // Payments (non-canceled invoices)
            val invoices = rows(db, "Invoice")
            val dueById = rows(db, "RateDue").associateBy { it.s("id") }
            // a payment with no month of its own (paying an old debt) belongs to the month of the due it settles
            fun monthOf(o: Map<String, Any?>, created: Long): String {
                val d = dueById[o.s("rateDueId")]
                if (d != null) {
                    if (d.s("type") == "SUBSCRIPTION") rateById[d.s("rateId")]?.s("date")?.take(7)?.let { return it }
                    else d.s("createdAt")?.take(7)?.takeIf { it.isNotEmpty() }?.let { return it }
                }
                (o.s("rateDate") ?: "").take(7).takeIf { it.isNotEmpty() }?.let { return it }
                return monthKeyOf(created)
            }
            fun isDebtDue(o: Map<String, Any?>) = dueById[o.s("rateDueId")]?.let { it.s("type") != "SUBSCRIPTION" } ?: false
            val payRows = ArrayList<PaymentE>()
            invoices.forEach {
                val sub = subById[it.s("subscriberId")] ?: return@forEach
                val method = it.s("paymentMethod") ?: "CASH"
                val note = "وصل ${it.s("number") ?: ""}" + (if (method != "CASH") " ($method)" else "")
                val created = ts(it.s("createdAt"), now)
                payRows.add(PaymentE(uid(it.s("id")), sub.id, it.l("amount"), monthOf(it, created),
                    note.trim() + (if (isDebtDue(it)) DEBT_PAY_TAG else ""), created, now, if (it.b("isCanceled")) ts(it.s("canceledAt"), now) else null, true))
            }
            // credit balances kept in the backup: one stored balance per subscriber, apart from the debts
            val credit = HashMap<String, Pair<Long, Long>>()
            rows(db, "SubscriberCredit").forEach { c ->
                if (c.b("isCanceled")) return@forEach
                val sub = subById[c.s("subscriberId")] ?: return@forEach
                val old = credit[sub.id] ?: (0L to 0L)
                credit[sub.id] = (old.first + c.l("amount")) to maxOf(old.second, ts(c.s("createdAt"), now))
            }
            credit.forEach { (sid, v) ->
                if (v.first > 0) payRows.add(PaymentE(uid("credit:$sid"), sid, v.first, if (lastDue.isNotEmpty()) lastDue else java.text.SimpleDateFormat("yyyy-MM").format(java.util.Date(now)),
                    "$CREDIT_MARK رصيد سابق", v.second, now, null, true))
            }
            bulk(payRows) { dao.putPays(it) }
            counts.add("التسديدات" to invoices.size)

            // Dues: every one is saved as issued (a month's due keeps its amps and amount even if the subscriber changes later)
            var canceledDues = 0
            val debtRows = ArrayList<DebtE>()
            rows(db, "RateDue").forEach { d ->
                if (d.b("isCanceled")) { canceledDues++; return@forEach }
                if (d.l("amount") <= 0) return@forEach
                val sub = subById[d.s("subscriberId")] ?: return@forEach
                val rate = rateById[d.s("rateId")]
                val sd = d.s("type") == "SUBSCRIPTION"
                val since = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date(sub.createdAt))
                val date = (if (sd) rate?.s("date")?.take(10) else null) ?: (d.s("createdAt") ?: "").take(10).ifEmpty { since }
                val amps = d.l("amperCount").toInt().takeIf { it > 0 } ?: sub.amps
                val note = if (sd) "اشتراك $amps أمبير" else (d.s("description") ?: if (d.s("type") == "OLD_VERSION") "دين سابق" else "دين مستورد")
                debtRows.add(DebtE(uid("due:" + d.s("id")), sub.id, d.l("amount"), date, note, now, null, true))
            }
            bulk(debtRows) { dao.putDebts(it) }
            counts.add("المستحقات" to debtRows.size)
            if (canceledDues > 0) notes.add("تم تجاهل $canceledDues مستحق ملغي")

            val expenses = rows(db, "Expense")
            val expRows = ArrayList<ResourceE>()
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
                expRows.add(ResourceE(uid(it.s("id")), kind, it.l("cost"), monthKeyOf(created), ((it.s("description") ?: it.s("type") ?: "") + q).trim(), created, now, null, true))
            }
            bulk(expRows) { dao.putRes(it) }
            counts.add("المصاريف" to expenses.size)

            // the wallet is what has not been settled yet; settled rows are history that was already handed over
            val wallet = rows(db, "WalletTransaction").filter { !it.b("isCanceled") && !it.b("isReversed") && !it.b("isSettled") }
            val walRows = ArrayList<WalletE>()
            wallet.forEach {
                val t = (it.s("type") ?: "").uppercase(Locale.US)
                val kind = if (t.contains("WITHDRAW") || t.contains("EXPENSE") || t.contains("SETTLE")) "withdraw" else "deposit"
                val note = it.s("description") ?: if (t.contains("INVOICE")) "تسديد فاتورة" else (it.s("type") ?: "")
                walRows.add(WalletE(uid(it.s("id")), kind, it.l("amount"), note, ts(it.s("createdAt"), now), now, null, true))
            }
            bulk(walRows) { dao.putWallet(it) }
            counts.add("حركات المحفظة" to wallet.size)

            val credits = rows(db, "SubscriberCredit").size
            if (credits > 0) notes.add("رصيد المشتركين ($credits حركة) يُحتسب تلقائياً من التسديدات في هذا البرنامج")
            val accRows = rows(db, "Accountant").filter { !it.b("isDeleted") && !it.b("isCanceled") }
            if (accRows.isNotEmpty()) {
                RestoreJob.stage("استيراد المحاسبين", 99)
                var added = 0; var skipped = 0; var failed = 0
                try {
                    val api = Api(ctx)
                    if (!api.restore()) throw Exception("no session")
                    val existing = api.accountantLinks().let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
                    val allowed = ACC_PERMS.map { it.first }.toSet()
                    accRows.forEach { r ->
                        val name = listOf("name", "fullName", "username", "userName").firstNotNullOfOrNull { r.s(it) } ?: return@forEach
                        val rawPhone = (listOf("phoneNumber", "phone", "mobile").firstNotNullOfOrNull { r.s(it) } ?: "").filter { c -> c.isDigit() }
                        val phone = if (rawPhone.length == phoneLen(rawPhone)) rawPhone else ""
                        if (existing.any { it.optString("name") == name && (phone.isEmpty() || it.optString("phone").trimStart('0') == phone.trimStart('0')) }) { skipped++; return@forEach }
                        // permission columns are guessed from their names: every on/off column that is switched on
                        val on = r.filter { (k, v) -> v is Number && v.toLong() == 1L && !k.lowercase().let { x -> x.contains("active") || x.contains("delete") || x.contains("cancel") } }.keys.map { it.lowercase() }
                        fun has(vararg w: String) = on.any { k -> w.any { k.contains(it) } }
                        val perms = HashSet<String>()
                        if (has("invoice", "pay", "collect")) perms.add("pay")
                        if (has("subscriber", "customer")) perms.add("editsub")
                        if (has("rate", "price", "subscription")) perms.add("prices")
                        if (has("expense", "resource")) perms.add("resources")
                        if (has("report", "stat")) perms.add("stats")
                        if (has("wallet")) perms.add("wallet")
                        if (has("balance")) perms.add("balance")
                        if (has("board", "phase")) perms.add("boardsmgr")
                        val manager = has("admin", "manager")
                        if (perms.isEmpty() && !manager) perms.add("pay")
                        try { api.createAccountant(name, phone, "", manager, perms.intersect(allowed), emptyList()); added++ }
                        catch (e: Exception) { failed++ }
                    }
                } catch (e: Exception) { failed = accRows.size - 0; added = 0; skipped = 0 }
                if (added > 0) counts.add("المحاسبون" to added)
                if (skipped > 0) notes.add("$skipped محاسب موجود عندك مسبقاً فتم تجاهله")
                if (failed > 0) notes.add("تعذّر استيراد $failed محاسب (يلزم اتصال بالإنترنت وحساب مالك مسجَّل). أعد الاستيراد لاحقاً أو أضفهم من «المحاسبون»")
                if (added > 0) notes.add("المحاسبون المستوردون لا تُنقل كلمات مرورهم. أعطِ كل واحد رمزه أو عيّن له كلمة مرور من «المحاسبون»، وراجع صلاحياتهم لأنها حُدِّدت تقريباً من النسخة")
            }
            ActLog.add(ctx, "استعادة نسخة احتياطية (${subs.size} مشترك)")
            ImportResult(meta.optString("moalida_name", ""), counts, notes)
        } finally { db.close(); f.delete() }
    }
}


fun backupJson(b: Book): String {
    val j = JSONObject()
    j.put("app", "GeneratorPlus"); j.put("v", 2); j.put("owner", Me.owner)
    j.put("types", JSONArray(b.types.map { JSONObject().put("id", it.id).put("name", it.name).put("price", it.ampPrice) }))
    j.put("subs", JSONArray(b.subs.map { JSONObject().put("id", it.id).put("serial", it.serial).put("name", it.name)
        .put("phone", it.phone).put("amps", it.amps).put("type", it.typeId).put("note", it.note).put("c", it.createdAt)
        .put("token", it.token).put("board", it.boardId).put("fuse", it.fuseId).put("fixed", it.fixedAmount).put("gift", it.giftAmps).put("free", it.isFree) }))
    j.put("pays", JSONArray((b.pays + b.waives).map { JSONObject().put("id", it.id).put("sub", it.subscriberId)
        .put("amount", it.amount).put("month", it.month).put("note", it.note).put("c", it.createdAt) }))
    j.put("res", JSONArray(b.res.map { JSONObject().put("id", it.id).put("kind", it.kind).put("amount", it.amount)
        .put("month", it.month).put("note", it.note).put("c", it.createdAt) }))
    j.put("wal", JSONArray(b.wallet.map { JSONObject().put("id", it.id).put("kind", it.kind).put("type", it.type).put("acc", it.withAcc).put("amount", it.amount)
        .put("note", it.note).put("c", it.createdAt) }))
    j.put("boards", JSONArray(b.boards.map { JSONObject().put("id", it.id).put("name", it.name) }))
    j.put("fuses", JSONArray(b.fuses.map { JSONObject().put("id", it.id).put("board", it.boardId).put("name", it.name) }))
    j.put("prices", JSONArray(b.prices.map { JSONObject().put("id", it.id).put("type", it.typeId).put("date", it.month).put("price", it.price) }))
    j.put("debts", JSONArray(b.manual.map { JSONObject().put("id", it.id).put("sub", it.subscriberId).put("amount", it.amount)
        .put("date", it.date).put("note", it.note) }))
    return j.toString()
}

/** Restores a backup made by this program; only items that are missing are added. */
suspend fun restoreOwn(dao: AppDao, j: JSONObject, ownerNow: String = Me.owner): List<Pair<String, Int>> {
    val now = System.currentTimeMillis()
    // A backup that was made in another account gets new ids derived from this account's id, so rows that another account already holds
    // under the same id can never swallow them (the cloud keeps one id once). The same backup restored twice here still maps to the same ids.
    val srcOwner = j.optString("owner", "")
    val remap = srcOwner.isNotEmpty() && ownerNow.isNotEmpty() && srcOwner != ownerNow
    fun m(id: String): String = if (!remap || id.isEmpty()) id else java.util.UUID.nameUUIDFromBytes(("$ownerNow|$id").toByteArray()).toString()
    val ex = HashSet<String>(dao.existingIdsList())
    dao.boards().first().forEach { ex.add(it.id) }
    dao.fuses().first().forEach { ex.add(it.id) }
    dao.ampPrices().first().forEach { ex.add(it.id) }
    dao.manualDebts().first().forEach { ex.add(it.id) }
    fun arr(k: String) = j.optJSONArray(k) ?: JSONArray()
    fun each(k: String, f: (JSONObject) -> Unit): Int {
        var n = 0
        for (i in 0 until arr(k).length()) { val o = arr(k).getJSONObject(i); if (m(o.getString("id")) !in ex) { f(o); n++ } }
        return n
    }
    val out = ArrayList<Pair<String, Int>>()
    // collect first (suspend calls cannot sit inside the non-suspend lambda)
    val types = ArrayList<SubTypeE>(); val boards = ArrayList<BoardE>(); val fuses = ArrayList<FuseE>(); val subs = ArrayList<SubscriberE>()
    val prices = ArrayList<AmpPriceE>(); val pays = ArrayList<PaymentE>(); val res = ArrayList<ResourceE>()
    val wal = ArrayList<WalletE>(); val debts = ArrayList<DebtE>()
    each("types") { o -> types.add(SubTypeE(m(o.getString("id")), o.getString("name"), o.optLong("price"), now, null, true)) }
    each("boards") { o -> boards.add(BoardE(m(o.getString("id")), o.getString("name"), now, null, true)) }
    each("fuses") { o -> fuses.add(FuseE(m(o.getString("id")), m(o.getString("board")), o.getString("name"), now, null, true)) }
    each("subs") { o -> subs.add(SubscriberE(m(o.getString("id")), o.optInt("serial"), o.getString("name"), o.optString("phone"),
        o.optInt("amps"), m(o.optString("type")), o.optString("note"), o.optLong("c", now), now, null, true,
        token = if (remap) "" else o.optString("token"), boardId = m(o.optString("board")), fuseId = m(o.optString("fuse")),
        fixedAmount = o.optLong("fixed", 0), giftAmps = o.optInt("gift", 0), isFree = o.optBoolean("free", false))) }
    // Rows whose date is not a plain yyyy-MM(-dd) are skipped: they would only break the screens that show them.
    each("prices") { o -> if (okYm(o.getString("date"))) prices.add(AmpPriceE(m(o.getString("id")), m(o.getString("type")), o.getString("date"), o.getLong("price"), now, null, true)) }
    each("pays") { o -> if (okYm(o.getString("month"))) pays.add(PaymentE(m(o.getString("id")), m(o.getString("sub")), o.getLong("amount"), o.getString("month"), o.optString("note"), o.optLong("c", now), now, null, true)) }
    each("res") { o -> if (okYm(o.getString("month"))) res.add(ResourceE(m(o.getString("id")), o.getString("kind"), o.getLong("amount"), o.getString("month"), o.optString("note"), o.optLong("c", now), now, null, true)) }
    each("wal") { o -> wal.add(WalletE(m(o.getString("id")), o.getString("kind"), o.getLong("amount"), o.optString("note"), o.optLong("c", now), now, null, true, type = o.optString("type"), withAcc = o.optString("acc"))) }
    each("debts") { o -> if (okYm(o.getString("date"))) debts.add(DebtE(m(o.getString("id")), m(o.getString("sub")), o.getLong("amount"), o.getString("date"), o.optString("note"), now, null, true)) }
    RestoreJob.begin(types.size + boards.size + fuses.size + subs.size + prices.size + pays.size + res.size + wal.size + debts.size, 10)
    bulk(types) { dao.putTypes(it) }; bulk(boards) { dao.putBoards(it) }; bulk(fuses) { dao.putFuses(it) }; bulk(subs) { dao.putSubs(it) }
    bulk(prices) { dao.putAmps(it) }; bulk(pays) { dao.putPays(it) }; bulk(res) { dao.putRes(it) }; bulk(wal) { dao.putWallet(it) }; bulk(debts) { dao.putDebts(it) }
    out.add("الاشتراكات" to types.size); out.add("البوردات" to boards.size); out.add("الفيزات" to fuses.size)
    out.add("المشتركون" to subs.size); out.add("التسعيرات" to prices.size); out.add("التسديدات" to pays.size)
    out.add("المصاريف" to res.size); out.add("حركات المحفظة" to wal.size); out.add("الديون" to debts.size)
    return out
}

@Composable
fun RestorePage(book: Book, dao: AppDao, scope: CoroutineScope, onBack: () -> Unit) {
    val ctx = LocalContext.current
    BackHandler { onBack() }
    var info by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    val bookNow by rememberUpdatedState(book)
    var csvKind by remember { mutableStateOf("subs") }
    val busy = RestoreJob.running
    val result = RestoreJob.result
    DisposableEffect(Unit) {
        FilePick.cb = { uri -> info = ""; err = ""; RestoreJob.start(ctx, uri, dao) }
        FilePick.save = { uri ->
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(backupJson(bookNow).toByteArray(Charsets.UTF_8)) } }
                    info = "تم حفظ النسخة الاحتياطية"; ActLog.add(ctx, "إنشاء نسخة احتياطية")
                } catch (e: Exception) { err = "تعذّر حفظ الملف" }
            }
        }
        FilePick.csv = { uri ->
            scope.launch {
                try {
                    val b = bookNow
                    // A cell that starts with = + - @ (or a tab / line break) would be run as a formula by a spreadsheet: it gets a leading apostrophe.
                    // A plain phone number such as +9647... is left alone.
                    fun q(x0: String): String {
                        val x = x0.replace("\r", " ")
                        val bad = x.isNotEmpty() && x[0] in "=+-@\t" && !(x[0] == '+' && x.length > 1 && x.drop(1).all { it.isDigit() })
                        return "\"" + (if (bad) "'" else "") + x.replace("\"", "\"\"") + "\""
                    }
                    val sb = StringBuilder("\uFEFF")
                    if (csvKind == "subs") {
                        sb.append("رقم الجوزة,الاسم,الهاتف,الأمبير,أمبير هدية,الاشتراك,البورد,الفيز,مبلغ شهري ثابت,مجاني,الدين\n")
                        b.subs.sortedBy { it.serial }.forEach { s ->
                            sb.append(listOf(s.serial.toString(), q(s.name), q(s.phone), s.amps.toString(), s.giftAmps.toString(), q(b.typeName(s)),
                                q(b.boards.firstOrNull { it.id == s.boardId }?.name ?: ""), q(b.fuses.firstOrNull { it.id == s.fuseId }?.name ?: ""),
                                s.fixedAmount.toString(), if (s.isFree) "نعم" else "", b.debtTotal(s).toString()).joinToString(",")).append("\n")
                        }
                    } else {
                        val kinds = mapOf("fuel" to "كاز", "maintenance" to "صيانة", "expense" to "مصروفات", "salary" to "رواتب", "other" to "أخرى")
                        sb.append("التاريخ,الشهر,النوع,المبلغ,ملاحظة\n")
                        b.res.sortedBy { it.createdAt }.forEach { r ->
                            sb.append(listOf(java.text.SimpleDateFormat("yyyy/MM/dd", Locale.US).format(r.createdAt), q(r.month), q(kinds[r.kind] ?: r.kind),
                                r.amount.toString(), q(r.note)).joinToString(",")).append("\n")
                        }
                    }
                    withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(sb.toString().toByteArray(Charsets.UTF_8)) } }
                    info = "تم حفظ الملف"
                } catch (e: Exception) { err = "تعذّر حفظ الملف" }
            }
        }
        onDispose { FilePick.tree = null; FilePick.cb = null; FilePick.save = null; FilePick.csv = null }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        PageTop("النسخ الاحتياطي", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AutoBackupCard(scope)
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("💾", fontSize = 34.sp)
                    Text("إنشاء نسخة احتياطية", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("يُحفظ كل شيء في ملف واحد بامتداد $BACKUP_EXT: المشتركون والاشتراكات والبوردات والفيزات والتسعيرات والتسديدات والديون والمصاريف والمحفظة.",
                        fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button({
                        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(java.util.Date())
                        val i = android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT).apply {
                            addCategory(android.content.Intent.CATEGORY_OPENABLE); type = "application/octet-stream"
                            putExtra(android.content.Intent.EXTRA_TITLE, "GeneratorPlus_$stamp.$BACKUP_EXT")
                        }
                        (ctx as? android.app.Activity)?.startActivityForResult(i, SAVE_BACKUP_CODE)
                    }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(25.dp)) { Text("حفظ نسخة احتياطية", fontWeight = FontWeight.Bold) }
                }
            }
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("📥", fontSize = 34.sp)
                    Text("استعادة نسخة احتياطية", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("اختر ملف نسخة من هذا البرنامج، أو من برنامج مولدات آخر، وسيُضاف كل ما فيه دفعة واحدة.",
                        fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("بياناتك الحالية لا تُحذف، وإعادة استعادة نفس الملف لا تكرّر شيئاً.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button({
                        val i = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(android.content.Intent.CATEGORY_OPENABLE); type = "*/*" }
                        (ctx as? android.app.Activity)?.startActivityForResult(i, PICK_BACKUP_CODE)
                    }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(25.dp), enabled = !busy) { Text("اختيار ملف النسخة", fontWeight = FontWeight.Bold) }
                }
            }
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("📤", fontSize = 34.sp)
                    Text("تصدير إلى ملف جدول", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("ملف يفتح في إكسل: قائمة المشتركين أو المصروفات.", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("subs" to "المشتركون", "res" to "المصروفات").forEach { (k, label) ->
                            OutlinedButton({
                                csvKind = k
                                val i = android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT).apply {
                                    addCategory(android.content.Intent.CATEGORY_OPENABLE); type = "text/csv"
                                    putExtra(android.content.Intent.EXTRA_TITLE, "GeneratorPlus_${k}_" + java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date()) + ".csv")
                                }
                                (ctx as? android.app.Activity)?.startActivityForResult(i, SAVE_CSV_CODE)
                            }, Modifier.weight(1f), shape = RoundedCornerShape(25.dp)) { Text(label, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
            if (busy) Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("جارٍ الاستعادة: ${RestoreJob.stage}", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                        Text("${RestoreJob.percent}%", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    }
                    LinearProgressIndicator(progress = { RestoreJob.percent / 100f }, Modifier.fillMaxWidth().height(10.dp), strokeCap = androidx.compose.ui.graphics.StrokeCap.Round)
                    Text("يمكنك الخروج من هذه الصفحة أو من التطبيق، تستمر الاستعادة ولا يضيع شيء.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (info.isNotEmpty()) Text("✅ $info", fontWeight = FontWeight.Bold)
            if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
            if (RestoreJob.error.isNotEmpty()) Text(RestoreJob.error, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
            result?.let { r ->
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("✅ تمت الاستعادة" + if (r.owner.isNotBlank()) " (${r.owner})" else "", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        r.counts.forEach { (k, v) -> Row { Text(k, Modifier.weight(1f)); Text("$v", fontWeight = FontWeight.Bold) } }
                        r.notes.forEach { Text("• $it", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        TextButton({ RestoreJob.dismiss() }) { Text("إخفاء") }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
