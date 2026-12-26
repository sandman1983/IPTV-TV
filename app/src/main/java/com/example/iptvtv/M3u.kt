package com.example.iptvtv

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL
import org.json.JSONArray

private val ATTR = Regex("([A-Za-z0-9_-]+)=\"([^\"]*)\"")

private fun m3uAttrs(line: String): Map<String, String> =
    ATTR.findAll(line).associate { it.groupValues[1].lowercase() to it.groupValues[2] }

// Ouvre un lien avec, si besoin, un User-Agent personnalisé et une authentification Basic.
fun openUrl(url: String, ua: String = "", user: String = "", pass: String = ""): java.io.InputStream {
    val c = URL(url).openConnection() as java.net.HttpURLConnection
    c.connectTimeout = 20000
    c.readTimeout = 60000
    c.instanceFollowRedirects = true
    if (ua.isNotBlank()) c.setRequestProperty("User-Agent", ua)
    if (user.isNotEmpty()) {
        val tok = android.util.Base64.encodeToString("$user:$pass".toByteArray(), android.util.Base64.NO_WRAP)
        c.setRequestProperty("Authorization", "Basic $tok")
    }
    return c.inputStream
}

// Source M3U dont le lien contient les identifiants : rendue en Xtream si le fournisseur répond bien (compte reconnu et au moins
// une catégorie de chaînes). Au moindre doute, la source M3U est rendue telle quelle.
suspend fun smartSource(s: Source): Source = withContext(Dispatchers.IO) {
    val l = if (s.type == "m3u" && !s.useAuth) loginInLink(s.url) else null
    if (l == null) return@withContext s
    try {
        if (s.insecure) PlayerPrefs.applyInsecure(true)
        fun ask(more: String): String {
            val c = URL("${l[0]}/player_api.php?username=${l[1]}&password=${l[2]}$more").openConnection() as java.net.HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 12000
            if (s.userAgent.isNotBlank()) c.setRequestProperty("User-Agent", s.userAgent)
            return try { c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }
        }
        val u = org.json.JSONObject(ask("")).optJSONObject("user_info")
        if (u == null || u.optInt("auth", 1) == 0 || JSONArray(ask("&action=get_live_categories")).length() == 0) return@withContext s
        s.copy(type = "xtream", name = if (s.name == "Playlist M3U") l[0] else s.name, host = l[0], user = l[1], pass = l[2], url = "", output = l[3])
    } catch (e: Exception) { s }
}

// Lit une liste M3U / M3U8 depuis un lien (http, https) ou un fichier local (content://, file://).
fun loadM3u(
    ctx: Context, src: String, sid: String, ua: String = "", user: String = "", pass: String = ""
): Pair<List<Channel>, String> {
    val stream = if (src.startsWith("content://") || src.startsWith("file://")) {
        ctx.contentResolver.openInputStream(Uri.parse(src)) ?: throw Exception("Fichier illisible")
    } else {
        openUrl(src, ua, user, pass)
    }
    val out = ArrayList<Channel>()
    var epgUrl = ""
    var hls = false
    var pending = false
    var pendingName = ""
    var pendingAttrs: Map<String, String> = emptyMap()
    var group = ""
    val hdr = LinkedHashMap<String, String>()
    stream.bufferedReader().useLines { seq ->
        for (raw in seq) {
            val line = raw.removePrefix("\uFEFF").trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTM3U")) {
                val a = m3uAttrs(line)
                epgUrl = (a["url-tvg"] ?: a["x-tvg-url"] ?: "").split(",").first().trim()
            } else if (line.startsWith("#EXTINF")) {
                pendingAttrs = m3uAttrs(line)
                val q = line.lastIndexOf('"')
                val comma = line.indexOf(',', if (q >= 0) q else 0)
                pendingName = if (comma >= 0) line.substring(comma + 1).trim() else ""
                pending = true
            } else if (line.startsWith("#EXTGRP:")) {
                group = line.substring(8).trim()
            } else if (line.startsWith("#EXT-X-STREAM-INF") || line.startsWith("#EXT-X-TARGETDURATION")) {
                hls = true
            } else if (line.startsWith("#EXTVLCOPT:")) {
                val kv = line.substring(11)
                val e = kv.indexOf('=')
                if (e > 0) {
                    val k = kv.substring(0, e).trim().lowercase()
                    val v = kv.substring(e + 1).trim()
                    if (v.isNotEmpty()) when (k) {
                        "http-user-agent" -> hdr["User-Agent"] = v
                        "http-referrer", "http-referer" -> hdr["Referer"] = v
                        "http-origin" -> hdr["Origin"] = v
                        "http-cookie" -> hdr["Cookie"] = v
                    }
                }
            } else if (line.startsWith("#EXTHTTP:")) {
                try {
                    val o = org.json.JSONObject(line.substring(9))
                    for (k in o.keys()) hdr[k] = o.optString(k)
                } catch (ex: Exception) { }
            } else if (line.startsWith("#")) {
                // autres balises ignorées
            } else if (pending) {
                val a = pendingAttrs
                val name = pendingName.ifBlank { a["tvg-name"] ?: line }
                val cat = (a["group-title"] ?: "").ifBlank { group }.ifBlank { "No category" }
                val epgId = (a["tvg-id"] ?: "").ifBlank { a["tvg-name"] ?: "" }
                out.add(Channel("$sid|$line".hashCode(), name, a["tvg-logo"] ?: "", epgId, cat, false, StreamHdr.join(line, hdr), sid))
                hdr.clear()
                pending = false
            }
        }
    }
    // Un .m3u8 qui est un flux HLS unique (et non une liste de chaînes) : une seule chaîne.
    if (hls) {
        if (!src.startsWith("http")) throw Exception("Local HLS stream not supported: use a link (URL)")
        val n = src.substringAfterLast('/').substringBefore('?').ifBlank { "Flux direct" }
        return Pair(listOf(Channel("$sid|$src".hashCode(), n, "", "", "Flux direct", false, src, sid)), "")
    }
    if (out.isEmpty()) throw Exception("No channel found in this list")
    return Pair(out, epgUrl)
}

// Xtream Codes : chaînes en direct + URL du guide par défaut.
fun loadXtream(s: Source): Pair<List<Channel>, String> {
    val api = "${s.host}/player_api.php?username=${s.user}&password=${s.pass}"
    fun get(u: String): String = openUrl(u, s.userAgent).bufferedReader().use { it.readText() }
    val ca = JSONArray(get("$api&action=get_live_categories"))
    val cats = HashMap<String, String>()
    for (i in 0 until ca.length()) {
        val o = ca.getJSONObject(i)
        cats[o.str("category_id")] = o.str("category_name")
    }
    // Lecture en flux (sans charger tout le texte en mémoire) : les gros comptes Xtream dépassent sinon la mémoire.
    val list = ArrayList<Channel>()
    val liveUrl = "$api&action=get_live_streams"
    android.util.JsonReader(java.io.InputStreamReader(openUrl(liveUrl, s.userAgent), Charsets.UTF_8).buffered(65536)).use { r ->
        fun scalar(): String = when (r.peek()) {
            android.util.JsonToken.NULL -> { r.nextNull(); "" }
            android.util.JsonToken.STRING, android.util.JsonToken.NUMBER -> r.nextString()
            android.util.JsonToken.BOOLEAN -> r.nextBoolean().toString()
            else -> { r.skipValue(); "" }
        }
        r.beginArray()
        while (r.hasNext()) {
            var id = ""; var name = ""; var icon = ""; var epg = ""; var cat = ""; var arc = ""; var arcD = ""
            r.beginObject()
            while (r.hasNext()) {
                when (r.nextName()) {
                    "stream_id" -> id = scalar()
                    "name" -> name = scalar()
                    "stream_icon" -> icon = scalar()
                    "epg_channel_id" -> epg = scalar()
                    "category_id" -> cat = scalar()
                    "tv_archive" -> arc = scalar()
                    "tv_archive_duration" -> arcD = scalar()
                    else -> r.skipValue()
                }
            }
            r.endObject()
            val n = id.toIntOrNull() ?: continue
            list.add(
                Channel(
                    "${s.id}:$n".hashCode(), name, icon, epg,
                    cats[cat] ?: "Autres", false, "${s.host}/live/${s.user}/${s.pass}/$n." + (if (s.output == "ts") "ts" else "m3u8"), s.id,
                    arch = if (arc == "1" || arc == "true") (arcD.toIntOrNull() ?: 1).coerceAtLeast(1) else 0
                )
            )
        }
        r.endArray()
    }
    return Pair(list, "${s.host}/xmltv.php?username=${s.user}&password=${s.pass}")
}

suspend fun loadSource(ctx: Context, s: Source): Pair<List<Channel>, String> = withContext(Dispatchers.IO) {
    val r = if (s.type == "m3u") {
        loadM3u(ctx, s.url, s.id, s.userAgent, if (s.useAuth) s.user else "", s.pass)
    } else loadXtream(s).also { r ->
        // Replay : l'heure demandée au serveur est dans SON fuseau horaire ; on le lit une fois.
        if (r.first.any { it.arch > 0 }) try {
            val j = org.json.JSONObject(openUrl("${s.host}/player_api.php?username=${s.user}&password=${s.pass}", s.userAgent).bufferedReader().use { it.readText() })
            OneLine.setMax(ctx, s.host, s.user, j.optJSONObject("user_info")?.optString("max_connections")?.toIntOrNull() ?: 0)
            Catchup.setTz(ctx, s.id, j.optJSONObject("server_info")?.optString("timezone") ?: "")
        } catch (e: Exception) { }
    }
    Pair(r.first.map { it.copy(src = s.id) }, r.second)
}


// Informations de compte Xtream (statut, expiration, connexions).
suspend fun fetchAccount(s: Source): String = withContext(Dispatchers.IO) {
    if (s.type != "xtream") return@withContext "Account info is only available for Xtream sources."
    try {
        val j = org.json.JSONObject(get("${s.host}/player_api.php?username=${s.user}&password=${s.pass}"))
        val u = j.optJSONObject("user_info") ?: return@withContext "No answer from the server: wrong host, username or password."
        if (u.optInt("auth", 1) == 0) return@withContext "Login refused: wrong username or password."
        OneLine.setMax(null, s.host, s.user, u.optString("max_connections").toIntOrNull() ?: 0)
        val st = u.optString("status")
        val exp = u.optString("exp_date")
        val expTxt = if (exp.isBlank() || exp == "null") "Unlimited"
        else java.text.SimpleDateFormat("dd MMM yyyy HH:mm", Lang.loc)
            .format(java.util.Date(exp.toLong() * 1000))
        val left = if (exp.isBlank() || exp == "null") "" else {
            val d = (exp.toLong() * 1000 - System.currentTimeMillis()) / 86400000L
            if (d < 0) " (expired)" else " ($d days left)"
        }
        listOfNotNull("Status: $st", "Expires: $expTxt$left", "Connections: ${u.optString("active_cons")} / ${u.optString("max_connections")}",
            if (u.optString("is_trial") == "1") "Trial account" else null).joinToString("\n")
    } catch (ex: Exception) {
        "Cannot reach the server: " + (ex.message ?: ex.javaClass.simpleName)
    }
}


// Replay (catchup) Xtream : adresse d'un programme passé, d'après l'adresse en direct de la chaîne.
object Catchup {
    private val tz = HashMap<String, String>()
    @Volatile var pastIds: Set<String> = emptySet()
    @Volatile var pastKeys: Set<String> = emptySet()
    private val RX = Regex("^(.*)/live/([^/]+)/([^/]+)/(\\d+)\\.[A-Za-z0-9]+$")

    // Décalage du replay par chaîne, en minutes (+ = commence plus tard, - = plus tôt).
    private val shifts = HashMap<Int, Int>()

    fun load(ctx: Context) {
        try {
            for ((k, v) in ctx.getSharedPreferences("catchup", 0).all) if (v is String) tz[k] = v
            for ((k, v) in ctx.getSharedPreferences("catchup_shift", 0).all) {
                if (k == "_pad" && v is Int) { padMin = v; continue }
                val id = k.toIntOrNull(); if (id != null && v is Int) shifts[id] = v
            }
        } catch (e: Exception) { }
    }

    fun shift(chId: Int): Int = shifts[chId] ?: 0

    // Minutes ajoutées après la fin du programme : quand le guide est en retard sur la diffusion,
    // le replay continue jusqu'à la vraie fin au lieu de s'arrêter trop tôt (réglage Player > Replay).
    @Volatile var padMin = 10
    fun setPad(ctx: Context, m: Int) {
        padMin = m
        try { ctx.getSharedPreferences("catchup_shift", 0).edit().putInt("_pad", m).apply() } catch (e: Exception) { }
    }

    fun setShift(ctx: Context, chId: Int, m: Int) {
        if (m == 0) shifts.remove(chId) else shifts[chId] = m
        try {
            val ed = ctx.getSharedPreferences("catchup_shift", 0).edit()
            if (m == 0) ed.remove(chId.toString()) else ed.putInt(chId.toString(), m)
            ed.apply()
        } catch (e: Exception) { }
    }

    fun setTz(ctx: Context, src: String, z: String) {
        if (z.isBlank()) return
        tz[src] = z
        try { ctx.getSharedPreferences("catchup", 0).edit().putString(src, z).apply() } catch (e: Exception) { }
    }

    // Flux qui porte le replay (une autre version peut jouer le direct, voir « Other version »).
    fun arcUrl(ch: Channel): String = ch.arcUrl.ifBlank { ch.url }

    // Programme terminé, encore dans la durée gardée par le fournisseur.
    fun can(ch: Channel, p: Prog, now: Long): Boolean =
        ch.arch > 0 && p.stop <= now && p.start >= now - ch.arch * 86400000L && RX.matches(arcUrl(ch))

    // Retour en arrière possible sur cette chaîne pendant le direct.
    fun liveOk(ch: Channel): Boolean = ch.arch > 0 && RX.matches(arcUrl(ch))

    // Avec le décalage de la chaîne : début avancé ou retardé, durée allongée d'autant si on commence plus tôt.
    fun url(ch: Channel, p: Prog): String? {
        val s = shift(ch.id)
        val dur = ((p.stop - p.start + 59999L) / 60000L).coerceAtLeast(1L) + (if (s < 0) -s else 0) + padMin.coerceAtLeast(0)
        return at(ch, p.start + s * 60000L, dur)
    }

    // Flux d'archive à partir d'une heure donnée (à la minute), pour une durée en minutes.
    fun at(ch: Channel, startMs: Long, durMin: Long): String? {
        val m = RX.find(arcUrl(ch)) ?: return null
        val host = m.groupValues[1]; val u = m.groupValues[2]; val pw = m.groupValues[3]; val id = m.groupValues[4]
        val f = java.text.SimpleDateFormat("yyyy-MM-dd:HH-mm", java.util.Locale.US)
        val z = tz[ch.src]
        if (z != null) f.timeZone = java.util.TimeZone.getTimeZone(z)
        return "$host/timeshift/$u/$pw/${durMin.coerceAtLeast(1L)}/${f.format(java.util.Date(startMs))}/$id.ts"
    }
}
