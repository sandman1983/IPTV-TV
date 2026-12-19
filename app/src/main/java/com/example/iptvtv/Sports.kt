package com.example.iptvtv

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import kotlinx.coroutines.delay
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

class Team(val name: String, val short: String, val crest: String)

class Fixture(
    val id: Long, val kick: Long, val status: String, val comp: String, val emblem: String,
    val home: Team, val away: Team, val sh: Int?, val sa: Int?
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
            out.add(Fixture(m.optLong("id"), kick, m.optString("status"), compName(comp?.optString("name").orEmpty()), comp?.optString("emblem").orEmpty(), h, aw, num("home"), num("away")))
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

// Derniers matchs affichés : l'écran se rouvre tout de suite dessus, puis se met à jour.
object SportsMem { var matches: List<Match>? = null; var key: Any? = null }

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

private fun isLive(f: Fixture, now: Long): Boolean =
    f.status == "IN_PLAY" || f.status == "PAUSED" || f.status == "LIVE" ||
        ((f.status == "SCHEDULED" || f.status == "TIMED") && now >= f.kick && now < f.kick + 115 * 60000L)

private fun isGone(f: Fixture): Boolean = f.status in setOf("FINISHED", "AWARDED", "POSTPONED", "CANCELLED", "SUSPENDED")

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SportsScreen(
    chans: List<Channel>, epg: Epg, recs: List<Rec>, cfg: Cfg,
    onPlay: (Channel) -> Unit, onDvr: (Channel, Prog, String) -> Unit, onBack: () -> Unit
) {
    val ctx = LocalContext.current
    var clock by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30000); clock = System.currentTimeMillis() } }
    var fixtures by remember { mutableStateOf<List<Fixture>?>(FootballData.list.takeIf { it.isNotEmpty() }) }
    var err by remember { mutableStateOf("") }
    // Résultats : au début, puis toutes les 3 min pendant un match, sinon toutes les 15 min.
    LaunchedEffect(Unit) {
        // À l'entrée : la dernière liste s'affiche tout de suite, et elle est rechargée si elle a plus d'une minute.
        var first = true
        while (true) {
            val l = FootballData.load(ctx, if (first) 60_000L else 180_000L)
            first = false
            fixtures = l; err = FootballData.err
            val now = System.currentTimeMillis()
            delay(if (l.any { isLive(it, now) }) 180_000L else 900_000L)
            FootballData.load(ctx, 0L)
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
    val all = matches.orEmpty().filter { !isGone(it.fx) && (it.fx.kick > clock - 3 * 3600000L) }
    val comps = remember(all) { all.groupingBy { it.fx.comp }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }
    val shownM = if (filter.isEmpty()) all else all.filter { it.fx.comp == filter }
    // En direct : matchs diffusés sur vos chaînes d'abord.
    val live = shownM.filter { isLive(it.fx, clock) }.sortedBy { if (it.chans.isEmpty()) 1 else 0 }
    val dayEnd = remember(clock / 3600000L) { Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis }
    val today = shownM.filter { !isLive(it.fx, clock) && it.fx.kick > clock && it.fx.kick < dayEnd }
    val tomorrow = shownM.filter { !isLive(it.fx, clock) && it.fx.kick >= dayEnd && it.fx.kick < dayEnd + 86400000L }
    val remIds = remember(recs) { recs.filter { it.kind == "rem" }.map { it.id }.toHashSet() }
    fun hasRem(m: Match) = m.chans.any { (c, p) -> "${c.id}_${p.start}_rem" in remIds }

    // Sélection : chaque rangée garde sa carte ; en revenant du menu, retour sur la carte quittée.
    val reqs = remember { HashMap<String, FocusRequester>() }
    fun req(k: String) = reqs.getOrPut(k) { FocusRequester() }
    val rowLast = remember { HashMap<String, String>() }
    val last = remember { arrayOf("") }
    val pillReqs = remember { HashMap<String, FocusRequester>() }
    fun pillReq(k: String) = pillReqs.getOrPut(k) { FocusRequester() }
    // Carte quittée seulement si elle est encore affichée (le filtre a pu changer).
    val shownKeys = (live.map { "live" + it.key } + today.map { "today" + it.key } + tomorrow.map { "tomorrow" + it.key })
    fun focusLast(): Boolean = try { val r = reqs[last[0]]; if (r != null && last[0] in shownKeys) { r.requestFocus(); true } else false } catch (e: Exception) { false }
    fun focusFirst(): Boolean = try { val k = shownKeys.firstOrNull(); val r = k?.let { reqs[it] }; if (r != null) { r.requestFocus(); true } else false } catch (e: Exception) { false }
    DisposableEffect(Unit) {
        val f = { focusLast() || try { pillReq(filter).requestFocus(); true } catch (e: Exception) { false } }
        RailNav.returnFocus = f
        onDispose { if (RailNav.returnFocus === f) RailNav.returnFocus = null }
    }
    LaunchedEffect(matches != null) {
        if (matches != null) { delay(150); if (!focusLast()) try { pillReq(filter).requestFocus() } catch (e: Exception) { } }
    }
    BackHandler { if (pick != null) pick = null else RailNav.focusMenu?.invoke() ?: onBack() }

    Box(Modifier.fillMaxSize().background(if (Th.light) Color(0xFFF2F2F2) else Color.Black).background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to Th.header, 0.25f to Th.bgMid, 1f to Th.bgMid))) {
        Column(Modifier.fillMaxSize().padding(start = RAIL_W)) {
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Football", color = Th.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                Spacer(Modifier.width(18.dp))
                // Filtres : Tout + les compétitions qui ont des matchs (le filtre s'applique en s'y posant, comme les onglets).
                val pills = listOf("") + comps
                PillBar(Modifier.weight(1f, fill = false)) {
                    LazyRow(Modifier.focusProperties { enter = { pillReq(filter) } }.focusGroup()
                        .onPreviewKeyEvent { ev ->
                            ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown && (focusLast() || focusFirst())
                        }) {
                        items(pills) { k ->
                            var pf by remember { mutableStateOf(false) }
                            Box(
                                Modifier.focusRequester(pillReq(k))
                                    .onFocusChanged { pf = it.isFocused; if (it.isFocused && filter != k) filter = k }
                                    .clickable(remember { MutableInteractionSource() }, null) { filter = k }
                            ) { PillTab(if (k.isEmpty()) "All" else k, filter == k, pf, hPad = 12.dp) }
                        }
                    }
                }
            }
            val msg = when {
                err == "nokey" && all.isEmpty() -> "Add your free football-data.org key: Settings \u2192 Display \u2192 Online info \u2192 Football data key."
                matches == null -> "Loading matches\u2026"
                err == "badkey" && all.isEmpty() -> "The football data key was refused. Check it in Settings \u2192 Display \u2192 Online info."
                err == "net" && all.isEmpty() -> "Can't reach football-data.org right now. Try again in a moment."
                shownM.isEmpty() -> "No match today or tomorrow in the covered competitions."
                else -> ""
            }
            if (msg.isNotEmpty()) {
                Text(msg, color = Th.sub, fontSize = 15.sp, modifier = Modifier.padding(start = 28.dp, top = 24.dp, end = 40.dp))
            } else {
                val lc = rememberLazyListState()
                LazyColumn(state = lc, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
                    fun section(rk: String, title: String, l: List<Match>, liveRow: Boolean) {
                        if (l.isEmpty()) return
                        item(key = "t$rk") {
                            Row(Modifier.padding(start = 28.dp, top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (liveRow) { Box(Modifier.size(9.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFFFF4D4D))); Spacer(Modifier.width(8.dp)) }
                                Text(title, color = Th.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                Text("  \u00b7  ${l.size}", color = Th.sub, fontSize = 14.sp)
                            }
                        }
                        item(key = "r$rk") {
                            LazyRow(
                                Modifier.focusProperties { enter = { rowLast[rk]?.let { k -> reqs[k] } ?: FocusRequester.Default } }.focusGroup(),
                                contentPadding = PaddingValues(start = 24.dp, end = 60.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(l, key = { it.key }) { m ->
                                    val ck = rk + m.key
                                    MatchCard(m, liveRow, clock, hasRem(m), req(ck), { rowLast[rk] = ck; last[0] = ck }) {
                                        if (liveRow && m.chans.size == 1) onPlay(m.chans[0].first) else pick = m
                                    }
                                }
                            }
                        }
                    }
                    // Matchs diffusés sur vos chaînes d'abord.
                    section("live", "Live now", live, true)
                    section("today", "Coming up today", today, false)
                    section("tomorrow", "Tomorrow", tomorrow, false)
                }
            }
        }
        SideRail("sports")

        // Choix de la chaîne (match en direct) ou rappel (match à venir).
        val pm = pick
        if (pm != null) {
            val started = isLive(pm.fx, clock)
            PanelDialog(
                pm.fx.home.short + " \u2013 " + pm.fx.away.short, { pick = null },
                actions = { PButton("Close", { pick = null }) },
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
                    val sub = listOfNotNull(countryLabel(countryOf(c.cat, cfg)), q.ifBlank { null },
                        if (!started) (if (rem) "Reminder set" else "Remind me") else null).joinToString(" \u00b7 ")
                    PItem(niceName(c.name), sub, {
                        if (started) { pick = null; onPlay(c) } else onDvr(c, p, if (rem) "unrem" else "rem")
                    }, icon = c.icon, autoFocus = i == 0)
                }
            }
        }
    }
}

private fun whenLabel(t: Long, now: Long): String {
    val c = Calendar.getInstance().apply { timeInMillis = now }
    val d = Calendar.getInstance().apply { timeInMillis = t }
    val same = c.get(Calendar.DAY_OF_YEAR) == d.get(Calendar.DAY_OF_YEAR) && c.get(Calendar.YEAR) == d.get(Calendar.YEAR)
    return (if (same) "Today " else "Tomorrow ") + hm(t)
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

// Carte d'un match : écussons, équipes, score en direct. Sélectionnée = fond clair et texte foncé (luminosité).
@Composable
private fun MatchCard(m: Match, liveRow: Boolean, now: Long, rem: Boolean, req: FocusRequester, onFocus: () -> Unit, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val none = m.chans.isEmpty()
    val bg = if (f) Color(0xFFF2F2F2) else Th.cell
    val fg = if (f) Color(0xFF14213D) else if (none) Th.sub else Th.text
    val sub = if (f) Color(0xFF3A4560) else Th.sub
    val fx = m.fx
    Column(
        Modifier.width(300.dp).height(160.dp)
            .focusRequester(req)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(2.dp, if (f) Color.White else Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
            .clickable(remember { MutableInteractionSource() }, null) { onClick() }
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(fx.comp, color = sub, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (liveRow) Text("LIVE", color = if (f) Color.White else fg, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(if (f) Color(0xFF14213D) else Color.Transparent)
                    .border(1.dp, fg, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
            else if (rem) Text("\u23F0", color = fg, fontSize = 13.sp)
        }
        Spacer(Modifier.height(8.dp))
        TeamLine(fx.home, fg, 18.sp, 26.dp, if (liveRow) fx.sh else null)
        Spacer(Modifier.height(4.dp))
        TeamLine(fx.away, fg, 18.sp, 26.dp, if (liveRow) fx.sa else null)
        Spacer(Modifier.weight(1f))
        Row {
            val mins = ((now - fx.kick) / 60000L).coerceAtLeast(0L)
            Text(if (liveRow) (if (fx.status == "PAUSED") "Half-time" else "Started ${hm(fx.kick)} \u00b7 $mins min") else whenLabel(fx.kick, now),
                color = sub, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f))
            Text(if (none) "Not on your channels" else if (m.chans.size == 1) niceName(m.chans[0].first.name) else "${m.chans.size} channels",
                color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
