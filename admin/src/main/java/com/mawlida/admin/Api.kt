package com.mawlida.admin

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
import java.util.Date
import java.util.Locale
import java.util.TimeZone

const val SUPABASE_URL = "https://xooigohbmeuparymfuaq.supabase.co"
const val SUPABASE_KEY = "sb_publishable_bcUAo41R137CiZ8dTUF5_Q_obcKNVvC"

class ApiException(msg: String) : Exception(msg)

data class Owner(
    val id: String, val ownerName: String, val phone: String, val generatorName: String,
    val governorate: String, val area: String,
    val plan: String, val startsAt: Long, val expiresAt: Long, val active: Boolean, val hasLicense: Boolean,
    val email: String = "",
    val deletedAt: Long = 0L, val purgeAt: Long = 0L, val deletedByOwner: Boolean = false
) {
    val trashed: Boolean get() = deletedAt > 0
    fun trashDaysLeft(now: Long = System.currentTimeMillis()): Int =
        if (purgeAt <= now) 0 else (((purgeAt - now) + 86_399_999L) / 86_400_000L).toInt()
    fun daysLeft(now: Long = System.currentTimeMillis()): Int =
        if (expiresAt <= now) 0 else (((expiresAt - now) + 86_399_999L) / 86_400_000L).toInt()
}

data class SendResult(val push: String, val sent: Int, val failed: Int)

class Api(ctx: Context) {
    private val http = OkHttpClient()
    private val prefs = ctx.getSharedPreferences("admin_auth", Context.MODE_PRIVATE)
    private val json = "application/json".toMediaType()
    var token: String? = null
    var email: String = ""

    private suspend fun raw(
        method: String, url: String, body: String? = null, auth: Boolean = true, prefer: String? = null
    ): Pair<Int, String> = withContext(Dispatchers.IO) {
        val b = Request.Builder().url(url)
            .header("apikey", SUPABASE_KEY)
            .header("Authorization", "Bearer " + (if (auth) token ?: SUPABASE_KEY else SUPABASE_KEY))
        if (prefer != null) b.header("Prefer", prefer)
        val rb = when {
            body != null -> body.toRequestBody(json)
            method == "GET" || method == "DELETE" -> null
            else -> "".toRequestBody(json)
        }
        b.method(method, rb)
        try {
            http.newCall(b.build()).execute().use { r -> Pair(r.code, r.body?.string().orEmpty()) }
        } catch (e: IOException) {
            throw ApiException("تعذر الاتصال بالإنترنت")
        }
    }

    private suspend fun call(
        method: String, url: String, body: String? = null, auth: Boolean = true, prefer: String? = null
    ): String {
        var (code, text) = raw(method, url, body, auth, prefer)
        if (code == 401 && auth && refresh()) {
            val again = raw(method, url, body, auth, prefer)
            code = again.first; text = again.second
        }
        if (code !in 200..299) throw ApiException(errText(text))
        return text
    }

    private suspend fun refresh(): Boolean {
        val rt = prefs.getString("refresh", null) ?: return false
        return try {
            val (code, t) = raw("POST", "$SUPABASE_URL/auth/v1/token?grant_type=refresh_token",
                JSONObject().put("refresh_token", rt).toString(), auth = false)
            if (code in 200..299) { save(JSONObject(t)); true } else false
        } catch (e: Exception) { false }
    }

    private fun errText(t: String): String {
        val o = try { JSONObject(t) } catch (e: Exception) { null }
        val m = o?.let {
            it.optString("error_description").ifEmpty {
                it.optString("msg").ifEmpty { it.optString("message").ifEmpty { it.optString("error") } }
            }
        } ?: t
        return when {
            m.contains("Invalid login", true) -> "البريد أو كلمة المرور غير صحيحة"
            m.contains("violates check constraint", true) -> "قيمة غير مقبولة (الروابط يجب أن تبدأ بـ https والرقم أرقام فقط)"
            m.contains("row-level security", true) || m.contains("forbidden", true) -> "غير مسموح"
            m.contains("rate limit", true) || m.contains("too many", true) -> "محاولات كثيرة، حاول بعد قليل"
            m.isBlank() -> "حدث خطأ غير متوقع"
            else -> m.take(160)
        }
    }

    private fun save(o: JSONObject) {
        token = o.getString("access_token")
        email = o.getJSONObject("user").optString("email", email)
        prefs.edit().putString("refresh", o.getString("refresh_token")).apply()
    }

    private fun rest(p: String) = "$SUPABASE_URL/rest/v1/$p"

    /** True when the signed-in account is the administrator. */
    suspend fun isAdmin(): Boolean = call("POST", rest("rpc/is_admin"), "{}").trim() == "true"

    suspend fun restore(): Boolean {
        if (!refresh()) return false
        if (isAdmin()) return true
        logout(); return false
    }

    suspend fun login(email: String, password: String) {
        val r = call("POST", "$SUPABASE_URL/auth/v1/token?grant_type=password",
            JSONObject().put("email", email.trim()).put("password", password).toString(), auth = false)
        save(JSONObject(r))
        if (!isAdmin()) { logout(); throw ApiException("هذا الحساب غير مسموح له بالدخول هنا") }
    }

    suspend fun changePassword(current: String, newPassword: String) {
        if (email.isEmpty()) throw ApiException("أعد تسجيل الدخول ثم حاول مرة أخرى")
        try { login(email, current) } catch (e: ApiException) { throw ApiException("كلمة المرور الحالية غير صحيحة") }
        call("PUT", "$SUPABASE_URL/auth/v1/user", JSONObject().put("password", newPassword).toString())
    }

    suspend fun signOutOthers() {
        call("POST", "$SUPABASE_URL/auth/v1/logout?scope=others", "{}")
    }

    fun logout() {
        val old = token
        // End the login on the server too (best effort), not only on this phone.
        if (old != null) Thread {
            try {
                http.newCall(okhttp3.Request.Builder().url("$SUPABASE_URL/auth/v1/logout?scope=local")
                    .header("Authorization", "Bearer $old").header("apikey", SUPABASE_KEY)
                    .post("{}".toRequestBody("application/json".toMediaType())).build()).execute().close()
            } catch (e: Exception) { }
        }.start()
        token = null; email = ""
        prefs.edit().clear().apply()
    }

    fun iso(ms: Long): String {
        val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        f.timeZone = TimeZone.getTimeZone("UTC")
        return f.format(Date(ms))
    }

    private fun parseTime(s: String): Long {
        val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
        f.timeZone = TimeZone.getTimeZone("UTC")
        return f.parse(s.take(19))?.time ?: 0L
    }

    suspend fun owners(): List<Owner> {
        val ps = JSONArray(call("GET", rest(
            "profiles?select=owner_id,owner_name,phone,generator_name,governorate,area,deleted_at,purge_at,deleted_by_owner&order=created_at.desc&limit=1000")))
        val ls = JSONArray(call("GET", rest("licenses?select=owner_id,plan,starts_at,expires_at,active&limit=1000")))
        val emails = HashMap<String, String>()
        try {
            val es = JSONArray(call("POST", rest("rpc/admin_owner_emails"), "{}"))
            for (i in 0 until es.length()) es.getJSONObject(i).let { emails[it.getString("owner_id")] = it.optString("email") }
        } catch (e: Exception) { }
        val byOwner = HashMap<String, JSONObject>()
        for (i in 0 until ls.length()) byOwner[ls.getJSONObject(i).getString("owner_id")] = ls.getJSONObject(i)
        return (0 until ps.length()).map {
            val p = ps.getJSONObject(it)
            val id = p.getString("owner_id")
            val l = byOwner[id]
            Owner(id, p.optString("owner_name"), p.optString("phone"), p.optString("generator_name"),
                p.optString("governorate"), p.optString("area"),
                l?.optString("plan") ?: "", l?.let { x -> parseTime(x.getString("starts_at")) } ?: 0L,
                l?.let { x -> parseTime(x.getString("expires_at")) } ?: 0L,
                l?.optBoolean("active") ?: false, l != null, emails[id] ?: "",
                if (p.isNull("deleted_at")) 0L else parseTime(p.getString("deleted_at")),
                if (p.isNull("purge_at")) 0L else parseTime(p.getString("purge_at")),
                p.optBoolean("deleted_by_owner", false))
        }
    }

    data class OwnerUsage(val ownerId: String, val rows: Long, val bytes: Long)
    data class StorageStats(val dbBytes: Long, val limitBytes: Long, val owners: List<OwnerUsage>)

    suspend fun storageStats(): StorageStats {
        val j = JSONObject(call("POST", rest("rpc/admin_storage_stats"), "{}"))
        val a = j.getJSONArray("owners")
        return StorageStats(j.getLong("db_bytes"), j.getLong("limit_bytes"), (0 until a.length()).map {
            val o = a.getJSONObject(it); OwnerUsage(o.getString("owner_id"), o.getLong("rows"), o.getLong("bytes"))
        })
    }

    suspend fun saveLicense(ownerId: String, plan: String, startsAt: Long, expiresAt: Long, active: Boolean) {
        val body = JSONObject().put("plan", plan).put("starts_at", iso(startsAt))
            .put("expires_at", iso(expiresAt)).put("active", active).toString()
        call("PATCH", rest("licenses?owner_id=eq.$ownerId"), body)
    }

    /** Moves an account to the trash; it can be restored until [days] pass, then it is erased for good. */
    suspend fun trashOwner(ownerId: String, days: Int) {
        call("POST", rest("rpc/admin_trash_owner"), JSONObject().put("p_owner", ownerId).put("p_days", days).toString())
    }

    suspend fun restoreOwner(ownerId: String) {
        call("POST", rest("rpc/admin_restore_owner"), JSONObject().put("p_owner", ownerId).toString())
    }

    suspend fun purgeOwner(ownerId: String) {
        call("POST", rest("rpc/admin_purge_owner"), JSONObject().put("p_owner", ownerId).toString())
    }

    suspend fun config(): Map<String, Any?> {
        val a = JSONArray(call("GET", rest("app_config?select=key,value")))
        val m = HashMap<String, Any?>()
        for (i in 0 until a.length()) m[a.getJSONObject(i).getString("key")] = a.getJSONObject(i).opt("value")
        return m
    }

    suspend fun setConfig(key: String, value: Any) {
        val body = JSONObject().put("key", key).put("value", value).toString()
        call("POST", rest("app_config?on_conflict=key"), body, prefer = "resolution=merge-duplicates")
    }

    /** Sets a new password for an owner. Returns the generated password when none was given; the old one is never readable. */
    suspend fun setOwnerPassword(ownerId: String, password: String): String? {
        val o = JSONObject().put("owner_id", ownerId)
        if (password.isNotEmpty()) o.put("password", password)
        val r = JSONObject(call("POST", "$SUPABASE_URL/functions/v1/admin-set-password", o.toString()))
        return if (r.has("password")) r.getString("password") else null
    }

    suspend fun send(title: String, body: String, link: String, targetOwner: String?): SendResult {
        val o = JSONObject().put("title", title).put("body", body).put("link", link)
        if (targetOwner != null) o.put("target_owner", targetOwner)
        val r = JSONObject(call("POST", "$SUPABASE_URL/functions/v1/send-notification", o.toString()))
        return SendResult(r.optString("push"), r.optInt("sent"), r.optInt("failed"))
    }

    // ----- telegram backup bot -----
    data class BotStatus(val connected: Boolean, val username: String, val linkedOwners: Int)
    suspend fun botStatus(): BotStatus {
        val r = JSONObject(call("POST", "$SUPABASE_URL/functions/v1/tg-admin", JSONObject().put("action", "status").toString()))
        return BotStatus(r.optBoolean("connected"), r.optString("username"), r.optInt("linked_owners"))
    }
    suspend fun botSetToken(token: String): String {
        val r = JSONObject(call("POST", "$SUPABASE_URL/functions/v1/tg-admin", JSONObject().put("action", "set_token").put("token", token).toString()))
        return r.optString("username")
    }
    suspend fun botRemove() { call("POST", "$SUPABASE_URL/functions/v1/tg-admin", JSONObject().put("action", "remove").toString()) }

    // ----- retention requests -----
    data class RetentionReq(val ownerId: String, val months: Int, val pending: Int)
    suspend fun retentionRequests(): List<RetentionReq> {
        val a = JSONArray(call("POST", rest("rpc/admin_retention_requests"), "{}"))
        return (0 until a.length()).map { val o = a.getJSONObject(it); RetentionReq(o.getString("owner_id"), o.getInt("months"), o.getInt("pending")) }
    }
    suspend fun decideRetention(ownerId: String, approve: Boolean, months: Int) {
        call("POST", rest("rpc/admin_decide_retention"), JSONObject().put("p_owner", ownerId).put("p_approve", approve).put("p_months", months).toString())
    }

    // ----- private clouds (admin only; the server never returns the saved access token) -----
    class CloudInfo(val mode: String, val pending: Int, val dataMoved: Boolean, val copying: Boolean, val purged: Boolean = false)
    private suspend fun cloudCall(o: JSONObject): JSONObject {
        val t = call("POST", "$SUPABASE_URL/functions/v1/cloud-admin", o.toString())
        return JSONObject(t)
    }
    /** null = this owner has no private cloud yet (stays on the central cloud). */
    suspend fun cloudStatus(ownerId: String): CloudInfo? {
        val r = cloudCall(JSONObject().put("action", "status").put("owner_id", ownerId))
        val a = r.optJSONArray("clouds") ?: return null
        if (a.length() == 0) return null
        val c = a.getJSONObject(0)
        return CloudInfo(c.optString("mode"), c.optInt("pending"), !c.isNull("data_moved_at"), !c.isNull("copy_started_at") && c.isNull("data_moved_at"), !c.isNull("central_purged_at"))
    }
    suspend fun cloudSave(ownerId: String, url: String, accessToken: String) {
        cloudCall(JSONObject().put("action", "save").put("owner_id", ownerId).put("url", url).put("access_token", accessToken))
    }
    /** Pushes the pending schema changes to the owner's private cloud; returns how many were applied. */
    suspend fun cloudApply(ownerId: String): Int =
        cloudCall(JSONObject().put("action", "apply").put("owner_id", ownerId)).optInt("applied")
    /** Copies the owner's data in chunks until finished. [progress] gets e.g. "3/14". */
    suspend fun cloudCopyData(ownerId: String, progress: (String) -> Unit) {
        var cursor: JSONObject? = null
        while (true) {
            val o = JSONObject().put("action", "migrate_data").put("owner_id", ownerId)
            if (cursor != null) o.put("cursor", cursor)
            val r = cloudCall(o)
            if (r.optBoolean("done")) return
            cursor = r.getJSONObject("cursor"); progress(r.optString("step"))
        }
    }
    /** Moves the account for good: locks the central copy, copies the last changes, checks every table. */
    suspend fun cloudActivate(ownerId: String) { cloudCall(JSONObject().put("action", "activate").put("owner_id", ownerId)) }
    /** Deletes the owner's data from the central cloud for good. The server first proves that the private cloud holds every row. */
    suspend fun cloudPurgeCentral(ownerId: String) { cloudCall(JSONObject().put("action", "purge_central").put("owner_id", ownerId).put("confirm", "purge")) }
    suspend fun cloudForget(ownerId: String) { cloudCall(JSONObject().put("action", "forget").put("owner_id", ownerId)) }
}
