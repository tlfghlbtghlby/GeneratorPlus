package com.mawlida.plus

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.UUID

private val TypeLabels = listOf(
    "deposit" to "إيداع", "withdraw" to "سحب", "payment" to "تسديد", "expense" to "مصروفات", "settle" to "تحاسب"
)

/** The wallet: cash in hand, built from payments, expenses, manual moves and settlements with accountants. */
@Composable
fun ColumnScope.WalletSection(b: Book, dao: AppDao, scope: CoroutineScope) {
    val ctx = LocalContext.current
    val cur by rememberUpdatedState(b)
    val owner = Me.owner
    var names by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var accFilter by remember { mutableStateOf<String?>(null) }
    var typeFilter by remember { mutableStateOf<String?>(null) }
    var dayFilter by remember { mutableStateOf<Long?>(null) }
    var picker by remember { mutableStateOf("") }          // "acc" | "type" | "log"
    var dialog by remember { mutableStateOf<String?>(null) } // deposit | withdraw
    var detail by remember { mutableStateOf<WRow?>(null) }
    // settlement flow
    var sStep by remember { mutableStateOf(0) }
    var sFull by remember { mutableStateOf(true) }
    var sAcc by remember { mutableStateOf<String?>(null) }
    var sAmount by remember { mutableStateOf("") }
    var sErr by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        try {
            val a = Me.api?.accountantLinks()
            if (a != null) names = (0 until a.length()).associate { a.getJSONObject(it).getString("accountant_id") to a.getJSONObject(it).optString("name") }
        } catch (_: Exception) {}
        delay(1500)
        if (!Me.accountant && cur.wallet.none { it.type == "start" }) {
            val now = System.currentTimeMillis()
            dao.put(WalletE(UUID.randomUUID().toString(), "deposit", 0, "بداية ربط المحفظة بالتسديدات والمصروفات", now, now, null, true, type = "start"))
        }
    }
    fun nm(id: String) = if (id.isBlank() || id == owner) "المدير" else names[id] ?: "محاسب"
    fun day(t: Long) = SimpleDateFormat("yyyy/MM/dd", Locale.US).format(t)
    fun dayTime(t: Long) = SimpleDateFormat("yyyy/MM/dd - hh:mm a", Locale("ar")).format(t)

    val all = b.walletRows(owner)
    val filtered = all.filter { r ->
        (accFilter == null || r.acc == accFilter) && (typeFilter == null || r.type == typeFilter || (typeFilter == "settle" && r.type == "settle_in")) &&
            (dayFilter == null || day(r.time) == day(dayFilter!!))
    }
    val anyFilter = accFilter != null || typeFilter != null || dayFilter != null
    val balances: Map<String, Long> = all.groupBy { it.acc }.mapValues { e -> e.value.sumOf { it.signed } }

    StatCard(if (anyFilter) "المجموع الكلي" else "الرصيد الحالي",
        money(if (anyFilter) filtered.sumOf { it.signed } else b.walletBalance), Modifier.fillMaxWidth(), accent = true)
    Spacer(Modifier.height(8.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(accFilter != null, { if (accFilter != null) accFilter = null else picker = "acc" },
            label = { Text("👤 " + (accFilter?.let { nm(it) } ?: "المحاسب")) })
        FilterChip(typeFilter != null, { if (typeFilter != null) typeFilter = null else picker = "type" },
            label = { Text("🔎 " + (TypeLabels.firstOrNull { it.first == typeFilter }?.second ?: "نوع العملية")) })
        FilterChip(dayFilter != null, {
            if (dayFilter != null) dayFilter = null else {
                val c = Calendar.getInstance()
                android.app.DatePickerDialog(ctx, { _, y, m, d -> dayFilter = Calendar.getInstance().apply { set(y, m, d, 12, 0, 0) }.timeInMillis },
                    c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
            }
        }, label = { Text("📅 " + (dayFilter?.let { day(it) } ?: "التاريخ")) })
        AssistChip({ picker = "log" }, label = { Text("🧾 سجل التحاسب") })
    }
    Spacer(Modifier.height(8.dp))
    if (filtered.isEmpty()) Text("لا توجد بيانات لعرضها", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(filtered, key = { it.type + it.id }) { r ->
            Card(Modifier.fillMaxWidth().clickable { detail = r }, shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.title, fontWeight = FontWeight.Bold)
                        Text(day(r.time) + (if (r.desc.isNotBlank()) " • " + r.desc else "") + " • " + nm(r.acc), fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text((if (r.signed >= 0) "+" else "−") + money(Math.abs(r.signed)), fontWeight = FontWeight.Bold,
                        color = if (r.signed >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    if (Me.can("balance")) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ dialog = "withdraw" }, Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("سحب رصيد") }
        OutlinedButton({ dialog = "deposit" }, Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("إضافة رصيد") }
    }
    if (!Me.accountant) Button({ sStep = 1; sFull = true; sAcc = null; sAmount = ""; sErr = "" }, Modifier.fillMaxWidth().padding(top = 6.dp),
        shape = RoundedCornerShape(14.dp)) { Text("تحاسب", fontWeight = FontWeight.Bold) }

    // ----- pickers -----
    if (picker == "acc") {
        val ids = (listOf("") + names.keys + all.map { it.acc }).distinct()
        AlertDialog(scroll = false, onDismissRequest = { picker = "" }, title = { Text("المحاسب") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                ids.forEach { id -> TextButton({ accFilter = id; picker = "" }, Modifier.fillMaxWidth()) {
                    Text(nm(id) + "  •  " + money(balances[id] ?: 0L), Modifier.fillMaxWidth()) } }
            } }, confirmButton = { TextButton({ picker = "" }) { Text("إغلاق") } })
    }
    if (picker == "type") AlertDialog(onDismissRequest = { picker = "" }, title = { Text("نوع العملية") },
        text = { Column { TypeLabels.forEach { (k, l) -> TextButton({ typeFilter = k; picker = "" }, Modifier.fillMaxWidth()) { Text(l, Modifier.fillMaxWidth()) } } } },
        confirmButton = { TextButton({ picker = "" }) { Text("إغلاق") } })
    if (picker == "log") {
        val log = all.filter { it.type == "settle" }
        AlertDialog(scroll = false, onDismissRequest = { picker = "" }, title = { Text("سجل التحاسب") },
            text = {
                if (log.isEmpty()) Text("لا يوجد سجل بعد")
                else LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(log, key = { it.id }) { r ->
                        Card(Modifier.fillMaxWidth().clickable { detail = r; picker = "" }) {
                            Column(Modifier.padding(10.dp)) {
                                Text(money(-r.signed) + "  •  " + r.title, fontWeight = FontWeight.Bold)
                                Text(dayTime(r.time) + " • مع " + nm(r.acc), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }, confirmButton = { TextButton({ picker = "" }) { Text("إغلاق") } })
    }

    // ----- movement details -----
    detail?.let { r ->
        AlertDialog(onDismissRequest = { detail = null }, title = { Text("تفاصيل العملية") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("المبلغ: " + money(Math.abs(r.signed)), fontWeight = FontWeight.Bold)
                Text("نوع العملية: " + r.title)
                if (r.desc.isNotBlank()) Text((if (r.type == "payment") "المشترك: " else "الوصف: ") + r.desc)
                if (r.type == "payment" && r.extra.isNotBlank()) Text("عن شهر: " + monthLabel(r.extra))
                Text("التاريخ: " + dayTime(r.time))
                Text(when (r.type) { "settle" -> "تحاسب مع: " + nm(r.acc); "settle_in" -> "استلمها المدير من: " + nm(r.extra); else -> "المحاسب: " + nm(r.acc) })
            } },
            confirmButton = { TextButton({ detail = null }) { Text("إغلاق") } },
            dismissButton = if (r.deletable && !Me.accountant) ({ TextButton({
                val id = r.id; detail = null
                guard(ctx, "حذف حركة محفظة") { scope.launch { dao.deleteWallet(id, System.currentTimeMillis()) }; ActLog.add(ctx, "حذف حركة محفظة ${money(Math.abs(r.signed))}") }
            }) { Text("حذف", color = MaterialTheme.colorScheme.error) } }) else null)
    }

    // ----- add / withdraw -----
    dialog?.let { kind ->
        AmountDialog(if (kind == "deposit") "إضافة رصيد" else "سحب رصيد", kinds = null, onClose = { dialog = null },
            // an accountant can only take out the cash he holds himself; the manager can take from the whole wallet
            maxAmount = if (kind == "withdraw") (if (Me.accountant) (balances[Me.id] ?: 0L) else b.walletBalance).coerceAtLeast(0L) else null) { _, amount, note ->
            scope.launch {
                val now = System.currentTimeMillis()
                dao.put(WalletE(UUID.randomUUID().toString(), kind, amount, note, now, now, null, true, withAcc = if (Me.accountant) Me.id else "")); ActLog.add(ctx, (if (kind == "deposit") "إيداع " else "سحب ") + money(amount))
            }
            dialog = null
        }
    }

    // ----- settlement ("تحاسب") -----
    if (sStep == 1) AlertDialog(onDismissRequest = { sStep = 0 }, title = { Text("تحاسب") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().clickable { sFull = true }, verticalAlignment = Alignment.CenterVertically) {
                RadioButton(sFull, { sFull = true }); Column { Text("تحاسب كامل", fontWeight = FontWeight.Bold); Text("كل مبلغ المحفظة عند المحاسب", fontSize = 12.sp) } }
            Row(Modifier.fillMaxWidth().clickable { sFull = false }, verticalAlignment = Alignment.CenterVertically) {
                RadioButton(!sFull, { sFull = false }); Column { Text("تحاسب جزئي", fontWeight = FontWeight.Bold); Text("جزء من مبلغ المحفظة", fontSize = 12.sp) } }
        } },
        confirmButton = { TextButton({ sStep = 2 }) { Text("التالي") } },
        dismissButton = { TextButton({ sStep = 0 }) { Text("إلغاء") } })
    if (sStep == 2) {
        val ids = (listOf("") + names.keys + all.map { it.acc }).distinct()
        AlertDialog(scroll = false, onDismissRequest = { sStep = 0 }, title = { Text("تحاسب مع") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                ids.forEach { id ->
                    val bal = balances[id] ?: 0L
                    Row(Modifier.fillMaxWidth().clickable(enabled = bal > 0) { sAcc = id }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(sAcc == id, { sAcc = id }, enabled = bal > 0)
                        Column { Text(nm(id), fontWeight = FontWeight.Bold); Text(money(bal), fontSize = 12.sp) }
                    }
                }
                if (sErr.isNotEmpty()) Text(sErr, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            } },
            confirmButton = { TextButton({
                val a = sAcc
                if (a == null) { sErr = "اختر من تتحاسب معه"; return@TextButton }
                sErr = ""; sAmount = if (sFull) (balances[a] ?: 0L).toString() else ""
                sStep = if (sFull) 4 else 3
            }) { Text("التالي") } },
            dismissButton = { TextButton({ sStep = 1 }) { Text("رجوع") } })
    }
    if (sStep == 3) AlertDialog(onDismissRequest = { sStep = 0 }, title = { Text("تحاسب جزئي") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("المتاح عند ${nm(sAcc ?: "")}: ${money(balances[sAcc ?: ""] ?: 0L)}", fontSize = 13.sp)
            OutlinedTextField(sAmount, { sAmount = it.filter { c -> c.isDigit() } }, singleLine = true, label = { Text("المبلغ") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            if (sErr.isNotEmpty()) Text(sErr, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
        } },
        confirmButton = { TextButton({
            val v = sAmount.toLongOrNull() ?: 0L
            if (v <= 0 || v > (balances[sAcc ?: ""] ?: 0L)) sErr = "المبلغ غير صحيح" else { sErr = ""; sStep = 4 }
        }) { Text("تحاسب") } },
        dismissButton = { TextButton({ sStep = 2 }) { Text("رجوع") } })
    if (sStep == 4) {
        val amt = sAmount.toLongOrNull() ?: 0L
        AlertDialog(onDismissRequest = { sStep = 0 }, title = { Text("تأكيد") },
            text = { Text("هل أنت متأكد من عملية التحاسب؟\nمع: ${nm(sAcc ?: "")}\nالمبلغ: ${money(amt)}") },
            confirmButton = { TextButton({
                val acc = sAcc ?: ""; val full = sFull; sStep = 0
                guard(ctx, "تحاسب") {
                    scope.launch {
                        val now = System.currentTimeMillis()
                        dao.put(WalletE(UUID.randomUUID().toString(), "withdraw", amt, "تحاسب مع " + nm(acc), now, now, null, true,
                            type = if (full) "settle_full" else "settle_part", withAcc = acc))
                    }
                    ActLog.add(ctx, "تحاسب مع ${nm(acc)} ${money(amt)}")
                }
            }) { Text("تحاسب", fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton({ sStep = 0 }) { Text("إلغاء") } })
    }
}
