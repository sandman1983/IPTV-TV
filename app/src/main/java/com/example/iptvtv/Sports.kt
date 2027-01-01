package com.example.iptvtv

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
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
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.rotate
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.foundation.relocation.bringIntoViewResponder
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
// Les matchs viennent d'ESPN (sans clé),
// puis on cherche dans le guide les chaînes qui les diffusent (programme à l'heure du coup d'envoi qui nomme les équipes).

// Mini téléviseur de l'écran Football (même place dans MainActivity, où la vidéo est dessinée).
const val SPORT_W = 0.40f
val SPORT_TOP = 60.dp
val SPORT_END = 24.dp

class Team(val name: String, val short: String, val crest: String, val id: String = "", val color: String = "")

// Couleur d'un club (« c8102e ») ; null si absente ou trop sombre pour se voir sur le fond noir.
private fun teamColor(t: Team): Color? {
    val v = t.color.trim().removePrefix("#").toLongOrNull(16) ?: return null
    val c = Color(0xFF000000 or v)
    return if (c.red * 0.3f + c.green * 0.59f + c.blue * 0.11f < 0.12f) null else c
}

class Goal(val teamId: String, val player: String, val minute: String, val og: Boolean, val pen: Boolean)

class Fixture(
    val id: Long, val kick: Long, val status: String, val comp: String, val emblem: String,
    val home: Team, val away: Team, val sh: Int?, val sa: Int?, val minute: String = "", val slug: String = "",
    val goals: List<Goal> = emptyList(), val venue: String = ""
)

class Match(val fx: Fixture, val chans: List<Pair<Channel, Prog>>) {
    val key: String get() = fx.id.toString()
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
        "ita.coppa_italia" to "Coppa Italia", "ita.super_cup" to "Supercoppa Italiana", "ger.dfb_pokal" to "DFB-Pokal", "esp.super_cup" to "Supercopa de España",
        "usa.1" to "MLS", "bra.1" to "Brasileirão", "arg.1" to "Liga Argentina", "mex.1" to "Liga MX",
        "conmebol.libertadores" to "Copa Libertadores", "fifa.world" to "World Cup", "uefa.euro" to "Euro",
        "uefa.nations" to "Nations League", "caf.nations" to "Africa Cup of Nations", "fifa.cwc" to "Club World Cup"
    )
    val NAMES = ALL.toMap()
    private val DEF = setOf("eng.1", "esp.1", "ita.1", "ger.1", "fra.1", "uefa.champions", "uefa.europa", "uefa.europa.conf")
    // Coupes jouées par les clubs d'un championnat (pour la rangée « My clubs »).
    private val CUPS = mapOf(
        "eng" to listOf("eng.fa", "eng.league_cup"), "esp" to listOf("esp.copa_del_rey", "esp.super_cup"),
        "ita" to listOf("ita.coppa_italia", "ita.super_cup"), "ger" to listOf("ger.dfb_pokal"), "fra" to listOf("fra.coupe_de_france")
    )

    class Club(val id: String, val name: String, val crest: String, val slug: String)

    var comps by mutableStateOf(DEF)
    var clubs by mutableStateOf(listOf<Club>())
    var hideRe by mutableStateOf(false)      // rediffusions : scores cachés (sans spoiler)
    private var loaded = false
    private fun sp(c: Context) = c.getSharedPreferences("sports", 0)

    fun load(c: Context) {
        if (loaded) return
        loaded = true
        val p = sp(c)
        p.getString("comps", null)?.let { v -> comps = v.split(",").filter { it.isNotBlank() }.toSet() }
        hideRe = p.getBoolean("hidere", false)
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
    fun toggleHideRe(c: Context) { hideRe = !hideRe; sp(c).edit().putBoolean("hidere", hideRe).apply() }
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

// ESPN (source principale, sans clé) : tableau des scores de chaque compétition, d'il y a 7 jours à dans 7 jours.
object Espn {
    private val isoM = SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    private val isoS = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    private val ymd = SimpleDateFormat("yyyyMMdd", Locale.US)

    var lastErr = ""   // dernière erreur (affichée dans Customize, pour savoir si ESPN répond)
    fun get(u: String): JSONObject? = try {
        val con = URL(u).openConnection() as HttpURLConnection
        con.connectTimeout = 10000; con.readTimeout = 15000
        con.useCaches = false
        con.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 11; SHIELD Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36")
        con.setRequestProperty("Accept", "application/json")
        try {
            val code = con.responseCode
            if (code in 200..299) JSONObject(con.inputStream.bufferedReader().use { it.readText() }).also { lastErr = "" }
            else { lastErr = "HTTP $code"; null }
        } finally { con.disconnect() }
    } catch (e: Exception) { lastErr = e.javaClass.simpleName; null }

    private fun date(s: String): Long? = try { synchronized(isoM) { (if (s.length > 17) isoS.parse(s) else isoM.parse(s))?.time } } catch (e: Exception) { null }

    // null = la compétition n'a pas répondu.
    // Calendrier (hier à +7 jours) ; pendant les matchs, le tableau du jour (le plus à jour) remplace leurs scores et statuts.
    fun scoreboard(slug: String): List<Fixture>? {
        val now = System.currentTimeMillis()
        val d1 = synchronized(ymd) { ymd.format(now - 7 * 86400000L) }; val d2 = synchronized(ymd) { ymd.format(now + 7 * 86400000L) }
        // Période entière ; si ESPN la refuse, jour par jour (aujourd'hui, demain, après-demain).
        val all = get("https://site.api.espn.com/apis/site/v2/sports/soccer/$slug/scoreboard?dates=$d1-$d2&limit=300")?.let { parseBoard(slug, it) }
            ?: (0..2).map { d -> get("https://site.api.espn.com/apis/site/v2/sports/soccer/$slug/scoreboard?dates=" + synchronized(ymd) { ymd.format(now + d * 86400000L) })?.let { parseBoard(slug, it) } }
                .let { l -> if (l.all { it == null }) return null else l.filterNotNull().flatten().distinctBy { it.id } }
        // Jours passés (pour les rediffusions) : demandés jour par jour, une seule fois par jour et par compétition
        // (un match terminé ne change plus). Avant, ils ne venaient que de la période entière, qu'ESPN peut refuser :
        // il ne restait alors que les matchs du jour, et les rediffusions disparaissaient après minuit.
        val past = (1..7).flatMap { d -> pastDay(slug, now - d * 86400000L) }
        val merged = (all + past.filter { p -> all.none { it.id == p.id } }).sortedBy { it.kick }
        if (merged.none { it.kick <= now && it.kick > now - 4 * 3600000L }) return merged
        val today = today(slug).orEmpty().associateBy { it.id }
        return merged.map { today[it.id] ?: it }
    }

    private val pastCache = java.util.concurrent.ConcurrentHashMap<String, List<Fixture>>()
    private fun pastDay(slug: String, t: Long): List<Fixture> {
        val d = synchronized(ymd) { ymd.format(t) }
        val k = "$slug|$d"
        pastCache[k]?.let { return it }
        val r = get("https://site.api.espn.com/apis/site/v2/sports/soccer/$slug/scoreboard?dates=$d")?.let { parseBoard(slug, it) } ?: return emptyList()
        if (pastCache.size > 400) pastCache.clear()
        pastCache[k] = r
        return r
    }

    // Matchs plus anciens (de 8 à 45 jours), pour les rediffusions : pendant une trêve, les chaînes repassent la dernière journée
    // jouée (Ligue des champions en décembre…). Une seule demande par compétition ; si ESPN la refuse, les coupes d'Europe
    // sont lues jour par jour (mardi, mercredi, jeudi). null = pas de réponse.
    fun older(slug: String): List<Fixture>? {
        val now = System.currentTimeMillis()
        val d1 = synchronized(ymd) { ymd.format(now - OLD_DAYS * 86400000L) }; val d2 = synchronized(ymd) { ymd.format(now - 8 * 86400000L) }
        val l = get("https://site.api.espn.com/apis/site/v2/sports/soccer/$slug/scoreboard?dates=$d1-$d2&limit=300")?.let { parseBoard(slug, it) }
        if (!l.isNullOrEmpty() || !slug.startsWith("uefa.")) return l
        val out = ArrayList<Fixture>()
        val cal = Calendar.getInstance()
        for (d in 8..OLD_DAYS) {
            cal.timeInMillis = now - d * 86400000L
            if (cal.get(Calendar.DAY_OF_WEEK) in setOf(Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY)) out.addAll(pastDay(slug, cal.timeInMillis))
        }
        return if (out.isEmpty()) l else out.distinctBy { it.id }
    }
    const val OLD_DAYS = 45

    // Tableau du jour seul (le plus à jour) : pour rafraîchir les scores en direct.
    fun today(slug: String): List<Fixture>? = get("https://site.api.espn.com/apis/site/v2/sports/soccer/$slug/scoreboard?_=" + System.currentTimeMillis() / 15000L)?.let { parseBoard(slug, it) }

    // Buteurs d'une liste d'actions (tableau des scores : « details » ; fiche du match : « keyEvents »).
    fun goalsOf(ds: org.json.JSONArray): List<Goal> {
        val out = ArrayList<Goal>()
        for (gi in 0 until ds.length()) {
            val d = ds.optJSONObject(gi) ?: continue
            val txt = d.optJSONObject("type")?.optString("text").orEmpty()
            val scored = d.optBoolean("scoringPlay") || (txt.contains("Goal", true) && !txt.contains("Kick", true) && !txt.contains("Disallowed", true)) ||
                txt.contains("Penalty - Scored", true)
            if (!scored || d.optBoolean("shootout")) continue
            val who = d.optJSONArray("athletesInvolved")?.optJSONObject(0)
                ?: d.optJSONArray("participants")?.optJSONObject(0)?.optJSONObject("athlete")
            val pl = who?.optString("shortName").orEmpty().ifBlank { who?.optString("displayName").orEmpty() }
            out.add(Goal(d.optJSONObject("team")?.optString("id").orEmpty(), pl, d.optJSONObject("clock")?.optString("displayValue").orEmpty(),
                d.optBoolean("ownGoal") || txt.contains("Own", true), d.optBoolean("penaltyKick") || txt.contains("Penalty", true)))
        }
        return out
    }

    // Fiche d'un match (secours quand le tableau des scores ne donne pas les buteurs).
    fun scorers(slug: String, id: Long): List<Goal>? {
        val j = get("https://site.api.espn.com/apis/site/v2/sports/soccer/$slug/summary?event=$id&_=" + System.currentTimeMillis() / 15000L) ?: return null
        return j.optJSONArray("keyEvents")?.let { goalsOf(it) } ?: j.optJSONArray("scoringPlays")?.let { goalsOf(it) } ?: emptyList()
    }

    private fun parseBoard(slug: String, j: JSONObject): List<Fixture> {
        val name = FootPrefs.NAMES[slug] ?: j.optJSONArray("leagues")?.optJSONObject(0)?.optString("name").orEmpty()
        // Logo de la compétition : la version « dark » d'ESPN (faite pour les fonds sombres) quand elle existe ;
        // sinon le logo normal, marqué « #w » pour être dessiné en blanc (un logo sombre ne disparaît jamais).
        val logos = j.optJSONArray("leagues")?.optJSONObject(0)?.optJSONArray("logos")
        val logo = run {
            if (logos == null || logos.length() == 0) return@run ""
            val all = (0 until logos.length()).mapNotNull { logos.optJSONObject(it) }
            val dark = all.firstOrNull { o -> o.optJSONArray("rel")?.let { r -> (0 until r.length()).any { r.optString(it) == "dark" } } == true }
            dark?.optString("href")?.takeIf { it.isNotBlank() } ?: all.first().optString("href").takeIf { it.isNotBlank() }?.let { "$it#w" }.orEmpty()
        }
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
                val team = Team(t.optString("displayName"), t.optString("shortDisplayName").ifBlank { t.optString("displayName") }, t.optString("logo"), t.optString("id"),
                    t.optString("color").takeIf { it.isNotBlank() && it != "000000" } ?: t.optString("alternateColor"))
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
            e.optJSONArray("competitions")?.optJSONObject(0)?.optJSONArray("details")?.let { goals.addAll(goalsOf(it)) }
            // Stade (pour la photo du grand match).
            val vo = e.optJSONArray("competitions")?.optJSONObject(0)?.optJSONObject("venue")
            // Le nom du stade est à l'un de ces deux endroits selon les compétitions.
            val ve = e.optJSONObject("venue")
            val venue = listOf(vo?.optString("fullName"), vo?.optString("displayName"), ve?.optString("fullName"), ve?.optString("displayName"))
                .firstOrNull { !it.isNullOrBlank() }.orEmpty()
            out.add(Fixture(e.optString("id").toLongOrNull() ?: kick, kick, status, name, logo, h, a, sh, sa, minute, slug, goals, venue))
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

// Source des matchs : ESPN.
object FootballSrc {
    var list: List<Fixture> = emptyList(); private set
    var ts = 0L; private set
    var err = ""; private set
    private var key = ""
    fun replace(l: List<Fixture>) { list = l }

    // Dernière liste gardée sur l'appareil : après une sortie de l'app, Football s'ouvre tout de suite dessus
    // (comme Netflix / DAZN), puis les scores à jour la remplacent dès qu'ESPN répond.
    private fun file(c: Context) = File(c.filesDir, "football.json")
    private var restored = false
    fun restore(c: Context) {
        if (restored || list.isNotEmpty()) return
        restored = true
        old = read(oldFile(c)); oldTs = if (old.isEmpty()) 0L else oldFile(c).lastModified()
        val l = read(file(c))
        if (l.isNotEmpty()) { list = l; ts = file(c).lastModified(); source = "ESPN" }
    }
    // Matchs terminés plus anciens : seulement pour les rediffusions (à part, les autres pages n'ont pas à les parcourir).
    var old: List<Fixture> = emptyList(); private set
    private var oldTs = 0L
    private var oldKey = ""
    private fun oldFile(c: Context) = File(c.filesDir, "football_old.json")
    suspend fun loadOld(c: Context): List<Fixture> = withContext(Dispatchers.IO) {
        val want = FootPrefs.toFetch().sorted()
        val k = want.joinToString(",")
        val sp = c.getSharedPreferences("sports", 0)
        if (oldKey.isEmpty()) oldKey = sp.getString("oldkey", "").orEmpty()
        // Un match terminé ne change plus : deux fois par jour suffit.
        if (k == oldKey && old.isNotEmpty() && System.currentTimeMillis() - oldTs < 12 * 3600_000L) return@withContext old
        // L'une après l'autre : rien ne presse, et les scores en direct gardent la priorité.
        val res = want.map { s -> Espn.older(s) }
        if (res.any { it != null }) {
            old = res.filterNotNull().flatten().filter { it.status == "FINISHED" && it.sh != null }.distinctBy { it.id }
            oldTs = System.currentTimeMillis(); oldKey = k
            sp.edit().putString("oldkey", k).apply()
            write(oldFile(c), old)
        }
        old
    }
    private fun read(f: File): List<Fixture> {
        try {
            if (!f.exists()) return emptyList()
            val a = org.json.JSONArray(f.readText())
            fun team(o: JSONObject?) = Team(o?.optString("n").orEmpty(), o?.optString("s").orEmpty(), o?.optString("c").orEmpty(), o?.optString("i").orEmpty(), o?.optString("k").orEmpty())
            val out = ArrayList<Fixture>()
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val gl = o.optJSONArray("g")
                val goals = if (gl == null) emptyList() else (0 until gl.length()).mapNotNull { gl.optJSONObject(it) }.map {
                    Goal(it.optString("t"), it.optString("p"), it.optString("m"), it.optBoolean("og"), it.optBoolean("pen"))
                }
                out.add(Fixture(
                    o.optLong("id"), o.optLong("k"), o.optString("st"), o.optString("cp"), o.optString("em"),
                    team(o.optJSONObject("h")), team(o.optJSONObject("a")),
                    o.optInt("sh", -1).takeIf { it >= 0 }, o.optInt("sa", -1).takeIf { it >= 0 },
                    o.optString("mn"), o.optString("sl"), goals, o.optString("vn")
                ))
            }
            return out
        } catch (e: Exception) { return emptyList() }
    }
    private fun save(c: Context) = write(file(c), list)
    private fun write(f: File, l: List<Fixture>) {
        try {
            val a = org.json.JSONArray()
            fun team(t: Team) = JSONObject().put("n", t.name).put("s", t.short).put("c", t.crest).put("i", t.id).put("k", t.color)
            for (x in l) {
                val g = org.json.JSONArray()
                for (q in x.goals) g.put(JSONObject().put("t", q.teamId).put("p", q.player).put("m", q.minute).put("og", q.og).put("pen", q.pen))
                a.put(JSONObject().put("id", x.id).put("k", x.kick).put("st", x.status).put("cp", x.comp).put("em", x.emblem)
                    .put("h", team(x.home)).put("a", team(x.away)).put("sh", x.sh ?: -1).put("sa", x.sa ?: -1)
                    .put("mn", x.minute).put("sl", x.slug).put("g", g).put("vn", x.venue))
            }
            f.writeText(a.toString())
        } catch (e: Exception) { }
    }
    var source = ""; private set     // « ESPN », ou l'erreur quand ESPN ne répond pas

    suspend fun load(c: Context, maxAge: Long): List<Fixture> = withContext(Dispatchers.IO) {
        val want = FootPrefs.toFetch()
        val k = want.sorted().joinToString(",")
        if (k == key && list.isNotEmpty() && System.currentTimeMillis() - ts < maxAge) return@withContext list
        val res = coroutineScope { want.map { s -> async { Espn.scoreboard(s) } }.awaitAll() }
        if (res.any { it != null }) {
            list = res.filterNotNull().flatten().distinctBy { it.id }.sortedBy { it.kick }
            ts = System.currentTimeMillis(); key = k; err = ""; source = "ESPN"
            save(c)
        } else { err = "net"; source = "ESPN \u00b7 no answer (" + Espn.lastErr.ifBlank { "network" } + ")" }
        list
    }
}

// Scores en direct : seulement les compétitions qui ont un match en cours (une petite requête chacune).
suspend fun FootballSrc.liveUpdate(): List<Fixture> = withContext(Dispatchers.IO) {
    val now = System.currentTimeMillis()
    val slugs = list.filter { isLive(it, now) && it.slug.isNotEmpty() }.map { it.slug }.distinct()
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
    // Lecteur d'un match : match regardé, et carte où revenir dans Football (rangée d'origine).
    var watching by mutableStateOf("")
    // Rediffusions trouvées dans le guide (match terminé -> chaînes et heures où il repasse).
    var reairs: List<Match> = emptyList()
    var backRow = ""
    var backTo = ""
    // Côté affiché dans Football (true = Re-airing) : repris au retour du lecteur.
    var reMode = false
}

// Chaînes trouvées pour chaque match (et rediffusions), gardées sur l'appareil : après une sortie de l'app, Football
// s'ouvre tout de suite sur ses cartes ; la recherche dans le guide se refait derrière et les remplace sans rien effacer.
object MatchCache {
    private fun file(c: Context) = File(c.filesDir, "football_ch.json")
    private var tried = false
    private var last = ""

    private fun pack(l: List<Match>): org.json.JSONArray {
        val a = org.json.JSONArray()
        for (m in l) if (m.chans.isNotEmpty()) {
            val h = org.json.JSONArray()
            for ((c, p) in m.chans) h.put(JSONObject().put("c", c.id).put("n", c.name).put("s", p.start).put("e", p.stop).put("t", p.title).put("u", p.sub))
            a.put(JSONObject().put("id", m.fx.id).put("ch", h))
        }
        return a
    }
    @Synchronized fun save(c: Context) {
        try {
            val t = JSONObject().put("m", pack(SportsMem.matches.orEmpty())).put("r", pack(SportsMem.reairs)).toString()
            if (t == last) return
            // Écrit à côté puis renommé : une sortie de l'app au même moment ne laisse jamais un fichier à moitié écrit.
            val tmp = File(c.filesDir, "football_ch.tmp")
            tmp.writeText(t)
            if (tmp.renameTo(file(c))) last = t
        } catch (e: Exception) { }
    }
    fun restore(c: Context, fx: List<Fixture>, chans: List<Channel>, epg: Epg, old: List<Fixture> = emptyList()) {
        if (tried || SportsMem.matches != null || fx.isEmpty() || chans.isEmpty()) return
        tried = true
        try {
            val f = file(c)
            if (!f.exists()) return
            val o = JSONObject(f.readText())
            val ma = o.optJSONArray("m") ?: return
            val ra = o.optJSONArray("r") ?: org.json.JSONArray()
            val need = HashSet<Int>()
            for (a in listOf(ma, ra)) for (i in 0 until a.length()) {
                val h = a.optJSONObject(i)?.optJSONArray("ch") ?: continue
                for (k in 0 until h.length()) h.optJSONObject(k)?.let { need.add(it.optInt("c")) }
            }
            val byId = HashMap<Int, Channel>()
            for (x in chans) if (x.id in need) byId[x.id] = x
            fun readAll(a: org.json.JSONArray): Map<Long, List<Pair<Channel, Prog>>> {
                val out = HashMap<Long, List<Pair<Channel, Prog>>>()
                for (i in 0 until a.length()) {
                    val q = a.optJSONObject(i) ?: continue
                    val h = q.optJSONArray("ch") ?: continue
                    out[q.optLong("id")] = (0 until h.length()).mapNotNull { k ->
                        val x = h.optJSONObject(k) ?: return@mapNotNull null
                        // Chaîne retirée ou changée depuis : ignorée.
                        val ch = byId[x.optInt("c")]?.takeIf { it.name == x.optString("n") } ?: return@mapNotNull null
                        val s0 = x.optLong("s")
                        ch to (epg.progs[ch.epgId]?.firstOrNull { it.start == s0 } ?: Prog(x.optString("t"), x.optString("u"), "", "", s0, x.optLong("e")))
                    }
                }
                return out
            }
            val m = readAll(ma); val r = readAll(ra)
            SportsMem.reairs = (fx + old).distinctBy { it.id }.mapNotNull { f0 -> r[f0.id]?.takeIf { it.isNotEmpty() }?.let { Match(f0, it) } }
            SportsMem.matches = fx.map { f0 -> Match(f0, m[f0.id].orEmpty()) }
        } catch (e: Exception) { }
    }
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
        "om" to listOf("om", "marseille", "marsella"), "ol" to listOf("lyon"),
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
        "benfica" to listOf("benfica"), "porto" to listOf("porto", "fc porto"),
        // Noms traduits dans les guides (Praga, Brujas, Copenhague…).
        "slavia" to listOf("slavia prague", "slavia praga", "slavia prag", "slavia praha"),
        "sparta" to listOf("sparta prague", "sparta praga", "sparta prag", "sparta praha"),
        "brugge" to listOf("brugge", "bruges", "brujas"), "copenhagen" to listOf("copenhagen", "copenhague", "kobenhavn"),
        "red star" to listOf("red star", "estrella roja", "etoile rouge", "crvena zvezda"),
        "olympiacos" to listOf("olympiacos", "olympiakos", "olimpiacos"), "athletic" to listOf("athletic bilbao", "athletic de bilbao"),
        "psv" to listOf("psv", "psv eindhoven"), "bodo" to listOf("bodo glimt", "bod glimt"),
        "frankfurt" to listOf("eintracht", "frankfurt", "francfort"), "celta" to listOf("celta", "celta vigo", "celta de vigo"),
        "bologna" to listOf("bologna", "bolonia", "bologne"), "shakhtar" to listOf("shakhtar", "shaktar", "chakhtar"),
        "gilloise" to listOf("union saint gilloise", "union st gilloise", "union sg")
    )
    private val ALIAS = listOf(
        "bayern" to Regex("bayern"), "psg" to Regex("paris saint|paris sg|^psg$"), "om" to Regex("marseille"), "ol" to Regex("lyon"),
        "inter" to Regex("^inter\\b|internazionale"), "milan" to Regex("^ac milan$|^milan$"), "juventus" to Regex("juventus"),
        "napoli" to Regex("napoli"), "man utd" to Regex("manchester united|man united|man utd"), "man city" to Regex("manchester city|man city"),
        "tottenham" to Regex("tottenham"), "atletico" to Regex("atletico|atleti"), "barcelona" to Regex("barcelona|barca"),
        "real madrid" to Regex("real madrid"), "dortmund" to Regex("dortmund"), "leverkusen" to Regex("leverkusen"),
        "sporting" to Regex("sporting"), "benfica" to Regex("benfica"), "porto" to Regex("porto"),
        "slavia" to Regex("slavia pra"), "sparta" to Regex("sparta pra"), "brugge" to Regex("brugge"), "copenhagen" to Regex("copenhagen"),
        "red star" to Regex("red star"), "olympiacos" to Regex("olympiacos"), "athletic" to Regex("^athletic( bilbao)?$"), "psv" to Regex("^psv\\b"),
        "bodo" to Regex("^bodo? glimt"), "frankfurt" to Regex("eintracht frankfurt"), "celta" to Regex("^celta"), "bologna" to Regex("^bologna"),
        "shakhtar" to Regex("shakhtar"), "gilloise" to Regex("gilloise")
    )

    // Préparées une seule fois : cette fonction est appelée pour chaque programme du guide (des milliers de fois).
    private val RX_MARK = Regex("\\p{M}+")
    private val RX_SIGN = Regex("[^a-z0-9 ]")
    private val RX_CLUB = Regex("\\b(fc|cf|sc|afc|cd|ud|sd|rc|ssc|calcio|club|as|ac)\\b")
    private val RX_SPACE = Regex("\\s+")
    fun plain(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(RX_MARK, "")
            .replace(RX_SIGN, " ")
            .replace(RX_CLUB, " ")
            .replace(RX_SPACE, " ").trim()

    // Clubs dont le nom est aussi un mot courant (« así como », « a nice match », « the lens »…) : ce mot seul ne suffit pas.
    // Les deux équipes doivent être dans le titre, ou côte à côte avec un vrai séparateur (« Betis - Como », « Como vs Betis »).
    private val WORDY = setOf("como", "nice", "lens", "angers", "paris", "reading", "derby", "hearts", "wolves", "spurs", "excelsior")
    private const val VS_GAP = "[ .)]*(?:1907|fc|cf|calcio)?[ (]*\\d*[ ]*(?:[-\u2010-\u2015/]|\\b(?:vs?|x|contra|contre|against|gegen|frente al?)\\b)[. ]*\\d*[ )]*(?:(?:el|le|la|rc|ogc|sco|fc|real|us|as)\\b ?|l['\u2019])*"
    private fun has(t: String, v: Collection<String>) = v.any { t.contains(" $it ") }
    fun namesBoth(txt: String, title: String, p: Prog, vh: Set<String>, va: Set<String>): Boolean {
        if (!has(txt, vh) || !has(txt, va)) return false
        if (has(txt, vh - WORDY) && has(txt, va - WORDY)) return true
        if (has(title, vh) && has(title, va)) return true
        val raw = Normalizer.normalize((p.title + " . " + p.sub + " . " + p.desc.take(220)).lowercase(), Normalizer.Form.NFD).replace(RX_MARK, "")
        fun alt(v: Set<String>) = v.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        val h = alt(vh); val a = alt(va)
        return Regex("\\b(?:(?:$h)$VS_GAP(?:$a)|(?:$a)$VS_GAP(?:$h))\\b").containsMatchIn(raw)
    }
    // Une seule équipe nommée : jamais par un mot courant.
    fun namesOne(txt: String, vh: Set<String>, va: Set<String>) = has(txt, vh - WORDY) || has(txt, va - WORDY)

    fun sportChannel(c: Channel) = SPORT_CH.containsMatchIn(c.cat) || SPORT_CH.containsMatchIn(c.name)
    fun teamVariants(t: Team) = variants(t)
    private fun variants(t: Team): Set<String> {
        val v = HashSet<String>()
        for (n in listOf(t.name, t.short)) {
            val p = plain(n)
            if (p.isNotEmpty()) v.add(p)
            val q = STOP.replace(p, " ").replace(Regex("\\s+"), " ").trim()
            if (q.isNotEmpty()) v.add(q)
            for ((k, rx) in ALIAS) if (rx.containsMatchIn(p)) EXTRA[k]?.let { v.addAll(it) }
        }
        return v.filter { (it.length >= 4 || it in setOf("om", "psg", "ol", "psv")) && it !in GENERIC }.toSet()
    }

    // Grands matchs : l'antenne peut commencer jusqu'à 2 h avant, si le programme nomme les DEUX équipes.
    // Pour chaque match, les chaînes du guide qui le diffusent : programme commencé jusqu'à 45 min avant le coup d'envoi
    // (avant-match) ou jusqu'à 20 min après, encore à l'antenne 40 min après, qui nomme les deux équipes
    // (ou une seule sur une chaîne de sport).
    fun attach(fx: List<Fixture>, chans: List<Channel>, epg: Epg): List<Match> {
        if (fx.isEmpty()) return emptyList()
        val lo = fx.minOf { it.kick } - 120 * 60000L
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
                k.p.start >= f.kick - 120 * 60000L && k.p.start <= f.kick + 20 * 60000L && k.p.stop >= f.kick + 40 * 60000L && run {
                    namesBoth(k.txt, " " + plain(k.p.title) + " ", k.p, vh, va) || (k.sport && k.p.start >= f.kick - 45 * 60000L && namesOne(k.txt, vh, va))
                }
            }.distinctBy { it.c.id }.map { it.c to it.p }
            Match(f, hits)
        }
    }
}

// Émissions de résumés, magazines, avant / après-match : jamais une rediffusion entière (titre sans accents ni ponctuation).
private val RX_CLIPS = Regex("\\b(review|preview|highlights?|goals|round ?up|magazine|best of|resumen|resumenes|los goles|lo mejor|mejores momentos|la previa|post ?partido|" +
    "resumes?|les buts|temps forts|meilleurs moments|avant match|apres match|le mag|sintesi|tutti i gol|zusammenfassung|alle tore|resumos?|melhores momentos)\\b")
// Mots de la description qui disent « résumé », quand le titre ne nomme pas les deux équipes.
private val RX_CLIPS_D = Regex("\\b(highlights|mejores momentos|momentos mas destacados|resumenes|temps forts|meilleurs moments|melhores momentos|round ?up)\\b")
private val RX_VS = Regex(" (v|vs) ")
private val RX_YEAR = Regex("\\b(?:19|20)\\d\\d\\b")

// Rediffusions : programmes du guide qui commencent après la fin du match (joué dans les 45 derniers jours), longs (40 min ou plus,
// pas les résumés), sur une chaîne de sport ou « Only in Football », et qui nomment les DEUX équipes.
fun SportsFind.reairs(fx: List<Fixture>, chans: List<Channel>, epg: Epg, footCats: Set<String>, now: Long, liveOnly: Set<String> = emptySet()): List<Match> {
    val done = fx.filter {
        it.kick < now - 100 * 60000L && it.kick > now - Espn.OLD_DAYS * 86400000L && it.sh != null &&
            it.status !in setOf("POSTPONED", "CANCELLED") && (it.status == "FINISHED" || isGone(it, now))
    }
    if (done.isEmpty()) return emptyList()
    val lo = done.minOf { it.kick } + 100 * 60000L
    class Cand(val c: Channel, val p: Prog, val txt: String, val title: String)
    val cands = ArrayList<Cand>()
    for (c in chans) {
        if (!(c.cat in footCats || sportChannel(c))) continue
        // Catégories « Live matches only » : leur guide n'est fiable que pendant les matchs en direct.
        if (c.cat in liveOnly) continue
        val l = epg.progs[c.epgId] ?: continue
        for (p in l) {
            if (p.stop <= now || p.start < lo || p.start > now + 7 * 86400000L || p.stop - p.start < 40 * 60000L) continue
            val title = " " + plain(p.title) + " "
            if (RX_CLIPS.containsMatchIn(title)) continue
            cands.add(Cand(c, p, " " + plain(p.title + " " + p.sub + " " + p.desc.take(220)) + " ", title))
        }
    }
    if (cands.isEmpty()) return emptyList()
    // Index mot -> programmes : chaque match ne regarde que ceux qui contiennent un mot de son équipe (sinon des centaines
    // de matchs × des milliers de programmes).
    val byWord = HashMap<String, ArrayList<Cand>>()
    for (k in cands) for (w in k.txt.split(' ').toHashSet()) if (w.isNotEmpty()) byWord.getOrPut(w) { ArrayList() }.add(k)
    // Pour chaque match : les programmes qui nomment ses deux équipes, et s'ils les nomment dès le titre.
    val found0 = done.mapNotNull { f ->
        val vh = teamVariants(f.home); val va = teamVariants(f.away)
        if (vh.isEmpty() || va.isEmpty()) return@mapNotNull null
        fun inTitle(k: Cand) = vh.any { k.title.contains(" $it ") } && va.any { k.title.contains(" $it ") }
        val year = Calendar.getInstance().apply { timeInMillis = f.kick }.get(Calendar.YEAR)
        // Titre qui annonce une autre année : un match d'archives entre les mêmes équipes.
        fun archive(t: String): Boolean { val y = RX_YEAR.findAll(t).map { it.value.toInt() }.toList(); return y.isNotEmpty() && y.none { it in year - 1..year + 1 } }
        val hits = vh.flatMap { byWord[it.substringBefore(' ')].orEmpty() }.distinct()
            .filter { k -> k.p.start >= f.kick + 100 * 60000L && namesBoth(k.txt, k.title, k.p, vh, va) && !archive(k.title) &&
                (inTitle(k) || !RX_CLIPS_D.containsMatchIn(k.txt)) }.sortedBy { it.p.start }.map { it to inTitle(it) }
        if (hits.isEmpty()) null else f to hits
    }
    // Les mêmes équipes ont joué deux fois (championnat et coupe) : la compétition nommée par le guide, sinon le match le plus récent.
    val owner = HashMap<String, Fixture>()
    fun pair(f: Fixture, k: Cand) = listOf(f.home.id.ifBlank { f.home.name }, f.away.id.ifBlank { f.away.name }).sorted().joinToString("+") + "@" + k.c.id + "_" + k.p.start
    fun score(f: Fixture, k: Cand): Long = f.kick + (if (compNamed(f, k.txt)) 1000L * 86400000L else 0L)
    for ((f, l) in found0) for ((k, _) in l) { val id = pair(f, k); val o = owner[id]; if (o == null || score(f, k) > score(o, k)) owner[id] = f }
    val found = found0.mapNotNull { (f, l) -> l.filter { (k, _) -> owner[pair(f, k)] === f }.takeIf { it.isNotEmpty() }?.let { f to it } }
    // Un programme qui nomme plusieurs matchs différents (sans équipe commune) est une émission de résumés, dans toutes les langues.
    val named = HashMap<Cand, ArrayList<Fixture>>()
    for ((f, l) in found) for ((k, _) in l) named.getOrPut(k) { ArrayList() }.add(f)
    fun several(k: Cand): Boolean {
        if (RX_VS.findAll(k.txt).count() >= 3) return true
        val l = named[k].orEmpty()
        return l.any { a -> l.any { b -> setOf(a.home.id, a.away.id, b.home.id, b.away.id).size == 4 } }
    }
    return found.mapNotNull { (f, l) ->
        // Le titre nomme les deux équipes : c'est bien ce match, même si la description en cite d'autres.
        val hits = l.filter { (k, inTitle) -> inTitle || !several(k) }.map { it.first }
            .distinctBy { it.c.id.toString() + "_" + it.p.start }.sortedBy { it.p.start }.map { it.c to it.p }
        if (hits.isEmpty()) null else Match(f, hits)
    }
}

private fun compNamed(f: Fixture, txt: String): Boolean {
    val n = SportsFind.plain(f.comp)
    return (n.isNotEmpty() && txt.contains(" $n ")) || when (f.slug) {
        "uefa.champions" -> txt.contains(" champions ") || txt.contains(" campeones ")
        "uefa.europa" -> txt.contains(" europa league ")
        "uefa.europa.conf" -> txt.contains(" conference ")
        "esp.1" -> txt.contains(" laliga ") || txt.contains(" la liga ")
        else -> false
    }
}

private fun isLive(f: Fixture, now: Long): Boolean = !isGone(f, now) && (
    f.status == "IN_PLAY" || f.status == "PAUSED" || f.status == "LIVE" ||
        ((f.status == "SCHEDULED" || f.status == "TIMED") && now >= f.kick && now < f.kick + 115 * 60000L))

// Minute du match : à la craie ocre dans Caravage (« Mi-temps » reste écrit normalement).
@Composable
private fun MinuteTxt(t: String, c: Color, size: androidx.compose.ui.unit.TextUnit, w: FontWeight) {
    if (Th.atelier && chalkable(t)) ChalkNum(t, (size.value * 0.85f).dp, ochre = true)
    else Text(tr(t), color = c, fontSize = size, fontWeight = w, maxLines = 1)
}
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
    onPlay: (Channel) -> Unit, onPreview: (Channel) -> Unit, onDvr: (Channel, Prog, String) -> Unit,
    onCfg: (Cfg) -> Unit = {}, onBack: () -> Unit
) {
    val ctx = LocalContext.current
    var clock by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30000); clock = System.currentTimeMillis() } }
    remember { FootPrefs.load(ctx); FootballSrc.restore(ctx); MatchCache.restore(ctx, FootballSrc.list, chans, epg, FootballSrc.old); 0 }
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
        // Guide pas encore chargé : on garde les chaînes déjà connues au lieu de les effacer.
        if (epg.progs.isEmpty() && matches.orEmpty().any { it.chans.isNotEmpty() }) return@LaunchedEffect
        val r = withContext(Dispatchers.Default) { SportsFind.attach(f, chans, epg) }
        matches = r; SportsMem.matches = r
        if (epg.progs.isNotEmpty()) withContext(Dispatchers.IO) { MatchCache.save(ctx) }
    }
    // Rediffusions (recalculées avec le guide, et toutes les 10 min pour retirer celles passées).
    var reairM by remember { mutableStateOf(SportsMem.reairs) }
    // Matchs plus anciens (jusqu'à 45 jours), chargés après les scores du jour.
    var oldFx by remember { mutableStateOf(FootballSrc.old) }
    LaunchedEffect(FootPrefs.comps, FootPrefs.clubs) {
        delay(3000)
        oldFx = try { FootballSrc.loadOld(ctx) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; FootballSrc.old }
    }
    LaunchedEffect(fixtures, oldFx, chans, epg.progs, cfg.footOnly, cfg.liveOnly, clock / 600000L) {
        val f = fixtures ?: return@LaunchedEffect
        if (epg.progs.isEmpty() && reairM.isNotEmpty()) return@LaunchedEffect
        val fo = cfg.footOnly.toHashSet()
        val lo = cfg.liveOnly.toHashSet()
        val r = withContext(Dispatchers.Default) { SportsFind.reairs((f + oldFx).distinctBy { it.id }, chans, epg, fo, System.currentTimeMillis(), lo) }
        reairM = r; SportsMem.reairs = r
        if (epg.progs.isNotEmpty()) withContext(Dispatchers.IO) { MatchCache.save(ctx) }
    }
    var filter by remember { mutableStateOf("") }
    var pick by remember { mutableStateOf<Match?>(null) }
    // Page « Record » d'une chaîne, ouverte depuis la liste d'un match ; recRet = ligne où revenir.
    var recFor by remember { mutableStateOf<Pair<Channel, Prog>?>(null) }
    var recRet by remember { mutableStateOf("") }
    LaunchedEffect(pick == null) { if (pick == null) { recFor = null; recRet = "" } }
    var cust by remember { mutableStateOf("") }          // page des réglages Football ("" = fermé)
    // Les listes des rangées sont gardées tant que rien n'a changé (matchs, réglages, minute). Avant, elles étaient toutes
    // refiltrées, retriées et recréées à chaque appui sur une flèche, juste au moment où la liste devait glisser.
    val allM = remember(matches, clock) { matches.orEmpty().filter { !isGone(it.fx, clock) && (it.fx.kick > clock - 3 * 3600000L) } }
    fun fav(m: Match) = FootPrefs.isClub(m.fx.home.id) || FootPrefs.isClub(m.fx.away.id)
    // Compétitions choisies seulement (celles chargées pour les clubs suivis servent à « My clubs »).
    val all = remember(allM, FootPrefs.comps) { allM.filter { it.fx.slug in FootPrefs.comps } }
    val reairAll = remember(reairM, FootPrefs.comps, clock) { reairM.filter { m -> m.fx.slug in FootPrefs.comps && m.chans.any { it.second.stop > clock } } }
    fun byCount(l: List<Match>) = l.groupingBy { it.fx.comp }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
    val dayEnd = remember(clock / 3600000L) { Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis }
    // Bouton Matches / Re-airing (à gauche des compétitions, comme le pays dans le guide). S'ouvre sur Matches ;
    // sans aucun match en direct ou à venir, sur Re-airing. Au retour du lecteur : le côté quitté.
    val hasMatches = remember(allM, all, FootPrefs.clubs, clock, dayEnd) { allM.any { fav(it) && (isLive(it.fx, clock) || it.fx.kick > clock) } ||
        all.any { isLive(it.fx, clock) || (it.fx.kick > clock && it.fx.kick < dayEnd + 86400000L) } }
    val reAny = remember(reairM, FootPrefs.comps, FootPrefs.clubs, clock) { reairM.any { m -> (m.fx.slug in FootPrefs.comps || fav(m)) && m.chans.any { it.second.stop > clock } } }
    var userMode by remember { mutableStateOf<Boolean?>(if (SportsMem.backTo.isNotEmpty()) SportsMem.reMode else null) }
    val autoRe = userMode == null && matches != null && !hasMatches && reAny
    val reMode = userMode ?: autoRe
    SideEffect { SportsMem.reMode = reMode }
    // Les compétitions suivent le côté affiché : jamais de pastille vide.
    val comps = remember(all, reairAll, reMode) { byCount(if (reMode) reairAll else all) }
    val shownM = remember(all, filter) { if (filter.isEmpty()) all else all.filter { it.fx.comp == filter } }
    // Ordre dans chaque rangée : vos clubs, puis les matchs sur vos chaînes, puis l'heure.
    // En premier, ceux déjà à l'antenne avant le coup d'envoi.
    fun preAir(m: Match) = m.fx.kick > clock && !isLive(m.fx, clock) && m.chans.any { it.second.start <= clock && clock < it.second.stop }
    val order = compareBy<Match>({ if (preAir(it)) 0 else 1 }, { if (fav(it)) 0 else 1 }, { if (it.chans.isEmpty()) 1 else 0 }, { it.fx.kick })
    val live = remember(shownM, FootPrefs.clubs, clock, dayEnd) { shownM.filter { isLive(it.fx, clock) }.sortedWith(order) }
    val today = remember(shownM, FootPrefs.clubs, clock, dayEnd) { shownM.filter { !isLive(it.fx, clock) && it.fx.kick > clock && it.fx.kick < dayEnd }.sortedWith(order) }
    val tomorrow = remember(shownM, FootPrefs.clubs, clock, dayEnd) { shownM.filter { !isLive(it.fx, clock) && it.fx.kick >= dayEnd && it.fx.kick < dayEnd + 86400000L }.sortedWith(order) }
    // Rediffusions encore à venir ou en cours : celles à l'antenne d'abord, puis par heure.
    fun nextAir(m: Match): Long = m.chans.filter { it.second.stop > clock }.minOfOrNull { it.second.start.coerceAtLeast(clock) } ?: Long.MAX_VALUE
    // reairOn : toutes les compétitions ; reair : celle choisie dans les pastilles.
    val reairOn = remember(reairM, FootPrefs.comps, FootPrefs.clubs, clock) { reairM.map { m -> Match(m.fx, m.chans.filter { it.second.stop > clock }) }
        .filter { it.chans.isNotEmpty() && (it.fx.slug in FootPrefs.comps || fav(it)) }
        .sortedWith(compareBy({ if (fav(it)) 0 else 1 }, { nextAir(it) })) }
    val reair = remember(reairOn, filter) { if (filter.isEmpty()) reairOn else reairOn.filter { it.fx.comp == filter } }
    val reairKeys = remember(reair) { reair.map { it.key }.toHashSet() }
    // Vos clubs : en direct puis prochains matchs (7 jours), même si leur compétition est masquée.
    val mine = remember(allM, filter, FootPrefs.clubs, clock) { if (filter.isEmpty()) allM.filter { fav(it) && (isLive(it.fx, clock) || it.fx.kick > clock) }
        .sortedWith(compareBy({ if (isLive(it.fx, clock)) 0 else if (preAir(it)) 1 else 2 }, { it.fx.kick })) else emptyList() }
    // Rangées du côté affiché. Rediffusions rangées selon leur prochaine diffusion : à l'antenne, aujourd'hui, demain, plus tard.
    val sections: List<Pair<String, List<Match>>> = remember(reMode, reair, mine, live, today, tomorrow, clock, dayEnd) { (if (reMode) {
        val g = reair.groupBy { m -> val t = nextAir(m); if (t <= clock) "re_now" else if (t < dayEnd) "re_today" else if (t < dayEnd + 86400000L) "re_tom" else "re_next" }
        listOf("re_now", "re_today", "re_tom", "re_next").map { it to g[it].orEmpty() }
    } else listOf("mine" to mine, "live" to live, "today" to today, "tomorrow" to tomorrow)).filter { it.second.isNotEmpty() } }
    val remIds = remember(recs) { recs.filter { it.kind == "rem" }.map { it.id }.toHashSet() }
    // Chaîne d'un match : celle choisie avec « Watch on », sinon une de votre pays, la meilleure qualité d'abord.
    fun qRank(c: Channel): Int = when (Versions.quality(c.name)) { "UHD", "4K" -> 0; "FHD" -> 1; "HD" -> 2; "" -> 3; else -> 4 }
    fun chosen(m: Match): Channel? {
        SportsMem.pref[m.key]?.let { id -> m.chans.firstOrNull { it.first.id == id }?.let { return it.first } }
        return m.chans.map { it.first }.sortedWith(compareBy({ if (cfg.country.isNotEmpty() && countryOf(it.cat, cfg) == cfg.country) 0 else 1 }, { qRank(it) })).firstOrNull()
    }
    // Déjà à l'antenne avant le coup d'envoi (heure du guide, pas celle du match) : la chaîne à ouvrir, sinon null.
    fun airing(p: Prog) = p.start <= clock && clock < p.stop
    fun onAirCh(m: Match): Channel? {
        if (m.fx.kick <= clock || isLive(m.fx, clock)) return null
        val l = m.chans.filter { airing(it.second) }.map { it.first }
        SportsMem.pref[m.key]?.let { id -> l.firstOrNull { it.id == id }?.let { return it } }
        return l.sortedWith(compareBy({ if (cfg.country.isNotEmpty() && countryOf(it.cat, cfg) == cfg.country) 0 else 1 }, { qRank(it) })).firstOrNull()
    }
    // Rediffusion à l'antenne : la chaîne que OK ouvre (votre pays, puis la qualité) et son programme.
    fun reNow(m: Match): Pair<Channel, Prog>? = m.chans.filter { airing(it.second) }
        .sortedWith(compareBy({ if (cfg.country.isNotEmpty() && countryOf(it.first.cat, cfg) == cfg.country) 0 else 1 }, { qRank(it.first) })).firstOrNull()
    var focusedKey by remember { mutableStateOf("") }
    var focusedRow by remember { mutableStateOf("") }
    // Ligne d'info du match choisi : mise à jour quand on s'arrête 0,3 s sur une carte (comme l'accueil). Avant, tout l'écran était
    // recalculé à chaque carte : des images sautaient quand on maintenait Gauche / Droite.
    val focJob = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    val focused: Match? = if (focusedRow.startsWith("re_")) reair.firstOrNull { it.key == focusedKey } else allM.firstOrNull { it.key == focusedKey }
    var watchOn by remember { mutableStateOf(false) }   // vrai : la boîte du match sert à choisir la chaîne (appui long)
    // Mini téléviseur : la carte en direct sur laquelle on s'arrête (1 s) passe à l'écran ;
    // au moins 2 s entre deux changements, l'ancien flux s'arrête avant le nouveau (un seul lecteur).
    LaunchedEffect(focused?.key) {
        val m = focused ?: return@LaunchedEffect
        val ch = (if (isLive(m.fx, System.currentTimeMillis())) chosen(m) else onAirCh(m)) ?: return@LaunchedEffect
        delay(1000)
        if (playing?.id == ch.id) return@LaunchedEffect
        val since = System.currentTimeMillis() - SportsMem.lastTune
        if (since < 2000) delay(2000 - since)
        SportsMem.lastTune = System.currentTimeMillis()
        onPreview(ch)
    }
    val recIds = remember(recs) { recs.filter { it.kind == "rec" && (it.state == "scheduled" || it.state == "recording") }.associate { it.id to it.state } }
    fun hasRec(m: Match) = m.chans.any { (c, p) -> "${c.id}_${p.start}_rec" in recIds }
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
    val shownKeys = sections.flatMap { s2 -> s2.second.map { s2.first + it.key } }
    keysRef[0] = shownKeys
    fun focusLast(): Boolean = try { val r = reqs[last[0]]; if (r != null && last[0] in keysRef[0]) { r.requestFocus(); true } else false } catch (e: Exception) { false }
    fun focusFirst(): Boolean = try { val k = keysRef[0].firstOrNull(); val r = k?.let { reqs[it] }; if (r != null) { r.requestFocus(); true } else false } catch (e: Exception) { false }
    DisposableEffect(Unit) {
        val f = { focusLast() || try { pillReq(filter).requestFocus(); true } catch (e: Exception) { false } }
        RailNav.returnFocus = f
        onDispose { if (RailNav.returnFocus === f) RailNav.returnFocus = null }
    }
    val lc = rememberLazyListState()
    val rowStates = remember { HashMap<String, androidx.compose.foundation.lazy.LazyListState>() }
    val navScope = rememberCoroutineScope()
    var onPill by remember { mutableStateOf(false) }
    var gearF by remember { mutableStateOf(false) }     // bouton des réglages Football, à droite des pilules
    // Grand match (en haut) : sélectionnable, OK = plein écran de ce qui passe dans le mini téléviseur.
    val heroReq = remember { FocusRequester() }
    var heroF by remember { mutableStateOf(false) }
    // Bas depuis les pilules : la carte quittée (ou la première). Sa rangée a pu sortir de l'écran (autre filtre, défilement) :
    // on la ramène d'abord, puis on pose la sélection (avant, la sélection restait bloquée sur la pilule).
    fun goCard(want: String?): Boolean {
        val secs = sections
        if (secs.isEmpty()) return false
        var si = -1; var ix = 0
        if (want != null) for ((i, s2) in secs.withIndex()) {
            val j = s2.second.indexOfFirst { s2.first + it.key == want }
            if (j >= 0) { si = i; ix = j; break }
        }
        if (si < 0) { si = 0; ix = 0 }
        val rk = secs[si].first
        val ck = rk + secs[si].second[ix].key
        navScope.launch {
            try {
                lc.scrollToItem(si * 2)
                val rs = rowStates[rk]
                if (rs != null) rs.scrollToItem(ix) else rowStates[rk] = androidx.compose.foundation.lazy.LazyListState(ix)
            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
            repeat(15) {
                delay(40)
                val ok = try { reqs[ck]?.let { it.requestFocus(); true } ?: false } catch (e: Exception) { false }
                if (ok) return@launch
            }
        }
        return true
    }
    // Matches <-> Re-airing : on garde la compétition si elle existe de l'autre côté (sinon « All »), et chaque côté garde sa carte.
    val lastOther = remember { arrayOf("") }
    fun flipMode() {
        val to = !reMode
        if (filter.isNotEmpty() && (if (to) reairAll else all).none { it.fx.comp == filter }) filter = ""
        val l0 = last[0]; last[0] = lastOther[0]; lastOther[0] = l0
        focJob[0]?.cancel(); focusedKey = ""; focusedRow = ""
        userMode = to
        navScope.launch { try { lc.scrollToItem(0) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } }
    }
    // Passage automatique sur Re-airing (aucun match) : gardé ensuite ; si la carte sélectionnée a disparu, la sélection va sur la pilule.
    LaunchedEffect(autoRe) {
        if (!autoRe) return@LaunchedEffect
        userMode = true
        navScope.launch {
            delay(200)
            if (!RailNav.over.value && !RailNav.hasFocus && !heroF && !onPill && !gearF && cust.isEmpty() && pick == null) try { pillReq(filter).requestFocus() } catch (e: Exception) { }
        }
    }
    // La compétition choisie n'a plus rien (dernière rediffusion terminée…) : sa pastille disparaît, on revient sur « All ».
    LaunchedEffect(comps) {
        if (filter.isEmpty() || filter in comps || matches == null) return@LaunchedEffect
        filter = ""
        delay(80)
        if (!RailNav.over.value && !RailNav.hasFocus && !heroF && !gearF && cust.isEmpty() && pick == null) try { pillReq("").requestFocus() } catch (e: Exception) { }
    }
    LaunchedEffect(matches != null) {
        if (matches == null) return@LaunchedEffect
        // Réglages ouverts par-dessus pendant le chargement : la sélection reste dans les Réglages.
        if (RailNav.over.value) return@LaunchedEffect
        // Retour du lecteur d'un match : la sélection revient sur la carte de ce match (rangée d'origine si elle y est encore).
        val w = SportsMem.backTo
        // Plein écran ouvert depuis le grand match : on y revient.
        if (w.isNotEmpty() && SportsMem.backRow == "hero") {
            SportsMem.backTo = ""; SportsMem.backRow = ""
            try { lc.scrollToItem(0) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
            repeat(20) {
                delay(50)
                val ok = try { heroReq.requestFocus(); true } catch (e: Exception) { false }
                if (ok) return@LaunchedEffect
            }
        }
        if (w.isNotEmpty()) {
            SportsMem.backTo = ""
            val secs = sections
            var si = secs.indexOfFirst { it.first == SportsMem.backRow && it.second.any { x -> x.key == w } }
            if (si < 0) si = secs.indexOfFirst { s2 -> s2.second.any { it.key == w } }
            if (si >= 0) {
                val rk = secs[si].first
                val ix = secs[si].second.indexOfFirst { it.key == w }
                val ck = rk + w
                last[0] = ck; rowLast[rk] = ck
                try {
                    lc.scrollToItem(si * 2)
                    val rs = rowStates[rk]
                    if (rs != null) rs.scrollToItem(ix) else rowStates[rk] = androidx.compose.foundation.lazy.LazyListState(ix)
                } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                repeat(20) {
                    delay(50)
                    val ok = try { reqs[ck]?.let { it.requestFocus(); true } ?: false } catch (e: Exception) { false }
                    if (ok) return@LaunchedEffect
                }
            }
        }
        delay(150); if (RailNav.over.value) return@LaunchedEffect; if (!focusLast()) try { pillReq(filter).requestFocus() } catch (e: Exception) { }
    }
    var custRet by remember { mutableStateOf("") }
    var league by remember { mutableStateOf("") }
    // Clubs de la compétition choisie dans « Add a club ».
    var teamsL by remember { mutableStateOf<List<FootPrefs.Club>?>(null) }
    LaunchedEffect(league) { teamsL = null; if (league.isNotEmpty()) teamsL = withContext(Dispatchers.IO) { Espn.teams(league) } }
    // Pages « Competitions » : pays ouvert, texte cherché, lignes où revenir.
    var cplace by remember { mutableStateOf("") }
    var cq by remember { mutableStateOf("") }
    var compRet by remember { mutableStateOf("") }
    var callRet by remember { mutableStateOf("") }
    // Le répertoire d'ESPN et les compétitions du jour se chargent à l'ouverture de la page (et continuent si on la quitte).
    LaunchedEffect(cust == "comps") { if (cust == "comps") navScope.launch { Comps.loadDir(ctx); Comps.loadToday() } }
    // Listes figées pendant qu'on est sur la page : une compétition éteinte reste à sa place (la sélection ne saute pas).
    val compMine = remember(cust == "comps") { Comps.sorted(FootPrefs.comps) }
    val compToday = remember(cust == "ctoday", Comps.today) {
        val l = Comps.today.orEmpty().associateBy { it.slug }
        val (on, off) = Comps.sorted(l.keys).partition { it in FootPrefs.comps }
        (off + on).mapNotNull { l[it] }
    }
    fun custBack() {
        cust = when (cust) {
            "comps", "clubs", "fcats", "lcats" -> { custRet = cust; "main" }
            // Competitions : au retour, la sélection revient sur la ligne quittée.
            "ctoday", "call" -> { compRet = cust; "comps" }
            "csearch" -> { callRet = "csearch"; "call" }
            "cplace" -> { callRet = cplace; "call" }
            "league" -> "clubs"
            "teams" -> "league"
            else -> ""
        }
        if (cust.isEmpty()) try { pillReq("#custom").requestFocus() } catch (e: Exception) { }
    }
    BackHandler {
        if (pick != null) { pick = null; watchOn = false }
        else if (cust.isNotEmpty()) custBack()
        // Sur une carte : retour à la pilule de la compétition (liste remise en haut), comme Films / Séries.
        else if (!onPill && !gearF && keysRef[0].isNotEmpty()) {
            navScope.launch { try { lc.scrollToItem(0) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } }
            try { pillReq(filter).requestFocus() } catch (e: Exception) { RailNav.focusMenu?.invoke() ?: onBack() }
        }
        // Sur les pilules : le menu.
        else RailNav.focusMenu?.invoke() ?: onBack()
    }

    val msgNow = when {
        matches == null && err.isEmpty() -> tr("Loading matches\u2026")
        err.isNotEmpty() && allM.isEmpty() -> tr("Can't load matches right now. Try again in a moment.")
        sections.isEmpty() && reMode -> tr("No re-airing in your guide for now.")
        sections.isEmpty() -> tr("No match today or tomorrow in your competitions.") + " " + tr(if (reAny) "Press OK on Matches to see the re-airings." else "Use the settings button, top right, to choose them.")
        else -> ""
    }
    val bgTop = Th.header; val bgMid = Th.bgMid; val gold = Th.bar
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
            // Halo doux autour du mini téléviseur : il se détache du fond noir.
            for (k in 1..3) {
                val g = (5 - k).dp.toPx() * 1.6f
                drawRoundRect(gold.copy(alpha = 0.05f * k), androidx.compose.ui.geometry.Offset(size.width - SPORT_END.toPx() - mw - g, SPORT_TOP.toPx() - g),
                    androidx.compose.ui.geometry.Size(mw + 2 * g, mw * 9f / 16f + 2 * g), cornerR(10.dp.toPx() + g))
            }
            drawRoundRect(Color.Transparent, androidx.compose.ui.geometry.Offset(size.width - SPORT_END.toPx() - mw, SPORT_TOP.toPx()),
                androidx.compose.ui.geometry.Size(mw, mw * 9f / 16f), cornerR(10.dp.toPx()),
                blendMode = androidx.compose.ui.graphics.BlendMode.Clear)
            drawContent()
        }) {
        val miniW = maxWidth * SPORT_W
        val miniH = miniW * 9f / 16f
        // Cadre et nom de la chaîne sur le mini téléviseur.
        Box(Modifier.align(Alignment.TopEnd).padding(top = SPORT_TOP, end = SPORT_END).size(miniW, miniH)
            .softEdge(RoundedCornerShape(10.dp), Color.White.copy(alpha = 0.25f))) {
            if (playing == null) Text(tr(if (reMode) "Select a re-airing" else "Select a live match"), color = Th.sub, fontSize = 14.sp, modifier = Modifier.align(Alignment.Center))
            else Text(niceName(playing.name), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp).clip(RoundedCornerShape(5.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 6.dp, vertical = 2.dp))
        }
        // À gauche du mini téléviseur : le match sélectionné en grand.
        // Grand match : celui qui passe dans le mini téléviseur (comme YouTube TV / Apple TV), pas la carte sélectionnée.
        val fm0 = playing?.let { p -> allM.firstOrNull { m -> isLive(m.fx, clock) && m.chans.any { it.first.id == p.id } }
            ?: allM.firstOrNull { m -> preAir(m) && m.chans.any { it.first.id == p.id && airing(it.second) } } }
        // Sinon : une rediffusion à l'antenne maintenant sur la chaîne du mini téléviseur.
        // (quelle que soit la compétition choisie : le grand match ne disparaît pas tant que sa chaîne joue).
        val fmRe = if (fm0 != null) null else playing?.let { p -> reairOn.firstOrNull { m -> m.chans.any { it.first.id == p.id && it.second.start <= clock && clock < it.second.stop } } }
        val fm = fm0 ?: fmRe
        // Buteurs absents du tableau des scores : fiche du match (seulement le match du haut, en direct, s'il y a des buts).
        var extraGoals by remember { mutableStateOf<Pair<Long, List<Goal>>?>(null) }
        val needGoals = fm != null && (isLive(fm.fx, clock) || fmRe != null) && fm.fx.goals.isEmpty() && ((fm.fx.sh ?: 0) + (fm.fx.sa ?: 0)) > 0
        LaunchedEffect(fm?.fx?.id, needGoals, (fm?.fx?.sh ?: 0) + (fm?.fx?.sa ?: 0)) {
            val f = fm?.fx ?: return@LaunchedEffect
            if (!needGoals || f.slug.isEmpty()) return@LaunchedEffect
            val g = withContext(Dispatchers.IO) { Espn.scorers(f.slug, f.id) }
            if (g != null) extraGoals = f.id to g
        }
        // Grand match sélectionnable (comme Netflix / Apple TV) : Haut depuis les cartes ; OK = plein écran ; Bas = la carte quittée.
        val heroOn = fm != null && playing != null
        Box(Modifier.padding(start = RAIL_W + 28.dp, top = SPORT_TOP, end = miniW + SPORT_END + 24.dp).height(miniH).fillMaxWidth()
            .then(if (heroOn) Modifier.focusRequester(heroReq)
                .onFocusChanged { heroF = it.isFocused }
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) false
                    else when (ev.key) {
                        Key.DirectionDown -> goCard(last[0].takeIf { it in keysRef[0] })
                        Key.DirectionUp -> try { pillReq(filter).requestFocus(); true } catch (e: Exception) { false }
                        else -> false
                    }
                }
                .clickable(remember { MutableInteractionSource() }, null) {
                    val p = playing; val mm = fm
                    if (p != null && mm != null) { SportsMem.watching = mm.key; SportsMem.backRow = "hero"; onPlay(p) }
                }
                .then(if (heroF) Modifier.glassFrame(RoundedCornerShape(14.dp), width = 2.dp) else Modifier)
            else Modifier)) {
            if (fm != null) {
                val eg = extraGoals?.takeIf { it.first == fm.fx.id && fm.fx.goals.isEmpty() }?.second
                MatchInfo(fm, isLive(fm.fx, clock), clock, chosen(fm), cfg, eg, if (heroF) tr("OK full screen") else "", reair = fmRe != null)
            } else Column(Modifier.fillMaxSize().padding(top = 4.dp)) {
                // Rien ou une chaîne ordinaire dans le mini téléviseur.
                if (playing != null) Text(niceName(playing.name), color = Th.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Text(tr(if (reMode) "Select a re-airing on now to watch it here" else "Select a live match to watch it here"), color = Th.sub, fontSize = 15.sp)
            }
        }
        Column(Modifier.fillMaxSize().padding(start = RAIL_W)) {
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Football", color = Th.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                Spacer(Modifier.width(18.dp))
                // Filtres : Tout + les compétitions qui ont des matchs (le filtre s'applique en s'y posant, comme les onglets).
                // Tout à gauche : Matches / Re-airing (OK pour changer), s'il y a des rediffusions.
                val modeOn = reAny || reMode
                val pills = (if (modeOn) listOf("#mode") else emptyList()) + "" + comps
                val pillState = rememberLazyListState()
                val pillCo = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
                val pillJob = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
                val pillW = remember { HashMap<Any, Int>() }   // largeur de chaque pastille déjà vue
                // Barre des compétitions : un seul glissement régulier de 0,25 s (avant : un saut en 2 ou 3 images).
                fun pillGlide(t: Int) {
                    pillJob[0]?.cancel()
                    pillJob[0] = navScope.launch {
                        for (k in 0 until 4) {
                            var right = false
                            withFrameNanos { }
                            try {
                                val li = pillState.layoutInfo
                                for (v in li.visibleItemsInfo) pillW[v.key] = v.size
                                val seen = li.visibleItemsInfo.firstOrNull { it.index == t }
                                // Pastille visée cachée à gauche : distance d'après les largeurs connues (moyenne pour une jamais vue).
                                val d = if (seen != null) seen.offset - li.viewportStartOffset - li.beforeContentPadding
                                    else if (t < pillState.firstVisibleItemIndex) {
                                        val avg = if (pillW.isEmpty()) 0 else pillW.values.sum() / pillW.size
                                        -pillState.firstVisibleItemScrollOffset - (t until pillState.firstVisibleItemIndex).sumOf { i -> (pillW[pills.getOrNull(i) ?: ""] ?: avg) + li.mainAxisItemSpacing }
                                    } else null
                                right = d == null || d > 0
                                if (d == null) pillState.animateScrollToItem(t)
                                else if (d != 0) pillState.glideBy(d.toFloat(), 260f)
                            } catch (e: Exception) {
                                if (coroutineContext[kotlinx.coroutines.Job]?.isActive != true) throw e
                            }
                            // Arrivée, ou bout de la barre.
                            if ((pillState.firstVisibleItemIndex == t && pillState.firstVisibleItemScrollOffset == 0) || (right && !pillState.canScrollForward)) return@launch
                        }
                    }
                }
                LaunchedEffect(modeOn) { if (modeOn) try { pillState.scrollToItem(0) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } }
                // Ce qu'il y a en ce moment de l'autre côté.
                val reNowN = reairM.count { m -> (m.fx.slug in FootPrefs.comps || fav(m)) && m.chans.any { it.second.start <= clock && clock < it.second.stop } }
                val liveN = all.count { isLive(it.fx, clock) }
                val compLogo = remember(all, reairAll) { (reairAll + all).associate { it.fx.comp to it.fx.emblem } }
                // Bas depuis la barre : le grand match s'il est sélectionnable (comme Netflix), sinon la carte quittée.
                val goDown = { (heroOn && try { heroReq.requestFocus(); true } catch (e: Exception) { false }) || goCard(last[0].takeIf { it in keysRef[0] }) }
                // Fondu au bord quand il reste des compétitions à voir (plus de nom coupé net).
                PillBar(Modifier.weight(1f, fill = false), fadeStart = pillState.canScrollBackward, fadeEnd = pillState.canScrollForward) {
                    LazyRow(state = pillState, modifier = Modifier.onPlaced { pillCo[0] = it }.onFocusChanged { onPill = it.hasFocus }.focusProperties { enter = { if (pillState.layoutInfo.visibleItemsInfo.any { it.key == filter }) pillReq(filter) else FocusRequester.Default } }.focusGroup()
                        .onPreviewKeyEvent { ev ->
                            ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown && goDown()
                        }) {
                        items(pills, key = { it }) { k ->
                            var pf by remember { mutableStateOf(false) }
                            if (k == "#mode") Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.focusRequester(pillReq(k)).onFocusChanged { pf = it.isFocused }
                                    .clickable(remember { MutableInteractionSource() }, null) { flipMode() }) {
                                    PillTab(tr(if (reMode) "Re-airing" else "Matches"), false, pf, hPad = 12.dp, follows = false,
                                        suffix = if (reMode) (if (liveN > 0) "\u00b7 " + tr("$liveN live") else "") else (if (reNowN > 0) "\u00b7 " + tr("$reNowN re-airing") else ""),
                                        leading = { SwapIcon(if (pf) pillInk() else Th.text.copy(alpha = 0.72f), Modifier.size(15.dp)) })
                                }
                                PillDivider()
                            } else
                            Box(
                                Modifier.ownScroll(pillCo).focusRequester(pillReq(k))
                                    .onFocusChanged {
                                        pf = it.isFocused
                                        if (it.isFocused) {
                                            if (filter != k) filter = k
                                            // La pilule choisie reste loin du bord (jamais dans le fondu), comme dans le guide.
                                            val at = pills.indexOf(k)
                                            pillGlide((at - 2).coerceAtLeast(0))
                                        }
                                    }
                                    .clickable(remember { MutableInteractionSource() }, null) { filter = k }
                            ) {
                                val lg = compLogo[k].orEmpty()
                                PillTab(if (k.isEmpty()) tr("All") else tr(k), filter == k, pf, hPad = 12.dp,
                                    leading = if (lg.isBlank()) null else ({ LeagueLogo(lg, 16.dp, dark = pf && Th.paleFocus, lit = pf) }))
                            }
                        }
                    }
                }
                // Réglages Football : hors des pilules, toujours visible ; même roue que « Settings » dans le menu de gauche.
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier.focusRequester(pillReq("#custom")).onFocusChanged { gearF = it.isFocused }
                        .onPreviewKeyEvent { ev ->
                            if (ev.type != KeyEventType.KeyDown) false
                            else when (ev.key) {
                                Key.DirectionDown -> goDown()
                                Key.DirectionLeft -> try { pillReq(filter).requestFocus(); true } catch (e: Exception) { false }
                                else -> false
                            }
                        }
                        .clickable(remember { MutableInteractionSource() }, null) { custRet = ""; cust = "main" }
                        .size(44.dp, 34.dp).clip(RoundedCornerShape(13.dp))
                        .background(if (gearF) pillFill() else Th.text.copy(alpha = 0.07f)).cloth(gearF)
                        .then(if (gearF) Modifier.glassFrame(RoundedCornerShape(13.dp), width = 2.dp) else Modifier.softEdge(RoundedCornerShape(13.dp), Th.text.copy(alpha = 0.10f))),
                    contentAlignment = Alignment.Center
                ) { GearIcon(if (gearF) pillInk() else Th.text.copy(alpha = 0.72f), Modifier.size(18.dp)) }
            }
            if (msgNow.isNotEmpty()) {
                Text(msgNow, color = Th.sub, fontSize = 15.sp, modifier = Modifier.padding(start = 28.dp, top = SPORT_TOP + miniH - 40.dp, end = 40.dp))
            }
        }
        // Les rangées commencent sous le mini téléviseur et défilent dans leur zone (jamais dessous).
        if (msgNow.isEmpty()) {
            val titleIdx = remember { HashMap<String, Int>() }
            val scope = rememberCoroutineScope()
            val rowJob = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
            val rowSizes = remember { IntArray(2) }   // hauteur d'un titre, d'une rangée
            val goesDown = remember { BooleanArray(1) }   // sens du dernier déplacement entre rangées
            val rowBars = remember { HashMap<String, BarGlide>() }   // glissement gauche / droite de chaque rangée
            val lastT = remember { intArrayOf(-1) }
            val colBar = remember { BarGlide(250f, pair = true) }   // Haut / Bas maintenus
            fun scrollTo(rk: String, ix: Int) {
                val t = titleIdx[rk] ?: return
                // D'un seul mouvement (le système ne déplace plus la liste de son côté : voir ownScroll).
                rowJob[0]?.cancel()
                // (une carte voisine de la même rangée ne change pas le sens)
                if (t != lc.firstVisibleItemIndex) goesDown[0] = t > lc.firstVisibleItemIndex
                else if (t != lastT[0]) goesDown[0] = t > lastT[0]      // demi-tour pendant le glissement
                lastT[0] = t
                if (!colBar.follow(scope, lc, t)) rowJob[0] = scope.launch {
                    // En montant, la rangée du dessus vient d'être créée hors de l'écran : le système tente quand même un déplacement,
                    // qui annulait le nôtre (la liste ne bougeait plus, sélection invisible). On passe après lui, et on recommence si besoin.
                    for (k in 0 until 6) {
                        withFrameNanos { }
                        try {
                            // Distance calculée à l'avance (tous les titres ont la même hauteur, toutes les rangées aussi) : un seul
                            // glissement de 0,28 s, identique en montant et en descendant. animateScrollToItem avance par étapes
                            // vers une rangée pas encore affichée (celle du dessus) : mouvement irrégulier.
                            for (v in lc.layoutInfo.visibleItemsInfo) rowSizes[v.index % 2] = v.size
                            val th = rowSizes[0]; val rh = rowSizes[1]
                            if (th > 0 && rh > 0) {
                                fun pos(i: Int) = ((i + 1) / 2) * th + (i / 2) * rh
                                val d = pos(t) - pos(lc.firstVisibleItemIndex) - lc.firstVisibleItemScrollOffset
                                if (d != 0) lc.glideBy(d.toFloat(), 300f)
                            } else lc.animateScrollToItem(t)
                        } catch (e: Exception) {
                            // Une autre rangée a été choisie entre-temps : c'est elle qui défile.
                            if (coroutineContext[kotlinx.coroutines.Job]?.isActive != true) throw e
                        }
                        if (lc.firstVisibleItemIndex == t && lc.firstVisibleItemScrollOffset == 0) return@launch
                    }
                    // Dernier recours : la rangée choisie est toujours à l'écran.
                    lc.scrollToItem(t)
                }
                // Gauche / Droite : le même glissement que la barre des compétitions, sans attente.
                rowStates[rk]?.let { st -> rowBars.getOrPut(rk) { BarGlide(200f, tapMs = 360f) }.go(scope, st, ix, cards = true) }
            }
            // Marge du bas : même la dernière rangée peut remonter tout en haut (sinon la liste s'arrête avant).
            val listH = maxHeight - SPORT_TOP - miniH - 4.dp
            val colCo = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
            LazyColumn(state = lc, modifier = Modifier.fillMaxSize().padding(start = RAIL_W, top = SPORT_TOP + miniH + 4.dp).clipToBounds().onGloballyPositioned { colCo[0] = it },
                contentPadding = PaddingValues(bottom = listH.coerceAtLeast(40.dp))) {
                    var n = 0
                    fun section(rk: String, title: String, l: List<Match>, liveRow: Boolean, mixed: Boolean = false) {
                        if (l.isEmpty()) return
                        titleIdx[rk] = n; n += 2
                        item(key = "t$rk") {
                            Row(Modifier.topFade(lc, "t$rk", goesDown, null, colBar).padding(start = 28.dp, top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (liveRow) { LiveDot(9.dp); Spacer(Modifier.width(8.dp)) }
                                Text(tr(title), color = Th.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                Text("  \u00b7  ${l.size}", color = Th.sub, fontSize = 14.sp)
                                Spacer(Modifier.width(12.dp))
                                Box(Modifier.width(220.dp).height(1.dp).background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Th.text.copy(alpha = 0.28f), Color.Transparent))))
                            }
                        }
                        item(key = "r$rk") {
                            val rowSt = rowStates.getOrPut(rk) { androidx.compose.foundation.lazy.LazyListState() }
                            val rowBar = rowBars.getOrPut(rk) { BarGlide(200f, tapMs = 360f) }
                            val rowBmp = remember { EdgeBump() }
                            val bmpPx = with(androidx.compose.ui.platform.LocalDensity.current) { 14.dp.toPx() }
                            LazyRow(
                                state = rowSt,
                                // En entrant dans la rangée : la carte quittée. Si elle n'est plus à l'écran (la rangée a changé ou défilé),
                                // on la ramène d'abord, puis on pose la sélection (avant : la touche ne faisait rien).
                                modifier = Modifier.topFade(lc, "r$rk", goesDown, rowSizes, colBar).ownScroll(colCo).onPlaced { rowBar.co[0] = it }.bump(rowBmp)
                                    // Bout de la rangée : petit rebond (avant : la sélection montait sur les réglages Football).
                                    .onPreviewKeyEvent { ev -> colBar.keyV(ev) || rowBar.key(ev, l.indexOfFirst { rk + it.key == rowLast[rk] }, l.lastIndex) { rowBmp.hit(scope, bmpPx) } }
                                    .focusProperties { enter = {
                                    val want = rowLast[rk]
                                    val at = if (want == null) -1 else l.indexOfFirst { rk + it.key == want }
                                    val rq = if (at >= 0) reqs[want!!] else null
                                    when {
                                        rq == null && at < 0 -> FocusRequester.Default
                                        rq != null && rowSt.layoutInfo.visibleItemsInfo.any { it.index == at && it.key == l[at].key } -> rq
                                        else -> {
                                            navScope.launch {
                                                try { rowSt.scrollToItem(at) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                                                repeat(10) {
                                                    delay(30)
                                                    val ok = try { reqs[want!!]?.let { it.requestFocus(); true } ?: false } catch (e: Exception) { false }
                                                    if (ok) return@launch
                                                }
                                            }
                                            FocusRequester.Cancel
                                        }
                                    }
                                } }.focusGroup(),
                                contentPadding = PaddingValues(start = 24.dp, end = 60.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                itemsIndexed(l, key = { _, it -> it.key }) { ix, m ->
                                    val ck = rk + m.key
                                    val lv = if (mixed) isLive(m.fx, clock) else liveRow
                                    val re = rk.startsWith("re_")
                                    MatchCard(m, lv, clock, hasRem(m), hasRec(m), !re && preAir(m), fav(m), req(ck), { rowLast[rk] = ck; last[0] = ck; focJob[0]?.cancel(); focJob[0] = navScope.launch { delay(300); focusedKey = m.key; focusedRow = rk }; scrollTo(rk, ix) },
                                        // Appui long : choisir la chaîne (« Watch on »), les rappels, ou toutes les rediffusions.
                                        onLong = { watchOn = lv; pick = m }, reair = re, reNow = if (re) reNow(m) else null,
                                        own = ownBarScroll(rowBar)) {
                                        // OK : en direct = plein écran sur la chaîne choisie ; à venir = rappels.
                                        // Rediffusion : à l'antenne = plein écran ; plus tard = rappels.
                                        val ch = if (re) reNow(m)?.first
                                            else if (lv) chosen(m) else onAirCh(m)
                                        if (ch != null) { SportsMem.watching = m.key; SportsMem.backRow = rk; onPlay(ch) } else { watchOn = false; pick = m }
                                    }
                                }
                            }
                        }
                    }
                    for ((rk, l) in sections) when (rk) {
                        "mine" -> section(rk, "My clubs", l, false, mixed = true)
                        "live" -> section(rk, "Live now", l, true)
                        "today" -> section(rk, "Coming up today", l, false)
                        "tomorrow" -> section(rk, "Tomorrow", l, false)
                        "re_now" -> section(rk, "On now", l, false)
                        "re_today" -> section(rk, "Later today", l, false)
                        "re_tom" -> section(rk, "Tomorrow", l, false)
                        else -> section(rk, "Next days", l, false)
                    }
            }
        }
        SideRail("sports")

        // Réglages Football : compétitions affichées et clubs suivis.
        if (cust.isNotEmpty()) {
            val title = when (cust) { "comps" -> "Competitions"; "ctoday" -> "Playing today"; "call" -> "All competitions"; "csearch" -> "Search competitions"; "cplace" -> cplace; "clubs" -> "My clubs"; "league" -> "Add a club"; "teams" -> Comps.name(league); "fcats" -> "Football-only categories"; "lcats" -> "Live matches only"; else -> "Football settings" }
            // Toute la liste glisse (tuiles et noms ensemble) : plus de noms qui clignotent d'une tuile à l'autre en défilant.
            val places = if (cust == "call") Comps.places() else emptyList()
            val found = if (cust == "csearch") Comps.search(cq) else emptyList()
            val inPlace = if (cust == "cplace") Comps.places().firstOrNull { it.first == cplace }?.second.orEmpty() else emptyList()
            // Retour dans la longue liste des pays : elle s'ouvre directement sur le pays quitté.
            val leagueL = if (cust == "league") Comps.sorted((FootPrefs.ALL.map { it.first } + FootPrefs.comps).distinct()) else emptyList()
            val openAt = if (cust == "call") (1 + places.indexOfFirst { it.first == callRet }).coerceAtLeast(0) else if (cust == "league") leagueL.indexOf(league).coerceAtLeast(0) else 0
            DarkZone()
            CompositionLocalProvider(LocalGlide provides true) { PanelDialogHost({ custBack() }) { androidx.compose.runtime.key(cust) { PanelShell(title, { custBack() }, false, scrollTo = openAt) {
                when (cust) {
                    "main" -> {
                        item { PItem("Competitions", "${FootPrefs.comps.size} shown \u00b7 choose which ones appear", { compRet = ""; cust = "comps" }, autoFocus = custRet !in setOf("clubs", "fcats", "lcats")) }
                        item { PItem("My clubs", FootPrefs.clubs.joinToString(", ") { it.name }.ifBlank { "None yet \u00b7 follow your clubs" }, { cust = "clubs" }, autoFocus = custRet == "clubs") }
                        item { PSwitch("Hide scores of re-airings", "No spoilers: re-airing cards show FT without the score", FootPrefs.hideRe, { FootPrefs.toggleHideRe(ctx) }) }
                        // Catégories vues seulement ici (cachées de l'accueil, du guide, des listes) : on les gère depuis Football.
                        item { PItem("Football-only categories", cfg.footOnly.joinToString(", ").ifBlank { "None \u00b7 keep channels only for Football" }, { cust = "fcats" }, autoFocus = custRet == "fcats") }
                        // Catégories dont le guide n'est fiable qu'en direct : pas de rediffusions trouvées sur leurs chaînes.
                        item { PItem("Live matches only", cfg.liveOnly.joinToString(", ").ifBlank { "None \u00b7 categories never used for re-airings" }, { cust = "lcats" }, autoFocus = custRet == "lcats") }
                        // D'où viennent les matchs (pour vérifier que les scores sont en direct).
                        // Les deux sources l'une sous l'autre, dans le même texte (sans l'espace entre deux lignes de la liste).
                        item { PInfo((if (FootballSrc.source.isNotEmpty()) tr("Scores from " + own(FootballSrc.source)) + (if (FootballSrc.ts > 0) " \u00b7 " + tr("updated " + hm(FootballSrc.ts)) else "") + "\n" else "") +
                            tr("Stadium photos: Wikipedia (Wikimedia Commons)") +
                            (if (Stadium.missing.isNotEmpty()) "\n" + tr("No photo found") + " \u00b7 " + Stadium.missing else "")) }
                    }
                    "fcats" -> {
                        // Toutes vos catégories ; activées = leurs chaînes ne servent qu'ici.
                        val cats = chans.map { it.cat }.distinct().sortedWith(compareBy({ if (it in cfg.footOnly) 0 else 1 }, { it.lowercase() }))
                        item { PInfo("On: the category's channels are used only in Football (matches, Watch on), and hidden from Home, Guide, lists and search.") }
                        items(cats.size) { i ->
                            val c = cats[i]
                            PSwitch(own(c), countryLabel(countryOf(c, cfg)), c in cfg.footOnly,
                                { onCfg(cfg.copy(footOnly = if (c in cfg.footOnly) cfg.footOnly - c else cfg.footOnly + c)) }, autoFocus = i == 0)
                        }
                    }
                    "lcats" -> {
                        val cats = chans.map { it.cat }.distinct().sortedWith(compareBy({ if (it in cfg.liveOnly) 0 else 1 }, { it.lowercase() }))
                        item { PInfo("On: the category's channels are used for live matches only, never for re-airings (their guide is wrong outside live matches).") }
                        items(cats.size) { i ->
                            val c = cats[i]
                            PSwitch(own(c), countryLabel(countryOf(c, cfg)), c in cfg.liveOnly,
                                { onCfg(cfg.copy(liveOnly = if (c in cfg.liveOnly) cfg.liveOnly - c else cfg.liveOnly + c)) }, autoFocus = i == 0)
                        }
                    }
                    "comps" -> {
                        val t = Comps.today
                        item { PItem("Playing today", if (t == null) "Competitions with a match today" else if (t.isEmpty()) "No match today" else "${t.size} competitions with a match today", { cust = "ctoday" }, autoFocus = compRet != "call") }
                        item { PItem("All competitions", "By country, with search", { callRet = ""; cust = "call" }, autoFocus = compRet == "call") }
                        item { PHeader("Your competitions") }
                        items(compMine.size) { i ->
                            val slug = compMine[i]
                            PSwitch(Comps.name(slug), Comps.place(slug), slug in FootPrefs.comps, { FootPrefs.toggleComp(ctx, slug) })
                        }
                    }
                    "ctoday" -> {
                        if (Comps.today == null) item { PInfo(Comps.progress.ifBlank { if (Comps.todayLoading()) "Looking for today's matches\u2026" else "ESPN didn't answer. Go back and try again in a moment." }) }
                        else if (compToday.isEmpty()) item { PInfo("No match today.") }
                        items(compToday.size) { i ->
                            val c = compToday[i]
                            PSwitch(Comps.name(c.slug), if (c.matches.size <= 2) c.matches.joinToString(" \u00b7 ") else "${c.matches.size} matches \u00b7 ${Comps.place(c.slug)}",
                                c.slug in FootPrefs.comps, { FootPrefs.toggleComp(ctx, c.slug) }, autoFocus = i == 0)
                        }
                    }
                    "call" -> {
                        item { PItem("Search", "Name or country", { cq = ""; cust = "csearch" }, autoFocus = places.none { it.first == callRet }) }
                        // Premier chargement : la liste complète remplace celle de l'app quand elle est prête.
                        if (Comps.progress.isNotBlank()) item { PInfo(Comps.progress) }
                        else {
                            items(places.size) { i ->
                                val (p, l) = places[i]
                                val on = l.count { it in FootPrefs.comps }
                                PItem(p, "${l.size} " + (if (l.size == 1) "competition" else "competitions") + (if (on > 0) " \u00b7 $on shown" else ""), { cplace = p; cust = "cplace" }, autoFocus = p == callRet)
                            }
                            if (Comps.failed) item { PInfo("ESPN didn't give its full list: only the app's own list is shown.") }
                        }
                    }
                    "cplace" -> items(inPlace.size) { i ->
                        val slug = inPlace[i]
                        PSwitch(Comps.name(slug), "", slug in FootPrefs.comps, { FootPrefs.toggleComp(ctx, slug) }, autoFocus = i == 0)
                    }
                    "csearch" -> {
                        item { PInput("Name or country", cq, { cq = it }, autoFocus = true) }
                        if (Comps.progress.isNotBlank()) item { PInfo(Comps.progress) }
                        if (cq.isNotBlank() && found.isEmpty()) item { PInfo("Nothing found.") }
                        items(found.size) { i ->
                            val slug = found[i]
                            PSwitch(Comps.name(slug), Comps.place(slug), slug in FootPrefs.comps, { FootPrefs.toggleComp(ctx, slug) })
                        }
                    }
                    "clubs" -> {
                        item { PItem("Add a club", "Choose a competition, then your clubs", { cust = "league" }, autoFocus = true) }
                        items(FootPrefs.clubs.size) { i ->
                            val k = FootPrefs.clubs[i]
                            PItem(k.name, "OK to stop following", { FootPrefs.toggleClub(ctx, k) }, icon = k.crest)
                        }
                    }
                    // Celles de l'app, plus celles ajoutées dans Competitions.
                    "league" -> items(leagueL.size) { i ->
                        val slug = leagueL[i]
                        PItem(Comps.name(slug), "", { league = slug; cust = "teams" }, autoFocus = if (league.isEmpty()) i == 0 else slug == league)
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
            } } } }
        }

        // Choix de la chaîne (match en direct) ou rappel (match à venir).
        val pm = pick
        if (pm != null) {
            val started = isLive(pm.fx, clock)
            val isRe = pm.key in reairKeys && !started
            // Toute la liste glisse (tuiles et noms ensemble) : plus de noms qui clignotent d'une tuile à l'autre en défilant.
            CompositionLocalProvider(LocalGlide provides true) { PanelDialog(
                if (recFor != null) niceName(recFor!!.first.name) else if (isRe) "Re-airing \u00b7 " + pm.fx.home.short + " \u2013 " + pm.fx.away.short else if (started) "Watch on" else pm.fx.home.short + " \u2013 " + pm.fx.away.short, { if (recFor != null) recFor = null else { pick = null; watchOn = false } },
                side = PSide("Match") { _ ->
                    Column {
                        Text(tr(pm.fx.comp), color = Th.sub, fontSize = 14.sp)
                        Spacer(Modifier.height(8.dp))
                        TeamLine(pm.fx.home, Th.text, 22.sp, 34.dp)
                        Spacer(Modifier.height(4.dp))
                        TeamLine(pm.fx.away, Th.text, 22.sp, 34.dp)
                        Spacer(Modifier.height(8.dp))
                        Text(if (isRe) tr("Played") + " ${whenPlayed(pm.fx.kick, clock)}" + (if (FootPrefs.hideRe) "" else " \u00b7 " + tr("FT") + " ${pm.fx.sh ?: 0} \u2013 ${pm.fx.sa ?: 0}")
                            else if (started) tr("Started ${hm(pm.fx.kick)}") else whenLabel(pm.fx.kick, clock), color = Th.sub, fontSize = 14.sp)
                    }
                }
            ) {
                val rf = recFor
                if (rf != null) {
                    // Enregistrer ce match sur cette chaîne (horaires du guide), ou un rappel.
                    val (c, p) = rf
                    val st = recIds["${c.id}_${p.start}_rec"]
                    val rem = "${c.id}_${p.start}_rem" in remIds
                    val onNow = airing(p)
                    // Même ordre et mêmes icônes que le panneau du guide : le rappel d'abord.
                    if (!onNow) item { PItem(if (rem) "Remove reminder" else "Set reminder", if (rem) "" else "A notice appears just before it starts", { onDvr(c, p, if (rem) "unrem" else "rem"); recFor = null }, autoFocus = true, leading = { f -> VMenuIcon(if (rem) "unbell" else "bell", f) }) }
                    item {
                        PItem(if (st == "recording") "Stop recording" else if (st != null) "Cancel recording" else "Record",
                            if (st == "recording") "What is already recorded is kept" else if (onNow) "Starts now, until ${hm(p.stop)}" else "${whenLabel(p.start, clock)} \u2013 ${hm(p.stop)}", {
                                // Nommé d'après le match : facile à retrouver dans les enregistrements.
                                onDvr(c, p.copy(title = pm.fx.home.short + " \u2013 " + pm.fx.away.short), if (st == "recording") "stoprec" else if (st != null) "unrec" else "rec")
                                recFor = null
                            }, autoFocus = onNow, leading = { f -> VMenuIcon(if (st == "recording") "stop" else if (st != null) "unrec" else "rec", f) })
                    }
                } else {
                if (pm.chans.isEmpty()) item { PInfo("None of your channels shows this match in its guide.") }
                else if (isRe) item { PInfo("OK: watch if it's on now (hold OK to record), otherwise record or set a reminder.") }
                else if (!started) item { PInfo(if (preAir(pm)) "OK: watch a channel already on air (hold OK to record), otherwise record or set a reminder." else "OK on a channel to record or set a reminder.") }
                else item { PInfo("OK: watch. Hold OK: record.") }
                items(pm.chans.size) { i ->
                    val (c, p) = pm.chans[i]
                    val q = Versions.quality(c.name)
                    val rem = "${c.id}_${p.start}_rem" in remIds
                    val on = started && playing?.id == c.id
                    val airing = isRe && p.start <= clock && clock < p.stop
                    val pre = !isRe && !started && p.start <= clock && clock < p.stop   // à l'antenne avant le coup d'envoi
                    val rk = "${c.id}_${p.start}"
                    val recTxt = when (recIds[rk + "_rec"]) { "recording" -> "\u25CF Recording"; null -> null; else -> "\u25CF Will record" }
                    val sub = if (isRe) listOfNotNull(whenLabel(p.start, clock), countryLabel(countryOf(c.cat, cfg)), q.ifBlank { null },
                        recTxt, if (rem) "Reminder set" else null).joinToString(" \u00b7 ")
                        else listOfNotNull(if (pre) "On air now" else if (!started && p.start > clock) hm(p.start) else null, countryLabel(countryOf(c.cat, cfg)), q.ifBlank { null }, if (on) "Playing" else null,
                        recTxt, if (!started && rem) "Reminder set" else null).joinToString(" \u00b7 ")
                    PItem(own(niceName(c.name)), sub, {
                        if (isRe) { if (airing) { SportsMem.watching = pm.key; SportsMem.backRow = "reair"; pick = null; onPlay(c) } else { recRet = rk; recFor = c to p } }
                        // À l'antenne avant le coup d'envoi : plein écran.
                        else if (pre) { SportsMem.pref[pm.key] = c.id; SportsMem.watching = pm.key; SportsMem.backRow = "today"; pick = null; onPlay(c) }
                        // En direct : la chaîne passe au mini téléviseur et devient celle du match.
                        else if (started) { SportsMem.pref[pm.key] = c.id; SportsMem.lastTune = System.currentTimeMillis(); onPreview(c); pick = null; watchOn = false }
                        else { recRet = rk; recFor = c to p }
                    }, icon = c.icon, invert = c.invert, autoFocus = if (recRet.isNotEmpty()) recRet == rk else if (started) (chosen(pm)?.id == c.id) else i == 0,
                        // Appui long : enregistrer (utile quand OK lance la chaîne).
                        onLong = { recRet = rk; recFor = c to p },
                        // Rediffusion à l'antenne : « NOW » (couleur du thème), le temps restant en clair, et l'avancement du programme.
                        subView = if (!airing) null else ({ f ->
                            val solid = f && Th.solidFocus
                            val place = listOfNotNull(countryLabel(countryOf(c.cat, cfg)), q.ifBlank { null }).joinToString(" \u00b7 ")
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(tr("NOW"), color = if (solid) Th.focusText else Th.sel, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                                Text("  \u00b7  " + leftTxt(p.stop), color = if (solid) Th.focusText else Th.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                if (recTxt != null) Text("  \u00b7  " + tr(recTxt), color = if (solid) Th.focusText else Th.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                if (place.isNotBlank()) Text("  \u00b7  $place", color = if (solid) Th.focusSub else Th.sub, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            CompositionLocalProvider(LocalRowFocused provides solid) {
                                Bar(fracOf(p, clock), Modifier.padding(top = 5.dp).fillMaxWidth(), 3.dp)
                            }
                        }))
                }
                }
            } }
        }
    }
}

// Avancement d'un match en direct pour la barre : minute sur 90 (mi-temps à la moitié, temps additionnel = plein),
// sur 120 en prolongation.
private fun matchFrac(f: Fixture, now: Long): Float {
    val lab = minuteLabel(f, now)
    if (lab.startsWith("Half", true)) return 0.5f
    val n = Regex("\\d+").find(lab)?.value?.toIntOrNull() ?: return 0f
    val total = if (n > 90) 120f else 90f
    return (n / total).coerceIn(0f, 1f)
}

// Roue des réglages : le même dessin que « Settings » dans le menu de gauche.
@Composable
private fun GearIcon(col: Color, modifier: Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.width
        val c0 = androidx.compose.ui.geometry.Offset(w / 2f, w / 2f)
        drawCircle(col, w * 0.29f, c0, style = androidx.compose.ui.graphics.drawscope.Stroke(w * 0.17f))
        for (k in 0 until 8) {
            val a = Math.PI * k / 4.0
            val ca = Math.cos(a).toFloat(); val sa = Math.sin(a).toFloat()
            drawLine(col, androidx.compose.ui.geometry.Offset(c0.x + ca * w * 0.34f, c0.y + sa * w * 0.34f), androidx.compose.ui.geometry.Offset(c0.x + ca * w * 0.49f, c0.y + sa * w * 0.49f), w * 0.19f)
        }
    }
}

// Deux flèches opposées : bouton Matches / Re-airing.
@Composable
private fun SwapIcon(col: Color, modifier: Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.width; val h = size.height; val sw = w * 0.11f; val a = w * 0.22f
        fun ln(x0: Float, y0: Float, x1: Float, y1: Float) = drawLine(col, androidx.compose.ui.geometry.Offset(x0, y0), androidx.compose.ui.geometry.Offset(x1, y1), sw, androidx.compose.ui.graphics.StrokeCap.Round)
        val y1 = h * 0.32f; val y2 = h * 0.68f; val l = w * 0.08f; val r = w * 0.92f
        ln(l, y1, r, y1); ln(r - a, y1 - a, r, y1); ln(r - a, y1 + a, r, y1)
        ln(l, y2, r, y2); ln(l + a, y2 - a, l, y2); ln(l + a, y2 + a, l, y2)
    }
}

// Jour où un match a été joué : « today », « yesterday », sinon « Fri 19 ».
private fun whenPlayed(t: Long, now: Long): String {
    val c = Calendar.getInstance().apply { timeInMillis = now }
    val d = Calendar.getInstance().apply { timeInMillis = t }
    if (c.get(Calendar.YEAR) == d.get(Calendar.YEAR) && c.get(Calendar.DAY_OF_YEAR) == d.get(Calendar.DAY_OF_YEAR)) return tr("today")
    c.add(Calendar.DAY_OF_YEAR, -1)
    if (c.get(Calendar.YEAR) == d.get(Calendar.YEAR) && c.get(Calendar.DAY_OF_YEAR) == d.get(Calendar.DAY_OF_YEAR)) return tr("yesterday")
    return SimpleDateFormat(if (now - t < 7 * 86400000L) "EEE d" else "EEE d MMM", Lang.loc).format(java.util.Date(t))
}

private fun whenLabel(t: Long, now: Long): String {
    val c = Calendar.getInstance().apply { timeInMillis = now }
    val d = Calendar.getInstance().apply { timeInMillis = t }
    val same = c.get(Calendar.DAY_OF_YEAR) == d.get(Calendar.DAY_OF_YEAR) && c.get(Calendar.YEAR) == d.get(Calendar.YEAR)
    if (same) return tr("Today") + " " + hm(t)
    val n = Calendar.getInstance().apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, 1) }
    if (n.get(Calendar.DAY_OF_YEAR) == d.get(Calendar.DAY_OF_YEAR) && n.get(Calendar.YEAR) == d.get(Calendar.YEAR)) return tr("Tomorrow") + " " + hm(t)
    return SimpleDateFormat("EEE d", Lang.loc).format(java.util.Date(t)) + " \u00b7 " + hm(t)
}


@Composable
private fun TeamLine(t: Team, col: Color, size: androidx.compose.ui.unit.TextUnit, crest: androidx.compose.ui.unit.Dp, score: Int? = null, scoreCol: Color = col) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SmallCrest(t.crest, crest)
        Spacer(Modifier.width(10.dp))
        Text(t.short, color = col, fontSize = size, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (score != null) {
            Box(Modifier.width(30.dp), contentAlignment = Alignment.CenterEnd) {
                if (Th.atelier) ChalkNum(score.toString(), (size.value * 0.80f).dp, c = scoreCol)
                else TurnNum(score, t.id, scoreCol, size, if (scoreCol == col) FontWeight.ExtraBold else FontWeight.Bold)
            }
        }
    }
}

// Match sélectionné, en grand à gauche du mini téléviseur.
@Composable
private fun MatchInfo(m: Match, live: Boolean, now: Long, ch: Channel?, cfg: Cfg, extra: List<Goal>? = null, hint: String = "", reair: Boolean = false) {
    val fx = m.fx
    // Carte « verre » (comme les concepts DAZN / Apple TV) : pastille compétition + minute en haut,
    // un panneau de verre par équipe (écusson sur disque clair, nom, buteurs, score),
    // deux grands écussons en filigrane aux bords, en gris relevé : même un écusson noir se voit sur le fond sombre.
    val goals = extra ?: fx.goals
    fun scorers(t: Team): String = goals.filter { it.teamId == t.id && it.player.isNotBlank() }.groupBy { it.player }.entries
        .joinToString(" \u00b7 ") { (p, gs) -> p + " " + gs.joinToString(", ") { g -> g.minute + (if (g.pen) " (pen)" else "") + (if (g.og) " " + tr("(og)") else "") } }
    // Photo du stade (Wikipédia), retenue une fois trouvée.
    val ctx = LocalContext.current
    var venue by remember(fx.id) { mutableStateOf(fx.venue) }
    var pic by remember(fx.id, venue) { mutableStateOf(Stadium.cached(ctx, venue)) }
    var picOk by remember(fx.id, venue) { mutableStateOf(true) }
    LaunchedEffect(fx.id, venue) {
        if (venue.isBlank()) {
            val v = withContext(Dispatchers.IO) { Stadium.venueOf(fx) }
            if (v.isNotBlank()) venue = v else Stadium.missing = "${fx.home.short} \u2013 ${fx.away.short}"
            return@LaunchedEffect
        }
        if (pic == null) pic = withContext(Dispatchers.IO) { Stadium.find(ctx, venue) }
        else Stadium.missing = if (pic.isNullOrEmpty()) venue else ""
    }
    val photo = pic?.takeIf { it.isNotEmpty() && picOk }
    BoxWithConstraints(Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).background(Th.w.copy(alpha = 0.03f))) {
        val wm = (maxHeight * 0.85f).coerceAtMost(180.dp)
        if (photo != null) {
            // Stade en fond, assombri : écussons et scores restent lisibles (plus bas, plus sombre, sous la ligne d'aide).
            AsyncImage(model = java.io.File(photo), contentDescription = null, contentScale = ContentScale.Crop, alpha = 0.55f,
                onError = { picOk = false; Stadium.missing = venue }, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(
                0f to Th.night(89), 0.6f to Th.night(115), 1f to Th.night(204))))
        }
        if (photo == null && fx.home.crest.isNotBlank()) AsyncImage(model = fx.home.crest, contentDescription = null, alpha = 0.22f, colorFilter = LIFTED_GREY,
            contentScale = ContentScale.Fit, modifier = Modifier.size(wm).align(Alignment.CenterStart).offset(x = -wm / 2))
        if (photo == null && fx.away.crest.isNotBlank()) AsyncImage(model = fx.away.crest, contentDescription = null, alpha = 0.22f, colorFilter = LIFTED_GREY,
            contentScale = ContentScale.Fit, modifier = Modifier.size(wm).align(Alignment.CenterEnd).offset(x = wm / 2))
        Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // Pastille : compétition + minute (ou heure du coup d'envoi).
            Row(
                Modifier.clip(RoundedCornerShape(14.dp)).background(Th.w.copy(alpha = 0.08f))
                    .softEdge(RoundedCornerShape(14.dp), Th.edge(0.20f)).padding(horizontal = 12.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (fx.emblem.isNotBlank()) { LeagueLogo(fx.emblem, 15.dp); Spacer(Modifier.width(6.dp)) }
                Text(tr(fx.comp), color = Th.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Spacer(Modifier.width(8.dp))
                if (live) { LiveDot(7.dp); Spacer(Modifier.width(5.dp)); MinuteTxt(minuteLabel(fx, now), Th.text, 13.sp, FontWeight.Bold) }
                // Rediffusion : « FT · played today » ; à venir : l'heure du coup d'envoi.
                else Text(if (reair) tr("FT") + " \u00b7 " + tr("played") + " ${whenPlayed(fx.kick, now)}" else whenLabel(fx.kick, now), color = Th.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(8.dp))
            // Rediffusion : score final et buteurs (cachés si « Hide scores of re-airings »).
            val sc = live || (reair && !FootPrefs.hideRe)
            GlassTeam(fx.home, if (sc) fx.sh else null, if (sc) scorers(fx.home) else "")
            Spacer(Modifier.height(6.dp))
            GlassTeam(fx.away, if (sc) fx.sa else null, if (sc) scorers(fx.away) else "")
            Spacer(Modifier.weight(1f))
            if (hint.isNotEmpty()) Text(hint, color = Th.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
        }
    }
}

// Photos des stades : image principale de l'article Wikipédia du stade (recherche par son nom),
// retenue dans stadiums4.json (« -heure » = pas de photo, on recherche de nouveau une semaine après).
object Stadium {
    private val map = java.util.concurrent.ConcurrentHashMap<String, String>()
    private var loaded = false
    // Stade du grand match resté sans photo (écrit dans Football › Customize).
    var missing by androidx.compose.runtime.mutableStateOf("")
    private fun file(c: Context) = java.io.File(c.filesDir, "stadiums4.json")
    @Synchronized private fun load(c: Context) {
        if (loaded) return; loaded = true
        try { val o = JSONObject(file(c).readText()); for (k in o.keys()) map[k] = o.optString(k) } catch (e: Exception) { }
    }
    @Synchronized private fun save(c: Context) {
        try { val o = JSONObject(); for ((k, v) in map) o.put(k, v); file(c).writeText(o.toString()) } catch (e: Exception) { }
    }
    // null = pas encore cherché ; "" = pas de photo.
    fun cached(c: Context, venue: String): String? {
        if (venue.isBlank()) return ""
        load(c)
        val v = map[venue] ?: return null
        if (v.startsWith("-")) return if (System.currentTimeMillis() - (v.drop(1).toLongOrNull() ?: 0L) < 7 * 86400000L) "" else null
        // La photo est gardée sur l'appareil ; fichier disparu (ou ancienne adresse web) : on la reprend.
        return v.takeIf { it.startsWith("/") && java.io.File(it).exists() }
    }
    // Wikimedia refuse les images demandées sans nom d'application (le chargeur d'images n'en envoie pas) :
    // l'app télécharge donc la photo elle-même, puis l'affiche depuis l'appareil.
    private fun download(c: Context, venue: String, url: String): String = try {
        val con = URL(url).openConnection() as HttpURLConnection
        con.connectTimeout = 10000; con.readTimeout = 20000
        con.setRequestProperty("User-Agent", "EliteTV/1.0 (Android TV; personal IPTV player)")
        try {
            lastCode = con.responseCode
            if (lastCode !in 200..299) "" else {
                val dir = java.io.File(c.filesDir, "stadiums").apply { mkdirs() }
                val f = java.io.File(dir, "s" + Integer.toHexString(venue.hashCode()) + ".jpg")
                con.inputStream.use { inp -> f.outputStream().use { inp.copyTo(it) } }
                if (f.length() > 1000 && isPhoto(f)) f.absolutePath else { f.delete(); "" }
            }
        } finally { con.disconnect() }
    } catch (e: Exception) { lastCode = -1; "" }
    // Une vraie photo ? Sinon c'est un logo ou un plan (fond transparent, très peu de couleurs) : le logo de La Cartuja s'affichait en grand
    // derrière le score. Sans photo, les écussons en filigrane restent.
    private fun isPhoto(f: java.io.File): Boolean = try {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(f.path, o)
        val b0 = android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = (minOf(o.outWidth, o.outHeight) / 96).coerceAtLeast(1) })
        val b = android.graphics.Bitmap.createScaledBitmap(b0, 64, 64, false)
        val px = IntArray(4096); b.getPixels(px, 0, 64, 0, 0, 64, 64)
        photoLike(px)
    } catch (e: Throwable) { false }
    fun photoLike(px: IntArray): Boolean {
        if (px.count { (it ushr 24) < 200 } > px.size / 50) return false
        val seen = HashMap<Int, Int>()
        for (c in px) { val k = (c shr 12 and 0xF00) or (c shr 8 and 0xF0) or (c shr 4 and 0xF); seen[k] = (seen[k] ?: 0) + 1 }
        return seen.size >= 48 && seen.values.max() < px.size * 6 / 10
    }
    // Nom du stade quand la liste des matchs ne le donne pas.
    fun venueOf(fx: Fixture): String {
        val g = wiki("https://site.api.espn.com/apis/site/v2/sports/soccer/${fx.slug}/summary?event=${fx.id}")?.optJSONObject("gameInfo")?.optJSONObject("venue")
        return g?.optString("fullName").orEmpty()
    }
    // Wikipédia demande un nom d'application dans chaque requête.
    private var lastCode = 0
    private fun wiki(u: String): JSONObject? = try {
        val con = URL(u).openConnection() as HttpURLConnection
        con.connectTimeout = 10000; con.readTimeout = 15000
        con.setRequestProperty("User-Agent", "EliteTV/1.0 (Android TV; personal IPTV player)")
        con.setRequestProperty("Api-User-Agent", "EliteTV/1.0 (Android TV; personal IPTV player)")
        con.setRequestProperty("Accept", "application/json")
        try {
            lastCode = con.responseCode
            if (lastCode in 200..299) JSONObject(con.inputStream.bufferedReader().use { it.readText() }) else null
        } finally { con.disconnect() }
    } catch (e: Exception) { lastCode = -1; null }
    // L'article parle-t-il d'un stade ? D'après sa courte description (« Football stadium in Spain ») ou son titre.
    // Sans cette vérification, le stade sans photo laissait la place à l'article suivant : un entraîneur, un club…
    private val RX_PLACE = Regex("stadium|stadion|stadio\\b|\\bstade\\b|est[a\u00e1]di|\\barena\\b|football ground|sports ground|sports venue|velodrome", RegexOption.IGNORE_CASE)
    private fun isPlace(o: JSONObject?): Boolean {
        val t = o?.optString("title").orEmpty()
        val d = o?.optString("description").orEmpty()
        return !t.startsWith("List of", true) && RX_PLACE.containsMatchIn(d.ifBlank { t })
    }
    private fun okPic(u: String?): String? = u?.takeIf { it.isNotBlank() && !it.contains(".svg", true) }
    // Mots qui distinguent un stade (« cartuja », « villamarin »), pour ne pas prendre la photo d'un autre stade.
    private val RX_COMMON = Regex("stad\\w*|estad\\w*|arena|park|parc|field|ground|olimpico|olympique|municipal|nuevo|the|city")
    private fun own(venue: String) = SportsFind.plain(venue).split(' ').filter { it.length >= 4 && !RX_COMMON.matches(it) }
    private fun api(lang: String, q: String) = wiki("https://$lang.wikipedia.org/w/api.php?action=query&format=json&$q")
    private fun pagesOf(j: JSONObject?): List<JSONObject> {
        val p = j?.optJSONObject("query")?.optJSONObject("pages") ?: return emptyList()
        return p.keys().asSequence().mapNotNull { p.optJSONObject(it) }.sortedBy { it.optInt("index", 99) }.toList()
    }
    fun find(c: Context, venue: String): String {
        cached(c, venue)?.let { if (it.isNotEmpty()) missing = ""; return it }
        // « stadium » ajouté si le nom ne le dit pas (ex. « Stamford Bridge » : le stade, pas la bataille).
        val named = Regex("stad|arena|estadio|stadion", RegexOption.IGNORE_CASE).containsMatchIn(venue)
        val words = own(venue)
        var answered = false; var refused = false
        val seen = HashSet<String>()
        // Télécharge et vérifie ; "" = logo, plan, ou photo refusée.
        fun take(u: String?): String {
            val x = okPic(u) ?: return ""
            if (!seen.add(x) || Regex("logo|escudo|crest|badge|icon|\\bmap\\b|plano", RegexOption.IGNORE_CASE).containsMatchIn(x.substringAfterLast('/'))) return ""
            return download(c, venue, x).also { if (it.isEmpty() && lastCode !in 200..299) refused = true }
        }
        fun done(path: String): String { map[venue] = path; save(c); missing = ""; return path }
        val articles = ArrayList<Pair<String, String>>()
        // 1) Wikipédia en anglais, puis dans d'autres langues : image principale des premiers articles qui parlent d'un stade.
        for (lang in listOf("en", "es", "fr", "it", "de", "pt")) {
            val term = if (named || lang != "en") venue else "$venue stadium"
            val j = api(lang, "generator=search&gsrsearch=" + java.net.URLEncoder.encode(term, "UTF-8") + "&gsrlimit=6&prop=pageimages%7Cdescription&pilimit=6&piprop=thumbnail&pithumbsize=1280")
            if (j != null) answered = true
            val l = pagesOf(j).filter { isPlace(it) }
            // Le premier article, puis seulement ceux qui portent le nom de ce stade.
            val ok = l.filterIndexed { k, o -> (k == 0 && lang == "en") || SportsFind.plain(o.optString("title")).split(' ').any { it in words } }
            for (o in ok.take(3)) {
                val t = o.optString("title")
                if (SportsFind.plain(t).split(' ').any { it in words }) articles.add(lang to t)
                val path = take(o.optJSONObject("thumbnail")?.optString("source"))
                if (path.isNotEmpty()) return done(path)
            }
        }
        // 2) L'image principale est un logo : une photo du stade plus bas dans le même article.
        for ((lang, t) in articles.take(4)) {
            val j = api(lang, "titles=" + java.net.URLEncoder.encode(t, "UTF-8") + "&redirects=1&generator=images&gimlimit=40&prop=imageinfo&iiprop=url&iiurlwidth=1280")
            val l = pagesOf(j).filter { o ->
                val n = SportsFind.plain(o.optString("title").substringAfter(':').substringBeforeLast('.'))
                Regex("(?i)\\.jpe?g$").containsMatchIn(o.optString("title")) && (n.split(' ').any { it in words } || Regex("stad|estad").containsMatchIn(n))
            }
            for (o in l.take(4)) {
                val path = take(o.optJSONArray("imageinfo")?.optJSONObject(0)?.optString("thumburl"))
                if (path.isNotEmpty()) return done(path)
            }
        }
        missing = venue
        // Pas de réponse ou photo refusée : on réessaiera la prochaine fois ; sinon, dans une semaine.
        if (answered && !refused) { map[venue] = "-" + System.currentTimeMillis(); save(c) }
        return ""
    }
}

// Filigrane : écusson en gris, les parties sombres relevées à un gris moyen (le noir devient gris, le blanc reste blanc).
private val LIFTED_GREY = androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(floatArrayOf(
    0.6f * 0.299f, 0.6f * 0.587f, 0.6f * 0.114f, 0f, 102f,
    0.6f * 0.299f, 0.6f * 0.587f, 0.6f * 0.114f, 0f, 102f,
    0.6f * 0.299f, 0.6f * 0.587f, 0.6f * 0.114f, 0f, 102f,
    0f, 0f, 0f, 1f, 0f
)))

// Écusson sans disque (comme ESPN / Sky) : la version « dark » d'ESPN (faite pour les fonds sombres) quand elle existe,
// sinon l'écusson normal ; plus un fin contour clair qui suit sa forme, pour que les parties sombres se détachent du fond.
private val darkMiss = java.util.Collections.synchronizedSet(HashSet<String>())
private fun darkCrest(u: String): String? =
    // White : l'écusson normal, dessiné pour un fond clair.
    if (!Th.white && u.contains("/teamlogos/soccer/500/") && u !in darkMiss) u.replace("/teamlogos/soccer/500/", "/teamlogos/soccer/500-dark/") else null
private val EDGE_DIRS = listOf(-1f to 0f, 1f to 0f, 0f to -1f, 0f to 1f, -0.7f to -0.7f, 0.7f to 0.7f, -0.7f to 0.7f, 0.7f to -0.7f)
private val EDGE_TINT = androidx.compose.ui.graphics.ColorFilter.tint(Color.White.copy(alpha = 0.16f))

@Composable
fun Crest(url: String, modifier: Modifier, edge: androidx.compose.ui.unit.Dp = 1.dp) {
    if (url.isBlank()) { Box(modifier); return }
    var model by remember(url, Th.white) { mutableStateOf(darkCrest(url) ?: url) }
    val ctx = LocalContext.current
    val req = remember(model) { coil.request.ImageRequest.Builder(ctx).data(model).transformations(CrestTrim).build() }
    val painter = coil.compose.rememberAsyncImagePainter(req, onState = { st ->
        // Pas de version « dark » pour ce club : l'écusson normal (et on ne la redemande plus).
        if (st is coil.compose.AsyncImagePainter.State.Error && model != url) { darkMiss.add(url); model = url }
    })
    Box(modifier, contentAlignment = Alignment.Center) {
        if (painter.state is coil.compose.AsyncImagePainter.State.Success) for ((dx, dy) in EDGE_DIRS)
            androidx.compose.foundation.Image(painter, null, Modifier.fillMaxSize().offset(edge * dx, edge * dy), contentScale = ContentScale.Fit, colorFilter = EDGE_TINT)
        androidx.compose.foundation.Image(painter, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    }
}

// Petit écusson des cartes : contour clair déjà dessiné dans l'image, à la bonne taille. (Avant : 9 grandes images superposées par
// écusson, 18 par carte, redessinées à chaque image : les cartes du football glissaient moins bien que celles de l'accueil.)
@Composable
private fun SmallCrest(url: String, size: androidx.compose.ui.unit.Dp) {
    if (url.isBlank()) { Box(Modifier.size(size)); return }
    var model by remember(url, Th.white) { mutableStateOf(darkCrest(url) ?: url) }
    val ctx = LocalContext.current
    val d = androidx.compose.ui.platform.LocalDensity.current
    val req = remember(model, size) {
        coil.request.ImageRequest.Builder(ctx).data(model).size(coil.size.Size.ORIGINAL)
            .transformations(CrestTrim, CrestEdge(with(d) { size.roundToPx() }, with(d) { 1.dp.roundToPx() }.coerceAtLeast(1))).build()
    }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        AsyncImage(model = req, contentDescription = null, modifier = Modifier.requiredSize(size + 2.dp), contentScale = ContentScale.Fit,
            // Pas de version « dark » pour ce club : l'écusson normal (et on ne la redemande plus).
            onError = { if (model != url) { darkMiss.add(url); model = url } })
    }
}

private class CrestEdge(private val px: Int, private val e: Int) : coil.transform.Transformation {
    override val cacheKey = "crestEdge1_${px}_$e"
    override suspend fun transform(input: android.graphics.Bitmap, size: coil.size.Size): android.graphics.Bitmap {
        val k = px.toFloat() / maxOf(input.width, input.height, 1)
        val w = (input.width * k).toInt().coerceAtLeast(1); val h = (input.height * k).toInt().coerceAtLeast(1)
        // Réduit par moitiés : image nette (une seule grande réduction la rend dentelée).
        var b = input
        while (b.width >= w * 2 && b.height >= h * 2) b = android.graphics.Bitmap.createScaledBitmap(b, (b.width / 2).coerceAtLeast(1), (b.height / 2).coerceAtLeast(1), true)
        val s = android.graphics.Bitmap.createScaledBitmap(b, w, h, true)
        val out = android.graphics.Bitmap.createBitmap(px + 2 * e, px + 2 * e, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out)
        val x = e + (px - w) / 2f; val y = e + (px - h) / 2f
        val p = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        p.colorFilter = android.graphics.PorterDuffColorFilter(android.graphics.Color.argb(41, 255, 255, 255), android.graphics.PorterDuff.Mode.SRC_IN)
        for ((dx, dy) in EDGE_DIRS) c.drawBitmap(s, x + dx * e, y + dy * e, p)
        p.colorFilter = null
        c.drawBitmap(s, x, y, p)
        return out
    }
}

// Les écussons arrivent avec plus ou moins de marge transparente autour : on la retire,
// pour que tous les écussons aient la même taille à l'écran.
object CrestTrim : coil.transform.Transformation {
    override val cacheKey = "crestTrim1"
    override suspend fun transform(input: android.graphics.Bitmap, size: coil.size.Size): android.graphics.Bitmap {
        val w = input.width; val h = input.height
        if (w < 4 || h < 4 || !input.hasAlpha()) return input
        val px = IntArray(w * h)
        try { input.getPixels(px, 0, w, 0, 0, w, h) } catch (e: Exception) { return input }
        var l = w; var t = h; var r = -1; var b = -1
        for (y in 0 until h) { val o = y * w; for (x in 0 until w) if ((px[o + x] ushr 24) > 20) { if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > b) b = y } }
        if (r < 0) return input
        val cw = r - l + 1; val ch = b - t + 1
        if (cw >= w - 2 && ch >= h - 2) return input
        return android.graphics.Bitmap.createBitmap(input, l, t, cw, ch)
    }
}

// Disque clair derrière les petits écussons (comme Sky / DAZN) : les écussons sombres restent visibles.
val CREST_DISC: Color get() = Th.w.copy(alpha = 0.16f)   // disque translucide (comme les apps de sport), plus de blanc plein

// Panneau de verre d'une équipe : écusson, nom, buteurs dessous, score à droite.
@Composable
private fun GlassTeam(t: Team, score: Int?, scorers: String) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Th.w.copy(alpha = 0.07f))
            .softEdge(RoundedCornerShape(10.dp), Th.edge(0.16f)).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Crest(t.crest, Modifier.size(34.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(t.short, color = Th.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (scorers.isNotEmpty()) Text("\u26BD  $scorers", color = Th.sub, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (score != null && Th.atelier) ChalkNum(score.toString(), 24.dp, Modifier.padding(start = 10.dp))
        else if (score != null) TurnNum(score, t.id, Th.text, 26.sp, FontWeight.ExtraBold, Modifier.padding(start = 10.dp))
    }
}

// Point rouge qui pulse doucement (en direct) ; le mot LIVE reste à côté sur les cartes.
@Composable
private fun LiveDot(size: androidx.compose.ui.unit.Dp) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "live")
    val a by t.animateFloat(1f, 0.3f, androidx.compose.animation.core.infiniteRepeatable(
        androidx.compose.animation.core.tween(700), androidx.compose.animation.core.RepeatMode.Reverse), label = "liveA")
    Box(Modifier.size(size).graphicsLayer { alpha = a }.clip(RoundedCornerShape(size)).background(Color(0xFFFF4D4D)))
}

// Buteurs d'une équipe, sous son nom : « Haaland 23', 67' · Foden 51' (pen) ». Un but contre son camp compte pour l'autre équipe.
@Composable
private fun Scorers(fx: Fixture, t: Team, extra: List<Goal>? = null) {
    val l = (extra ?: fx.goals).filter { it.teamId == t.id && it.player.isNotBlank() }
    if (l.isEmpty()) return
    val txt = l.groupBy { it.player }.entries.joinToString(" \u00b7 ") { (p, gs) ->
        p + " " + gs.joinToString(", ") { g -> g.minute + (if (g.pen) " (pen)" else "") + (if (g.og) " " + tr("(og)") else "") }
    }
    Text("\u26BD  $txt", color = Th.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 46.dp, top = 1.dp))
}

// Carte d'un match : écussons, équipes, score en direct. Sélectionnée = fond clair et texte foncé (luminosité).
@Composable
private fun MatchCard(m: Match, liveRow: Boolean, now: Long, rem: Boolean, rec: Boolean, onAir: Boolean, fav: Boolean, req: FocusRequester, onFocus: () -> Unit, onLong: () -> Unit, reair: Boolean = false, reNow: Pair<Channel, Prog>? = null, own: Modifier = Modifier, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val fired = remember { booleanArrayOf(true) }
    val none = m.chans.isEmpty()
    // Sélection habituelle de l'app : cadre de verre lumineux (fond plein seulement en thème Contraste élevé).
    val bg = Th.cell
    val fg = if (none && !f) Th.sub else Th.text
    val sub = Th.sub
    val fx = m.fx
    // Comme les cartes de l'accueil : le cadre de sélection est autour de la carte (petit espace), jamais dessus ;
    // la barre du match reste au bord du bas de la carte.
    Box(
        own.width(262.dp).height(132.dp)
            .focusRequester(req)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }
            .onPreviewKeyEvent { ev -> okLong(ev, fired, onClick, onLong) }
            .focusable()
            .then(if (f) Modifier.glassFrame(RoundedCornerShape(15.dp), width = 2.dp) else Modifier)
            .padding(3.dp)
    ) {
    Box(
        Modifier.fillMaxSize()
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .background(if (f) Th.wash(if (Th.solidFocus) Th.focusBg else Th.sel, 0.14f) else Color.Transparent)
            .then(if (f) Modifier else Modifier.softEdge(RoundedCornerShape(12.dp), Th.edge(0.10f)))
            .then(if (liveRow) Modifier.goalEdge(fx.id, (fx.sh ?: 0) + (fx.sa ?: 0), RoundedCornerShape(12.dp)) else Modifier)
    ) {
      // En direct : un peu de place en bas pour la barre du match, qui reste dans le cadre de sélection.
      // Lignes de texte plus serrées (18 sp au lieu de 24) : la carte était pleine et la fine ligne touchait l'écusson du bas.
      CompositionLocalProvider(androidx.compose.material3.LocalTextStyle provides androidx.compose.material3.LocalTextStyle.current.copy(lineHeight = 18.sp)) {
      Column(Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, top = 7.dp, bottom = if (liveRow || reNow != null) 11.dp else 7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (fx.emblem.isNotBlank()) { LeagueLogo(fx.emblem, 15.dp); Spacer(Modifier.width(5.dp)) }
            Text((if (fav) "\u2605 " else "") + tr(fx.comp), color = sub, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            // Enregistrement prévu ou en cours.
            if (rec && Th.atelier) RecTag(Modifier.padding(end = 8.dp))
            else if (rec) { Text("\u25CF REC", color = Color(0xFFFF6B6B), fontSize = 11.sp, fontWeight = FontWeight.Bold); Spacer(Modifier.width(8.dp)) }
            if (liveRow) {
                Row(Modifier.redPencil(), verticalAlignment = Alignment.CenterVertically) {
                LiveDot(7.dp)
                Spacer(Modifier.width(5.dp))
                Text(tr("LIVE"), color = fg, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            else if (rem && !reair && Th.atelier) UpMark(Th.sel)
            else if (reair) Text((if (rem) "\u23F0 " else "") + tr("FT"), color = fg, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            else if (rem) Text("\u23F0", color = fg, fontSize = 13.sp)
        }
        Spacer(Modifier.height(6.dp))
        // Rediffusion : score final (caché si « Hide scores of re-airings »).
        val showSc = liveRow || (reair && !FootPrefs.hideRe)
        // Score au bout de la carte, un peu moins vif que les noms (toujours pareil, sélectionnée ou non) : quand la rangée glisse,
        // ces chiffres isolés attiraient l'œil entre les cartes.
        TeamLine(fx.home, fg, 16.sp, 22.dp, if (showSc) fx.sh else null, scoreCol = fg.copy(alpha = 0.55f))
        Spacer(Modifier.height(5.dp))
        TeamLine(fx.away, fg, 16.sp, 22.dp, if (showSc) fx.sa else null, scoreCol = fg.copy(alpha = 0.55f))
        Spacer(Modifier.height(4.dp))
        Spacer(Modifier.weight(1f))
        // Fine ligne entre les clubs et la date / les chaînes.
        Box(Modifier.fillMaxWidth().padding(bottom = 2.dp).height(1.dp).rule(Th.w.copy(alpha = 0.12f)))
        if (reair) {
            // À l'antenne : « 38 min left » (la rangée s'appelle déjà « On now ») sur la chaîne que OK ouvre ; sinon le jour et l'heure de la prochaine diffusion.
            val nx = reNow ?: m.chans.filter { it.second.stop > now }.minByOrNull { it.second.start }
            val more = m.chans.size - 1
            Row {
                Text(if (nx == null) "" else if (nx.second.start <= now) leftTxt(nx.second.stop) else whenLabel(nx.second.start, now),
                    color = if (nx != null && nx.second.start <= now) fg else sub, fontSize = 12.sp, fontWeight = if (nx != null && nx.second.start <= now) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
                Spacer(Modifier.width(8.dp))
                Text((nx?.let { niceName(it.first.name) } ?: "") + (if (more > 0) "  +$more" else ""), color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1f))
            }
        } else
        Row {
            // Déjà à l'antenne (heure du guide) : « On air now », avec l'heure du coup d'envoi.
            if (onAir) {
                Text(tr("On air now"), color = Th.sel, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                Text(" \u00b7 " + tr("kick-off " + hm(fx.kick)), color = fg, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            } else
            if (liveRow && Th.atelier) Box(Modifier.weight(1f)) { MinuteTxt(minuteLabel(fx, now), sub, 12.sp, FontWeight.Normal) }
            else Text(if (liveRow) tr(minuteLabel(fx, now)) else whenLabel(fx.kick, now),
                color = sub, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f))
            Text(if (none) tr("Not on your channels") else if (m.chans.size == 1) niceName(m.chans[0].first.name) else tr("${m.chans.size} channels"),
                color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
      }
      }
      // Match en direct : barre de progression du match, la même que sur les cartes de l'accueil (bord du bas).
      if (liveRow) Bar(matchFrac(fx, now), Modifier.align(Alignment.BottomStart).fillMaxWidth(), 5.dp)
      // Rediffusion à l'antenne : avancement du programme (guide), même barre.
      else if (reNow != null) Bar(fracOf(reNow.second, now), Modifier.align(Alignment.BottomStart).fillMaxWidth(), 5.dp)
    }
    }
}


// ---- Lecteur d'un match (OK sur une carte en direct dans Football) ----
// Comme DAZN / Apple TV : le lecteur suit le match, pas les chaînes. Pas de zapping.
// OK ou une flèche : barre du match et ses boutons (Pause, Channels, Other matches, Timeshift / Now), comme le lecteur normal.
// Gauche / Droite choisissent un bouton, OK l'ouvre ; Haut = la ligne de temps (Gauche / Droite : reculer, avancer ; OK : pause).
// Retour : ferme ce qui est ouvert, sinon revient à Football sur la carte du match.
@Composable
fun MatchPlayer(exo: androidx.media3.exoplayer.ExoPlayer, cur: Channel, all: List<Channel>, cfg: Cfg, onSwitch: (Channel) -> Unit, onGuide: () -> Unit, onCfg: (Cfg) -> Unit = {}, onBack: () -> Unit) {
    DarkZone()
    val ctx = LocalContext.current
    var clock by remember { mutableStateOf(System.currentTimeMillis()) }
    var ms by remember { mutableStateOf(SportsMem.matches.orEmpty()) }
    // Scores en direct toutes les 30 s (mêmes requêtes que l'écran Football).
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            val l = try { FootballSrc.liveUpdate() } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; FootballSrc.list }
            val byId = l.associateBy { it.id }
            val r = SportsMem.matches.orEmpty().map { m -> byId[m.fx.id]?.let { Match(it, m.chans) } ?: m }
            SportsMem.matches = r; ms = r; clock = System.currentTimeMillis()
        }
    }
    // Rediffusion d'un match plus ancien (plus de 7 jours) : il n'est que dans la liste des rediffusions.
    val m = ms.firstOrNull { it.key == SportsMem.watching } ?: SportsMem.reairs.firstOrNull { it.key == SportsMem.watching }
        ?: ms.firstOrNull { mm -> mm.chans.any { it.first.id == cur.id } }
    val fx = m?.fx
    val live = fx != null && isLive(fx, clock)
    // Match vu en direct : quand il se termine, il ne devient pas une « rediffusion » dans le lecteur.
    val wasLive = remember { booleanArrayOf(false) }
    if (live) wasLive[0] = true
    // Rediffusion d'un match terminé : score caché si « Hide scores of re-airings ».
    // Rediffusion d'un match terminé (pas un match fini pendant qu'on le regardait).
    val isRe = fx != null && !live && !wasLive[0] && isGone(fx, clock)
    val hideSc = isRe && FootPrefs.hideRe
    // Pause et retour en arrière (MatchShift.kt). En retard sur le direct : score et buteurs cachés, pas d'annonce de but.
    val shift = rememberMatchShift(exo, cur, all.firstOrNull { it.id == cur.id }?.url ?: cur.url, cfg)
    var tNow by remember { mutableStateOf(System.currentTimeMillis()) }
    // Boutons sous la barre : ctl = affichés, zone = "btn" (boutons) ou "line" (ligne de temps), btn = bouton éclairé.
    var ctl by remember { mutableStateOf(false) }
    var zone by remember { mutableStateOf("btn") }
    var btn by remember { mutableStateOf("chan") }
    val onLine = ctl && zone == "line" && shift.can
    val wantLine = onLine
    LaunchedEffect(shift.engaged, wantLine) { while (shift.engaged || wantLine) { tNow = System.currentTimeMillis(); delay(500) } }
    val tPos = if (shift.engaged) { tNow; shift.cur() } else 0L
    val late = shift.engaged && tPos < System.currentTimeMillis() - 25000L
    val noSpoil = (late || shift.paused) && !isRe
    // Buteurs : ceux du tableau, sinon la feuille de match.
    var extra by remember { mutableStateOf<Pair<Long, List<Goal>>?>(null) }
    val total = (fx?.sh ?: 0) + (fx?.sa ?: 0)
    LaunchedEffect(fx?.id, total) {
        val f = fx ?: return@LaunchedEffect
        if (f.goals.isNotEmpty() || f.slug.isEmpty() || total == 0) return@LaunchedEffect
        val g = withContext(Dispatchers.IO) { try { Espn.scorers(f.slug, f.id) } catch (e: Exception) { null } }
        if (g != null) extra = f.id to g
    }
    val goals = if (fx != null && fx.goals.isNotEmpty()) fx.goals else extra?.takeIf { it.first == fx?.id }?.second.orEmpty()

    var panel by remember { mutableStateOf("") }      // "" | "watch" | "live"
    var sel by remember { mutableStateOf(0) }
    var bar by remember { mutableStateOf(true) }
    var barTick by remember { mutableStateOf(0) }
    // En pause : la barre reste affichée.
    LaunchedEffect(barTick, panel, shift.paused) { if (panel.isEmpty() && !shift.paused) { delay(6000); bar = false } }
    // But marqué : le bandeau s'affiche quelques secondes (comme Sky / DAZN).
    val lastTotal = remember { intArrayOf(-1) }
    LaunchedEffect(fx?.id, total) {
        if (lastTotal[0] >= 0 && total > lastTotal[0] && panel.isEmpty() && !noSpoil) { if (!onLine) shift.touch = 0L; bar = true; barTick++ }
        lastTotal[0] = total
    }
    fun showBar() { bar = true; barTick++ }
    // Barre cachée : les boutons repartent de zéro (après le fondu).
    LaunchedEffect(bar) { if (!bar) { delay(400); ctl = false; zone = "btn" } }
    // OK ou une flèche : barre et boutons, « Channels » éclairé (Play si c'est en pause).
    fun openCtl() { ctl = true; zone = "btn"; btn = if (shift.paused) "pause" else "chan"; showBar() }
    // ⏯ ⏪ ⏩ : la ligne de temps est choisie tout de suite, Gauche / Droite continuent dessus.
    fun openLine() { ctl = true; if (shift.can) zone = "line" else { zone = "btn"; btn = "pause" }; showBar() }
    // Timeshift prêt : la barre se montre avec sa ligne.
    LaunchedEffect(Tshift.on) { if (Tshift.on && panel.isEmpty()) showBar() }

    fun qRank(c: Channel): Int = when (Versions.quality(c.name)) { "UHD", "4K" -> 0; "FHD" -> 1; "HD" -> 2; "" -> 3; else -> 4 }
    fun inCountry(c: Channel) = cfg.country.isNotEmpty() && countryOf(c.cat, cfg) == cfg.country
    // Chaîne d'un match : celle choisie avec « Watch on », sinon une de votre pays, la meilleure qualité d'abord (comme Football).
    fun pickFor(mm: Match): Channel? {
        SportsMem.pref[mm.key]?.let { id -> mm.chans.firstOrNull { it.first.id == id }?.let { return it.first } }
        return mm.chans.map { it.first }.sortedWith(compareBy({ if (inCountry(it)) 0 else 1 }, { qRank(it) })).firstOrNull()
    }

    // « Watch on » : page 1 = chaînes de votre liste qui diffusent le match (+ « Other versions » en dernière ligne) ;
    // page 2 = autres versions de ces chaînes (autres fournisseurs / qualités / doublons masqués), groupées par chaîne.
    var opts by remember { mutableStateOf<List<Channel>>(emptyList()) }          // page 1
    var vers by remember { mutableStateOf<List<Pair<Channel, List<Channel>>>>(emptyList()) }  // page 2 (chaîne -> versions)
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(panel == "watch" || panel == "vers", m?.key) {
        if (panel != "watch") return@LaunchedEffect
        // Rediffusion : les chaînes qui la passent maintenant.
        val nowT = System.currentTimeMillis()
        // Rediffusion : seulement les chaînes qui la passent maintenant (pas celles qui la repassent plus tard,
        // ni celles du match en direct d'origine).
        val base = (if (isRe) SportsMem.reairs.firstOrNull { it.key == m?.key }?.chans.orEmpty()
            .filter { it.second.start <= nowT && nowT < it.second.stop }.map { it.first }
            // Avant le coup d'envoi : les chaînes déjà à l'antenne (les autres passent encore autre chose).
            else m?.let { x -> x.chans.filter { x.fx.kick <= nowT || (it.second.start <= nowT && nowT < it.second.stop) }.ifEmpty { x.chans } }?.map { it.first }.orEmpty()).distinctBy { it.id }
        val curId = cur.id
        val (o, v) = withContext(Dispatchers.Default) {
            val seen = HashSet<String>()
            // Une chaîne qui joue déjà une autre version a l'adresse de cette version : on ne la compte pas, pour garder la version dans la liste.
            base.forEach { if ((cfg.ov[it.id]?.src ?: 0) == 0) seen.add(it.url) }
            val groups = base.map { c ->
                val vl = Versions.of(c, all, cfg).filter { it.id != c.id && seen.add(it.url) }.sortedBy { qRank(it) }
                // Version retenue pour cette chaîne : en tête, « Original version » (la chaîne elle-même) pour revenir au flux d'origine.
                c to (if ((cfg.ov[c.id]?.src ?: 0) != 0 && vl.isNotEmpty()) listOf(c) + vl else vl)
            }
            // Chaîne regardée qui n'est ni dans la liste ni une version connue : ajoutée en tête.
            val known = curId in base.map { it.id } || groups.any { g -> g.second.any { it.id == curId } }
            val playIn = { c: Channel -> c.id == curId || groups.firstOrNull { it.first.id == c.id }?.second?.any { it.id == curId } == true }
            val o0 = (if (known) base else listOf(cur) + base)
                .sortedWith(compareBy({ if (playIn(it)) 0 else 1 }, { if (inCountry(it)) 0 else 1 }, { qRank(it) }))
            o0 to groups.filter { it.second.isNotEmpty() }.sortedBy { g -> o0.indexOfFirst { it.id == g.first.id } }
        }
        opts = o; vers = v; ready = true
        sel = 0
    }
    val verFlat = vers.flatMap { it.second }
    val verCount = verFlat.size
    // Après les chaînes : « Other versions ».
    val watchRows = opts.size + (if (verCount > 0) 1 else 0)
    fun parentOfCur(): Int? = vers.firstOrNull { g -> g.second.any { it.id == cur.id } }?.first?.id
    // Autres matchs en direct : ceux qui passent sur vos chaînes (compétitions affichées ou vos clubs), sans celui regardé.
    fun fav(x: Match) = FootPrefs.isClub(x.fx.home.id) || FootPrefs.isClub(x.fx.away.id)
    val liveL = ms.filter { x ->
        x.key != m?.key && isLive(x.fx, clock) && x.chans.isNotEmpty() && (x.fx.slug in FootPrefs.comps || fav(x))
    }.sortedWith(compareBy({ if (fav(it)) 0 else 1 }, { it.fx.kick }))
    // Pendant une rediffusion, Gauche = « Re-airing now » : les autres matchs terminés à l'antenne en ce moment (sans celui regardé).
    fun airNow(x: Match) = x.chans.filter { it.second.start <= clock && clock < it.second.stop }
    val reNow = SportsMem.reairs.filter { x ->
        x.key != m?.key && airNow(x).isNotEmpty() && (x.fx.slug in FootPrefs.comps || fav(x))
    }.sortedWith(compareBy({ if (fav(it)) 0 else 1 }, { it.fx.kick }))
    val leftL = if (isRe) reNow else liveL
    // « Other matches » sans autre match : le message reste 2,5 s, comme celui du timeshift arrêté.
    var noOther by remember { mutableStateOf(0) }
    LaunchedEffect(noOther) { if (noOther > 0) { delay(2500); noOther = 0 } }
    val note = if (noOther > 0) (if (isRe) "No other re-airing on now" else "No other live match on your channels")
        else if (shift.msg) "Timeshift is off \u00b7 press Timeshift below" else ""

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // Live now / Re-airing now : lignes compactes de hauteur fixe ; la carte montre un nombre entier de lignes
    // (jamais une ligne coupée en haut ou en bas).
    // Caravage : 8 dp de plus, la barre d'avancement ne touche plus le cadre à la craie.
    val leftRowN = if (Th.atelier) 104 else 96
    val leftRowH = leftRowN.dp
    val scrH = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp
    val visL = ((scrH - 64 - 24 - 40) / leftRowN).coerceAtLeast(1)
    LaunchedEffect(sel, panel) { if (panel == "live") try {
        // Fenêtre de lignes entières : on ne défile que quand la sélection sort de la carte.
        val first = listState.firstVisibleItemIndex
        val t = when { sel < first -> sel; sel >= first + visL -> sel - visL + 1; else -> first }
        if (t != first || listState.firstVisibleItemScrollOffset != 0) listState.animateScrollToItem(t)
    } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } }
    // Channels / Other versions : dans la même barre de verre que les boutons ; elle glisse comme celle du guide.
    val strip = panel == "watch" || panel == "vers"
    val chanSt = androidx.compose.foundation.lazy.rememberLazyListState()
    val verSt = androidx.compose.foundation.lazy.rememberLazyListState()
    val chanBar = remember { BarGlide(150f) }
    val verBar = remember { BarGlide(150f) }
    val stripScope = rememberCoroutineScope()
    val stripWas = remember { arrayOf("") }
    LaunchedEffect(sel, panel, ready) {
        val opened = stripWas[0] != panel
        stripWas[0] = panel
        if (!strip) return@LaunchedEffect
        val st = if (panel == "vers") verSt else chanSt
        // Deux noms avant le choisi (comme le guide) ; un seul si ces noms sont longs : le choisi est toujours entier.
        val names = (if (panel == "vers") verFlat else opts).map { niceName(it.name).length }
        val wide = (sel - 2..sel).sumOf { (names.getOrNull(it) ?: 14) * 9 + 60 } > 760
        val t = (sel - if (wide) 1 else 2).coerceAtLeast(0)
        if (opened) st.scrollToItem(t) else (if (panel == "vers") verBar else chanBar).go(stripScope, st, t, true)
    }

    fun choose() {
        when (panel) {
            "watch" -> {
                if (sel == opts.size && verCount > 0) {
                    // Page « Other versions » : sélection sur la version regardée, sinon la première.
                    sel = verFlat.indexOfFirst { it.id == cur.id }.coerceAtLeast(0); panel = "vers"; return
                }
                val c = opts.getOrNull(sel) ?: return
                // Version regardée de cette chaîne : rien ne change (c'est déjà elle qui joue).
                if (c.id != cur.id && parentOfCur() == c.id) { panel = ""; ctl = false; showBar(); return }
                m?.let { SportsMem.pref[it.key] = c.id }
                if (c.id != cur.id) onSwitch(c)
                panel = ""; ctl = false; showBar()
            }
            "vers" -> {
                val c = verFlat.getOrNull(sel) ?: return
                // Comme en TV en direct : la version choisie est retenue pour cette chaîne (Ov.src). Au retour dans Football,
                // et partout ailleurs, la chaîne joue cette version. La chaîne elle-même = « Original version ».
                val parent = vers.firstOrNull { g -> g.second.any { it.id == c.id } }?.first
                if (parent != null) {
                    val nsrc = if (c.id == parent.id) 0 else c.id
                    onCfg(cfg.copy(ov = cfg.ov + (parent.id to (cfg.ov[parent.id] ?: Ov()).copy(src = nsrc))))
                    m?.let { SportsMem.pref[it.key] = parent.id }
                    onSwitch(parent)
                } else if (c.id != cur.id) onSwitch(c)
                panel = ""; ctl = false; showBar()
            }
            "live" -> {
                // Aucun autre match : OK referme le panneau.
                val mm = leftL.getOrNull(sel) ?: run { panel = ""; showBar(); return }
                SportsMem.watching = mm.key
                val c = if (isRe) airNow(mm).map { it.first }.sortedWith(compareBy({ if (inCountry(it)) 0 else 1 }, { qRank(it) })).firstOrNull() else pickFor(mm)
                if (c != null && c.id != cur.id) onSwitch(c)
                panel = ""; ctl = false; showBar()
            }
        }
    }
    // Boutons : « Channels » juste sous le score, les autres de chaque côté (à gauche, au milieu, à droite).
    // Pause seulement si elle tient (timeshift lancé ou chaîne avec replay) ; « Stop timeshift » au bout, loin du pouce.
    val tsAct = !shift.replay && Tshift.active
    val pauseB = "pause" to (if (shift.paused) "Play" else "Pause")
    // Simple pause (⏯ sans timeshift) : Play prend la place du milieu, le temps de reprendre.
    val midB = if (shift.paused && !shift.replay && !tsAct) pauseB else if (m != null) "chan" to "Channels" else null
    val leftB = listOfNotNull(if (tsAct) pauseB else null, "others" to "Other matches")
    val rightB = if (tsAct) listOf("now" to "Now \u203A", "ts" to "Stop")
        else if (shift.replay) listOfNotNull(pauseB, if (late) "now" to "Now \u203A" else null)
        else listOf("ts" to "Timeshift")
    val btns = leftB + listOfNotNull(midB) + rightB
    // Bouton disparu : celui du milieu.
    val lit = if (btns.any { it.first == btn }) btn else (midB ?: btns.first()).first
    fun press() {
        when (lit) {
            "pause" -> { shift.toggle(); showBar() }
            "chan" -> { opts = emptyList(); vers = emptyList(); ready = false; panel = "watch" }
            // Aucun autre match : un court message au-dessus du score, sans panneau.
            "others" -> if (leftL.isEmpty()) { noOther++; showBar() } else { noOther = 0; sel = 0; panel = "live" }
            "now" -> { shift.goLive(); shift.touch = System.currentTimeMillis(); showBar() }
            // Le bouton éclairé devient Channels : un deuxième OK n'arrête pas le timeshift qu'on vient de lancer.
            "ts" -> { btn = "chan"; if (Tshift.active) shift.end() else shift.start(); showBar() }
        }
    }
    BackHandler {
        if (panel == "vers") { panel = "watch"; sel = opts.size }
        else if (panel.isNotEmpty()) { panel = ""; showBar() }
        // Bandeau du match affiché : Retour le cache d'abord (comme Netflix / Apple TV) ; le suivant revient à Football.
        else if (bar && (fx != null || ctl)) bar = false
        else { SportsMem.backTo = m?.key ?: SportsMem.watching; onBack() }
    }
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(50); try { fr.requestFocus() } catch (e: Exception) { } }
    val okFired = remember { booleanArrayOf(true) }
    // Ligne de temps à l'écran : pause, retard, juste après ⏯ ⏪ ⏩, ou choisie avec Haut.
    val lineOn = shift.paused || late || (shift.engaged && tNow - shift.touch < 6000L) || onLine
    // Boutons à l'écran : les flèches et OK leur sont destinées.
    val ctlOn = ctl && bar && panel.isEmpty()

    Box(
        Modifier.fillMaxSize().focusRequester(fr)
            .onPreviewKeyEvent { ev ->
                val down = ev.type == KeyEventType.KeyDown
                val code = ev.nativeKeyEvent.keyCode
                when (ev.key) {
                    Key.DirectionUp, Key.DirectionDown -> {
                        if (down) {
                            val n = if (panel == "live") leftL.size else 0      // cartes : Gauche / Droite seulement
                            if (panel.isEmpty()) {
                                if (ev.nativeKeyEvent.repeatCount == 0) {
                                    if (!ctlOn) openCtl()
                                    // Haut : la ligne de temps ; Bas : retour aux boutons (et aux buteurs).
                                    else if (ev.key == Key.DirectionUp) { noOther = 0; if (shift.can) zone = "line" else shift.msg = true; showBar() }
                                    else { if (onLine) shift.touch = 0L; zone = "btn"; showBar() }
                                }
                            }
                            else if (n > 0) sel = (sel + if (ev.key == Key.DirectionDown) 1 else -1).coerceIn(0, n - 1)
                        }
                        true
                    }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        if (down && ev.nativeKeyEvent.repeatCount == 0) {
                            // OK fait ce qui est éclairé. Rien à l'écran : il montre les boutons (en pause : il reprend la lecture).
                            if (panel.isNotEmpty()) choose()
                            else if (!ctlOn) { if (shift.paused) { shift.toggle(); showBar() } else openCtl() }
                            else if (onLine) { shift.toggle(); showBar() }
                            else press()
                        }
                        true
                    }
                    Key.DirectionLeft -> {
                        if (panel.isEmpty()) { if (down) {
                            val rep = ev.nativeKeyEvent.repeatCount
                            if (!ctlOn) { if (rep == 0) openCtl() }
                            else if (onLine) { shift.key(-1, rep); showBar() }
                            else { if (rep % 4 == 0) btns.getOrNull(btns.indexOfFirst { it.first == lit } - 1)?.let { btn = it.first }; showBar() }
                        } }
                        else if (strip) {
                            val end = (if (panel == "vers") verCount else watchRows) - 1
                            if (!(if (panel == "vers") verBar else chanBar).key(ev, sel, end) { } && down) sel = (sel - 1).coerceIn(0, end.coerceAtLeast(0))
                        }
                        true
                    }
                    Key.DirectionRight -> {
                        if (panel.isEmpty()) { if (down) {
                            val rep = ev.nativeKeyEvent.repeatCount
                            if (!ctlOn) { if (rep == 0) openCtl() }
                            else if (onLine) { shift.key(1, rep); showBar() }
                            else { if (rep % 4 == 0) btns.getOrNull(btns.indexOfFirst { it.first == lit } + 1)?.let { btn = it.first }; showBar() }
                        } }
                        else if (strip) {
                            val end = (if (panel == "vers") verCount else watchRows) - 1
                            if (!(if (panel == "vers") verBar else chanBar).key(ev, sel, end) { } && down) sel = (sel + 1).coerceIn(0, end.coerceAtLeast(0))
                        }
                        else if (down && panel == "live") { panel = ""; showBar() }
                        true
                    }
                    else -> when {
                        // Pas de zapping dans le lecteur d'un match : chiffres et Chaîne +/− ignorés.
                        code in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9 ||
                            code in android.view.KeyEvent.KEYCODE_NUMPAD_0..android.view.KeyEvent.KEYCODE_NUMPAD_9 ||
                            code == android.view.KeyEvent.KEYCODE_CHANNEL_UP || code == android.view.KeyEvent.KEYCODE_CHANNEL_DOWN -> true
                        // Touche réglée sur « Guide » (Settings › Remote control) : ouvre le guide (quitte le lecteur du match).
                        else -> KeyMap.handle(ctx, ev, { a, r -> when (a) {
                            "guide" -> onGuide()
                            "pause" -> if (panel.isEmpty()) { shift.toggle(); openLine() }
                            "seek_back", "seek_fwd" -> if (panel.isEmpty()) { shift.key(if (a == "seek_back") -1 else 1, r); openLine() }
                            else -> {}
                        } }, { }, okFired) ?: when (ev.key) {
                            // ⏯ : pause / lecture ; ⏪ ⏩ : retour en arrière, avance.
                            Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> {
                                if (down && ev.nativeKeyEvent.repeatCount == 0 && panel.isEmpty()) {
                                    val act = when (ev.key) { Key.MediaPlay -> shift.paused; Key.MediaPause -> !shift.paused; else -> true }
                                    if (act) shift.toggle()
                                    openLine()
                                }
                                true
                            }
                            Key.MediaRewind, Key.MediaFastForward -> {
                                if (down && panel.isEmpty()) { shift.key(if (ev.key == Key.MediaRewind) -1 else 1, ev.nativeKeyEvent.repeatCount); openLine() }
                                true
                            }
                            else -> false
                        }
                    }
                }
            }
            .focusable()
    ) {
        // Bandeau du match (en bas).
        androidx.compose.animation.AnimatedVisibility(
            visible = bar && panel != "live" && (fx != null || ctl),
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut()
        ) {
            val foot: @Composable () -> Unit = {
                // Boutons, chaînes ou versions : au même endroit, avec un court fondu.
                androidx.compose.animation.Crossfade(if (strip) panel else "", animationSpec = androidx.compose.animation.core.tween(150), label = "foot") { p ->
                    if (p.isEmpty()) MatchButtons(btns, if (ctl && !onLine) lit else "", ctl)
                    else PillStrip(if (p == "vers") verSt else chanSt) {
                        if (p == "watch") {
                            if (!ready) item(key = "#wait") { Text(tr("Searching\u2026"), color = Th.text.copy(alpha = 0.72f), fontSize = 15.sp, maxLines = 1, modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) }
                            val pc = parentOfCur()
                            itemsIndexed(opts, key = { _, c -> c.id }) { i, c ->
                                val playing = c.id == cur.id || pc == c.id
                                StripTab(c, niceName(c.name), playing, i == sel)
                            }
                            if (verCount > 0) item(key = "#vers") { StripTab(null, tr("Other versions"), false, sel == opts.size, "$verCount \u203A") }
                        } else {
                            var k = 0
                            for ((parent, vl) in vers) for (v in vl) {
                                val idx = k++
                                item(key = "v${parent.id}_${v.id}") {
                                    // Lecture : la version retenue de la chaîne (la chaîne elle-même = flux d'origine).
                                    val orig = v.id == parent.id
                                    val used = cfg.ov[parent.id]?.src ?: 0
                                    val playing = if (orig) false else (cur.id == parent.id && used == v.id) || v.id == cur.id
                                    val nm = niceName(if (orig) parent.name else v.name)
                                    // Un complément seulement pour le flux d'origine, ou si deux versions portent exactement le même nom.
                                    val more = if (orig) tr("Original") else if (verFlat.count { niceName(it.name) == nm } > 1) v.cat.replace(RX_EU, "") else ""
                                    StripTab(v, nm, playing, idx == sel, more)
                                }
                            }
                        }
                    }
                }
            }
            // Pas de match trouvé pour cette chaîne : les boutons seuls.
            if (fx == null) Box(Modifier.fillMaxWidth().background(Fade.bottom()).padding(top = 100.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (noOther > 0) Text(tr(note), color = Th.w, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    foot()
                }
            }
            else {
                // La ligne prend la place des buteurs : la barre ne bouge pas.
                val pr = (m?.chans.orEmpty() + SportsMem.reairs.firstOrNull { it.key == m?.key }?.chans.orEmpty())
                    .filter { it.first.id == cur.id }.map { it.second }.firstOrNull { it.start <= tNow && tNow < it.stop }
                val from = if (shift.local) Tshift.first() else if (shift.replay) minOf(pr?.start ?: (tNow - 7200000L), if (tPos > 0L) tPos else tNow) else 0L
                val to = if (shift.local) tNow else if (shift.replay) (pr?.stop ?: tNow) else 0L
                val ln: @Composable (Modifier) -> Unit = { md -> MatchLine(from, to, tNow, if (tPos > 0L) tPos else tNow, shift.paused, note, md, onLine) }
                MatchBar(fx, live, clock, if (hideSc || noSpoil) emptyList() else goals, cur, hideSc, noSpoil, if (lineOn || note.isNotEmpty()) ln else null, foot)
            }
        }
        // Barre cachée : la pastille rappelle la pause ou le retard.
        if ((late || shift.paused) && !(bar && panel != "live" && fx != null)) MatchShiftPill(tNow - tPos, shift.paused, Modifier.align(Alignment.TopEnd))
        // Autres matchs : même style que « Recent » du lecteur (fondu noir sur le côté, liste dans une carte arrondie qui glisse).
        val leftP = remember { androidx.compose.animation.core.Animatable(0f) }
        LaunchedEffect(panel == "live") { leftP.animateTo(if (panel == "live") 1f else 0f, androidx.compose.animation.core.tween(220, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
        // Autres matchs en direct (à gauche).
        if (leftP.value > 0.01f) SidePanel(leftP.value, false) {
            PanelHead(if (isRe) "Re-airing now" else "Live now", "")
            if (leftL.isEmpty()) Text(tr(if (isRe) "No other re-airing on now" else "No other live match on your channels"), color = Th.sub, fontSize = 13.sp, modifier = Modifier.padding(start = 10.dp, bottom = 6.dp))
            else androidx.compose.foundation.lazy.LazyColumn(state = listState, modifier = Modifier.height(leftRowH * leftL.size.coerceAtMost(visL).coerceAtLeast(1))) {
                itemsIndexed(leftL, key = { _, x -> x.key }) { i, x ->
                    val xl = isLive(x.fx, clock)
                    // Rediffusion : « FT », score final (caché si « Hide scores of re-airings ») et la chaîne qui la passe.
                    val showSc = (xl && !(noSpoil && x.key == m?.key)) || (isRe && !FootPrefs.hideRe)   // match regardé en retard : pas de score
                    // Lignes de texte plus serrées (16 sp au lieu de 24) : la rangée débordait, le bas (chaîne, barre) était coupé.
                    CompositionLocalProvider(androidx.compose.material3.LocalTextStyle provides androidx.compose.material3.LocalTextStyle.current.copy(lineHeight = 16.sp)) {
                    PlayerRow(i == sel, leftRowH) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (x.fx.emblem.isNotBlank()) { LeagueLogo(x.fx.emblem, 13.dp); Spacer(Modifier.width(5.dp)) }
                            Text((if (fav(x)) "\u2605 " else "") + tr(x.fx.comp), color = Th.w.copy(alpha = 0.6f), fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (x.key == m?.key) Text("\u25B6 ", color = Th.w.copy(alpha = 0.8f), fontSize = 11.sp)
                            if (xl) { LiveDot(6.dp); Spacer(Modifier.width(4.dp)); MinuteTxt(minuteLabel(x.fx, clock), Th.w, 11.sp, FontWeight.Bold) }
                            else if (isRe) Text(tr("FT"), color = Th.w, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(2.dp))
                        TeamLine(x.fx.home, Th.w, 13.sp, 18.dp, if (showSc) x.fx.sh else null)
                        Spacer(Modifier.height(1.dp))
                        TeamLine(x.fx.away, Th.w, 13.sp, 18.dp, if (showSc) x.fx.sa else null)
                        if (xl) Bar(matchFrac(x.fx, clock), Modifier.fillMaxWidth().padding(top = 5.dp), 4.dp)
                        // Rediffusion : chaîne qui la passe, temps restant et avancement du programme (heures du guide), comme sur les cartes.
                        // (celle qu'on regarde, sinon celle que OK ouvrira).
                        if (isRe) (airNow(x).firstOrNull { it.first.id == cur.id }
                            ?: airNow(x).sortedWith(compareBy({ if (inCountry(it.first)) 0 else 1 }, { qRank(it.first) })).firstOrNull())?.let { (c, p) ->
                            Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(niceName(c.name) + (if (airNow(x).size > 1) "  +${airNow(x).size - 1}" else ""), color = Th.w.copy(alpha = 0.6f), fontSize = 11.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text(leftTxt(p.stop), color = Th.w.copy(alpha = 0.85f), fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
                            }
                            Bar(fracOf(p, clock), Modifier.fillMaxWidth().padding(top = 2.dp), 3.dp)
                        }
                    }
                    }
                }
            }
        }
    }
}

// Glissement régulier : chaque image affichée compte pour 1/60 s au plus. Avec l'animation du système, une image lente (juste
// après l'appui, quand les cartes sont redessinées) « mangeait » presque tout le trajet : 2 ou 3 images, donc un saut.
// Ne dépend pas non plus de la vitesse des animations réglée dans les options pour développeurs.
private suspend fun androidx.compose.foundation.gestures.ScrollableState.glideBy(dist: Float, ms: Float) = scroll {
    var last = withFrameNanos { it }
    var t = 0f
    var done = 0f
    while (t < ms) {
        val n = withFrameNanos { it }
        t += ((n - last) / 1_000_000f).coerceIn(0f, 17f)
        last = n
        val x = (t / ms).coerceAtMost(1f)
        val at = dist * (1f - (1f - x) * (1f - x))   // part tout de suite, ralentit à l'arrivée
        scrollBy(at - done)
        done = at
    }
}

// Rangée qui sort par le haut (ou qui en arrive) : elle se fond au lieu de défiler coupée. On ne voit plus passer le bas de
// l'ancienne carte (heure, chaînes) entre le grand match et la nouvelle rangée.
// En descendant (down) : la rangée quittée disparaît dès qu'elle commence à bouger (en 2 ou 3 images), sinon sa dernière ligne
// (nom de la chaîne) restait visible en passant ; sizes[0] = hauteur du titre, donc la place d'une rangée au repos.
private fun Modifier.topFade(st: androidx.compose.foundation.lazy.LazyListState, key: String, down: BooleanArray? = null, sizes: IntArray? = null, bar: BarGlide? = null): Modifier = this.graphicsLayer {
    val v = st.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
    alpha = if (v == null || v.size == 0) 1f
        // Appui simple vers le bas : la rangée quittée (et son titre) disparaît dès la 1re image, comme l'accueil : plus d'éclair.
        else if (down?.get(0) == true && bar?.holding != true) (if (v.offset < (sizes?.get(0) ?: 0)) 0f else 1f)
        else if (down?.get(0) == true && sizes != null) (1f - (sizes[0] - v.offset) / (v.size * 0.22f)).coerceIn(0f, 1f)
        else if (v.offset >= 0) 1f
        else (1f + v.offset / (v.size * (if (bar?.holding == true) 0.9f else 0.35f))).coerceIn(0f, 1f)   // en montant : invisible tant que seul le bas de ses cartes dépasse
}

// Liste dont le défilement est géré par l'app : quand une carte est choisie, le système faisait d'abord défiler la liste
// juste assez pour la montrer (sans le titre de sa rangée), puis l'app la mettait à sa place : deux mouvements.
// Ici on lui répond que la carte est déjà visible (un point en haut de la liste) : seul le défilement de l'app reste.
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Modifier.ownScroll(list: Array<androidx.compose.ui.layout.LayoutCoordinates?>): Modifier {
    val me = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    val resp = remember(list) {
        object : androidx.compose.foundation.relocation.BringIntoViewResponder {
            override fun calculateRectForParent(localRect: androidx.compose.ui.geometry.Rect): androidx.compose.ui.geometry.Rect {
                val a = me[0]; val b = list[0]
                if (a == null || b == null || !a.isAttached || !b.isAttached) return localRect
                val o = a.localPositionOf(b, androidx.compose.ui.geometry.Offset(2f, 2f))
                return androidx.compose.ui.geometry.Rect(o, androidx.compose.ui.geometry.Size(1f, 1f))
            }
            override suspend fun bringChildIntoView(localRect: () -> androidx.compose.ui.geometry.Rect?) {}
        }
    }
    return this.onPlaced { me[0] = it }.then(Modifier.bringIntoViewResponder(resp))
}

// Panneau latéral du lecteur, comme « Recent » : fondu noir depuis le bord, carte arrondie centrée en hauteur, glisse en 0,22 s.
@Composable
private fun SidePanel(p: Float, right: Boolean, content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sgn = if (right) 1f else -1f
        Box(
            Modifier.align(if (right) Alignment.CenterEnd else Alignment.CenterStart).width(560.dp).fillMaxHeight()
                .graphicsLayer { translationX = sgn * (1f - p) * size.width; alpha = p.coerceIn(0f, 1f) }
                .background(if (right) Fade.right() else Fade.left())
        )
        Column(
            Modifier.align(if (right) Alignment.CenterEnd else Alignment.CenterStart)
                .padding(start = if (right) 0.dp else 24.dp, end = if (right) 24.dp else 0.dp)
                .graphicsLayer { translationX = sgn * (1f - p) * 480.dp.toPx() }
                .width(340.dp).heightIn(max = maxHeight - 64.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(if (Th.deep) BIG_TILE else Th.night(204))
                .softEdge(RoundedCornerShape(22.dp), Th.edge(0.10f)).neonEdge(RoundedCornerShape(22.dp))
                // Éclat du bord comme la barre du match : coin haut gauche, et plus discret en bas à droite (réglage « Selection shine »).
                .then(if (Th.shine) Modifier.shine(RoundedCornerShape(22.dp), 1f, width = 1.5.dp, glow = false).drawWithContent {
                    drawContent()
                    rotate(180f) { drawGlint(RoundedCornerShape(22.dp), 0.55f, 1.5.dp.toPx(), false) }
                } else Modifier)
                .padding(top = 14.dp, start = 12.dp, end = 12.dp, bottom = 10.dp),
            content = content
        )
    }
}

@Composable
private fun PanelHead(title: String, sub: String) {
    Column(Modifier.padding(start = 10.dp, bottom = 8.dp)) {
        Text(tr(title), color = Th.w, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        if (sub.isNotEmpty()) Text(sub, color = Th.w.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// Ligne d'un panneau du lecteur : sélection comme « Recent » (cadre à la couleur du thème + légère lueur).
@Composable
private fun PlayerRow(on: Boolean, fixedH: androidx.compose.ui.unit.Dp? = null, line: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val fc = if (Th.solidFocus) Th.focusBg else Th.sel
    Column(
        Modifier.then(if (fixedH != null) Modifier.height(fixedH) else Modifier)
            // Fine ligne de séparation sous la ligne (comme dans le hub Football), cachée sous la ligne sélectionnée.
            .then(if (line && !on) Modifier.drawBehind {
                drawLine(Th.w.copy(alpha = 0.10f), androidx.compose.ui.geometry.Offset(10.dp.toPx(), size.height - 0.5.dp.toPx()),
                    androidx.compose.ui.geometry.Offset(size.width - 10.dp.toPx(), size.height - 0.5.dp.toPx()), 1.dp.toPx())
            } else Modifier)
            .padding(bottom = 4.dp).fillMaxWidth()
            .then(if (on && !Th.atelier) Modifier.drawBehind {
                for (k in 1..5) {
                    val d = k * 1.3.dp.toPx()
                    drawRoundRect(
                        fc.copy(alpha = 0.16f * (1f - k / 6f)),
                        topLeft = androidx.compose.ui.geometry.Offset(-d, -d),
                        size = androidx.compose.ui.geometry.Size(size.width + 2 * d, size.height + 2 * d),
                        cornerRadius = cornerR(12.dp.toPx() + d),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(1.3.dp.toPx())
                    )
                }
            } else Modifier)
            .then(if (on && Th.atelier) Modifier.artRow(RoundedCornerShape(12.dp, -3)) else Modifier.border(2.5.dp, if (on) fc else Color.Transparent, RoundedCornerShape(12.dp))).padding(3.dp)
            .clip(RoundedCornerShape(9.dp)).background(if (on && !Th.atelier) Th.wash(fc, 0.14f) else Color.Transparent)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        content = content
    )
}

// Bandeau du match : compétition, minute, écussons, score, buteurs, chaîne regardée.
@Composable
private fun MatchBar(fx: Fixture, live: Boolean, now: Long, goals: List<Goal>, ch: Channel, hide: Boolean = false, wait: Boolean = false, line: (@Composable (Modifier) -> Unit)? = null, foot: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxWidth()
            .background(Fade.bottom())
            .padding(top = 140.dp)
    ) { MatchTile(fx, live, now, goals, ch, hide, wait, line); foot() }
}

// Barre de verre sous le score (celle du guide et du replay), sur un fond sombre : elle est posée sur la vidéo.
// Hauteur toujours réservée : la barre du match ne bouge pas.
@Composable
private fun FootPill(fadeStart: Boolean = false, fadeEnd: Boolean = false, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().height(56.dp).padding(top = 6.dp, bottom = 8.dp), contentAlignment = Alignment.Center) {
        PillBar(Modifier.widthIn(max = 850.dp).clip(RoundedCornerShape(13.dp)).background(BIG_TILE), fadeStart, fadeEnd, content)
    }
}

// Boutons : tous de la même largeur, donc « Channels » est juste sous le score (autant de boutons de chaque côté).
@Composable
private fun MatchButtons(list: List<Pair<String, String>>, lit: String, show: Boolean) {
    if (!show) Spacer(Modifier.fillMaxWidth().height(56.dp))
    else FootPill {
        Row(verticalAlignment = Alignment.CenterVertically) {
            for (b in list) PillTab(tr(b.second), false, b.first == lit, Modifier.width(126.dp), hPad = 6.dp, follows = false)
        }
    }
}

// Chaînes ou versions dans la même barre : elle glisse, avec un fondu au bord quand il en reste à voir.
@Composable
private fun PillStrip(st: androidx.compose.foundation.lazy.LazyListState, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    FootPill(st.canScrollBackward, st.canScrollForward) {
        LazyRow(state = st, verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

// « EU- DE SKY SPORTS » -> « DE SKY SPORTS » : le pays suffit (seulement devant un séparateur : « Eurosport » ne change pas).
private val RX_EU = Regex("^\\s*EU\\s*[-|:/\u2013]+\\s*", RegexOption.IGNORE_CASE)

// Une chaîne : son logo et son nom entier. Trait doré = celle qui joue ; pastille pleine = la choisie.
// Largeur calculée avec le nom en gras : la rangée, centrée, ne tremble pas quand la sélection avance.
@Composable
private fun StripTab(c: Channel?, name: String, playing: Boolean, on: Boolean, more: String = "") {
    val tm = androidx.compose.ui.text.rememberTextMeasurer()
    val base = androidx.compose.material3.LocalTextStyle.current
    val px = remember(name, more, base) {
        val a = tm.measure(name, base.merge(androidx.compose.ui.text.TextStyle(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)), softWrap = false, maxLines = 1).size.width
        val b = if (more.isEmpty()) 0 else tm.measure("  $more", base.merge(androidx.compose.ui.text.TextStyle(fontSize = 14.sp)), softWrap = false, maxLines = 1).size.width
        a + b
    }
    val icon = c?.icon.orEmpty()
    val w = with(androidx.compose.ui.platform.LocalDensity.current) { px.toDp() } + 26.dp + (if (icon.isNotBlank()) 35.dp else 0.dp)
    PillTab(name, playing, on, Modifier.width(w), icon = icon, invert = c?.invert == true, hPad = 12.dp, suffix = more, follows = false)
}

@Composable
private fun MatchTile(fx: Fixture, live: Boolean, now: Long, goals: List<Goal>, ch: Channel, hide: Boolean = false, wait: Boolean = false, line: (@Composable (Modifier) -> Unit)? = null) {
    // Une entrée par buteur : « Barnes 34', 51' ». Nom de famille seul (l'initiale reste si deux buteurs portent le même nom) ;
    // espaces insécables : un nom n'est jamais séparé de sa minute.
    fun scorers(t: Team): List<String> {
        val by = goals.filter { it.teamId == t.id && it.player.isNotBlank() }.groupBy { it.player }
        val twins = by.keys.groupBy { surname(it) }.filter { it.value.size > 1 }.keys
        return by.entries.map { (p, gs) ->
            val n = surname(p).let { if (it in twins) p else it }
            (n + " " + gs.joinToString(", ") { g -> g.minute + (if (g.pen) " (pen)" else "") + (if (g.og) " " + tr("(og)") else "") }).replace(' ', '\u00a0')
        }
    }
    val played = live || (now > fx.kick && fx.sh != null)
    val hc = teamColor(fx.home) ?: Th.w.copy(alpha = 0.55f)
    val ac = teamColor(fx.away) ?: Th.w.copy(alpha = 0.55f)
    val tileH = 54.dp
    val pillW = 270.dp
    val sh = fitScorers(if (hide) emptyList() else scorers(fx.home), pillW - 26.dp)
    val sa = fitScorers(if (hide) emptyList() else scorers(fx.away), pillW - 26.dp)
    val sideW = 84.dp
    val scoreW = 120.dp
    val gap = 3.dp
    val totalW = sideW * 2 + gap * 2 + pillW * 2 + scoreW
    // Tuiles de verre (comme les habillages TV) : même fond que les autres panneaux, reflet en haut.
    fun Modifier.tile(shape: androidx.compose.ui.graphics.Shape) = this.clip(shape).background(BIG_TILE)
        .then(if (Th.shine) Modifier.shine(shape, 1f, width = 1.5.dp, glow = false) else Modifier)
        .softEdge(shape, Th.edge(0.16f))
    // Le bas de la barre est fixe : les buteurs sont au-dessus et prennent leur place vers le haut (une ou deux lignes),
    // chaque équipe de son côté ; la barre ne bouge jamais.
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        // Pause ou retard : la ligne de temps remplace les buteurs, à la même hauteur.
        // Elle commence au coin haut gauche de la barre, qui est en biais (même calcul que Bevel).
        if (line != null) line(Modifier.width(pillW * 2 + scoreW).padding(start = tileH * 0.36f))
        else Row(Modifier.width(totalW).height(40.dp), verticalAlignment = Alignment.Bottom) {
            Spacer(Modifier.width(sideW + gap))
            Box(Modifier.width(pillW), contentAlignment = Alignment.BottomEnd) { if (sh.first.isNotEmpty()) ScorerLine(sh.first, sh.second, home = true) }
            Spacer(Modifier.width(scoreW))
            Box(Modifier.width(pillW), contentAlignment = Alignment.BottomStart) { if (sa.first.isNotEmpty()) ScorerLine(sa.first, sa.second, home = false) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Tuile compétition : le logo seul, centré dans la partie visible de la tuile (biseau à droite).
            Box(Modifier.size(sideW, tileH - 6.dp).tile(Bevel(right = true)).padding(end = 9.dp), contentAlignment = Alignment.Center) {
                if (fx.emblem.isNotBlank()) LeagueLogo(fx.emblem, 30.dp)
            }
            Spacer(Modifier.width(gap))
            // Équipe à domicile : nom, écusson ; fin trait de sa couleur en bas.
            Box {
            Box(Modifier.size(pillW, tileH).tile(Bevel(left = true))) {
                Row(Modifier.fillMaxSize().padding(start = 26.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(fx.home.short.uppercase(), color = Th.text, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(12.dp))
                    Crest(fx.home.crest, Modifier.size(34.dp), edge = 1.2.dp)
                }
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp).background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.Transparent, hc))))
            }
            }
            // Score : deux moitiés éclairées aux couleurs des équipes.
            Box(
                Modifier.size(scoreW, tileH + 8.dp).tile(RoundedCornerShape(12.dp))
                    .background(androidx.compose.ui.graphics.Brush.horizontalGradient(0f to hc.copy(alpha = 0.22f), 0.5f to Color.Transparent, 1f to ac.copy(alpha = 0.22f))),
                contentAlignment = Alignment.Center
            ) {
                if (hide || !played || wait) Text(if (hide) tr("FT") else if (played) "\u2013" else "vs", color = Th.text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    if (Th.atelier) {
                        ChalkNum("${fx.sh ?: 0}", 28.dp)
                        ChalkNum("-", 24.dp, Modifier.padding(horizontal = 9.dp), c = Color.White.copy(alpha = 0.55f))
                        ChalkNum("${fx.sa ?: 0}", 28.dp)
                    } else {
                    TurnNum(fx.sh ?: 0, fx.home.id, Th.text, 30.sp, FontWeight.ExtraBold)
                    Text("  /  ", color = Th.w.copy(alpha = 0.35f), fontSize = 22.sp)
                    TurnNum(fx.sa ?: 0, fx.away.id, Th.text, 30.sp, FontWeight.ExtraBold)
                    }
                }
            }
            // Équipe à l'extérieur : écusson, nom.
            Box(Modifier.size(pillW, tileH).tile(Bevel(right = true))) {
                Row(Modifier.fillMaxSize().padding(start = 12.dp, end = 26.dp), verticalAlignment = Alignment.CenterVertically) {
                    Crest(fx.away.crest, Modifier.size(34.dp), edge = 1.2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(fx.away.short.uppercase(), color = Th.text, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp).background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(ac, Color.Transparent))))
            }
            Spacer(Modifier.width(gap))
            // Tuile chaîne : son logo (son nom s'il n'en a pas).
            Box(Modifier.size(sideW, tileH - 6.dp).tile(Bevel(left = true)).padding(start = 16.dp, end = 8.dp), contentAlignment = Alignment.Center) {
                if (ch.icon.isNotBlank()) AsyncImage(model = ch.icon, contentDescription = null, colorFilter = invFilter(ch.invert),
                    contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().height(28.dp))
                else Text(niceName(ch.name), color = Th.sub, fontSize = 10.sp, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

// « H. Barnes » -> « Barnes » ; un nom sans initiale (« Joelinton ») ne change pas.
private val RX_INITIAL = Regex("^(\\p{L}{1,2}\\.[ -]?)+")
private fun surname(p: String): String = RX_INITIAL.replace(p.trim(), "").ifBlank { p.trim() }

// Point en bout de première ligne : enlevé, le retour à la ligne sépare déjà les noms (à gauche, il décalait les minutes).
internal fun dropEndDot(t: String, cut: Int): String {
    val a = t.take(cut).trimEnd()
    return if (a.endsWith("\u00a0\u00b7")) a.dropLast(2) + "\n" + t.drop(cut).trimStart() else t
}

// Texte des buteurs qui tient dans la pastille, et vrai s'il lui faut deux lignes. Une ligne si possible, sinon deux ;
// si même deux ne suffisent pas, les derniers sont comptés (« +2 ») au lieu d'être coupés.
@Composable
private fun fitScorers(l: List<String>, w: androidx.compose.ui.unit.Dp): Pair<String, Boolean> {
    val tm = androidx.compose.ui.text.rememberTextMeasurer()
    val st = androidx.compose.material3.LocalTextStyle.current.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium)
    val dens = androidx.compose.ui.platform.LocalDensity.current
    return remember(l, w, st, dens) {
        // Le point reste avec le nom qui le précède : une ligne ne commence jamais par « · ».
        fun join(n: Int) = l.take(n).joinToString("\u00a0\u00b7 ") + (if (n < l.size) " +${l.size - n}" else "")
        fun fits(t: String, wd: androidx.compose.ui.unit.Dp, lines: Int) = !tm.measure(
            t, style = st, maxLines = lines, constraints = androidx.compose.ui.unit.Constraints(maxWidth = with(dens) { wd.roundToPx() })
        ).hasVisualOverflow
        if (l.isEmpty()) Pair("", false)
        else if (fits(join(l.size), w, 1)) Pair(join(l.size), false)
        else {
            val t = join((l.size downTo 1).firstOrNull { fits(join(it), w, 2) } ?: 1)
            val m = tm.measure(t, style = st, maxLines = 2, constraints = androidx.compose.ui.unit.Constraints(maxWidth = with(dens) { w.roundToPx() }))
            Pair(if (m.lineCount > 1) dropEndDot(t, m.getLineEnd(0)) else t, true)
        }
    }
}

@Composable
private fun ScorerLine(txt: String, two: Boolean, home: Boolean) {
    // Sans cadre ni ballon : deux cadres suivaient chacun leur texte et n'avaient jamais la même taille (et 3 - 0 laissait un côté vide).
    // Penché vers le score, comme les noms des équipes ; ombre douce : lisible sur la pelouse.
    Text(
        txt, color = Th.w, fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = if (two) 16.sp else 20.sp, maxLines = if (two) 2 else 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = if (home) androidx.compose.ui.text.style.TextAlign.End else androidx.compose.ui.text.style.TextAlign.Start,
        style = androidx.compose.material3.LocalTextStyle.current.copy(
            shadow = androidx.compose.ui.graphics.Shadow((if (Th.white) Color.White else Color.Black).copy(alpha = 0.9f), androidx.compose.ui.geometry.Offset(0f, 1f), 8f)
        ),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
    )
}

// Forme à bords biseautés (gauche et/ou droite) ; les angles droits sont légèrement arrondis.
private class Bevel(val left: Boolean = false, val right: Boolean = false) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density): androidx.compose.ui.graphics.Outline {
        val k = size.height * 0.36f
        val r = with(density) { 6.dp.toPx() }
        val w = size.width; val h = size.height
        val p = androidx.compose.ui.graphics.Path()
        if (left) p.moveTo(k, 0f) else { p.moveTo(0f, r); p.quadraticBezierTo(0f, 0f, r, 0f) }
        if (right) p.lineTo(w, 0f) else { p.lineTo(w - r, 0f); p.quadraticBezierTo(w, 0f, w, r) }
        if (right) p.lineTo(w - k, h) else { p.lineTo(w, h - r); p.quadraticBezierTo(w, h, w - r, h) }
        if (left) p.lineTo(0f, h) else { p.lineTo(r, h); p.quadraticBezierTo(0f, h, 0f, h - r) }
        p.close()
        return androidx.compose.ui.graphics.Outline.Generic(p)
    }
}

// Logo d'une compétition : version « dark » d'ESPN telle quelle ; logo normal (« #w ») dessiné en blanc.
// dark = sur une pastille claire (thème Contraste élevé, pastille du focus) : logo en sombre.
@Composable
fun LeagueLogo(url: String, size: androidx.compose.ui.unit.Dp, dark: Boolean = false, lit: Boolean = false) {
    val w = url.endsWith("#w")
    // White : le logo normal, dessiné pour un fond clair ; lit = posé sur la pastille sombre du focus : la version pour fond sombre.
    val pale = Th.white && !lit
    val cf = if (dark) androidx.compose.ui.graphics.ColorFilter.tint(Th.focusText)
        else if (w && !pale) androidx.compose.ui.graphics.ColorFilter.tint(Color.White) else null
    val u = url.removeSuffix("#w").let { if (pale) it.replace("/500-dark/", "/500/") else it }
    AsyncImage(model = u, contentDescription = null, colorFilter = cf, modifier = Modifier.size(size), contentScale = ContentScale.Fit)
}
