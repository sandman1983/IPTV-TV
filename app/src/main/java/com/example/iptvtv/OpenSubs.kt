package com.example.iptvtv

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

// Sous-titres externes OpenSubtitles (VOD seulement), comme Plex / Kodi / Nova Player.
// Clé d'API, identifiant et mot de passe : saisis par l'utilisateur (Settings › Display › Online info), rien dans l'app.
// Recherche par l'ID TMDB du film (ou de la série + saison / épisode), sinon par titre ; langues de Settings › Player.
// Le fichier téléchargé est gardé sur l'appareil : le revoir ne compte pas dans la limite du jour.

// Ce qui permet de chercher les sous-titres du titre lancé depuis le VOD (rempli au lancement, lu par le lecteur).
data class OsQuery(val tmdb: String, val tv: Boolean, val season: Int, val ep: Int, val title: String, val year: String)

object SubHint {
    private val m = HashMap<String, OsQuery>()
    fun put(recId: String, q: OsQuery) { synchronized(m) { m[recId] = q } }
    fun get(recId: String): OsQuery? = synchronized(m) { m[recId] }
}

data class OsResult(
    val fileId: Long, val lang: String, val release: String, val downloads: Int,
    val hi: Boolean, val machine: Boolean, val exact: Boolean
)

data class SrtCue(val start: Long, val end: Long, val text: String)

object OpenSubs {
    private const val API = "https://api.opensubtitles.com/api/v1"
    private const val UA = "EliteTV v1.0"
    private fun sp(c: Context) = c.getSharedPreferences("osub", Context.MODE_PRIVATE)

    fun apiKey(c: Context) = sp(c).getString("api", "").orEmpty()
    fun user(c: Context) = sp(c).getString("user", "").orEmpty()
    fun pass(c: Context) = sp(c).getString("pass", "").orEmpty()
    fun ready(c: Context) = apiKey(c).isNotBlank() && user(c).isNotBlank() && pass(c).isNotBlank()
    fun setAccount(c: Context, api: String, user: String, pass: String) {
        sp(c).edit().putString("api", api.trim()).putString("user", user.trim()).putString("pass", pass)
            .remove("token").remove("base").apply()
    }

    // Langues voulues : « Subtitle language » puis « Second subtitle language » (Settings › Player).
    fun langs(c: Context): List<String> {
        val l = ArrayList<String>()
        for (k in listOf("tlang", "tlang2")) {
            val v = PlayerPrefs.str(c, k, "")
            if (v.isNotBlank() && v !in l) l.add(v)
        }
        if (l.isEmpty()) l.add("en")
        return l
    }
    // Codes OpenSubtitles (portugais et chinois ont deux variantes).
    private fun osCodes(l: List<String>): List<String> = l.flatMap {
        when (it) { "pt" -> listOf("pt-pt", "pt-br"); "zh" -> listOf("zh-cn", "zh-tw"); else -> listOf(it) }
    }
    private fun baseLang(os: String) = os.substringBefore('-')

    class OsError(msg: String) : Exception(msg)

    private fun http(method: String, url: String, body: String?, token: String?, key: String): Pair<Int, String> {
        val cn = URL(url).openConnection() as HttpURLConnection
        cn.requestMethod = method
        cn.connectTimeout = 12000; cn.readTimeout = 20000
        cn.setRequestProperty("Api-Key", key)
        cn.setRequestProperty("User-Agent", UA)
        cn.setRequestProperty("Accept", "application/json")
        if (token != null) cn.setRequestProperty("Authorization", "Bearer $token")
        if (body != null) {
            cn.doOutput = true
            cn.setRequestProperty("Content-Type", "application/json")
            cn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val code = cn.responseCode
        val txt = try {
            (if (code in 200..299) cn.inputStream else cn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        } catch (e: Exception) { "" }
        cn.disconnect()
        return code to txt
    }
    private fun msgOf(txt: String): String = try {
        val o = JSONObject(txt)
        o.optString("message").ifBlank { o.optJSONArray("errors")?.optString(0).orEmpty() }
    } catch (e: Exception) { "" }

    private fun login(c: Context): String {
        val key = apiKey(c)
        val body = JSONObject().put("username", user(c)).put("password", pass(c)).toString()
        val (code, txt) = http("POST", "$API/login", body, null, key)
        if (code == 401 || code == 400) throw OsError("OpenSubtitles: wrong username or password.")
        if (code == 403) throw OsError("OpenSubtitles: the API key was refused.")
        if (code !in 200..299) throw OsError("OpenSubtitles is not answering (${code}). Try again later.")
        val o = JSONObject(txt)
        val tok = o.optString("token")
        if (tok.isBlank()) throw OsError("OpenSubtitles: sign-in failed.")
        val base = o.optString("base_url").ifBlank { "api.opensubtitles.com" }
        sp(c).edit().putString("token", tok).putString("base", base).putLong("tokTs", System.currentTimeMillis()).apply()
        return tok
    }
    private fun token(c: Context): String {
        val t = sp(c).getString("token", "").orEmpty()
        val ts = sp(c).getLong("tokTs", 0L)
        // Jeton valable 24 h : renouvelé un peu avant.
        return if (t.isNotBlank() && System.currentTimeMillis() - ts < 20L * 3600_000L) t else login(c)
    }

    // Dernière langue choisie dans « Search online » ("" = vos langues), gardée pendant que l'app est ouverte.
    var lastPick = ""
    suspend fun search(c: Context, q: OsQuery, only: List<String>? = null): List<OsResult> = withContext(Dispatchers.IO) {
        if (!ready(c)) throw OsError("Add your OpenSubtitles account in Settings › Display › Online info.")
        val key = apiKey(c)
        val want = only ?: langs(c)
        val langParam = osCodes(want).joinToString(",")
        // Paramètres en minuscules et par ordre alphabétique (demandé par l'API).
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        val params = java.util.TreeMap<String, String>()
        params["languages"] = langParam
        val byId = q.tmdb.isNotBlank() && q.tmdb != "0"
        if (q.tv) {
            if (byId) params["parent_tmdb_id"] = q.tmdb else params["query"] = q.title.lowercase()
            if (q.season > 0) params["season_number"] = q.season.toString()
            if (q.ep > 0) params["episode_number"] = q.ep.toString()
            params["type"] = "episode"
        } else {
            if (byId) params["tmdb_id"] = q.tmdb else {
                params["query"] = q.title.lowercase()
                if (q.year.length == 4) params["year"] = q.year
            }
            params["type"] = "movie"
        }
        val url = "$API/subtitles?" + params.entries.joinToString("&") { it.key + "=" + enc(it.value) }
        val (code, txt) = http("GET", url, null, null, key)
        if (code == 403) throw OsError("OpenSubtitles: the API key was refused.")
        if (code == 429) throw OsError("OpenSubtitles is busy. Try again in a moment.")
        if (code !in 200..299) throw OsError("OpenSubtitles is not answering (${code}). Try again later.")
        val data = JSONObject(txt).optJSONArray("data") ?: JSONArray()
        val out = ArrayList<OsResult>()
        for (i in 0 until data.length()) {
            val a = data.optJSONObject(i)?.optJSONObject("attributes") ?: continue
            val files = a.optJSONArray("files") ?: continue
            val f = files.optJSONObject(0) ?: continue
            val fid = f.optLong("file_id", 0L)
            if (fid <= 0L) continue
            out.add(OsResult(
                fid, baseLang(a.optString("language")),
                a.optString("release").ifBlank { f.optString("file_name") },
                a.optInt("download_count", 0),
                a.optBoolean("hearing_impaired", false),
                a.optBoolean("machine_translated", false) || a.optBoolean("ai_translated", false),
                byId
            ))
        }
        // Ordre : 1re langue, puis 2e ; traductions automatiques à la fin ; puis les plus téléchargés.
        out.sortedWith(compareBy<OsResult>({ want.indexOf(it.lang).let { k -> if (k < 0) 99 else k } }, { it.machine }, { -it.downloads }))
    }

    // Télécharge le fichier choisi (SRT, UTF-8) et le garde sur l'appareil. Rend le chemin du fichier.
    suspend fun download(c: Context, r: OsResult, saveKey: String): File = withContext(Dispatchers.IO) {
        val key = apiKey(c)
        val body = JSONObject().put("file_id", r.fileId).put("sub_format", "srt").toString()
        fun call(tok: String) = http("POST", "https://" + (sp(c).getString("base", "").orEmpty().ifBlank { "api.opensubtitles.com" }) + "/api/v1/download", body, tok, key)
        var (code, txt) = call(token(c))
        if (code == 401) { val t = login(c); val p = call(t); code = p.first; txt = p.second }
        if (code == 406 || code == 429) throw OsError(msgOf(txt).ifBlank { "OpenSubtitles: today's download limit is reached. Try again tomorrow." })
        if (code !in 200..299) throw OsError(msgOf(txt).ifBlank { "OpenSubtitles: download failed (${code})." })
        val link = JSONObject(txt).optString("link")
        if (link.isBlank()) throw OsError("OpenSubtitles: download failed.")
        val cn = URL(link).openConnection() as HttpURLConnection
        cn.connectTimeout = 12000; cn.readTimeout = 20000
        cn.setRequestProperty("User-Agent", UA)
        val bytes = cn.inputStream.use { it.readBytes() }
        cn.disconnect()
        val dir = File(c.filesDir, "subs").apply { mkdirs() }
        val f = File(dir, "os_" + r.fileId + ".srt")
        f.writeBytes(bytes)
        saved(c).edit().putString(saveKey, f.absolutePath + "|" + r.lang + "|" + r.release.take(80)).apply()
        f
    }

    // Sous-titres déjà choisis pour un titre (film, ou épisode) : rechargés tout seuls la fois suivante.
    private fun saved(c: Context) = c.getSharedPreferences("osub_saved", Context.MODE_PRIVATE)
    fun savedFor(c: Context, saveKey: String): Triple<File, String, String>? {
        val v = saved(c).getString(saveKey, null) ?: return null
        val p = v.split('|')
        val f = File(p[0])
        if (!f.exists()) return null
        return Triple(f, p.getOrElse(1) { "" }, p.getOrElse(2) { "" })
    }
    fun forget(c: Context, saveKey: String) { saved(c).edit().remove(saveKey).apply() }
    // Fichier gardé mais pas affiché (on a choisi une piste du film ou « Off ») : il reste dans la liste, prêt à être repris.
    fun isOff(c: Context, saveKey: String) = saved(c).getBoolean("off_$saveKey", false)
    fun setOff(c: Context, saveKey: String, off: Boolean) { saved(c).edit().apply { if (off) putBoolean("off_$saveKey", true) else remove("off_$saveKey") }.apply() }

    // Lecture d'un fichier SRT : horaires et texte (balises <i>, {\an8}… retirées).
    fun parseSrt(f: File): List<SrtCue> {
        val raw = try { f.readText(Charsets.UTF_8) } catch (e: Exception) { return emptyList() }
        val txt = raw.removePrefix("﻿").replace("\r\n", "\n").replace('\r', '\n')
        val rx = Regex("(\\d{1,2}):(\\d{2}):(\\d{2})[,.](\\d{1,3})\\s*-->\\s*(\\d{1,2}):(\\d{2}):(\\d{2})[,.](\\d{1,3})")
        fun ms(h: String, m: String, s: String, f3: String) = ((h.toLong() * 60 + m.toLong()) * 60 + s.toLong()) * 1000 + f3.padEnd(3, '0').toLong()
        val out = ArrayList<SrtCue>()
        for (block in txt.split(Regex("\n\\s*\n"))) {
            val lines = block.trim().lines()
            val ti = lines.indexOfFirst { rx.containsMatchIn(it) }
            if (ti < 0) continue
            val g = rx.find(lines[ti])!!.groupValues
            val text = lines.drop(ti + 1).joinToString("\n")
                .replace(Regex("<[^>]*>"), "").replace(Regex("\\{[^}]*\\}"), "").trim()
            if (text.isEmpty()) continue
            out.add(SrtCue(ms(g[1], g[2], g[3], g[4]), ms(g[5], g[6], g[7], g[8]), text))
        }
        return out.sortedBy { it.start }
    }
    fun langName(code: String): String = langLabel(code).ifBlank { code }
}

// Décalage des sous-titres externes (Subtitle delay), gardé par film / série : + = plus tard, - = plus tôt.
object SubSync {
    private fun sp(c: Context) = c.getSharedPreferences("sdelay", Context.MODE_PRIVATE)
    fun get(c: Context, k: String): Int = if (k.isEmpty()) 0 else sp(c).getInt(k, 0)
    fun set(c: Context, k: String, ms: Int) {
        if (k.isEmpty()) return
        sp(c).edit().apply { if (ms == 0) remove(k) else putInt(k, ms) }.apply()
    }
    fun label(ms: Int): String = when {
        ms == 0 -> "Off"
        ms > 0 -> "+%.2f s (later)".format(ms / 1000f)
        else -> "%.2f s (earlier)".format(ms / 1000f)
    }
    val OPTIONS: List<Int> = (-40..40).map { it * 250 }   // -10 s … +10 s, pas de 0,25 s
}

// Lien entre le lecteur VOD et le panneau Audio & subtitles (recherche, choix, décalage).
class OnlineSubs(
    val title: String,
    val active: androidx.compose.runtime.MutableState<String>,      // libellé du sous-titre externe en cours ("" = aucun)
    val saved: androidx.compose.runtime.MutableState<String>,       // libellé du fichier téléchargé pour ce titre ("" = aucun), même s'il n'est pas affiché
    val restore: () -> Unit,                                         // reprend le fichier téléchargé
    val delay: androidx.compose.runtime.MutableState<Int>,
    val search: suspend (List<String>?) -> List<OsResult>,   // null = vos langues
    val pick: suspend (OsResult) -> Unit,
    val off: () -> Unit,
    val setDelay: (Int) -> Unit
)


// Réglage du décalage (audio ou sous-titres) dans une petite pastille en bas de l'écran, comme Kodi / VLC :
// Gauche / Droite = pas fin (maintenu = pas plus grand), Haut = remise à 0, OK / Retour = terminé.
// Les touches sont prises par l'écran du lecteur (voir DelayPill.key) : rien d'autre ne réagit pendant ce temps.
object DelayPill {
    var kind by androidx.compose.runtime.mutableStateOf("")      // "audio", "sub" ou "" (fermée)
    var value by androidx.compose.runtime.mutableStateOf(0)
    var tick by androidx.compose.runtime.mutableStateOf(0)
    private var setter: (Int) -> Unit = {}
    private var step = 50; private var big = 100; private var lim = 2000

    fun openAudio(c: android.content.Context) {
        value = AudioSync.offsetMs; step = 50; big = 100; lim = 2000
        setter = { AudioSync.set(c, it) }
        kind = "audio"; tick++
    }
    fun openSub(o: OnlineSubs) {
        value = o.delay.value; step = 100; big = 500; lim = 30000
        setter = { o.setDelay(it) }
        kind = "sub"; tick++
    }
    fun close() { kind = "" }
    fun label(): String = if (kind == "audio") (if (value == 0) "0 ms" else (if (value > 0) "+" else "") + value + " ms")
        else (if (value == 0) "0.0 s" else (if (value > 0) "+" else "") + "%.1f s".format(value / 1000f))

    fun key(ev: androidx.compose.ui.input.key.KeyEvent): Boolean {
        val k = ev.key
        val down = ev.type == androidx.compose.ui.input.key.KeyEventType.KeyDown
        val up = ev.type == androidx.compose.ui.input.key.KeyEventType.KeyUp
        when (k) {
            androidx.compose.ui.input.key.Key.DirectionLeft, androidx.compose.ui.input.key.Key.DirectionRight -> {
                if (down) {
                    val s = if (ev.nativeKeyEvent.repeatCount > 3) big else step
                    val n = (value + if (k == androidx.compose.ui.input.key.Key.DirectionRight) s else -s).coerceIn(-lim, lim)
                    if (n != value) { value = n; setter(n) }
                    tick++
                }
            }
            androidx.compose.ui.input.key.Key.DirectionUp -> if (down) { value = 0; setter(0); tick++ }
            androidx.compose.ui.input.key.Key.DirectionCenter, androidx.compose.ui.input.key.Key.Enter,
            androidx.compose.ui.input.key.Key.NumPadEnter, androidx.compose.ui.input.key.Key.Back -> if (up) close()
            else -> {}
        }
        return true
    }
}

@androidx.compose.runtime.Composable
fun DelayPillView(modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier) {
    if (DelayPill.kind.isEmpty()) return
    // Se ferme seule après 8 s sans toucher.
    androidx.compose.runtime.LaunchedEffect(DelayPill.tick) {
        kotlinx.coroutines.delay(8000)
        DelayPill.close()
    }
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(26.dp)
    androidx.compose.foundation.layout.Column(
        modifier.clip(shape).background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.88f))
            .border(1.dp, androidx.compose.ui.graphics.Color.White.copy(alpha = 0.25f), shape)
            .padding(horizontal = 26.dp, vertical = 10.dp),
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally
    ) {
        androidx.compose.material3.Text(
            if (DelayPill.kind == "audio") "Audio delay" else "Subtitle delay",
            color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.7f), fontSize = 12.sp
        )
        androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            androidx.compose.material3.Text("‹", color = androidx.compose.ui.graphics.Color.White, fontSize = 26.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            androidx.compose.material3.Text(
                DelayPill.label(), color = androidx.compose.ui.graphics.Color.White, fontSize = 22.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                modifier = androidx.compose.ui.Modifier.padding(horizontal = 22.dp).widthIn(min = 110.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            androidx.compose.material3.Text("›", color = androidx.compose.ui.graphics.Color.White, fontSize = 26.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
        }
        androidx.compose.material3.Text(
            if (DelayPill.kind == "audio") "◀ ▶ sound earlier / later  ·  ▲ reset  ·  OK done"
            else "◀ ▶ subtitles earlier / later  ·  ▲ reset  ·  OK done",
            color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.6f), fontSize = 11.sp
        )
    }
}
