package com.mawlida.plus

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A ring showing [frac] of a whole, with a count in the middle. */
@Composable
fun Donut(frac: Float, color: Color, count: Int, modifier: Modifier = Modifier) {
    val track = color.copy(alpha = 0.25f)
    Box(modifier.size(150.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val sw = 20.dp.toPx()
            val sz = Size(size.width - sw, size.height - sw)
            drawArc(track, 0f, 360f, false, Offset(sw / 2, sw / 2), sz, style = Stroke(sw))
            if (frac > 0f) drawArc(color, -90f, 360f * frac.coerceAtMost(1f), false, Offset(sw / 2, sw / 2), sz,
                style = Stroke(sw, cap = StrokeCap.Butt))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(count.toString(), fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text("مشترك", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun BigCard(title: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier, shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(18.dp))
            Text(value, fontSize = 34.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun RingCard(title: String, frac: Float, color: Color, count: Int, amount: Long, modifier: Modifier, onClick: () -> Unit) {
    Card(modifier.clickable { onClick() }, shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Donut(frac, color, count, Modifier.size(130.dp))
            Spacer(Modifier.height(12.dp))
            Text(money(amount), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = color)
        }
    }
}

/** Statistics for the chosen month; tapping the paid / unpaid rings opens the dues and payments. */
@Composable
fun StatsTab(
    s: Screen.Home, b: Book, month: String, onMonth: (String) -> Unit, limited: Boolean, alerts: List<String>,
    dues: @Composable () -> Unit, wallet: @Composable () -> Unit
) {
    var page by remember { mutableStateOf(0) } // 0 = statistics, 1 = dues, 2 = wallet, 3 = subscribers with a balance
    if (page != 0) {
        BackHandler { page = 0 }
        Column(Modifier.fillMaxSize()) {
            TextButton({ page = 0 }, Modifier.padding(start = 8.dp)) { Text("→ رجوع إلى الإحصائيات") }
            Box(Modifier.weight(1f)) {
                when (page) { 1 -> dues(); 2 -> wallet(); 4 -> AmpsBreakdown(b); else -> CreditList(b) }
            }
        }
        return
    }
    val billable = b.active.filter { b.due(it) > 0 }
    val paidCount = billable.count { b.paid(it) > 0 }
    val unpaidCount = billable.count { b.left(it) > 0 }
    val total = billable.size.coerceAtLeast(1)
    val red = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) Color(0xFFE57373) else Color(0xFFC0392B)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton({ onMonth(shiftMonth(month, 1)) }) { Text("‹", fontSize = 28.sp) }
                    Text("📅  " + month.substring(5, 7) + "/" + month.substring(0, 4), fontSize = 18.sp,
                        fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    TextButton({ onMonth(shiftMonth(month, -1)) }) { Text("›", fontSize = 28.sp) }
                }
            }
        }
        items(alerts) { a ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Text(a, Modifier.padding(14.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                BigCard("عدد المشتركين", b.active.size.toString(), Modifier.weight(1f))
                BigCard("عدد الأمبيرات", b.totalAmps.toString(), Modifier.weight(1f).clickable { page = 4 })
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                RingCard("تم التسديد", paidCount.toFloat() / total, MaterialTheme.colorScheme.primary, paidCount, b.cardPaid,
                    Modifier.weight(1f)) { page = 1 }
                RingCard("مستحق التسديد", unpaidCount.toFloat() / total, red, unpaidCount, b.totalLeft,
                    Modifier.weight(1f)) { page = 1 }
            }
        }
        item { BigCard("المبلغ الكلي", money(b.cardPaid + b.totalLeft), Modifier.fillMaxWidth()) }
        if (!limited || Me.can("wallet")) item { BigCard("المحفظة", money(b.walletBalance), Modifier.fillMaxWidth().clickable { page = 2 }) }
        item { BigCard("مجموع أرصدة المشتركين المتبقية", money(b.totalCredit), Modifier.fillMaxWidth().clickable { page = 3 }) }
        item { OutlinedButton({ page = 1 }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(16.dp)) {
            Text("المستحقات والدفعات وتسجيل دفعة") } }
        if (!limited) item {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                StatCard("المصروفات", money(b.totalExpenses), Modifier.weight(1f))
                StatCard("الصافي", money(b.net), Modifier.weight(1f), accent = true)
            }
        }
        if (!limited) item { ReportsButton(b) }
        if (b.types.all { it.ampPrice == 0L })
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Text("ابدأ بتحديد سعر الأمبير لكل نوع اشتراك من الإعدادات ← تسعيرة الأمبير، ليحسب التطبيق المستحقات.",
                        Modifier.padding(16.dp), fontSize = 14.sp)
                }
            }
    }
}

/** Subscribers who paid more than they owe this month. */
@Composable
fun CreditList(b: Book) {
    val rows = b.active.map { it to (b.paid(it) - b.due(it)) }.filter { it.second > 0 }.sortedByDescending { it.second }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("المشتركون أصحاب الرصيد", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        if (rows.isEmpty()) Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("📭", fontSize = 56.sp)
            Spacer(Modifier.height(12.dp))
            Text("لا يوجد أي بيانات لعرضها", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("لا توجد حركات رصيد.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(rows, key = { it.first.id }) { (s, extra) ->
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${s.serial}. ${s.name}", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                        Text(money(extra), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun WalletPage(b: Book, dao: AppDao, scope: kotlinx.coroutines.CoroutineScope) {
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("المحفظة", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        WalletSection(b, dao, scope)
    }
}


/** Real amps delivered: the paid ones and the gifted ones, with the subscribers who got a gift. */
@Composable
fun AmpsBreakdown(b: Book) {
    val gifted = b.active.filter { it.giftAmps > 0 }.sortedByDescending { it.giftAmps }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { BigCard("العدد الحقيقي للأمبيرات", b.totalAmps.toString(), Modifier.fillMaxWidth()) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                BigCard("أمبيرات مدفوعة", b.paidAmps.toString(), Modifier.weight(1f))
                BigCard("أمبيرات هدية", b.giftAmps.toString(), Modifier.weight(1f))
            }
        }
        item { Text("المدفوعة هي التي تُحسب بالمال، والهدية لا تُحسب على المشترك لكنها تستهلك من المولدة.", fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { Text(if (gifted.isEmpty()) "لا توجد أمبيرات هدية. تضيفها من تعديل المشترك." else "المشتركون الذين لديهم هدية", fontWeight = FontWeight.Bold, fontSize = 17.sp) }
        items(gifted) { s ->
            Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("🎁", fontSize = 22.sp); Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.name, fontWeight = FontWeight.Bold)
                        Text("مدفوعة ${s.amps} + هدية ${s.giftAmps}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("${s.amps + s.giftAmps} أمبير", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}
