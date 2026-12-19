package com.example.iptvtv

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

// ---- Sports (football) ----
// Les matchs viennent d'un service de résultats (football-data.org, clé gratuite saisie par l'utilisateur),
// puis on cherche dans le guide les chaînes qui les diffusent (programme à l'heure du coup d'envoi qui nomme les équipes).

// Mini téléviseur de l'écran Football (même place dans MainActivity, où la vidéo est dessinée).
const val SPORT_W = 0.40f
val SPORT_TOP = 60.dp
val SPORT_END = 24.dp

class Team(val name: String, val short: String, val crest: String, val id: String = "")

class Goal(val teamId: String, val player: String, val minute: String, val og: Boolean, val pen: Boolean)

class Fixture(
    val id: Long, val kick: Long, val status: String, val comp: String, val emblem: String,
    val home: Team, val away: Team, val sh: Int?, val sa: Int?, val minute: String = "", val slug: String = "",
    val goals: List<Goal> = emptyList()
)

class Match(val fx: Fixture, val chans: List<Pair<Channel, Prog>>) {
    val key: String get() = fx.id.toString()
}

object FootballData {
    private fun sp(c: Context) = c.getSharedPreferences("sports", 0)
    fun key(c: Context): String = sp(c).getString("fdkey", "").orEmpty()
    fun setKey(c: Context, k: String) { sp(c).edit().putString("fdkey", k.trim()).apply(); ts = 0L }

    var list: List<Fixture> = emptyList(); private set
    var ts = 0L; private set
    var err = ""; private set
    private var loaded = false
    private fun file(c: Context) = File(c.filesDir, "fd_matches.json")

    private val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    private val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

    // Noms courts des compétitions (comme à la télé).
    private fun compName(n: String): String = when {
        n.contains("Primera", true) -> "LaLiga"
        n.contains("Champions", true) -> "Champions League"
        n.contains("Brasileiro", true) -> "Brasileirão"
        n.contains("European Championship", true) -> "Euro"
        n.contains("World Cup", true) -> "World Cup"
        n.contains("Primeira", true) -> "Liga Portugal"
        else -> n
    }

    private fun parse(txt: String): List<Fixture> {
        val a = JSONObject(txt).optJSONArray("matches") ?: return emptyList()
        val out = ArrayList<Fixture>()
        for (i in 0 until a.length()) {
            val m = a.getJSONObject(i)
            val kick = try { iso.parse(m.optString("utcDate"))?.time ?: continue } catch (e: Exception) { continue }
            fun team(o: JSONObject?): Team = Team(o?.optString("name").orEmpty(), o?.optString("shortName").orEmpty().ifBlank { o?.optString("name").orEmpty() }, o?.optString("crest").orEmpty())
            val comp = m.optJSONObject("competition")
            val ft = m.optJSONObject("score")?.optJSONObject("fullTime")
            fun num(k: String): Int? = if (ft == null || ft.isNull(k)) null else ft.optInt(k)
            val h = team(m.optJSONObject("homeTeam")); val aw = team(m.optJSONObject("awayTeam"))
            if (h.name.isBlank() || aw.name.isBlank()) continue
            val slug = when (comp?.optString("code")) {
                "PL" -> "eng.1"; "PD" -> "esp.1"; "SA" -> "ita.1"; "BL1" -> "ger.1"; "FL1" -> "fra.1"; "CL" -> "uefa.champions"
                "DED" -> "ned.1"; "PPL" -> "por.1"; "ELC" -> "eng.2"; "BSA" -> "bra.1"; "WC" -> "fifa.world"; "EC" -> "uefa.euro"
                else -> "fd." + comp?.optString("code").orEmpty()
            }
            out.add(Fixture(m.optLong("id"), kick, m.optString("status"), FootPrefs.NAMES[slug] ?: compName(comp?.optString("name").orEmpty()), comp?.optString("emblem").orEmpty(), h, aw, num("home"), num("away"), slug = slug))
        }
        return out.sortedBy { it.kick }
    }

    // Matchs d'hier soir à après-demain (les dates du service sont en UTC). Rechargés au plus toutes les 3 minutes.
    suspend fun load(c: Context, maxAge: Long = 180_000L): List<Fixture> = withContext(Dispatchers.IO) {
        if (!loaded) {
            loaded = true
            try { val f = file(c); if (f.exists()) { list = parse(f.readText()); ts = f.lastModified() } } catch (e: Exception) { }
        }
        val k = key(c)
        if (k.isBlank()) { err = "nokey"; return@withContext list }
        if (System.currentTimeMillis() - ts < maxAge && list.isNotEmpty()) return@withContext list
        val now = System.currentTimeMillis()
        val u = "https://api.football-data.org/v4/matches?dateFrom=${day.format(now - 12 * 3600000L)}&dateTo=${day.format(now + 48 * 3600000L)}"
        try {
            val con = URL(u).openConnection() as HttpURLConnection
            con.connectTimeout = 10000; con.readTimeout = 15000
            con.setRequestProperty("X-Auth-Token", k)
            try {
                val code = con.responseCode
                if (code in 200..299) {
                    val txt = con.inputStream.bufferedReader().use { it.readText() }
                    list = parse(txt); ts = System.currentTimeMillis(); err = ""
                    try { file(c).writeText(txt) } catch (e: Exception) { }
                } else err = when (code) { 400, 401, 403 -> "badkey"; 429 -> "busy"; else -> "net" }
            } finally { con.disconnect() }
        } catch (e: Exception) { err = "net" }
        list
    }
}

// ---- Compétitions (codes ESPN) et clubs suivis ----
object FootPrefs {
    // Code ESPN -> nom affiché. Les codes inconnus d'ESPN ne renvoient simplement rien.
    val ALL = listOf(
        "eng.1" to "Premier League", "esp.1" to "LaLiga", "ita.1" to "Serie A", "ger.1" to "Bundesliga", "fra.1" to "Ligue 1",
        "uefa.champions" to "Champions League", "uefa.europa" to "Europa League", "uefa.europa.conf" to "Conference League",
        "ned.1" to "Eredivisie", "por.1" to "Liga Portugal", "bel.1" to "Belgian Pro League", "sco.1" to "Scottish Premiership",
        "tur.1" to "Süper Lig", "ksa.1" to "Saudi Pro League", "mar.1" to "Botola Pro",
        "eng.2" to "Championship", "esp.2" to "LaLiga 2", "fra.2" to "Ligue 2", "ger.2" to "2. Bundesliga", "ita.2" to "Serie B",
        "esp.copa_del_rey" to "Copa del Rey", "eng.fa" to "FA Cup", "eng.league_cup" to "EFL Cup", "fra.coupe_de_france" to "Coupe de France",
        "ita.coppa_italia" to "Coppa Italia", "ger.dfb_pokal" to "DFB-Pokal", "esp.super_cup" to "Supercopa de España",
        "usa.1" to "MLS", "bra.1" to "Brasileirão", "arg.1" to "Liga Argentina", "mex.1" to "Liga MX",
        "conmebol.libertadores" to "Copa Libertadores", "fifa.world" to "World Cup", "uefa.euro" to "Euro",
        "uefa.nations" to "Nations League", "caf.nations" to "Africa Cup of Nations", "fifa.cwc" to "Club World Cup"
    )
    val NAMES = ALL.toMap()
    private val DEF = setOf("eng.1", "esp.1", "ita.1", "ger.1", "fra.1", "uefa.champions", "uefa.europa", "uefa.europa.conf")
    // Coupes jouées par les clubs d'un championnat (pour la rangée « My clubs »).
    private val CUPS = mapOf(
        "eng" to listOf("eng.fa", "eng.league_cup"), "esp" to listOf("esp.copa_del_rey", "esp.super_cup"),
        "ita" to listOf("ita.coppa_italia"), "ger" to listOf("ger.dfb_pokal"), "fra" to listOf("fra.coupe_de_france")
    )

    class Club(val id: String, val name: String, val crest: String, val slug: String)

    var comps by mutableStateOf(DEF)
    var clubs by mutableStateOf(listOf<Club>())
    private var loaded = false
    private fun sp(c: Context) = c.getSharedPreferences("sports", 0)

    fun load(c: Context) {
        if (loaded) return
        loaded = true
        val p = sp(c)
        p.getString("comps", null)?.let { v -> comps = v.split(",").filter { it.isNotBlank() }.toSet() }
        try {
            val a = org.json.JSONArray(p.getString("clubs", "[]"))
            clubs = (0 until a.length()).map { val o = a.getJSONObject(it); Club(o.optString("i"), o.optString("n"), o.optString("c"), o.optString("s")) }
        } catch (e: Exception) { }
    }
    private fun save(c: Context) {
        val a = org.json.JSONArray()
        for (k in clubs) a.put(JSONObject().put("i", k.id).put("n", k.name).put("c", k.crest).put("s", k.slug))
        sp(c).edit().putString("comps", comps.joinToString(",")).putString("clubs", a.toString()).apply()
    }
    fun toggleComp(c: Context, slug: String) { comps = if (slug in comps) comps - slug else comps + slug; save(c) }
    fun isClub(id: String) = clubs.any { it.id == id }
    fun toggleClub(c: Context, k: Club) { clubs = if (isClub(k.id)) clubs.filter { it.id != k.id } else clubs + k; save(c) }

    // Compétitions à charger : celles choisies + celles des clubs suivis (championnat, coupes d'Europe, coupes nationales).
    fun toFetch(): Set<String> {
        val s = HashSet(comps)
        for (k in clubs) {
            if (k.slug.isNotBlank()) s.add(k.slug)
            s.addAll(listOf("uefa.champions", "uefa.europa", "uefa.europa.conf"))
            CUPS[k.slug.substringBefore('.')]?.let { s.addAll(it) }
        }
        return s
    }
}

// ESPN (source principale, sans clé) : tableau des scores de chaque compétition, d'hier à dans 7 jours.
object Espn {
    private val isoM = SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    private val isoS = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    private val ymd = SimpleDateFormat("yyyyMMdd", Locale.US)

    fun get(u: String): JSONObject? = try {
        val con = URL(u).openConnection() as HttpURLConnection
        con.connectTimeout = 10000; con.readTimeout = 15000
        con.setRequestProperty("User-Agent", "Mozilla/5.0")
        try { if (con.responseCode in 200..299) JSONObject(con.inputStream.bufferedReader().use { it.readText() }) else null } finally { con.disconnect() }
    } catch (e: Exception) { null }

    private fun date(s: String): Long? = try { synchronized(isoM) { (if (s.length > 17) isoS.parse(s) else isoM.parse(s))?.time } } catch (e: Exception) { null }

    // null = la compétition n'a pas répondu.
    // Calendrier (hier à +7 jours) ; pendant les matchs, le tableau du jour (le plus à jour) remplace leurs scores et statuts.
    fun scoreboard(slug: String): List<Fixture>? {
        val now = System.currentTimeMillis()
        val d1 = synchronized(ymd) { ymd.format(now - 86400000L) }; val d2 = synchronized(ymd) { ymd.format(now + 7 * 86400000L) }
        val all = parseBoard(slug, get("https://site.api.espn.com/apis/site/v2/sports/soccer/$slug/scoreboard?dates=$d1-$d2&limit=300") ?: return null)
        if (all.none { it.kick <= now && it.kick > now - 4 * 3600000L }) return all
        val today = today(slug).orEmpty().associateBy { it.id }
        return all.map { today[it.id] ?: it }
    }

    // Tableau du jour seul (le plus à jour) : pour rafraîchir les scores en direct.
    fun today(slug: String): List<Fixture>? = get("https://site.api.espn.com/apis/site/v2/sports/soccer/$slug/scoreboard?_=" + System.currentTimeMillis() / 15000L)?.let { parseBoard(slug, it) }

    private fun parseBoard(slug: String, j: JSONObject): List<Fixture> {
        val name = FootPrefs.NAMES[slug] ?: j.optJSONArray("leagues")?.optJSONObject(0)?.optString("name").orEmpty()
        val logo = j.optJSONArray("leagues")?.optJSONObject(0)?.optJSONArray("logos")?.optJSONObject(0)?.optString("href").orEmpty()
        val ev = j.optJSONArray("events") ?: return emptyList()
        val out = ArrayList<Fixture>()
        for (i in 0 until ev.length()) {
            val e = ev.getJSONObject(i)
            val kick = date(e.optString("date")) ?: continue
            val st = e.optJSONObject("status")
            val ty = st?.optJSONObject("type")
            val state = ty?.optString("state").orEmpty()
            val tn = ty?.optString("name").orEmpty()
            val sd = ty?.optString("shortDetail").orEmpty().trim()
            val status = when {
                tn.contains("POSTPONED") || tn.contains("CANCELED") || tn.contains("ABANDONED") || tn.contains("SUSPENDED") -> "POSTPONED"
                // Match terminé (quel que soit l'état annoncé) : « FT », « AET », tirs au but…
                tn.contains("FULL_TIME") || tn.contains("FINAL") || tn.contains("END_OF") || ty?.optBoolean("completed") == true ||
                    sd.equals("FT", true) || sd.equals("AET", true) || sd.startsWith("FT-", true) || sd.equals("Final", true) -> "FINISHED"
                tn.contains("HALFTIME") -> "PAUSED"
                state == "in" -> "IN_PLAY"
                state == "post" -> "FINISHED"
                else -> "SCHEDULED"
            }
            val cs = e.optJSONArray("competitions")?.optJSONObject(0)?.optJSONArray("competitors") ?: continue
            var h: Team? = null; var a: Team? = null; var sh: Int? = null; var sa: Int? = null
            for (k in 0 until cs.length()) {
                val c = cs.getJSONObject(k)
                val t = c.optJSONObject("team") ?: continue
                val team = Team(t.optString("displayName"), t.optString("shortDisplayName").ifBlank { t.optString("displayName") }, t.optString("logo"), t.optString("id"))
                val sc = if (state == "pre") null else c.optString("score").toIntOrNull()
                if (c.optString("homeAway") == "away") { a = team; sa = sc } else { h = team; sh = sc }
            }
            if (h == null || a == null) continue
            // Minute du match : « 67' », « 45'+2' », « HT »… (selon les compétitions, dans l'un ou l'autre de ces champs).
            val cst = e.optJSONArray("competitions")?.optJSONObject(0)?.optJSONObject("status")
            fun okMin(v: String?): String? = v?.trim()?.takeIf { it.isNotEmpty() && it != "0'" && it != "0:00" && (it.contains('\'') || it.equals("HT", true)) }
            val minute = if (state != "in") "" else okMin(st?.optString("displayClock")) ?: okMin(ty?.optString("shortDetail"))
                ?: okMin(cst?.optString("displayClock")) ?: okMin(cst?.optJSONObject("type")?.optString("shortDetail"))
                ?: (st?.optDouble("clock", 0.0) ?: 0.0).let { c -> if (c > 0) "${(c / 60).toInt() + 1}'" else "" }
            // Buteurs (actions décisives du match) : joueur, minute, but contre son camp, penalty.
            val goals = ArrayList<Goal>()
            e.optJSONArray("competitions")?.optJSONObject(0)?.optJSONArray("details")?.let { ds ->
                for (gi in 0 until ds.length()) {
                    val d = ds.optJSONObject(gi) ?: continue
                    if (!d.optBoolean("scoringPlay")) continue
                    val who = d.optJSONArray("athletesInvolved")?.optJSONObject(0)
                    val pl = who?.optString("shortName").orEmpty().ifBlank { who?.optString("displayName").orEmpty() }
                    val txt = d.optJSONObject("type")?.optString("text").orEmpty()
                    goals.add(Goal(d.optJSONObject("team")?.optString("id").orEmpty(), pl, d.optJSONObject("clock")?.optString("displayValue").orEmpty(),
                        d.optBoolean("ownGoal") || txt.contains("Own", true), d.optBoolean("penaltyKick") || txt.contains("Penalty", true)))
                }
            }
            out.add(Fixture(e.optString("id").toLongOrNull() ?: kick, kick, status, name, logo, h, a, sh, sa, minute, slug, goals))
        }
        return out
    }

    // Clubs d'une compétition (pour « Add a club »).
    fun teams(slug: String): List<FootPrefs.Club> {
        val j = get("https://site.api.espn.com/apis/site/v2/sports/soccer/$slug/teams") ?: return emptyList()
        val a = j.optJSONArray("sports")?.optJSONObject(0)?.optJSONArray("leagues")?.optJSONObject(0)?.optJSONArray("teams") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val t = a.getJSONObject(i).optJSONObject("team") ?: return@mapNotNull null
            FootPrefs.Club(t.optString("id"), t.optString("displayName"), t.optJSONArray("logos")?.optJSONObject(0)?.optString("href").orEmpty(), slug)
        }.sortedBy { it.name }
    }
}

// Source des matchs : ESPN, sinon (ESPN injoignable) football-data.org avec la clé de l'utilisateur.
object FootballSrc {
    var list: List<Fixture> = emptyList(); private set
    var ts = 0L; private set
    var err = ""; private set
    private var key = ""
    fun replace(l: List<Fixture>) { list = l }

    suspend fun load(c: Context, maxAge: Long): List<Fixture> = withContext(Dispatchers.IO) {
        val want = FootPrefs.toFetch()
        val k = want.sorted().joinToString(",")
        if (k == key && list.isNotEmpty() && System.currentTimeMillis() - ts < maxAge) return@withContext list
        val res = coroutineScope { want.map { s -> async { Espn.scoreboard(s) } }.awaitAll() }
        if (res.any { it != null }) {
            list = res.filterNotNull().flatten().distinctBy { it.id }.sortedBy { it.kick }
            ts = System.currentTimeMillis(); key = k; err = ""
        } else if (FootballData.key(c).isNotBlank()) {
            list = FootballData.load(c, 0L); err = FootballData.err.takeIf { list.isEmpty() }.orEmpty(); ts = System.currentTimeMillis(); key = k
        } else err = "net"
        list
    }
}

// Scores en direct : seulement les compétitions qui ont un match en cours (une petite requête chacune).
suspend fun FootballSrc.liveUpdate(): List<Fixture> = withContext(Dispatchers.IO) {
    val now = System.currentTimeMillis()
    val slugs = list.filter { isLive(it, now) && it.slug.isNotEmpty() && !it.slug.startsWith("fd.") }.map { it.slug }.distinct()
    if (slugs.isEmpty()) return@withContext list
    val fresh = coroutineScope { slugs.map { s -> async { Espn.today(s) } }.awaitAll() }.filterNotNull().flatten().associateBy { it.id }
    if (fresh.isNotEmpty()) replace(list.map { fresh[it.id] ?: it })
    list
}

// Derniers matchs affichés : l'écran se rouvre tout de suite dessus, puis se met à jour.
object SportsMem {
    var matches: List<Match>? = null; var key: Any? = null
    // Chaîne choisie avec « Watch on » pour chaque match (pour la durée de l'app).
    val pref = HashMap<String, Int>()
    var lastTune = 0L
}

object SportsFind {
    private val SPORT_CH = Regex("(?i)sport|deport|foot|dazn|bein|eurosport|laliga|movistar|rmc|tnt|premier|viaplay|arena|setanta|eleven|ssc|ad sport|alkass|espn|fox|canal\\+|sky")
    // Mots trop courants pour reconnaître une équipe seuls.
    private val GENERIC = setOf("city", "united", "real", "athletic", "racing", "deportivo", "club", "union", "dynamo", "rovers", "town", "county", "wanderers", "albion", "hotspur", "sport", "sports")
    private val STOP = Regex("\\b(de|del|la|el|the|of|sv|vfl|tsg|vfb|fk|sk|1|de la)\\b")
    // Grands clubs : leurs noms dans les guides français, espagnols, anglais…
    private val EXTRA = mapOf(
        "bayern" to listOf("bayern", "bayern munich", "bayern munchen", "bayern de munich", "bayern munique"),
        "psg" to listOf("psg", "paris saint germain", "paris sg"),
        "om" to listOf("om", "marseille"), "ol" to listOf("lyon"),
        "inter" to listOf("inter", "inter milan", "internazionale", "inter de milan"),
        "milan" to listOf("ac milan", "milan ac"),
        "juventus" to listOf("juventus", "juve"), "napoli" to listOf("napoli", "naples", "napoles"),
        "man utd" to listOf("manchester united", "man utd", "man united"),
        "man city" to listOf("manchester city", "man city"),
        "tottenham" to listOf("tottenham", "spurs"),
        "atletico" to listOf("atletico", "atletico madrid", "atletico de madrid", "atleti"),
        "barcelona" to listOf("barcelona", "barca"), "real madrid" to listOf("real madrid"),
        "dortmund" to listOf("dortmund", "borussia dortmund"), "leverkusen" to listOf("leverkusen", "bayer leverkusen"),
        "sporting" to listOf("sporting cp", "sporting lisbon", "sporting lisbonne", "sporting portugal"),
        "benfica" to listOf("benfica"), "porto" to listOf("porto", "fc porto")
    )
    private val ALIAS = listOf(
        "bayern" to Regex("bayern"), "psg" to Regex("paris saint|paris sg|^psg$"), "om" to Regex("marseille"), "ol" to Regex("lyon"),
        "inter" to Regex("^inter\\b|internazionale"), "milan" to Regex("^ac milan$|^milan$"), "juventus" to Regex("juventus"),
        "napoli" to Regex("napoli"), "man utd" to Regex("manchester united|man united|man utd"), "man city" to Regex("manchester city|man city"),
        "tottenham" to Regex("tottenham"), "atletico" to Regex("atletico|atleti"), "barcelona" to Regex("barcelona|barca"),
        "real madrid" to Regex("real madrid"), "dortmund" to Regex("dortmund"), "leverkusen" to Regex("leverkusen"),
        "sporting" to Regex("sporting"), "benfica" to Regex("benfica"), "porto" to Regex("porto")
    )

    fun plain(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\b(fc|cf|sc|afc|cd|ud|sd|rc|ssc|calcio|club|as|ac)\\b"), " ")
            .replace(Regex("\\s+"), " ").trim()

    private fun variants(t: Team): Set<String> {
        val v = HashSet<String>()
        for (n in listOf(t.name, t.short)) {
            val p = plain(n)
            if (p.isNotEmpty()) v.add(p)
            val q = STOP.replace(p, " ").replace(Regex("\\s+"), " ").trim()
            if (q.isNotEmpty()) v.add(q)
            for ((k, rx) in ALIAS) if (rx.containsMatchIn(p)) EXTRA[k]?.let { v.addAll(it) }
        }
        return v.filter { (it.length >= 4 || it in setOf("om", "psg", "ol")) && it !in GENERIC }.toSet()
    }

    // Pour chaque match, les chaînes du guide qui le diffusent : programme commencé jusqu'à 45 min avant le coup d'envoi
    // (avant-match) ou jusqu'à 20 min après, encore à l'antenne 40 min après, qui nomme les deux équipes
    // (ou une seule sur une chaîne de sport).
    fun attach(fx: List<Fixture>, chans: List<Channel>, epg: Epg): List<Match> {
        if (fx.isEmpty()) return emptyList()
        val lo = fx.minOf { it.kick } - 45 * 60000L
        val hi = fx.maxOf { it.kick } + 20 * 60000L
        class Cand(val c: Channel, val p: Prog, val txt: String, val sport: Boolean)
        val cands = ArrayList<Cand>()
        for (c in chans) {
            val l = epg.progs[c.epgId] ?: continue
            val sport = SPORT_CH.containsMatchIn(c.cat) || SPORT_CH.containsMatchIn(c.name)
            for (p in l) {
                if (p.start < lo || p.start > hi) continue
                cands.add(Cand(c, p, " " + plain(p.title + " " + p.sub + " " + p.desc.take(220)) + " ", sport))
            }
        }
        return fx.map { f ->
            val vh = variants(f.home); val va = variants(f.away)
            val hits = cands.filter { k ->
                k.p.start >= f.kick - 45 * 60000L && k.p.start <= f.kick + 20 * 60000L && k.p.stop >= f.kick + 40 * 60000L && run {
                    val h = vh.any { k.txt.contains(" $it ") }
                    val a = va.any { k.txt.contains(" $it ") }
                    (h && a) || ((h || a) && k.sport)
                }
            }.distinctBy { it.c.id }.map { it.c to it.p }
            Match(f, hits)
        }
    }
}

private fun isLive(f: Fixture, now: Long): Boolean = !isGone(f, now) && (
    f.status == "IN_PLAY" || f.status == "PAUSED" || f.status == "LIVE" ||
        ((f.status == "SCHEDULED" || f.status == "TIMED") && now >= f.kick && now < f.kick + 115 * 60000L))

// Minute réelle donnée par le service ; à défaut, estimation sans la mi-temps (≈).
private fun minuteLabel(f: Fixture, now: Long): String {
    if (f.status == "PAUSED") return "Half-time"
    if (f.minute.isNotBlank()) return if (f.minute.equals("HT", true)) "Half-time" else f.minute
    val e = ((now - f.kick) / 60000L).toInt().coerceAtLeast(0)
    return when {
        e <= 45 -> "\u2248 ${e.coerceAtLeast(1)}'"
        e <= 60 -> "Half-time"
        else -> "\u2248 ${(e - 15).coerceAtMost(120)}'"
    }
}

private fun isGone(f: Fixture, now: Long = System.currentTimeMillis()): Boolean =
    f.status in setOf("FINISHED", "AWARDED", "POSTPONED", "CANCELLED", "SUSPENDED") ||
        (now > f.kick + 130 * 60000L && !(f.status == "IN_PLAY" && f.minute.isNotBlank()) && f.status != "PAUSED")

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SportsScreen(
    chans: List<Channel>, epg: Epg, recs: List<Rec>, cfg: Cfg, playing: Channel?,
    onPlay: (Channel) -> Unit, onPreview: (Channel) -> Unit, onDvr: (Channel, Prog, String) -> Unit, onBack: () -> Unit
) {
    val ctx = LocalContext.current
    var clock by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30000); clock = System.currentTimeMillis() } }
    remember { FootPrefs.load(ctx); 0 }
    var fixtures by remember { mutableStateOf<List<Fixture>?>(FootballSrc.list.takeIf { it.isNotEmpty() }) }
    var err by remember { mutableStateOf("") }
    // Résultats (ESPN) : à l'entrée (la dernière liste s'affiche tout de suite, rechargée si elle a plus d'une minute),
    // puis toutes les 2 min pendant un match, sinon toutes les 15 min. Rechargés aussi quand on change compétitions ou clubs.
    LaunchedEffect(FootPrefs.comps, FootPrefs.clubs) {
        // Pendant les matchs : scores en direct toutes les 30 s (tableau du jour des compétitions concernées),
        // calendrier complet toutes les 5 min ; sans match : toutes les 10 min.
        var age = 60_000L
        var lastFull = 0L
        while (true) {
            val now = System.currentTimeMillis()
            val cur = fixtures.orEmpty()
            val busy = cur.any { isLive(it, now) || (it.kick > now && it.kick < now + 15 * 60000L) }
            val l = if (lastFull == 0L || now - lastFull >= (if (busy) 300_000L else 600_000L)) {
                FootballSrc.load(ctx, age).also { lastFull = System.currentTimeMillis() }
            } else FootballSrc.liveUpdate()
            fixtures = l; err = FootballSrc.err
            val n2 = System.currentTimeMillis()
            val busy2 = l.any { isLive(it, n2) || (it.kick > n2 && it.kick < n2 + 15 * 60000L) }
            delay(if (busy2) 30_000L else 600_000L)
            age = 0L
        }
    }
    var matches by remember { mutableStateOf(SportsMem.matches) }
    LaunchedEffect(fixtures, chans, epg.progs) {
        val f = fixtures ?: return@LaunchedEffect
        val r = withContext(Dispatchers.Default) { SportsFind.attach(f, chans, epg) }
        matches = r; SportsMem.matches = r
    }
    var filter by remember { mutableStateOf("") }
    var pick by remember { mutableStateOf<Match?>(null) }
    var cust by remember { mutableStateOf("") }          // page des réglages Football ("" = fermé)
    val allM = matches.orEmpty().filter { !isGone(it.fx, clock) && (it.fx.kick > clock - 3 * 3600000L) }
    fun fav(m: Match) = FootPrefs.isClub(m.fx.home.id) || FootPrefs.isClub(m.fx.away.id)
    // Compétitions choisies seulement (celles chargées pour les clubs suivis servent à « My clubs »).
    val all = allM.filter { it.fx.slug in FootPrefs.comps }
    val comps = remember(all) { all.groupingBy { it.fx.comp }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }
    val shownM = if (filter.isEmpty()) all else all.filter { it.fx.comp == filter }
    // Ordre dans chaque rangée : vos clubs, puis les matchs sur vos chaînes, puis l'heure.
    val order = compareBy<Match>({ if (fav(it)) 0 else 1 }, { if (it.chans.isEmpty()) 1 else 0 }, { it.fx.kick })
    val live = shownM.filter { isLive(it.fx, clock) }.sortedWith(order)
    val dayEnd = remember(clock / 3600000L) { Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis }
    val today = shownM.filter { !isLive(it.fx, clock) && it.fx.kick > clock && it.fx.kick < dayEnd }.sortedWith(order)
    val tomorrow = shownM.filter { !isLive(it.fx, clock) && it.fx.kick >= dayEnd && it.fx.kick < dayEnd + 86400000L }.sortedWith(order)
    // Vos clubs : en direct puis prochains matchs (7 jours), même si leur compétition est masquée.
    val mine = if (filter.isEmpty()) allM.filter { fav(it) && (isLive(it.fx, clock) || it.fx.kick > clock) }
        .sortedWith(compareBy({ if (isLive(it.fx, clock)) 0 else 1 }, { it.fx.kick })) else emptyList()
    val remIds = remember(recs) { recs.filter { it.kind == "rem" }.map { it.id }.toHashSet() }
    // Chaîne d'un match : celle choisie avec « Watch on », sinon une de votre pays, la meilleure qualité d'abord.
    fun qRank(c: Channel): Int = when (Versions.quality(c.name)) { "UHD", "4K" -> 0; "FHD" -> 1; "HD" -> 2; "" -> 3; else -> 4 }
    fun chosen(m: Match): Channel? {
        SportsMem.pref[m.key]?.let { id -> m.chans.firstOrNull { it.first.id == id }?.let { return it.first } }
        return m.chans.map { it.first }.sortedWith(compareBy({ if (cfg.country.isNotEmpty() && countryOf(it.cat, cfg) == cfg.country) 0 else 1 }, { qRank(it) })).firstOrNull()
    }
    var focusedKey by remember { mutableStateOf("") }
    val focused: Match? = allM.firstOrNull { it.key == focusedKey }
    var watchOn by remember { mutableStateOf(false) }   // vrai : la boîte du match sert à choisir la chaîne (appui long)
    // Mini téléviseur : la carte en direct sur laquelle on s'arrête (1 s) passe à l'écran ;
    // au moins 2 s entre deux changements, l'ancien flux s'arrête avant le nouveau (un seul lecteur).
    LaunchedEffect(focused?.key) {
        val m = focused ?: return@LaunchedEffect
        if (!isLive(m.fx, System.currentTimeMillis())) return@LaunchedEffect
        val ch = chosen(m) ?: return@LaunchedEffect
        delay(1000)
        if (playing?.id == ch.id) return@LaunchedEffect
        val since = System.currentTimeMillis() - SportsMem.lastTune
        if (since < 2000) delay(2000 - since)
        SportsMem.lastTune = System.currentTimeMillis()
        onPreview(ch)
    }
    fun hasRem(m: Match) = m.chans.any { (c, p) -> "${c.id}_${p.start}_rem" in remIds }

    // Sélection : chaque rangée garde sa carte ; en revenant du menu, retour sur la carte quittée.
    val reqs = remember { HashMap<String, FocusRequester>() }
    fun req(k: String) = reqs.getOrPut(k) { FocusRequester() }
    val rowLast = remember { HashMap<String, String>() }
    val last = remember { arrayOf("") }
    val pillReqs = remember { HashMap<String, FocusRequester>() }
    fun pillReq(k: String) = pillReqs.getOrPut(k) { FocusRequester() }
    // Carte quittée seulement si elle est encore affichée (le filtre a pu changer).
    val keysRef = remember { arrayOf<List<String>>(emptyList()) }
    val shownKeys = (mine.map { "mine" + it.key } + live.map { "live" + it.key } + today.map { "today" + it.key } + tomorrow.map { "tomorrow" + it.key })
    keysRef[0] = shownKeys
    fun focusLast(): Boolean = try { val r = reqs[last[0]]; if (r != null && last[0] in keysRef[0]) { r.requestFocus(); true } else false } catch (e: Exception) { false }
    fun focusFirst(): Boolean = try { val k = keysRef[0].firstOrNull(); val r = k?.let { reqs[it] }; if (r != null) { r.requestFocus(); true } else false } catch (e: Exception) { false }
    DisposableEffect(Unit) {
        val f = { focusLast() || try { pillReq(filter).requestFocus(); true } catch (e: Exception) { false } }
        RailNav.returnFocus = f
        onDispose { if (RailNav.returnFocus === f) RailNav.returnFocus = null }
    }
    LaunchedEffect(matches != null) {
        if (matches != null) { delay(150); if (!focusLast()) try { pillReq(filter).requestFocus() } catch (e: Exception) { } }
    }
    var custRet by remember { mutableStateOf("") }
    var league by remember { mutableStateOf("") }
    // Clubs de la compétition choisie dans « Add a club ».
    var teamsL by remember { mutableStateOf<List<FootPrefs.Club>?>(null) }
    LaunchedEffect(league) { teamsL = null; if (league.isNotEmpty()) teamsL = withContext(Dispatchers.IO) { Espn.teams(league) } }
    fun custBack() {
        cust = when (cust) {
            "comps", "clubs" -> { custRet = cust; "main" }
            "league" -> "clubs"
            "teams" -> "league"
            else -> ""
        }
        if (cust.isEmpty()) try { pillReq("#custom").requestFocus() } catch (e: Exception) { }
    }
    BackHandler { if (pick != null) { pick = null; watchOn = false } else if (cust.isNotEmpty()) custBack() else RailNav.focusMenu?.invoke() ?: onBack() }

    val msgNow = when {
        matches == null && err.isEmpty() -> "Loading matches\u2026"
        err.isNotEmpty() && allM.isEmpty() -> "Can't load matches right now. Try again in a moment."
        shownM.isEmpty() && mine.isEmpty() -> "No match today or tomorrow in your competitions. Use Customize to choose them."
        else -> ""
    }
    val bgTop = Th.header; val bgMid = Th.bgMid; val gold = Th.sel
    BoxWithConstraints(Modifier.fillMaxSize()
        .graphicsLayer(compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen)
        .drawWithContent {
            // Fond de l'écran, avec un trou là où la vidéo (dessinée dessous) apparaît.
            drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(0f to bgTop, 0.25f to bgMid, 1f to bgMid))
            // Même fond que les Enregistrements : lueur dorée en haut à droite et anneaux fins comme le logo.
            val gc = androidx.compose.ui.geometry.Offset(size.width * 0.92f, size.height * 0.12f)
            drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(gold.copy(alpha = 0.13f), Color.Transparent), center = gc, radius = size.width * 0.45f),
                radius = size.width * 0.45f, center = gc)
            val rc = androidx.compose.ui.geometry.Offset(size.width * 0.96f, size.height * 1.02f)
            for (i in 1..3) drawCircle(gold.copy(alpha = 0.07f - i * 0.015f), radius = size.height * (0.30f + i * 0.17f), center = rc,
                style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
            val mw = size.width * SPORT_W
            drawRoundRect(Color.Transparent, androidx.compose.ui.geometry.Offset(size.width - SPORT_END.toPx() - mw, SPORT_TOP.toPx()),
                androidx.compose.ui.geometry.Size(mw, mw * 9f / 16f), androidx.compose.ui.geometry.CornerRadius(10.dp.toPx()),
                blendMode = androidx.compose.ui.graphics.BlendMode.Clear)
            drawContent()
        }) {
        val miniW = maxWidth * SPORT_W
        val miniH = miniW * 9f / 16f
        // Cadre et nom de la chaîne sur le mini téléviseur.
        Box(Modifier.align(Alignment.TopEnd).padding(top = SPORT_TOP, end = SPORT_END).size(miniW, miniH)
            .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(10.dp))) {
            if (playing == null) Text("Select a live match", color = Th.sub, fontSize = 14.sp, modifier = Modifier.align(Alignment.Center))
            else Text(niceName(playing.name), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp).clip(RoundedCornerShape(5.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 6.dp, vertical = 2.dp))
        }
        // À gauche du mini téléviseur : le match sélectionné en grand.
        val fm = focused ?: live.firstOrNull() ?: mine.firstOrNull()
        Box(Modifier.padding(start = RAIL_W + 28.dp, top = SPORT_TOP, end = miniW + SPORT_END + 24.dp).height(miniH).fillMaxWidth()) {
            if (fm != null) MatchInfo(fm, isLive(fm.fx, clock), clock, chosen(fm), cfg)
        }
        Column(Modifier.fillMaxSize().padding(start = RAIL_W)) {
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Football", color = Th.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                Spacer(Modifier.width(18.dp))
                // Filtres : Tout + les compétitions qui ont des matchs (le filtre s'applique en s'y posant, comme les onglets).
                val pills = listOf("") + comps + "#custom"
                PillBar(Modifier.weight(1f, fill = false)) {
                    LazyRow(Modifier.focusProperties { enter = { pillReq(filter) } }.focusGroup()
                        .onPreviewKeyEvent { ev ->
                            ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown && (focusLast() || focusFirst())
                        }) {
                        items(pills) { k ->
                            var pf by remember { mutableStateOf(false) }
                            Box(
                                Modifier.focusRequester(pillReq(k))
                                    .onFocusChanged { pf = it.isFocused; if (it.isFocused && filter != k && k != "#custom") filter = k }
                                    .clickable(remember { MutableInteractionSource() }, null) { if (k == "#custom") { custRet = ""; cust = "main" } else filter = k }
                            ) { PillTab(if (k.isEmpty()) "All" else if (k == "#custom") "\u2699 Customize" else k, filter == k, pf, hPad = 12.dp) }
                        }
                    }
                }
            }
            if (msgNow.isNotEmpty()) {
                Text(msgNow, color = Th.sub, fontSize = 15.sp, modifier = Modifier.padding(start = 28.dp, top = SPORT_TOP + miniH - 40.dp, end = 40.dp))
            }
        }
        // Les rangées commencent sous le mini téléviseur et défilent dans leur zone (jamais dessous).
        if (msgNow.isEmpty()) {
            val lc = rememberLazyListState()
            val rowStates = remember { HashMap<String, androidx.compose.foundation.lazy.LazyListState>() }
            val titleIdx = remember { HashMap<String, Int>() }
            val scope = rememberCoroutineScope()
            fun scrollTo(rk: String, ix: Int) {
                val t = titleIdx[rk] ?: return
                scope.launch {
                    try { lc.animateScrollToItem(t) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                }
                scope.launch {
                    try { rowStates[rk]?.animateScrollToItem(ix) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                }
            }
            LazyColumn(state = lc, modifier = Modifier.fillMaxSize().padding(start = RAIL_W, top = SPORT_TOP + miniH + 4.dp).clipToBounds(), contentPadding = PaddingValues(bottom = 40.dp)) {
                    var n = 0
                    fun section(rk: String, title: String, l: List<Match>, liveRow: Boolean, mixed: Boolean = false) {
                        if (l.isEmpty()) return
                        titleIdx[rk] = n; n += 2
                        item(key = "t$rk") {
                            Row(Modifier.padding(start = 28.dp, top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (liveRow) { Box(Modifier.size(9.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFFFF4D4D))); Spacer(Modifier.width(8.dp)) }
                                Text(title, color = Th.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                Text("  \u00b7  ${l.size}", color = Th.sub, fontSize = 14.sp)
                            }
                        }
                        item(key = "r$rk") {
                            LazyRow(
                                state = rowStates.getOrPut(rk) { androidx.compose.foundation.lazy.LazyListState() },
                                modifier = Modifier.focusProperties { enter = { rowLast[rk]?.takeIf { it in keysRef[0] }?.let { k -> reqs[k] } ?: FocusRequester.Default } }.focusGroup(),
                                contentPadding = PaddingValues(start = 24.dp, end = 60.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                itemsIndexed(l, key = { _, it -> it.key }) { ix, m ->
                                    val ck = rk + m.key
                                    val lv = if (mixed) isLive(m.fx, clock) else liveRow
                                    MatchCard(m, lv, clock, hasRem(m), fav(m), req(ck), { rowLast[rk] = ck; last[0] = ck; focusedKey = m.key; scrollTo(rk, ix) },
                                        // Appui long : choisir la chaîne (« Watch on ») ou les rappels.
                                        onLong = { watchOn = lv; pick = m }) {
                                        // OK : en direct = plein écran sur la chaîne choisie ; à venir = rappels.
                                        val ch = if (lv) chosen(m) else null
                                        if (ch != null) onPlay(ch) else { watchOn = false; pick = m }
                                    }
                                }
                            }
                        }
                    }
                    section("mine", "My clubs", mine, false, mixed = true)
                    section("live", "Live now", live, true)
                    section("today", "Coming up today", today, false)
                    section("tomorrow", "Tomorrow", tomorrow, false)
            }
        }
        SideRail("sports")

        // Réglages Football : compétitions affichées et clubs suivis.
        if (cust.isNotEmpty()) {
            val title = when (cust) { "comps" -> "Competitions"; "clubs" -> "My clubs"; "league" -> "Add a club"; "teams" -> FootPrefs.NAMES[league] ?: "Clubs"; else -> "Football settings" }
            PanelDialog(title, { custBack() }) {
                when (cust) {
                    "main" -> {
                        item { PItem("Competitions", "${FootPrefs.comps.size} shown \u00b7 choose which ones appear", { cust = "comps" }, autoFocus = custRet != "clubs") }
                        item { PItem("My clubs", FootPrefs.clubs.joinToString(", ") { it.name }.ifBlank { "None yet \u00b7 follow your clubs" }, { cust = "clubs" }, autoFocus = custRet == "clubs") }
                    }
                    "comps" -> items(FootPrefs.ALL.size) { i ->
                        val (slug, n) = FootPrefs.ALL[i]
                        PSwitch(n, "", slug in FootPrefs.comps, { FootPrefs.toggleComp(ctx, slug) }, autoFocus = i == 0)
                    }
                    "clubs" -> {
                        item { PItem("Add a club", "Choose a competition, then your clubs", { cust = "league" }, autoFocus = true) }
                        items(FootPrefs.clubs.size) { i ->
                            val k = FootPrefs.clubs[i]
                            PItem(k.name, "OK to stop following", { FootPrefs.toggleClub(ctx, k) }, icon = k.crest)
                        }
                    }
                    "league" -> items(FootPrefs.ALL.size) { i ->
                        val (slug, n) = FootPrefs.ALL[i]
                        PItem(n, "", { league = slug; cust = "teams" }, autoFocus = if (league.isEmpty()) i == 0 else slug == league)
                    }
                    "teams" -> {
                        val l = teamsL
                        if (l == null) item { PInfo("Loading clubs\u2026") }
                        else if (l.isEmpty()) item { PInfo("No club found for this competition right now.") }
                        else items(l.size) { i ->
                            val k = l[i]
                            PItem(k.name, if (FootPrefs.isClub(k.id)) "\u2605 Following" else "", { FootPrefs.toggleClub(ctx, k) }, icon = k.crest, autoFocus = i == 0)
                        }
                    }
                }
            }
        }

        // Choix de la chaîne (match en direct) ou rappel (match à venir).
        val pm = pick
        if (pm != null) {
            val started = isLive(pm.fx, clock)
            PanelDialog(
                if (started) "Watch on" else pm.fx.home.short + " \u2013 " + pm.fx.away.short, { pick = null; watchOn = false },
                side = PSide("Match") { _ ->
                    Column {
                        Text(pm.fx.comp, color = Th.sub, fontSize = 14.sp)
                        Spacer(Modifier.height(8.dp))
                        TeamLine(pm.fx.home, Th.text, 22.sp, 34.dp)
                        Spacer(Modifier.height(4.dp))
                        TeamLine(pm.fx.away, Th.text, 22.sp, 34.dp)
                        Spacer(Modifier.height(8.dp))
                        Text(if (started) "Started ${hm(pm.fx.kick)}" else whenLabel(pm.fx.kick, clock), color = Th.sub, fontSize = 14.sp)
                    }
                }
            ) {
                if (pm.chans.isEmpty()) item { PInfo("None of your channels shows this match in its guide.") }
                else if (!started) item { PInfo("OK on a channel sets or removes a reminder.") }
                items(pm.chans.size) { i ->
                    val (c, p) = pm.chans[i]
                    val q = Versions.quality(c.name)
                    val rem = "${c.id}_${p.start}_rem" in remIds
                    val on = started && playing?.id == c.id
                    val sub = listOfNotNull(countryLabel(countryOf(c.cat, cfg)), q.ifBlank { null }, if (on) "Playing" else null,
                        if (!started) (if (rem) "Reminder set" else "Remind me") else null).joinToString(" \u00b7 ")
                    PItem(niceName(c.name), sub, {
                        // En direct : la chaîne passe au mini téléviseur et devient celle du match.
                        if (started) { SportsMem.pref[pm.key] = c.id; SportsMem.lastTune = System.currentTimeMillis(); onPreview(c); pick = null; watchOn = false }
                        else onDvr(c, p, if (rem) "unrem" else "rem")
                    }, icon = c.icon, autoFocus = if (started) (chosen(pm)?.id == c.id) else i == 0)
                }
            }
        }
    }
}

private fun whenLabel(t: Long, now: Long): String {
    val c = Calendar.getInstance().apply { timeInMillis = now }
    val d = Calendar.getInstance().apply { timeInMillis = t }
    val same = c.get(Calendar.DAY_OF_YEAR) == d.get(Calendar.DAY_OF_YEAR) && c.get(Calendar.YEAR) == d.get(Calendar.YEAR)
    if (same) return "Today " + hm(t)
    val n = Calendar.getInstance().apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, 1) }
    if (n.get(Calendar.DAY_OF_YEAR) == d.get(Calendar.DAY_OF_YEAR) && n.get(Calendar.YEAR) == d.get(Calendar.YEAR)) return "Tomorrow " + hm(t)
    return SimpleDateFormat("EEE d", Locale.ENGLISH).format(java.util.Date(t)) + " \u00b7 " + hm(t)
}


@Composable
private fun TeamLine(t: Team, col: Color, size: androidx.compose.ui.unit.TextUnit, crest: androidx.compose.ui.unit.Dp, score: Int? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(crest), contentAlignment = Alignment.Center) {
            if (t.crest.isNotBlank()) AsyncImage(model = t.crest, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
        Spacer(Modifier.width(10.dp))
        Text(t.short, color = col, fontSize = size, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (score != null) {
            Box(Modifier.width(30.dp), contentAlignment = Alignment.CenterEnd) {
                Text(score.toString(), color = col, fontSize = size, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

// Match sélectionné, en grand à gauche du mini téléviseur.
@Composable
private fun MatchInfo(m: Match, live: Boolean, now: Long, ch: Channel?, cfg: Cfg) {
    val fx = m.fx
    Column(Modifier.fillMaxSize().padding(top = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(fx.comp, color = Th.sub, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            if (live) {
                Spacer(Modifier.width(8.dp))
                Text("LIVE", color = Th.text, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.border(1.dp, Th.text, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
                Spacer(Modifier.width(8.dp))
                Text(minuteLabel(fx, now), color = Th.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(10.dp))
        TeamLine(fx.home, Th.text, 24.sp, 36.dp, if (live) fx.sh else null)
        if (live) Scorers(fx, fx.home)
        Spacer(Modifier.height(6.dp))
        TeamLine(fx.away, Th.text, 24.sp, 36.dp, if (live) fx.sa else null)
        if (live) Scorers(fx, fx.away)
        Spacer(Modifier.weight(1f))
        if (m.chans.isEmpty()) { Text("Not on your channels", color = Th.sub, fontSize = 13.sp, maxLines = 1); Spacer(Modifier.height(4.dp)) }
        Text(when {
            m.chans.isEmpty() -> whenLabel(fx.kick, now)
            live -> "OK full screen \u00b7 Hold OK: watch on\u2026"
            else -> whenLabel(fx.kick, now) + " \u00b7 OK: reminder"
        }, color = Th.text, fontSize = 13.sp, maxLines = 1)
    }
}

// Buteurs d'une équipe, sous son nom : « Haaland 23', 67' · Foden 51' (pen) ». Un but contre son camp compte pour l'autre équipe.
@Composable
private fun Scorers(fx: Fixture, t: Team) {
    val l = fx.goals.filter { it.teamId == t.id && it.player.isNotBlank() }
    if (l.isEmpty()) return
    val txt = l.groupBy { it.player }.entries.joinToString(" \u00b7 ") { (p, gs) ->
        p + " " + gs.joinToString(", ") { g -> g.minute + (if (g.pen) " (pen)" else "") + (if (g.og) " (og)" else "") }
    }
    Text("\u26BD  $txt", color = Th.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 46.dp, top = 1.dp))
}

// Carte d'un match : écussons, équipes, score en direct. Sélectionnée = fond clair et texte foncé (luminosité).
@Composable
private fun MatchCard(m: Match, liveRow: Boolean, now: Long, rem: Boolean, fav: Boolean, req: FocusRequester, onFocus: () -> Unit, onLong: () -> Unit, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val fired = remember { booleanArrayOf(false) }
    val none = m.chans.isEmpty()
    // Sélection habituelle de l'app : cadre de verre lumineux (fond plein seulement en thème Contraste élevé).
    val solid = f && Th.solidFocus
    val bg = if (solid) Th.focusBg else Th.cell
    val fg = if (solid) Th.focusText else if (none && !f) Th.sub else Th.text
    val sub = if (solid) Th.focusText.copy(alpha = 0.75f) else Th.sub
    val fx = m.fx
    Column(
        Modifier.width(262.dp).height(132.dp)
            .focusRequester(req)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }
            .onPreviewKeyEvent { ev -> okLong(ev, fired, onClick, onLong) }
            .focusable()
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .then(if (f) Modifier.glassFrame(RoundedCornerShape(12.dp), width = 2.dp) else Modifier.border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp)))
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text((if (fav) "\u2605 " else "") + fx.comp, color = sub, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (liveRow) Text("LIVE", color = fg, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(4.dp))
                    .border(1.dp, fg, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
            else if (rem) Text("\u23F0", color = fg, fontSize = 13.sp)
        }
        Spacer(Modifier.height(6.dp))
        TeamLine(fx.home, fg, 16.sp, 22.dp, if (liveRow) fx.sh else null)
        Spacer(Modifier.height(3.dp))
        TeamLine(fx.away, fg, 16.sp, 22.dp, if (liveRow) fx.sa else null)
        Spacer(Modifier.weight(1f))
        Row {
            Text(if (liveRow) minuteLabel(fx, now) else whenLabel(fx.kick, now),
                color = sub, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f))
            Text(if (none) "Not on your channels" else if (m.chans.size == 1) niceName(m.chans[0].first.name) else "${m.chans.size} channels",
                color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
