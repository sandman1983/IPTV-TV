package com.example.iptvtv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

// Films (VOD) du fournisseur Xtream : même présentation que le Replay.
// En haut les catégories (avec le pays), au milieu la fiche du film choisi sur sa grande image (TMDB),
// en bas un ruban d'affiches. Lecture dans le lecteur des enregistrements, avec reprise.

data class VodCat(val key: String, val src: String, val id: String, val name: String)
data class Vod(val src: String, val id: Int, val name: String, val title: String, val year: String,
               val icon: String, val rating: String, val ext: String, val added: Long, val tmdb: String, val cat: String = "", val kind: String = "movie")
data class VodInfo(val plot: String, val genre: String, val year: String, val durMs: Long,
                   val rating: String, val backdrop: String, val director: String, val cast: String, val logo: String = "", val seasons: Int = 0, val tmdbId: String = "", val eps: Int = 0, val status: String = "")

// Dernière sélection gardée (retour du lecteur au même endroit).
object VodState { var cat = ""; var vodId = 0; var src = ""; var country: String? = null; var rowKey = ""; var seeAll: String? = null; var mode = "home"; var kind = "movie"; var detailKey = ""; var detailKeys: List<String> = emptyList(); var query = ""; var search = false }

fun vodRecId(v: Vod) = "vod_${v.src}_${v.id}"
fun vodKey(v: Vod) = if (v.kind == "series") "S:${v.src}:${v.id}" else "${v.src}:${v.id}"

// Séries : épisodes d'une série, et dernier épisode regardé (pour reprendre et pour « Continuer »).
class Ep(val id: String, val season: Int, val num: Int, val title: String, val ext: String, val durMs: Long, val plot: String, val img: String)
class SerData(val seasons: List<Int>, val eps: Map<Int, List<Ep>>)
fun epRecId(src: String, e: Ep) = "ser_${src}_${e.id}"

object SerLast {
    private fun sp(c: android.content.Context) = c.getSharedPreferences("vod_last", 0)
    // clé de la série -> "idEpisode|saison|numéro|heure"
    fun set(c: android.content.Context, serKey: String, e: Ep, last: Boolean = false) { sp(c).edit().putString(serKey, "${e.id}|${e.season}|${e.num}|${System.currentTimeMillis()}|${if (last) 1 else 0}").apply() }
    // Série terminée : son dernier épisode a été regardé jusqu'au bout (et il n'y en a pas d'autre).
    fun finished(c: android.content.Context, serKey: String): Boolean {
        val p = sp(c).getString(serKey, null)?.split("|") ?: return false
        if (p.getOrNull(4) != "1") return false
        val src = serKey.split(":").getOrNull(1) ?: return false
        val w = Watch.get(c, "ser_${src}_${p[0]}") ?: return false
        return w.second > 0L && w.first >= w.second * 0.95
    }
    // Un nouvel épisode est apparu après celui noté comme le dernier : la série redevient « à suivre ».
    fun unmarkLast(c: android.content.Context, serKey: String) {
        val p = sp(c).getString(serKey, null)?.split("|")?.toMutableList() ?: return
        if (p.getOrNull(4) != "1") return
        p[4] = "0"; sp(c).edit().putString(serKey, p.joinToString("|")).apply()
    }
    fun get(c: android.content.Context, serKey: String): Triple<String, Int, Int>? {
        val p = sp(c).getString(serKey, null)?.split("|") ?: return null
        if (p.size < 3) return null
        return Triple(p[0], p[1].toIntOrNull() ?: 1, p[2].toIntOrNull() ?: 1)
    }
    fun clear(c: android.content.Context, serKey: String) { sp(c).edit().remove(serKey).apply() }
    fun all(c: android.content.Context): List<Pair<String, Long>> = try {
        sp(c).all.mapNotNull { (k, v) -> (v as? String)?.split("|")?.getOrNull(3)?.toLongOrNull()?.let { k to it } }.sortedByDescending { it.second }
    } catch (e: Exception) { emptyList() }
}

// Films et catégories cachés, noms de catégories modifiés (gardés sur l'appareil).
object VodPrefs {
    var hidCats by mutableStateOf(setOf<String>())
    var hidVods by mutableStateOf(mapOf<String, String>())   // clé du film → titre (pour la liste des films cachés)
    var lockCats by mutableStateOf(setOf<String>())     // catégories verrouillées par le code (Lock.kt)
    var names by mutableStateOf(mapOf<String, String>())
    var pins by mutableStateOf(setOf<String>())     // catégories affichées en rangée sur la page principale
    var cc by mutableStateOf(mapOf<String, String>())  // pays choisi à la main pour une catégorie de films
    var sort by mutableStateOf(0)                   // 0 = plus récents, 1 = mieux notés, 2 = A–Z
    var posterOv by mutableStateOf(mapOf<String, String>())   // affiche choisie à la main
    var backOv by mutableStateOf(mapOf<String, String>())     // grande image choisie à la main
    var watched by mutableStateOf(setOf<String>())            // marqués « vus »
    var myList by mutableStateOf(listOf<String>())            // « My List » : clés des titres, le dernier ajouté d'abord
    private var loaded = false
    private fun sp(c: android.content.Context) = c.getSharedPreferences("vod", 0)

    fun load(c: android.content.Context) {
        if (loaded) return
        loaded = true
        try {
            val j = JSONObject(sp(c).getString("j", "{}") ?: "{}")
            j.optJSONArray("hc")?.let { a -> hidCats = (0 until a.length()).map { a.optString(it) }.toSet() }
            j.optJSONArray("lc")?.let { a -> lockCats = (0 until a.length()).map { a.optString(it) }.toSet() }
            j.optJSONObject("hv")?.let { o -> hidVods = o.keys().asSequence().associateWith { o.optString(it) } }
            j.optJSONObject("nm")?.let { o -> names = o.keys().asSequence().associateWith { o.optString(it) } }
            j.optJSONArray("pn")?.let { a -> pins = (0 until a.length()).map { a.optString(it) }.toSet() }
            sort = j.optInt("so", 0)
            j.optJSONObject("cc")?.let { o -> cc = o.keys().asSequence().associateWith { o.optString(it) } }
            j.optJSONObject("po")?.let { o -> posterOv = o.keys().asSequence().associateWith { o.optString(it) } }
            j.optJSONObject("bo")?.let { o -> backOv = o.keys().asSequence().associateWith { o.optString(it) } }
            j.optJSONArray("wt")?.let { a -> watched = (0 until a.length()).map { a.optString(it) }.toSet() }
            j.optJSONArray("ml")?.let { a -> myList = (0 until a.length()).map { a.optString(it) } }
        } catch (e: Exception) { }
    }
    private fun save(c: android.content.Context) {
        val j = JSONObject()
        j.put("hc", JSONArray(hidCats.toList()))
        j.put("lc", JSONArray(lockCats.toList()))
        j.put("hv", JSONObject(hidVods as Map<*, *>))
        j.put("nm", JSONObject(names as Map<*, *>))
        j.put("pn", JSONArray(pins.toList()))
        j.put("so", sort)
        j.put("cc", JSONObject(cc as Map<*, *>))
        j.put("po", JSONObject(posterOv as Map<*, *>))
        j.put("bo", JSONObject(backOv as Map<*, *>))
        j.put("wt", JSONArray(watched.toList()))
        j.put("ml", JSONArray(myList))
        sp(c).edit().putString("j", j.toString()).apply()
    }
    // Caché : retiré aussi du catalogue gardé sur l'appareil. Ré-affiché : la liste est rechargée pour le retrouver.
    fun hideCat(c: android.content.Context, k: String, on: Boolean) { hidCats = if (on) hidCats + k else hidCats - k; save(c); if (on) VodCatalog.prune(c) else VodCatalog.reload() }
    fun hideVod(c: android.content.Context, v: Vod, on: Boolean) { hidVods = if (on) hidVods + (vodKey(v) to v.title) else hidVods - vodKey(v); save(c); if (on) VodCatalog.prune(c) else VodCatalog.reload() }
    fun showVod(c: android.content.Context, k: String) { hidVods = hidVods - k; save(c); VodCatalog.reload() }
    fun lockCat(c: android.content.Context, k: String, on: Boolean) { lockCats = if (on) lockCats + k else lockCats - k; save(c) }
    fun pin(c: android.content.Context, k: String, on: Boolean) { pins = if (on) pins + k else pins - k; save(c) }
    fun setSort(c: android.content.Context, m: Int) { sort = m; save(c) }
    fun setPoster(c: android.content.Context, k: String, u: String) { posterOv = if (u.isBlank()) posterOv - k else posterOv + (k to u); save(c) }
    fun setBack(c: android.content.Context, k: String, u: String) { backOv = if (u.isBlank()) backOv - k else backOv + (k to u); save(c) }
    // Ajout : en tête de la liste (comme Netflix). Un titre fini reste dans la liste jusqu'à ce qu'on le retire.
    fun setMyList(c: android.content.Context, k: String, on: Boolean) { myList = if (on) listOf(k) + (myList - k) else myList - k; save(c) }
    fun setWatched(c: android.content.Context, k: String, on: Boolean) { watched = if (on) watched + k else watched - k; save(c) }
    fun setCountry(c: android.content.Context, k: String, code: String) { cc = if (code.isEmpty()) cc - k else cc + (k to code); save(c) }
    fun rename(c: android.content.Context, k: String, n: String) { names = if (n.isBlank()) names - k else names + (k to n.trim()); save(c) }
}

// Réglages > Parental lock : les catégories de films ou de séries (clé, nom affiché, pays), d'après le catalogue gardé sur l'appareil.
suspend fun vodCatList(c: android.content.Context, kind: String, cfg: Cfg): List<Triple<String, String, String>> = withContext(Dispatchers.IO) {
    VodPrefs.load(c)
    val k = VodCatalog.mem[kind] ?: VodCatalog.disk(c, kind) ?: return@withContext emptyList()
    val has = k.films.mapTo(HashSet()) { it.cat }
    k.cats.filter { it.key in has && it.key !in VodPrefs.hidCats }
        .map { Triple(it.key, VodPrefs.names[it.key] ?: catLabel(it.name), countryLabel(vodCountry(it, cfg, VodPrefs.cc))) }
        .sortedBy { it.second.lowercase() }
}

private object VodData {
    var catsCache: Pair<Long, List<VodCat>>? = null
    val streamsCache = HashMap<String, Pair<Long, List<Vod>>>()
    val infoCache = object : LinkedHashMap<String, VodInfo>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, VodInfo>?) = size > 600
    }
    // Fiches gardées sur l'appareil : logos et images tout de suite, même après un redémarrage de l'app.
    private var diskLoaded = false
    private var dirty = 0
    // Date de chaque fiche : au-delà de 30 jours, elle est redemandée sans bruit (logo, image, résumé à jour), comme Netflix / Plex.
    private val infoTs = HashMap<String, Long>()
    // Langue du résumé de chaque fiche (celle de l'app, avec l'anglais quand TMDB n'a pas de traduction).
    private val infoLang = HashMap<String, String>()
    // Fiche gardée dans une autre langue que celle de l'app : son résumé est à redemander.
    fun other(k: String): Boolean = synchronized(infoCache) { infoCache.containsKey(k) && (infoLang[k] ?: "en") != Lang.code }
    // Texte traduit d'une fiche TMDB (« translations ») : la langue voulue, sinon l'anglais, sinon "".
    fun translated(t: JSONObject?, lang: String, field: String): String {
        val a = t?.optJSONArray("translations") ?: return ""
        val home = when (lang) { "fr" -> "FR"; "es" -> "ES"; else -> "US" }
        fun best(l: String, co: String) = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("iso_639_1") == l }
            .sortedByDescending { it.optString("iso_3166_1") == co }
            .firstNotNullOfOrNull { x -> x.optJSONObject("data")?.optString(field)?.trim()?.takeIf { it.isNotEmpty() && it != "null" } }
        return best(lang, home) ?: best("en", "US") ?: ""
    }
    private const val INFO_MAX_AGE = 30L * 24 * 3600000L
    // Séries en cours : redemandée au bout d'une semaine (nouveaux épisodes) ; et une fois pour les fiches d'avant le 23/12/2026,
    // dont le nombre d'épisodes comptait aussi ceux d'une saison annoncée.
    private const val EPS_FIX = 1798054200000L
    fun stale(k: String): Boolean = synchronized(infoCache) {
        val ts = infoTs[k] ?: return@synchronized false
        val age = System.currentTimeMillis() - ts
        val i = infoCache[k]
        age > INFO_MAX_AGE || (i != null && i.seasons > 0 && ts < EPS_FIX) || (i?.status == "Returning" && age > 7L * 24 * 3600000L)
    }
    // vod_info6 : nouvelle règle des logos (langue originale d'abord) → les fiches sont redemandées une fois.
    private fun file(c: android.content.Context) = java.io.File(c.filesDir, "vod_info6.json")

    fun cached(c: android.content.Context, k: String): VodInfo? {
        synchronized(infoCache) {
            if (!diskLoaded) {
                diskLoaded = true
                try {
                    val f = file(c)
                    if (f.exists()) {
                        val o = JSONObject(f.readText())
                        for (key in o.keys()) {
                            val x = o.optJSONObject(key) ?: continue
                            infoCache[key] = VodInfo(x.optString("p"), x.optString("g"), x.optString("y"), x.optLong("d"),
                                x.optString("r"), x.optString("b"), x.optString("dr"), x.optString("c"), x.optString("l"), x.optInt("sn"), x.optString("ti"), x.optInt("ne"), x.optString("st"))
                            // Fiche sans date (enregistrée avant) : comptée à partir d'aujourd'hui.
                            infoLang[key] = x.optString("pl").ifBlank { "en" }
                            infoTs[key] = x.optLong("t", 0L).takeIf { it > 0L } ?: System.currentTimeMillis()
                        }
                    }
                } catch (e: Exception) { }
            }
            return infoCache[k]
        }
    }

    fun flush(c: android.content.Context) { if (dirty > 0) { dirty = 0; saveDisk(c) } }

    // « Refresh info » : oublie la fiche d'un seul titre ; la prochaine lecture la recharge (fournisseur + TMDB).
    fun forget(c: android.content.Context, k: String) {
        cached(c, k)
        synchronized(infoCache) { infoCache.remove(k); infoTs.remove(k); infoLang.remove(k) }
        dirty = 0; saveDisk(c)
    }

    private fun saveDisk(c: android.content.Context) {
        val o = JSONObject()
        synchronized(infoCache) {
            for ((k, v) in infoCache) o.put(k, JSONObject().put("p", v.plot.take(800)).put("g", v.genre).put("y", v.year).put("d", v.durMs)
                .put("r", v.rating).put("b", v.backdrop).put("dr", v.director).put("c", v.cast.take(200)).put("l", v.logo).put("sn", v.seasons).put("ti", v.tmdbId).put("ne", v.eps).put("st", v.status).put("pl", infoLang[k] ?: "en").put("t", infoTs[k] ?: System.currentTimeMillis()))
        }
        try { file(c).writeText(o.toString()) } catch (e: Exception) { }
    }
    private const val TTL = 30 * 60000L

    private fun api(s: Source) = "${s.host}/player_api.php?username=${s.user}&password=${s.pass}"
    private fun txt(s: Source, u: String) = openUrl(u, s.userAgent).bufferedReader().use { it.readText() }

    // Catégories du fournisseur (films ou séries ; les clés des séries portent "S" pour ne pas se mélanger).
    suspend fun catsOf(srcs: List<Source>, kind: String): List<VodCat> = withContext(Dispatchers.IO) {
        val out = ArrayList<VodCat>()
        for (s in srcs) try {
            val a = JSONArray(txt(s, api(s) + "&action=" + (if (kind == "series") "get_series_categories" else "get_vod_categories")))
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val id = o.str("category_id"); val n = o.str("category_name").trim()
                if (id.isNotBlank() && n.isNotBlank()) out.add(VodCat(if (kind == "series") "${s.id}|S|$id" else "${s.id}|$id", s.id, id, n))
            }
        } catch (e: Exception) { }
        out
    }

    // Épisodes d'une série (gardés en mémoire pour les 30 dernières séries ouvertes).
    val serCache = object : LinkedHashMap<String, SerData>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, SerData>?) = size > 30
    }
    fun parseEpisodes(j: JSONObject): SerData {
        val eps = HashMap<Int, MutableList<Ep>>()
        fun add(o: JSONObject, sk: Int) {
            val id = o.str("id"); if (id.isBlank()) return
            val inf = o.optJSONObject("info")
            var d = (inf?.str("duration_secs")?.toLongOrNull() ?: 0L) * 1000L
            if (d <= 0L) d = parseDur(inf?.str("duration") ?: "")
            val season = o.str("season").toIntOrNull() ?: sk
            eps.getOrPut(season) { ArrayList() }.add(Ep(id, season, o.str("episode_num").toIntOrNull() ?: 0, o.str("title").trim(),
                o.str("container_extension").ifBlank { "mp4" }, d, inf?.str("plot")?.trim() ?: "", inf?.str("movie_image") ?: ""))
        }
        when (val e = j.opt("episodes")) {
            is JSONObject -> for (k in e.keys()) { val a = e.optJSONArray(k) ?: continue; for (i in 0 until a.length()) a.optJSONObject(i)?.let { add(it, k.toIntOrNull() ?: 1) } }
            is JSONArray -> for (i in 0 until e.length()) {
                val x = e.opt(i)
                if (x is JSONArray) for (n in 0 until x.length()) x.optJSONObject(n)?.let { add(it, i + 1) }
                else if (x is JSONObject) add(x, 1)
            }
        }
        val m = eps.mapValues { (_, l) -> l.sortedBy { it.num } }
        return SerData(m.keys.sorted(), m)
    }
    suspend fun series(s: Source, v: Vod): SerData? = withContext(Dispatchers.IO) {
        val k = vodKey(v)
        synchronized(serCache) { serCache[k] }?.let { return@withContext it }
        try {
            val d = parseEpisodes(JSONObject(txt(s, api(s) + "&action=get_series_info&series_id=" + v.id)))
            synchronized(serCache) { serCache[k] = d }
            d
        } catch (e: Exception) { null }
    }

    suspend fun cats(srcs: List<Source>): List<VodCat> = withContext(Dispatchers.IO) {
        catsCache?.let { if (System.currentTimeMillis() - it.first < TTL && it.second.isNotEmpty()) return@withContext it.second }
        val out = ArrayList<VodCat>()
        for (s in srcs) try {
            val a = JSONArray(txt(s, api(s) + "&action=get_vod_categories"))
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val id = o.str("category_id"); val n = o.str("category_name").trim()
                if (id.isNotBlank() && n.isNotBlank()) out.add(VodCat("${s.id}|$id", s.id, id, n))
            }
        } catch (e: Exception) { }
        catsCache = Pair(System.currentTimeMillis(), out)
        out
    }

    // Films d'une catégorie : lus en flux (certaines catégories sont énormes), les plus récents d'abord.
    suspend fun streams(s: Source, cat: VodCat): List<Vod> = withContext(Dispatchers.IO) {
        streamsCache[cat.key]?.let { if (System.currentTimeMillis() - it.first < TTL) return@withContext it.second }
        val out = ArrayList<Vod>()
        try {
            android.util.JsonReader(java.io.InputStreamReader(openUrl(api(s) + "&action=get_vod_streams&category_id=" + cat.id, s.userAgent), Charsets.UTF_8).buffered(65536)).use { r ->
                fun scalar(): String = when (r.peek()) {
                    android.util.JsonToken.NULL -> { r.nextNull(); "" }
                    android.util.JsonToken.STRING, android.util.JsonToken.NUMBER -> r.nextString()
                    android.util.JsonToken.BOOLEAN -> r.nextBoolean().toString()
                    else -> { r.skipValue(); "" }
                }
                r.beginArray()
                while (r.hasNext()) {
                    var id = ""; var name = ""; var icon = ""; var rating = ""; var ext = ""; var added = ""; var tmdb = ""; var year = ""
                    r.beginObject()
                    while (r.hasNext()) {
                        when (r.nextName()) {
                            "stream_id" -> id = scalar()
                            "name" -> name = scalar()
                            "stream_icon" -> icon = scalar()
                            "rating" -> rating = scalar()
                            "container_extension" -> ext = scalar()
                            "added" -> added = scalar()
                            "tmdb", "tmdb_id" -> tmdb = scalar()
                            "year" -> year = scalar()
                            else -> r.skipValue()
                        }
                    }
                    r.endObject()
                    val n = id.toIntOrNull() ?: continue
                    val (t, y) = cleanTitle(name)
                    out.add(Vod(s.id, n, name, t, year.take(4).ifBlank { y }, icon, rating, ext.ifBlank { "mp4" }, added.toLongOrNull() ?: 0L, tmdb))
                }
                r.endArray()
            }
        } catch (e: Exception) { }
        val l = if (out.any { it.added > 0L }) out.sortedByDescending { it.added } else out
        streamsCache[cat.key] = Pair(System.currentTimeMillis(), l)
        l
    }

    // Fiche du film : celle du fournisseur, complétée par TMDB (grande image, résumé) si elle manque.
    suspend fun info(ctx: android.content.Context, s: Source, v: Vod): VodInfo = withContext(Dispatchers.IO) {
        val k = vodKey(v)
        // Fiche gardée : servie telle quelle, sauf après 30 jours (redemandée ; l'ancienne reste affichée en attendant).
        val old = cached(ctx, k)
        // Fiche gardée avec une distribution en écriture non latine : redemandée une fois (noms en lettres latines).
        val lang = Lang.code
        val ser = v.kind == "series"
        if (old != null && !stale(k) && VodTitles.isLatin(old.cast)) {
            if (!other(k)) return@withContext old
            // Langue de l'app changée : seul le résumé est redemandé (une petite demande), le reste de la fiche est gardé.
            val key = Tmdb.key(ctx)
            var plot = old.plot
            if (key.isNotBlank() && old.tmdbId.isNotBlank()) {
                val t = try { tmdbGet(key, (if (ser) "tv/" else "movie/") + old.tmdbId + "/translations") } catch (e: Exception) { null } ?: return@withContext old
                translated(t, lang, "overview").let { if (it.isNotEmpty()) plot = it }
            }
            val n = old.copy(plot = plot)
            synchronized(infoCache) { infoCache[k] = n; infoLang[k] = lang; dirty++ }
            if (dirty >= 5) { dirty = 0; saveDisk(ctx) }
            return@withContext n
        }
        var plot = ""; var genre = ""; var year = v.year; var dur = 0L; var rating = v.rating
        var back = ""; var dir = ""; var cast = ""; var tmdb = v.tmdb; var seasons = 0
        try {
            val j = JSONObject(txt(s, api(s) + (if (ser) "&action=get_series_info&series_id=" else "&action=get_vod_info&vod_id=") + v.id))
            if (ser) {
                val d = parseEpisodes(j)
                synchronized(serCache) { serCache[k] = d }
                seasons = d.seasons.size
            }
            val o = j.optJSONObject("info")
            if (o != null) {
                plot = o.str("plot").ifBlank { o.str("description") }.trim()
                genre = o.str("genre").trim()
                val rd = o.str("releasedate").ifBlank { o.str("release_date") }.ifBlank { o.str("releaseDate") }
                if (rd.length >= 4 && rd.take(4).all { it.isDigit() }) year = rd.take(4)
                dur = (o.str("duration_secs").toLongOrNull() ?: 0L) * 1000L
                if (dur <= 0L && !ser) dur = parseDur(o.str("duration"))
                o.str("rating").let { if (it.isNotBlank() && it != "0") rating = it }
                back = when (val b = o.opt("backdrop_path")) {
                    is JSONArray -> if (b.length() > 0) b.optString(0) else ""
                    is String -> b
                    else -> ""
                }
                dir = o.str("director").trim()
                cast = o.str("cast").ifBlank { o.str("actors") }.trim()
                o.str("tmdb_id").ifBlank { o.str("tmdb") }.let { if (it.isNotBlank() && it != "0") tmdb = it }
            }
        } catch (e: Exception) { }
        // TMDB : le logo du titre, et la grande image / le résumé s'ils manquent.
        var logo = ""; var tid = ""; var nEps = 0; var status = ""
        val key = Tmdb.key(ctx)
        if (key.isNotBlank()) try {
            // Logos : aussi dans la langue originale du titre (italien, allemand, portugais…).
            val ap = "?language=en-US&append_to_response=images,credits${if (lang == "en") "" else ",translations"}&include_image_language=en,null,fr,es,it,de,pt,nl,sv,da,no,fi,pl,tr,ca,ro,cs,hu,ja,ko,zh,ru,hi,ar,th,he,el"
            var m: JSONObject? = null
            val tp = if (ser) "tv" else "movie"
            if (tmdb.isNotBlank() && tmdb != "0") m = tmdbGet(key, "$tp/$tmdb$ap")
            if (m == null) {
                val q = URLEncoder.encode(v.title, "UTF-8")
                val yp = if (year.isBlank()) "" else if (ser) "&first_air_date_year=$year" else "&year=$year"
                val res = tmdbGet(key, "search/$tp?query=$q&include_adult=false&language=en-US$yp")?.optJSONArray("results")
                val id = if (res != null && res.length() > 0) res.optJSONObject(0)?.optInt("id", 0) ?: 0 else 0
                if (id > 0) m = tmdbGet(key, "$tp/$id$ap")
            }
            if (m != null) {
                tid = m.optInt("id", 0).let { if (it > 0) it.toString() else "" }
                if (tid.isNotEmpty() && VodTitles.providerTmdb(v) == tid) VodTitles.put(ctx, vodKey(v), VodTitles.pick(m, ser))
                if (ser) { nEps = airedEps(m); status = m.optString("status").let { if (it == "Returning Series") "Returning" else it } }
                // Distribution du fournisseur en écriture non latine (ex. japonais) : celle de TMDB, en lettres latines.
                if (cast.isNotBlank() && !VodTitles.isLatin(cast)) cast = ""
                if (cast.isBlank()) m.optJSONObject("credits")?.optJSONArray("cast")?.let { a ->
                    val names = ArrayList<String>()
                    for (i in 0 until minOf(8, a.length())) {
                        val o = a.optJSONObject(i) ?: continue
                        val nm = LatinNames.of(ctx, o.optInt("id", 0).let { if (it > 0) it.toString() else "" }, o.optString("name"))
                        if (nm.isNotBlank()) names.add(nm)
                        if (names.size >= 3) break
                    }
                    cast = names.joinToString(", ")
                }
                val bp = m.optString("backdrop_path")
                // Fond sans texte (comme Netflix / Apple TV) : une image TMDB « sans langue » (pas de titre imprimé dessus)
                // passe avant celle du fournisseur, qui porte souvent le titre ou le logo de la série.
                val clean = m.optJSONObject("images")?.optJSONArray("backdrops")?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                        .filter { it.isNull("iso_639_1") || it.optString("iso_639_1").let { l -> l.isBlank() || l == "null" } }
                        .maxByOrNull { it.optDouble("vote_average", 0.0) * 100 + it.optInt("vote_count", 0) }
                        ?.optString("file_path")?.takeIf { it.isNotBlank() && it != "null" }
                }
                if (clean != null) back = "https://image.tmdb.org/t/p/w1280$clean"
                else if (back.isBlank() && bp.isNotBlank() && bp != "null") back = "https://image.tmdb.org/t/p/w1280$bp"
                // Une seule langue partout, celle de l'app : le résumé de TMDB remplace celui du fournisseur. Pas de traduction : l'anglais.
                translated(if (lang == "en") null else m.optJSONObject("translations"), lang, "overview").ifEmpty { m.optString("overview").trim() }
                    .let { if (it.isNotBlank()) plot = it }
                if (year.isBlank()) year = m.optString(if (ser) "first_air_date" else "release_date").take(4)
                // Durée du fournisseur absente ou aberrante (ex. « 2 min » pour un film) : celle de TMDB.
                if (!ser && dur < 10 * 60000L) m.optLong("runtime", 0L).let { if (it > 0) dur = it * 60000L }
                if (ser && seasons <= 0) seasons = m.optInt("number_of_seasons", 0)
                if (rating.isBlank() || rating == "0") m.optDouble("vote_average", 0.0).let { if (it > 0) rating = "%.1f".format(it) }
                m.optJSONArray("genres")?.let { g -> (0 until g.length()).mapNotNull { g.optJSONObject(it)?.optString("name") }.joinToString(", ").let { if (it.isNotBlank()) genre = it } }
                // Logo : anglais d'abord, puis sans texte, puis n'importe lequel (PNG seulement : les SVG ne s'affichent pas).
                val ls = m.optJSONObject("images")?.optJSONArray("logos")
                if (ls != null) {
                    val all = (0 until ls.length()).mapNotNull { ls.optJSONObject(it) }
                        .filter { it.optString("file_path").endsWith(".png", true) }
                    // Comme Kodi : le logo dans la langue originale du titre d'abord, puis anglais, puis sans texte, puis les autres.
                    // Titre à autre alphabet (japonais, coréen…) : son titre affiché est anglais, donc logo anglais d'abord.
                    fun lg(x: JSONObject) = x.optString("iso_639_1")
                    fun noText(x: JSONObject) = x.isNull("iso_639_1") || lg(x).isBlank() || lg(x) == "null"
                    val ol = m.optString("original_language")
                    val latin = VodTitles.isLatin(m.optString(if (ser) "original_name" else "original_title"))
                    val pick = (if (latin && ol.isNotBlank()) all.firstOrNull { lg(it) == ol } else null)
                        ?: all.firstOrNull { lg(it) == "en" }
                        ?: all.firstOrNull { noText(it) }
                        ?: all.firstOrNull { lg(it) == "fr" || lg(it) == "es" }
                        ?: all.firstOrNull()
                    if (pick != null) logo = "https://image.tmdb.org/t/p/w500" + pick.optString("file_path")
                }
            }
        } catch (e: Exception) { }
        val r = VodInfo(plot, genre, year, dur, rating, back, dir, cast, logo, seasons, tid, nEps, status)
        // Rafraîchissement raté (réseau) : on garde l'ancienne fiche plutôt qu'une fiche vide (nouvel essai demain).
        val failed = old != null && r.logo.isBlank() && r.backdrop.isBlank() && r.plot.isBlank()
        val fin = if (failed) old!! else r
        synchronized(infoCache) {
            infoCache[k] = fin; infoLang[k] = lang; dirty++
            infoTs[k] = if (failed) System.currentTimeMillis() - INFO_MAX_AGE + 24 * 3600000L else System.currentTimeMillis()
        }
        // Écrit sur l'appareil toutes les 5 nouvelles fiches (et pas à chaque fois).
        if (dirty >= 5) { dirty = 0; saveDisk(ctx) }
        fin
    }

    fun tmdbGet(key: String, path: String): JSONObject? {
        val bearer = key.length > 40
        val sep = if (path.contains('?')) "&" else "?"
        val c = URL("https://api.themoviedb.org/3/" + path + (if (bearer) "" else sep + "api_key=" + URLEncoder.encode(key, "UTF-8"))).openConnection() as HttpURLConnection
        c.connectTimeout = 10000; c.readTimeout = 15000
        c.setRequestProperty("Accept", "application/json")
        if (bearer) c.setRequestProperty("Authorization", "Bearer $key")
        if (c.responseCode !in 200..299) return null
        return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
    }

    fun parseDur(s: String): Long {
        val p = s.trim().split(":").mapNotNull { it.trim().toLongOrNull() }
        return when (p.size) {
            3 -> (p[0] * 3600 + p[1] * 60 + p[2]) * 1000L
            2 -> (p[0] * 3600 + p[1] * 60) * 1000L
            else -> (s.filter { it.isDigit() }.toLongOrNull() ?: 0L) * 60000L
        }
    }
}

// ---- Catalogue complet : tous les films du fournisseur, gardé sur l'appareil, renouvelé une fois par jour ----
private class Catalog(val ts: Long, val cats: List<VodCat>, val films: List<Vod>)

private object VodCatalog {
    val mem = HashMap<String, Catalog>()          // "movie" / "series"
    const val DAY = 24 * 3600000L
    private const val VER = 1
    private fun file(c: android.content.Context, kind: String) = java.io.File(c.filesDir, if (kind == "series") "ser_catalog.gz" else "vod_catalog.gz")

    fun disk(c: android.content.Context, kind: String): Catalog? {
        mem[kind]?.let { return it }
        return try {
            val f = file(c, kind)
            if (!f.exists()) return null
            java.io.DataInputStream(java.util.zip.GZIPInputStream(f.inputStream().buffered(65536))).use { i ->
                if (i.readInt() != VER) return null
                val ts = i.readLong()
                val cats = ArrayList<VodCat>()
                repeat(i.readInt()) { cats.add(VodCat(i.readUTF(), i.readUTF(), i.readUTF(), i.readUTF())) }
                val n = i.readInt()
                val films = ArrayList<Vod>(n)
                repeat(n) {
                    val src = i.readUTF(); val id = i.readInt(); val name = i.readUTF(); val icon = i.readUTF(); val rating = i.readUTF()
                    val ext = i.readUTF(); val added = i.readLong(); val tmdb = i.readUTF(); val year = i.readUTF(); val cat = i.readUTF()
                    val (t, y) = cleanTitle(name)
                    films.add(Vod(src, id, name, t, year.ifBlank { y }, icon, rating, ext, added, tmdb, cat, kind))
                }
                Catalog(ts, cats, films).also { mem[kind] = it }
            }
        } catch (e: Exception) { null }
    }

    private fun save(c: android.content.Context, kind: String, k: Catalog) {
        try {
            val tmp = java.io.File(c.filesDir, "${kind}_catalog.tmp")
            java.io.DataOutputStream(java.util.zip.GZIPOutputStream(tmp.outputStream().buffered(65536))).use { o ->
                o.writeInt(VER); o.writeLong(k.ts)
                o.writeInt(k.cats.size)
                for (x in k.cats) { o.writeUTF(x.key); o.writeUTF(x.src); o.writeUTF(x.id); o.writeUTF(x.name.take(500)) }
                o.writeInt(k.films.size)
                for (v in k.films) {
                    o.writeUTF(v.src); o.writeInt(v.id); o.writeUTF(v.name.take(500)); o.writeUTF(v.icon.take(1000)); o.writeUTF(v.rating.take(20))
                    o.writeUTF(v.ext.take(10)); o.writeLong(v.added); o.writeUTF(v.tmdb.take(20)); o.writeUTF(v.year.take(4)); o.writeUTF(v.cat)
                }
            }
            tmp.renameTo(file(c, kind))
        } catch (e: Exception) { }
    }

    // Titres et catégories cachés : jamais gardés (fichier plus petit, ouverture plus rapide).
    private fun strip(l: List<Vod>): List<Vod> {
        val hc = VodPrefs.hidCats; val hv = VodPrefs.hidVods
        return if (hc.isEmpty() && hv.isEmpty()) l else l.filter { it.cat !in hc && vodKey(it) !in hv }
    }
    fun prune(c: android.content.Context) {
        Thread {
            for (kind in mem.keys.toList()) {
                val k = mem[kind] ?: continue
                val f = strip(k.films)
                if (f.size == k.films.size) continue
                val n = Catalog(k.ts, k.cats, f)
                mem[kind] = n
                save(c, kind, n)
            }
        }.start()
    }
    // Un titre ou une catégorie ré-affiché : la liste est téléchargée à nouveau tout de suite.
    var reloadTick by androidx.compose.runtime.mutableStateOf(0)
    fun reload() {
        for (kind in mem.keys.toList()) mem[kind]?.let { mem[kind] = Catalog(0L, it.cats, it.films) }
        reloadTick++
    }

    // Toute la liste en une fois (lue en flux : certains comptes ont des dizaines de milliers de films).
    suspend fun fetch(c: android.content.Context, srcs: List<Source>, kind: String): Catalog? = withContext(Dispatchers.IO) {
        val ser = kind == "series"
        val cats = VodData.catsOf(srcs, kind)
        val films = ArrayList<Vod>()
        var ok = false
        for (s in srcs) try {
            val u = "${s.host}/player_api.php?username=${s.user}&password=${s.pass}&action=" + (if (ser) "get_series" else "get_vod_streams")
            android.util.JsonReader(java.io.InputStreamReader(openUrl(u, s.userAgent), Charsets.UTF_8).buffered(65536)).use { r ->
                fun scalar(): String = when (r.peek()) {
                    android.util.JsonToken.NULL -> { r.nextNull(); "" }
                    android.util.JsonToken.STRING, android.util.JsonToken.NUMBER -> r.nextString()
                    android.util.JsonToken.BOOLEAN -> r.nextBoolean().toString()
                    else -> { r.skipValue(); "" }
                }
                r.beginArray()
                while (r.hasNext()) {
                    var id = ""; var name = ""; var icon = ""; var rating = ""; var ext = ""; var added = ""; var tmdb = ""; var year = ""; var cat = ""
                    r.beginObject()
                    while (r.hasNext()) {
                        when (r.nextName()) {
                            "stream_id", "series_id" -> id = scalar()
                            "name" -> name = scalar()
                            "stream_icon", "cover" -> icon = scalar()
                            "rating" -> rating = scalar()
                            "container_extension" -> ext = scalar()
                            "added", "last_modified" -> added = scalar()
                            "tmdb", "tmdb_id" -> tmdb = scalar()
                            "year" -> year = scalar()
                            "releaseDate", "release_date" -> if (year.isBlank()) year = scalar().take(4) else r.skipValue()
                            "category_id" -> cat = scalar()
                            else -> r.skipValue()
                        }
                    }
                    r.endObject()
                    val n = id.toIntOrNull() ?: continue
                    val (t, y) = cleanTitle(name)
                    films.add(Vod(s.id, n, name, t, year.take(4).ifBlank { y }, icon, rating, ext.ifBlank { "mp4" }, added.toLongOrNull() ?: 0L, tmdb,
                        if (ser) "${s.id}|S|$cat" else "${s.id}|$cat", kind))
                }
                r.endArray()
            }
            ok = true
        } catch (e: Exception) { }
        if (!ok || films.isEmpty()) return@withContext null
        val k = Catalog(System.currentTimeMillis(), cats, strip(films))
        mem[kind] = k
        save(c, kind, k)
        k
    }
}

// ---- Page principale prête : les rangées gardées sur l'appareil, affichées avant même la lecture du catalogue ----
private object VodSnap {
    private const val VER = 1
    private fun file(c: android.content.Context, kind: String, country: String) = java.io.File(c.filesDir, "snap_${if (kind == "series") "ser" else "vod"}_${country.ifEmpty { "all" }}.gz")
    fun save(c: android.content.Context, kind: String, country: String, rows: List<VRow>) {
        try {
            val tmp = java.io.File(c.filesDir, "snap_${kind}.tmp")
            java.io.DataOutputStream(java.util.zip.GZIPOutputStream(tmp.outputStream().buffered(65536))).use { o ->
                o.writeInt(VER); o.writeInt(rows.size)
                for (r in rows) {
                    o.writeUTF(r.key); o.writeUTF(r.title); o.writeInt(r.total)
                    val ct = r.cat
                    o.writeBoolean(ct != null)
                    if (ct != null) { o.writeUTF(ct.key); o.writeUTF(ct.src); o.writeUTF(ct.id); o.writeUTF(ct.name.take(500)) }
                    o.writeInt(r.films.size)
                    for (v in r.films) {
                        o.writeUTF(v.src); o.writeInt(v.id); o.writeUTF(v.name.take(500)); o.writeUTF(v.title.take(500)); o.writeUTF(v.year.take(4))
                        o.writeUTF(v.icon.take(1000)); o.writeUTF(v.rating.take(20)); o.writeUTF(v.ext.take(10)); o.writeLong(v.added)
                        o.writeUTF(v.tmdb.take(20)); o.writeUTF(v.cat)
                    }
                }
            }
            tmp.renameTo(file(c, kind, country))
        } catch (e: Exception) { }
    }
    fun load(c: android.content.Context, kind: String, country: String): List<VRow>? {
        val f = file(c, kind, country)
        if (!f.exists()) return null
        return try { java.io.DataInputStream(java.util.zip.GZIPInputStream(f.inputStream().buffered(65536))).use { i ->
            if (i.readInt() != VER) return null
            List(i.readInt()) {
                val key = i.readUTF(); val title = i.readUTF(); val total = i.readInt()
                val ct = if (i.readBoolean()) VodCat(i.readUTF(), i.readUTF(), i.readUTF(), i.readUTF()) else null
                val films = List(i.readInt()) {
                    Vod(i.readUTF(), i.readInt(), i.readUTF(), i.readUTF(), i.readUTF(), i.readUTF(), i.readUTF(), i.readUTF(), i.readLong(), i.readUTF(), i.readUTF(), kind)
                }
                VRow(key, title, films, total, ct)
            }
        } } catch (e: Exception) { null }
    }
}

// ---- Listes TMDB (tendances, populaires, mieux notés), gardées 12 h ----
private class TItem(val id: String, val title: String, val orig: String, val year: String, val rec: Boolean = false)

private object VodLists {
    val mem = HashMap<String, Pair<Long, Map<String, List<TItem>>>>()
    private const val TTL = 12 * 3600000L
    private fun file(c: android.content.Context, kind: String) = java.io.File(c.filesDir, if (kind == "series") "ser_tmdb_lists.json" else "vod_tmdb_lists2.json")
    fun paths(kind: String) = if (kind == "series")
        listOf("trending" to "trending/tv/week", "popular" to "tv/popular", "top" to "tv/top_rated")
    else listOf("trending" to "trending/movie/week", "popular" to "movie/popular", "top" to "movie/top_rated")

    suspend fun get(c: android.content.Context, kind: String): Map<String, List<TItem>> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        mem[kind]?.let { if (now - it.first < TTL) return@withContext it.second }
        var old: Pair<Long, Map<String, List<TItem>>>? = null
        try {
            val f = file(c, kind)
            if (f.exists()) {
                val o = JSONObject(f.readText())
                val m = HashMap<String, List<TItem>>()
                o.optJSONObject("l")?.let { l ->
                    for (k in l.keys()) { val a = l.optJSONArray(k) ?: continue; m[k] = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { TItem(it.optString("i"), it.optString("t"), it.optString("o"), it.optString("y")) } }
                }
                old = Pair(o.optLong("ts"), m)
                if (now - o.optLong("ts") < TTL && m.isNotEmpty()) { mem[kind] = old!!; return@withContext m }
            }
        } catch (e: Exception) { }
        val key = Tmdb.key(c)
        if (key.isBlank()) return@withContext old?.second ?: emptyMap()
        val ser = kind == "series"
        val m = HashMap<String, List<TItem>>()
        for ((k, path) in paths(kind)) {
            val l = ArrayList<TItem>()
            for (page in 1..5) try {
                val res = VodData.tmdbGet(key, "$path?language=en-US&page=$page")?.optJSONArray("results") ?: break
                for (i in 0 until res.length()) {
                    val o = res.optJSONObject(i) ?: continue
                    l.add(if (ser) TItem(o.optString("id"), o.optString("name"), o.optString("original_name"), o.optString("first_air_date").take(4))
                          else TItem(o.optString("id"), o.optString("title"), o.optString("original_title"), o.optString("release_date").take(4)))
                }
            } catch (e: Exception) { break }
            if (l.isNotEmpty()) m[k] = l
        }
        if (m.isEmpty()) return@withContext old?.second ?: emptyMap()
        mem[kind] = Pair(now, m)
        try {
            val l = JSONObject()
            for ((k, v) in m) l.put(k, JSONArray(v.map { JSONObject().put("i", it.id).put("t", it.title).put("o", it.orig).put("y", it.year) }))
            file(c, kind).writeText(JSONObject().put("ts", now).put("l", l).toString())
        } catch (e: Exception) { }
        m
    }
}

// ---- Page de détail : distribution, titres similaires, images des épisodes (TMDB, gardés en mémoire) ----
class CastP(val name: String, val role: String, val eps: Int, val photo: String, val pid: String = "", val crew: Boolean = false)
// Épisode dont le titre ouvre la description du guide (« Le retour. Paul rentre… », « "Le retour" - … »).
// Le titre doit s'arrêter net (ponctuation, guillemet, ligne) ; sans ponctuation, il faut plusieurs mots puis une majuscule.
// Deux épisodes du même titre, ou aucun : null (mieux vaut la page normale qu'un mauvais épisode).
internal fun <T> epAtStart(desc: String, series: String, eps: List<Pair<T, String>>): T? {
    val quotes = "\"«»“”„'‘’"
    fun lead(x: String) = x.trimStart { it.isWhitespace() || it in quotes || it in ".:;,-–—|·•" }
    var d = lead(desc)
    LiveVod.leadTag(d)?.let { d = lead(d.drop(it)) }
    val starts = ArrayList<String>().apply {
        add(d)
        if (series.length >= 2 && d.startsWith(series, ignoreCase = true) && d.length > series.length && !d[series.length].isLetterOrDigit()) add(0, lead(d.drop(series.length)))
    }
    val names = HashMap<String, HashSet<T>>()
    for ((e, n) in eps) { val k = vnorm(n); if (k.length >= 3) names.getOrPut(k) { HashSet() }.add(e) }
    for (t in starts) for (i in minOf(140, t.length) downTo 2) {
        val c = t.getOrNull(i)
        val next = t.getOrNull(i + 1)
        val words = t.take(i).trim().split(' ').size
        val ends = c == null || c == '\n' || c in ".:;!?…|–—·•" || c in "\"»”" || (c == '(' && words >= 2) ||
            (c == '-' && t[i - 1] == ' ') || t[i - 1] in "!?…" ||
            (c == ' ' && next != null && (next.isUpperCase() || next in "«“\"") && words >= 2 && i >= 10)
        if (!ends) continue
        val hit = names[vnormRaw(t.take(i))] ?: continue
        return hit.singleOrNull()
    }
    return null
}

class EpMeta(val still: String, val air: String, val plot: String, val name: String, val runtime: Int)

// Épisodes doubles coupés en deux par le fournisseur (ex. Friends S6 : 25 fichiers, 23 épisodes TMDB) :
// les numéros ne correspondent plus après la coupure. On repère sur TMDB les épisodes nettement plus longs
// (≥ 1,5 × la durée habituelle de la saison), autant qu'il y a de fichiers en trop, et chacun reçoit deux fichiers
// à la suite (« (Part 1) », « (Part 2) ») ; la suite se recale. Sans indice clair : correspondance par numéro (comme avant).
// Clé du résultat : le numéro d'épisode du fournisseur.
private fun alignSeason(eps: List<Ep>, m: Map<Int, EpMeta>): Map<Int, EpMeta> {
    if (eps.isEmpty() || m.isEmpty()) return m
    val pn = eps.map { it.num }.distinct().sorted()
    val tn = m.keys.sorted()
    val extra = pn.size - tn.size
    if (extra <= 0) return m
    // Numérotations continues des deux côtés (sinon il manque des épisodes : on ne devine pas).
    if (pn.last() - pn.first() + 1 != pn.size || tn.last() - tn.first() + 1 != tn.size) return m
    val rts = tn.map { m[it]?.runtime ?: 0 }.filter { it > 0 }
    if (rts.size < (tn.size * 0.6).toInt().coerceAtLeast(1)) return m
    val med = rts.sorted()[rts.size / 2]
    val longs = tn.filter { (m[it]?.runtime ?: 0) >= med * 1.5 }.sortedByDescending { m[it]?.runtime ?: 0 }
    if (longs.size < extra) return m
    val doubles = longs.take(extra).toSet()
    fun part(em: EpMeta, k: Int) = EpMeta(em.still, em.air, em.plot,
        if (em.name.isBlank()) "Part $k" else "${em.name} (Part $k)", if (em.runtime > 0) em.runtime / 2 else 0)
    val out = HashMap<Int, EpMeta>()
    var i = 0
    for (t in tn) {
        if (i >= pn.size) break
        val em = m[t] ?: continue
        if (t in doubles && i + 1 < pn.size) { out[pn[i]] = part(em, 1); out[pn[i + 1]] = part(em, 2); i += 2 }
        else { out[pn[i]] = em; i++ }
    }
    return out
}

// Titres d'épisodes de TMDB, gardés pour le lecteur (« S2 · E1 · Elven Kings ») : ceux du fournisseur sont souvent
// vides ou du genre « Série - S02E01 ». Sinon, le titre du fournisseur nettoyé.
object EpNames {
    private val m = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val st = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun put(serKey: String, season: Int, num: Int, name: String, still: String = "") {
        if (name.isNotBlank()) m["$serKey|$season|$num"] = name
        if (still.isNotBlank()) st["$serKey|$season|$num"] = still
    }
    fun get(serKey: String, season: Int, num: Int): String? = m["$serKey|$season|$num"]
    // Image de l'épisode en bonne résolution (TMDB 780 px), pour la carte « À suivre ».
    fun still(serKey: String, season: Int, num: Int): String? = st["$serKey|$season|$num"]
}
private val RX_EP_TAG = Regex("(?i)\\b(S\\d{1,2}\\s*E\\d{1,3}|\\d{1,2}x\\d{1,3}|Episode\\s*\\d+|Ep\\.?\\s*\\d+)\\b")
fun epTitle(seriesTitle: String, e: Ep): String {
    var t = e.title
    if (seriesTitle.isNotBlank()) t = t.replace(seriesTitle, "", ignoreCase = true)
    t = RX_EP_TAG.replace(t, "")
    t = t.trim().trim('-', '–', ':', '|', '·', '.').trim().trim('-', '–', ':', '|', '·').trim()
    return t
}

class PCredit(val id: String, val title: String, val orig: String, val year: String, val poster: String, val tv: Boolean, val role: String, val pop: Double)
class PersonInfo(val name: String, val bio: String, val born: String, val died: String, val place: String, val dept: String, val photo: String, val credits: List<PCredit>)
// Personne ouverte depuis une fiche : on y revient après avoir regardé / ouvert un de ses titres.
// Titre ouvert depuis « More like this » : au retour, la sélection revient sur cette affiche.
private object DetailBack { var forKey = ""; var simIdx = 0 }
// Épisode lancé depuis la fiche : au retour du lecteur, la sélection revient dessus.
private object EpBack { var forKey = ""; var epId = "" }
// Personne ouverte depuis la recherche : on y revient après avoir ouvert un de ses titres.
private object SearchBack { var p: CastP? = null }
private object PersonBack { var forKey = ""; var p: CastP? = null; val avIdx = HashMap<String, Int>() }   // avIdx : dernière affiche choisie, par personne

private object VodTmdb {
    private val castC = HashMap<String, List<CastP>>()
    private val simC = HashMap<String, List<TItem>>()
    private val seaC = HashMap<String, Map<Int, EpMeta>>()

    suspend fun cast(c: android.content.Context, kind: String, id: String): List<CastP> = withContext(Dispatchers.IO) {
        val k = "$kind:$id"
        synchronized(castC) { castC[k] }?.let { return@withContext it }
        val key = Tmdb.key(c)
        if (key.isBlank() || id.isBlank()) return@withContext emptyList()
        val out = ArrayList<CastP>()
        try {
            val ser = kind == "series"
            val j = VodData.tmdbGet(key, if (ser) "tv/$id/aggregate_credits?language=en-US" else "movie/$id/credits?language=en-US")
            val a = j?.optJSONArray("cast")
            var looked = 0
            if (a != null) for (i in 0 until minOf(30, a.length())) {
                val o = a.optJSONObject(i) ?: continue
                val role = if (ser) o.optJSONArray("roles")?.optJSONObject(0)?.optString("character").orEmpty() else o.optString("character")
                val pp = o.optString("profile_path")
                // Nom en lettres latines (au plus 12 recherches par titre) ; sinon la personne n'est pas montrée.
                val raw = o.optString("name")
                val nm = if (LatinNames.latin(raw)) raw else if (looked++ < 12) LatinNames.of(c, o.optInt("id", 0).let { if (it > 0) it.toString() else "" }, raw) else ""
                if (nm.isBlank()) continue
                out.add(CastP(nm, role, if (ser) o.optInt("total_episode_count", 0) else 0,
                    if (pp.isNotBlank() && pp != "null") "https://image.tmdb.org/t/p/w185$pp" else "", o.optInt("id", 0).let { if (it > 0) it.toString() else "" }))
            }
            // Réalisation / création : ajoutés à la fin.
            val crew = j?.optJSONArray("crew")
            if (crew != null) for (i in 0 until crew.length()) {
                val o = crew.optJSONObject(i) ?: continue
                val job = if (ser) o.optJSONArray("jobs")?.optJSONObject(0)?.optString("job").orEmpty() else o.optString("job")
                if (job != "Director" && job != "Creator" && job != "Executive Producer") continue
                if (ser && job == "Executive Producer") continue
                val pp = o.optString("profile_path")
                val raw = o.optString("name")
                val nm = if (LatinNames.latin(raw)) raw else if (looked++ < 12) LatinNames.of(c, o.optInt("id", 0).let { if (it > 0) it.toString() else "" }, raw) else ""
                if (nm.isBlank()) continue
                if (out.none { it.name == nm && it.role == job })
                    out.add(CastP(nm, job, 0, if (pp.isNotBlank() && pp != "null") "https://image.tmdb.org/t/p/w185$pp" else "", o.optInt("id", 0).let { if (it > 0) it.toString() else "" }, crew = true))
                if (out.size >= 36) break
            }
        } catch (e: Exception) { }
        synchronized(castC) { castC[k] = out }
        out
    }

    // Fiche d'une personne (TMDB) : biographie dans la langue de l'app (sinon en anglais) et filmographie (films + séries).
    private val perC = HashMap<String, PersonInfo>()
    suspend fun person(c: android.content.Context, pid: String): PersonInfo? = withContext(Dispatchers.IO) {
        val lang = Lang.code
        val pk = "$pid:$lang"
        synchronized(perC) { perC[pk] }?.let { return@withContext it }
        val key = Tmdb.key(c)
        if (key.isBlank() || pid.isBlank()) return@withContext null
        try {
            val j = VodData.tmdbGet(key, "person/$pid?language=en-US&append_to_response=combined_credits,translations") ?: return@withContext null
            fun str(k: String) = j.optString(k).let { if (it == "null") "" else it }
            val pp = str("profile_path")
            val cr = ArrayList<PCredit>()
            val cc = j.optJSONObject("combined_credits")
            for ((arr, crew) in listOf(cc?.optJSONArray("cast") to false, cc?.optJSONArray("crew") to true)) {
                if (arr == null) continue
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    if (crew && o.optString("job") != "Director" && o.optString("job") != "Creator") continue
                    val tv = o.optString("media_type") == "tv"
                    // Talk-shows, cérémonies : pas de rôle ni d'affiche, on les laisse.
                    if (tv && !crew && o.optInt("episode_count", 0) <= 0) continue
                    val id = o.optInt("id", 0).toString()
                    val title = if (tv) o.optString("name") else o.optString("title")
                    val orig = if (tv) o.optString("original_name") else o.optString("original_title")
                    val year = (if (tv) o.optString("first_air_date") else o.optString("release_date")).take(4)
                    val pos = o.optString("poster_path").let { if (it.isBlank() || it == "null") "" else "https://image.tmdb.org/t/p/w185$it" }
                    val role = if (crew) o.optString("job") else o.optString("character").let { if (it == "null") "" else it }
                    if (title.isBlank()) continue
                    if (cr.none { it.id == id && it.tv == tv }) cr.add(PCredit(id, title, orig, year, pos, tv, role, o.optDouble("popularity", 0.0)))
                }
            }
            val out = PersonInfo(
                str("name"), VodData.translated(j.optJSONObject("translations"), lang, "biography").ifEmpty { str("biography") }, str("birthday"), str("deathday"), str("place_of_birth"), str("known_for_department"),
                if (pp.isNotBlank()) "https://image.tmdb.org/t/p/w342$pp" else "",
                cr.sortedWith(compareByDescending<PCredit> { it.year }.thenByDescending { it.pop })
            )
            synchronized(perC) { perC[pk] = out }
            out
        } catch (e: Exception) { null }
    }

    // Recherche de personnes (acteurs, réalisateurs) par nom.
    private val pplC = HashMap<String, List<CastP>>()
    suspend fun searchPeople(c: android.content.Context, q: String): List<CastP> = withContext(Dispatchers.IO) {
        val k = q.trim().lowercase()
        synchronized(pplC) { pplC[k] }?.let { return@withContext it }
        val key = Tmdb.key(c)
        if (key.isBlank() || k.length < 3) return@withContext emptyList()
        val out = ArrayList<CastP>()
        try {
            val a = VodData.tmdbGet(key, "search/person?language=en-US&include_adult=false&query=" + java.net.URLEncoder.encode(k, "UTF-8"))?.optJSONArray("results")
            if (a != null) for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val dep = o.optString("known_for_department")
                if (dep != "Acting" && dep != "Directing") continue
                val pp = o.optString("profile_path")
                // Sans photo et peu connu : on laisse (souvent des homonymes).
                if ((pp.isBlank() || pp == "null") && o.optDouble("popularity", 0.0) < 3.0) continue
                out.add(CastP(o.optString("name"), if (dep == "Acting") "Actor" else "Director", 0,
                    if (pp.isNotBlank() && pp != "null") "https://image.tmdb.org/t/p/w185$pp" else "", o.optInt("id", 0).toString()))
                if (out.size >= 10) break
            }
        } catch (e: Exception) { }
        synchronized(pplC) { pplC[k] = out }
        out
    }

    // Les quatre pages demandées en même temps ; first : les « recommendations » dès qu'elles sont là, sans attendre le reste.
    suspend fun similar(c: android.content.Context, kind: String, id: String, first: suspend (List<TItem>) -> Unit = {}): List<TItem> = withContext(Dispatchers.IO) {
        val k = "$kind:$id"
        synchronized(simC) { simC[k] }?.let { return@withContext it }
        val key = Tmdb.key(c)
        if (key.isBlank() || id.isBlank()) return@withContext emptyList()
        val ser = kind == "series"
        val tp = if (ser) "tv" else "movie"
        val jobs = listOf("recommendations", "similar").flatMap { path -> (1..2).map { page ->
            async { try { VodData.tmdbGet(key, "$tp/$id/$path?language=en-US&page=$page")?.optJSONArray("results") } catch (e: Exception) { null } }
        } }
        val out = ArrayList<TItem>()
        var ok = false
        for ((n, job) in jobs.withIndex()) {
            val a = job.await()
            if (a != null) {
                ok = true
                for (i in 0 until a.length()) {
                    val o = a.optJSONObject(i) ?: continue
                    val t = if (ser) TItem(o.optString("id"), o.optString("name"), o.optString("original_name"), o.optString("first_air_date").take(4), n < 2)
                            else TItem(o.optString("id"), o.optString("title"), o.optString("original_title"), o.optString("release_date").take(4), n < 2)
                    if (out.none { it.id == t.id }) out.add(t)
                }
            }
            if (n == 1 && out.isNotEmpty()) first(out.toList())
        }
        // Rien reçu (coupure) : pas gardé en mémoire, la prochaine ouverture redemande.
        if (ok) synchronized(simC) { simC[k] = out }
        out
    }

    // Titres des épisodes d'une saison dans une autre langue (celle du guide de la chaîne) : numéro -> titre.
    private val nameC = HashMap<String, Map<Int, String>>()
    suspend fun names(c: android.content.Context, id: String, n: Int, lang: String): Map<Int, String> = withContext(Dispatchers.IO) {
        val k = "$id:$n:$lang"
        synchronized(nameC) { nameC[k] }?.let { return@withContext it }
        val key = Tmdb.key(c)
        if (key.isBlank() || id.isBlank()) return@withContext emptyMap()
        val a = try { VodData.tmdbGet(key, "tv/$id/season/$n?language=$lang")?.optJSONArray("episodes") } catch (e: Exception) { null } ?: return@withContext emptyMap()
        val out = HashMap<Int, String>()
        for (i in 0 until a.length()) a.optJSONObject(i)?.let { o -> out[o.optInt("episode_number")] = o.optString("name") }
        synchronized(nameC) { nameC[k] = out }
        out
    }

    suspend fun season(c: android.content.Context, id: String, n: Int): Map<Int, EpMeta> = withContext(Dispatchers.IO) {
        val lang = Lang.code
        val k = "$id:$n:$lang"
        synchronized(seaC) { seaC[k] }?.let { return@withContext it }
        val key = Tmdb.key(c)
        if (key.isBlank() || id.isBlank()) return@withContext emptyMap()
        val out = HashMap<Int, EpMeta>()
        try {
            val a = VodData.tmdbGet(key, "tv/$id/season/$n?language=en-US")?.optJSONArray("episodes")
            // Résumés dans la langue de l'app (les titres d'épisodes restent les mêmes : ils servent à reconnaître l'épisode du guide).
            val loc = HashMap<Int, String>()
            if (lang != "en" && a != null) try {
                val b = VodData.tmdbGet(key, "tv/$id/season/$n?language=" + (if (lang == "fr") "fr-FR" else "es-ES"))?.optJSONArray("episodes")
                if (b != null) for (i in 0 until b.length()) b.optJSONObject(i)?.let { o -> o.optString("overview").trim().let { if (it.isNotEmpty() && it != "null") loc[o.optInt("episode_number")] = it } }
            } catch (e: Exception) { }
            if (a != null) for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val sp = o.optString("still_path")
                out[o.optInt("episode_number")] = EpMeta(if (sp.isNotBlank() && sp != "null") "https://image.tmdb.org/t/p/w780$sp" else "",
                    o.optString("air_date"), loc[o.optInt("episode_number")] ?: o.optString("overview"), o.optString("name"), o.optInt("runtime", 0))
            }
        } catch (e: Exception) { }
        synchronized(seaC) { seaC[k] = out }
        out
    }
}

// ---- Titres inconnus de TMDB : vérifiés en arrière-plan (une recherche par titre), mémorisés sur l'appareil, puis cachés ----
private object VodKnown {
    private val map = HashMap<String, Boolean>()
    private var loaded = false
    private var dirty = 0
    var tick by mutableStateOf(0)            // change quand de nouveaux titres inconnus sont trouvés (les rangées se refont)
    private fun file(c: android.content.Context) = java.io.File(c.filesDir, "vod_logo_ok.json")
    private fun load(c: android.content.Context) {
        if (loaded) return
        loaded = true
        try {
            val f = file(c)
            if (f.exists()) { val o = JSONObject(f.readText()); for (k in o.keys()) map[k] = o.optBoolean(k, true) }
        } catch (e: Exception) { }
    }
    fun unknown(c: android.content.Context): Set<String> = synchronized(map) { load(c); map.filterValues { !it }.keys.toHashSet() }
    fun checked(c: android.content.Context, k: String): Boolean = synchronized(map) { load(c); map.containsKey(k) }
    fun save(c: android.content.Context) {
        val o = JSONObject()
        synchronized(map) { for ((k, v) in map) o.put(k, v); dirty = 0 }
        try { file(c).writeText(o.toString()) } catch (e: Exception) { }
    }
    // true = TMDB a un logo de titre en anglais, français, espagnol (ou sans texte). Sinon le titre est caché.
    suspend fun check(c: android.content.Context, v: Vod): Boolean = withContext(Dispatchers.IO) {
        val k = vodKey(v)
        synchronized(map) { load(c); map[k] }?.let { return@withContext it }
        val key = Tmdb.key(c)
        if (key.isBlank()) return@withContext true
        var ok: Boolean
        val cached = VodData.cached(c, k)
        if (cached != null && cached.tmdbId.isNotBlank()) ok = cached.logo.isNotBlank()
        else {
            val ser = v.kind == "series"
            val tp = if (ser) "tv" else "movie"
            // 1) le numéro TMDB : celui du fournisseur, sinon une recherche (avec l'année, puis sans)
            var id = if (v.tmdb.isNotBlank() && v.tmdb != "0") v.tmdb else ""
            if (id.isEmpty()) {
                val q = URLEncoder.encode(v.title, "UTF-8")
                fun first(yp: String): String? = try {
                    VodData.tmdbGet(key, "search/$tp?query=$q&include_adult=false$yp")?.optJSONArray("results")?.let { a -> if (a.length() > 0) a.optJSONObject(0)?.optInt("id", 0)?.takeIf { it > 0 }?.toString() ?: "" else "" }
                } catch (e: Exception) { null }
                val yp = if (v.year.isBlank()) "" else if (ser) "&first_air_date_year=${v.year}" else "&year=${v.year}"
                id = first(yp) ?: return@withContext true          // erreur réseau : on ne cache rien
                if (id.isEmpty() && yp.isNotEmpty()) id = first("") ?: return@withContext true
            }
            // 2) ses logos — et, dans la même demande, le titre de référence (titre original / anglais).
            ok = if (id.isEmpty()) false else try {
                val m = VodData.tmdbGet(key, "$tp/$id?language=en-US&append_to_response=images&include_image_language=en,null,fr,es")
                    ?: return@withContext true
                if (VodTitles.providerTmdb(v) == id) VodTitles.put(c, k, VodTitles.pick(m, ser))
                val ls = m.optJSONObject("images")?.optJSONArray("logos") ?: return@withContext true
                (0 until ls.length()).any { ls.optJSONObject(it)?.optString("file_path")?.endsWith(".png", true) == true }
            } catch (e: Exception) { return@withContext true }
        }
        synchronized(map) { map[k] = ok; dirty++ }
        if (dirty >= 20) save(c)
        ok
    }
}

// ---- Noms d'acteurs en lettres latines (comme Netflix / Apple TV) : un nom japonais, coréen, chinois… est remplacé
// par sa forme latine prise dans les « aussi connu sous » de TMDB (ex. 大原めぐみ → Megumi Ohara). Sans forme latine :
// la personne est laissée de côté. Gardé pour toujours (une petite demande par personne, une seule fois).
private object LatinNames {
    private var map: HashMap<String, String>? = null
    private fun sp(c: android.content.Context) = c.getSharedPreferences("castlatin", android.content.Context.MODE_PRIVATE)
    fun latin(s: String) = s.any { it.isLetter() } && VodTitles.isLatin(s)
    // Appel réseau possible : hors du fil principal. Renvoie "" quand il n'y a pas de nom lisible.
    fun of(c: android.content.Context, pid: String, name: String): String {
        if (latin(name)) return name
        if (pid.isBlank()) return ""
        val m = synchronized(this) { map ?: HashMap<String, String>().also { h -> sp(c).all.forEach { (k, v) -> h[k] = v.toString() }; map = h } }
        synchronized(this) { m[pid] }?.let { return it }
        val key = Tmdb.key(c)
        if (key.isBlank()) return ""
        val j = try { VodData.tmdbGet(key, "person/$pid") } catch (e: Exception) { null } ?: return ""
        val aka = j.optJSONArray("also_known_as")
        var out = ""
        if (aka != null) for (i in 0 until aka.length()) { val a = aka.optString(i).trim(); if (latin(a)) { out = a; break } }
        synchronized(this) { m[pid] = out }
        try { sp(c).edit().putString(pid, out).apply() } catch (e: Exception) { }
        return out
    }
}

// ---- Titre de référence (comme Kodi) : le titre original (français pour un film français, espagnol pour un film espagnol,
// anglais pour un film américain…) ; pour les langues à autre alphabet (japonais, coréen, arabe…), le titre anglais.
// Utilisé partout (affiches, bannière, fiche, tri A–Z) ; la recherche trouve aussi le nom du fournisseur.
// Seulement pour les titres dont le fournisseur donne le numéro TMDB (sinon, son nom est gardé). Gardé pour toujours.
private object VodTitles {
    private val map = HashMap<String, String>()   // clé du titre → titre de référence ("" = garder le nom du fournisseur)
    private var loaded = false
    private var dirty = 0
    var tick by mutableStateOf(0)
    private fun file(c: android.content.Context) = java.io.File(c.filesDir, "vod_titles.json")
    private fun load(c: android.content.Context) {
        if (loaded) return
        loaded = true
        try { val f = file(c); if (f.exists()) { val o = JSONObject(f.readText()); for (k in o.keys()) map[k] = o.optString(k) } } catch (e: Exception) { }
    }
    fun known(c: android.content.Context, k: String): Boolean = synchronized(map) { load(c); map.containsKey(k) }
    fun put(c: android.content.Context, k: String, ref: String) { synchronized(map) { load(c); if (map[k] != ref) { map[k] = ref; dirty++ } } }
    fun save(c: android.content.Context) {
        val o = JSONObject()
        synchronized(map) { if (dirty == 0 && file(c).exists()) return; for ((k, v) in map) o.put(k, v); dirty = 0 }
        try { file(c).writeText(o.toString()) } catch (e: Exception) { }
    }
    // Copie de la liste avec les titres de référence (un seul passage, sous verrou).
    fun applyAll(c: android.content.Context, l: List<Vod>): List<Vod> = synchronized(map) {
        load(c)
        if (map.isEmpty()) l else l.map { v -> val r = map[vodKey(v)]; if (!r.isNullOrBlank() && r != v.title) v.copy(title = r) else v }
    }
    fun isLatin(s: String): Boolean = s.all { ch ->
        !ch.isLetter() || Character.UnicodeScript.of(ch.code) == Character.UnicodeScript.LATIN
    }
    // Le titre de référence d'après la fiche TMDB (demandée en anglais : "title" / "name" = anglais).
    fun pick(m: JSONObject, ser: Boolean): String {
        val orig = m.optString(if (ser) "original_name" else "original_title").trim()
        val en = m.optString(if (ser) "name" else "title").trim()
        return if (orig.isNotEmpty() && isLatin(orig)) orig else en.ifEmpty { orig }
    }
    fun providerTmdb(v: Vod): String = if (v.tmdb.isNotBlank() && v.tmdb != "0") v.tmdb.trim() else ""
    // Recherche ponctuelle (arrière-plan) : false = erreur réseau (on réessaiera plus tard).
    fun fetch(c: android.content.Context, v: Vod): Boolean {
        val k = vodKey(v)
        val id = providerTmdb(v)
        if (id.isEmpty()) { put(c, k, ""); return true }
        val key = Tmdb.key(c)
        if (key.isBlank()) return false
        val tp = if (v.kind == "series") "tv" else "movie"
        val m = try { VodData.tmdbGet(key, "$tp/$id?language=en-US") } catch (e: Exception) { null } ?: return false
        put(c, k, pick(m, v.kind == "series"))
        return true
    }
}

// Clé de tri A–Z : accents enlevés, article de tête ignoré (The / A / An, Le / La / Les / L', El / Los / Las, Un / Une, Il).
private val AZ_ARTICLES = setOf("the", "a", "an", "le", "la", "les", "l", "el", "los", "las", "un", "une", "il")
private val AZ_KEY_CACHE = java.util.concurrent.ConcurrentHashMap<String, String>()
private fun azKey(t: String): String = AZ_KEY_CACHE.getOrPut(t) {
    val n = RX_MARKS.replace(java.text.Normalizer.normalize(t.lowercase(), java.text.Normalizer.Form.NFD), "")
    val w = n.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
    (if (w.size > 1 && w[0] in AZ_ARTICLES) w.drop(1) else w).joinToString(" ")
}
// Lettre de la colonne A–Z : la 1re lettre de la clé, « # » pour un chiffre ou un autre signe.
private fun azLetter(t: String): Char = azKey(t).firstOrNull()?.let { if (it in 'a'..'z') it.uppercaseChar() else '#' } ?: '#'

// ---- Rapprochement TMDB ↔ fournisseur : numéro TMDB d'abord, sinon titre nettoyé + année ----
private val RX_NONAL = Regex("[^a-z0-9]+")
private val RX_MARKS = Regex("\\p{M}+")
private val RX_4K = Regex("\\b(4K|UHD|2160P?)\\b", RegexOption.IGNORE_CASE)

// Titres déjà normalisés : le calcul est fait une seule fois par titre (des milliers de films à comparer).
private val VNORM_CACHE = java.util.concurrent.ConcurrentHashMap<String, String>()
private fun vnorm(s: String): String {
    VNORM_CACHE[s]?.let { return it }
    val r = vnormRaw(s)
    if (VNORM_CACHE.size > 60000) VNORM_CACHE.clear()
    VNORM_CACHE[s] = r
    return r
}
private fun vnormRaw(s: String): String {
    // Les étiquettes de qualité au début ("4K HDR10+ …") ne comptent pas : sinon une version 4K n'est plus reconnue.
    val n = RX_MARKS.replace(java.text.Normalizer.normalize(stripLeadTags(s).lowercase(), java.text.Normalizer.Form.NFD), "")
    return RX_NONAL.replace(n, " ").trim().removePrefix("the ").replace(" ", "")
}

private class VodIndex(films: List<Vod>) {
    val byTmdb = HashMap<String, MutableList<Vod>>()
    val byTY = HashMap<String, MutableList<Vod>>()
    val byT = HashMap<String, MutableList<Vod>>()
    init {
        for (v in films) {
            if (v.tmdb.isNotBlank() && v.tmdb != "0") byTmdb.getOrPut(v.tmdb) { ArrayList() }.add(v)
            val t = vnorm(v.title)
            if (t.isEmpty()) continue
            if (v.year.isNotBlank()) byTY.getOrPut("$t|${v.year}") { ArrayList() }.add(v)
            byT.getOrPut(t) { ArrayList() }.add(v)
        }
    }
    fun find(t: TItem): List<Vod> {
        byTmdb[t.id]?.let { return it }
        val a = vnorm(t.title); val b = vnorm(t.orig)
        byTY["$a|${t.year}"]?.let { return it }
        if (b.isNotEmpty()) byTY["$b|${t.year}"]?.let { return it }
        // Sans année dans le nom du fournisseur : même titre, année absente ou à un an près.
        val y = t.year.toIntOrNull()
        val c = (byT[a].orEmpty() + (if (b != a) byT[b].orEmpty() else emptyList()))
            .filter { v -> v.year.isBlank() || (y != null && kotlin.math.abs((v.year.toIntOrNull() ?: 0) - y) <= 1) }
        return c
    }
}

// Une rangée de l'écran : tendances, 4K, ou une catégorie du fournisseur (cat non nul : "Tout voir", renommer, cacher).
private class VRow(val key: String, val title: String, val films: List<Vod>, val total: Int, val cat: VodCat?)
private class VRows(val rows: List<VRow>, val byCat: Map<String, List<Vod>>, val cats: List<VodCat>)

private fun watchedVods(ctx: android.content.Context): List<Pair<String, Long>> {
    val out = ArrayList<Pair<String, Long>>()
    try {
        for ((k, v) in ctx.getSharedPreferences("watch", 0).all) {
            if (!k.startsWith("vod_") || v !is String) continue
            val p = v.split("|"); if (p.size < 3) continue
            val pos = p[0].toLongOrNull() ?: 0L; val dur = p[1].toLongOrNull() ?: 0L; val ts = p[2].toLongOrNull() ?: 0L
            if (pos > 5000L && dur > 0L && pos < dur * 0.95) out.add(k to ts)
        }
    } catch (e: Exception) { }
    return out.sortedByDescending { it.second }
}

// Pays d'une catégorie de films : celui choisi à la main, sinon celui détecté dans son nom.
private fun vodCountry(c: VodCat, cfg: Cfg, cc: Map<String, String>): String = cc[c.key] ?: countryOf(c.name, cfg)

private const val ROW_MAX = 60

private fun sortFilms(l: List<Vod>, m: Int): List<Vod> = when (m) {
    1 -> l.sortedByDescending { it.rating.replace(',', '.').toDoubleOrNull() ?: -1.0 }
    2 -> l.sortedBy { azKey(it.title) }
    else -> l
}
private val SORT_LABELS = listOf("Newest", "Top rated", "A–Z")

private fun buildVodRows(
    ctx: android.content.Context, k: Catalog, srcIds: Set<String>, country: String, cfg: Cfg,
    hidCats: Set<String>, hidVods: Map<String, String>, names: Map<String, String>, lists: Map<String, List<TItem>>, pins: Set<String>, cc: Map<String, String>,
    kind: String, unknown: Set<String>, myList: List<String> = emptyList()
): VRows {
    // Titres de référence (titre original / anglais) pour tout : affiches, bannière, fiche, tri A–Z.
    @Suppress("NAME_SHADOWING") val k = Catalog(k.ts, k.cats, VodTitles.applyAll(ctx, k.films))
    val catBy = k.cats.associateBy { it.key }
    val okCats = k.cats.filter { it.src in srcIds && it.key !in hidCats && (country.isEmpty() || vodCountry(it, cfg, cc) == country) }
    val okKeys = okCats.map { it.key }.toHashSet()
    // base : tout ce qui est visible ; films : sans les titres inconnus de TMDB (gardés seulement dans « Continuer »).
    val base = k.films.filter { it.cat in okKeys && vodKey(it) !in hidVods }
    val films = if (unknown.isEmpty()) base else base.filter { vodKey(it) !in unknown }
    fun is4k(v: Vod) = RX_4K.containsMatchIn(v.name) || RX_4K.containsMatchIn(catBy[v.cat]?.name ?: "")
    val byCat = films.groupBy { it.cat }.mapValues { (_, l) -> if (l.any { it.added > 0L }) l.sortedByDescending { it.added } else l }
    val rows = ArrayList<VRow>()
    // Reprendre
    val cont = if (kind == "series") {
        // Séries : celles dont un épisode a été regardé, la plus récente d'abord.
        val byKey = base.associateBy { vodKey(it) }
        // Séries terminées (dernier épisode vu jusqu'au bout) : retirées, comme Netflix.
        SerLast.all(ctx).filter { !SerLast.finished(ctx, it.first) }.mapNotNull { byKey[it.first] }.take(ROW_MAX)
    } else {
        val byRec = base.associateBy { vodRecId(it) }
        // Une seule version par film (VF, VOSTFR, 4K…) : la plus récemment regardée.
        watchedVods(ctx).mapNotNull { byRec[it.first] }
            .distinctBy { x -> if (x.tmdb.isNotBlank() && x.tmdb != "0") "t" + x.tmdb else "n" + vnorm(x.title) + "|" + x.year }
            .take(ROW_MAX)
    }
    if (cont.isNotEmpty()) rows.add(VRow("continue", "Continue watching", cont, cont.size, null))
    // My List : juste sous « Continue watching » ; films dans Films, séries dans Séries (chaque page n'a que ses titres). Cachée si vide.
    if (myList.isNotEmpty()) {
        val byKey = base.associateBy { vodKey(it) }
        val ml = myList.mapNotNull { byKey[it] }
        if (ml.isNotEmpty()) rows.add(VRow("mylist", "My List", ml, ml.size, null))
    }
    // Listes TMDB, avec seulement les films que le fournisseur a.
    val idx = VodIndex(films)
    fun pick(c: List<Vod>, want4k: Boolean): Vod? = if (want4k) c.firstOrNull { is4k(it) } else (c.firstOrNull { !is4k(it) } ?: c.firstOrNull())
    for ((lk, label) in listOf("trending" to "Trending this week", "popular" to "Popular", "top" to "Top rated")) {
        val l = lists[lk] ?: continue
        val r = l.mapNotNull { pick(idx.find(it), false) }.distinctBy { vnorm(it.title) }.take(ROW_MAX)
        if (r.size >= 4) rows.add(VRow(lk, label, r, r.size, null))
    }
    // 4K : d'abord les films des listes TMDB qui existent en 4K, puis les derniers 4K ajoutés.
    val all = VodLists.paths(kind).flatMap { lists[it.first].orEmpty() }
    val k4 = ArrayList<Vod>()
    for (t in all) { if (k4.size >= ROW_MAX) break; pick(idx.find(t), true)?.let { v -> if (k4.none { vnorm(it.title) == vnorm(v.title) }) k4.add(v) } }
    if (k4.size < ROW_MAX) for (v in films.filter { is4k(it) }.sortedByDescending { it.added }) {
        if (k4.size >= ROW_MAX) break
        if (k4.none { vnorm(it.title) == vnorm(v.title) }) k4.add(v)
    }
    if (k4.size >= 4) rows.add(VRow("4k", "4K", k4, k4.size, null))
    // Derniers ajouts chez le fournisseur
    if (films.any { it.added > 0L }) {
        val seen = HashSet<String>()
        val r = films.sortedByDescending { it.added }.asSequence().filter { seen.add(vnorm(it.title)) }.take(ROW_MAX).toList()
        if (r.isNotEmpty()) rows.add(VRow("new", "Recently added", r, r.size, null))
    }
    // Catégories épinglées par l'utilisateur : en rangées sous les rangées fixes.
    for (c in okCats) {
        if (c.key !in pins) continue
        val l = byCat[c.key] ?: continue
        if (l.isEmpty()) continue
        rows.add(VRow("cat_" + c.key, names[c.key] ?: catLabel(c.name), l.take(ROW_MAX), l.size, c))
    }
    // Toutes les catégories (pour la vue Catégories), de A à Z.
    val cats = okCats.filter { byCat[it.key]?.isNotEmpty() == true }.sortedBy { (names[it.key] ?: catLabel(it.name)).lowercase() }
    return VRows(rows, byCat, cats)
}

// "FR - Inception (2010) [4K]" → ("Inception", "2010")
private val RX_PREFIX = Regex("^\\s*(?:[\\[(|]?\\s*[A-Za-z]{2,4}\\s*[\\])|]\\s*[-:|]?\\s*|[A-Z]{2,4}\\s*[-:|]\\s+)")
private val RX_YEAR = Regex("[(\\[]?\\s*((?:19|20)\\d{2})\\s*[)\\]]?\\s*$")
private val RX_TAGS = Regex("\\s*[\\[(]?\\b(4K|UHD|FHD|HD|SD|HDR|MULTI|VOSTFR|VOST|VF|VO|SUB|DUAL|1080P|720P|2160P)\\b[\\])]?\\s*$", RegexOption.IGNORE_CASE)

// Étiquettes de qualité au début du nom : "4K HDR10+ The Amateur" → "The Amateur".
private val RX_LEAD_TAGS = Regex("^\\s*[\\[(]?\\s*(4K|8K|UHD|FHD|HD|SD|HDR10\\+?|HDR|DV|DOVI|Dolby Vision|MULTI|VOSTFR|VOST|VFF|VFQ|VFI|VF|VO|1080P|720P|2160P|HEVC|H265|X265)\\s*[\\])]?(?=\\s|[-:|]|$)\\s*[-:|]?\\s*", RegexOption.IGNORE_CASE)

fun stripLeadTags(raw: String): String {
    var t = raw.trim()
    // Rapide : la plupart des titres ne commencent par aucune étiquette, on évite alors l'expression régulière.
    for (k in 0 until 4) {
        val c = t.firstOrNull()?.uppercaseChar() ?: break
        if ("4812UFHSDMVX[(".indexOf(c) < 0) break
        val n = RX_LEAD_TAGS.replace(t, "").trim()
        if (n.isBlank() || n == t) break
        t = n
    }
    return t
}

fun cleanTitle(raw: String): Pair<String, String> {
    var t = raw.trim()
    t = RX_PREFIX.replace(t, "")
    t = stripLeadTags(t)
    repeat(3) { t = RX_TAGS.replace(t, "").trim() }
    var y = ""
    RX_YEAR.find(t)?.let { m -> y = m.groupValues[1]; t = t.substring(0, m.range.first).trim().trimEnd('-', ':', '|').trim() }
    repeat(2) { t = RX_TAGS.replace(t, "").trim() }
    return Pair(t.ifBlank { raw.trim() }, y)
}

private fun durLabel(ms: Long): String {
    val m = ms / 60000L
    return if (m <= 0) "" else if (m < 60) "$m min" else "${m / 60} h ${"%02d".format(m % 60)}"
}

private fun vClock(ms: Long): String {
    val s = ms / 1000
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

@Composable
fun VodScreen(kind: String, srcs: List<Source>, cfg: Cfg, onPlay: (Rec) -> Unit, onBack: () -> Unit) {
    // Films et Séries : deux entrées du menu ; chacune a sa propre page (catalogue, rangées, catégories).
    // Passage de l'une à l'autre : on repart de leur page principale.
    if (VodState.kind != kind) { VodState.kind = kind; VodState.mode = "home"; VodState.rowKey = ""; VodState.vodId = 0; VodState.cat = ""; VodState.detailKey = "" }
    key(kind) {
        VodPage(kind, { }, srcs, cfg, onPlay, onBack)
    }
}

@Composable
private fun VodPage(kind: String, onKind: (String) -> Unit, srcs: List<Source>, cfg: Cfg, onPlay: (Rec) -> Unit, onBack: () -> Unit) {
    val rDens = androidx.compose.ui.platform.LocalDensity.current
    val ser = kind == "series"
    val what = if (ser) "series" else "movies"
    val ctx = LocalContext.current
    remember { VodPrefs.load(ctx); 0 }
    val scope = rememberCoroutineScope()
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30000); nowMs = System.currentTimeMillis() } }
    val srcIds = remember(srcs) { srcs.map { it.id }.toSet() }

    // 1. Le catalogue : celui de l'appareil tout de suite, puis renouvelé s'il a plus d'un jour.
    var catalogRaw by remember { mutableStateOf(VodCatalog.mem[kind]) }
    var loadErr by remember { mutableStateOf(false) }
    LaunchedEffect(srcIds, VodCatalog.reloadTick) {
        if (catalogRaw == null) catalogRaw = withContext(Dispatchers.IO) { VodCatalog.disk(ctx, kind) }
        val c = VodCatalog.mem[kind] ?: catalogRaw
        if (c == null || System.currentTimeMillis() - c.ts > VodCatalog.DAY || c.cats.none { it.src in srcIds }) {
            val f = VodCatalog.fetch(ctx, srcs, kind)
            if (f != null) catalogRaw = f else if (catalogRaw == null) loadErr = true
        }
    }
    // Catégories verrouillées (contrôle parental) : leurs titres sont retirés ici, donc de toute la page
    // (rangées, recherche, titres proches, « Continue watching », My List).
    val shutV = if (Lock.need) VodPrefs.lockCats else emptySet()
    val rawCat = catalogRaw
    val catalog = remember(rawCat, shutV) { if (rawCat == null || shutV.isEmpty()) rawCat else Catalog(rawCat.ts, rawCat.cats, rawCat.films.filter { it.cat !in shutV }) }
    // 2. Les listes TMDB.
    var lists by remember { mutableStateOf<Map<String, List<TItem>>?>(VodLists.mem[kind]?.second) }
    LaunchedEffect(Unit) { lists = try { VodLists.get(ctx, kind) } catch (e: Exception) { emptyMap() } }

    // Pays : seulement ceux qui ont des films. Gardés sur l'appareil : la pastille du pays s'affiche tout de suite,
    // sans attendre que le catalogue (des milliers de titres) soit relu.
    val coPrefs = remember { ctx.getSharedPreferences("vod_ui", 0) }
    val savedCo = remember(kind) { coPrefs.getString("co_$kind", "").orEmpty().split(",").filter { it.isNotBlank() } }
    val countries = remember(catalog, cfg.catCountry, cfg.coOrder, VodPrefs.cc) {
        if (catalog == null) coSorted(savedCo, cfg.coOrder)
        else {
            val has = catalog?.cats.orEmpty().filter { it.src in srcIds }.map { vodCountry(it, cfg, VodPrefs.cc) }.toHashSet()
            countryOrder(has, cfg)
        }
    }
    LaunchedEffect(countries, catalog != null) {
        if (catalog != null && countries != savedCo) coPrefs.edit().putString("co_$kind", countries.joinToString(",")).apply()
    }
    var country by remember { mutableStateOf(VodState.country ?: "") }
    LaunchedEffect(countries) {
        if (countries.isEmpty()) return@LaunchedEffect
        if (VodState.country == null) { country = if (cfg.country in countries) cfg.country else ""; VodState.country = country }
        else if (country.isNotEmpty() && country !in countries) country = ""
    }
    val cycleCountry = {
        val l = listOf("") + countries
        country = l[(l.indexOf(country).coerceAtLeast(0) + 1) % l.size]
        VodState.country = country
    }

    // 3. Rangées et catégories (calculées hors de l'écran : des milliers de films).
    val hidCats = VodPrefs.hidCats
    val hidVods = VodPrefs.hidVods
    val names = VodPrefs.names
    val pins = VodPrefs.pins
    val sortMode = VodPrefs.sort
    var built by remember { mutableStateOf<VRows?>(null) }
    var fullBuilt by remember { mutableStateOf(false) }   // faux tant que seule la page gardée est affichée
    var watchTick by remember { mutableStateOf(0) }
    val ccMap = VodPrefs.cc
    val knownTick = VodKnown.tick
    val titleTick = VodTitles.tick
    val myList = VodPrefs.myList
    LaunchedEffect(catalog, lists, country, hidCats, hidVods, names, pins, ccMap, watchTick, knownTick, myList, titleTick) {
        val k = catalog ?: return@LaunchedEffect
        val l = lists ?: run { delay(4000); lists ?: emptyMap() }
        val b = withContext(Dispatchers.Default) { buildVodRows(ctx, k, srcIds, country, cfg, hidCats, hidVods, names, l, pins, ccMap, kind, VodKnown.unknown(ctx), myList) }
        built = b; fullBuilt = true
        val cc0 = country
        Thread { VodSnap.save(ctx, kind, cc0, b.rows) }.start()
    }
    // En attendant : la page principale gardée de la dernière fois, tout de suite.
    LaunchedEffect(Unit) {
        if (built != null) return@LaunchedEffect
        val snap = withContext(Dispatchers.IO) { VodSnap.load(ctx, kind, VodState.country ?: cfg.country) ?: VodSnap.load(ctx, kind, "") }
        val sn = if (snap == null || !Lock.need) snap else snap.mapNotNull { r ->
            val l = r.films.filter { it.cat !in VodPrefs.lockCats }
            if (l.isEmpty()) null else VRow(r.key, r.title, l, r.total, r.cat)
        }
        if (built == null && sn != null && sn.isNotEmpty()) built = VRows(sn, emptyMap(), emptyList())
    }
    val rows = built?.rows.orEmpty()
    val allCats = built?.cats.orEmpty()
    // Catégories verrouillées de ce pays : à la suite, avec un cadenas. Une catégorie qu'on vient d'ouvrir y reste
    // le temps que la page soit refaite (la sélection ne la perd pas).
    val lockedCats = remember(rawCat, allCats, fullBuilt, VodPrefs.lockCats, Lock.on, country, ccMap, names, hidCats) {
        if (!Lock.on || !fullBuilt || rawCat == null || VodPrefs.lockCats.isEmpty()) emptyList()
        else {
            val here = allCats.mapTo(HashSet()) { it.key }
            val has = rawCat.films.mapTo(HashSet()) { it.cat }
            rawCat.cats.filter { it.key in VodPrefs.lockCats && it.key !in here && it.key in has && it.src in srcIds && it.key !in hidCats && (country.isEmpty() || vodCountry(it, cfg, ccMap) == country) }
                .sortedBy { (names[it.key] ?: catLabel(it.name)).lowercase() }
        }
    }
    val listCats = allCats + lockedCats
    var wantCat by remember { mutableStateOf("") }     // catégorie qu'on vient d'ouvrir avec le code

    // Vue : page principale ("home") ou Catégories ("cats").
    var mode by remember { mutableStateOf(VodState.mode) }
    var browseKey by remember { mutableStateOf(VodState.cat) }
    if (allCats.isNotEmpty() && allCats.none { it.key == browseKey }) browseKey = allCats.first().key
    val browseCat = allCats.firstOrNull { it.key == browseKey }
    // La grille suit la catégorie choisie, avec un petit délai (on peut descendre vite dans la liste).
    var gridKey by remember { mutableStateOf(browseKey) }
    // Autre catégorie : sa grille s'affiche directement à la 1re ligne (même image, pas de saut ensuite).
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    // Colonne A–Z : sa position et une sélection par lettre (on y arrive sur la lettre du titre choisi).
    val azState = rememberLazyListState()
    val azReqs = remember { HashMap<Char, FocusRequester>() }
    fun azReq(c: Char) = azReqs.getOrPut(c) { FocusRequester() }
    val azJob = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }   // saut de la grille, après une courte pause sur la lettre
    LaunchedEffect(browseKey) {
        if (gridKey.isNotEmpty() && gridKey != browseKey) delay(260)
        val changed = gridKey != browseKey
        gridKey = browseKey
        if (changed) { try { gridState.scrollToItem(0) } catch (e: Exception) { }; try { azState.scrollToItem(0) } catch (e: Exception) { } }
    }
    val gridFilms = remember(built, gridKey, sortMode) { sortFilms(dedupe(built?.byCat?.get(gridKey).orEmpty()), sortMode) }
    val gridNow = rememberUpdatedState(gridFilms)
    // Recherche : dans le pays choisi (ou partout avec « tous les pays »), sans les titres cachés.
    var query by remember { mutableStateOf(VodState.query) }
    var typing by remember { mutableStateOf(false) }      // le champ de recherche a la sélection (clavier ouvert)
    LaunchedEffect(query) { VodState.query = query }
    var results by remember { mutableStateOf<List<Vod>>(emptyList()) }
    // Mots des titres préparés une fois (accents enlevés, articles "the / la / le / el…" ignorés).
    val index = remember(built) { arrayOfNulls<List<Pair<Vod, List<String>>>>(1) }
    val altIndex = remember(built) { arrayOfNulls<VodIndex>(1) }
    LaunchedEffect(query, built) {
        val qw = sWords(query)
        AltTitles.busy = false
        if (qw.isEmpty() || query.trim().length < 2) { results = emptyList(); return@LaunchedEffect }
        delay(250)
        var all = emptyList<Vod>()      // tous les trouvés, versions comprises
        val mine = withContext(Dispatchers.Default) {
            val ix = index[0] ?: built?.byCat?.values?.flatten().orEmpty().distinctBy { vodKey(it) }.map { it to (sWords(it.title) + sWords(cleanTitle(it.name).first)).distinct() }.also { index[0] = it }
            ix.mapNotNull { (v, tw) -> sScore(qw, tw).let { if (it < 0) null else Triple(v, it, tw.size) } }
                .sortedWith(compareByDescending<Triple<Vod, Int, Int>> { it.second }.thenBy { it.third }.thenBy { it.first.title })
                .map { it.first }.also { all = it }.let { dedupe(it) }.take(200)
        }
        // Titre connu sous un autre nom : ajouté à la fin, après une courte pause (les affiches déjà là ne bougent pas).
        AltTitles.busy = query.trim().length >= 3
        results = mine
        try {
            delay(350)
            val other = AltTitles.find(ctx, query, kind == "series")
            if (other.isEmpty()) return@LaunchedEffect
            val more = withContext(Dispatchers.Default) {
                val ix = altIndex[0] ?: VodIndex(built?.byCat?.values?.flatten().orEmpty().distinctBy { vodKey(it) }).also { altIndex[0] = it }
                val keys = all.mapTo(HashSet()) { vodKey(it) }
                val ids = all.mapNotNullTo(HashSet()) { v -> v.tmdb.takeIf { it.isNotBlank() && it != "0" } }
                dedupe(other.flatMap { ix.find(it) }.distinctBy { vodKey(it) }.filter { vodKey(it) !in keys && it.tmdb !in ids })
            }
            if (more.isNotEmpty()) results = (mine + more).take(200)
        } finally { AltTitles.busy = false }
    }
    // Titres de référence de tout le catalogue, une fois, en arrière-plan (4 demandes à la fois) ; la page se retrie
    // toutes les 150 réponses. Ensuite, seuls les nouveaux titres sont demandés.
    LaunchedEffect(catalog) {
        val k = catalog ?: return@LaunchedEffect
        delay(5000)
        val todo = withContext(Dispatchers.Default) { k.films.distinctBy { vodKey(it) }.filter { !VodTitles.known(ctx, vodKey(it)) } }
        if (todo.isEmpty()) return@LaunchedEffect
        var done = 0
        for (chunk in todo.chunked(4)) {
            val r = withContext(Dispatchers.IO) { chunk.map { v -> async { VodTitles.fetch(ctx, v) } }.awaitAll() }
            if (r.none { it }) { delay(30000); continue }   // réseau / clé indisponible : pause, puis on continue
            done += chunk.size
            if (done % 150 < 4) { withContext(Dispatchers.IO) { VodTitles.save(ctx) }; VodTitles.tick++ }
            delay(40)
        }
        withContext(Dispatchers.IO) { VodTitles.save(ctx) }
        VodTitles.tick++
    }
    // Vérification en arrière-plan : les films des rangées (et de la catégorie ouverte) encore jamais vérifiés.
    // Les inconnus de TMDB disparaissent dès qu'ils sont trouvés ; chaque film n'est vérifié qu'une fois.
    LaunchedEffect(built?.rows, gridFilms) {
        val todo = (built?.rows.orEmpty().filter { it.key != "continue" }.flatMap { it.films } + gridFilms.take(150))
            .distinctBy { vodKey(it) }.filter { !VodKnown.checked(ctx, vodKey(it)) }
        if (todo.isEmpty()) return@LaunchedEffect
        delay(1500)
        // Les rangées ne sont refaites que toutes les 15 vérifications (pas à chaque titre).
        var found = 0
        for ((n, v) in todo.withIndex()) {
            if (!VodKnown.check(ctx, v)) found++
            if (found > 0 && (n + 1) % 15 == 0) { found = 0; VodKnown.tick++ }
            delay(60)
        }
        if (found > 0) VodKnown.tick++
        withContext(Dispatchers.IO) { VodKnown.save(ctx); VodTitles.save(ctx) }
    }

    // Sélection
    var foc by remember { mutableStateOf<Vod?>(null) }
    var focList by remember { mutableStateOf<List<Vod>>(emptyList()) }
    var focRowKey by remember { mutableStateOf(VodState.rowKey) }
    // Bannière (grande image + titre + résumé) : suit la sélection tout de suite sur un appui simple ;
    // quand on maintient Gauche / Droite (la sélection change de nouveau en moins de 0,25 s), elle reste figée
    // et ne change qu'environ 0,35 s après le dernier pas (comme Netflix / Apple TV) : la rangée défile sans à-coups.
    var heroFoc by remember { mutableStateOf<Vod?>(null) }
    val focAt = remember { longArrayOf(0L) }
    LaunchedEffect(foc) {
        val now = System.currentTimeMillis()
        val fast = now - focAt[0] < 250L
        focAt[0] = now
        if (fast && heroFoc != null) delay(350)
        heroFoc = foc
    }
    val reqs = remember { HashMap<String, FocusRequester>() }
    fun reqFor(k: String) = reqs.getOrPut(k) { FocusRequester() }

    // Fiche du film choisi : tout de suite si elle est connue, sinon après un court arrêt ; les voisins sont préparés.
    var info by remember { mutableStateOf<VodInfo?>(null) }
    var infoFor by remember { mutableStateOf("") }
    val srcOf = { id: String -> srcs.firstOrNull { it.id == id } }
    // Âge conseillé du film affiché dans la bannière (TMDB, mémorisé) : demandé après un court arrêt sur l'affiche.
    var heroCert by remember { mutableStateOf("") }
    var heroCertFor by remember { mutableStateOf("") }
    LaunchedEffect(infoFor, info?.tmdbId) {
        val k = infoFor
        val t = info?.tmdbId.orEmpty()
        if (t.isBlank() || k.isBlank()) return@LaunchedEffect
        delay(250)
        val c = try { Cert.find(ctx, t, kind == "series", regionOf(langOfCountry(country.ifEmpty { cfg.country }))) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; "" }
        heroCert = c; heroCertFor = k
    }
    LaunchedEffect(heroFoc?.src, heroFoc?.id, Lang.code) {
        val v = heroFoc ?: return@LaunchedEffect
        val k = vodKey(v)
        val known = VodData.cached(ctx, k)
        if (known != null) {
            info = known; infoFor = k
            // Résumé dans une autre langue que l'app : remplacé après un court arrêt.
            if (VodData.other(k)) { delay(350); srcOf(v.src)?.let { info = VodData.info(ctx, it, v) } }
        }
        else {
            if (infoFor != k) info = null
            delay(350)
            val s = srcOf(v.src) ?: return@LaunchedEffect
            info = VodData.info(ctx, s, v); infoFor = k
        }
        val idx = focList.indexOfFirst { it.src == v.src && it.id == v.id }
        for (n in listOf(idx + 1, idx + 2, idx + 3, idx - 1)) {
            val nv = focList.getOrNull(n) ?: continue
            if (VodData.cached(ctx, vodKey(nv)) != null && !VodData.other(vodKey(nv))) continue
            val ns = srcOf(nv.src) ?: continue
            try { VodData.info(ctx, ns, nv) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
        }
    }
    var backdrop by remember { mutableStateOf("") }
    LaunchedEffect(info, heroFoc, VodPrefs.backOv) {
        val ov = heroFoc?.let { VodPrefs.backOv[vodKey(it)] }
        if (!ov.isNullOrBlank()) backdrop = ov else info?.backdrop?.let { if (it.isNotBlank()) backdrop = it }
    }

    // Menus
    var vodMenu by remember { mutableStateOf<Vod?>(null) }
    var menuRowCat by remember { mutableStateOf<VodCat?>(null) }
    var catMenu by remember { mutableStateOf<VodCat?>(null) }
    var renCat by remember { mutableStateOf<VodCat?>(null) }
    var renText by remember { mutableStateOf("") }
    var hiddenList by remember { mutableStateOf("") }
    var afterMenu by remember { mutableStateOf(false) }
    val lastFocus = remember { arrayOf("") }
    // Sortie du menu de gauche : retour sur l'affiche (ou la catégorie) quittée.
    // Page refaite au retour de Réglages / Recherche : l'affiche n'a pas encore de sélection ; on la remet en place (placeNow).
    var placeNow by remember { mutableStateOf(0) }
    val forcePlace = remember { booleanArrayOf(false) }
    DisposableEffect(Unit) {
        val f = {
            val r = reqs[lastFocus[0]]
            val ok = r != null && try { r.requestFocus(); true } catch (e: Exception) { false }
            ok || run { forcePlace[0] = true; placeNow++; true }
        }
        RailNav.returnFocus = f
        onDispose { if (RailNav.returnFocus === f) RailNav.returnFocus = null }
    }
    // En quittant la page (autre écran du menu) : l'affiche choisie est gardée pour le retour.
    val keepNow = rememberUpdatedState(Pair(foc, focRowKey))
    DisposableEffect(Unit) {
        onDispose {
            val (fv, rk) = keepNow.value
            if (fv != null) { VodState.vodId = fv.id; VodState.src = fv.src; VodState.rowKey = rk }
        }
    }

    fun play(v: Vod, fromStart: Boolean) {
        val s = srcOf(v.src) ?: return
        val id = vodRecId(v)
        if (fromStart) Watch.clear(ctx, id)
        Lock.film = Lock.on && v.cat in VodPrefs.lockCats
        VodState.vodId = v.id; VodState.src = v.src; VodState.rowKey = focRowKey; VodState.mode = mode; VodState.cat = browseKey
        val i = (if (infoFor == vodKey(v)) info else null) ?: VodData.cached(ctx, vodKey(v))
        val url = "${s.host}/movie/${s.user}/${s.pass}/${v.id}.${v.ext}"
        // Ligne courte sous le logo dans le lecteur (comme Netflix) : année · un seul genre.
        val sub = listOfNotNull(i?.year?.ifBlank { null } ?: v.year.ifBlank { null }, firstGenre(i?.genre)).joinToString(" · ")
        // Pour la recherche de sous-titres (OpenSubtitles) dans le lecteur.
        SubHint.put(id, OsQuery(i?.tmdbId?.ifBlank { null } ?: v.tmdb.takeIf { it != "0" }.orEmpty(), false, 0, 0, v.title, i?.year?.ifBlank { null } ?: v.year))
        // Âge conseillé au lancement (comme Netflix) : même pays que le badge de la page du titre.
        RatingHint.put(id, RatingQ(i?.tmdbId?.ifBlank { null } ?: v.tmdb.takeIf { it != "0" }.orEmpty(), false,
            regionOf(langOfCountry(country.ifEmpty { cfg.country })), twoGenres(i?.genre)))
        onPlay(Rec(id, 0, sub.ifBlank { "Movie" }, url, v.title, 0L, i?.durMs ?: 0L, "vod", "done", path = url, thumb = i?.backdrop ?: v.icon, logo = "", note = i?.logo ?: ""))
    }
    // Série : ouvre le panneau saisons / épisodes. Film : lecture (reprise si commencé).
    // OK sur une affiche : la page de détail (pile : "Titres similaires" ouvre une autre page, Retour revient).
    var detailStack by remember { mutableStateOf(listOf<Vod>()) }
    // Ouvrir un titre : la version choisie la dernière fois pour ce film, si elle existe encore.
    fun openItem(v0: Vod) {
        val pk = VerPref.get(ctx, v0)
        val v = if (pk != null && pk != vodKey(v0)) catalog?.films?.firstOrNull { vodKey(it) == pk } ?: v0 else v0
        // Déjà dans la chaîne de pages (A → B → A) : on revient à cette page au lieu d'en empiler une copie.
        val at = detailStack.indexOfFirst { vodKey(it) == vodKey(v) }
        detailStack = if (at >= 0) detailStack.take(at + 1) else detailStack + v
        VodState.detailKey = vodKey(v)
    }
    // La chaîne de pages est gardée : au retour du lecteur, Retour remonte toutes les pages d'avant (pas seulement la dernière).
    LaunchedEffect(detailStack) { VodState.detailKeys = detailStack.map { vodKey(it) } }
    var searchOpen by remember { mutableStateOf(VodState.search) }
    val idxHolder = remember(catalog) { arrayOfNulls<VodIndex>(1) }
    // « From the start » (depuis le direct) : la page du film s'ouvre à coup sûr. En attendant le catalogue,
    // un écran de chargement couvre l'accueil des films (jamais « Continue watching » par erreur).
    var liveWait by remember { mutableStateOf(LiveVod.fromLive && LiveVod.pending != null) }
    fun liveGiveUp(msg: String) {
        liveWait = false
        VodState.detailKey = ""; LiveVod.pending = null; LiveVod.fromLive = false
        android.widget.Toast.makeText(ctx, tr(msg), android.widget.Toast.LENGTH_SHORT).show()
        onBack()
    }
    LaunchedEffect(catalog, LiveVod.openTick) {
        val c = catalog
        val lh = LiveVod.pending
        if (lh != null && LiveVod.fromLive) {
            liveWait = true
            if (c == null) return@LaunchedEffect          // le catalogue arrive : l'effet repart tout seul
            val f = c.films.firstOrNull { vodKey(it) == lh.key } ?: LiveVod.refind(c.films, lh)
            if (f != null) {
                // Ouvert de force, même si la page des films faisait autre chose.
                detailStack = listOf(f); VodState.detailKey = vodKey(f)
                LiveVod.pending = null; liveWait = false
            } else liveGiveUp("Not in your VOD any more")
            return@LaunchedEffect
        }
        // Retour du lecteur : la page de détail se rouvre.
        val k = VodState.detailKey
        if (k.isNotEmpty() && detailStack.isEmpty() && c != null) {
            val byKey = c.films.associateBy { vodKey(it) }
            val chain = VodState.detailKeys.mapNotNull { byKey[it] }
            if (chain.isNotEmpty() && vodKey(chain.last()) == k) detailStack = chain
            else byKey[k]?.let { detailStack = listOf(it) }
        }
    }
    // Sécurité : catalogue introuvable après 20 s → retour à la chaîne avec un message.
    LaunchedEffect(liveWait) { if (liveWait) { delay(20000); if (liveWait && detailStack.isEmpty()) liveGiveUp("Your VOD isn't ready yet") } }
    fun playEp(v: Vod, e: Ep, fromStart: Boolean) {
        val s = srcOf(v.src) ?: return
        val id = epRecId(v.src, e)
        if (fromStart) Watch.clear(ctx, id)
        Lock.film = Lock.on && v.cat in VodPrefs.lockCats
        VodState.vodId = v.id; VodState.src = v.src; VodState.rowKey = focRowKey; VodState.mode = mode; VodState.cat = browseKey
        val i = VodData.cached(ctx, vodKey(v))
        val url = "${s.host}/series/${s.user}/${s.pass}/${e.id}.${e.ext}"
        // Lecteur : « S2 · E1 · titre de l'épisode » (TMDB d'abord, sinon celui du fournisseur nettoyé).
        val epName = EpNames.get(vodKey(v), e.season, e.num) ?: epTitle(v.title, e)
        val sub = "S${e.season} · E${e.num}" + (if (epName.isNotBlank()) " · $epName" else "")
        // À suivre : l'épisode d'après (même saison, sinon le premier de la saison suivante).
        val sd = synchronized(VodData.serCache) { VodData.serCache[vodKey(v)] }
        val n = sd?.let { d ->
            val cur = d.eps[e.season].orEmpty().sortedBy { it.num }
            val k = cur.indexOfFirst { it.id == e.id }
            cur.getOrNull(k + 1).takeIf { k >= 0 }
                ?: d.seasons.sorted().firstOrNull { it > e.season }?.let { ns -> d.eps[ns].orEmpty().minByOrNull { it.num } }
        }
        // Dernier épisode de la série (aucun après) : noté, pour que la série quitte « Continue watching » une fois vu.
        SerLast.set(ctx, vodKey(v), e, last = sd != null && n == null)
        UpNext.set(id, n?.let { ne ->
            UpNextInfo("S${ne.season} · E${ne.num}", EpNames.get(vodKey(v), ne.season, ne.num) ?: epTitle(v.title, ne), EpNames.still(vodKey(v), ne.season, ne.num) ?: sharpImg(ne.img).ifBlank { i?.backdrop ?: v.icon }) {
                EpBack.forKey = vodKey(v); EpBack.epId = ne.id
                playEp(v, ne, false)
            }
        })
        // Pour la recherche de sous-titres (OpenSubtitles) dans le lecteur : la série + saison / épisode.
        SubHint.put(id, OsQuery(i?.tmdbId?.ifBlank { null } ?: v.tmdb.takeIf { it != "0" }.orEmpty(), true, e.season, e.num, v.title, i?.year?.ifBlank { null } ?: v.year))
        RatingHint.put(id, RatingQ(i?.tmdbId?.ifBlank { null } ?: v.tmdb.takeIf { it != "0" }.orEmpty(), true,
            regionOf(langOfCountry(country.ifEmpty { cfg.country })), twoGenres(i?.genre)))
        onPlay(Rec(id, 0, sub, url, v.title, 0L, e.durMs, "vod", "done", path = url, thumb = e.img.ifBlank { i?.backdrop ?: v.icon }, logo = "", note = i?.logo ?: ""))
    }
    fun canResume(v: Vod): Pair<Boolean, Long> {
        val w = Watch.get(ctx, vodRecId(v))
        return Pair(w != null && w.first > 5000L && w.second > 0L && w.first < w.second * 0.95, w?.first ?: 0L)
    }

    val colState = rememberLazyListState()
    val rowStates = remember { HashMap<String, androidx.compose.foundation.lazy.LazyListState>() }
    val rowBumps = remember { HashMap<String, EdgeBump>() }
    val bumpPx = with(androidx.compose.ui.platform.LocalDensity.current) { 14.dp.toPx() }
    var moving by remember { mutableStateOf(false) }
    // Change de rangée : la rangée cible repart du début, monte en haut de la zone (la suivante dépasse en bas), puis reçoit la sélection.
    // Chaque rangée garde l'affiche où on l'a laissée (comme Netflix / Google TV) ; -1 = la tuile « See all ».
    val rowIdx = remember { HashMap<String, Int>() }
    val colGlide = remember { BarGlide() }        // le même glissement que le football
    val rowWay = remember { intArrayOf(0, 0) }    // 1 = dernier déplacement vers le bas ; rangée visée
    // Comme le football et l'accueil : la rangée quittée vers le bas disparaît dès qu'elle bouge (on ne voit plus passer le bas de ses
    // affiches), et celle qui arrive par le haut apparaît en fondu.
    fun Modifier.vodFade(ix: Int): Modifier = this.graphicsLayer {
        val v = colState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == ix }
        alpha = if (v == null || v.size == 0 || v.offset >= 0) 1f
            else if (rowWay[0] == 1) { if (ix >= rowWay[1]) 1f else if (!colGlide.holding) 0f else (1f + v.offset / (v.size * 0.22f)).coerceIn(0f, 1f) }
            else (1f + v.offset / (v.size * (if (colGlide.holding) 0.9f else 0.35f))).coerceIn(0f, 1f)
    }
    val rowBars = remember { HashMap<String, BarGlide>() }      // glissement gauche / droite de chaque rangée
    fun rowBar(k: String) = rowBars.getOrPut(k) { BarGlide(100f) }
    val focJob = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    // Met la sélection sur l'affiche gardée par la rangée.
    suspend fun focusRow(t: Int): Boolean {
        val r = rows.getOrNull(t) ?: return true
        focRowKey = r.key
        val ix = rowIdx[r.key] ?: 0
        val k = if (ix < 0) "${r.key}#all" else "${r.key}#${ix.coerceAtMost(r.films.lastIndex.coerceAtLeast(0))}"
        // La rangée garde son défilement ; on ne la déplace que si l'affiche gardée n'est plus visible.
        val rs = rowStates[r.key]
        val li = if (ix < 0) r.films.size else ix
        if (rs != null && rs.layoutInfo.visibleItemsInfo.none { it.index == li }) { try { rs.scrollToItem(li) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } }
        return try { reqFor(k).requestFocus(); true } catch (e: Exception) { try { reqFor("${r.key}#0").requestFocus(); true } catch (e2: Exception) { false } }
    }
    // La sélection passe sur la nouvelle rangée dès qu'elle est à l'écran, pendant le glissement (comme l'accueil et le football).
    fun goRow(t: Int) {
        if (rows.getOrNull(t) == null) return
        if (moving && !colGlide.holding) return
        rowWay[0] = if (t > (if (moving) rowWay[1] else colState.firstVisibleItemIndex)) 1 else 0
        rowWay[1] = t
        // Touche maintenue : la page est déjà en route, elle continue jusqu'à la nouvelle rangée.
        if (moving) { colGlide.follow(scope, colState, t); return }
        moving = true
        scope.launch {
            try {
                val one = if (colGlide.follow(this, colState, t)) null else launch { colGlide.run(this, colState, t) }
                var done = -1
                while (colGlide.chasing || one?.isActive == true) {
                    val g = rowWay[1]
                    if (g != done && colState.layoutInfo.visibleItemsInfo.any { it.index == g } && focusRow(g)) done = g
                    androidx.compose.runtime.withFrameNanos { }
                }
                for (n in 0 until 6) { if (done == rowWay[1] || focusRow(rowWay[1])) break; delay(16) }
            } finally { moving = false }
        }
    }
    val catListState = rememberLazyListState()
    // Arrivée (ou retour du lecteur) : la sélection va sur le film relancé, sinon sur la 1re affiche.
    var placed by remember { mutableStateOf(false) }
    // Page ouverte depuis la barre du haut : la sélection reste sur la pilule (Bas pour descendre).
    var pillNav by remember { mutableStateOf(false) }
    var onPill by remember { mutableStateOf(false) }       // la sélection est dans la barre du haut
    val catsPill = remember { FocusRequester() }
    val pillJob = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    val homePill = remember { FocusRequester() }
    val headBar = remember { PillBarState() }
    LaunchedEffect(built != null, mode, fullBuilt, placeNow) {
        val b = built ?: return@LaunchedEffect
        if (placed && !forcePlace[0]) return@LaunchedEffect
        // Catégories / recherche : on attend la liste complète (la page gardée n'a que les rangées de l'accueil).
        if (mode != "home" && !fullBuilt) return@LaunchedEffect
        placed = true
        // Retour de Recherche / Réglages / Multiview : le menu s'ouvre sur leur icône ; la page ne lui reprend pas la sélection.
        // En quittant le menu (Retour / Droite), la page se remet sur l'affiche gardée (forcePlace).
        if (!forcePlace[0] && (RailNav.hasFocus || (RailNav.back.isNotEmpty() && RailNav.back != "movies" && RailNav.back != "series"))) return@LaunchedEffect
        forcePlace[0] = false
        if (mode == "search") {
            delay(500)
            val ri = results.indexOfFirst { it.id == VodState.vodId && it.src == VodState.src }
            try { reqFor(if (ri >= 0) "res#$ri" else "search").requestFocus() } catch (e: Exception) { try { reqFor("search").requestFocus() } catch (e2: Exception) { } }
            return@LaunchedEffect
        }
        if (mode == "cats") {
            val ci = b.cats.indexOfFirst { it.key == browseKey }.coerceAtLeast(0)
            try { catListState.scrollToItem((ci - 3).coerceAtLeast(0)) } catch (e: Exception) { }
            // On attend que la grille contienne l'affiche gardée (sinon la sélection passait d'abord par la catégorie).
            var gi = -1
            for (w in 0 until 16) {
                gi = gridNow.value.indexOfFirst { it.id == VodState.vodId && it.src == VodState.src }
                if (gi >= 0 || VodState.vodId == 0) break
                delay(60)
            }
            delay(200)
            if (pillNav) { pillNav = false; return@LaunchedEffect }
            if (gi >= 0) { try { gridState.scrollToItem(gi) } catch (e: Exception) { }; delay(80); try { reqFor("grid#$gi").requestFocus() } catch (e: Exception) { } }
            else try { reqFor("cat#$browseKey").requestFocus() } catch (e: Exception) { listCats.firstOrNull()?.let { try { reqFor("cat#${it.key}").requestFocus() } catch (e2: Exception) { } } }
            return@LaunchedEffect
        }
        if (rows.isEmpty()) { pillNav = false; return@LaunchedEffect }
        val ri = rows.indexOfFirst { it.key == VodState.rowKey }.let { if (it < 0) 0 else it }
        val ii = rows[ri].films.indexOfFirst { it.id == VodState.vodId && it.src == VodState.src }.coerceAtLeast(0)
        focRowKey = rows[ri].key
        try { colState.scrollToItem(ri) } catch (e: Exception) { }
        if (pillNav) { pillNav = false; return@LaunchedEffect }
        delay(180)
        try { reqFor("${rows[ri].key}#$ii").requestFocus() } catch (e: Exception) { }
    }
    fun openCats() { VodState.vodId = 0; mode = "cats"; VodState.mode = "cats"; placed = false }
    // Recherche : sa propre page plein écran (clavier intégré), ouverte par la pilule « Search ».
    fun openSearch() { searchOpen = true; VodState.search = true }
    fun openHome() { VodState.vodId = 0; VodState.rowKey = ""; mode = "home"; VodState.mode = "home"; placed = false }
    // Fenêtre fermée : la sélection revient où elle était.
    var picker by remember { mutableStateOf<Pair<Vod, String>?>(null) }   // choix d'affiche / de grande image
    val anyMenu = picker != null || vodMenu != null || catMenu != null || renCat != null || hiddenList.isNotEmpty() || detailStack.isNotEmpty() || searchOpen
    // Titre caché : quand les rangées sont refaites, la sélection va sur le voisin (même place, ou celui d'avant en fin de rangée).
    var refocus by remember { mutableStateOf("") }
    val refocusFrom = remember { arrayOfNulls<VRows>(1) }   // les rangées d'avant le retrait : on attend qu'elles soient refaites
    // Réessaie quelques fois : la grille / la rangée met un moment à se refaire après le retrait du titre.
    LaunchedEffect(refocus, anyMenu) {
        val k = refocus
        if (k.isEmpty() || anyMenu) return@LaunchedEffect
        val base = k.substringBeforeLast('#'); val i = k.substringAfterLast('#').toIntOrNull() ?: 0
        // Sinon la sélection se posait sur le titre caché, encore affiché, puis disparaissait avec lui.
        for (w in 0 until 60) { if (built !== refocusFrom[0]) break; delay(50) }
        refocusFrom[0] = null
        delay(60)
        repeat(8) {
            val n = when (base) { "grid" -> gridFilms.size; else -> rows.firstOrNull { it.key == base }?.films?.size ?: -1 }
            if (n == 0) { refocus = ""; afterMenu = true; return@LaunchedEffect }
            val t = if (n > 0) i.coerceAtMost(n - 1) else i
            for (x in listOf(t, t - 1)) {
                if (x < 0) continue
                if (base == "grid") { try { gridState.scrollToItem(x - x % 4) } catch (e: Exception) { }; delay(60) }
                val r = reqs["$base#$x"] ?: continue
                try { r.requestFocus(); lastFocus[0] = "$base#$x"; refocus = ""; return@LaunchedEffect } catch (e: Exception) { }
            }
            delay(150)
        }
        refocus = ""; afterMenu = true
    }
    LaunchedEffect(anyMenu, rows, allCats) {
        if (anyMenu || !afterMenu) return@LaunchedEffect
        afterMenu = false
        delay(150)
        // Affiche quittée inconnue (page refaite au retour du lecteur) : on reprend la place gardée
        // (même rangée / catégorie / affiche), au lieu de la 1re affiche ou du nom de la catégorie.
        try { reqs[lastFocus[0]]?.requestFocus() ?: throw IllegalStateException() } catch (e: Exception) {
            forcePlace[0] = true; placeNow++
        }
    }
    // Retour dans Catégories : d'abord la pilule « Categories » (grille remise en haut) ; encore Retour = page principale.
    BackHandler {
        if (mode == "cats" && !onPill) {
            scope.launch { try { gridState.scrollToItem(0) } catch (e: Exception) { } }
            try { catsPill.requestFocus() } catch (e: Exception) { openHome() }
        } else if (mode == "cats" || mode == "search") openHome()
        // Page principale, sur une affiche : retour en haut (comme Netflix), rangées remises au début, sélection sur « Home ».
        else if (mode == "home" && !onPill) {
            scope.launch {
                try { colState.scrollToItem(0) } catch (e: Exception) { }
                for (st in rowStates.values) try { st.scrollToItem(0) } catch (e: Exception) { }
            }
            try { homePill.requestFocus() } catch (e: Exception) { RailNav.focusMenu?.invoke() ?: onBack() }
        }
        // Sur la barre du haut : Retour ouvre le menu (on change d'écran par le menu).
        else RailNav.focusMenu?.invoke() ?: onBack()
    }
    DisposableEffect(Unit) { onDispose { Thread { VodData.flush(ctx) }.start() } }

    // Catégorie ouverte avec le code : une fois la page refaite, elle est à sa place, choisie, et la sélection est dessus.
    LaunchedEffect(wantCat, allCats) {
        val w = wantCat
        val i = allCats.indexOfFirst { it.key == w }
        if (w.isEmpty() || i < 0) return@LaunchedEffect
        browseKey = w; VodState.cat = w; lastFocus[0] = "cat#$w"
        delay(40)
        try { catListState.scrollToItem((i - 3).coerceAtLeast(0)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
        for (k in 0 until 6) { try { reqFor("cat#$w").requestFocus(); break } catch (e: Exception) { }; delay(30) }
        wantCat = ""
    }
    // Reverrouillé (l'app a été quittée) : la page d'un titre verrouillé se referme.
    LaunchedEffect(shutV) {
        if (shutV.isNotEmpty() && detailStack.any { it.cat in shutV }) { detailStack = emptyList(); VodState.detailKey = ""; afterMenu = true }
    }
    val base = Th.bgBottom
    Box(Modifier.fillMaxSize().background(base)) {
        // Grande image du film en haut à droite seulement (style Netflix), fondue vers la gauche et vers le bas.
        Box(Modifier.align(Alignment.TopEnd).fillMaxWidth(0.68f).fillMaxHeight(0.64f)) {
            if (backdrop.isNotBlank()) {
                AsyncImage(
                    model = coil.request.ImageRequest.Builder(ctx).data(backdrop).crossfade(400).build(),
                    contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize()
                )
            }
            // Neon et Caravage : l'image sort doucement du noir, sans bord visible.
            if (Th.deep) {
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(*softStops(base, 0f, 0.62f, 0.8f))))
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(*softStops(base, 0.95f, 0.44f))))
            } else {
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to base, 0.18f to base.copy(alpha = 0.85f), 0.42f to base.copy(alpha = 0.35f), 0.62f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to base.copy(alpha = 0.25f), 0.12f to Color.Transparent, 0.62f to Color.Transparent, 0.86f to base.copy(alpha = 0.8f), 1f to base)))
            }
        }

        // Page de détail ou recherche ouverte : l'écran dessous n'est pas dessiné (la sélection ne peut pas s'y perdre).
        if (detailStack.isEmpty() && !searchOpen && picker == null) {
        Column(Modifier.fillMaxSize().padding(start = RAIL_W)) {
            // En-tête : titre, puis la barre : pays | Films | Catégories (+ tri en vue Catégories)
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                PillTitle(if (ser) "Series" else "Movies", nowMs)
                Spacer(Modifier.width(18.dp))
                // La barre est centrée dans l'espace à droite du titre (jamais par-dessus, même avec un long nom de pays).
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                PillBar {
                    // Bas depuis la barre : toujours la 1re affiche de la 1re rangée (ou la catégorie en cours).
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.onFocusChanged { onPill = it.hasFocus }.onPreviewKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown || ev.key != Key.DirectionDown) false
                        else if (mode == "home" && rows.isNotEmpty()) { goRow(0); true }
                        else if (mode == "cats" && allCats.isNotEmpty()) {
                            val ci = allCats.indexOfFirst { it.key == browseKey }.coerceAtLeast(0)
                            scope.launch {
                                try { catListState.scrollToItem((ci - 3).coerceAtLeast(0)) } catch (e: Exception) { }
                                delay(40); try { reqFor("cat#${allCats[ci].key}").requestFocus() } catch (e: Exception) { }
                            }
                            true
                        } else false
                    }) {
                        if (countries.size > 1) {
                            HeadPill(countryLabel(country), false, globe = true, bar = headBar) { cycleCountry() }
                            PillDivider()
                        }
                        // Page principale / Catégories (Films et Séries sont deux entrées du menu de gauche).
                        // Accueil / Catégories : la page change quand on s'arrête 0,5 s sur la pastille (sans OK).
                        HeadPill("Home", mode == "home", req = homePill, bar = headBar, follows = true, onFocus = { on ->
                            pillJob[0]?.cancel()
                            if (on && mode != "home") pillJob[0] = scope.launch { delay(500); if (mode != "home") { pillNav = true; openHome() } }
                        }) { pillJob[0]?.cancel(); if (mode != "home") { pillNav = true; openHome() } }
                        HeadPill("Categories", mode == "cats", req = catsPill, bar = headBar, follows = true, onFocus = { on ->
                            pillJob[0]?.cancel()
                            if (on && mode != "cats") pillJob[0] = scope.launch { delay(500); if (mode != "cats") { pillNav = true; openCats() } }
                        }) { pillJob[0]?.cancel(); if (mode != "cats") { pillNav = true; openCats() } }
                        if (mode == "cats") {
                            PillDivider()
                            HeadPill("Sort: " + SORT_LABELS[sortMode.coerceIn(0, 2)], false, bar = headBar) { VodPrefs.setSort(ctx, (sortMode + 1) % 3) }
                            PillDivider()
                        }
                        // Recherche toujours en dernier (après le tri en vue Catégories).
                        HeadPill("Search", mode == "search", bar = headBar) { if (mode != "search") openSearch() }
                    }
                }
                }
                Spacer(Modifier.width(60.dp))
            }

            // Fiche du film choisi (cachée pendant la saisie : le clavier prend le bas de l'écran, les résultats montent sous le champ)
            if (!(mode == "search" && (typing || results.isEmpty()))) Box(Modifier.padding(start = 48.dp, top = 2.dp).width(470.dp).height(196.dp)) {
                val v = heroFoc
                if (v != null) Column(Modifier.fillMaxSize().clipToBounds().wrapContentHeight(Alignment.Top, unbounded = true)) {
                    val i = if (infoFor == vodKey(v)) info else null
                    val year = i?.year?.ifBlank { null } ?: v.year
                    val rating = (i?.rating ?: v.rating).replace(',', '.').let { r -> r.toDoubleOrNull()?.let { if (it > 0) "%.1f".format(it) else "" } ?: "" }
                    val meta = listOfNotNull(year.ifBlank { null }, firstGenre(i?.genre), (if (ser) i?.seasons?.let { if (it > 0) (if (it == 1) "1 season" else "$it seasons") else null } else i?.durMs?.let { durLabel(it) }?.ifBlank { null }))
                    TitleOrLogo(v.title, i?.logo ?: "", i != null, 56.dp, 0.6f)
                    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        // Note IMDb / RT (ou TMDB) à la place de celle du fournisseur.
                        ScoreChips(ser, i?.tmdbId.orEmpty())
                        Text(tr(meta.joinToString(" · ")), color = Th.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        // Âge conseillé : même petit cadre que sur la page du film.
                        if (heroCertFor == vodKey(v) && heroCert.isNotBlank()) {
                            Spacer(Modifier.width(10.dp))
                            Text(
                                heroCert, color = Th.text, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                                modifier = Modifier.softEdge(RoundedCornerShape(4.dp), Th.text.copy(alpha = 0.6f)).padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                        if (ser) {
                            val last = remember(v, watchTick) { SerLast.get(ctx, vodKey(v)) }
                            if (last != null) Text("   ▶ S${last.second} · E${last.third}", color = Th.sel, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        } else {
                            val (res, at) = remember(v, watchTick) { canResume(v) }
                            // Temps restant plutôt que l'heure de reprise (comme Netflix / Prime Video).
                            val wx = remember(v, watchTick) { Watch.get(ctx, vodRecId(v)) }
                            val leftMin = if (wx != null && wx.second > 0L) ((wx.second - wx.first) / 60000L).coerceAtLeast(1L) else -1L
                            if (res) Text("   ▶ " + (if (leftMin > 0) tr((if (leftMin >= 60) "${leftMin / 60} h ${"%02d".format(leftMin % 60)}" else "$leftMin min") + " left") else tr("Resume at " + vClock(at))), color = Th.sel, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                    if (i != null && i.plot.isNotBlank()) Text(
                        i.plot, color = Th.text.copy(alpha = 0.9f), fontSize = 14.sp, lineHeight = 19.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp).widthIn(max = 400.dp)   // reste sous le logo, ne traverse pas l'image
                    )
                    if (i != null && i.cast.isNotBlank()) Text(
                        i.cast.split(",").map { it.trim() }.filter { it.isNotEmpty() }.take(3).joinToString(", "),
                        color = Th.sub, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp).widthIn(max = 400.dp)
                    )
                }
            }

            when {
                catalog == null && built == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (loadErr) Text(tr("Couldn't load your $what. Check your connection."), color = Th.sub, fontSize = 16.sp)
                    else VLoading(tr("Loading your $what… the first time can take a little while"))
                }
                built == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { VLoading("") }
                // Catégories et recherche : attendent la liste complète (quelques secondes au plus).
                !fullBuilt && mode != "home" -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { VLoading("") }

                // ---- Recherche : champ + grille de résultats ----
                mode == "search" -> Column(Modifier.fillMaxSize()) {
                    VSearchField(query, { query = it }, reqFor("search"), tr(if (ser) "Search series" else "Search movies"),
                        Modifier.padding(start = 48.dp, top = 6.dp).width(420.dp), onFocus = { typing = it })
                    if (query.trim().length >= 2 && results.isEmpty())
                        Text(tr("No results") + (if (country.isNotEmpty()) " · " + countryLabel(country) else ""), color = Th.sub, fontSize = 14.sp, modifier = Modifier.padding(start = 52.dp, top = 16.dp))
                    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                        columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(6),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = 12.dp, bottom = 60.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(results.size, key = { vodKey(results[it]) }) { ri ->
                            val v = results[ri]
                            val w = remember(v, watchTick) { Watch.get(ctx, vodRecId(v)) }
                            val sk = "res#$ri"
                            Box(contentAlignment = Alignment.Center) {
                                VCard(v, w, reqFor(sk), { lastFocus[0] = sk; menuRowCat = null; vodMenu = v }, {
                                    foc = v; focList = results; lastFocus[0] = sk
                                }) { openItem(v) }
                            }
                        }
                    }
                }

                // ---- Vue Catégories : liste A–Z à gauche, grille d'affiches à droite ----
                // Jusqu'au bas de l'écran : les affiches passent sous le fondu (plus de bande noire ni de coupure nette).
                mode == "cats" -> Row(Modifier.fillMaxSize()) {
                    // Liste en boucle : Bas sur la dernière catégorie revient à la première (et Haut sur la première va à la dernière).
                    androidx.compose.foundation.lazy.LazyColumn(
                        state = catListState,
                        modifier = Modifier.width(240.dp).fillMaxHeight().onPreviewKeyEvent { ev ->
                            if (ev.type != KeyEventType.KeyDown || listCats.isEmpty()) return@onPreviewKeyEvent false
                            val ci = listCats.indexOfFirst { "cat#${it.key}" == lastFocus[0] }
                            if (ci < 0 || (ev.key != Key.DirectionDown && ev.key != Key.DirectionUp)) return@onPreviewKeyEvent false
                            val to = when {
                                ev.key == Key.DirectionDown && ci == listCats.lastIndex -> 0
                                ev.key == Key.DirectionUp && ci == 0 -> listCats.lastIndex
                                ev.key == Key.DirectionDown -> ci + 1
                                else -> ci - 1
                            }
                            // La sélection reste vers le haut de la liste (4e ligne) : elle ne descend jamais dans le fondu du bas.
                            scope.launch {
                                try { catListState.scrollToItem((to - 3).coerceAtLeast(0)) } catch (e: Exception) { }
                                for (k in 0 until 5) {
                                    try { reqFor("cat#${listCats[to].key}").requestFocus(); break } catch (e: Exception) { }
                                    delay(16)
                                }
                            }
                            true
                        },
                        contentPadding = PaddingValues(start = 40.dp, top = 10.dp, bottom = 140.dp, end = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (listCats.isEmpty()) item {
                            Text(tr("No categories to show."), color = Th.sub, fontSize = 14.sp, modifier = Modifier.padding(8.dp))
                            if (VodPrefs.hidCats.isNotEmpty()) {
                                val r = remember { FocusRequester() }
                                LaunchedEffect(Unit) { delay(150); try { r.requestFocus() } catch (e: Exception) { } }
                                VBtn("Hidden categories", r) { hiddenList = "cats" }
                            }
                        }
                        items(listCats.size, key = { listCats[it].key }) { ci ->
                            val c = listCats[ci]
                            val shutC = ci >= allCats.size
                            val rk = "cat#${c.key}"
                            CatItem(
                                names[c.key] ?: catLabel(c.name), built?.byCat?.get(c.key)?.size ?: 0, c.key == browseKey, c.key in pins, reqFor(rk),
                                onFocused = { if (!shutC) { browseKey = c.key; VodState.cat = c.key }; lastFocus[0] = rk },
                                onLong = { if (!shutC) { lastFocus[0] = rk; catMenu = c } }, locked = shutC
                            ) { if (shutC) Lock.gate(Lock.need) { wantCat = c.key } else try { reqFor("grid#0").requestFocus() } catch (e: Exception) { } }
                        }
                    }
                    val dens = androidx.compose.ui.platform.LocalDensity.current
                    // Grille : 4 par ligne avec un espace (l'agrandissement ne chevauche plus la voisine) ;
                    // la ligne choisie monte en haut, la suivante dépasse en bas.
                    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                        state = gridState,
                        columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(4),
                        modifier = Modifier.weight(1f).fillMaxHeight().onPreviewKeyEvent { ev ->
                            // Gauche depuis la 1re colonne : retour sur la catégorie en cours (pas celle qui se trouve à la même hauteur).
                            if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft && lastFocus[0].startsWith("grid#")) {
                                val gi = lastFocus[0].removePrefix("grid#").toIntOrNull() ?: return@onPreviewKeyEvent false
                                if (gi % 4 != 0) return@onPreviewKeyEvent false
                                val ci = allCats.indexOfFirst { it.key == browseKey }
                                if (ci < 0) return@onPreviewKeyEvent false
                                scope.launch {
                                    val vis = catListState.layoutInfo.visibleItemsInfo.any { it.index == ci }
                                    if (!vis) try { catListState.scrollToItem((ci - 3).coerceAtLeast(0)) } catch (e: Exception) { }
                                    for (k in 0 until 5) { try { reqFor("cat#$browseKey").requestFocus(); break } catch (e: Exception) { }; delay(16) }
                                }
                                return@onPreviewKeyEvent true
                            }
                            // Droite en bout de ligne (tri A–Z) : la lettre du titre choisi, pas celle restée de l'autre catégorie.
                            if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionRight && sortMode == 2 && lastFocus[0].startsWith("grid#")) {
                                val gi = lastFocus[0].removePrefix("grid#").toIntOrNull() ?: return@onPreviewKeyEvent false
                                if (gi % 4 != 3 && gi != gridFilms.lastIndex) return@onPreviewKeyEvent false
                                val ch = gridFilms.getOrNull(gi)?.let { x -> azLetter(x.title) } ?: '#'
                                val li = AZ_LETTERS.indexOf(ch).coerceAtLeast(0)
                                scope.launch {
                                    try { azState.scrollToItem((li - 5).coerceAtLeast(0)) } catch (e: Exception) { }
                                    for (k in 0 until 5) { try { azReq(ch).requestFocus(); break } catch (e: Exception) { }; delay(16) }
                                }
                                return@onPreviewKeyEvent true
                            }
                            if (ev.type != KeyEventType.KeyDown || (ev.key != Key.DirectionDown && ev.key != Key.DirectionUp)) return@onPreviewKeyEvent false
                            val gi = lastFocus[0].removePrefix("grid#").toIntOrNull() ?: return@onPreviewKeyEvent false
                            if (!lastFocus[0].startsWith("grid#")) return@onPreviewKeyEvent false
                            val n = gridFilms.size
                            val t = if (ev.key == Key.DirectionDown) {
                                if (gi / 4 >= (n - 1) / 4) return@onPreviewKeyEvent true
                                (gi + 4).coerceAtMost(n - 1)
                            } else {
                                if (gi < 4) return@onPreviewKeyEvent false
                                gi - 4
                            }
                            scope.launch {
                                try { gridState.scrollToItem(t - t % 4) } catch (e: Exception) { }
                                for (k in 0 until 6) {
                                    delay(16)
                                    try { reqFor("grid#$t").requestFocus(); break } catch (e: Exception) { }
                                }
                            }
                            true
                        },
                        contentPadding = PaddingValues(start = 8.dp, end = if (sortMode == 2) 8.dp else 40.dp, top = 18.dp, bottom = 400.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(gridFilms.size, key = { "${gridFilms[it].src}_${gridFilms[it].id}" }) { gi ->
                            val v = gridFilms[gi]
                            val w = remember(v, watchTick) { Watch.get(ctx, vodRecId(v)) }
                            val gk = "grid#$gi"
                            Box(contentAlignment = Alignment.Center) {
                                VCard(v, w, reqFor(gk), { lastFocus[0] = gk; menuRowCat = null; vodMenu = v }, {
                                    foc = v; focList = gridFilms; lastFocus[0] = gk
                                    val pad = with(dens) { 14.dp.roundToPx() }
                                    scope.launch { delay(80); try { if (gridState.firstVisibleItemIndex != gi - gi % 4) gridState.animateScrollToItem(gi - gi % 4) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } }
                                }) { openItem(v) }
                            }
                        }
                    }
                    // A–Z : lettres à droite ; sélectionner une lettre amène la grille au premier titre de cette lettre.
                    if (sortMode == 2 && gridFilms.isNotEmpty()) {
                        val firstOf = remember(gridFilms) {
                            val m = HashMap<Char, Int>()
                            gridFilms.forEachIndexed { i, x -> val c = azLetter(x.title); if (c !in m) m[c] = i }
                            m
                        }
                        // Une colonne qui défile : la lettre choisie reste vers le milieu (jamais coupée en haut ni en bas),
                        // et la fin de la liste remonte au-dessus du fondu du bas.
                        val letters = AZ_LETTERS
                        val azDens = androidx.compose.ui.platform.LocalDensity.current
                        androidx.compose.foundation.lazy.LazyColumn(
                            state = azState,
                            modifier = Modifier.width(30.dp).fillMaxHeight().padding(end = 6.dp),
                            contentPadding = PaddingValues(top = 16.dp, bottom = 100.dp)
                        ) {
                            items(letters.size) { li ->
                                val ch = letters[li]
                                val at = firstOf[ch]
                                var lf by remember { mutableStateOf(false) }
                                Box(
                                    Modifier.fillMaxWidth().height(18.dp).clip(RoundedCornerShape(5.dp))
                                        .background(if (lf) btnBg(true) else Color.Transparent)
                                        .then(if (at != null) Modifier.focusRequester(azReq(ch)).onFocusChanged { fs ->
                                            lf = fs.isFocused
                                            if (fs.isFocused) {
                                                scope.launch { delay(40); try { azState.animateScrollToItem((li - 5).coerceAtLeast(0)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } }
                                                // Petite pause : en maintenant Bas, la grille ne saute pas à chaque lettre.
                                                azJob[0]?.cancel()
                                                azJob[0] = scope.launch { delay(200); try { gridState.scrollToItem(at - at % 4) } catch (e: Exception) { } }
                                            }
                                        }.onPreviewKeyEvent { ev ->
                                            // Haut / Bas : la colonne avance d'une lettre dans la même image que la sélection (comme la liste des chaînes) :
                                            // la lettre choisie reste au milieu, plus de « saut puis rattrapage » (surtout visible en montant).
                                            if (ev.type == KeyEventType.KeyDown && (ev.key == Key.DirectionUp || ev.key == Key.DirectionDown)) {
                                                val dir = if (ev.key == Key.DirectionDown) 1 else -1
                                                var t = li + dir
                                                while (t in letters.indices && firstOf[letters[t]] == null) t += dir
                                                if (t !in letters.indices) return@onPreviewKeyEvent dir == 1   // fin de colonne : Bas ne s'échappe pas
                                                val px = with(azDens) { 18.dp.toPx() }
                                                val cur = azState.firstVisibleItemIndex * px + azState.firstVisibleItemScrollOffset
                                                val want = (t - 5).coerceAtLeast(0) * px
                                                azState.dispatchRawDelta(want - cur)
                                                try { azReq(letters[t]).requestFocus() } catch (e: Exception) { }
                                                return@onPreviewKeyEvent true
                                            }
                                            // Gauche : le premier titre de cette lettre (celui que la lettre vient d'amener), pas l'affiche à la même hauteur.
                                            if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                                azJob[0]?.cancel()
                                                scope.launch {
                                                    try { gridState.scrollToItem(at - at % 4) } catch (e: Exception) { }
                                                    for (k in 0 until 6) { try { reqFor("grid#$at").requestFocus(); break } catch (e: Exception) { }; delay(16) }
                                                }
                                                true
                                            } else false
                                        }.clickable { try { reqFor("grid#$at").requestFocus() } catch (e: Exception) { } } else Modifier),
                                    contentAlignment = Alignment.Center
                                ) { Text(ch.toString(), color = if (at == null) Th.sub.copy(alpha = 0.35f) else if (lf) btnInk(true) else Th.text.copy(alpha = 0.8f), fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
                            }
                        }
                    }
                }

                // ---- Page principale : quelques rangées fixes (+ catégories épinglées) ----
                rows.isEmpty() -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text(tr("Nothing here yet. Open Categories to browse all your $what."), color = Th.sub, fontSize = 16.sp)
                    Spacer(Modifier.height(14.dp))
                    val r = remember { FocusRequester() }
                    LaunchedEffect(Unit) { delay(150); try { r.requestFocus() } catch (e: Exception) { } }
                    VBtn("Categories", r) { openCats() }
                }
                else -> androidx.compose.foundation.lazy.LazyColumn(
                    state = colState, modifier = Modifier.fillMaxSize().onPlaced { colGlide.co[0] = it },
                    contentPadding = PaddingValues(bottom = 200.dp)
                ) {
                    itemsIndexed(rows, key = { _, r -> r.key }) { ri, row ->
                        // Haut / Bas : la rangée voisine monte en haut de la zone et repart de sa 1re affiche.
                        Column(Modifier.vodFade(ri).then(ownBarScroll(colGlide)).onPreviewKeyEvent {
                            if (it.type != KeyEventType.KeyDown) false
                            else when (it.key) {
                                Key.DirectionDown, Key.DirectionUp -> {
                                    val t = (if (moving) rowWay[1] else ri) + (if (it.key == Key.DirectionDown) 1 else -1)
                                    if (t < 0 && !moving) false
                                    else { if (!colGlide.keyV(it) && t in rows.indices) goRow(t); true }
                                }
                                // Fin de rangée : petit rebond, Droite ne s'échappe pas vers les pastilles du haut. Gauche maintenue : arrêt sur la 1re affiche.
                                Key.DirectionRight, Key.DirectionLeft -> {
                                    val end = if (row.cat != null && row.total > row.films.size) row.films.size else row.films.lastIndex
                                    val ix = (rowIdx[row.key] ?: 0).let { x -> if (x < 0) row.films.size else x }
                                    rowBar(row.key).key(it, ix, end) { rowBumps.getOrPut(row.key) { EdgeBump() }.hit(scope, bumpPx) }
                                }
                                else -> false
                            }
                        }) {
                            Text(
                                tr(if (row.key.startsWith("cat_")) own(row.title) else row.title), color = if (focRowKey == row.key) Th.text else Th.sub, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(start = 48.dp, top = 6.dp)
                            )
                            val rowState = rowStates.getOrPut(row.key) {
                                androidx.compose.foundation.lazy.LazyListState(
                                    if (row.key == VodState.rowKey) row.films.indexOfFirst { it.id == VodState.vodId && it.src == VodState.src }.coerceAtLeast(0) else 0
                                )
                            }
                            LazyRow(
                                state = rowState,
                                // Rangée coupée 40 dp après le bord : l'affiche précédente ne dépasse plus à gauche
                                // (8 dp gardés pour l'agrandissement de l'affiche choisie).
                                modifier = Modifier.padding(start = 40.dp).fillMaxWidth().height(206.dp).onPlaced { rowBar(row.key).co[0] = it }.bump(rowBumps.getOrPut(row.key) { EdgeBump() }),
                                // Grande marge à droite : même la dernière affiche peut se caler à gauche (jamais d'affiche coupée à gauche).
                                contentPadding = PaddingValues(start = 8.dp, end = 760.dp, top = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                itemsIndexed(row.films, key = { _, v -> vodKey(v) }) { i, v ->
                                    val w = remember(v, watchTick) { Watch.get(ctx, vodRecId(v)) }
                                    val rk = "${row.key}#$i"
                                    VCard(v, w, reqFor(rk), { lastFocus[0] = rk; menuRowCat = row.cat; vodMenu = v }, {
                                        focRowKey = row.key; lastFocus[0] = rk; rowIdx[row.key] = i
                                        val bar = rowBar(row.key)
                                        // Touche maintenue : la bannière attend l'arrêt (sinon toute la page était recalculée à chaque affiche).
                                        focJob[0]?.cancel()
                                        if (bar.holding || (moving && colGlide.holding)) focJob[0] = scope.launch { delay(300); foc = v; focList = row.films }
                                        else { foc = v; focList = row.films }
                                        if (!moving) scope.launch {
                                            try { colState.animateScrollToItem(ri) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                                        }
                                        // L'affiche choisie reste collée à gauche : pas d'affiche coupée à gauche, seulement à droite.
                                        bar.go(scope, rowState, rowTarget(rowState, i, rDens), cards = true)
                                    }, own = ownBarScroll(rowBar(row.key))) { openItem(v) }
                                }
                                // Rangée épinglée plus longue que 50 : la suite dans la vue Catégories.
                                val c = row.cat
                                if (c != null && row.total > row.films.size) item(key = "all") {
                                    SeeAllTile(row.total, reqFor("${row.key}#all"), { focRowKey = row.key; lastFocus[0] = "${row.key}#all"; rowIdx[row.key] = -1
                                        rowBar(row.key).go(scope, rowState, rowTarget(rowState, row.films.size, rDens), cards = true) }, own = ownBarScroll(rowBar(row.key))) {
                                        browseKey = c.key; VodState.cat = c.key; openCats()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        // Fondu en bas de l'écran (page principale et Catégories), dessiné SOUS le menu : il ne le touche jamais, ouvert ou fermé.
        if (mode != "search")
            Box(Modifier.align(Alignment.BottomEnd).padding(start = RAIL_W).fillMaxWidth().height(if (Th.deep) 48.dp else 120.dp)
                .background(Brush.verticalGradient(0f to Color.Transparent, 0.55f to base.copy(alpha = 0.75f), 1f to base)))
        SideRail(if (ser) "series" else "movies", if (countries.size > 1) countryLabel(country) else "", cycleCountry)
        }

        // ---- Fenêtres (appui long sur OK) ----
        val vm = vodMenu
        if (vm != null) {
            val close = { vodMenu = null; afterMenu = true }
            val (res, _) = remember(vm) { if (vm.kind == "series") Pair(false, 0L) else canResume(vm) }
            val sLast = remember(vm) { if (vm.kind == "series") SerLast.get(ctx, vodKey(vm)) else null }
            val rc = menuRowCat
            PanelDialog("Options", close, actions = { PButton("Close", close) }, side = PSide(if (ser) "Series" else "Movie") { _ -> VodSideCard(vm.icon, stripLeadTags(vm.title), vm.year) }) {
                val k = vodKey(vm)
                // Menu court (comme Netflix / Apple TV) : la lecture se lance depuis la fiche du titre.
                item { PItem("View details", "", { vodMenu = null; openItem(vm) }, autoFocus = true, leading = { f -> VMenuIcon("info", f) }) }
                item {
                    val inL = k in VodPrefs.myList
                    PItem(if (inL) "Remove from My List" else "Add to My List", "", {
                        // Retiré depuis la rangée My List : la sélection va sur le voisin (même règle que « Hide »).
                        val mlRow = rows.firstOrNull { it.key == "mylist" }
                        val lastOne = inL && lastFocus[0].startsWith("mylist#") && (mlRow?.films?.size ?: 0) <= 1
                        val nb = if (lastOne) rows.getOrNull(rows.indexOf(mlRow) + 1) ?: rows.getOrNull(rows.indexOf(mlRow) - 1) else null
                        // Dernier titre retiré : la rangée disparaît, la sélection va sur la 1re affiche de la rangée suivante.
                        refocusFrom[0] = built; refocus = if (nb != null) "${nb.key}#0" else lastFocus[0]; vodMenu = null
                        if (nb != null) scope.launch { try { rowStates[nb.key]?.scrollToItem(0) } catch (e: Exception) { } }
                        VodPrefs.setMyList(ctx, k, !inL)
                    }, leading = { f -> VMenuIcon(if (inL) "remove" else "add", f) })
                }
                item {
                    val on = k in VodPrefs.watched
                    PItem(if (on) "Mark as unwatched" else "Mark as watched", "", {
                        VodPrefs.setWatched(ctx, k, !on)
                        if (!on) { Watch.clear(ctx, vodRecId(vm)); SerLast.clear(ctx, k) }
                        refocusFrom[0] = built; refocus = lastFocus[0]; vodMenu = null
                        watchTick++
                    }, leading = { f -> VMenuIcon(if (on) "unwatched" else "watched", f) })
                }
                // Dans la rangée « Continue watching » seulement : le titre la quitte (la sélection va sur son voisin).
                if ((res || sLast != null) && lastFocus[0].startsWith("continue#")) item { PItem("Remove from Continue watching", "", {
                    refocusFrom[0] = built; refocus = lastFocus[0]; vodMenu = null
                    Watch.clear(ctx, vodRecId(vm)); SerLast.clear(ctx, k); watchTick++
                }, leading = { f -> VMenuIcon("clear", f) }) }
                item { PItem(if (ser) "Hide this series" else "Hide this movie", "", { refocusFrom[0] = built; refocus = lastFocus[0]; VodPrefs.hideVod(ctx, vm, true); vodMenu = null }, leading = { f -> VMenuIcon("hide", f) }) }
                if (rc != null) item { PItem("Remove this row", "", {
                    // Rangée retirée : la sélection va sur la 1re affiche de la rangée suivante (ou de celle d'avant).
                    val ri = rows.indexOfFirst { it.key == "cat_" + rc.key }
                    val nb = rows.getOrNull(ri + 1) ?: rows.getOrNull(ri - 1)
                    VodPrefs.pin(ctx, rc.key, false)
                    lastFocus[0] = if (nb != null) "${nb.key}#0" else ""
                    if (nb != null) { focRowKey = nb.key; scope.launch { try { rowStates[nb.key]?.scrollToItem(0) } catch (e: Exception) { } } }
                    close()
                }, leading = { f -> VMenuIcon("remove", f) }) }
            }
        }
        val cm = catMenu
        if (cm != null) LockGate({ catMenu = null; afterMenu = true }) {
            val close = { catMenu = null; afterMenu = true }
            val label = names[cm.key] ?: catLabel(cm.name)
            val pinned = cm.key in pins
            PanelDialog("Options", close, actions = { PButton("Close", close) }, side = PSide("Category") { _ -> VodSideCard("", label, countryLabel(vodCountry(cm, cfg, ccMap))) }) {
                item { PItem(if (pinned) "Remove from main page" else "Show on main page", if (pinned) "" else "As a row under Trending, Popular…", { VodPrefs.pin(ctx, cm.key, !pinned); close() }, autoFocus = true) }
                item {
                    // Pays : OK passe au suivant (Auto = d'après le nom). La catégorie quitte la liste si elle change de pays.
                    val manual = ccMap[cm.key]
                    val auto = countryOf(cm.name, cfg)
                    val order = listOf("") + allCountryCodes(cfg)
                    PItem("Country", if (manual == null) "Auto · " + countryLabel(auto) else countryLabel(manual), {
                        val next = order[(order.indexOf(manual ?: "").coerceAtLeast(0) + 1) % order.size]
                        VodPrefs.setCountry(ctx, cm.key, next)
                    })
                }
                item { PItem("Rename", "", { renText = label; renCat = cm; catMenu = null }) }
                if (names.containsKey(cm.key)) item { PItem("Original name", own(cm.name), { VodPrefs.rename(ctx, cm.key, ""); close() }) }
                item {
                    val lk = Lock.on && cm.key in VodPrefs.lockCats
                    PSwitch("Lock with the code", if (lk) "Closes again when you leave the app" else "", lk, {
                        if (Lock.on) VodPrefs.lockCat(ctx, cm.key, !lk) else Lock.create { VodPrefs.lockCat(ctx, cm.key, true) }
                    })
                }
                item { PItem("Hide this category", "", {
                    // La sélection va sur la catégorie qui prend sa place (ou celle d'avant si c'était la dernière).
                    val ci = allCats.indexOfFirst { it.key == cm.key }
                    val nb = allCats.getOrNull(ci + 1) ?: allCats.getOrNull(ci - 1)
                    VodPrefs.hideCat(ctx, cm.key, true); VodPrefs.pin(ctx, cm.key, false)
                    if (nb != null) { browseKey = nb.key; VodState.cat = nb.key; lastFocus[0] = "cat#${nb.key}" } else lastFocus[0] = ""
                    close()
                }) }
                if (VodPrefs.hidCats.isNotEmpty()) item { PItem("Hidden categories", "${VodPrefs.hidCats.size}", { hiddenList = "cats"; catMenu = null }) }
                if (VodPrefs.hidVods.isNotEmpty()) item { PItem("Hidden titles", "${VodPrefs.hidVods.size}", { hiddenList = "vods"; catMenu = null }) }
            }
        }
        // ---- Saisons et épisodes ----
        // ---- Page de recherche ----
        if (searchOpen && detailStack.isEmpty() && picker == null) SearchPage(
            kind, query, { query = it }, results,
            rows.firstOrNull { it.key == "trending" }?.films ?: rows.firstOrNull { it.key == "new" }?.films.orEmpty(),
            built?.byCat?.values?.flatten().orEmpty(), idxHolder, hidVods, watchTick,
            if (country.isNotEmpty()) countryLabel(country) else "", reqs, lastFocus,
            onOpen = { v -> openItem(v) }, onLongPoster = { v -> menuRowCat = null; vodMenu = v }
        ) { searchOpen = false; VodState.search = false; query = ""; lastFocus[0] = ""; afterMenu = true }
        // Attente de la page demandée depuis le direct : écran de chargement par-dessus l'accueil ; Retour = la chaîne.
        if (liveWait && detailStack.isEmpty()) {
            val waitFr = remember { FocusRequester() }
            Box(Modifier.fillMaxSize().background(base).focusRequester(waitFr).focusable(), contentAlignment = Alignment.Center) { VLoading("") }
            LaunchedEffect(Unit) { try { waitFr.requestFocus() } catch (e: Exception) { } }
            BackHandler { liveWait = false; VodState.detailKey = ""; LiveVod.pending = null; LiveVod.fromLive = false; onBack() }
        }
        val dv = detailStack.lastOrNull()
        if (dv != null) key(vodKey(dv)) {
            DetailPage(
                dv, srcOf(dv.src), catalog?.films.orEmpty(), hidVods, idxHolder, watchTick,
                onPlayMovie = { m, fs -> play(m, fs) }, onPlayEp = { sv, e, fs -> playEp(sv, e, fs) },
                onOpen = { x -> openItem(x) },
                catNames = catalog?.cats?.associate { it.key to (VodPrefs.names[it.key] ?: catLabel(it.name)) }.orEmpty(),
                catLangs = catalog?.cats?.associate { it.key to langOfCountry(vodCountry(it, cfg, ccMap)) }.orEmpty(),
                prefLang = langOfCountry(country.ifEmpty { cfg.country }),
                // Autre version : elle remplace la page (Retour ne revient pas sur l'ancienne version).
                onSwitch = { x -> detailStack = detailStack.dropLast(1) + x; VodState.detailKey = vodKey(x) }
            ) {
                detailStack = detailStack.dropLast(1)
                VodState.detailKey = detailStack.lastOrNull()?.let { vodKey(it) } ?: ""
                if (detailStack.isEmpty()) afterMenu = true
                // Ouvert depuis le direct (« From the start ») : Retour revient directement à la chaîne.
                if (detailStack.isEmpty() && LiveVod.fromLive) { LiveVod.fromLive = false; onBack() }
            }
        }
        // ---- Choisir une autre affiche / grande image (TMDB) ----
        val pk = picker
        if (pk != null) ImagePicker(pk.first, pk.second, srcOf(pk.first.src)) { picker = null; afterMenu = true }
        val rnc = renCat
        if (rnc != null) {
            val close = { renCat = null; afterMenu = true }
            PanelDialog(
                "Rename", close,
                side = PSide("Category") { _ -> VodSideCard("", rnc.name, "Original name") },
                actions = {
                    PButton("Save", {
                        val t = renText.trim()
                        VodPrefs.rename(ctx, rnc.key, if (t == catLabel(rnc.name)) "" else t)
                        close()
                    })
                    PButton("Cancel", close)
                }
            ) {
                item { PInput("Name", renText, { renText = it }, autoFocus = true) }
            }
        }
        if (hiddenList.isNotEmpty()) LockGate({ hiddenList = ""; afterMenu = true }) {
            val close = { hiddenList = ""; afterMenu = true }
            val isCats = hiddenList == "cats"
            val hc = catalog?.cats.orEmpty().filter { it.key in VodPrefs.hidCats }
            val hv = VodPrefs.hidVods.entries.sortedBy { it.value.lowercase() }
            if ((isCats && hc.isEmpty()) || (!isCats && hv.isEmpty())) LaunchedEffect(Unit) { close() }
            PanelDialog(
                if (isCats) "Hidden categories" else "Hidden titles", close,
                actions = { PButton("Close", close) },
                side = PSide("Hidden") { _ -> VodSideCard("", if (isCats) "Hidden categories" else "Hidden titles", "OK = show again") }
            ) {
                if (isCats) items(hc.size) { i ->
                    val c = hc[i]
                    PItem(own(VodPrefs.names[c.key] ?: catLabel(c.name)), countryLabel(vodCountry(c, cfg, ccMap)), { VodPrefs.hideCat(ctx, c.key, false) }, autoFocus = i == 0)
                } else items(hv.size) { i ->
                    val e = hv[i]
                    PItem(own(e.value), "", { VodPrefs.showVod(ctx, e.key) }, autoFocus = i == 0)
                }
            }
        }
    }
}

// ---- Page de détail (film ou série) : image en fond, épisodes / distribution / similaires en haut, boutons et fiche en bas ----
@Composable
private fun DetailPage(
    v: Vod, src: Source?, films: List<Vod>, hidden: Map<String, String>, idxHolder: Array<VodIndex?>, watchTick: Int,
    onPlayMovie: (Vod, Boolean) -> Unit, onPlayEp: (Vod, Ep, Boolean) -> Unit, onOpen: (Vod) -> Unit,
    catNames: Map<String, String> = emptyMap(), onSwitch: (Vod) -> Unit = {},
    catLangs: Map<String, String> = emptyMap(), prefLang: String = "", onBack: () -> Unit
) {
    val rDens = androidx.compose.ui.platform.LocalDensity.current
    val ctx = LocalContext.current
    // Versions du même titre chez le fournisseur (VF, VOSTFR, 4K, autre catégorie…) : même numéro TMDB, ou même titre + même année.
    var versions by remember(v) { mutableStateOf<List<Vod>>(emptyList()) }
    var verOpen by remember(v) { mutableStateOf(false) }
    LaunchedEffect(v) {
        versions = withContext(Dispatchers.Default) {
            // Deux passes : le groupe est le même quelle que soit la version ouverte
            // (une version sans numéro TMDB retrouve les autres par le titre, puis leurs numéros TMDB).
            fun ok(x: Vod) = vodKey(x) !in hidden && x.kind == v.kind
            fun tm(x: Vod) = x.tmdb.isNotBlank() && x.tmdb != "0"
            fun yr(x: Vod, y: String) = x.year.isBlank() || y.isBlank() || x.year == y
            val t = vnorm(v.title)
            val first = films.filter { x -> x.kind == v.kind && ((tm(x) && tm(v) && x.tmdb == v.tmdb) || (vnorm(x.title) == t && yr(x, v.year))) && ok(x) }
            val ids = (first.filter { tm(it) }.map { it.tmdb } + listOfNotNull(v.tmdb.takeIf { tm(v) })).toSet()
            val names = first.map { vnorm(it.title) to it.year }.toSet()
            val nameSet = names.map { it.first }.toSet()
            val all = films.filter { x ->
                x.kind == v.kind && ((tm(x) && x.tmdb in ids) || run { val nx = vnorm(x.title); nx in nameSet && names.any { (n, y) -> n == nx && yr(x, y) } }) && ok(x)
            }
            (listOf(v) + all).distinctBy { vodKey(it) }
        }
    }
    val ser = v.kind == "series"
    val base = Th.bgBottom
    BackHandler { onBack() }

    var info by remember(v) { mutableStateOf(VodData.cached(ctx, vodKey(v))) }
    // Infos chargées (ou échec) : tant que ce n'est pas le cas, pas d'image de fond (avant, l'image du fournisseur
    // ou celle du film précédent apparaissait un instant avant la bonne).
    var infoDone by remember(v) { mutableStateOf(info != null) }
    LaunchedEffect(v) { if (info != null) infoDone = true; if ((info == null || VodData.other(vodKey(v)) || (ser && VodData.stale(vodKey(v)))) && src != null) info = VodData.info(ctx, src, v); infoDone = true }
    val tid = info?.tmdbId.orEmpty()
    // Bande-annonce (TMDB → YouTube), jouée dans l'app ; Retour revient sur le bouton.
    var trailerKey by remember(v) { mutableStateOf<String?>(null) }
    var trailerOpen by remember(v) { mutableStateOf(false) }
    val trailerReq = remember(v) { FocusRequester() }
    LaunchedEffect(tid) { if (tid.isNotBlank()) trailerKey = Trailer.find(ctx, tid, v.kind == "series", langCodeOf(prefLang)) }
    // Âge conseillé (TMDB), selon le pays parcouru ; sinon celui des États-Unis.
    var cert by remember(v) { mutableStateOf("") }
    LaunchedEffect(tid) { if (tid.isNotBlank()) cert = Cert.find(ctx, tid, v.kind == "series", regionOf(prefLang)) }
    LaunchedEffect(trailerOpen) {
        if (trailerOpen) return@LaunchedEffect
        if (trailerKey == null) return@LaunchedEffect
        delay(120); try { trailerReq.requestFocus() } catch (e: Exception) { }
    }

    // Épisodes (sans les « spéciaux » de la saison 0)
    var data by remember(v) { mutableStateOf(if (ser) synchronized(VodData.serCache) { VodData.serCache[vodKey(v)] } else null) }
    LaunchedEffect(v) { if (ser && data == null && src != null) data = VodData.series(src, v) }
    val d = data
    val seasons = d?.seasons.orEmpty().filter { it > 0 }
    fun w(e: Ep) = Watch.get(ctx, epRecId(v.src, e))
    fun done(x: Triple<Long, Long, Long>?) = x != null && x.second > 0L && x.first >= x.second * 0.95
    fun part(x: Triple<Long, Long, Long>?) = x != null && x.first > 5000L && !done(x)
    val all = remember(d) { seasons.flatMap { d?.eps?.get(it).orEmpty() } }
    // Série notée « terminée » mais un épisode existe maintenant après le dernier vu : elle revient dans « Continue watching ».
    LaunchedEffect(d) {
        if (!ser || d == null) return@LaunchedEffect
        val last = SerLast.get(ctx, vodKey(v)) ?: return@LaunchedEffect
        val li = all.indexOfFirst { it.id == last.first }
        if (li >= 0 && li < all.lastIndex) SerLast.unmarkLast(ctx, vodKey(v))
    }
    // Ouvert depuis le direct avec un épisode indiqué par le guide : il devient l'épisode sélectionné.
    val hint = remember(v) { if (ser && LiveVod.fromLive) LiveVod.epHint.also { LiveVod.epHint = null } else { LiveVod.epHint = null; null } }
    var hintEp by remember(v) { mutableStateOf("") }
    // Épisode à reprendre : le dernier regardé, ou le suivant s'il est fini (ou celui indiqué par le guide).
    val target: Ep? = remember(d, watchTick, hintEp) {
        if (hintEp.isNotEmpty()) all.firstOrNull { it.id == hintEp }?.let { return@remember it }
        val last = SerLast.get(ctx, vodKey(v))
        val li = if (last != null) all.indexOfFirst { it.id == last.first } else -1
        if (li < 0) all.firstOrNull() else { val e = all[li]; if (done(w(e))) all.getOrNull(li + 1) ?: e else e }
    }
    var season by remember(v, d) { mutableStateOf(target?.season ?: seasons.firstOrNull() ?: 1) }
    var meta by remember(v) { mutableStateOf(mapOf<Int, Map<Int, EpMeta>>()) }
    LaunchedEffect(season, tid) {
        if (ser && tid.isNotBlank() && !meta.containsKey(season)) {
            val m = VodTmdb.season(ctx, tid, season); meta = meta + (season to m)
        }
    }
    // Infos TMDB recalées sur les fichiers du fournisseur (épisodes doubles coupés en deux) : clé = numéro du fournisseur.
    val metaAl = remember(meta, d) { val dd = d; if (dd == null) meta else meta.mapValues { (sn, m) -> alignSeason(dd.eps[sn].orEmpty(), m) } }
    // Noms gardés pour les autres écrans (Continue watching, lecteur) : seulement une fois les fichiers connus (bons numéros).
    LaunchedEffect(metaAl, season) {
        if (d == null) return@LaunchedEffect
        val ms = metaAl[season] ?: return@LaunchedEffect
        for ((n, em) in ms) EpNames.put(vodKey(v), season, n, em.name, em.still)
    }

    // Vue du haut : épisodes (séries), distribution, similaires ; "info" = grand logo (films)
    var view by remember(v) { mutableStateOf(if (ser) "eps" else "info") }
    var focEp by remember(v) { mutableStateOf<Ep?>(null) }
    // Séries : la sélection est-elle dans les saisons ou les épisodes ? (Retour remonte d'abord en haut de la page)
    var deep by remember(v) { mutableStateOf(false) }
    var focSim by remember(v) { mutableStateOf<Vod?>(null) }
    var simInfo by remember(v) { mutableStateOf<VodInfo?>(null) }
    var cast by remember(v) { mutableStateOf<List<CastP>?>(null) }
    var sims by remember(v) { mutableStateOf<List<Vod>?>(null) }
    LaunchedEffect(view, tid) {
        if (view == "cast" && cast == null) cast = if (tid.isBlank()) emptyList() else VodTmdb.cast(ctx, v.kind, tid)
        if (view == "similar" && sims == null) {
            if (tid.isBlank()) { sims = emptyList(); return@LaunchedEffect }
            val l = VodTmdb.similar(ctx, v.kind, tid)
            sims = withContext(Dispatchers.Default) {
                val idx = idxHolder[0] ?: VodIndex(films).also { idxHolder[0] = it }
                // « Recommendations » de TMDB (ce que les gens regardent ensuite) ; la liste « similar » (mots-clés,
                // souvent étrange) ne sert qu'à compléter une rangée trop courte.
                fun pick(src: List<TItem>) = src.mapNotNull { t -> idx.find(t).firstOrNull { vodKey(it) !in hidden } }
                    .filter { !(it.src == v.src && it.id == v.id) }
                val recs = pick(l.filter { it.rec })
                (if (recs.size >= 6) recs else recs + pick(l.filter { !it.rec }).take(6 - recs.size))
                    .distinctBy { vnorm(it.title) }.take(40)
            }
        }
    }
    LaunchedEffect(focSim) {
        val x = focSim ?: return@LaunchedEffect
        simInfo = VodData.cached(ctx, vodKey(x))
        if (simInfo == null || VodData.other(vodKey(x))) { delay(300); src?.let { simInfo = VodData.info(ctx, it, x) } }
    }
    // Film : distribution et titres similaires chargés tout de suite (ils sont sur la page).
    LaunchedEffect(tid, info != null) {
        if (info == null) return@LaunchedEffect
        if (tid.isBlank()) { if (cast == null) cast = emptyList(); if (sims == null) sims = emptyList(); return@LaunchedEffect }
        if (cast == null) cast = VodTmdb.cast(ctx, v.kind, tid)
    }
    // Titres similaires : en même temps que la distribution (avant : seulement après elle).
    LaunchedEffect(tid, info != null) {
        if (info == null || tid.isBlank() || sims != null) return@LaunchedEffect
        // Le classement des films du fournisseur se prépare pendant que TMDB répond.
        val idxJob = async(Dispatchers.Default) { idxHolder[0] ?: VodIndex(films).also { idxHolder[0] = it } }
        // « Recommendations » de TMDB (ce que les gens regardent ensuite) ; la liste « similar » (mots-clés,
        // souvent étrange) ne sert qu'à compléter une rangée trop courte.
        suspend fun pick(src: List<TItem>): List<Vod> { val idx = idxJob.await(); return withContext(Dispatchers.Default) {
            src.mapNotNull { t -> idx.find(t).firstOrNull { vodKey(it) !in hidden } }.filter { !(it.src == v.src && it.id == v.id) }
        } }
        val l = VodTmdb.similar(ctx, v.kind, tid) { r0 ->
            // Assez de recommandations : c'est déjà la rangée finale, elle s'affiche tout de suite et ne changera plus.
            val p = pick(r0)
            if (p.size >= 6) withContext(Dispatchers.Main) { if (sims == null) sims = p.distinctBy { vnorm(it.title) }.take(40) }
        }
        if (sims == null) {
            val recs = pick(l.filter { it.rec })
            sims = (if (recs.size >= 6) recs else recs + pick(l.filter { !it.rec }).take(6 - recs.size)).distinctBy { vnorm(it.title) }.take(40)
        }
    }
    // Fiche d'un acteur ouverte (on y revient après avoir ouvert un de ses films).
    var person by remember(v) { mutableStateOf(if (PersonBack.forKey == vodKey(v)) PersonBack.p.also { PersonBack.forKey = ""; PersonBack.p = null } else null) }
    var personIdx by remember(v) { mutableStateOf(-1) }
    var marked by remember(v) { mutableStateOf(vodKey(v) in VodPrefs.watched) }
    val ls = rememberLazyListState()
    // Chaque rangée garde sa position et sa dernière affiche choisie (Haut / Bas y reviennent, comme Netflix).
    val castRs = rememberLazyListState()
    val simRs = rememberLazyListState()
    val lastIn = remember(v) { intArrayOf(0, 0) }   // [distribution, similaires]
    // Séries : rangée des épisodes, dernier épisode choisi par saison, rafraîchissement après « saison vue ».
    // Une rangée (et sa position) par saison : passer d'une saison de 24 épisodes, défilée loin, à une saison plus courte
    // pouvait laisser la rangée sur une position qui n'existe pas dans la nouvelle saison (rangée vide sur les séries à
    // nombreuses saisons). Chaque saison garde aussi sa propre position, comme sur Netflix.
    val epRsMap = remember(v) { HashMap<Int, androidx.compose.foundation.lazy.LazyListState>() }
    val epRs = epRsMap.getOrPut(season) { androidx.compose.foundation.lazy.LazyListState() }
    val seasonRs = androidx.compose.foundation.lazy.rememberLazyListState()
    val epIdx = remember(v) { HashMap<Int, Int>() }
    // Glissement gauche / droite des épisodes et des titres similaires : le même que l'accueil.
    val epBar = remember(v, season) { BarGlide(200f) }
    val simBar = remember(v) { BarGlide(100f) }
    val epBump = remember { EdgeBump() }
    val simBump = remember { EdgeBump() }
    val dBumpPx = with(rDens) { 14.dp.toPx() }
    val epHas = remember { booleanArrayOf(false) }
    val epJob = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    var sTick by remember(v) { mutableStateOf(0) }
    // Appui long sur un épisode : petit menu (Lire / Lire depuis le début / Marquer vu ou non vu).
    var epMenu by remember(v) { mutableStateOf<Ep?>(null) }
    var epMenuIdx by remember(v) { mutableStateOf(-1) }

    val mainReq = remember(v) { FocusRequester() }
    val rowReqs = remember(v) { HashMap<String, FocusRequester>() }
    fun rq(k: String) = rowReqs.getOrPut(k) { FocusRequester() }
    rowReqs["main"] = mainReq
    // Retour du lecteur après un épisode : la sélection revient sur cet épisode.
    LaunchedEffect(d != null, tid) {
        val h = hint ?: return@LaunchedEffect
        val dd = d ?: return@LaunchedEffect
        if (hintEp.isNotEmpty()) return@LaunchedEffect
        val eps = seasons.flatMap { dd.eps[it].orEmpty() }
        var found: Ep? = if (h.season > 0 && h.ep > 0) eps.firstOrNull { it.season == h.season && it.num == h.ep } else null
        if (found == null && h.name.length >= 3) {
            val want = vnorm(h.name)
            // 1) titres d'épisodes du fournisseur ; 2) noms TMDB de chaque saison (chargés au besoin).
            found = eps.firstOrNull { vnorm(epTitle(v.title, it)) == want }
            if (found == null && tid.isNotBlank()) for (sn in seasons) {
                val m = alignSeason(dd.eps[sn].orEmpty(), meta[sn] ?: VodTmdb.season(ctx, tid, sn).also { mm -> meta = meta + (sn to mm) })
                val n = m.entries.firstOrNull { vnorm(it.value.name) == want }?.key
                    ?: m.entries.firstOrNull { val x = vnorm(it.value.name); x.length >= 4 && (x.contains(want) || want.contains(x)) }?.key
                if (n != null) { found = eps.firstOrNull { it.season == sn && it.num == n }; if (found != null) break }
            }
        }
        // 3) Titre au début de la description, ou sous-titre dans la langue de la chaîne : titres du fournisseur, puis TMDB (anglais, français, espagnol).
        if (found == null && (h.desc.isNotEmpty() || h.name.length >= 3)) {
            val want = vnorm(h.name)
            fun pick(l: List<Pair<String, String>>): Ep? {
                val id = l.filter { want.length >= 3 && vnorm(it.second) == want }.map { it.first }.distinct().singleOrNull() ?: epAtStart(h.desc, v.title, l)
                return eps.firstOrNull { it.id == id }
            }
            found = pick(eps.map { it.id to epTitle(v.title, it) })
            if (found == null && tid.isNotBlank()) {
                val base = HashMap<Int, Map<Int, EpMeta>>()
                for (part in seasons.chunked(4)) kotlinx.coroutines.coroutineScope {
                    part.map { sn -> async { sn to (meta[sn] ?: VodTmdb.season(ctx, tid, sn)) } }.forEach { val (sn, m) = it.await(); base[sn] = m }
                }
                for (lang in listOf("", "fr-FR", "es-ES")) {
                    val l = ArrayList<Pair<String, String>>()
                    for (part in seasons.chunked(4)) kotlinx.coroutines.coroutineScope {
                        part.map { sn -> async { sn to (if (lang.isEmpty()) emptyMap() else VodTmdb.names(ctx, tid, sn, lang)) } }.forEach {
                            val (sn, nm) = it.await()
                            val m = base[sn].orEmpty().mapValues { (n, x) -> if (lang.isEmpty()) x else EpMeta(x.still, x.air, x.plot, nm[n].orEmpty(), x.runtime) }
                            // Un épisode en plusieurs fichiers (versions) : le premier compte.
                            for ((n, x) in alignSeason(dd.eps[sn].orEmpty(), m)) eps.firstOrNull { it.season == sn && it.num == n }?.let { l.add(it.id to x.name) }
                        }
                    }
                    found = pick(l)
                    if (found != null) break
                }
            }
            // La sélection est déjà dans les épisodes : on ne la déplace plus.
            if (deep) return@LaunchedEffect
        }
        if (found != null) hintEp = found.id
    }
    val backEp0 = remember(v) { if (EpBack.forKey == vodKey(v)) EpBack.epId.also { EpBack.forKey = "" } else "" }
    val backEp = backEp0.ifEmpty { hintEp }
    val backSim = remember(v) { if (DetailBack.forKey == vodKey(v)) DetailBack.simIdx.also { DetailBack.forKey = "" } else -1 }
    LaunchedEffect(v) { if (backSim >= 0 || (ser && backEp.isNotEmpty())) return@LaunchedEffect; delay(150); try { mainReq.requestFocus() } catch (e: Exception) { } }
    LaunchedEffect(d != null, backEp) {
        val dd = d ?: return@LaunchedEffect
        if (!ser || backEp.isEmpty()) return@LaunchedEffect
        val e = seasons.flatMap { dd.eps[it].orEmpty() }.firstOrNull { it.id == backEp }
        if (e == null) { try { mainReq.requestFocus() } catch (ex: Exception) { }; return@LaunchedEffect }
        season = e.season
        val idx = dd.eps[e.season].orEmpty().indexOfFirst { it.id == e.id }.coerceAtLeast(0)
        epIdx[e.season] = idx
        delay(120)
        try { ls.scrollToItem(0) } catch (ex: Exception) { }
        // La rangée de LA saison de l'épisode (pas celle capturée avant le changement de saison).
        val st = epRsMap.getOrPut(e.season) { androidx.compose.foundation.lazy.LazyListState() }
        try { rowTo(st, idx, rDens, false, 20.dp) } catch (ex: Exception) { if (ex is kotlinx.coroutines.CancellationException) throw ex }
        for (k in 0 until 8) { try { rq("sep#$idx").requestFocus(); break } catch (ex: Exception) { }; delay(30) }
    }
    val scope = rememberCoroutineScope()
    // Retour depuis l'écran 2 (distribution / similaires) : sur le bouton « Cast & more like this » de l'écran 1.
    // L'écran 1 ne montre plus le début de l'écran 2 en bas (comme Netflix) : distribution et similaires y sont invisibles.
    val moreAt = if (ser) 3 else 1
    val onScreen2 by remember { derivedStateOf { ls.firstVisibleItemIndex >= moreAt } }
    // Séries (comme Netflix / Apple TV) : Retour depuis les saisons ou les épisodes remonte en haut de la page,
    // sur le bouton principal (Reprendre / Lecture) ; un 2e Retour ferme la page.
    BackHandler(enabled = ser && deep && !onScreen2 && person == null && !verOpen) {
        deep = false
        scope.launch {
            try { ls.scrollToItem(0) } catch (e: Exception) { }
            for (k in 0 until 8) { try { mainReq.requestFocus(); break } catch (e: Exception) { }; delay(16) }
        }
    }
    BackHandler(enabled = onScreen2 && person == null && !verOpen) {
        scope.launch {
            try { ls.scrollToItem(0) } catch (e: Exception) { }
            for (k in 0 until 8) { try { rq("more").requestFocus(); break } catch (e: Exception) { }; delay(16) }
        }
    }
    // Retour d'un titre ouvert depuis « More like this » : écran 2, la rangée sur cette affiche, sélection dessus.
    LaunchedEffect(sims != null) {
        val l = sims ?: return@LaunchedEffect
        if (backSim < 0) return@LaunchedEffect
        if (l.isEmpty()) { try { mainReq.requestFocus() } catch (e: Exception) { }; return@LaunchedEffect }
        val i = backSim.coerceIn(0, l.size - 1)
        lastIn[1] = i
        delay(60)
        try { ls.scrollToItem(if (ser) 3 else 1) } catch (e: Exception) { }
        try { rowTo(simRs, i, rDens, false) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
        for (k in 0 until 8) { try { rq("sim#$i").requestFocus(); break } catch (e: Exception) { }; delay(30) }
    }
    // Fiche de l'acteur refermée : la sélection revient sur sa photo.
    LaunchedEffect(person == null) {
        if (person != null || personIdx < 0) return@LaunchedEffect
        delay(150)
        try { ls.scrollToItem(if (ser) 3 else 1) } catch (e: Exception) { }
        delay(40)
        try { rq("cast#$personIdx").requestFocus() } catch (e: Exception) { try { mainReq.requestFocus() } catch (e2: Exception) { } }
    }
    fun showView(nv: String, first: String) {
        view = nv
        scope.launch { delay(180); try { rq(first).requestFocus() } catch (e: Exception) { } }
    }

    // Bouton principal
    val (mainLabel, mainAct) = if (ser) {
        val t = target
        if (t == null) Pair(if (d == null) "Loading episodes…" else "No episodes", {})
        else {
            val x = w(t)
            val lbl = if (part(x)) "Resume S${t.season} · E${t.num} · ${barDur((x!!.second - x.first).coerceAtLeast(60000L))} left"
                      else "Play S${t.season} · E${t.num}"
            Pair(lbl, { onPlayEp(v, t, !part(x)) })
        }
    } else {
        val x = Watch.get(ctx, vodRecId(v))
        if (part(x)) Pair("Resume · ${barDur((x!!.second - x.first).coerceAtLeast(60000L))} left", { onPlayMovie(v, false) })
        else Pair("Play", { onPlayMovie(v, true) })
    }
    val movieResumable = !ser && part(Watch.get(ctx, vodRecId(v)))

    Box(Modifier.fillMaxSize().background(base)) {
        // Grande image : vive seulement en haut à droite (comme la page Films), sombre derrière le texte et les boutons.
        val bd = VodPrefs.backOv[vodKey(v)] ?: if (!infoDone) "" else info?.backdrop.orEmpty().ifBlank { VodPrefs.posterOv[vodKey(v)] ?: v.icon }
        Box(Modifier.align(Alignment.TopEnd).fillMaxWidth(0.74f).fillMaxHeight(0.72f)) {
            // Nouvelle image par titre (key) : jamais l'image du titre précédent en fondu.
            if (bd.isNotBlank()) androidx.compose.runtime.key(vodKey(v)) { AsyncImage(
                model = coil.request.ImageRequest.Builder(ctx).data(bd).crossfade(300).build(),
                contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize()
            ) }
            if (Th.deep) {
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(*softStops(base, 0f, 0.68f, 0.8f))))
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(*softStops(base, 0.94f, 0.36f))))
            } else {
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to base, 0.2f to base.copy(alpha = 0.85f), 0.45f to base.copy(alpha = 0.4f), 0.7f to base.copy(alpha = 0.12f), 1f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to base.copy(alpha = 0.3f), 0.15f to base.copy(alpha = 0.1f), 0.55f to base.copy(alpha = 0.35f), 0.85f to base.copy(alpha = 0.88f), 1f to base)))
            }
        }

        val em = epMenu
        if (em != null) {
            val close = { epMenu = null }
            val eid = epRecId(v.src, em)
            val ex = remember(em.id, sTick, watchTick) { Watch.get(ctx, eid) }
            val watched = done(ex)
            val mm = metaAl[em.season]?.get(em.num)
            val nm = mm?.name?.ifBlank { null } ?: epTitle(v.title, em)
            PanelDialog("Options", close, actions = { PButton("Close", close) },
                side = PSide("Episode") { _ -> VodSideCard("", "S${em.season} · E${em.num}", nm) }) {
                item { PItem(if (part(ex)) "Resume" else "Play", "", { epMenu = null; EpBack.forKey = vodKey(v); EpBack.epId = em.id; onPlayEp(v, em, !part(ex)) }, autoFocus = true, leading = { f -> VMenuIcon("play", f) }) }
                if (part(ex) || watched) item { PItem("Play from start", "", { epMenu = null; EpBack.forKey = vodKey(v); EpBack.epId = em.id; onPlayEp(v, em, true) }, leading = { f -> VMenuIcon("restart", f) }) }
                item { PItem(if (watched) "Mark as unwatched" else "Mark as watched", "", {
                    if (watched) Watch.clear(ctx, eid) else { val du = if (em.durMs > 0L) em.durMs else 1L; Watch.set(ctx, eid, du, du) }
                    sTick++; epMenu = null
                }, leading = { f -> VMenuIcon(if (watched) "unwatched" else "watched", f) }) }
            }
        }
        // Menu de l'épisode refermé : la sélection revient sur sa carte.
        LaunchedEffect(epMenu == null) {
            if (epMenu != null || epMenuIdx < 0) return@LaunchedEffect
            delay(120)
            for (k in 0 until 6) { try { rq("sep#$epMenuIdx").requestFocus(); break } catch (e: Exception) { }; delay(30) }
        }
        if (verOpen) {
            val close = { verOpen = false }
            PanelDialog("Versions", close, actions = { PButton("Close", close) }, side = PSide(if (ser) "Series" else "Movie") { _ -> VodSideCard(v.icon, stripLeadTags(v.title), v.year) }) {
                // Langue de chaque version (d'après le pays de sa catégorie) ; celle du pays choisi en premier.
                val vs = versions.sortedBy { if (prefLang.isNotEmpty() && catLangs[it.cat] == prefLang) 0 else 1 }
                items(vs.size) { i ->
                    val x = vs[i]
                    val cur = x.src == v.src && x.id == v.id
                    val lang = catLangs[x.cat].orEmpty()
                    val tags = verLabel(x).removePrefix("Standard · ")
                    PItem((if (cur) "✓  " else "") + (if (lang.isNotEmpty()) tr(lang) + " · $tags" else verLabel(x)), catNames[x.cat].orEmpty(), {
                        verOpen = false
                        if (ser) { if (!cur) onSwitch(x) }
                        else {
                            // Film : la version choisie devient celle du film et se lance tout de suite (comme Plex).
                            // Au retour du lecteur : sa page, sur « Reprendre ».
                            VerPref.set(ctx, v, x)
                            if (!cur) onSwitch(x)
                            onPlayMovie(x, !part(Watch.get(ctx, vodRecId(x))))
                        }
                    }, autoFocus = cur)
                }
            }
        }
        var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
        LaunchedEffect(Unit) { while (true) { delay(30000); nowMs = System.currentTimeMillis() } }
        if (person != null) {
            val pp = person!!
            PersonPage(pp, v.kind, films, hidden, idxHolder, { x -> PersonBack.forKey = vodKey(v); PersonBack.p = pp; onOpen(x) }) { person = null }
        } else if (!ser) {
            // ---- Film : page d'un seul tenant (logo, infos, boutons, distribution, titres similaires) ----
            val i = info
            val director = cast.orEmpty().filter { it.role == "Director" }.take(2).joinToString(", ") { it.name }
            val starring = i?.cast?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.take(3)?.joinToString(", ").orEmpty()
            val wx = remember(v, watchTick) { Watch.get(ctx, vodRecId(v)) }
            val prog = if (part(wx)) (wx!!.first.toFloat() / wx.second).coerceIn(0f, 1f) else -1f
            // Deux écrans fixes : la page est placée AVANT de déplacer la sélection (sinon le défilement automatique s'arrête à mi-chemin).
            fun toTop() { if (ls.firstVisibleItemIndex != 0 || ls.firstVisibleItemScrollOffset != 0) scope.launch { try { ls.scrollToItem(0) } catch (e: Exception) { } } }
            // Va sur un élément d'une rangée après avoir mis la page en place : écran 1 si la distribution y tient entière, sinon écran 2.
            fun goRow(key: String, screen2: Boolean) {
                scope.launch {
                    if (screen2) { try { ls.scrollToItem(1) } catch (e: Exception) { } }
                    else {
                        try { ls.scrollToItem(0) } catch (e: Exception) { }
                        val li = ls.layoutInfo
                        val it1 = li.visibleItemsInfo.firstOrNull { it.index == 1 }
                        if (it1 == null || it1.offset + it1.size > li.viewportEndOffset) try { ls.scrollToItem(1) } catch (e: Exception) { }
                    }
                    for (k in 0 until 5) { try { rq(key).requestFocus(); break } catch (e: Exception) { }; delay(16) }
                }
            }
            // Bas pressé pendant le chargement : l'écran 2 s'ouvre dès que la distribution (ou les titres similaires) est là. Une seule pression suffit.
            // (La marge du bas = un écran : l'écran 2 peut toujours monter tout en haut ; trop courte, il s'ouvrait sans se voir.)
            var wantMore by remember(v) { mutableStateOf(false) }
            LaunchedEffect(wantMore, cast, sims) {
                if (!wantMore) return@LaunchedEffect
                if (!cast.isNullOrEmpty()) { wantMore = false; goRow("cast#${lastIn[0]}", true) }
                else if (cast != null && !sims.isNullOrEmpty()) { wantMore = false; goRow("sim#${lastIn[1]}", true) }
                else if (cast != null && sims != null) wantMore = false
            }
            androidx.compose.foundation.lazy.LazyColumn(state = ls, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp)) {
                item(key = "head") {
                    // Comme Netflix / Apple TV : logo, infos, résumé et boutons en bas à gauche ; l'image occupe le haut de l'écran.
                    // L'élément fait la hauteur de l'écran : le titre « Movies » reste en haut, le reste est poussé vers le bas.
                    // (Hauteur de l'écran, et non fillParentMaxHeight : celle-ci retire la marge du bas de la liste, 200 dp,
                    // et la rangée de boutons n'avait plus de place : elle disparaissait.)
                    val screenH = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp
                    Column(Modifier.height(screenH).fillMaxWidth().padding(start = 48.dp, top = 10.dp, end = 24.dp, bottom = 56.dp)) {
                        PillTitle("Movies", nowMs)
                        Spacer(Modifier.weight(1f))
                        TitleOrLogo(v.title, i?.logo.orEmpty(), i != null, 72.dp, 0.42f)
                        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            InfoMeta(v, i, cert)
                            // (Étiquette « Standard · AVI » / « 4K · MKV » retirée : elle est dans le choix des versions.)
                            for (b in qualityBadges(v)) {
                                Spacer(Modifier.width(8.dp))
                                Text(b, color = Th.text, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp,
                                    modifier = Modifier.padding(top = 8.dp).softEdge(RoundedCornerShape(5.dp), Th.text.copy(alpha = 0.4f)).padding(horizontal = 6.dp, vertical = 1.dp))
                            }
                        }
                        if (i != null && i.plot.isNotBlank()) Text(
                            i.plot, color = Th.text.copy(alpha = 0.9f), fontSize = 15.sp, lineHeight = 21.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 8.dp).widthIn(max = 560.dp)
                        )
                        val credits = listOfNotNull(director.ifBlank { null }?.let { tr("Director") + "  $it" }, starring.ifBlank { null }?.let { tr("Starring") + "  $it" }).joinToString("     ")
                        if (credits.isNotEmpty()) Text(credits, color = Th.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp).widthIn(max = 680.dp))
                        // Bas depuis les boutons : la dernière photo choisie dans la distribution (la 1re au début).
                        Row(Modifier.padding(top = 14.dp).onPreviewKeyEvent { ev ->
                            if (ev.type != KeyEventType.KeyDown) false
                            else if (ev.key == Key.DirectionDown) {
                                // Écran 2 toujours (la distribution n'est plus visible en bas de l'écran 1).
                                if (!cast.isNullOrEmpty()) goRow("cast#${lastIn[0]}", true) else wantMore = true
                                true
                            } else { wantMore = false; false }
                        }, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            HBtn(mainLabel, "play", mainReq, prog, onFocused = { toTop() }) { mainAct() }
                            if (movieResumable) IconBtn("From start", "restart", null, onFocused = { toTop() }) { onPlayMovie(v, true) }
                            if (trailerKey != null) IconBtn("Trailer", "trailer", trailerReq, onFocused = { toTop() }) { trailerOpen = true }
                            if (versions.size > 1) IconBtn("Versions", "list", null, badge = "${versions.size}", onFocused = { toTop() }) { verOpen = true }
                            IconBtn(if (marked) "Watched" else "Mark watched", "eye", null, onFocused = { toTop() }) {
                                val on = !marked
                                VodPrefs.setWatched(ctx, vodKey(v), on)
                                if (on) Watch.clear(ctx, vodRecId(v))
                                marked = on
                            }
                            // My List : « + My List » → « In My List » (OK de nouveau le retire), comme Netflix.
                            val inL = vodKey(v) in VodPrefs.myList
                            IconBtn(if (inL) "In My List" else "My List", if (inL) "check" else "plus", null, onFocused = { toTop() }) { VodPrefs.setMyList(ctx, vodKey(v), !inL) }
                            // L'écran 2 (distribution, titres similaires) a son propre bouton : on sait qu'il existe. Retour revient ici.
                            if (!cast.isNullOrEmpty() || !sims.isNullOrEmpty()) IconBtn("Cast & more like this", "people", rq("more"), onFocused = { toTop() }) {
                                if (!cast.isNullOrEmpty()) goRow("cast#${lastIn[0]}", true) else goRow("sim#${lastIn[1]}", true)
                            }
                        }
                    }
                }
                item(key = "cast") {
                    Column(Modifier.fillMaxWidth().graphicsLayer { alpha = if (onScreen2) 1f else 0f }.padding(top = 18.dp)) {
                        // Écran 2 : même en-tête que partout (titre + date).
                        Box(Modifier.padding(start = 48.dp, end = 24.dp, bottom = 14.dp)) { PillTitle(if (ser) "Series" else "Movies", nowMs) }
                        Text(tr("Cast & crew"), color = Th.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 48.dp))
                        // Une rangée qui tient à l'écran : 7 acteurs puis le réalisateur (8 acteurs s'il n'y en a pas).
                        val l = cast?.let { all ->
                            val actors = all.filter { !it.crew }
                            val dir = all.firstOrNull { it.crew && it.role == "Director" }
                            if (dir != null) actors.take(7) + dir else actors.take(8)
                        }
                        when {
                            l == null -> Box(Modifier.padding(start = 48.dp, top = 16.dp)) { VLoading("") }
                            l.isEmpty() -> Text(tr("No cast information found."), color = Th.sub, fontSize = 13.sp, modifier = Modifier.padding(start = 48.dp, top = 10.dp))
                            else -> Box(Modifier.fillMaxWidth()) {
                                LazyRow(state = castRs, contentPadding = PaddingValues(start = 0.dp, end = 60.dp, top = 12.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.padding(start = 40.dp).onPreviewKeyEvent { ev ->
                                        // Bas : la dernière affiche choisie dans « More like this » ; Haut : le bouton Lecture.
                                        if (ev.type != KeyEventType.KeyDown) false
                                        else if (ev.key == Key.DirectionDown && !sims.isNullOrEmpty()) { goRow("sim#${lastIn[1]}", true); true }
                                        else if (ev.key == Key.DirectionUp) {
                                            scope.launch { try { ls.scrollToItem(0) } catch (e: Exception) { }; for (k in 0 until 5) { try { mainReq.requestFocus(); break } catch (e: Exception) { }; delay(16) } }
                                            true
                                        }
                                        else false
                                    }) {
                                    items(l.size) { ci ->
                                        // La photo choisie reste à gauche ; la sélection n'avance vers la droite qu'en bout de rangée.
                                        CastCircle(l[ci], rq("cast#$ci"), {
                                            lastIn[0] = ci
                                            // La rangée tient à l'écran : elle ne défile pas.
                                        }) {
                                            // Fiche ouverte depuis la distribution : elle commence au 1er film.
                                            if (l[ci].pid.isNotBlank()) { PersonBack.avIdx.remove(l[ci].pid); personIdx = ci; person = l[ci] }
                                        }
                                    }
                                }
                                // (pas de fondu sur la distribution)
                            }
                        }
                    }
                }
                item(key = "sim") {
                    Column(Modifier.fillMaxWidth().graphicsLayer { alpha = if (onScreen2) 1f else 0f }.padding(top = 20.dp)) {
                        Text(tr("More like this"), color = Th.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 48.dp))
                        val l = sims
                        when {
                            l == null -> Box(Modifier.padding(start = 48.dp, top = 16.dp)) { VLoading("") }
                            l.isEmpty() -> Text(tr("None of the similar titles are available from your provider."), color = Th.sub, fontSize = 13.sp, modifier = Modifier.padding(start = 48.dp, top = 10.dp))
                            else -> Box(Modifier.fillMaxWidth()) {
                                LazyRow(state = simRs, contentPadding = PaddingValues(start = 8.dp, end = 200.dp, top = 14.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    modifier = Modifier.padding(start = 40.dp).onPlaced { simBar.co[0] = it }.bump(simBump).onPreviewKeyEvent { ev ->
                                        // Haut : la dernière photo choisie dans la distribution (pas celle juste au-dessus).
                                        if (simBar.key(ev, lastIn[1], l.lastIndex) { simBump.hit(scope, dBumpPx) }) true
                                        else if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp && !cast.isNullOrEmpty()) { goRow("cast#${lastIn[0]}", true); true }
                                        else if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown) true
                                        else false
                                    }) {
                                    items(l.size, key = { vodKey(l[it]) }) { si ->
                                        val x = l[si]
                                        VCard(x, null, rq("sim#$si"), {}, {
                                            lastIn[1] = si
                                            simBar.go(scope, simRs, rowTarget(simRs, si, rDens), cards = true)
                                        }, own = ownBarScroll(simBar)) { DetailBack.forKey = vodKey(v); DetailBack.simIdx = si; onOpen(x) }
                                    }
                                }
                                EdgeFade(Modifier.matchParentSize(), base)
                            }
                        }
                    }
                }
            }
        } else {
            // ---- Série : même page que les films (comme Netflix) : infos + boutons, saisons, épisodes ; écran 2 : distribution, similaires ----
            val i = info
            val eps = d?.eps?.get(season).orEmpty()
            val seasonDone = eps.isNotEmpty() && eps.all { done(w(it)) }
            val tx = remember(target?.id, watchTick, sTick) { target?.let { w(it) } }
            val prog = if (part(tx)) (tx!!.first.toFloat() / tx.second).coerceIn(0f, 1f) else -1f
            // Deux écrans fixes : page placée avant de déplacer la sélection.
            fun go(key: String, item: Int) {
                scope.launch {
                    try { ls.scrollToItem(item) } catch (e: Exception) { }
                    for (k in 0 until 6) { try { rq(key).requestFocus(); break } catch (e: Exception) { }; delay(16) }
                }
            }
            // Épisode de départ d'une saison jamais parcourue : celui à reprendre s'il y est, sinon le premier pas vu.
            fun defIdx(sn: Int): Int {
                val l = d?.eps?.get(sn).orEmpty()
                val t = l.indexOfFirst { it.id == target?.id }
                if (t >= 0) return t
                val u = l.indexOfFirst { !done(w(it)) }
                return if (u >= 0) u else 0
            }
            fun epKey(): String {
                val l = d?.eps?.get(season).orEmpty()
                val idx = epIdx[season] ?: defIdx(season)
                return "sep#${idx.coerceIn(0, (l.size - 1).coerceAtLeast(0))}"
            }
            // Changer de saison : la rangée se place sur l'épisode mémorisé de cette saison (comme Netflix),
            // sinon sur celui à reprendre / le premier pas vu ; une saison déjà parcourue retrouve sa position.
            LaunchedEffect(season, d != null) {
                val l = d?.eps?.get(season).orEmpty()
                if (l.isEmpty()) return@LaunchedEffect
                delay(16)
                try { rowTo(epRs, (epIdx[season] ?: defIdx(season)).coerceIn(0, l.size - 1), rDens, false, 20.dp) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
            }
            // Vers les épisodes : la rangée est d'abord amenée sur l'épisode (après un changement de saison elle
            // pouvait être restée plus loin : l'épisode visé n'existait pas encore et Bas ne faisait rien).
            // Barre des saisons : la saison choisie est toujours à l'écran (un peu en retrait du bord gauche).
            fun seasonInView(animate: Boolean) {
                val si = seasons.indexOf(season)
                if (si < 0) return
                val li = seasonRs.layoutInfo
                val it0 = li.visibleItemsInfo.firstOrNull { it.index == si }
                val ok = it0 != null && it0.offset >= li.viewportStartOffset && it0.offset + it0.size <= li.viewportEndOffset
                if (!ok) scope.launch { try { if (animate) seasonRs.animateScrollToItem((si - 1).coerceAtLeast(0)) else seasonRs.scrollToItem((si - 1).coerceAtLeast(0)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } }
            }
            // Bas depuis les boutons / Haut depuis les épisodes : d'abord la barre amène la saison choisie, puis elle est sélectionnée
            // (avec beaucoup de saisons, la saison 10 était hors de l'écran et rien ne se passait).
            fun goSeason() {
                val si = seasons.indexOf(season)
                scope.launch {
                    try { ls.scrollToItem(0) } catch (e: Exception) { }
                    if (si >= 0 && seasonRs.layoutInfo.visibleItemsInfo.none { it.index == si }) {
                        try { seasonRs.scrollToItem((si - 1).coerceAtLeast(0)) } catch (e: Exception) { }
                    }
                    for (k2 in 0 until 8) { try { rq("season#$season").requestFocus(); break } catch (e: Exception) { }; delay(16) }
                }
            }
            LaunchedEffect(season, seasons.size) { seasonInView(false) }
            fun goEp() {
                val k = epKey()
                val ix = k.substringAfter("#").toIntOrNull() ?: 0
                scope.launch {
                    try { ls.scrollToItem(0) } catch (e: Exception) { }
                    try { rowTo(epRs, ix, rDens, false, 20.dp) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                    for (k2 in 0 until 8) { try { rq(k).requestFocus(); break } catch (e: Exception) { }; delay(16) }
                }
            }
            androidx.compose.foundation.lazy.LazyColumn(state = ls, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp)) {
                item(key = "head") {
                    Column(Modifier.fillMaxWidth().padding(start = 48.dp, top = 10.dp, end = 24.dp)) {
                        PillTitle("Series", nowMs)
                        Spacer(Modifier.height(6.dp))
                        TitleOrLogo(v.title, i?.logo.orEmpty(), i != null, 50.dp, 0.42f)
                        // Nombre d'épisodes disponibles (hors bonus), comparé à ceux déjà diffusés.
                        InfoMeta(v, i, cert, have = d?.eps?.entries?.sumOf { if (it.key > 0) it.value.size else 0 } ?: 0)
                        // Comme Apple TV : une ligne dorée « S1 · E5 · titre » + durée, puis 2 lignes de résumé.
                        // Épisode sélectionné (ou à reprendre) : son résumé ; sinon « Next: S1 · E1 · … » et le résumé de la série.
                        // Hauteurs fixes : rien ne saute ; la page tient en un écran avec la rangée d'épisodes.
                        val fe = focEp ?: (if (part(tx)) target else null)
                        val le = fe ?: target
                        val lm = le?.let { metaAl[it.season]?.get(it.num) }
                        val lx = remember(le?.id, watchTick, sTick) { le?.let { w(it) } }
                        Row(Modifier.padding(top = 12.dp).widthIn(max = 680.dp).height(22.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (le != null) {
                                Text(
                                    (if (fe == null) nextWord() + (if (Lang.code == "en") ": " else " · ") else "") + "S${le.season} · E${le.num} · " + (lm?.name?.ifBlank { null } ?: le.title.ifBlank { tr("Episode") + " ${le.num}" }),
                                    color = Th.sel, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                // Date de diffusion (TMDB), comme Apple TV / Plex : « Oct 3, 2024 » ; pas encore diffusé : « Airs Dec 12, 2026 ».
                                val air = lm?.air.orEmpty().take(10)
                                val airTxt = if (air.length == 10) (if (air > java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())) tr("Airs") + " " else "") + airLabel(air) else null
                                val durTxt = listOfNotNull(
                                    if (le.durMs > 0L) durLabel(le.durMs) else null,
                                    airTxt,
                                    if (part(lx)) "${barDur((lx!!.second - lx.first).coerceAtLeast(60000L))} left" else if (done(lx)) "Watched" else null
                                ).joinToString(" · ")
                                if (durTxt.isNotBlank()) Text("  ·  " + tr(durTxt), color = Th.sub, fontSize = 13.sp, maxLines = 1, softWrap = false)
                            }
                        }
                        val plot = if (fe != null) (lm?.plot?.ifBlank { null } ?: fe.plot) else i?.plot.orEmpty()
                        Text(plot.ifBlank { " " }, color = Th.text.copy(alpha = 0.88f), fontSize = 14.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp).widthIn(max = 640.dp).height(40.dp))
                        Row(Modifier.padding(top = 12.dp).onPreviewKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown && seasons.isNotEmpty()) { goSeason(); true } else false
                        }, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            HBtn(mainLabel, "play", mainReq, prog, onFocused = { focEp = null; deep = false; if (ls.firstVisibleItemIndex != 0) scope.launch { try { ls.scrollToItem(0) } catch (e: Exception) { } } }) { EpBack.forKey = vodKey(v); EpBack.epId = target?.id.orEmpty(); mainAct() }
                            val first = all.firstOrNull()
                            if (first != null && target != null && first.id != target.id)
                                IconBtn("Play from S${first.season} · E${first.num}", "restart", null, onFocused = { focEp = null; deep = false }) { EpBack.forKey = vodKey(v); EpBack.epId = first.id; onPlayEp(v, first, true) }
                            if (trailerKey != null) IconBtn("Trailer", "trailer", trailerReq, onFocused = { focEp = null; deep = false }) { trailerOpen = true }
                            if (eps.isNotEmpty()) IconBtn(if (seasonDone) "Season watched" else "Mark season watched", "eye", null, onFocused = { focEp = null; deep = false }) {
                                for (e in eps) {
                                    val id = epRecId(v.src, e)
                                    if (seasonDone) Watch.clear(ctx, id) else { val du = if (e.durMs > 0L) e.durMs else 1L; Watch.set(ctx, id, du, du) }
                                }
                                sTick++
                            }
                            // Versions de la série (VF, VOSTFR, 4K…, autre catégorie du fournisseur) : comme pour les films.
                            if (versions.size > 1) IconBtn("Versions", "list", null, badge = "${versions.size}", onFocused = { focEp = null; deep = false }) { verOpen = true }
                            val inL = vodKey(v) in VodPrefs.myList
                            IconBtn(if (inL) "In My List" else "My List", if (inL) "check" else "plus", null, onFocused = { focEp = null; deep = false }) { VodPrefs.setMyList(ctx, vodKey(v), !inL) }
                            // Écran 2 (distribution, séries similaires) : son propre bouton ; Retour revient ici.
                            if (!cast.isNullOrEmpty() || !sims.isNullOrEmpty()) IconBtn("Cast & more like this", "people", rq("more"), onFocused = { focEp = null; deep = false }) {
                                if (!cast.isNullOrEmpty()) go("cast#${lastIn[0]}", 3) else go("sim#${lastIn[1]}", 3)
                            }
                        }
                    }
                }
                // Saisons : la saison sélectionnée montre ses épisodes juste dessous.
                item(key = "seasons") {
                    // Largeur de l'écran : le nombre d'épisodes reste toujours visible à droite, même avec beaucoup de saisons.
                    if (seasons.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(start = 44.dp, top = 16.dp).onPreviewKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown) false
                        else if (ev.key == Key.DirectionDown && eps.isNotEmpty()) { goEp(); true }
                        else if (ev.key == Key.DirectionUp) { go("main", 0); true }
                        else false
                    }) {
                        // La barre des saisons prend la place restante (et défile) : le nombre d'épisodes garde toujours sa place.
                        PillBar(Modifier.weight(1f, fill = false)) {
                            LazyRow(state = seasonRs) {
                                items(seasons.size) { si ->
                                    val sn = seasons[si]
                                    val allDone = remember(d, sn, watchTick, sTick) { d?.eps?.get(sn).orEmpty().let { l -> l.isNotEmpty() && l.all { done(w(it)) } } }
                                    var pf by remember { mutableStateOf(false) }
                                    Box(
                                        Modifier.padding(horizontal = 2.dp).focusRequester(rq("season#$sn"))
                                            .onFocusChanged { pf = it.isFocused; if (it.isFocused) { focEp = null; deep = true; if (season != sn) season = sn } }
                                            .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { if (eps.isNotEmpty()) goEp() }
                                    ) { PillTab((if (allDone) "✓ " else "") + tr("Season $sn"), sn == season, pf, hPad = 11.dp, compact = true) }
                                }
                            }
                        }
                        // Nombre d'épisodes de la saison, à côté des saisons.
                        // Une seule ligne : sans place (beaucoup de saisons), le texte se repliait lettre par lettre
                        // et devenait très haut, ce qui poussait la rangée d'épisodes hors de l'écran.
                        if (eps.isNotEmpty()) Text(if (eps.size == 1) "1 episode" else "${eps.size} episodes", color = Th.sub, fontSize = 13.sp, maxLines = 1, softWrap = false, modifier = Modifier.align(Alignment.CenterVertically).padding(start = 14.dp, end = 24.dp))
                    }
                }
                item(key = "eps") {
                    Box(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        if (d == null) Box(Modifier.padding(start = 48.dp, top = 30.dp)) { VLoading("") }
                        else LazyRow(state = epRs, contentPadding = PaddingValues(start = 8.dp, end = 200.dp, top = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(20.dp),
                            modifier = Modifier.padding(start = 40.dp).onPlaced { epBar.co[0] = it }.onFocusChanged { epHas[0] = it.hasFocus }.bump(epBump).onPreviewKeyEvent { ev ->
                                if (ev.type != KeyEventType.KeyDown) false
                                else if (epBar.key(ev, epIdx[season] ?: defIdx(season), eps.lastIndex) { epBump.hit(scope, dBumpPx) }) true
                                else if (ev.key == Key.DirectionUp) { goSeason(); true }
                                else if (ev.key == Key.DirectionDown && !cast.isNullOrEmpty()) { go("cast#${lastIn[0]}", 3); true }
                                else if (ev.key == Key.DirectionDown && !sims.isNullOrEmpty()) { go("sim#${lastIn[1]}", 3); true }
                                else ev.key == Key.DirectionDown
                            }) {
                            items(eps.size, key = { eps[it].id }) { ei ->
                                val e = eps[ei]
                                val x = remember(e.id, watchTick, sTick) { w(e) }
                                val m = metaAl[season]?.get(e.num)
                                EpCard(e, m?.name?.ifBlank { null } ?: e.title, m?.still?.ifBlank { null } ?: sharpImg(e.img), x, rq("sep#$ei"),
                                    onFocused = {
                                        epIdx[season] = ei; deep = true
                                        // Touche maintenue : les détails de l'épisode attendent l'arrêt (sinon ceux de chaque épisode défilaient).
                                        epJob[0]?.cancel()
                                        if (epBar.holding) epJob[0] = scope.launch { delay(300); if (epHas[0]) focEp = e }
                                        else focEp = e
                                        if (ls.firstVisibleItemIndex != 0) scope.launch { try { ls.scrollToItem(0) } catch (ex: Exception) { } }
                                        epBar.go(scope, epRs, rowTarget(epRs, ei, rDens, 20.dp), cards = true)
                                    },
                                    own = ownBarScroll(epBar),
                                    onLong = { epMenuIdx = ei; epMenu = e },
                                    isNew = isRecentAir(m?.air)) { EpBack.forKey = vodKey(v); EpBack.epId = e.id; onPlayEp(v, e, !part(x)) }
                            }
                        }
                    }
                }
                item(key = "cast") {
                    Column(Modifier.fillMaxWidth().graphicsLayer { alpha = if (onScreen2) 1f else 0f }.padding(top = 18.dp)) {
                        // Écran 2 : même en-tête que partout (titre + date).
                        Box(Modifier.padding(start = 48.dp, end = 24.dp, bottom = 14.dp)) { PillTitle(if (ser) "Series" else "Movies", nowMs) }
                        Text(tr("Cast & crew"), color = Th.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 48.dp))
                        // 7 acteurs puis le créateur (8 acteurs s'il n'y en a pas) : la rangée tient à l'écran.
                        val l = cast?.let { a ->
                            val actors = a.filter { !it.crew }
                            val cr = a.firstOrNull { it.crew && (it.role == "Creator" || it.role == "Director") }
                            if (cr != null) actors.take(7) + cr else actors.take(8)
                        }
                        when {
                            l == null -> Box(Modifier.padding(start = 48.dp, top = 16.dp)) { VLoading("") }
                            l.isEmpty() -> Text(tr("No cast information found."), color = Th.sub, fontSize = 13.sp, modifier = Modifier.padding(start = 48.dp, top = 10.dp))
                            else -> LazyRow(state = castRs, contentPadding = PaddingValues(start = 0.dp, end = 60.dp, top = 12.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(start = 40.dp).onPreviewKeyEvent { ev ->
                                    if (ev.type != KeyEventType.KeyDown) false
                                    else if (ev.key == Key.DirectionDown && !sims.isNullOrEmpty()) { go("sim#${lastIn[1]}", 3); true }
                                    else if (ev.key == Key.DirectionUp && eps.isNotEmpty()) { goEp(); true }
                                    else if (ev.key == Key.DirectionUp) { go("main", 0); true }
                                    else ev.key == Key.DirectionDown
                                }) {
                                items(l.size) { ci ->
                                    CastCircle(l[ci], rq("cast#$ci"), { lastIn[0] = ci; focEp = null }) {
                                        if (l[ci].pid.isNotBlank()) { PersonBack.avIdx.remove(l[ci].pid); personIdx = ci; person = l[ci] }
                                    }
                                }
                            }
                        }
                    }
                }
                item(key = "sim") {
                    Column(Modifier.fillMaxWidth().graphicsLayer { alpha = if (onScreen2) 1f else 0f }.padding(top = 20.dp)) {
                        Text(tr("More like this"), color = Th.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 48.dp))
                        val l = sims
                        when {
                            l == null -> Box(Modifier.padding(start = 48.dp, top = 16.dp)) { VLoading("") }
                            l.isEmpty() -> Text(tr("None of the similar series are available from your provider."), color = Th.sub, fontSize = 13.sp, modifier = Modifier.padding(start = 48.dp, top = 10.dp))
                            else -> Box(Modifier.fillMaxWidth()) {
                                LazyRow(state = simRs, contentPadding = PaddingValues(start = 8.dp, end = 200.dp, top = 14.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    modifier = Modifier.padding(start = 40.dp).onPlaced { simBar.co[0] = it }.bump(simBump).onPreviewKeyEvent { ev ->
                                        if (ev.type != KeyEventType.KeyDown) false
                                        else if (simBar.key(ev, lastIn[1], l.lastIndex) { simBump.hit(scope, dBumpPx) }) true
                                        else if (ev.key == Key.DirectionUp && !cast.isNullOrEmpty()) { go("cast#${lastIn[0]}", 3); true }
                                        else if (ev.key == Key.DirectionUp && eps.isNotEmpty()) { goEp(); true }
                                        else ev.key == Key.DirectionDown
                                    }) {
                                    items(l.size, key = { vodKey(l[it]) }) { si ->
                                        val x = l[si]
                                        VCard(x, null, rq("sim#$si"), {}, {
                                            lastIn[1] = si; focEp = null
                                            simBar.go(scope, simRs, rowTarget(simRs, si, rDens), cards = true)
                                        }, own = ownBarScroll(simBar)) { DetailBack.forKey = vodKey(v); DetailBack.simIdx = si; onOpen(x) }
                                    }
                                }
                                EdgeFade(Modifier.matchParentSize(), base)
                            }
                        }
                    }
                }
            }
        }
        // Bande-annonce : dessinée en dernier (au-dessus de toute la page), plein écran.
        trailerKey?.let { k -> if (trailerOpen) Box(Modifier.fillMaxSize().zIndex(50f)) { TrailerPlayer(k) { trailerOpen = false } } }
    }
}

// Ligne d'infos : ★ note · année · genre · durée (film) / état · saisons · épisodes (série)
@Composable
private fun InfoMeta(v: Vod, i: VodInfo?, cert: String = "", have: Int? = null) {
    // have (page d'une série) : épisodes disponibles chez le fournisseur (0 = liste pas encore chargée). S'il en manque par rapport aux
    // épisodes déjà diffusés, on le voit : « 38 of 40 episodes ».
    val aired = i?.eps ?: 0
    val got = have ?: 0
    val epTxt = when {
        got > 0 && aired > got -> "$got of $aired episodes"
        maxOf(got, aired) == 1 -> "1 episode"
        maxOf(got, aired) > 0 -> "${maxOf(got, aired)} episodes"
        else -> null
    }
    val rating = (i?.rating ?: v.rating).replace(',', '.').toDoubleOrNull()?.let { if (it > 0) "%.1f".format(it) else "" } ?: ""
    val parts = if (v.kind == "series") listOfNotNull(
        i?.status?.ifBlank { null }, i?.seasons?.let { if (it > 0) (if (it == 1) "1 season" else "$it seasons") else null },
        epTxt, (i?.year ?: v.year).ifBlank { null }, firstGenre(i?.genre)
    ) else listOfNotNull((i?.year ?: v.year).ifBlank { null }, firstGenre(i?.genre), i?.durMs?.let { durLabel(it) }?.ifBlank { null })
    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        // Note IMDb / RT (ou TMDB) à la place de celle du fournisseur.
        ScoreChips(v.kind == "series", i?.tmdbId.orEmpty())
        Text(tr(parts.joinToString(" · ")), color = Th.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        // Âge conseillé : petit cadre (comme Netflix / Apple TV).
        if (cert.isNotBlank()) {
            Spacer(Modifier.width(10.dp))
            Text(
                cert, color = Th.text, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                modifier = Modifier.softEdge(RoundedCornerShape(4.dp), Th.text.copy(alpha = 0.6f)).padding(horizontal = 6.dp, vertical = 1.dp)
            )
        }
    }
}

// Image du fournisseur souvent en petite taille : si elle vient de TMDB, on prend la version 780 px.
// Épisodes déjà diffusés d'une série (TMDB). Le total de TMDB compte aussi ceux d'une saison annoncée et pas encore diffusée.
private fun airedEps(m: JSONObject): Int {
    val total = m.optInt("number_of_episodes", 0)
    val last = m.optJSONObject("last_episode_to_air") ?: return total
    val sn = last.optInt("season_number", 0); val en = last.optInt("episode_number", 0)
    val l = m.optJSONArray("seasons") ?: return total
    if (sn <= 0 || en <= 0) return total
    var before = 0
    for (k in 0 until l.length()) { val o = l.optJSONObject(k) ?: continue; if (o.optInt("season_number", 0) in 1 until sn) before += o.optInt("episode_count", 0) }
    return (before + en).let { if (total > 0) minOf(it, total) else it }
}
private val RX_TMDB_SIZE = Regex("(image\\.tmdb\\.org/t/p/)(w\\d+|original)/")
private fun sharpImg(u: String): String = if (u.contains("image.tmdb.org")) RX_TMDB_SIZE.replace(u) { it.groupValues[1] + "w780/" } else u

// Sélection des boutons : Original = cadre verre + fond clair transparent, texte blanc ; Contraste élevé = blanc plein.
private fun btnBg(f: Boolean): Color = if (f) (if (Th.solidFocus) Th.focusBg else if (Th.light) Color(0x18000000) else Color(0x26FFFFFF))
                                     else Th.text.copy(alpha = 0.08f)
private fun btnInk(f: Boolean): Color = if (f && Th.solidFocus) Th.focusText else Th.text

// Nom court d'une version : qualité et langue lues dans le nom du fournisseur (ex. « 4K · VOSTFR »), sinon « Standard ».
private val RX_VTAGS = Regex("\\b(4K|UHD|2160P?|FHD|1080P?|HD|720P?|SD|HDR|DV|VOSTFR|VOST|VFF|VFQ|VFI|VF|VO|MULTI|DUAL|SUB|ESP|LAT|CAST|ENG|FRENCH|TRUEFRENCH)\\b", RegexOption.IGNORE_CASE)
private fun verLabel(v: Vod): String {
    val tags = RX_VTAGS.findAll(v.name).map { it.value.uppercase().replace("2160P", "4K").replace("2160", "4K").replace("UHD", "4K") }.distinct().toList()
    return (if (tags.isEmpty()) "Standard" else tags.joinToString(" · ")) + " · " + v.ext.uppercase()
}

// Fin de rangée (comme Netflix / l'accueil) : l'affiche choisie se cale à gauche tant que la suite existe ;
// quand la fin est visible, la rangée s'arrête (sur une affiche entière) et c'est la sélection qui avance.
// Plus d'écran vide avec une seule affiche au bout.
private fun rowTarget(st: androidx.compose.foundation.lazy.LazyListState, i: Int, dens: androidx.compose.ui.unit.Density, gapDp: androidx.compose.ui.unit.Dp = 14.dp): Int {
    val li = st.layoutInfo
    val first = li.visibleItemsInfo.firstOrNull() ?: return i
    val gap = with(dens) { gapDp.toPx() }
    val step = first.size + gap
    if (step <= 1f) return i
    val avail = li.viewportSize.width - li.beforeContentPadding
    val k = ((avail + gap) / step).toInt().coerceAtLeast(1)
    return minOf(i, (li.totalItemsCount - k).coerceAtLeast(0))
}
private suspend fun rowTo(st: androidx.compose.foundation.lazy.LazyListState, i: Int, dens: androidx.compose.ui.unit.Density, animate: Boolean = true, gapDp: androidx.compose.ui.unit.Dp = 14.dp) {
    if (st.layoutInfo.visibleItemsInfo.isEmpty()) { st.scrollToItem(i); kotlinx.coroutines.delay(16) }
    val t = rowTarget(st, i, dens, gapDp)
    if (animate) st.animateScrollToItem(t) else st.scrollToItem(t)
}

// ---- Doublons : même film en plusieurs versions ou catégories (VF, VOSTFR, 4K, Netflix + Action…) ----
// Même numéro TMDB, ou même titre nettoyé + même année : une seule affiche (la première, donc la plus récente / la mieux classée).
// Une version sans année est rangée avec celle du même titre qui en a une.
private fun dedupe(l: List<Vod>): List<Vod> {
    val seen = HashSet<String>()
    val noYear = HashSet<String>()
    val withYear = HashSet<String>()
    for (v in l) if (v.year.isNotBlank()) withYear.add(vnorm(v.title))
    val out = ArrayList<Vod>(l.size)
    for (v in l) {
        val t = vnorm(v.title)
        val keys = buildList {
            if (v.tmdb.isNotBlank() && v.tmdb != "0") add("id:" + v.tmdb)
            add(if (v.year.isNotBlank() || t !in withYear) "t:$t|${v.year}" else "t:$t|*")
            if (v.year.isNotBlank()) add("t:$t|*")
        }
        if (keys.any { it in seen && !(it.endsWith("|*") && v.year.isNotBlank()) }) continue
        if (v.year.isNotBlank() && t in noYear) continue      // déjà vu sans année
        if (v.year.isBlank()) noYear.add(t)
        seen.addAll(keys)
        out.add(v)
    }
    return out
}

// ---- Recherche tolérante : mots dans n'importe quel ordre, début de mot suffit, articles ignorés, une faute de frappe permise ----
private val STOP_W = setOf("the", "a", "an", "la", "le", "les", "l", "el", "los", "las", "lo", "un", "une", "des", "de", "du", "del", "of", "y", "et", "and", "o", "os", "as", "der", "die", "das")
private val RX_WSPLIT = Regex("[^a-z0-9]+")
private fun sWords(s: String): List<String> =
    RX_WSPLIT.split(RX_MARKS.replace(java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD), ""))
        .filter { it.isNotEmpty() && it !in STOP_W }
// Une lettre de différence au plus (ajout, oubli ou erreur).
private fun near1(a: String, b: String): Boolean {
    if (kotlin.math.abs(a.length - b.length) > 1) return false
    var i = 0; var j = 0; var d = 0
    while (i < a.length && j < b.length) {
        if (a[i] == b[j]) { i++; j++; continue }
        if (++d > 1) return false
        when { a.length > b.length -> i++; a.length < b.length -> j++; else -> { i++; j++ } }
    }
    return d + (a.length - i) + (b.length - j) <= 1
}
// La recherche correspond-elle à l'un des titres de ce film (anglais, français, espagnol, original) ?
internal fun altHit(q: String, titles: Collection<String>): Boolean {
    val qw = sWords(q)
    return qw.isNotEmpty() && titles.any { sScore(qw, sWords(it)) >= 0 }
}

// Autres titres d'un film (TMDB) : « Hateful Eight » trouve « Les Huit Salopards », et l'inverse. Une recherche en trois langues,
// gardée en mémoire ; seuls les titres présents dans la liste du fournisseur sont montrés (VodIndex).
private object AltTitles {
    var busy by mutableStateOf(false)
    private val c = HashMap<String, List<TItem>>()
    suspend fun find(ctx: android.content.Context, q: String, ser: Boolean): List<TItem> = withContext(Dispatchers.IO) {
        val w = q.trim().lowercase()
        val key = Tmdb.key(ctx)
        if (key.isBlank() || w.length < 3) return@withContext emptyList()
        val k = "$ser|$w"
        synchronized(c) { c[k] }?.let { return@withContext it }
        val got = listOf("en-US", "fr-FR", "es-ES").map { lang ->
            async {
                try { VodData.tmdbGet(key, "search/${if (ser) "tv" else "movie"}?include_adult=false&language=$lang&query=" + URLEncoder.encode(w, "UTF-8"))?.optJSONArray("results") }
                catch (e: Exception) { null }
            }
        }.awaitAll()
        val all = LinkedHashMap<String, MutableList<TItem>>()
        for (a in got) if (a != null) for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val t = if (ser) TItem(o.optString("id"), o.optString("name"), o.optString("original_name"), o.optString("first_air_date").take(4))
                    else TItem(o.optString("id"), o.optString("title"), o.optString("original_title"), o.optString("release_date").take(4))
            if (t.id.isNotBlank() && t.title.isNotBlank()) all.getOrPut(t.id) { ArrayList() }.add(t)
        }
        val out = all.values.filter { l -> altHit(w, l.flatMap { listOf(it.title, it.orig) }) }.flatten()
        if (got.all { it != null }) synchronized(c) { if (c.size > 200) c.clear(); c[k] = out }
        out
    }
}

// Score d'un titre (mots tw) pour la recherche (mots qw) ; -1 = pas trouvé.
private fun sScore(qw: List<String>, tw: List<String>): Int {
    if (tw.isEmpty()) return -1
    var sc = 0
    for ((n, q) in qw.withIndex()) {
        val last = n == qw.lastIndex              // le dernier mot peut être en cours de frappe
        var best = -1
        for (t in tw) {
            val v = when {
                t == q -> 4
                t.startsWith(q) -> if (last) 3 else 2
                q.length >= 4 && (near1(q, t) || (t.length > q.length && near1(q, t.take(q.length)))) -> 1
                q.length >= 3 && t.contains(q) -> 1
                else -> -1
            }
            if (v > best) best = v
        }
        if (best < 0) return -1
        sc += best
    }
    if (tw.first().startsWith(qw.first())) sc += 3     // titre qui commence par le premier mot : en tête
    return sc
}

// Premier genre seulement ("Action & Adventure / Sci-Fi" → "Action & Adventure").
private fun firstGenre(g: String?): String? = g?.split(',', '/')?.firstOrNull()?.trim()?.ifBlank { null }
// « Thriller · Drama » : les deux premiers genres (2e ligne de l'âge au lancement quand TMDB n'a pas de raisons).
private fun twoGenres(g: String?): String = g?.split(',', '/')?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct()?.take(2)?.joinToString(" · ").orEmpty()

// "2026-11-18" → "Nov 18, 2026"
// Diffusé ces 7 derniers jours (date TMDB « 2026-12-03 »), pas dans le futur.
private fun isRecentAir(air: String?): Boolean {
    val a = air.orEmpty().take(10)
    if (a.length != 10) return false
    return try {
        val t = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(a)!!.time
        val now = System.currentTimeMillis()
        t <= now && now - t <= 7L * 24 * 3600 * 1000
    } catch (e: Exception) { false }
}

private fun airLabel(s: String): String = try {
    java.text.SimpleDateFormat(if (Lang.code == "en") "MMM d, yyyy" else "d MMM yyyy", Lang.loc).format(java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(s)!!)
} catch (e: Exception) { s }

// Bouton de la page de détail : icône + texte à gauche, sélection verre (comme les panneaux).
@Composable
private fun DBtn(label: String, icon: String, req: FocusRequester?, onFocused: () -> Unit, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sh = RoundedCornerShape(12.dp)
    val ink = btnInk(f)
    Row(
        Modifier.fillMaxWidth().then(if (req != null) Modifier.focusRequester(req) else Modifier)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocused() }
            .clip(sh).background(btnBg(f)).cloth(f, true)
            .then(if (f) Modifier.glassFrame(sh, width = 2.dp) else Modifier.glassEdge(sh))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        DIcon(icon, ink)
        Spacer(Modifier.width(12.dp))
        Text(tr(label), color = ink, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// Petites icônes au trait des boutons : play, restart, list, people, grid.
@Composable
private fun DIcon(kind: String, col: Color) {
    androidx.compose.foundation.Canvas(Modifier.size(16.dp)) {
        val w = size.width
        val sw = 1.8.dp.toPx()
        val st = androidx.compose.ui.graphics.drawscope.Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        fun ln(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(col, androidx.compose.ui.geometry.Offset(w * x1, w * y1), androidx.compose.ui.geometry.Offset(w * x2, w * y2), sw, androidx.compose.ui.graphics.StrokeCap.Round)
        when (kind) {
            "play" -> drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(w * 0.22f, w * 0.1f); lineTo(w * 0.9f, w * 0.5f); lineTo(w * 0.22f, w * 0.9f); close() }, col)
            "restart" -> {
                drawArc(col, -60f, 300f, false, androidx.compose.ui.geometry.Offset(w * 0.12f, w * 0.12f), androidx.compose.ui.geometry.Size(w * 0.76f, w * 0.76f), style = st)
                ln(0.72f, 0.06f, 0.72f, 0.28f); ln(0.72f, 0.28f, 0.5f, 0.28f)
            }
            "list" -> { ln(0.1f, 0.22f, 0.9f, 0.22f); ln(0.1f, 0.5f, 0.9f, 0.5f); ln(0.1f, 0.78f, 0.9f, 0.78f) }
            "eye" -> {
                drawOval(col, androidx.compose.ui.geometry.Offset(w * 0.04f, w * 0.24f), androidx.compose.ui.geometry.Size(w * 0.92f, w * 0.52f), style = st)
                drawCircle(col, w * 0.12f, androidx.compose.ui.geometry.Offset(w * 0.5f, w * 0.5f))
            }
            "trailer" -> {
                // Pellicule avec un petit triangle "lecture"
                drawRoundRect(col, androidx.compose.ui.geometry.Offset(w * 0.06f, w * 0.2f), androidx.compose.ui.geometry.Size(w * 0.88f, w * 0.6f), cornerR(w * 0.1f), style = st)
                drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(w * 0.42f, w * 0.36f); lineTo(w * 0.64f, w * 0.5f); lineTo(w * 0.42f, w * 0.64f); close() }, col)
            }
            "plus" -> { ln(0.5f, 0.12f, 0.5f, 0.88f); ln(0.12f, 0.5f, 0.88f, 0.5f) }
            "check" -> { ln(0.12f, 0.52f, 0.4f, 0.8f); ln(0.4f, 0.8f, 0.9f, 0.22f) }
            "people" -> {
                drawCircle(col, w * 0.17f, androidx.compose.ui.geometry.Offset(w * 0.5f, w * 0.3f), style = st)
                drawArc(col, 180f, 180f, false, androidx.compose.ui.geometry.Offset(w * 0.16f, w * 0.58f), androidx.compose.ui.geometry.Size(w * 0.68f, w * 0.6f), style = st)
            }
            else -> {
                val r = cornerR(w * 0.06f)
                for ((x, y) in listOf(0.08f to 0.08f, 0.56f to 0.08f, 0.08f to 0.56f, 0.56f to 0.56f))
                    drawRoundRect(col, androidx.compose.ui.geometry.Offset(w * x, w * y), androidx.compose.ui.geometry.Size(w * 0.36f, w * 0.36f), r, style = st)
            }
        }
    }
}

// Épisode (comme la maquette) : image 16:9, badge « E5 » en haut à gauche, ✓ en haut à droite si vu,
// titre sur l'image (dégradé sombre en bas) et barre de progression dorée.
@Composable
private fun EpCard(e: Ep, title: String, img: String, w: Triple<Long, Long, Long>?, req: FocusRequester, onFocused: () -> Unit, onLong: () -> Unit, isNew: Boolean = false, own: Modifier = Modifier, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val fired = remember { booleanArrayOf(true) }
    // Agrandissement depuis le bas au centre, et 20 dp entre les cartes : la carte choisie ne touche plus ses voisines.
    val sc by androidx.compose.animation.core.animateFloatAsState(if (f) 1.05f else 1f, label = "ep")
    val sh = RoundedCornerShape(10.dp)
    val done = w != null && w.second > 0L && w.first >= w.second * 0.95
    Box(
        own.width(216.dp).aspectRatio(16f / 9f)
            .graphicsLayer { scaleX = sc; scaleY = sc; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f) }
            .onPreviewKeyEvent { okLong(it, fired, onClick, onLong) }
            .focusRequester(req)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocused() }
            .clickable { onClick() }
            .selGlow(sh, f).clip(sh)
            .then(if (f) Modifier.glassFrame(sh) else Modifier.glassEdge(sh))
    ) {
        ArtBg()
        if (img.isNotBlank()) AsyncImage(model = img, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (!f) Box(Modifier.fillMaxSize().background(Color(0x26000000)))
        // Dégradé en bas : le titre reste lisible sur n'importe quelle image.
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().fillMaxHeight(0.6f).background(Brush.verticalGradient(0f to Color.Transparent, 1f to Th.night(0xD9))))
        Text(
            "E${e.num}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopStart).padding(7.dp).clip(RoundedCornerShape(5.dp)).background(Color(0x99000000)).padding(horizontal = 7.dp, vertical = 2.dp)
        )
        // « NEW » : épisode diffusé ces 7 derniers jours et pas encore vu (comme Apple TV).
        if (isNew && !done) Text(
            tr("NEW"), color = if (Th.white) Color.White else Color(0xFF111418), fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.5.sp,
            modifier = Modifier.align(Alignment.TopEnd).padding(7.dp).clip(RoundedCornerShape(5.dp)).background(Th.sel).padding(horizontal = 7.dp, vertical = 2.dp)
        )
        if (done) Box(
            Modifier.align(Alignment.TopEnd).padding(7.dp).size(22.dp).clip(CircleShape).background(Color(0x99000000)),
            contentAlignment = Alignment.Center
        ) { Text("\u2713", color = Th.selPic, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
        val showBar = w != null && w.second > 0L && w.first > 5000L && !done
        Text(
            title.ifBlank { tr("Episode") + " ${e.num}" }, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 12.dp, bottom = if (showBar) 12.dp else 10.dp)
        )
        // Barre de progression comme les cartes de l'accueil et les affiches : au ras du bas, toute la largeur ;
        // carte choisie : posée sur le bord intérieur du cadre (jamais cachée par lui, même agrandie).
        if (showBar) {
            Box(Modifier.align(Alignment.BottomStart).then(if (f) Modifier.padding(start = 2.5.dp, end = 2.5.dp, bottom = 2.5.dp) else Modifier)
                .fillMaxWidth().height(4.dp).background(Color(0x88000000))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth((w!!.first.toFloat() / w.second).coerceIn(0f, 1f)).background(Th.selPic))
            }
        }
    }
}

// Personne : photo, nom, rôle, nombre d'épisodes.
@Composable
private fun CastCard(p: CastP, req: FocusRequester, onFocused: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sc by androidx.compose.animation.core.animateFloatAsState(if (f) 1.06f else 1f, label = "cast")
    val sh = RoundedCornerShape(10.dp)
    Column(
        Modifier.width(112.dp).graphicsLayer { scaleX = sc; scaleY = sc; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f) }
            .focusRequester(req).onFocusChanged { f = it.isFocused; if (it.isFocused) onFocused() }.clickable { },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).selGlow(sh, f).clip(sh).then(if (f) Modifier.glassFrame(sh) else Modifier.glassEdge(sh))) {
            ArtBg()
            Text(p.name.split(" ").mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString(""), color = Th.text.copy(alpha = 0.6f), fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
            if (p.photo.isNotBlank()) AsyncImage(model = p.photo, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Text(p.name, color = Th.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        if (p.role.isNotBlank()) Text(if (p.crew) tr(p.role) else p.role, color = Th.sub, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (p.eps > 0) Text(if (p.eps == 1) "1 episode" else "${p.eps} episodes", color = Th.sub, fontSize = 11.sp, maxLines = 1)
    }
}

// Saisons à gauche (comme les sections des réglages), épisodes à droite.
// La sélection arrive sur le dernier épisode regardé, ou sur le suivant s'il est fini.
@Composable
private fun SeriesPanel(v: Vod, s: Source?, onPlay: (Ep, Boolean) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var data by remember(v) { mutableStateOf(synchronized(VodData.serCache) { VodData.serCache[vodKey(v)] }) }
    var failed by remember(v) { mutableStateOf(false) }
    LaunchedEffect(v) { if (data == null && s != null) { data = VodData.series(s, v); if (data == null) failed = true } }
    val last = remember(v) { SerLast.get(ctx, vodKey(v)) }
    val d = data
    val seasons = d?.seasons.orEmpty()
    fun watched(e: Ep) = Watch.get(ctx, epRecId(v.src, e))
    val target: Ep? = remember(d) {
        if (d == null) null else {
            val all = d.seasons.flatMap { d.eps[it].orEmpty() }
            val li = if (last != null) all.indexOfFirst { it.id == last.first } else -1
            if (li < 0) all.firstOrNull()
            else {
                val e = all[li]; val w = watched(e)
                if (w != null && w.second > 0L && w.first >= w.second * 0.95) all.getOrNull(li + 1) ?: e else e
            }
        }
    }
    var season by remember(d) { mutableStateOf(target?.season ?: seasons.firstOrNull() ?: 1) }
    val navF = remember(d) { booleanArrayOf(false) }
    val nav = SNav(season.toString(), navF, seasons.map { it.toString() to "Season $it" }, head = { PanelHead(own(v.title)) }, icons = false, focusGo = true) { season = it.toIntOrNull() ?: 1 }
    DarkZone()
    PanelDialogHost(onClose) {
        SNavFrame(nav) {
            val eps = d?.eps?.get(season).orEmpty()
            key(season, d != null) {
                PanelShell(
                    if (d == null) own(v.title) else "Season $season", onClose, true,
                    scrollTo = eps.indexOfFirst { it.id == target?.id }.coerceAtLeast(0)
                ) {
                    if (d == null) item { PItem(if (failed) "Couldn't load the episodes" else "Loading episodes…", "", onClose, autoFocus = true) }
                    else if (eps.isEmpty()) item { PItem("No episodes", "", onClose, autoFocus = true) }
                    itemsIndexed(eps, key = { _, e -> e.id }) { idx, e ->
                        val w = remember(e.id) { watched(e) }
                        val dur = if (e.durMs > 0L) e.durMs else (w?.second ?: 0L)
                        val done = w != null && w.second > 0L && w.first >= w.second * 0.95
                        val part = w != null && w.first > 5000L && !done
                        val left = if (part) ((w!!.second - w.first) / 60000L).coerceAtLeast(1L) else 0L
                        val sub = listOfNotNull(durLabel(dur).ifBlank { null }, if (done) "✓ Watched" else if (part) "${barDur(left * 60000L)} left" else null).joinToString(" · ")
                        PItem(
                            own("E${e.num} · " + e.title.ifBlank { tr("Episode") + " ${e.num}" }), sub, { onPlay(e, !part) },
                            autoFocus = if (target != null && target.season == season) e.id == target.id else idx == 0,
                            // Appui long sur un épisode commencé : depuis le début.
                            onLong = if (part) ({ onPlay(e, true) }) else null
                        )
                    }
                }
            }
        }
    }
}

// ---- Page de recherche : clavier à gauche (avec micro), genres dessous ; texte, recherches récentes et résultats à droite ----
private val MOVIE_GENRES = listOf(28 to "Action", 12 to "Adventure", 16 to "Animation", 35 to "Comedy", 80 to "Crime", 99 to "Documentary",
    18 to "Drama", 10751 to "Family", 14 to "Fantasy", 36 to "History", 27 to "Horror", 10402 to "Music", 9648 to "Mystery",
    10749 to "Romance", 878 to "Science Fiction", 53 to "Thriller", 10752 to "War", 37 to "Western")
private val TV_GENRES = listOf(10759 to "Action & Adventure", 16 to "Animation", 35 to "Comedy", 80 to "Crime", 99 to "Documentary",
    18 to "Drama", 10751 to "Family", 10762 to "Kids", 9648 to "Mystery", 10764 to "Reality", 10765 to "Sci-Fi & Fantasy",
    10768 to "War & Politics", 37 to "Western")

// Titres populaires d'un genre (TMDB), gardés en mémoire.
private object VodGenres {
    private val c = HashMap<String, List<TItem>>()
    suspend fun get(ctx: android.content.Context, kind: String, id: Int): List<TItem> = withContext(Dispatchers.IO) {
        val k = "$kind:$id"
        synchronized(c) { c[k] }?.let { return@withContext it }
        val key = Tmdb.key(ctx)
        if (key.isBlank()) return@withContext emptyList()
        val ser = kind == "series"
        val out = ArrayList<TItem>()
        for (page in 1..5) try {
            val a = VodData.tmdbGet(key, "discover/${if (ser) "tv" else "movie"}?with_genres=$id&sort_by=popularity.desc&language=en-US&page=$page")?.optJSONArray("results") ?: break
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                out.add(if (ser) TItem(o.optString("id"), o.optString("name"), o.optString("original_name"), o.optString("first_air_date").take(4))
                        else TItem(o.optString("id"), o.optString("title"), o.optString("original_title"), o.optString("release_date").take(4)))
            }
        } catch (e: Exception) { break }
        synchronized(c) { c[k] = out }
        out
    }
}

// Recherches récentes (5 au plus, par onglet).
object VodRecent {
    private fun sp(c: android.content.Context) = c.getSharedPreferences("vod_recent", 0)
    fun get(c: android.content.Context, kind: String): List<String> = sp(c).getString(kind, "")!!.split("\n").filter { it.isNotBlank() }
    fun add(c: android.content.Context, kind: String, q: String) {
        val t = q.trim(); if (t.length < 2) return
        val l = (listOf(t) + get(c, kind).filter { !it.equals(t, true) }).take(5)
        sp(c).edit().putString(kind, l.joinToString("\n")).apply()
    }
    fun remove(c: android.content.Context, kind: String, q: String) {
        sp(c).edit().putString(kind, get(c, kind).filter { it != q }.joinToString("\n")).apply()
    }
}

// Touche du clavier : même verre que les boutons ; appui long possible (effacer tout).
@Composable
private fun KeyBtn(label: String, w: androidx.compose.ui.unit.Dp, req: FocusRequester? = null, icon: String = "", active: Boolean = false, onLong: (() -> Unit)? = null, onFocused: () -> Unit = {}, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val fired = remember { booleanArrayOf(true) }
    val sh = RoundedCornerShape(7.dp)
    // Micro en écoute : touche dorée.
    val ink = if (active) Th.onSel else btnInk(f)
    Box(
        Modifier.width(w).height(28.dp)
            .then(if (onLong != null) Modifier.onPreviewKeyEvent { okLong(it, fired, onClick, onLong) } else Modifier)
            .then(if (req != null) Modifier.focusRequester(req) else Modifier)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocused() }
            .clip(sh).background(if (active) Th.sel else btnBg(f)).cloth(f && !active)
            .then(if (f) Modifier.glassFrame(sh, width = 2.dp) else Modifier.glassEdge(sh))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        when (icon) {
            "mic" -> androidx.compose.foundation.Canvas(Modifier.size(16.dp)) {
                val s = size.width; val sw = 1.8.dp.toPx()
                drawRoundRect(ink, androidx.compose.ui.geometry.Offset(s * 0.34f, s * 0.04f), androidx.compose.ui.geometry.Size(s * 0.32f, s * 0.56f), cornerR(s * 0.16f))
                drawArc(ink, 0f, 180f, false, androidx.compose.ui.geometry.Offset(s * 0.18f, s * 0.26f), androidx.compose.ui.geometry.Size(s * 0.64f, s * 0.5f), style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
                drawLine(ink, androidx.compose.ui.geometry.Offset(s * 0.5f, s * 0.76f), androidx.compose.ui.geometry.Offset(s * 0.5f, s * 0.96f), sw)
            }
            "del" -> androidx.compose.foundation.Canvas(Modifier.size(18.dp)) {
                val s = size.width; val sw = 1.6.dp.toPx()
                drawPath(androidx.compose.ui.graphics.Path().apply {
                    moveTo(s * 0.32f, s * 0.2f); lineTo(s * 0.94f, s * 0.2f); lineTo(s * 0.94f, s * 0.8f); lineTo(s * 0.32f, s * 0.8f); lineTo(s * 0.06f, s * 0.5f); close()
                }, ink, style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
                drawLine(ink, androidx.compose.ui.geometry.Offset(s * 0.5f, s * 0.36f), androidx.compose.ui.geometry.Offset(s * 0.78f, s * 0.64f), sw)
                drawLine(ink, androidx.compose.ui.geometry.Offset(s * 0.78f, s * 0.36f), androidx.compose.ui.geometry.Offset(s * 0.5f, s * 0.64f), sw)
            }
            else -> Text(label, color = ink, fontSize = 13.sp, fontWeight = if (f) FontWeight.Bold else FontWeight.Normal)
        }
    }
}

// Petite pilule (recherches récentes) : OK = relancer ; appui long = proposer de l'effacer.
@Composable
private fun RecentPill(text: String, req: FocusRequester, onClick: () -> Unit, onLong: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val fired = remember { booleanArrayOf(true) }
    val sh = RoundedCornerShape(12.dp)
    Box(
        Modifier.onPreviewKeyEvent { okLong(it, fired, onClick, onLong) }
            .focusRequester(req)
            .onFocusChanged { f = it.isFocused }
            .clip(sh).background(btnBg(f)).cloth(f, true)
            .then(if (f) Modifier.glassFrame(sh, width = 2.dp) else Modifier.glassEdge(sh))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) { Text(text, color = btnInk(f), fontSize = 14.sp, maxLines = 1) }
}

// Recherche quittée pour ouvrir un titre : au retour, tout est comme avant (genre choisi, défilement de la grille,
// genres, dernière touche) et la sélection revient sur l'affiche ouverte — sans repasser par la 1re rangée.
private object SearchKeep {
    var kind = ""
    var genre: Pair<Int, String>? = null
    var genreList: List<Vod>? = null
    var gridFirst = 0; var gridOff = 0
    var genreFirst = 0
    var lastKey = "key#a"
    var back = false          // vrai : on revient d'une fiche ouverte depuis la recherche
    fun clear() { genre = null; genreList = null; gridFirst = 0; gridOff = 0; genreFirst = 0; lastKey = "key#a"; back = false }
}

@Composable
private fun SearchPage(
    kind: String, query: String, onQuery: (String) -> Unit, results: List<Vod>, trending: List<Vod>, films: List<Vod>,
    idxHolder: Array<VodIndex?>, hidden: Map<String, String>, watchTick: Int, countryName: String,
    reqs: HashMap<String, FocusRequester>, lastFocus: Array<String>, onOpen: (Vod) -> Unit, onLongPoster: (Vod) -> Unit, onBack: () -> Unit
) {
    val ctx = LocalContext.current
    val ser = kind == "series"
    val base = Th.bgBottom
    fun rq(k: String) = reqs.getOrPut(k) { FocusRequester() }
    val scope = rememberCoroutineScope()

    // Micro : on écoute dans l'app (comme la recherche des chaînes) : pas de fenêtre Google par-dessus ;
    // le texte s'écrit au fur et à mesure. Sans service de reconnaissance : la fenêtre d'Android en secours.
    var listening by remember { mutableStateOf(false) }
    var rms by remember { mutableStateOf(0f) }        // niveau de la voix (le cercle du micro grandit avec)
    // Note d'une proposition du micro : nombre de titres du catalogue qui la contiennent.
    val voiceTitles = remember(films) { films.map { vnorm(it.title) }.distinct() }
    val voiceScore: (String) -> Int = { c -> val n = vnorm(c); if (n.isEmpty()) 0 else voiceTitles.count { it.contains(n) } }
    val mic = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        val t = Voice.pick(r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)) { voiceScore(it) }
        if (!t.isNullOrBlank()) onQuery(t)
    }
    val sr = remember { if (android.speech.SpeechRecognizer.isRecognitionAvailable(ctx)) android.speech.SpeechRecognizer.createSpeechRecognizer(ctx) else null }
    DisposableEffect(Unit) { onDispose { try { sr?.destroy() } catch (e: Exception) { } } }
    // Langue choisie avec la touche FR / ES / EN du clavier (les deux autres en plus, quand le service les accepte).
    fun voiceIntent() = Voice.intent(tr(if (ser) "Say a series title" else "Say a movie title"), Voice.lang(ctx))
    fun startListen() {
        if (sr == null) {
            try { mic.launch(voiceIntent()) } catch (e: Exception) { android.widget.Toast.makeText(ctx, tr("Voice search isn't available on this device"), android.widget.Toast.LENGTH_SHORT).show() }
            return
        }
        sr.setRecognitionListener(object : android.speech.RecognitionListener {
            override fun onReadyForSpeech(p: android.os.Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) { rms = v }
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() { rms = 0f }
            override fun onError(e: Int) { listening = false }
            override fun onEvent(t: Int, p: android.os.Bundle?) {}
            override fun onPartialResults(b: android.os.Bundle?) {
                val x = b?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!x.isNullOrBlank()) onQuery(x)
            }
            override fun onResults(b: android.os.Bundle?) {
                // Plusieurs propositions (langues différentes) : on garde celle qui trouve le plus de titres.
                val x = Voice.pick(b?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)) { voiceScore(it) }
                if (!x.isNullOrBlank()) onQuery(x)
                listening = false
            }
        })
        try { sr.startListening(voiceIntent()); listening = true } catch (e: Exception) { listening = false }
    }
    val permLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok -> if (ok) startListen() }
    fun listen() {
        if (listening) { try { sr?.stopListening() } catch (e: Exception) { }; listening = false; return }
        if (sr == null || androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) startListen()
        else permLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
    }

    var recents by remember { mutableStateOf(VodRecent.get(ctx, kind)) }
    var askRemove by remember { mutableStateOf("") }
    val keep = remember { SearchKeep.back && SearchKeep.kind == kind }
    val genreRs = rememberLazyListState(if (keep) SearchKeep.genreFirst else 0)
    var onKeys by remember { mutableStateOf(false) }      // la sélection est sur le clavier
    var lastKey by remember { mutableStateOf(if (keep) SearchKeep.lastKey else "key#a") }   // dernière touche choisie (Retour y revient)
    val sgs = androidx.compose.foundation.lazy.grid.rememberLazyGridState(if (keep) SearchKeep.gridFirst else 0, if (keep) SearchKeep.gridOff else 0)
    // Personnes trouvées (acteurs / réalisateurs) : petite rangée au-dessus des titres.
    var people by remember { mutableStateOf<List<CastP>>(emptyList()) }
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 3) { people = emptyList(); return@LaunchedEffect }
        delay(450)
        people = VodTmdb.searchPeople(ctx, q)
    }
    var person by remember { mutableStateOf(SearchBack.p.also { SearchBack.p = null }) }
    var personIdx by remember { mutableStateOf(-1) }
    LaunchedEffect(person == null) {
        if (person != null || personIdx < 0) return@LaunchedEffect
        delay(150)
        try { rq("ppl#$personIdx").requestFocus() } catch (e: Exception) { }
    }
    var genre by remember { mutableStateOf<Pair<Int, String>?>(if (keep) SearchKeep.genre else null) }
    // Retour d'une fiche : la liste du genre est déjà là (sinon la grille, vide un instant, remontait en haut).
    var genreList by remember { mutableStateOf<List<Vod>?>(if (keep) SearchKeep.genreList else null) }
    val genreKept = remember { booleanArrayOf(keep && SearchKeep.genreList != null) }
    LaunchedEffect(genre) {
        val g = genre ?: return@LaunchedEffect
        if (genreKept[0]) { genreKept[0] = false; return@LaunchedEffect }
        genreList = null
        val l = VodGenres.get(ctx, kind, g.first)
        genreList = withContext(Dispatchers.Default) {
            val idx = idxHolder[0] ?: VodIndex(films).also { idxHolder[0] = it }
            l.mapNotNull { t -> idx.find(t).firstOrNull { vodKey(it) !in hidden } }.distinctBy { vnorm(it.title) }
        }
    }
    val typed = query.trim().length >= 2
    val (title, shown) = when {
        typed -> Pair("Results", results)
        genre != null -> Pair(genre!!.second, genreList.orEmpty())
        else -> Pair("Trending", trending)
    }
    LaunchedEffect(Unit) {
        if (person != null) return@LaunchedEffect
        val target = lastFocus[0]
        SearchKeep.back = false
        // Retour d'une fiche : on attend que l'affiche soit là (la liste d'un genre se recharge), sans toucher au défilement.
        if (keep && target.startsWith("sres#")) {
            for (k in 0 until 40) {
                delay(75)
                try { rq(target).requestFocus(); return@LaunchedEffect } catch (e: Exception) { }
            }
        }
        delay(150)
        try { (reqs[target] ?: rq(lastKey)).requestFocus() } catch (e: Exception) { try { rq(lastKey).requestFocus() } catch (e2: Exception) { } }
    }

    // Vers les résultats : l'affiche quittée si la recherche n'a pas changé (comme Netflix) ;
    // nouvelle recherche : le début (les personnes s'il y en a, sinon la 1re affiche), grille remise en haut.
    val resMem = remember { arrayOf("", "") }      // [dernière affiche / personne choisie, recherche à ce moment-là]
    val side = remember { arrayOf("") }            // "" = le clavier (lastKey) ; sinon le genre quitté
    fun resSig() = query.trim() + "|" + (genre?.first ?: "")
    fun memRes(k: String) { resMem[0] = k; resMem[1] = resSig() }
    val recAt = remember { intArrayOf(0) }         // recherche récente quittée : on y revient
    fun toResults() {
        // Rien à droite (aucun résultat) : les recherches récentes, sinon elles étaient hors d'atteinte.
        if (shown.isEmpty() && !(typed && people.isNotEmpty())) {
            if (recents.isNotEmpty() && !(genre != null && genreList == null)) try { rq("recent#${recAt[0].coerceIn(0, recents.size - 1)}").requestFocus() } catch (e: Exception) { }
            return
        }
        val back = resMem[0].takeIf { it.isNotEmpty() && resMem[1] == resSig() }
        val key = back ?: if (query.trim().length >= 2 && people.isNotEmpty()) "ppl#0" else "sres#0"
        scope.launch {
            val gi = if (key.startsWith("sres#")) key.removePrefix("sres#").toIntOrNull() ?: 0 else 0
            try { sgs.scrollToItem(gi - gi % 5) } catch (e: Exception) { }
            for (k in 0 until 6) { try { rq(key).requestFocus(); break } catch (e: Exception) { }; delay(16) }
        }
    }
    // Gauche depuis le bord des résultats : la touche (ou le genre) quittée, pas celle à la même hauteur.
    fun toSide() {
        val k = side[0].ifEmpty { lastKey }
        scope.launch {
            if (k.startsWith("genre#")) k.removePrefix("genre#").toIntOrNull()?.let { try { genreRs.scrollToItem((it - 2).coerceAtLeast(0)) } catch (e: Exception) { } }
            for (t in 0 until 5) { try { rq(k).requestFocus(); break } catch (e: Exception) { }; delay(16) }
        }
    }
    // Retour : d'abord le clavier (résultats laissés où ils étaient, texte gardé) ; Retour sur le clavier : on quitte la recherche.
    BackHandler {
        if (!onKeys) {
            try { rq(lastKey).requestFocus() } catch (e: Exception) { SearchKeep.clear(); onBack() }
        } else { SearchKeep.clear(); onBack() }
    }
    val pp = person
    if (pp != null) {
        PersonPage(pp, kind, films, hidden, idxHolder, { x -> SearchBack.p = pp; onOpen(x) }) { person = null }
        return
    }

    Box(Modifier.fillMaxSize().background(base)) {
        // Écoute : un micro doré dans un cercle de verre qui grandit avec la voix (comme Google TV / YouTube),
        // au milieu des résultats assombris. Retour = annuler.
        if (listening) {
            BackHandler { try { sr?.stopListening(); sr?.cancel() } catch (e: Exception) { }; listening = false }
            val lvl = ((rms + 2f) / 12f).coerceIn(0f, 1f)
            val sc by androidx.compose.animation.core.animateFloatAsState(1f + 0.35f * lvl, androidx.compose.animation.core.tween(120), label = "micLvl")
            val inf = androidx.compose.animation.core.rememberInfiniteTransition(label = "micRing")
            val ring by inf.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1400), androidx.compose.animation.core.RepeatMode.Restart), label = "ring")
            // Au centre de l'écran, tout l'écran légèrement assombri derrière.
            Box(Modifier.fillMaxSize().zIndex(5f).background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                val gold = Th.sel
                androidx.compose.foundation.Canvas(Modifier.size(220.dp)) {
                    val c = center
                    val r0 = 52.dp.toPx()
                    // Anneau qui s'élargit en continu (l'appli écoute), plus fort quand on parle.
                    drawCircle(gold.copy(alpha = (0.45f * (1f - ring)) * (0.5f + lvl)), r0 * (1f + ring * 0.9f), c, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                    // Halo doux qui suit la voix.
                    drawCircle(gold.copy(alpha = 0.16f), r0 * sc * 1.25f, c)
                    // Cercle de verre.
                    drawCircle(Th.dusk(Color(0xCC1E2227)), r0 * sc, c)
                    drawCircle(gold.copy(alpha = 0.85f), r0 * sc, c, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                    // Le micro.
                    val w = r0 * 0.9f
                    val sw = 3.dp.toPx()
                    drawRoundRect(gold, androidx.compose.ui.geometry.Offset(c.x - w * 0.16f, c.y - w * 0.5f), androidx.compose.ui.geometry.Size(w * 0.32f, w * 0.58f), cornerR(w * 0.16f))
                    drawArc(gold, 0f, 180f, false, androidx.compose.ui.geometry.Offset(c.x - w * 0.3f, c.y - w * 0.22f), androidx.compose.ui.geometry.Size(w * 0.6f, w * 0.5f), style = androidx.compose.ui.graphics.drawscope.Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                    drawLine(gold, androidx.compose.ui.geometry.Offset(c.x, c.y + w * 0.28f), androidx.compose.ui.geometry.Offset(c.x, c.y + w * 0.44f), sw, androidx.compose.ui.graphics.StrokeCap.Round)
                }
            }
        }
        Row(Modifier.fillMaxSize().padding(start = 40.dp, top = 22.dp, end = 24.dp)) {
            // ---------- Clavier + genres ----------
            // Clavier compact (touches serrées) : plus de place pour les genres dessous.
            Column(Modifier.width(212.dp).fillMaxHeight()) {
                val keys = ('a'..'z').map { it.toString() } + ('1'..'9').map { it.toString() } + listOf("0")
                Column(Modifier.onFocusChanged { onKeys = it.hasFocus; if (it.hasFocus) side[0] = "" }.onPreviewKeyEvent { ev ->
                    // Droite depuis le bord du clavier : le début des résultats (pas l'affiche à la même hauteur).
                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionRight && lastKey in setOf("key#f", "key#l", "key#r", "key#x", "key#4", "key#0", "key#del")) { toResults(); true } else false
                }) {
                    for (r in keys.chunked(6)) Row(Modifier.padding(bottom = 3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        for (k in r) KeyBtn(k, 32.dp, rq("key#$k"), onFocused = { lastKey = "key#$k" }) { onQuery(query + k); genre = null }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        KeyBtn("", 32.dp, rq("key#mic"), icon = "mic", active = listening, onFocused = { lastKey = "key#mic" }) { genre = null; listen() }
                        // Langue du micro (FR / ES / EN) : OK passe à la suivante ; gardée pour la prochaine fois (aussi dans Live TV).
                        KeyBtn(Voice.label(ctx), 33.dp, rq("key#lang"), onFocused = { lastKey = "key#lang" }) { Voice.cycle(ctx) }
                        KeyBtn(tr("space"), 64.dp, rq("key#space"), onFocused = { lastKey = "key#space" }) { if (query.isNotEmpty() && !query.endsWith(" ")) onQuery("$query ") }
                        // ⌫ : une lettre ; appui long : tout effacer
                        KeyBtn("", 69.dp, rq("key#del"), icon = "del", onLong = { onQuery("") }, onFocused = { lastKey = "key#del" }) { if (query.isNotEmpty()) onQuery(query.dropLast(1)) }
                    }
                }
                Text(tr("Genres"), color = Th.sub, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp, start = 4.dp))
                val gl = if (ser) TV_GENRES else MOVIE_GENRES
                // La sélection reste vers le haut (3e ligne) : la liste glisse dessous, rien n'est coupé.
                androidx.compose.foundation.lazy.LazyColumn(state = genreRs, modifier = Modifier.weight(1f).onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown || (ev.key != Key.DirectionDown && ev.key != Key.DirectionUp && ev.key != Key.DirectionRight)) return@onPreviewKeyEvent false
                    val gi = lastFocus[0].removePrefix("genre#").toIntOrNull() ?: return@onPreviewKeyEvent false
                    if (!lastFocus[0].startsWith("genre#")) return@onPreviewKeyEvent false
                    if (ev.key == Key.DirectionRight) { toResults(); return@onPreviewKeyEvent true }
                    val to = if (ev.key == Key.DirectionDown) gi + 1 else gi - 1
                    if (to < 0) return@onPreviewKeyEvent false          // au-dessus : le clavier
                    if (to > gl.lastIndex) return@onPreviewKeyEvent true
                    scope.launch {
                        try { genreRs.scrollToItem((to - 2).coerceAtLeast(0)) } catch (e: Exception) { }
                        for (k in 0 until 5) { try { rq("genre#$to").requestFocus(); break } catch (e: Exception) { }; delay(16) }
                    }
                    true
                }, contentPadding = PaddingValues(bottom = 30.dp)) {
                    items(gl.size) { gi ->
                        val g = gl[gi]
                        var gf by remember { mutableStateOf(false) }
                        val sh = RoundedCornerShape(9.dp)
                        Text(
                            tr(g.second), color = if (gf && Th.solidFocus) Th.focusText else if (gf || genre?.first == g.first) Th.text else Th.sub,
                            fontSize = 15.sp, fontWeight = if (gf || genre?.first == g.first) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.fillMaxWidth().focusRequester(rq("genre#$gi")).onFocusChanged {
                                gf = it.isFocused
                                // Genres : sur OK (la liste vient d'internet et prend quelques secondes ; au survol, elle restait vide).
                                if (it.isFocused) { lastFocus[0] = "genre#$gi"; side[0] = "genre#$gi" }
                            }
                                .clip(sh).background(if (gf) btnBg(true) else Color.Transparent)
                                .then(if (gf) Modifier.glassFrame(sh, width = 2.dp) else Modifier)
                                .clickable { genre = g; onQuery("") }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.width(28.dp))
            // ---------- Texte, récentes, résultats ----------
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.width(260.dp).clip(RoundedCornerShape(12.dp)).background(Th.text.copy(alpha = 0.08f))
                            .glassEdge(RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(if (query.isEmpty()) tr(if (ser) "Search series" else "Search movies") else "$query▏", color = if (query.isEmpty()) Th.sub else Th.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (recents.isNotEmpty()) {
                        Spacer(Modifier.width(16.dp))
                        Text(tr("Recent"), color = Th.sub, fontSize = 13.sp)
                        Spacer(Modifier.width(8.dp))
                        // La pastille choisie se place au début (rien de coupé à gauche) ; à droite, un aperçu de la suivante dans un fondu.
                        val recState = rememberLazyListState()
                        LazyRow(
                            state = recState,
                            modifier = Modifier.onPreviewKeyEvent { ev -> if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft && recAt[0] == 0) { toSide(); true } else false }.graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                                .drawWithContent {
                                    drawContent()
                                    val e0 = recState.layoutInfo.visibleItemsInfo.lastOrNull()?.let { it.offset + it.size > recState.layoutInfo.viewportEndOffset } == true
                                    if (e0) {
                                        val e = ((if (Th.deep) 22.dp else 48.dp).toPx() / size.width).coerceIn(0.01f, 0.4f)
                                        drawRect(
                                            Brush.horizontalGradient(0f to Color.Black, 1f - e to Color.Black, 1f to Color.Transparent),
                                            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn
                                        )
                                    }
                                },
                            contentPadding = PaddingValues(start = 2.dp, end = 600.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(recents.size) { i ->
                                val q = recents[i]
                                Box(Modifier.onFocusChanged { if (it.hasFocus) recAt[0] = i; if (it.hasFocus) scope.launch { try { recState.animateScrollToItem(i) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } } }) {
                                    RecentPill(q, rq("recent#$i"), { genre = null; onQuery(q) }, { askRemove = q })
                                }
                            }
                        }
                    }
                }
                if (typed && people.isNotEmpty()) {
                    Text(tr("People"), color = Th.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp))
                    LazyRow(modifier = Modifier.onPreviewKeyEvent { ev -> if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft && lastFocus[0] == "ppl#0") { toSide(); true } else false },
                        contentPadding = PaddingValues(start = 2.dp, end = 60.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(people.size) { i ->
                            val pr = people[i]
                            CastCircle(pr, rq("ppl#$i"), { lastFocus[0] = "ppl#$i"; memRes("ppl#$i") }) {
                                if (pr.pid.isNotBlank()) {
                                    VodRecent.add(ctx, kind, query); recents = VodRecent.get(ctx, kind)
                                    PersonBack.avIdx.remove(pr.pid); personIdx = i; person = pr
                                }
                            }
                        }
                    }
                }
                Row(Modifier.padding(top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(width = 4.dp, height = 18.dp).clip(RoundedCornerShape(2.dp)).background(Th.sel))
                    Spacer(Modifier.width(10.dp))
                    Text(tr(title), color = Th.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    if (countryName.isNotBlank()) Text("  ·  $countryName", color = Th.sub, fontSize = 13.sp)
                }
                when {
                    typed && shown.isEmpty() && people.isEmpty() -> if (!AltTitles.busy) Text(tr("No results") + (if (countryName.isNotBlank()) " · $countryName" else ""), color = Th.sub, fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp))
                    genre != null && genreList == null -> Box(Modifier.padding(top = 30.dp, start = 30.dp)) { VLoading("") }
                    genre != null && shown.isEmpty() -> Text(tr("None of the popular ${genre!!.second.lowercase()} titles are available from your provider."), color = Th.sub, fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp))
                }
                val sscope = rememberCoroutineScope()
                val sdens = androidx.compose.ui.platform.LocalDensity.current
                // 5 affiches par ligne, largeur exacte : écart régulier de 16 dp (l'agrandissement ne touche pas la voisine).
                androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                    state = sgs,
                    columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(5),
                    // Haut / Bas gérés ici : la ligne choisie est d'abord placée tout en haut, puis sélectionnée (pas de bout d'affiche au-dessus).
                    modifier = Modifier.width(636.dp).fillMaxHeight().onPreviewKeyEvent { ev ->   // 5 × 112 + 4 × 16 + 12
                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft && lastFocus[0].startsWith("sres#") &&
                            (lastFocus[0].removePrefix("sres#").toIntOrNull() ?: 1) % 5 == 0) { toSide(); return@onPreviewKeyEvent true }
                        if (ev.type != KeyEventType.KeyDown || (ev.key != Key.DirectionDown && ev.key != Key.DirectionUp)) return@onPreviewKeyEvent false
                        if (!lastFocus[0].startsWith("sres#")) return@onPreviewKeyEvent false
                        val i = lastFocus[0].removePrefix("sres#").toIntOrNull() ?: return@onPreviewKeyEvent false
                        val n = shown.size
                        val t = if (ev.key == Key.DirectionDown) {
                            if (i / 5 >= (n - 1) / 5) return@onPreviewKeyEvent true
                            (i + 5).coerceAtMost(n - 1)
                        } else {
                            if (i < 5) return@onPreviewKeyEvent false
                            i - 5
                        }
                        sscope.launch {
                            try { sgs.scrollToItem(t - t % 5) } catch (e: Exception) { }
                            for (k in 0 until 6) { try { rq("sres#$t").requestFocus(); break } catch (e: Exception) { }; delay(16) }
                        }
                        true
                    },
                    contentPadding = PaddingValues(top = 14.dp, bottom = 400.dp, start = 6.dp, end = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(shown.size, key = { vodKey(shown[it]) }) { i ->
                        val v = shown[i]
                        val w = remember(v, watchTick) { Watch.get(ctx, vodRecId(v)) }
                        val k = "sres#$i"
                        Box(contentAlignment = Alignment.Center) {
                            VCard(v, w, rq(k), { lastFocus[0] = k; onLongPoster(v) }, {
                                lastFocus[0] = k; memRes(k)
                                val pad = with(sdens) { 14.dp.roundToPx() }
                                sscope.launch { delay(80); try { if (sgs.firstVisibleItemIndex != i - i % 5 || sgs.firstVisibleItemScrollOffset != 0) sgs.animateScrollToItem(i - i % 5) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } }
                            }) {
                                if (typed) { VodRecent.add(ctx, kind, query); recents = VodRecent.get(ctx, kind) }
                                SearchKeep.kind = kind; SearchKeep.genre = genre; SearchKeep.genreList = genreList; SearchKeep.gridFirst = sgs.firstVisibleItemIndex; SearchKeep.gridOff = sgs.firstVisibleItemScrollOffset
                                SearchKeep.genreFirst = genreRs.firstVisibleItemIndex; SearchKeep.lastKey = lastKey; SearchKeep.back = true
                                onOpen(v)
                            }
                        }
                    }
                }
            }
        }
        // Fondu en bas : la rangée suivante se fond dans le fond au lieu d'être coupée net.
        Box(Modifier.align(Alignment.BottomEnd).padding(start = 262.dp).fillMaxWidth().height(if (Th.deep) 48.dp else 120.dp)
            .background(Brush.verticalGradient(0f to Color.Transparent, 0.55f to base.copy(alpha = 0.75f), 1f to base)))
        // Effacer une recherche récente ?
        if (askRemove.isNotEmpty()) {
            val close = { askRemove = "" }
            // Même fenêtre que les autres options (carte à gauche, icônes, sans texte d'explication).
            val q = askRemove
            PanelDialog("Options", close, actions = { PButton("Close", close) }, side = PSide("Recent search") { _ -> VodSideCard("", "\u201C$q\u201D", if (ser) "Series search" else "Movie search") }) {
                item { PItem("Search again", "", { askRemove = ""; genre = null; onQuery(q) }, leading = { f -> VMenuIcon("play", f) }) }
                item { PItem("Remove from history", "", {
                    val at = recents.indexOf(q)
                    VodRecent.remove(ctx, kind, q); recents = VodRecent.get(ctx, kind); askRemove = ""
                    // La sélection va sur la recherche voisine (ou sur le clavier s'il n'en reste plus).
                    val to = if (recents.isEmpty()) "key#a" else "recent#${at.coerceIn(0, recents.size - 1)}"
                    scope.launch { delay(150); try { rq(to).requestFocus() } catch (e: Exception) { } }
                }, autoFocus = true, leading = { f -> VMenuIcon("remove", f) }) }
                if (recents.size > 1) item { PItem("Clear all history", "", {
                    for (r in recents) VodRecent.remove(ctx, kind, r)
                    recents = VodRecent.get(ctx, kind); askRemove = ""
                    scope.launch { delay(150); try { rq("key#a").requestFocus() } catch (e: Exception) { } }
                }, leading = { f -> VMenuIcon("clear", f) }) }
            }
        }
    }
}

// Champ de recherche (verre, loupe) : OK ouvre le clavier (ou le micro de la télécommande) ; Bas descend dans les résultats.
@Composable
private fun VSearchField(value: String, onChange: (String) -> Unit, req: FocusRequester, hint: String, modifier: Modifier, onFocus: (Boolean) -> Unit = {}) {
    var f by remember { mutableStateOf(false) }
    val kb = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val fm = androidx.compose.ui.platform.LocalFocusManager.current
    val sh = RoundedCornerShape(14.dp)
    androidx.compose.foundation.text.BasicTextField(
        value = value, onValueChange = onChange, singleLine = true,
        textStyle = androidx.compose.ui.text.TextStyle(color = Th.text, fontSize = 16.sp),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(Th.text),
        modifier = modifier.focusRequester(req)
            .onFocusChanged { f = it.isFocused; onFocus(it.isFocused); if (!it.isFocused) kb?.hide() }
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && (ev.key == Key.DirectionDown || ev.key == Key.DirectionUp)) {
                    kb?.hide()
                    fm.moveFocus(if (ev.key == Key.DirectionDown) androidx.compose.ui.focus.FocusDirection.Down else androidx.compose.ui.focus.FocusDirection.Up)
                    true
                } else false
            },
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().clip(sh).background(btnBg(f).let { if (Th.solidFocus && f) Th.text.copy(alpha = 0.12f) else it })
                    .then(if (f) Modifier.glassFrame(sh, width = 2.dp) else Modifier.glassEdge(sh))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                androidx.compose.foundation.Canvas(Modifier.size(16.dp)) {
                    val w = size.width
                    drawCircle(Th.sub, w * 0.32f, androidx.compose.ui.geometry.Offset(w * 0.42f, w * 0.42f), style = androidx.compose.ui.graphics.drawscope.Stroke(1.8.dp.toPx()))
                    drawLine(Th.sub, androidx.compose.ui.geometry.Offset(w * 0.66f, w * 0.66f), androidx.compose.ui.geometry.Offset(w * 0.92f, w * 0.92f), 1.8.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
                }
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(hint, color = Th.sub, fontSize = 16.sp)
                    inner()
                }
            }
        }
    )
}

// Chargement : un cercle qui tourne (couleur du thème), avec un petit texte éventuel.
@Composable
private fun VLoading(text: String) {
    // N'apparaît que si le chargement dure plus de 0,4 s, en fondu : un chargement rapide ne fait plus « clignoter » l'écran.
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(400); show = true }
    val a by androidx.compose.animation.core.animateFloatAsState(if (show) 1f else 0f, androidx.compose.animation.core.tween(250), label = "vload")
    if (!show && a == 0f) return
    Column(Modifier.graphicsLayer { alpha = a }, horizontalAlignment = Alignment.CenterHorizontally) {
        androidx.compose.material3.CircularProgressIndicator(color = Th.sel, strokeWidth = 3.dp, modifier = Modifier.size(34.dp))
        if (text.isNotBlank()) Text(text, color = Th.sub, fontSize = 14.sp, modifier = Modifier.padding(top = 14.dp))
    }
}

// Petit œil (titre marqué « vu »).
@Composable
private fun EyeIcon(col: Color) {
    androidx.compose.foundation.Canvas(Modifier.size(14.dp)) {
        val w = size.width; val sw = 1.5.dp.toPx()
        drawPath(androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.04f, w * 0.5f); quadraticBezierTo(w * 0.5f, w * 0.05f, w * 0.96f, w * 0.5f); quadraticBezierTo(w * 0.5f, w * 0.95f, w * 0.04f, w * 0.5f); close()
        }, col, style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
        drawCircle(col, w * 0.15f, androidx.compose.ui.geometry.Offset(w * 0.5f, w * 0.5f))
    }
}

// Choisir une autre affiche ou une autre grande image parmi celles de TMDB (anglais, français, espagnol, sans texte).
@Composable
private fun ImagePicker(v: Vod, type: String, src: Source?, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val base = Th.bgBottom
    val poster = type == "poster"
    val k = vodKey(v)
    BackHandler { onClose() }
    var imgs by remember(v, type) { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(v, type) {
        imgs = withContext(Dispatchers.IO) {
            try {
                val key = Tmdb.key(ctx)
                var id = VodData.cached(ctx, k)?.tmdbId.orEmpty()
                if (id.isBlank() && src != null) id = VodData.info(ctx, src, v).tmdbId
                if (key.isBlank() || id.isBlank()) emptyList()
                else {
                    val tp = if (v.kind == "series") "tv" else "movie"
                    val a = VodData.tmdbGet(key, "$tp/$id/images?include_image_language=en,null,fr,es")?.optJSONArray(if (poster) "posters" else "backdrops")
                    if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("file_path") }.filter { it.isNotBlank() }.distinct().take(48)
                }
            } catch (e: Exception) { emptyList() }
        }
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(imgs != null) { if (imgs != null) { delay(120); try { first.requestFocus() } catch (e: Exception) { } } }
    Box(Modifier.fillMaxSize().background(base)) {
        Column(Modifier.fillMaxSize().padding(start = 48.dp, top = 22.dp, end = 32.dp)) {
            Text(tr(if (poster) "Choose a poster" else "Choose a background"), color = Th.text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            Text(v.title, color = Th.sub, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp, bottom = 14.dp))
            val l = imgs
            when {
                l == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { VLoading("") }
                else -> androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                    columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(if (poster) 6 else 4),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 60.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // 1re case : revenir à l'image d'origine
                    item {
                        PickTile(if (poster) 2f / 3f else 16f / 9f, "", "Original", first) {
                            if (poster) VodPrefs.setPoster(ctx, k, "") else VodPrefs.setBack(ctx, k, ""); onClose()
                        }
                    }
                    if (l.isEmpty()) item { Text(tr("No other pictures found on TMDB."), color = Th.sub, fontSize = 14.sp, modifier = Modifier.padding(top = 20.dp)) }
                    items(l.size) { i ->
                        val fp = l[i]
                        PickTile(if (poster) 2f / 3f else 16f / 9f, "https://image.tmdb.org/t/p/" + (if (poster) "w342" else "w780") + fp, "", null) {
                            if (poster) VodPrefs.setPoster(ctx, k, "https://image.tmdb.org/t/p/w500$fp") else VodPrefs.setBack(ctx, k, "https://image.tmdb.org/t/p/w1280$fp")
                            onClose()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PickTile(ratio: Float, url: String, label: String, req: FocusRequester?, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sc by androidx.compose.animation.core.animateFloatAsState(if (f) 1.05f else 1f, label = "pick")
    val sh = RoundedCornerShape(10.dp)
    Box(
        Modifier.fillMaxWidth().aspectRatio(ratio).graphicsLayer { scaleX = sc; scaleY = sc }
            .then(if (req != null) Modifier.focusRequester(req) else Modifier)
            .onFocusChanged { f = it.isFocused }.clickable { onClick() }
            .selGlow(sh, f).clip(sh).then(if (f) Modifier.glassFrame(sh) else Modifier.glassEdge(sh)),
        contentAlignment = Alignment.Center
    ) {
        ArtBg()
        if (url.isNotBlank()) AsyncImage(model = url, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (label.isNotBlank()) Text(label, color = Th.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

// Onglet de la barre du haut (même pilule que le Replay et le Guide).
@Composable
private fun HeadPill(label: String, selected: Boolean, globe: Boolean = false, req: FocusRequester? = null, onFocus: (Boolean) -> Unit = {}, bar: PillBarState? = null, follows: Boolean = false, onClick: () -> Unit) {
    // Sélection verre (comme les boutons) : la pastille pleine et dorée était trop vive ici.
    var f by remember { mutableStateOf(false) }
    val sh = RoundedCornerShape(9.dp)
    val mark = PillMark(follows, f, selected, bar)
    val ink = if (f) btnInk(true) else if (mark) Th.text else Th.text.copy(alpha = 0.72f)
    Box(
        Modifier.padding(horizontal = 2.dp)
            .then(if (req != null) Modifier.focusRequester(req) else Modifier)
            .onFocusChanged { val was = f; f = it.isFocused; if (it.isFocused != was) onFocus(it.isFocused) }
            .clip(sh).background(if (f) btnBg(true) else Color.Transparent).cloth(f)
            .then(if (f) Modifier.glassFrame(sh, width = 2.dp) else Modifier)
            .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { onClick() }
            .padding(start = 11.dp, end = 11.dp, top = 3.dp, bottom = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (globe) { GlobeIcon(ink, Modifier.size(15.dp)); Spacer(Modifier.width(7.dp)) }
                Text(tr(label), color = ink, fontSize = 15.sp, maxLines = 1, softWrap = false, fontWeight = if (f || mark) FontWeight.ExtraBold else FontWeight.Medium)
            }
            Box(Modifier.padding(top = 2.dp).width(24.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(if (!mark) Color.Transparent else if (f) ink else Th.sel))
        }
    }
}

// Ligne de la liste des catégories : nom + nombre de films ; épinglée = petit point.
@Composable
private fun CatItem(label: String, count: Int, selected: Boolean, pinned: Boolean, req: FocusRequester, onFocused: () -> Unit, onLong: () -> Unit, locked: Boolean = false, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val fired = remember { booleanArrayOf(true) }
    val sh = RoundedCornerShape(10.dp)
    val ink = if (f && Th.solidFocus) Th.focusText else if (f || selected) Th.text else Th.sub
    Row(
        Modifier.fillMaxWidth()
            .onPreviewKeyEvent { okLong(it, fired, onClick, onLong) }
            .focusRequester(req)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocused() }
            .clip(sh)
            .background(if (f) (if (Th.solidFocus) Th.focusBg else Th.text.copy(alpha = 0.12f)) else Color.Transparent)
            .then(if (f) Modifier.glassFrame(sh, width = 2.dp) else Modifier)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selected && !f) Box(Modifier.size(width = 3.dp, height = 14.dp).clip(RoundedCornerShape(2.dp)).background(Th.sel))
        if (selected && !f) Spacer(Modifier.width(8.dp))
        Text(label, color = ink, fontSize = 14.sp, fontWeight = if (f || selected) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (pinned) Text("●", color = if (f && Th.solidFocus) Th.focusText else Th.sel, fontSize = 8.sp, modifier = Modifier.padding(horizontal = 6.dp))
        if (locked) LockIcon(ink, Modifier.padding(start = 6.dp).size(13.dp))
        else Text("$count", color = if (f && Th.solidFocus) Th.focusSub else Th.sub, fontSize = 12.sp)
    }
}

// Dernière tuile d'une rangée : ouvre la catégorie entière.
@Composable
private fun SeeAllTile(total: Int, req: FocusRequester, onFocused: () -> Unit, own: Modifier = Modifier, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sc by androidx.compose.animation.core.animateFloatAsState(if (f) 1.05f else 1f, label = "vall")
    val sh = RoundedCornerShape(10.dp)
    Column(
        own.width(112.dp).graphicsLayer { scaleX = sc; scaleY = sc; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f) }
            .focusRequester(req)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocused() }
            .clickable { onClick() }
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f).selGlow(sh, f).clip(sh)
                .background(if (f) (if (Th.solidFocus) Th.focusBg else Th.text.copy(alpha = 0.16f)) else Th.text.copy(alpha = 0.07f))
                .then(if (f) Modifier.glassFrame(sh) else Modifier.glassEdge(sh)),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(tr("See all"), color = if (f && Th.solidFocus) Th.focusText else Th.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text("$total", color = if (f && Th.solidFocus) Th.focusText else Th.sub, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

// Nom de catégorie sans le préfixe du pays ("FR | Action" → "Action") quand un pays est choisi.
// Mot « Films / Movies / Películas / Séries / TV Shows… » au début du nom de catégorie : retiré à l'affichage (« Films Action » → « Action »).
private val RX_CAT_WORD = Regex("^(?:films?|movies?|pel[ií]culas?|pelis|s[ée]ries?(?:\\s+tv)?|tv\\s*shows?|shows?)\\b\\s*(?:[-:|/]\\s*)?(?:(?:de|des|du|of)\\s+|d['’]\\s*)?", RegexOption.IGNORE_CASE)

private fun catLabel(n: String): String {
    val t = n.replace(Regex("^\\s*[\\[(|]?\\s*[A-Za-z]{2,4}\\s*[\\])|]?\\s*[-:|]\\s*"), "").trim()
    val base = if (t.length >= 2) t else n
    val w = RX_CAT_WORD.replace(base.trim(), "").trim()
    // Le nom n'était que « Films » : on le garde tel quel.
    val r = if (w.length >= 2) w.replaceFirstChar { it.uppercaseChar() } else base
    return niceName(r)
}

@Composable
private fun VBtn(label: String, req: FocusRequester?, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sh = RoundedCornerShape(16.dp)
    val bg = btnBg(f)
    val ink = btnInk(f)
    Row(
        Modifier.then(if (req != null) Modifier.focusRequester(req) else Modifier)
            .onFocusChanged { f = it.isFocused }
            .clip(sh).background(bg).cloth(f, true)
            .then(if (f) Modifier.glassFrame(sh, width = 2.dp) else Modifier.glassEdge(sh))
            .clickable { onClick() }
            .padding(horizontal = 13.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        androidx.compose.foundation.Canvas(Modifier.size(9.dp)) {
            drawPath(androidx.compose.ui.graphics.Path().apply {
                moveTo(size.width * 0.12f, 0f); lineTo(size.width, size.height / 2f); lineTo(size.width * 0.12f, size.height); close()
            }, ink)
        }
        Spacer(Modifier.width(7.dp))
        Text(tr(label), color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

// Affiche : même cadre verre et même agrandissement que les cartes du Replay.
@Composable
private fun VCard(v: Vod, w: Triple<Long, Long, Long>?, req: FocusRequester, onLong: () -> Unit, onFocused: () -> Unit, own: Modifier = Modifier, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val fired = remember { booleanArrayOf(true) }
    val sc by androidx.compose.animation.core.animateFloatAsState(if (f) 1.05f else 1f, label = "vcard")
    val sh = RoundedCornerShape(10.dp)
    Column(
        own.width(112.dp).graphicsLayer { scaleX = sc; scaleY = sc; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f) }
            .onPreviewKeyEvent { okLong(it, fired, onClick, onLong) }
            .focusRequester(req)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocused() }
            .clickable { onClick() }
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f).selGlow(sh, f).clip(sh)
                .then(if (f) Modifier.glassFrame(sh) else Modifier.glassEdge(sh))
        ) {
            ArtBg()
            Text(
                v.title, color = Th.text.copy(alpha = 0.7f), fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 4,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.Center).padding(10.dp)
            )
            val img = lightPoster(VodPrefs.posterOv[vodKey(v)] ?: v.icon)
            // Affiche du fournisseur absente ou cassée : celle de TMDB (cherchée une fois, puis gardée sur l'appareil).
            var bad by remember(img) { mutableStateOf(img.isBlank()) }
            val pctx = LocalContext.current
            var alt by remember(v) { mutableStateOf(PosterFix.cached(pctx, vodKey(v))) }
            LaunchedEffect(bad, v) { if (bad && alt == null) alt = PosterFix.find(pctx, v) }
            val shownImg = if (!bad) img else alt.orEmpty()
            if (shownImg.isNotBlank()) {
                AsyncImage(
                    model = shownImg, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                    onError = { if (!bad) bad = true }
                )
            }
            if (!f) Box(Modifier.fillMaxSize().background(Color(0x33000000)))
            // Barre de progression : au ras du bas ; affiche choisie : posée sur le bord intérieur du cadre (comme les cartes de l'accueil).
            if (w != null && w.second > 0L && w.first > 0L && vodKey(v) !in VodPrefs.watched) {
                Box(Modifier.align(Alignment.BottomStart).then(if (f) Modifier.padding(start = 2.5.dp, end = 2.5.dp, bottom = 2.5.dp) else Modifier)
                    .fillMaxWidth().height(4.dp).background(Color(0x88000000))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth((w.first.toFloat() / w.second).coerceIn(0f, 1f)).background(Th.selPic))
                }
            }
            // Vu : petit œil en haut à droite
            if (vodKey(v) in VodPrefs.watched) {
                Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).clip(RoundedCornerShape(50)).background(Color(0xAA000000)), contentAlignment = Alignment.Center) {
                    EyeIcon(Color.White)
                }
            }
        }
    }
}

// Titre du film : son logo (TMDB) quand il existe, avec un fin contour d'ombre ; sinon le texte.
// Tant que la fiche n'est pas prête : un espace vide de la même hauteur (rien ne saute).
private val LOGO_RATIO = java.util.concurrent.ConcurrentHashMap<String, Float>()

// Beaucoup de logos TMDB ont des marges transparentes : on les coupe, pour que le bord gauche du logo
// tombe exactement au-dessus du texte en dessous (comme Netflix / Apple TV).
private object TrimAlpha : coil.transform.Transformation {
    override val cacheKey: String = "trimAlpha1"
    override suspend fun transform(input: android.graphics.Bitmap, size: coil.size.Size): android.graphics.Bitmap {
        val w = input.width; val h = input.height
        if (w < 4 || h < 4 || !input.hasAlpha()) return input
        val px = IntArray(w * h)
        input.getPixels(px, 0, w, 0, 0, w, h)
        var l = w; var r = -1; var t = h; var b = -1
        for (y in 0 until h) {
            val o = y * w
            for (x in 0 until w) {
                if ((px[o + x] ushr 24) > 20) {
                    if (x < l) l = x
                    if (x > r) r = x
                    if (y < t) t = y
                    if (y > b) b = y
                }
            }
        }
        if (r < l || b < t) return input
        if (l == 0 && t == 0 && r == w - 1 && b == h - 1) return input
        return android.graphics.Bitmap.createBitmap(input, l, t, r - l + 1, b - t + 1)
    }
}

@Composable
fun TitleOrLogo(title: String, logo: String, ready: Boolean, h: androidx.compose.ui.unit.Dp = 48.dp, frac: Float = 0.62f) {
    var failed by remember(logo) { mutableStateOf(false) }
    val lctx = LocalContext.current
    val model = remember(logo) { coil.request.ImageRequest.Builder(lctx).data(logo).transformations(TrimAlpha).build() }
    if (!ready) { Spacer(Modifier.padding(top = 6.dp).height(h)); return }
    if (logo.isBlank() || failed) {
        Text(
            stripLeadTags(title), color = Th.text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold,
            lineHeight = 26.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp)
        )
        return
    }
    // Taille selon la surface : un logo large et fin et un logo carré ont le même poids à l'écran.
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.padding(top = 6.dp).fillMaxWidth(frac).height(h)) {
        // Forme du logo gardée en mémoire : la 2e fois il s'affiche tout de suite à la bonne taille.
        var ratio by remember(logo) { mutableStateOf(LOGO_RATIO[logo] ?: 0f) }
        val maxW = maxWidth.value
        val area = (h.value * 0.8f).let { it * it * 3.6f }
        var lh = h.value; var lw = maxW
        if (ratio > 0f) {
            lh = kotlin.math.sqrt(area / ratio).coerceAtMost(h.value)
            lw = lh * ratio
            if (lw > maxW) { lw = maxW; lh = lw / ratio }
        }
        // Invisible tant que sa forme n'est pas connue : on ne voit jamais la grande version un instant.
        Box(Modifier.align(Alignment.BottomStart).size(lw.dp, lh.dp).graphicsLayer { alpha = if (ratio > 0f) 1f else 0f }) {
            val d = 1.dp
            val shade = androidx.compose.ui.graphics.ColorFilter.tint(Color(0x990E1116))
            for ((dx, dy) in listOf(-1f to 0f, 1f to 0f, 0f to -1f, 0f to 1f, -0.7f to -0.7f, 0.7f to 0.7f, -0.7f to 0.7f, 0.7f to -0.7f)) {
                AsyncImage(
                    model = model, contentDescription = null, colorFilter = shade, alignment = Alignment.BottomStart,
                    modifier = Modifier.fillMaxSize().offset(d * dx, d * dy), contentScale = ContentScale.Fit
                )
            }
            AsyncImage(
                model = model, contentDescription = title, alignment = Alignment.BottomStart,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
                onSuccess = { st -> val sz = st.painter.intrinsicSize; if (sz.width > 0f && sz.height > 0f && sz.width.isFinite()) { ratio = sz.width / sz.height; LOGO_RATIO[logo] = ratio } },
                onError = { failed = true }
            )
        }
    }
}

// Carte de gauche des fenêtres : affiche (s'il y en a une), nom, ligne secondaire.
@Composable
private fun VodSideCard(img: String, title: String, sub: String) {
    Column(Modifier.fillMaxWidth().padding(start = 6.dp)) {
        if (img.isNotBlank()) {
            Box(Modifier.width(120.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp))) {
                ArtBg()
                AsyncImage(model = img, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Spacer(Modifier.height(10.dp))
        }
        Text(title, color = Th.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
        if (sub.isNotBlank()) Text(sub, color = Th.sub, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
    }
}


// Petites icônes du menu Options (dessinées, même couleur que le texte de la ligne).
@Composable
fun VMenuIcon(kind: String, f: Boolean) {
    val col = if (f) (if (Th.solidFocus) Th.focusText else Th.text) else Th.text.copy(alpha = 0.85f)
    androidx.compose.foundation.Canvas(Modifier.size(20.dp).pencil()) {
        val w = size.width
        val sw = 1.8.dp.toPx()
        val st = androidx.compose.ui.graphics.drawscope.Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        fun o(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(w * x, w * y)
        fun ln(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(col, o(x1, y1), o(x2, y2), sw, androidx.compose.ui.graphics.StrokeCap.Round)
        fun eye() {
            drawOval(col, o(0.08f, 0.28f), androidx.compose.ui.geometry.Size(w * 0.84f, w * 0.44f), style = st)
            drawCircle(col, w * 0.11f, o(0.5f, 0.5f))
        }
        when (kind) {
            "info" -> { drawCircle(col, w * 0.42f, o(0.5f, 0.5f), style = st); ln(0.5f, 0.45f, 0.5f, 0.72f); drawCircle(col, w * 0.06f, o(0.5f, 0.3f)) }
            "play" -> {
                val p = androidx.compose.ui.graphics.Path().apply { moveTo(w * 0.28f, w * 0.16f); lineTo(w * 0.84f, w * 0.5f); lineTo(w * 0.28f, w * 0.84f); close() }
                drawPath(p, col)
            }
            "restart" -> {
                drawArc(col, -60f, 290f, false, o(0.16f, 0.16f), androidx.compose.ui.geometry.Size(w * 0.68f, w * 0.68f), style = st)
                ln(0.67f, 0.2f, 0.72f, 0.4f); ln(0.67f, 0.2f, 0.48f, 0.26f)
            }
            "clear" -> {
                drawRoundRect(col, o(0.12f, 0.12f), androidx.compose.ui.geometry.Size(w * 0.76f, w * 0.76f), cornerR(w * 0.1f), style = st)
                ln(0.36f, 0.36f, 0.64f, 0.64f); ln(0.64f, 0.36f, 0.36f, 0.64f)
            }
            "watched" -> eye()
            "unwatched", "hide" -> { eye(); ln(0.14f, 0.86f, 0.86f, 0.14f) }
            "remove" -> { drawCircle(col, w * 0.42f, o(0.5f, 0.5f), style = st); ln(0.3f, 0.5f, 0.7f, 0.5f) }
            "add" -> { drawCircle(col, w * 0.42f, o(0.5f, 0.5f), style = st); ln(0.3f, 0.5f, 0.7f, 0.5f); ln(0.5f, 0.3f, 0.5f, 0.7f) }
            "list" -> { ln(0.12f, 0.25f, 0.88f, 0.25f); ln(0.12f, 0.5f, 0.88f, 0.5f); ln(0.12f, 0.75f, 0.88f, 0.75f) }
            // Autres versions : deux écrans décalés l'un derrière l'autre.
            "versions" -> {
                drawRoundRect(col, o(0.1f, 0.34f), androidx.compose.ui.geometry.Size(w * 0.6f, w * 0.48f), cornerR(w * 0.08f), style = st)
                ln(0.3f, 0.18f, 0.82f, 0.18f); ln(0.9f, 0.26f, 0.9f, 0.62f)
            }
            "image" -> {
                drawRoundRect(col, o(0.1f, 0.18f), androidx.compose.ui.geometry.Size(w * 0.8f, w * 0.64f), cornerR(w * 0.08f), style = st)
                ln(0.18f, 0.72f, 0.42f, 0.46f); ln(0.42f, 0.46f, 0.58f, 0.6f); ln(0.58f, 0.6f, 0.68f, 0.52f); ln(0.68f, 0.52f, 0.84f, 0.72f)
                drawCircle(col, w * 0.06f, o(0.68f, 0.34f))
            }
            // Rappel : cloche (barrée = retirer).
            "bell", "unbell" -> {
                bell(col, sw)
                if (kind == "unbell") ln(0.12f, 0.92f, 0.88f, 0.10f)
            }
            // Enregistrer : anneau et point plein (barré = annuler).
            "rec", "unrec" -> {
                if (kind == "unrec") ln(0.12f, 0.92f, 0.88f, 0.08f)
                drawCircle(col, w * 0.40f, o(0.5f, 0.5f), style = st)
                drawCircle(col, w * 0.19f, o(0.5f, 0.5f))
            }
            // Toute la série : la même icône, avec d'autres épisodes derrière.
            "series", "unseries" -> {
                drawCircle(col, w * 0.27f, o(0.32f, 0.5f), style = st)
                drawCircle(col, w * 0.12f, o(0.32f, 0.5f))
                val sz = androidx.compose.ui.geometry.Size(w * 0.54f, w * 0.54f)
                if (kind == "unseries") ln(0.06f, 0.86f, 0.58f, 0.14f)
                drawArc(col, -50f, 100f, false, o(0.22f, 0.23f), sz, style = st)
                drawArc(col, -50f, 100f, false, o(0.38f, 0.23f), sz, style = st)
            }
            // Arrêter un enregistrement en cours.
            "stop" -> drawRoundRect(col, o(0.2f, 0.2f), androidx.compose.ui.geometry.Size(w * 0.6f, w * 0.6f), cornerR(w * 0.1f))
            // Regarder la chaîne : un écran sur son pied.
            "tv" -> {
                drawRoundRect(col, o(0.08f, 0.18f), androidx.compose.ui.geometry.Size(w * 0.84f, w * 0.54f), cornerR(w * 0.09f), style = st)
                ln(0.34f, 0.88f, 0.66f, 0.88f)
            }
            "rename" -> {
                val p = androidx.compose.ui.graphics.Path().apply { moveTo(w * 0.14f, w * 0.86f); lineTo(w * 0.20f, w * 0.62f); lineTo(w * 0.68f, w * 0.14f); lineTo(w * 0.86f, w * 0.32f); lineTo(w * 0.38f, w * 0.80f); close() }
                drawPath(p, col, style = st)
            }
            else -> drawCircle(col, w * 0.12f, o(0.5f, 0.5f))
        }
    }
}


// Affiches TMDB : taille w342, nette à la taille des cartes et bien plus légère que « original » ou w500.
private val RX_TMDB_POSTER = Regex("(image\\.tmdb\\.org/t/p/)[^/]+/")
// Affiches de secours TMDB pour les titres dont l'image du fournisseur manque ou ne se charge pas.
// "" = cherché, rien trouvé (on ne recherche plus) ; absent = pas encore cherché.
private object PosterFix {
    private val map = HashMap<String, String>()
    private var loaded = false
    private var dirty = 0
    private fun file(c: android.content.Context) = java.io.File(c.filesDir, "poster_fix.json")
    private fun load(c: android.content.Context) {
        if (loaded) return
        loaded = true
        try { val f = file(c); if (f.exists()) { val o = JSONObject(f.readText()); for (k in o.keys()) map[k] = o.optString(k) } } catch (e: Exception) { }
    }
    fun cached(c: android.content.Context, k: String): String? = synchronized(map) { load(c); map[k] }
    private fun save(c: android.content.Context) {
        val o = JSONObject()
        synchronized(map) { for ((k, v) in map) o.put(k, v); dirty = 0 }
        try { file(c).writeText(o.toString()) } catch (e: Exception) { }
    }
    suspend fun find(c: android.content.Context, v: Vod): String = withContext(Dispatchers.IO) {
        val k = vodKey(v)
        cached(c, k)?.let { return@withContext it }
        val key = Tmdb.key(c)
        if (key.isBlank()) return@withContext ""
        val ser = v.kind == "series"
        val tp = if (ser) "tv" else "movie"
        fun url(p: String?) = if (p.isNullOrBlank() || p == "null") "" else "https://image.tmdb.org/t/p/w342$p"
        var res = ""
        try {
            // Le numéro TMDB (fournisseur ou fiche déjà lue), sinon une recherche par titre (avec l'année, puis sans).
            val id = v.tmdb.takeIf { it.isNotBlank() && it != "0" } ?: VodData.cached(c, k)?.tmdbId.orEmpty()
            if (id.isNotBlank()) res = url(VodData.tmdbGet(key, "$tp/$id?language=en-US")?.optString("poster_path"))
            if (res.isEmpty()) {
                val q = URLEncoder.encode(v.title, "UTF-8")
                fun first(yp: String) = VodData.tmdbGet(key, "search/$tp?query=$q&include_adult=false$yp")?.optJSONArray("results")?.optJSONObject(0)?.optString("poster_path")
                val yp = if (v.year.isBlank()) "" else if (ser) "&first_air_date_year=${v.year}" else "&year=${v.year}"
                res = url(first(yp))
                if (res.isEmpty() && yp.isNotEmpty()) res = url(first(""))
            }
        } catch (e: Exception) { return@withContext "" }   // erreur réseau : rien n'est gardé, on réessaiera
        synchronized(map) { map[k] = res; dirty++ }
        if (dirty >= 3) save(c)
        res
    }
}

private fun lightPoster(u: String): String = if (u.contains("image.tmdb.org/t/p/")) RX_TMDB_POSTER.replaceFirst(u, "$1w342/") else u


// ---- Page de détail du film : petits éléments ----

// Qualité lue dans le nom du fournisseur : 4K / HDR / DV (petits badges à côté des infos).
private fun qualityBadges(v: Vod): List<String> =
    RX_VTAGS.findAll(v.name).map { it.value.uppercase().replace("2160P", "4K").replace("2160", "4K").replace("UHD", "4K") }
        .filter { it == "4K" || it == "HDR" || it == "DV" }.distinct().toList()

// Bouton horizontal de la fiche : icône + texte, sélection verre ; barre dorée de progression (Reprendre) ; pastille (Versions).
@Composable
private fun HBtn(label: String, icon: String, req: FocusRequester?, prog: Float = -1f, badge: String = "", onFocused: () -> Unit = {}, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    // Bouton principal : une pastille (plus de grand rectangle), sans contour quand il n'est pas choisi.
    val sh = RoundedCornerShape(50)
    val ink = btnInk(f)
    Box(
        Modifier.then(if (req != null) Modifier.focusRequester(req) else Modifier)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocused() }
            .clip(sh).background(btnBg(f)).cloth(f, true)
            .then(if (f) Modifier.glassFrame(sh, width = 2.dp) else Modifier)
            .clickable { onClick() }
    ) {
        Row(Modifier.height(40.dp).padding(start = 16.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            DIcon(icon, ink)
            Spacer(Modifier.width(10.dp))
            Text(tr(label), color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            if (badge.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text(badge, color = Th.onSel, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(Th.sel).padding(horizontal = 7.dp, vertical = 1.dp))
            }
        }
        // Progression : une fine barre DANS la pastille, au-dessus du bord arrondi (sinon cachée par les coins et le cadre).
        if (prog >= 0f) Box(Modifier.matchParentSize().padding(start = 20.dp, end = 20.dp, bottom = 5.dp)) {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Th.text.copy(alpha = 0.18f))) {
                Box(Modifier.fillMaxWidth(prog.coerceIn(0.03f, 1f)).fillMaxHeight().background(Th.bar))
            }
        }
    }
}

// Action secondaire (comme Netflix) : un petit bouton rond avec son icône ; choisi, il s'allonge et montre son nom.
@Composable
private fun IconBtn(label: String, icon: String, req: FocusRequester? = null, badge: String = "", onFocused: () -> Unit = {}, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sh = RoundedCornerShape(50)
    val ink = btnInk(f)
    Box(
        Modifier.then(if (req != null) Modifier.focusRequester(req) else Modifier)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocused() }
            .clip(sh).background(btnBg(f)).cloth(f, true)
            .then(if (f) Modifier.glassFrame(sh, width = 2.dp) else Modifier)
            .clickable { onClick() }
            .animateContentSize()
    ) {
        Row(Modifier.height(40.dp).padding(horizontal = if (f) 14.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
            DIcon(icon, ink)
            if (f) {
                Spacer(Modifier.width(9.dp))
                Text(tr(label), color = ink, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            }
            if (badge.isNotEmpty()) {
                Spacer(Modifier.width(6.dp))
                Text(badge, color = Th.onSel, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(Th.sel).padding(horizontal = 6.dp, vertical = 1.dp))
            }
        }
    }
}

// Acteur : photo ronde, nom, rôle. OK ouvre sa fiche (biographie + filmographie).
@Composable
private fun CastCircle(p: CastP, req: FocusRequester, onFocused: () -> Unit, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sc by androidx.compose.animation.core.animateFloatAsState(if (f) 1.08f else 1f, label = "cc")
    val sh = CircleShape
    Column(
        Modifier.width(96.dp).focusRequester(req).onFocusChanged { f = it.isFocused; if (it.isFocused) onFocused() }.clickable { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.padding(top = 4.dp).size(78.dp).graphicsLayer { scaleX = sc; scaleY = sc }.selGlow(sh, f).clip(sh).then(if (f) Modifier.glassFrame(sh, width = 2.dp) else Modifier.glassEdge(sh))) {
            ArtBg()
            Text(p.name.split(" ").mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString(""), color = Th.text.copy(alpha = 0.6f), fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
            if (p.photo.isNotBlank()) AsyncImage(model = p.photo, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        // Nom et rôle sur 2 lignes chacun (plus de « Christopher N… »), centrés sous la photo.
        Text(p.name, color = if (f) Th.text else Th.text.copy(alpha = 0.85f), fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        if (p.role.isNotBlank()) Text(if (p.crew) tr(p.role) else p.role, color = Th.sub, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 2.dp))
    }
}

// Titre de la filmographie (TMDB) : affiche, titre, année. Pastille dorée ▶ = disponible chez le fournisseur (OK l'ouvre).
@Composable
private fun CreditCard(c: PCredit, avail: Boolean, req: FocusRequester, onFocused: () -> Unit, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sc by androidx.compose.animation.core.animateFloatAsState(if (f) 1.05f else 1f, label = "cr")
    val sh = RoundedCornerShape(9.dp)
    Column(Modifier.width(104.dp).focusRequester(req).onFocusChanged { f = it.isFocused; if (it.isFocused) onFocused() }.clickable { onClick() }) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f).graphicsLayer { scaleX = sc; scaleY = sc; alpha = if (f || avail) 1f else 0.7f }
                .selGlow(sh, f).clip(sh).then(if (f) Modifier.glassFrame(sh, width = 2.dp) else Modifier.glassEdge(sh))
        ) {
            ArtBg()
            Text(c.title, color = Th.text.copy(alpha = 0.6f), fontSize = 11.sp, maxLines = 3, modifier = Modifier.align(Alignment.Center).padding(6.dp))
            if (c.poster.isNotBlank()) AsyncImage(model = c.poster, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (avail) Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(20.dp).clip(CircleShape).background(Th.sel), contentAlignment = Alignment.Center) {
                DIcon("play", Th.onSel)
            }
        }
        Text(c.title, color = if (f) Th.text else Th.text.copy(alpha = 0.8f), fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
        Text(listOf(c.year, c.role).filter { it.isNotBlank() }.joinToString(" · "), color = Th.sub, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---- Fiche d'une personne : photo, biographie, puis ce qui est disponible chez le fournisseur, puis toute la filmographie ----
@Composable
private fun PersonPage(p: CastP, kind: String, films: List<Vod>, hidden: Map<String, String>, idxHolder: Array<VodIndex?>, onOpen: (Vod) -> Unit, onBack: () -> Unit) {
    val rDens = androidx.compose.ui.platform.LocalDensity.current
    val ctx = LocalContext.current
    BackHandler { onBack() }
    var info by remember(p.pid) { mutableStateOf<PersonInfo?>(null) }
    var loaded by remember(p.pid) { mutableStateOf(false) }
    // Titres de la personne trouvés dans la liste du fournisseur (même type : films ou séries).
    var matched by remember(p.pid) { mutableStateOf<List<Pair<PCredit, Vod>>>(emptyList()) }
    LaunchedEffect(p.pid) {
        val pi = VodTmdb.person(ctx, p.pid)
        info = pi
        if (pi != null) matched = withContext(Dispatchers.Default) {
            val idx = idxHolder[0] ?: VodIndex(films).also { idxHolder[0] = it }
            val tvWanted = kind == "series"
            pi.credits.filter { it.tv == tvWanted }.mapNotNull { c ->
                idx.find(TItem(c.id, c.title, c.orig, c.year)).firstOrNull { vodKey(it) !in hidden }?.let { c to it }
            }.distinctBy { vnorm(it.second.title) }
        }
        loaded = true
    }
    val base = Th.bgBottom
    val ls = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val reqs = remember(p.pid) { HashMap<String, FocusRequester>() }
    fun rq(k: String) = reqs.getOrPut(k) { FocusRequester() }
    val avRs = rememberLazyListState()
    val fmRs = rememberLazyListState()
    val lastIn = remember(p.pid) { intArrayOf(PersonBack.avIdx[p.pid] ?: 0, 0) }   // [disponibles, filmographie]
    // Retour d'un film ouvert depuis cette fiche : la sélection revient sur ce film (pas sur le premier).
    LaunchedEffect(loaded) {
        if (!loaded) return@LaunchedEffect
        val i = lastIn[0].coerceIn(0, (matched.size - 1).coerceAtLeast(0))
        if (i > 0) try { rowTo(avRs, i, rDens, false) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
        delay(120)
        for (k in 0 until 5) { try { rq("av#$i").requestFocus(); break } catch (e: Exception) { }; delay(16) }
    }
    fun scrollTo(i: Int) { scope.launch { try { ls.animateScrollToItem(i) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } } }
    val pi = info
    val credits = pi?.credits.orEmpty().take(80)
    val byId = remember(matched) { matched.associate { (if (it.first.tv) "t" else "m") + it.first.id to it.second } }

    Box(Modifier.fillMaxSize().background(base)) {
        androidx.compose.foundation.lazy.LazyColumn(state = ls, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 200.dp)) {
            item(key = "head") {
                Row(Modifier.fillMaxWidth().padding(start = 48.dp, top = 26.dp, end = 90.dp)) {
                    val sh = RoundedCornerShape(12.dp)
                    Box(Modifier.width(150.dp).aspectRatio(2f / 3f).clip(sh).glassEdge(sh)) {
                        ArtBg()
                        Text(p.name.split(" ").mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString(""), color = Th.text.copy(alpha = 0.6f), fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
                        val ph = pi?.photo?.ifBlank { null } ?: p.photo
                        if (ph.isNotBlank()) AsyncImage(model = ph, contentDescription = p.name, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                    Spacer(Modifier.width(28.dp))
                    Column(Modifier.weight(1f)) {
                        Text(pi?.name?.ifBlank { null } ?: p.name, color = Th.text, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (pi != null) {
                            val age = try {
                                // Âge (ou âge au décès) à partir des dates « aaaa-mm-jj ».
                                fun ymd(t: String) = t.split("-").map { it.toInt() }
                                val bd = ymd(pi.born)
                                val ed = if (pi.died.isNotBlank()) ymd(pi.died) else java.util.Calendar.getInstance().let { listOf(it.get(java.util.Calendar.YEAR), it.get(java.util.Calendar.MONTH) + 1, it.get(java.util.Calendar.DAY_OF_MONTH)) }
                                ed[0] - bd[0] - (if (ed[1] < bd[1] || (ed[1] == bd[1] && ed[2] < bd[2])) 1 else 0)
                            } catch (e: Exception) { -1 }
                            val facts = listOfNotNull(
                                pi.dept.ifBlank { null }?.let { tr(if (it == "Acting") "Actor" else it) },
                                pi.born.ifBlank { null }?.let { tr("Born") + " " + airLabel(it) + (if (age > 0 && pi.died.isBlank()) " ($age)" else "") },
                                pi.place.ifBlank { null },
                                pi.died.ifBlank { null }?.let { tr("Died") + " " + airLabel(it) + (if (age > 0) " ($age)" else "") }
                            )
                            Text(facts.joinToString("  ·  "), color = Th.sub, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                            Text(
                                // Premier paragraphe seulement (comme Apple TV / Netflix) : court, et jamais coupé au milieu.
                                pi.bio.split(Regex("\\n\\s*\\n|\\n")).map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: tr("No biography available."), color = Th.text.copy(alpha = 0.9f), fontSize = 14.sp, lineHeight = 20.sp,
                                maxLines = 7, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 12.dp).widthIn(max = 640.dp)
                            )
                        } else if (!loaded) Box(Modifier.padding(top = 20.dp)) { VLoading("") }
                        else Text(tr("No information found for this person."), color = Th.sub, fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp))
                    }
                }
            }
            item(key = "avail") {
                Column(Modifier.fillMaxWidth().padding(top = 26.dp)) {
                    Text(tr((if (kind == "series") "Series" else "Movies") + " in your list") + (if (matched.isNotEmpty()) "  ·  ${matched.size}" else ""),
                        color = Th.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 48.dp))
                    if (!loaded) Box(Modifier.padding(start = 48.dp, top = 16.dp)) { VLoading("") }
                    else if (matched.isEmpty()) Text(tr("None of their " + (if (kind == "series") "series" else "movies") + " are available from your provider."), color = Th.sub, fontSize = 13.sp, modifier = Modifier.padding(start = 48.dp, top = 10.dp))
                    else Box(Modifier.fillMaxWidth()) {
                        LazyRow(state = avRs, contentPadding = PaddingValues(start = 8.dp, end = 200.dp, top = 14.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.padding(start = 40.dp).onPreviewKeyEvent { ev ->
                                ev.type == KeyEventType.KeyDown && (ev.key == Key.DirectionUp || ev.key == Key.DirectionDown)
                            }) {
                            items(matched.size, key = { vodKey(matched[it].second) }) { i ->
                                val x = matched[i].second
                                VCard(x, null, rq("av#$i"), {}, {
                                    lastIn[0] = i; PersonBack.avIdx[p.pid] = i
                                    scope.launch { try { rowTo(avRs, i, rDens) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } }
                                }) { onOpen(x) }
                            }
                        }
                        EdgeFade(Modifier.matchParentSize(), base)
                    }
                }
            }
        }
    }
}


// Fondu au bord droit d'une rangée : les affiches suivantes s'y fondent (pas de coupure nette).
@Composable
private fun EdgeFade(modifier: Modifier, base: Color) {
    Box(modifier, contentAlignment = Alignment.CenterEnd) {
        Box(Modifier.width(if (Th.deep) 36.dp else 90.dp).fillMaxHeight().background(Brush.horizontalGradient(0f to Color.Transparent, 1f to base)))
    }
}


private val AZ_LETTERS: List<Char> = listOf('#') + ('A'..'Z')


// Langue d'une version d'après le pays de sa catégorie (FR → French…) ; vide si inconnu.
private fun langOfCountry(c: String): String = when (c.uppercase()) {
    "FR", "BE", "CH", "CA_FR" -> "French"
    "ES", "MX", "LATAM", "LAT" -> "Spanish"
    "UK", "US", "EN", "GB", "IE", "AU" -> "English"
    "PT", "BR" -> "Portuguese"
    "IT" -> "Italian"
    "DE", "AT" -> "German"
    "NL" -> "Dutch"
    "AR", "MA", "DZ", "TN", "EG", "SA" -> "Arabic"
    "TR" -> "Turkish"
    "PL" -> "Polish"
    else -> ""
}


// Version préférée d'un film (même numéro TMDB, sinon même titre + année) : rouverte et lue par défaut.
private object VerPref {
    private fun sp(c: android.content.Context) = c.getSharedPreferences("vod_ver", 0)
    private fun k(v: Vod) = if (v.tmdb.isNotBlank() && v.tmdb != "0") "t:${v.kind}:${v.tmdb}" else "n:${v.kind}:${vnorm(v.title)}|${v.year}"
    fun get(c: android.content.Context, v: Vod): String? = sp(c).getString(k(v), null)
    // Gardée sous la clé du titre ouvert ET celle de la version (elles diffèrent si une version n'a pas de numéro TMDB).
    fun set(c: android.content.Context, opened: Vod, chosen: Vod) { sp(c).edit().putString(k(opened), vodKey(chosen)).putString(k(chosen), vodKey(chosen)).apply() }
}

// ---------------------------------------------------------------------------
// Direct → VOD (comme Sky / Google TV) : le programme en cours d'une chaîne est-il dans les films / séries du fournisseur ?
// Si oui : badge « In your VOD » dans le bandeau et bouton « From the start » dans le mini lecteur, qui ouvre sa page.
// Identification fiable : le titre du guide est cherché sur TMDB (français, espagnol, anglais) ; on ne garde un
// résultat que si son titre (ou titre d'origine) est exactement celui du guide, puis on compare son identifiant TMDB
// (et titre + année) avec le catalogue. Sans clé TMDB : seulement un titre exactement identique.
// Résultat gardé en mémoire par titre (aucune nouvelle requête pour un programme déjà vu).
// ---------------------------------------------------------------------------
// Résultat : la clé du titre dans Films / Séries et son type (la page complète n'est chargée qu'en l'ouvrant).
data class LiveHit(val key: String, val kind: String, val tmdb: String = "", val title: String = "", val orig: String = "", val year: String = "")

// Année du film écrite dans la description du guide : « 1969 | TP | ★6.0/10 … », « Titre | 1969 | … », « (1969) … », « Año: 1969 ».
// Une année dans une phrase (« En 1969, un homme… ») ne compte pas.
private val RX_DYEAR = listOf(
    Regex("(?:^|\\|)\\s*((?:19|20)\\d{2})\\s*\\|"),
    Regex("^\\s*[(\\[]((?:19|20)\\d{2})[)\\]]"),
    Regex("(?i)\\b(?:year|ann[ée]e|año|jahr|anno)\\s*:\\s*((?:19|20)\\d{2})\\b")
)
internal fun guideYear(desc: String): Int? {
    val d = desc.trimStart().take(160)
    for (rx in RX_DYEAR) rx.find(d)?.let { return it.groupValues[1].toInt() }
    return null
}

object LiveVod {
    // Petit index (identifiants TMDB, titres nettoyés, années) gardé dans un fichier : lu en une fraction de seconde
    // au démarrage, au lieu des deux gros catalogues. Refait seulement quand un catalogue a changé.
    private class Lite(val ts: Long, val byTmdb: HashMap<String, String>, val byTY: HashMap<String, String>, val byT: HashMap<String, String>)
    private val lite = HashMap<String, Lite>()                // "movie" / "series"
    private val memo = HashMap<String, LiveHit?>()             // titre + indices du guide -> résultat
    @Volatile var lastKey = 0L                                 // dernière touche (préparation seulement au calme)
    // Change quand l'index devient prêt : le bandeau refait sa recherche pour la chaîne en cours.
    var ready by mutableStateOf(0)
    // Ouvert depuis le direct : Retour depuis la page du titre revient directement à la chaîne.
    var fromLive = false
    // Chaque appui sur « From the start » : la page des films relance l'ouverture du titre.
    var openTick by mutableStateOf(0)
    // Titre demandé depuis le direct : sert à le retrouver si le fournisseur a changé son identifiant.
    var pending: LiveHit? = null
    fun refind(films: List<Vod>, h: LiveHit): Vod? {
        if (h.tmdb.isNotBlank()) films.firstOrNull { it.tmdb == h.tmdb }?.let { return it }
        val names = listOf(vnorm(h.title), vnorm(h.orig)).filter { it.isNotEmpty() }.distinct()
        if (names.isEmpty()) return null
        if (h.year.isNotBlank()) films.firstOrNull { it.year == h.year && vnorm(it.title) in names }?.let { return it }
        val y = h.year.toIntOrNull()
        return films.firstOrNull { vnorm(it.title) in names && (y == null || it.year.toIntOrNull()?.let { vy -> kotlin.math.abs(vy - y) <= 1 } != false) }
    }

    private fun liteFile(c: android.content.Context, kind: String) = java.io.File(c.filesDir, "livevod_$kind.gz")
    private fun catFile(c: android.content.Context, kind: String) = java.io.File(c.filesDir, if (kind == "series") "ser_catalog.gz" else "vod_catalog.gz")

    // Date du catalogue enregistré (lue dans son en-tête, sans lire tout le fichier).
    private fun catTs(c: android.content.Context, kind: String): Long = try {
        val f = catFile(c, kind)
        if (!f.exists()) 0L else java.io.DataInputStream(java.util.zip.GZIPInputStream(f.inputStream().buffered(4096))).use { i -> i.readInt(); i.readLong() }
    } catch (e: Exception) { 0L }

    private fun readLite(c: android.content.Context, kind: String): Lite? = try {
        val f = liteFile(c, kind)
        if (!f.exists()) null else java.io.DataInputStream(java.util.zip.GZIPInputStream(f.inputStream().buffered(65536))).use { i ->
            val ts = i.readLong()
            val a = HashMap<String, String>(); val b = HashMap<String, String>(); val t = HashMap<String, String>()
            repeat(i.readInt()) { a[i.readUTF()] = i.readUTF() }
            repeat(i.readInt()) { b[i.readUTF()] = i.readUTF() }
            repeat(i.readInt()) { t[i.readUTF()] = i.readUTF() }
            Lite(ts, a, b, t)
        }
    } catch (e: Exception) { null }

    // Construit le petit index depuis le catalogue complet (une fois, après un changement de catalogue).
    private fun buildLite(c: android.content.Context, kind: String, ts: Long): Lite? {
        val cat = VodCatalog.disk(c, kind) ?: return null
        val a = HashMap<String, String>(); val b = HashMap<String, String>(); val t = HashMap<String, String>()
        for (v in cat.films) {
            val k = vodKey(v)
            if (k in VodPrefs.hidVods) continue
            if (Lock.on && v.cat in VodPrefs.lockCats) continue      // verrouillé : jamais proposé depuis le direct
            if (v.tmdb.isNotBlank() && v.tmdb != "0") a.putIfAbsent(v.tmdb, k)
            val n = vnorm(v.title)
            if (n.isEmpty()) continue
            if (v.year.isNotBlank()) b.putIfAbsent("$n|${v.year}", k)
            t.putIfAbsent(n, k + "|" + v.year)
        }
        try {
            val tmp = java.io.File(c.filesDir, "livevod_$kind.tmp")
            java.io.DataOutputStream(java.util.zip.GZIPOutputStream(tmp.outputStream().buffered(65536))).use { o ->
                o.writeLong(ts)
                o.writeInt(a.size); for ((x, y) in a) { o.writeUTF(x); o.writeUTF(y) }
                o.writeInt(b.size); for ((x, y) in b) { o.writeUTF(x); o.writeUTF(y) }
                o.writeInt(t.size); for ((x, y) in t) { o.writeUTF(x); o.writeUTF(y) }
            }
            tmp.renameTo(liteFile(c, kind))
        } catch (e: Exception) { }
        return Lite(ts, a, b, t)
    }

    // L'index sera refait (catégories verrouillées changées).
    fun forget(c: android.content.Context) {
        for (k in listOf("movie", "series")) try { liteFile(c, k).delete() } catch (e: Exception) { }
        lite.clear(); synchronized(memo) { memo.clear() }; ready++
    }
    // Préparation au démarrage : en tâche de fond de basse priorité, seulement après quelques secondes sans touche.
    suspend fun warm(ctx: android.content.Context) = withContext(Dispatchers.IO) {
        while (System.currentTimeMillis() - lastKey < 5000L) kotlinx.coroutines.delay(1000)
        val t = Thread.currentThread(); val oldP = t.priority
        try {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_LOWEST)
            for (kind in listOf("movie", "series")) {
                val ts = catTs(ctx, kind)
                if (ts == 0L) continue
                if (lite[kind]?.ts == ts) continue   // déjà prêt et à jour
                val l = readLite(ctx, kind)?.takeIf { it.ts == ts } ?: run {
                    // Catalogue changé : on attend de nouveau le calme avant le travail plus lourd.
                    while (System.currentTimeMillis() - lastKey < 5000L) kotlinx.coroutines.delay(1000)
                    VodPrefs.load(ctx)
                    buildLite(ctx, kind, ts)
                }
                if (l != null) { lite[kind] = l; synchronized(memo) { memo.clear() }; ready++ }
            }
        } catch (e: Exception) {
        } finally {
            try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DEFAULT) } catch (e: Exception) { }
            t.priority = oldP
        }
    }

    // Film trouvé par son titre seul : le catalogue ne donne ni son année ni son identifiant TMDB.
    private fun blind(k: String, id: String): Boolean {
        val l = lite["movie"] ?: return false
        return l.byTmdb[id] != k && l.byTY.none { it.value == k }
    }

    private fun lookup(kind: String, id: String, title: String, orig: String, year: String): String? {
        val l = lite[kind] ?: return null
        l.byTmdb[id]?.let { return it }
        val a = vnorm(title); val b = vnorm(orig)
        l.byTY["$a|$year"]?.let { return it }
        if (b.isNotEmpty()) l.byTY["$b|$year"]?.let { return it }
        // Sans année chez le fournisseur : même titre, année absente ou à un an près.
        val y = year.toIntOrNull()
        for (n in listOf(a, b).distinct().filter { it.isNotEmpty() }) {
            val e = l.byT[n] ?: continue
            val vy = e.substringAfterLast('|').toIntOrNull()
            // Sans année, mais son identifiant TMDB dit que c'est un autre film.
            if (vy == null && l.byTmdb.any { it.value == e.substringBeforeLast('|') && it.key != id }) continue
            if (vy == null || (y != null && kotlin.math.abs(vy - y) <= 1)) return e.substringBeforeLast('|')
        }
        return null
    }

    // ---- Le programme du guide est-il vraiment ce film / cette série ? ----
    // Le titre seul ne suffit pas (« Jules », documentaire de 25 min en 3 épisodes, n'est pas le film « Jules » de 1 h 30).
    // On compare aussi : la durée du créneau, le même titre plusieurs fois de suite (= série), le genre et l'année du guide.
    // Dans le doute : rien (un badge absent ne gêne pas, un mauvais film si).
    class Hint(val clean: String, val q: String, val min: Int, val epi: Boolean, val filmCat: Boolean, val serCat: Boolean,
               val doc: Boolean, val other: Boolean, val year: Int?, val hasSub: Boolean,
               val whole: Int = min) {      // film coupé en deux par un flash : durée du début de la 1re partie à la fin de la dernière
        val short = q.length <= 8 && !clean.trim().contains(' ')        // « Jules », « Rome » : titres très courants
        val movieOk = !epi && !other && !(serCat && !filmCat)
        val seriesOk = !other && !(filmCat && !serCat && !epi)
        val key = "$q|$min|$whole|$epi|$filmCat|$serCat|$doc|$other|${year ?: 0}|${short && hasSub}"
        // Durée : un film ne tient pas dans un créneau plus court que lui (12 % de marge : guides arrondis, générique coupé) ;
        // avec la publicité le créneau peut être nettement plus long. Durée du film inconnue : au moins 1 heure.
        fun fits(runtime: Int) = one(min, runtime) || (whole != min && one(whole, runtime))
        private fun one(m: Int, runtime: Int) = if (runtime > 0) m >= runtime * 0.88 && m <= runtime * 2.5 + 15 else m >= 60
    }
    private val RX_FILMC = Regex("film|movie|\\bcine|cin[ée]ma|pel[ií]cula|spielfilm")
    private val RX_SERC = Regex("s[ée]rie|serial|feuilleton|sitcom|\\bsoap|telenovela|episod")
    private val RX_DOCC = Regex("docu|doku|reportage|magazin")
    private val RX_OTHERC = Regex("\\bnews|\\bsports?\\b|deporte|journal|\\bjt\\b|weather|m[ée]t[ée]o|noticias|informati|talk|d[ée]bat|game show|\\bjeux?\\b|concurso|t[ée]l[ée][- ]?r[ée]alit[ée]")
    fun hint(p: Prog?, around: List<Prog>?): Hint? {
        if (p == null) return null
        val (clean, y) = cleanTitle(p.title)
        val q = vnorm(clean)
        if (q.length < 2) return null
        val min = ((p.stop - p.start) / 60000L).toInt()
        val near = 12 * 60000L
        // Même titre juste avant ou juste après sur la chaîne : des épisodes.
        val twice = min < 75 && around != null && around.any { x ->
            x.start != p.start && (kotlin.math.abs(x.start - p.stop) <= near || kotlin.math.abs(x.stop - p.start) <= near) && vnorm(cleanTitle(x.title).first) == q
        }
        val c = p.cat.lowercase()
        // « Movie/Drama » (guides anglais) sert aussi aux séries : ne dit rien.
        val dvb = c.contains("movie") && c.contains("drama")
        val film = !dvb && RX_FILMC.containsMatchIn(c)
        val ser = RX_SERC.containsMatchIn(c)
        // Le guide dit « film » et le même titre revient après une courte coupure (ITV : « FYI Daily » au milieu) : ses deux parties, pas des épisodes.
        val season = (hintOf(p)?.season ?: 0) > 0
        // Collé au précédent sans coupure : des épisodes, comme avant.
        val glued = around != null && around.any { x -> x.start != p.start && (kotlin.math.abs(x.start - p.stop) < 60000L || kotlin.math.abs(x.stop - p.start) < 60000L) && vnorm(cleanTitle(x.title).first) == q }
        val cut = film && !ser && !season && !glued
        val whole = if (cut && around != null) filmSpan(p, around) { vnorm(cleanTitle(it.title).first) == q } else min
        return Hint(clean, q, min, (twice && !cut) || season, film, ser, !film && RX_DOCC.containsMatchIn(c),
            !film && !ser && RX_OTHERC.containsMatchIn(c), y.toIntOrNull() ?: guideYear(p.desc), p.sub.isNotBlank(), whole)
    }

    // Minutes du début de la première partie à la fin de la dernière ; les parties se suivent à 12 min près.
    internal fun filmSpan(p: Prog, around: List<Prog>, same: (Prog) -> Boolean): Int {
        val near = 12 * 60000L
        val l = around.filter { kotlin.math.abs(it.start - p.start) < 6 * 3_600_000L && same(it) }.sortedBy { it.start }
        var a = p.start; var b = p.stop
        for (x in l) if (x.start >= b && x.start - b <= near) b = x.stop
        for (x in l.asReversed()) if (x.stop <= a && a - x.stop <= near) a = x.start
        return ((b - a) / 60000L).toInt()
    }

    // Seulement en mémoire : si l'index n'est pas encore prêt, pas de badge (aucun travail lourd ici).
    suspend fun find(ctx: android.content.Context, p: Prog?, around: List<Prog>?): LiveHit? = withContext(Dispatchers.IO) {
        if (lite.isEmpty()) return@withContext null
        val hn = hint(p, around) ?: return@withContext null
        synchronized(memo) { if (memo.containsKey(hn.key)) return@withContext memo[hn.key] }
        val r = try { search(ctx, hn) } catch (e: Exception) { null }
        synchronized(memo) { memo[hn.key] = r }
        withContext(Dispatchers.Main) { memoTick++ }
        r
    }
    // Résultat déjà connu, sans réseau : recherche déjà faite, sinon titre identique au catalogue (titres assez longs, sans aucun doute).
    var memoTick by mutableStateOf(0)
    fun quick(p: Prog?, around: List<Prog>?): LiveHit? {
        if (lite.isEmpty()) return null
        val hn = hint(p, around) ?: return null
        synchronized(memo) { if (memo.containsKey(hn.key)) return memo[hn.key] }
        if (hn.short || hn.doc) return null
        return byTitle(hn, emptySet(), sure = true)
    }
    // Titre identique dans le catalogue (sans TMDB).
    private fun byTitle(hn: Hint, no: Set<String>, sure: Boolean = false): LiveHit? {
        fun pick(kind: String): LiveHit? {
            val e = lite[kind]?.byT?.get(hn.q) ?: return null
            val vy = e.substringAfterLast('|').toIntOrNull()
            if (sure && kind == "movie" && hn.year != null && vy == null) return null     // année du guide invérifiable ici : find() tranchera
            if (kind == "movie" && hn.year != null && vy != null && kotlin.math.abs(vy - hn.year) > 1) return null
            return LiveHit(e.substringBeforeLast('|'), kind, title = hn.clean).takeIf { it.key !in no }
        }
        if (hn.movieOk && !hn.doc && hn.fits(0)) pick("movie")?.let { return it }
        if (seriesSure(hn)) pick("series")?.let { return it }
        return null
    }
    // Série : il faut un indice (épisodes à la suite, saison, genre…) si le titre est un seul mot court ; un long créneau est plutôt un film.
    private fun seriesSure(hn: Hint) = hn.seriesOk && (hn.epi || hn.serCat || (hn.min < 75 && (!hn.short || hn.hasSub)) || (!hn.short && hn.min < 130))
    // Ouvert depuis le guide : Retour y ramène.
    var backTo = ""

    private fun search(ctx: android.content.Context, hn: Hint): LiveHit? {
        val key = Tmdb.key(ctx)
        val q = hn.q
        val no = HashSet<String>()          // écartés après vérification : la recherche par titre seul ne les reprend pas
        if (key.isNotBlank() && (hn.movieOk || hn.seriesOk)) {
            for (lang in listOf("fr-FR", "es-ES", "en-US")) {
                val res = VodData.tmdbGet(key, "search/multi?language=$lang&query=" + URLEncoder.encode(hn.clean, "UTF-8"))?.optJSONArray("results") ?: continue
                // Le guide donne l'année et un autre film du même titre existe : sans année ni identifiant dans le catalogue, impossible de savoir lequel c'est.
                val twins = hn.year != null && (0 until res.length()).any { i ->
                    val o = res.optJSONObject(i)
                    o != null && o.optString("media_type") == "movie" && (vnorm(o.optString("title")) == q || vnorm(o.optString("original_title")) == q) &&
                        o.optString("release_date").take(4).toIntOrNull()?.let { kotlin.math.abs(it - hn.year!!) > 1 } == true
                }
                for (i in 0 until minOf(6, res.length())) {
                    val o = res.optJSONObject(i) ?: continue
                    val tv = o.optString("media_type") == "tv"
                    if (!tv && o.optString("media_type") != "movie") continue
                    val t = if (tv) o.optString("name") else o.optString("title")
                    val orig = if (tv) o.optString("original_name") else o.optString("original_title")
                    // Même œuvre seulement : titre exactement identique à celui du guide.
                    if (vnorm(t) != q && vnorm(orig) != q) continue
                    val y = (if (tv) o.optString("first_air_date") else o.optString("release_date")).take(4)
                    val kind = if (tv) "series" else "movie"
                    val id = o.optString("id")
                    val k = lookup(kind, id, t, orig, y) ?: continue
                    if (k in no) continue
                    val hit = LiveHit(k, kind, id, t, orig, y)
                    // Le guide dit « documentaire » et TMDB dit autre chose (99 = documentaire ; 10763 / 10764 / 10767 = info, téléréalité, talk) : pas la même œuvre.
                    val gs = o.optJSONArray("genre_ids")
                    val notDoc = hn.doc && gs != null && gs.length() > 0 && (0 until gs.length()).none { gs.optInt(it).let { g -> g == 99 || (tv && (g == 10763 || g == 10764 || g == 10767)) } }
                    val ok = when {
                        notDoc -> false
                        tv -> seriesSure(hn)
                        !hn.movieOk -> false
                        twins && blind(k, id) -> false
                        hn.year != null && y.toIntOrNull()?.let { kotlin.math.abs(it - hn.year) > 1 } == true -> false
                        else -> hn.fits(VodData.tmdbGet(key, "movie/$id")?.optInt("runtime", 0) ?: 0)
                    }
                    if (ok) return hit
                    no.add(k)
                }
            }
        }
        // Sans clé TMDB (ou rien trouvé) : titre exactement identique dans le catalogue, avec les mêmes vérifications.
        return byTitle(hn, no)
    }

    // Ouvre la page du titre dans Films / Séries.
    // Épisode indiqué par le guide (numéros de saison / d'épisode, ou titre de l'épisode) : la page de la série
    // s'ouvre avec la sélection sur cet épisode (bouton principal « Play / Resume » dessus). Rien trouvé : page normale.
    data class EpHint(val season: Int, val ep: Int, val name: String, val desc: String = "")
    var epHint: EpHint? = null
    private val RX_SE = listOf(
        Regex("(?i)\\b[ST](\\d{1,3})\\s*[·.:-]?\\s*E(?:p(?:isode)?)?\\.?\\s*(\\d{1,4})\\b"),
        Regex("(?i)\\b(\\d{1,2})x(\\d{1,3})\\b"),
        Regex("(?i)\\b(?:saison|season|temporada|stagione|staffel)\\s*(\\d{1,3})\\W+(?:[ée]pisod[eio]o?|episode|episodio|folge|cap[ií]tulo)\\s*(\\d{1,4})\\b")
    )
    // Longueur du repère « S3 E7 » s'il ouvre le texte.
    fun leadTag(d: String): Int? = RX_SE.firstNotNullOfOrNull { rx -> rx.find(d)?.takeIf { it.range.first == 0 }?.let { it.range.last + 1 } }
    fun hintOf(p: Prog?): EpHint? {
        if (p == null) return null
        var s = 0; var e = 0
        for (txt in listOf(p.sub, p.title, p.desc.lineSequence().firstOrNull().orEmpty())) {
            for (rx in RX_SE) { val m = rx.find(txt) ?: continue; s = m.groupValues[1].toIntOrNull() ?: 0; e = m.groupValues[2].toIntOrNull() ?: 0; break }
            if (s > 0 && e > 0) break
        }
        // Titre de l'épisode : le sous-titre sans le repère « T3 E7 · ».
        var name = p.sub.lineSequence().firstOrNull().orEmpty()
        for (rx in RX_SE) name = rx.replace(name, "")
        name = name.trim(' ', '·', '-', ':', '.', ',', '|').trim()
        // Beaucoup de chaînes écrivent le titre de l'épisode au début de la description : gardée pour l'y chercher.
        val desc = dropCredits(p.desc).trim().take(400)
        if (s <= 0 && name.length < 3 && desc.isEmpty()) return null
        return EpHint(s, e, name, desc)
    }
    fun open(h: LiveHit) {
        VodState.kind = if (h.kind == "series") "series" else "movie"
        VodState.mode = "home"; VodState.rowKey = ""; VodState.cat = ""; VodState.vodId = 0
        VodState.detailKey = h.key
        fromLive = true
        pending = h
        openTick++
    }
}


// ---------------------------------------------------------------------------
// Bande-annonce : cherchée sur TMDB (vidéos du film / de la série, YouTube), dans la langue du pays d'abord, puis en anglais.
// ---------------------------------------------------------------------------
object Trailer {
    private val memo = HashMap<String, String?>()
    suspend fun find(ctx: android.content.Context, tid: String, tv: Boolean, lang: String): String? = withContext(Dispatchers.IO) {
        val key = Tmdb.key(ctx)
        if (key.isBlank() || tid.isBlank()) return@withContext null
        val mk = (if (tv) "tv/" else "movie/") + tid + "|" + lang
        if (memo.containsKey(mk)) return@withContext memo[mk]
        var best: String? = null
        for (l in listOf(lang.take(2), "en").filter { it.isNotBlank() }.distinct()) {
            val res = try { VodData.tmdbGet(key, (if (tv) "tv/" else "movie/") + tid + "/videos?language=" + l)?.optJSONArray("results") } catch (e: Exception) { null } ?: continue
            var score = -1
            for (i in 0 until res.length()) {
                val o = res.optJSONObject(i) ?: continue
                if (o.optString("site") != "YouTube") continue
                val t = o.optString("type")
                val sc = (if (t == "Trailer") 4 else if (t == "Teaser") 2 else 0) + (if (o.optBoolean("official")) 1 else 0)
                if (sc > score && (t == "Trailer" || t == "Teaser")) { score = sc; best = o.optString("key") }
            }
            if (best != null) break
        }
        memo[mk] = best
        best
    }
}

// Lecteur de bande-annonce dans l'app (page "embed" officielle de YouTube), plein écran, dans sa propre fenêtre :
// la vidéo d'une page web s'affiche sous sa fenêtre, une fenêtre à part (comme une appli de bande-annonce) la montre
// correctement (dans l'écran de l'app, on entendait le son sans voir l'image).
// OK : pause / lecture ; Gauche / Droite et ⏪ ⏩ : −10 s / +10 s ; Retour : fermer. Fin de la vidéo : fermeture.
// Sans barre de progression ni boutons (comme WuPlay). Vidéo dont l'intégration est interdite : l'appli YouTube s'ouvre.
@Composable
fun TrailerPlayer(videoKey: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val close by rememberUpdatedState(onClose)
    val closed = remember { booleanArrayOf(false) }
    fun done() { if (!closed[0]) { closed[0] = true; close() } }
    val embedUrl = "https://www.youtube.com/embed/$videoKey?autoplay=1&controls=0&rel=0&playsinline=1&iv_load_policy=3&fs=0&disablekb=1"
    val hook = """(function(){var t=0;function h(){
  var er=document.querySelector('.ytp-error');if(er&&er.offsetParent!==null){Elite.failed();return;}
  var v=document.querySelector('video');
  if(!v){if(++t<48){setTimeout(h,250);}else{Elite.failed();}return;}
  if(!v.__elite){v.__elite=1;v.addEventListener('ended',function(){Elite.ended();});}
  var p=v.play();if(p&&p.catch)p.catch(function(){var b=document.querySelector('.ytp-large-play-button');if(b)b.click();});
}h();})();"""
    val toggleJs = "(function(){var v=document.querySelector('video');if(v){if(v.paused)v.play();else v.pause();}})();"
    fun skipJs(s: Int) = "(function(){var v=document.querySelector('video');if(v){v.currentTime=Math.max(0,v.currentTime+(" + s + "));}})();"
    // Fond noir sous la fenêtre de la bande-annonce (pendant son ouverture / sa fermeture).
    Box(Modifier.fillMaxSize().background(Color.Black))
    DisposableEffect(videoKey) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        val wv = android.webkit.WebView(ctx).apply {
            isFocusable = false; isFocusableInTouchMode = false
            setBackgroundColor(android.graphics.Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            webChromeClient = android.webkit.WebChromeClient()
            webViewClient = object : android.webkit.WebViewClient() {
                override fun onPageFinished(view: android.webkit.WebView?, url: String?) {
                    if (url != null && url.contains("/embed/")) view?.evaluateJavascript(hook, null)
                }
            }
            addJavascriptInterface(object {
                @android.webkit.JavascriptInterface fun ended() { main.post { done() } }
                @android.webkit.JavascriptInterface fun failed() {
                    main.post {
                        // Intégration refusée : l'appli YouTube (ou une autre appli vidéo) ouvre la vidéo.
                        try {
                            ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("vnd.youtube:$videoKey")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (e: Exception) {
                            try { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://www.youtube.com/watch?v=$videoKey")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e2: Exception) { }
                        }
                        done()
                    }
                }
            }, "Elite")
        }
        fun js(code: String) { try { wv.evaluateJavascript(code, null) } catch (e: Exception) { } }
        val dlg = android.app.Dialog(ctx, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dlg.setContentView(wv)
        dlg.setOnKeyListener { _, code, ev ->
            val up = ev.action == android.view.KeyEvent.ACTION_UP
            val down = ev.action == android.view.KeyEvent.ACTION_DOWN
            when (code) {
                android.view.KeyEvent.KEYCODE_BACK, android.view.KeyEvent.KEYCODE_ESCAPE -> { if (up) done(); true }
                android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER, android.view.KeyEvent.KEYCODE_NUMPAD_ENTER,
                android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, android.view.KeyEvent.KEYCODE_MEDIA_PLAY, android.view.KeyEvent.KEYCODE_MEDIA_PAUSE -> { if (up) js(toggleJs); true }
                android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_MEDIA_REWIND -> { if (down) js(skipJs(-10)); true }
                android.view.KeyEvent.KEYCODE_DPAD_RIGHT, android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { if (down) js(skipJs(10)); true }
                android.view.KeyEvent.KEYCODE_DPAD_UP, android.view.KeyEvent.KEYCODE_DPAD_DOWN -> true
                else -> false
            }
        }
        dlg.setOnDismissListener { done() }
        try { dlg.show() } catch (e: Exception) { done() }
        wv.loadUrl(embedUrl, mapOf("Referer" to "https://www.themoviedb.org/"))
        onDispose {
            try { wv.loadUrl("about:blank"); wv.destroy() } catch (e: Exception) { }
            try { if (dlg.isShowing) dlg.dismiss() } catch (e: Exception) { }
        }
    }
}


// Langue / pays de la catégorie parcourue -> codes TMDB.
private fun langCodeOf(name: String): String = when (name) {
    "French" -> "fr"; "Spanish" -> "es"; "English" -> "en"; "Portuguese" -> "pt"; "Italian" -> "it"
    "German" -> "de"; "Dutch" -> "nl"; "Arabic" -> "ar"; else -> "en"
}
private fun regionOf(name: String): String = when (name) {
    "French" -> "FR"; "Spanish" -> "ES"; "English" -> "GB"; "Portuguese" -> "PT"; "Italian" -> "IT"
    "German" -> "DE"; "Dutch" -> "NL"; else -> "US"
}

// Âge conseillé (TMDB) : films -> release_dates, séries -> content_ratings. Pays demandé, sinon États-Unis.
object Cert {
    private val memo = HashMap<String, String>()
    suspend fun find(ctx: android.content.Context, tid: String, tv: Boolean, region: String): String = withContext(Dispatchers.IO) {
        val key = Tmdb.key(ctx)
        if (key.isBlank() || tid.isBlank()) return@withContext ""
        val mk = (if (tv) "tv/" else "movie/") + tid + "|" + region
        memo[mk]?.let { return@withContext it }
        // Gardé sur l'appareil : 6 mois s'il y a un âge, 2 semaines s'il n'y en a pas (TMDB peut l'ajouter plus tard).
        val sp = ctx.getSharedPreferences("certs", 0)
        sp.getString(mk, null)?.let { raw ->
            val c = raw.substringBefore('|'); val ts = raw.substringAfter('|').toLongOrNull() ?: 0L
            val maxAge = if (c.isNotBlank()) 180L * 86400000L else 14L * 86400000L
            if (System.currentTimeMillis() - ts < maxAge) { memo[mk] = c; return@withContext c }
        }
        val byC = HashMap<String, String>()
        try {
            val o = VodData.tmdbGet(key, (if (tv) "tv/" else "movie/") + tid + (if (tv) "/content_ratings" else "/release_dates"))
            val res = o?.optJSONArray("results")
            if (res != null) for (i in 0 until res.length()) {
                val r = res.optJSONObject(i) ?: continue
                val c = r.optString("iso_3166_1")
                val cert = if (tv) r.optString("rating") else {
                    val d = r.optJSONArray("release_dates")
                    (0 until (d?.length() ?: 0)).mapNotNull { d?.optJSONObject(it)?.optString("certification")?.trim()?.ifBlank { null } }.firstOrNull().orEmpty()
                }
                if (cert.isNotBlank()) byC[c] = cert.trim()
            }
        } catch (e: Exception) { }
        val reg = if (byC.containsKey(region)) region else "US"
        var out = byC[reg].orEmpty()
        // France : âge sous la forme « -12 » ; « U » / « TP » = tous publics.
        if (reg == "FR") out = when {
            out.equals("U", true) || out.equals("TP", true) || out == "0" -> "TP"
            out.toIntOrNull() != null -> "-$out"
            else -> out
        }
        memo[mk] = out
        try { sp.edit().putString(mk, out + "|" + System.currentTimeMillis()).apply() } catch (e: Exception) { }
        out
    }
}

// Notes fiables (comme Google TV / Plex) : IMDb et Rotten Tomatoes (OMDb, si une clé est donnée), sinon la note TMDB
// (seulement avec assez de votes). La note du fournisseur n'est plus affichée. Gardées sur l'appareil, revues chaque semaine.
object Scores {
    data class S(val tmdb: Double, val votes: Int, val imdb: String, val rt: String)
    private val mem = HashMap<String, S>()
    fun omdbKey(ctx: android.content.Context): String = ctx.getSharedPreferences("scores", 0).getString("omdb_key", "").orEmpty()
    fun setOmdbKey(ctx: android.content.Context, k: String) {
        ctx.getSharedPreferences("scores", 0).edit().putString("omdb_key", k.trim()).apply()
        synchronized(mem) { mem.clear() }
        ctx.getSharedPreferences("scores_c", 0).edit().clear().apply()
    }
    fun peek(tv: Boolean, tid: String): S? = synchronized(mem) { mem[(if (tv) "tv/" else "movie/") + tid] }
    suspend fun get(ctx: android.content.Context, tv: Boolean, tid: String): S? = withContext(Dispatchers.IO) {
        if (tid.isBlank()) return@withContext null
        val mk = (if (tv) "tv/" else "movie/") + tid
        synchronized(mem) { mem[mk] }?.let { return@withContext it }
        val sp = ctx.getSharedPreferences("scores_c", 0)
        var stale: S? = null
        sp.getString(mk, null)?.let { raw ->
            try {
                val o = JSONObject(raw)
                val s = S(o.optDouble("t", 0.0), o.optInt("c", 0), o.optString("i"), o.optString("r"))
                if (System.currentTimeMillis() - o.optLong("ts", 0L) < 7L * 86400000L) { synchronized(mem) { mem[mk] = s }; return@withContext s }
                stale = s
            } catch (e: Exception) { }
        }
        val key = Tmdb.key(ctx)
        var t = 0.0; var c = 0; var imdbId = ""; var imdb = ""; var rt = ""
        if (key.isNotBlank()) try {
            val m = VodData.tmdbGet(key, mk + "?append_to_response=external_ids")
            if (m != null) {
                t = m.optDouble("vote_average", 0.0); c = m.optInt("vote_count", 0)
                imdbId = m.optString("imdb_id").ifBlank { m.optJSONObject("external_ids")?.optString("imdb_id").orEmpty() }
                if (imdbId == "null") imdbId = ""
            }
        } catch (e: Exception) { }
        val ok = omdbKey(ctx)
        if (ok.isNotBlank() && imdbId.startsWith("tt")) try {
            val u = java.net.URL("https://www.omdbapi.com/?i=" + imdbId + "&apikey=" + java.net.URLEncoder.encode(ok, "UTF-8"))
            val cn = u.openConnection() as java.net.HttpURLConnection
            cn.connectTimeout = 10000; cn.readTimeout = 15000
            val o = JSONObject(cn.inputStream.bufferedReader().use { it.readText() })
            if (o.optString("Response") == "True") {
                imdb = o.optString("imdbRating").takeIf { it.isNotBlank() && it != "N/A" }.orEmpty()
                val ra = o.optJSONArray("Ratings")
                if (ra != null) for (k in 0 until ra.length()) {
                    val r = ra.optJSONObject(k) ?: continue
                    if (r.optString("Source") == "Rotten Tomatoes") rt = r.optString("Value")
                }
            }
        } catch (e: Exception) { }
        val s = if (t <= 0.0 && imdb.isBlank() && stale != null) stale!! else S(t, c, imdb, rt)
        synchronized(mem) { mem[mk] = s }
        try {
            sp.edit().putString(mk, JSONObject().put("t", s.tmdb).put("c", s.votes).put("i", s.imdb).put("r", s.rt).put("ts", System.currentTimeMillis()).toString()).apply()
        } catch (e: Exception) { }
        s
    }
}

// Petites étiquettes de note : « IMDb 7.8 » et « RT 93% », sinon « ★ 7.6 » (TMDB, 50 votes ou plus) ; rien sinon.
// Logos officiels si tu les ajoutes toi-même dans res/drawable (imdb.png, tmdb.png, rt_fresh.png, rt_rotten.png) :
// logo + nombre ; fichier absent : étiquette texte, comme avant.
@android.annotation.SuppressLint("DiscouragedApi")
@Composable
fun ScoreChips(tv: Boolean, tid: String) {
    val ctx = LocalContext.current
    val s by produceState(Scores.peek(tv, tid), tv, tid) { if (tid.isNotBlank()) value = Scores.get(ctx, tv, tid) }
    val sc = s ?: return
    fun res(name: String): Int = ctx.resources.getIdentifier(name, "drawable", ctx.packageName)
    @Composable fun chip(logo: String, label: String, num: String) {
        val id = remember(logo) { res(logo) }
        if (id != 0) {
            Row(Modifier.padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.Image(
                    painter = androidx.compose.ui.res.painterResource(id), contentDescription = label,
                    modifier = Modifier.height(18.dp), contentScale = ContentScale.FillHeight
                )
                Text(num, color = Th.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 6.dp))
            }
        } else Text(
            "$label $num", color = Th.sel, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp, maxLines = 1, softWrap = false,
            modifier = Modifier.padding(end = 8.dp).clip(RoundedCornerShape(4.dp)).background(Th.wash(Th.sel, 0.16f)).padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
    if (sc.imdb.isNotBlank()) {
        chip("imdb", "IMDb", sc.imdb)
        if (sc.rt.isNotBlank()) {
            val pc = sc.rt.trimEnd('%').toIntOrNull() ?: 0
            chip(if (pc >= 60) "rt_fresh" else "rt_rotten", "RT", sc.rt)
        }
    } else if (sc.tmdb > 0.0 && sc.votes >= 50) {
        val n = "%.1f".format(sc.tmdb)
        if (res("tmdb") != 0) chip("tmdb", "TMDB", n) else chip("tmdb", "★", n)
    }
}
