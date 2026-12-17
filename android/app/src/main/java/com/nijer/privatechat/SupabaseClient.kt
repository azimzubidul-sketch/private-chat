package com.nijer.privatechat

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Supabase REST client — plain HttpURLConnection, no external library.
 * Shob network call background thread theke korte hobe (MainActivity
 * ekta executor diye call kore).
 */
class SupabaseClient(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("private_chat", Context.MODE_PRIVATE)

    var accessToken: String? = prefs.getString("access_token", null)
        private set
    var refreshToken: String? = prefs.getString("refresh_token", null)
        private set
    var uid: String? = prefs.getString("uid", null)
        private set
    private var expiresAtMs: Long = prefs.getLong("expires_at", 0L)

    var displayName: String
        get() = prefs.getString("display_name", "") ?: ""
        set(value) = prefs.edit().putString("display_name", value).apply()

    val hasSession: Boolean get() = accessToken != null && uid != null

    class SessionExpiredException : Exception("SESSION_EXPIRED")

    // ---------------- Auth ----------------

    fun login(email: String, password: String) {
        val body = JSONObject().put("email", email).put("password", password)
        saveAuthResponse(request("POST", "/auth/v1/token?grant_type=password", body, auth = false))
    }

    fun logout() {
        accessToken = null; refreshToken = null; uid = null; expiresAtMs = 0L
        prefs.edit()
            .remove("access_token").remove("refresh_token")
            .remove("uid").remove("expires_at")
            .apply()
    }

    /** Access token expire hole refresh token diye notun token ane. */
    @Synchronized
    fun ensureSession(): Boolean {
        if (!hasSession) return false
        if (expiresAtMs > System.currentTimeMillis() + 60_000) return true
        val rt = refreshToken ?: return false
        return try {
            val body = JSONObject().put("refresh_token", rt)
            saveAuthResponse(request("POST", "/auth/v1/token?grant_type=refresh_token", body, auth = false))
            true
        } catch (e: Exception) {
            logout(); false
        }
    }

    private fun saveAuthResponse(data: JSONObject) {
        accessToken = data.optString("access_token").ifEmpty { null }
        refreshToken = data.optString("refresh_token").ifEmpty { null }
        uid = data.optJSONObject("user")?.optString("id")?.ifEmpty { null }
        expiresAtMs = System.currentTimeMillis() + data.optLong("expires_in", 3600) * 1000
        prefs.edit()
            .putString("access_token", accessToken)
            .putString("refresh_token", refreshToken)
            .putString("uid", uid)
            .putLong("expires_at", expiresAtMs)
            .apply()
    }

    // ---------------- Chat data ----------------

    data class Message(
        val id: String, val senderId: String, val body: String,
        val createdAtMs: Long, val seen: Boolean
    )

    data class Presence(
        val userId: String, val displayName: String,
        val lastSeenMs: Long, val isTyping: Boolean
    ) {
        val isOnline: Boolean
            get() = System.currentTimeMillis() - lastSeenMs < ONLINE_WINDOW_MS
    }

    fun fetchMessages(): List<Message> {
        val arr = apiArray(
            "GET",
            "/rest/v1/messages?select=id,sender_id,body,created_at,seen_at" +
                "&order=created_at.asc&limit=300",
            null
        )
        val out = ArrayList<Message>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                Message(
                    id = o.optString("id"),
                    senderId = o.optString("sender_id"),
                    body = o.optString("body"),
                    createdAtMs = parseIso(o.optString("created_at")),
                    seen = !o.isNull("seen_at")
                )
            )
        }
        return out
    }

    fun sendMessage(body: String) {
        val payload = JSONObject().put("sender_id", uid).put("body", body)
        api("POST", "/rest/v1/messages", payload)
    }

    /** Oporjoner na-dekha message gulo seen mark kore. */
    fun markSeen() {
        val payload = JSONObject().put("seen_at", isoNow())
        api("PATCH", "/rest/v1/messages?sender_id=neq.$uid&seen_at=is.null", payload)
    }

    fun heartbeat(isTyping: Boolean) {
        val payload = JSONObject()
            .put("user_id", uid)
            .put("display_name", displayName.ifEmpty { "Partner" })
            .put("last_seen_at", isoNow())
            .put("is_typing", isTyping)
        api(
            "POST", "/rest/v1/presence?on_conflict=user_id", payload,
            extraHeaders = mapOf("Prefer" to "resolution=merge-duplicates")
        )
    }

    /** Oporjoner presence (nil dot-er jonno), na thakle null. */
    fun fetchOtherPresence(): Presence? {
        val arr = apiArray(
            "GET",
            "/rest/v1/presence?select=user_id,display_name,last_seen_at,is_typing",
            null
        )
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.optString("user_id") != uid) {
                return Presence(
                    userId = o.optString("user_id"),
                    displayName = o.optString("display_name", "Partner"),
                    lastSeenMs = parseIso(o.optString("last_seen_at")),
                    isTyping = o.optBoolean("is_typing", false)
                )
            }
        }
        return null
    }

    // ---------------- HTTP plumbing ----------------

    private fun api(method: String, path: String, body: JSONObject?,
                    extraHeaders: Map<String, String> = emptyMap()): String {
        if (!ensureSession()) throw SessionExpiredException()
        return requestRaw(method, path, body, auth = true, extraHeaders = extraHeaders)
    }

    private fun apiArray(method: String, path: String, body: JSONObject?): JSONArray {
        val text = api(method, path, body)
        return if (text.isBlank()) JSONArray() else JSONArray(text)
    }

    private fun request(method: String, path: String, body: JSONObject?, auth: Boolean): JSONObject {
        val text = requestRaw(method, path, body, auth, emptyMap())
        return if (text.isBlank()) JSONObject() else JSONObject(text)
    }

    private fun requestRaw(
        method: String, path: String, body: JSONObject?,
        auth: Boolean, extraHeaders: Map<String, String>
    ): String {
        val conn = URL(Config.SUPABASE_URL + path).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("apikey", Config.SUPABASE_ANON_KEY)
            conn.setRequestProperty("Content-Type", "application/json")
            if (auth) conn.setRequestProperty("Authorization", "Bearer $accessToken")
            for ((k, v) in extraHeaders) conn.setRequestProperty(k, v)
            if (body != null) {
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() }
            } ?: ""
            if (code == 401 && auth) {
                logout()
                throw SessionExpiredException()
            }
            if (code !in 200..299) {
                val msg = try {
                    val o = JSONObject(text)
                    o.optString("error_description")
                        .ifEmpty { o.optString("msg") }
                        .ifEmpty { o.optString("message") }
                        .ifEmpty { text.take(200) }
                } catch (e: Exception) {
                    text.take(200)
                }
                throw Exception("Server error $code: $msg")
            }
            return text
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val ONLINE_WINDOW_MS = 25_000L

        fun isoNow(): String {
            val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            fmt.timeZone = TimeZone.getTimeZone("UTC")
            return fmt.format(Date())
        }

        /** Supabase timestamptz parse: "2026-12-14T13:35:00.123456+00:00" */
        fun parseIso(raw: String): Long {
            if (raw.isEmpty()) return 0L
            // Microsecond (6 digit) ke millisecond (3 digit) e namiye ano,
            // noile SimpleDateFormat setake boro millisecond hishabe pore felbe.
            val s = raw.replace(Regex("""\.(\d{3})\d+"""), ".$1")
            val patterns = listOf(
                "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
                "yyyy-MM-dd'T'HH:mm:ssXXX",
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ss'Z'"
            )
            for (p in patterns) {
                try {
                    val fmt = SimpleDateFormat(p, Locale.US)
                    if (p.endsWith("'Z'")) fmt.timeZone = TimeZone.getTimeZone("UTC")
                    return fmt.parse(s)?.time ?: 0L
                } catch (e: Exception) {
                    // porer pattern try koro
                }
            }
            return 0L
        }
    }
}
