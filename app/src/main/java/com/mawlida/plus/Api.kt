package com.mawlida.plus

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

const val SUPABASE_URL = "https://xooigohbmeuparymfuaq.supabase.co"
const val SUPABASE_KEY = "sb_publishable_bcUAo41R137CiZ8dTUF5_Q_obcKNVvC"

class ApiException(msg: String) : Exception(msg)

data class Profile(
    val ownerName: String, val phone: String, val generatorName: String,
    val governorate: String, val area: String
)

/** The time used to judge the subscription: server time when it is known, and never earlier than the latest time this phone has seen (so turning the clock back gains nothing). */
object ServerClock {
    @Volatile var offset = 0L
    @Volatile var floor = 0L
    fun now(): Long = maxOf(System.currentTimeMillis() + offset, floor)
}

data class License(val plan: String, val startsAt: Long, val expiresAt: Long, val active: Boolean) {
    fun isValid(now: Long = ServerClock.now()) = active && now >= startsAt && now < expiresAt
    fun daysLeft(now: Long = ServerClock.now()): Int =
        if (expiresAt <= now) 0 else (((expiresAt - now) + 86_399_999L) / 86_400_000L).toInt()
}

/** Settings the owner of the service controls remotely (contact number, links, notices). */
data class Note(val id: String, val title: String, val body: String, val link: String, val at: Long, val read: Boolean)

data class RemoteSettings(
    val whatsappNumber: String = "",
    val whatsappLink: String = "",
    val telegramLink: String = "",
    val supportLink: String = "",
    val websiteLink: String = "",
    val notice: String = "",
    val maintenance: Boolean = false
)

/** Process-wide identity of the signed-in login (used by the wallet to tell who collected a payment). */
object Me {
    var id = ""; var owner = ""; var accountant = false; var api: Api? = null
    /** What the owner allowed this accountant to do (empty set for owners, who can do everything). */
    var perms by androidx.compose.runtime.mutableStateOf(setOf<String>())
    /** Boards the accountant may see; empty means all of them. */
    var boardIds by androidx.compose.runtime.mutableStateOf(setOf<String>())
    private val WRITE_KEYS = setOf("pay", "paycustom", "editsub", "boardsmgr", "prices", "balance")
    fun can(k: String) = !(Frozen.on && k in WRITE_KEYS) && (!accountant || k in perms)
    /** accountant id -> display name, so a receipt can say who took the money. */
    var names by androidx.compose.runtime.mutableStateOf(mapOf<String, String>())
}

val ACC_PERMS = listOf(
    "pay" to "تسديد الاشتراكات",
    "paycustom" to "التسديد المخصص (جزئي / مقطوع / مجاني)",
    "editsub" to "تعديل معلومات المشترك",
    "boardsmgr" to "البوردات والمشتركين (إضافة)",
    "prices" to "تسعيرة الأمبير والاشتراكات",
    "resources" to "الموارد",
    "stats" to "الإحصائيات",
    "wallet" to "إدارة المحفظة (رؤيتها)",
    "balance" to "إدارة الرصيد (إضافة وسحب)",
    "phones" to "رؤية أرقام هواتف المشتركين",
    "wa" to "إرسال رسائل الوتساب"
)

class Api(private val appCtx: Context) {
    private val ctx get() = appCtx
    init { Me.api = this }
    private fun syncMe() { Me.id = userId ?: ""; Me.accountant = dataOwner != null; Me.owner = dataOwner ?: userId ?: "" }
    private val http = OkHttpClient()
    private val prefs = appCtx.getSharedPreferences("auth", Context.MODE_PRIVATE)
    private val json = "application/json".toMediaType()
    var token: String? = null
    var userId: String? = null
        set(v) { field = v; syncMe() }
    /** Set while this login works as an accountant for another owner: the owner whose data is edited. */
    var dataOwner: String? = null
        set(v) { field = v; syncMe() }
    var email: String = ""

    // ----- private cloud: when the owner's account was moved, the data tables live on a project of their own -----
    // Sign-in, passwords, the subscription and accountant management always stay on the central cloud.
    @Volatile private var cloudUrl: String? = prefs.getString("cl_url", null)
    @Volatile private var cloudAnon: String? = prefs.getString("cl_anon", null)
    @Volatile private var cloudToken: String? = null
    /** Empty for the central cloud; differs per private cloud so that sync progress starts from zero after a move. */
    fun cloudTag(): String = cloudUrl?.let { "_c" + Integer.toHexString(it.hashCode()) } ?: ""
    private val dataTables = setOf("boards", "fuses", "sub_types", "amp_prices", "subscribers", "debts", "payments",
        "manual_debts", "resources", "wallet_entries", "accountants", "activity_log", "ops_entries", "purge_log")
    private fun saveCloudSession(s: JSONObject) {
        cloudToken = s.getString("access_token")
        prefs.edit().putString("cl_refresh", s.getString("refresh_token")).apply()
    }
    private suspend fun refreshCloud(): Boolean {
        val u = cloudUrl ?: return false; val k = cloudAnon ?: return false; val rt = prefs.getString("cl_refresh", null) ?: return false
        return try {
            val (code, t) = withContext(Dispatchers.IO) {
                http.newCall(Request.Builder().url("$u/auth/v1/token?grant_type=refresh_token").header("apikey", k)
                    .post(JSONObject().put("refresh_token", rt).toString().toRequestBody(json)).build()).execute().use { r -> Pair(r.code, r.body?.string().orEmpty()) }
            }
            if (code in 200..299) { saveCloudSession(JSONObject(t)); true } else false
        } catch (e: Exception) { false }
    }
    /** Asks where this login's data lives. Any failure keeps what was known before, so nothing changes for accounts that were not moved. */
    suspend fun ensureCloud() {
        try {
            val (code, t) = raw("POST", "$SUPABASE_URL/functions/v1/cloud-admin", """{"action":"session"}""")
            if (code !in 200..299) return
            val o = JSONObject(t)
            when (o.optString("mode")) {
                "private" -> {
                    cloudUrl = o.getString("url"); cloudAnon = o.getString("anon_key")
                    prefs.edit().putString("cl_url", cloudUrl).putString("cl_anon", cloudAnon).apply()
                    saveCloudSession(o.getJSONObject("session"))
                }
                "central" -> {
                    cloudUrl = null; cloudAnon = null; cloudToken = null
                    prefs.edit().remove("cl_url").remove("cl_anon").remove("cl_refresh").apply()
                }
            }
        } catch (e: Exception) { }
    }

    /** Server time minus phone time, in ms (learned from every reply). */
    @Volatile var clockOffset: Long = 0L

    private suspend fun raw(
        method: String, url: String, body: String? = null, auth: Boolean = true, prefer: String? = null
    ): Pair<Int, String> = withContext(Dispatchers.IO) {
        val cu = cloudUrl
        val toCloud = cu != null && url.startsWith(cu)
        val key = if (toCloud) cloudAnon ?: SUPABASE_KEY else SUPABASE_KEY
        val bearer = if (toCloud) cloudToken else token
        val b = Request.Builder().url(url)
            .header("apikey", key)
            .header("Authorization", "Bearer " + (if (auth) bearer ?: key else key))
        if (prefer != null) b.header("Prefer", prefer)
        val rb = when {
            body != null -> body.toRequestBody(json)
            method == "GET" || method == "DELETE" -> null
            else -> "".toRequestBody(json)
        }
        b.method(method, rb)
        try {
            http.newCall(b.build()).execute().use { r ->
                // Learn how far this phone's clock is from the server's, so edit times can be compared fairly.
                r.header("Date")?.let { d -> try {
                    val f = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)
                    f.parse(d)?.time?.let { srv -> clockOffset = srv - System.currentTimeMillis(); ServerClock.offset = clockOffset }
                } catch (e: Exception) { } }
                Pair(r.code, r.body?.string().orEmpty())
            }
        } catch (e: IOException) {
            throw ApiException("تعذر الاتصال بالإنترنت")
        }
    }

    private suspend fun call(
        method: String, url: String, body: String? = null, auth: Boolean = true, prefer: String? = null
    ): String {
        var (code, text) = raw(method, url, body, auth, prefer)
        val cu = cloudUrl
        val toCloud = cu != null && url.startsWith(cu)
        if (code == 401 && auth && (if (toCloud) refreshCloud() else (refreshToken() != null && refresh()))) {
            val again = raw(method, url, body, auth, prefer)
            code = again.first; text = again.second
        }
        if (code == 403 && text.contains("ACCOUNT_MOVED")) {
            ensureCloud()
            throw ApiException("تم نقل حسابك إلى خادم جديد. أغلق التطبيق وافتحه من جديد")
        }
        if (code !in 200..299) throw ApiException(errText(text))
        return text
    }

    private fun refreshToken() = prefs.getString("refresh", null)

    /** 1 = refreshed, 0 = the server refused the saved login, -1 = could not reach the server (login is kept). */
    private suspend fun refreshState(): Int {
        val rt = refreshToken() ?: return 0
        return try {
            val (code, t) = raw("POST", "$SUPABASE_URL/auth/v1/token?grant_type=refresh_token",
                JSONObject().put("refresh_token", rt).toString(), auth = false)
            when {
                code in 200..299 -> { save(JSONObject(t)); 1 }
                code in 400..499 && code != 408 && code != 429 -> 0
                else -> -1
            }
        } catch (e: Exception) { -1 }
    }
    private suspend fun refresh(): Boolean = refreshState() == 1

    private fun errText(t: String): String {
        val m = try {
            val o = JSONObject(t)
            o.optString("error_description").ifEmpty {
                o.optString("msg").ifEmpty { o.optString("message").ifEmpty { o.optString("error") } }
            }
        } catch (e: Exception) { t }
        return when {
            m.contains("Invalid login", true) -> "البريد أو كلمة المرور غير صحيحة"
            m.contains("already registered", true) || m.contains("already been registered", true) ->
                "هذا البريد مسجل مسبقاً"
            m.contains("Password should", true) || m.contains("weak", true) ->
                "كلمة المرور ضعيفة، استخدم 8 أحرف أو أكثر"
            m.contains("not confirmed", true) -> "تفقّد بريدك الإلكتروني (وصندوق الرسائل غير المرغوبة) واضغط على رابط التأكيد الذي وصلك، ثم سجّل الدخول"
            m.contains("banned", true) -> "هذا الحساب موقوف"
            m.contains("rate limit", true) || m.contains("too many", true) ->
                "محاولات كثيرة، حاول بعد قليل"
            m.contains("valid email", true) || m.contains("invalid format", true) -> "البريد الإلكتروني غير صحيح"
            else -> "حدث خطأ غير متوقع، حاول مرة أخرى"
        }
    }

    private fun save(o: JSONObject) {
        token = o.getString("access_token")
        userId = o.getJSONObject("user").getString("id")
        email = o.getJSONObject("user").optString("email", email)
        prefs.edit().putString("refresh", o.getString("refresh_token")).putString("uid", userId).putString("uemail", email).apply()
    }

    /** Opens the saved login. Without internet the saved login is still used (offline), it is never dropped. */
    suspend fun restore(): Boolean {
        ServerClock.floor = maxOf(ServerClock.floor, prefs.getLong("c_seen", 0L))
        if (refreshToken() == null) return false
        return when (refreshState()) {
            1 -> { ensureCloud(); true }
            0 -> false
            else -> {
                val id = prefs.getString("uid", null) ?: return false
                userId = id; email = prefs.getString("uemail", "") ?: ""
                true
            }
        }
    }

    // Last known license / profile / settings, so the app opens without internet.
    fun cacheLicense(l: License) {
        val now = ServerClock.now()
        prefs.edit().putString("c_lic", "${l.plan}|${l.startsAt}|${l.expiresAt}|${l.active}").putLong("c_seen", now).putLong("c_lic_at", now).apply()
    }
    /** Remembers the latest time seen, so a phone whose clock was turned back is still judged by the later time. */
    fun noteTime() { val n = ServerClock.now(); if (n > prefs.getLong("c_seen", 0L)) prefs.edit().putLong("c_seen", n).apply() }
    /** A saved licence is honoured offline for 30 days after it was last confirmed online; after that the app is browse-only until it connects. */
    fun cachedLicenseChecked(): License? {
        val l = cachedLicense() ?: return null
        val at = prefs.getLong("c_lic_at", 0L)
        return if (at > 0 && ServerClock.now() - at > 30L * 86_400_000L) l.copy(active = false) else l
    }
    fun cachedLicense(): License? = try {
        prefs.getString("c_lic", null)?.split("|")?.let { License(it[0], it[1].toLong(), it[2].toLong(), it[3].toBoolean()) }
    } catch (e: Exception) { null }
    fun cacheProfile(p: Profile?) { prefs.edit().putString("c_prof", p?.let { JSONObject().put("a", it.ownerName).put("b", it.phone).put("c", it.generatorName).put("d", it.governorate).put("e", it.area).toString() }).apply() }
    fun cachedProfile(): Profile? = try {
        prefs.getString("c_prof", null)?.let { JSONObject(it) }?.let { Profile(it.optString("a"), it.optString("b"), it.optString("c"), it.optString("d"), it.optString("e")) }
    } catch (e: Exception) { null }

    /** [who] is an email address or a phone number. */
    suspend fun login(who: String, password: String) {
        if (!who.contains("@")) {
            val (code, t) = raw("POST", "$SUPABASE_URL/functions/v1/login-by-phone",
                JSONObject().put("phone", who.trim()).put("password", password).toString(), auth = false)
            if (code !in 200..299) throw ApiException("الرقم أو كلمة المرور غير صحيحة")
            save(JSONObject(t)); ensureCloud(); return
        }
        val email = who
        val r = call("POST", "$SUPABASE_URL/auth/v1/token?grant_type=password",
            JSONObject().put("email", email.trim()).put("password", password).toString(), auth = false)
        save(JSONObject(r)); ensureCloud()
    }

    /** Returns true when the account is ready to use immediately, false when the email must be confirmed first. */
    suspend fun signUp(email: String, password: String, p: Profile): Boolean {
        val meta = JSONObject()
            .put("owner_name", p.ownerName).put("phone", p.phone)
            .put("generator_name", p.generatorName)
            .put("governorate", p.governorate).put("area", p.area)
        val r = call("POST", "$SUPABASE_URL/auth/v1/signup",
            JSONObject().put("email", email.trim()).put("password", password).put("data", meta).toString(),
            auth = false)
        val o = JSONObject(r)
        return if (o.has("access_token") && !o.isNull("access_token")) { save(o); true } else false
    }

    /** Verifies the current password, then sets the new one. Other devices stay signed in until [signOutOthers]. */
    suspend fun changePassword(current: String, newPassword: String) {
        if (email.isEmpty()) throw ApiException("أعد تسجيل الدخول ثم حاول مرة أخرى")
        try {
            login(email, current)
        } catch (e: ApiException) {
            throw ApiException("كلمة المرور الحالية غير صحيحة")
        }
        call("PUT", "$SUPABASE_URL/auth/v1/user", JSONObject().put("password", newPassword).toString())
    }

    /** Signs out every other session and phone of this account, keeping this one. */
    suspend fun signOutOthers() {
        call("POST", "$SUPABASE_URL/auth/v1/logout?scope=others", "{}")
    }

    // ----- sync helpers (generic table access under the signed-in user's own permissions) -----

    /** One page of rows changed since [since] (server timestamp text), oldest first. */
    suspend fun pull(table: String, since: String?, offset: Int, limit: Int): JSONArray {
        val f = if (since == null) "" else "&updated_at=gte." + java.net.URLEncoder.encode(since, "UTF-8")
        return JSONArray(call("GET", rest("$table?select=*$f&order=updated_at.asc,id.asc&limit=$limit&offset=$offset")))
    }

    /** One page of the ids that exist for this owner (deleted ones included), used to skip uploading what the server already has. */
    suspend fun listIds(table: String, offset: Int, limit: Int = 1000): List<String> {
        val a = JSONArray(call("GET", rest("$table?select=id&order=id.asc&limit=$limit&offset=$offset")).ifBlank { "[]" })
        return (0 until a.length()).map { a.getJSONObject(it).getString("id") }
    }

    /** Creates a row; if it already exists nothing changes (safe to repeat after a lost reply). */
    suspend fun insertRow(table: String, row: JSONObject) {
        call("POST", rest(table), row.toString(), prefer = "resolution=ignore-duplicates,return=minimal")
    }

    /** Creates many rows in one request. Returns the ids that were really created (rows already there are left alone and not returned). */
    suspend fun insertRows(table: String, rows: JSONArray, merge: Boolean = true): Set<String> {
        // a row already in the cloud (same id, e.g. a backup imported again) is updated, so it counts as done at once
        val r = call("POST", rest(table), rows.toString(), prefer = (if (merge) "resolution=merge-duplicates" else "resolution=ignore-duplicates") + ",return=representation")
        val a = JSONArray(r.ifBlank { "[]" })
        return (0 until a.length()).map { a.getJSONObject(it).getString("id") }.toSet()
    }

    /** Marks every live row of the signed-in owner in one table as deleted, in a single request. */
    suspend fun softDeleteAll(table: String, deletedIso: String) {
        val f = JSONObject().put("deleted_at", deletedIso).put("edited_at", deletedIso)
        call("PATCH", rest("$table?owner_id=eq.$userId&deleted_at=is.null"), f.toString(), prefer = "return=minimal")
    }

    /** Marks the given rows as deleted in a few requests (80 ids each) instead of one per row. */
    suspend fun softDeleteIds(table: String, ids: List<String>, deletedIso: String) {
        val f = JSONObject().put("deleted_at", deletedIso).put("edited_at", deletedIso).toString()
        ids.chunked(80).forEach { part -> call("PATCH", rest("$table?owner_id=eq.$userId&id=in.(${part.joinToString(",")})"), f, prefer = "return=minimal") }
    }

    /** Erases rows for good on the server (only the owner may). Throws if the server refuses. */
    suspend fun deleteRows(table: String, col: String, ids: List<String>) {
        ids.chunked(80).forEach { part ->
            call("DELETE", rest("$table?owner_id=eq.$userId&$col=in.(${part.joinToString(",")})"), null, prefer = "return=minimal")
        }
    }

    suspend fun patchRow(table: String, id: String, fields: JSONObject) {
        call("PATCH", rest("$table?id=eq.$id"), fields.toString(), prefer = "return=minimal")
    }

    /** Updates the row only if the stored edit is not newer than ours. False means someone's newer edit was kept. */
    suspend fun patchRowIfNewer(table: String, id: String, fields: JSONObject, editedIso: String): Boolean {
        val r = call("PATCH", rest("$table?id=eq.$id&or=(edited_at.is.null,edited_at.lte.$editedIso)"), fields.toString(), prefer = "return=representation")
        return JSONArray(r.ifBlank { "[]" }).length() > 0
    }

    fun parseServerTime(s: String): Long = parseTime(s)

    // ----- accountants -----
    suspend fun myAccountantInfo(): JSONObject? {
        val t = call("POST", rest("rpc/my_accountant_info"), "{}").trim()
        val o = if (t.isEmpty() || t == "null") null else JSONObject(t)
        o?.optJSONObject("perms")?.let { applyPerms(it) }
        return o
    }
    fun applyPerms(p: JSONObject) {
        val mgr = p.optBoolean("manager", false)
        Me.perms = if (mgr) ACC_PERMS.map { it.first }.toSet() + "manager" else ACC_PERMS.map { it.first }.filter { p.optBoolean(it, false) }.toSet()
        Me.boardIds = p.optJSONArray("boards")?.let { arr -> (0 until arr.length()).map { arr.getString(it) }.toSet() } ?: emptySet()
        prefs.edit().putString("acc_perms", p.toString()).apply()
    }
    fun loadSavedPerms() {
        try { prefs.getString("acc_perms", null)?.let { applyPerms(JSONObject(it)) } } catch (e: Exception) { }
    }
    suspend fun deleteAccountant(id: String) {
        call("POST", rest("rpc/delete_accountant"), JSONObject().put("p_acc", id).toString())
    }
    suspend fun setAccountantPerms(id: String, perms: JSONObject) {
        call("PATCH", rest("accountant_links?accountant_id=eq.$id"), JSONObject().put("perms", perms).toString(), prefer = "return=minimal")
    }
    suspend fun createInvite(name: String): String =
        call("POST", rest("rpc/create_accountant_invite"), JSONObject().put("p_name", name).toString()).trim().trim('"')
    /** A fresh single-use code for an accountant who already exists (lost phone or deleted app); older logins stop working when it is used. */
    suspend fun reissueCode(accId: String): String =
        call("POST", rest("rpc/reissue_accountant_code"), JSONObject().put("p_acc", accId).toString()).trim().trim('"')
    /** Signs in an accountant with only the code the owner gave them; returns the owner id. The code works once. */
    suspend fun accountantLogin(code: String): String = accountantLoginBody(JSONObject().put("code", code), "رمز المحاسب غير صحيح أو منتهي أو مستعمل")
    suspend fun accountantLoginPhone(phone: String, password: String): String =
        accountantLoginBody(JSONObject().put("phone", phone).put("password", password), "رقم الهاتف أو كلمة المرور غير صحيحة")
    private suspend fun accountantLoginBody(body: JSONObject, wrong: String): String {
        val (st, t) = raw("POST", "$SUPABASE_URL/functions/v1/accountant-login", body.toString(), auth = false)
        if (st == 429) throw ApiException("محاولات خاطئة كثيرة، حاول بعد 15 دقيقة")
        if (st == 400) throw ApiException(wrong)
        if (st !in 200..299) throw ApiException("تعذر الدخول الآن، حاول مرة أخرى")
        val o = JSONObject(t)
        save(o.getJSONObject("session")); ensureCloud()
        return o.getString("owner_id")
    }
    // ----- permanent accountant codes + sessions -----
    private suspend fun accAdmin(body: JSONObject): JSONObject =
        JSONObject(call("POST", "$SUPABASE_URL/functions/v1/accountant-admin", body.toString()))
    /** Creates the accountant with a permanent code; returns (id, code). */
    suspend fun createAccountant(name: String, phone: String = "", password: String = "", manager: Boolean = false,
                                 perms: Set<String> = emptySet(), boards: List<String> = emptyList()): Pair<String, String> {
        val pj = JSONObject(); perms.forEach { pj.put(it, true) }
        val o = accAdmin(JSONObject().put("action", "create").put("name", name).put("phone", phone).put("password", password)
            .put("manager", manager).put("perms", pj).put("boards", JSONArray(boards)))
        return o.getString("id") to o.getString("code")
    }
    suspend fun setAccountantPassword(id: String, password: String) { accAdmin(JSONObject().put("action", "set_password").put("acc", id).put("password", password)) }
    suspend fun setAccountantPhone(id: String, phone: String) { accAdmin(JSONObject().put("action", "set_phone").put("acc", id).put("phone", phone)) }
    suspend fun accountantCode(id: String): String = accAdmin(JSONObject().put("action", "ensure_code").put("acc", id)).getString("code")
    /** New code; with logoutAll everyone who entered with the old one is signed out. */
    suspend fun rotateAccountantCode(id: String, logoutAll: Boolean): String =
        accAdmin(JSONObject().put("action", "rotate").put("acc", id).put("logout_all", logoutAll)).getString("code")
    suspend fun logoutAccountant(id: String) { accAdmin(JSONObject().put("action", "logout").put("acc", id)) }
    suspend fun mySessions(): JSONObject = JSONObject(call("POST", rest("rpc/my_sessions"), "{}"))
    fun deviceId(): String = prefs.getString("device_id", null) ?: java.util.UUID.randomUUID().toString().also { prefs.edit().putString("device_id", it).apply() }
    /** Returns true when the owner cancelled this device's session: the caller must sign out. */
    suspend fun pingDevice(launch: Boolean): Boolean {
        val ver = try { appCtx.packageManager.getPackageInfo(appCtx.packageName, 0).versionName ?: "" } catch (e: Exception) { "" }
        val name = (android.os.Build.MANUFACTURER.replaceFirstChar { it.uppercase() } + " " + android.os.Build.MODEL).trim()
        return call("POST", rest("rpc/ping_device"), JSONObject().put("p_device", deviceId()).put("p_name", name)
            .put("p_version", ver).put("p_launch", launch).toString()).trim() == "true"
    }
    suspend fun revokeDevice(user: String, device: String) {
        call("POST", rest("rpc/revoke_device"), JSONObject().put("p_user", user).put("p_device", device).toString())
    }
    suspend fun accountantLinks(): JSONArray = JSONArray(call("GET", rest("accountant_links?select=*&order=created_at.desc")))
    suspend fun setAccountantActive(id: String, active: Boolean) {
        call("PATCH", rest("accountant_links?accountant_id=eq.$id"), JSONObject().put("active", active).toString(), prefer = "return=minimal")
    }
    /** Total ever collected per accountant (created_by -> amount). */
    suspend fun collectedByAccountant(): Map<String, Long> {
        val m = HashMap<String, Long>(); var off = 0
        while (true) {
            val a = JSONArray(call("GET", rest("payments?select=created_by,amount&note=not.like.%E2%8A%98*&deleted_at=is.null&order=created_at.asc&limit=1000&offset=$off")))
            for (i in 0 until a.length()) a.getJSONObject(i).let { o ->
                val k = o.optString("created_by", ""); m[k] = (m[k] ?: 0L) + o.optDouble("amount", 0.0).toLong() }
            if (a.length() < 1000) break
            off += 1000
        }
        return m
    }
    suspend fun monthPayments(month: String): JSONArray =
        JSONArray(call("GET", rest("payments?select=created_by,amount&deleted_at=is.null&month=eq.$month-01&limit=5000")))

    /** Permanently deletes this account and all its data. */
    suspend fun deleteMyAccount() {
        call("POST", rest("rpc/delete_my_account"), "{}")
    }

    suspend fun registerDevice(pushToken: String) {
        call("POST", rest("rpc/register_device"), JSONObject().put("p_token", pushToken).toString())
    }

    suspend fun unregisterDevice(pushToken: String) {
        try { call("POST", rest("rpc/unregister_device"), JSONObject().put("p_token", pushToken).toString()) }
        catch (e: Exception) { }
    }

    suspend fun notes(): List<Note> {
        val a = JSONArray(call("GET", rest("notifications?select=id,title,body,link,created_at&order=created_at.desc&limit=40")))
        val r = JSONArray(call("GET", rest("notification_reads?select=notification_id&limit=500")))
        val seen = HashSet<String>()
        for (i in 0 until r.length()) seen.add(r.getJSONObject(i).getString("notification_id"))
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Note(o.getString("id"), o.getString("title"), o.getString("body"), o.optString("link"),
                parseTime(o.getString("created_at")), seen.contains(o.getString("id")))
        }
    }

    suspend fun markRead(id: String) {
        try {
            call("POST", rest("notification_reads?on_conflict=owner_id,notification_id"),
                JSONObject().put("notification_id", id).toString())
        } catch (e: Exception) { }
    }

    fun logout() {
        val t = token
        token = null; userId = null; email = ""
        cloudUrl = null; cloudAnon = null; cloudToken = null
        synchronized(AutoBackup) { prefs.edit().clear().apply() }
        AutoBackup.pause(appCtx)
        // The next person on this phone starts with no permissions, no board list and no names from the previous login.
        Me.perms = emptySet(); Me.boardIds = emptySet(); Me.names = emptyMap(); dataOwner = null
        // End this session on the server too, so a copied login can no longer be used (best effort, never blocks or fails the sign-out).
        if (t != null) Thread {
            try {
                http.newCall(Request.Builder().url("$SUPABASE_URL/auth/v1/logout?scope=local").header("apikey", SUPABASE_KEY)
                    .header("Authorization", "Bearer $t").post("{}".toRequestBody(json)).build()).execute().close()
            } catch (e: Exception) { }
        }.start()
    }

    // ----- backup to the owner's Telegram, and how long old data stays online -----
    class TgStatus(val available: Boolean, val username: String, val linked: Boolean)
    suspend fun tgStatus(): TgStatus {
        val r = JSONObject(call("POST", "$SUPABASE_URL/functions/v1/tg-link", JSONObject().put("action", "status").toString()))
        return TgStatus(r.optBoolean("available"), r.optString("username"), r.optBoolean("linked"))
    }
    suspend fun tgLinkUrl(): String =
        JSONObject(call("POST", "$SUPABASE_URL/functions/v1/tg-link", JSONObject().put("action", "code").toString())).getString("link")
    suspend fun tgUnlink() { call("POST", "$SUPABASE_URL/functions/v1/tg-link", JSONObject().put("action", "unlink").toString()) }

    class Retention(val months: Int, val pending: Int)
    suspend fun myRetention(): Retention {
        val r = JSONObject(call("POST", rest("rpc/my_retention"), "{}"))
        return Retention(r.optInt("months", 6), if (r.isNull("pending")) 0 else r.optInt("pending"))
    }
    suspend fun requestRetention(months: Int) { call("POST", rest("rpc/request_retention"), JSONObject().put("p_months", months).toString()) }

    /** Rows the server removed for good (bin items older than 15 days): tbl, id, purged_at. */
    suspend fun purgedSince(since: String?, offset: Int): JSONArray {
        val f = if (since == null) "" else "&purged_at=gte." + java.net.URLEncoder.encode(since, "UTF-8")
        return JSONArray(call("GET", rest("purge_log?select=tbl,row_id,purged_at$f&order=purged_at.asc,row_id.asc&limit=1000&offset=$offset")))
    }

    private fun rest(p: String): String {
        val cu = cloudUrl
        val first = p.substringBefore('?').substringBefore('/')
        return if (cu != null && first in dataTables) "$cu/rest/v1/$p" else "$SUPABASE_URL/rest/v1/$p"
    }

    private fun parseTime(s: String): Long {
        val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
        f.timeZone = TimeZone.getTimeZone("UTC")
        return f.parse(s.take(19))?.time ?: 0L
    }

    suspend fun myProfile(): Profile? {
        val a = JSONArray(call("GET", rest("profiles?select=owner_name,phone,generator_name,governorate,area")))
        if (a.length() == 0) return null
        val o = a.getJSONObject(0)
        return Profile(o.optString("owner_name"), o.optString("phone"), o.optString("generator_name"),
            o.optString("governorate"), o.optString("area"))
    }

    /** Keeps the name that appears on subscriber statement links in step with the name set on the phone. */
    suspend fun setGeneratorName(name: String) {
        val id = userId ?: return
        call("PATCH", rest("profiles?owner_id=eq.$id"), JSONObject().put("generator_name", name).toString(), prefer = "return=minimal")
    }

    suspend fun myLicense(): License? {
        val a = JSONArray(call("GET", rest("licenses?select=plan,starts_at,expires_at,active")))
        if (a.length() == 0) return null
        val o = a.getJSONObject(0)
        return License(o.getString("plan"), parseTime(o.getString("starts_at")),
            parseTime(o.getString("expires_at")), o.getBoolean("active"))
    }

    suspend fun settings(): RemoteSettings {
        val a = JSONArray(call("GET", rest("app_config?select=key,value"), auth = false))
        val m = HashMap<String, Any?>()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            m[o.getString("key")] = o.opt("value")
        }
        fun s(k: String) = (m[k] as? String).orEmpty().trim()
        return RemoteSettings(
            whatsappNumber = s("contact_whatsapp"),
            whatsappLink = s("link_whatsapp"),
            telegramLink = s("link_telegram"),
            supportLink = s("link_support"),
            websiteLink = s("link_website"),
            notice = s("notice"),
            maintenance = (m["maintenance"] as? Boolean) ?: false
        )
    }
}
