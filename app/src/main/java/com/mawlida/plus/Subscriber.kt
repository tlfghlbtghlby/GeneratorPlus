package com.mawlida.plus

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.UUID

private fun showDate(m: String) = dayLabel(m)

@Composable
private fun InfoRow(icon: String, k: String, v: String, valueColor: Color = Color.Unspecified) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f), modifier = Modifier.size(42.dp)) {
            Box(contentAlignment = Alignment.Center) { Text(icon, fontSize = 19.sp) }
        }
        Spacer(Modifier.width(12.dp))
        Text("$k:", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Spacer(Modifier.width(8.dp))
        Text(v, Modifier.weight(1f), fontSize = 15.sp, color = valueColor)
    }
}

private fun qrBitmap(text: String, side: Int): android.graphics.Bitmap {
    val m = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, side, side,
        mapOf(com.google.zxing.EncodeHintType.MARGIN to 1))
    val bmp = android.graphics.Bitmap.createBitmap(side, side, android.graphics.Bitmap.Config.RGB_565)
    for (x in 0 until side) for (y in 0 until side) bmp.setPixel(x, y, if (m.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    return bmp
}

@Composable
private fun DateSelect(day: Int, month: Int, year: Int, onChange: (Int, Int, Int) -> Unit) {
    val y0 = Calendar.getInstance().get(Calendar.YEAR)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Triple("اليوم", day, (1..31).toList()), Triple("الشهر", month, (1..12).toList()), Triple("السنة", year, ((y0 - 6)..(y0 + 1)).toList().reversed()))
            .forEachIndexed { i, (label, cur, opts) ->
                var open by remember { mutableStateOf(false) }
                Box(Modifier.weight(1f)) {
                    OutlinedButton({ open = true }, Modifier.fillMaxWidth().height(60.dp), shape = RoundedCornerShape(18.dp)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("$cur", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    DropdownMenu(open, { open = false }) {
                        opts.forEach { o -> DropdownMenuItem(text = { Text("$o") }, onClick = {
                            open = false
                            onChange(if (i == 0) o else day, if (i == 1) o else month, if (i == 2) o else year)
                        }) }
                    }
                }
            }
    }
}

/** Subscriber info: details, debts (every pricing is its own charge), and payment history. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubscriberPage(b: Book, id: String, dao: AppDao, scope: CoroutineScope, readOnly: Boolean, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val s = b.subs.firstOrNull { it.id == id } ?: run { onBack(); return }
    var editing by remember { mutableStateOf(false) }
    var qr by remember { mutableStateOf(false) }
    var payFor by remember { mutableStateOf<DebtRow?>(null) }
    var debtOpt by remember { mutableStateOf<DebtRow?>(null) }
    var addDebt by remember { mutableStateOf(false) }
    var creditOp by remember { mutableStateOf<String?>(null) }
    var multiPay by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<PaymentE?>(null) }
    var adjust by remember { mutableStateOf<PaymentE?>(null) }
    var showGone by remember { mutableStateOf(false) }
    if (editing) { SubscriberFormPage(s, b, dao, scope, { editing = false }, { onBack() }); return }
    BackHandler { onBack() }
    val allCharges = b.charges(s)
    val debts = allCharges.filter { it.left > 0 }
    val cancelled by dao.deletedPayments().collectAsState(initial = emptyList())
    val myCancelled = cancelled.filter { it.subscriberId == s.id }
    val myPays = (b.pays + b.waives).filter { it.subscriberId == s.id }.sortedByDescending { it.createdAt }
    val type = b.types.firstOrNull { it.id == s.typeId }
    val date = java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.US).format(java.util.Date(s.createdAt))
    val link = if (s.token.isNotEmpty()) STATEMENT_URL + s.token else ""

    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        PageTop("معلومات المشترك", onBack, actions = {
            if (!readOnly || Me.can("editsub")) TextButton({ editing = true }) { Text("✏️", fontSize = 21.sp) }
            if (link.isNotEmpty()) TextButton({ qr = true }) { Text("▦", fontSize = 24.sp) }
        })
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
            item {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.padding(16.dp)) {
                        InfoRow("👤", "اسم المشترك", s.name)
                        b.boards.firstOrNull { it.id == s.boardId }?.let { InfoRow("🔌", "البورد", it.name) }
                        b.fuses.firstOrNull { it.id == s.fuseId }?.let { InfoRow("🔋", "الفيز", it.name) }
                        InfoRow("#", "رقم الجوزة", s.serial.toString())
                        if (s.houseNumber.isNotBlank()) InfoRow("🏠", "رقم الدار", s.houseNumber)
                        InfoRow("⚡", "عدد الامبيرات", if (s.giftAmps > 0) "${s.amps} + ${s.giftAmps} هدية" else s.amps.toString())
                        if (s.isFree) InfoRow("🆓", "نوع الاشتراك", "مجاني")
                        if (s.fixedAmount > 0) InfoRow("💵", "مبلغ شهري ثابت", money(s.fixedAmount))
                        InfoRow("🧩", "الاشتراك", type?.name ?: "—")
                        if (s.phone.isNotBlank() && Me.can("phones")) InfoRow("📞", "الهاتف", s.phone)
                        InfoRow("📋", "حالة الاشتراك", "مفعل", Color(0xFF4CAF50))
                        InfoRow("📅", "تاريخ الاشتراك", date)
                        if (plainNote(s.note).isNotBlank()) InfoRow("📝", "ملاحظة", plainNote(s.note))
                        if (s.phone.isNotBlank() && LocalPrefs.waOn(ctx) && Me.can("wa") && Me.can("phones")) {
                            Spacer(Modifier.height(10.dp))
                            Button({ openLink(ctx, waLink(s.phone, reminderText(ctx, s.name, money(b.debtTotal(s)), monthLabel(b.month)))) },
                                Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(27.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF25D366), contentColor = Color.White)) {
                                Text("ارسال رسالة على الوتساب", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
            item {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f), modifier = Modifier.size(48.dp)) {
                            Box(contentAlignment = Alignment.Center) { Text("👛", fontSize = 22.sp) }
                        }
                        Spacer(Modifier.width(12.dp))
                        Text("الرصيد", Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)) {
                            Text(money(b.balanceOf(s)), Modifier.padding(horizontal = 16.dp, vertical = 12.dp), fontWeight = FontWeight.Bold)
                        }
                    }
                    if (!readOnly && Me.can("pay") && b.balanceOf(s) > 0) Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton({ creditOp = "out" }, shape = RoundedCornerShape(22.dp)) { Text("سحب من الرصيد") }
                        if (!b.creditNet && autoFrom(s.note) != null && b.creditLedger(s) > 0 && b.debtTotal(s) > 0) OutlinedButton({ creditOp = "use" }, shape = RoundedCornerShape(22.dp)) { Text("تسديد من الرصيد") }
                    }
                    val ledger = b.ledgerOf(s)
                    if (ledger.isNotEmpty()) {
                        Text("سجل الرصيد", Modifier.padding(top = 10.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        ledger.take(12).forEach { p ->
                            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(ymdOf(p.createdAt) + " · " + (p.note.removePrefix(CREDIT_OUT).removePrefix(CREDIT_MARK).trim().ifEmpty { "رصيد" }), Modifier.weight(1f), fontSize = 13.sp)
                                Text((if (p.creditSigned < 0) "−" else "+") + money(p.amount), fontWeight = FontWeight.Bold, fontSize = 13.sp,
                                    color = if (p.creditSigned < 0) androidx.compose.ui.graphics.Color(0xFFC0392B) else androidx.compose.ui.graphics.Color(0xFF2E7D32))
                            }
                        }
                    }
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("سجل المستحقات", Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    if (debts.size >= 2 && Me.can("pay")) {
                        OutlinedButton({ multiPay = true }, shape = RoundedCornerShape(22.dp)) { Text("تسديد متعدد") }
                        Spacer(Modifier.width(6.dp))
                    }
                    if (!readOnly) OutlinedButton({ addDebt = true }, shape = RoundedCornerShape(22.dp)) { Text("اضافة دين") }
                }
            }
            if (debts.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(shape = CircleShape, color = Color(0xFF4CAF50), modifier = Modifier.size(52.dp)) {
                        Box(contentAlignment = Alignment.Center) { Text("✓", fontSize = 28.sp, color = Color.White) }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("لا توجد ديون! رائع!", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("لا توجد اي ديون مستحقة لهذا المشترك", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(debts, key = { "d" + it.month + it.due + (it.manualId ?: "") }) { d ->
                ActionCard(if (d.manualId != null) "✍" else "📅", showDate(d.month),
                    "المتبقي ${money(d.left)}" + (if (d.paid > 0) " • مسدد ${money(d.paid)}" else "") + (if (d.note.isNotBlank()) " • ${d.note}" else ""),
                    button = "تسديد", danger = true) {
                    // Paying follows the "pay" permission only; editing/adding debts stays owner-only.
                    if (d.manualId != null && !readOnly) debtOpt = d else if (Me.can("pay")) payFor = d
                }
            }
            val gone = b.removedFor(s)
            if (gone.isNotEmpty()) {
                item {
                    OutlinedButton({ showGone = !showGone }, Modifier.fillMaxWidth()) {
                        Text((if (showGone) "إخفاء" else "عرض") + " التسعيرات المحذوفة (${gone.size})")
                    }
                }
                if (showGone) items(gone, key = { "g" + it.month + it.due }) { d ->
                    ActionCard("🗑", showDate(d.month), "المبلغ ${money(d.due)}", button = "محذوفة", struck = true, note = "تم حذفها من قبل المالك") { }
                }
            }
            item { Spacer(Modifier.height(4.dp)); Text("سجل التسديد", fontWeight = FontWeight.Bold, fontSize = 18.sp) }
            if (myPays.isEmpty()) item { Text("لا توجد دفعات بعد", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            val goneMonths = b.removedMonths(s)
            items(myPays, key = { "p" + it.id }) { p ->
                val dead = p.month.take(7) in goneMonths
                ActionCard(if (p.isWaive) "⊘" else "✓", (if (p.isWaive) "إعفاء " else "") + money(p.amount), showDate(p.month) + if (p.isWaive) " • " + p.note.removePrefix(WAIVE_MARK).trim() else "",
                    struck = dead, note = if (dead) "حُذفت تسعيرة هذا الشهر من قبل المالك، والمبلغ محسوب في رصيده" else "") { detail = p }
            }
            if (myCancelled.isNotEmpty()) {
                item { Spacer(Modifier.height(4.dp)); Text("الوصولات الملغية", fontWeight = FontWeight.Bold, fontSize = 18.sp) }
                items(myCancelled, key = { "x" + it.id }) { p -> ActionCard("✕", money(p.amount), showDate(p.month)) { detail = p } }
            }
        }
    }

    if (qr && link.isNotEmpty()) ModalBottomSheet(onDismissRequest = { qr = false }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("QR Code", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            val bmp = remember(link) { qrBitmap(link, 520) }
            Surface(shape = RoundedCornerShape(16.dp), color = Color.White) {
                Image(bmp.asImageBitmap(), null, Modifier.padding(10.dp).size(250.dp))
            }
            Text(s.token, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text("امسح الكود لعرض كشف حساب المشترك ودفعاته", fontSize = 15.sp)
            OutlinedButton({
                (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                    .setPrimaryClip(android.content.ClipData.newPlainText("code", link))
                android.widget.Toast.makeText(ctx, "تم النسخ", android.widget.Toast.LENGTH_SHORT).show()
            }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(27.dp)) { Text("نسخ الكود") }
            OutlinedButton({ shareText(ctx, "رابط كشف حسابك ودفعاتك: $link") }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(27.dp)) { Text("مشاركة الرابط") }
            Button({ qr = false }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(27.dp)) { Text("اغلاق") }
        }
    }

    if (multiPay) MultiPaySheet(s, b, debts, dao, scope) { multiPay = false }

    creditOp?.let { mode ->
        ModalBottomSheet(onDismissRequest = { creditOp = null }) {
            val max = if (mode == "use") minOf(b.balanceOf(s), b.debtTotal(s)) else b.balanceOf(s)
            var amount by remember { mutableStateOf(max.toString()) }
            var err by remember { mutableStateOf("") }
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text((if (mode == "use") "تسديد من الرصيد" else "سحب من الرصيد") + " — ${s.name}", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text((if (mode == "use") "يُخصم المبلغ من الرصيد ويُسدَّد به أقدم دين، ولا يُحسب كنقد جديد." else "يُخصم المبلغ من الرصيد عند إعطائه نقداً للمشترك.") + " الحد الأعلى ${money(max)}.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(amount, { amount = it.filter { c -> c.isDigit() }.take(10) }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                    label = { Text("المبلغ") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error)
                Button({
                    val a = amount.toLongOrNull()
                    if (a == null || a <= 0) { err = "اكتب المبلغ"; return@Button }
                    if (a > max) { err = "المبلغ أكبر من المتاح: ${money(max)}"; return@Button }
                    val t = System.currentTimeMillis()
                    scope.launch {
                        if (mode == "use") dao.put(PaymentE(UUID.randomUUID().toString(), s.id, a, b.month, "$WAIVE_MARK تسديد من الرصيد", t + 1, t + 1, null, true, createdBy = Me.id))
                        dao.put(PaymentE(UUID.randomUUID().toString(), s.id, a, b.month, CREDIT_OUT + (if (mode == "use") " تسديد دين" else " سحب نقدي"), t, t, null, true, createdBy = Me.id))
                    }
                    ActLog.add(ctx, (if (mode == "use") "تسديد من الرصيد " else "سحب من الرصيد ") + money(a) + " — " + s.name)
                    creditOp = null
                }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(27.dp)) { Text("تأكيد", fontSize = 17.sp) }
            }
        }
    }

    if (addDebt) ModalBottomSheet(onDismissRequest = { addDebt = false }) {
        val now = Calendar.getInstance()
        var amount by remember { mutableStateOf("") }
        var note by remember { mutableStateOf("") }
        var dd by remember { mutableStateOf(now.get(Calendar.DAY_OF_MONTH)) }
        var mm by remember { mutableStateOf(now.get(Calendar.MONTH) + 1) }
        var yy by remember { mutableStateOf(now.get(Calendar.YEAR)) }
        var err by remember { mutableStateOf("") }
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("اضافة دين لـ ${s.name}", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(amount, { amount = it.filter { c -> c.isDigit() }.take(10) }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                label = { Text("مبلغ الدين") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            DateSelect(dd, mm, yy) { d, m, y -> dd = d; mm = m; yy = y }
            OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), label = { Text("ملاحظة (اختياري)") })
            if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error)
            Button({
                val a = amount.toLongOrNull()
                if (a == null || a <= 0) { err = "اكتب مبلغ الدين"; return@Button }
                val lastDay = Calendar.getInstance().apply { set(yy, mm - 1, 1) }.getActualMaximum(Calendar.DAY_OF_MONTH)
                val key = String.format(java.util.Locale.US, "%04d-%02d-%02d", yy, mm, minOf(dd, lastDay))
                scope.launch { dao.put(DebtE(UUID.randomUUID().toString(), s.id, a, key, note.trim(), System.currentTimeMillis(), null, true)) }
                ActLog.add(ctx, "اضافة دين ${money(a)} على ${s.name}")
                addDebt = false
            }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(27.dp)) { Text("اضافة", fontSize = 17.sp) }
        }
    }

    debtOpt?.let { d ->
        AlertDialog(onDismissRequest = { debtOpt = null }, title = { Text("دين ${showDate(d.month)}") },
            text = { Text("المبلغ ${money(d.due)} • المتبقي ${money(d.left)}" + if (d.note.isNotBlank()) "\n${d.note}" else "") },
            confirmButton = { TextButton({ payFor = d; debtOpt = null }) { Text("تسديد") } },
            dismissButton = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton({
                        guard(ctx, "حذف دين") { scope.launch { dao.deleteDebt(d.manualId!!, System.currentTimeMillis()) }; ActLog.add(ctx, "حذف دين ${money(d.due)}") }
                        debtOpt = null
                    }) { Text("حذف الدين", color = MaterialTheme.colorScheme.error) }
                    TextButton({ debtOpt = null }) { Text("إغلاق") }
                }
            })
    }

    payFor?.let { d ->
        PaymentDialog(s, d.left, onClose = { payFor = null }, typeName = b.typeName(s), month = d.month.take(7), ampPrice = b.priceAt(s.typeId, d.month.take(7))) { amount, note, kind, print ->
            scope.launch { detail = recordPayment(ctx, dao, b, s, d.month.take(7), d.left, amount, note, kind, print) }
            payFor = null
        }
    }

    detail?.let { p ->
        val grp = myPays.filter { it.createdAt == p.createdAt && it.subscriberId == p.subscriberId }
        val due = allCharges.firstOrNull { it.month.take(7) == p.month.take(7) && it.manualId == null }?.due ?: 0L
        val who = if (p.createdBy.isBlank() || p.createdBy == Me.owner) "المالك" else (Me.names[p.createdBy]?.takeIf { it.isNotBlank() } ?: "محاسب")
        val text = if (grp.size > 1) multiReceiptText(ctx, b, s, grp, b.debtTotal(s)) else receiptText(ctx, "مولدة+", s.name, money(p.amount), monthLabel(p.month),
            serial = s.serial, amps = s.amps, ampPrice = b.priceAt(s.typeId, p.month), debt = b.debtTotal(s), sub = s, book = b,
            at = p.createdAt, acct = who.takeIf { it != "المالك" } ?: "")
        ReceiptSheet(p, s, b.typeName(s), b.priceAt(s.typeId, p.month), due, who, canCancel = !readOnly && !Me.accountant && p.deletedAt == null,
            onCancel = {
                guard(ctx, "إلغاء وصل") { scope.launch { dao.deletePayment(p.id, System.currentTimeMillis()) }; ActLog.add(ctx, "إلغاء وصل ${money(p.amount)}") }
                detail = null
            },
            onPrint = {
                scope.launch {
                    val r = printText(ctx, text, qr = s.token.takeIf { it.isNotEmpty() }?.let { STATEMENT_URL + it })
                    android.widget.Toast.makeText(ctx, r, android.widget.Toast.LENGTH_SHORT).show()
                }
            },
            onShare = { if (s.phone.isNotBlank() && Me.can("phones")) openLink(ctx, waLink(s.phone, text)) else shareText(ctx, text) },
            onClose = { detail = null },
            locked = OldPay.locked(ctx, p),
            onAdjust = if (!readOnly && !Me.accountant && p.deletedAt == null) ({ adjust = p; detail = null }) else null)
    }
    adjust?.let { p -> AdjustPayDialog(p, s, dao, scope) { adjust = null } }
}

/** Iraqi mobile numbers: 11 digits when they start with 0, otherwise 10 digits. */
fun phoneLen(p: String) = if (p.startsWith("0")) 11 else 10
const val PHONE_RULE = "رقم الهاتف يجب أن يكون 11 رقماً إذا بدأ بصفر، أو 10 أرقام إذا لم يبدأ بصفر"

@Composable
private fun FormField(value: String, onChange: (String) -> Unit, label: String, icon: String, number: Boolean = false,
                      max: Int = 100, lines: Int = 1, counter: Boolean = false, phone: Boolean = false) {
    val lim = if (phone) phoneLen(value) else max
    OutlinedTextField(value, { onChange(if (phone) it.filter { c -> c.isDigit() }.let { d -> d.take(phoneLen(d)) } else if (number) it.filter { c -> c.isDigit() }.take(max) else it.take(max)) },
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), label = { Text(label) },
        leadingIcon = { Text(icon, fontSize = 20.sp) }, singleLine = lines == 1, minLines = lines,
        supportingText = if (counter) ({ Text("${value.length}/$lim") }) else null,
        keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text))
}

/** Full-screen page for adding (cur == null) or editing a subscriber. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubscriberFormPage(cur: SubscriberE?, b: Book, dao: AppDao, scope: CoroutineScope, onClose: () -> Unit, onDeleted: () -> Unit = {},
                       presetBoard: String = "", presetFuse: String = "") {
    val ctx = LocalContext.current
    BackHandler { onClose() }
    val c0 = Calendar.getInstance().apply { if (cur != null) timeInMillis = cur.createdAt }
    var name by remember { mutableStateOf(cur?.name ?: "") }
    var amps by remember { mutableStateOf(cur?.amps?.toString() ?: "") }
    var serial by remember { mutableStateOf(cur?.serial?.toString() ?: "") }
    var gift by remember { mutableStateOf(cur?.giftAmps?.takeIf { it > 0 }?.toString() ?: "") }
    var free by remember { mutableStateOf(cur?.isFree ?: false) }
    var fixed by remember { mutableStateOf(cur?.fixedAmount?.takeIf { it > 0 }?.toString() ?: "") }
    var typeId by remember { mutableStateOf(cur?.typeId ?: b.types.firstOrNull()?.id ?: "") }
    var phone by remember { mutableStateOf(cur?.phone ?: "") }
    var note by remember { mutableStateOf(plainNote(cur?.note ?: "")) }
    var off by remember { mutableStateOf(cur?.let { isOff(it.note) } ?: false) }
    // billing starts in the month of the join date (stored as the 1st of that month) or in the next month (the default)
    var fromThis by remember { mutableStateOf(cur == null || c0.get(Calendar.DAY_OF_MONTH) == 1) }
    var house by remember { mutableStateOf(cur?.houseNumber ?: "") }
    var dd by remember { mutableStateOf(c0.get(Calendar.DAY_OF_MONTH)) }
    var mm by remember { mutableStateOf(c0.get(Calendar.MONTH) + 1) }
    var yy by remember { mutableStateOf(c0.get(Calendar.YEAR)) }
    var sheet by remember { mutableStateOf(false) }
    var boardId by remember { mutableStateOf(cur?.boardId ?: presetBoard) }
    var fuseId by remember { mutableStateOf(cur?.fuseId ?: presetFuse) }
    var pick by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { if (cur == null && serial.isEmpty()) serial = dao.nextSerial().toString() }
    // What a limited accountant may change: the money fields (amperes, gift, fixed amount, free, off, subscription) need the prices permission,
    // the phone number needs the phones permission, and only the boards he was given are offered.
    val moneyOk = cur == null || !Me.accountant || Me.can("prices")
    val phoneOk = cur == null || Me.can("phones")
    val boardScoped = Me.accountant && Me.boardIds.isNotEmpty()
    val allowedBoards = if (boardScoped) b.boards.filter { it.id in Me.boardIds } else b.boards

    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        PageTop(if (cur == null) "إضافة مشترك" else "تعديل المشترك", onClose)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))) {
                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(60.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(name.trim().take(1).ifEmpty { "👤" }, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimary)
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(name.ifBlank { "اسم المشترك" }, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Text((b.types.firstOrNull { it.id == typeId }?.name ?: "اختر الاشتراك") + " • ${amps.ifEmpty { "0" }} أمبير",
                            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            FormField(name, { name = it }, "اسم المشترك", "👤", max = 60)
            if (moneyOk) {
            FormField(amps, { amps = it }, "عدد الامبيرات", "⚡", number = true, max = 4)
            FormField(gift, { gift = it }, "أمبير هدية (غير محسوب بالمال)", "🎁", number = true, max = 4)
            FormField(fixed, { fixed = it }, "مبلغ شهري ثابت (بدون تسعيرة)", "💵", number = true, max = 9)
            Row(Modifier.fillMaxWidth().clickable { free = !free }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(free, { free = it }); Text("اشتراك مجاني (لا تُحسب عليه استحقاقات)", fontWeight = FontWeight.Bold)
            }
            Row(Modifier.fillMaxWidth().clickable { off = !off }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(off, { off = it }); Text("غير مفعل (يبقى في القائمة ولا يُحسب عليه ولا يدخل في الإحصائيات)", fontWeight = FontWeight.Bold)
            }
            } else Text("الأمبيرات والمبلغ الثابت والمجاني والتفعيل ونوع الاشتراك تعدّلها صلاحية الأسعار فقط.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("إذا كتبت مبلغاً ثابتاً يدفعه المشترك كل شهر نفس المبلغ بغض النظر عن التسعيرة. أمبيرات الهدية لا تُحسب عليه، لكنها تظهر في الإحصائيات ضمن العدد الحقيقي.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FormField(serial, { serial = it }, "رقم الجوزة", "#", number = true, max = 6)
            if (moneyOk) OutlinedButton({ sheet = true }, Modifier.fillMaxWidth().height(62.dp), shape = RoundedCornerShape(20.dp)) {
                Text("🧩", fontSize = 20.sp); Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("الاشتراك", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(b.types.firstOrNull { it.id == typeId }?.name ?: "اختر الاشتراك", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
                Text("▾")
            }
            if (allowedBoards.isNotEmpty()) {
                OutlinedButton({ pick = "board" }, Modifier.fillMaxWidth().height(62.dp), shape = RoundedCornerShape(20.dp)) {
                    Text("🔌", fontSize = 20.sp); Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("البورد", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(b.boards.firstOrNull { it.id == boardId }?.name ?: "بدون بورد", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                    Text("▾")
                }
                if (boardId.isNotEmpty() && b.fuses.any { it.boardId == boardId }) OutlinedButton({ pick = "fuse" }, Modifier.fillMaxWidth().height(62.dp), shape = RoundedCornerShape(20.dp)) {
                    Text("🔋", fontSize = 20.sp); Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("الفيز", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(b.fuses.firstOrNull { it.id == fuseId }?.name ?: "بدون فيز", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                    Text("▾")
                }
            }
            if (phoneOk) FormField(phone, { phone = it }, "رقم الهاتف", "📞", number = true, max = 11, counter = true, phone = true)
            Text("تاريخ الاشتراك", fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.padding(top = 4.dp))
            DateSelect(dd, mm, yy) { d, m, y -> dd = d; mm = m; yy = y }
            if (cur == null || autoFrom(cur.note) == null) {
                Text("يبدأ حساب المشترك من", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!fromThis, { fromThis = false }, { Text("الشهر القادم") }, Modifier.weight(1f))
                    FilterChip(fromThis, { fromThis = true }, { Text("هذا الشهر") }, Modifier.weight(1f))
                }
                if (fromThis) Text("يُحسب عليه من أول الشهر الذي اخترته، ويُسجَّل تاريخ اشتراكه أول ذلك الشهر.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FormField(house, { house = it }, "رقم الدار (اختياري)", "🏠", max = 30)
            FormField(note, { note = it }, "الملاحظات", "📝", max = 200, lines = 3)
            if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
            if (cur != null && !Me.accountant) TextButton({
                guard(ctx, "حذف مشترك") { scope.launch { dao.deleteSubscriber(cur.id, System.currentTimeMillis()) }; ActLog.add(ctx, "حذف مشترك: ${cur.name}"); onDeleted() }
            }, Modifier.fillMaxWidth()) { Text("حذف المشترك", color = MaterialTheme.colorScheme.error) }
            Spacer(Modifier.height(8.dp))
        }
        Spacer(Modifier.height(8.dp))
        Button({
            val a = amps.toIntOrNull() ?: 0
            val g = gift.toIntOrNull() ?: 0
            val fx = fixed.toLongOrNull() ?: 0L
            when {
                name.isBlank() -> err = "اكتب اسم المشترك"
                phoneOk && phone.isNotBlank() && phone.length != phoneLen(phone) -> err = PHONE_RULE
                boardScoped && boardId !in Me.boardIds -> err = "اختر البورد"
                a <= 0 && g <= 0 && fx <= 0 -> err = "اكتب عدد الامبيرات"
                typeId.isEmpty() -> err = "اختر الاشتراك (أضف اشتراكاً من الإعدادات أولاً)"
                else -> {
                    val lastDay = Calendar.getInstance().apply { set(yy, mm - 1, 1) }.getActualMaximum(Calendar.DAY_OF_MONTH)
                    val keepAuto = cur != null && autoFrom(cur.note) != null
                    val day = if (keepAuto) minOf(dd, lastDay) else if (fromThis) 1 else if (dd == 1) 2 else minOf(dd, lastDay)
                    val created = Calendar.getInstance().apply { set(yy, mm - 1, day, 12, 0, 0) }.timeInMillis
                    val sr = serial.toIntOrNull()
                    scope.launch {
                        val now = System.currentTimeMillis()
                        ActLog.add(ctx, (if (cur == null) "إضافة مشترك: " else "تعديل مشترك: ") + name.trim())
                        if (cur == null) dao.put(SubscriberE(UUID.randomUUID().toString(), sr ?: dao.nextSerial(), name.trim(), (if (phoneOk) phone.trim() else ""), a, typeId, withOff(note, off), created, now, null, true, boardId = boardId, fuseId = fuseId, fixedAmount = fx, giftAmps = g, isFree = free, houseNumber = house.trim()))
                        else dao.put(cur.copy(name = name.trim(), phone = if (phoneOk) phone.trim() else cur.phone, amps = a, typeId = typeId, note = withOff(note, off, cur.note),
                            serial = sr ?: cur.serial, boardId = boardId, fuseId = fuseId, fixedAmount = fx, giftAmps = g, isFree = free, houseNumber = house.trim(), createdAt = created, updatedAt = now, dirty = true, attempts = 0))
                    }
                    onClose()
                }
            }
        }, Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(28.dp)) {
            Text(if (cur == null) "إضافة" else "حفظ التغييرات", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(12.dp))
    }

    if (pick.isNotEmpty()) ModalBottomSheet(onDismissRequest = { pick = "" }) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (pick == "board") "البورد" else "الفيز", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            if (pick == "board") {
                if (!boardScoped) ActionCard("➖", "بدون بورد", "", if (boardId.isEmpty()) "✓" else "اختيار") { boardId = ""; fuseId = ""; pick = "" }
                allowedBoards.forEach { bd -> ActionCard("🔌", bd.name, "${b.subs.count { it.boardId == bd.id }} مشترك", if (bd.id == boardId) "✓" else "اختيار") { if (boardId != bd.id) fuseId = ""; boardId = bd.id; pick = "" } }
            } else {
                ActionCard("➖", "بدون فيز", "", if (fuseId.isEmpty()) "✓" else "اختيار") { fuseId = ""; pick = "" }
                b.fuses.filter { it.boardId == boardId }.forEach { fz -> ActionCard("🔋", fz.name, "${b.subs.count { it.fuseId == fz.id }} مشترك", if (fz.id == fuseId) "✓" else "اختيار") { fuseId = fz.id; pick = "" } }
            }
            Button({ pick = "" }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(27.dp)) { Text("اغلاق") }
        }
    }

    if (sheet) ModalBottomSheet(onDismissRequest = { sheet = false }) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("الاشتراك", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            b.types.forEach { t ->
                ActionCard("🧩", t.name, "${b.subs.count { it.typeId == t.id }} مشترك",
                    if (t.id == typeId) "✓" else "اختيار") { typeId = t.id; sheet = false }
            }
            Button({ sheet = false }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(27.dp)) { Text("اغلاق") }
        }
    }
}

private fun ymdOf(ms: Long): String = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(ms))
