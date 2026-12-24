package com.mawlida.plus

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import kotlinx.coroutines.launch
import java.util.UUID

private fun debtLabel(d: DebtRow): String {
    val day = if (d.month.length >= 10) d.month.substring(8, 10).toInt().toString() + "/" + d.month.substring(5, 7).toInt() + "/" + d.month.substring(0, 4) else d.month
    return if (d.manualId != null) "دين $day" + (if (d.note.isNotBlank()) " (${d.note})" else "") else monthLabel(d.month.take(7))
}

/** Short receipt number shared by every payment made in one go (they all carry the same timestamp). */
fun receiptNoOf(createdAt: Long) = (createdAt / 1000 % 1_000_000).toString().padStart(6, '0')

/** One receipt listing every payment that was made together. */
fun multiReceiptText(ctx: android.content.Context, b: Book, s: SubscriberE, group: List<PaymentE>, debtAfter: Long): String {
    val items = group.sortedBy { it.month }.map { monthLabel(it.month.take(7)) to money(it.amount) }
    return receiptText(ctx, "مولدة بلس", s.name, money(group.sumOf { it.amount }), "",
        serial = s.serial, amps = s.amps, ampPrice = 0, debt = debtAfter, items = items, receiptNo = receiptNoOf(group.first().createdAt), sub = s, book = b, at = group.first().createdAt)
}

/**
 * Pays several debts together. Debts are settled oldest first, so choosing a debt selects it with every older one;
 * the amount can be lowered to pay only part of the chosen total.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultiPaySheet(s: SubscriberE, b: Book, debts: List<DebtRow>, dao: AppDao, scope: CoroutineScope, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var upTo by remember { mutableStateOf(debts.size - 1) }
    val chosen = debts.take(upTo + 1)
    val total = chosen.sumOf { it.left }
    var amount by remember(upTo) { mutableStateOf(total.toString()) }
    var note by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf<List<PaymentE>?>(null) }
    var after by remember { mutableStateOf(0L) }
    var waivedTotal by remember { mutableStateOf(0L) }
    var kind by remember { mutableStateOf(PayKind.PARTIAL) }
    val canCustom = !Me.accountant || Me.can("paycustom")

    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 20.dp).padding(bottom = 12.dp)
            .verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val done = saved
            if (done != null) {
                Text("تم التسديد ✓", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                if (done.isNotEmpty()) {
                    Text("وصل رقم ${receiptNoOf(done.first().createdAt)} • ${money(done.sumOf { it.amount })}", fontWeight = FontWeight.Bold)
                    done.sortedBy { it.month }.forEach { Text("• ${monthLabel(it.month.take(7))}: ${money(it.amount)}") }
                }
                if (waivedTotal > 0) Text("المعفى: ${money(waivedTotal)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("المتبقي على المشترك: ${money(after)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (done.isNotEmpty()) Button({
                    scope.launch {
                        val r = printText(ctx, multiReceiptText(ctx, b, s, done, after), qr = s.token.takeIf { it.isNotEmpty() }?.let { STATEMENT_URL + it })
                        android.widget.Toast.makeText(ctx, r, android.widget.Toast.LENGTH_SHORT).show()
                    }
                }, Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(26.dp)) { Text("طباعة الوصل") }
                if (done.isNotEmpty()) Button({
                    val t = multiReceiptText(ctx, b, s, done, after)
                    if (s.phone.isNotBlank()) openLink(ctx, waLink(s.phone, t)) else shareText(ctx, t)
                }, Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(26.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0xFF25D366), contentColor = androidx.compose.ui.graphics.Color.White)) { Text("إرسال الوصل على الوتساب") }
                OutlinedButton(onClose, Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(26.dp)) { Text("إغلاق") }
            } else {
                Text("تسديد متعدد لـ ${s.name}", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("اختر الدين الذي تريد التسديد حتى وصوله، فيُسدَّد الأقدم أولاً ثم الأحدث.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                debts.forEachIndexed { i, d ->
                    Row(Modifier.fillMaxWidth().clickable { upTo = if (i == upTo && i > 0) i - 1 else i }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(i <= upTo, { upTo = if (i == upTo && i > 0) i - 1 else i })
                        Text(debtLabel(d), Modifier.weight(1f))
                        Text(money(d.left), fontWeight = FontWeight.Bold)
                    }
                }
                HorizontalDivider()
                Text("مجموع المحدد: ${money(total)}", fontWeight = FontWeight.Bold)
                if (canCustom) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PayKind.values().forEach { k ->
                            FilterChip(kind == k, { kind = k; err = ""; amount = total.toString() }, { Text(k.label, fontSize = 13.sp) })
                        }
                    }
                    Text(when (kind) {
                        PayKind.PARTIAL -> "يُسجَّل المبلغ المدفوع، والباقي يبقى ديناً على المشترك."
                        PayKind.CUT -> "يُسجَّل المبلغ المدفوع، ويُعفى المشترك من باقي الديون المحددة."
                        PayKind.FREE -> "تُسدَّد الديون المحددة كاملة بلا استلام أي مبلغ."
                    }, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (kind != PayKind.FREE) OutlinedTextField(amount, { amount = it.filter { c -> c.isDigit() }.take(10) }, Modifier.fillMaxWidth(),
                    label = { Text(if (kind == PayKind.CUT) "المبلغ المدفوع" else "المبلغ المسدد (يمكن تقليله لتسديد جزء)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("ملاحظة (اختياري)") })
                if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                Button({
                    val a = if (kind == PayKind.FREE) 0L else amount.toLongOrNull()
                    if (a == null || (kind != PayKind.FREE && a <= 0)) { err = "اكتب مبلغاً صحيحاً"; return@Button }
                    if (a > total) { err = "المبلغ أكبر من مجموع الديون المحددة"; return@Button }
                    val now = System.currentTimeMillis()
                    var rest = a
                    val made = ArrayList<PaymentE>()
                    val waives = ArrayList<PaymentE>()
                    val clearAll = kind != PayKind.PARTIAL
                    val tag = WAIVE_MARK + " " + (if (kind == PayKind.FREE) "تسديد مجاني" else "تسديد مقطوع") + if (note.isNotBlank()) " - ${note.trim()}" else ""
                    for (d in chosen) {
                        val p = minOf(rest, d.left); rest -= p
                        if (p > 0) made.add(PaymentE(UUID.randomUUID().toString(), s.id, p, d.month.take(7), note.trim(), now, now, null, true, createdBy = Me.id))
                        val w = if (clearAll) d.left - p else 0L
                        if (w > 0) waives.add(PaymentE(UUID.randomUUID().toString(), s.id, w, d.month.take(7), tag, now + 1, now + 1, null, true, createdBy = Me.id))
                        if (!clearAll && rest <= 0) break
                    }
                    val waived = waives.sumOf { it.amount }
                    val debtAfter = (b.debtTotal(s) - a - waived).coerceAtLeast(0)
                    scope.launch {
                        made.forEach { dao.put(it) }
                        waives.forEach { dao.put(it) }
                        ActLog.add(ctx, "${kind.label} متعدد ${money(a)} من ${s.name} (${chosen.size} دين" + (if (made.isNotEmpty()) "، وصل ${receiptNoOf(now)}" else "") + (if (waived > 0) "، أُعفي ${money(waived)}" else "") + ")")
                        saved = made; after = debtAfter; waivedTotal = waived
                        if (made.isNotEmpty() && LocalPrefs.autoPrint(ctx) && LocalPrefs.printer(ctx).isNotEmpty()) {
                            val r = printText(ctx, multiReceiptText(ctx, b, s, made, debtAfter), qr = s.token.takeIf { it.isNotEmpty() }?.let { STATEMENT_URL + it })
                            android.widget.Toast.makeText(ctx, r, android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(27.dp)) { Text("تسديد", fontSize = 17.sp) }
            }
        }
    }
}
