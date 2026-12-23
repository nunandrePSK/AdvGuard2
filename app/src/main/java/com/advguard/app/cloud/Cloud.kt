package com.advguard.app.cloud

import android.content.Context
import com.advguard.app.BuildConfig
import com.advguard.app.data.TrackPoint
import com.advguard.app.data.TrackSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

data class Group(val id: String, val name: String, val code: String)
data class Friend(val userId: String, val name: String, val lat: Double, val lon: Double, val speedKmh: Float?, val updatedAt: Long)

data class CloudPrefs(
    val groupId: String? = null,
    val shareLive: Boolean = true,
    val autoUpload: Boolean = true,
)

/** O que a app faz com a nuvem: voltas, grupos e posições ao vivo. */
object Cloud {
    private lateinit var app: Context
    private val prefs by lazy { app.getSharedPreferences("cloud", Context.MODE_PRIVATE) }

    private val _prefs = MutableStateFlow(CloudPrefs())
    val settings: StateFlow<CloudPrefs> = _prefs.asStateFlow()

    private val _friends = MutableStateFlow<List<Friend>>(emptyList())
    val friends: StateFlow<List<Friend>> = _friends.asStateFlow()

    fun init(context: Context) {
        app = context.applicationContext
        _prefs.value = CloudPrefs(
            groupId = prefs.getString("group", null),
            shareLive = prefs.getBoolean("share", true),
            autoUpload = prefs.getBoolean("auto", true),
        )
    }

    fun update(block: (CloudPrefs) -> CloudPrefs) {
        val p = block(_prefs.value)
        _prefs.value = p
        prefs.edit().putString("group", p.groupId).putBoolean("share", p.shareLive).putBoolean("auto", p.autoUpload).apply()
    }

    val ready: Boolean get() = Supabase.configured && Supabase.user.value != null

    // ---------- voltas ----------

    /**
     * Cada ponto vai como [lat, lon, alt, hora] e, nas voltas com sensores,
     * também [..., velocidade m/s, inclinação, declive, pico em g, trepidação].
     */
    suspend fun uploadTrack(t: TrackSummary, points: List<TrackPoint>) {
        val pts = JSONArray()
        for (p in points) {
            val a = JSONArray().put(p.lat).put(p.lon).put(p.alt ?: JSONObject.NULL).put(p.time)
            p.motion?.let { m ->
                a.put(p.speed?.let { rounded(it) } ?: JSONObject.NULL)
                    .put(rounded(m.leanDeg)).put(rounded(m.pitchDeg)).put(rounded(m.peakG)).put(rounded(m.vibrationG))
            }
            pts.put(a)
        }
        val row = JSONObject()
            .put("local_id", t.id)
            .put("name", t.name)
            .put("started_at", Instant.ofEpochMilli(t.startTime).toString())
            .put("duration_ms", t.durationMs)
            .put("distance_m", t.distanceM)
            .put("points", pts)
        Supabase.upsert("tracks", JSONArray().put(row), onConflict = "user_id,local_id")
    }

    private fun rounded(v: Float): Double = Math.round(v * 100.0) / 100.0

    /** Ids locais das voltas que já estão na nuvem. */
    suspend fun uploadedIds(): Set<String> {
        val arr = Supabase.get("tracks?select=local_id")
        return (0 until arr.length()).map { arr.getJSONObject(it).getString("local_id") }.toSet()
    }

    // ---------- trajeto de emergência ----------

    /**
     * Põe na nuvem o trajeto feito até agora e a última posição, com um código secreto.
     * Quem receber o SMS abre o link na página web sem precisar de conta.
     * Devolve o link, ou null se não houver sessão iniciada.
     */
    suspend fun createEmergencyShare(
        riderName: String, reason: String,
        lat: Double?, lon: Double?, accuracy: Float?,
        points: List<TrackPoint>,
    ): String? {
        if (!ready || BuildConfig.WEB_URL.isBlank()) return null
        val alphabet = "abcdefghijkmnopqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val rnd = java.security.SecureRandom()
        val token = (1..20).map { alphabet[rnd.nextInt(alphabet.length)] }.joinToString("")
        // No máximo ~3000 pontos, para o envio ser rápido mesmo com rede fraca.
        val step = (points.size / 3000) + 1
        val pts = JSONArray()
        points.filterIndexed { i, _ -> i % step == 0 || i == points.lastIndex }.forEach { p ->
            pts.put(JSONArray().put(p.lat).put(p.lon).put(p.alt ?: JSONObject.NULL).put(p.time))
        }
        val row = JSONObject()
            .put("token", token)
            .put("rider_name", riderName)
            .put("reason", reason)
            .put("lat", lat ?: JSONObject.NULL)
            .put("lon", lon ?: JSONObject.NULL)
            .put("accuracy_m", accuracy ?: JSONObject.NULL)
            .put("points", pts)
        Supabase.insert("emergency_shares", row)
        return BuildConfig.WEB_URL.trimEnd('/') + "/?s=" + token
    }

    // ---------- grupos ----------

    suspend fun myGroups(): List<Group> {
        val arr = Supabase.get("groups?select=id,name,code&order=created_at")
        return (0 until arr.length()).map { arr.getJSONObject(it).let { g -> Group(g.getString("id"), g.getString("name"), g.getString("code")) } }
    }

    suspend fun createGroup(name: String): Group {
        val me = Supabase.user.value ?: throw CloudException("Não tens sessão iniciada")
        val code = (1..6).map { CODE_CHARS.random() }.joinToString("")
        val g = Supabase.insertReturning("groups", JSONObject().put("name", name).put("code", code).put("owner", me.id))
        Supabase.upsert("group_members", JSONArray().put(JSONObject().put("group_id", g.getString("id")).put("user_id", me.id)))
        return Group(g.getString("id"), g.getString("name"), g.getString("code"))
    }

    suspend fun joinGroup(code: String): Boolean {
        val r = Supabase.rpc("join_group", JSONObject().put("p_code", code.trim().uppercase()))
        return r != null && r != JSONObject.NULL && r.toString() != "null"
    }

    suspend fun leaveGroup(groupId: String) {
        val me = Supabase.user.value ?: return
        Supabase.delete("group_members?group_id=eq.$groupId&user_id=eq.${me.id}")
        if (_prefs.value.groupId == groupId) update { it.copy(groupId = null) }
    }

    // ---------- posição ao vivo ----------

    suspend fun publishPosition(lat: Double, lon: Double, speedKmh: Float, heading: Float?) {
        val row = JSONObject()
            .put("group_id", _prefs.value.groupId ?: JSONObject.NULL)
            .put("lat", lat).put("lon", lon)
            .put("speed_kmh", speedKmh.toDouble())
            .put("heading", heading?.toDouble() ?: JSONObject.NULL)
            .put("updated_at", Instant.now().toString())
        Supabase.upsert("live_positions", JSONArray().put(row), onConflict = "user_id")
    }

    /** Vai buscar a posição dos colegas de grupo vistos nos últimos 30 minutos. */
    suspend fun refreshFriends() {
        val group = _prefs.value.groupId ?: run { _friends.value = emptyList(); return }
        val me = Supabase.user.value?.id
        val since = Instant.now().minusSeconds(30 * 60).toString()
        val pos = Supabase.get("live_positions?select=user_id,lat,lon,speed_kmh,updated_at&group_id=eq.$group&updated_at=gte.$since")
        val rows = (0 until pos.length()).map { pos.getJSONObject(it) }.filter { it.getString("user_id") != me }
        if (rows.isEmpty()) { _friends.value = emptyList(); return }
        val ids = rows.joinToString(",") { it.getString("user_id") }
        val prof = Supabase.get("profiles?select=id,name&id=in.($ids)")
        val names = (0 until prof.length()).associate { prof.getJSONObject(it).let { p -> p.getString("id") to p.optString("name") } }
        _friends.value = rows.map {
            Friend(
                userId = it.getString("user_id"),
                name = names[it.getString("user_id")].orEmpty().ifBlank { "Amigo" },
                lat = it.getDouble("lat"), lon = it.getDouble("lon"),
                speedKmh = if (it.isNull("speed_kmh")) null else it.getDouble("speed_kmh").toFloat(),
                updatedAt = runCatching { java.time.OffsetDateTime.parse(it.getString("updated_at")).toInstant().toEpochMilli() }.getOrDefault(0L),
            )
        }
    }

    fun clearFriends() { _friends.value = emptyList() }

    private const val CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
}
