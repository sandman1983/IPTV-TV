package com.example.iptvtv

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.util.Calendar

// ---- Sports (football) : matchs trouvés dans le guide ----
// Un match = deux équipes autour de « v / vs / - / – » dans le titre, sinon le sous-titre, sinon le début de la description.
// Le même match sur plusieurs chaînes (pays, langues) ne fait qu'une carte.

class Match(
    val key: String, val home: String, val away: String, val comp: String,
    val start: Long, val stop: Long,
    val chans: List<Pair<Channel, Prog>>
)

object SportsFind {
    // Autres sports : le programme est ignoré (la section est faite pour le football).
    private val OTHER = Regex("(?i)\\b(basket|baloncesto|nba|euroleague|tennis|tenis|rugby|f1|formula ?1|fórmula ?1|motogp|moto ?gp|golf|nfl|nhl|hockey|handball|balonmano|boxe|boxing|boxeo|ufc|mma|cricket|críquet|cyclisme|ciclismo|cycling|volley|voleibol|darts|snooker|padel|pádel|athlétisme|atletismo|natation|swimming|ski|esquí)\\b")
    // Rediffusions, résumés, émissions : pas un match en direct.
    private val NOT_LIVE = Regex("(?i)\\b(highlights|résumé|resume|resumen|rediff\\w*|repetici[oó]n|reposici[oó]n|diferido|replay|best of|magazine|preview|previa|post ?match|postpartido|análisis|analisis|goals|buts|goles|classic|leyendas|legends|docu\\w*)\\b|\\(R\\)")
    private val FOOT = Regex("(?i)foot|fútbol|futbol|soccer|calcio|liga|league|ligue|copa|coupe|coppa|cup|pokal|champions|serie a|bundesliga|eredivisie|s[üu]per lig|uefa|fifa|jornada|journée|matchday|giornata|botola|mundial|world cup")
    private val SPORT_CH = Regex("(?i)sport|deport|foot|dazn|bein|eurosport|laliga|movistar|rmc|tnt|premier|viaplay|arena|setanta|eleven|ssc|ad sport|alkass|espn|fox")
    private val SEP = Regex("\\s+(?:v|vs\\.?|VS|-|–|—|x|contre|contra)\\s+")
    private val CUT = Regex("\\s*[(\\[|].*$")

    private val COMPS = listOf(
        "Champions League" to Regex("(?i)champions league|ligue des champions|liga de campeones|champions"),
        "Europa League" to Regex("(?i)europa league|ligue europa|liga europa"),
        "Conference League" to Regex("(?i)conference league"),
        "Premier League" to Regex("(?i)premier league"),
        "LaLiga" to Regex("(?i)la ?liga|liga ea|primera divisi[oó]n"),
        "Ligue 1" to Regex("(?i)ligue 1"),
        "Ligue 2" to Regex("(?i)ligue 2"),
        "Serie A" to Regex("(?i)serie a\\b"),
        "Bundesliga" to Regex("(?i)bundesliga"),
        "Eredivisie" to Regex("(?i)eredivisie"),
        "Süper Lig" to Regex("(?i)s[üu]per lig"),
        "Liga Portugal" to Regex("(?i)liga portugal|primeira liga|liga betclic"),
        "Copa del Rey" to Regex("(?i)copa del rey"),
        "FA Cup" to Regex("(?i)fa cup"),
        "EFL Cup" to Regex("(?i)carabao|efl cup|league cup"),
        "Coupe de France" to Regex("(?i)coupe de france"),
        "Coppa Italia" to Regex("(?i)coppa italia"),
        "DFB-Pokal" to Regex("(?i)dfb.?pokal"),
        "Championship" to Regex("(?i)\\bchampionship\\b"),
        "Saudi Pro League" to Regex("(?i)saudi|roshn"),
        "Botola" to Regex("(?i)botola"),
        "World Cup" to Regex("(?i)world cup|mundial|coupe du monde|coppa del mondo"),
        "Nations League" to Regex("(?i)nations league|ligue des nations|liga de naciones"),
        "Euro" to Regex("(?i)\\beuro 20\\d\\d|eurocopa"),
        "Libertadores" to Regex("(?i)libertadores"),
        "MLS" to Regex("(?i)\\bmls\\b"),
        "Supercup" to Regex("(?i)supercopa|supercoupe|supercoppa|super cup|supercup")
    )

    // Grands clubs : même équipe quelle que soit la langue du guide (pour regrouper les chaînes d'un même match).
    private val ALIAS = listOf(
        "bayern" to Regex("bayern"), "psg" to Regex("^psg$|paris saint|paris sg|^paris$"),
        "om" to Regex("^om$|marseille"), "ol" to Regex("^ol$|lyon"), "inter" to Regex("^inter\\b|internazionale"),
        "milan" to Regex("^ac milan$|^milan$"), "juventus" to Regex("juventus|^juve$"), "napoli" to Regex("napoli|naples|napoles"),
        "roma" to Regex("^as roma$|^roma$"), "man utd" to Regex("manchester united|man utd|man united"),
        "man city" to Regex("manchester city|man city"), "tottenham" to Regex("tottenham|^spurs$"),
        "atletico" to Regex("atletico|atleti"), "barcelona" to Regex("barcelona|barca"), "real madrid" to Regex("real madrid"),
        "dortmund" to Regex("dortmund"), "leverkusen" to Regex("leverkusen"), "sporting" to Regex("sporting"),
        "benfica" to Regex("benfica"), "porto" to Regex("^porto$|fc porto"), "ajax" to Regex("ajax"),
        "galatasaray" to Regex("galatasaray"), "fenerbahce" to Regex("fenerbahce"), "besiktas" to Regex("besiktas")
    )

    private fun plain(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            .replace(Regex("\\b(fc|cf|sc|ac|afc|cd|ud|sd|rc|club|calcio|ssc|as|olympique|1\\.)\\b"), " ")
            .replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()

    fun teamKey(t: String): String {
        val p = plain(t)
        for ((k, rx) in ALIAS) if (rx.containsMatchIn(p)) return k
        return p
    }

    fun comp(vararg parts: String): String {
        for (s in parts) for ((n, rx) in COMPS) if (rx.containsMatchIn(s)) return n
        return "Football"
    }

    private fun okTeam(t: String): Boolean {
        if (t.length < 2 || t.length > 32) return false
        if (!t.first().isLetter()) return false
        if (t.split(' ').size > 4) return false
        return t.count { it.isDigit() } <= 2
    }

    // « Real Madrid - Barcelona » dans un texte (enlève « LaLiga: », « (directo) »…).
    fun teams(s: String): Pair<String, String>? {
        if (s.isBlank()) return null
        val line = s.lineSequence().first().trim()
        for (seg in listOf(line, line.substringAfterLast(':').trim(), line.substringAfter(':').trim())) {
            val t = seg.replace(CUT, "").trim()
            val m = SEP.find(t) ?: continue
            val a = t.substring(0, m.range.first).trim().substringAfterLast(" | ").substringAfterLast(". ")
            val b = t.substring(m.range.last + 1).trim().substringBefore(" | ").substringBefore(". ")
            if (okTeam(a) && okTeam(b)) return a to b
        }
        return null
    }

    // Matchs en cours et à venir (jusqu'à la fin de demain), regroupés.
    fun find(chans: List<Channel>, epg: Epg, now: Long): List<Match> {
        val cal = Calendar.getInstance().apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, 2); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }
        val until = cal.timeInMillis
        val raw = ArrayList<Triple<String, Channel, Prog>>()
        val info = HashMap<String, Triple<String, String, String>>()   // clé -> équipes affichées + compétition
        for (c in chans) {
            val l = epg.progs[c.epgId] ?: continue
            val chSport = SPORT_CH.containsMatchIn(c.cat) || SPORT_CH.containsMatchIn(c.name)
            for (p in l) {
                if (p.stop <= now || p.start >= until) continue
                val all = p.title + " " + p.sub + " " + p.cat
                if (OTHER.containsMatchIn(all) || NOT_LIVE.containsMatchIn(p.title + " " + p.sub)) continue
                val desc = p.desc.take(160)
                if (!chSport && !FOOT.containsMatchIn(all + " " + desc)) continue
                val tm = teams(p.title) ?: teams(p.sub) ?: teams(desc) ?: continue
                val k1 = teamKey(tm.first); val k2 = teamKey(tm.second)
                if (k1.isEmpty() || k2.isEmpty() || k1 == k2) continue
                // Même match : mêmes équipes (dans un ordre ou l'autre), début à moins de 30 min.
                val pair = listOf(k1, k2).sorted().joinToString("|")
                val key = pair + "@" + (p.start / 1800000L)
                raw.add(Triple(key, c, p))
                if (!info.containsKey(key)) info[key] = Triple(tm.first, tm.second, comp(p.title, p.sub, p.cat, desc))
                else if (info[key]!!.third == "Football") { val c2 = comp(p.title, p.sub, p.cat, desc); if (c2 != "Football") info[key] = info[key]!!.copy(third = c2) }
            }
        }
        return raw.groupBy { it.first }.map { (k, l) ->
            val inf = info[k]!!
            val ch = l.distinctBy { it.second.id }.map { it.second to it.third }
            Match(k, inf.first, inf.second, inf.third, l.minOf { it.third.start }, l.maxOf { it.third.stop }, ch)
        }.sortedBy { it.start }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SportsScreen(
    chans: List<Channel>, epg: Epg, recs: List<Rec>, cfg: Cfg,
    onPlay: (Channel) -> Unit, onDvr: (Channel, Prog, String) -> Unit, onBack: () -> Unit
) {
    var clock by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30000); clock = System.currentTimeMillis() } }
    // Recherche des matchs en arrière-plan (guide complet) ; refaite toutes les 30 s pour les « en direct ».
    var matches by remember { mutableStateOf<List<Match>?>(null) }
    LaunchedEffect(chans, epg.progs, clock / 60000L) {
        val n = clock
        matches = withContext(Dispatchers.Default) { SportsFind.find(chans, epg, n) }
    }
    var filter by remember { mutableStateOf("") }
    var pick by remember { mutableStateOf<Match?>(null) }
    val all = matches.orEmpty()
    val comps = remember(all) { all.groupingBy { it.comp }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }
    val shownM = if (filter.isEmpty()) all else all.filter { it.comp == filter }
    val live = shownM.filter { it.start <= clock && it.stop > clock }
    val dayEnd = remember(clock / 3600000L) { Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }.timeInMillis }
    val today = shownM.filter { it.start > clock && it.start < dayEnd }
    val tomorrow = shownM.filter { it.start >= dayEnd }
    val remIds = remember(recs) { recs.filter { it.kind == "rem" }.map { it.id }.toHashSet() }
    fun hasRem(m: Match) = m.chans.any { (c, p) -> "${c.id}_${p.start}_rem" in remIds }

    // Sélection : chaque rangée garde sa carte ; en revenant du menu, retour sur la carte quittée.
    val reqs = remember { HashMap<String, FocusRequester>() }
    fun req(k: String) = reqs.getOrPut(k) { FocusRequester() }
    val rowLast = remember { HashMap<String, String>() }
    val last = remember { arrayOf("") }
    val pillReqs = remember { HashMap<String, FocusRequester>() }
    fun pillReq(k: String) = pillReqs.getOrPut(k) { FocusRequester() }
    fun focusLast(): Boolean = try { val r = reqs[last[0]]; if (r != null) { r.requestFocus(); true } else false } catch (e: Exception) { false }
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
                Text("Sports", color = Th.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                Spacer(Modifier.width(18.dp))
                // Filtres : Tout + les compétitions qui ont des matchs (le filtre s'applique en s'y posant, comme les onglets).
                val pills = listOf("") + comps
                LazyRow(Modifier.focusProperties { enter = { pillReq(filter) } }.focusGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
            if (matches == null) {
                Text("Looking for matches in your guide\u2026", color = Th.sub, fontSize = 15.sp, modifier = Modifier.padding(start = 28.dp, top = 24.dp))
            } else if (shownM.isEmpty()) {
                Text("No football match found in your guide for today or tomorrow.", color = Th.sub, fontSize = 15.sp, modifier = Modifier.padding(start = 28.dp, top = 24.dp))
            } else {
                val lc = rememberLazyListState()
                LazyColumn(state = lc, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
                    fun section(rk: String, title: String, l: List<Match>, isLive: Boolean) {
                        if (l.isEmpty()) return
                        item(key = "t$rk") {
                            Row(Modifier.padding(start = 28.dp, top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (isLive) { Box(Modifier.size(9.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFFFF4D4D))); Spacer(Modifier.width(8.dp)) }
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
                                    MatchCard(m, isLive, clock, hasRem(m), req(ck), {
                                        rowLast[rk] = ck; last[0] = ck
                                    }) {
                                        if (isLive && m.chans.size == 1) onPlay(m.chans[0].first) else pick = m
                                    }
                                }
                            }
                        }
                    }
                    section("live", "Live now", live, true)
                    section("today", "Coming up today", today, false)
                    section("tomorrow", "Tomorrow", tomorrow, false)
                }
            }
        }
        SideRail("sports")

        // Choix de la chaîne (match sur plusieurs chaînes) ou rappel (match à venir).
        val pm = pick
        if (pm != null) {
            val started = pm.start <= clock
            PanelDialog(
                pm.home + " \u2013 " + pm.away, { pick = null },
                actions = { PButton("Close", { pick = null }) },
                side = PSide("Match") { _ ->
                    Column {
                        Text(pm.comp, color = Th.sub, fontSize = 14.sp)
                        Spacer(Modifier.height(6.dp))
                        Text(pm.home, color = Th.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text(pm.away, color = Th.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(if (started) "Started ${hm(pm.start)}" else whenLabel(pm.start, clock), color = Th.sub, fontSize = 14.sp)
                    }
                }
            ) {
                if (!started) item { PInfo("OK on a channel sets or removes a reminder.") }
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

// Carte d'un match : sélectionnée = fond clair et texte foncé (la sélection se voit par la luminosité).
@Composable
private fun MatchCard(m: Match, isLive: Boolean, now: Long, rem: Boolean, req: FocusRequester, onFocus: () -> Unit, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val bg = if (f) Color(0xFFF2F2F2) else Th.cell
    val fg = if (f) Color(0xFF14213D) else Th.text
    val sub = if (f) Color(0xFF3A4560) else Th.sub
    Column(
        Modifier.width(280.dp).height(150.dp)
            .focusRequester(req)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(2.dp, if (f) Color.White else Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
            .clickable(remember { MutableInteractionSource() }, null) { onClick() }
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(m.comp, color = sub, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (isLive) Text("LIVE", color = if (f) Color.White else fg, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(if (f) Color(0xFF14213D) else Color.Transparent)
                    .border(1.dp, fg, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
            else if (rem) Text("\u23F0", color = fg, fontSize = 13.sp)
        }
        Spacer(Modifier.height(6.dp))
        Text(m.home, color = fg, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(m.away, color = fg, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.weight(1f))
        if (isLive) {
            val pr = ((now - m.start).toFloat() / (m.stop - m.start).coerceAtLeast(1L)).coerceIn(0f, 1f)
            Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(sub.copy(alpha = 0.3f))) {
                Box(Modifier.fillMaxWidth(pr).height(3.dp).background(fg))
            }
            Spacer(Modifier.height(5.dp))
        }
        Row {
            val mins = ((now - m.start) / 60000L).coerceAtLeast(0L)
            Text(if (isLive) "Started ${hm(m.start)} \u00b7 $mins min" else whenLabel(m.start, now), color = sub, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f))
            Text(if (m.chans.size == 1) niceName(m.chans[0].first.name) else "${m.chans.size} channels", color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
