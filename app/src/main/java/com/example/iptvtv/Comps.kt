package com.example.iptvtv

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

// Toutes les compétitions connues d'ESPN (Football > réglages > Competitions) : plus de liste figée dans l'app.
// Le répertoire n'est chargé qu'à l'ouverture de cette page, puis gardé sur l'appareil (rafraîchi après 30 jours).
object Comps {
    class Comp(val slug: String, val name: String, val id: String)
    class Today(val slug: String, val matches: List<String>)   // « Napoli – Milan 19:00 »

    var dir by mutableStateOf<List<Comp>>(emptyList())         // répertoire ESPN
    var today by mutableStateOf<List<Today>?>(null)            // compétitions qui jouent aujourd'hui (null = pas encore chargé)
    var progress by mutableStateOf("")                         // « 120 of 228 » pendant le premier chargement
    var failed by mutableStateOf(false)                        // ESPN n'a pas donné sa liste : liste de l'app seulement
    private var dirBusy = false
    private var dirOk = false                                  // répertoire déjà lu (appareil ou ESPN) depuis le lancement
    private var todayBusy by mutableStateOf(false)
    private var todayTs = 0L
    private const val CORE = "https://sports.core.api.espn.com/v2/sports/soccer/leagues"
    private const val SITE = "https://site.api.espn.com/apis/site/v2/sports/soccer"

    // Nom affiché : celui de l'app s'il existe, sinon celui d'ESPN.
    fun name(slug: String): String = FootPrefs.NAMES[slug] ?: dir.firstOrNull { it.slug == slug }?.name ?: slug

    // Liste complète : celles de l'app (toujours là, même si ESPN ne répond pas) + celles d'ESPN + celles déjà choisies.
    fun all(): List<Comp> {
        val out = LinkedHashMap<String, Comp>()
        for ((s, n) in FootPrefs.ALL) out[s] = Comp(s, n, "")
        for (c in dir) if (c.slug !in out) out[c.slug] = c
        for (s in FootPrefs.comps) if (s !in out) out[s] = Comp(s, s, "")
        return out.values.toList()
    }
    // Celles de l'app d'abord (les plus suivies), puis par nom.
    fun sorted(slugs: Collection<String>): List<String> {
        val rank = FootPrefs.ALL.withIndex().associate { it.value.first to it.index }
        return slugs.sortedWith(compareBy({ rank[it] ?: 9999 }, { name(it).lowercase() }))
    }

    // ---- Pays (début du code ESPN : « ita.1 » -> Italy) ----
    private val PLACES = mapOf(
        "fifa" to "World", "global" to "World", "club" to "World", "intl" to "World", "friendly" to "World",
        "uefa" to "Europe", "caf" to "Africa", "afc" to "Asia", "conmebol" to "South America", "concacaf" to "North America", "ofc" to "Oceania",
        "aff" to "Asia", "saff" to "Asia", "cosafa" to "Africa", "campeones" to "North America", "generic" to "Other", "nonfifa" to "Other",
        "eng" to "England", "esp" to "Spain", "ita" to "Italy", "ger" to "Germany", "fra" to "France", "por" to "Portugal", "ned" to "Netherlands",
        "bel" to "Belgium", "sco" to "Scotland", "tur" to "Turkey", "gre" to "Greece", "sui" to "Switzerland", "aut" to "Austria", "den" to "Denmark",
        "swe" to "Sweden", "nor" to "Norway", "fin" to "Finland", "isl" to "Iceland", "irl" to "Ireland", "nir" to "Northern Ireland", "wal" to "Wales",
        "rus" to "Russia", "ukr" to "Ukraine", "pol" to "Poland", "cze" to "Czechia", "svk" to "Slovakia", "hun" to "Hungary", "rou" to "Romania",
        "bul" to "Bulgaria", "srb" to "Serbia", "cro" to "Croatia", "svn" to "Slovenia", "bih" to "Bosnia", "cyp" to "Cyprus", "isr" to "Israel", "mlt" to "Malta",
        "ksa" to "Saudi Arabia", "uae" to "United Arab Emirates", "qat" to "Qatar", "irn" to "Iran", "irq" to "Iraq", "jor" to "Jordan", "kuw" to "Kuwait",
        "mar" to "Morocco", "alg" to "Algeria", "tun" to "Tunisia", "egy" to "Egypt", "rsa" to "South Africa", "nga" to "Nigeria", "gha" to "Ghana",
        "ken" to "Kenya", "uga" to "Uganda", "zam" to "Zambia", "zim" to "Zimbabwe", "tan" to "Tanzania", "cmr" to "Cameroon", "civ" to "Ivory Coast", "sen" to "Senegal",
        "usa" to "United States", "can" to "Canada", "mex" to "Mexico", "crc" to "Costa Rica", "hon" to "Honduras", "gua" to "Guatemala", "slv" to "El Salvador",
        "pan" to "Panama", "nca" to "Nicaragua", "jam" to "Jamaica", "tri" to "Trinidad and Tobago", "dom" to "Dominican Republic",
        "bra" to "Brazil", "arg" to "Argentina", "chi" to "Chile", "col" to "Colombia", "per" to "Peru", "uru" to "Uruguay", "par" to "Paraguay",
        "bol" to "Bolivia", "ecu" to "Ecuador", "ven" to "Venezuela",
        "jpn" to "Japan", "kor" to "South Korea", "chn" to "China", "aus" to "Australia", "nzl" to "New Zealand", "ind" to "India", "idn" to "Indonesia",
        "tha" to "Thailand", "mys" to "Malaysia", "mas" to "Malaysia", "sgp" to "Singapore", "sin" to "Singapore", "vie" to "Vietnam", "phi" to "Philippines", "hkg" to "Hong Kong"
    )
    // Groupes internationaux en premier, puis les pays par ordre alphabétique, « Other » à la fin.
    private val FIRST = listOf("World", "Europe", "Africa", "South America", "North America", "Asia", "Oceania")
    fun place(slug: String): String = PLACES[slug.substringBefore('.').lowercase()] ?: "Other"
    fun places(): List<Pair<String, List<String>>> = all().map { it.slug }.groupBy { place(it) }.toList()
        .sortedWith(compareBy({ (p, _) -> val i = FIRST.indexOf(p); if (i >= 0) i else if (p == "Other") 999 else 100 }, { tr(it.first) }))
        .map { (p, l) -> p to sorted(l) }

    private fun flat(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
    // Recherche : nom de l'app, nom d'ESPN, pays ou code (chaque mot doit s'y trouver).
    fun search(q: String): List<String> {
        val w = flat(q).split(' ').filter { it.isNotBlank() }
        if (w.isEmpty()) return emptyList()
        val espn = dir.associate { it.slug to it.name }
        return sorted(all().filter { c -> val t = flat(c.name + " " + espn[c.slug].orEmpty() + " " + place(c.slug) + " " + tr(place(c.slug)) + " " + tr(c.name) + " " + c.slug); w.all { t.contains(it) } }.map { it.slug })
    }

    // ---- Répertoire ----
    private fun file(c: Context) = File(c.filesDir, "comps_dir.json")
    private fun keep(slug: String) = slug.isNotBlank() && slug != "all" && !slug.contains("not_used") && slug != "nonfifa" && !slug.contains("ncaa")
    private fun one(j: JSONObject): Comp? {
        val s = j.optString("slug")
        val n = j.optString("name").ifBlank { j.optString("displayName") }.ifBlank { j.optString("shortName") }
        return if (s.isBlank()) null else Comp(s, n.ifBlank { s }, j.optString("id"))
    }
    private fun write(c: Context, l: List<Comp>, ts: Long) = try {
        val a = JSONArray()
        for (x in l) a.put(JSONObject().put("s", x.slug).put("n", x.name).put("i", x.id))
        file(c).writeText(JSONObject().put("ts", ts).put("l", a).toString())
    } catch (e: Exception) { }

    suspend fun loadDir(c: Context) {
        if (dirBusy || dirOk) return
        dirBusy = true
        try {
            var ts = 0L
            run {
                val saved = withContext(Dispatchers.IO) {
                    try {
                        val o = JSONObject(file(c).readText())
                        val a = o.getJSONArray("l")
                        o.optLong("ts") to (0 until a.length()).map { val x = a.getJSONObject(it); Comp(x.optString("s"), x.optString("n"), x.optString("i")) }
                    } catch (e: Exception) { null }
                }
                if (saved != null && saved.second.isNotEmpty()) { ts = saved.first; dir = saved.second; dirOk = true }
            }
            if (dirOk && System.currentTimeMillis() - ts < 30L * 86400000L) return
            val first = !dirOk
            failed = false
            if (first) progress = "Loading ESPN's list\u2026"
            val idx = withContext(Dispatchers.IO) { Espn.get("$CORE?limit=500")?.optJSONArray("items") }
            if (idx == null || idx.length() == 0) { failed = first; return }
            val got = ArrayList<Comp>()
            val refs = ArrayList<String>()
            for (i in 0 until idx.length()) {
                val o = idx.optJSONObject(i) ?: continue
                // Fiche complète dans la liste, ou seulement son adresse.
                val d = one(o)
                if (d != null) got.add(d) else o.optString("\$ref").takeIf { it.isNotBlank() }?.let { refs.add(it.replace("http://", "https://")) }
            }
            // Par petits groupes : ne charge pas la connexion pendant qu'on regarde une chaîne.
            for (part in refs.chunked(12)) {
                val r = withContext(Dispatchers.IO) { coroutineScope { part.map { u -> async { Espn.get(u)?.let { one(it) } } }.awaitAll() } }
                got.addAll(r.filterNotNull())
                if (first) progress = "Loading ESPN's list\u2026 ${got.size} of ${idx.length()}"
                // Rien du premier groupe : inutile d'insister.
                if (got.isEmpty()) { failed = first; return }
            }
            val l = got.filter { keep(it.slug) }.distinctBy { it.slug }
            // Gardée seulement si elle est (presque) entière ; sinon elle sera redemandée au prochain lancement.
            if (got.size >= idx.length() * 9 / 10) withContext(Dispatchers.IO) { write(c, l, System.currentTimeMillis()) }
            if (first) { dir = l; dirOk = true }
        } finally { dirBusy = false; progress = "" }
    }

    // ---- Aujourd'hui ----
    private val iso = listOf("yyyy-MM-dd'T'HH:mm'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'")
    private fun date(s: String): Long? {
        for (p in iso) try { return SimpleDateFormat(p, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(s)?.time } catch (e: Exception) { }
        return null
    }
    private class Ev(val slug: String, val lid: String, val kick: Long, val txt: String)
    private val LID = Regex("~l:(\\d+)")
    private fun events(j: JSONObject, slug: String): List<Ev> {
        val a = j.optJSONArray("events") ?: return emptyList()
        val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        val d0 = cal.timeInMillis; val d1 = d0 + 86400000L; val now = System.currentTimeMillis()
        val out = ArrayList<Ev>()
        for (i in 0 until a.length()) {
            val e = a.optJSONObject(i) ?: continue
            val k = date(e.optString("date")) ?: continue
            // Les matchs du jour, et ceux commencés hier soir qui se jouent encore.
            if (k >= d1 || (k < d0 && k < now - 2 * 3600000L)) continue
            val co = e.optJSONArray("competitions")?.optJSONObject(0)
            val cs = co?.optJSONArray("competitors")
            var h = ""; var w = ""
            if (cs != null) for (n in 0 until cs.length()) {
                val x = cs.optJSONObject(n) ?: continue
                val t = x.optJSONObject("team")
                val nm = t?.optString("shortDisplayName").orEmpty().ifBlank { t?.optString("displayName").orEmpty() }
                if (x.optString("homeAway") == "away") w = nm else h = nm
            }
            // La compétition du match : son code s'il est donné, sinon son numéro (« s:600~l:730~e:… »).
            val s = slug.ifBlank { e.optJSONObject("league")?.optString("slug").orEmpty() }
            val lid = LID.find(e.optString("uid"))?.groupValues?.get(1) ?: LID.find(co?.optString("uid").orEmpty())?.groupValues?.get(1).orEmpty()
            out.add(Ev(s, lid, k, (if (h.isNotBlank() && w.isNotBlank()) "$h \u2013 $w" else e.optString("shortName")) + " " + hm(k)))
        }
        return out
    }

    // À appeler après loadDir (le répertoire donne le nom et le code de chaque compétition).
    suspend fun loadToday() {
        // Répertoire encore en chargement : c'est ce chargement-là qui enchaînera sur les matchs du jour.
        if (dirBusy || todayBusy || (today != null && System.currentTimeMillis() - todayTs < 15 * 60000L)) return
        todayBusy = true
        try {
            val f = SimpleDateFormat("yyyyMMdd", Locale.US)
            val now = System.currentTimeMillis()
            // Les jours d'ESPN sont ceux des États-Unis : tôt le matin, ses matchs en cours sont encore à la date d'hier.
            val days = if (Calendar.getInstance().get(Calendar.HOUR_OF_DAY) < 6) listOf(f.format(now - 86400000L), f.format(now)) else listOf(f.format(now))
            // 1. Tous les matchs du jour en une seule demande.
            val boards = withContext(Dispatchers.IO) { days.map { d -> Espn.get("$SITE/all/scoreboard?dates=$d&limit=500") } }
            var evs = boards.filterNotNull().flatMap { events(it, "") }
            val ids = HashMap<String, String>()
            for (c in dir) if (c.id.isNotBlank()) ids[c.id] = c.slug
            // Compétition absente du répertoire : sa fiche est demandée par son numéro.
            val miss = evs.filter { it.slug.isBlank() && it.lid.isNotBlank() && it.lid !in ids }.map { it.lid }.distinct().take(24)
            if (miss.isNotEmpty()) {
                val add = withContext(Dispatchers.IO) { coroutineScope { miss.map { id -> async { Espn.get("$CORE/$id")?.let { one(it) } } }.awaitAll() } }.filterNotNull().filter { keep(it.slug) }
                for (c in add) ids[c.id] = c.slug
                val known = dir.map { it.slug }.toSet()
                val neu = add.filter { it.slug !in known }.distinctBy { it.slug }
                // Répertoire pas encore chargé (ESPN ne l'a pas donné) : ces compétitions s'y ajoutent quand même pour avoir leur nom.
                if (neu.isNotEmpty()) dir = dir + neu
            }
            evs = evs.map { Ev(it.slug.ifBlank { ids[it.lid].orEmpty() }, it.lid, it.kick, it.txt) }.filter { keep(it.slug) }
            // 2. Pas de réponse utilisable : chaque compétition est demandée à son tour, par petits groupes.
            if (evs.isEmpty()) {
                val l = ArrayList<Ev>()
                var any = false
                for (part in sorted(all().map { it.slug }).chunked(12)) {
                    val r = withContext(Dispatchers.IO) {
                        coroutineScope { part.map { s -> async { days.map { d -> Espn.get("$SITE/$s/scoreboard?dates=$d")?.let { events(it, s) } } } }.awaitAll() }
                    }.flatten()
                    if (r.any { it != null }) any = true
                    l.addAll(r.filterNotNull().flatten())
                    if (!any) break
                }
                if (!any) return          // ESPN ne répond pas : « today » reste vide, redemandé à la prochaine ouverture
                evs = l
            }
            today = evs.groupBy { it.slug }.map { (s, l) -> Today(s, l.sortedBy { it.kick }.map { it.txt }.distinct()) }
            todayTs = now
        } finally { todayBusy = false }
    }
    fun todayLoading() = todayBusy
}
