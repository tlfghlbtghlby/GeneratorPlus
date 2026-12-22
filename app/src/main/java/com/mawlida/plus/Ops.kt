package com.mawlida.plus

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

/** Fuel tank, running hours and service reminders, worked out from the owner's own entries. */
class OpsStats(val ops: List<OpsE>, val interval: Int) {
    val fuelIn get() = ops.filter { it.kind == "fuel_in" }.sumOf { it.value }
    val fuelOut get() = ops.filter { it.kind == "fuel_out" }.sumOf { it.value }
    val tank get() = fuelIn - fuelOut
    val hours get() = ops.filter { it.kind == "run" }.sumOf { it.value }
    private val lastService get() = ops.filter { it.kind == "service" }.maxOfOrNull { it.createdAt } ?: 0L
    val hoursSinceService get() = ops.filter { it.kind == "run" && it.createdAt > lastService }.sumOf { it.value }
    val serviceDue get() = hours > 0 && hoursSinceService >= interval
    val daysLeft: Int? get() {
        val week = System.currentTimeMillis() - 7L * 86_400_000L
        val used = ops.filter { it.kind == "fuel_out" && it.createdAt >= week }.sumOf { it.value }
        return if (used <= 0 || tank <= 0) null else (tank / (used / 7.0)).toInt()
    }
}

fun num(v: Double): String = if (v % 1.0 == 0.0) String.format(Locale.US, "%,d", v.toLong()) else String.format(Locale.US, "%,.1f", v)

fun opsAlerts(ctx: Context, ops: List<OpsE>): List<String> {
    val st = OpsStats(ops, LocalPrefs.serviceInterval(ctx))
    val out = ArrayList<String>()
    if (st.serviceDue) out.add("حان موعد صيانة المولدة: عملت ${num(st.hoursSinceService)} ساعة منذ آخر صيانة.")
    val d = st.daysLeft
    if (d != null && d <= 3) out.add("وقود الخزان يكفي نحو $d يوم فقط حسب استهلاك آخر أسبوع.")
    else if (ops.any { it.kind == "fuel_in" || it.kind == "fuel_out" } && st.tank <= 0) out.add("خزان الوقود فارغ حسب السجل.")
    return out
}

@Composable
fun OpsSection(dao: AppDao, scope: CoroutineScope) {
    val ctx = LocalContext.current
    val ops by dao.ops().collectAsState(initial = emptyList())
    var interval by remember { mutableStateOf(LocalPrefs.serviceInterval(ctx)) }
    val st = OpsStats(ops, interval)
    var dlg by remember { mutableStateOf("") }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard("وقود الخزان", num(st.tank) + " لتر", Modifier.weight(1f), accent = true)
                StatCard("ساعات التشغيل", num(st.hours) + " س", Modifier.weight(1f))
            }
        }
        item {
            val d = st.daysLeft
            Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (d != null) "يكفي الوقود نحو $d يوم (حسب استهلاك آخر 7 أيام)" else "سجّل استهلاك الوقود ليظهر لك كم يوماً يكفي.", fontSize = 14.sp)
                    Text("منذ آخر صيانة: ${num(st.hoursSinceService)} من $interval ساعة" + if (st.serviceDue) " — حان الموعد" else "",
                        fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        color = if (st.serviceDue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary)
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ dlg = "fuel_in" }, Modifier.weight(1f), shape = RoundedCornerShape(14.dp), contentPadding = PaddingValues(4.dp)) { Text("+ تعبئة", fontSize = 13.sp) }
                OutlinedButton({ dlg = "fuel_out" }, Modifier.weight(1f), shape = RoundedCornerShape(14.dp), contentPadding = PaddingValues(4.dp)) { Text("استهلاك", fontSize = 13.sp) }
                OutlinedButton({ dlg = "run" }, Modifier.weight(1f), shape = RoundedCornerShape(14.dp), contentPadding = PaddingValues(4.dp)) { Text("ساعات", fontSize = 13.sp) }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({
                    val now = System.currentTimeMillis()
                    scope.launch { dao.put(OpsE(UUID.randomUUID().toString(), "service", 1.0, "صيانة", now, now, null, true)) }
                    ActLog.add(ctx, "تسجيل صيانة")
                }, Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("تمت الصيانة") }
                OutlinedButton({ dlg = "interval" }, Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("موعد الصيانة") }
            }
        }
        item { Text("السجل", fontWeight = FontWeight.Bold) }
        if (ops.isEmpty()) item { Text("لا توجد سجلات بعد", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(ops, key = { it.id }) { o ->
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(when (o.kind) {
                            "fuel_in" -> "تعبئة ${num(o.value)} لتر"
                            "fuel_out" -> "استهلاك ${num(o.value)} لتر"
                            "run" -> "تشغيل ${num(o.value)} ساعة"
                            else -> "صيانة"
                        }, fontWeight = FontWeight.Bold)
                        Text(java.text.SimpleDateFormat("yyyy/MM/dd", Locale.US).format(o.createdAt) + if (o.note.isNotBlank() && o.kind != "service") " • ${o.note}" else "",
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton({ guard(ctx, "حذف سجل") { scope.launch { dao.deleteOps(o.id, System.currentTimeMillis()) } } }) {
                        Text("حذف", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    if (dlg == "interval") {
        var v by remember { mutableStateOf(interval.toString()) }
        AlertDialog(onDismissRequest = { dlg = "" }, title = { Text("كل كم ساعة تحتاج صيانة؟") },
            text = { OutlinedTextField(v, { v = it.filter { c -> c.isDigit() }.take(5) }, singleLine = true, label = { Text("ساعات") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)) },
            confirmButton = { TextButton({ val n = v.toIntOrNull() ?: 0; if (n > 0) { LocalPrefs.setServiceInterval(ctx, n); interval = n }; dlg = "" }) { Text("حفظ") } },
            dismissButton = { TextButton({ dlg = "" }) { Text("إلغاء") } })
    } else if (dlg.isNotEmpty()) {
        var v by remember { mutableStateOf("") }
        var note by remember { mutableStateOf("") }
        val title = when (dlg) { "fuel_in" -> "تعبئة وقود (لتر)"; "fuel_out" -> "استهلاك وقود (لتر)"; else -> "ساعات التشغيل" }
        AlertDialog(onDismissRequest = { dlg = "" }, title = { Text(title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(v, { v = it.filter { c -> c.isDigit() || c == '.' }.take(8) }, singleLine = true, label = { Text("الكمية") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(note, { note = it }, label = { Text("ملاحظة (اختياري)") }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = { TextButton({
                val n = v.toDoubleOrNull()
                if (n != null && n > 0) {
                    val now = System.currentTimeMillis()
                    scope.launch { dao.put(OpsE(UUID.randomUUID().toString(), dlg, n, note.trim(), now, now, null, true)) }
                    ActLog.add(ctx, "$title: ${num(n)}")
                    dlg = ""
                }
            }) { Text("حفظ") } },
            dismissButton = { TextButton({ dlg = "" }) { Text("إلغاء") } })
    }
}
