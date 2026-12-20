package com.mawlida.plus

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

const val SUPABASE_URL = "https://xooigohbmeuparymfuaq.supabase.co"
const val SUPABASE_KEY = "sb_publishable_bcUAo41R137CiZ8dTUF5_Q_obcKNVvC"

class ApiException(msg: String) : Exception(msg)

data class Profile(
    val id: String, val email: String, val username: String,
    val fullName: String, val role: String, val active: Boolean
)
data class Subscriber(
    val id: String, val name: String, val phone: String,
    val amps: Double, val gold: Boolean
)
data class Payment(
    val id: String, val subscriberId: String, val amount: Double,
    val period: String, val note: String, val paidAt: String
)

class Api(ctx: Context) {
    private val http = OkHttpClient()
    private val prefs = ctx.getSharedPreferences("auth", Context.MODE_PRIVATE)
    private val json = "application/json".toMediaType()
    var token: String? = null
    var userId: String? = null

    private suspend fun call(
        method: String, url: String, body: String? = null,
        auth: Boolean = true, prefer: String? = null
    ): String = withContext(Dispatchers.IO) {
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
            http.newCall(b.build()).execute().use { r ->
                val t = r.body?.string().orEmpty()
                if (!r.isSuccessful) throw ApiException(errText(t))
                t
            }
        } catch (e: IOException) {
            throw ApiException("تعذر الاتصال بالإنترنت")
        }
    }

    private fun errText(t: String): String {
        val m = try {
            val o = JSONObject(t)
            o.optString("error_description").ifEmpty {
                o.optString("msg").ifEmpty {
                    o.optString("message").ifEmpty { o.optString("error") }
                }
            }
        } catch (e: Exception) { t }
        return when {
            m.contains("Invalid login", true) -> "اسم المستخدم أو كلمة المرور غير صحيحة"
            m.contains("banned", true) -> "هذا الحساب موقوف"
            m.isBlank() -> "حدث خطأ غير متوقع"
            else -> m
        }
    }

    private fun save(o: JSONObject) {
        token = o.getString("access_token")
        userId = o.getJSONObject("user").getString("id")
        prefs.edit().putString("refresh", o.getString("refresh_token")).apply()
    }

    suspend fun restore(): Boolean {
        val rt = prefs.getString("refresh", null) ?: return false
        return try {
            val r = call("POST", "$SUPABASE_URL/auth/v1/token?grant_type=refresh_token",
                JSONObject().put("refresh_token", rt).toString(), auth = false)
            save(JSONObject(r)); true
        } catch (e: Exception) { false }
    }

    suspend fun login(identifier: String, password: String) {
        var email = identifier.trim()
        if (!email.contains("@")) {
            val r = call("POST", "$SUPABASE_URL/rest/v1/rpc/email_for_login",
                JSONObject().put("identifier", email).toString(), auth = false)
            email = r.trim().removeSurrounding("\"")
            if (email.isEmpty() || email == "null") throw ApiException("اسم المستخدم أو كلمة المرور غير صحيحة")
        }
        val r = call("POST", "$SUPABASE_URL/auth/v1/token?grant_type=password",
            JSONObject().put("email", email).put("password", password).toString(), auth = false)
        save(JSONObject(r))
    }

    fun logout() {
        token = null; userId = null
        prefs.edit().clear().apply()
    }

    private fun rest(p: String) = "$SUPABASE_URL/rest/v1/$p"
    private fun arr(s: String) = JSONArray(s)

    private fun toProfile(o: JSONObject) = Profile(
        o.getString("id"), o.getString("email"), o.optString("username", ""),
        o.optString("full_name", ""), o.getString("role"), o.getBoolean("active")
    )
    private fun JSONObject.str(k: String) = if (isNull(k)) "" else getString(k)

    suspend fun myProfile(): Profile =
        toProfile(arr(call("GET", rest("profiles?id=eq.$userId&select=*"))).getJSONObject(0))

    suspend fun owners(): List<Profile> {
        val a = arr(call("GET", rest("profiles?role=eq.owner&select=*&order=created_at.desc")))
        return (0 until a.length()).map { toProfile(a.getJSONObject(it)) }
    }

    suspend fun prices(): Pair<Double, Double> {
        val o = arr(call("GET", rest("settings?owner_id=eq.$userId&select=*"))).getJSONObject(0)
        return o.getDouble("normal_price") to o.getDouble("gold_price")
    }

    suspend fun savePrices(normal: Double, gold: Double) {
        call("PATCH", rest("settings?owner_id=eq.$userId"),
            JSONObject().put("normal_price", normal).put("gold_price", gold)
                .put("updated_at", java.time.Instant.now().toString()).toString(),
            prefer = "return=minimal")
    }

    suspend fun subscribers(): List<Subscriber> {
        val a = arr(call("GET", rest("subscribers?select=*&order=created_at.desc")))
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Subscriber(o.getString("id"), o.getString("name"), o.str("phone"),
                o.getDouble("amps"), o.getString("type") == "gold")
        }
    }

    suspend fun saveSubscriber(id: String?, name: String, phone: String, amps: Double, gold: Boolean) {
        val body = JSONObject().put("name", name).put("phone", phone).put("amps", amps)
            .put("type", if (gold) "gold" else "normal").toString()
        if (id == null) call("POST", rest("subscribers"), body, prefer = "return=minimal")
        else call("PATCH", rest("subscribers?id=eq.$id"), body, prefer = "return=minimal")
    }

    suspend fun deleteSubscriber(id: String) { call("DELETE", rest("subscribers?id=eq.$id")) }

    private fun toPayments(s: String): List<Payment> {
        val a = arr(s)
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Payment(o.getString("id"), o.getString("subscriber_id"), o.getDouble("amount"),
                o.getString("period"), o.str("note"), o.getString("paid_at"))
        }
    }

    suspend fun paymentsOfPeriod(period: String) =
        toPayments(call("GET", rest("payments?period=eq.$period&select=*")))

    suspend fun paymentsOf(subId: String) =
        toPayments(call("GET", rest("payments?subscriber_id=eq.$subId&select=*&order=paid_at.desc&limit=30")))

    suspend fun addPayment(subId: String, amount: Double, period: String, note: String) {
        call("POST", rest("payments"),
            JSONObject().put("subscriber_id", subId).put("amount", amount)
                .put("period", period).put("note", note).toString(), prefer = "return=minimal")
    }

    suspend fun deletePayment(id: String) { call("DELETE", rest("payments?id=eq.$id")) }

    suspend fun admin(body: JSONObject) {
        call("POST", "$SUPABASE_URL/functions/v1/admin-users", body.toString())
    }
}
