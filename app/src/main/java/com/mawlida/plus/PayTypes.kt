package com.mawlida.plus

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import java.util.UUID

/** partial = the rest stays a debt; cut = the rest is written off; free = the whole due is written off, no money taken. */
enum class PayKind(val label: String) { PARTIAL("تسديد جزئي"), CUT("تسديد مقطوع"), FREE("تسديد مجاني") }

@Composable
fun PaymentDialog(s: SubscriberE, left: Long, onClose: () -> Unit, onSave: (Long, String, PayKind, Boolean) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var kind by remember { mutableStateOf(PayKind.PARTIAL) }
    var amount by remember { mutableStateOf(if (left > 0) left.toString() else "") }
    var note by remember { mutableStateOf("") }
    var print by remember { mutableStateOf(LocalPrefs.autoPrint(ctx)) }
    var err by remember { mutableStateOf("") }
    val a = amount.toLongOrNull() ?: 0L
    val after = when (kind) { PayKind.PARTIAL -> (left - a).coerceAtLeast(0); else -> 0L }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("تسديد الاشتراك") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${s.serial}. ${s.name}", fontWeight = FontWeight.Bold)
                Text("المطلوب ${money(left)}", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!Me.accountant) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PayKind.values().forEach { k ->
                        FilterChip(kind == k, { kind = k; err = ""; if (k == PayKind.FREE) amount = "" else if (amount.isBlank() && left > 0) amount = left.toString() },
                            label = { Text(k.label, fontSize = 12.sp) })
                    }
                }
                when (kind) {
                    PayKind.PARTIAL -> Text("يُسجَّل المبلغ المدفوع، والباقي يبقى ديناً على المشترك.", fontSize = 12.sp)
                    PayKind.CUT -> Text("يُسجَّل المبلغ المدفوع، ويُعفى المشترك من الباقي فلا يُحسب ديناً.", fontSize = 12.sp)
                    PayKind.FREE -> Text("يُسدَّد المطلوب كاملاً بلا استلام أي مبلغ.", fontSize = 12.sp)
                }
                if (kind != PayKind.FREE) OutlinedTextField(amount, { amount = it.filter { c -> c.isDigit() }.take(10); err = "" }, label = { Text("المبلغ المدفوع") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                when (kind) {
                    PayKind.PARTIAL -> Text("المتبقي بعد التسديد: ${money(after)}", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    PayKind.CUT -> Text("المعفى من الباقي: ${money((left - a).coerceAtLeast(0))}", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    PayKind.FREE -> Text("المعفى: ${money(left)}", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                OutlinedTextField(note, { note = it }, label = { Text("ملاحظة (اختياري)") }, modifier = Modifier.fillMaxWidth())
                if (kind != PayKind.FREE) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(print, { print = it }); Text("طباعة الوصل تلقائياً", fontSize = 14.sp)
                }
                if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            }
        },
        confirmButton = {
            TextButton({
                when {
                    kind == PayKind.FREE && left <= 0 -> err = "لا يوجد مبلغ مطلوب"
                    kind != PayKind.FREE && a <= 0 -> err = "اكتب مبلغاً صحيحاً"
                    kind == PayKind.CUT && a > left -> err = "المبلغ أكبر من المطلوب"
                    else -> onSave(a, note.trim(), kind, print)
                }
            }) { Text("تسجيل") }
        },
        dismissButton = { TextButton(onClose) { Text("إلغاء") } }
    )
}

/** Saves a payment of the chosen kind. Write-offs are stored as marked payments that never count as money. */
suspend fun recordPayment(ctx: Context, dao: AppDao, b: Book, s: SubscriberE, month: String, left: Long,
                          amount: Long, note: String, kind: PayKind, print: Boolean) {
    val now = System.currentTimeMillis()
    val cash = if (kind == PayKind.FREE) 0L else amount
    val waive = when (kind) { PayKind.PARTIAL -> 0L; PayKind.CUT -> (left - amount).coerceAtLeast(0); PayKind.FREE -> left }
    if (cash > 0) dao.put(PaymentE(UUID.randomUUID().toString(), s.id, cash, month, note, now, now, null, true, createdBy = Me.id))
    if (waive > 0) {
        val tag = WAIVE_MARK + " " + (if (kind == PayKind.FREE) "تسديد مجاني" else "تسديد مقطوع") + if (note.isNotBlank()) " - $note" else ""
        dao.put(PaymentE(UUID.randomUUID().toString(), s.id, waive, month, tag, now + 1, now + 1, null, true, createdBy = Me.id))
    }
    ActLog.add(ctx, when (kind) {
        PayKind.PARTIAL -> "دفعة ${money(cash)} من ${s.name}"
        PayKind.CUT -> "تسديد مقطوع ${money(cash)} من ${s.name} (أُعفي ${money(waive)})"
        PayKind.FREE -> "تسديد مجاني ${money(waive)} لـ ${s.name}"
    })
    if (print && cash > 0) {
        val r = printText(ctx, receiptText(ctx, "مولدة بلس", s.name, money(cash), monthLabel(month),
            serial = s.serial, amps = s.amps, ampPrice = b.priceAt(s.typeId, month), debt = (b.debtTotal(s) - cash - waive).coerceAtLeast(0)),
            qr = s.token.takeIf { it.isNotEmpty() }?.let { STATEMENT_URL + it })
        android.widget.Toast.makeText(ctx, r, android.widget.Toast.LENGTH_SHORT).show()
    }
    // Optional ready-made WhatsApp message after each payment (the owner only has to press send).
    if (cash > 0 && s.phone.isNotBlank() && LocalPrefs.waOn(ctx) && LocalPrefs.waAfterPay(ctx) && Me.can("wa")) {
        val rest = (b.debtTotal(s) - cash - waive).coerceAtLeast(0)
        val msg = LocalPrefs.payTemplate(ctx).replace("{الاسم}", s.name).replace("{المبلغ}", money(cash))
            .replace("{الشهر}", monthLabel(month)).replace("{المتبقي}", money(rest))
        openLink(ctx, waLink(s.phone, msg))
    }
}
