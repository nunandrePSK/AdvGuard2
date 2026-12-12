package com.advguard.app.cloud

import android.content.Context
import com.advguard.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class CloudUser(val id: String, val email: String)

class CloudException(message: String) : Exception(message)

/**
 * Ligação ao Supabase feita à mão com HTTP simples (sem bibliotecas extra):
 * - /auth/v1 para registo, login e renovar a sessão;
 * - /rest/v1 para ler e escrever nas tabelas (respeitando as regras de acesso).
 */
object Supabase {
    private val url = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val key = BuildConfig.SUPABASE_KEY
    val configured: Boolean get() = url.isNotBlank() && key.isNotBlank()

    private lateinit var app: Context
    private val prefs by lazy { app.getSharedPreferences("cloud_session", Context.MODE_PRIVATE) }
    private val refreshLock = Mutex()

    private val _user = MutableStateFlow<CloudUser?>(null)
    val user: StateFlow<CloudUser?> = _user.asStateFlow()

    fun init(context: Context) {
        app = context.applicationContext
        val id = prefs.getString("user_id", null)
        val email = prefs.getString("email", null)
        if (id != null && email != null && prefs.getString("refresh", null) != null) _user.value = CloudUser(id, email)
    }

    // ---------- conta ----------

    /** Devolve true se ficou logo com sessão; false se o Supabase pediu para confirmar o email. */
    suspend fun signUp(email: String, password: String, name: String): Boolean {
        val body = JSONObject().put("email", email).put("password", password)
            .put("data", JSONObject().put("name", name))
        val res = http("POST", "/auth/v1/signup", body.toString(), auth = false) as JSONObject
        return if (res.has("access_token")) { saveSession(res); true } else false
    }

    suspend fun signIn(email: String, password: String) {
        val body = JSONObject().put("email", email).put("password", password)
        saveSession(http("POST", "/auth/v1/token?grant_type=password", body.toString(), auth = false) as JSONObject)
    }

    fun signOut() {
        prefs.edit().clear().apply()
        _user.value = null
    }

    private fun saveSession(s: JSONObject) {
        val u = s.getJSONObject("user")
        prefs.edit()
            .putString("access", s.getString("access_token"))
            .putString("refresh", s.getString("refresh_token"))
            .putLong("expires_at", System.currentTimeMillis() + s.optLong("expires_in", 3600) * 1000)
            .putString("user_id", u.getString("id"))
            .putString("email", u.optString("email"))
            .apply()
        _user.value = CloudUser(u.getString("id"), u.optString("email"))
    }

    private suspend fun accessToken(): String = refreshLock.withLock {
        val token = prefs.getString("access", null) ?: throw CloudException("Não tens sessão iniciada")
        if (System.currentTimeMillis() < prefs.getLong("expires_at", 0) - 60_000) return token
        val refresh = prefs.getString("refresh", null) ?: throw CloudException("Sessão expirada")
        val body = JSONObject().put("refresh_token", refresh)
        val res = runCatching {
            http("POST", "/auth/v1/token?grant_type=refresh_token", body.toString(), auth = false) as JSONObject
        }.getOrElse { e ->
            if (e is CloudException && e.message?.contains("40") == true) signOut()
            throw e
        }
        saveSession(res)
        res.getString("access_token")
    }

    // ---------- tabelas ----------

    suspend fun get(path: String): JSONArray = http("GET", "/rest/v1/$path") as JSONArray

    suspend fun upsert(table: String, rows: JSONArray, onConflict: String? = null) {
        val q = if (onConflict != null) "?on_conflict=$onConflict" else ""
        http("POST", "/rest/v1/$table$q", rows.toString(), prefer = "resolution=merge-duplicates,return=minimal")
    }

    suspend fun insert(table: String, row: JSONObject) {
        http("POST", "/rest/v1/$table", row.toString(), prefer = "return=minimal")
    }

    suspend fun insertReturning(table: String, row: JSONObject): JSONObject =
        (http("POST", "/rest/v1/$table", row.toString(), prefer = "return=representation") as JSONArray).getJSONObject(0)

    suspend fun delete(path: String) {
        http("DELETE", "/rest/v1/$path", prefer = "return=minimal")
    }

    suspend fun rpc(fn: String, args: JSONObject): Any? = http("POST", "/rest/v1/rpc/$fn", args.toString())

    // ---------- HTTP ----------

    private suspend fun http(
        method: String,
        path: String,
        body: String? = null,
        auth: Boolean = true,
        prefer: String? = null,
    ): Any? {
        if (!configured) throw CloudException("A nuvem ainda não está configurada nesta versão da app")
        val bearer = if (auth) accessToken() else key
        return withContext(Dispatchers.IO) {
            val c = URL(url + path).openConnection() as HttpURLConnection
            try {
                c.requestMethod = method
                c.connectTimeout = 15_000
                c.readTimeout = 30_000
                c.setRequestProperty("apikey", key)
                c.setRequestProperty("Authorization", "Bearer $bearer")
                c.setRequestProperty("Accept", "application/json")
                prefer?.let { c.setRequestProperty("Prefer", it) }
                if (body != null) {
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/json")
                    c.outputStream.use { it.write(body.toByteArray()) }
                }
                val code = c.responseCode
                val text = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code >= 400) throw CloudException(friendlyError(code, text))
                when {
                    text.isBlank() -> null
                    text.trimStart().startsWith("[") -> JSONArray(text)
                    text.trimStart().startsWith("{") -> JSONObject(text)
                    else -> text
                }
            } finally {
                c.disconnect()
            }
        }
    }

    private fun friendlyError(code: Int, text: String): String {
        val msg = runCatching { JSONObject(text) }.getOrNull()?.let {
            it.optString("msg").ifBlank { it.optString("error_description") }.ifBlank { it.optString("message") }
        }.orEmpty()
        return when {
            msg.contains("Invalid login", true) -> "Email ou password errados"
            msg.contains("Email not confirmed", true) -> "Falta confirmar o email (vê a caixa de correio)"
            msg.contains("already registered", true) -> "Esse email já tem conta, usa Entrar"
            msg.contains("Password should be", true) -> "A password tem de ter pelo menos 6 caracteres"
            msg.isNotBlank() -> "Erro $code: $msg"
            else -> "Erro $code do servidor"
        }
    }
}
