package com.mawlida.plus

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
    val y = key.substring(0, 4).toInt(); val m = key.substring(5, 7).toInt() - 1 + delta
    val c = Calendar.getInstance().apply { clear(); set(y, 0, 1); add(Calendar.MONTH, m) }
    return monthKeyOf(c.timeInMillis)
}

private val MonthNames = listOf("كانون الثاني", "شباط", "آذار", "نيسان", "أيار", "حزيران",
    "تموز", "آب", "أيلول", "تشرين الأول", "تشرين الثاني", "كانون الأول")

fun monthLabel(key: String): String = MonthNames[key.substring(5, 7).toInt() - 1] + " " + key.substring(0, 4)

private fun newId() = UUID.randomUUID().toString()

fun waLink(phone: String, text: String): String {
    var d = phone.filter { it.isDigit() }
    if (d.startsWith("00")) d = d.drop(2) else if (d.startsWith("0")) d = "964" + d.drop(1)
    return "https://wa.me/$d?text=" + URLEncoder.encode(text, "UTF-8")
}

/** Everything the screens need, worked out once per change. */
data class DebtRow(val month: String, val due: Long, val paid: Long, val left: Long, val manualId: String? = null, val note: String = "")

class Book(
    val types: List<SubTypeE>, val subs: List<SubscriberE>, val pays: List<PaymentE>, val month: String,
    val res: List<ResourceE> = emptyList(), val wallet: List<WalletE> = emptyList(),
    val prices: List<AmpPriceE> = emptyList(), val manual: List<DebtE> = emptyList(),
    val boards: List<BoardE> = emptyList(), val fuses: List<FuseE> = emptyList()
) {
    private val price = types.associate { it.id to it.ampPrice }
    /** Price for a month = sum of all pricings added for that month (e.g. 6000 then another 5000); if none, the type's base price. */
    fun priceAt(typeId: String, m: String): Long =
        prices.filter { it.typeId == typeId && it.month.startsWith(m) }.takeIf { it.isNotEmpty() }?.sumOf { it.price } ?: (price[typeId] ?: 0L)
    /** A subscriber with a fixed monthly amount pays it every month regardless of the pricing. */
    fun fixedStart(s: SubscriberE): String {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = s.createdAt }
        val k = monthKeyOf(s.createdAt)
        return if (c.get(java.util.Calendar.DAY_OF_MONTH) == 1) k else shiftMonth(k, 1)
    }
    fun dueIn(s: SubscriberE, m: String) = if (s.isFree) 0L else if (s.fixedAmount > 0) (if (m >= fixedStart(s)) s.fixedAmount else 0L) else s.amps.toLong() * priceAt(s.typeId, m)
    fun paidIn(s: SubscriberE, m: String) = pays.filter { it.subscriberId == s.id && it.month == m }.sumOf { it.amount }
    /** Every pricing added for the subscriber's type is its own charge (dated), never merged; payments settle the oldest first. */
    private class Ch(val date: String, val amount: Long, val manualId: String? = null, val note: String = "")
    fun charges(s: SubscriberE): List<DebtRow> {
        val start = monthKeyOf(s.createdAt); val end = currentMonth()
        val since = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(s.createdAt))
        fun full(m: String) = if (m.length == 7) "$m-01" else m
        // pricings dated before the subscriber joined are not charged to him automatically; the owner adds a manual debt instead
        val own = prices.filter { it.typeId == s.typeId && it.month.take(7) <= end && (full(it.month) >= since || it.month.take(7) > start) }
        val list = ArrayList<Ch>()
        if (s.isFree) {
            // free subscription: no automatic charges (manual debts still apply)
        } else if (s.fixedAmount > 0) {
            // charged on the 1st of every month, starting from the first month-start on or after the subscription date
            var m = fixedStart(s); var n = 0
            while (m <= end && n < 240) { list.add(Ch("$m-01", s.fixedAmount)); m = shiftMonth(m, 1); n++ }
        } else {
        own.forEach { list.add(Ch(full(it.month), s.amps.toLong() * it.price)) }
        val base = price[s.typeId] ?: 0L
        if (base > 0) {
            var m = start; var n = 0
            while (m <= end && n < 120) {
                if (prices.none { it.typeId == s.typeId && it.month.startsWith(m) }) list.add(Ch("$m-01", s.amps.toLong() * base))
                m = shiftMonth(m, 1); n++
            }
        }
        }
        manual.filter { it.subscriberId == s.id }.forEach { list.add(Ch(it.date, it.amount, it.id, it.note)) }
        var rest = pays.filter { it.subscriberId == s.id }.sumOf { it.amount }
        return list.sortedBy { it.date }.map { c ->
            val p = minOf(rest, c.amount); rest -= p
            DebtRow(c.date, c.amount, p, c.amount - p, c.manualId, c.note)
        }
    }
    fun debts(s: SubscriberE): List<DebtRow> = charges(s).filter { it.left > 0 }
    fun debtTotal(s: SubscriberE) = debts(s).sumOf { it.left }
    /** Money paid beyond everything that was due. */
    fun balanceOf(s: SubscriberE): Long =
        (pays.filter { it.subscriberId == s.id }.sumOf { it.amount } - charges(s).sumOf { it.due }).coerceAtLeast(0)
    val active = subs.filter { monthKeyOf(it.createdAt) <= month }
    fun typeName(s: SubscriberE) = types.firstOrNull { it.id == s.typeId }?.name ?: "—"
    fun due(s: SubscriberE) = dueIn(s, month)
    fun paid(s: SubscriberE) = pays.filter { it.subscriberId == s.id && it.month == month }.sumOf { it.amount }
    fun left(s: SubscriberE) = (due(s) - paid(s)).coerceAtLeast(0)
    val totalDue get() = active.sumOf { due(it) }
    val totalPaid get() = pays.filter { it.month == month }.sumOf { it.amount }
    val totalLeft get() = active.sumOf { left(it) }
    val totalCredit get() = active.sumOf { (paid(it) - due(it)).coerceAtLeast(0) }
    /** Amps that are charged (paid for), amps given as gifts, and the real total delivered. */
    val paidAmps get() = active.sumOf { it.amps }
    val giftAmps get() = active.sumOf { it.giftAmps }
    val totalAmps get() = paidAmps + giftAmps
    val totalExpenses get() = res.filter { it.month == month }.sumOf { it.amount }
    val net get() = totalPaid - totalExpenses
    val walletBalance get() = wallet.sumOf { if (it.kind == "deposit") it.amount else -it.amount }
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
    val dao = db.dao()
    val scope = rememberCoroutineScope()

    val types by dao.types().collectAsState(initial = emptyList())
    val subs by dao.subscribers().collectAsState(initial = emptyList())
    val pays by dao.payments().collectAsState(initial = emptyList())
    val res by dao.resources().collectAsState(initial = emptyList())
    val wallet by dao.wallet().collectAsState(initial = emptyList())
    val prices by dao.ampPrices().collectAsState(initial = emptyList())
    val manual by dao.manualDebts().collectAsState(initial = emptyList())
    val boards by dao.boards().collectAsState(initial = emptyList())
    val fuses by dao.fuses().collectAsState(initial = emptyList())
    var month by remember { mutableStateOf(currentMonth()) }
    var tab by remember { mutableStateOf(0) }
    val book = remember(types, subs, pays, res, wallet, prices, manual, boards, fuses, month) { Book(types, subs, pays, month, res, wallet, prices, manual, boards, fuses) }

    val ops by dao.ops().collectAsState(initial = emptyList())
    val alerts = remember(ops) { if (limited) emptyList() else opsAlerts(ctx, ops) }
    val sync = remember(db) { SyncEngine(api, dao, ctx, limited) }
    val dirty by dao.dirtyCount().collectAsState(initial = 0)

    // First sync, then the default subscription types (only if the account truly has none),
    // then a periodic sync while the app is open.
    LaunchedEffect(sync) {
        // Find out first whether this login works for an owner as an accountant.
        try {
            val info = api.myAccountantInfo()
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
    val shown = if (limited) all.filter { it.first != 3 } else all
    val items = shown.map { it.second }
    val curTab = shown.getOrNull(tab)?.first ?: 0
    Scaffold(
        bottomBar = {
            NavigationBar {
                items.forEachIndexed { i, (icon, label) ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i },
                        icon = { Text(icon, fontSize = 20.sp) }, label = { Text(label, fontSize = 11.sp) })
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (curTab) {
                0 -> StatsTab(s, book, month, { month = it }, limited, alerts,
                    dues = { DuesTab(book, month, { month = it }, dao, scope, canDelete = !limited) },
                    wallet = { WalletPage(book, dao, scope) })
                1 -> SubscribersTab(book, dao, scope, readOnly = limited)
                3 -> FinanceTab(book, month, { month = it }, dao, scope)
                else -> SettingsTab(api, s, mode, onMode, onRefresh, onLogout, limited, book, dao, scope, sync)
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
fun SubscribersTab(b: Book, dao: AppDao, scope: kotlinx.coroutines.CoroutineScope, readOnly: Boolean = false) {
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
    val list = b.subs.filter { q.isBlank() || it.name.contains(q, true) || it.phone.contains(q) || it.serial.toString() == q.trim() }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(20.dp),
            placeholder = { Text("ابحث عن مشترك...") }, leadingIcon = { Text("🔍") })
        Spacer(Modifier.height(12.dp))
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
                    Row(Modifier.fillMaxWidth().border(0.5.dp, line).clickable { openId = s.id }.padding(vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(s.serial.toString(), Modifier.weight(0.13f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        Text(s.name, Modifier.weight(0.47f), textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text(s.amps.toString(), Modifier.weight(0.18f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        if (s.token.isNotEmpty()) Text("مشاركة", Modifier.weight(0.22f).clickable {
                            shareText(ctxA, "رابط كشف حسابك ودفعاتك: " + STATEMENT_URL + s.token)
                        }, textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = MaterialTheme.colorScheme.primary,
                            fontSize = 13.sp, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline)
                        else Text("—", Modifier.weight(0.22f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        }
        if (!readOnly) {
            Spacer(Modifier.height(10.dp))
            Button({ adding = true }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(28.dp)) { Text("إضافة مشترك", fontSize = 17.sp) }
        }
    }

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

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (cur == null) "مشترك جديد" else "تعديل المشترك") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("الاسم") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(phone, { phone = it.filter { c -> c.isDigit() || c == '+' } }, label = { Text("الهاتف") },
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
                if (cur != null) TextButton({ confirmDelete = true }) { Text("حذف المشترك", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton({
                val a = amps.toIntOrNull()
                when {
                    name.isBlank() -> err = "اكتب اسم المشترك"
                    a == null || a <= 0 -> err = "اكتب عدد الأمبيرات"
                    typeId.isEmpty() -> err = "اختر نوع الاشتراك"
                    else -> onSave(name.trim(), phone.trim(), a, typeId, note.trim())
                }
            }) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClose) { Text("إلغاء") } }
    )
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("حذف المشترك") },
        text = { Text("هل تريد حذف ${cur?.name}؟") },
        confirmButton = { TextButton({ confirmDelete = false; onDelete() }) { Text("حذف", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("إلغاء") } }
    )
}


// ---------- dues and payments ----------

@Composable
fun DuesTab(b: Book, month: String, onMonth: (String) -> Unit, dao: AppDao, scope: kotlinx.coroutines.CoroutineScope, canDelete: Boolean = true) {
    val ctx = LocalContext.current
    var paying by remember { mutableStateOf<SubscriberE?>(null) }
    val unpaid = b.active.filter { b.left(it) > 0 }.sortedByDescending { b.left(it) }
    val monthPays = b.pays.filter { it.month == month }
    val byId = b.subs.associateBy { it.id }

    Screen2("المستحقات") {
        MonthBar(month, onMonth)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text("غير المسددين (${unpaid.size}) • ${money(b.totalLeft)}", fontWeight = FontWeight.Bold) }
            if (unpaid.isEmpty()) item { Text("لا توجد مبالغ متبقية لهذا الشهر", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(unpaid, key = { "u" + it.id }) { s ->
                Card(Modifier.fillMaxWidth().clickable { paying = s }, shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${s.serial}. ${s.name}", fontWeight = FontWeight.Bold)
                            Text("المتبقي ${money(b.left(s))}", fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                        }
                        if (s.phone.isNotBlank() && LocalPrefs.waOn(ctx)) TextButton({
                            openLink(ctx, waLink(s.phone, reminderText(ctx, s.name, money(b.left(s)), monthLabel(month))))
                        }) { Text("تذكير") }
                        Button({ paying = s }, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("دفعة") }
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
                            val r = printText(ctx, receiptText(ctx, "مولدة بلس", byId[p.subscriberId]?.name ?: "", money(p.amount), monthLabel(month),
                                serial = byId[p.subscriberId]?.serial ?: 0, amps = byId[p.subscriberId]?.amps ?: 0,
                                ampPrice = byId[p.subscriberId]?.let { b.priceAt(it.typeId, month) } ?: 0L,
                                debt = byId[p.subscriberId]?.let { b.debtTotal(it) } ?: -1L), qr = byId[p.subscriberId]?.token?.takeIf { it.isNotEmpty() }?.let { STATEMENT_URL + it })
                            android.widget.Toast.makeText(ctx, r, android.widget.Toast.LENGTH_SHORT).show() } }) { Text("طباعة") }
                        if (canDelete) TextButton({ guard(ctx, "حذف دفعة") { scope.launch { dao.deletePayment(p.id, System.currentTimeMillis()) }; ActLog.add(ctx, "حذف دفعة ${money(p.amount)}") } }) {
                            Text("حذف", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }

    paying?.let { s ->
        PaymentDialog(s, b.left(s), onClose = { paying = null }) { amount, note ->
            scope.launch {
                val now = System.currentTimeMillis()
                dao.put(PaymentE(newId(), s.id, amount, month, note, now, now, null, true)); ActLog.add(ctx, "دفعة ${money(amount)} من ${s.name}")
                autoPrintReceipt(ctx, b, s, amount, month)
            }
            paying = null
        }
    }
}

@Composable
fun PaymentDialog(s: SubscriberE, left: Long, onClose: () -> Unit, onSave: (Long, String) -> Unit) {
    var amount by remember { mutableStateOf(if (left > 0) left.toString() else "") }
    var note by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("دفعة من ${s.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("المتبقي ${money(left)}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                if (a == null || a <= 0) err = "اكتب مبلغاً صحيحاً" else onSave(a, note.trim())
            }) { Text("تسجيل") }
        },
        dismissButton = { TextButton(onClose) { Text("إلغاء") } }
    )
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

@Composable
fun WalletSection(b: Book, dao: AppDao, scope: kotlinx.coroutines.CoroutineScope) {
    val ctxR = androidx.compose.ui.platform.LocalContext.current
    var dialog by remember { mutableStateOf<String?>(null) }
    StatCard("رصيد المحفظة", money(b.walletBalance), Modifier.fillMaxWidth(), accent = true)
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button({ dialog = "deposit" }, Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("+ إيداع") }
        OutlinedButton({ dialog = "withdraw" }, Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("سحب") }
    }
    if (b.walletBalance > 0) {
        var confirmZero by remember { mutableStateOf(false) }
        Spacer(Modifier.height(8.dp))
        OutlinedButton({ confirmZero = true }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) { Text("تصفير المحفظة") }
        if (confirmZero) AlertDialog(onDismissRequest = { confirmZero = false }, title = { Text("تصفير المحفظة") },
            text = { Text("سيُسحب كامل الرصيد (${money(b.walletBalance)}) وتصير المحفظة صفراً. الحركات السابقة تبقى في السجل.") },
            confirmButton = { TextButton({
                confirmZero = false
                val amt = b.walletBalance
                guard(ctxR, "تصفير المحفظة") {
                    scope.launch {
                        val now = System.currentTimeMillis()
                        dao.put(WalletE(java.util.UUID.randomUUID().toString(), "withdraw", amt,
                            "تصفير المحفظة " + java.text.SimpleDateFormat("yyyy/MM/dd", Locale.US).format(now), now, now, null, true))
                    }
                    ActLog.add(ctxR, "تصفير المحفظة " + money(amt))
                }
            }) { Text("تصفير") } },
            dismissButton = { TextButton({ confirmZero = false }) { Text("إلغاء") } })
    }
    Spacer(Modifier.height(8.dp))
    if (b.wallet.isEmpty()) Text("لا توجد حركات بعد", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(b.wallet, key = { it.id }) { w ->
            val dep = w.kind == "deposit"
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text((if (dep) "إيداع " else "سحب ") + money(w.amount), fontWeight = FontWeight.Bold,
                            color = if (dep) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                        Text(java.text.SimpleDateFormat("yyyy/MM/dd", Locale.US).format(w.createdAt) +
                            if (w.note.isNotBlank()) " • ${w.note.replace(Regex("⟦acc:[^⟧]*⟧"), "").trim()}" else "", fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton({ guard(ctxR, "حذف حركة محفظة") { scope.launch { dao.deleteWallet(w.id, System.currentTimeMillis()) }; ActLog.add(ctxR, "حذف حركة محفظة ${money(w.amount)}") } }) {
                        Text("حذف", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
    dialog?.let { kind ->
        AmountDialog(if (kind == "deposit") "إيداع في المحفظة" else "سحب من المحفظة", kinds = null, onClose = { dialog = null },
            maxAmount = if (kind == "withdraw") b.walletBalance else null) { _, amount, note ->
            scope.launch {
                val now = System.currentTimeMillis()
                dao.put(WalletE(newId(), kind, amount, note, now, now, null, true)); ActLog.add(ctxR, (if (kind == "deposit") "إيداع " else "سحب ") + money(amount))
            }
            dialog = null
        }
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

@Composable
fun RecycleDialog(b: Book, dao: AppDao, scope: kotlinx.coroutines.CoroutineScope, onClose: () -> Unit) {
    val subs by dao.deletedSubscribers().collectAsState(initial = emptyList())
    val pays by dao.deletedPayments().collectAsState(initial = emptyList())
    val res by dao.deletedResources().collectAsState(initial = emptyList())
    val wal by dao.deletedWallet().collectAsState(initial = emptyList())
    val names = b.subs.associate { it.id to it.name } + subs.associate { it.id to it.name }
    val rows = buildList<Triple<String, String, suspend () -> Unit>> {
        subs.forEach { x -> add(Triple("مشترك: ${x.name}", "", { dao.restoreSubscriber(x.id, System.currentTimeMillis()) })) }
        pays.forEach { x -> add(Triple("دفعة ${money(x.amount)}", names[x.subscriberId] ?: "", { dao.restorePayment(x.id, System.currentTimeMillis()) })) }
        res.forEach { x -> add(Triple("مصروف ${kindLabel(x.kind)} ${money(x.amount)}", x.note, { dao.restoreResource(x.id, System.currentTimeMillis()) })) }
        wal.forEach { x -> add(Triple((if (x.kind == "deposit") "إيداع " else "سحب ") + money(x.amount), x.note, { dao.restoreWallet(x.id, System.currentTimeMillis()) })) }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("سلة المحذوفات") },
        text = {
            if (rows.isEmpty()) Text("السلة فارغة")
            else LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(rows) { (title, sub, restore) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            if (sub.isNotBlank()) Text(sub, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton({ scope.launch { restore() } }) { Text("استعادة") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text("إغلاق") } }
    )
}
