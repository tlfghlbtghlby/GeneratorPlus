package com.mawlida.plus

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** ملف نسخة احتياطية وصل من «مشاركة» أو «فتح بواسطة» في الجهاز (بصيغة هذا البرنامج أو بصيغة مولدتي). */
object IncomingFile {
    var uri by mutableStateOf<Uri?>(null)
    var started by mutableStateOf(false)   // الاستيراد بدأ من هنا (لا من صفحة النسخ الاحتياطي)
    /** يستخرج الملف من النية: فتح (VIEW) أو مشاركة (SEND). */
    fun from(i: Intent?) {
        if (i == null) return
        val u: Uri? = when (i.action) {
            Intent.ACTION_VIEW -> i.data
            Intent.ACTION_SEND -> if (android.os.Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)
            else -> null
        }
        if (u != null) uri = u
        i.action = null   // حتى لا يُعاد فتح الملف عند تدوير الشاشة
    }
    fun nameOf(ctx: Context, u: Uri): String = try {
        ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (e: Exception) { null } ?: (u.lastPathSegment ?: "ملف")
}

/** نافذة الاستيراد: تأكيد ← تقدّم ← نتيجة. */
@Composable
fun IncomingImport(dao: AppDao) {
    val ctx = LocalContext.current
    val u = IncomingFile.uri
    val mine = IncomingFile.started
    val running = RestoreJob.running && mine
    val result = if (mine) RestoreJob.result else null
    val err = if (mine) RestoreJob.error else ""
    if (u != null && !RestoreJob.running) {
        if (Frozen.on) AlertDialog(onDismissRequest = { IncomingFile.uri = null }, confirmButton = { TextButton({ IncomingFile.uri = null }) { Text("حسناً") } },
            title = { Text("الاشتراك منتهي") }, text = { Text(Frozen.MSG) })
        else AlertDialog(
            onDismissRequest = { IncomingFile.uri = null },
            title = { Text("استيراد نسخة احتياطية") },
            text = { Text("الملف: ${IncomingFile.nameOf(ctx, u)}\n\nستُضاف بياناته إلى بياناتك الحالية، ولا يُحذف شيء، وإعادة استيراد نفس الملف لا تكرّر شيئاً.") },
            confirmButton = { TextButton({ val x = u; IncomingFile.uri = null; IncomingFile.started = true; RestoreJob.start(ctx, x, dao) }) { Text("استيراد", fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton({ IncomingFile.uri = null }) { Text("إلغاء") } })
    } else if (running) {
        AlertDialog(onDismissRequest = { }, confirmButton = { }, title = { Text("جارٍ الاستيراد") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row { Text(RestoreJob.stage, Modifier.weight(1f)); Text("${RestoreJob.percent}%", fontWeight = FontWeight.Bold) }
                LinearProgressIndicator(progress = { RestoreJob.percent / 100f }, Modifier.fillMaxWidth().height(10.dp))
                Text("يمكنك الخروج من التطبيق، تستمر العملية ولا يضيع شيء.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        })
    } else if (result != null) {
        AlertDialog(onDismissRequest = { RestoreJob.dismiss(); IncomingFile.started = false }, confirmButton = { TextButton({ RestoreJob.dismiss(); IncomingFile.started = false }) { Text("تم") } },
            title = { Text("✅ تم الاستيراد" + if (result.owner.isNotBlank()) " (${result.owner})" else "") }, text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    result.counts.forEach { (k, v) -> Row { Text(k, Modifier.weight(1f)); Text("$v", fontWeight = FontWeight.Bold) } }
                    result.notes.forEach { Text("• $it", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            })
    } else if (err.isNotEmpty()) {
        AlertDialog(onDismissRequest = { RestoreJob.dismiss(); IncomingFile.started = false }, confirmButton = { TextButton({ RestoreJob.dismiss(); IncomingFile.started = false }) { Text("حسناً") } },
            title = { Text("تعذّر الاستيراد") }, text = { Text(err) })
    }
}
