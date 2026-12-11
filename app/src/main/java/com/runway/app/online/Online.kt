package com.runway.app.online

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Something the person can be told: no connection, wrong password, and so on. */
class Failure(message: String) : Exception(message)

/**
 * The only code in GoPo that talks to the internet, and only after the person signs in.
 * The key below is Supabase's publishable key. It is meant to be public: what a person can
 * reach is decided by the access rules on the server.
 */
object Online {
    private const val BASE = "https://bericisyvasankuhubsz.supabase.co"
    private const val KEY = "sb_publishable_H-yGvsbXGetIm3EC1E6HQw_h9_I9G3o"
    private const val TIMEOUT = 20_000

    private lateinit var prefs: android.content.SharedPreferences

    var email by mutableStateOf<String?>(null)
        private set
    val signedIn get() = email != null
    var userId: String = ""
        private set

    fun load(context: Context) {
        prefs = context.applicationContext.getSharedPreferences("online", Context.MODE_PRIVATE)
        email = prefs.getString("email", null)?.takeIf { prefs.getString("refresh", null) != null }
        userId = prefs.getString("user", "").orEmpty()
    }

    private fun store(session: JSONObject) {
        val user = session.getJSONObject("user")
        prefs.edit()
            .putString("access", session.getString("access_token"))
            .putString("refresh", session.getString("refresh_token"))
            .putLong("expires", System.currentTimeMillis() + session.optLong("expires_in", 3600) * 1000)
            .putString("email", user.optString("email"))
            .putString("user", user.getString("id"))
            .apply()
        userId = user.getString("id")
        email = user.optString("email")
    }

    suspend fun signIn(email: String, password: String) {
        store(JSONObject(call("POST", "/auth/v1/token?grant_type=password", JSONObject().put("email", email).put("password", password), null)))
    }

    suspend fun signUp(email: String, password: String) {
        val text = call("POST", "/auth/v1/signup", JSONObject().put("email", email).put("password", password), null)
        val json = JSONObject(text)
        // Without a session the project is asking for email confirmation, which this app does not handle.
        if (!json.has("access_token")) throw Failure("This email is already registered. Try signing in.")
        store(json)
    }

    /** Emails a link that opens GoPo to choose a new password. */
    suspend fun requestReset(email: String) {
        call("POST", "/auth/v1/recover?redirect_to=" + java.net.URLEncoder.encode("gopo://reset", "UTF-8"), JSONObject().put("email", email), null)
    }

    /** The short-lived token from a reset link, held until the new password is chosen. */
    private var resetToken: String? = null
    val resetPending get() = resetToken != null

    fun holdReset(token: String) {
        resetToken = token
    }

    /** Sets the new password with the token from the link, then signs in with it. */
    suspend fun finishReset(newPassword: String) {
        val token = resetToken ?: throw Failure("This reset link has expired. Ask for a new one.")
        val user = JSONObject(call("PUT", "/auth/v1/user", JSONObject().put("password", newPassword), token))
        resetToken = null
        signIn(user.getString("email"), newPassword)
    }

    /** Deletes the account and everything online that belongs to it. Money records on the phone are not touched. */
    suspend fun deleteAccount() {
        rpc("delete_my_account", JSONObject())
        signOut()
    }

    fun signOut() {
        prefs.edit().clear().apply()
        email = null
        userId = ""
    }

    private suspend fun token(): String {
        val refresh = prefs.getString("refresh", null) ?: throw Failure("Sign in first.")
        if (prefs.getLong("expires", 0) - 60_000 > System.currentTimeMillis()) return prefs.getString("access", "").orEmpty()
        try {
            store(JSONObject(call("POST", "/auth/v1/token?grant_type=refresh_token", JSONObject().put("refresh_token", refresh), null)))
        } catch (_: SessionEnded) {
            // A refused refresh means the sign-in has ended. A dropped connection must not sign anyone out.
            signOut()
            throw Failure("Your sign-in ended. Please sign in again.")
        }
        return prefs.getString("access", "").orEmpty()
    }

    private class SessionEnded : Exception()

    /** Calls a database function. */
    suspend fun rpc(name: String, args: JSONObject): String = call("POST", "/rest/v1/rpc/$name", args, token())

    /** Reads rows the signed-in person is allowed to see. */
    suspend fun rows(path: String): JSONArray = JSONArray(call("GET", "/rest/v1/$path", null, token()))

    /** Asks the companion. [summary] holds totals only. */
    suspend fun ask(question: String, summary: String): String {
        val body = JSONObject().put("question", question).put("summary", summary)
        return JSONObject(call("POST", "/functions/v1/companion", body, token())).getString("answer")
    }

    private suspend fun call(method: String, path: String, body: JSONObject?, bearer: String?): String = withContext(Dispatchers.IO) {
        val connection = URL(BASE + path).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = TIMEOUT
            connection.readTimeout = TIMEOUT
            connection.setRequestProperty("apikey", KEY)
            connection.setRequestProperty("Authorization", "Bearer " + (bearer ?: KEY))
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code in 200..299) return@withContext text
            if (path.contains("grant_type=refresh_token") && code in 400..401) throw SessionEnded()
            throw Failure(explain(code, text))
        } catch (e: IOException) {
            throw Failure("No internet connection. Try again when you're online.")
        } finally {
            connection.disconnect()
        }
    }

    private fun explain(code: Int, text: String): String {
        val message = runCatching {
            val json = JSONObject(text)
            listOf("msg", "message", "error_description", "error").firstNotNullOfOrNull { json.optString(it).takeIf { s -> s.isNotBlank() } }
        }.getOrNull()
        return when {
            message == null -> "Something went wrong ($code)."
            message.contains("Invalid login", ignoreCase = true) -> "Wrong email or password."
            message.contains("already", ignoreCase = true) -> "This email is already registered. Try signing in."
            // Raised by the server's own rules, written to be read.
            else -> message.replaceFirstChar { it.uppercase() }.let { if (it.endsWith(".")) it else "$it." }
        }
    }
}
