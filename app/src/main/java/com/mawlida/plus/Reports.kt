package com.mawlida.plus

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Smart reports computed from the owner's own data (works offline). */
private class Arrear(val sub: SubscriberE, val total: Long, val months: Int)

private fun arrears(b: Book): List<Arrear> {
    val out = ArrayList<Arrear>()
    for (s in b.subs) {
        var m = monthKeyOf(s.createdAt)
        var total = 0L; var n = 0; var guard = 0
        while (m <= b.month && guard++ < 36) {
            val paid = b.pays.filter { it.subscriberId == s.id && it.month == m }.sumOf { it.amount }
            val left = (b.due(s) - paid).coerceAtLeast(0)
            if (left > 0) { total += left; n++ }
            m = shiftMonth(m, 1)
        }
        if (total > 0) out.add(Arrear(s, total, n))
    }
    return out.sortedByDescending { it.total }
}

@Composable
fun ReportsButton(b: Book) {
    var open by remember { mutableStateOf(false) }
    Button({ open = true }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) { Text("التقارير الذكية") }
    if (open) ReportsDialog(b) { open = false }
}

@Composable
fun ReportsDialog(b: Book, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val ar = remember(b.subs, b.pays, b.types, b.month) { arrears(b) }
    val months = (11 downTo 0).map { shiftMonth(b.month, -it) }
    val paidBy = months.map { m -> b.pays.filter { it.month == m }.sumOf { it.amount } }
    val spentBy = months.map { m -> b.res.filter { it.month == m }.sumOf { it.amount } }
    val peak = maxOf(1L, paidBy.maxOrNull() ?: 1L, spentBy.maxOrNull() ?: 1L)
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.error
    val costPerAmp = if (b.totalAmps > 0) b.totalExpenses / b.totalAmps else 0L
    val avgPrice = if (b.paidAmps > 0) b.totalDue / b.paidAmps else 0L
    val ratio = if (b.totalDue > 0) (b.totalPaid * 100 / b.totalDue).toInt() else 0

    AlertDialog(scroll = false, 
        onDismissRequest = onClose,
        title = { Text("تقرير ${monthLabel(b.month)}") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.heightIn(max = 460.dp)) {
                item {
                    Text("آخر 12 شهراً: المحصَّل (لون التطبيق) والمصروفات (أحمر)", fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Canvas(Modifier.fillMaxWidth().height(110.dp).padding(top = 6.dp)) {
                        val slot = size.width / 12f
                        val bw = slot * 0.32f
                        for (i in 0 until 12) {
                            val h1 = size.height * paidBy[i] / peak
                            val h2 = size.height * spentBy[i] / peak
                            drawRect(primary, Offset(i * slot + slot * 0.1f, size.height - h1), Size(bw, h1))
                            drawRect(tertiary, Offset(i * slot + slot * 0.1f + bw + 2f, size.height - h2), Size(bw, h2))
                        }
                    }
                }
                item {
                    Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("نسبة التحصيل: $ratio%", fontWeight = FontWeight.Bold)
                            Text("كلفة الأمبير الواحد هذا الشهر: ${money(costPerAmp)}")
                            Text("متوسط سعر الأمبير لديك: ${money(avgPrice)}")
                            Text(
                                when {
                                    b.totalAmps == 0 || b.totalExpenses == 0L -> "أضف المصروفات ليظهر لك سعر التعادل."
                                    avgPrice >= costPerAmp -> "أنت فوق سعر التعادل بـ ${money(avgPrice - costPerAmp)} للأمبير."
                                    else -> "تنبيه: سعرك أقل من الكلفة بـ ${money(costPerAmp - avgPrice)} للأمبير."
                                }, fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
                item { Text("الديون المتراكمة (${ar.size} مشترك) • ${money(ar.sumOf { it.total })}", fontWeight = FontWeight.Bold) }
                if (ar.isEmpty()) item { Text("لا ديون متراكمة") }
                items(ar.take(25), key = { it.sub.id }) { a ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(a.sub.name, fontWeight = FontWeight.Bold)
                            Text("${money(a.total)} • ${a.months} شهر", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (a.sub.phone.isNotBlank()) TextButton({
                            openLink(ctx, waLink(a.sub.phone, "السلام عليكم ${a.sub.name}، المتراكم عليك ${money(a.total)} عن ${a.months} شهر. نرجو التسديد، شكراً لك."))
                        }) { Text("تذكير") }
                    }
                }
            }
        },
        confirmButton = {
            TextButton({
                val t = buildString {
                    appendLine("تقرير ${monthLabel(b.month)}")
                    appendLine("المشتركون: ${b.active.size} • الأمبيرات: ${b.totalAmps}")
                    appendLine("المستحق: ${money(b.totalDue)}")
                    appendLine("المحصَّل: ${money(b.totalPaid)} ($ratio%)")
                    appendLine("المتبقي: ${money(b.totalLeft)}")
                    appendLine("المصروفات: ${money(b.totalExpenses)}")
                    appendLine("الصافي: ${money(b.net)}")
                    appendLine("رصيد المحفظة: ${money(b.walletBalance)}")
                    appendLine("الديون المتراكمة: ${money(ar.sumOf { it.total })}")
                }
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t),
                    "مشاركة التقرير").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("مشاركة التقرير") }
        },
        dismissButton = { TextButton(onClose) { Text("إغلاق") } }
    )
}
