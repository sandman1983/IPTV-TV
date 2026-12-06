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
        if (code == 401) throw Exception("TMDB key refused (check it in Settings > Guides)")
        if (code !in 200..299) throw Exception("TMDB error $code")
        return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
    }

    suspend fun search(key: String, query: String): List<TmdbPic> = withContext(Dispatchers.IO) {
        val out = ArrayList<TmdbPic>()
        val seen = HashSet<String>()
        val q = URLEncoder.encode(query, "UTF-8")
        val res = get(key, "search/multi?query=$q&include_adult=false&language=es-ES").optJSONArray("results")
        val hits = ArrayList<Triple<String, Int, String>>()   // type, id, libellé
        if (res != null) for (i in 0 until res.length()) {
            val o = res.getJSONObject(i)
            val type = o.optString("media_type")
            if (type != "movie" && type != "tv") continue
            val name = o.optString(if (type == "movie") "title" else "name")
            val year = o.optString(if (type == "movie") "release_date" else "first_air_date").take(4)
            val label = name + (if (year.isNotBlank()) " ($year)" else "") + if (type == "tv") " · series" else " · film"
            hits.add(Triple(type, o.optInt("id"), label))
            val bp = o.optString("backdrop_path", "")
            if (bp.isNotBlank() && bp != "null" && seen.add(bp)) out.add(TmdbPic(label, "https://image.tmdb.org/t/p/w500$bp"))
        }
        // Plus d'images pour les deux premiers résultats.
        for ((type, id, label) in hits.take(2)) {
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
                    p.label, if (p.url == current) "Current picture" else "OK = use this picture",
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
