package com.mawlida.plus

import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.net.URLEncoder
import java.util.Calendar
import java.util.Locale
import java.util.UUID

// ---------- helpers ----------

fun money(v: Long): String = String.format(Locale.US, "%,d", v) + " د.ع"

fun monthKeyOf(millis: Long): String {
    val c = Calendar.getInstance().apply { timeInMillis = millis }
    return String.format(Locale.US, "%04d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1)
}

fun currentMonth(): String = monthKeyOf(System.currentTimeMillis())

fun shiftMonth(key: String, delta: Int): String {
    val y = key.take(4).toIntOrNull() ?: currentMonth().take(4).toInt(); val m = (key.drop(5).take(2).toIntOrNull() ?: 1) - 1 + delta
    val c = Calendar.getInstance().apply { clear(); set(y, 0, 1); add(Calendar.MONTH, m) }
    return monthKeyOf(c.timeInMillis)
}

private val MonthNames = listOf("كانون الثاني", "شباط", "آذار", "نيسان", "أيار", "حزيران",
    "تموز", "آب", "أيلول", "تشرين الأول", "تشرين الثاني", "كانون الأول")

private fun digitsAt(k: String, from: Int, to: Int) = k.length >= to && (from until to).all { k[it].isDigit() }
/** "yyyy-MM" -> "M/yyyy". Text that does not have that shape (a damaged or foreign row) is shown as it is and never crashes a screen. */
fun monthLabel(key: String): String =
    if (digitsAt(key, 0, 4) && key.length >= 7 && key[4] == '-' && digitsAt(key, 5, 7)) key.substring(5, 7).toInt().toString() + "/" + key.substring(0, 4) else key
/** "yyyy-MM-dd" -> "d/M/yyyy", "yyyy-MM" -> "M/yyyy", anything else as it is. */
fun dayLabel(key: String): String =
    if (digitsAt(key, 0, 4) && key.length >= 10 && key[4] == '-' && digitsAt(key, 5, 7) && key[7] == '-' && digitsAt(key, 8, 10))
        key.substring(8, 10).toInt().toString() + "/" + key.substring(5, 7).toInt() + "/" + key.substring(0, 4)
    else monthLabel(key)

private fun newId() = UUID.randomUUID().toString()

fun waLink(phone: String, text: String): String {
    var d = phone.filter { it.isDigit() }
    if (d.startsWith("00")) d = d.drop(2) else if (d.startsWith("0")) d = "964" + d.drop(1)
    return "https://wa.me/$d?text=" + URLEncoder.encode(text, "UTF-8")
}

/** Everything the screens need, worked out once per change. */
data class DebtRow(val month: String, val due: Long, val paid: Long, val left: Long, val manualId: String? = null, val note: String = "")

/** One line of the wallet log. signed: + adds to the wallet, − takes from it. acc: who it belongs to ("" = the manager). */
data class WRow(val id: String, val type: String, val signed: Long, val title: String, val desc: String, val acc: String, val time: Long, val deletable: Boolean, val extra: String = "")

class Book(
    val types: List<SubTypeE>, val subs: List<SubscriberE>, allPays: List<PaymentE>, val month: String,
    val res: List<ResourceE> = emptyList(), val wallet: List<WalletE> = emptyList(),
    val prices: List<AmpPriceE> = emptyList(), val manual: List<DebtE> = emptyList(),
    val boards: List<BoardE> = emptyList(), val fuses: List<FuseE> = emptyList(),
    val removed: List<AmpPriceE> = emptyList(), val creditNet: Boolean = false
) {
    /** Cash actually received; write-offs (مقطوع / مجاني) are kept apart and never counted as money. */
    /**
     * Payments older than the online retention period are rolled into one "carried forward" row per subscriber (note starts with ⊕).
     * A phone that still holds the original payments ignores that row, so nothing is counted twice; a fresh phone uses it.
     */
    private val eff: List<PaymentE> = run {
        fun isAgg(p: PaymentE) = p.note.startsWith("⊕") || p.note.startsWith("$WAIVE_MARK ⊕")
        val aggs = allPays.filter(::isAgg)
        if (aggs.isEmpty()) allPays else {
            val firstOrig = allPays.filter { !isAgg(it) }.groupBy { it.subscriberId }.mapValues { e -> e.value.minOf { it.createdAt } }
            val keep = HashSet<String>()
            aggs.groupBy { it.subscriberId }.forEach { (sid, list) ->
                list.groupBy { it.isWaive }.forEach { (_, l) ->
                    val latest = l.maxByOrNull { it.createdAt }!!
                    val fo = firstOrig[sid]
                    if (fo == null || fo > latest.createdAt) keep.add(latest.id)
                }
            }
            allPays.filter { !isAgg(it) || it.id in keep }
        }
    }
    val pays: List<PaymentE> = eff.filter { !it.isWaive && !it.isCredit }
    val waives: List<PaymentE> = eff.filter { it.isWaive && !it.isCredit }
    private val storedCredit: Map<String, Long> = eff.filter { it.isCredit }.groupBy { it.subscriberId }.mapValues { e -> e.value.sumOf { it.creditSigned } }
    private val price = types.associate { it.id to it.ampPrice }
    // Lookup tables built once per Book, so that big lists (hundreds of subscribers, thousands of payments) stay smooth.
    private val paysBySub: Map<String, List<PaymentE>> = (pays + waives).groupBy { it.subscriberId }
    private val paidTotalBySub: Map<String, Long> = paysBySub.mapValues { e -> e.value.sumOf { it.amount } }
    private val manualBySub: Map<String, List<DebtE>> = manual.groupBy { it.subscriberId }
    private val pricesByType: Map<String, List<AmpPriceE>> = prices.groupBy { it.typeId }
    /** Saved monthly dues (amount, amps), key = subscriber|month. */
    private val subDues: Map<String, Pair<Long, Int>> = HashMap<String, Pair<Long, Int>>().also { m ->
        manual.forEach { d -> SUB_DUE_RE.find(d.note)?.let { r ->
            val k = d.subscriberId + "|" + d.date.take(7); val c = m[k]
            m[k] = Pair((c?.first ?: 0L) + d.amount, (c?.second ?: 0) + (r.groupValues[1].toIntOrNull() ?: 0))
        } }
    }
    private val chargeCache = java.util.concurrent.ConcurrentHashMap<SubscriberE, List<DebtRow>>()
    private val priceCache = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** Price for a month = sum of all pricings added for that month (e.g. 6000 then another 5000); if none, the type's base price. */
    fun priceAt(typeId: String, m: String): Long = priceCache.getOrPut("$typeId|$m") {
        (pricesByType[typeId] ?: emptyList()).filter { it.month.startsWith(m) }.takeIf { it.isNotEmpty() }?.sumOf { it.price } ?: (price[typeId] ?: 0L)
    }
    /** A subscriber with a fixed monthly amount pays it every month regardless of the pricing. */
    fun fixedStart(s: SubscriberE): String {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = s.createdAt }
        val k = monthKeyOf(s.createdAt)
        return if (c.get(java.util.Calendar.DAY_OF_MONTH) == 1) k else shiftMonth(k, 1)
    }
    /** Automatic charges start here: after the last due saved by a backup import, otherwise his first full month. */
    fun chargeStart(s: SubscriberE): String { val a = autoFrom(s.note); val f = fixedStart(s); return if (a != null && a > f) a else f }
    private fun autoDue(s: SubscriberE, m: String): Long =
        if (s.isFree || isOff(s.note) || m < chargeStart(s)) 0L else if (s.fixedAmount > 0) s.fixedAmount else s.amps.toLong() * priceAt(s.typeId, m)
    fun dueIn(s: SubscriberE, m: String) = autoDue(s, m) + (subDues[s.id + "|" + m]?.first ?: 0L)
    /** Amps of his due in a month: as saved when it was issued, not as they are today. */
    fun ampsIn(s: SubscriberE, m: String): Int = (subDues[s.id + "|" + m]?.second ?: 0) + (if (autoDue(s, m) > 0) s.amps else 0)
    fun paidIn(s: SubscriberE, m: String) = (paysBySub[s.id] ?: emptyList()).filter { it.month == m && !isDebtPay(it.note) }.sumOf { it.amount }
    /** Every pricing added for the subscriber's type is its own charge (dated), never merged; payments settle the oldest first. */
    private class Ch(val date: String, val amount: Long, val manualId: String? = null, val note: String = "")
    fun charges(s: SubscriberE): List<DebtRow> = chargeCache.getOrPut(s) { computeCharges(s) }
    private fun computeCharges(s: SubscriberE): List<DebtRow> {
        val start = chargeStart(s); val end = currentMonth(); val from = autoFrom(s.note)
        val since = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(s.createdAt))
        fun full(m: String) = if (m.length == 7) "$m-01" else m
        // pricings dated before the subscriber joined are not charged to him automatically; the owner adds a manual debt instead
        val typePrices = pricesByType[s.typeId] ?: emptyList()
        val own = typePrices.filter { it.month.take(7) <= end && (full(it.month) >= since || it.month.take(7) > start) && (from == null || it.month.take(7) >= from) }
        val list = ArrayList<Ch>()
        if (s.isFree || isOff(s.note)) {
            // free or inactive subscription: no automatic charges (manual debts still apply)
        } else if (s.fixedAmount > 0) {
            // charged on the 1st of every month, starting from the first month-start on or after the subscription date
            var m = start; var n = 0
            while (m <= end && n < 240) { list.add(Ch("$m-01", s.fixedAmount)); m = shiftMonth(m, 1); n++ }
        } else {
        own.forEach { list.add(Ch(full(it.month), s.amps.toLong() * it.price)) }
        val base = price[s.typeId] ?: 0L
        if (base > 0) {
            var m = start; var n = 0
            val pricedMonths = typePrices.map { it.month.take(7) }.toHashSet()
            while (m <= end && n < 120) {
                if (m !in pricedMonths) list.add(Ch("$m-01", s.amps.toLong() * base))
                m = shiftMonth(m, 1); n++
            }
        }
        }
        (manualBySub[s.id] ?: emptyList()).forEach { list.add(Ch(it.date, it.amount, it.id, it.note)) }
        val led = storedCredit[s.id] ?: 0L
        // credit ledger: taken off the debt only when the option is on; money paid out of a derived balance always counts
        var rest = (paidTotalBySub[s.id] ?: 0L) + (if (creditNet) led else if (autoFrom(s.note) != null) 0L else minOf(0L, led))
        val sorted = list.sortedBy { it.date }
        // Step 1: a payment (or write-off) made for a month settles that month's charges first, preferring the charge whose remaining amount equals it,
        // so paying one of several same-month dues clears that one and not an older one. Step 2: what is left settles the oldest charges, as before.
        val room = LongArray(sorted.size) { sorted[it].amount }
        (paysBySub[s.id] ?: emptyList()).filter { it.amount > 0 }.groupBy { it.month.take(7) }.forEach { (m, ps) ->
            val idx = sorted.indices.filter { sorted[it].date.take(7) == m }
            if (idx.isEmpty()) return@forEach
            ps.sortedBy { it.createdAt }.forEach { p ->
                var r = p.amount
                val exact = idx.firstOrNull { room[it] == r }
                if (exact != null) { room[exact] = 0; rest -= r; return@forEach }
                for (i in idx) { if (r <= 0) break; val t = minOf(r, room[i]); room[i] -= t; r -= t; rest -= t }
            }
        }
        return sorted.mapIndexed { i, c ->
            val p = minOf(rest, room[i]); rest -= p
            val left = room[i] - p
            DebtRow(c.date, c.amount, c.amount - left, left, c.manualId, c.note)
        }
    }
    /** Pricings the owner deleted that would have applied to this subscriber (shown struck through; what he already paid simply becomes balance). */
    fun removedFor(s: SubscriberE): List<DebtRow> {
        if (s.isFree || isOff(s.note) || s.fixedAmount > 0) return emptyList()
        val start = monthKeyOf(s.createdAt); val end = currentMonth(); val from = autoFrom(s.note)
        val since = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(s.createdAt))
        fun full(m: String) = if (m.length == 7) "$m-01" else m
        return removed.filter { it.typeId == s.typeId && it.month.take(7) <= end && (full(it.month) >= since || it.month.take(7) > start) && (from == null || it.month.take(7) >= from) }
            .sortedBy { it.month }.map { DebtRow(full(it.month), s.amps.toLong() * it.price, 0, 0) }
    }
    /** Months whose only pricing was deleted, so payments recorded against them are shown struck through too. */
    fun removedMonths(s: SubscriberE): Set<String> =
        removed.filter { it.typeId == s.typeId && prices.none { p -> p.typeId == s.typeId && p.month.take(7) == it.month.take(7) } && (price[s.typeId] ?: 0L) <= 0 }
            .map { it.month.take(7) }.toSet()
    fun debts(s: SubscriberE): List<DebtRow> = charges(s).filter { it.left > 0 }
    fun debtTotal(s: SubscriberE) = debts(s).sumOf { it.left }
    /** Every subscriber's state and debt, worked out once (in the background, with the book) instead of on every screen draw. */
    val payStates by lazy { subs.associate { it.id to payState(it) } }
    val debtTotals by lazy { subs.associate { it.id to debtTotal(it) } }
    /** Money paid beyond everything that was due. */
    fun balanceOf(s: SubscriberE): Long {
        val led = storedCredit[s.id] ?: 0L; val paid = paidTotalBySub[s.id] ?: 0L; val due = charges(s).sumOf { it.due }
        // a subscriber brought from a backup keeps exactly his ledger balance (less his debt when the option is on)
        return if (autoFrom(s.note) != null) (if (creditNet) led - maxOf(0L, due - paid) else led).coerceAtLeast(0)
        else (paid + led - due).coerceAtLeast(0)
    }
    /** The credit ledger of one subscriber, newest first. */
    fun ledgerOf(s: SubscriberE): List<PaymentE> = eff.filter { it.isCredit && it.subscriberId == s.id }.sortedByDescending { it.createdAt }
    fun creditLedger(s: SubscriberE): Long = storedCredit[s.id] ?: 0L
    /** Credit shown for the month: the balance kept from a backup (plus any overpayment after the import), or the month's overpayment. */
    fun creditOf(s: SubscriberE): Long {
        val over = (paid(s) - due(s)).coerceAtLeast(0); val a = autoFrom(s.note)
        return if (a != null) (if (creditNet) balanceOf(s) else maxOf(0L, storedCredit[s.id] ?: 0L) + (if (month >= a) over else 0L)) else if (s in active) over else 0L
    }
    // the subscribers of the month: whoever has a due in it (one stopped later still counts for the months he was billed); free ones never
    val active = subs.filter { !it.isFree && (dueIn(it, month) > 0 || (autoFrom(it.note) == null && !isOff(it.note) && fixedStart(it) <= month)) }
    fun typeName(s: SubscriberE) = types.firstOrNull { it.id == s.typeId }?.name ?: "—"
    fun due(s: SubscriberE) = dueIn(s, month)
    fun paid(s: SubscriberE) = paidIn(s, month)
    fun left(s: SubscriberE) = (due(s) - paid(s)).coerceAtLeast(0)
    val totalDue: Long by lazy { active.sumOf { due(it) } }
    val totalPaid: Long by lazy { pays.filter { it.month == month }.sumOf { it.amount } }
    val totalLeft: Long by lazy { active.sumOf { left(it) } }
    val totalCredit: Long by lazy { subs.sumOf { creditOf(it) } }
    /** Amps that are charged (paid for), amps given as gifts, and the real total delivered. */
    val paidAmps: Int by lazy { active.sumOf { ampsIn(it, month) } }
    /** What the month's cards show, as the other program does: payments made on the month's dues, plus what is still owed. */
    val cardPaid: Long by lazy { active.sumOf { paid(it) } }
    val giftAmps: Int by lazy { active.sumOf { it.giftAmps } }
    val totalAmps: Int by lazy { paidAmps + giftAmps }
    val totalExpenses: Long by lazy { res.filter { it.month == month }.sumOf { it.amount } }
    val net: Long by lazy { totalPaid - totalExpenses }
    /** The statistics cards' counts, worked out once with the book rather than on every draw of the screen. */
    val billable: List<SubscriberE> by lazy { active.filter { due(it) > 0 } }
    val paidCount: Int by lazy { billable.count { paid(it) > 0 } }
    val unpaidCount: Int by lazy { billable.count { left(it) > 0 } }
    val unpaidList: List<SubscriberE> by lazy { active.filter { left(it) > 0 }.sortedByDescending { left(it) } }
    val monthPays: List<PaymentE> by lazy { pays.filter { it.month == month } }
    /** Called in the background so that every number the first two tabs show is ready before the screen is drawn. */
    fun warm() {
        payStates.size; debtTotals.size; totalLeft; totalDue; cardPaid; totalCredit; totalAmps; net; paidCount; unpaidCount; unpaidList; monthPays
        try { walletBalance } catch (e: Exception) { }
    }
    /** When the wallet started following payments and expenses automatically (earlier ones are not counted). */
    val walletStart: Long get() = wallet.filter { it.type == "start" }.minOfOrNull { it.createdAt } ?: Long.MAX_VALUE
    /** Every wallet movement, newest first: manual moves, payments (by who collected them), expenses and settlements. */
    fun walletRows(owner: String): List<WRow> {
        val st = walletStart
        val out = ArrayList<WRow>()
        val names = subs.associate { it.id to it.name }
        wallet.filter { it.type != "start" }.forEach { w ->
            when {
                w.type.startsWith("settle") -> {
                    val label = if (w.type == "settle_full") "تحاسب كامل" else "تحاسب جزئي"
                    // the money leaves the accountant's hands and lands in the owner's: the total in the wallet does not change
                    out.add(WRow(w.id, "settle", -w.amount, label, w.note, w.withAcc, w.createdAt, true))
                    out.add(WRow(w.id, "settle_in", w.amount, "استلام من محاسب ($label)", w.note, "", w.createdAt, false, w.withAcc))
                }
                w.kind == "deposit" -> out.add(WRow(w.id, "deposit", w.amount, "إيداع", w.note, if (w.withAcc == owner) "" else w.withAcc, w.createdAt, true))
                else -> out.add(WRow(w.id, "withdraw", -w.amount, "سحب", w.note, if (w.withAcc == owner) "" else w.withAcc, w.createdAt, true))
            }
        }
        pays.filter { it.deletedAt == null && it.createdAt >= st }.forEach { p ->
            val acc = if (p.createdBy.isBlank() || p.createdBy == owner) "" else p.createdBy
            out.add(WRow(p.id, "payment", p.amount, "تسديد", names[p.subscriberId] ?: "", acc, p.createdAt, false, p.month))
        }
        res.filter { it.deletedAt == null && it.createdAt >= st }.forEach { r ->
            out.add(WRow(r.id, "expense", -r.amount, "مصروفات", r.note, "", r.createdAt, false, r.kind))
        }
        return out.sortedByDescending { it.time }
    }
    val walletBalance: Long by lazy { walletRows("").sumOf { it.signed } }
}

// ---------- shell with bottom navigation ----------

@Composable
fun OwnerShell(
    api: Api, s: Screen.Home, mode: ThemeMode, onMode: (ThemeMode) -> Unit,
    onRefresh: () -> Unit, onLogout: () -> Unit
) {
    val ctx = LocalContext.current
    val rolePrefs = remember { ctx.getSharedPreferences("gp_role", android.content.Context.MODE_PRIVATE) }
    var accOwner by remember(api.userId) { mutableStateOf(rolePrefs.getString("acc_" + api.userId, null)) }
    api.dataOwner = accOwner
    val limited = accOwner != null
    val db = remember(api.userId, limited) { AppDb.open(ctx, (api.userId ?: "local") + if (limited) "_acc" else "") }
    DisposableEffect(db) { onDispose { db.close() } }
    val dao = remember(db) { Frozen.wrap(ctx, db.dao()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(api.userId) { api.userId?.let { LocalPrefs.bindUser(ctx, it) } }
    LaunchedEffect(api.userId, limited) {
        if (!limited && api.userId != null && !Frozen.on) {
            AutoBackup.setOwner(ctx, api.userId!!); AutoBackup.schedule(ctx)
            try { OldPay.setMonths(ctx, api.myRetention().months) } catch (e: Exception) { }
        }
    }
    // Remember this account on the phone so that signing out leads to the saved-accounts screen.
    LaunchedEffect(api.userId, accOwner) {
        val uid = api.userId ?: return@LaunchedEffect
        try {
            if (accOwner == null) {
                SavedAccounts.rememberOwner(ctx, uid, s.profile, api.email)
                val arr = api.accountantLinks()
                SavedAccounts.setAccountants(ctx, uid, (0 until arr.length()).map { arr.getJSONObject(it) }.filter { it.optBoolean("active", true) }
                    .map { SavedAcc(it.getString("accountant_id"), it.optString("name"), it.optString("phone")) })
            } else {
                SavedAccounts.rememberAccountant(ctx, accOwner!!, s.profile, uid, api.myAccountantInfo()?.optString("name") ?: "")
            }
        } catch (e: Exception) { }
    }
    LaunchedEffect(db) {
        try {
            val t = System.currentTimeMillis() - 15L * 86_400_000L
            dao.purgeBoards(t); dao.purgeFuses(t); dao.purgeDebts(t); dao.purgeTypes(t); dao.purgeAmps(t)
        } catch (e: Exception) { }
    }
    LaunchedEffect(api.userId) {
        var first = true
        var tick = 0
        while (true) {
            try { if (api.pingDevice(first)) { onLogout(); return@LaunchedEffect } } catch (e: Exception) { }
            first = false
            // An accountant's permissions are re-read as well: a narrowed grant, a stop or a removal by the owner takes effect on a running app.
            val tk = ++tick
            if (limited && tk % 5 == 0) {
                try {
                    val i = api.myAccountantInfo()
                    if (i == null || !i.optBoolean("active", true)) { onLogout(); return@LaunchedEffect }
                } catch (e: Exception) { }
            }
            // The subscription is re-read every few minutes: an expiry, a stop by the service owner or a renewal takes effect without restarting the app.
            if (tk % 5 == 0) {
                try { api.myLicense()?.let { api.cacheLicense(it); Frozen.on = !it.isValid() } }
                catch (e: Exception) { api.cachedLicenseChecked()?.let { if (!it.isValid()) Frozen.on = true } }
            } else api.noteTime()
            kotlinx.coroutines.delay(60_000)
        }
    }

    val types by dao.types().collectAsState(initial = emptyList())
    val allSubs by dao.subscribers().collectAsState(initial = emptyList())
    val boardScoped = Me.accountant && Me.boardIds.isNotEmpty()
    val subs = remember(allSubs, boardScoped) { if (boardScoped) allSubs.filter { it.boardId in Me.boardIds } else allSubs }
    val allPays by dao.payments().collectAsState(initial = emptyList())
    val res by dao.resources().collectAsState(initial = emptyList())
    val wallet by dao.wallet().collectAsState(initial = emptyList())
    val prices by dao.ampPrices().collectAsState(initial = emptyList())
    val allManual by dao.manualDebts().collectAsState(initial = emptyList())
    // A board-restricted accountant sees the payments and debts of the allowed subscribers only (the server enforces the same rule).
    val scopeIds = remember(subs, boardScoped) { if (boardScoped) subs.mapTo(HashSet()) { it.id } else null }
    val pays = remember(allPays, scopeIds) { if (scopeIds != null) allPays.filter { it.subscriberId in scopeIds } else allPays }
    val manual = remember(allManual, scopeIds) { if (scopeIds != null) allManual.filter { it.subscriberId in scopeIds } else allManual }
    val boards by dao.boards().collectAsState(initial = emptyList())
    val fuses by dao.fuses().collectAsState(initial = emptyList())
    val removedAmps by dao.deletedAmps().collectAsState(initial = emptyList())
    var month by remember { mutableStateOf(currentMonth()) }
    var tab by remember { mutableStateOf(0) }
    // The book (every total of every subscriber) is built in the background, never on the screen's thread, so scrolling and taps stay smooth
    // even while a sync is writing thousands of rows. The screens keep showing the previous book until the new one is ready.
    val creditNetOn = LocalPrefs.creditNet(ctx)
    val emptyBook = remember { Book(emptyList(), emptyList(), emptyList(), currentMonth()) }
    val bookState = produceState(emptyBook, types, subs, pays, res, wallet, prices, manual, boards, fuses, removedAmps, month, creditNetOn) {
        kotlinx.coroutines.delay(80) // a burst of changes (one sync batch after another) builds it once
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Book(types, subs, pays, month, res, wallet, prices, manual, boards, fuses, removedAmps, creditNetOn).also { nb -> nb.warm() } }
    }
    val book = bookState.value

    val ops by dao.ops().collectAsState(initial = emptyList())
    val alerts = remember(ops) { if (limited) emptyList() else opsAlerts(ctx, ops) }
    val sync = remember(db) { SyncEngine(api, dao, ctx, limited, db) }
    val dirty by dao.dirtyCount().collectAsState(initial = 0)

    // First sync, then the default subscription types (only if the account truly has none),
    // then a periodic sync while the app is open.
    LaunchedEffect(sync) {
        // Find out first whether this login works for an owner as an accountant.
        try {
            val info = api.myAccountantInfo()
            try {
                if (info != null) { val n = info.optString("name"); if (n.isNotBlank()) Me.names = Me.names + (Me.id to n) }
                else { val arr = api.accountantLinks(); Me.names = Me.names + (0 until arr.length()).associate { arr.getJSONObject(it).getString("accountant_id") to arr.getJSONObject(it).optString("name") } }
            } catch (e: Exception) { }
            val o = if (info != null && info.optBoolean("active", true)) info.getString("owner_id") else null
            if (o != accOwner) {
                rolePrefs.edit().apply { if (o == null) remove("acc_" + api.userId) else putString("acc_" + api.userId, o) }.apply()
                accOwner = o
                return@LaunchedEffect
            }
        } catch (e: Exception) { }
        sync.run()
        if (!limited && sync.state.value.lastOk > 0 && dao.typeCount() == 0) {
            val now = System.currentTimeMillis()
            listOf("عادي", "ذهبي", "تجاري").forEach { dao.put(SubTypeE(newId(), it, 0, now, null, true)) }
        }
        while (true) { kotlinx.coroutines.delay(300_000); if (LocalPrefs.autoSync(ctx)) sync.run() }
    }
    // An accountant whose permissions could not be read starts with none (never with a previous person's), and the read is retried.
    LaunchedEffect(api.userId, accOwner) {
        while (accOwner != null && Me.perms.isEmpty()) {
            kotlinx.coroutines.delay(15_000)
            try { api.myAccountantInfo() } catch (e: Exception) { }
        }
    }
    // Any local change is sent shortly after it is saved.
    LaunchedEffect(dirty) { if (dirty > 0 && LocalPrefs.autoSync(ctx)) { kotlinx.coroutines.delay(800); sync.run() } }
    // Coming back online triggers a sync.
    DisposableEffect(sync) {
        val cm = ctx.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val cb = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) { if (LocalPrefs.autoSync(ctx)) scope.launch { sync.run() } }
        }
        try { cm.registerDefaultNetworkCallback(cb) } catch (e: Exception) { }
        onDispose { try { cm.unregisterNetworkCallback(cb) } catch (e: Exception) { } }
    }

    val all = listOf(1 to ("👥" to "قائمة المشتركين"), 0 to ("📊" to "الإحصائيات"),
        3 to ("🛠" to "الموارد"), 4 to ("⚙️" to "الإعدادات"))
    val shown = if (limited) all.filter { (it.first != 3 || Me.can("resources")) && (it.first != 0 || Me.can("stats")) } else all
    val items = shown.map { it.second }
    val curTab = shown.getOrNull(tab)?.first ?: 0
    if (!limited) IncomingImport(dao)
    Scaffold(
        topBar = { LicenseBanner(s.license, s.settings) },
        bottomBar = {
          Column {
            NavigationBar {
                items.forEachIndexed { i, (icon, label) ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i },
                        icon = { Text(icon, fontSize = 20.sp) }, label = { Text(label, fontSize = 11.sp) })
                }
            }
          }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            // انتقال ناعم بين الواجهات: تلاشي مع انزلاق خفيف باتجاه التبويب الجديد، يغطي زمن تجهيز الواجهة
            AnimatedContent(
                targetState = curTab,
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (fadeIn(tween(240, delayMillis = 70)) + slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { dir * it / 10 } +
                        scaleIn(tween(300, easing = FastOutSlowInEasing), initialScale = 0.97f)) togetherWith
                        (fadeOut(tween(110)) + slideOutHorizontally(tween(200)) { -dir * it / 14 })
                },
                label = "tabs"
            ) { t ->
                when (t) {
                    0 -> StatsTab(s, book, month, { month = it }, limited, alerts,
                        dues = { DuesTab(book, month, { month = it }, dao, scope, canDelete = !limited && !Frozen.on) },
                        wallet = { if (Me.can("wallet")) WalletPage(book, dao, scope) })
                    1 -> SubscribersTab(book, dao, scope, readOnly = limited || Frozen.on, canAdd = !Frozen.on && (!limited || Me.can("boardsmgr")))
                    3 -> FinanceTab(book, month, { month = it }, dao, scope)
                    else -> SettingsTab(api, s, mode, onMode, onRefresh, onLogout, limited, book, dao, scope, sync)
                }
            }
        }
    }
}

// ---------- shared small pieces ----------

@Composable
fun MonthBar(month: String, onChange: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        TextButton({ onChange(shiftMonth(month, 1)) }) { Text("‹", fontSize = 26.sp) }
        Text(monthLabel(month), fontWeight = FontWeight.Bold, fontSize = 17.sp)
        TextButton({ onChange(shiftMonth(month, -1)) }) { Text("›", fontSize = 26.sp) }
    }
}

@Composable
fun StatCard(label: String, value: String, modifier: Modifier = Modifier, accent: Boolean = false) {
    Card(modifier, shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(16.dp)) {
            Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Text(value, fontSize = 19.sp, fontWeight = FontWeight.Bold,
                color = if (accent) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
fun Screen2(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.secondary)
        Spacer(Modifier.height(10.dp))
        content()
    }
}

// ---------- subscribers ----------

@Composable
fun SubscribersTab(b: Book, dao: AppDao, scope: kotlinx.coroutines.CoroutineScope, readOnly: Boolean = false, canAdd: Boolean = !readOnly) {
    val ctxA = androidx.compose.ui.platform.LocalContext.current
    var q by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<SubscriberE?>(null) }
    var adding by remember { mutableStateOf(false) }
    var openId by remember { mutableStateOf<String?>(null) }
    if (openId != null && b.subs.any { it.id == openId }) {
        SubscriberPage(b, openId!!, dao, scope, readOnly) { openId = null }
        return
    }
    if (adding) { SubscriberFormPage(null, b, dao, scope, { adding = false }); return }
    val view = remember { SubView() }
    var viewSheet by remember { mutableStateOf(false) }
    var notes by remember { mutableStateOf<List<Note>>(emptyList()) }
    var notesOpen by remember { mutableStateOf(false) }
    val installedAt = remember { installTime(ctxA) }
    LaunchedEffect(Unit) { try { notes = Me.api?.notes()?.filter { it.at >= installedAt } ?: emptyList() } catch (e: Exception) { } }
    val unreadCount = notes.count { !it.read }
    val stateOf = b.payStates
    val debtOf = b.debtTotals
    val boardName = remember(b) { b.boards.associate { it.id to it.name } }
    val vBoards = view.boards; val vStates = view.states; val vSort = view.sort; val vDesc = view.desc
    val list = remember(b, q, vBoards, vStates, vSort, vDesc) { b.subs.filter { q.isBlank() || it.name.contains(q, true) || it.phone.contains(q) || it.serial.toString() == q.trim() }
        .filter { vBoards.isEmpty() || it.boardId in vBoards }
        .filter { vStates.isEmpty() || stateOf[it.id] in vStates }
        .let { l ->
            val c: Comparator<SubscriberE> = when (vSort) {
                SubSort.SERIAL -> compareBy { it.serial }
                SubSort.NAME -> compareBy { it.name }
                SubSort.AMPS -> compareBy { it.amps }
                SubSort.DEBT -> compareBy { debtOf[it.id] ?: 0L }
                SubSort.BOARD -> compareBy<SubscriberE> { boardName[it.boardId] ?: "" }.thenBy { it.serial }
            }
            l.sortedWith(if (vDesc) c.reversed() else c)
        }
        .let { l ->
            // while searching, the closest match comes first (exact name/number, then a name that contains it, then a phone number); the chosen order is kept inside each group
            val qt = q.trim()
            if (qt.isEmpty()) l else l.sortedBy { s ->
                when {
                    s.name.equals(qt, true) || s.serial.toString() == qt || s.name.split(' ').any { it.equals(qt, true) } -> 0
                    s.name.contains(qt, true) -> 1
                    else -> 2
                }
            }
        } }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CompanyLogo()
            Spacer(Modifier.weight(1f))
            BadgedBox(badge = { if (unreadCount > 0) Badge { Text(unreadCount.toString()) } }) {
                IconButton({ notesOpen = true }) { Text("🔔", fontSize = 24.sp) }
            }
        }
        Spacer(Modifier.height(4.dp))
        if (b.boards.isNotEmpty()) {
            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("🗂", fontSize = 20.sp, modifier = Modifier.padding(horizontal = 6.dp))
                    val all = view.boards.isEmpty()
                    @Composable fun Tab(label: String, on: Boolean, click: () -> Unit) {
                        Column(Modifier.clickable { click() }.padding(horizontal = 14.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(label, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                            Box(Modifier.padding(top = 4.dp).height(3.dp).width(if (on) 36.dp else 0.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)))
                        }
                    }
                    Tab("الكل", all) { view.boards = emptySet() }
                    b.boards.forEach { bd -> Tab(bd.name, view.boards == setOf(bd.id)) { view.boards = setOf(bd.id) } }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(q, { q = it }, Modifier.weight(1f), singleLine = true, shape = RoundedCornerShape(20.dp),
                placeholder = { Text("ابحث عن مشترك...") }, leadingIcon = { Text("🔍") })
            Spacer(Modifier.width(8.dp))
            if (view.active) FilledTonalIconButton({ viewSheet = true }) { Text("⇅", fontSize = 20.sp) }
            else OutlinedIconButton({ viewSheet = true }) { Text("⇅", fontSize = 20.sp) }
        }
        Spacer(Modifier.height(8.dp))
        PayLegend()
        Spacer(Modifier.height(8.dp))
        val line = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
        Column(Modifier.weight(1f).fillMaxWidth().border(1.dp, line)) {
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(vertical = 12.dp)) {
                Text("ر.ج", Modifier.weight(0.13f), textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontWeight = FontWeight.Bold)
                Text("اسم المشترك", Modifier.weight(0.47f), textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontWeight = FontWeight.Bold)
                Text("أمبير", Modifier.weight(0.18f), textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontWeight = FontWeight.Bold)
                Text("رابط", Modifier.weight(0.22f), textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontWeight = FontWeight.Bold)
            }
            if (list.isEmpty()) Text("لا يوجد مشتركون بعد", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(Modifier.fillMaxSize()) {
                items(list, key = { it.id }) { s ->
                    Row(Modifier.fillMaxWidth().height(60.dp).border(0.5.dp, line).clickable { openId = s.id },
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(0.13f).fillMaxHeight().background((stateOf[s.id] ?: PayState.PAID).color), contentAlignment = Alignment.Center) {
                            Text(s.serial.toString(), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, )
                        }
                        Column(Modifier.weight(0.47f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(s.name, textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                color = if (isOff(s.note)) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified)
                            if (isOff(s.note)) Text("غير مفعل", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(s.amps.toString(), Modifier.weight(0.18f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        if (s.token.isNotEmpty()) Text("مشاركة", Modifier.weight(0.22f).fillMaxHeight().clickable {
                            shareText(ctxA, "رابط كشف حسابك ودفعاتك: " + statementLink(s.token))
                        }.wrapContentHeight(Alignment.CenterVertically), textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = MaterialTheme.colorScheme.primary,
                            fontSize = 13.sp, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline)
                        else Text("—", Modifier.weight(0.22f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        }
        if (canAdd) {
            Spacer(Modifier.height(10.dp))
            Button({ adding = true }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(28.dp)) { Text("إضافة مشترك", fontSize = 17.sp) }
        }
    }

    if (viewSheet) SubViewSheet(view, b) { viewSheet = false }
    if (notesOpen) Me.api?.let { a -> NotesDialog(a, notes, scope, onUpdate = { notes = it }) { notesOpen = false } }
    editing?.let { cur ->
        SubscriberDialog(cur, b.types, onClose = { editing = null },
            onDelete = { guard(ctxA, "حذف مشترك") { scope.launch { dao.deleteSubscriber(cur.id, System.currentTimeMillis()) }; ActLog.add(ctxA, "حذف مشترك: ${cur.name}") }; editing = null }
        ) { name, phone, amps, typeId, note ->
            scope.launch { dao.put(cur.copy(name = name, phone = phone, amps = amps, typeId = typeId, note = note,
                updatedAt = System.currentTimeMillis(), dirty = true, attempts = 0)) }
            editing = null
        }
    }
}

@Composable
fun SubscriberDialog(
    cur: SubscriberE?, types: List<SubTypeE>, onClose: () -> Unit, onDelete: () -> Unit,
    onSave: (String, String, Int, String, String) -> Unit
) {
    var name by remember { mutableStateOf(cur?.name ?: "") }
    var phone by remember { mutableStateOf(cur?.phone ?: "") }
    var amps by remember { mutableStateOf(cur?.amps?.toString() ?: "") }
    var typeId by remember { mutableStateOf(cur?.typeId ?: types.firstOrNull()?.id ?: "") }
    var note by remember { mutableStateOf(cur?.note ?: "") }
    var err by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    // An accountant without the 'phones' permission neither sees nor changes the number; the saved number is kept as it is.
    val phoneVisible = cur == null || Me.can("phones")

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (cur == null) "مشترك جديد" else "تعديل المشترك") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("الاسم") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (phoneVisible) OutlinedTextField(phone, { phone = it.filter { c -> c.isDigit() || c == '+' } }, label = { Text("الهاتف") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                OutlinedTextField(amps, { amps = it.filter { c -> c.isDigit() }.take(4) }, label = { Text("عدد الأمبيرات") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Text("نوع الاشتراك", fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    types.forEach { t ->
                        if (t.id == typeId) Button({ typeId = t.id }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(t.name, fontSize = 13.sp) }
                        else OutlinedButton({ typeId = t.id }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(t.name, fontSize = 13.sp) }
                    }
                }
                OutlinedTextField(note, { note = it }, label = { Text("ملاحظة (اختياري)") }, modifier = Modifier.fillMaxWidth())
                if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                if (cur != null && Me.can("manager")) TextButton({ confirmDelete = true }) { Text("حذف المشترك", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton({
                val a = amps.toIntOrNull()
                when {
                    name.isBlank() -> err = "اكتب اسم المشترك"
                    a == null || a <= 0 -> err = "اكتب عدد الأمبيرات"
                    typeId.isEmpty() -> err = "اختر نوع الاشتراك"
                    else -> onSave(name.trim(), if (phoneVisible) phone.trim() else (cur?.phone ?: ""), a, typeId, note.trim())
                }
            }) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClose) { Text("إلغاء") } }
    )
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("حذف المشترك") },
        text = { Text("هل تريد حذف ${cur?.name}؟") },
        confirmButton = { TextButton({ confirmDelete = false; onDelete() }) { Text("حذف") } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("إلغاء") } }
    )
}


// ---------- dues and payments ----------

@Composable
fun DuesTab(b: Book, month: String, onMonth: (String) -> Unit, dao: AppDao, scope: kotlinx.coroutines.CoroutineScope, canDelete: Boolean = true) {
    var adjusting by remember { mutableStateOf<PaymentE?>(null) }
    val ctx = LocalContext.current
    var paying by remember { mutableStateOf<SubscriberE?>(null) }
    val unpaid = b.unpaidList
    val monthPays = b.monthPays
    val byId = b.subs.associateBy { it.id }

    Screen2("المستحقات") {
        MonthBar(month, onMonth)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text("غير المسددين (${unpaid.size}) • ${money(b.totalLeft)}", fontWeight = FontWeight.Bold) }
            if (unpaid.isEmpty()) item { Text("لا توجد مبالغ متبقية لهذا الشهر", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(unpaid, key = { "u" + it.id }) { s ->
                Card(Modifier.fillMaxWidth().clickable(enabled = Me.can("pay")) { paying = s }, shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${s.serial}. ${s.name}", fontWeight = FontWeight.Bold)
                            Text("المتبقي ${money(b.left(s))}", fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                        }
                        if (s.phone.isNotBlank() && LocalPrefs.waOn(ctx) && Me.can("wa") && Me.can("phones")) TextButton({
                            openLink(ctx, waLink(s.phone, reminderText(ctx, s.name, money(b.left(s)), monthLabel(month))))
                        }) { Text("تذكير") }
                        if (Me.can("pay")) Button({ paying = s }, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("دفعة") }
                    }
                }
            }
            item { Spacer(Modifier.height(6.dp)); Text("دفعات الشهر (${monthPays.size}) • ${money(b.totalPaid)}", fontWeight = FontWeight.Bold) }
            items(monthPays, key = { "p" + it.id }) { p ->
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(byId[p.subscriberId]?.name ?: "مشترك محذوف", fontWeight = FontWeight.Bold)
                            Text(money(p.amount) + if (p.note.isNotBlank()) " • ${p.note}" else "", fontSize = 13.sp)
                        }
                        TextButton({ scope.launch {
                            val r = printText(ctx, receiptText(ctx, "مولدة+", byId[p.subscriberId]?.name ?: "", money(p.amount), monthLabel(month),
                                serial = byId[p.subscriberId]?.serial ?: 0, amps = byId[p.subscriberId]?.amps ?: 0,
                                ampPrice = byId[p.subscriberId]?.let { b.priceAt(it.typeId, month) } ?: 0L,
                                debt = byId[p.subscriberId]?.let { b.debtTotal(it) } ?: -1L, sub = byId[p.subscriberId], book = b, at = p.createdAt), qr = byId[p.subscriberId]?.token?.takeIf { it.isNotEmpty() }?.let { statementLink(it) })
                            android.widget.Toast.makeText(ctx, r, android.widget.Toast.LENGTH_SHORT).show() } }) { Text("طباعة") }
                        if (OldPay.locked(ctx, p)) {
                            val sub = byId[p.subscriberId]
                            if (!Me.accountant && sub != null) TextButton({ adjusting = p }) { Text("تعديل") }
                            else Text("مقفلة", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(end = 10.dp))
                        } else if (canDelete) TextButton({ guard(ctx, "حذف دفعة") { scope.launch { dao.deletePayment(p.id, System.currentTimeMillis()) }; ActLog.add(ctx, "حذف دفعة ${money(p.amount)}") } }) {
                            Text("حذف", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }

    adjusting?.let { p -> byId[p.subscriberId]?.let { sub -> AdjustPayDialog(p, sub, dao, scope) { adjusting = null } } }
    paying?.let { s ->
        PaymentDialog(s, b.left(s), onClose = { paying = null }, typeName = b.typeName(s), month = month, ampPrice = b.priceAt(s.typeId, month)) { amount, note, kind, print ->
            scope.launch { recordPayment(ctx, dao, b, s, month, b.left(s), amount, note, kind, print) }
            paying = null
        }
    }
}

// ---------- finance: expenses and wallet ----------

private val Kinds = listOf("fuel" to "كاز", "maintenance" to "صيانة", "expense" to "مصروفات", "salary" to "رواتب", "other" to "أخرى")
private fun kindLabel(k: String) = Kinds.firstOrNull { it.first == k }?.second ?: k

@Composable
fun FinanceTab(b: Book, month: String, onMonth: (String) -> Unit, dao: AppDao, scope: kotlinx.coroutines.CoroutineScope) {
    var sel by remember { mutableStateOf<String?>(null) }
    if (sel != null) {
        androidx.activity.compose.BackHandler { sel = null }
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
            TextButton({ sel = null }) { Text("→ رجوع إلى الموارد") }
            if (sel == "ops") {
                Text("التشغيل", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.secondary)
                Spacer(Modifier.height(8.dp))
                OpsSection(dao, scope)
            } else {
                Text(kindLabel(sel!!), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.secondary)
                Spacer(Modifier.height(4.dp))
                ResourcesSection(b, month, onMonth, dao, scope, only = sel)
            }
        }
        return
    }
    val icons = mapOf("fuel" to "⛽", "maintenance" to "🔧", "expense" to "＄", "salary" to "👤", "other" to "⋮")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("الموارد", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        MonthBar(month, onMonth)
        @Composable
        fun ResCard(icon: String, title: String, sub: String, value: String, key: String) {
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.size(52.dp)) {
                            Box(contentAlignment = Alignment.Center) { Text(icon, fontSize = 24.sp) }
                        }
                        Spacer(Modifier.width(14.dp))
                        Text(title, Modifier.weight(1f), fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Button({ sel = key }, shape = RoundedCornerShape(18.dp), contentPadding = PaddingValues(horizontal = 22.dp, vertical = 14.dp)) {
                            Text("التفاصيل", fontSize = 15.sp)
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 14.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(sub, Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        if (value.isNotEmpty()) Text(value, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
        Kinds.forEach { (k, l) ->
            ResCard(icons[k] ?: "•", l, "هذا الشهر", money(b.res.filter { it.month == month && it.kind == k }.sumOf { it.amount }), k)
        }
        Spacer(Modifier.height(4.dp))
        ResCard("⚙️", "التشغيل", "خزان الوقود وساعات التشغيل والصيانة الدورية", "", "ops")
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
fun ResourcesSection(b: Book, month: String, onMonth: (String) -> Unit, dao: AppDao, scope: kotlinx.coroutines.CoroutineScope, only: String? = null) {
    val ctxR = androidx.compose.ui.platform.LocalContext.current
    var adding by remember { mutableStateOf(false) }
    val list = b.res.filter { it.month == month && (only == null || it.kind == only) }
    MonthBar(month, onMonth)
    Text("إجمالي ${if (only == null) "المصروفات" else kindLabel(only)}: ${money(list.sumOf { it.amount })}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.secondary)
    val byKind = Kinds.map { (k, l) -> l to list.filter { it.kind == k }.sumOf { it.amount } }.filter { it.second > 0 }
    if (only == null && byKind.isNotEmpty()) Text(byKind.joinToString(" • ") { "${it.first}: ${money(it.second)}" }, fontSize = 12.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(6.dp))
    Button({ adding = true }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) { Text("+ إضافة") }
    Spacer(Modifier.height(8.dp))
    if (list.isEmpty()) Text("لا توجد مصروفات في هذا الشهر", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(list, key = { it.id }) { r ->
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${kindLabel(r.kind)} • ${money(r.amount)}", fontWeight = FontWeight.Bold)
                        if (r.note.isNotBlank()) Text(r.note, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton({ guard(ctxR, "حذف مصروف") { scope.launch { dao.deleteResource(r.id, System.currentTimeMillis()) }; ActLog.add(ctxR, "حذف مصروف ${money(r.amount)}") } }) {
                        Text("حذف", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
    if (adding) AmountDialog("إضافة جديدة", kinds = if (only == null) Kinds else Kinds.filter { it.first == only }, onClose = { adding = false }) { kind, amount, note ->
        scope.launch {
            val now = System.currentTimeMillis()
            dao.put(ResourceE(newId(), kind, amount, month, note, now, now, null, true)); ActLog.add(ctxR, "إضافة مصروف ${money(amount)}")
        }
        adding = false
    }
}

/** Amount form used for expenses (with a kind picker) and wallet moves (without). */
@Composable
fun AmountDialog(
    title: String, kinds: List<Pair<String, String>>?, onClose: () -> Unit,
    maxAmount: Long? = null, onSave: (String, Long, String) -> Unit
) {
    var kind by remember { mutableStateOf(kinds?.firstOrNull()?.first ?: "") }
    var amount by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (kinds != null) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    kinds.forEach { (k, l) ->
                        if (k == kind) Button({ kind = k }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(l, fontSize = 13.sp) }
                        else OutlinedButton({ kind = k }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(l, fontSize = 13.sp) }
                    }
                }
                OutlinedTextField(amount, { amount = it.filter { c -> c.isDigit() }.take(10) }, label = { Text("المبلغ") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(note, { note = it }, label = { Text("ملاحظة (اختياري)") }, modifier = Modifier.fillMaxWidth())
                if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            }
        },
        confirmButton = {
            TextButton({
                val a = amount.toLongOrNull()
                when {
                    a == null || a <= 0 -> err = "اكتب مبلغاً صحيحاً"
                    maxAmount != null && a > maxAmount -> err = "الرصيد غير كافٍ"
                    else -> onSave(kind, a, note.trim())
                }
            }) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClose) { Text("إلغاء") } }
    )
}

// ---------- recycle bin ----------

@Composable
fun RecycleButton(b: Book, dao: AppDao, scope: kotlinx.coroutines.CoroutineScope) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton({ open = true }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) { Text("سلة المحذوفات") }
    if (open) RecycleDialog(b, dao, scope) { open = false }
}

private class BinRow(val table: String, val id: String, val title: String, val sub: String, val restore: suspend () -> Unit)

@Composable
fun RecycleDialog(b: Book, dao: AppDao, scope: kotlinx.coroutines.CoroutineScope, api: Api? = null, sync: SyncEngine? = null, onClose: () -> Unit) {
    val ctxBin = androidx.compose.ui.platform.LocalContext.current
    val subs by dao.deletedSubscribers().collectAsState(initial = emptyList())
    val pays by dao.deletedPayments().collectAsState(initial = emptyList())
    val res by dao.deletedResources().collectAsState(initial = emptyList())
    val wal by dao.deletedWallet().collectAsState(initial = emptyList())
    val boards by dao.deletedBoards().collectAsState(initial = emptyList())
    val fuses by dao.deletedFuses().collectAsState(initial = emptyList())
    val debts by dao.deletedDebts().collectAsState(initial = emptyList())
    val types by dao.deletedTypes().collectAsState(initial = emptyList())
    val amps by dao.deletedAmps().collectAsState(initial = emptyList())
    val names = b.subs.associate { it.id to it.name } + subs.associate { it.id to it.name }
    val rows = buildList<BinRow> {
        subs.forEach { x -> add(BinRow("subscribers", x.id, "مشترك: ${x.name}", "") { dao.restoreSubscriber(x.id, System.currentTimeMillis()) }) }
        pays.forEach { x -> add(BinRow("payments", x.id, "دفعة ${money(x.amount)}", names[x.subscriberId] ?: "") { dao.restorePayment(x.id, System.currentTimeMillis()) }) }
        res.forEach { x -> add(BinRow("resources", x.id, "مصروف ${kindLabel(x.kind)} ${money(x.amount)}", x.note) { dao.restoreResource(x.id, System.currentTimeMillis()) }) }
        wal.forEach { x -> add(BinRow("wallet_entries", x.id, (if (x.kind == "deposit") "إيداع " else "سحب ") + money(x.amount), x.note) { dao.restoreWallet(x.id, System.currentTimeMillis()) }) }
        boards.forEach { x -> add(BinRow("boards", x.id, "بورد: ${x.name}", "يُسترجع مع فيزاته، وتُعاد نسبة المشتركين إليه يدوياً") { val t = System.currentTimeMillis(); dao.restoreBoard(x.id, t); x.deletedAt?.let { da -> dao.restoreFusesOf(x.id, da, t) } }) }
        fuses.forEach { x -> add(BinRow("fuses", x.id, "فيز: ${x.name}", "") { dao.restoreFuse(x.id, System.currentTimeMillis()) }) }
        debts.forEach { x -> add(BinRow("manual_debts", x.id, "دين ${money(x.amount)}", (names[x.subscriberId] ?: "") + (if (x.note.isNotBlank()) " • ${x.note}" else "")) { dao.restoreDebt(x.id, System.currentTimeMillis()) }) }
        types.forEach { x -> add(BinRow("sub_types", x.id, "اشتراك: ${x.name}", "") { dao.restoreType(x.id, System.currentTimeMillis()) }) }
        amps.forEach { x -> add(BinRow("amp_prices", x.id, "تسعيرة ${money(x.price)}", x.month) { dao.restoreAmp(x.id, System.currentTimeMillis()) }) }
    }
    val owner = !Me.accountant && api != null && sync != null   // only the owner (manager) may erase for good
    var sel by remember { mutableStateOf(setOf<String>()) }
    var ask by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    fun key(r: BinRow) = r.table + ":" + r.id
    val chosen = rows.filter { key(it) in sel }
    val allOn = rows.isNotEmpty() && chosen.size == rows.size
    AlertDialog(scroll = false,
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("سلة المحذوفات") },
        text = {
            if (ask) Column {
                Text("سيتم حذف ${chosen.size} عنصر نهائياً من هذا الهاتف ومن كل الأجهزة، ولا يمكن استرجاعها أبداً." +
                    (if (chosen.any { it.table == "subscribers" }) " حذف مشترك نهائياً يحذف كل دفعاته وديونه معه." else ""), fontWeight = FontWeight.Bold)
                if (msg.isNotEmpty()) Text(msg, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            }
            else if (rows.isEmpty()) Text("السلة فارغة")
            else Column {
                Text("تُحذف العناصر نهائياً بعد 15 يوماً من حذفها." + if (owner) " ويمكنك حذفها الآن نهائياً بتحديدها." else "", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (owner) Row(Modifier.fillMaxWidth().clickable { sel = if (allOn) emptySet() else rows.map { key(it) }.toSet() }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(allOn, { sel = if (it) rows.map { r -> key(r) }.toSet() else emptySet() }); Text(if (allOn) "إلغاء تحديد الكل" else "تحديد الكل (${rows.size})", fontWeight = FontWeight.Bold)
                }
                LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(rows) { r ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (owner) Checkbox(key(r) in sel, { sel = if (it) sel + key(r) else sel - key(r) })
                            Column(Modifier.weight(1f)) {
                                Text(r.title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                if (r.sub.isNotBlank()) Text(r.sub, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton({ scope.launch { r.restore() } }) { Text("استعادة") }
                        }
                    }
                }
            }
        },
        dismissButton = {
            if (ask) TextButton({ ask = false; msg = "" }, enabled = !busy) { Text("رجوع") }
            else if (owner && chosen.isNotEmpty()) TextButton({ ask = true }) { Text("حذف المحدد نهائياً (${chosen.size})", color = MaterialTheme.colorScheme.error) }
        },
        confirmButton = {
            if (ask) TextButton({
              guard(ctxBin, "حذف نهائي") {
                busy = true; msg = ""
                scope.launch {
                    try {
                        sync!!.stop(); kotlinx.coroutines.delay(400)
                        val by = chosen.groupBy({ it.table }, { it.id })
                        val subIds = by["subscribers"] ?: emptyList()
                        by.forEach { (t, ids) -> api!!.deleteRows(t, "id", ids) }
                        if (subIds.isNotEmpty()) { api!!.deleteRows("payments", "subscriber_id", subIds); api.deleteRows("manual_debts", "subscriber_id", subIds) }
                        by.forEach { (t, ids) -> sync.dropLocal(t, "id", ids) }
                        if (subIds.isNotEmpty()) { sync.dropLocal("payments", "subscriberId", subIds); sync.dropLocal("manual_debts", "subscriberId", subIds) }
                        sel = emptySet(); ask = false
                    } catch (e: Exception) { msg = (e.message ?: "تعذر الحذف النهائي من السيرفر") }
                    busy = false
                    sync!!.run(force = true)
                }
              }
            }, enabled = !busy && !Frozen.on) { Text(if (busy) "جاري الحذف…" else "حذف نهائي (${chosen.size})", color = MaterialTheme.colorScheme.error) }
            else TextButton(onClose) { Text("إغلاق") }
        }
    )
}


/** Time this app was first installed on the phone: only notifications sent after it are shown. */
fun installTime(c: android.content.Context): Long =
    try { c.packageManager.getPackageInfo(c.packageName, 0).firstInstallTime } catch (e: Exception) { 0L }

/** Company mark shown at the top right of the subscribers screen. */
@Composable
fun CompanyLogo(size: Dp = 52.dp) {
    Image(painterResource(R.drawable.company_logo), contentDescription = "شركة الفكر الحديث",
        modifier = Modifier.size(size).clip(RoundedCornerShape(12.dp)))
}


/** شريط التنبيه: قبل 10 أيام من الانتهاء، ثم بعد الانتهاء (تصفح فقط) مع زر واتساب للتجديد. */
@Composable
fun LicenseBanner(l: License, settings: RemoteSettings) {
    val ctx = LocalContext.current
    val left = l.daysLeft()
    val frozen = Frozen.on
    if (!frozen && left > 10) return
    val wa = whatsappUrl(settings)
    val bg = if (frozen) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.tertiaryContainer
    val fg = if (frozen) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onTertiaryContainer
    Row(Modifier.fillMaxWidth().background(bg).statusBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (frozen) "انتهى اشتراكك. التطبيق للتصفح فقط، تواصل معنا للتجديد."
             else "يتبقى $left يوم على انتهاء الاشتراك. تواصل معنا للتسديد.",
            Modifier.weight(1f), color = fg, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        if (wa.isNotEmpty()) Button({ openLink(ctx, wa) }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp), shape = RoundedCornerShape(14.dp)) {
            Text("واتساب", fontSize = 12.sp)
        }
    }
}
