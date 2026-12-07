package com.example.iptvtv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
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
               val icon: String, val rating: String, val ext: String, val added: Long, val tmdb: String)
data class VodInfo(val plot: String, val genre: String, val year: String, val durMs: Long,
                   val rating: String, val backdrop: String, val director: String, val cast: String, val logo: String = "")

// Dernière sélection gardée (retour du lecteur au même endroit).
object VodState { var cat = ""; var vodId = 0; var src = ""; var country: String? = null }

fun vodRecId(v: Vod) = "vod_${v.src}_${v.id}"
fun vodKey(v: Vod) = "${v.src}:${v.id}"

// Films et catégories cachés, noms de catégories modifiés (gardés sur l'appareil).
object VodPrefs {
    var hidCats by mutableStateOf(setOf<String>())
    var hidVods by mutableStateOf(mapOf<String, String>())   // clé du film → titre (pour la liste des films cachés)
    var names by mutableStateOf(mapOf<String, String>())
    private var loaded = false
    private fun sp(c: android.content.Context) = c.getSharedPreferences("vod", 0)

    fun load(c: android.content.Context) {
        if (loaded) return
        loaded = true
        try {
            val j = JSONObject(sp(c).getString("j", "{}") ?: "{}")
            j.optJSONArray("hc")?.let { a -> hidCats = (0 until a.length()).map { a.optString(it) }.toSet() }
            j.optJSONObject("hv")?.let { o -> hidVods = o.keys().asSequence().associateWith { o.optString(it) } }
            j.optJSONObject("nm")?.let { o -> names = o.keys().asSequence().associateWith { o.optString(it) } }
        } catch (e: Exception) { }
    }
    private fun save(c: android.content.Context) {
        val j = JSONObject()
        j.put("hc", JSONArray(hidCats.toList()))
        j.put("hv", JSONObject(hidVods as Map<*, *>))
        j.put("nm", JSONObject(names as Map<*, *>))
        sp(c).edit().putString("j", j.toString()).apply()
    }
    fun hideCat(c: android.content.Context, k: String, on: Boolean) { hidCats = if (on) hidCats + k else hidCats - k; save(c) }
    fun hideVod(c: android.content.Context, v: Vod, on: Boolean) { hidVods = if (on) hidVods + (vodKey(v) to v.title) else hidVods - vodKey(v); save(c) }
    fun showVod(c: android.content.Context, k: String) { hidVods = hidVods - k; save(c) }
    fun rename(c: android.content.Context, k: String, n: String) { names = if (n.isBlank()) names - k else names + (k to n.trim()); save(c) }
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
    private fun file(c: android.content.Context) = java.io.File(c.filesDir, "vod_info.json")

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
                                x.optString("r"), x.optString("b"), x.optString("dr"), x.optString("c"), x.optString("l"))
                        }
                    }
                } catch (e: Exception) { }
            }
            return infoCache[k]
        }
    }

    fun flush(c: android.content.Context) { if (dirty > 0) { dirty = 0; saveDisk(c) } }

    private fun saveDisk(c: android.content.Context) {
        val o = JSONObject()
        synchronized(infoCache) {
            for ((k, v) in infoCache) o.put(k, JSONObject().put("p", v.plot.take(800)).put("g", v.genre).put("y", v.year).put("d", v.durMs)
                .put("r", v.rating).put("b", v.backdrop).put("dr", v.director).put("c", v.cast.take(200)).put("l", v.logo))
        }
        try { file(c).writeText(o.toString()) } catch (e: Exception) { }
    }
    private const val TTL = 30 * 60000L

    private fun api(s: Source) = "${s.host}/player_api.php?username=${s.user}&password=${s.pass}"
    private fun txt(s: Source, u: String) = openUrl(u, s.userAgent).bufferedReader().use { it.readText() }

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
        val k = "${v.src}:${v.id}"
        cached(ctx, k)?.let { return@withContext it }
        var plot = ""; var genre = ""; var year = v.year; var dur = 0L; var rating = v.rating
        var back = ""; var dir = ""; var cast = ""; var tmdb = v.tmdb
        try {
            val j = JSONObject(txt(s, api(s) + "&action=get_vod_info&vod_id=" + v.id))
            val o = j.optJSONObject("info")
            if (o != null) {
                plot = o.str("plot").ifBlank { o.str("description") }.trim()
                genre = o.str("genre").trim()
                val rd = o.str("releasedate").ifBlank { o.str("release_date") }
                if (rd.length >= 4 && rd.take(4).all { it.isDigit() }) year = rd.take(4)
                dur = (o.str("duration_secs").toLongOrNull() ?: 0L) * 1000L
                if (dur <= 0L) dur = parseDur(o.str("duration"))
                o.str("rating").let { if (it.isNotBlank() && it != "0") rating = it }
                back = when (val b = o.opt("backdrop_path")) {
                    is JSONArray -> if (b.length() > 0) b.optString(0) else ""
                    is String -> b
                    else -> ""
                }
                dir = o.str("director").trim()
                cast = o.str("cast").ifBlank { o.str("actors") }.trim()
                o.str("tmdb_id").let { if (it.isNotBlank() && it != "0") tmdb = it }
            }
        } catch (e: Exception) { }
        // TMDB : le logo du titre, et la grande image / le résumé s'ils manquent.
        var logo = ""
        val key = Tmdb.key(ctx)
        if (key.isNotBlank()) try {
            val ap = "?language=en-US&append_to_response=images&include_image_language=en,null"
            var m: JSONObject? = null
            if (tmdb.isNotBlank() && tmdb != "0") m = tmdbGet(key, "movie/$tmdb$ap")
            if (m == null) {
                val q = URLEncoder.encode(v.title, "UTF-8")
                val res = tmdbGet(key, "search/movie?query=$q&include_adult=false&language=en-US" + (if (year.isNotBlank()) "&year=$year" else ""))
                    ?.optJSONArray("results")
                val id = if (res != null && res.length() > 0) res.optJSONObject(0)?.optInt("id", 0) ?: 0 else 0
                if (id > 0) m = tmdbGet(key, "movie/$id$ap")
            }
            if (m != null) {
                val bp = m.optString("backdrop_path")
                if (back.isBlank() && bp.isNotBlank() && bp != "null") back = "https://image.tmdb.org/t/p/w1280$bp"
                if (plot.isBlank()) plot = m.optString("overview").trim()
                if (year.isBlank()) year = m.optString("release_date").take(4)
                if (dur <= 0L) dur = m.optLong("runtime", 0L) * 60000L
                if (rating.isBlank() || rating == "0") m.optDouble("vote_average", 0.0).let { if (it > 0) rating = "%.1f".format(it) }
                if (genre.isBlank()) m.optJSONArray("genres")?.let { g -> genre = (0 until g.length()).mapNotNull { g.optJSONObject(it)?.optString("name") }.joinToString(", ") }
                // Logo : anglais d'abord, puis sans texte, puis n'importe lequel (PNG seulement : les SVG ne s'affichent pas).
                val ls = m.optJSONObject("images")?.optJSONArray("logos")
                if (ls != null) {
                    val all = (0 until ls.length()).mapNotNull { ls.optJSONObject(it) }
                        .filter { it.optString("file_path").endsWith(".png", true) }
                    val pick = all.firstOrNull { it.optString("iso_639_1") == "en" }
                        ?: all.firstOrNull { it.isNull("iso_639_1") || it.optString("iso_639_1").isBlank() }
                        ?: all.firstOrNull()
                    if (pick != null) logo = "https://image.tmdb.org/t/p/w500" + pick.optString("file_path")
                }
            }
        } catch (e: Exception) { }
        val r = VodInfo(plot, genre, year, dur, rating, back, dir, cast, logo)
        synchronized(infoCache) { infoCache[k] = r; dirty++ }
        // Écrit sur l'appareil toutes les 5 nouvelles fiches (et pas à chaque fois).
        if (dirty >= 5) { dirty = 0; saveDisk(ctx) }
        r
    }

    private fun tmdbGet(key: String, path: String): JSONObject? {
        val bearer = key.length > 40
        val sep = if (path.contains('?')) "&" else "?"
        val c = URL("https://api.themoviedb.org/3/" + path + (if (bearer) "" else sep + "api_key=" + URLEncoder.encode(key, "UTF-8"))).openConnection() as HttpURLConnection
        c.connectTimeout = 10000; c.readTimeout = 15000
        c.setRequestProperty("Accept", "application/json")
        if (bearer) c.setRequestProperty("Authorization", "Bearer $key")
        if (c.responseCode !in 200..299) return null
        return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
    }

    private fun parseDur(s: String): Long {
        val p = s.trim().split(":").mapNotNull { it.trim().toLongOrNull() }
        return when (p.size) {
            3 -> (p[0] * 3600 + p[1] * 60 + p[2]) * 1000L
            2 -> (p[0] * 3600 + p[1] * 60) * 1000L
            else -> (s.filter { it.isDigit() }.toLongOrNull() ?: 0L) * 60000L
        }
    }
}

// "FR - Inception (2010) [4K]" → ("Inception", "2010")
private val RX_PREFIX = Regex("^\\s*(?:[\\[(|]?\\s*[A-Za-z]{2,4}\\s*[\\])|]\\s*[-:|]?\\s*|[A-Z]{2,4}\\s*[-:|]\\s+)")
private val RX_YEAR = Regex("[(\\[]?\\s*((?:19|20)\\d{2})\\s*[)\\]]?\\s*$")
private val RX_TAGS = Regex("\\s*[\\[(]?\\b(4K|UHD|FHD|HD|SD|HDR|MULTI|VOSTFR|VOST|VF|VO|SUB|DUAL|1080P|720P|2160P)\\b[\\])]?\\s*$", RegexOption.IGNORE_CASE)

fun cleanTitle(raw: String): Pair<String, String> {
    var t = raw.trim()
    t = RX_PREFIX.replace(t, "")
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
fun VodScreen(srcs: List<Source>, cfg: Cfg, onPlay: (Rec) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    remember { VodPrefs.load(ctx); 0 }
    val scope = rememberCoroutineScope()
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30000); nowMs = System.currentTimeMillis() } }

    var allCats by remember { mutableStateOf<List<VodCat>?>(null) }
    LaunchedEffect(srcs) { allCats = VodData.cats(srcs) }

    // Pays : comme le Replay, seulement ceux qui ont des films.
    val countries = remember(allCats, cfg.catCountry) {
        val has = allCats.orEmpty().map { countryOf(it.name, cfg) }.toHashSet()
        COUNTRY_CODES.filter { it in has }
    }
    var country by remember { mutableStateOf(VodState.country ?: "") }
    LaunchedEffect(countries) {
        if (VodState.country == null) { country = if (cfg.country in countries) cfg.country else ""; VodState.country = country }
        else if (country.isNotEmpty() && country !in countries) country = ""
    }
    val hidCats = VodPrefs.hidCats
    val cats = remember(allCats, country, cfg.catCountry, hidCats) {
        allCats.orEmpty().filter { it.key !in hidCats && (country.isEmpty() || countryOf(it.name, cfg) == country) }
    }
    val cycleCountry = {
        val l = listOf("") + countries
        country = l[(l.indexOf(country).coerceAtLeast(0) + 1) % l.size]
        VodState.country = country
    }

    var selKey by remember { mutableStateOf(VodState.cat) }
    if (cats.isNotEmpty() && cats.none { it.key == selKey }) selKey = cats.first().key
    val sel = cats.firstOrNull { it.key == selKey }
    val srcOf = { id: String -> srcs.firstOrNull { it.id == id } }

    var films by remember { mutableStateOf<List<Vod>?>(null) }
    LaunchedEffect(selKey, cats.isNotEmpty()) {
        films = null
        val c = sel ?: return@LaunchedEffect
        val s = srcOf(c.src) ?: run { films = emptyList(); return@LaunchedEffect }
        delay(120)
        films = VodData.streams(s, c)
    }
    val hidVods = VodPrefs.hidVods
    val shown = remember(films, hidVods) { films.orEmpty().filter { vodKey(it) !in hidVods } }
    // Menus (appui long sur OK) : film, catégorie, renommer, listes des éléments cachés.
    var vodMenu by remember { mutableStateOf<Vod?>(null) }
    var catMenu by remember { mutableStateOf<VodCat?>(null) }
    var renCat by remember { mutableStateOf<VodCat?>(null) }
    var renText by remember { mutableStateOf("") }
    var hiddenList by remember { mutableStateOf("") }
    var afterMenu by remember { mutableStateOf("") }
    val cardReqs = remember(shown) { List(shown.size) { FocusRequester() } }
    var restore by remember { mutableStateOf(VodState.vodId) }
    val targetIdx = remember(shown) {
        val ri = if (restore != 0) shown.indexOfFirst { it.id == restore } else -1
        if (ri >= 0) ri else 0
    }
    var focIdx by remember { mutableStateOf(-1) }
    val foc = shown.getOrNull(focIdx) ?: shown.getOrNull(targetIdx)

    // Fiche du film choisi (après un court arrêt sur l'affiche : on ne charge pas en défilant).
    var info by remember { mutableStateOf<VodInfo?>(null) }
    var infoFor by remember { mutableStateOf("") }
    LaunchedEffect(foc?.src, foc?.id) {
        val v = foc ?: return@LaunchedEffect
        val k = "${v.src}:${v.id}"
        // Déjà connue (mémoire ou disque) : tout de suite. Sinon : court arrêt, puis TMDB.
        val known = VodData.cached(ctx, k)
        if (known != null) { info = known; infoFor = k }
        else {
            if (infoFor != k) info = null
            delay(350)
            val s = srcOf(v.src) ?: return@LaunchedEffect
            info = VodData.info(ctx, s, v); infoFor = k
        }
        // Les voisins sont préparés en silence : en allant à droite, la fiche est souvent déjà prête.
        val idx = shown.indexOfFirst { it.src == v.src && it.id == v.id }
        for (n in listOf(idx + 1, idx + 2, idx + 3, idx - 1)) {
            val nv = shown.getOrNull(n) ?: continue
            if (VodData.cached(ctx, vodKey(nv)) != null) continue
            val ns = srcOf(nv.src) ?: continue
            try { VodData.info(ctx, ns, nv) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
        }
    }
    // Garde la dernière grande image tant que la suivante charge (pas de fond qui clignote).
    var backdrop by remember { mutableStateOf("") }
    LaunchedEffect(info) { info?.backdrop?.let { if (it.isNotBlank()) backdrop = it } }

    val chipReqs = remember(cats) { List(cats.size) { FocusRequester() } }
    val coOff = if (countries.size > 1) 1 else 0
    val chipState = rememberLazyListState(initialFirstVisibleItemIndex = (cats.indexOfFirst { it.key == selKey } - 1 + coOff).coerceAtLeast(0))
    var ribbonFocus by remember { mutableStateOf(false) }
    var chipsFocus by remember { mutableStateOf(false) }
    var firstOpen by remember { mutableStateOf(true) }
    val btnReq = remember { FocusRequester() }
    var btnTick by remember { mutableStateOf(0) }

    fun focusChip() { try { chipReqs.getOrNull(cats.indexOfFirst { it.key == selKey })?.requestFocus() } catch (e: Exception) { } }
    fun focusRibbon() {
        val i = (if (focIdx >= 0) focIdx else targetIdx).coerceIn(0, (shown.size - 1).coerceAtLeast(0))
        try { cardReqs.getOrNull(i)?.requestFocus() } catch (e: Exception) { }
    }
    // Ouverture / retour du lecteur : la sélection va sur l'affiche. Changement de catégorie : elle reste sur l'onglet.
    LaunchedEffect(selKey, films != null) {
        if (films == null) return@LaunchedEffect
        if (shown.isEmpty()) { delay(150); focusChip(); return@LaunchedEffect }
        if (firstOpen || restore != 0) {
            firstOpen = false; restore = 0
            focIdx = targetIdx
            delay(120)
            try { cardReqs[targetIdx].requestFocus() } catch (e: Exception) { }
        } else focIdx = 0
    }
    BackHandler { if (!ribbonFocus && shown.isNotEmpty()) focusRibbon() else onBack() }
    // En quittant l'écran : les dernières fiches sont écrites sur l'appareil.
    DisposableEffect(Unit) { onDispose { Thread { VodData.flush(ctx) }.start() } }
    // Fenêtre fermée : la sélection revient sur l'affiche ou sur la catégorie.
    val anyMenu = vodMenu != null || catMenu != null || renCat != null || hiddenList.isNotEmpty()
    LaunchedEffect(anyMenu, shown, cats) {
        if (anyMenu || afterMenu.isEmpty()) return@LaunchedEffect
        delay(150)
        if (afterMenu == "card" && shown.isNotEmpty()) focusRibbon() else focusChip()
        afterMenu = ""
    }

    fun play(v: Vod, fromStart: Boolean) {
        val s = srcOf(v.src) ?: return
        val id = vodRecId(v)
        if (fromStart) Watch.clear(ctx, id)
        VodState.cat = selKey; VodState.vodId = v.id; VodState.src = v.src
        val i = (if (infoFor == "${v.src}:${v.id}") info else null) ?: VodData.cached(ctx, vodKey(v))
        val url = "${s.host}/movie/${s.user}/${s.pass}/${v.id}.${v.ext}"
        val sub = listOfNotNull(i?.year?.ifBlank { null } ?: v.year.ifBlank { null }, i?.genre?.ifBlank { null }).joinToString(" · ")
        onPlay(Rec(id, 0, sub.ifBlank { "Movie" }, url, v.title, 0L, i?.durMs ?: 0L, "vod", "done", path = url, thumb = i?.backdrop ?: v.icon, logo = "", note = i?.logo ?: ""))
    }

    val base = Th.bgBottom
    Box(Modifier.fillMaxSize().background(base)) {
        // 1. Fond : la grande image du film (TMDB), à droite, sous les mêmes voiles que le Replay.
        if (backdrop.isNotBlank()) {
            AsyncImage(
                model = coil.request.ImageRequest.Builder(ctx).data(backdrop).crossfade(400).build(),
                contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to base.copy(alpha = 0.98f), 0.32f to base.copy(alpha = 0.91f), 0.51f to base.copy(alpha = 0.64f), 0.69f to base.copy(alpha = 0.25f), 0.87f to base.copy(alpha = 0.06f), 1f to Color.Transparent)))
        Box(Modifier.fillMaxSize().drawWithContent {
            drawRect(Brush.radialGradient(
                0f to base.copy(alpha = 0.60f), 0.45f to base.copy(alpha = 0.35f), 0.75f to base.copy(alpha = 0.10f), 1f to Color.Transparent,
                center = androidx.compose.ui.geometry.Offset.Zero, radius = size.width * 0.67f
            ))
        })
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to base.copy(alpha = 0.35f), 0.18f to Color.Transparent, 0.5f to base.copy(alpha = 0.2f), 0.72f to base.copy(alpha = 0.92f), 1f to base)))

        Column(Modifier.fillMaxSize().padding(start = RAIL_W)) {
            // 2. En haut : le titre, le pays et les catégories
            Row(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 4.dp)
                    .onPreviewKeyEvent {
                        if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionDown && shown.isNotEmpty()) { focusRibbon(); true } else false
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                PillTitle("Movies", nowMs)
                Spacer(Modifier.width(18.dp))
                PillBar(Modifier.weight(1f), fadeStart = chipState.canScrollBackward, fadeEnd = chipState.canScrollForward) {
                    LazyRow(
                        state = chipState,
                        modifier = Modifier.fillMaxWidth().onFocusChanged { chipsFocus = it.hasFocus },
                        contentPadding = PaddingValues(start = 0.dp, end = 60.dp)
                    ) {
                        if (countries.size > 1) item(key = "country") {
                            var gf by remember { mutableStateOf(false) }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.padding(horizontal = 2.dp)
                                        .onFocusChanged { gf = it.isFocused }
                                        .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { cycleCountry() }
                                ) { PillTab(countryLabel(country), false, gf, globe = true, hPad = 11.dp) }
                                PillDivider()
                            }
                        }
                        itemsIndexed(cats, key = { _, c -> c.key }) { i, c ->
                            var cf by remember { mutableStateOf(false) }
                            val fired = remember { booleanArrayOf(true) }
                            val pick = { if (selKey != c.key) { selKey = c.key; VodState.cat = c.key; VodState.vodId = 0; restore = 0; focIdx = -1 } }
                            Box(
                                Modifier.padding(horizontal = 2.dp)
                                    .onPreviewKeyEvent { okLong(it, fired, { pick() }, { catMenu = c }) }
                                    .focusRequester(chipReqs[i])
                                    .onFocusChanged { fs ->
                                        cf = fs.isFocused
                                        if (fs.hasFocus) scope.launch { try { chipState.animateScrollToItem((i - 1 + coOff).coerceAtLeast(0)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } }
                                    }
                                    .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { pick() }
                            ) {
                                PillTab(VodPrefs.names[c.key] ?: catLabel(c.name), c.key == selKey, cf, active = chipsFocus, hPad = 11.dp)
                            }
                        }
                    }
                }
            }

            if (allCats != null && cats.isEmpty()) {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text(if (allCats.orEmpty().isEmpty()) "No movies found for your account." else "No movies to show here.", color = Th.sub, fontSize = 18.sp)
                    // Toutes les catégories cachées : un moyen de les retrouver.
                    if (VodPrefs.hidCats.isNotEmpty()) {
                        Spacer(Modifier.height(14.dp))
                        val r = remember { FocusRequester() }
                        LaunchedEffect(Unit) { delay(150); try { r.requestFocus() } catch (e: Exception) { } }
                        VBtn("Hidden categories", r) { hiddenList = "cats" }
                    }
                }
                return@Column
            }

            // 3. La fiche du film choisi
            Box(Modifier.padding(start = 48.dp, top = 16.dp).width(440.dp).weight(1f)) {
                Column(
                    Modifier.fillMaxSize().padding(bottom = 40.dp).clipToBounds()
                        .wrapContentHeight(Alignment.Top, unbounded = true)
                ) {
                    if (foc != null) {
                        val i = if (infoFor == "${foc.src}:${foc.id}") info else null
                        val year = i?.year?.ifBlank { null } ?: foc.year
                        val rating = (i?.rating ?: foc.rating).let { r -> r.toDoubleOrNull()?.let { if (it > 0) "%.1f".format(it) else "" } ?: "" }
                        val meta = listOfNotNull(year.ifBlank { null }, i?.genre?.split(",")?.take(2)?.joinToString(", ") { it.trim() }?.ifBlank { null }, i?.durMs?.let { durLabel(it) }?.ifBlank { null })
                        // Logo du titre (TMDB) en haut ; rien pendant le chargement (pas de texte qui se change en logo).
                        TitleOrLogo(foc.title, i?.logo ?: "", i != null)
                        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (rating.isNotEmpty()) {
                                Text(
                                    "★ $rating", color = Th.sel, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                                    modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Th.sel.copy(alpha = 0.16f)).padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                            }
                            Text(meta.joinToString(" · "), color = Th.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (i != null && i.plot.isNotBlank()) SlowDesc(i.plot, Modifier.padding(top = 6.dp).fillMaxWidth().height(76.dp))
                    } else {
                        Text(if (films == null) "Loading…" else "No movies in this category.", color = Th.sub, fontSize = 16.sp)
                    }
                }
                if (foc != null) Box(Modifier.align(Alignment.BottomStart)) {
                    val w = remember(foc.src, foc.id, btnTick) { Watch.get(ctx, vodRecId(foc)) }
                    val canResume = w != null && w.first > 5000L && w.second > 0L && w.first < w.second * 0.95
                    Row(
                        Modifier.onPreviewKeyEvent {
                            if (it.type != KeyEventType.KeyDown) false
                            else when (it.key) {
                                Key.DirectionDown -> { focusRibbon(); true }
                                Key.DirectionUp -> { focusChip(); true }
                                else -> false
                            }
                        },
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (canResume) {
                            VBtn("Resume " + vClock(w!!.first), btnReq) { play(foc, false) }
                            VBtn("Play from start", null) { btnTick++; play(foc, true) }
                        } else VBtn("Play", btnReq) { play(foc, true) }
                    }
                }
            }

            // 4. Le ruban d'affiches
            if (shown.isNotEmpty()) {
                key(selKey) {
                    val rowState = rememberLazyListState(initialFirstVisibleItemIndex = (targetIdx - 1).coerceAtLeast(0))
                    LazyRow(
                        state = rowState,
                        modifier = Modifier.fillMaxWidth().height(214.dp)
                            .onFocusChanged { ribbonFocus = it.hasFocus }
                            .onPreviewKeyEvent {
                                if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionUp) {
                                    try { btnReq.requestFocus() } catch (e: Exception) { focusChip() }
                                    true
                                } else false
                            },
                        contentPadding = PaddingValues(start = 48.dp, end = 120.dp, top = 22.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        itemsIndexed(shown, key = { i, v -> "${v.src}_${v.id}_$i" }) { i, v ->
                            val w = remember(v.src, v.id, btnTick) { Watch.get(ctx, vodRecId(v)) }
                            VCard(v, w, cardReqs[i], { focIdx = i; vodMenu = v }, {
                                focIdx = i
                                scope.launch { try { rowState.animateScrollToItem((i - 1).coerceAtLeast(0)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } }
                            }) {
                                val ok = w != null && w.first > 5000L && w.second > 0L && w.first < w.second * 0.95
                                play(v, !ok)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            } else if (films == null && sel != null) {
                Box(Modifier.fillMaxWidth().height(214.dp), contentAlignment = Alignment.Center) {
                    Text("Loading…", color = Th.sub, fontSize = 15.sp)
                }
            }
        }
        SideRail("vod", if (countries.size > 1) countryLabel(country) else "", cycleCountry)

        // ---- Fenêtres (appui long sur OK) ----
        val vm = vodMenu
        if (vm != null) {
            val close = { vodMenu = null; afterMenu = "card" }
            val w = remember(vm) { Watch.get(ctx, vodRecId(vm)) }
            val canResume = w != null && w.first > 5000L && w.second > 0L && w.first < w.second * 0.95
            PanelDialog("Options", close, actions = { PButton("Close", close) }, side = PSide("Movie") { _ -> VodSideCard(vm.icon, vm.title, vm.year) }) {
                item { PItem(if (canResume) "Resume" else "Play", "", { vodMenu = null; play(vm, !canResume) }, autoFocus = true) }
                if (canResume) item { PItem("Play from start", "", { vodMenu = null; play(vm, true) }) }
                item { PItem("Hide this movie", "Show it again from a category's options", { VodPrefs.hideVod(ctx, vm, true); close() }) }
            }
        }
        val cm = catMenu
        if (cm != null) {
            val close = { catMenu = null; afterMenu = "chip" }
            val label = VodPrefs.names[cm.key] ?: catLabel(cm.name)
            PanelDialog("Options", close, actions = { PButton("Close", close) }, side = PSide("Category") { _ -> VodSideCard("", label, countryLabel(countryOf(cm.name, cfg))) }) {
                item { PItem("Rename", "", { renText = label; renCat = cm; catMenu = null }, autoFocus = true) }
                if (VodPrefs.names.containsKey(cm.key)) item { PItem("Original name", cm.name, { VodPrefs.rename(ctx, cm.key, ""); close() }) }
                item { PItem("Hide this category", "", { VodPrefs.hideCat(ctx, cm.key, true); close() }) }
                if (VodPrefs.hidCats.isNotEmpty()) item { PItem("Hidden categories", "${VodPrefs.hidCats.size}", { hiddenList = "cats"; catMenu = null }) }
                if (VodPrefs.hidVods.isNotEmpty()) item { PItem("Hidden movies", "${VodPrefs.hidVods.size}", { hiddenList = "vods"; catMenu = null }) }
            }
        }
        val rc = renCat
        if (rc != null) {
            val close = { renCat = null; afterMenu = "chip" }
            PanelDialog(
                "Rename", close,
                side = PSide("Category") { _ -> VodSideCard("", rc.name, "Original name") },
                actions = {
                    PButton("Save", {
                        val t = renText.trim()
                        VodPrefs.rename(ctx, rc.key, if (t == catLabel(rc.name)) "" else t)
                        close()
                    })
                    PButton("Cancel", close)
                }
            ) {
                item { PInput("Name", renText, { renText = it }, autoFocus = true) }
            }
        }
        if (hiddenList.isNotEmpty()) {
            val close = { hiddenList = ""; afterMenu = "chip" }
            val isCats = hiddenList == "cats"
            val hc = allCats.orEmpty().filter { it.key in VodPrefs.hidCats }
            val hv = VodPrefs.hidVods.entries.sortedBy { it.value.lowercase() }
            if ((isCats && hc.isEmpty()) || (!isCats && hv.isEmpty())) LaunchedEffect(Unit) { close() }
            PanelDialog(
                if (isCats) "Hidden categories" else "Hidden movies", close,
                actions = { PButton("Close", close) },
                side = PSide("Hidden") { _ -> VodSideCard("", if (isCats) "Hidden categories" else "Hidden movies", "OK = show again") }
            ) {
                if (isCats) items(hc.size) { i ->
                    val c = hc[i]
                    PItem(VodPrefs.names[c.key] ?: catLabel(c.name), countryLabel(countryOf(c.name, cfg)), { VodPrefs.hideCat(ctx, c.key, false) }, autoFocus = i == 0)
                } else items(hv.size) { i ->
                    val e = hv[i]
                    PItem(e.value, "", { VodPrefs.showVod(ctx, e.key) }, autoFocus = i == 0)
                }
            }
        }
    }
}

// Nom de catégorie sans le préfixe du pays ("FR | Action" → "Action") quand un pays est choisi.
private fun catLabel(n: String): String {
    val t = n.replace(Regex("^\\s*[\\[(|]?\\s*[A-Za-z]{2,4}\\s*[\\])|]?\\s*[-:|]\\s*"), "").trim()
    return (if (t.length >= 2) t else n).let { niceName(it) }
}

@Composable
private fun VBtn(label: String, req: FocusRequester?, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sh = RoundedCornerShape(16.dp)
    val bg = if (f) (if (Th.solidFocus) Th.focusBg else Th.text) else Th.text.copy(alpha = 0.14f)
    val ink = if (f) (if (Th.solidFocus) Th.focusText else Th.bgBottom.copy(alpha = 1f)) else Th.text
    Row(
        Modifier.then(if (req != null) Modifier.focusRequester(req) else Modifier)
            .onFocusChanged { f = it.isFocused }
            .clip(sh).background(bg)
            .then(if (f) Modifier.glassFrame(sh, width = 2.dp) else Modifier)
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
        Text(label, color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

// Affiche : même cadre verre et même agrandissement que les cartes du Replay.
@Composable
private fun VCard(v: Vod, w: Triple<Long, Long, Long>?, req: FocusRequester, onLong: () -> Unit, onFocused: () -> Unit, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val fired = remember { booleanArrayOf(true) }
    val sc by androidx.compose.animation.core.animateFloatAsState(if (f) 1.1f else 1f, label = "vcard")
    val sh = RoundedCornerShape(10.dp)
    Column(
        Modifier.width(96.dp).graphicsLayer { scaleX = sc; scaleY = sc; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f) }
            .onPreviewKeyEvent { okLong(it, fired, onClick, onLong) }
            .focusRequester(req)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocused() }
            .clickable { onClick() }
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(sh)
                .then(if (f) Modifier.glassFrame(sh) else Modifier.glassEdge(sh))
        ) {
            ArtBg()
            Text(
                v.title, color = Th.text.copy(alpha = 0.7f), fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 4,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.Center).padding(10.dp)
            )
            if (v.icon.isNotBlank()) {
                AsyncImage(model = v.icon, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            if (!f) Box(Modifier.fillMaxSize().background(Color(0x33000000)))
            if (w != null && w.second > 0L && w.first > 0L) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x66000000))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth((w.first.toFloat() / w.second).coerceIn(0f, 1f)).background(Th.sel))
                }
            }
        }
        Text(
            v.title, color = if (f) Th.text else Th.text.copy(alpha = 0.8f), fontSize = 12.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp)
        )
    }
}

// Titre du film : son logo (TMDB) quand il existe, avec un fin contour d'ombre ; sinon le texte.
// Tant que la fiche n'est pas prête : un espace vide de la même hauteur (rien ne saute).
@Composable
fun TitleOrLogo(title: String, logo: String, ready: Boolean, h: androidx.compose.ui.unit.Dp = 48.dp, frac: Float = 0.62f) {
    var failed by remember(logo) { mutableStateOf(false) }
    if (!ready) { Spacer(Modifier.padding(top = 6.dp).height(h)); return }
    if (logo.isBlank() || failed) {
        Text(
            title, color = Th.text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold,
            lineHeight = 26.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp)
        )
        return
    }
    Box(Modifier.padding(top = 6.dp).fillMaxWidth(frac).height(h)) {
        val d = 1.dp
        val shade = androidx.compose.ui.graphics.ColorFilter.tint(Color(0x990E1116))
        for ((dx, dy) in listOf(-1f to 0f, 1f to 0f, 0f to -1f, 0f to 1f, -0.7f to -0.7f, 0.7f to 0.7f, -0.7f to 0.7f, 0.7f to -0.7f)) {
            AsyncImage(
                model = logo, contentDescription = null, colorFilter = shade, alignment = Alignment.CenterStart,
                modifier = Modifier.fillMaxSize().offset(d * dx, d * dy), contentScale = ContentScale.Fit
            )
        }
        AsyncImage(
            model = logo, contentDescription = title, alignment = Alignment.CenterStart,
            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
            onError = { failed = true }
        )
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
