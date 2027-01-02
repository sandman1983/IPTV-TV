package com.example.iptvtv

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

// Une source de chaînes : type "xtream" ou "m3u" (lien ou fichier local)
data class Source(
    val id: String, val name: String, val type: String,
    val host: String = "", val user: String = "", val pass: String = "",
    val url: String = "", val epg: String = "",
    val enabled: Boolean = true, val insecure: Boolean = false, val userAgent: String = "",
    val output: String = "m3u8", val useAuth: Boolean = false
)

private fun srcToJson(s: Source): JSONObject =
    JSONObject().put("i", s.id).put("n", s.name).put("t", s.type).put("h", s.host)
        .put("u", s.user).put("p", s.pass).put("l", s.url).put("e", s.epg)
        .put("en", s.enabled).put("in", s.insecure).put("ua", s.userAgent)
        .put("o", s.output).put("au", s.useAuth)

private fun srcFromJson(x: JSONObject): Source = Source(
    x.optString("i"), x.optString("n"), x.optString("t"), x.optString("h"),
    x.optString("u"), x.optString("p"), x.optString("l"), x.optString("e"),
    x.optBoolean("en", true), x.optBoolean("in", false), x.optString("ua", ""),
    x.optString("o", "m3u8").ifBlank { "m3u8" }, x.optBoolean("au", false)
)

// Personnalisation d'une chaîne (vide = valeur d'origine)
data class Ov(
    val name: String = "", val logo: String = "", val epg: String = "",
    val hidden: Boolean = false, val cat: String = "", val inv: Boolean = false,
    // Autre version choisie (« Other version ») : n° de la chaîne dont on prend le flux ; 0 = flux d'origine.
    val src: Int = 0
)

// Règle d'enregistrement de série : tous les futurs épisodes (même titre) d'une chaîne.
data class SeriesRule(val chId: Int, val title: String, val chName: String)

object SeriesState {
    var keys by mutableStateOf(setOf<String>())
}

fun seriesKey(chId: Int, title: String): String = "$chId|${mkey(title)}"

fun toggleSeries(g: Cfg, ch: Channel, title: String, on: Boolean): Cfg {
    val k = seriesKey(ch.id, title)
    val rest = g.series.filter { seriesKey(it.chId, it.title) != k }
    return g.copy(series = if (on) rest + SeriesRule(ch.id, title, ch.name) else rest)
}

data class Cfg(
    val ov: Map<Int, Ov> = emptyMap(),
    val order: List<Int> = emptyList(),
    val cats: List<String> = emptyList(),
    val epgs: List<String> = emptyList(),
    val logoPrio: String = "playlist",
    val bgSound: Boolean = true,
    val city: String = "",
    val syncHours: Int = 24,
    val showNums: Boolean = true,
    val dvrUri: String = "",
    val recStart: Int = 0,
    val recStop: Int = 0,
    val remOn: Boolean = true,
    val merge: Boolean = false,
    val updateOnStart: Boolean = false,
    val epgMine: Boolean = false,       // plus utilisé (GuideStore) ; gardé pour les sauvegardes
    val epgNames: Map<String, String> = emptyMap(),
    val deleted: List<Int> = emptyList(),
    val series: List<SeriesRule> = emptyList(),
    val ownEpgOnly: Boolean = false,
    val country: String = "",
    val catCountry: Map<String, String> = emptyMap(),
    val epgShift: Map<String, Int> = emptyMap(),   // ID EPG -> décalage en minutes
    val guideShift: Map<String, Int> = emptyMap(),  // adresse du guide -> décalage en minutes
    val pics: Map<String, String> = emptyMap(),     // titre de programme -> image choisie (Find better picture)
    val countries: List<String> = emptyList(),      // pays ajoutés à la main ("@Morocco"…)
    val footOnly: List<String> = emptyList(),       // catégories « Only in Football » : vues seulement par l'écran Football
    val epgForget: Map<String, List<String>> = emptyMap(),  // guide -> ID de chaînes qu'il doit ignorer (« Forget in this guide »)
    val liveOnly: List<String> = emptyList(),       // catégories « Live matches only » : jamais utilisées pour les rediffusions
    val lockCats: List<String> = emptyList(),       // catégories verrouillées par le code (Lock.kt)
    val remLead: Int = 5,                          // rappel : minutes avant le début
    val startLast: Boolean = false,                 // l'app s'ouvre sur la dernière chaîne, en plein écran
    val coOrder: List<String> = emptyList(),        // ordre des pays choisi à la main (vide : ordre de l'app)
    val hideNew: List<String> = emptyList(),        // sources dont les nouvelles catégories restent masquées (CatPicker.kt)
    val knownCats: Map<String, List<String>> = emptyMap(),  // source -> catégories déjà vues
    val newCats: List<String> = emptyList(),        // « source|catégorie » masquées à leur arrivée, pas encore vues par l'utilisateur
    val autoVer: Boolean = false                    // chaîne morte : passe toute seule à une autre version (AutoVer.kt)
)

fun loadSources(c: Context): List<Source> {
    val s = c.getSharedPreferences("src", 0).getString("j", null)
    if (s != null) {
        return try {
            val a = JSONArray(s)
            (0 until a.length()).map {
                srcFromJson(a.getJSONObject(it))
            }
        } catch (ex: Exception) {
            emptyList()
        }
    }
    // Reprise de l'ancienne version (une seule source)
    val old = c.getSharedPreferences("p", 0)
    val h = old.getString("h", null) ?: return emptyList()
    val m = old.getString("m", "") ?: ""
    val e = old.getString("e", "") ?: ""
    val src = if (m.isNotBlank()) {
        Source("s1", "Liste M3U", "m3u", url = m, epg = e)
    } else {
        Source("s1", "Xtream", "xtream", h, old.getString("u", "") ?: "", old.getString("w", "") ?: "", epg = e)
    }
    val list = listOf(src)
    saveSources(c, list)
    return list
}

fun saveSources(c: Context, l: List<Source>) {
    val a = JSONArray()
    for (s in l) {
        a.put(srcToJson(s))
    }
    c.getSharedPreferences("src", 0).edit().putString("j", a.toString()).apply()
}

fun cfgToJson(g: Cfg): JSONObject {
    val j = JSONObject()
    val o = JSONObject()
    for ((id, v) in g.ov) {
        // Seuls les champs remplis sont écrits (config bien plus petite avec des milliers de chaînes).
        val x = JSONObject()
        if (v.name.isNotEmpty()) x.put("n", v.name)
        if (v.logo.isNotEmpty()) x.put("l", v.logo)
        if (v.epg.isNotEmpty()) x.put("e", v.epg)
        if (v.hidden) x.put("h", true)
        if (v.cat.isNotEmpty()) x.put("c", v.cat)
        if (v.inv) x.put("iv", true)
        if (v.src != 0) x.put("sv", v.src)
        if (x.length() > 0) o.put(id.toString(), x)
    }
    j.put("ov", o)
    j.put("order", JSONArray(g.order))
    j.put("cats", JSONArray(g.cats))
    j.put("epgs", JSONArray(g.epgs))
    j.put("en", JSONObject().also { o -> for ((k, v) in g.epgNames) o.put(k, v) })
    j.put("lp", g.logoPrio)
    j.put("bs", g.bgSound)
    j.put("ct", g.city)
    j.put("sy", g.syncHours)
    j.put("sn", g.showNums)
    j.put("du", g.dvrUri)
    j.put("rb", g.recStart)
    j.put("ra", g.recStop)
    j.put("rm", g.remOn)
    j.put("rl", g.remLead)
    j.put("mg", g.merge)
    j.put("us", g.updateOnStart)
    j.put("sl", g.startLast)
    j.put("av", g.autoVer)
    j.put("em", g.epgMine)
    j.put("del", JSONArray(g.deleted))
    j.put("oe", g.ownEpgOnly)
    j.put("co", g.country)
    j.put("px", JSONObject().also { o -> for ((k, v) in g.pics) o.put(k, v) })
    j.put("gs", JSONObject().also { o -> for ((k, v) in g.guideShift) if (v != 0) o.put(k, v) })
    j.put("sh", JSONObject().also { o -> for ((k, v) in g.epgShift) if (v != 0) o.put(k, v) })
    j.put("cc", JSONObject().also { o -> for ((k, v) in g.catCountry) o.put(k, v) })
    j.put("cty", JSONArray(g.countries))
    j.put("cor", JSONArray(g.coOrder))
    j.put("hn", JSONArray(g.hideNew))
    j.put("kc", JSONObject().also { o -> for ((k, v) in g.knownCats) o.put(k, JSONArray(v)) })
    j.put("nc", JSONArray(g.newCats))
    j.put("fo", JSONArray(g.footOnly))
    j.put("lk", JSONArray(g.lockCats))
    j.put("lo", JSONArray(g.liveOnly))
    j.put("efg", JSONObject().apply { for ((u, l) in g.epgForget) if (l.isNotEmpty()) put(u, JSONArray(l)) })
    j.put("sr", JSONArray().also { a -> for (r in g.series) a.put(JSONObject().put("c", r.chId).put("t", r.title).put("n", r.chName)) })
    return j
}

fun cfgFromJson(j: JSONObject): Cfg {
    val o = j.getJSONObject("ov")
    val m = HashMap<Int, Ov>()
    for (key in o.keys()) {
        val x = o.getJSONObject(key)
        m[key.toInt()] = Ov(x.optString("n"), x.optString("l"), x.optString("e"), x.optBoolean("h"), x.optString("c"), x.optBoolean("iv"), x.optInt("sv", 0))
    }
    val od = j.getJSONArray("order")
    val ord = (0 until od.length()).map { od.getInt(it) }
    val ca = j.getJSONArray("cats")
    val cs = (0 until ca.length()).map { ca.getString(it) }
    val ea = j.optJSONArray("epgs")
    val es = if (ea == null) emptyList() else (0 until ea.length()).map { ea.getString(it) }
    return Cfg(
        m, ord, cs, es, j.optString("lp", "playlist").ifBlank { "playlist" },
        true /* son de l'arrière-plan toujours actif (réglage retiré) */, j.optString("ct", ""), j.optInt("sy", 24), j.optBoolean("sn", true),
        j.optString("du", ""), j.optInt("rb", 0), j.optInt("ra", 0), true /* rappels toujours actifs (réglage retiré) */, j.optBoolean("mg", false),
        j.optBoolean("us", false), j.optBoolean("em", false),
        j.optJSONObject("en")?.let { o -> o.keys().asSequence().associateWith { k -> o.optString(k) } } ?: emptyMap(),
        deleted = j.optJSONArray("del")?.let { d -> (0 until d.length()).map { d.getInt(it) } } ?: emptyList(),
        ownEpgOnly = j.optBoolean("oe", false),
        startLast = j.optBoolean("sl", false),
        autoVer = j.optBoolean("av", false),
        country = j.optString("co", ""),
        pics = j.optJSONObject("px")?.let { o -> o.keys().asSequence().associateWith { k -> o.optString(k) } } ?: emptyMap(),
        guideShift = j.optJSONObject("gs")?.let { o -> o.keys().asSequence().associateWith { k -> o.optInt(k) } } ?: emptyMap(),
        epgShift = j.optJSONObject("sh")?.let { o -> o.keys().asSequence().associateWith { k -> o.optInt(k) } } ?: emptyMap(),
        catCountry = j.optJSONObject("cc")?.let { o -> o.keys().asSequence().associateWith { k -> o.optString(k) } } ?: emptyMap(),
        countries = j.optJSONArray("cty")?.let { d -> (0 until d.length()).map { d.getString(it) }.filter { it.startsWith("@") } } ?: emptyList(),
        coOrder = j.optJSONArray("cor")?.let { d -> (0 until d.length()).map { d.getString(it) } } ?: emptyList(),
        hideNew = j.optJSONArray("hn")?.let { d -> (0 until d.length()).map { d.getString(it) } } ?: emptyList(),
        knownCats = j.optJSONObject("kc")?.let { o -> o.keys().asSequence().associateWith { k -> o.getJSONArray(k).let { d -> (0 until d.length()).map { d.getString(it) } } } } ?: emptyMap(),
        newCats = j.optJSONArray("nc")?.let { d -> (0 until d.length()).map { d.getString(it) } } ?: emptyList(),
        remLead = j.optInt("rl", 5).coerceIn(1, 60),
        lockCats = j.optJSONArray("lk")?.let { d -> (0 until d.length()).map { d.getString(it) } } ?: emptyList(),
        footOnly = j.optJSONArray("fo")?.let { d -> (0 until d.length()).map { d.getString(it) } } ?: emptyList(),
        liveOnly = j.optJSONArray("lo")?.let { d -> (0 until d.length()).map { d.getString(it) } } ?: emptyList(),
        epgForget = j.optJSONObject("efg")?.let { o -> o.keys().asSequence().associateWith { u -> o.optJSONArray(u)?.let { d -> (0 until d.length()).map { d.getString(it) } } ?: emptyList() } } ?: emptyMap(),
        series = j.optJSONArray("sr")?.let { d -> (0 until d.length()).map { val o = d.getJSONObject(it); SeriesRule(o.optInt("c"), o.optString("t"), o.optString("n")) } } ?: emptyList()
    )
}

fun loadCfg(c: Context): Cfg {
    val s = c.getSharedPreferences("cfg", 0).getString("j", null) ?: return Cfg()
    return try {
        cfgFromJson(JSONObject(s))
    } catch (ex: Exception) {
        Cfg()
    }
}

// Sauvegarde en arrière-plan ; si plusieurs sauvegardes s'enchaînent (ex. "Move up" répété), seule la dernière est écrite.
private val cfgPending = java.util.concurrent.atomic.AtomicReference<Cfg?>(null)
private val cfgSaver = java.util.concurrent.Executors.newSingleThreadExecutor()
fun saveCfg(c: Context, g: Cfg) {
    val app = c.applicationContext
    cfgPending.set(g)
    cfgSaver.execute {
        val x = cfgPending.getAndSet(null) ?: return@execute
        try {
            app.getSharedPreferences("cfg", 0).edit().putString("j", cfgToJson(x).toString()).apply()
        } catch (e: Throwable) { }  // manque de mémoire compris : on n'arrête pas l'app, la prochaine sauvegarde réessaiera
    }
}

// Export / restauration de la configuration (sources + réglages) au format JSON.
fun exportConfig(sources: List<Source>, cfg: Cfg, prefs: JSONObject? = null): String {
    val a = JSONArray()
    for (s in sources) {
        a.put(srcToJson(s))
    }
    val o = JSONObject().put("app", "iptv-tv").put("sources", a).put("cfg", cfgToJson(cfg))
    if (prefs != null) o.put("prefs", prefs)
    return o.toString(2)
}

// Sauvegarde complète : tout ce que l'app garde sur l'appareil (historique, progression des films et séries,
// titres cachés, enregistrements, menu, réglages du lecteur…), en plus des sources et des réglages.
// Les sources et la configuration ("src", "cfg") ont leur propre partie du fichier.
// "lock" (le code du contrôle parental) ne part jamais dans une sauvegarde, et une restauration ne le remplace pas.
private val PREFS_SKIP = setOf("cfg", "src", "lock")
fun exportPrefs(c: Context): JSONObject {
    val out = JSONObject()
    val dir = java.io.File(c.applicationInfo.dataDir, "shared_prefs")
    for (f in dir.listFiles().orEmpty()) {
        if (!f.name.endsWith(".xml")) continue
        val name = f.name.removeSuffix(".xml")
        if (name in PREFS_SKIP || name.startsWith("WebView") || name.startsWith("androidx") || name.startsWith("com.google")) continue
        val o = JSONObject()
        for ((k, v) in c.getSharedPreferences(name, 0).all) {
            val e = when (v) {
                is String -> JSONArray().put("s").put(v)
                is Int -> JSONArray().put("i").put(v)
                is Long -> JSONArray().put("l").put(v)
                is Boolean -> JSONArray().put("b").put(v)
                is Float -> JSONArray().put("f").put(v.toDouble())
                is Set<*> -> JSONArray().put("set").put(JSONArray(v.map { it.toString() }))
                else -> null
            }
            if (e != null) o.put(k, e)
        }
        out.put(name, o)
    }
    return out
}

// Propres à cet appareil : ses enregistrements, ses connexions, ses dossiers. Jamais remplacés par ceux d'une sauvegarde.
private val PREFS_HERE = setOf("rec", "recnews", "oneline", "autobk", "tshift")
fun importPrefs(c: Context, all: JSONObject) {
    for (name in all.keys()) {
        if (name in PREFS_SKIP || name in PREFS_HERE) continue
        val o = all.optJSONObject(name) ?: continue
        val ed = c.getSharedPreferences(name, 0).edit().clear()
        for (k in o.keys()) {
            val a = o.optJSONArray(k) ?: continue
            when (a.optString(0)) {
                "s" -> ed.putString(k, a.optString(1))
                "i" -> ed.putInt(k, a.optInt(1))
                "l" -> ed.putLong(k, a.optLong(1))
                "b" -> ed.putBoolean(k, a.optBoolean(1))
                "f" -> ed.putFloat(k, a.optDouble(1).toFloat())
                "set" -> ed.putStringSet(k, a.optJSONArray(1)?.let { s -> (0 until s.length()).map { s.optString(it) }.toSet() } ?: emptySet())
            }
        }
        ed.commit()
    }
    LogoPacks.load(c, true)
}

fun importConfig(text: String): Pair<List<Source>, Cfg>? {
    return try {
        val j = JSONObject(text)
        if (j.optString("app") != "iptv-tv") return null
        val a = j.getJSONArray("sources")
        val list = (0 until a.length()).map {
            srcFromJson(a.getJSONObject(it))
        }
        Pair(list, cfgFromJson(j.getJSONObject("cfg")))
    } catch (ex: Exception) {
        null
    }
}

// Applique noms, ID EPG, catégories, masquage, ordre, et résout le logo :
// logo manuel > (selon la priorité choisie) logo de la liste ou logo du guide XMLTV.
fun applyCfg(src: List<Channel>, g: Cfg, icons: Map<String, String>): List<Channel> {
    val pos = HashMap<Int, Int>()
    g.order.forEachIndexed { i, id -> pos[id] = i }
    val del = g.deleted.toHashSet()
    // Flux d'une autre version, choisie à la main : la chaîne garde numéro, nom, logo, guide et place.
    // Version disparue de la liste du fournisseur : retour automatique au flux d'origine.
    val byId: Map<Int, Channel> = if (g.ov.values.any { it.src != 0 }) src.associateBy { it.id } else emptyMap()
    return src.filter { it.id !in del }.mapIndexed { i, c ->
        val o = g.ov[c.id]
        val eid = (o?.epg ?: "").ifBlank { c.epgId }
        val gi = icons[eid] ?: ""
        val auto = if (g.logoPrio == "xmltv") gi.ifBlank { c.icon } else c.icon.ifBlank { gi }
        // Autre version : le direct joue la version choisie ; le replay vient de celle qui l'a (d'origine en priorité).
        val v = o?.src?.takeIf { it != 0 && it != c.id }?.let { byId[it] }
        val c2 = c.copy(
            name = (o?.name ?: "").ifBlank { c.name },
            icon = (o?.logo ?: "").let { if (it.isBlank() || LogoPacks.gone(it)) auto else it },
            epgId = eid,
            cat = (o?.cat ?: "").ifBlank { c.cat },
            hidden = o?.hidden ?: false,
            invert = o?.inv ?: false,
            url = v?.url ?: c.url,
            arch = if (v == null || c.arch > 0) c.arch else v.arch,
            arcUrl = if (v != null && c.arch > 0) c.url else ""
        )
        Pair(pos[c.id] ?: (g.order.size + i), c2)
    }.sortedBy { it.first }.let { l ->
        // « All » = les catégories dans leur ordre, chacune avec ses chaînes (comme Sky / TiviMate) : une chaîne nouvelle
        // ou renumérotée par le fournisseur (absente de l'ordre gardé) va au bout de SA catégorie, pas tout en bas de la liste.
        val n = g.order.size
        val cats = LinkedHashMap<String, ArrayList<Channel>>()
        for ((p, c) in l) if (p < n) cats.getOrPut(c.cat) { ArrayList() }.add(c)
        for ((p, c) in l) if (p >= n) cats.getOrPut(c.cat) { ArrayList() }.add(c)
        cats.values.flatten()
    }
}

// ---- Pays : regroupe les catégories (UK / Spain / France / Other) ----
val COUNTRY_CODES = listOf("UK", "ES", "FR", "BE", "PT", "DE", "IT", "NL", "TR", "OTHER")

// Pays ajoutés à la main : code "@Nom" (le nom est affiché tel quel). Rangés avant « Other ».
fun isOwnCountry(c: String) = c.startsWith("@")
fun allCountryCodes(g: Cfg): List<String> = coSorted(COUNTRY_CODES.dropLast(1) + g.countries + "OTHER", g.coOrder)
fun countryOrder(has: Set<String>, g: Cfg): List<String> =
    coSorted((COUNTRY_CODES.dropLast(1) + has.filter { isOwnCountry(it) }.sortedBy { it.lowercase() } + "OTHER").filter { it in has }, g.coOrder)

// Ordre choisi à la main d'abord, puis les pays qui n'y sont pas encore (ordre de l'app) ; « Other », les restes, toujours en dernier.
fun coSorted(l: List<String>, pref: List<String>): List<String> {
    if (pref.isEmpty()) return l
    val p = pref.filter { it in l && it != "OTHER" }.distinct()
    return p + l.filter { it !in p && it != "OTHER" } + l.filter { it == "OTHER" }
}
// Déplace un pays d'un cran dans la liste affichée ; les pays rangés mais absents en ce moment gardent leur suite.
fun coMove(shown: List<String>, pref: List<String>, k: String, dir: Int): List<String> {
    val l = shown.filter { it != "OTHER" }.toMutableList()
    val i = l.indexOf(k)
    val j = i + dir
    if (i < 0 || j !in l.indices) return pref
    l[i] = l[j]; l[j] = k
    return l + pref.filter { it !in l }
}

fun countryLabel(c: String): String = if (isOwnCountry(c)) c.drop(1) else tr(countryEn(c))
private fun countryEn(c: String): String = when (c) {
    "" -> "All countries"
    "UK" -> "UK"
    "ES" -> "Spain"
    "FR" -> "France"
    "BE" -> "Belgium"
    "PT" -> "Portugal"
    "DE" -> "Germany"
    "IT" -> "Italy"
    "NL" -> "Netherlands"
    "TR" -> "Turkey"
    else -> "Other"
}

// EN / ENG / ENGLISH / US : films et séries en anglais (VOD) rangés avec le Royaume-Uni.
private val UK_W = setOf("UK", "GB", "GBR", "BRITAIN", "ENGLAND", "SCOTLAND", "WALES", "EN", "ENG", "ENGLISH", "US", "USA")
private val ES_W = setOf("ES", "ESP", "SPAIN", "ESPANA", "ESPAÑA", "ESPANOL", "ESPAÑOL")
private val FR_W = setOf("FR", "FRA", "FRANCE", "FRANCAIS", "FRANÇAIS")
private val BE_W = setOf("BE", "BEL", "BELGIUM", "BELGIQUE", "BELGIE", "BELGIË", "BELGICA", "BELGIEN")
private val PT_W = setOf("PT", "PRT", "POR", "PORTUGAL", "PORTUGUES", "PORTUGUÊS")
private val DE_W = setOf("DEU", "GER", "GERMANY", "GERMAN", "DEUTSCHLAND", "DEUTSCH", "ALLEMAGNE", "ALEMANIA")
private val IT_W = setOf("ITA", "ITALY", "ITALIA", "ITALIAN", "ITALIANO", "ITALIE")
private val NL_W = setOf("NL", "NLD", "NETHERLANDS", "HOLLAND", "NEDERLAND", "DUTCH", "PAYS-BAS")
private val TR_W = setOf("TR", "TUR", "TURKEY", "TURKIYE", "TÜRKIYE", "TURKISH", "TURK", "TÜRK", "TURQUIE")

// Détecte le pays d'après le nom de la catégorie ("EU- FR CINEMA", "24/7| FR PLUTO", "UK | Sports"...).
fun detectCountry(cat: String): String {
    val t = cat.uppercase().split(Regex("[^\\p{L}]+"))
    for (w in t) {
        if (w in FR_W) return "FR"
        if (w in UK_W) return "UK"
        if (w in ES_W) return "ES"
        if (w in BE_W) return "BE"
        if (w in PT_W) return "PT"
        if (w in DE_W) return "DE"
        if (w in IT_W) return "IT"
        if (w in NL_W) return "NL"
        if (w in TR_W) return "TR"
    }
    // "DE" seul est aussi un mot courant (« cine de ... ») : il ne compte qu'en premier mot de la catégorie.
    if (t.firstOrNull { it.isNotEmpty() } == "DE") return "DE"
    // "IT" seul aussi (mot anglais) : seulement en premier mot (« IT | RAI », « IT: Sport »).
    if (t.firstOrNull { it.isNotEmpty() } == "IT") return "IT"
    return "OTHER"
}

fun countryOf(cat: String, g: Cfg): String {
    val m = g.catCountry[cat]
    return if (!m.isNullOrBlank()) m else detectCountry(cat)
}

// country = "" : toutes les chaînes.
fun filterCountry(chs: List<Channel>, country: String, g: Cfg): List<Channel> {
    if (country.isEmpty()) return chs
    val memo = HashMap<String, Boolean>()
    return chs.filter { c -> memo.getOrPut(c.cat) { countryOf(c.cat, g) == country } }
}

fun countriesPresent(chs: List<Channel>, g: Cfg): List<String> {
    val has = HashSet<String>()
    for (cat in chs.map { it.cat }.distinct()) has.add(countryOf(cat, g))
    return countryOrder(has, g)
}

// Nouvelle catégorie : si le même nom existe déjà dans un AUTRE pays (ex. « Events » en Espagne, créée ici en France),
// on crée une catégorie distincte au nom identique à l'écran (un caractère invisible la différencie).
// Sans ça, les deux pays partageaient la même catégorie et elle passait d'un pays à l'autre.
fun newCatName(g: Cfg, name: String, existing: Collection<String>): String {
    if (g.country.isEmpty()) return name
    val have = existing.toHashSet().apply { addAll(g.cats) }
    var n = name
    while (n in have && countryOf(n, g) != g.country) n += "\u200B"
    return n
}

// Catégorie renommée : elle garde son pays. Souvent il n'était lisible que dans l'ancien nom (« NL | Sport » -> « Sport ») ;
// sans ça, « BE | Sport » renommée pareil tombait dans la même catégorie. Même nom, même pays : réunies, comme avant.
// Rend le nom à utiliser et le pays à noter (null : rien à noter, le nom suffit ou le pays est inconnu).
fun renamedCat(g: Cfg, from: String, to: String, existing: Collection<String>): Pair<String, String?> {
    val set = g.catCountry[from]?.takeIf { it.isNotBlank() }
    val co = set ?: detectCountry(to).takeIf { it != "OTHER" } ?: detectCountry(from)
    if (set == null && co == "OTHER") return to to null
    val have = existing.toHashSet().apply { addAll(g.cats); remove(from) }
    var n = to
    while (n in have && countryOf(n, g) != co) n += "\u200B"
    return n to (if (set != null || detectCountry(n) != co) co else null)
}

// Une catégorie créée pendant qu'un pays est choisi rejoint ce pays.
fun withCountry(g: Cfg, name: String): Cfg =
    if (g.country.isNotEmpty() && countryOf(name, g) != g.country) g.copy(catCountry = g.catCountry + (name to g.country)) else g

// Passe au pays suivant : All -> UK -> Spain -> France -> Belgium -> Portugal -> Germany -> Other -> All (seuls les pays présents).
fun cycleCountry(g: Cfg, chs: List<Channel>): Cfg {
    val l = listOf("") + countriesPresent(chs, g)
    val i = l.indexOf(g.country).coerceAtLeast(0)
    return g.copy(country = l[(i + 1) % l.size])
}

private val TAGS = Regex("\\b(hd|fhd|uhd|4k|sd|hevc|h265|raw|vip|backup)\\b")
private val NONALNUM = Regex("[^\\p{L}\\p{N}]")

fun mkey(s: String): String = NONALNUM.replace(TAGS.replace(s.lowercase(), " "), "")

// Préfixes du fournisseur ("UK 4K- ", "FR | ", "|FR| "...) : un début de nom suivi d'un séparateur, répété sur beaucoup de chaînes.
private val PFX = Regex("^\\s*([^-:|»>]{1,14}?)\\s*[-:|»>]+\\s+(?=\\S)")

// Sans espace après le séparateur (« NL 4K-NPO 1 », « FR|TF1 ») : seulement un code pays en capitales, avec ou sans qualité
// (sinon « Canal-J » ou « C-Star » y passeraient).
private val PFX_TIGHT = Regex("^\\s*([A-Z]{2,3}\\s+(?:8K|4K|UHD|QHD|FHD|HD|SD|HEVC|RAW|VIP)|(?!TV)[A-Z]{2})[-:|»>](?=[\\p{L}\\p{N}])")
private fun pfxOf(name: String): MatchResult? = PFX.find(name) ?: PFX_TIGHT.find(name)

fun detectPrefixes(all: List<Channel>): Set<String> {
    val cnt = HashMap<String, Int>()
    val sure = HashSet<String>()      // pays + qualité collés au nom : sans ambiguïté, même sur un petit groupe d'une grande liste
    for (c in all) {
        val wide = PFX.find(c.name)
        val m = wide ?: PFX_TIGHT.find(c.name) ?: continue
        val p = m.groupValues[1].trim().lowercase()
        if (p.isNotEmpty()) cnt[p] = (cnt[p] ?: 0) + 1
        if (wide == null && ' ' in p) sure.add(p)
    }
    val min = maxOf(5, all.size / 200)
    return cnt.filter { it.value >= (if (it.key in sure) 5 else min) }.keys
}

fun stripPrefixes(name: String, prefixes: Set<String>): String {
    var s = name
    repeat(2) {
        val m = pfxOf(s)
        if (m != null && m.groupValues[1].trim().lowercase() in prefixes) s = s.substring(m.range.last + 1)
    }
    return s
}

// Étiquettes entre parenthèses ou crochets devant le nom : « (UK) (MAX) TNT Sport 1 (FHD) », « [FR] TF1 », « |UK| BBC One ».
private val LABELS = Regex("^\\s*(?:(?:\\([^()]{1,16}\\)|\\[[^\\[\\]]{1,16}\\]|\\|[^|]{1,16}\\|)\\s*)+(?=\\S)")
// Nom sans ces étiquettes ni préfixe du fournisseur (« UK - »), dans n'importe quel ordre. Un nom qui ne serait que ça reste entier.
fun bareName(name: String, prefixes: Set<String>): String {
    var s = name
    repeat(3) {
        val t = stripPrefixes(LABELS.replaceFirst(s, ""), prefixes)
        if (t == s || t.none { it.isLetterOrDigit() }) return s
        s = t
    }
    return s
}
// Clé souple pour retrouver une chaîne dans un guide : accents, qualité (FHD, 50fps…), « One » / « 1 », « & » / « and »,
// « + » / « plus » et « Sport » / « Sports » ne comptent pas.
private val LOOSE_AND = Regex("\\b(?:and|et|y|und)\\b")
private val LOOSE_SPORT = Regex("\\bsports\\b")
private val LOOSE_TAGS = Regex("\\b(?:sd|hd|fhd|uhd|qhd|4k|8k|hevc|h\\.?26[45]|x26[45]|\\d{2,3}\\s?fps|fps|backup|raw|hq|lq|1080[pi]?|720p?|2160p?|vip)\\b")
private val LOOSE_ACC = Regex("\\p{Mn}+")
fun looseKey(s: String): String {
    var t = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(LOOSE_ACC, "")
    t = numWords(LOOSE_TAGS.replace(t, " ")).replace("&", " ").replace(LOOSE_AND, " ").replace(LOOSE_SPORT, "sport").replace("+", " plus ")
    return NONALNUM.replace(t, "")
}
// Nom nettoyé pour la recherche dans le guide : sans préfixe du fournisseur ni étiquettes (HD, 4K...).
fun searchName(name: String, all: List<Channel>): String {
    val s = bareName(name, detectPrefixes(all))
    return Regex("\\b(hd|fhd|uhd|4k|sd|hevc|h265|raw|vip|backup)\\b", RegexOption.IGNORE_CASE).replace(s, " ")
        .replace(Regex("\\(\\s*\\)|\\[\\s*\\]"), " ").replace(Regex("\\s+"), " ").trim(' ', '-', ':', '|', '.')
}

// "BBC One" et "BBC 1" donnent la même clé.
private val NUMW = Regex("\\b(one|two|three|four|five|six|seven|eight|nine)\\b")
fun numWords(s: String): String = NUMW.replace(s.lowercase()) {
    when (it.value) { "one" -> "1"; "two" -> "2"; "three" -> "3"; "four" -> "4"; "five" -> "5"; "six" -> "6"; "seven" -> "7"; "eight" -> "8"; else -> "9" }
}

// Associe automatiquement les chaînes sans ID EPG valide au guide, par comparaison des noms.
// ID réservé : « pas de guide pour cette chaîne » (choisi par l'utilisateur ; jamais remplacé automatiquement).
const val NO_GUIDE = "-"

// Pays indiqué par la fin d'un ID de guide (« NationalGeographic.uk », « NatGeo.fr »…) ; "" si aucun.
private val ID_CTY = mapOf("uk" to "UK", "gb" to "UK", "es" to "ES", "fr" to "FR", "be" to "BE", "pt" to "PT",
    "de" to "DE", "it" to "IT", "nl" to "NL", "tr" to "TR", "us" to "US")
private fun idCountry(id: String): String {
    val t = id.substringAfterLast('.', "").lowercase().trim()
    return ID_CTY[t] ?: ""
}

// has : ID qui ont vraiment des programmes (vide = inconnu). Un guide peut annoncer une chaîne sans rien donner pour elle.
fun autoMatch(all: List<Channel>, g: Cfg, guide: List<GuideCh>, has: Set<String> = emptySet()): Pair<Cfg, Int> {
    val ids = guide.map { it.id }.toHashSet()
    // Rapprochement par nom, attentif au pays : pour chaque nom, toutes les chaînes de guide qui le portent (dans l'ordre des guides).
    val idx = HashMap<String, MutableList<String>>()
    // Même table avec les noms écrits en entier (EpgNames), essayée après le nom exact.
    val idx2 = HashMap<String, MutableList<String>>()
    fun put(m: HashMap<String, MutableList<String>>, k: String, id: String) {
        if (k.isEmpty()) return
        val l = m.getOrPut(k) { ArrayList(2) }
        if (id !in l) l.add(id)
    }
    for (x in guide) {
        for (k in listOf(mkey(x.name), mkey(x.id), mkey(numWords(x.name)))) put(idx, k, x.id)
        for (k in EpgNames.guide(x.name, x.id)) put(idx2, k, x.id)
    }
    // Chaîne d'un pays connu : jamais une chaîne de guide d'un autre pays. Parmi les autres : celles qui ont des programmes,
    // puis celles du même pays, puis l'ordre des clés et des guides. Pays inconnu ou ajouté à la main : la première trouvée.
    fun pick(l: List<String>, cty: String): String? {
        val free = cty.isEmpty() || cty == "OTHER" || isOwnCountry(cty)
        val ok = if (free) l else l.filter { idCountry(it).let { c -> c == cty || c.isEmpty() } }
        if (ok.isEmpty()) return null
        return ok.withIndex().minWithOrNull(compareBy({ if (has.isEmpty() || it.value in has) 0 else 1 }, { if (free || idCountry(it.value) == cty) 0 else 1 }, { it.index }))?.value
    }
    val prefixes = detectPrefixes(all)
    var n = 0
    val ov = HashMap(g.ov)
    for (c in all) {
        val known = c.epgId.isNotBlank() && c.epgId in ids
        if (known && (has.isEmpty() || c.epgId in has)) continue
        // Un ID choisi à la main n'est jamais remplacé par le rapprochement automatique.
        if (!(ov[c.id]?.epg).isNullOrBlank()) continue
        val tail = c.name.substringAfterLast('|').substringAfterLast(':')
        val bare = stripPrefixes(c.name, prefixes)
        // Sans les étiquettes entre parenthèses ; elles donnent aussi le pays quand la catégorie ne le dit pas (Irlande : guide du Royaume-Uni).
        val b2 = bareName(c.name, prefixes)
        val cat = countryOf(c.cat, g)
        val cty = if (cat.isEmpty() || cat == "OTHER") {
            val lab = c.name.dropLast(b2.length)
            if (IRL.containsMatchIn(lab)) "UK" else detectCountry(lab)
        } else cat
        val l = LinkedHashSet<String>()
        for (k in listOf(mkey(c.name), mkey(bare), mkey(tail), mkey(numWords(bare)), mkey(numWords(c.name)))) idx[k]?.let { l.addAll(it) }
        for (k in EpgNames.channel(b2)) idx2[k]?.let { l.addAll(it) }
        val hit = pick(l.toList(), cty) ?: continue
        // L'ID du fournisseur existe mais n'a aucun programme : remplacé seulement par un ID qui en a.
        if (known && hit !in has) continue
        if (hit == c.epgId) continue
        ov[c.id] = (ov[c.id] ?: Ov()).copy(epg = hit)
        n++
    }
    return Pair(g.copy(ov = ov), n)
}
private val IRL = Regex("(?i)\\b(?:IE|IRL|IRELAND)\\b")

// Historique : les 10 dernières chaînes regardées (la plus récente en premier).
fun loadHist(c: Context): List<Int> {
    val s = c.getSharedPreferences("hist", 0).getString("j", null) ?: return emptyList()
    return try {
        val a = JSONArray(s)
        (0 until a.length()).map { a.getInt(it) }
    } catch (ex: Exception) {
        emptyList()
    }
}

fun saveHist(c: Context, l: List<Int>) {
    c.getSharedPreferences("hist", 0).edit().putString("j", JSONArray(l).toString()).apply()
}

fun pushHist(h: List<Int>, id: Int): List<Int> = (listOf(id) + h.filter { it != id }).take(10)


// Déplace des catégories entières (blocs de chaînes). Seules les catégories visibles comptent :
// les catégories masquées gardent leur place.
private fun rebuildOrder(g: Cfg, all: List<Channel>, names: List<String>, newVis: List<String>): Cfg {
    val vis = newVis.iterator()
    val by = all.groupBy { it.cat }
    val final = names.map { n -> if (by[n]?.any { !it.hidden } == true) vis.next() else n }
    return g.copy(order = final.flatMap { n -> by[n]?.map { it.id } ?: emptyList() })
}

fun moveCats(g: Cfg, all: List<Channel>, cats: Set<String>, dir: Int): Cfg {
    val names = all.map { it.cat }.distinct()
    val by = all.groupBy { it.cat }
    val v = names.filter { n -> by[n]?.any { !it.hidden } == true }.toMutableList()
    val seq = if (dir < 0) v.indices else v.indices.reversed()
    for (i in seq) {
        if (v[i] !in cats) continue
        val j = i + dir
        if (j !in v.indices || v[j] in cats) continue
        val t = v[i]; v[i] = v[j]; v[j] = t
    }
    return rebuildOrder(g, all, names, v)
}

// Place les catégories cochées juste sous une autre (after = null : tout en haut), dans l'ordre où elles étaient.
fun placeCatsAfter(g: Cfg, all: List<Channel>, cats: Set<String>, after: String?): Cfg {
    val names = all.map { it.cat }.distinct()
    val by = all.groupBy { it.cat }
    val v = names.filter { n -> by[n]?.any { !it.hidden } == true }
    val moved = v.filter { it in cats }
    val rest = v.filter { it !in cats }
    val at = if (after == null) -1 else rest.indexOf(after)
    return rebuildOrder(g, all, names, rest.take(at + 1) + moved + rest.drop(at + 1))
}

fun moveCatsEdge(g: Cfg, all: List<Channel>, cats: Set<String>, top: Boolean): Cfg {
    val names = all.map { it.cat }.distinct()
    val by = all.groupBy { it.cat }
    val v = names.filter { n -> by[n]?.any { !it.hidden } == true }
    val moved = v.filter { it in cats }
    val rest = v.filter { it !in cats }
    return rebuildOrder(g, all, names, if (top) moved + rest else rest + moved)
}

// Applique une modification à plusieurs chaînes en une seule copie de la table (rapide même avec des milliers de chaînes).
fun setOvMany(ov: Map<Int, Ov>, chs: Iterable<Channel>, f: (Ov) -> Ov): Map<Int, Ov> {
    val m = HashMap(ov)
    for (c in chs) m[c.id] = f(m[c.id] ?: Ov())
    return m
}


// Catégorie masquée : le masquage est noté chaîne par chaîne, donc une chaîne ajoutée ensuite par le fournisseur (ou rangée
// par lui dans cette catégorie) la faisait revenir, seule dedans. À chaque mise à jour, ces chaînes-là sont masquées aussi.
// Une seule chaîne restée visible dans la catégorie : elle n'est pas masquée, la nouvelle se montre.
fun hiddenNew(old: List<Channel>, new: List<Channel>, g: Cfg): List<Int> {
    if (old.isEmpty()) return emptyList()
    val del = g.deleted.toHashSet()
    fun gone(c: Channel) = c.id in del || g.ov[c.id]?.hidden == true
    fun eff(c: Channel) = g.ov[c.id]?.cat.orEmpty().ifBlank { c.cat }
    val was = old.associateBy { it.id }
    val srcs = old.mapTo(HashSet()) { it.src }
    val byEff = old.groupBy { eff(it) }
    val byRaw = old.groupBy { it.cat }      // catégorie renommée puis masquée : la nouvelle chaîne porte encore le nom d'origine
    return new.filter { c ->
        val b = was[c.id]
        val o = g.ov[c.id]
        // Source ajoutée à l'instant, chaîne déjà masquée, rangée à la main, ou déjà connue à la même place : rien à faire.
        if (c.src !in srcs || gone(c) || !o?.cat.isNullOrBlank() || (if (b != null) b.cat == c.cat else o != null)) false
        else {
            val l = (byEff[c.cat] ?: byRaw[c.cat]).orEmpty().filter { it.id != c.id }
            val mine = l.filter { it.src == c.src }.ifEmpty { l }
            mine.isNotEmpty() && mine.all { gone(it) }
        }
    }.map { it.id }
}

// Chaînes changées de catégorie : elles passent à la fin de leur nouvelle catégorie,
// pour que les numéros restent à la suite (pas de trou dans l'ancienne catégorie, pas de numéro isolé dans la nouvelle).
fun orderToCat(all: List<Channel>, ids: Set<Int>, cat: String): List<Int> {
    val rest = all.filter { it.id !in ids }
    val moved = all.filter { it.id in ids }
    val last = rest.indexOfLast { it.cat == cat }
    val out = ArrayList<Int>(all.size)
    if (last < 0) {
        rest.forEach { out.add(it.id) }
        moved.forEach { out.add(it.id) }
    } else {
        rest.forEachIndexed { i, c ->
            out.add(c.id)
            if (i == last) moved.forEach { out.add(it.id) }
        }
    }
    return out
}


// ---- Autres versions d'une chaîne (SD / HD / FHD…) : appui long → « Other version » ----
// Même nom une fois les marques de qualité retirées, même pays, et même ID du guide quand les deux en ont un.
// Les chaînes masquées comptent aussi (une version cachée peut marcher quand l'autre bloque).
object Versions {
    private val TAGS = Regex("(?i)\\b(sd|hd|fhd|uhd|qhd|4k|8k|hevc|h\\.?26[45]|x26[45]|\\d{2,3}\\s?fps|fps|backup|bk|raw|hq|lq|1080[pi]?|720p?|2160p?|multi|vip)\\b")
    private val KEYS = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun reset() = KEYS.clear()      // préfixes de la playlist changés : les noms de base aussi
    // Expressions préparées une seule fois (avant : recréées pour chaque chaîne, plusieurs secondes sur une grosse liste).
    private val RX_BR = Regex("[\\[\\]()|{}]")
    private val RX_SEP = Regex("[^\\p{L}\\p{N}+]+")
    private val RX_SP = Regex("\\s+")
    // Étiquettes « (UK) (MAX) » retirées et nom écrit en entier (EpgNames) : « (IE) (NOWTV) Alibi (HD) » = « U&Alibi »,
    // « TNT Sport 1 » = « TNT Sports 1 », « BBC1 » = « BBC One »… « +1 » et les numéros comptent toujours.
    fun key(name: String): String = KEYS.getOrPut(name) {
        val n = bareName(name, NamePfx.set).ifBlank { name }.filter { Character.getType(it) != Character.MODIFIER_LETTER.toInt() }   // ᴴᴰ, ᶠᴴᴰ…
        val base = TAGS.replace(n.replace(RX_BR, " "), " ").replace(RX_SEP, " ").trim().replace(RX_SP, " ")
        EpgNames.key(TAGS.replace(EpgNames.keepUhd(n.replace(RX_BR, " ")), " ")).ifEmpty { base.lowercase() }
    }
    fun of(c: Channel, all: List<Channel>, g: Cfg): List<Channel> {
        val k = key(c.name)
        if (k.isBlank()) return emptyList()
        val shut = if (Lock.need) g.lockCats.toHashSet() else emptySet<String>()   // versions rangées dans une catégorie verrouillée : pas proposées
        val co = countryOf(c.cat, g)
        val coMemo = HashMap<String, String>()   // pays par catégorie, calculé une fois
        return all.filter {
            it.id != c.id && it.cat !in shut && key(it.name) == k && coMemo.getOrPut(it.cat) { countryOf(it.cat, g) } == co
            // L'ID de guide ne compte pas : un même guide en a souvent deux pour une chaîne (« SkySp.F1.uk », « SkySp.F1.HD.uk »).
        }.distinctBy { it.url }
    }
    // « Delete hidden channels » : masquées à supprimer (first) et nombre gardé comme versions (second).
    // Gardée : même nom de base qu'une chaîne visible, même pays ;
    // ou version en cours d'utilisation par une chaîne (« Other version »).
    fun junkHidden(all: List<Channel>, g: Cfg): Pair<List<Channel>, Int> {
        val used = g.ov.values.map { it.src }.filter { it != 0 }.toHashSet()
        val coMemo = HashMap<String, String>()
        fun co(cat: String) = coMemo.getOrPut(cat) { countryOf(cat, g) }
        val vis = HashMap<String, MutableList<Channel>>()
        for (c in all) if (!c.hidden) { val k = key(c.name); if (k.isNotBlank()) vis.getOrPut(k) { ArrayList() }.add(c) }
        val junk = ArrayList<Channel>()
        var kept = 0
        for (h in all) {
            if (!h.hidden) continue
            val k = key(h.name)
            val isVer = h.id in used || (k.isNotBlank() && vis[k]?.any { v -> co(v.cat) == co(h.cat) } == true)
            if (isVer) kept++ else junk.add(h)
        }
        return junk to kept
    }
    // Qualité lisible dans le nom (pour la liste) : UHD / 4K / FHD / HD / SD, sinon "".
    fun quality(name: String): String {
        val u = name.uppercase()
        return listOf("UHD", "4K", "FHD", "HEVC", "HD", "SD").firstOrNull { Regex("(^|[^A-Z])$it([^A-Z]|$)").containsMatchIn(u) } ?: ""
    }
}
