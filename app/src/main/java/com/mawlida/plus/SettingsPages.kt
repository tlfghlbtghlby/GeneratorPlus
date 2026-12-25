package com.mawlida.plus

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.Calendar

@Composable
private fun BoxCard(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

@Composable
private fun CheckCard(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Card(Modifier.fillMaxWidth().clickable { onChange(!checked) }, shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked, onChange)
            Text(label, fontSize = 16.sp)
        }
    }
}

@Composable
private fun SaveButton(onClick: () -> Unit) {
    Button(onClick, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(28.dp)) { Text("حفظ التغييرات", fontSize = 17.sp) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChoiceSheet(title: String, options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit, onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            options.forEach { (k, l) ->
                if (k == selected) Button({ onPick(k) }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(25.dp)) { Text(l) }
                else OutlinedButton({ onPick(k) }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(25.dp)) { Text(l) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GeneratorNameSheet(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var v by remember { mutableStateOf(LocalPrefs.gen(ctx)) }
    val sc = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onClose) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("اسم المولدة", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(v, { v = it }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), singleLine = true, placeholder = { Text("اسم المولدة") })
            SaveButton {
                val n = v.trim()
                LocalPrefs.setGen(ctx, n)
                if (!Me.accountant && n.isNotEmpty()) sc.launch { try { Me.api?.setGeneratorName(n) } catch (_: Exception) { } }
                onClose()
            }
        }
    }
}

@Composable
fun PrinterPage(onBack: () -> Unit, onDesign: () -> Unit, scope: CoroutineScope) {
    val ctx = LocalContext.current
    BackHandler { onBack() }
    var paper by remember { mutableStateOf(LocalPrefs.paper(ctx)) }
    var sheet by remember { mutableStateOf("") }
    var sel by remember { mutableStateOf(LocalPrefs.printer(ctx)) }
    var granted by remember { mutableStateOf(true) }
    var tick by remember { mutableStateOf(0) }
    var status by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val ob = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(ob); onDispose { owner.lifecycle.removeObserver(ob) }
    }
    granted = Build.VERSION.SDK_INT < 31 || ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED
    val devs = remember(tick, granted) { if (granted) pairedPrinters() else emptyList() }

    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        PageTop("إعدادات الطابعة", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionCard("🖨", "طباعة عن طريق", "بلوتوث", "تغيير") { sheet = "via" }
            ActionCard("📄", "حجم الورق", "$paper mm", "تغيير") { sheet = "paper" }
            BoxCard {
                Text("الطابعة المقترنة", fontWeight = FontWeight.Bold)
                if (devs.isEmpty()) Text(if (granted) "لا توجد طابعة مقترنة. اقرن الطابعة من إعدادات بلوتوث الهاتف." else "—",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                devs.forEach { d ->
                    val nm = try { d.name ?: d.address } catch (e: Exception) { d.address }
                    Spacer(Modifier.height(8.dp))
                    if (sel == d.address) Button({ }, Modifier.fillMaxWidth()) { Text("✓ $nm") }
                    else OutlinedButton({ sel = d.address; LocalPrefs.setPrinter(ctx, d.address) }, Modifier.fillMaxWidth()) { Text(nm) }
                }
            }
            ActionCard(if (granted) "✅" else "⚠️", if (granted) "مصرح" else "غير مصرح",
                if (granted) "صلاحيات البلوتوث مفعلة" else "الرجاء تفعيل الصلاحيات", "اعطاء", danger = !granted) {
                (ctx as? android.app.Activity)?.requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 102)
            }
            ActionCard("🧾", "تصميم الوصل", "اختر ما يظهر في الوصل", "تغيير") { onDesign() }
            var autoP by remember { mutableStateOf(LocalPrefs.autoPrint(ctx)) }
            CheckCard("طباعة الوصل تلقائياً بعد التسديد", autoP) { autoP = it; LocalPrefs.setAutoPrint(ctx, it) }
            Text("إذا أطفأتها يُسجَّل التسديد فقط، ويمكنك بعدها الطباعة أو إرسال الوصل على الوتساب من نافذة الوصل.", fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton({ scope.launch { status = printText(ctx, receiptText(ctx, "مولدة بلس", "اسم تجريبي", "10,000", "تجربة", 1, 5, 1000, 0)) } },
                Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(25.dp)) { Text("طباعة تجريبية") }
            OutlinedButton({
                val w = when (LocalPrefs.paper(ctx)) { "80" -> 576; "48" -> 320; else -> 384 }
                val t = receiptText(ctx, "مولدة بلس", "اسم تجريبي", "24,000 د.ع", "12/2026", 1, 3, 8000, 0,
                    boardName = "بورد تجريبي", typeName = "اشتراك افتراضي")
                preview = renderReceipt(ctx, t, STATEMENT_URL + "00000000-0000-0000-0000-000000000000", w)
            }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(25.dp)) { Text("معاينة الوصل") }
            if (status.isNotEmpty()) Text(status, fontSize = 13.sp)
            Spacer(Modifier.height(16.dp))
        }
    }
    preview?.let { bm ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { preview = null }) {
            Column(Modifier.fillMaxWidth().heightIn(max = 640.dp).background(androidx.compose.ui.graphics.Color.White, RoundedCornerShape(12.dp)).padding(8.dp)) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    androidx.compose.foundation.Image(bm.asImageBitmap(), null, Modifier.fillMaxWidth(), contentScale = androidx.compose.ui.layout.ContentScale.FillWidth)
                }
                TextButton({ preview = null }, Modifier.fillMaxWidth()) { Text("إغلاق") }
            }
        }
    }
    if (sheet == "via") ChoiceSheet("طباعة عن طريق", listOf("bt" to "بلوتوث", "usb" to "USB (قريباً)", "wifi" to "Wifi (قريباً)"), "bt",
        { sheet = "" }, { sheet = "" })
    if (sheet == "paper") ChoiceSheet("حجم الورق", listOf("80" to "80mm", "58" to "58mm", "48" to "48mm"), paper,
        { paper = it; LocalPrefs.setPaper(ctx, it); sheet = "" }, { sheet = "" })
}

@Composable
fun ReceiptDesignPage(onBack: () -> Unit) {
    val ctx = LocalContext.current
    BackHandler { onBack() }
    val keys = listOf("board" to "كتابة اسم البورد", "fuse" to "كتابة اسم الفيز", "gen" to "كتابة اسم المولدة", "amount" to "المبلغ الكلي", "debt" to "الديون المستحقة", "serial" to "رقم الجوزة", "house" to "رقم الدار",
        "type" to "نوع الاشتراك", "amps" to "عدد الأمبيرات", "price" to "سعر الأمبير", "paytype" to "نوع التسديد", "method" to "طريقة الدفع", "month" to "شهر التسديد", "acct" to "اسم المحاسب",
        "date" to "تاريخ التسديد", "time" to "وقت التسديد", "device" to "معرف الجهاز", "no" to "رقم الوصل", "note" to "ملاحظة ورقم الهاتف")
    val st = remember { mutableStateMapOf<String, Boolean>().apply { keys.forEach { (k, _) -> put(k, LocalPrefs.rf(ctx, k)) } } }
    var note by remember { mutableStateOf(LocalPrefs.receiptFooter(ctx)) }
    var acc by remember { mutableStateOf(LocalPrefs.accName(ctx)) }
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        PageTop("تصميم الوصل", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            BoxCard { Row { Text("لغة الوصل", Modifier.weight(1f), fontWeight = FontWeight.Bold); Text("العربية") } }
            keys.forEach { (k, l) -> CheckCard(l, st[k] == true) { st[k] = it } }
            OutlinedTextField(acc, { acc = it }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), singleLine = true, label = { Text("اسم المحاسب") })
            OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), minLines = 2, label = { Text("الملاحظة") })
        }
        Spacer(Modifier.height(8.dp))
        SaveButton {
            keys.forEach { (k, _) -> LocalPrefs.setRf(ctx, k, st[k] == true) }
            LocalPrefs.setReceiptFooter(ctx, note); LocalPrefs.setAccName(ctx, acc.trim()); onBack()
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
fun OtherSettingsPage(onBack: () -> Unit) {
    val ctx = LocalContext.current
    BackHandler { onBack() }
    var credNet by remember { mutableStateOf(LocalPrefs.creditNet(ctx)) }
    var auto by remember { mutableStateOf(LocalPrefs.autoSync(ctx)) }
    var wa by remember { mutableStateOf(LocalPrefs.waOn(ctx)) }
    var guard by remember { mutableStateOf(LocalPrefs.guardOn(ctx)) }
    var autoPr by remember { mutableStateOf(LocalPrefs.autoPrint(ctx)) }
    var tpl by remember { mutableStateOf(LocalPrefs.template(ctx)) }
    var waPay by remember { mutableStateOf(LocalPrefs.waAfterPay(ctx)) }
    var payTpl by remember { mutableStateOf(LocalPrefs.payTemplate(ctx)) }
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        PageTop("اعدادات اخرى", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CheckCard("مزامنة تلقائية", auto) { auto = it }
            CheckCard("تفعيل إرسال رسالة على الوتساب", wa) { wa = it }
            CheckCard("طلب البصمة عند الحذف الحرج", guard) { guard = it }
            CheckCard("طباعة الوصل تلقائياً بعد التسديد", autoPr) { autoPr = it }
            CheckCard("حساب الرصيد من الدين", credNet) { credNet = it }
            Text("عند التفعيل يُخصم رصيد المشترك من دينه تلقائياً. دفتر الرصيد يبقى محفوظاً كما هو، وعند الإطفاء يعود الحساب إلى وضعه السابق دون أي تغيير في البيانات.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("رسالة الوتساب", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
            Text("استخدم {الاسم} و{المبلغ} و{الشهر} وسيتم استبدالها تلقائياً.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(tpl, { tpl = it }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), minLines = 3)
            CheckCard("فتح رسالة وتساب جاهزة بعد كل تسديد", waPay) { waPay = it }
            Text("رسالة ما بعد التسديد", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
            Text("استخدم {الاسم} و{المبلغ} و{الشهر} و{المتبقي}. تُفتح الرسالة جاهزة ولك أن تضغط إرسال.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(payTpl, { payTpl = it }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), minLines = 3)
        }
        Spacer(Modifier.height(8.dp))
        SaveButton {
            LocalPrefs.setCreditNet(ctx, credNet); LocalPrefs.setAutoSync(ctx, auto); LocalPrefs.setWaOn(ctx, wa); LocalPrefs.setGuard(ctx, guard); LocalPrefs.setAutoPrint(ctx, autoPr)
            LocalPrefs.setTemplate(ctx, tpl.ifBlank { LocalPrefs.DEFAULT_TEMPLATE })
            LocalPrefs.setWaAfterPay(ctx, waPay); LocalPrefs.setPayTemplate(ctx, payTpl.ifBlank { LocalPrefs.DEFAULT_PAY_TEMPLATE }); onBack()
        }
        Spacer(Modifier.height(12.dp))
    }
}

private val Days = listOf("الأحد", "الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت")

@Composable
fun LogPage(onBack: () -> Unit) {
    val ctx = LocalContext.current
    BackHandler { onBack() }
    val rows = remember { ActLog.all(ctx) }
    val groups = remember(rows) {
        rows.groupBy { (t, _) ->
            val c = Calendar.getInstance().apply { timeInMillis = t }
            Days[c.get(Calendar.DAY_OF_WEEK) - 1] + " - " + String.format(java.util.Locale.US, "%04d/%02d/%02d",
                c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
        }.toList()
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        PageTop("سجل الحركات", onBack)
        if (rows.isEmpty()) Text("لا توجد عمليات مسجلة بعد", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
            groups.forEach { (day, list) ->
                item(key = "h$day") { Text(day, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(top = 8.dp)) }
                items(list, key = { "l${it.first}${it.second}" }) { (t, x) ->
                    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("📱", fontSize = 24.sp); Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(x, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                val c = Calendar.getInstance().apply { timeInMillis = t }
                                Text(String.format(java.util.Locale.US, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)),
                                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LicensePage(s: Screen.Home, onBack: () -> Unit, onRefresh: () -> Unit) {
    BackHandler { onBack() }
    val p = s.profile
    fun d(t: Long) = java.text.SimpleDateFormat("yyyy/MM/dd", java.util.Locale.US).format(java.util.Date(t))
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        PageTop("تفاصيل اشتراك النظام", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BoxCard {
                Text(if (s.license.plan == "trial") "فترة التجربة المجانية" else "اشتراكك فعّال", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text("المتبقي ${s.license.daysLeft()} يوماً", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            }
            BoxCard {
                val place = listOfNotNull(p?.governorate?.takeIf { it.isNotBlank() && it != "—" }, p?.area?.takeIf { it.isNotBlank() }).joinToString(" - ")
                listOf("اسم المولدة" to (LocalPrefs.gen(LocalContext.current).ifBlank { p?.generatorName ?: "" }),
                    "المكان" to place, "صاحب المولدة" to (p?.ownerName ?: ""),
                    "تاريخ الانتهاء" to d(s.license.expiresAt), "تاريخ التفعيل" to d(s.license.startsAt)).forEach { (k, v) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text(k, Modifier.weight(0.4f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(v.ifBlank { "—" }, Modifier.weight(0.6f), fontWeight = FontWeight.Bold)
                    }
                }
            }
            Text("للتجديد تواصل معنا:", fontWeight = FontWeight.Bold)
            ContactButtons(s.settings)
            OutlinedButton(onRefresh, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(25.dp)) { Text("تحديث") }
            Spacer(Modifier.height(16.dp))
        }
    }
}


@Composable
fun FontPage(onBack: () -> Unit) {
    val ctx = LocalContext.current
    BackHandler { onBack() }
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        PageTop("الخط", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("معاينة", fontWeight = FontWeight.Bold)
                    Text("مولدة بلس - إدارة المشتركين والتسديد بسهولة", fontSize = 18.sp)
                    Text("المبلغ: 1,250,000 د.ع  ·  الأمبير: 12", fontSize = 15.sp)
                }
            }
            Text("حجم الخط: ${(FontState.scale * 100).toInt()}%", fontWeight = FontWeight.Bold)
            Slider(FontState.scale, { FontState.scale = (Math.round(it * 20) / 20f); FontState.save(ctx) },
                valueRange = 0.8f..1.5f, steps = 13)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("خط عريض", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                Switch(FontState.bold, { FontState.bold = it; FontState.save(ctx) })
            }
            Text("نوع الخط", fontWeight = FontWeight.Bold)
            FontState.families.forEach { (k, label) ->
                Card(Modifier.fillMaxWidth().clickable { FontState.family = k; FontState.save(ctx) }, shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = if (FontState.family == k) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(FontState.family == k, { FontState.family = k; FontState.save(ctx) })
                        Text(label, fontSize = 16.sp)
                    }
                }
            }
            OutlinedButton({ FontState.reset(ctx) }, Modifier.fillMaxWidth()) { Text("إعادة الخط للوضع الافتراضي") }
            Spacer(Modifier.height(12.dp))
        }
    }
}
