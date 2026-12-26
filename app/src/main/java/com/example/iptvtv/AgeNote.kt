package com.example.iptvtv

import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

// Âge conseillé au lancement d'un film / épisode (comme Netflix) : « 16+ » et ses raisons (TMDB), sinon le genre.
data class RatingQ(val tid: String, val tv: Boolean, val region: String, val genre: String)

object RatingHint {
    private val m = HashMap<String, RatingQ>()
    fun put(recId: String, q: RatingQ) { synchronized(m) { m[recId] = q } }
    fun get(recId: String): RatingQ? = synchronized(m) { m[recId] }
}

object AgeNote {
    // Réglage Lecteur → Show age rating (activé par défaut).
    fun enabled(c: Context): Boolean = PlayerPrefs.bool(c, "agenote", true)

    // « 16 » → « 16+ » ; France « -12 » → « 12+ » ; « TP » → « All ages » ; le reste tel quel (ex. TV-MA, R).
    fun fmt(c: String): String = when {
        c.equals("TP", true) -> "All ages"
        c.startsWith("-") && c.drop(1).all { it.isDigit() } && c.length > 1 -> c.drop(1) + "+"
        c.isNotEmpty() && c.all { it.isDigit() } -> "$c+"
        else -> c
    }

    private fun tmdb(key: String, path: String): JSONObject? {
        val bearer = key.length > 40
        val url = "https://api.themoviedb.org/3/" + path + (if (bearer) "" else "?api_key=" + URLEncoder.encode(key, "UTF-8"))
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 10000
        c.setRequestProperty("Accept", "application/json")
        if (bearer) c.setRequestProperty("Authorization", "Bearer $key")
        return try {
            if (c.responseCode !in 200..299) null else JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        } finally { c.disconnect() }
    }

    // Raisons de l'âge (« violence, language ») : celles du même pays que l'âge affiché (sinon États-Unis, comme Cert).
    // Gardées 30 jours sur l'appareil (vides : 7 jours, TMDB peut les ajouter).
    private fun reasons(c: Context, q: RatingQ): String {
        val mk = (if (q.tv) "tv/" else "movie/") + q.tid + "|" + q.region
        val sp = c.getSharedPreferences("certwhy", Context.MODE_PRIVATE)
        sp.getString(mk, null)?.let { raw ->
            val txt = raw.substringBeforeLast('|'); val ts = raw.substringAfterLast('|').toLongOrNull() ?: 0L
            val max = if (txt.isNotBlank()) 30L * 86400000L else 7L * 86400000L
            if (System.currentTimeMillis() - ts < max) return txt
        }
        val key = Tmdb.key(c)
        if (key.isBlank()) return ""
        val byC = HashMap<String, List<String>>()
        try {
            val o = tmdb(key, (if (q.tv) "tv/" else "movie/") + q.tid + (if (q.tv) "/content_ratings" else "/release_dates"))
            val res = o?.optJSONArray("results")
            if (res != null) for (i in 0 until res.length()) {
                val r = res.optJSONObject(i) ?: continue
                val cc = r.optString("iso_3166_1")
                val list = ArrayList<String>()
                fun take(a: org.json.JSONArray?) { if (a != null) for (k in 0 until a.length()) a.optString(k).trim().takeIf { it.isNotEmpty() }?.let { list.add(it) } }
                if (q.tv) {
                    if (r.optString("rating").isNotBlank()) { take(r.optJSONArray("descriptors")); byC[cc] = list }
                } else {
                    val d = r.optJSONArray("release_dates")
                    var has = false
                    for (k in 0 until (d?.length() ?: 0)) {
                        val e = d?.optJSONObject(k) ?: continue
                        if (e.optString("certification").isNotBlank()) { has = true; take(e.optJSONArray("descriptors")); if (list.isNotEmpty()) break }
                    }
                    if (has) byC[cc] = list
                }
            }
        } catch (e: Exception) { return "" }
        val reg = if (byC.containsKey(q.region)) q.region else "US"
        val out = (byC[reg] ?: emptyList()).distinct().take(3).joinToString(", ") { it.lowercase() }
        try { sp.edit().putString(mk, out + "|" + System.currentTimeMillis()).apply() } catch (e: Exception) { }
        return out
    }

    // Âge (même valeur que le badge de la page du titre) et 2e ligne : raisons, sinon genre. Null : rien à montrer.
    suspend fun load(c: Context, q: RatingQ): Pair<String, String>? = withContext(Dispatchers.IO) {
        if (q.tid.isBlank()) return@withContext null
        val cert = try { Cert.find(c, q.tid, q.tv, q.region) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; "" }
        if (cert.isBlank()) return@withContext null
        val why = try { reasons(c, q) } catch (e: Exception) { "" }
        Pair(fmt(cert), why.ifBlank { q.genre })
    }
}

// La notice en haut à gauche : trait de la couleur du thème, âge en grand, raisons / genre dessous.
// Apparaît en fondu en glissant un peu, puis disparaît en fondu ; jamais sélectionnable.
@Composable
fun AgeNoteView(cert: String, why: String, visible: Boolean, modifier: Modifier = Modifier) {
    val a by animateFloatAsState(if (visible) 1f else 0f, tween(if (visible) 500 else 700), label = "age")
    if (a <= 0f) return
    val sh = Shadow(Color(0x99000000), blurRadius = 8f)
    Row(
        modifier.graphicsLayer { alpha = a; translationX = (1f - a) * -10.dp.toPx() }.height(IntrinsicSize.Min)
    ) {
        Box(Modifier.width(2.5.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(if (Th.solidFocus) Color.White else Th.sel))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(tr(cert), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, style = TextStyle(shadow = sh))
            if (why.isNotBlank()) Text(tr(why), color = Color(0xE6FFFFFF), fontSize = 13.sp, maxLines = 1, style = TextStyle(shadow = sh), modifier = Modifier.padding(top = 2.dp))
        }
    }
}
