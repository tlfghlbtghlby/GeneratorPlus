package com.mawlida.plus

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
private fun SGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(title, Modifier.padding(start = 6.dp, top = 22.dp, bottom = 8.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold)
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) { Column(content = content) }
}

@Composable
private fun SRow(icon: String, title: String, value: String = "", danger: Boolean = false, last: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(icon, fontSize = 20.sp)
        Spacer(Modifier.width(14.dp))
        Text(title, Modifier.weight(1f), fontSize = 16.sp,
            color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        if (value.isNotEmpty()) Text(value, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text("‹", fontSize = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (!last) HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
}

@Composable
fun SettingsTab(
    api: Api, s: Screen.Home, mode: ThemeMode, onMode: (ThemeMode) -> Unit,
    onRefresh: () -> Unit, onLogout: () -> Unit, limited: Boolean,
    book: Book, dao: AppDao, scope: kotlinx.coroutines.CoroutineScope, sync: SyncEngine
) {
    val ctx = LocalContext.current
    var dlg by remember { mutableStateOf("") }
    var wallet by remember { mutableStateOf(false) }
    var plans by remember { mutableStateOf("") }
    var page by remember { mutableStateOf("") }
    var genSheet by remember { mutableStateOf(false) }
    LaunchedEffect(s.profile?.generatorName) {
        if (LocalPrefs.gen(ctx).isBlank() && !s.profile?.generatorName.isNullOrBlank()) LocalPrefs.setGen(ctx, s.profile!!.generatorName)
    }
    LaunchedEffect(s.profile?.generatorName) {
        val local = LocalPrefs.gen(ctx).trim()
        if (!limited && !Me.accountant && local.isNotEmpty() && s.profile != null && local != s.profile?.generatorName) {
            try { Me.api?.setGeneratorName(local) } catch (_: Exception) { }
        }
    }
    when (page) {
        "printer" -> { PrinterPage({ page = "" }, { page = "design" }, scope); return }
        "design" -> { ReceiptDesignPage { page = "printer" }; return }
        "other" -> { OtherSettingsPage { page = "" }; return }
        "font" -> { FontPage { page = "" }; return }
        "log" -> { LogPage { page = "" }; return }
        "restore" -> { RestorePage(book, dao, scope) { page = "" }; return }
        "license" -> { LicensePage(s, { page = "" }, onRefresh); return }
        "sessions" -> { SessionsPage(api) { page = "" }; return }
    }
    if (plans == "accountants") { AccountantsPage(api, book, scope) { plans = "" }; return }
    if (plans == "boards") { BoardsPage(book, dao, scope) { plans = "" }; return }
    if (plans.isNotEmpty()) { PlansPage(plans, book, dao, scope) { plans = "" }; return }
    if (wallet) {
        BackHandler { wallet = false }
        Column(Modifier.fillMaxSize()) {
            TextButton({ wallet = false }, Modifier.padding(start = 8.dp)) { Text("→ رجوع إلى الإعدادات") }
            Box(Modifier.weight(1f)) { WalletPage(book, dao, scope) }
        }
        return
    }
    val p = s.profile
    val plan = if (limited) "محاسب" else if (s.license.plan == "trial") "تجربة" else "فعّال"

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 14.dp)) {
        Text("الإعدادات", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(14.dp))
        if (s.settings.notice.isNotEmpty()) {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Text(s.settings.notice, Modifier.padding(16.dp))
            }
            Spacer(Modifier.height(12.dp))
        }
        // account card
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.size(56.dp)) {
                    Box(contentAlignment = Alignment.Center) { Text("👤", fontSize = 26.sp) }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(p?.ownerName?.ifBlank { "حسابي" } ?: "حسابي", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    val place = listOfNotNull(p?.governorate?.takeIf { it.isNotBlank() && it != "—" }, p?.area?.takeIf { it.isNotBlank() }).joinToString(" - ")
                    Text(listOf(p?.generatorName?.takeIf { it.isNotBlank() && !limited }, place.ifBlank { null }).filterNotNull().joinToString(" · "),
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Text(plan, Modifier.padding(horizontal = 18.dp, vertical = 12.dp), fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        if (!limited) {
            SGroup("عام") {
                SRow("🧩", "الاشتراكات") { plans = "types" }
                SRow("🔌", "ادارة البوردات") { plans = "boards" }
                SRow("＄", "تسعيرة الأمبير") { plans = "prices" }
                if (!Frozen.on) SRow("💼", "المحاسبون") { plans = "accountants" }
                SRow("👛", "المحفظة") { wallet = true }
                SRow("🗑", "سلة المحذوفات", last = true) { dlg = "bin" }
            }
            SGroup("تخصيص") {
                SRow("🏭", "اسم المولدة") { genSheet = true }
                SRow("🖨", "إعدادات الطابعة") { page = "printer" }
                SRow("🔤", "الخط") { page = "font" }
                SRow("⚙️", "اعدادات اخرى", last = true) { page = "other" }
            }
        } else {
            val adm = listOfNotNull(
                if (Me.can("prices")) Triple("🧩", "الاشتراكات", "types") else null,
                if (Me.can("boardsmgr")) Triple("🔌", "ادارة البوردات", "boards") else null,
                if (Me.can("prices")) Triple("＄", "تسعيرة الأمبير", "prices") else null)
            if (adm.isNotEmpty()) SGroup("إدارة") { adm.forEachIndexed { i, (ic, l, k) -> SRow(ic, l, last = i == adm.lastIndex) { plans = k } } }
            SGroup("تخصيص") {
                SRow("🖨", "إعدادات الطابعة") { page = "printer" }
                SRow("🔤", "الخط", last = true) { page = "font" }
            }
            Spacer(Modifier.height(12.dp))
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(18.dp)) {
                    Text("حساب محاسب", fontWeight = FontWeight.Bold)
                    Text("تعمل على بيانات صاحب المولدة: عرض المشتركين وإضافة الدفعات.", fontSize = 13.sp)
                }
            }
        }

        SGroup("البيانات") {
            Column(Modifier.padding(12.dp)) { SyncCard(sync) }
            if (!limited) {
                HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                if (!Frozen.on) SRow("💾", "النسخ الاحتياطي والاستعادة") { page = "restore" }
                SRow("📜", "سجل الحركات") { page = "log" }
                SRow("📱", "الجلسات") { page = "sessions" }
                if (!Frozen.on) SRow("🧹", "تصفير رصيد جميع المشتركين", danger = true) { dlg = "zero" }
                if (!Frozen.on) SRow("🗑", "حذف جميع بيانات التطبيق وتصفيره", danger = true, last = true) { dlg = "wipe" }
            }
        }

        SGroup("أخرى") {
            SRow("🌙", "المظهر", when (mode) { ThemeMode.SYSTEM -> "ثيم الجهاز"; ThemeMode.LIGHT -> "فاتح"; else -> "داكن" }) { dlg = "theme" }
            SRow("🔑", "تفاصيل اشتراك النظام", "${s.license.daysLeft()} يوماً") { page = "license" }
            SRow("📞", "الدعم الفني") { dlg = "support" }
            SRow("🔐", "تغيير كلمة المرور") { dlg = "pass" }
            SRow("ℹ️", "حول التطبيق", last = true) { dlg = "about" }
        }

        Spacer(Modifier.height(20.dp))
        OutlinedButton(onRefresh, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(16.dp)) { Text("تحديث") }
        TextButton(onLogout, Modifier.fillMaxWidth()) { Text("تسجيل الخروج") }
        if (!limited && !Frozen.on) TextButton({ dlg = "delete" }, Modifier.fillMaxWidth()) { Text("حذف الحساب", color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.height(24.dp))
    }

    if (genSheet) GeneratorNameSheet { genSheet = false }
    when (dlg) {
        "bin" -> RecycleDialog(book, dao, scope, api, sync) { dlg = "" }
        "pass" -> ChangePasswordDialog(api) { dlg = "" }
        "theme" -> AlertDialog(onDismissRequest = { dlg = "" }, title = { Text("المظهر") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(ThemeMode.SYSTEM to "ثيم الجهاز", ThemeMode.LIGHT to "فاتح", ThemeMode.DARK to "داكن (أسود وذهبي)").forEach { (m, l) ->
                        if (m == mode) Button({ onMode(m); dlg = "" }, Modifier.fillMaxWidth()) { Text(l) }
                        else OutlinedButton({ onMode(m); dlg = "" }, Modifier.fillMaxWidth()) { Text(l) }
                    }
                }
            }, confirmButton = { TextButton({ dlg = "" }) { Text("إغلاق") } })
        "license" -> AlertDialog(onDismissRequest = { dlg = "" }, title = { Text("اشتراك النظام") },
            text = {
                Text(if (s.license.plan == "trial") "فترة التجربة المجانية\nالمتبقي ${s.license.daysLeft()} يوماً"
                else "اشتراكك فعّال\nالمتبقي ${s.license.daysLeft()} يوماً")
            }, confirmButton = { TextButton({ dlg = "" }) { Text("حسناً") } })
        "support" -> AlertDialog(onDismissRequest = { dlg = "" }, title = { Text("للتواصل والدعم") },
            text = { Column { ContactButtons(s.settings) } }, confirmButton = { TextButton({ dlg = "" }) { Text("إغلاق") } })
        "zero", "wipe" -> {
            val wipe = dlg == "wipe"
            var typed by remember { mutableStateOf("") }
            var busy by remember { mutableStateOf(false) }
            val need = LocalPrefs.gen(ctx).ifBlank { s.profile?.generatorName ?: "" }.trim()
            val ok = need.isNotEmpty() && sameName(typed, need) && !busy
            val owing = remember(book) { book.subs.count { book.debtTotal(it) > 0 } }
            AlertDialog(
                onDismissRequest = { if (!busy) dlg = "" },
                title = { Text(if (wipe) "حذف جميع بيانات التطبيق" else "تصفير رصيد جميع المشتركين") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(if (wipe) "سيتم حذف كل المشتركين والدفعات والديون والمصروفات والمحفظة والبوردات والاشتراكات والتسعيرات، ويبدأ التطبيق فارغاً. تبقى المحذوفات في سلة المحذوفات."
                        else "سيتم إعفاء الديون المستحقة على جميع المشتركين ($owing مشترك عليه دين) فيصبح رصيد كل مشترك صفراً. لا يُحسب الإعفاء مبلغاً مستلماً، ويمكن حذف كل إعفاء من صفحة المشترك.")
                        if (need.isEmpty()) Text("اكتب اسم المولدة أولاً من الإعدادات (اسم المولدة) ثم أعد المحاولة.", color = MaterialTheme.colorScheme.error)
                        else {
                            Text("للتأكيد اكتب اسم المولدة كما هو: $need", fontWeight = FontWeight.Bold)
                            OutlinedTextField(typed, { typed = it }, Modifier.fillMaxWidth(), singleLine = true,
                                shape = RoundedCornerShape(14.dp), placeholder = { Text(need) })
                        }
                    }
                },
                confirmButton = {
                    TextButton({
                      guard(ctx, if (wipe) "حذف جميع البيانات" else "تصفير الأرصدة") {
                        busy = true
                        scope.launch {
                            val now = System.currentTimeMillis()
                            if (wipe) {
                                sync.stop(); kotlinx.coroutines.delay(600)
                                dao.dropUnpushedPays(); dao.dropUnpushedDebts(); dao.dropUnpushedSubs(); dao.dropUnpushedFuses(); dao.dropUnpushedBoards()
                                dao.dropUnpushedRes(); dao.dropUnpushedOps(); dao.dropUnpushedWallet(); dao.dropUnpushedAmps(); dao.dropUnpushedTypes()
                                dao.wipePays(now); dao.wipeDebts(now); dao.wipeSubs(now); dao.wipeFuses(now); dao.wipeBoards(now)
                                dao.wipeRes(now); dao.wipeOps(now); dao.wipeWallet(now); dao.wipeAmps(now); dao.wipeTypes(now)
                                sync.wipeOnServer(now)
                                ActLog.add(ctx, "حذف جميع بيانات التطبيق")
                            } else {
                                var n = 0
                                book.subs.forEach { sub ->
                                    val d = book.debtTotal(sub)
                                    if (d > 0) {
                                        dao.put(PaymentE(UUID.randomUUID().toString(), sub.id, d, currentMonth(), WAIVE_MARK + " تصفير الرصيد", now + 1, now + 1, null, true, createdBy = Me.id)); n++
                                    }
                                }
                                ActLog.add(ctx, "تصفير رصيد $n مشترك")
                            }
                            sync.run(force = true)
                            busy = false; dlg = ""
                        }
                      }
                    }, enabled = ok) { Text(if (wipe) "حذف الكل" else "تصفير", color = if (ok) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline) }
                },
                dismissButton = { TextButton({ dlg = "" }, enabled = !busy) { Text("إلغاء") } }
            )
        }
        "delete" -> {
            var err by remember { mutableStateOf("") }
            var typed by remember { mutableStateOf("") }
            val need = LocalPrefs.gen(ctx).ifBlank { s.profile?.generatorName ?: "" }.trim().ifBlank { "حذف" }
            val ok = sameName(typed, need)
            AlertDialog(
                onDismissRequest = { dlg = "" },
                title = { Text("حذف الحساب") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("سيتوقف حسابك فوراً ولن تستطيع الدخول به. تبقى بياناتك محفوظة 30 يوماً، ويمكنك خلالها التواصل معنا لاسترجاعه، وبعدها تُحذف نهائياً (المشتركون والديون والدفعات والمصروفات).")
                        Text(if (need == "حذف") "للتأكيد اكتب كلمة: حذف" else "للتأكيد اكتب اسم المولدة كما هو: $need", fontWeight = FontWeight.Bold)
                        OutlinedTextField(typed, { typed = it; err = "" }, Modifier.fillMaxWidth(), singleLine = true,
                            shape = RoundedCornerShape(14.dp), placeholder = { Text(need) })
                        if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error)
                    }
                },
                confirmButton = {
                    TextButton({
                      guard(ctx, "حذف الحساب") {
                        scope.launch {
                            try {
                                val uid = api.userId ?: ""
                                api.deleteMyAccount()
                                try { sync.stop() } catch (_: Exception) { }
                                AccountCleanup.afterDelete(ctx, uid)
                                dlg = ""; onLogout()
                            }
                            catch (e: Exception) { err = "تعذّر حذف الحساب، حاول مرة أخرى" }
                        }
                      }
                    }, enabled = ok) { Text("حذف", color = if (ok) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline) }
                },
                dismissButton = { TextButton({ dlg = "" }) { Text("إلغاء") } })
        }
        "acc", "backup", "about" -> ToolDialogs(dlg, { dlg = it }, book, api, dao, scope)
    }
}


/** Compares typed names loosely: marks, spaces, punctuation and look-alike letters do not matter. */
fun normName(s: String): String {
    val n = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC).lowercase()
    val sb = StringBuilder()
    for (c in n) {
        val m = when (c) {
            'أ', 'إ', 'آ', 'ٱ' -> 'ا'
            'ى', 'ی', 'ئ' -> 'ي'
            'ک' -> 'ك'
            'ة', 'ہ', 'ھ' -> 'ه'
            'ؤ' -> 'و'
            else -> c
        }
        if (m.isLetterOrDigit()) sb.append(m)
    }
    return sb.toString()
}
fun sameName(a: String, b: String) = normName(a).isNotEmpty() && normName(a) == normName(b)
