package com.mawlida.plus

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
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
private fun PlanCard(icon: String, title: String, sub: String, onDetails: () -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.size(52.dp)) {
                Box(contentAlignment = Alignment.Center) { Text(icon, fontSize = 24.sp) }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(sub, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(onDetails, shape = RoundedCornerShape(18.dp), contentPadding = PaddingValues(horizontal = 22.dp, vertical = 14.dp)) {
                Text("التفاصيل", fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun TopBar(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onBack) { Text("→", fontSize = 26.sp) }
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    }
}

/** Subscriptions (mode "types") and amp pricing (mode "prices"). Every subscription automatically appears in the pricing list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlansPage(mode: String, b: Book, dao: AppDao, scope: CoroutineScope, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var view by remember { mutableStateOf("list") } // list | detail | members | move
    var curId by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var editSub by remember { mutableStateOf<SubscriberE?>(null) }
    val cur = b.types.firstOrNull { it.id == curId }
    val membersOf = { t: SubTypeE -> b.subs.filter { it.typeId == t.id } }
    BackHandler { if (view == "list") onBack() else view = if (view == "detail") "list" else "detail" }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        when {
            view == "list" -> {
                TopBar(if (mode == "prices") "تسعيرة الأمبير" else "الاشتراكات", onBack)
                if (mode == "prices") Text("سعر الأمبير الواحد لكل اشتراك. أي اشتراك جديد يظهر هنا تلقائياً لتحدد سعره.",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(b.types, key = { it.id }) { t ->
                        PlanCard("🧩", if (mode == "prices") t.name else t.name,
                            if (mode == "prices") (if (t.ampPrice > 0) money(t.ampPrice) + " للأمبير" else "لم يُحدد السعر بعد")
                            else "${membersOf(t).size} مشترك") { curId = t.id; view = "detail" }
                    }
                }
                if (mode == "types") Button({ adding = true }, Modifier.fillMaxWidth().height(54.dp).padding(bottom = 0.dp), shape = RoundedCornerShape(28.dp)) {
                    Text("إضافة اشتراك", fontSize = 17.sp)
                }
                Spacer(Modifier.height(12.dp))
            }
            cur == null -> view = "list"
            view == "detail" && mode == "prices" -> {
                TopBar(cur.name, { view = "list" })
                var price by remember(cur.id) { mutableStateOf(if (cur.ampPrice == 0L) "" else cur.ampPrice.toString()) }
                OutlinedTextField(price, { price = it.filter { c -> c.isDigit() }.take(9) }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                    label = { Text("سعر الأمبير الواحد (د.ع)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Spacer(Modifier.weight(1f))
                Button({
                    scope.launch { dao.put(cur.copy(ampPrice = price.toLongOrNull() ?: 0L, updatedAt = System.currentTimeMillis(), dirty = true, attempts = 0)) }
                    view = "list"
                }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(28.dp)) { Text("حفظ التغييرات", fontSize = 17.sp) }
                Spacer(Modifier.height(12.dp))
            }
            view == "detail" -> {
                TopBar(cur.name, { view = "list" })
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
                TopBar(cur.name, { view = "detail" })
                val ms = membersOf(cur)
                if (ms.isEmpty()) Text("لا يوجد مشتركون في هذا الاشتراك", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(ms, key = { it.id }) { s -> PlanCard("👤", s.name, "${s.amps} أمبير") { editSub = s } }
                }
            }
            view == "move" -> {
                var q by remember { mutableStateOf("") }
                var picked by remember { mutableStateOf(setOf<String>()) }
                var target by remember { mutableStateOf<SubTypeE?>(null) }
                var menu by remember { mutableStateOf(false) }
                TopBar("نقل المشتركين", { view = "detail" })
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
