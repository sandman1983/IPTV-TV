package com.example.iptvtv

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

// « Skip intro » / « Skip recap » (séries VOD) : horaires communautaires d'IntroDB (api.introdb.app, lecture libre, sans clé).
// IntroDB cherche par numéro IMDb : on l'obtient de TMDB (numéro TMDB de la série, déjà connu de l'app), puis on le garde.
data class SkipSeg(val kind: String, val startMs: Long, val endMs: Long)

object SkipIntro {
    // Réglage Lecteur → Skip intro : "button" (par défaut), "auto" (passe tout seul), "off".
    fun mode(c: Context): String = PlayerPrefs.str(c, "skipintro", "button")
    fun setMode(c: Context, m: String) { PlayerPrefs.sp(c).edit().putString("skipintro", m).apply() }
    fun label(m: String) = when (m) { "auto" -> "Skip automatically"; "off" -> "Off"; else -> "Show button" }

    private fun sp(c: Context) = c.getSharedPreferences("skipseg", Context.MODE_PRIVATE)
    private const val DAY = 24 * 3600_000L

    private fun get(url: String, headers: Map<String, String> = emptyMap()): JSONObject? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 10000
        c.setRequestProperty("Accept", "application/json")
        c.setRequestProperty("User-Agent", "EliteTV v1.0")
        for ((k, v) in headers) c.setRequestProperty(k, v)
        return try {
            if (c.responseCode !in 200..299) null
            else JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        } finally { c.disconnect() }
    }

    // Numéro IMDb de la série (gardé pour toujours une fois trouvé).
    private fun imdbOf(c: Context, tmdb: String): String {
        sp(c).getString("imdb_$tmdb", null)?.let { return it }
        val key = Tmdb.key(c)
        if (key.isBlank()) return ""
        val bearer = key.length > 40
        val url = "https://api.themoviedb.org/3/tv/$tmdb/external_ids" + (if (bearer) "" else "?api_key=" + URLEncoder.encode(key, "UTF-8"))
        val j = get(url, if (bearer) mapOf("Authorization" to "Bearer $key") else emptyMap()) ?: return ""
        val id = j.optString("imdb_id").takeIf { it.startsWith("tt") }.orEmpty()
        if (id.isNotEmpty()) sp(c).edit().putString("imdb_$tmdb", id).apply()
        return id
    }

    // Lecture d'un horaire : secondes (nombre ou "hh:mm:ss") ou millisecondes.
    private fun ms(o: JSONObject, sec: String, msKey: String): Long {
        if (o.has(msKey)) { val v = o.optLong(msKey, -1L); if (v >= 0) return v }
        val d = o.optDouble(sec, Double.NaN)
        if (!d.isNaN()) return (d * 1000).toLong()
        val s = o.optString(sec)
        val p = s.split(":").mapNotNull { it.trim().toDoubleOrNull() }
        return when (p.size) {
            3 -> ((p[0] * 3600 + p[1] * 60 + p[2]) * 1000).toLong()
            2 -> ((p[0] * 60 + p[1]) * 1000).toLong()
            else -> -1L
        }
    }

    // Horaires d'un épisode (intro, recap). Appel réseau : à lancer hors du fil principal.
    // Gardés 7 jours (2 jours quand il n'y a rien, pour réessayer si la communauté les ajoute).
    fun load(c: Context, q: OsQuery): List<SkipSeg> {
        if (!q.tv || q.tmdb.isBlank() || q.season <= 0 || q.ep <= 0) return emptyList()
        val imdb = imdbOf(c, q.tmdb)
        if (imdb.isEmpty()) return emptyList()
        val ck = "seg_${imdb}_${q.season}_${q.ep}"
        sp(c).getString(ck, null)?.let { v ->
            val ts = v.substringBefore('|').toLongOrNull() ?: 0L
            val body = v.substringAfter('|', "")
            val list = body.split(';').filter { it.isNotBlank() }.mapNotNull { e ->
                val f = e.split(',')
                if (f.size == 3) SkipSeg(f[0], f[1].toLongOrNull() ?: return@mapNotNull null, f[2].toLongOrNull() ?: return@mapNotNull null) else null
            }
            val age = System.currentTimeMillis() - ts
            if (age < (if (list.isEmpty()) 2 * DAY else 7 * DAY)) return list
        }
        val j = get("https://api.introdb.app/segments?imdb_id=$imdb&season=${q.season}&episode=${q.ep}") ?: return emptyList()
        val box = j.optJSONObject("segments") ?: j
        val out = ArrayList<SkipSeg>()
        for (kind in listOf("recap", "intro")) {
            val o = box.optJSONObject(kind) ?: continue
            val a = ms(o, "start_sec", "start_ms")
            val b = ms(o, "end_sec", "end_ms")
            // Plage sérieuse seulement (au moins 5 s, fin après le début).
            if (a >= 0 && b - a >= 5000L) out.add(SkipSeg(kind, a, b))
        }
        sp(c).edit().putString(ck, System.currentTimeMillis().toString() + "|" + out.joinToString(";") { "${it.kind},${it.startMs},${it.endMs}" }).apply()
        return out
    }
}

// Pastille « Skip intro » : verre sombre, cadre doré quand elle est choisie (blanc plein en High Contrast),
// petite ligne dorée qui se vide en 8 s ; ensuite plus petite et discrète (OK la déclenche toujours).
@Composable
fun SkipPill(
    label: String, selected: Boolean, canQuiet: Boolean, drainOf: () -> Float,
    req: FocusRequester, onFocus: (Boolean) -> Unit, onClick: () -> Unit, modifier: Modifier = Modifier
) {
    // La ligne qui se vide n'est lue qu'ici : seule la pastille se redessine pendant les 8 s (pas tout le lecteur).
    val drain = drainOf()
    val quiet = canQuiet && drain <= 0f
    val solid = selected && Th.solidFocus
    val shape = RoundedCornerShape(50)
    val ink = if (solid) Th.focusText else if (quiet && !selected) Color(0xDDFFFFFF) else Color.White
    Box(
        modifier
            .focusRequester(req)
            .onFocusChanged { onFocus(it.isFocused) }
            .clip(shape)
            .background(if (solid) Th.focusBg else if (quiet && !selected) Color(0x73141414) else Color(0xA6141414))
            .border(if (selected) 1.5.dp else 1.dp, if (selected) (if (solid) Th.focusBg else Th.sel) else Color(0x40FFFFFF), shape)
            .clickable { onClick() }
    ) {
        Row(
            Modifier.padding(horizontal = if (quiet && !selected) 12.dp else 18.dp, vertical = if (quiet && !selected) 6.dp else 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Icône « passer » : deux triangles et une barre.
            Canvas(Modifier.size(if (quiet && !selected) 12.dp else 15.dp)) {
                val w = size.width; val h = size.height
                fun tri(x0: Float) = Path().apply { moveTo(x0, h * 0.18f); lineTo(x0 + w * 0.38f, h * 0.5f); lineTo(x0, h * 0.82f); close() }
                drawPath(tri(0f), ink)
                drawPath(tri(w * 0.38f), ink)
                drawRect(ink, topLeft = androidx.compose.ui.geometry.Offset(w * 0.82f, h * 0.18f), size = androidx.compose.ui.geometry.Size(w * 0.14f, h * 0.64f))
            }
            Spacer(Modifier.width(8.dp))
            Text(label, color = ink, fontSize = if (quiet && !selected) 13.sp else 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        if (drain > 0f && !quiet) {
            // matchParentSize : la ligne prend la largeur de la pastille (sans l'agrandir).
            Box(Modifier.matchParentSize()) {
                Box(Modifier.align(Alignment.BottomStart).padding(start = 16.dp, end = 16.dp, bottom = 3.dp).fillMaxWidth().height(2.dp).clip(RoundedCornerShape(1.dp)).background(Color(0x2EFFFFFF))) {
                    Box(Modifier.fillMaxWidth(drain.coerceIn(0f, 1f)).height(2.dp).background(if (solid) Th.focusText else Th.sel))
                }
            }
        }
    }
}
