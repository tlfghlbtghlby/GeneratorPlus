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
private fun SheetRow(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text("$k:", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Spacer(Modifier.width(8.dp))
        Text(v, fontSize = 16.sp)
    }
}

/** Pay sheet: facts about the charge, one big button for paying it all, and a "custom payment" stage for partial / cut / free. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaymentDialog(s: SubscriberE, left: Long, onClose: () -> Unit, typeName: String = "", month: String = "", ampPrice: Long = 0,
                  onSave: (Long, String, PayKind, Boolean) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var custom by remember { mutableStateOf(false) }
    var kind by remember { mutableStateOf(PayKind.PARTIAL) }
    var amount by remember { mutableStateOf(if (left > 0) left.toString() else "") }
    var note by remember { mutableStateOf("") }
    var print by remember { mutableStateOf(LocalPrefs.autoPrint(ctx)) }
    var err by remember { mutableStateOf("") }
    val a = amount.toLongOrNull() ?: 0L
    val after = when (kind) { PayKind.PARTIAL -> (left - a).coerceAtLeast(0); else -> 0L }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (custom) "تسديد مخصص" else "تسديد الاشتراك", fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.weight(1f))
                IconButton(onClose) { Text("✕", fontSize = 20.sp) }
            }
            SheetRow("اسم المشترك", s.name)
            if (typeName.isNotBlank()) SheetRow("الاشتراك", typeName)
            if (month.length >= 7) SheetRow("شهر التسعيرة", month.substring(5, 7).toInt().toString() + "/" + month.substring(0, 4))
            if (ampPrice > 0) SheetRow("سعر الأمبير", money(ampPrice))
            SheetRow("عدد الأمبيرات", "${s.amps} أمبير")
            SheetRow("المبلغ المستحق", money(left))
            Spacer(Modifier.height(6.dp))
            if (!custom) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(print, { print = it }); Text("طباعة الوصل تلقائياً بعد التسديد", fontSize = 15.sp)
                }
                if (!Me.accountant || Me.can("paycustom")) OutlinedButton({ custom = true }, Modifier.fillMaxWidth().height(54.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp)) {
                    Text("تسديد مخصص", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
                Button({ if (left > 0) onSave(left, "", PayKind.PARTIAL, print) else err = "لا يوجد مبلغ مطلوب" },
                    Modifier.fillMaxWidth().height(54.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp)) {
                    Text("تسديد ${money(left)}", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                if (!Me.accountant || Me.can("paycustom")) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton({ custom = false; err = "" }, Modifier.weight(1f).height(52.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(26.dp)) { Text("رجوع") }
                    Button({
                        when {
                            kind == PayKind.FREE && left <= 0 -> err = "لا يوجد مبلغ مطلوب"
                            kind != PayKind.FREE && a <= 0 -> err = "اكتب مبلغاً صحيحاً"
                            kind == PayKind.CUT && a > left -> err = "المبلغ أكبر من المطلوب"
                            else -> onSave(a, note.trim(), kind, print)
                        }
                    }, Modifier.weight(1f).height(52.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(26.dp)) { Text("تسجيل", fontWeight = FontWeight.Bold) }
                }
            }
            if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
        }
    }
}

/** Receipt sheet: what was paid, how, when and by whom; cancel, print and share. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiptSheet(p: PaymentE, s: SubscriberE, typeName: String, ampPrice: Long, due: Long, who: String, canCancel: Boolean,
                 onCancel: () -> Unit, onPrint: () -> Unit, onShare: () -> Unit, onClose: () -> Unit,
                 locked: Boolean = false, onAdjust: (() -> Unit)? = null) {
    val isWaive = p.note.startsWith(WAIVE_MARK)
    val date = java.text.SimpleDateFormat("yyyy/MM/dd - hh:mm a", java.util.Locale("ar")).format(java.util.Date(p.createdAt))
    val kindText = when {
        !isWaive && p.amount >= due && due > 0 -> "تسديد كامل"
        isWaive -> p.note.removePrefix(WAIVE_MARK).trim().substringBefore(" - ").ifBlank { "إعفاء" }
        else -> "تسديد جزئي"
    }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("وصل السداد", fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.weight(1f))
                IconButton(onShare) { Text("↗", fontSize = 20.sp) }
                IconButton(onClose) { Text("✕", fontSize = 20.sp) }
            }
            SheetRow("اسم المشترك", s.name)
            if (typeName.isNotBlank()) SheetRow("الاشتراك", typeName)
            if (p.month.length >= 7) SheetRow("شهر التسعيرة", p.month.substring(5, 7).toInt().toString() + "/" + p.month.substring(0, 4))
            if (ampPrice > 0) SheetRow("سعر الأمبير", money(ampPrice))
            SheetRow("عدد الأمبيرات", "${s.amps} أمبير")
            if (due > 0) SheetRow("المبلغ المستحق", money(due))
            SheetRow(if (isWaive) "المبلغ المعفى" else "المبلغ المسدد", money(p.amount))
            if (!isWaive) SheetRow("طريقة الدفع", "نقداً")
            SheetRow("نوع التسديد", kindText)
            SheetRow("تاريخ التسديد", date)
            SheetRow("رقم الوصل", (p.createdAt % 1000000).toString().padStart(6, '0'))
            if (who.isNotBlank()) SheetRow("سدد بواسطة", who)
            if (p.note.isNotBlank() && !isWaive) SheetRow("ملاحظة", p.note)
            Spacer(Modifier.height(8.dp))
            if (locked) {
                Text(OldPay.LOCK_TEXT, color = MaterialTheme.colorScheme.secondary)
                if (onAdjust != null) OutlinedButton(onAdjust, Modifier.fillMaxWidth().height(54.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp)) {
                    Text("دفعة تعديل", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                } else Text("لتصحيحها راجع صاحب المولدة.", color = MaterialTheme.colorScheme.secondary)
            }
            if (canCancel && !locked) OutlinedButton(onCancel, Modifier.fillMaxWidth().height(54.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Text("إلغاء الوصل", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
            Button(onShare, Modifier.fillMaxWidth().height(54.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
                colors = ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0xFF25D366), contentColor = androidx.compose.ui.graphics.Color.White)) {
                Text("إرسال الوصل على الوتساب", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
            OutlinedButton(onPrint, Modifier.fillMaxWidth().height(54.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp)) {
                Text("طباعة الوصل", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** Saves a payment of the chosen kind. Write-offs are stored as marked payments that never count as money. */
suspend fun recordPayment(ctx: Context, dao: AppDao, b: Book, s: SubscriberE, month: String, left: Long,
                          amount: Long, note: String, kind: PayKind, print: Boolean): PaymentE? {
    val now = System.currentTimeMillis()
    val cash = if (kind == PayKind.FREE) 0L else amount
    val waive = when (kind) { PayKind.PARTIAL -> 0L; PayKind.CUT -> (left - amount).coerceAtLeast(0); PayKind.FREE -> left }
    var made: PaymentE? = null
    if (cash > 0) { made = PaymentE(UUID.randomUUID().toString(), s.id, cash, month, note, now, now, null, true, createdBy = Me.id); dao.put(made) }
    if (waive > 0) {
        val tag = WAIVE_MARK + " " + (if (kind == PayKind.FREE) "تسديد مجاني" else "تسديد مقطوع") + if (note.isNotBlank()) " - $note" else ""
        val w = PaymentE(UUID.randomUUID().toString(), s.id, waive, month, tag, now + 1, now + 1, null, true, createdBy = Me.id)
        dao.put(w); if (made == null) made = w
    }
    ActLog.add(ctx, when (kind) {
        PayKind.PARTIAL -> "دفعة ${money(cash)} من ${s.name}"
        PayKind.CUT -> "تسديد مقطوع ${money(cash)} من ${s.name} (أُعفي ${money(waive)})"
        PayKind.FREE -> "تسديد مجاني ${money(waive)} لـ ${s.name}"
    })
    if (print && cash > 0 && LocalPrefs.printer(ctx).isNotEmpty()) {
        val r = printText(ctx, receiptText(ctx, "مولدة بلس", s.name, money(cash), monthLabel(month),
            serial = s.serial, amps = s.amps, ampPrice = b.priceAt(s.typeId, month), debt = (b.debtTotal(s) - cash - waive).coerceAtLeast(0), sub = s, book = b,
            at = made?.createdAt ?: now, payType = if (kind == PayKind.CUT) "تسديد مقطوع" else ""),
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
    return made
}
