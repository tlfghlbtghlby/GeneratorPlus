package com.mawlida.plus

import androidx.compose.foundation.background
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

/** Payment state of a subscriber, used for the colour of the jozeh number. */
enum class PayState(val label: String, val color: Color) {
    FREE("مجاني", Color(0xFF8A8F98)),
    PAID("مسدد", Color(0xFF2E9E5B)),
    PARTIAL("مسدد جزئياً", Color(0xFFE08A1E)),
    OWES("عليه دين", Color(0xFFD64545)),
    OFF("غير مفعل", Color(0xFF5F6368))
}

fun Book.payState(s: SubscriberE): PayState {
    if (isOff(s.note)) return PayState.OFF
    val ch = charges(s)
    val left = ch.sumOf { it.left }
    return when {
        left <= 0 -> if (s.isFree && ch.isEmpty()) PayState.FREE else PayState.PAID
        ch.any { it.paid > 0 && it.left > 0 } -> PayState.PARTIAL
        else -> PayState.OWES
    }
}

enum class SubSort(val label: String) { SERIAL("رقم الجوزة"), NAME("الاسم"), AMPS("الأمبير"), DEBT("مقدار الدين"), BOARD("البورد") }

class SubView {
    var sort by mutableStateOf(SubSort.SERIAL)
    var desc by mutableStateOf(false)
    var boards by mutableStateOf<Set<String>>(emptySet())      // empty = all boards
    var states by mutableStateOf<Set<PayState>>(emptySet())    // empty = all states
    val active get() = boards.isNotEmpty() || states.isNotEmpty() || sort != SubSort.SERIAL || desc
    fun reset() { sort = SubSort.SERIAL; desc = false; boards = emptySet(); states = emptySet() }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SubViewSheet(v: SubView, b: Book, onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("فرز وتصفية المشتركين", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("الفرز", fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SubSort.values().forEach { k ->
                    FilterChip(v.sort == k, { v.sort = k }, label = { Text(k.label) })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("من الأكبر إلى الأصغر", Modifier.weight(1f))
                Switch(v.desc, { v.desc = it })
            }
            Text("حالة الدفع", fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PayState.values().forEach { st ->
                    FilterChip(st in v.states, { v.states = if (st in v.states) v.states - st else v.states + st },
                        label = { Text(st.label) },
                        leadingIcon = { Box(Modifier.size(10.dp).background(st.color, RoundedCornerShape(50))) })
                }
            }
            if (b.boards.isNotEmpty()) {
                Text("البوردات (بلا تحديد = الكل)", fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    b.boards.forEach { bd ->
                        FilterChip(bd.id in v.boards, { v.boards = if (bd.id in v.boards) v.boards - bd.id else v.boards + bd.id },
                            label = { Text(bd.name) })
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton({ v.reset() }, Modifier.weight(1f)) { Text("إعادة الضبط") }
                Button(onClose, Modifier.weight(1f)) { Text("تم") }
            }
        }
    }
}

@Composable
fun PayLegend() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        PayState.values().reversed().forEach { st ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(st.color, RoundedCornerShape(50)))
                Spacer(Modifier.width(4.dp))
                Text(st.label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
