package com.mawlida.plus

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Payments older than the online retention period are folded into one carried-forward row on the server,
 * so changing one on a phone would make that phone disagree with the server. They are therefore locked:
 * a mistake is fixed with a new correction entry dated today, which reaches every device.
 */
object OldPay {
    private fun sp(c: Context) = c.getSharedPreferences("gp_local", Context.MODE_PRIVATE)
    /** Retention months last known for this owner; 6 (the shortest) until the owner's phone has asked. */
    fun months(c: Context) = sp(c).getInt("retention_months", 6)
    fun setMonths(c: Context, m: Int) { if (m in 1..60) sp(c).edit().putInt("retention_months", m).apply() }

    fun locked(c: Context, p: PaymentE): Boolean {
        if (p.note.startsWith("⊕") || p.note.startsWith("$WAIVE_MARK ⊕")) return true
        val cut = java.util.Calendar.getInstance().apply { add(java.util.Calendar.MONTH, -months(c)) }.timeInMillis
        return p.createdAt < cut
    }

    const val LOCK_TEXT = "هذه الدفعة أقدم من مدة الحفظ فلا يمكن تعديلها أو حذفها. لتصحيح خطأ أضف دفعة تعديل جديدة."
}

/** Correction entry for a locked payment: enter the amount that was really paid, and the difference is booked today. */
@Composable
fun AdjustPayDialog(p: PaymentE, s: SubscriberE, dao: AppDao, scope: CoroutineScope, onClose: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var right by remember { mutableStateOf(p.amount.toString()) }
    var reason by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onClose,
        title = { Text("دفعة تعديل") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("الدفعة المسجلة: ${money(p.amount)}. اكتب المبلغ الصحيح الذي دفعه ${s.name} (اكتب 0 إذا كانت الدفعة خطأ كلها). يُسجَّل الفرق اليوم ولا يتغير السجل القديم.")
                OutlinedTextField(right, { right = it.filter { c -> c.isDigit() }.take(10) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("المبلغ الصحيح") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(reason, { reason = it }, Modifier.fillMaxWidth(), label = { Text("سبب التعديل") })
                if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton({
                val r = right.toLongOrNull()
                if (r == null) { err = "اكتب المبلغ الصحيح"; return@TextButton }
                if (reason.isBlank()) { err = "اكتب سبب التعديل"; return@TextButton }
                val d = p.amount - r
                if (d == 0L) { err = "المبلغ نفسه، لا يوجد ما يُعدَّل"; return@TextButton }
                val now = System.currentTimeMillis()
                val why = reason.trim()
                guard(ctx, "دفعة تعديل") {
                    scope.launch {
                        if (d > 0) dao.put(DebtE(UUID.randomUUID().toString(), s.id, d,
                            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(now)),
                            "تعديل دفعة قديمة (${money(p.amount)} ← ${money(r)}): $why", now, null, true))
                        else dao.put(PaymentE(UUID.randomUUID().toString(), s.id, -d, currentMonth(),
                            "تعديل دفعة قديمة (${money(p.amount)} ← ${money(r)}): $why", now, now, null, true, createdBy = Me.id))
                    }
                    ActLog.add(ctx, "دفعة تعديل لـ ${s.name}: ${money(p.amount)} ← ${money(r)}")
                }
                onClose()
            }) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClose) { Text("إلغاء") } })
}
