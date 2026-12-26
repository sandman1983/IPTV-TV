package com.example.iptvtv

import android.content.Context
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

// "Find better picture" : recherche d'images de programmes sur TMDB (The Movie Database).
// Le choix est enregistré par titre de programme (cfg.pics) et remplace l'image du guide pour tous les épisodes.

object PicFind {
    // Titre du programme dont on cherche l'image ; null = fenêtre fermée.
    var title by mutableStateOf<String?>(null)
    // Programme visé par un appui long dans le guide (sinon : celui en cours).
    var forMenu: String? = null
}

fun picKey(title: String): String = title.lowercase().trim().replace(Regex("\\s+"), " ")

// Remplace l'image des programmes dont le titre a une image choisie.
fun applyPics(e: Epg, pics: Map<String, String>): Epg {
    if (pics.isEmpty()) return e
    return Epg(e.progs.mapValues { (_, l) ->
        if (l.none { picKey(it.title) in pics }) l
        else l.map { p -> pics[picKey(p.title)]?.let { p.copy(icon = it.replace("/t/p/w780/", "/t/p/w500/")) } ?: p }
    }, e.chans)
}

data class TmdbPic(val label: String, val url: String)

object Tmdb {
    fun key(c: Context): String = PlayerPrefs.str(c, "tmdbkey", "").trim()
    fun setKey(c: Context, k: String) { PlayerPrefs.sp(c).edit().putString("tmdbkey", k.trim()).apply() }

    private fun get(key: String, path: String): JSONObject {
        // Clé "API key" (courte) dans l'adresse, ou "Read access token" (longue) dans l'en-tête.
        val bearer = key.length > 40
        val sep = if (path.contains('?')) "&" else "?"
        val u = "https://api.themoviedb.org/3/" + path + (if (bearer) "" else sep + "api_key=" + URLEncoder.encode(key, "UTF-8"))
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 20000
        c.setRequestProperty("Accept", "application/json")
        if (bearer) c.setRequestProperty("Authorization", "Bearer $key")
        val code = c.responseCode
        if (code == 401) throw Exception("TMDB key refused (check it in Settings > Display > Online services)")
        if (code !in 200..299) throw Exception("TMDB error $code")
        return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
    }

    suspend fun search(key: String, query: String): List<TmdbPic> = withContext(Dispatchers.IO) {
        val out = ArrayList<TmdbPic>()
        val seen = HashSet<String>()
        // Recherche dans les trois langues (espagnol, anglais, français) : un titre espagnol du guide trouve aussi
        // le film / la série sous son titre anglais (ou original), et inversement. Résultats fusionnés par film / série.
        val hits = LinkedHashMap<String, Triple<String, Int, String>>()   // "type:id" -> type, id, libellé
        val names = HashMap<String, LinkedHashSet<String>>()               // "type:id" -> titres trouvés (es, en, fr, original)
        val years = HashMap<String, String>()
        val enNames = HashMap<String, String>()
        val backs = ArrayList<Pair<String, String>>()                      // "type:id", backdrop
        fun run(q0: String, lang: String) {
            val q = URLEncoder.encode(q0, "UTF-8")
            val res = try { get(key, "search/multi?query=$q&include_adult=false&language=$lang").optJSONArray("results") } catch (e: Exception) { if (lang == "es-ES") throw e else null } ?: return
            for (i in 0 until res.length()) {
                val o = res.getJSONObject(i)
                val type = o.optString("media_type")
                if (type != "movie" && type != "tv") continue
                val id = o.optInt("id")
                val k = "$type:$id"
                val name = o.optString(if (type == "movie") "title" else "name")
                val orig = o.optString(if (type == "movie") "original_title" else "original_name")
                val ns = names.getOrPut(k) { LinkedHashSet() }
                if (name.isNotBlank()) ns.add(name)
                if (orig.isNotBlank()) ns.add(orig)
                if (lang == "en-US" && name.isNotBlank()) enNames[k] = name
                val y = o.optString(if (type == "movie") "release_date" else "first_air_date").take(4)
                if (y.isNotBlank()) years[k] = y
                if (!hits.containsKey(k)) hits[k] = Triple(type, id, "")
                val bp = o.optString("backdrop_path", "")
                if (bp.isNotBlank() && bp != "null") backs.add(Pair(k, bp))
            }
        }
        val q1 = query.trim()
        for (lang in listOf("es-ES", "en-US", "fr-FR")) run(q1, lang)
        // Rien trouvé : on retente sans ce qui gêne souvent (parenthèses, "T2", sous-titre après " - " ou ":").
        if (hits.isEmpty()) {
            val q2 = q1.replace(Regex("\\(.*?\\)|\\[.*?\\]"), " ").split(" - ", ": ").first()
                .replace(Regex("\\b(T|S|Temp\\.?|Temporada|Saison|Season)\\s*\\d+.*$", RegexOption.IGNORE_CASE), "").trim()
            if (q2.isNotBlank() && q2 != q1) for (lang in listOf("es-ES", "en-US", "fr-FR")) run(q2, lang)
        }
        // Libellé : titre espagnol, puis le titre anglais / original s'il est différent.
        for ((k, h) in hits.entries.toList()) {
            val ns = names[k].orEmpty().toList()
            val main = ns.firstOrNull().orEmpty()
            val alt = enNames[k]?.takeIf { !it.equals(main, true) } ?: ns.drop(1).firstOrNull { !it.equals(main, true) }
            val y = years[k].orEmpty()
            val label = main + (if (alt != null) " / $alt" else "") + (if (y.isNotBlank()) " ($y)" else "") + if (h.first == "tv") " · series" else " · film"
            hits[k] = Triple(h.first, h.second, label)
        }
        for ((k, bp) in backs) if (seen.add(bp)) out.add(TmdbPic(hits[k]?.third.orEmpty(), "https://image.tmdb.org/t/p/w500$bp"))
        val hitsL = hits.values.toList()
        // Plus d'images (espagnol, anglais, français, sans texte) pour les trois premiers résultats.
        for ((type, id, label) in hitsL.take(3)) {
            try {
                val bd = get(key, "$type/$id/images?include_image_language=es,en,fr,null").optJSONArray("backdrops") ?: continue
                for (i in 0 until minOf(bd.length(), 8)) {
                    val p = bd.getJSONObject(i).optString("file_path", "")
                    if (p.isNotBlank() && seen.add(p)) out.add(TmdbPic(label, "https://image.tmdb.org/t/p/w500$p"))
                }
            } catch (e: Exception) { }
        }
        out.take(20)
    }
}

@Composable
fun PicFinder(title: String, current: String?, onPick: (String?) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var key by remember { mutableStateOf(Tmdb.key(ctx)) }
    var keyIn by remember { mutableStateOf("") }
    var query by remember { mutableStateOf(title) }
    var run by remember { mutableStateOf(if (Tmdb.key(ctx).isNotBlank()) 1 else 0) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }
    var pics by remember { mutableStateOf<List<TmdbPic>>(emptyList()) }
    LaunchedEffect(run) {
        if (run == 0 || key.isBlank() || query.isBlank()) return@LaunchedEffect
        busy = true; err = ""
        try {
            pics = Tmdb.search(key, query.trim())
            if (pics.isEmpty()) err = "No picture found. Try a shorter or different title."
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            err = e.message ?: "Search failed"
        }
        busy = false
    }
    // Même mise en page que les autres panneaux : à gauche l'image actuelle + les outils, à droite la recherche.
    PanelDialog(
        "Find better picture", onClose,
        actions = {
            if (key.isNotBlank()) PButton("Search", { run++ })
            if (current != null) PButton("Reset picture", { onPick(null); onClose() })
            PButton("Close", onClose)
        },
        side = PSide("Picture", keepCard = true) { _ -> PicSideCard(title, current) },
        sideTools = true
    ) {
        if (key.isBlank()) {
            item { PInfo("A free TMDB key is needed once. On themoviedb.org: create an account, then Settings > API, and copy the \"API Key\".") }
            item { PInput("TMDB API key", keyIn, { keyIn = it }, autoFocus = true) }
            item {
                PItem("Save key and search", "", {
                    if (keyIn.isNotBlank()) { Tmdb.setKey(ctx, keyIn); key = keyIn.trim(); run++ }
                })
            }
        } else {
            item { PInput("Search title", query, { query = it }) }
            item { PInfo(if (busy) "Searching…" else "Edit the title, then Left = Search") }
            if (err.isNotBlank()) item { PInfo(err, error = true) }
            items(pics.size) { i ->
                val p = pics[i]
                PItem(
                    own(p.label), if (p.url == current) "Current picture" else "OK = use this picture",
                    { onPick(p.url); onClose() },
                    autoFocus = i == 0,
                    leading = {
                        AsyncImage(
                            p.url, null, contentScale = ContentScale.Crop,
                            modifier = Modifier.width(128.dp).height(72.dp).clip(RoundedCornerShape(6.dp))
                        )
                    }
                )
            }
        }
    }
}
