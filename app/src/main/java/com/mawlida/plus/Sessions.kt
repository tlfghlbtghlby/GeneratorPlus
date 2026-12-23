package com.mawlida.plus

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

private fun localTime(iso: String): String = try {
    val src = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    val d = src.parse(iso.replace(' ', 'T').take(19))!!
    SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).format(d)
} catch (e: Exception) { iso.take(16) }

private fun list(a: JSONArray?): List<JSONObject> = if (a == null) emptyList() else (0 until a.length()).map { a.getJSONObject(it) }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DeviceRow(d: JSONObject, onHold: () -> Unit) {
    val on = d.optBoolean("online", false)
    Row(Modifier.fillMaxWidth().combinedClickable(onClick = {}, onLongClick = onHold).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = RoundedCornerShape(50), color = if (on) Color(0xFF2E9E5B) else Color(0xFF9AA0A6), modifier = Modifier.size(10.dp)) {}
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(d.optString("name").ifBlank { "جهاز أندرويد" } + if (d.optString("device") == Me.api?.deviceId()) " (هذا الجهاز)" else "", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text("فُتح التطبيق ${d.optInt("opens")} مرة • آخر ظهور ${localTime(d.optString("last"))}" +
                (d.optString("version").takeIf { it.isNotBlank() }?.let { " • إصدار $it" } ?: ""),
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(if (on) "متصل" else "غير متصل", fontSize = 12.sp, fontWeight = FontWeight.Bold,
            color = if (on) Color(0xFF2E9E5B) else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Summary(devs: List<JSONObject>) {
    val on = devs.count { it.optBoolean("online", false) }
    Text("${devs.size} جهاز • $on متصل الآن • ${devs.size - on} غير متصل", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SessionGroup(title: String, devs: List<JSONObject>, empty: String, onHold: (JSONObject) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().clickable { open = !open }, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Summary(devs)
                }
                Text(if (open) "▴" else "▾", fontSize = 18.sp)
            }
            if (open) {
                if (devs.isEmpty()) Text(empty, fontSize = 13.sp)
                devs.forEach { DeviceRow(it) { onHold(it) } }
            }
        }
    }
}

@Composable
fun SessionsPage(api: Api, onBack: () -> Unit) {
    BackHandler { onBack() }
    var data by remember { mutableStateOf<JSONObject?>(null) }
    var err by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }
    var confirm by remember { mutableStateOf<JSONObject?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    confirm?.let { c ->
        val mine = c.optString("device") == api.deviceId()
        AlertDialog(onDismissRequest = { confirm = null },
            title = { Text("إلغاء الجلسة") },
            text = { Text(if (mine) "هذا هو جهازك الحالي. للخروج منه استخدم «تسجيل الخروج» من الإعدادات."
                else "سيخرج الجهاز «${c.optString("name").ifBlank { "جهاز أندرويد" }}» من الحساب عند اتصاله بالإنترنت، ولا يتأثر أي جهاز آخر.") },
            confirmButton = { if (!mine) TextButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    try { api.revokeDevice(c.optString("user"), c.optString("device")); data = api.mySessions() } catch (e: Exception) { err = "تعذر إلغاء الجلسة" }
                    busy = false; confirm = null
                }
            }) { Text("إلغاء الجلسة", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ confirm = null }) { Text("رجوع") } })
    }
    LaunchedEffect(tick) {
        try { data = api.mySessions(); err = "" } catch (e: Exception) { err = "تعذر تحميل الجلسات، تحقق من الاتصال" }
        kotlinx.coroutines.delay(30_000); tick++
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        PageTop("الجلسات", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error)
            val d = data
            if (d == null && err.isEmpty()) CircularProgressIndicator()
            if (d != null) {
                val me = list(d.optJSONArray("me"))
                Text("اضغط على الجلسة لفتحها أو طيّها، واضغط مطولاً على جهاز لإلغاء جلسته.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SessionGroup("جلساتي (صاحب المولدة)", me, "لا توجد أجهزة مسجلة بعد") { confirm = it }
                val accs = list(d.optJSONArray("accountants"))
                Text("جلسات المحاسبين", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                if (accs.isEmpty()) Text("لا يوجد محاسبون", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                accs.forEach { a ->
                    SessionGroup(a.optString("name") + if (a.optBoolean("active", true)) "" else " (موقوف)", list(a.optJSONArray("devices")), "لم يدخل من أي جهاز بعد") { confirm = it }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}
