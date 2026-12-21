package com.mawlida.plus

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

/** Small per-device settings (never uploaded). */
object LocalPrefs {
    private fun sp(c: Context) = c.getSharedPreferences("gp_local", Context.MODE_PRIVATE)
    const val DEFAULT_TEMPLATE = "السلام عليكم {الاسم}، نذكّرك بأن المتبقي عليك {المبلغ} عن شهر {الشهر}. شكراً لك."
    fun template(c: Context) = sp(c).getString("wa_template", DEFAULT_TEMPLATE) ?: DEFAULT_TEMPLATE
    fun setTemplate(c: Context, v: String) = sp(c).edit().putString("wa_template", v).apply()
    fun paper(c: Context) = sp(c).getString("paper", "58") ?: "58"
    fun setPaper(c: Context, v: String) = sp(c).edit().putString("paper", v).apply()
    fun receiptTitle(c: Context) = sp(c).getString("receipt_title", "") ?: ""
    fun setReceiptTitle(c: Context, v: String) = sp(c).edit().putString("receipt_title", v).apply()
    fun receiptFooter(c: Context) = sp(c).getString("receipt_footer", "شكراً لكم") ?: ""
    fun setReceiptFooter(c: Context, v: String) = sp(c).edit().putString("receipt_footer", v).apply()
}

fun reminderText(c: Context, name: String, amount: String, month: String) =
    LocalPrefs.template(c).replace("{الاسم}", name).replace("{المبلغ}", amount).replace("{الشهر}", month)

@Composable
fun ToolsSection(book: Book) {
    val ctx = LocalContext.current
    var dlg by remember { mutableStateOf("") }
    Text("الأدوات والإعدادات", fontWeight = FontWeight.Bold)
    listOf("tpl" to "رسالة تذكير واتساب", "printer" to "إعدادات الطابعة والوصل",
        "backup" to "نسخة احتياطية", "about" to "حول التطبيق").forEach { (k, t) ->
        OutlinedButton({ dlg = k }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) { Text(t) }
    }
    when (dlg) {
        "tpl" -> {
            var v by remember { mutableStateOf(LocalPrefs.template(ctx)) }
            AlertDialog(onDismissRequest = { dlg = "" }, title = { Text("رسالة التذكير") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("استخدم {الاسم} و{المبلغ} و{الشهر} وسيتم استبدالها تلقائياً.", fontSize = 13.sp)
                        OutlinedTextField(v, { v = it }, Modifier.fillMaxWidth(), minLines = 3)
                    }
                },
                confirmButton = { TextButton({ LocalPrefs.setTemplate(ctx, v.ifBlank { LocalPrefs.DEFAULT_TEMPLATE }); dlg = "" }) { Text("حفظ") } },
                dismissButton = { TextButton({ v = LocalPrefs.DEFAULT_TEMPLATE }) { Text("الافتراضي") } })
        }
        "printer" -> {
            var paper by remember { mutableStateOf(LocalPrefs.paper(ctx)) }
            var title by remember { mutableStateOf(LocalPrefs.receiptTitle(ctx)) }
            var foot by remember { mutableStateOf(LocalPrefs.receiptFooter(ctx)) }
            AlertDialog(onDismissRequest = { dlg = "" }, title = { Text("الطابعة والوصل") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("58", "80").forEach { p ->
                                if (paper == p) Button({ paper = p }) { Text("$p ملم") } else OutlinedButton({ paper = p }) { Text("$p ملم") }
                            }
                        }
                        OutlinedTextField(title, { title = it }, label = { Text("عنوان الوصل") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(foot, { foot = it }, label = { Text("ذيل الوصل") }, modifier = Modifier.fillMaxWidth())
                        Text("الطباعة عبر البلوتوث ستُضاف في تحديث قادم؛ هذه الإعدادات تُحفظ على جهازك.", fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                confirmButton = { TextButton({
                    LocalPrefs.setPaper(ctx, paper); LocalPrefs.setReceiptTitle(ctx, title); LocalPrefs.setReceiptFooter(ctx, foot); dlg = ""
                }) { Text("حفظ") } },
                dismissButton = { TextButton({ dlg = "" }) { Text("إلغاء") } })
        }
        "backup" -> AlertDialog(onDismissRequest = { dlg = "" }, title = { Text("نسخة احتياطية") },
            text = { Text("يُنشأ ملف بكل مشتركيك ودفعاتك ومصروفاتك ومحفظتك ويمكنك حفظه أو إرساله لنفسك. بياناتك محفوظة أيضاً في حسابك تلقائياً.") },
            confirmButton = { TextButton({
                val j = JSONObject()
                j.put("types", JSONArray(book.types.map { JSONObject().put("name", it.name).put("price", it.ampPrice) }))
                j.put("subscribers", JSONArray(book.subs.map { JSONObject().put("serial", it.serial).put("name", it.name)
                    .put("phone", it.phone).put("amps", it.amps).put("note", it.note) }))
                j.put("payments", JSONArray(book.pays.map { JSONObject().put("subscriber", it.subscriberId)
                    .put("amount", it.amount).put("month", it.month) }))
                j.put("expenses", JSONArray(book.res.map { JSONObject().put("kind", it.kind).put("amount", it.amount).put("month", it.month) }))
                j.put("wallet", JSONArray(book.wallet.map { JSONObject().put("kind", it.kind).put("amount", it.amount) }))
                val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, j.toString(1))
                    .putExtra(Intent.EXTRA_SUBJECT, "نسخة مولدة بلس")
                ctx.startActivity(Intent.createChooser(i, "حفظ النسخة").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                dlg = ""
            }) { Text("إنشاء ومشاركة") } },
            dismissButton = { TextButton({ dlg = "" }) { Text("إغلاق") } })
        "about" -> AlertDialog(onDismissRequest = { dlg = "" }, title = { Text("مولدة بلس") },
            text = { Text("تطبيق لإدارة المولدة: المشتركون والمستحقات والمصروفات والمحفظة، ويعمل دون إنترنت ويزامن تلقائياً.") },
            confirmButton = { TextButton({ dlg = "" }) { Text("حسناً") } })
    }
}
