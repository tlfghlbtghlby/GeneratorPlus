package com.mawlida.plus

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.UUID

private fun mmYYYY(m: String) = if (m.length >= 10) m.substring(8, 10).toInt().toString() + "/" + m.substring(5, 7).toInt() + "/" + m.substring(0, 4)
    else m.substring(5, 7).toInt().toString() + "/" + m.substring(0, 4)

@Composable
private fun InfoLine(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(k, Modifier.weight(0.4f), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
        Text(v, Modifier.weight(0.6f), fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

/** Subscriber info: details, debts per month (from the monthly amp price), and payment history. */
@Composable
fun SubscriberPage(b: Book, id: String, dao: AppDao, scope: CoroutineScope, readOnly: Boolean, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val s = b.subs.firstOrNull { it.id == id } ?: run { onBack(); return }
    BackHandler { onBack() }
    var editing by remember { mutableStateOf(false) }
    var payFor by remember { mutableStateOf<DebtRow?>(null) }
    var detail by remember { mutableStateOf<PaymentE?>(null) }
    val debts = b.debts(s)
    val myPays = b.pays.filter { it.subscriberId == s.id }.sortedByDescending { it.createdAt }
    val type = b.types.firstOrNull { it.id == s.typeId }
    val date = java.text.SimpleDateFormat("yyyy/MM/dd", java.util.Locale.US).format(java.util.Date(s.createdAt))

    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        PageTop("معلومات المشترك", onBack, actions = {
            if (!readOnly) TextButton({ editing = true }) { Text("✏️", fontSize = 20.sp) }
            if (s.token.isNotEmpty()) TextButton({ shareText(ctx, "رابط كشف حسابك ودفعاتك: " + STATEMENT_URL + s.token) }) { Text("🔗", fontSize = 20.sp) }
        })
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
            item {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.padding(16.dp)) {
                        InfoLine("اسم المشترك", s.name)
                        InfoLine("رقم الجوزة", s.serial.toString())
                        if (s.phone.isNotBlank()) InfoLine("الهاتف", s.phone)
                        InfoLine("عدد الأمبيرات", s.amps.toString())
                        InfoLine("الاشتراك", type?.name ?: "—")
                        InfoLine("الحالة", "مفعل")
                        InfoLine("تاريخ الاشتراك", date)
                        if (s.note.isNotBlank()) InfoLine("ملاحظة", s.note)
                    }
                }
            }
            if (s.phone.isNotBlank() && LocalPrefs.waOn(ctx)) item {
                Button({ openLink(ctx, waLink(s.phone, reminderText(ctx, s.name, money(b.debtTotal(s)), monthLabel(b.month)))) },
                    Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(26.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF25A244))) { Text("ارسال رسالة على الوتساب", fontSize = 16.sp) }
            }
            item {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("الرصيد", Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(money(b.balanceOf(s)), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, fontSize = 16.sp)
                    }
                }
            }
            item { Text("سجل المستحقات", fontWeight = FontWeight.Bold, fontSize = 18.sp) }
            if (debts.isEmpty()) item {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.padding(20.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("🎉", fontSize = 30.sp)
                        Text("لا توجد ديون! رائع!", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text("لا توجد أي ديون مستحقة لهذا المشترك", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            items(debts, key = { "d" + it.month + it.due }) { d ->
                ActionCard("📅", mmYYYY(d.month), "المتبقي ${money(d.left)}" + if (d.paid > 0) " • مسدد ${money(d.paid)}" else "",
                    button = "تسديد", danger = true) { if (!readOnly) payFor = d }
            }
            item { Spacer(Modifier.height(4.dp)); Text("سجل التسديد", fontWeight = FontWeight.Bold, fontSize = 18.sp) }
            if (myPays.isEmpty()) item { Text("لا توجد دفعات بعد", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(myPays, key = { "p" + it.id }) { p ->
                ActionCard("✓", money(p.amount), mmYYYY(p.month)) { detail = p }
            }
        }
    }

    if (editing) SubscriberDialog(s, b.types, onClose = { editing = false },
        onDelete = {
            guard(ctx, "حذف مشترك") { scope.launch { dao.deleteSubscriber(s.id, System.currentTimeMillis()) }; ActLog.add(ctx, "حذف مشترك: ${s.name}"); onBack() }
            editing = false
        }) { name, phone, amps, typeId, note ->
        scope.launch { dao.put(s.copy(name = name, phone = phone, amps = amps, typeId = typeId, note = note,
            updatedAt = System.currentTimeMillis(), dirty = true, attempts = 0)) }
        editing = false
    }

    payFor?.let { d ->
        PaymentDialog(s, d.left, onClose = { payFor = null }) { amount, note ->
            scope.launch {
                val now = System.currentTimeMillis()
                dao.put(PaymentE(UUID.randomUUID().toString(), s.id, amount, d.month.take(7), note, now, now, null, true))
                ActLog.add(ctx, "دفعة ${money(amount)} من ${s.name} عن تسعيرة ${mmYYYY(d.month)}")
            }
            payFor = null
        }
    }

    detail?.let { p ->
        AlertDialog(onDismissRequest = { detail = null },
            title = { Text("تفاصيل الدفعة") },
            text = {
                Column {
                    InfoLine("المبلغ", money(p.amount)); InfoLine("الشهر", mmYYYY(p.month))
                    InfoLine("التاريخ", java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", java.util.Locale.US).format(java.util.Date(p.createdAt)))
                    if (p.note.isNotBlank()) InfoLine("ملاحظة", p.note)
                }
            },
            confirmButton = {
                TextButton({
                    scope.launch {
                        val r = printText(ctx, receiptText(ctx, "مولدة بلس", s.name, money(p.amount), monthLabel(p.month),
                            serial = s.serial, amps = s.amps, ampPrice = b.priceAt(s.typeId, p.month), debt = b.debtTotal(s)),
                            qr = s.token.takeIf { it.isNotEmpty() }?.let { STATEMENT_URL + it })
                        android.widget.Toast.makeText(ctx, r, android.widget.Toast.LENGTH_SHORT).show()
                    }
                }) { Text("طباعة") }
            },
            dismissButton = {
                Row {
                    if (!readOnly) TextButton({
                        guard(ctx, "حذف دفعة") { scope.launch { dao.deletePayment(p.id, System.currentTimeMillis()) }; ActLog.add(ctx, "حذف دفعة ${money(p.amount)}") }
                        detail = null
                    }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
                    TextButton({ detail = null }) { Text("إغلاق") }
                }
            })
    }
}
