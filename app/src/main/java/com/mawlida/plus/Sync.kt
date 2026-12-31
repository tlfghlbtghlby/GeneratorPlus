package com.mawlida.plus

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import androidx.room.withTransaction
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class SyncState(val running: Boolean = false, val lastOk: Long = 0, val error: String = "", val phase: String = "", val pct: Int = 0, val detail: String = "")

/**
 * Local-first sync: every local change is saved on the phone first, marked "dirty", then sent in the
 * background. Changes made elsewhere are fetched by "updated_at" with a small overlap. Rows that keep
 * failing are skipped after a few tries; the "sync now" button gives them another chance.
 */
class SyncEngine(private val api: Api, private val dao: AppDao, ctx: Context, private val limited: Boolean = false, private val db: AppDb? = null) {
    private val prefs = ctx.getSharedPreferences("sync_${api.userId}" + (if (limited) "_acc" else "") + api.cloudTag(), Context.MODE_PRIVATE)
    init {
        // Subscribers got a public link code later: re-read them once so older rows receive it.
        if (!prefs.getBoolean("tok_v1", false)) prefs.edit().remove("cursor_subscribers").putBoolean("tok_v1", true).apply()
    }
    private val owner0 get() = api.dataOwner ?: api.userId
    private val mutex = Mutex()
    val state = MutableStateFlow(SyncState(lastOk = prefs.getLong("lastOk", 0)))

    private companion object {
        const val MAX_TRIES = 5
        const val OVERLAP_MS = 120_000L
        const val PAGE = 500
    }

    private fun iso(ms: Long): String {
        val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        f.timeZone = TimeZone.getTimeZone("UTC")
        return f.format(ms)
    }

    /** Phone edit time expressed in server time, never in the future. */
    private fun editMs(local: Long) = minOf(local + api.clockOffset, System.currentTimeMillis() + api.clockOffset)

    /** When the row was last edited on the server side (older rows without it fall back to the write time). */
    private fun srvEdit(o: JSONObject): Long =
        api.parseServerTime(if (o.isNull("edited_at") || !o.has("edited_at")) o.getString("updated_at") else o.getString("edited_at"))

    /** Edit time written to the phone's own clock terms. */
    private fun editTime(o: JSONObject): Long = srvEdit(o) - api.clockOffset

    /** A change waiting on this phone beats the server copy only if it was made later. */
    private fun localWins(dirty: Boolean?, localUpdated: Long, o: JSONObject) = dirty == true && localUpdated + api.clockOffset >= srvEdit(o)

    private suspend fun insertEd(table: String, updatedAt: Long, row: JSONObject) = api.insertRow(table, row.put("edited_at", iso(editMs(updatedAt))))

    private suspend fun patchNew(table: String, id: String, updatedAt: Long, fields: JSONObject): Boolean {
        val e = iso(editMs(updatedAt))
        val ok = api.patchRowIfNewer(table, id, fields.put("edited_at", e), e)
        if (!ok) rewind(table, updatedAt)   // a newer edit exists in the cloud: fetch it again
        return ok
    }

    private fun rewind(table: String, updatedAt: Long) {
        val key = "cursor_$table"
        val back = iso(editMs(updatedAt) - 10 * 60_000L)
        val cur = prefs.getString(key, null)
        if (cur == null || api.parseServerTime(cur) > api.parseServerTime(back)) prefs.edit().putString(key, back).apply()
    }

    private fun isoOrNull(ms: Long?): Any = if (ms == null) JSONObject.NULL else iso(ms)

    private var upTotal = 0; private var upDone = 0; private var downTables = 0; private var downRows = 0
    private fun prog(phase: String, pct: Double, detail: String) { state.value = SyncState(true, state.value.lastOk, "", phase, pct.toInt().coerceIn(0, 100), detail) }
    private fun upTick(n: Int) { upDone += n; if (upTotal > 0) prog("up", 100.0 * minOf(upDone, upTotal) / upTotal, "جاري رفع البيانات (${minOf(upDone, upTotal)} من $upTotal)") }

    /** After a full reset: delete everything on the server in a few requests instead of uploading thousands of rows one by one. */
    suspend fun wipeOnServer(now: Long): Boolean {
        if (api.userId == null || db == null) return false
        return try {
            val e = iso(editMs(now))
            val all = listOf("payments", "manual_debts", "subscribers", "fuses", "boards", "resources", "ops_entries", "wallet_entries", "amp_prices", "sub_types")
            for (t in all) api.softDeleteAll(t, e)
            val w = db.openHelper.writableDatabase
            for (t in all) w.execSQL("UPDATE $t SET dirty=0 WHERE deletedAt=?", arrayOf<Any>(now))
            true
        } catch (e: Exception) { false }
    }

    /** Deleted rows waiting to upload: ones the server never saw are dropped; the rest are marked deleted in bulk. */
    private suspend fun settleDeleted() {
        if (db == null) return
        val all = listOf("payments", "manual_debts", "subscribers", "fuses", "boards", "resources", "ops_entries", "wallet_entries", "amp_prices", "sub_types")
        val w = db.openHelper.writableDatabase
        for (t in all) {
            check()
            w.execSQL("DELETE FROM $t WHERE deletedAt IS NOT NULL AND pushed=0")
            val by = HashMap<Long, MutableList<String>>()
            w.query("SELECT id, deletedAt FROM $t WHERE dirty=1 AND deletedAt IS NOT NULL AND pushed=1").use { c ->
                while (c.moveToNext()) by.getOrPut(c.getLong(1)) { mutableListOf() }.add(c.getString(0))
            }
            if (by.values.sumOf { it.size } < 20) continue
            for ((k, ids) in by) {
                check()
                try {
                    api.softDeleteIds(t, ids, iso(editMs(k)))
                    ids.chunked(300).forEach { part -> w.execSQL("UPDATE $t SET dirty=0 WHERE deletedAt=? AND id IN (${part.joinToString(",") { "?" }})", (listOf<Any>(k) + part).toTypedArray()) }
                } catch (e: ApiException) { if (offline(e)) throw e }
            }
        }
        db.invalidationTracker.refreshVersionsAsync()
    }

    /** A backup imported again has the same ids as before: rows the server already holds are marked done instead of being uploaded again. */
    private suspend fun markKnown() {
        if (db == null) return
        val w = db.openHelper.writableDatabase
        for (t in listOf("subscribers", "payments", "manual_debts")) {
            check()
            val local = ArrayList<String>()
            w.query("SELECT id FROM $t WHERE pushed=0").use { c -> while (c.moveToNext()) local.add(c.getString(0)) }
            if (local.size < 200) continue
            try {
                val there = HashSet<String>()
                var off = 0
                while (true) { check(); val page = api.listIds(t, off); there.addAll(page); if (page.size < 1000) break; off += 1000 }
                val known = local.filter { it in there }
                known.chunked(300).forEach { part -> w.execSQL("UPDATE $t SET pushed=1, dirty=0 WHERE pushed=0 AND id IN (${part.joinToString(",") { "?" }})", part.toTypedArray<Any>()) }
            } catch (e: ApiException) { if (offline(e)) throw e }
        }
        db.invalidationTracker.refreshVersionsAsync()
    }

    /** Removes rows from this phone for good (after the server erased them). */
    fun dropLocal(table: String, col: String, ids: List<String>) {
        if (db == null || ids.isEmpty()) return
        val w = db.openHelper.writableDatabase
        ids.chunked(300).forEach { part -> w.execSQL("DELETE FROM $table WHERE $col IN (${part.joinToString(",") { "?" }})", part.toTypedArray<Any>()) }
        db.invalidationTracker.refreshVersionsAsync()
    }

    @Volatile private var cancelled = false
    @Volatile private var paused = false
    private class Stopped : Exception()
    private fun check() { if (cancelled) throw Stopped() }
    /** Stops the running sync at the next safe point and keeps automatic syncing off until the owner presses «مزامنة الآن». */
    fun stop() { paused = true; cancelled = true }

    suspend fun run(force: Boolean = false) {
        if (api.userId == null || Frozen.on) return
        if (force) paused = false else if (paused) return
        if (!mutex.tryLock()) return
        cancelled = false
        try {
            state.value = SyncState(true, state.value.lastOk, "")
            if (force) { dao.resetTypeAttempts(); dao.resetSubAttempts(); dao.resetPayAttempts(); dao.resetResAttempts(); dao.resetWalAttempts(); dao.resetOpsAttempts(); dao.resetAmpAttempts(); dao.resetDebtAttempts(); dao.resetBoardAttempts(); dao.resetFuseAttempts() }
            downTables = 0; downRows = 0; upDone = 0
            prog("down", 0.0, "جاري استلام البيانات")
            pull()
            settleDeleted()
            markKnown()
            upTotal = dao.dirtySubs(MAX_TRIES).size + dao.dirtyPays(MAX_TRIES).size + dao.dirtyDebts(MAX_TRIES).size
            if (upTotal > 0) prog("up", 0.0, "جاري رفع البيانات")
            push()
            pushMore()
            try { pullPurged() } catch (e: ApiException) { if (offline(e)) throw e }
            val now = System.currentTimeMillis()
            prefs.edit().putLong("lastOk", now).apply()
            state.value = SyncState(false, now, "")
        } catch (e: Stopped) {
            state.value = SyncState(false, state.value.lastOk, "تم إيقاف المزامنة. اضغط «مزامنة الآن» لتشغيلها.")
        } catch (e: ApiException) {
            state.value = SyncState(false, state.value.lastOk, e.message ?: "تعذرت المزامنة")
        } catch (e: Exception) {
            state.value = SyncState(false, state.value.lastOk, "تعذرت المزامنة، سنعيد المحاولة تلقائياً")
        } finally { mutex.unlock() }
    }

    /** Offline means stop and wait; any other refusal only counts against that one row. */
    private fun offline(e: ApiException) = e.message?.startsWith("تعذر الاتصال") == true

    private var noCreatedPatch = false
    private fun subFields(s: SubscriberE) = JSONObject().put("name", s.name).put("phone", s.phone).put("amps", s.amps)
        .put("serial", s.serial).put("notes", s.note)
        .put("sub_type_id", if (s.typeId.isEmpty()) JSONObject.NULL else s.typeId)
        .put("board_id", if (s.boardId.isEmpty()) JSONObject.NULL else s.boardId)
        .put("fuse_id", if (s.fuseId.isEmpty()) JSONObject.NULL else s.fuseId)
        .put("fixed_amount", s.fixedAmount).put("gift_amps", s.giftAmps).put("is_free", s.isFree).put("house_number", s.houseNumber)
        .put("deleted_at", isoOrNull(s.deletedAt))

    private suspend fun push() {
        val owner = owner0 ?: return
        for (t in dao.dirtyTypes(MAX_TRIES)) try {
            check()
            if (!t.pushed) insertEd("sub_types", t.updatedAt, JSONObject().put("id", t.id).put("owner_id", owner)
                .put("name", t.name).put("amp_price", t.ampPrice))
            patchNew("sub_types", t.id, t.updatedAt, JSONObject().put("name", t.name).put("amp_price", t.ampPrice)
                .put("deleted_at", isoOrNull(t.deletedAt)))
            dao.typePushed(t.id); dao.typeClean(t.id, t.updatedAt)
        } catch (e: ApiException) { if (offline(e)) throw e; dao.typeFail(t.id) }

        for (bd in dao.dirtyBoards(MAX_TRIES)) try {
            check()
            if (!bd.pushed) insertEd("boards", bd.updatedAt, JSONObject().put("id", bd.id).put("owner_id", owner).put("name", bd.name))
            patchNew("boards", bd.id, bd.updatedAt, JSONObject().put("name", bd.name).put("deleted_at", isoOrNull(bd.deletedAt)))
            dao.boardPushed(bd.id); dao.boardClean(bd.id, bd.updatedAt)
        } catch (e: ApiException) { if (offline(e)) throw e; dao.boardFail(bd.id) }

        for (fz in dao.dirtyFuses(MAX_TRIES)) try {
            check()
            if (!fz.pushed) insertEd("fuses", fz.updatedAt, JSONObject().put("id", fz.id).put("owner_id", owner).put("board_id", fz.boardId).put("name", fz.name))
            patchNew("fuses", fz.id, fz.updatedAt, JSONObject().put("name", fz.name).put("board_id", fz.boardId).put("deleted_at", isoOrNull(fz.deletedAt)))
            dao.fusePushed(fz.id); dao.fuseClean(fz.id, fz.updatedAt)
        } catch (e: ApiException) { if (offline(e)) throw e; dao.fuseFail(fz.id) }

        // New rows go up in batches (a restored backup has thousands); anything the batch did not take falls through to the per-row path below.
        for (chunk in dao.dirtySubs(MAX_TRIES).filter { !it.pushed }.chunked(200)) try {
            check()
            check()
            val arr = JSONArray()
            chunk.forEach { s -> arr.put(JSONObject(subFields(s).toString()).put("id", s.id).put("owner_id", owner).put("created_at", iso(s.createdAt)).put("edited_at", iso(editMs(s.updatedAt)))) }
            val ok = api.insertRows("subscribers", arr)
            chunk.filter { it.id in ok }.forEach { dao.subPushed(it.id); dao.subClean(it.id, it.updatedAt) }
            upTick(ok.size)
        } catch (e: ApiException) { if (offline(e)) throw e }
        for (chunk in dao.dirtyPays(MAX_TRIES).filter { !it.pushed }.chunked(200)) try {
            check()
            check()
            val arr = JSONArray()
            // the cloud refuses a payment of zero (it would fail the whole batch); such a row changes no total, so it stays on this phone only
            chunk.filter { it.amount > 0 }.forEach { p -> arr.put(JSONObject().put("id", p.id).put("owner_id", owner).put("subscriber_id", p.subscriberId).put("amount", p.amount)
                .put("month", p.month + "-01").put("note", p.note).put("paid_at", iso(p.createdAt)).put("deleted_at", isoOrNull(p.deletedAt))) }
            // a payment can never be edited in the cloud (the server refuses), so one that is already there is simply done
            if (arr.length() > 0) api.insertRows("payments", arr, merge = false)
            chunk.forEach { dao.payPushed(it.id); dao.payClean(it.id, it.updatedAt) }
            upTick(chunk.size)
        } catch (e: ApiException) { if (offline(e)) throw e }

        for (chunk in dao.dirtyDebts(MAX_TRIES).filter { !it.pushed }.chunked(200)) try {
            check()
            val arr = JSONArray()
            chunk.forEach { a -> arr.put(JSONObject().put("id", a.id).put("owner_id", owner).put("subscriber_id", a.subscriberId).put("amount", a.amount)
                .put("due_date", a.date).put("note", a.note).put("edited_at", iso(editMs(a.updatedAt)))) }
            val ok = api.insertRows("manual_debts", arr)
            chunk.filter { it.id in ok }.forEach { dao.debtPushed(it.id); dao.debtClean(it.id, it.updatedAt) }
            upTick(ok.size)
        } catch (e: ApiException) { if (offline(e)) throw e }

        for (s in dao.dirtySubs(MAX_TRIES)) try {
            check()
            val mutable = JSONObject().put("name", s.name).put("phone", s.phone).put("amps", s.amps)
                .put("serial", s.serial).put("notes", s.note)
                .put("sub_type_id", if (s.typeId.isEmpty()) JSONObject.NULL else s.typeId)
                .put("board_id", if (s.boardId.isEmpty()) JSONObject.NULL else s.boardId)
                .put("fuse_id", if (s.fuseId.isEmpty()) JSONObject.NULL else s.fuseId)
                .put("fixed_amount", s.fixedAmount).put("gift_amps", s.giftAmps).put("is_free", s.isFree).put("house_number", s.houseNumber)
                .put("deleted_at", isoOrNull(s.deletedAt))
            if (!s.pushed) insertEd("subscribers", s.updatedAt, JSONObject(mutable.toString()).put("id", s.id).put("owner_id", owner).put("created_at", iso(s.createdAt)))
            patchNew("subscribers", s.id, s.updatedAt, mutable)
            // A restored subscriber keeps his real start date on the server too (best effort; never blocks the upload).
            if (!noCreatedPatch && s.createdAt < s.updatedAt - 86_400_000L) {
                try { api.patchRow("subscribers", s.id, JSONObject().put("created_at", iso(s.createdAt))) } catch (e: ApiException) { if (offline(e)) throw e; noCreatedPatch = true }
            }
            dao.subPushed(s.id); dao.subClean(s.id, s.updatedAt); upTick(1)
        } catch (e: ApiException) { if (offline(e)) throw e; dao.subFail(s.id) }

        for (p in dao.dirtyPays(MAX_TRIES)) try {
            check()
            if (p.amount <= 0) { dao.payPushed(p.id); dao.payClean(p.id, p.updatedAt); upTick(1); continue }
            if (!p.pushed) api.insertRow("payments", JSONObject().put("id", p.id).put("owner_id", owner)
                .put("subscriber_id", p.subscriberId).put("amount", p.amount).put("month", p.month + "-01")
                .put("note", p.note).put("paid_at", iso(p.createdAt)))
            // A payment's amount can never be edited; only its deletion mark changes.
            if (p.pushed || p.deletedAt != null) api.patchRow("payments", p.id, JSONObject().put("deleted_at", isoOrNull(p.deletedAt)))
            dao.payPushed(p.id); dao.payClean(p.id, p.updatedAt); upTick(1)
        } catch (e: ApiException) { if (offline(e)) throw e; dao.payFail(p.id) }
    }

    private suspend fun pushMore() {
        val owner = owner0 ?: return
        for (r in dao.dirtyRes(MAX_TRIES)) try {
            check()
            if (!r.pushed) api.insertRow("resources", JSONObject().put("id", r.id).put("owner_id", owner)
                .put("kind", r.kind).put("amount", r.amount).put("month", r.month + "-01").put("note", r.note))
            if (r.pushed || r.deletedAt != null) api.patchRow("resources", r.id, JSONObject().put("deleted_at", isoOrNull(r.deletedAt)))
            dao.resPushed(r.id); dao.resClean(r.id, r.updatedAt)
        } catch (e: ApiException) { if (offline(e)) throw e; dao.resFail(r.id) }

        for (e in dao.dirtyOps(MAX_TRIES)) try {
            check()
            if (!e.pushed) api.insertRow("ops_entries", JSONObject().put("id", e.id).put("owner_id", owner)
                .put("kind", e.kind).put("value", e.value).put("note", e.note))
            if (e.pushed || e.deletedAt != null) api.patchRow("ops_entries", e.id, JSONObject().put("deleted_at", isoOrNull(e.deletedAt)))
            dao.opsPushed(e.id); dao.opsClean(e.id, e.updatedAt)
        } catch (x: ApiException) { if (offline(x)) throw x; dao.opsFail(e.id) }

        for (a in dao.dirtyDebts(MAX_TRIES)) try {
            check()
            if (!a.pushed) insertEd("manual_debts", a.updatedAt, JSONObject().put("id", a.id).put("owner_id", owner)
                .put("subscriber_id", a.subscriberId).put("amount", a.amount).put("due_date", a.date).put("note", a.note))
            patchNew("manual_debts", a.id, a.updatedAt, JSONObject().put("amount", a.amount).put("due_date", a.date).put("note", a.note)
                .put("deleted_at", isoOrNull(a.deletedAt)))
            dao.debtPushed(a.id); dao.debtClean(a.id, a.updatedAt); upTick(1)
        } catch (e: ApiException) { if (offline(e)) throw e; dao.debtFail(a.id) }

        for (a in dao.dirtyAmp(MAX_TRIES)) try {
            check()
            if (!a.pushed) insertEd("amp_prices", a.updatedAt, JSONObject().put("id", a.id).put("owner_id", owner)
                .put("sub_type_id", a.typeId).put("month", fullDate(a.month)).put("price", a.price))
            patchNew("amp_prices", a.id, a.updatedAt, JSONObject().put("price", a.price).put("month", fullDate(a.month))
                .put("deleted_at", isoOrNull(a.deletedAt)))
            dao.ampPushed(a.id); dao.ampClean(a.id, a.updatedAt)
        } catch (e: ApiException) { if (offline(e)) throw e; dao.ampFail(a.id) }

        for (w in dao.dirtyWal(MAX_TRIES)) try {
            check()
            if (!w.pushed) api.insertRow("wallet_entries", JSONObject().put("id", w.id).put("owner_id", owner)
                .put("kind", w.kind).put("amount", w.amount).put("note", w.note).put("type", w.type).put("with_acc", w.withAcc))
            if (w.pushed || w.deletedAt != null) api.patchRow("wallet_entries", w.id, JSONObject().put("deleted_at", isoOrNull(w.deletedAt)))
            dao.walPushed(w.id); dao.walClean(w.id, w.updatedAt)
        } catch (e: ApiException) { if (offline(e)) throw e; dao.walFail(w.id) }
    }

    private suspend fun pullTable(table: String, apply: suspend (JSONObject) -> Unit) {
        val key = "cursor_$table"
        val cur = prefs.getString(key, null)
        val since = cur?.let { iso(api.parseServerTime(it) - OVERLAP_MS) }
        var offset = 0
        var newest = cur
        while (true) {
            check()
            val page = api.pull(table, since, offset, PAGE)
            // one database transaction per page: the screens refresh once per page instead of once per row
            val doPage: suspend () -> Unit = {
                for (i in 0 until page.length()) {
                    val o = page.getJSONObject(i)
                    apply(o)
                    val ts = o.getString("updated_at")
                    if (newest == null || ts > newest!!) newest = ts
                }
            }
            if (db != null) db.withTransaction { doPage() } else doPage()
            downRows += page.length()
            prog("down", 100.0 * (downTables + minOf(0.9, page.length().toDouble() / PAGE)) / 10, "جاري استلام البيانات ($downRows سجل)")
            if (page.length() < PAGE) break
            offset += PAGE
        }
        if (newest != null) prefs.edit().putString(key, newest).apply()
        downTables++
    }

    private fun del(o: JSONObject): Long? = if (o.isNull("deleted_at")) null else api.parseServerTime(o.getString("deleted_at"))

    /** Removes from this phone the bin items the server erased for good, so they can never come back. */
    private suspend fun pullPurged() {
        val key = "cursor_purged"
        val cur = prefs.getString(key, null)
        var newest = cur
        var offset = 0
        while (true) {
            val page = api.purgedSince(cur, offset)
            for (i in 0 until page.length()) {
                val o = page.getJSONObject(i); val id = o.getString("row_id")
                when (o.getString("tbl")) {
                    "boards" -> dao.dropBoard(id); "fuses" -> dao.dropFuse(id); "manual_debts" -> dao.dropDebt(id)
                    "sub_types" -> dao.dropType(id); "amp_prices" -> dao.dropAmp(id)
                }
                val ts = o.getString("purged_at"); if (newest == null || ts > newest) newest = ts
            }
            if (page.length() < 1000) break
            offset += 1000
        }
        if (newest != null) prefs.edit().putString(key, newest).apply()
    }

    private suspend fun pull() {
        pullTable("sub_types") { o ->
            val id = o.getString("id")
            dao.getType(id)?.let { l -> if (localWins(l.dirty, l.updatedAt, o)) return@pullTable }
            dao.put(SubTypeE(id, o.getString("name"), o.optDouble("amp_price", 0.0).toLong(),
                editTime(o), del(o), false, true, 0))
        }
        pullTable("boards") { o ->
            val id = o.getString("id")
            dao.getBoard(id)?.let { l -> if (localWins(l.dirty, l.updatedAt, o)) return@pullTable }
            dao.put(BoardE(id, o.getString("name"), editTime(o), del(o), false, true, 0))
        }
        pullTable("fuses") { o ->
            val id = o.getString("id")
            dao.getFuse(id)?.let { l -> if (localWins(l.dirty, l.updatedAt, o)) return@pullTable }
            dao.put(FuseE(id, o.getString("board_id"), o.getString("name"), editTime(o), del(o), false, true, 0))
        }
        pullTable("subscribers") { o ->
            val id = o.getString("id")
            dao.getSub(id)?.let { l -> if (localWins(l.dirty, l.updatedAt, o)) return@pullTable }
            dao.put(SubscriberE(id, o.optInt("serial", 0), o.getString("name"), o.optString("phone", ""),
                Math.round(o.optDouble("amps", 0.0)).toInt(),
                if (o.isNull("sub_type_id")) "" else o.getString("sub_type_id"),
                o.optString("notes", ""), api.parseServerTime(o.getString("created_at")),
                editTime(o), del(o), false, true, 0, o.optString("public_token", ""),
                if (o.isNull("board_id")) "" else o.getString("board_id"), if (o.isNull("fuse_id")) "" else o.getString("fuse_id"),
                o.optLong("fixed_amount", 0), o.optInt("gift_amps", 0), o.optBoolean("is_free", false), o.optString("house_number", "")))
        }
        pullTable("payments") { o ->
            val id = o.getString("id")
            if (dao.getPay(id)?.dirty == true) return@pullTable
            if (!okYm(o.getString("month"))) return@pullTable   // a date outside yyyy-MM-dd (for example a 5-digit year) is never stored
            dao.put(PaymentE(id, o.getString("subscriber_id"), o.optDouble("amount", 0.0).toLong(),
                o.getString("month").take(7), o.optString("note", ""),
                api.parseServerTime(o.getString("created_at")), api.parseServerTime(o.getString("updated_at")),
                del(o), false, true, 0, if (o.isNull("created_by")) "" else o.getString("created_by")))
        }
        pullTable("resources") { o ->
            val id = o.getString("id")
            if (dao.getRes(id)?.dirty == true) return@pullTable
            if (!okYm(o.getString("month"))) return@pullTable
            dao.put(ResourceE(id, o.getString("kind"), o.optDouble("amount", 0.0).toLong(), o.getString("month").take(7),
                o.optString("note", ""), api.parseServerTime(o.getString("created_at")),
                api.parseServerTime(o.getString("updated_at")), del(o), false, true, 0))
        }
        pullTable("ops_entries") { o ->
            val id = o.getString("id")
            if (dao.getOps(id)?.dirty == true) return@pullTable
            dao.put(OpsE(id, o.getString("kind"), o.optDouble("value", 0.0), o.optString("note", ""),
                api.parseServerTime(o.getString("created_at")), api.parseServerTime(o.getString("updated_at")),
                del(o), false, true, 0))
        }
        pullTable("manual_debts") { o ->
            val id = o.getString("id")
            dao.getDebt(id)?.let { l -> if (localWins(l.dirty, l.updatedAt, o)) return@pullTable }
            if (!okYm(o.getString("due_date"))) return@pullTable
            dao.put(DebtE(id, o.getString("subscriber_id"), o.optDouble("amount", 0.0).toLong(), o.getString("due_date"), o.optString("note", ""),
                editTime(o), del(o), false, true, 0))
        }
        pullTable("amp_prices") { o ->
            val id = o.getString("id")
            dao.getAmp(id)?.let { l -> if (localWins(l.dirty, l.updatedAt, o)) return@pullTable }
            if (!okYm(o.getString("month"))) return@pullTable
            dao.put(AmpPriceE(id, o.getString("sub_type_id"), o.getString("month").take(10), o.optDouble("price", 0.0).toLong(),
                editTime(o), del(o), false, true, 0))
        }
        pullTable("wallet_entries") { o ->
            val id = o.getString("id")
            if (dao.getWal(id)?.dirty == true) return@pullTable
            dao.put(WalletE(id, o.getString("kind"), o.optDouble("amount", 0.0).toLong(), o.optString("note", ""),
                api.parseServerTime(o.getString("created_at")), api.parseServerTime(o.getString("updated_at")),
                del(o), false, true, 0, o.optString("type", ""), o.optString("with_acc", "")))
        }
    }
}

/** Shows whether the phone is uploading or receiving, with a bar and a line of words under it. */
@Composable
fun SyncBarContent(st: SyncState, compact: Boolean = false) {
    val up = st.phase == "up"
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(if (up) "⬆️ رفع" else "⬇️ استلام", fontWeight = FontWeight.Bold, fontSize = if (compact) 12.sp else 14.sp)
            Text("${st.pct}%", fontWeight = FontWeight.Bold, fontSize = if (compact) 12.sp else 14.sp)
        }
        LinearProgressIndicator(progress = { st.pct / 100f }, Modifier.fillMaxWidth().height(if (compact) 5.dp else 8.dp).clip(RoundedCornerShape(4.dp)),
            color = if (up) androidx.compose.ui.graphics.Color(0xFF2E9E5B) else MaterialTheme.colorScheme.primary)
        Text(st.detail, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SyncCard(sync: SyncEngine) {
    val st by sync.state.collectAsState()
    val scope = rememberCoroutineScope()
    Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("المزامنة", fontWeight = FontWeight.Bold)
            val last = if (st.lastOk == 0L) "لم تتم بعد" else {
                val m = ((System.currentTimeMillis() - st.lastOk) / 60000).toInt()
                if (m < 1) "الآن" else if (m < 60) "منذ $m دقيقة" else "منذ ${m / 60} ساعة"
            }
            if (st.running && st.phase.isNotEmpty()) SyncBarContent(st)
            Text("آخر مزامنة: $last", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (st.error.isNotEmpty()) Text(st.error, fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
            Text("بياناتك تُحفظ على الهاتف أولاً وتُرسل تلقائياً عند توفر الإنترنت.", fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (st.running) OutlinedButton({ sync.stop() }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("⏹ إيقاف المزامنة", fontWeight = FontWeight.Bold) }
            else Button({ scope.launch { sync.run(force = true) } }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) { Text("مزامنة الآن") }
        }
    }
}

private fun fullDate(m: String) = if (m.length == 7) "$m-01" else m

/** True for a date that starts with a 4-digit year, a dash and a 2-digit month (yyyy-MM or yyyy-MM-dd). */
internal fun okYm(s: String): Boolean = s.length >= 7 && s[4] == '-' && s.substring(0, 4).all { it.isDigit() } && s.substring(5, 7).all { it.isDigit() }
