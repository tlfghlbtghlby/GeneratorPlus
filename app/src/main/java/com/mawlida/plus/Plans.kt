package com.mawlida.plus

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import java.util.UUID

@Composable
fun ActionCard(icon: String, title: String, sub: String, button: String = "التفاصيل", danger: Boolean = false, struck: Boolean = false, note: String = "", onDetails: () -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(16.dp), color = if (danger) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.size(52.dp)) {
                Box(contentAlignment = Alignment.Center) { Text(icon, fontSize = 24.sp) }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                val deco = if (struck) androidx.compose.ui.text.style.TextDecoration.LineThrough else androidx.compose.ui.text.style.TextDecoration.None
                Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, textDecoration = deco)
                Text(sub, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textDecoration = deco)
                if (note.isNotBlank()) Text(note, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
            }
            Button(onDetails, shape = RoundedCornerShape(18.dp), contentPadding = PaddingValues(horizontal = 22.dp, vertical = 14.dp)) {
                Text(button, fontSize = 15.sp)
            }
        }
    }
}

@Composable
fun PageTop(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onBack) { Text("→", fontSize = 26.sp) }
        Text(title, Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold)
        actions()
    }
}

/** Subscriptions (mode "types") and amp pricing (mode "prices"). Every subscription automatically appears in the pricing list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlansPage(mode: String, b: Book, dao: AppDao, scope: CoroutineScope, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var view by remember { mutableStateOf("list") } // list | detail | members | move
    var curId by remember { mutableStateOf("") }
    var priceId by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var editSub by remember { mutableStateOf<SubscriberE?>(null) }
    val cur = b.types.firstOrNull { it.id == curId }
    val membersOf = { t: SubTypeE -> b.subs.filter { it.typeId == t.id } }
    BackHandler { if (view == "list") onBack() else view = if (view == "detail" || view == "addprice") "list" else "detail" }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        when {
            view == "list" -> {
                PageTop(if (mode == "prices") "تسعيرة الأمبير" else "الاشتراكات", onBack)
                if (mode == "prices") Text("سعر الأمبير الواحد لكل اشتراك. أي اشتراك جديد يظهر هنا تلقائياً لتحدد سعره.",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(b.types, key = { it.id }) { t ->
                        ActionCard("🧩", if (mode == "prices") t.name else t.name,
                            if (mode == "prices") "${b.prices.count { it.typeId == t.id } + if (t.ampPrice > 0) 1 else 0} تسعيرة"
                            else "${membersOf(t).size} مشترك") { curId = t.id; view = "detail" }
                    }
                }
                if (mode == "prices") Button({ view = "addprice"; curId = "" }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(28.dp)) {
                    Text("إضافة تسعيرة", fontSize = 17.sp)
                }
                if (mode == "types") Button({ adding = true }, Modifier.fillMaxWidth().height(54.dp).padding(bottom = 0.dp), shape = RoundedCornerShape(28.dp)) {
                    Text("إضافة اشتراك", fontSize = 17.sp)
                }
                Spacer(Modifier.height(12.dp))
            }
            view == "addprice" -> {
                var price by remember { mutableStateOf("") }
                var mm by remember { mutableStateOf(currentMonth().substring(5, 7).toInt()) }
                var yy by remember { mutableStateOf(currentMonth().substring(0, 4).toInt()) }
                var dd by remember { mutableStateOf(java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_MONTH)) }
                var tid by remember { mutableStateOf(curId.ifEmpty { b.types.firstOrNull()?.id ?: "" }) }
                var err by remember { mutableStateOf("") }
                PageTop("إضافة تسعيرة", { view = if (curId.isEmpty()) "list" else "detail" })
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("سعر الأمبير", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    OutlinedTextField(price, { price = it.filter { c -> c.isDigit() }.take(9) }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                        placeholder = { Text("سعر الأمبير") }, singleLine = true, leadingIcon = { Text("＄") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    Text("شهر التسعيرة", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        var m1 by remember { mutableStateOf(false) }; var m2 by remember { mutableStateOf(false) }
                        Box(Modifier.weight(1f)) {
                            OutlinedButton({ m1 = true }, Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(16.dp)) { Text("الشهر: $mm") }
                            DropdownMenu(m1, { m1 = false }) { (1..12).forEach { x -> DropdownMenuItem(text = { Text("$x") }, onClick = { mm = x; m1 = false }) } }
                        }
                        Box(Modifier.weight(1f)) {
                            OutlinedButton({ m2 = true }, Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(16.dp)) { Text("السنة: $yy") }
                            DropdownMenu(m2, { m2 = false }) {
                                val y0 = currentMonth().substring(0, 4).toInt()
                                (y0 - 2..y0 + 1).forEach { x -> DropdownMenuItem(text = { Text("$x") }, onClick = { yy = x; m2 = false }) }
                            }
                        }
                    }
                    var m4 by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton({ m4 = true }, Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(16.dp)) { Text("اليوم: $dd") }
                        DropdownMenu(m4, { m4 = false }) { (1..31).forEach { x -> DropdownMenuItem(text = { Text("$x") }, onClick = { dd = x; m4 = false }) } }
                    }
                    Text("الاشتراك", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    var m3 by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton({ m3 = true }, Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(16.dp)) {
                            Text(b.types.firstOrNull { it.id == tid }?.name ?: "الاشتراكات"); Spacer(Modifier.weight(1f)); Text("▾")
                        }
                        DropdownMenu(m3, { m3 = false }) { b.types.forEach { t -> DropdownMenuItem(text = { Text(t.name) }, onClick = { tid = t.id; m3 = false }) } }
                    }
                    if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error)
                }
                Button({
                    val pr = price.toLongOrNull()
                    if (pr == null || pr <= 0) { err = "اكتب سعر الأمبير"; return@Button }
                    if (tid.isEmpty()) { err = "اختر الاشتراك"; return@Button }
                    val key = String.format(java.util.Locale.US, "%04d-%02d-%02d", yy, mm, minOf(dd, 28 + (if (mm in listOf(1,3,5,7,8,10,12)) 3 else if (mm == 2) 0 else 2)))
                    scope.launch {
                        val now = System.currentTimeMillis()
                        dao.put(AmpPriceE(UUID.randomUUID().toString(), tid, key, pr, now, null, true))
                    }
                    ActLog.add(ctx, "إضافة تسعيرة ${money(pr)} لشهر $key")
                    curId = tid; view = "detail"
                }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(28.dp)) { Text("إضافة", fontSize = 17.sp) }
                Spacer(Modifier.height(12.dp))
            }
            cur == null -> view = "list"
            view == "detail" && mode == "prices" -> {
                PageTop(cur.name, { view = "list" })
                val rows = b.prices.filter { it.typeId == cur.id }
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                    if (cur.ampPrice > 0) item { ActionCard("＄", "السعر الأساسي", money(cur.ampPrice)) { view = "editbase" } }
                    items(rows, key = { it.id }) { r ->
                        ActionCard("＄", (if (r.month.length >= 10) r.month.substring(8, 10).toInt().toString() + "/" else "") + r.month.substring(5, 7).toInt().toString() + "/" + r.month.substring(0, 4), money(r.price)) { priceId = r.id; view = "editprice" }
                    }
                }
                Button({ view = "addprice" }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(28.dp)) { Text("إضافة تسعيرة", fontSize = 17.sp) }
                Spacer(Modifier.height(12.dp))
            }
            view == "editbase" -> {
                PageTop("السعر الأساسي", { view = "detail" })
                var price by remember(cur.id) { mutableStateOf(cur.ampPrice.toString()) }
                OutlinedTextField(price, { price = it.filter { c -> c.isDigit() }.take(9) }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                    label = { Text("سعر الأمبير الواحد (د.ع)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Text("يُستخدم للأشهر التي لا توجد لها تسعيرة محددة.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp))
                Spacer(Modifier.weight(1f))
                Button({
                    scope.launch { dao.put(cur.copy(ampPrice = price.toLongOrNull() ?: 0L, updatedAt = System.currentTimeMillis(), dirty = true, attempts = 0)) }
                    view = "detail"
                }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(28.dp)) { Text("حفظ التغييرات", fontSize = 17.sp) }
                Spacer(Modifier.height(12.dp))
            }
            view == "editprice" -> {
                val r = b.prices.firstOrNull { it.id == priceId }
                if (r == null) { view = "detail" } else {
                    PageTop((if (r.month.length >= 10) r.month.substring(8, 10).toInt().toString() + "/" else "") + r.month.substring(5, 7).toInt().toString() + "/" + r.month.substring(0, 4), { view = "detail" })
                    var price by remember(r.id) { mutableStateOf(r.price.toString()) }
                    OutlinedTextField(price, { price = it.filter { c -> c.isDigit() }.take(9) }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                        label = { Text("سعر الأمبير الواحد (د.ع)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    Spacer(Modifier.weight(1f))
                    Button({
                        val pr = price.toLongOrNull() ?: 0L
                        if (pr > 0) scope.launch { dao.put(r.copy(price = pr, updatedAt = System.currentTimeMillis(), dirty = true, attempts = 0)) }
                        view = "detail"
                    }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(28.dp)) { Text("حفظ التغييرات", fontSize = 17.sp) }
                    TextButton({ guard(ctx, "حذف تسعيرة") { scope.launch { dao.deleteAmp(r.id, System.currentTimeMillis()) }; ActLog.add(ctx, "حذف تسعيرة ${r.month}") }; view = "detail" },
                        Modifier.fillMaxWidth()) { Text("حذف التسعيرة", color = MaterialTheme.colorScheme.error) }
                }
            }
            view == "detail" -> {
                PageTop(cur.name, { view = "list" })
                var name by remember(cur.id) { mutableStateOf(cur.name) }
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                    label = { Text("اسم الاشتراك") }, singleLine = true)
                Spacer(Modifier.weight(1f))
                OutlinedButton({ view = "members" }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(28.dp)) { Text("عرض مشتركين الاشتراك", fontSize = 16.sp) }
                Spacer(Modifier.height(10.dp))
                OutlinedButton({ view = "move" }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(28.dp)) { Text("نقل المشتركين", fontSize = 16.sp) }
                Spacer(Modifier.height(10.dp))
                Button({
                    if (name.isNotBlank()) scope.launch { dao.put(cur.copy(name = name.trim(), updatedAt = System.currentTimeMillis(), dirty = true, attempts = 0)) }
                    view = "list"
                }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(28.dp)) { Text("حفظ التغييرات", fontSize = 17.sp) }
                val n = membersOf(cur).size
                TextButton({
                    if (n > 0) android.widget.Toast.makeText(ctx, "انقل مشتركي هذا الاشتراك أولاً", android.widget.Toast.LENGTH_SHORT).show()
                    else guard(ctx, "حذف اشتراك") { scope.launch { dao.deleteType(cur.id, System.currentTimeMillis()) }; ActLog.add(ctx, "حذف اشتراك: ${cur.name}"); view = "list" }
                }, Modifier.fillMaxWidth()) { Text("حذف الاشتراك", color = MaterialTheme.colorScheme.error) }
            }
            view == "members" -> {
                PageTop(cur.name, { view = "detail" })
                val ms = membersOf(cur)
                if (ms.isEmpty()) Text("لا يوجد مشتركون في هذا الاشتراك", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(ms, key = { it.id }) { s -> ActionCard("👤", s.name, "${s.amps} أمبير") { editSub = s } }
                }
            }
            view == "move" -> {
                var q by remember { mutableStateOf("") }
                var picked by remember { mutableStateOf(setOf<String>()) }
                var target by remember { mutableStateOf<SubTypeE?>(null) }
                var menu by remember { mutableStateOf(false) }
                PageTop("نقل المشتركين", { view = "detail" })
                Text(cur.name, Modifier.padding(start = 12.dp, bottom = 6.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(20.dp),
                    placeholder = { Text("ابحث بالاسم أو رقم الجوزة...") }, leadingIcon = { Text("🔍") })
                val list = membersOf(cur).filter { q.isBlank() || it.name.contains(q, true) || it.serial.toString() == q.trim() }
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ picked = if (picked.size == list.size) emptySet() else list.map { it.id }.toSet() }) { Text("اختيار الكل") }
                    Spacer(Modifier.weight(1f))
                    Text("${picked.size} محدد", fontWeight = FontWeight.Bold)
                }
                HorizontalDivider()
                LazyColumn(Modifier.weight(1f)) {
                    items(list, key = { it.id }) { s ->
                        Row(Modifier.fillMaxWidth().clickable { picked = if (s.id in picked) picked - s.id else picked + s.id }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(s.id in picked, { picked = if (it) picked + s.id else picked - s.id })
                            Text("#${s.serial}", Modifier.padding(horizontal = 8.dp), fontWeight = FontWeight.Bold)
                            Text(s.name, Modifier.weight(1f))
                            Text("${s.amps} أمبير")
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    }
                }
                Box {
                    OutlinedButton({ menu = true }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(28.dp)) {
                        Text(target?.let { "نقل إلى: ${it.name}" } ?: "اختر الاشتراك الذي سينقلون إليه")
                    }
                    DropdownMenu(menu, { menu = false }) {
                        b.types.filter { it.id != cur.id }.forEach { t -> DropdownMenuItem(text = { Text(t.name) }, onClick = { target = t; menu = false }) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Button({
                    val tt = target ?: return@Button
                    scope.launch {
                        val now = System.currentTimeMillis()
                        b.subs.filter { it.id in picked }.forEach { dao.put(it.copy(typeId = tt.id, updatedAt = now, dirty = true, attempts = 0)) }
                        ActLog.add(ctx, "نقل ${picked.size} مشترك إلى ${tt.name}")
                    }
                    view = "detail"
                }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(28.dp), enabled = picked.isNotEmpty() && target != null) {
                    Text("نقل المشتركين", fontSize = 17.sp)
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (adding) {
        var name by remember { mutableStateOf("") }
        ModalBottomSheet({ adding = false }) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
                Text("إضافة اشتراك", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterHorizontally))
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                    label = { Text("اسم الاشتراك") }, singleLine = true)
                Spacer(Modifier.height(16.dp))
                Button({
                    if (name.isNotBlank()) {
                        scope.launch { dao.put(SubTypeE(UUID.randomUUID().toString(), name.trim(), 0, System.currentTimeMillis(), null, true)) }
                        adding = false
                    }
                }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(28.dp)) { Text("إضافة", fontSize = 17.sp) }
            }
        }
    }
    editSub?.let { cur2 ->
        SubscriberDialog(cur2, b.types, onClose = { editSub = null },
            onDelete = { guard(ctx, "حذف مشترك") { scope.launch { dao.deleteSubscriber(cur2.id, System.currentTimeMillis()) } }; editSub = null }
        ) { name, phone, amps, typeId, note ->
            scope.launch { dao.put(cur2.copy(name = name, phone = phone, amps = amps, typeId = typeId, note = note,
                updatedAt = System.currentTimeMillis(), dirty = true, attempts = 0)) }
            editSub = null
        }
    }
}
