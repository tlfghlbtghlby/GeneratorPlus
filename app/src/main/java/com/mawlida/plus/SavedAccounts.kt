package com.mawlida.plus

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

class SavedAcc(val id: String, val name: String, val phone: String)
class SavedGen(val owner: String, val name: String, val gov: String, val area: String, val who: String, val accs: List<SavedAcc>)

/**
 * Accounts remembered on this phone so that signing out lands on a "who are you" screen.
 * Only names and identifiers are kept here: every circle still asks for its password, and no password is ever stored.
 */
object SavedAccounts {
    private fun sp(c: Context) = c.getSharedPreferences("gp_saved", Context.MODE_PRIVATE)

    fun all(c: Context): List<SavedGen> = try {
        val a = JSONArray(sp(c).getString("gens", "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val ac = o.optJSONArray("accs") ?: JSONArray()
            SavedGen(o.getString("owner"), o.optString("gen"), o.optString("gov"), o.optString("area"), o.optString("who"),
                (0 until ac.length()).map { j -> ac.getJSONObject(j).let { SavedAcc(it.getString("id"), it.optString("name"), it.optString("phone")) } })
        }
    } catch (e: Exception) { emptyList() }

    private fun save(c: Context, l: List<SavedGen>) {
        val a = JSONArray()
        l.forEach { g ->
            a.put(JSONObject().put("owner", g.owner).put("gen", g.name).put("gov", g.gov).put("area", g.area).put("who", g.who)
                .put("accs", JSONArray().also { arr -> g.accs.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("phone", it.phone)) } }))
        }
        sp(c).edit().putString("gens", a.toString()).apply()
    }

    private fun upsert(c: Context, owner: String, p: Profile?, who: String?, accs: ((List<SavedAcc>) -> List<SavedAcc>)?) {
        val l = all(c).toMutableList()
        val i = l.indexOfFirst { it.owner == owner }
        val old = l.getOrNull(i)
        val g = SavedGen(owner,
            p?.generatorName?.takeIf { it.isNotBlank() } ?: old?.name ?: "",
            p?.governorate?.takeIf { it.isNotBlank() && it != "—" } ?: old?.gov ?: "",
            p?.area?.takeIf { it.isNotBlank() } ?: old?.area ?: "",
            who?.takeIf { it.isNotBlank() } ?: old?.who ?: "",
            accs?.invoke(old?.accs ?: emptyList()) ?: old?.accs ?: emptyList())
        if (i >= 0) l[i] = g else l.add(g)
        save(c, l)
    }

    fun rememberOwner(c: Context, owner: String, p: Profile?, who: String) = upsert(c, owner, p, who, null)
    fun setAccountants(c: Context, owner: String, accs: List<SavedAcc>) = upsert(c, owner, null, null) { old ->
        accs.map { a -> if (a.phone.isBlank()) a.copy2(phone = old.firstOrNull { it.id == a.id }?.phone ?: "") else a }
    }
    fun rememberAccountant(c: Context, owner: String, p: Profile?, id: String, name: String) = upsert(c, owner, p, null) { old ->
        val phone = sp(c).getString("ph_$id", "") ?: ""
        val cur = old.firstOrNull { it.id == id }
        val n = SavedAcc(id, name.ifBlank { cur?.name ?: "" }, phone.ifBlank { cur?.phone ?: "" })
        old.filter { it.id != id } + n
    }
    /** The phone number an accountant typed to sign in, kept so that their circle can ask for the password only. */
    fun notePhone(c: Context, id: String, phone: String) { sp(c).edit().putString("ph_$id", phone).apply() }
    fun removeGen(c: Context, owner: String) {
        val e = sp(c).edit(); all(c).filter { it.owner == owner }.forEach { g -> g.accs.forEach { a -> e.remove("ph_${a.id}") } }; e.apply()
        save(c, all(c).filter { it.owner != owner })
    }
    fun removeAcc(c: Context, owner: String, id: String) {
        sp(c).edit().remove("ph_$id").apply()
        removeAccKeepPhone(c, owner, id)
    }
    private fun removeAccKeepPhone(c: Context, owner: String, id: String) = save(c, all(c).map { g -> if (g.owner == owner) SavedGen(g.owner, g.name, g.gov, g.area, g.who, g.accs.filter { it.id != id }) else g })
    private fun SavedAcc.copy2(phone: String) = SavedAcc(id, name, phone)
}

@Composable
private fun PersonCircle(label: String, size: Int = 96, onClick: () -> Unit, onLong: () -> Unit) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val ring = if (dark) Color(0xFFEFEFEF) else Blue
    @OptIn(ExperimentalFoundationApi::class)
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.combinedClickable(onClick = onClick, onLongClick = onLong).padding(6.dp)) {
        Box(Modifier.size(size.dp).border(BorderStroke(3.dp, ring), CircleShape), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size((size * 0.5f).dp)) {
                val w = this.size.width; val h = this.size.height
                drawCircle(ring, radius = w * 0.24f, center = Offset(w / 2, h * 0.28f))
                val p = Path().apply {
                    moveTo(w * 0.04f, h); cubicTo(w * 0.04f, h * 0.62f, w * 0.96f, h * 0.62f, w * 0.96f, h); close()
                }
                drawPath(p, ring)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = (size + 24).dp), textAlign = TextAlign.Center)
    }
}

/** An original picture: a generator feeding a small neighbourhood. */
@Composable
private fun GeneratorArt(modifier: Modifier = Modifier) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val blob = if (dark) Color(0xFF1E2A3C) else Color(0xFFD9E7F7)
    val body = if (dark) Color(0xFF5B87C5) else Blue
    val bolt = Color(0xFFFFC83D)
    val house = if (dark) Color(0xFF39475E) else Color(0xFF9DB8DB)
    Canvas(modifier) {
        val w = size.width; val h = size.height
        drawOval(blob, Offset(w * 0.06f, h * 0.06f), Size(w * 0.88f, h * 0.9f))
        val ground = h * 0.88f
        drawRoundRect(Color(0xFFF2C46B), Offset(w * 0.08f, ground), Size(w * 0.84f, h * 0.025f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(8f, 8f))
        // buildings with lit windows
        fun building(x: Float, bw: Float, bh: Float) {
            drawRoundRect(house, Offset(x, ground - bh), Size(bw, bh), cornerRadius = androidx.compose.ui.geometry.CornerRadius(8f, 8f))
            val cols = 2; val rows = (bh / (h * 0.09f)).toInt().coerceAtLeast(2)
            for (r in 0 until rows - 1) for (c in 0 until cols)
                drawRect(bolt.copy(alpha = if ((r + c) % 3 == 0) 0.35f else 1f), Offset(x + bw * (0.2f + c * 0.42f), ground - bh + h * 0.04f + r * h * 0.085f), Size(bw * 0.2f, h * 0.045f))
        }
        building(w * 0.12f, w * 0.14f, h * 0.38f)
        building(w * 0.28f, w * 0.12f, h * 0.26f)
        building(w * 0.74f, w * 0.13f, h * 0.34f)
        building(w * 0.5f + w * 0.28f, w * 0.1f, h * 0.22f)
        // generator
        val gx = w * 0.42f; val gw = w * 0.3f; val gh = h * 0.3f
        drawRoundRect(body, Offset(gx, ground - gh), Size(gw, gh), cornerRadius = androidx.compose.ui.geometry.CornerRadius(18f, 18f))
        drawRoundRect(Color.White.copy(alpha = 0.18f), Offset(gx + gw * 0.08f, ground - gh + gh * 0.12f), Size(gw * 0.84f, gh * 0.3f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(10f, 10f))
        // lightning bolt on the generator
        val bx = gx + gw / 2; val by = ground - gh * 0.55f; val s = gh * 0.34f
        val b = Path().apply {
            moveTo(bx + s * 0.15f, by - s); lineTo(bx - s * 0.55f, by + s * 0.1f); lineTo(bx - s * 0.05f, by + s * 0.1f)
            lineTo(bx - s * 0.2f, by + s); lineTo(bx + s * 0.55f, by - s * 0.15f); lineTo(bx + s * 0.05f, by - s * 0.15f); close()
        }
        drawPath(b, bolt)
        // exhaust pipe and wheels
        drawRect(body, Offset(gx + gw * 0.78f, ground - gh - h * 0.07f), Size(gw * 0.08f, h * 0.07f))
        drawCircle(Color(0xFF2B3445), h * 0.028f, Offset(gx + gw * 0.2f, ground))
        drawCircle(Color(0xFF2B3445), h * 0.028f, Offset(gx + gw * 0.8f, ground))
        // power lines
        val line = Stroke(width = 3f)
        val left = Path().apply { moveTo(gx, ground - gh * 0.8f); quadraticBezierTo(w * 0.34f, ground - h * 0.28f, w * 0.19f, ground - h * 0.38f) }
        val mid = Path().apply { moveTo(gx + gw * 0.2f, ground - gh); quadraticBezierTo(w * 0.34f, ground - h * 0.45f, w * 0.34f, ground - h * 0.26f) }
        val right = Path().apply { moveTo(gx + gw, ground - gh * 0.8f); quadraticBezierTo(w * 0.8f, ground - h * 0.5f, w * 0.805f, ground - h * 0.34f) }
        listOf(left, mid, right).forEach { drawPath(it, bolt, style = line) }
        // sparkles
        listOf(Offset(w * 0.2f, h * 0.18f), Offset(w * 0.78f, h * 0.2f), Offset(w * 0.55f, h * 0.12f)).forEach { drawCircle(bolt, 6f, it) }
    }
}

@Composable
fun SavedAccountsScreen(api: Api, onDone: () -> Unit, onOther: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableStateOf(0) }
    val gens = remember(tick) { SavedAccounts.all(ctx) }
    var sel by remember { mutableStateOf(if (gens.size == 1) gens[0].owner else null) }
    var ask by remember { mutableStateOf<Pair<SavedGen, SavedAcc?>?>(null) }
    var drop by remember { mutableStateOf<Pair<SavedGen, SavedAcc?>?>(null) }
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val accent = if (dark) Gold else Blue

    if (gens.isEmpty()) { LaunchedEffect(Unit) { onOther() }; return }
    val cur = gens.firstOrNull { it.owner == sel }
    if (cur == null) sel = null

    Box(Modifier.fillMaxSize().background(
        Brush.verticalGradient(if (dark) listOf(Color(0xFF17130A), Color(0xFF0A0A0A)) else listOf(Color(0xFFE3EEF9), Color(0xFFF5F8FC)))
    )) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            // top: generator name (right) and the app mark (left)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(if (cur != null) cur.name.ifBlank { "المولدة" } else "الحسابات المحفوظة", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                    if (cur != null) {
                        val place = listOf(cur.gov, cur.area).filter { it.isNotBlank() }.joinToString(" - ")
                        if (place.isNotEmpty()) Text(place, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (cur != null && gens.size > 1) TextButton({ sel = null }, contentPadding = PaddingValues(0.dp)) { Text("‹ كل المولدات") }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.ic_launcher), contentDescription = "مولدة+",
                        modifier = Modifier.size(58.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp)))
                    Text("مولدة+", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = accent)
                    TextButton(onOther, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) { Text("حساب آخر", fontSize = 12.sp) }
                }
            }
            Spacer(Modifier.height(8.dp))
            GeneratorArt(Modifier.fillMaxWidth().height(210.dp))
            Spacer(Modifier.height(18.dp))

            if (cur == null) {
                gens.forEach { g ->
                    Card(Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(18.dp)).clickable { sel = g.owner }, shape = RoundedCornerShape(18.dp)) {
                        Column(Modifier.padding(16.dp)) {
                            Text(g.name.ifBlank { "مولدة" }, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            val place = listOf(g.gov, g.area).filter { it.isNotBlank() }.joinToString(" - ")
                            if (place.isNotEmpty()) Text(place, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${g.accs.size} محاسب", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
            } else {
                Text("تسجيل دخول المدير", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                PersonCircle("المدير", 110, onClick = { ask = cur to null }, onLong = { drop = cur to null })
                if (cur.accs.isNotEmpty()) {
                    Spacer(Modifier.height(22.dp))
                    Text("المحاسبون", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    cur.accs.chunked(3).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                            row.forEach { a -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                PersonCircle(a.name.ifBlank { "محاسب" }, 84, onClick = { ask = cur to a }, onLong = { drop = cur to a })
                            } }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("اضغط مطولاً على دائرة لإزالتها من هذا الهاتف", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    ask?.let { (g, a) ->
        var pw by remember { mutableStateOf("") }
        var err by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        val cannot = if (a == null) g.who.isBlank() else a.phone.isBlank()
        AlertDialog(onDismissRequest = { if (!busy) ask = null },
            title = { Text(if (a == null) "كلمة سر المدير" else "كلمة سر ${a.name.ifBlank { "المحاسب" }}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (cannot) Text(if (a == null) "لا يوجد حساب محفوظ للمدير على هذا الهاتف. ادخل من «حساب آخر»."
                        else "لا يوجد رقم هاتف محفوظ لهذا المحاسب على هذا الهاتف. ادخل من «حساب آخر» برقمه وكلمة سره أو برمزه.")
                    else OutlinedTextField(pw, { pw = it; err = "" }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("كلمة السر") },
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                if (!cannot) TextButton(enabled = !busy && pw.isNotEmpty(), onClick = {
                    busy = true; err = ""
                    scope.launch {
                        try {
                            if (a == null) api.login(g.who, pw)
                            else {
                                val o = api.accountantLoginPhone(a.phone, pw)
                                ctx.getSharedPreferences("gp_role", Context.MODE_PRIVATE).edit().putString("acc_" + api.userId, o).apply()
                            }
                            ask = null; onDone()
                        } catch (e: ApiException) { err = e.message ?: "تعذر الدخول" }
                        busy = false
                    }
                }) { Text("دخول") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { ask = null }) { Text(if (cannot) "حسناً" else "إلغاء") } })
    }

    drop?.let { (g, a) ->
        AlertDialog(onDismissRequest = { drop = null },
            title = { Text("إزالة من هذا الهاتف") },
            text = { Text(if (a == null) "تُزال المولدة «${g.name}» بكل محاسبيها من هذا الهاتف فقط، ولا يتأثر حسابها." else "يُزال «${a.name}» من هذه القائمة فقط، ولا يتأثر حسابه.") },
            confirmButton = { TextButton({
                if (a == null) { SavedAccounts.removeGen(ctx, g.owner); sel = null } else SavedAccounts.removeAcc(ctx, g.owner, a.id)
                drop = null; tick++
            }) { Text("إزالة", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ drop = null }) { Text("إلغاء") } })
    }
}
