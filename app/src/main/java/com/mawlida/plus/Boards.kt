package com.mawlida.plus

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import java.util.UUID

/** Boards (البوردات) contain fuses (الفيزات); subscribers are linked to a board and optionally a fuse. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoardsPage(b: Book, dao: AppDao, scope: CoroutineScope, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var view by remember { mutableStateOf("list") } // list | board | fuse | import | addsub
    var boardId by remember { mutableStateOf("") }
    var fuseId by remember { mutableStateOf("") }
    var sheet by remember { mutableStateOf("") } // board | fuse
    BackHandler {
        when (view) { "list" -> onBack(); "fuse", "import", "addsub" -> view = "board"; "addsubfuse" -> view = "fuse"; else -> view = "list" }
    }
    val board = b.boards.firstOrNull { it.id == boardId }
    val fuse = b.fuses.firstOrNull { it.id == fuseId }

    when {
        view == "addsubfuse" && fuse != null -> SubscriberFormPage(null, b, dao, scope, { view = "fuse" }, presetBoard = fuse.boardId, presetFuse = fuse.id)
        view == "addsub" && board != null -> SubscriberFormPage(null, b, dao, scope, { view = "board" }, presetBoard = board.id, presetFuse = "")
        view == "list" || board == null -> Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
            PageTop("ادارة البوردات", onBack)
            if (b.boards.isEmpty()) Text("لا توجد بوردات بعد. أضف بورداً ثم اربط به المشتركين.", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                items(b.boards, key = { it.id }) { bd ->
                    ActionCard("🔌", bd.name, "${b.subs.count { it.boardId == bd.id }} مشترك") { boardId = bd.id; view = "board" }
                }
            }
            Button({ sheet = "board" }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(27.dp)) { Text("اضافة بورد  +", fontSize = 17.sp) }
            Spacer(Modifier.height(12.dp))
        }
        view == "import" -> {
            var sel by remember { mutableStateOf(setOf<String>()) }
            var q by remember { mutableStateOf("") }
            val cand = b.subs.filter { it.boardId != board.id && (q.isBlank() || it.name.contains(q.trim()) || it.serial.toString() == q.trim()) }
            Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
                PageTop("استيراد المشتركين", { view = "board" })
                OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), singleLine = true, placeholder = { Text("بحث") })
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("${sel.size} محدد", Modifier.weight(1f).padding(8.dp))
                    TextButton({ sel = if (sel.size == cand.size) emptySet() else cand.map { it.id }.toSet() }) { Text("تحديد الكل") }
                }
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(cand, key = { it.id }) { s ->
                        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                            Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(s.id in sel, { sel = if (it) sel + s.id else sel - s.id })
                                Column(Modifier.weight(1f)) {
                                    Text("${s.serial}. ${s.name}", fontWeight = FontWeight.Bold)
                                    b.boards.firstOrNull { it.id == s.boardId }?.let { Text("حالياً: ${it.name}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                }
                            }
                        }
                    }
                }
                Button({
                    scope.launch { dao.assignBoard(board.id, sel.toList(), System.currentTimeMillis()) }
                    ActLog.add(ctx, "نقل ${sel.size} مشترك إلى ${board.name}"); view = "board"
                }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(27.dp), enabled = sel.isNotEmpty()) { Text("استيراد (${sel.size})", fontSize = 17.sp) }
                Spacer(Modifier.height(12.dp))
            }
        }
        view == "fuse" && fuse != null -> {
            var name by remember(fuse.id) { mutableStateOf(fuse.name) }
            var target by remember(fuse.id) { mutableStateOf(fuse.boardId) }
            var dd by remember { mutableStateOf(false) }
            Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
                PageTop(fuse.name, { view = "board" })
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), singleLine = true, label = { Text("اسم الفيز") })
                    Text("${b.subs.count { it.fuseId == fuse.id }} مشترك على هذا الفيز", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Box {
                        OutlinedButton({ dd = true }, Modifier.fillMaxWidth().height(60.dp), shape = RoundedCornerShape(20.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text("البورد", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(b.boards.firstOrNull { it.id == target }?.name ?: "", fontWeight = FontWeight.Bold)
                            }
                            Text("▾")
                        }
                        DropdownMenu(dd, { dd = false }) { b.boards.forEach { x -> DropdownMenuItem(text = { Text(x.name) }, onClick = { target = x.id; dd = false }) } }
                    }
                }
                Button({ view = "addsubfuse" }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(27.dp)) { Text("إضافة مشترك", fontSize = 17.sp) }
                Spacer(Modifier.height(10.dp))
                if (Me.can("manager")) OutlinedButton({
                    guard(ctx, "حذف فيز") {
                        scope.launch { val t = System.currentTimeMillis(); dao.clearFuse(fuse.id, t); dao.deleteFuse(fuse.id, t) }
                        ActLog.add(ctx, "حذف فيز ${fuse.name}"); view = "board"
                    }
                }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(27.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("حذف الفيز", fontSize = 17.sp) }
                Spacer(Modifier.height(10.dp))
                Button({
                    if (name.isNotBlank()) scope.launch {
                        dao.put(fuse.copy(name = name.trim(), boardId = target, updatedAt = System.currentTimeMillis(), dirty = true, attempts = 0))
                    }
                    if (target != fuse.boardId) { boardId = target }
                    view = "board"
                }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(27.dp)) { Text("حفظ التغييرات", fontSize = 17.sp) }
                Spacer(Modifier.height(12.dp))
            }
        }
        else -> {
            var name by remember(board.id) { mutableStateOf(board.name) }
            val myFuses = b.fuses.filter { it.boardId == board.id }
            Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
                PageTop(board.name, { view = "list" }, actions = {
                    TextButton({
                        val subs = b.subs.filter { it.boardId == board.id }.sortedBy { it.serial }
                        val txt = board.name + "\n" + "-".repeat(30) + "\n" + subs.joinToString("\n") { "${it.serial}. ${it.name} - ${it.amps}" }
                        scope.launch { android.widget.Toast.makeText(ctx, printText(ctx, txt), android.widget.Toast.LENGTH_SHORT).show() }
                    }) { Text("🖨", fontSize = 21.sp) }
                    if (Me.can("manager")) TextButton({
                        guard(ctx, "حذف بورد") {
                            scope.launch { val t = System.currentTimeMillis(); dao.clearBoard(board.id, t); dao.deleteFusesOf(board.id, t); dao.deleteBoard(board.id, t) }
                            ActLog.add(ctx, "حذف بورد ${board.name}"); view = "list"
                        }
                    }) { Text("🗑", fontSize = 21.sp, color = MaterialTheme.colorScheme.error) }
                })
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), singleLine = true, label = { Text("اسم البورد") },
                    trailingIcon = if (Me.can("manager") && name.trim() != board.name && name.isNotBlank()) ({
                        TextButton({ scope.launch { dao.put(board.copy(name = name.trim(), updatedAt = System.currentTimeMillis(), dirty = true, attempts = 0)) } }) { Text("حفظ") }
                    }) else null)
                Text("الفيزات", Modifier.padding(top = 16.dp, bottom = 6.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                if (myFuses.isEmpty()) Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text("لا يوجد فيزات", fontSize = 18.sp)
                    Text("هذا البورد لا يحتوي على اي فيز", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(myFuses, key = { it.id }) { fz -> ActionCard("🔋", fz.name, "${b.subs.count { it.fuseId == fz.id }} مشترك") { fuseId = fz.id; view = "fuse" } }
                }
                OutlinedButton({ sheet = "fuse" }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(27.dp)) { Text("اضافة فيز", fontSize = 17.sp) }
                Spacer(Modifier.height(8.dp))
                if (Me.can("manager")) OutlinedButton({ view = "import" }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(27.dp)) { Text("استيراد المشتركين", fontSize = 17.sp) }
                Spacer(Modifier.height(8.dp))
                Button({ view = "addsub" }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(27.dp)) { Text("اضافة مشترك", fontSize = 17.sp) }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (sheet.isNotEmpty()) ModalBottomSheet(onDismissRequest = { sheet = "" }) {
        var v by remember { mutableStateOf("") }
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (sheet == "board") "اضافة بورد" else "اضافة فيز", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(v, { v = it }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), singleLine = true,
                label = { Text(if (sheet == "board") "اسم البورد" else "اسم الفيز") })
            Button({
                if (v.isNotBlank()) {
                    val now = System.currentTimeMillis(); val id = UUID.randomUUID().toString()
                    if (sheet == "board") scope.launch { dao.put(BoardE(id, v.trim(), now, null, true)); ActLog.add(ctx, "إضافة بورد ${v.trim()}") }
                    else scope.launch { dao.put(FuseE(id, board!!.id, v.trim(), now, null, true)); ActLog.add(ctx, "إضافة فيز ${v.trim()}") }
                    sheet = ""
                }
            }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(27.dp)) { Text("اضافة", fontSize = 17.sp) }
        }
    }
}
