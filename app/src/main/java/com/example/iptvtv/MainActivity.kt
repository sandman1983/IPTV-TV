package com.example.iptvtv

import android.os.Bundle
import android.util.Xml
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import kotlinx.coroutines.launch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.zIndex
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.media3.common.C
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.GZIPInputStream

private val MUTED: Color get() = Th.dark(Color(0xFFB0B8C8))

data class Channel(
    val id: Int, val name: String, val icon: String, val epgId: String, val cat: String,
    val hidden: Boolean = false, val url: String = "", val src: String = "",
    val invert: Boolean = false,
    // Replay (catchup) : nombre de jours gardés par le fournisseur, 0 = pas de replay.
    val arch: Int = 0,
    // Autre version choisie : flux dont vient le replay (celui d'origine s'il a le replay) ; "" = url.
    val arcUrl: String = ""
)

// Logos inversés (numéro de chaîne -> logo) : un enregistrement ne garde que l'adresse du logo, pas ce réglage.
object InvLogos {
    @Volatile var map: Map<Int, String> = emptyMap()
    fun of(r: Rec): Boolean = r.logo.isNotBlank() && map[r.chId] == r.logo
}

// Inverse les couleurs du logo (RVB), en gardant la transparence.
fun invFilter(on: Boolean): androidx.compose.ui.graphics.ColorFilter? =
    if (!on) null else androidx.compose.ui.graphics.ColorFilter.colorMatrix(
        androidx.compose.ui.graphics.ColorMatrix(floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f
        ))
    )

data class Prog(
    val title: String, val sub: String, val cat: String, val icon: String,
    val start: Long, val stop: Long, val desc: String = ""
)

data class GuideCh(val id: String, val name: String, val icon: String)

// Chaînes supprimées (avec "Delete hidden channels"), pour les afficher dans "Show / Hide".
object DeletedChans { var list: List<Channel> = emptyList() }

// Guide : liste de programmes par chaîne ; "en cours" et "à suivre" sont calculés à l'heure actuelle.
class Epg(val progs: Map<String, List<Prog>>, val chans: List<GuideCh> = emptyList(), val cut: Boolean = false) {   // cut : guide lu en partie
    val icons: Map<String, String> by lazy {
        chans.filter { it.icon.isNotBlank() }.associate { it.id to it.icon }
    }

    // "En cours" calculé une seule fois par chaîne pour ce guide, puis relu instantanément.
    // Le guide est recréé toutes les 30 s (touch), donc la réponse n'a jamais plus de 30 s de retard.
    private val nowCache = java.util.concurrent.ConcurrentHashMap<String, Any>()
    private object NoProg

    // Premier programme qui finit après l'instant t (les listes sont triées par heure de début).
    private fun firstEndingAfter(l: List<Prog>, t: Long): Int {
        var lo = 0
        var hi = l.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (l[mid].stop <= t) lo = mid + 1 else hi = mid
        }
        return lo
    }

    fun now(id: String): Prog? {
        val c = nowCache[id]
        if (c != null) return c as? Prog
        val t = System.currentTimeMillis()
        val l = progs[id]
        var found: Prog? = null
        if (l != null && l.isNotEmpty()) {
            var i = firstEndingAfter(l, t)
            // Quelques programmes peuvent se chevaucher : on vérifie les suivants proches.
            while (i < l.size && i < firstEndingAfter(l, t) + 4) {
                val p = l[i]
                if (p.start <= t && t < p.stop) { found = p; break }
                if (p.start > t) break
                i++
            }
        }
        nowCache[id] = found ?: NoProg
        return found
    }

    fun upcoming(id: String, n: Int): List<Prog> {
        val t = System.currentTimeMillis()
        val l = progs[id] ?: return emptyList()
        var i = firstEndingAfter(l, t)
        while (i < l.size && l[i].start <= t) i++
        return if (i >= l.size) emptyList() else l.subList(i, minOf(l.size, i + n)).toList()
    }

    fun touch(): Epg = Epg(progs, chans)
}

// Doublons d'un même guide : deux programmes qui commencent exactement à la même heure sur une chaîne.
// On garde celui qui a une image, puis la plus longue description. Les programmes courts ne sont pas touchés.
fun dedupEpg(e: Epg): Epg = Epg(
    e.progs.mapValues { (_, l) ->
        l.groupBy { it.start }.values.map { g ->
            if (g.size == 1) g[0]
            else g.maxWithOrNull(compareBy<Prog>({ it.icon.isNotBlank() }, { it.desc.length }, { it.title.length }))!!
        }.sortedBy { it.start }.let { sorted ->
            // Fournisseur fautif : fin == début (durée nulle). On prend le début du programme suivant comme fin.
            sorted.mapIndexed { i, p ->
                if (p.stop > p.start) p
                else {
                    val nx = sorted.drop(i + 1).firstOrNull { it.start > p.start }
                    p.copy(stop = nx?.start ?: (p.start + 60 * 60000L))
                }
            }
        }
    },
    e.chans
)

// Décale les horaires des chaînes concernées (clé : ID EPG, valeur : minutes).
fun shiftEpg(e: Epg, sh: Map<String, Int>): Epg {
    if (sh.isEmpty() || sh.values.all { it == 0 }) return e
    return Epg(e.progs.mapValues { (id, l) ->
        val m = sh[id] ?: 0
        if (m == 0) l else l.map { it.copy(start = it.start + m * 60000L, stop = it.stop + m * 60000L) }
    }, e.chans)
}

// Fusionne deux guides : le premier a la priorité.
fun mergeEpg(a: Epg, b: Epg): Epg {
    val ids = a.chans.map { it.id }.toHashSet()
    return Epg(b.progs + a.progs, a.chans + b.chans.filter { it.id !in ids })
}

private var startChecked = false

fun norm(h: String): String {
    val t = h.trim().trimEnd('/')
    return if (t.startsWith("http")) t else "http://$t"
}

// Lecture d'une adresse avec un délai maximum : un serveur qui ne répond plus donne une erreur au lieu de bloquer pour toujours.
private fun openLimited(url: String): java.io.InputStream =
    URL(url).openConnection().apply { connectTimeout = 20_000; readTimeout = 45_000 }.let { c0 ->
        // Android ne suit pas une adresse qui passe de http à https (ou l'inverse) : on la suit nous-mêmes.
        var c = c0
        for (k in 0 until 5) {
            val h = c as? java.net.HttpURLConnection ?: break
            if (h.responseCode !in 300..399) break
            val to = h.getHeaderField("Location") ?: break
            val next = URL(h.url, to)
            h.disconnect()
            c = next.openConnection().apply { connectTimeout = 20_000; readTimeout = 45_000 }
        }
        c.getInputStream()
    }

fun get(url: String): String = openLimited(url).bufferedReader().use { it.readText() }

fun JSONObject.str(k: String): String = if (isNull(k)) "" else optString(k)

fun hm(ms: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))

// Heure précédée du jour quand ce n'est pas aujourd'hui.
fun dayHm(ms: Long): String {
    val f = SimpleDateFormat("yyyyMMdd", Locale.US)
    return if (f.format(Date(ms)) == f.format(Date())) hm(ms)
    else SimpleDateFormat("EEE d MMM HH:mm", Lang.loc).format(Date(ms))
}

// Après un appui long qui ouvre un panneau, la touche OK est encore enfoncée : les composants
// du nouveau panneau doivent ignorer ses répétitions et son relâchement.
object HoldGuard {
    @Volatile var block = false
    @Volatile var since = 0L        // heure de l'appui long
    var sinceUp = 0L                // la même, dans l'horloge des touches
    var last = 0L                   // dernier événement OK de cet appui
    var released = false            // la touche a vraiment été relâchée depuis
}

// Renvoie true si l'événement doit être ignoré (suite d'un appui long déjà traité).
// Un délai fixe ne suffisait pas : un panneau lent à s'ouvrir (Football) recevait la fin de l'appui long après ce délai et la
// prenait pour un nouvel appui (une chaîne était choisie toute seule). Un nouvel appui est donc reconnu à la touche elle-même :
// enfoncée après l'appui long, et relâchée entre les deux (ou plus aucun signe d'elle depuis 0,7 s, si le relâchement s'est perdu).
// Quand une nouvelle fenêtre s'ouvre, l'ancienne reçoit un faux « relâchement » (annulé) : il ne compte pas.
fun holdGuard(ev: KeyEvent): Boolean {
    val k = ev.key
    if (k != Key.DirectionCenter && k != Key.Enter && k != Key.NumPadEnter) return false
    if (!HoldGuard.block) return false
    val n = ev.nativeKeyEvent
    if (ev.type == KeyEventType.KeyDown) {
        if (n.repeatCount == 0 && n.downTime > HoldGuard.sinceUp && (HoldGuard.released || n.eventTime - HoldGuard.last > 700)) {
            HoldGuard.block = false
            return false
        }
    } else if (ev.type == KeyEventType.KeyUp && !n.isCanceled) HoldGuard.released = true
    HoldGuard.last = n.eventTime
    return true
}

// Appui court sur OK = onShort, appui long (environ 0,5 s) = onLong.
fun okLong(ev: KeyEvent, fired: BooleanArray, onShort: () -> Unit, onLong: () -> Unit): Boolean {
    val k = ev.key
    if (k != Key.DirectionCenter && k != Key.Enter && k != Key.NumPadEnter) return false
    val n = ev.nativeKeyEvent
    val rc = n.repeatCount
    if (ev.type == KeyEventType.KeyDown) {
        if (rc == 0) {
            fired[0] = false
            if (HoldGuard.released) HoldGuard.block = false
        } else if (rc == 1 && !fired[0]) {
            fired[0] = true
            HoldGuard.block = true
            HoldGuard.since = System.currentTimeMillis()
            HoldGuard.sinceUp = android.os.SystemClock.uptimeMillis()
            HoldGuard.released = false
            onLong()
        }
        HoldGuard.last = n.eventTime
        return true
    }
    if (ev.type == KeyEventType.KeyUp) {
        // Relâchement annulé (la fenêtre vient de perdre la main) : ce n'est pas un appui court.
        if (n.isCanceled) return true
        if (HoldGuard.block) { HoldGuard.released = true; HoldGuard.last = n.eventTime }
        if (!fired[0]) onShort()
        fired[0] = false
        return true
    }
    return false
}

// Lit un guide XMLTV (.gz ou non) en flux : chaînes du guide (nom, logo) et, pour chaque chaîne,
// tous les programmes de la fenêtre [maintenant - 3 h ; maintenant + 36 h].
class EpgFilter(val ids: Set<String>, val keys: Set<String>)

// Chaînes à garder : celles de la playlist (ID EPG, ID choisi à la main ou nom reconnu comme dans le rapprochement automatique).
fun mkEpgFilter(chs: List<Channel>, ov: Map<Int, Ov>): EpgFilter {
    val ids = HashSet<String>()
    val keys = HashSet<String>()
    for (c in chs) {
        if (c.epgId.isNotBlank()) ids.add(c.epgId)
        val k1 = mkey(c.name)
        val k2 = mkey(c.name.substringAfterLast('|').substringAfterLast(':'))
        if (k1.isNotEmpty()) keys.add(k1)
        if (k2.isNotEmpty()) keys.add(k2)
    }
    for (o in ov.values) if (o.epg.isNotBlank()) ids.add(o.epg)
    return EpgFilter(ids, keys)
}

// Balises de mise en forme Kodi ([COLOR tomato]…[/COLOR], [B], [I], [CR]…) présentes dans certains guides (dobleM).
private val KODI_RX = Regex("\\[/?(COLOR|B|I|UPPERCASE|LOWERCASE|CAPITALIZE|LIGHT|TABS)(\\s[^\\]]*)?\\]", RegexOption.IGNORE_CASE)
private val COMMA_RX = Regex(",(?=\\S)")
private val SEASON_RX = Regex("\\s+T(\\d{1,4})\\s*$")
// Titres « événement » du guide espagnol : DIRECTO, date 13/12/2026, saison sportive T26/27.
private val EV_NOISE_RX = Regex("(?i)\\bdirecto\\b|\\b\\d{1,2}/\\d{1,2}/\\d{2,4}\\b|\\bT\\d{1,2}/\\d{1,2}\\b")
private val EV_LIVE_RX = Regex("(?i)\\bdirecto\\b")
private val EV_YEAR_RX = Regex("(19|20)\\d{2}")
private val EV_YEARSUB_RX = Regex("(19|20)\\d{2}(\\s*\\|.*)?")
private val EV_ROUND_RX = Regex("(?i)^((?:jornada|journée|matchday|ronda|round)\\s*\\d+|J\\d+)\\s*[:·-]\\s*")
private val SPORT_RX = Regex("deport|sport|cricket|críquet", RegexOption.IGNORE_CASE)
private // Titre qui n'est qu'un identifiant ("paris-premiere", "rmc-story") : minuscules reliées par des tirets, une lettre au moins ("9-1-1" est un vrai titre).
val SLUG_RX = Regex("^(?=.*[a-z])[a-z0-9]+(?:-[a-z0-9]+)+$")
val EP_RX = Regex("\\s*\\bT(\\d{1,4})\\s*E(\\d{1,5})\\s*$")
fun kodiClean(s: String): String {
    if (s.indexOf('[') < 0) return s
    return KODI_RX.replace(s.replace("[CR]", "\n", ignoreCase = true), "").replace(Regex("[ \\t]{2,}"), " ").trim()
}

// "(Entretenimiento,Concurso) Programa…" : enlève le genre entre parenthèses au début de la description
// quand c'est le même que la ligne du genre (espaces et majuscules ignorés). "(2019)", "(Doblada)"… restent.
// Le genre peut être au début de la description ou au début d'une des 3 premières lignes ("2026 | 16" puis "(Información,Política) …").
// Fiches techniques ajoutées par certains guides à la description (· Dirección: …, · País: …, Réalisateur : …) : retirées.
private val CREDIT_BULLET_RX = Regex("""[ \t]*[·•][ \t]*[^·•:\n]{2,30}:[^·•\n]*""")
private val CREDIT_LINE_RX = Regex(
    """(?im)^[ \t]*(director(a|es)?|dirección|direccion|reparto|intérpretes|interpretes|país|pais|producción|produccion|productora|guion|guión|música|musica|fotografía|fotografia|montaje|réalisateur|realisateur|réalisation|realisation|scénario|scenario|pays|avec|acteurs|casting|production|musique|cast|country|writer|writers|producer|year|año|annee|année)[ \t]*:.*$"""
)
fun dropCredits(d: String): String {
    if (d.isEmpty()) return d
    val t = d.replace(CREDIT_BULLET_RX, "").replace(CREDIT_LINE_RX, "")
    return t.replace(Regex("""\n{2,}"""), "\n").trim()
}

// Les mêmes fiches, pour la carte d'information du guide : (« Dirección », « … »), dans l'ordre du guide.
fun creditsOf(d: String): List<Pair<String, String>> =
    (CREDIT_BULLET_RX.findAll(d) + CREDIT_LINE_RX.findAll(d)).sortedBy { it.range.first }.mapNotNull { m ->
        val t = m.value.trim().trimStart('·', '•').trim()
        val i = t.indexOf(':')
        val k = t.take(i.coerceAtLeast(0)).trim()
        val v = t.drop(i + 1).trim().trimEnd('.', ',')
        if (i <= 0 || v.isEmpty()) null else k.replaceFirstChar { it.uppercase() } to v
    }.distinct().take(8).toList()

fun dropGenre(d: String, cat: String): String {
    if (cat.isBlank() || d.indexOf('(') < 0) return d
    fun k(x: String) = x.filter { !it.isWhitespace() }.lowercase()
    val kc = k(cat)
    var start = 0
    for (n in 0 until 3) {
        var i = start
        while (i < d.length && (d[i] == ' ' || d[i] == '\t')) i++
        if (i < d.length && d[i] == '(') {
            val end = d.indexOf(')', i)
            if (end > i && end - i < 120 && k(d.substring(i + 1, end)) == kc) {
                var j = end + 1
                while (j < d.length && (d[j] == ' ' || d[j] == '\t')) j++
                return d.substring(0, i) + d.substring(j)
            }
        }
        val nl = d.indexOf('\n', start)
        if (nl < 0) break
        start = nl + 1
    }
    return d
}

// Un programme tel que l'app le montre, à partir des textes du guide.
fun mkProg(title: String, sub: String, desc: String, cat: String, icon: String, st: Long, sp: Long): Prog {
    // Guides faits pour Kodi : on enlève [COLOR …], [B], [I]… ; "T3 E73" passe du titre à la ligne du dessous.
    val c = kodiClean(cat).replace(COMMA_RX, ", ")
    var t = kodiClean(title)
    // Seul titre = identifiant de chaîne ("paris-premiere") : on prend le nom de l'épisode à la place.
    var subUsed = false
    if (SLUG_RX.matches(t) && kodiClean(sub).isNotBlank()) { t = kodiClean(sub); subUsed = true }
    // Guide espagnol (Movistar+) : « DIRECTO 13/12/2026 T26/27 · DeportePlus con … » ou
    // « Premier League T26/27 · Jornada 15: Manchester City - Chelsea » ; dans certaines versions le vrai nom
    // est sur la 1re ligne de la description (« DeportePlus con … | 2026 | TP | ★6.8/10 »).
    // Le nom de l'émission / du match devient le titre ; Directo, compétition et journée passent sur la ligne du dessous.
    var evLine = ""
    var descIn = desc
    var subIn = sub
    if (EV_NOISE_RX.containsMatchIn(t)) {
        val live = EV_LIVE_RX.containsMatchIn(t)
        var head = t
        var name = ""
        val dot = t.indexOf('·')
        if (dot > 0) { head = t.substring(0, dot); name = t.substring(dot + 1).trim() }
        // Rediffusion : l'ordre est inversé (« DeportePlus con … T26/27 · 13/12/2026 ») : la partie après le point
        // n'est qu'une date / saison → le vrai nom est avant le point.
        if (name.isNotEmpty() && EV_NOISE_RX.replace(name, " ").trim().trim('-', '–', ':', '|', '·').isBlank()) name = ""
        val headClean = EV_NOISE_RX.replace(head, " ").replace(Regex("\\s{2,}"), " ").trim().trim('-', '–', ':', '|', '·').trim()
        if (name.isEmpty()) {
            val dd = dropGenre(kodiClean(desc), c).trimStart()
            val nl = dd.indexOf('\n')
            val first = if (nl >= 0) dd.substring(0, nl) else dd
            val segs = first.split(" | ")
            if (segs.size >= 2 && segs.drop(1).any { EV_YEAR_RX.matches(it.trim()) } && segs[0].isNotBlank()) {
                // « 13/12/2026 | 2026 | TP » (rediffusion) : la ligne n'est qu'une date → retirée, le titre reste.
                if (EV_NOISE_RX.replace(segs[0], " ").trim().trim('-', '–', ':', '|', '·').isNotBlank()) name = segs[0].trim()
                descIn = if (nl >= 0) dd.substring(nl + 1) else ""
            }
        }
        var round = ""
        if (name.isNotEmpty()) {
            val jm = EV_ROUND_RX.find(name)
            if (jm != null) { round = jm.groupValues[1].trim(); name = name.substring(jm.range.last + 1).trim() }
            t = name
        } else if (headClean.isNotEmpty()) t = headClean
        evLine = listOf(if (live) "Directo" else "", if (name.isNotEmpty()) headClean else "", round).filter { it.isNotBlank() }.joinToString(" · ")
        // « 2026 | TP » en sous-titre : rien d'utile.
        if (EV_YEARSUB_RX.matches(kodiClean(sub).trim())) subIn = ""
    }
    var ep = ""
    val m = EP_RX.find(t)
    if (m != null && m.range.first > 0) { ep = "T" + m.groupValues[1] + " E" + m.groupValues[2]; t = t.substring(0, m.range.first).trim() }
    else {
        // Saison seule ("Así se hace (MAX) T20") ; pas pour le sport, où "T20" fait partie du nom (cricket).
        val m2 = SEASON_RX.find(t)
        if (m2 != null && m2.range.first > 0 && !SPORT_RX.containsMatchIn(c)) { ep = "T" + m2.groupValues[1]; t = t.substring(0, m2.range.first).trim() }
    }
    val d = dropCredits(dropGenre(kodiClean(descIn), c))
    // Sans sous-titre : la ligne montre seulement l'épisode (la description n'est plus répétée dessous).
    val sb = if (subUsed) "" else kodiClean(subIn)
    val line0 = if (sb.isNotBlank()) listOf(ep, sb).filter { it.isNotBlank() }.joinToString(" · ") else ep
    val line = listOf(evLine, line0).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { d }
    return Prog(t, line, c, icon, st, sp, d.take(1500))
}

// Lecteur XML du système (remplacé dans les tests, qui tournent sans Android).
internal var newXml: () -> XmlPullParser = { Xml.newPullParser() }

// Charge un guide : mes chaînes en mémoire, toutes les autres sur le disque. quiet : en arrière-plan, l'image et l'écran passent avant.
suspend fun loadGuide(ctx: Context, url: String, only: EpgFilter, quiet: Boolean): Epg = withContext(Dispatchers.IO) {
    val w = GuideStore.writer(ctx, url)
    val th = Thread.currentThread(); val was = th.priority
    try {
        if (quiet) th.priority = 4
        val e = loadEpg(url, only, w)
        w?.done(e.cut)
        e
    } catch (e: Throwable) { w?.drop(); throw e } finally { th.priority = was }
}

suspend fun loadEpg(url: String, only: EpgFilter? = null, rest: GuideStore.Writer? = null): Epg = withContext(Dispatchers.IO) {
    val raw = openLimited(url).buffered()
    raw.mark(2)
    val b1 = raw.read()
    val b2 = raw.read()
    raw.reset()
    val input = if (b1 == 0x1f && b2 == 0x8b) GZIPInputStream(raw) else raw
    val now = System.currentTimeMillis()
    val progs = HashMap<String, ArrayList<Prog>>()
    val chans = ArrayList<GuideCh>()
    val keepCh = HashSet<String>()
    // Chaînes avec replay : on garde aussi les programmes des dernières 24 h (les autres : 3 h).
    val pastCh = HashSet<String>()
    // Textes identiques (rediffusions, genres, images) gardés une seule fois en mémoire.
    val pool = HashMap<String, String>()
    fun one(x: String): String = if (x.isEmpty()) x else pool.getOrPut(x) { x }
    val p = newXml()
    p.setInput(XmlFix(input), null)
    // Texte d'une balise ; une balise à l'intérieur ne fait pas perdre le guide.
    fun text(): String {
        var r = ""
        var deep = 1
        while (true) when (p.next()) {
            XmlPullParser.TEXT -> r = if (r.isEmpty()) p.text.orEmpty() else r + p.text.orEmpty()
            XmlPullParser.START_TAG -> deep++
            XmlPullParser.END_TAG -> if (--deep == 0) return r
            XmlPullParser.END_DOCUMENT -> return r
        }
    }
    var inCh = false
    var inRate = false      // <rating>, <star-rating> : leur <icon> est un logo d'âge, pas l'image du programme
    var cut = false
    var chId = ""
    var chName = ""
    var chIcon = ""
    var ch = ""
    var st = 0L
    var sp = 0L
    var title = ""
    var sub = ""
    var desc = ""
    var cat = ""
    var icon = ""
    var inProg = false
    try {
    var ev = p.eventType
    while (ev != XmlPullParser.END_DOCUMENT) {
        if (ev == XmlPullParser.START_TAG) {
            val n = p.name
            if (n == "channel") {
                inCh = true
                chId = p.getAttributeValue(null, "id") ?: ""
                chName = ""
                chIcon = ""
            } else if (n == "display-name" && inCh) {
                val t = text()
                if (chName.isEmpty()) chName = t
            } else if (n == "icon" && inCh) {
                chIcon = p.getAttributeValue(null, "src") ?: ""
            } else if (n == "programme") {
                ensureActive()      // réglage changé entre-temps : on n'en charge pas deux à la fois
                inProg = true
                ch = p.getAttributeValue(null, "channel") ?: ""
                st = xmltvTime(p.getAttributeValue(null, "start"))
                sp = xmltvTime(p.getAttributeValue(null, "stop"))
                inRate = false
                title = ""
                sub = ""
                desc = ""
                cat = ""
                icon = ""
            } else if (n == "title" && inProg) {
                // Plusieurs <title> : on garde le premier vrai titre ; un titre "nom-de-chaine" ne remplace jamais un vrai.
                val t = text()
                if (t.isNotBlank() && (title.isBlank() || (SLUG_RX.matches(title.trim()) && !SLUG_RX.matches(t.trim())))) title = t
            } else if (n == "sub-title" && inProg) {
                val t = text()
                if (sub.isBlank()) sub = t
            } else if (n == "desc" && inProg) {
                val t = text()
                if (desc.isBlank()) desc = t
            } else if (n == "category" && inProg) {
                val t = text()
                if (cat.isEmpty()) cat = t
            } else if (n == "rating" || n == "star-rating") {
                inRate = true
            } else if (n == "icon" && inProg && !inRate) {
                icon = p.getAttributeValue(null, "src") ?: ""
            }
        } else if (ev == XmlPullParser.END_TAG) {
            val n = p.name
            if (n == "channel" && inCh) {
                chans.add(GuideCh(chId, chName, chIcon))
                if (chId in Catchup.pastIds || mkey(chName) in Catchup.pastKeys) pastCh.add(chId)
                if (only == null || chId in only.ids || mkey(chName) in only.keys || mkey(chId) in only.keys) keepCh.add(chId)
                inCh = false
            } else if (n == "rating" || n == "star-rating") {
                inRate = false
            } else if (n == "programme") {
                inProg = false
                // Pas d'heure de fin (permis par le format) : dedupEpg prend le début du programme suivant.
                val seen = if (sp > 0L) sp else st + 4 * 3600000L
                if (sp == 0L) sp = st
                // Chaînes avec replay : 7 jours de passé gardés (vignettes et textes de l'écran Replay).
                val pastH = if (ch in pastCh || ch in Catchup.pastIds) 7 * 24 + 1 else 3
                if (st <= 0L || seen <= now - pastH * 3600000L || st >= now + GuideDays.aheadMs) {
                    // hors de la période gardée
                } else if (only != null && ch !in keepCh && ch !in only.ids) {
                    rest?.add(ch, st, sp, title, sub, desc, cat, icon)
                } else {
                    val q = mkProg(title, sub, desc, cat, icon, st, sp)
                    progs.getOrPut(ch) { ArrayList() }.add(Prog(one(q.title), one(q.sub), one(q.cat), one(icon), st, sp, one(q.desc)))
                }
            }
        }
        ev = p.next()
    }
    } catch (e: Exception) {
        // Téléchargement coupé ou faute impossible à réparer : ce qui est déjà lu est gardé.
        if (e is kotlinx.coroutines.CancellationException || progs.isEmpty()) { try { input.close() } catch (x: Exception) { }; throw e }
        cut = true
    }
    try { input.close() } catch (e: Exception) { }
    for (l in progs.values) l.sortBy { it.start }
    dedupEpg(Epg(progs, chans)).let { Epg(it.progs, it.chans, cut) }
}

// Chargeur d'images de l'app (une fois par lancement) : aussi utilisé par la tâche de fond de la rangée de la Shield.
private var imagesReady = false
@Synchronized
fun setupImages(c: Context) {
    if (imagesReady) return
    imagesReady = true
    val app = c.applicationContext
    // Cache des logos : mémoire + disque (400 Mo), en ignorant les en-têtes "no-cache" des serveurs
    try {
        coil.Coil.setImageLoader(
            coil.ImageLoader.Builder(app)
                .memoryCache {
                    // Vignettes gardées en mémoire : 15 % de la mémoire de l'app, 64 Mo au plus.
                    val cap = minOf(64L * 1024 * 1024, (Runtime.getRuntime().maxMemory() * 0.15).toLong()).toInt()
                    coil.memory.MemoryCache.Builder(app).maxSizeBytes(cap).build()
                }
                .diskCache {
                    coil.disk.DiskCache.Builder()
                        .directory(app.filesDir.resolve("img_cache"))
                        .maxSizeBytes(400L * 1024 * 1024)
                        .build()
                }
                .respectCacheHeaders(false)
                // Logos SVG (source picons/picons).
                .components { add(coil.decode.SvgDecoder.Factory()) }
                // Images sans transparence (vignettes) : 2 fois moins de mémoire.
                .allowRgb565(true)
                .crossfade(false)
                .build()
        )
    } catch (e: Exception) { }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Clavier à l'écran : il se pose par-dessus, l'écran ne se redimensionne pas (sinon la page bouge et le focus saute).
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        GuideDays.load(this)
        setupImages(this)
        Th.load(this)
        Lang.load(this)
        Catchup.load(this)
        Lock.load(this)
        MiniTv.load(this)
        WakeStart.load(this)
        WakeStart.service(this)
        if (savedInstanceState == null) WakeStart.take(intent)
        // Retour après que le système a fermé l'écran (mais pas l'app) : si les chaînes ne sont plus en mémoire,
        // on remontre l'écran de démarrage plutôt qu'un accueil vide qui ne répond pas.
        if (SplashState.done && AppMem.channels.isEmpty()) SplashState.done = false
        // Ouverte par une carte de l'accueil de la Shield : pas d'écran de démarrage, la chaîne tout de suite.
        if (savedInstanceState == null && ShieldRow.take(intent)) SplashState.done = true
        addOnNewIntentListener { i -> ShieldRow.take(i); WakeStart.take(i) }
        if (!SplashState.done) SplashState.ready = false
        SplashState.cover = !SplashState.done
        setContent {
            var splash by remember { mutableStateOf(!SplashState.done) }
            Box(
                Modifier.fillMaxSize().onPreviewKeyEvent { splash || ShieldRow.open != null }
            ) {
                App()
                if (splash) SplashScreen { SplashState.done = true; splash = false }
                // Carte de la Shield : écran noir et nom de la chaîne, le temps que la liste des chaînes soit lue.
                else if (ShieldRow.open != null) Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                    Text(ShieldRow.openName, color = Color(0xFF9A9A9A), fontSize = 18.sp)
                }
            }
        }
    }

    private var sleepKey = -1
    override fun onStart() { super.onStart(); RecService.seen = true }
    override fun onStop() { RecService.seen = false; super.onStop() }
    // Touche Home : la chaîne en plein écran continue dans la petite fenêtre (si c'est le réglage).
    override fun onUserLeaveHint() { super.onUserLeaveHint(); MiniTv.leave(this) }
    // Sélecteur de fichiers ou de dossier ouvert par l'app : ce n'est pas « quitter l'app », le contrôle parental ne se referme pas.
    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun startActivityForResult(intent: android.content.Intent, requestCode: Int, options: Bundle?) {
        if (requestCode >= 0) Lock.away = true
        MiniTv.skipAt = System.currentTimeMillis()
        super.startActivityForResult(intent, requestCode, options)
    }

    // Compose can throw while moving focus during a fast scroll (a known library bug).
    // Ignore that single key press instead of closing the app.
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        LiveVod.lastKey = System.currentTimeMillis()
        // Dernière minute de la minuterie de sommeil : n'importe quelle touche la repousse, et ne fait rien d'autre.
        if (SleepTimer.warn > 0 && event.action == android.view.KeyEvent.ACTION_DOWN) { SleepTimer.more(); sleepKey = event.keyCode; return true }
        if (sleepKey == event.keyCode) { if (event.action == android.view.KeyEvent.ACTION_UP) sleepKey = -1; return true }
        RailNav.leftHeld = event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT && event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount > 0
        return try {
            super.dispatchKeyEvent(event)
        } catch (e: IllegalStateException) {
            true
        }
    }
}

fun activityOf(c: Context): Activity? {
    var x = c
    while (x is ContextWrapper) {
        if (x is Activity) return x
        x = x.baseContext
    }
    return null
}

// Chaînes et guide gardés tant que l'app vit : un écran recréé par le système les retrouve sans attendre.
object AppMem {
    @Volatile var channels: List<Channel> = emptyList()
    @Volatile var epg: Epg? = null
    @Volatile var key: String = ""          // sources / guides de ces données
    @Volatile var lastSync: Long = 0L
    @Volatile var report: List<String> = emptyList()
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun ReminderBox(r: Rec, modifier: Modifier, head: String = "Reminder", yes: String = "Watch", no: String = "Dismiss", note: String = "", onWatch: () -> Unit, onClose: () -> Unit) {
    DarkZone()
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        for (k in 0 until 5) {
            delay(100)
            try { fr.requestFocus(); break } catch (ex: Exception) { }
        }
    }
    // Même chose que la boîte de sortie : la sélection reste dans la boîte.
    Column(modifier.focusProperties { exit = { FocusRequester.Cancel } }.focusGroup().width(360.dp).clip(RoundedCornerShape(12.dp)).background(Th.guideBg).softEdge(RoundedCornerShape(12.dp), Th.selLine).padding(16.dp)) {
        Text(tr(head), color = Th.sel, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(r.title, color = Th.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text((if (r.chName.isEmpty()) "" else niceName(r.chName) + " · ") + hm(r.start), color = MUTED, fontSize = 14.sp, modifier = Modifier.padding(bottom = if (note.isEmpty()) 8.dp else 2.dp))
        if (note.isNotEmpty()) Text(tr(note), color = MUTED, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FocusRow(onWatch, Modifier.width(140.dp).focusRequester(fr), tile = true, tileColor = Th.cell, tileCorner = 9.dp, tileVPad = 3.dp, soft = true) { Text(tr(yes), color = fcolor(Th.w), fontSize = 16.sp) }
            FocusRow(onClose, Modifier.width(140.dp), tile = true, tileColor = Th.cell, tileCorner = 9.dp, tileVPad = 3.dp, soft = true) { Text(tr(no), color = fcolor(Th.w), fontSize = 16.sp) }
        }
    }
}

@Composable
fun SleepCard(modifier: Modifier) {
    DarkZone()
    Column(modifier.width(300.dp).clip(RoundedCornerShape(12.dp)).background(Th.guideBg).softEdge(RoundedCornerShape(12.dp), Th.selLine).padding(16.dp)) {
        Text(tr("Sleep timer"), color = Th.sel, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(tr("Stops in ${SleepTimer.warn} s"), color = Th.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(tr("Press any key for ${SleepTimer.MORE} more minutes"), color = MUTED, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

// Même boîte que le rappel, sans boutons : elle s'en va toute seule.
@Composable
fun RecNewsCard(r: Rec, more: Int, modifier: Modifier) {
    DarkZone()
    Column(modifier.width(360.dp).clip(RoundedCornerShape(12.dp)).background(Th.guideBg).softEdge(RoundedCornerShape(12.dp), Th.selLine).padding(16.dp)) {
        Text(tr(if (r.state == "failed") "Not recorded" else "Recorded in part"), color = Th.sel, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(r.title, color = Th.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(niceName(r.chName) + " · " + hm(r.start), color = MUTED, fontSize = 14.sp, modifier = Modifier.padding(bottom = 2.dp))
        Text(tr(r.note.removePrefix("Incomplete: ")).replaceFirstChar { it.uppercase() }, color = Th.text, fontSize = 13.sp)
        if (more > 0) Text(tr("+ $more more in Recordings"), color = MUTED, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

@OptIn(UnstableApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun App() {
    val ctx = LocalContext.current
    remember { OneLine.load(ctx); 0 }
    var sources by remember { mutableStateOf(loadSources(ctx)) }
    var cfg by remember { mutableStateOf(loadCfg(ctx)) }
    var hist by remember { mutableStateOf(loadHist(ctx)) }
    // Repris de la mémoire de l'app : si l'écran est recréé (retour avec le bouton Home), l'accueil s'affiche tout de suite.
    var channels by remember { mutableStateOf(AppMem.channels) }
    var epgRaw by remember { mutableStateOf(AppMem.epg ?: Epg(emptyMap())) }
    val lastGuideKey = remember { arrayOf("") }   // clé du cache des guides (pour l'enregistrer après un rechargement partiel)
    SideEffect { AppMem.channels = channels; AppMem.epg = epgRaw }
    // Décalage horaire du guide, réglé par chaîne (heure d'été / d'hiver).
    // Décalages et images choisies : calculés seulement quand le guide ou ces réglages changent
    // (pas à chaque rafraîchissement de 30 s, qui ne fait que recalculer "en cours").
    val epgBase = remember(epgRaw.progs, epgRaw.chans, cfg.epgShift, cfg.pics) { applyPics(shiftEpg(epgRaw, cfg.epgShift), cfg.pics) }
    val epg = remember(epgRaw, epgBase) { if (epgBase === epgRaw) epgRaw else epgBase.touch() }
    var status by remember { mutableStateOf("") }
    var report by remember { mutableStateOf<List<String>>(emptyList()) }
    var reload by remember { mutableStateOf(0) }
    // Retour à l'écran (réveil de la Shield, retour de l'accueil Android) avec un guide trop vieux : nouvelle passe de
    // synchronisation, silencieuse (le guide actuel reste affiché). Le minuteur ne compte pas le temps de veille.
    var wakeTick by remember { mutableStateOf(0) }
    val reloadSeen = remember { intArrayOf(0) }
    val srcRetry = remember { intArrayOf(0, 0) }   // [essais après une source en panne, 1 = essai en cours]
    var bg by remember { mutableStateOf<Channel?>(null) }
    var full by remember { mutableStateOf(false) }
    var screen by remember { mutableStateOf("") }
    var firstStep by remember { mutableStateOf(0) }      // 0 chaînes, 1 choix des catégories, 2 guide
    var firstLoad by remember { mutableStateOf(false) }   // première source : écran de chargement avant l'accueil
    // Écran d'où l'on a ouvert Recherche / Réglages / Multiview depuis le menu : Retour y revient (et non toujours à l'accueil).
    var menuFrom by remember { mutableStateOf("") }
    // Réglages ouverts depuis Films / Séries / Enregistrements / Football : l'écran reste dessous (assombri), comme Netflix / Google TV ;
    // pas de chaîne en direct qui démarre, rien ne se recharge à la fermeture.
    val setOver = screen == "settings" && sources.isNotEmpty() && menuFrom in setOf("movies", "series", "vod", "recs", "sports")
    SideEffect { if (RailNav.over.value != setOver) RailNav.over.value = setOver }
    // Recherche ouverte depuis Films / Séries / Enregistrements / Football : même principe, l'écran reste dessous (assombri).
    // La chaîne en direct reste arrêtée derrière Films ; dans Football elle continue dans son petit téléviseur.
    val searchOver = screen == "search" && menuFrom in setOf("movies", "series", "vod", "recs", "sports")
    val liveScreen = if (setOver || searchOver) menuFrom else screen
    var setClosed by remember { mutableStateOf(0) }
    var settingsPage by remember { mutableStateOf("") }
    var lastSync by remember { mutableStateOf(AppMem.lastSync) }
    SideEffect { AppMem.lastSync = lastSync }
    var editCh by remember { mutableStateOf<Int?>(null) }
    var editCat by remember { mutableStateOf<String?>(null) }
    var crash by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        CrashLog.install(ctx)
        crash = withContext(Dispatchers.IO) { CrashLog.take(ctx) }
    }
    var weather by remember { mutableStateOf("") }
    var resumeTick by remember { mutableStateOf(0) }
    var miniStart by remember { mutableStateOf(true) }
    // Guide ouvert depuis le mini lecteur : Retour y revient directement.
    var guideFromMini by remember { mutableStateOf(false) }
    // Guide ouvert depuis le lecteur, puis une chaîne choisie dedans : le Retour final du guide ramène au direct en plein écran.
    var guideFromPlayer by remember { mutableStateOf(false) }
    var fromGuide by remember { mutableStateOf(false) }
    // Chaîne lancée depuis Football : Retour du plein écran revient à Football, même après un zapping.
    var fromSports by remember { mutableStateOf(false) }
    // Direct lancé depuis l'écran Replay : Retour y ramène.
    var fromReplay by remember { mutableStateOf(false) }
    var quietStart by remember { mutableStateOf(false) }
    var playErr by remember { mutableStateOf("") }
    var errShow by remember { mutableStateOf(false) }
    // Le message d'erreur n'apparaît que si le problème dure (les coupures brèves se rétablissent seules),
    // puis il disparaît tout seul au bout de quelques secondes.
    LaunchedEffect(playErr) {
        errShow = false
        if (playErr.isNotEmpty()) {
            delay(6000)
            errShow = true
            delay(10000)
            errShow = false
        }
    }
    var reminder by remember { mutableStateOf<Rec?>(null) }
    val recs = remember(Dvr.tick) { loadRecs(ctx) }
    LaunchedEffect(recs) { RecNow.ids = recs.filter { it.kind == "rec" && it.state == "recording" }.map { it.chId }.toSet() }
    val cfgNow by rememberUpdatedState(cfg)

    val mainHdr = remember { HdrHolder().also { StreamStats.main = it } }
    val exo = remember {
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent("VLC/3.0.18 LibVLC/3.0.18")
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(15000)
        val extractors = androidx.media3.extractor.DefaultExtractorsFactory()
            .setTsExtractorFlags(
                androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                    androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
            )
        val load = androidx.media3.exoplayer.DefaultLoadControl.Builder()
            // Démarrage plus rapide : l'image part après ~1 s de données (au lieu de 3 s).
            // Après un blocage, on attend un peu plus (3 s) pour repartir sans saccades.
            // La "Playback buffer" (réglage) reste la réserve maximale accumulée pendant la lecture.
            .setBufferDurationsMs(
                PlayerPrefs.bufferSec(ctx) * 1000, PlayerPrefs.bufferSec(ctx) * 3000,
                1000, 3000.coerceAtMost(PlayerPrefs.bufferSec(ctx) * 1000)
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val renderers = PlayerPrefs.renderers(ctx)
        ExoPlayer.Builder(ctx, renderers)
            .setLoadControl(load)
            .setMediaSourceFactory(
                OneLine.gate(DefaultMediaSourceFactory(StreamHdr.factory(ctx, mainHdr), extractors))
            )
            .build()
    }
    DisposableEffect(exo) { OneLine.join(exo) { }; onDispose { OneLine.leave(exo) } }
    // Reconnexion automatique (3 essais espacés de 3 s) sauf erreurs 4xx (accès refusé, introuvable).
    val retries = remember { intArrayOf(0) }
    // Coupure longue (internet, box, fournisseur) : l'app continue d'essayer sans bruit, tant que cette chaîne est voulue.
    val liveUri = remember { arrayOf("") }                 // adresse du direct lancée en dernier
    var retryOn by remember { mutableStateOf(false) }
    val liveWanted by rememberUpdatedState(!liveOff(liveScreen, cfg.bgSound))
    DisposableEffect(exo) {
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        fun uriNow() = exo.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
        // Recharge le direct plus tard, au bord du direct. Rien si on a changé de chaîne, d'écran, ou quitté l'app entre-temps.
        fun again(wait: Long) {
            val u = uriNow()
            if (u.isEmpty() || u != liveUri[0] || Tshift.active) return
            retryOn = true
            handler.removeCallbacksAndMessages(null)
            handler.postDelayed({
                val dead = exo.playbackState == Player.STATE_IDLE || exo.playbackState == Player.STATE_ENDED
                val item = exo.currentMediaItem
                if (item == null || uriNow() != u || u != liveUri[0] || !dead || !liveWanted || !RecService.seen || Tshift.active || OneLine.blocks(u) != null) retryOn = false
                else if (!exo.playWhenReady) again(wait)     // en pause : on attend
                else try { exo.setMediaItem(item); exo.prepare() } catch (ex: Exception) { retryOn = false }
            }, wait)
        }
        val l = object : Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                if ((error.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED ||
                    error.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED
                ) && retries[0] >= 1
                ) {
                    // Deux échecs de suite : la sortie 5.1 est refusée, on passe en stéréo (le 5.1 / passthrough reste essayé en premier)
                    exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                        .setMaxAudioChannelCount(2)
                        .build()
                }
                val code = (error.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode ?: 0
                // 456 / 458 / 429 : serveur occupé ou connexion précédente pas encore fermée -> un seul nouvel essai.
                val busy = code == 456 || code == 458 || code == 429
                val canRetry = if (code in 400..499) busy && retries[0] < 1 else retries[0] < 3
                if (!canRetry) {
                    playErr = friendlyError(error)
                    // Réseau, serveur ou flux abîmé seulement (un format que la TV ne lit pas ne s'arrangera pas tout seul).
                    if (error.errorCode in 1000..3999) again(if (code in 400..499) 30_000L else 8_000L)
                    return
                }
                // Pendant le nouvel essai, pas de message d'erreur à l'écran.
                playErr = ""
                val wait = if (retries[0] == 0) 1000L else 3000L
                retries[0]++
                handler.postDelayed({
                    // Écran ou app quittés entre-temps : la chaîne ne repart pas derrière (elle est relancée au retour).
                    if (liveWanted && RecService.seen) try {
                        exo.prepare()
                        exo.playWhenReady = true
                    } catch (ex: Exception) { }
                }, wait)
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) { retries[0] = 0; playErr = ""; retryOn = false }
                // Chaîne regardée dans son enregistrement : coupure du flux, on reprend à la suite.
                if (state == Player.STATE_ENDED && !Tshift.active) {
                    val u = exo.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
                    if (OneLine.own(u) != null) handler.postDelayed({ resumeTick++ }, 400L)
                    // Le serveur a fermé un direct (.ts) sans erreur : il n'a pas de durée, donc pas de vraie fin.
                    else if (exo.duration == androidx.media3.common.C.TIME_UNSET) again(3000L)
                }
            }
        }
        exo.addListener(l)
        onDispose { handler.removeCallbacksAndMessages(null); exo.removeListener(l) }
    }
    // Surveillance du flux (comme Sparkle) : roue de chargement pendant l'attente, et reconnexion complète
    // si le flux reste bloqué 5 s (chargement sans fin) ou si l'image est figée (la position n'avance plus).
    // 3 tentatives rapprochées, puis une toutes les 15 à 30 s avec le message habituel. Le compteur repart à zéro après 20 s de lecture
    // normale, et pour chaque nouvelle chaîne (rien ne reste de la précédente).
    var bufShow by remember { mutableStateOf(false) }
    LaunchedEffect(exo) {
        var stuckMs = 0L
        var frozenMs = 0L
        var okMs = 0L
        var attempts = 0
        var lastPos = -1L
        var lastItem: Any? = null
        var hadReady = false
        var lastUri = ""
        while (true) {
            delay(500)
            val playing = exo.playWhenReady && exo.currentMediaItem != null
            val st = exo.playbackState
            // Nouvelle chaîne (zapping) : le chargement normal du début ne montre pas la roue.
            val item = exo.currentMediaItem
            if (item !== lastItem) { lastItem = item; hadReady = false }
            val uri = item?.localConfiguration?.uri?.toString().orEmpty()
            if (uri != lastUri) { lastUri = uri; stuckMs = 0; frozenMs = 0; okMs = 0; attempts = 0; lastPos = -1L }
            if (st == Player.STATE_READY) hadReady = true
            val buffering = playing && st == Player.STATE_BUFFERING
            // Roue seulement pour un vrai blocage : la chaîne jouait déjà et attend depuis plus d'1,5 s.
            bufShow = buffering && hadReady && stuckMs >= 1500
            if (buffering) stuckMs += 500 else stuckMs = 0
            val pos = try { exo.currentPosition } catch (e: Exception) { -1L }
            if (playing && st == Player.STATE_READY) {
                if (pos == lastPos) { frozenMs += 500; okMs = 0 } else { frozenMs = 0; okMs += 500 }
            } else frozenMs = 0
            lastPos = pos
            if (okMs >= 20000) attempts = 0
            // Timeshift : le lecteur lit nos fichiers, la reconnexion au fournisseur se fait dans Tshift.
            // Après 3 essais : seulement le direct voulu, app à l'écran, et sans pause imposée par le système (son pris par une autre app).
            val slow = attempts >= 3
            val late = if (!slow) 5000L else if (attempts < 7) 15_000L else 30_000L
            if ((stuckMs >= late || frozenMs >= late) && !Tshift.active && (!slow || (uri == liveUri[0] && liveWanted && RecService.seen &&
                    exo.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE && OneLine.holder(uri) == null))) {
                attempts++
                if (slow) playErr = "No response from the server\nThe stream is offline or too slow"
                stuckMs = 0
                frozenMs = 0
                okMs = 0
                try {
                    // Réouverture complète, comme si on quittait la chaîne et qu'on y revenait.
                    val item = exo.currentMediaItem
                    if (item != null) {
                        exo.stop()
                        exo.setMediaItem(item)
                        exo.prepare()
                        exo.playWhenReady = true
                    }
                } catch (ex: Exception) { }
            }
        }
    }
    // Chaîne partie sans le son (le fournisseur envoie d'abord l'image seule : le lecteur a déjà noté « aucune piste audio »,
    // ou la piste reste muette) : on la rouvre une fois, comme en zappant. Une chaîne vraiment sans son est ensuite laissée tranquille.
    val mute = remember { HashSet<String>() }
    LaunchedEffect(exo) {
        var item: Any? = null
        var tried = false
        var heard = false
        var quiet = 0L
        var pos0 = -1L
        var sent = 0
        while (true) {
            delay(500)
            val it0 = exo.currentMediaItem
            if (it0 != item) { item = it0; tried = false; heard = false; quiet = 0L; sent = 0 }
            if (it0 == null || heard) { if (exo.playbackState == Player.STATE_IDLE) { heard = false; quiet = 0L; sent = 0 }; continue }
            val pos = exo.currentPosition
            val moves = pos != pos0
            pos0 = pos
            val u = it0.localConfiguration?.uri?.toString().orEmpty()
            if (!moves || !exo.playWhenReady || exo.playbackState != Player.STATE_READY || u != liveUri[0] || !liveWanted || !RecService.seen ||
                Tshift.active || OneLine.holder(u) != null) { if (exo.playbackState != Player.STATE_READY) quiet = 0L; continue }
            val gs = exo.currentTracks.groups
            if (gs.none { it.type == androidx.media3.common.C.TRACK_TYPE_VIDEO }) continue
            val au = gs.filter { it.type == androidx.media3.common.C.TRACK_TYPE_AUDIO }
            if (au.isNotEmpty() && au.none { it.isSelected && it.isSupported }) continue      // son que la TV ne sait pas lire : rouvrir n'y change rien
            val n = exo.audioDecoderCounters?.let { it.ensureUpdated(); it.renderedOutputBufferCount } ?: 0
            if (au.isNotEmpty() && n > sent && quiet > 0L) { heard = true; mute.remove(u); continue }
            sent = n
            quiet += 500
            if (quiet >= 3500L && !tried && u !in mute) {
                tried = true
                quiet = 0L; sent = 0
                try {
                    exo.stop()
                    exo.setMediaItem(it0)
                    exo.prepare()
                    exo.playWhenReady = true
                } catch (ex: Exception) { }
            } else if (quiet >= 6000L && tried) mute.add(u)
        }
    }
    DisposableEffect(exo) { onDispose { exo.release() } }
    // Réglages du lecteur appliqués au démarrage et à chaque retour des réglages
    LaunchedEffect(screen) { applyPlayerPrefs(ctx, exo) }
    // Pendant les enregistrements, la chaîne en direct est arrêtée ; elle redémarre à la sortie (sauf si une lecture d'enregistrement l'a arrêtée)
    val wasRecs = remember { booleanArrayOf(false) }
    // Dernière chaîne traitée par le lancement du direct (plus bas).
    val ranBg = remember { arrayOfNulls<Int>(1) }
    // Films / Séries aussi (toujours) : l'écran cache la chaîne,
    // elle ne garderait que le son et une connexion au fournisseur ; elle reprend en revenant.
    LaunchedEffect(liveScreen, cfg.bgSound) {
        if (liveOff(liveScreen, cfg.bgSound)) {
            wasRecs[0] = true
            try { exo.stop() } catch (e: Exception) { }
        } else if (wasRecs[0]) {
            wasRecs[0] = false
            // Une autre chaîne vient d'être choisie (ex. Recherche ouverte depuis Films) : ce choix la lance déjà. La relancer ici
            // ouvrait deux connexions coup sur coup (erreur 458 avec un abonnement à une seule connexion).
            if (bg != null && bg?.id == ranBg[0]) resumeTick++
        }
    }

    // Liste toute prête : refaite seulement quand ce qui touche les chaînes change
    // (modifs, ordre, suppression, priorité des logos, playlist, logos du guide) ; pas pour le thème, le tampon, etc.
    remember(channels) { NamePfx.update(detectPrefixes(channels)); 0 }
    val all = remember(channels, cfg.ov, cfg.order, cfg.deleted, cfg.logoPrio, epg.chans) {
        applyCfg(channels, cfg, epg.icons).also { l -> InvLogos.map = l.filter { it.invert }.associate { it.id to it.icon } }
    }
    // Prépare en arrière-plan les noms simplifiés des versions (SD / HD / FHD…) : « Other version » est prêt à l'ouverture du menu.
    LaunchedEffect(all) { withContext(Dispatchers.Default) { for (c in all) Versions.key(c.name) } }
    // Chaînes supprimées, gardées à part pour pouvoir les rétablir depuis "Show / Hide".
    DeletedChans.list = remember(channels, cfg.ov, cfg.deleted, cfg.logoPrio, epg.chans) {
        if (cfg.deleted.isEmpty()) emptyList()
        else { val d = cfg.deleted.toHashSet(); applyCfg(channels.filter { it.id in d }, cfg.copy(deleted = emptyList()), epg.icons) }
    }
    // Rapprochement automatique des chaînes sans ID EPG valide, à chaque chargement du guide.
    LaunchedEffect(epg.chans, channels) {
        if (epg.chans.isNotEmpty() && channels.isNotEmpty()) {
            // Calculé hors de l'écran (longues listes) ; ce qui a changé entre-temps est gardé.
            val was = cfg
            // ID qui ont vraiment des programmes : en mémoire (mes chaînes) et sur le disque (les autres). Inconnu si un guide manque.
            val has = withContext(Dispatchers.IO) {
                GuideMap.load(ctx)
                val l = GuideMap.order.map { GuideStore.idsOf(ctx, it) }
                if (l.isEmpty() || l.any { it == null }) emptySet<String>() else HashSet(epg.progs.keys).also { s -> l.forEach { x -> s.addAll(x.orEmpty()) } }
            }
            val r = withContext(Dispatchers.Default) { autoMatch(all, was, epg.chans, has) }
            if (r.second > 0) {
                val ov = HashMap(cfg.ov)
                for ((id, o) in r.first.ov) if (o.epg.isNotBlank() && was.ov[id]?.epg.isNullOrBlank() && ov[id]?.epg.isNullOrBlank()) ov[id] = (ov[id] ?: Ov()).copy(epg = o.epg)
                cfg = cfg.copy(ov = ov); saveCfg(ctx, cfg)
            }
        }
    }
    // Catégories « Only in Football » : absentes de l'accueil, du guide, des listes, de la recherche, du replay…
    // seul l'écran Football les voit (footChans).
    // Catégories verrouillées (contrôle parental) : retirées ici, donc absentes de tous les écrans tant que le code n'est pas donné.
    val lockSet = remember(cfg.lockCats, Lock.on) { if (Lock.on) cfg.lockCats.toHashSet() else hashSetOf<String>() }
    val shut = if (Lock.open) emptySet<String>() else lockSet
    val shown = remember(all, cfg.footOnly, shut) { val fo = cfg.footOnly.toHashSet(); all.filter { !it.hidden && it.cat !in fo && it.cat !in shut } }
    val footChans = remember(all, shut) { all.filter { !it.hidden && it.cat !in shut } }
    // Leurs noms, montrés avec un cadenas à la fin des listes de catégories.
    val lockNames = remember(all, cfg.footOnly, cfg.catCountry, shut) {
        if (shut.isEmpty()) emptyList() else all.filter { !it.hidden && it.cat in shut && it.cat !in cfg.footOnly }.map { it.cat }.distinct().map { it to countryOf(it, cfg) }
    }
    SideEffect { if (Lock.names != lockNames) Lock.names = lockNames }
    // Historique : jamais de chaîne « Only in Football » ni verrouillée (Recent, Continue watching, dernière chaîne, accueil de la Shield).
    LaunchedEffect(cfg.footOnly, lockSet, all) {
        if (cfg.footOnly.isNotEmpty() || lockSet.isNotEmpty()) {
            val fo = cfg.footOnly.toHashSet().also { it.addAll(lockSet) }
            val bad = all.filter { it.cat in fo }.map { it.id }.toHashSet()
            if (hist.any { it in bad }) { hist = hist.filter { it !in bad }; saveHist(ctx, hist) }
        }
    }
    // Enregistrements des catégories verrouillées : cachés aussi.
    val recsV = remember(recs, all, shut) { if (shut.isEmpty()) recs else { val ids = all.filter { it.cat in shut }.map { it.id }.toHashSet(); recs.filter { it.chId !in ids } } }
    val shownC = remember(shown, cfg.country, cfg.catCountry) { filterCountry(shown, cfg.country, cfg).ifEmpty { shown } }
    // Replay : à chaque mise à jour du guide, les programmes des chaînes avec archive sont mémorisés
    // (le guide XML ne garde pas les jours passés ; l'écran Replay les retrouve ainsi avec leurs vignettes).
    LaunchedEffect(epg.progs, all) {
        if (epg.progs.isNotEmpty()) {
            val arc = all.filter { it.arch > 0 }
            if (arc.isNotEmpty()) withContext(Dispatchers.IO) { ReplayStore.update(ctx, epg, arc) }
        }
    }
    val onCycleCountry = { cfg = cycleCountry(cfg, shown); saveCfg(ctx, cfg) }
    // Écran Replay : seulement les pays qui ont des chaînes avec replay (les autres sont sautés).
    // Son choix de pays lui est propre ; à l'ouverture il part du pays de l'accueil s'il a du replay.
    val replayCountries = remember(shown, cfg.catCountry, cfg.coOrder) { countriesPresent(shown.filter { Catchup.liveOk(it) }, cfg) }
    var replayCountry by remember { mutableStateOf<String?>(null) }
    val rc = replayCountry ?: when {
        replayCountries.size <= 1 -> ""
        cfg.country.isEmpty() || cfg.country in replayCountries -> cfg.country
        else -> replayCountries.first()
    }
    val onCycleReplayCountry = {
        val l = listOf("") + replayCountries
        replayCountry = l[(l.indexOf(rc).coerceAtLeast(0) + 1) % l.size]
    }
    SeriesState.keys = remember(cfg.series) { cfg.series.map { seriesKey(it.chId, it.title) }.toSet() }
    // Règles de série : programme automatiquement les futurs épisodes trouvés dans le guide.
    val recSeen = remember { arrayOfNulls<Any>(2) }
    LaunchedEffect(epg, cfg.series, all) {
        // D'abord les heures et adresses des enregistrements déjà programmés (guide ou source mis à jour), puis les nouveaux épisodes.
        if (all.isNotEmpty() && (recSeen[0] !== epg.progs || recSeen[1] !== all)) {
            recSeen[0] = epg.progs; recSeen[1] = all
            Dvr.refresh(ctx, all, epg.progs, cfg)
        }
        if (cfg.series.isNotEmpty()) {
            val now = System.currentTimeMillis()
            val skip = ctx.getSharedPreferences("series_skip", 0).getStringSet("s", emptySet()) ?: emptySet()
            val have = loadRecs(ctx).map { it.id }.toHashSet()
            for (rule in cfg.series) {
                val ch = all.firstOrNull { it.id == rule.chId } ?: continue
                val k = mkey(rule.title)
                val day = epg.progs[ch.epgId] ?: emptyList()
                for (p in day) {
                    if (p.start > now && mkey(p.title) == k) {
                        val id = "${ch.id}_${p.start}_rec"
                        if (id !in have && !Follow.skipped(skip, ch.id, p, day, k)) { Dvr.schedule(ctx, ch, p, "rec", ask = false); have.add(id) }
                    }
                }
            }
        }
    }
    // Seuls les programmes de mes chaînes sont en mémoire. Un ID EPG choisi à la main (ou reconnu par le nom) est donc à chercher :
    // d'abord sur le disque (GuideStore : le reste des guides, rangé à la dernière mise à jour), presque aussitôt ;
    // sinon, on recharge SEULEMENT le guide qui offre cet ID. « No guide » (« - ») n'est jamais un ID manquant.
    val epgIdsKey = cfg.ov.values.map { it.epg }.filter { it.isNotBlank() && it != NO_GUIDE }.toSortedSet().joinToString("|")
    var epgIdsSeen by remember { mutableStateOf(epgIdsKey) }
    val epgDirty = remember { booleanArrayOf(false) }      // programmes ajoutés, pas encore dans le cache
    LaunchedEffect(epgIdsKey) {
        if (epgIdsKey == epgIdsSeen && !epgDirty[0]) return@LaunchedEffect
        fun missing() = epgIdsKey.split("|").filter { it.isNotBlank() && !epgRaw.progs.containsKey(it) }.toHashSet()
        // Seulement les chaînes qui manquaient : le reste du guide déjà chargé ne bouge pas.
        fun addProgs(m: Map<String, List<Prog>>) {
            val x = m.filterKeys { !epgRaw.progs.containsKey(it) }
            if (x.isNotEmpty()) { epgRaw = Epg(epgRaw.progs + x, epgRaw.chans); epgDirty[0] = true }
        }
        fun mine(u: String, e: Epg): Epg {
            val m = cfg.guideShift[u] ?: 0
            val fg = cfg.epgForget[u].orEmpty().toHashSet()
            return Epg(e.progs.filterKeys { it !in fg }).let { x -> if (m == 0) x else shiftEpg(x, x.progs.keys.associateWith { m }) }
        }
        suspend fun order(): List<String> {
            withContext(Dispatchers.IO) { GuideIdx.load(ctx); GuideMap.load(ctx) }
            return GuideMap.order.ifEmpty { GuideIdx.ids.keys.toList() }
        }
        val whole = HashSet<String>()      // guides rangés en entier : un ID absent n'y a aucun programme
        suspend fun fromDisk() {
            for (u in order()) {
                val miss = missing()
                if (miss.isEmpty()) return
                val r = withContext(Dispatchers.IO) { GuideStore.read(ctx, u, miss)?.let { f -> mine(u, Epg(f.progs)).progs to f.done } } ?: continue
                if (r.second) whole.add(u)
                addProgs(r.first)
            }
        }
        delay(250)
        fromDisk()
        // Mise à jour des guides en cours : elle remplace tout à la fin, on recommence après.
        while (SyncState.busy) { delay(500); if (!SyncState.busy) { whole.clear(); fromDisk() } }
        delay(4000)
        val miss = missing()
        if (miss.isNotEmpty() && !SyncState.busy) {
            val l = order()
            // Index des guides inconnu (premier lancement après mise à jour) : rechargement complet, comme avant.
            if (GuideIdx.ids.isEmpty()) { epgIdsSeen = epgIdsKey; reload++; return@LaunchedEffect }
            val urls = l.filter { u -> u !in whole && GuideIdx.ids[u]?.let { s -> miss.any { it in s } } == true }
            if (urls.isNotEmpty()) {
                SyncState.busy = true
                try {
                    val only = mkEpgFilter(channels, cfg.ov)
                    for (u in urls) {
                        val e = try { loadGuide(ctx, u, only, true) } catch (ex: Exception) { if (ex is kotlinx.coroutines.CancellationException) throw ex; continue }
                        addProgs(mine(u, e).progs)
                    }
                } finally { SyncState.busy = false }
            }
        }
        epgIdsSeen = epgIdsKey
        if (epgDirty[0]) {
            val k = lastGuideKey[0]; val g = epgRaw
            epgDirty[0] = false
            if (k.isNotEmpty() && !SyncState.busy) withContext(Dispatchers.IO) { GuideCache.saveEpg(ctx, k, g) }
        }
    }
    val cur = bg?.let { b -> all.firstOrNull { it.id == b.id } ?: b }

    var recPlayId by remember { mutableStateOf("") }
    // Replay d'un programme passé (lu dans le lecteur des enregistrements).
    var catchRec by remember { mutableStateOf<Rec?>(null) }
    var catchBack by remember { mutableStateOf("guide") }
    // ----- Abonnement à une seule connexion (OneLine.kt) -----
    // Une autre chaîne, un film ou un replay est demandé pendant un enregistrement : on demande avant de l'arrêter.
    var lineAsk by remember { mutableStateOf<LineAsk?>(null) }
    val lineScope = rememberCoroutineScope()
    val switching = remember { booleanArrayOf(false) }
    // L'écran où l'on est (pour y rester si l'on garde l'enregistrement).
    fun place(): () -> Unit {
        val a = screen; val b = full; val c = menuFrom; val d = miniStart; val e = quietStart
        val f = fromGuide; val g = fromReplay; val h = fromSports; val i = guideFromMini; val j = guideFromPlayer
        return {
            screen = a; full = b; menuFrom = c; miniStart = d; quietStart = e
            fromGuide = f; fromReplay = g; fromSports = h; guideFromMini = i; guideFromPlayer = j
        }
    }
    // Vrai : la connexion est prise par un enregistrement ; « go » sera lancé si l'on accepte de l'arrêter.
    fun lineBusy(url: String, name: String, go: () -> Unit): Boolean {
        val s = OneLine.blocks(url) ?: return false
        val before = place()
        // Celui qui a demandé la chaîne change d'écran juste après cet appel : on revient aussitôt où l'on était.
        android.os.Handler(android.os.Looper.getMainLooper()).postAtFrontOfQueue {
            val after = place()
            before()
            lineAsk = LineAsk(s, name) { after(); go() }
        }
        return true
    }
    // Film, épisode ou programme passé.
    fun watchCatch(r: Rec, back: String) {
        if (lineBusy(r.path, r.title) { watchCatch(r, back) }) return
        catchRec = r; catchBack = back; screen = "catchplay"
    }
    fun play(c: Channel) {
        if (lineBusy(all.firstOrNull { it.id == c.id }?.url ?: c.url, niceName(c.name)) { play(c) }) return
        // Chaîne « Only in Football » : ni changement de pays, ni historique (elle reste dans l'écran Football).
        if (c.cat in cfg.footOnly) { bg = c; return }
        // Chaîne d'un autre pays (ex. ouverte depuis le Replay ou la recherche) : l'app passe sur ce pays,
        // comme l'onglet pays du guide. Le numéro est juste et le zapping reste dans ce pays.
        val co = countryOf(c.cat, cfg)
        if (cfg.country.isNotEmpty() && co.isNotEmpty() && co != cfg.country) {
            cfg = cfg.copy(country = co)
            saveCfg(ctx, cfg)
        }
        bg = c
        if (c.cat in lockSet) return      // verrouillée : jamais dans l'historique
        hist = pushHist(hist, c.id)
        saveHist(ctx, hist)
    }
    // Chaîne « Only in Football » en cours et on quitte Football (menu, guide…) : retour à la dernière chaîne normale,
    // pour que l'accueil, la barre d'info et le zapping continuent comme d'habitude.
    LaunchedEffect(liveScreen, full, fromSports, cur?.id, cfg.footOnly) {
        val c = cur ?: return@LaunchedEffect
        if (c.cat !in cfg.footOnly) return@LaunchedEffect
        if (liveScreen == "sports" || (liveScreen == "" && full && fromSports)) return@LaunchedEffect   // aussi sous Réglages / Recherche
        if (OneLine.own(c.url) != null) return@LaunchedEffect   // en cours d'enregistrement : c'est la seule qu'on puisse regarder
        bg = hist.firstNotNullOfOrNull { id -> shown.firstOrNull { it.id == id } }
    }

    fun recAct(act: String, id: String) {
                        val r = recs.firstOrNull { it.id == id }
                        if (r != null) {
                            when (act) {
                                "play" -> {
                                    recPlayId = r.id
                                    screen = "recplay"
                                }
                                "stop" -> Dvr.stop(r.id)
                                "cancel" -> Dvr.remove(ctx, r.id)
                                "delete" -> Dvr.delete(ctx, r)
                            }
                        }
                    
    }

    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { Dvr.cleanup(ctx, cfg) } }
    LaunchedEffect(Unit) { Tshift.cleanup(ctx) }
    // Exit pendant un enregistrement : on demande d'abord.
    var exitRec by remember { mutableStateOf<Rec?>(null) }
    val exitOk = remember { booleanArrayOf(false) }
    val exitBg = remember { booleanArrayOf(false) }   // Exit, mais l'enregistrement continue en arrière-plan
    var exitKept by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { Favs.load(ctx) }
    // Un enregistrement prévu va prendre la connexion de ce qu'on regarde : prévenu une minute avant.
    var recWarn by remember { mutableStateOf<Rec?>(null) }
    val warned = remember { HashSet<String>() }
    val channelsNow by rememberUpdatedState(all)
    LaunchedEffect(recWarn) { if (recWarn != null) { delay(75000); recWarn = null } }
    LaunchedEffect(Unit) {
        while (true) {
            val now = System.currentTimeMillis()
            val c = cfgNow
            for (r in loadRecs(ctx)) {
                if (r.state != "scheduled") continue
                if (r.kind == "rec") {
                    if (now >= r.start - c.recStart * 60000L || now >= r.stop + c.recStop * 60000L) {
                        // Même règle que le service d'arrière-plan (clé absente, connexion prise, programme fini).
                        if (withContext(Dispatchers.IO) { Dvr.due(ctx, r, c) } && recWarn?.id == r.id) recWarn = null
                    } else if (now >= r.start - c.recStart * 60000L - 65000L && r.id !in warned) {
                        warned.add(r.id)
                        if (((full && screen == "") || screen == "catchplay") && OneLine.holder(r.url) == null && OneLine.inUse(r.url)) recWarn = r
                    }
                // App derrière une autre, ou pas encore prête : le rappel attend (dehors, RemCard s'en charge).
                } else if (c.remOn && RecService.seen && SplashState.done && channelsNow.isNotEmpty()) {
                    if (now >= r.stop) {
                        Dvr.update(ctx, r.id) { it.copy(state = "done") }
                    } else if (now >= RemCard.at(ctx, r, c.remLead)) {
                        Dvr.update(ctx, r.id) { it.copy(state = "done") }
                        reminder = r
                    }
                }
            }
            // Toutes les 10 s ; et dès que l'app est de nouveau à l'écran (un instant, le temps que l'écran soit en place).
            for (k in 0 until 20) {
                delay(500)
                if (RemCard.back && SplashState.done && channelsNow.isNotEmpty()) { RemCard.back = false; delay(900); break }
            }
        }
    }
    // Minuterie de sommeil : une minute avant, un petit message et le son qui baisse ; puis l'écran noir.
    LaunchedEffect(SleepTimer.at) {
        val end = SleepTimer.at
        // Juste après l'arrêt : le son ne remonte pas avant que l'écran noir soit là.
        if (SleepTimer.fired) { SleepTimer.fired = false; delay(3000) }
        OneLine.fade(1f)
        if (end == 0L) return@LaunchedEffect
        while (true) {
            val left = end - System.currentTimeMillis()
            if (left <= 0L) break
            if (left > 60000L) { delay(minOf(left - 60000L, 5000L)); continue }
            if (RecService.seen) SleepTimer.warn = (left / 1000L).toInt().coerceAtLeast(1)
            OneLine.fade((left / 60000f).coerceIn(0.05f, 0.99f))
            delay(500)
        }
        SleepTimer.stop(ctx)
    }
    // Sauvegarde automatique en panne depuis une semaine (clé absente) : un court message.
    LaunchedEffect(Unit) {
        while (!SplashState.done) delay(1000)
        delay(6000)
        withContext(Dispatchers.IO) { AutoBackup.warning(ctx) }?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() }
    }
    // Enregistrement manqué ou incomplet pendant l'absence : dit une fois, sans prendre la sélection.
    var recNews by remember { mutableStateOf<List<Rec>>(emptyList()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(2500)
            if (!SplashState.done || !RecService.seen || crash != null) continue
            val l = withContext(Dispatchers.IO) { RecNews.take(ctx) }
            if (l.isNotEmpty()) { recNews = l; delay(12000); recNews = emptyList() }
        }
    }
    LaunchedEffect(reminder) {
        if (reminder != null) {
            delay(45000)
            reminder = null
        }
    }

    // Retour : plus de double appui pour quitter (on quitte avec "Exit" en bas du menu, ou le bouton Home).
    fun onRootBack(normal: () -> Unit) {
        normal()
    }
    // Accueil : Retour = la chaîne en cours en plein écran (sinon rien).
    BackHandler(enabled = screen == "" && !(cur != null && full) && sources.isNotEmpty()) {
        onRootBack {
            if (cur != null) { full = true; quietStart = true }
        }
    }

    // Coupe le son quand l'app passe en arrière-plan ; reprend la chaîne au retour.
    val lifecycleOwner = LocalLifecycleOwner.current
    val wakeCheck by rememberUpdatedState({
        val c = cfgNow
        if (c.syncHours > 0 && lastSync > 0L && System.currentTimeMillis() - lastSync >= c.syncHours * 3600_000L && !SyncState.busy) wakeTick++
    })
    // Chaîne que la touche Home garderait dans la petite fenêtre : en plein écran seulement, jamais une chaîne verrouillée.
    SideEffect {
        val c = bg
        MiniTv.now = if (c != null && cur != null && full && screen == "" && c.cat !in lockSet) all.firstOrNull { it.id == c.id }?.url ?: c.url else null
    }
    // Contrôle parental refermé : rien de verrouillé ne reste à l'écran (chaîne, film, réglages).
    val relock by rememberUpdatedState({
        if (Lock.need) {
            val b = bg
            if (b != null && (all.firstOrNull { it.id == b.id } ?: b).cat in lockSet) {
                bg = hist.firstNotNullOfOrNull { id -> all.firstOrNull { it.id == id && !it.hidden && it.cat !in lockSet && it.cat !in cfg.footOnly } }
                full = false; fromSports = false
            }
            if (Lock.sets) {
                editCh = null; editCat = null
                if (screen == "settings") { screen = menuFrom; menuFrom = "" }
            }
            if (Lock.film && screen == "catchplay") screen = catchBack
        }
    })
    LaunchedEffect(Lock.tick) { if (Lock.tick > 0) relock() }
    DisposableEffect(lifecycleOwner) {
        val stopped = BooleanArray(1)
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                // Arrêt complet (pas seulement pause) : la connexion au serveur est fermée.
                // Beaucoup de fournisseurs n'acceptent qu'une connexion : une ancienne restée ouverte bloquait le flux au retour.
                try { exo.stop() } catch (e: Exception) { }
                Tshift.stop()
                stopped[0] = true
                if (!Lock.away && activityOf(ctx)?.isChangingConfigurations != true) { Lock.close(); relock() }
                // On quitte l'app : la rangée de l'accueil de la Shield se met à jour.
                ShieldRow.soon(ctx)
                if (activityOf(ctx)?.isChangingConfigurations != true) AutoBackup.run(ctx)
                RecAlarm.plan(ctx)      // marges changées dans les réglages : le réveil suit
                // L'enregistrement continue sans l'app : un court message le dit.
                if (activityOf(ctx)?.isChangingConfigurations != true) Dvr.running(ctx).firstOrNull()?.let {
                    Toast.makeText(ctx.applicationContext, tr("Still recording: " + own(it.title)), Toast.LENGTH_LONG).show()
                }
            } else if (event == Lifecycle.Event.ON_RESUME) {
                Lock.away = false      // l'app est revenue devant (même si la fenêtre du système ne la cachait pas entièrement)
            } else if (event == Lifecycle.Event.ON_START && stopped[0]) {
                stopped[0] = false
                RemCard.hide(); RemCard.back = true
                // La petite fenêtre se ferme d'abord : la chaîne principale attend que la connexion soit libre.
                if (MiniTv.stop(ctx)) android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ resumeTick++ }, 700L)
                else resumeTick++
                wakeCheck()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    // Au démarrage : la dernière chaîne regardée joue en fond de l'accueil, ou en plein écran (« Start on the last channel »).
    // Plein écran seulement derrière l'écran de démarrage, une seule fois : jamais au retour dans l'app, jamais sous les doigts.
    val lastStart = remember { booleanArrayOf(SplashState.cover && cfg.startLast) }
    LaunchedEffect(all, ShieldRow.open) {
        if (bg == null && ShieldRow.open == null) {
            val id = hist.firstOrNull()
            if (id != null) bg = all.firstOrNull { it.id == id }
            if (lastStart[0] && all.isNotEmpty()) {
                lastStart[0] = false
                if (SplashState.cover && screen == "" && bg != null && shown.any { it.id == bg?.id }) { full = true; quietStart = true }
            }
        }
    }
    // Films verrouillés ou déverrouillés : l'index « Direct → VOD » est refait sans (ou avec) eux.
    remember { VodPrefs.load(ctx); 0 }
    val lockV = if (Lock.on) VodPrefs.lockCats else emptySet()
    val lockV0 = remember { arrayOf(lockV) }
    LaunchedEffect(lockV) { if (lockV0[0] != lockV) { lockV0[0] = lockV; LiveVod.forget(ctx); delay(1500); LiveVod.warm(ctx) } }
    // Ouverte par le réveil de l'appareil, app encore en mémoire : la dernière chaîne en plein écran si c'est le réglage,
    // sinon l'app reste où elle était. (App fermée : l'écran de démarrage s'en charge, juste au-dessus.)
    LaunchedEffect(WakeStart.go, bg?.id, shown) {
        if (!WakeStart.go) return@LaunchedEffect
        if (!cfg.startLast) { WakeStart.go = false; return@LaunchedEffect }
        if (bg == null || shown.isEmpty()) return@LaunchedEffect
        WakeStart.go = false
        if (shown.none { it.id == bg?.id }) return@LaunchedEffect
        editCh = null; editCat = null; menuFrom = ""; screen = ""; full = true; quietStart = true
    }
    // Direct → VOD : petit index préparé en tâche de fond (basse priorité, seulement après quelques secondes sans touche).
    LaunchedEffect(Unit) { delay(4000); LiveVod.warm(ctx) }
    // Format d'image retenu pour cette chaîne.
    LaunchedEffect(bg?.id) { bg?.let { PicMode.load(ctx, it.id) } }
    // Décalage audio propre à la chaîne en cours (Audio delay).
    LaunchedEffect(bg?.id) { bg?.let { AudioSync.use(ctx, "ch_${it.id}") } }
    // Clé : le flux de la chaîne en cours (changer de version relance la lecture, renommer ne la relance pas).
    val bgUrl = bg?.let { b -> all.firstOrNull { it.id == b.id }?.url ?: b.url }
    // Un enregistrement tient la connexion : la chaîne de fond est la chaîne enregistrée (la seule qu'on puisse regarder).
    val held = bgUrl?.let { OneLine.blocks(it) }
    LaunchedEffect(held?.id, bg?.id, all) {
        val h = held ?: return@LaunchedEffect
        val ch = all.firstOrNull { it.id == h.chId } ?: return@LaunchedEffect
        if (ch.id == bg?.id) return@LaunchedEffect
        if (full && screen == "") Toast.makeText(ctx, tr("Recording " + own(niceName(ch.name)) + ": it uses your connection"), Toast.LENGTH_LONG).show()
        bg = ch
    }
    LaunchedEffect(bg?.id, resumeTick, bgUrl, Tshift.back, OneLine.stateOf(bgUrl)) {
        // Une carte de la Shield attend : on ne lance pas l'ancienne chaîne juste avant la nouvelle (une seule connexion).
        if (ShieldRow.open != null) return@LaunchedEffect
        ranBg[0] = bg?.id
        if (switching[0]) return@LaunchedEffect   // l'enregistrement s'arrête pour laisser la place à autre chose
        // Timeshift lancé : sa connexion est fermée avant d'ouvrir la chaîne (une seule connexion). Sinon, ne fait rien.
        Tshift.stopWait()
        // Pas de chaîne en direct pendant les enregistrements (ex. retour de l'écran d'accueil Android)
        val c = if (liveOff(liveScreen, cfg.bgSound)) null else bg
        if (c != null) {
            resetTracks(exo)
            retries[0] = 0
            playErr = ""
            retryOn = false
            AutoVer.reset()
            val lu = all.firstOrNull { it.id == c.id }?.url ?: c.url
            if (OneLine.blocks(lu) != null) { exo.stop(); return@LaunchedEffect }
            val own = OneLine.own(lu)
            if (own != null) {
                // Chaîne en cours d'enregistrement : on attend ses premières secondes, puis on la lit dans le fichier.
                exo.stop()
                val ok = kotlinx.coroutines.withTimeoutOrNull(45000L) { while (!own.ready && !own.bad && !own.done) delay(100); own.ready } ?: false
                if (!ok) {
                    if (own.bad) Toast.makeText(ctx, tr("This channel can't be watched while it is recording"), Toast.LENGTH_LONG).show()
                    return@LaunchedEffect
                }
            } else if (OneLine.key(lu).isNotEmpty()) OneLine.settle()
            try {
                // Flux à jour (une autre version a pu être choisie depuis : voir « Other version »).
                val su = StreamHdr.split(all.firstOrNull { it.id == c.id }?.url ?: c.url)
                mainHdr.cur = su.second
                liveUri[0] = su.first
                exo.setMediaItem(MediaItem.fromUri(su.first))
                exo.prepare()
                exo.playWhenReady = true
            } catch (e: IllegalStateException) {
                // e.g. a DASH (.mpd) stream: this player build cannot open it. Do not crash.
                exo.stop()
                Toast.makeText(ctx, tr("This channel's stream type is not supported (" + c.name + ")"), Toast.LENGTH_LONG).show()
            }
        } else {
            exo.pause()
        }
    }
    // « Switch version automatically » : la chaîne ne marche plus, on essaie ses autres versions, une fois chacune.
    val avAll by rememberUpdatedState(all)
    val avCfg by rememberUpdatedState(cfg)
    val avFront by rememberUpdatedState(full && screen == "")
    LaunchedEffect(AutoVer.say, full, screen) {
        // Dit seulement quand la chaîne est à l'écran (sinon : en y revenant).
        if (AutoVer.say.isNotEmpty() && avFront) { Toast.makeText(ctx, tr(AutoVer.say), Toast.LENGTH_LONG).show(); AutoVer.say = "" }
    }
    LaunchedEffect(exo, cfg.autoVer) {
        if (!cfg.autoVer) return@LaunchedEffect
        val w = AutoVer.watch
        var pos0 = -1L
        var asked = 0L
        var probe: kotlinx.coroutines.Job? = null
        w.reset()
        while (true) {
            delay(500)
            val item = exo.currentMediaItem
            val u = item?.localConfiguration?.uri?.toString().orEmpty()
            val c = bg
            // Pause, autre écran, enregistrement, timeshift, app cachée : ce n'est pas une panne.
            if (c == null || u.isEmpty() || u != liveUri[0] || !exo.playWhenReady || !liveWanted || !RecService.seen || Tshift.active ||
                switching[0] || OneLine.holder(u) != null) { w.reset(); continue }
            val pos = exo.currentPosition
            val alive = exo.playbackState == Player.STATE_READY && pos != pos0
            pos0 = pos
            val err = exo.playerError
            val code = (err?.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode ?: 0
            // Connexion déjà prise (toutes les versions seraient refusées) ou format que la TV ne lit pas : on ne change pas.
            if (code == 456 || code == 458 || code == 429 || (err != null && err.errorCode !in 1000..3999)) { w.reset(); continue }
            val go = w.tick(500L, alive, code in 400..499, if (AutoVer.chId == 0) DeadWatch.FIRST else DeadWatch.NEXT)
            if (w.healthy) { AutoVer.tried.clear(); AutoVer.over = false }
            if (AutoVer.over) continue
            if (!go) {
                val now = android.os.SystemClock.elapsedRealtime()
                if (w.ask && probe?.isActive != true && now - asked >= 2000L) {
                    asked = now
                    probe = launch { val ok = AutoVer.online(); if (exo.currentMediaItem?.localConfiguration?.uri?.toString() == u) w.answer(ok) }
                }
                continue
            }
            val l = avAll; val g = avCfg
            val me = l.firstOrNull { it.id == c.id } ?: c
            val raw = channels.firstOrNull { it.id == c.id }?.url.orEmpty()
            val vers = withContext(Dispatchers.Default) {
                Versions.of(me, l, g).filter { me.cat in g.footOnly || it.cat !in g.footOnly }.map { it.name to it.url }
            }
            AutoVer.tried.add(AutoVer.urlOf(c.id) ?: me.url)
            val nx = AutoVer.next(me.url, raw, vers, AutoVer.tried)
            // Plus rien à essayer : retour au flux habituel, qui continue de se relancer comme d'habitude.
            if (nx == null && AutoVer.chId == 0) { AutoVer.over = true; continue }
            val to = nx?.second ?: me.url
            if (OneLine.key(to).isNotEmpty()) { exo.stop(); OneLine.settle(); delay(500) }
            // On a zappé, ou quitté l'écran, pendant ce temps.
            if (bg?.id != c.id || u != liveUri[0] || exo.currentMediaItem?.localConfiguration?.uri?.toString() != u ||
                !liveWanted || !RecService.seen || Tshift.active || OneLine.holder(to) != null) continue
            if (nx == null || to == me.url) { if (nx == null) AutoVer.back() else { AutoVer.took(0, "") } } else AutoVer.took(c.id, to)
            AutoVer.say = if (nx == null) "No other version works" else if (nx.first.isEmpty()) "Original version" else "Switched to " + own(niceName(nx.first))
            try {
                resetTracks(exo)
                retries[0] = 0; playErr = ""; retryOn = false
                val su = StreamHdr.split(to)
                mainHdr.cur = su.second
                liveUri[0] = su.first
                exo.setMediaItem(MediaItem.fromUri(su.first))
                exo.prepare()
                exo.playWhenReady = true
            } catch (e: IllegalStateException) { exo.stop() }
        }
    }
    // Muet aussi pendant l'ouverture : le son de la chaîne arrive avec l'accueil.
    LaunchedEffect(full, cfg.bgSound, SplashState.cover) { exo.volume = if (SplashState.cover || (!full && !cfg.bgSound)) 0f else 1f }

    // Chaîne choisie sur l'accueil de la Shield : en plein écran, comme depuis une carte de l'accueil de l'app.
    LaunchedEffect(ShieldRow.open, all) {
        val id = ShieldRow.open ?: return@LaunchedEffect
        if (all.isEmpty()) { delay(15000); ShieldRow.open = null; return@LaunchedEffect }
        val ch = shown.firstOrNull { it.id == id }
        if (ch != null) {
            val same = bg?.id == id
            reminder = null; editCh = null; editCat = null
            FavZap.on = false
            play(ch)
            full = true; quietStart = false; miniStart = true; fromGuide = false; fromReplay = false; fromSports = false
            guideFromMini = false; guideFromPlayer = false; menuFrom = ""; screen = ""
            if (same) resumeTick++
        } else resumeTick++     // chaîne disparue : l'app s'ouvre comme d'habitude
        ShieldRow.open = null
    }
    // Rangée de l'accueil de la Shield : chaînes récentes et leurs programmes, notés après quelques secondes de calme.
    LaunchedEffect(hist, shown, epgBase.progs) {
        delay(4000)
        if (shown.isEmpty() || epgBase.progs.isEmpty()) return@LaunchedEffect
        val l = hist.distinct().mapNotNull { id -> shown.firstOrNull { it.id == id } }
        val g = epgBase
        withContext(Dispatchers.IO) { ShieldRow.save(ctx, l, g) }
    }

    // Météo (Open-Meteo) pour la ville choisie, actualisée toutes les 30 minutes.
    LaunchedEffect(cfg.city) {
        if (cfg.city.isBlank()) {
            weather = ""
        } else {
            while (true) {
                weather = fetchWeather(cfg.city.trim())
                delay(30 * 60 * 1000L)
            }
        }
    }

    // Signale à l'écran de démarrage que l'accueil est prêt.
    LaunchedEffect(channels.size, status, sources) {
        SplashState.ready = sources.none { it.enabled } ||
            (channels.isNotEmpty() && !status.startsWith("Loading"))
    }

    // Rafraîchit l'affichage "en cours / à suivre" toutes les 30 s.
    LaunchedEffect(Unit) {
        while (true) {
            delay(30000)
            epgRaw = epgRaw.touch()
        }
    }

    // Chargement des sources et des guides, puis rechargement des guides toutes les 30 minutes.
    LaunchedEffect(sources, cfg.epgs, cfg.ownEpgOnly, cfg.guideShift, reload, wakeTick) {
        val sources = sources.filter { it.enabled }
        val cacheKey = sources.joinToString("|") { "${it.id}${it.type}${it.host}${it.user}${it.pass}${it.url}${it.epg}${it.output}${it.useAuth}" } +
            "#" + cfg.epgs.joinToString("|") + "#mine" + (if (cfg.ownEpgOnly) "#own" else "") +
            cfg.guideShift.filter { it.value != 0 }.entries.sortedBy { it.key }.joinToString("") { "#gs${it.key}${it.value}" }
        // Forcé seulement par une nouvelle demande « Refresh » (pas par le réveil, qui reste silencieux).
        lastGuideKey[0] = cacheKey
        val force = reload > reloadSeen[0]
        reloadSeen[0] = reload
        // 0 = synchronisation périodique désactivée
        val maxAge = if (cfg.syncHours > 0) cfg.syncHours * 3600_000L else Long.MAX_VALUE / 4
        PlayerPrefs.srcInsecure = sources.any { it.insecure }
        PlayerPrefs.applyInsecure(PlayerPrefs.bool(ctx, "insecure", false) || PlayerPrefs.srcInsecure)
        val firstRun = !startChecked
        startChecked = true
        SyncState.busy = false
        var haveCache = false
        var fresh = false
        // Écran recréé (retour avec le bouton Home) : les données en mémoire sont déjà les bonnes.
        // On ne relit pas le cache (relecture lourde qui remplaçait toutes les rangées et bloquait le menu).
        // Mêmes sources et guides qu'avant : si l'un d'eux ne répond pas, on garde ses chaînes / programmes déjà connus.
        val same = AppMem.key == cacheKey && channels.isNotEmpty()
        val retryNow = srcRetry[1] == 1
        srcRetry[1] = 0
        val mem = !force && AppMem.key == cacheKey && channels.isNotEmpty() && (epgRaw.progs.isNotEmpty() || epgRaw.chans.isNotEmpty())
        if (mem) {
            haveCache = true
            fresh = System.currentTimeMillis() - lastSync < maxAge && !retryNow
            status = ""
            report = AppMem.report
        } else if (!force) {
            val cc = withContext(Dispatchers.IO) { GuideCache.loadChannels(ctx, cacheKey) }
            val ce = withContext(Dispatchers.IO) { GuideCache.loadEpg(ctx, cacheKey) }
            if (cc != null && ce != null) {
                channels = cc.first
                epgRaw = dedupEpg(ce.first)
                lastSync = ce.second
                haveCache = true
                fresh = System.currentTimeMillis() - ce.second < maxAge && !(cfg.updateOnStart && firstRun)
                status = ""
                report = listOf("Loaded from cache")
                AppMem.key = cacheKey; AppMem.report = report
            }
        }
        suspend fun fetchGuides(urls: List<String>, into: MutableList<String>, show: Boolean, list: List<Channel>, keep: Set<String> = emptySet()): Epg {
            withContext(Dispatchers.IO) { GuideMap.load(ctx); GuideIdx.load(ctx) }
            val before = epgRaw
            val lost = HashSet(keep)       // ID dont le guide (ou la source) n'a pas répondu
            val only = mkEpgFilter(list, cfg.ov)
            // Chaînes avec replay : leur guide garde le passé récent (pour revoir les programmes).
            val arc = list.filter { it.arch > 0 }
            Catchup.pastIds = (arc.map { it.epgId } + arc.mapNotNull { cfg.ov[it.id]?.epg }).filter { it.isNotBlank() }.toHashSet()
            Catchup.pastKeys = arc.map { mkey(it.name) }.filter { it.isNotEmpty() }.toHashSet()
            var g = Epg(emptyMap())
            var n = 0
            val gmap = LinkedHashMap<String, Set<String>>()   // guide -> chaînes avec programmes (Réglages > Guides)
            for (u in urls) {
                n++
                if (show) status = "Loading guide $n/${urls.size}…"
                try {
                    val got = loadGuide(ctx, u, only, !show)
                    val e = got.let { x -> val m = cfg.guideShift[u] ?: 0; if (m == 0) x else shiftEpg(x, x.progs.keys.associateWith { m }) }
                        // Chaînes « oubliées » par ce guide : ni programmes ni nom (le rapprochement automatique ne les reprend pas ici).
                        .let { x -> val fg = cfg.epgForget[u].orEmpty().toHashSet(); if (fg.isEmpty()) x else Epg(x.progs.filterKeys { it !in fg }, x.chans.filter { it.id !in fg }) }
                    g = mergeEpg(g, e)
                    // Guide lu en partie : les chaînes qui manquent gardent leurs anciens programmes.
                    val old = if (got.cut) GuideMap.ids[u].orEmpty() - cfg.epgForget[u].orEmpty().toSet() else emptySet()
                    lost.addAll(old)
                    gmap[u] = e.progs.keys.toHashSet().also { it.addAll(old) }
                    GuideIdx.ids[u] = e.chans.map { it.id }.toHashSet().also { if (got.cut) it.addAll(GuideIdx.ids[u].orEmpty()) }
                    into.add("OK - Guide $n : ${e.chans.size} channels, ${e.progs.size} with programmes" + (if (got.cut) " (incomplete file)" else ""))
                } catch (ex: Exception) {
                    if (ex is kotlinx.coroutines.CancellationException) throw ex
                    into.add("ERROR - Guide $n : ${ex.message}")
                    GuideMap.ids[u]?.let { s -> gmap[u] = s; lost.addAll(s - cfg.epgForget[u].orEmpty().toSet()) }
                }
            }
            if (gmap.isNotEmpty()) withContext(Dispatchers.IO) { GuideMap.save(ctx, gmap.keys.toList(), gmap); GuideIdx.save(ctx); GuideStore.clean(ctx, urls) }
            // Au moins un guide a répondu : ceux qui manquent gardent leurs anciens programmes.
            if (AppMem.key == cacheKey && lost.isNotEmpty() && (g.progs.isNotEmpty() || g.chans.isNotEmpty())) {
                g = mergeEpg(g, Epg(before.progs.filterKeys { it in lost }, before.chans.filter { it.id in lost }))
            }
            return g
        }

        var guideUrls: List<String> = emptyList()
        if (!(haveCache && fresh)) {
            SyncState.busy = true
            // Cache missing or old: refresh (silently when cached data is already shown).
            if (!haveCache) status = "Loading channels…"
            val chs = ArrayList<Channel>()
            val urls = ArrayList<String>(cfg.epgs)
            val rep = ArrayList<String>()
            val keepIds = HashSet<String>()
            for (s in sources) {
                val old = if (same) channels.filter { it.src == s.id } else emptyList()
                try {
                    val r = loadSource(ctx, s)
                    if (r.first.isEmpty() && old.isNotEmpty()) throw Exception("No channel received")
                    chs.addAll(r.first)
                    // Option « mes guides seulement » : le guide du fournisseur n'est pas chargé (sauf adresse saisie à la main dans la source).
                    if (!cfg.ownEpgOnly) urls.add(s.epg.ifBlank { r.second }) else if (s.epg.isNotBlank()) urls.add(s.epg)
                    rep.add("OK - ${s.name} : ${r.first.size} channels")
                } catch (ex: Exception) {
                    if (ex is kotlinx.coroutines.CancellationException) throw ex
                    rep.add("ERROR - ${s.name} : ${ex.message}")
                    chs.addAll(old)
                    for (c in old) { keepIds.add(c.epgId); cfg.ov[c.id]?.epg?.let { keepIds.add(it) } }
                    if (s.epg.isNotBlank() && old.isNotEmpty()) urls.add(s.epg)
                }
            }
            val seen = HashSet<Int>()
            val newCh = chs.map { c ->
                var id = c.id
                while (!seen.add(id)) id++
                if (id == c.id) c else c.copy(id = id)
            }
            guideUrls = urls.filter { it.isNotBlank() }.distinct()
            val okAll = rep.none { it.startsWith("ERROR") }
            // Catégories masquées : ce que le fournisseur vient d'y ajouter est masqué aussi (avant de montrer la liste).
            // (channels : l'ancienne liste, en mémoire ou relue du cache au démarrage ; vide au tout premier chargement.)
            if (channels.isNotEmpty() && newCh.isNotEmpty()) {
                val was = channels; val g0 = cfg
                val hid = withContext(Dispatchers.Default) { hiddenNew(was, newCh, g0).toHashSet() }
                if (hid.isNotEmpty()) { cfg = cfg.copy(ov = setOvMany(cfg.ov, newCh.filter { it.id in hid }) { it.copy(hidden = true) }); saveCfg(ctx, cfg) }
            }
            // Catégories jamais vues (CatPicker.kt) : notées, et masquées si la source le demande.
            if (newCh.isNotEmpty()) {
                val was = channels; val g0 = cfg
                val r = withContext(Dispatchers.Default) { newCats(was, newCh, g0) }
                if (r.hide.isNotEmpty() || r.fresh.isNotEmpty() || r.known != g0.knownCats) {
                    val hid = r.hide.toHashSet()
                    cfg = cfg.copy(ov = if (hid.isEmpty()) cfg.ov else setOvMany(cfg.ov, newCh.filter { it.id in hid }) { it.copy(hidden = true) },
                        knownCats = r.known, newCats = (cfg.newCats + r.fresh).distinct())
                    saveCfg(ctx, cfg)
                }
            }
            if (newCh.isNotEmpty() || !haveCache) channels = newCh
            val g = fetchGuides(guideUrls, rep, !haveCache, newCh, keepIds)
            if (g.progs.isNotEmpty() || g.chans.isNotEmpty() || !(haveCache || same)) epgRaw = g
            lastSync = System.currentTimeMillis()
            report = rep.toList()
            AppMem.key = cacheKey; AppMem.report = report
            status = if (rep.any { it.startsWith("ERROR") }) "A source failed: see Settings > Sources" else ""
            if (okAll && newCh.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    GuideCache.saveChannels(ctx, cacheKey, newCh)
                    if (g.progs.isNotEmpty() || g.chans.isNotEmpty()) GuideCache.saveEpg(ctx, cacheKey, g)
                }
            }
            SyncState.busy = false
            if (okAll) srcRetry[0] = 0
            else if (cfg.syncHours > 0) {
                // Une source n'a pas répondu : nouvel essai toutes les 30 min (3 fois), puis à la mise à jour suivante.
                delay(if (srcRetry[0]++ < 3) minOf(1_800_000L, maxAge) else { srcRetry[0] = 0; maxAge })
                srcRetry[1] = 1
                wakeTick++
                return@LaunchedEffect
            }
            delay(maxAge)
        } else {
            // Rebuild the guide URL list (needed for later refreshes) without downloading channels again.
            guideUrls = (cfg.epgs + sources.map { it.epg }).filter { it.isNotBlank() }.distinct()
            delay(if (cfg.syncHours > 0) (maxAge - (System.currentTimeMillis() - lastSync)).coerceAtLeast(60_000L) else maxAge)
        }
        while (true) {
            if (guideUrls.isEmpty()) {
                val u = ArrayList<String>(cfg.epgs)
                for (s in sources) {
                    if (s.epg.isNotBlank()) u.add(s.epg)
                    else if (!cfg.ownEpgOnly) try { u.add(loadSource(ctx, s).second) } catch (ex: Exception) { }
                }
                guideUrls = u.filter { it.isNotBlank() }.distinct()
            }
            SyncState.busy = true
            val g2 = fetchGuides(guideUrls, ArrayList(), false, channels)
            SyncState.busy = false
            if (g2.progs.isNotEmpty() || g2.chans.isNotEmpty()) {
                epgRaw = g2
                lastSync = System.currentTimeMillis()
                withContext(Dispatchers.IO) { GuideCache.saveEpg(ctx, cacheKey, g2) }
            }
            delay(maxAge)
        }
    }

    MaterialTheme(colorScheme = if (Th.light) androidx.compose.material3.lightColorScheme() else darkColorScheme()) {
        // Fond derrière tout : noir pour une vidéo en plein écran, sinon celui du thème.
        Box(Modifier.fillMaxSize().background(if (screen == "" && cur != null && full) Color.Black else Th.night(255))) {
            // Lecteur vidéo toujours présent en fond : aperçu à l'accueil, plein écran en lecture.
            // Zoom / Fill : la zone vidéo est agrandie au-delà de l'écran (centrée).
            // Accueil : la vidéo se réduit en haut à droite (style Netflix) ; plein écran ailleurs. Passage animé dans les deux sens.
            val heroOn = screen == "" && !(cur != null && full) && cur != null
            // Passage plein écran ↔ accueil façon Netflix : rien ne bouge. Un voile noir couvre l'écran,
            // la vidéo change de taille derrière lui, puis le voile s'efface (0,24 s).
            var heroShown by remember { mutableStateOf(heroOn) }
            val veil = remember { Animatable(0f) }
            val veilNow = heroOn != heroShown
            LaunchedEffect(heroOn) {
                if (heroShown != heroOn) {
                    veil.snapTo(1f)
                    heroShown = heroOn
                    HeroAnim.shown = heroOn
                    delay(90) // le temps que la vidéo se redimensionne derrière le voile
                    veil.animateTo(0f, tween(240, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
                } else HeroAnim.shown = heroOn
            }
            val veilA = if (veilNow) 1f else veil.value
            val heroF = if (heroShown) 1f else 0f
            BoxWithConstraints(Modifier.fillMaxSize()) {
            // Football : la vidéo dans le mini téléviseur (en haut à droite, même place que dans l'écran Football).
            val sportsMini = liveScreen == "sports" && !full
            val vW = if (sportsMini) maxWidth * SPORT_W else maxWidth * (1f - (1f - HERO_W) * heroF)
            val vH = if (sportsMini) maxWidth * SPORT_W * (9f / 16f) else maxHeight + (maxWidth * HERO_W * (9f / 16f) - maxHeight) * heroF
            val sX = if (sportsMini) 1f else PicMode.scaleX(PicMode.main) * (1f - heroF) + heroF
            val sY = if (sportsMini) 1f else PicMode.scaleY(PicMode.main) * (1f - heroF) + heroF
            Box(Modifier.align(Alignment.TopEnd).then(if (sportsMini) Modifier.padding(top = SPORT_TOP, end = SPORT_END).clip(RoundedCornerShape(10.dp)) else Modifier).size(vW, vH), contentAlignment = Alignment.Center) {
            AndroidView(
                factory = {
                    PlayerView(it).apply {
                        player = exo
                        useController = false
                        // Le message d'erreur est affiché par notre propre boîte (en bas à gauche).
                        setErrorMessageProvider { _ -> android.util.Pair(0, "") }
                        findViewById<android.widget.TextView>(androidx.media3.ui.R.id.exo_error_message)?.apply {
                            setBackgroundColor(0)
                            setPadding(0, 0, 0, 0)
                            textSize = 0f
                        }
                    }
                },
                // Format d'image de la chaîne (Fit / Zoom / Fill).
                // Chaîne arrêtée (Films, Séries, enregistrements…) : la vue est cachée, sinon sa dernière image figée
                // apparaissait un instant en sortant d'une vidéo.
                update = {
                    // Avant la première image : pas de rectangle noir sur l'accueil bleu nuit.
                    it.setShutterBackgroundColor((if (heroShown) Th.night(255) else Color.Black).toArgb())
                    it.resizeMode = PicMode.resize(PicMode.main); SubStyle.size; SubStyle.bg; SubStyle.apply(it)
                    it.visibility = if (liveOff(liveScreen, cfg.bgSound)) android.view.View.INVISIBLE else android.view.View.VISIBLE
                },
                modifier = Modifier.requiredSize(vW * sX, vH * sY)
            )
            }
            }
            // Roue de chargement quand le flux attend des données (plein écran uniquement).
            if ((bufShow || (retryOn && !errShow)) && full && screen == "") {
                androidx.compose.material3.CircularProgressIndicator(
                    color = Th.sel, strokeWidth = 4.dp,
                    modifier = Modifier.align(Alignment.Center).size(56.dp)
                )
            }
            // Menu vertical : mêmes actions depuis tous les écrans.
            RailNav.hasReplay = replayCountries.isNotEmpty()
            RailNav.hasVod = sources.any { it.enabled && it.type == "xtream" }
            RailNav.countryName = countryLabel(cfg.country)
            RailNav.onCountry = onCycleCountry
            RailNav.go = go@{ d ->
                if (d == "exit" && !exitOk[0]) {
                    val on = Dvr.running(ctx).firstOrNull()
                    if (on != null) { exitRec = on; return@go }
                }
                // Navigation par le menu : ce n'est pas un retour du lecteur. La carte « lancée » ne doit plus être restaurée
                // (sinon, au retour de Recherche / Réglages, l'accueil revenait sur « Continue watching »).
                if (d != "home") HomeNav.cardId = HomeNav.NONE
                fromSports = false
                guideFromMini = false
                guideFromPlayer = false
                // Vers un écran principal : plus d'écran « d'où l'on vient » à retrouver.
                if (d !in setOf("multi", "search", "settings")) menuFrom = ""
                when (d) {
                    "home" -> { full = false; fromGuide = false; fromReplay = false; screen = "" }
                    "guide" -> screen = "guide"
                    "replay" -> { replayCountry = null; screen = "replay" }
                    "sports" -> screen = "sports"
                    "movies", "vod" -> screen = "movies"
                    "series" -> screen = "series"
                    "recs" -> screen = "recs"
                    "multi" -> { menuFrom = fromScreen(screen); screen = "multi" }
                    "search" -> if (screen != "search") {
                        menuFrom = fromScreen(screen)
                        // L'écran reste dessous : le menu se referme et la sélection retourne sur la carte quittée (Retour la retrouve).
                        if (menuFrom in setOf("movies", "series", "vod", "recs", "sports")) { RailNav.back = ""; RailNav.returnFocus?.invoke() }
                        screen = "search"
                    }
                    "settings" -> Lock.gate(Lock.needSet, { RailNav.back = "" }) { menuFrom = fromScreen(screen); settingsPage = ""; screen = "settings" }
                    // Quitter (menu de gauche) : l'app se ferme tout de suite.
                    "exit" -> {
                        // Sortie complète : l'écran se ferme puis l'app s'arrête vraiment (rien ne reste en mémoire,
                        // le prochain lancement repart à zéro avec l'écran de démarrage).
                        RailNav.back = ""
                        try { exo.stop() } catch (e: Exception) { }
                        SplashState.done = false
                        AppMem.channels = emptyList(); AppMem.epg = null; AppMem.key = ""
                        ShieldRow.soon(ctx)
                        activityOf(ctx)?.finishAndRemoveTask()
                        // Un enregistrement continue en arrière-plan : l'écran se ferme, l'app reste en vie pour lui.
                        // Sauvegarde automatique : l'écran se ferme tout de suite, l'app s'arrête quand elle est écrite.
                        AutoBackup.run(ctx)
                        if (!exitBg[0]) AutoBackup.thenStop()
                    }
                }
            }
            // Recherche : seule (Accueil, Guide, Replay) ou par-dessus l'écran d'où on l'a ouverte.
            val searchUi: @Composable () -> Unit = {
            SearchScreen(shown, epg, recs, cfg.remOn, cur?.id, { FavZap.on = false; play(it); full = true; quietStart = false; miniStart = true; fromGuide = false; fromReplay = false; menuFrom = ""; screen = "" }, { menuFrom = ""; screen = "recs" },
                { ch, p, act ->
                    when (act) {
                        "rec" -> Dvr.schedule(ctx, ch, p, "rec")
                        "rem" -> Dvr.schedule(ctx, ch, p, "rem")
                        "unrec" -> Dvr.unrec(ctx, "${ch.id}_${p.start}_rec")
                        "unrem" -> Dvr.remove(ctx, "${ch.id}_${p.start}_rem")
                        "series" -> { cfg = toggleSeries(cfg, ch, p.title, true); saveCfg(ctx, cfg) }
                        "unseries" -> { cfg = toggleSeries(cfg, ch, p.title, false); saveCfg(ctx, cfg) }
                    }
                }, over = searchOver) { screen = menuFrom; menuFrom = "" }
            }
            when {
                // Première source en cours de chargement (ajoutée depuis la page de bienvenue).
                // Les chaînes sont là : on choisit ses catégories pendant que le guide se charge derrière.
                firstLoad && sources.isNotEmpty() && firstStep == 1 -> WelcomeBg {
                    CatPicker(sources[0], all, cfg, { cfg = it; saveCfg(ctx, it) }) { firstStep = 2 }
                }
                firstLoad && sources.isNotEmpty() -> FirstLoad(status, if (firstStep == 0) channels.count { it.src == sources[0].id } else channels.size, firstStep == 2,
                    { if (firstStep == 0) firstStep = if (channels.distinctBy { it.cat }.size > 1) 1 else 2
                      else { firstLoad = false; screen = ""; Welcome.clear() } },
                    // Aucune chaîne (ou Retour) : la source est retirée, le formulaire revient avec ce qui a été tapé.
                    { m -> firstLoad = false; Welcome.err = m; channels = emptyList(); saveSources(ctx, emptyList()); sources = emptyList() })
                // Aucune source : page de bienvenue (les Réglages n'ont pas de sens avant).
                sources.isEmpty() -> WelcomeScreen(
                    { src -> val l = listOf(src); saveSources(ctx, l); sources = l; firstStep = 0; firstLoad = true },
                    { l, c, prefs ->
                        // Sauvegarde d'un autre appareil : tout est écrit, puis l'app redémarre pour tout relire.
                        if (prefs != null) importPrefs(ctx, prefs)
                        saveSources(ctx, l); saveCfg(ctx, c.copy(dvrUri = cfg.dvrUri))     // le disque reste celui de cet appareil
                        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                            try { ctx.applicationContext.startActivity(android.content.Intent.makeRestartActivityTask(android.content.ComponentName(ctx.applicationContext, MainActivity::class.java))) } catch (e: Exception) { }
                            Runtime.getRuntime().exit(0)
                        }, 1500)
                    })
                screen == "settings" && !setOver -> CompositionLocalProvider(LocalThemed provides true) { SettingsHub(
                    settingsPage,
                    sources, cfg, all, epg.chans, report, lastSync, recs,
                    { a, i -> recAct(a, i) },
                    { l -> saveSources(ctx, l); sources = l },
                    { cfg = it; saveCfg(ctx, it) },
                    { reload++ },
                    sources.isNotEmpty(),
                    { screen = menuFrom; menuFrom = "" }
                ) }
                liveScreen == "recs" -> CompositionLocalProvider(LocalThemed provides true) { RecordingsScreen(recsV, all, epg, cfg.dvrUri, { a, i -> recAct(a, i) }) { screen = "" } }
                liveScreen == "movies" || liveScreen == "series" || liveScreen == "vod" -> CompositionLocalProvider(LocalThemed provides true) {
                    // Films et Séries : deux entrées du menu, même écran.
                    val vk = if (liveScreen == "series") "series" else "movie"
                    VodScreen(vk, sources.filter { it.enabled && it.type == "xtream" }, cfg, { r -> watchCatch(r, if (screen != "catchplay") screen else catchBack) }) {
                        // Ouvert depuis le guide (touche Lecture) : Retour y ramène.
                        // Retour au guide : il revient sur le programme et la catégorie quittés (pas sur la chaîne en cours).
                        GuideState.fromVod = LiveVod.backTo == "guide"
                        screen = if (LiveVod.backTo == "guide") "guide" else ""
                        LiveVod.backTo = ""
                    }
                }
                screen == "catchplay" -> key(catchRec?.id) { RecPlayerScreen(exo, catchRec, emptyList(), { }) { screen = catchBack } }
                screen == "replay" -> CompositionLocalProvider(LocalThemed provides true) {
                    ReplayScreen(if (rc.isEmpty()) shown else filterCountry(shown, rc, cfg), epg, { ch -> FavZap.on = false; play(ch); full = true; quietStart = false; miniStart = false; fromGuide = false; fromReplay = true; screen = "" }, { ch, p ->
                        val u = Catchup.url(ch, p)
                        if (u != null) {
                            watchCatch(Rec("cu_${ch.id}_${p.start}", ch.id, ch.name, u, p.title, p.start, p.stop, "catchup", "done", path = u, thumb = p.icon, logo = ch.icon), "replay")
                        }
                    }, countryName = if (replayCountries.size <= 1) "" else countryLabel(rc), onCountry = onCycleReplayCountry) { screen = "" }
                }
                screen == "recplay" -> key(recPlayId) { RecPlayerScreen(exo, recs.firstOrNull { it.id == recPlayId }, recs, { recPlayId = it }) { screen = "recs" } }
                screen == "multi" -> MultiviewScreen(exo, shown, epg, cur) { screen = menuFrom; menuFrom = "" }
                // Sports (football) : matchs du guide, en direct et à venir.
                liveScreen == "sports" -> CompositionLocalProvider(LocalThemed provides true) {
                    SportsScreen(footChans, epg, recs, cfg, cur, { FavZap.on = false; play(it); full = true; quietStart = false; miniStart = true; fromGuide = false; fromReplay = false; fromSports = true; screen = "" },
                        // Mini téléviseur : la chaîne joue sans changer le pays ni l'historique.
                        { ch -> if (OneLine.blocks(ch.url) == null) bg = ch },
                        { ch, p, act ->
                            when (act) {
                                "rec" -> Dvr.schedule(ctx, ch, p, "rec")
                                "unrec" -> Dvr.unrec(ctx, "${ch.id}_${p.start}_rec")
                                "stoprec" -> Dvr.stop("${ch.id}_${p.start}_rec")   // garde ce qui est déjà enregistré
                                "rem" -> Dvr.schedule(ctx, ch, p, "rem")
                                "unrem" -> Dvr.remove(ctx, "${ch.id}_${p.start}_rem")
                            }
                        }, { cfg = it; saveCfg(ctx, it) }) { screen = "" }
                }
                screen == "search" && !searchOver -> searchUi()
                screen == "guide" -> EpgGrid(
                    shownC, epg, cur, cfg.showNums, recs, cfg.remOn, cfg.dvrUri.isNotBlank(),
                    { play(it); full = true; quietStart = false; miniStart = false; fromGuide = true; fromReplay = false; if (guideFromMini) guideFromPlayer = true; guideFromMini = false; screen = "" },
                    { ch, p, act ->
                        when (act) {
                            "rec" -> Dvr.schedule(ctx, ch, p, "rec")
                            "rem" -> Dvr.schedule(ctx, ch, p, "rem")
                            "unrec" -> Dvr.unrec(ctx, "${ch.id}_${p.start}_rec")
                            "unrem" -> Dvr.remove(ctx, "${ch.id}_${p.start}_rem")
                            "series" -> { cfg = toggleSeries(cfg, ch, p.title, true); saveCfg(ctx, cfg) }
                            "unseries" -> { cfg = toggleSeries(cfg, ch, p.title, false); saveCfg(ctx, cfg) }
                        }
                    },
                    { editCh = it.id },
                    { editCat = it },
                    editCh != null || PicFind.title != null,
                    // Onglet pays dans la barre du guide seulement s'il y a des pays à choisir.
                    country = cfg.country, countryName = if (countriesPresent(shown, cfg).isEmpty()) "" else countryLabel(cfg.country), onCountry = onCycleCountry,
                    onCatchup = { ch, p ->
                        val u = Catchup.url(ch, p)
                        if (u != null) {
                            watchCatch(Rec("cu_${ch.id}_${p.start}", ch.id, ch.name, u, p.title, p.start, p.stop, "catchup", "done", path = u, thumb = p.icon, logo = ch.icon), "guide")
                        }
                    },
                    backDirect = guideFromMini || guideFromPlayer,
                    onVod = { v -> LiveVod.open(v); LiveVod.backTo = "guide"; RailNav.back = if (v.kind == "series") "series" else "movies"; screen = if (v.kind == "series") "series" else "movies" }
                ) {
                    if (guideFromMini) { guideFromMini = false; miniStart = true; quietStart = false; MiniNav.sel = 1 }
                    // Chaîne choisie dans un guide ouvert depuis le lecteur : retour au direct en plein écran, barre d'info affichée.
                    else if (guideFromPlayer) { guideFromPlayer = false; fromGuide = false; full = true; miniStart = false; quietStart = false }
                    else if (fromGuide) { fromGuide = false; full = false } else miniStart = true
                    screen = ""
                }
                // Match lancé depuis Football : lecteur du match (pas de zapping ; Retour revient à Football sur sa carte).
                cur != null && full && fromSports -> MatchPlayer(exo, cur, all, cfg, { play(it) },
                    { fromSports = false; guideFromMini = true; screen = "guide" }, onCfg = { cfg = it; saveCfg(ctx, it) }) {
                    fromSports = false; full = false; RailNav.back = ""; screen = "sports"
                }
                cur != null && full -> PlayerScreen(
                    recs, { ch, p, act ->
                        when (act) {
                            "rec" -> Dvr.schedule(ctx, ch, p, "rec")
                            "rem" -> Dvr.schedule(ctx, ch, p, "rem")
                            "unrec" -> Dvr.unrec(ctx, "${ch.id}_${p.start}_rec")
                            "unrem" -> Dvr.remove(ctx, "${ch.id}_${p.start}_rem")
                            "series" -> { cfg = toggleSeries(cfg, ch, p.title, true); saveCfg(ctx, cfg) }
                            "unseries" -> { cfg = toggleSeries(cfg, ch, p.title, false); saveCfg(ctx, cfg) }
                        }
                    },
                    sources,
                    // Chaîne lancée depuis « ★ Favorites » : Haut / Bas zappent seulement entre les favoris (numéros normaux gardés).
                    cur, exo, (if (FavZap.on && Favs.has(cur.id)) Favs.list(shownC).ifEmpty { shownC } else shownC), epg, all, cfg, reminder != null || recWarn != null, weather, miniStart, quietStart, hist, { cfg = it; saveCfg(ctx, it) }, { play(it) }, { guideFromMini = true; screen = "guide" },
                    { hist = it; saveHist(ctx, it) },
                    panelAll = shown,
                    numList = shownC,
                    // « From the start » : la page du titre dans Films / Séries ; Retour revient à la chaîne.
                    onVod = { v -> LiveVod.open(v); LiveVod.backTo = ""; screen = if (v.kind == "series") "series" else "movies" }
                ) {
                    if (fromReplay) { fromReplay = false; full = false; screen = "replay" }
                    else if (fromSports) { fromSports = false; full = false; RailNav.back = ""; screen = "sports" }
                    else if (fromGuide) screen = "guide" else onRootBack { full = false }
                }
                else -> CompositionLocalProvider(LocalThemed provides true) { Home(
                    shownC, sources, epg, status, hist, cur,
                    { play(it); full = true; quietStart = false; miniStart = true; fromGuide = false; fromReplay = false; fromSports = false },
                    { screen = "search" }, { Lock.gate(Lock.needSet) { settingsPage = ""; screen = "settings" } }, { Lock.gate(Lock.needSet) { settingsPage = "sources"; screen = "settings" } },
                    { editCh = it.id },
                    { screen = "guide" },
                    { screen = "recs" }, { screen = "multi" },
                    cfg.merge,
                    countryName = countryLabel(cfg.country), onCountry = onCycleCountry,
                    onReplay = { replayCountry = null; screen = "replay" },
                    onHist = { hist = it; saveHist(ctx, it) }, editing = editCh != null
                ) }
            }
            // Recherche par-dessus : une fenêtre à part, donc l'écran du dessous ne reçoit aucune touche.
            if (searchOver) androidx.compose.ui.window.Dialog(
                onDismissRequest = { screen = menuFrom; menuFrom = "" },
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
            ) {
                val dw = (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
                SideEffect {
                    dw?.setDimAmount(0f)
                    // Le clavier se pose par-dessus, comme ailleurs : la page ne bouge pas.
                    dw?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
                }
                searchUi()
            }
            // Réglages par-dessus Films / Séries / Enregistrements : l'écran reste dessous, assombri.
            if (setOver) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (Th.deep) 0.25f else 0.55f)))
                // Les flèches restent dans les Réglages : sans ça, Gauche pouvait choisir une carte de l'écran resté dessous
                // (ex. le grand match de Football) au lieu de la colonne de gauche.
                Box(Modifier.fillMaxSize().focusProperties { exit = { FocusRequester.Cancel } }.focusGroup()) {
                CompositionLocalProvider(LocalThemed provides true) { SettingsHub(
                    settingsPage,
                    sources, cfg, all, epg.chans, report, lastSync, recs,
                    { a, i -> recAct(a, i) },
                    { l -> saveSources(ctx, l); sources = l },
                    { cfg = it; saveCfg(ctx, it) },
                    { reload++ },
                    sources.isNotEmpty(),
                    { screen = menuFrom; menuFrom = ""; setClosed++ }
                ) }
                }
            }
            // Exit pendant un enregistrement : la sélection est sur « Exit and keep recording » (rien n'est perdu).
            val xr = exitRec
            if (xr != null) {
                val keep = { exitRec = null; exitKept++ }
                PanelDialog("Recording in progress", { keep() }, side = PSide("Recording") { _ -> RecItemCard(xr) }) {
                    item { PItem("Exit and keep recording", "It continues in the background", { exitRec = null; exitOk[0] = true; exitBg[0] = true; RailNav.go("exit") }, autoFocus = true, leading = { f -> VMenuIcon("rec", f) }) }
                    item { PItem("Stop it and exit", "What is already recorded is kept", { exitRec = null; exitOk[0] = true; Dvr.closeAll(ctx); RailNav.go("exit") }, leading = { f -> VMenuIcon("stop", f) }) }
                    item { PItem("Stay in Elite TV", "The recording continues", { keep() }, leading = { f -> VMenuIcon("play", f) }) }
                }
            }
            // On reste : la sélection retourne sur « Exit » dans le menu.
            LaunchedEffect(exitKept) {
                if (exitKept > 0) {
                    for (t in 0 until 24) {
                        delay(40)
                        RailNav.focusItem?.invoke("exit")
                        if (RailNav.hasFocus) break
                    }
                    RailNav.back = ""
                }
            }
            // Fermeture : la sélection revient sur l'icône Réglages du menu (Retour la referme sur l'écran, Droite y retourne).
            LaunchedEffect(setClosed) {
                if (setClosed > 0) {
                    for (t in 0 until 24) {
                        delay(40)
                        RailNav.focusItem?.invoke("settings")
                        if (RailNav.hasFocus) { RailNav.returning = true; break }
                    }
                    RailNav.back = ""
                }
            }
            PinHost()
            // Voile noir du passage plein écran ↔ accueil (par-dessus tout).
            if (veilA > 0f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = veilA }.background(Color.Black))
            val ec = editCh
            if (ec != null) {
                ChannelEditor(ec, all, cfg, epg.chans, { cfg = it; saveCfg(ctx, it) }, nowTitle = remember(ec) { PicFind.forMenu.also { PicFind.forMenu = null } ?: all.firstOrNull { it.id == ec }?.let { epg.now(it.epgId)?.title }.orEmpty() }, now = remember(ec) { all.firstOrNull { it.id == ec }?.let { epg.now(it.epgId) } },
                    onVersion = { v ->
                        // Autre version : devient le flux de cette chaîne (gardé), puis lancée en plein écran.
                        val ch = all.firstOrNull { it.id == ec }
                        if (ch != null) {
                            cfg = cfg.copy(ov = setOvMany(cfg.ov, listOf(ch)) { it.copy(src = if (v.id == ch.id) 0 else v.id) }); saveCfg(ctx, cfg)
                            play(ch); full = true; quietStart = false; miniStart = true; fromGuide = false; fromReplay = false
                            Toast.makeText(ctx, tr(if (v.id == ch.id) "Original version" else "Now using: " + own(niceName(v.name))), Toast.LENGTH_SHORT).show()
                        }
                    }) { editCh = null }
            }
            val ecat = editCat
            if (ecat != null) LockGate({ editCat = null }) {
                CategoryEditor(ecat, all, cfg, { cfg = it; saveCfg(ctx, it) }) { editCat = null }
            }
            // "Find better picture" (ouvert depuis le menu d'un programme ou d'une carte de l'accueil).
            val pft = PicFind.title
            if (pft != null) {
                PicFinder(pft, cfg.pics[picKey(pft)], { url ->
                    cfg = cfg.copy(pics = if (url == null) cfg.pics - picKey(pft) else cfg.pics + (picKey(pft) to url))
                    saveCfg(ctx, cfg)
                }) { PicFind.title = null }
            }
            val cr = crash
            if (cr != null) {
                val fr2 = remember { FocusRequester() }
                LaunchedEffect(Unit) {
                    delay(150)
                    try { fr2.requestFocus() } catch (ex: Exception) { }
                }
                Column(
                    Modifier.align(Alignment.Center).width(760.dp).clip(RoundedCornerShape(12.dp))
                        .background(Th.guideBg).softEdge(RoundedCornerShape(12.dp), Th.selLine).padding(18.dp)
                ) {
                    Text(tr("The app closed unexpectedly last time"), color = Th.err, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(tr("Please take a photo of this and send it to Claude:"), color = MUTED, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
                    Text(cr.take(1400), color = Th.text, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 28, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(10.dp))
                    FocusRow({ crash = null }, Modifier.width(160.dp).focusRequester(fr2), tile = true, tileColor = Th.cell, tileCorner = 9.dp, tileVPad = 3.dp, soft = true) {
                        Text(tr("Close"), color = fcolor(Th.w), fontSize = 16.sp)
                    }
                }
            }
            if (playErr.isNotEmpty() && errShow && screen != "settings") {
                val parts = playErr.split("\n")
                Column(
                    Modifier.align(Alignment.TopEnd).padding(24.dp).width(440.dp)
                        .clip(RoundedCornerShape(12.dp)).background(Th.guideBg).softEdge(RoundedCornerShape(12.dp), Th.selLine).padding(16.dp)
                ) {
                    Text(tr("Stream problem"), color = Th.sel, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text(tr(parts.first()), color = Th.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 2.dp))
                    if (parts.size > 1) {
                        Text(tr(parts.drop(1).joinToString(" ")), color = Th.sub, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            // Enregistrement en cours et autre chose demandé sur la même connexion : la sélection est sur « Keep recording ».
            val la = lineAsk
            if (la != null) {
                val lr = recs.firstOrNull { it.id == la.s.id }
                if (lr == null || lr.state != "recording") LaunchedEffect(la) { delay(300); lineAsk = null }
                else PanelDialog("Recording until " + hm(lr.stop), { lineAsk = null }, side = PSide("Recording") { _ -> RecItemCard(lr) }) {
                    item { PItem("Keep recording", "Stay where you are", { lineAsk = null }, autoFocus = true, leading = { f -> VMenuIcon("rec", f) }) }
                    item {
                        PItem("Stop it and watch", own(la.name), {
                            lineAsk = null
                            switching[0] = true
                            lineScope.launch {
                                Dvr.stop(la.s.id)
                                kotlinx.coroutines.withTimeoutOrNull(6000L) { while (OneLine.live[la.s.key] === la.s) delay(100) }
                                delay(1200)
                                switching[0] = false
                                la.go()
                            }
                        }, leading = { f -> VMenuIcon("stop", f) })
                    }
                    item { PInfo("Your subscription allows one connection at a time. What is already recorded is kept.") }
                }
            }
            // Deux enregistrements en même temps sur une seule connexion : lequel garder. Retour : le premier passe d'abord.
            val cl = OneLine.clash
            if (cl != null) {
                val nw = recs.firstOrNull { it.id == cl.first }
                val od = recs.firstOrNull { it.id == cl.second }
                if (nw == null || od == null) LaunchedEffect(cl) { delay(600); if (OneLine.clash == cl) OneLine.clash = null }
                else {
                    fun line(x: Rec) = niceName(x.chName) + " · " + hm(x.start) + " – " + hm(x.stop)
                    PanelDialog("Two recordings at the same time", { OneLine.clash = null }, side = PSide("Recording") { _ -> RecItemCard(nw) }) {
                        item { PItem("Keep " + own(od.title), line(od), { OneLine.clash = null; Dvr.remove(ctx, nw.id) }, autoFocus = true, leading = { f -> VMenuIcon("rec", f) }) }
                        item {
                            PItem("Record " + own(nw.title) + " instead", line(nw), {
                                OneLine.clash = null
                                Dvr.unrec(ctx, od.id)
                            }, leading = { f -> VMenuIcon("rec", f) })
                        }
                        item { PInfo("Your subscription allows one connection at a time.") }
                    }
                }
            }
            if (SleepTimer.warn > 0) SleepCard(Modifier.align(Alignment.TopEnd).padding(24.dp))
            // Nouvelle version : seulement sur l'accueil, jamais par-dessus une chaîne ou un film.
            LaunchedEffect(Unit) { delay(20000); Updater.daily(ctx) }
            if (Updater.card && screen == "" && !(cur != null && full)) {
                LaunchedEffect(Unit) { delay(12000); Updater.card = false }
                if (recNews.isEmpty() && recWarn == null && reminder == null && SleepTimer.warn <= 0) UpdateCard(Modifier.align(Alignment.TopEnd).padding(24.dp))
            }
            val rn = recNews.firstOrNull()
            if (rn != null && recWarn == null && reminder == null) RecNewsCard(rn, recNews.size - 1, Modifier.align(Alignment.TopEnd).padding(24.dp))
            val rw = recWarn
            if (rw != null) {
                ReminderBox(
                    rw, Modifier.align(Alignment.TopEnd).padding(24.dp), head = "Recording in 1 minute", yes = "Record", no = "Skip",
                    note = "What you are watching will stop",
                    onWatch = { recWarn = null }, onClose = { recWarn = null; Dvr.remove(ctx, rw.id) }
                )
            }
            val rm = reminder
            if (rm != null) {
                // Catégorie verrouillée : ni titre ni chaîne, et le code avant de regarder.
                val shut = Lock.need && all.firstOrNull { it.id == rm.chId }.let { it == null || it.cat in lockSet } && lockSet.isNotEmpty()
                ReminderBox(
                    if (shut) rm.copy(title = tr("Locked channel"), chName = "") else rm, Modifier.align(Alignment.TopEnd).padding(24.dp),
                    onWatch = {
                        val ch = all.firstOrNull { it.id == rm.chId }
                        reminder = null
                        if (ch != null) Lock.gate(shut) {
                            play(ch)
                            full = true; quietStart = false
                            miniStart = false
                            screen = ""
                        }
                    },
                    onClose = { reminder = null }
                )
            }
        }
    }
}

// Ce qui est demandé pendant un enregistrement qui tient la seule connexion.
class LineAsk(val s: RecSess, val name: String, val go: () -> Unit)

class HomeRow(val header: Boolean, val title: String, val chans: List<Channel>)

// Catégorie des chaînes d'événements (nom "Events", majuscules ignorées).
// Le caractère invisible ajouté aux catégories de même nom dans un autre pays (ex. « Events » en France) est ignoré.
fun isEventsCat(cat: String): Boolean {
    val c = cat.replace("\u200B", "")
    return c.trim().equals("events", true) || niceName(c).trim().equals("events", true)
}

// Textes de remplissage connus (espagnol, français, anglais).
private val FILLER_RX = Regex("por determinar|sin emisi[oó]n|fin de emisi[oó]n|pr[oó]ximamente|no event|no hay evento|^\\s*termin[ée]\\b|^\\s*finalizado|^\\s*ended\\b|^\\s*full.?time\\b|le plus grand des spectacles|^\\s*bein sports\\s*$|pas d'?\\s*[ée]v[ée]nement|aucun [ée]v[ée]nement|fin des programmes|vivez en direct les [ée]v[èée]nements|programmes? [àa] venir|[ée]v[èée]nements? [àa] venir|retrouvez (tous )?vos [ée]v[èée]nements", RegexOption.IGNORE_CASE)

// Vrai événement maintenant ? Un titre répété juste avant ou juste après sur la même chaîne = remplissage.
fun isRealEvent(epg: Epg, c: Channel): Boolean {
    val p = epg.now(c.epgId) ?: return false
    val t = p.title.trim()
    if (t.isEmpty() || FILLER_RX.containsMatchIn(t)) return false
    // Un titre répété juste avant/après est du remplissage, même avec "en direct" dedans ("Vivez en direct les évènements de CANAL+").
    val l = epg.progs[c.epgId] ?: return true
    val i = l.indexOfFirst { it.start == p.start && it.title == p.title }
    if (i < 0) return true
    val same = { k: Int -> k in l.indices && l[k].title.trim().equals(t, true) }
    return !(same(i - 1) || same(i + 1))
}

// Une section par source (si plusieurs), puis une rangée par catégorie.
fun buildRows(ch: List<Channel>, sources: List<Source>, merge: Boolean = false): List<HomeRow> {
    val out = ArrayList<HomeRow>()
    if (merge) {
        for ((cat, l) in ch.groupBy { it.cat }) out.add(HomeRow(false, cat, l))
        return out
    }
    val multi = sources.size > 1
    val bySrc = ch.groupBy { it.src }
    val order = sources.map { it.id } + bySrc.keys.filter { k -> sources.none { it.id == k } }
    for (sid in order) {
        val list = bySrc[sid] ?: continue
        for ((cat, l) in list.groupBy { it.cat }) out.add(HomeRow(false, cat, l))
    }
    return out
}

// Onglet de l'en-tête : le carré blanc (sans coins arrondis) grandit quand il est sélectionné.
// Les identifiants de chaînes peuvent être négatifs : "aucune carte" = NONE (et non -1).
object HomeNav { const val NONE = Int.MIN_VALUE; var last = -1; var cardId = NONE; var cardRow = -1; var cardRowTitle = ""; var stamp = 0
    // Dernière carte sélectionnée sur l'accueil (le menu y ramène la sélection).
    var lastReq: FocusRequester? = null
}


// Petits pictogrammes des onglets : 0 accueil, 1 guide, 2 enregistrements, 3 multi-vues.
@Composable
fun TabGlyph(kind: Int, col: Color) {
    androidx.compose.foundation.Canvas(Modifier.size(17.dp)) {
        val w = size.width
        val h = size.height
        val rr = cornerR(w * 0.08f)
        fun box(x0: Float, y0: Float, x1: Float, y1: Float) =
            drawRoundRect(col, androidx.compose.ui.geometry.Offset(x0 * w, y0 * h), androidx.compose.ui.geometry.Size((x1 - x0) * w, (y1 - y0) * h), rr)
        when (kind) {
            0 -> {
                val p = androidx.compose.ui.graphics.Path().apply {
                    moveTo(w * 0.5f, h * 0.06f); lineTo(w * 0.97f, h * 0.5f); lineTo(w * 0.84f, h * 0.5f)
                    lineTo(w * 0.84f, h * 0.92f); lineTo(w * 0.6f, h * 0.92f); lineTo(w * 0.6f, h * 0.62f)
                    lineTo(w * 0.4f, h * 0.62f); lineTo(w * 0.4f, h * 0.92f); lineTo(w * 0.16f, h * 0.92f)
                    lineTo(w * 0.16f, h * 0.5f); lineTo(w * 0.03f, h * 0.5f); close()
                }
                drawPath(p, col)
            }
            1 -> {
                box(0.04f, 0.10f, 0.40f, 0.32f); box(0.47f, 0.10f, 0.96f, 0.32f)
                box(0.04f, 0.40f, 0.62f, 0.62f); box(0.69f, 0.40f, 0.96f, 0.62f)
                box(0.04f, 0.70f, 0.28f, 0.92f); box(0.35f, 0.70f, 0.96f, 0.92f)
            }
            2 -> {
                drawCircle(col, w * 0.44f, center, style = androidx.compose.ui.graphics.drawscope.Stroke(w * 0.11f))
                drawCircle(col, w * 0.21f, center)
            }
            4 -> {
                // Replay : flèche circulaire
                val sw = w * 0.13f
                val r = w / 2f - sw
                drawArc(
                    col, startAngle = 270f, sweepAngle = 290f, useCenter = false,
                    topLeft = androidx.compose.ui.geometry.Offset(center.x - r, center.y - r),
                    size = androidx.compose.ui.geometry.Size(r * 2f, r * 2f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                )
                val top = center.y - r
                drawPath(androidx.compose.ui.graphics.Path().apply {
                    moveTo(center.x - r * 0.55f, top); lineTo(center.x + r * 0.1f, top - r * 0.45f); lineTo(center.x + r * 0.1f, top + r * 0.45f); close()
                }, col)
                // Petit triangle "lecture" au centre
                drawPath(androidx.compose.ui.graphics.Path().apply {
                    moveTo(center.x - r * 0.25f, center.y - r * 0.35f); lineTo(center.x + r * 0.4f, center.y); lineTo(center.x - r * 0.25f, center.y + r * 0.35f); close()
                }, col)
            }
            else -> {
                box(0.05f, 0.05f, 0.46f, 0.46f); box(0.54f, 0.05f, 0.95f, 0.46f)
                box(0.05f, 0.54f, 0.46f, 0.95f); box(0.54f, 0.54f, 0.95f, 0.95f)
            }
        }
    }
}

@Composable
fun TopTab(label: String, selected: Boolean, req: FocusRequester? = null, icon: Int = -1, hPad: androidx.compose.ui.unit.Dp = 12.dp, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (f) 1.12f else 1f, label = "tab")
    Box(
        Modifier.padding(horizontal = 3.dp).zIndex(if (f) 1f else 0f)
            .graphicsLayer { scaleX = sc; scaleY = sc }
            .clip(RoundedCornerShape(9.dp))
            .background(if (f) Th.selTint else Color.Transparent)
            .then(if (f) Modifier.softEdge(RoundedCornerShape(9.dp), Th.sel, 2.dp) else Modifier)
            .then(if (req != null) Modifier.focusRequester(req) else Modifier)
            .onFocusChanged { f = it.isFocused }
            .clickable { onClick() }
            .padding(horizontal = hPad, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        val tc = if (f || selected) Th.sel else Th.sub
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon >= 0) {
                TabGlyph(icon, tc)
                Spacer(Modifier.width(7.dp))
            }
            Text(
                label, color = tc, fontSize = 15.sp,
                fontWeight = if (selected || f) FontWeight.Bold else FontWeight.Normal, maxLines = 1
            )
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun Home(
    ch: List<Channel>, sources: List<Source>, epg: Epg, status: String, hist: List<Int>, cur: Channel?,
    onPlay: (Channel) -> Unit, onSearch: () -> Unit, onSettings: () -> Unit, onSources: () -> Unit,
    onEdit: (Channel) -> Unit, onGuide: () -> Unit, onRecs: () -> Unit, onMulti: () -> Unit, merge: Boolean = false,
    onSwitch: (Channel) -> Unit = {}, countryName: String = "", onCountry: () -> Unit = {},
    onReplay: () -> Unit = {}, onHist: (List<Int>) -> Unit = {}, editing: Boolean = false
) {
    DarkZone()
    // Continuer à regarder : OK maintenu = options de la rangée (retirer, vider) ; les autres rangées gardent la fiche de la chaîne.
    val cp = cur?.let { epg.now(it.epgId) }
    val pvc = rememberCardPreview(ch, cur?.id)
    // « Recent channels » : la même liste que l'historique de zapping (Gauche en plein écran) : les 6 dernières chaînes
    // regardées, sans celle en cours (elle est déjà dans la fenêtre vidéo en haut).
    val recent = remember(hist, ch, cur?.id) { hist.filter { it != cur?.id }.distinct().mapNotNull { id -> ch.firstOrNull { it.id == id } }.take(6) }
    // Appui long sur une carte : le menu rapide de la chaîne (le même partout) ; rangée Recent : ses actions en plus.
    fun cardMenu(cm: Channel, inRecent: Boolean) {
        if (inRecent) {
            ChQuick.remove = {
                // La sélection va sur la chaîne voisine (ou sur la rangée suivante si celle-ci se vide).
                val i = recent.indexOfFirst { it.id == cm.id }
                val nh = hist.filter { it != cm.id }
                val nb = recent.filter { it.id != cm.id }.getOrNull(i.coerceAtMost(recent.size - 2).coerceAtLeast(0))
                if (nb != null) { HomeNav.cardRowTitle = "#recent"; HomeNav.cardId = nb.id }
                onHist(nh)
            }
            ChQuick.clear = { onHist(emptyList()) }
        } else { ChQuick.remove = null; ChQuick.clear = null }
        ChQuick.home = true
        onEdit(cm)
    }
    val baseRows = remember(ch, sources, merge) { buildRows(ch, sources, merge) }
    // Catégorie "Events" : sur l'accueil, seulement les chaînes qui passent un vrai événement (pas le programme de remplissage).
    val evIds = remember(baseRows, epg) {
        val l = HashSet<Int>()
        for (r in baseRows) if (!r.header && isEventsCat(r.title)) for (c in r.chans) if (isRealEvent(epg, c)) l.add(c.id)
        l
    }
    // « ★ Favorites » : première rangée (après « Continue watching »), dans l'ordre choisi.
    val favIds = Favs.ids
    val rows = remember(baseRows, evIds, favIds, ch) {
        val fav = Favs.list(ch)
        (if (fav.isNotEmpty()) listOf(HomeRow(false, Favs.CAT, fav)) else emptyList()) +
        baseRows.mapNotNull { r ->
            if (r.header || !isEventsCat(r.title)) r
            else r.chans.filter { it.id in evIds }.let { if (it.isEmpty()) null else HomeRow(false, r.title, it) }
        }
    }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = run {
            // Rangée retrouvée par son nom (et non par sa position, qui peut changer quand "Continue watching" se met à jour).
            val t = if (HomeNav.cardId != HomeNav.NONE) HomeNav.cardRowTitle else ""
            val hr = recent.isNotEmpty()
            val base = (if (status.isNotBlank()) 1 else 0) + (if (hr) 1 else 0)
            var idx = 0
            if (t == "#recent" && hr) idx = base - 1
            else if (t.isNotEmpty()) {
                val i = rows.indexOfFirst { !it.header && it.title == t }
                if (i >= 0) idx = base + i
            }
            // Retour d'un autre écran (Recherche, Réglages, Guide…) : la page reprend son défilement.
            if (t.isEmpty()) HomeRowMem.listIdx else maxOf(idx, 0)
        },
        initialFirstVisibleItemScrollOffset = if (HomeNav.cardId != HomeNav.NONE) 0 else HomeRowMem.listOff
    )
    DisposableEffect(Unit) {
        onDispose {
            HomeRowMem.listIdx = listState.firstVisibleItemIndex; HomeRowMem.listOff = listState.firstVisibleItemScrollOffset
            // La carte de cet accueil n'existe plus : au retour, on passe par la rangée gardée (HomeRowMem.lastRow).
            HomeNav.lastReq = null
        }
    }
    val homeScope = rememberCoroutineScope()
    // Au retour d'un écran ouvert depuis l'en-tête (recherche, réglages, guide...), la sélection revient sur cet élément.
    val hdr = remember { List(7) { FocusRequester() } }
    val hasReplay = remember(ch) { ch.any { Catchup.liveOk(it) } }
    LaunchedEffect(Unit) {
        val k = HomeNav.last
        if (k in 0..6) {
            HomeNav.last = -1
            delay(350)
            try { hdr[k].requestFocus() } catch (e: Exception) { }
        }
    }
    val baseIdx = (if (status.isNotBlank()) 1 else 0) + (if (recent.isNotEmpty()) 1 else 0)
    // Retour du lecteur : on remet la sélection sur la carte lancée (même rangée).
    val restoreTitle = remember { if (HomeNav.cardId != HomeNav.NONE) HomeNav.cardRowTitle else "" }
    // Une demande de focus par rangée : "Bas" va toujours à la première carte de la rangée suivante.
    val hasRecent = recent.isNotEmpty()
    val rowNums = remember(rows, hasRecent) { var k = if (hasRecent) 1 else 0; rows.map { if (it.header) -1 else k++ } }
    val nRows = (if (hasRecent) 1 else 0) + rows.count { !it.header }
    val rowReqs = remember(nRows) { List(nRows) { FocusRequester() } }
    val rowNumsNow = rememberUpdatedState(rowNums)
    val rowsNow = rememberUpdatedState(rows)
    val rowReqsNow = rememberUpdatedState(rowReqs)
    // Carte gardée (dernière rangée choisie, sa carte) : au retour du plein écran ou d'un autre écran, la sélection y revient.
    fun keptReq(): FocusRequester? {
        val t = HomeRowMem.lastRow
        if (t.isEmpty()) return null
        val rn = if (t == "#recent") 0 else rowNumsNow.value.getOrElse(rowsNow.value.indexOfFirst { !it.header && it.title == t }) { -1 }
        return if (rn >= 0) (HomeRowMem.enter[rn]?.invoke() ?: rowReqsNow.value.getOrNull(rn)) else null
    }
    // Chaîne déplacée (ou masquée) depuis sa carte : au retour, la sélection va sur la carte voisine de la même rangée
    // (suivante, sinon précédente) ; rangée vidée : la rangée suivante, sinon la précédente.
    val recentNow = rememberUpdatedState(recent)
    fun rowIds(): List<Pair<String, List<Int>>> = listOf("#recent" to recentNow.value.map { it.id }) + rowsNow.value.filter { !it.header }.map { r -> r.title to r.chans.map { it.id } }
    val edWas = remember { arrayOfNulls<Any>(3) }      // rangée, chaîne, rangées d'avant
    LaunchedEffect(editing) {
        if (editing) {
            val t = HomeRowMem.lastRow
            edWas[0] = t; edWas[1] = HomeRowMem.ch[t]; edWas[2] = rowIds()
            return@LaunchedEffect
        }
        val t = edWas[0] as? String ?: return@LaunchedEffect
        val id = edWas[1] as? Int
        @Suppress("UNCHECKED_CAST") val was = edWas[2] as? List<Pair<String, List<Int>>>
        edWas.fill(null)
        if (id == null || was == null) return@LaunchedEffect
        val now = rowIds().filter { it.second.isNotEmpty() }
        val row = now.firstOrNull { it.first == t }?.second
        if (row != null && id in row) return@LaunchedEffect
        val old = was.firstOrNull { it.first == t }?.second.orEmpty()
        val i = old.indexOf(id)
        if (i < 0) return@LaunchedEffect
        val nb = if (row == null) null else old.drop(i + 1).firstOrNull { it in row } ?: old.take(i).lastOrNull { it in row } ?: row.first()
        val titles = now.map { it.first }
        val ti = was.indexOfFirst { it.first == t }
        val goTo = if (row != null) t else was.drop(ti + 1).firstOrNull { it.first in titles }?.first ?: was.take(ti).lastOrNull { it.first in titles }?.first ?: return@LaunchedEffect
        for (w in longArrayOf(120L, 250L)) {
            delay(w)
            HomeRowMem.lastRow = goTo
            if (nb != null) HomeRowMem.ch[goTo] = nb
            try { keptReq()?.requestFocus() } catch (e: Exception) { }
        }
    }
    DisposableEffect(Unit) {
        // Sortie du menu : la carte quittée ; si l'accueil a été refait entre-temps (retour de Réglages…), la carte gardée
        // par sa rangée (même rangée, même chaîne) au lieu de la plus proche.
        val f = {
            val r = HomeNav.lastReq
            val ok = r != null && try { r.requestFocus(); true } catch (e: Exception) { false }
            ok || run {
                val q = keptReq()
                q != null && try { q.requestFocus(); true } catch (e: Exception) { false }
            }
        }
        RailNav.returnFocus = f
        onDispose { if (RailNav.returnFocus === f) RailNav.returnFocus = null }
    }
    val rowReady = remember(nRows) { BooleanArray(nRows) }
    var homeFocus by remember { mutableStateOf(false) }
    var homeAny by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (restoreTitle.isNotEmpty()) {
            val ri = rows.indexOfFirst { !it.header && it.title == restoreTitle }
            val li = if (restoreTitle == "#recent" && hasRecent) baseIdx - 1 else if (ri >= 0) baseIdx + ri else -1
            if (li >= 0) { try { listState.scrollToItem(li) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } }
            // Filet de sécurité : si plus rien sur l'accueil n'a la sélection (ni carte ni onglet),
            // on la remet sur la rangée de la carte lancée (sinon la première). Vérifié plusieurs fois.
            val rn = if (restoreTitle == "#recent") 0 else rowNums.getOrElse(ri) { -1 }
            val startId = HomeNav.cardId
            val startStamp = HomeNav.stamp
            for (wait in listOf(1200L, 1300L, 1500L, 2000L)) {
                delay(wait)
                if (HomeNav.stamp != startStamp) break
                // Pas si le menu de gauche a la sélection (Gauche vient de l'ouvrir).
                if (!homeAny && !RailNav.hasFocus && HomeNav.cardId == startId) {
                    HomeNav.cardId = HomeNav.NONE
                    try { (rowReqs.getOrNull(rn) ?: rowReqs.firstOrNull())?.requestFocus() } catch (e: Exception) { }
                }
            }
        }
    }
    // Retour sur l'accueil sans carte à restaurer (ex. lecteur lancé depuis la liste des chaînes) :
    // si rien n'a la sélection, on la met sur la première carte. Sinon le premier appui (Gauche)
    // servait seulement à "trouver" une sélection et descendait sur la première rangée au lieu d'ouvrir le menu.
    // (Après le retour sur un élément du menu, à 350 ms : s'il a pris la sélection, on ne touche à rien.)
    LaunchedEffect(Unit) {
        if (restoreTitle.isEmpty()) {
            // Retour du plein écran (ou d'un autre écran) : la carte gardée est sélectionnée tout de suite
            // (avant, rien n'était sélectionné : le 1er appui servait à « trouver » une sélection, une rangée plus bas).
            for (wait in listOf(150L, 250L, 400L, 600L, 800L, 1200L)) {
                delay(wait)
                // Retour d'un écran ouvert depuis le menu : la sélection va sur le menu, pas sur une carte.
                if (homeAny || RailNav.hasFocus || RailNav.back.isNotEmpty()) break
                try { (keptReq() ?: rowReqs.firstOrNull())?.requestFocus() } catch (e: Exception) { }
            }
        }
    }
    // Premier lancement : les chaînes arrivent après l'accueil ; dès que les rangées existent,
    // la sélection est posée sur la 1re carte de « Continue watching » (la chaîne en cours).
    // Sans cela rien n'était sélectionné, et le premier Gauche descendait d'une rangée au lieu d'ouvrir le menu.
    LaunchedEffect(nRows > 0) {
        if (nRows == 0 || restoreTitle.isNotEmpty()) return@LaunchedEffect
        repeat(25) {
            delay(200)
            if (homeAny || RailNav.hasFocus || RailNav.back.isNotEmpty()) return@LaunchedEffect
            try { (keptReq() ?: rowReqs.firstOrNull())?.requestFocus() } catch (e: Exception) { }
        }
    }
    var heroSel by remember { mutableStateOf<Channel?>(null) }
    val heroJob = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    fun heroFocus(c: Channel) {
        heroJob[0]?.cancel()
        heroJob[0] = homeScope.launch { delay(300); heroSel = c }
    }
    var lastRow by remember { mutableStateOf(-1) }
    val colBar = remember { BarGlide() }
    val colJob = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    val rowDown = remember { BooleanArray(1) }   // sens du dernier déplacement entre rangées
    // Comme le football : la rangée quittée vers le bas disparaît dès qu'elle bouge (on ne voit plus passer le bas de ses cartes
    // sous les infos), et la rangée qui arrive par le haut apparaît en fondu. La rangée choisie n'est jamais effacée en descendant.
    // hdr : la rangée a un grand titre au-dessus d'elle (sa place au repos est donc plus bas).
    fun Modifier.homeFade(ix: Int, hdr: Boolean = false): Modifier = this.graphicsLayer {
        val vis = listState.layoutInfo.visibleItemsInfo
        val v = vis.firstOrNull { it.index == ix }
        alpha = if (v == null || v.size == 0) 1f
            else if (rowDown[0]) {
                val rest = if (hdr) vis.firstOrNull { it.index == ix - 1 }?.size ?: 0 else 0
                // Appui simple : la rangée quittée disparaît d'un coup dès la 1re image (son fondu en 2 ou 3 images, en bougeant, se voyait
                // comme un éclair). Touche maintenue : fondu, les rangées passent en continu.
                if (ix >= lastRow || v.offset >= rest) 1f else if (!colBar.holding) 0f else (1f - (rest - v.offset) / (v.size * 0.22f)).coerceIn(0f, 1f)
            }
            else if (v.offset >= 0) 1f
            else (1f + v.offset / (v.size * (if (colBar.holding) 0.9f else 0.35f))).coerceIn(0f, 1f)   // en montant : invisible tant que seul le bas de ses cartes dépasse
    }
    fun rowFocus(idx: Int) {
        val aligned = listState.firstVisibleItemIndex == idx && listState.firstVisibleItemScrollOffset == 0
        if (idx != lastRow || !aligned) {
            if (idx != lastRow) rowDown[0] = idx > lastRow
            // Une autre carte de la même rangée pendant le glissement : on le laisse finir.
            if (idx == lastRow && (colJob[0]?.isActive == true || colBar.chasing)) return
            lastRow = idx
            if (colBar.follow(homeScope, listState, idx.coerceAtLeast(0))) { colJob[0]?.cancel(); return }
            // Un seul glissement, comme le football (avant : le système déplaçait la liste un peu, petite pause, puis l'app finissait).
            colJob[0]?.cancel()
            colJob[0] = homeScope.launch {
                val t = idx.coerceAtLeast(0)
                colBar.run(this, listState, t)
                if (listState.firstVisibleItemIndex != t || listState.firstVisibleItemScrollOffset != 0) listState.scrollToItem(t)
            }
        }
    }
    Box(Modifier.fillMaxSize().onFocusChanged { homeAny = it.hasFocus }) {
        // Fond plein partout, sauf la fenêtre vidéo en haut à droite (style Netflix) : ses bords gauche et bas
        // se fondent dans le fond, sans cadre. Le texte et les cartes ne sont plus posés sur la vidéo.
        val hb = Th.bgBottom
        Box(Modifier.fillMaxSize().drawBehind {
            // Fenêtre vidéo en haut à droite (le passage se fait sous le voile noir).
            val f = if (HeroAnim.shown) 1f else 0f
            val x0 = size.width * (1f - HERO_W) * f
            val vh = size.height + (size.width * HERO_W * (9f / 16f) - size.height) * f
            val deep = Th.deep
            val fx = size.width * (if (deep) 0.18f else 0.20f) * f
            // Bas : plein sous la vidéo
            if (vh < size.height) drawRect(hb, androidx.compose.ui.geometry.Offset(0f, vh - 1f), androidx.compose.ui.geometry.Size(size.width, size.height - vh + 1f))
            // Neon et Caravage : l'image sort de l'ombre sans bord visible, à gauche comme en bas (Pills.kt, softStops).
            // À gauche, la montée est un peu plus rapide : le score affiché par la chaîne dans le coin reste lisible.
            if (deep) {
                if (x0 + fx > 1f) {
                    if (x0 > 0.5f) drawRect(hb, size = androidx.compose.ui.geometry.Size(x0 + 0.5f, vh))
                    if (fx > 1f) drawRect(
                        Brush.horizontalGradient(*softStops(hb, 0f, 1f, 0.55f), startX = x0, endX = x0 + fx),
                        topLeft = androidx.compose.ui.geometry.Offset(x0, 0f), size = androidx.compose.ui.geometry.Size(fx, vh)
                    )
                }
                if (f > 0f) drawRect(
                    Brush.verticalGradient(*softStops(hb, 0.96f, 0.48f, 1f, f), startY = 0f, endY = vh),
                    topLeft = androidx.compose.ui.geometry.Offset(x0, 0f), size = androidx.compose.ui.geometry.Size(size.width - x0, vh)
                )
            } else {
            // Gauche : plein, puis fondu vers la vidéo
            if (x0 + fx > 1f) drawRect(
                Brush.horizontalGradient(0f to hb, x0 / size.width to hb, (x0 + fx * 0.45f) / size.width to hb.copy(alpha = 0.6f), (x0 + fx) / size.width to Color.Transparent),
                size = androidx.compose.ui.geometry.Size(size.width, vh)
            )
            // Bas de la vidéo : fondu vers le fond (s'installe en même temps que la réduction)
            drawRect(
                Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Transparent, 0.7f to hb.copy(alpha = 0.6f * f), 0.85f to hb.copy(alpha = f), 1f to hb.copy(alpha = f), endY = vh),
                topLeft = androidx.compose.ui.geometry.Offset(x0, 0f), size = androidx.compose.ui.geometry.Size(size.width - x0, vh)
            )
            }
        })
        // Menu vertical à gauche : le contenu commence après lui.
        // Haut de l'accueil : les infos de la carte choisie (comme Netflix / Google TV), après un court arrêt ;
        // à l'ouverture, la chaîne en cours. La chaîne en lecture reste rappelée par une ligne grise au-dessus des rangées.
        HomeNow.id = cur?.id ?: Int.MIN_VALUE
        Column(Modifier.fillMaxSize().padding(start = RAIL_W)) {
            Box(Modifier.weight(0.42f).fillMaxWidth()) {
                val heroCh = heroSel ?: cur
                val playing = cur
                val cur = heroCh
                val cp = cur?.let { epg.now(it.epgId) }
                // « Playing » : en bas à droite du haut de l'accueil, juste au-dessus de la 1re rangée (pas sur l'image),
                // seulement quand une autre carte que la chaîne en lecture est choisie.
                if (playing != null && cur != null && playing.id != cur.id) {
                    val pp = epg.now(playing.epgId)
                    // Posé au bord de la zone noire, sous l'image (un peu plus bas que le bas du haut de l'accueil).
                    Row(Modifier.align(Alignment.BottomEnd).zIndex(1f).offset(y = 14.dp).padding(end = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(6.dp).clip(Round).background(Color(0xFFE5484D)))
                        Text(
                            "  " + tr("Playing") + " · ${niceName(playing.name)}" + (if (pp != null) " — ${pp.title}" else ""),
                            color = Th.sub.copy(alpha = 0.85f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 360.dp)
                        )
                    }
                }
                Column(Modifier.align(Alignment.BottomStart).padding(start = 32.dp, bottom = 18.dp)) {
                    if (cur != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (cur.icon.isNotBlank()) {
                                SnugLogo(cur.icon, cur.invert, 56.dp, 30.dp, 10.dp)
                            }
                            Text(niceName(cur.name), color = Th.sub, fontSize = 16.sp)
                        }
                        // Titre limité à la largeur du bloc de texte : il ne déborde plus sur la vidéo.
                        Text(
                            cp?.title ?: "", color = Th.text, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(380.dp)
                        )
                        if (cp != null) {
                            Row(Modifier.widthIn(max = 380.dp).padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                // Créneau complet et temps restant écrit en clair (« +1 min » se lisait comme un retard).
                                Text(hm(cp.start) + " – " + hm(cp.stop), color = Th.sub, fontSize = 14.sp, maxLines = 1, softWrap = false)
                                // Barre plus courte (largeur fixe) : le temps restant ne déborde plus sur la vidéo.
                                Bar(fracOf(cp, System.currentTimeMillis()), Modifier.padding(horizontal = 10.dp).width(150.dp), 5.dp)
                                Text(leftTxt(cp.stop), color = Th.sub, fontSize = 14.sp, maxLines = 1, softWrap = false)
                            }
                            val dsc = cp.desc.ifBlank { cp.sub }
                            // Toujours 2 lignes de haut : toutes les cartes gardent la même mise en page.
                            Text(
                                dsc, color = Th.desc, fontSize = 14.sp, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.width(380.dp).padding(top = 4.dp)
                            )
                            // 3e ligne : le programme suivant, en gris discret (toujours la même place).
                            val nx = epg.upcoming(cur.epgId, 1).firstOrNull()
                            Text(
                                if (nx != null) nextWord() + " ${hm(nx.start)} · ${nx.title}" else "", color = Th.dark(Color(0xFFB4B4B4)).copy(alpha = 0.75f), fontSize = 12.sp,
                                maxLines = 1, minLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(380.dp).padding(top = 10.dp)
                            )
                        }
                    } else {
                    }
                }
            }
            BoxWithConstraints(Modifier.weight(0.58f).fillMaxWidth()) {
            val rowH = maxHeight / 2.3f
            LazyColumn(
                Modifier.fillMaxSize()
                    .onPlaced { colBar.co[0] = it }
                    .onFocusChanged { homeFocus = it.hasFocus }
                    // Haut sur la première rangée : ne fait rien (n'ouvre plus le menu de gauche).
                    .focusProperties { exit = { if (it == androidx.compose.ui.focus.FocusDirection.Up) FocusRequester.Cancel else FocusRequester.Default } }
                    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        // Aperçu de la rangée suivante, avec un fondu tant qu'il reste des rangées en dessous
                        if (listState.canScrollForward) drawRect(
                            androidx.compose.ui.graphics.Brush.verticalGradient((if (Th.deep) 0.9f else 0.78f) to Color.Black, 1f to Color.Transparent),
                            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn
                        )
                        // En haut : la rangée qui part s'efface doucement sous les infos (plus de bord net).
                        if (listState.canScrollBackward) drawRect(
                            androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color.Transparent, 18.dp.toPx() / size.height to Color.Black),
                            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn
                        )
                    },
                state = listState,
                // Pas de marge à droite : les rangées vont jusqu'au bord de l'écran (la dernière carte s'y efface).
                contentPadding = PaddingValues(start = 32.dp, end = 0.dp, top = 4.dp, bottom = maxHeight)
            ) {
                if (status.isNotBlank()) {
                    item { Text(tr(status), color = Th.err, fontSize = 13.sp) }
                }
                if (recent.isNotEmpty()) {
                    item {
                        Column(Modifier.homeFade(baseIdx - 1).then(ownBarScroll(colBar)).heightIn(min = rowH)) {
                            Text(
                                tr("RECENT CHANNELS"), color = Th.w, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(start = 14.dp, top = 4.dp, bottom = 2.dp)
                            )
                            key(recent.map { it.id }) {
                                CardRow(recent, epg, onPlay, { cardMenu(it, true) }, { rowFocus(baseIdx - 1) }, pvc.player, pvc.pvId, pvc.ready, rowIdx = 0, reqs = rowReqs, ready = rowReady, rowTitle = "#recent", colBar = colBar) { c, fo -> pvc.focus(c.id, fo); if (fo) heroFocus(c) }
                            }
                        }
                    }
                }
                itemsIndexed(rows) { ri, r ->
                    if (r.header) {
                        Text(
                            catName(r.title).uppercase(), color = Th.sel, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 12.dp, bottom = 2.dp)
                        )
                        Box(Modifier.fillMaxWidth().height(2.dp).background(Th.sel))
                    } else {
                        Column(Modifier.homeFade(baseIdx + ri, ri > 0 && rows[ri - 1].header).then(ownBarScroll(colBar)).heightIn(min = rowH)) {
                            Text(
                                catName(r.title).uppercase(), color = Th.text, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(start = 14.dp, top = 6.dp, bottom = 2.dp)
                            )
                            CardRow(r.chans, epg, onPlay, { cardMenu(it, false) }, { rowFocus(baseIdx + ri - (if (ri > 0 && rows[ri - 1].header) 1 else 0)) }, pvc.player, pvc.pvId, pvc.ready, rowIdx = rowNums.getOrElse(ri) { -1 }, reqs = rowReqs, ready = rowReady, rowTitle = r.title, colBar = colBar) { c, fo -> pvc.focus(c.id, fo); if (fo) heroFocus(c) }
                        }
                    }
                }
            }
            }
        }
        SideRail("home")
    }
}

// Carte de chaîne : image du programme, logo en bas à gauche, barre de progression, titre et suite.
// Le cadre de sélection est dessiné autour de l'image (il ne cache pas la barre de progression).
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun CardRow(
    list: List<Channel>, epg: Epg, onPlay: (Channel) -> Unit, onEdit: (Channel) -> Unit, onRowFocus: () -> Unit,
    pv: ExoPlayer? = null, pvId: Int? = null, pvReady: Boolean = false,
    rowIdx: Int = -1, reqs: List<FocusRequester>? = null, ready: BooleanArray? = null, rowTitle: String = "", colBar: BarGlide? = null,
    onCardFocus: (Channel, Boolean) -> Unit = { _, _ -> }
) {
    val restoreId = remember { if (rowTitle.isNotEmpty() && rowTitle == HomeNav.cardRowTitle) HomeNav.cardId else HomeNav.NONE }
    var restoreDone by remember { mutableStateOf(false) }
    // Recalculé si la liste de la rangée change (ex. "Continue watching" mis à jour au retour).
    val restoreK = if (restoreId != HomeNav.NONE && !restoreDone) list.indexOfFirst { it.id == restoreId } else -1
    // Carte gardée par la rangée (comme Netflix / Google TV : en revenant dans une rangée, on retrouve la carte quittée).
    val memId = if (rowTitle.isNotEmpty()) HomeRowMem.ch[rowTitle] else null
    val memK = if (memId != null) list.indexOfFirst { it.id == memId } else -1
    val st = rememberLazyListState(initialFirstVisibleItemIndex = (if (restoreK >= 0) restoreK else memK).coerceAtLeast(0))
    val peekPx = with(androidx.compose.ui.platform.LocalDensity.current) { 56.dp.toPx() }
    val sc = rememberCoroutineScope()
    val ownReq = remember { FocusRequester() }
    val firstReq = reqs?.getOrNull(rowIdx) ?: ownReq
    var firstReady by remember { mutableStateOf(false) }
    val restoreReq = remember { FocusRequester() }
    val cardReqs = remember { HashMap<Int, FocusRequester>() }
    var kFocused by remember { mutableStateOf(false) }
    var userMoved by remember { mutableStateOf(false) }
    val myStamp = remember { HomeNav.stamp }
    LaunchedEffect(restoreK) {
        if (restoreK >= 0) {
            try {
                delay(40)
                // Plusieurs essais, et surveillance : si quelque chose reprend le focus juste après, on le remet.
                var t = 0
                var okAt = -1
                while (t < 45 && !userMoved && !RailNav.hasFocus) {
                    if (!kFocused) {
                        okAt = -1
                        try {
                            st.scrollToItem(restoreK.coerceAtLeast(0))
                            delay(80)
                            (if (restoreK == 0) firstReq else restoreReq).requestFocus()
                        } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                    } else {
                        if (okAt < 0) okAt = t
                        if (t - okAt >= 12) break
                    }
                    delay(120)
                    t++
                }
                // N'efface que la carte qu'on restaurait : si une autre carte vient d'être lancée, on n'y touche pas.
                if (kFocused || userMoved) { if (HomeNav.stamp == myStamp && HomeNav.cardId == restoreId) HomeNav.cardId = HomeNav.NONE; restoreDone = true }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        }
    }
    var hadFocus by remember { mutableStateOf(false) }
    // Dernière carte + Droite : petit rebond (la sélection ne bouge pas).
    val bmp = remember { EdgeBump() }
    val bumpPx = with(androidx.compose.ui.platform.LocalDensity.current) { 14.dp.toPx() }
    val curIdx = remember { intArrayOf(-1) }
    val rowBar = remember { BarGlide(150f) }   // glissement gauche / droite (le même que le football)
    fun reqAt(i: Int): FocusRequester = if (i == 0) firstReq else if (i == restoreK) restoreReq else cardReqs.getOrPut(i) { FocusRequester() }
    // Carte d'entrée : celle à restaurer (retour du lecteur), sinon celle gardée si elle est à l'écran, sinon la première.
    fun kept(): Int = HomeRowMem.ch[rowTitle]?.let { id -> list.indexOfFirst { it.id == id } } ?: -1     // lue au moment d'entrer
    fun enterReq(): FocusRequester? = when {
        restoreK > 0 && !kFocused -> restoreReq
        kept() > 0 && st.layoutInfo.visibleItemsInfo.any { it.index == kept() } -> reqAt(kept())
        firstReady -> firstReq
        else -> null
    }
    val enterFn = rememberUpdatedState({ enterReq() })
    DisposableEffect(rowIdx) {
        val f = { enterFn.value() }
        if (rowIdx >= 0) HomeRowMem.enter[rowIdx] = f
        onDispose { if (HomeRowMem.enter[rowIdx] === f) HomeRowMem.enter.remove(rowIdx) }
    }
    LazyRow(
        state = st,
        modifier = Modifier
            .bump(bmp)
            .onPlaced { rowBar.co[0] = it }
            .fadeEnd(st)
            .focusProperties { enter = { enterReq() ?: FocusRequester.Default } }
            .focusGroup()
            .onPreviewKeyEvent { ev ->
                // Bas : la carte gardée par la rangée suivante (sa première la 1re fois), jamais un saut vers la droite.
                val nxt = rowIdx + 1
                if (ev.type == KeyEventType.KeyDown) userMoved = true
                if (colBar?.keyV(ev) == true) return@onPreviewKeyEvent true
                if (list.isNotEmpty() && rowBar.key(ev, curIdx[0], list.lastIndex) { bmp.hit(sc, bumpPx) }) return@onPreviewKeyEvent true
                if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown && reqs != null && rowIdx >= 0 &&
                    nxt < reqs.size && ready != null && ready.getOrElse(nxt) { false }
                ) {
                    try { (HomeRowMem.enter[nxt]?.invoke() ?: reqs[nxt]).requestFocus(); true } catch (e: Exception) { try { reqs[nxt].requestFocus(); true } catch (e2: Exception) { false } }
                } else false
            }
            .onFocusChanged {
                // En quittant la rangée, elle garde sa position : on y revient sur la même carte.
                hadFocus = it.hasFocus
            },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(start = 8.dp, end = 70.dp, top = 8.dp, bottom = 10.dp)
    ) {
        itemsIndexed(list, key = { i, c -> "${c.id}_$i" }) { i, c ->
            if (i == 0) {
                DisposableEffect(Unit) {
                    firstReady = true
                    if (ready != null && rowIdx in ready.indices) ready[rowIdx] = true
                    onDispose {
                        firstReady = false
                        if (ready != null && rowIdx in ready.indices) ready[rowIdx] = false
                    }
                }
            }
            val myReq = reqAt(i)
            ChannelCard(c, epg, { HomeNav.cardId = c.id; HomeNav.cardRow = rowIdx; HomeNav.cardRowTitle = rowTitle; HomeNav.stamp++; FavZap.on = rowTitle == Favs.CAT; onPlay(c) }, { onEdit(c) }, myReq, pv = if (pvId == c.id) pv else null, pvReady = pvReady, own = ownBarScroll(rowBar), onFocusState = { onCardFocus(c, it); if (it) { HomeNav.lastReq = myReq; curIdx[0] = i; if (rowTitle.isNotEmpty()) { HomeRowMem.ch[rowTitle] = c.id; HomeRowMem.lastRow = rowTitle } }; if (i == restoreK && restoreK >= 0) kFocused = it }) {
                onRowFocus()
                // Défilement doux et régulier : la carte choisie se place toujours au même endroit,
                // avec un bout de la carte précédente visible à gauche (sauf la première carte).
                // Comme YouTube : elle se cale à gauche, l'aperçu des suivantes reste à droite. Même glissement que le football.
                rowBar.go(sc, st, i, cards = true)
            }
        }
    }
}

// Carte gardée par chaque rangée de l'accueil (titre de la rangée → chaîne), et la carte d'entrée de chaque rangée à l'écran.
object HomeRowMem {
    val ch = HashMap<String, Int>()
    val enter = HashMap<Int, () -> FocusRequester?>()
    // Accueil quitté pour un autre écran : défilement de la page et dernière rangée choisie (on y revient tel quel).
    var listIdx = 0; var listOff = 0; var lastRow = ""
}

// Vrai direct d'après le guide (titre ou 1re ligne du sous-titre) : Live, En direct, Directo…
private val LIVE_RX = Regex("(?i)(^|[\\s(\\[·|:,-])(live|en direct|directo|en vivo|ao vivo|in diretta)([\\s)\\]·|:,!.-]|$)")
fun progIsLive(p: Prog?): Boolean = p != null && (LIVE_RX.containsMatchIn(p.title) || LIVE_RX.containsMatchIn(p.sub.substringBefore('\n').take(120)))

// Temps restant écrit en clair : « 2 min left », « 1 h 05 left ».
fun leftTxt(stop: Long): String {
    val left = ((stop - System.currentTimeMillis()) / 60000L).coerceAtLeast(0)
    return tr((if (left >= 60) "${left / 60} h ${"%02d".format(left % 60)}" else "$left min") + " left")
}

// Accueil : largeur de la fenêtre vidéo (part de l'écran, en haut à droite).
const val HERO_W = 0.55f
// Horloge partagée vidéo ↔ fond de l'accueil (0 = plein écran, 1 = fenêtre en haut à droite).
object HeroAnim { var shown by mutableStateOf(false) }

// Chaîne en cours de lecture (accueil) : marquée sur sa carte.
object HomeNow { var id by mutableStateOf(Int.MIN_VALUE) }

@Composable
fun OnTag(modifier: Modifier = Modifier) {
    val tr = androidx.compose.animation.core.rememberInfiniteTransition(label = "onbars")
    val a by tr.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900), androidx.compose.animation.core.RepeatMode.Reverse), label = "onA")
    Row(
        modifier.clip(RoundedCornerShape(50)).background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(Modifier.height(9.dp), verticalAlignment = Alignment.Bottom) {
            for (k in 0..2) {
                val ph = (a + k * 0.33f) % 1f
                val tri = if (ph > 0.5f) 1f - ph else ph
                val h = 0.35f + 0.65f * (tri * 2f)
                Box(Modifier.padding(end = 1.5.dp).width(2.dp).fillMaxHeight(h).background(Color(0xFFE5484D)))
            }
        }
        Text("ON", color = Color.White, fontSize = 9.sp, lineHeight = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 3.dp))
    }
}

// Logos de chaînes tous de la même taille à l'œil, quelle que soit leur source : le bord transparent du fichier est retiré,
// puis chaque logo occupe à peu près la même surface (un logo carré est donc moins large, un logo long moins haut).
// Il ne dépasse jamais la place prévue (bw x bh, en pixels). ax, ay : 0 = calé à gauche / en haut, 1 = à droite / en bas.
// snug : image juste aussi large que le logo (pas d'espace vide à sa droite).
class EvenLogoFit(private val bw: Int, private val bh: Int, private val ax: Float, private val ay: Float, private val snug: Boolean = false) : coil.transform.Transformation {
    override val cacheKey = "evenLogo1_${bw}x${bh}_${ax}_$ay" + (if (snug) "_snug" else "")
    override suspend fun transform(input: android.graphics.Bitmap, size: coil.size.Size): android.graphics.Bitmap = try {
        val w = input.width; val h = input.height
        val src = if (input.config == android.graphics.Bitmap.Config.ARGB_8888) input else input.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        var l = w; var t = h; var r = -1; var b = -1
        for (y in 0 until h) { val o = y * w; for (x in 0 until w) if ((px[o + x] ushr 24) > 24) { if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > b) b = y } }
        if (r < 0) input      // image vide
        else {
            val cw = r - l + 1; val ch = b - t + 1
            val area = bw.toFloat() * bh * 0.62f
            val k = minOf(kotlin.math.sqrt(area / (cw.toFloat() * ch)), bw.toFloat() / cw, bh * 0.88f / ch)
            val dw = (cw * k).coerceAtLeast(1f); val dh = (ch * k).coerceAtLeast(1f)
            // Réduction par moitiés : un grand logo reste net et lisse une fois petit.
            var cut = android.graphics.Bitmap.createBitmap(src, l, t, cw, ch)
            while (cut.width > dw * 2f && cut.height > dh * 2f && cut.width > 3 && cut.height > 3)
                cut = android.graphics.Bitmap.createScaledBitmap(cut, cut.width / 2, cut.height / 2, true)
            val ow = if (snug) kotlin.math.ceil(dw).toInt().coerceIn(1, bw) else bw
            val out = android.graphics.Bitmap.createBitmap(ow, bh, android.graphics.Bitmap.Config.ARGB_8888)
            val x0 = (ow - dw) * ax; val y0 = (bh - dh) * ay
            android.graphics.Canvas(out).drawBitmap(
                cut, null, android.graphics.RectF(x0, y0, x0 + dw, y0 + dh),
                android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG)
            )
            out
        }
    } catch (e: Throwable) { input }
}

// Le logo préparé pour une place de w x h (une seule fois, puis gardé en mémoire).
@Composable
fun evenLogoReq(url: String, w: androidx.compose.ui.unit.Dp, h: androidx.compose.ui.unit.Dp, ax: Float = 0.5f, ay: Float = 0.5f, snug: Boolean = false): coil.request.ImageRequest {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val d = androidx.compose.ui.platform.LocalDensity.current
    return remember(url, w, h, ax, ay, d, snug) {
        val bw = with(d) { w.roundToPx() }.coerceAtLeast(1); val bh = with(d) { h.roundToPx() }.coerceAtLeast(1)
        // Fichier lu trois fois plus grand que sa place : assez de détails après la coupe du bord, sans charger d'énormes images.
        val read = (maxOf(bw, bh) * 3).coerceIn(160, 480)
        coil.request.ImageRequest.Builder(ctx).data(url).size(read, read).precision(coil.size.Precision.INEXACT)
            .transformations(EvenLogoFit(bw, bh, ax, ay, snug)).build()
    }
}

// Largeur des logos déjà vus (part de leur hauteur) : le nom est tout de suite à sa place la fois suivante.
private val logoRatio = java.util.concurrent.ConcurrentHashMap<String, Float>()

// Largeur prise par le logo : la sienne, jamais plus que la place prévue ; pas encore connue : toute la place.
internal fun snugWidth(w: Float, h: Float, ratio: Float?): Float = if (ratio == null || ratio <= 0f || ratio.isNaN()) w else (h * ratio).coerceAtMost(w)

// Logo suivi du nom de la chaîne : même taille que EvenLogo, mais la place s'arrête au bord du logo
// (sinon un logo court laissait un vide avant le nom).
@Composable
fun SnugLogo(url: String, invert: Boolean, w: androidx.compose.ui.unit.Dp, h: androidx.compose.ui.unit.Dp, gap: androidx.compose.ui.unit.Dp) {
    val key = "$url|${w.value}x${h.value}"
    var ratio by remember(key) { mutableStateOf(logoRatio[key]) }
    AsyncImage(
        model = evenLogoReq(url, w, h, 0f, 0.5f, snug = true), contentDescription = null, colorFilter = invFilter(invert),
        modifier = Modifier.padding(end = gap).size(snugWidth(w.value, h.value, ratio).dp, h),
        contentScale = ContentScale.Fit, alignment = Alignment.CenterStart,
        onSuccess = { st ->
            val s = st.painter.intrinsicSize
            if (s.width > 0f && s.height > 0f && s.width.isFinite() && s.height.isFinite()) { val r = s.width / s.height; logoRatio[key] = r; ratio = r }
        }
    )
}

// Logo de chaîne à taille égale, dans une place de w x h.
@Composable
fun EvenLogo(url: String, invert: Boolean, w: androidx.compose.ui.unit.Dp, h: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier, ax: Float = 0f, ay: Float = 1f) {
    AsyncImage(
        model = evenLogoReq(url, w, h, ax, ay), contentDescription = null, colorFilter = invFilter(invert), modifier = modifier.size(w, h),
        contentScale = ContentScale.Fit
    )
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ChannelCard(
    c: Channel, epg: Epg, onClick: () -> Unit, onLong: () -> Unit, req: FocusRequester? = null,
    pv: ExoPlayer? = null, pvReady: Boolean = false, own: Modifier = Modifier, onFocusState: (Boolean) -> Unit = {}, onFocus: () -> Unit = {}
) {
    var f by remember { mutableStateOf(false) }
    val fired = remember { booleanArrayOf(true) }
    // Sélection façon Sky Glass : la carte ne grandit plus ; un cadre blanc détaché (petit espace) avec une légère lueur apparaît.
    val fa by animateFloatAsState(if (f) 1f else 0f, tween(160), label = "cardFrame")
    val scale by animateFloatAsState(if (f) 1.06f else 1f, label = "cardScale")
    // Couleur du cadre : celle du thème (blanc seulement pour les thèmes à sélection blanche).
    val fc = if (Th.solidFocus) Th.focusBg else Th.sel
    val p = epg.now(c.epgId)
    val outer = RoundedCornerShape(12.dp, c.id and 0xFFF)
    val inner = RoundedCornerShape(9.dp, c.id and 0xFFF)
    Column(
        own.width(176.dp)
            .zIndex(if (f) 1f else 0f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(if (req != null) Modifier.focusRequester(req) else Modifier)
            .onFocusChanged { f = it.isFocused; onFocusState(it.isFocused); if (it.isFocused) onFocus() }
            .onPreviewKeyEvent { okLong(it, fired, onClick, onLong) }
            .cardClick(f) { onClick() }
    ) {
        Box(
            // Comme la carte de la liste horizontale : image 16:9 entière (166 x 93,4 dp, rien de coupé), puis la barre dessous (4 dp) ;
            // 5 dp tout autour pour le cadre de sélection.
            Modifier.fillMaxWidth().height(166.dp * 9f / 16f + 14.dp)
                .then(if (Th.atelier && f) Modifier.artFrame(outer) else Modifier)
                .drawBehind {
                    if (fa > 0.01f && !Th.atelier) {
                        val r = 12.dp.toPx()
                        // Lueur douce à l'extérieur du cadre
                        for (k in 1..5) {
                            val d = k * 1.3.dp.toPx()
                            drawRoundRect(
                                fc.copy(alpha = 0.14f * fa * (1f - k / 6f)),
                                topLeft = androidx.compose.ui.geometry.Offset(-d, -d),
                                size = androidx.compose.ui.geometry.Size(size.width + 2 * d, size.height + 2 * d),
                                cornerRadius = cornerR(r + d),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(1.3.dp.toPx())
                            )
                        }
                        val w = 2.5.dp.toPx()
                        drawRoundRect(
                            fc.copy(alpha = fa),
                            topLeft = androidx.compose.ui.geometry.Offset(w / 2, w / 2),
                            size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w),
                            cornerRadius = cornerR(r - w / 2),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(w)
                        )
                    }
                }
                .padding(5.dp)
        ) {
            Box(Modifier.fillMaxSize().clip(inner).glass(inner, 0f)) {
                // L'image et ce qui est posé dessus ; sans programme : toute la carte.
                Box(if (p != null) Modifier.fillMaxWidth().aspectRatio(16f / 9f) else Modifier.fillMaxSize()) {
                if (p != null && p.icon.isNotBlank()) {
                    // Vignette décodée à 480 x 270 : nette sur la carte (même agrandie), mais légère en mémoire.
                    val cardCtx = androidx.compose.ui.platform.LocalContext.current
                    val req = remember(p.icon) {
                        coil.request.ImageRequest.Builder(cardCtx).data(p.icon).size(480, 270)
                            .precision(coil.size.Precision.INEXACT).build()
                    }
                    ProgPic(req, Modifier.fillMaxSize()) { ArtBg(logo = c.icon, cat = p.cat, title = p.title) }
                } else {
                    // Pas de vignette : fond aux couleurs du logo + symbole du genre (le logo reste en bas à gauche).
                    ArtBg(logo = c.icon, cat = p?.cat.orEmpty(), title = p?.title.orEmpty())
                }
                if (pv != null && f) {
                    AndroidView(
                        factory = { cx -> android.view.TextureView(cx).also { tv -> pv.setVideoTextureView(tv) } },
                        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (pvReady) 1f else 0f }
                    )
                }
                // Chaîne en cours de lecture : petite étiquette « ON » avec barres animées (coin haut gauche).
                if (c.id == HomeNow.id) OnTag(Modifier.align(Alignment.TopStart).padding(6.dp))
                if (c.id in RecNow.ids) RecTag(Modifier.align(Alignment.TopEnd).padding(6.dp))
                if (c.icon.isNotBlank()) {
                    CornerShade()
                    // Tous les logos de la même taille (celle de la liste horizontale), posés en bas à gauche.
                    EvenLogo(c.icon, c.invert, 36.dp, 20.dp, Modifier.align(Alignment.BottomStart).padding(start = 5.dp, bottom = 5.dp))
                }
                }
                if (p != null) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Th.w(0x33))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(fracOf(p, System.currentTimeMillis())).barPaint(Th.bar))
                }
            }
        }
        Text(
            p?.title ?: niceName(c.name), color = Th.text, fontSize = 14.sp, fontWeight = FontWeight.Bold,
            // Titre coupé proprement par « … » (le défilement automatique se coupait mal à gauche).
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp, start = 3.dp, end = 6.dp)
        )
        Row(Modifier.fillMaxWidth().padding(start = 3.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (p != null) {
                // Nom de la chaîne à gauche, temps restant calé tout à droite.
                // Nom de la chaîne en blanc atténué (la couleur d'accent est gardée pour la sélection).
                Text(niceName(c.name), color = Th.text.copy(alpha = 0.78f), fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(
                    leftTxt(p.stop),
                    color = Th.sub, fontSize = 12.sp, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 6.dp)
                )
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
// Sortie du mini lecteur : entrée instantanée, sortie en 0,2 s (fondu, et glissement de 30 dp vers le bas si sink).
// cut : le bandeau d'info prend sa place, au même endroit : il disparaît d'un coup. En fondu, les deux barres (et leurs deux
// dégradés noirs) se superposaient 0,2 s : l'image s'assombrissait puis revenait d'un coup.
fun MiniOut(visible: Boolean, sink: Boolean, cut: Boolean = false, content: @Composable () -> Unit) {
    val p = remember { Animatable(if (visible) 1f else 0f) }
    LaunchedEffect(visible) {
        if (visible) p.snapTo(1f)
        else if (cut) p.snapTo(0f)
        else p.animateTo(0f, tween(200, easing = androidx.compose.animation.core.FastOutLinearInEasing))
    }
    if (visible || (p.value > 0.01f && !cut)) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                // Visible : opaque dès la 1re image (avant, une image vide le temps que l'animation démarre → éclair).
                val v = if (visible) 1f else p.value
                alpha = v
                if (sink) translationY = (1f - v) * 30.dp.toPx()
            }
        ) { content() }
    }
}

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    recs: List<Rec>, onDvr: (Channel, Prog, String) -> Unit,
    sources: List<Source>, c: Channel, exo: ExoPlayer, channels: List<Channel>, epg: Epg, all: List<Channel>, cfg: Cfg, exitAsk: Boolean, weather: String, startMini: Boolean, quiet: Boolean, hist: List<Int>,
    onCfg: (Cfg) -> Unit, onZap: (Channel) -> Unit, onGuide: () -> Unit, onHist: (List<Int>) -> Unit,
    panelAll: List<Channel>? = null, onVod: (LiveHit) -> Unit = {}, numList: List<Channel>? = null, onBack: () -> Unit
) {
    // Numéro affiché : celui de la chaîne dans la liste normale (même quand on zappe dans les favoris).
    val nums = numList ?: channels
    val num = nums.indexOfFirst { it.id == c.id } + 1
    val pa = panelAll ?: channels
    // Touches chiffres : on tape le numéro de la chaîne (le même que dans la liste), on y va après 1,5 s ou avec OK.
    var numBuf by remember { mutableStateOf("") }
    fun numGo() {
        val n = numBuf.toIntOrNull() ?: 0
        numBuf = ""
        pa.getOrNull(n - 1)?.let { if (it.id != c.id) onZap(it) }
    }
    LaunchedEffect(numBuf) { if (numBuf.isNotEmpty()) { delay(1500); numGo() } }
    val p = epg.now(c.epgId)
    val ups = epg.upcoming(c.epgId, 4)
    // Haut / Bas maintenus : la barre d'info défile les chaînes sans les charger ; seule celle où l'on s'arrête est chargée
    // (0,4 s après le dernier pas, ou dès qu'on relâche) — comme Sky / TiviMate. Un appui simple zappe tout de suite.
    var pendZap by remember { mutableStateOf<Channel?>(null) }
    // Chaînes récentes (Gauche en plein écran) : 6 dernières chaînes regardées (tiennent sur l'écran), la précédente en premier.
    var recentOpen by remember { mutableStateOf(false) }
    var recSel by remember { mutableStateOf(0) }
    var recTick by remember { mutableStateOf(0) }
    val recent = remember(hist, c.id, all) { hist.filter { it != c.id }.distinct().mapNotNull { id -> all.firstOrNull { it.id == id } }.take(6) }
    LaunchedEffect(recentOpen, recTick) { if (recentOpen) { delay(8000); recentOpen = false } }
    val pendFire by rememberUpdatedState({ pendZap?.let { t -> pendZap = null; if (t.id != c.id) onZap(t) } })
    LaunchedEffect(pendZap) { if (pendZap != null) { delay(400); pendFire() } }
    // Programme en cours aussi dans les films / séries ? (TMDB, gardé en mémoire par titre)
    val lvCtx = androidx.compose.ui.platform.LocalContext.current
    val vodHit by produceState<LiveHit?>(null, c.id, p?.title, p?.start, LiveVod.ready) { value = LiveVod.find(lvCtx, p, epg.progs[c.epgId]) }
    var evIdx by remember { mutableStateOf(-1) }
    var dir by remember { mutableStateOf(1) }
    var show by remember { mutableStateOf(true) }
    var panel by remember { mutableStateOf(false) }
    var fromPanel by remember { mutableStateOf(false) }
    // Liste des chaînes ouverte depuis le mini lecteur : en la fermant (Retour), on revient au mini lecteur.
    var panelFromMini by remember { mutableStateOf(false) }
    val born = remember { System.currentTimeMillis() }
    var keepMini by remember { mutableStateOf(false) }
    // Zapping depuis le mini lecteur : le bandeau le remplace d'un coup (sans fondu d'entrée) ; remis à zéro quand le bandeau part.
    var barFromMini by remember { mutableStateOf(false) }
    LaunchedEffect(show) { if (!show) barFromMini = false }
    var mini by remember { mutableStateOf(startMini && !quiet) }
    // Sortie du mini lecteur : vers le bas (Retour, liste) ou en fondu (guide).
    var miniSink by remember { mutableStateOf(true) }
    var miniLeaving by remember { mutableStateOf(false) }
    val miniScope = rememberCoroutineScope()
    LaunchedEffect(mini) { if (mini) miniSink = true }
    var miniTick by remember { mutableStateOf(0) }
    val firstC = remember { booleanArrayOf(true) }
    val okFired = remember { booleanArrayOf(true) }
    fun closePanel() {
        panel = false
        if (panelFromMini) { panelFromMini = false; MiniNav.sel = 0; mini = true; miniTick++ }
    }
    var tracksOpen by remember { mutableStateOf(false) }
    var tracksSec by remember { mutableStateOf("") }      // section ouverte directement (touche « Sleep timer »)
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var editId by remember { mutableStateOf<Int?>(null) }
    // Versions ouvertes depuis le mini lecteur (bouton Versions) : on y revient à la fermeture.
    var verFromMini by remember { mutableStateOf(false) }
    var editCatP by remember { mutableStateOf<String?>(null) }
    var focusId by remember { mutableStateOf(c.id) }
    var refocus by remember { mutableStateOf(0) }
    var tick by remember { mutableStateOf(0) }
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    var res by remember { mutableStateOf("") }
    var quality by remember { mutableStateOf("") }
    // Images par seconde : mesurées sur l'image (le direct ne les annonce presque jamais), sinon lues dans le flux. Débit retiré (valeur peu fiable) : mbps reste à 0.
    var vFps by remember { mutableStateOf(0) }
    val fpsM = remember { FpsMeter() }
    var mbps by remember { mutableStateOf(0f) }
    val fr = remember { FocusRequester() }

    // Replay pendant le direct (chaînes avec archive) : retour en arrière par minutes, début du programme, retour au direct.
    // Chaque saut redemande le flux au serveur à la bonne heure (1 à 2 s de chargement).
    // Timeshift lancé à la main sur cette chaîne (Tshift.kt) : mêmes commandes que le replay, mais lues dans nos fichiers.
    val shiftOn = Tshift.on && Tshift.chId == c.id
    // Chaîne en cours d'enregistrement (abonnement à une connexion) : pause et retour se font dans l'enregistrement.
    val recUrl = all.firstOrNull { it.id == c.id }?.url ?: c.url
    val recOn = OneLine.own(recUrl)?.ready == true
    val canTs = Catchup.liveOk(c) || shiftOn || recOn
    var tsLocal by remember { mutableStateOf(false) }      // tsT0 vient du timeshift (et non du replay du fournisseur)
    var tsT0 by remember { mutableStateOf(0L) }            // heure de début du flux en replay (0 = direct)
    var tsPend by remember { mutableStateOf<Long?>(null) } // heure demandée, chargée après une courte pause
    var tsUi by remember { mutableStateOf(0) }
    var tsShow by remember { mutableStateOf(false) }
    var tsPaused by remember { mutableStateOf(false) }
    val tsOn = tsT0 != 0L || tsPend != null
    // Pause du direct : heure de la pause (0 = pas en pause). À la reprise, le flux repart de là (replay).
    var livePauseAt by remember { mutableStateOf(0L) }
    val cNow by rememberUpdatedState(c)
    fun tsCur(): Long = tsPend ?: if (tsT0 == 0L) (if (livePauseAt != 0L) livePauseAt else System.currentTimeMillis()) else (tsT0 + exo.currentPosition.coerceAtLeast(0L)).let { if (tsLocal) it.coerceAtMost(System.currentTimeMillis()) else it }
    fun progAt(t: Long): Prog? = epg.progs[c.epgId]?.lastOrNull { it.start <= t && t < it.stop }
    // Lit le timeshift à partir du morceau donné.
    fun shiftLoad(x: Pair<androidx.media3.exoplayer.source.MediaSource, Long>) {
        try {
            exo.setMediaSource(x.first)
            exo.prepare()
            exo.playWhenReady = true
        } catch (e: Exception) { }
        tsT0 = x.second; tsLocal = true; tsPend = null; tsPaused = false; livePauseAt = 0L
    }
    // Fin du timeshift : retour au direct normal (le lecteur principal recharge la chaîne).
    fun shiftEnd() {
        tsT0 = 0L; tsPend = null; tsPaused = false; tsShow = false; livePauseAt = 0L; tsLocal = false
        try { exo.stop() } catch (e: Exception) { }
        Tshift.stop()
        Tshift.back++
    }
    fun shiftStart() {
        if (Tshift.active) return
        val id = cNow.id
        tsPend = null; tsT0 = 0L; tsPaused = false; livePauseAt = 0L
        try { exo.stop() } catch (e: Exception) { }
        Toast.makeText(lvCtx, tr("Starting timeshift…"), Toast.LENGTH_SHORT).show()
        miniScope.launch {
            val err = Tshift.start(lvCtx, cfg, id, AutoVer.urlOf(id) ?: all.firstOrNull { it.id == id }?.url ?: cNow.url)
            // Chaîne changée ou lecteur quitté pendant le démarrage : rien à faire ici.
            if (cNow.id != id || err == "") return@launch
            val x = if (err == null) Tshift.at(Tshift.startAt()) else null
            if (x != null) { shiftLoad(x); tsShow = true; tsUi++ }
            else {
                Toast.makeText(lvCtx, tr(err ?: "Timeshift could not start"), Toast.LENGTH_LONG).show()
                shiftEnd()
            }
        }
    }
    fun goLive() {
        if (tsLocal && Tshift.on) {
            // « Direct » du timeshift : le bord des fichiers (6 s de réserve). Déjà au bord : rien à recharger.
            if (tsPend == null && tsCur() >= System.currentTimeMillis() - 20000L) { tsPaused = false; exo.playWhenReady = true }
            else Tshift.at(System.currentTimeMillis() - 6000L)?.let { shiftLoad(it) }
            return
        }
        val was = tsT0 != 0L
        tsPend = null; tsT0 = 0L; tsPaused = false; tsShow = false; livePauseAt = 0L
        if (was) try {
            exo.setMediaItem(MediaItem.fromUri(StreamHdr.split(cNow.url).first))
            exo.prepare()
            exo.playWhenReady = true
        } catch (e: Exception) { }
    }
    fun tsJump(t: Long) {
        val now = System.currentTimeMillis()
        // Retour au direct seulement à moins de 5 s du direct (avant : 30 s, si bien qu'un saut de 10 s ou 30 s
        // en arrière depuis le direct ne faisait rien).
        if (t >= now - 5000L) { goLive(); if (!exo.playWhenReady) exo.playWhenReady = true; return }
        livePauseAt = 0L
        // Déjà en replay et la cible est dans le flux chargé : simple déplacement dans le flux (instantané, à la seconde près).
        if (tsT0 != 0L && tsPend == null && exo.isCurrentMediaItemSeekable) {
            val off = t - tsT0
            val dur = exo.duration
            if (off >= 0L && (dur <= 0L || off < dur - 2000L)) {
                try { exo.seekTo(off) } catch (e: Exception) { }
                show = false; tsShow = true; tsUi++
                return
            }
        }
        tsPend = if (tsLocal) t.coerceAtLeast(Tshift.first()) else if (recOn) t.coerceAtLeast(OneLine.own(recUrl)?.firstTime() ?: t) else t.coerceAtLeast(now - c.arch * 86400000L + 60000L)
        show = false
        tsShow = true
        tsUi++
    }
    LaunchedEffect(tsPend) {
        val t = tsPend ?: return@LaunchedEffect
        if (tsLocal) {
            delay(400)
            val x = Tshift.at(t)
            if (x != null) shiftLoad(x) else tsPend = null
            return@LaunchedEffect
        }
        if (recOn) {
            delay(400)
            val x = if (Tshift.start(lvCtx, cfg, c.id, recUrl) == null) Tshift.at(t) else null
            if (x != null) shiftLoad(x) else tsPend = null
            return@LaunchedEffect
        }
        delay(700)
        val t0 = (t / 60000L) * 60000L
        val behind = (System.currentTimeMillis() - t0) / 60000L
        val u = Catchup.at(c, t0, behind + 120L) ?: return@LaunchedEffect
        try {
            // Le serveur ne sait démarrer qu'à la minute : on démarre à la minute, puis on se place à la seconde voulue.
            exo.setMediaItem(MediaItem.fromUri(u), (t - t0).coerceAtLeast(0L))
            exo.prepare()
            exo.playWhenReady = true
        } catch (e: Exception) { }
        tsT0 = t0
        tsPaused = false
        tsPend = null
    }
    // Timeshift arrêté ailleurs (bouton Home, autre version de la chaîne) : l'affichage revient au direct.
    LaunchedEffect(Tshift.on) {
        if (!Tshift.on && tsLocal) { tsT0 = 0L; tsPend = null; tsPaused = false; tsShow = false; livePauseAt = 0L; tsLocal = false }
    }
    LaunchedEffect(tsUi) { delay(6000); if (!tsPaused) tsShow = false }
    // Touches ⏪ ⏩ (mini lecteur ouvert) : 1 min, maintenu 5 min ; ⏩ s'arrête au direct.
    fun tsKey(d: Int, rep: Int) {
        if (!canTs) return
        // Saut réglable (Settings › Remote control › Timeshift jump) ; maintenu : 5 fois plus.
        val step = (if (rep >= 3) 5 else 1) * KeyMap.tsJump(lvCtx) * 1000L
        tsJump(tsCur() + d * step)
    }
    // ⏯ / bouton pause : en replay, pause / lecture ; en direct, vraie pause (la reprise repart de l'heure de la pause).
    fun tsPauseToggle() {
        if (tsOn) { tsPaused = !tsPaused; exo.playWhenReady = !tsPaused; return }
        if (livePauseAt == 0L) {
            livePauseAt = System.currentTimeMillis(); tsPaused = true; exo.playWhenReady = false
        } else {
            val at = livePauseAt
            livePauseAt = 0L; tsPaused = false
            if (recOn) {
                // Chaîne en cours d'enregistrement : la suite est sur le disque, on repart de l'image exacte de la pause (rien à recharger).
                val from = OneLine.own(recUrl)?.seenFrom ?: 0L
                val id = c.id
                exo.playWhenReady = true
                if (from > 0L) miniScope.launch {
                    // Les commandes du timeshift prennent le relais (retard affiché, retour en arrière, « Now »).
                    if (Tshift.start(lvCtx, cfg, id, recUrl) == null && cNow.id == id && tsT0 == 0L && tsPend == null) {
                        tsT0 = from; tsLocal = true; tsShow = true; tsUi++
                    }
                }
                return
            }
            val long = System.currentTimeMillis() - at > 5000L
            if (canTs && long) tsJump(at)
            else if (long) {
                // Chaîne sans replay : après une longue pause, on repart au direct (comme Sky) au lieu d'un vieux tampon.
                try { exo.setMediaItem(MediaItem.fromUri(StreamHdr.split(cNow.url).first)); exo.prepare(); exo.playWhenReady = true } catch (e: Exception) { }
            } else exo.playWhenReady = true
        }
    }
    // Fin du flux d'archive (rattrapé le direct) : retour au direct.
    DisposableEffect(exo) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state != Player.STATE_ENDED || tsT0 == 0L) return
                if (!tsLocal) { goLive(); return }
                // Timeshift : morceau fini (coupure du flux, ou trop vieux et effacé), on passe au suivant ; plus rien : direct normal.
                if (!Tshift.on) return
                val x = Tshift.after()
                if (x != null) shiftLoad(x)
                else { Toast.makeText(lvCtx, tr("Timeshift stopped"), Toast.LENGTH_LONG).show(); shiftEnd() }
            }
            // Passage abîmé dans les fichiers : on reprend 2 s plus loin.
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                if (tsLocal && Tshift.on) tsPend = tsCur() + 2000L
            }
        }
        exo.addListener(l)
        onDispose { exo.removeListener(l) }
    }
    // En quittant le lecteur pendant un replay : la chaîne repart en direct.
    DisposableEffect(Unit) {
        onDispose {
            if (Tshift.active) shiftEnd()
            else if (tsT0 != 0L) goLive()
            else if (livePauseAt != 0L) {
                // Sortie pendant une pause du direct : la chaîne repart au direct.
                livePauseAt = 0L; tsPaused = false
                try { exo.setMediaItem(MediaItem.fromUri(StreamHdr.split(cNow.url).first)); exo.prepare(); exo.playWhenReady = true } catch (e: Exception) { }
            }
        }
    }

    LaunchedEffect(c.id) {
        evIdx = -1
        // Nouvelle chaîne : badges (HD/FHD, SUB, fps…) vidés jusqu'à ce que le nouveau flux donne les siens.
        if (!firstC[0]) { res = ""; quality = ""; vFps = 0; fpsM.reset(); tracks = Tracks.EMPTY }
        // Autre chaîne : le replay s'arrête (la nouvelle chaîne démarre en direct).
        tsT0 = 0L; tsPend = null; tsPaused = false; tsShow = false; tsLocal = false
        if (livePauseAt != 0L) { livePauseAt = 0L; exo.playWhenReady = true }
        if (firstC[0]) {
            firstC[0] = false
            show = !startMini && !quiet
        } else if (keepMini) {
            // Chaîne choisie dans le mini lecteur : il reste ouvert (pas de barre d'info).
            keepMini = false
            mini = true
            show = false
        } else if (startMini && !quiet && System.currentTimeMillis() - born < 2000L) {
            // Changement de chaîne juste après l'ouverture (clic sur une carte) : on garde le mini lecteur.
            mini = true
        } else {
            mini = false
            show = true
            tick++
        }
    }
    // Zapping : vignettes des chaînes voisines (Haut / Bas) prêtes d'avance, les deux que montre la barre d'info (en cours et
    // « à suivre »), et les programmes suivants de la chaîne (Droite). Un petit délai : la chaîne
    // démarre d'abord, et un zapping rapide ne lance rien. Refait toutes les 10 min, quand les programmes ont changé.
    val picC = pendZap ?: c
    LaunchedEffect(picC.id, epg, nowMs / 600_000L) {
        delay(600)
        val urls = ArrayList<String>()
        for (k in zapNear(channels.size, channels.indexOfFirst { it.id == picC.id })) {
            val id = channels[k].epgId
            epg.now(id)?.icon?.let { urls.add(it) }
            epg.upcoming(id, 1).firstOrNull()?.icon?.let { urls.add(it) }
        }
        epg.upcoming(picC.epgId, 3).forEach { urls.add(it.icon) }
        PicPrefetch.run(lvCtx, urls.filter { it.isNotBlank() })
    }
    // Opening the mini player or the channel list hides the infobar for good (it must not come back when they close).
    LaunchedEffect(mini, panel) { if (mini || panel) { show = false; evIdx = -1 } }
    // Le mini lecteur reste ouvert pendant une pause.
    LaunchedEffect(mini, miniTick, tsPaused, tracksOpen, verFromMini) {
        // Pas de fermeture automatique pendant les réglages ; le délai de 8 s repart à leur fermeture.
        if (mini && !tsPaused && !tracksOpen && !verFromMini) {
            delay(8000)
            mini = false
        }
    }
    // Actions des touches réglées dans Settings › Remote control (plein écran, rien d'ouvert).
    fun keyAct(a: String, rc: Int) {
        when (a) {
            "ch_up", "ch_down" -> {
                val n = channels.size
                val i = channels.indexOf(c)
                if (n > 0) onZap(channels[if (a == "ch_up") (i + 1) % n else (i - 1 + n) % n])
            }
            "last" -> recent.firstOrNull()?.let { onZap(it) }
            "recent" -> if (recent.isNotEmpty()) { recSel = 0; evIdx = -1; recentOpen = true }
            "list" -> { panelFromMini = false; panel = true; focusId = c.id }
            "guide" -> onGuide()
            "mini" -> { mini = true; miniTick++ }
            "info" -> { evIdx = -1; show = true; tick++ }
            "seek_back", "seek_fwd" -> {
                if (canTs) tsKey(if (a == "seek_back") -1 else 1, rc) else if (rc == 0) MiniNav.noTs = true
                if (!mini) { MiniNav.sel = 2; mini = true }
                miniTick++
            }
            "pause" -> { tsPauseToggle(); MiniNav.sel = 2; mini = true; miniTick++ }
            "tracks" -> tracksOpen = true
            "sleep" -> { tracksSec = "sleep"; tracksOpen = true }
            "adelay" -> DelayPill.openAudio(lvCtx)
            "aspect" -> PicMode.setMain(lvCtx, c.id, (PicMode.main + 1) % 3)
            "fav" -> Favs.toggle(lvCtx, c.id)
            else -> {}
        }
    }
    // Touche dont l'appui simple affiche les infos du programme (Settings › Remote control) ; jamais une touche qui sert déjà au mini lecteur.
    fun infoKey(code: Int): Boolean {
        val b = KeyMap.allBtns(lvCtx).firstOrNull { code in it.codes } ?: return false
        if (!b.short || b.id in setOf("ok", "left", "right", "play", "rew", "ff", "chup", "chdown")) return false
        return KeyMap.get(lvCtx, b.id, false).ifEmpty { b.defShort } == "info"
    }
    LaunchedEffect(panel, tracksOpen, editId, editCatP, exitAsk, mini) {
        // Court délai : un panneau qui se ferme (fondu 0,15 s) ne garde pas la sélection ni les touches.
        delay(16)
        if (!panel && !tracksOpen && editId == null && editCatP == null && !exitAsk && !mini) { try { fr.requestFocus() } catch (ex: Exception) { } }
    }
    // Ouvert derrière l'écran de démarrage : quand il s'efface, la barre d'info dit quelle chaîne joue.
    val underSplash = remember { SplashState.cover }
    LaunchedEffect(SplashState.cover) {
        if (underSplash && !SplashState.cover && !panel && !tracksOpen && !exitAsk && !mini) {
            try { fr.requestFocus() } catch (ex: Exception) { }
            show = true
            tick++
        }
    }
    LaunchedEffect(Unit) { while (true) { nowMs = System.currentTimeMillis(); if (fpsM.fps > 0) vFps = fpsM.fps; delay(1000) } }
    LaunchedEffect(tick) { delay(8000L); show = false; evIdx = -1 }
    DisposableEffect(exo) {
        exo.setVideoFrameMetadataListener(fpsM)
        val l = object : Player.Listener {
            override fun onTracksChanged(t: Tracks) {
                tracks = t
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width <= 0) return
                val f = exo.videoFormat
                val fps = if (f != null && f.frameRate > 0f) "  ${f.frameRate.toInt()} fps" else ""
                res = "${videoSize.width} x ${videoSize.height}$fps"
                quality = if (videoSize.width >= 3000 || videoSize.height >= 1800) "UHD" else if (videoSize.height >= 1080) "FHD" else if (videoSize.height >= 720) "HD" else "SD"
                vFps = if (fpsM.fps > 0) fpsM.fps else if (f != null && f.frameRate > 0f) Math.round(f.frameRate) else 0
            }
        }
        exo.addListener(l)
        l.onTracksChanged(exo.currentTracks)
        l.onVideoSizeChanged(exo.videoSize)
        onDispose { exo.removeListener(l); exo.clearVideoFrameMetadataListener(fpsM) }
    }
    BackHandler {
        if (panel) closePanel()
        else if (mini) mini = false
        else if (evIdx >= 0) evIdx = -1
        // Barre d'info affichée : Retour la fait seulement disparaître (comme Sky / TiviMate) ; l'appui suivant fait le reste.
        else if (show) show = false
        // Pause ou retard sur le direct : Retour ne les annule plus (on quitte le lecteur ; le direct reprend en sortant).
        else if (fromPanel) { fromPanel = false; focusId = c.id; panel = true }
        else onBack()
    }

    Box(
        Modifier.fillMaxSize().focusRequester(fr).focusable().onPreviewKeyEvent {
            // Pastille de décalage audio ouverte : elle prend toutes les touches.
            if (DelayPill.kind.isNotEmpty()) return@onPreviewKeyEvent DelayPill.key(it)
            val isOk = it.key == Key.DirectionCenter || it.key == Key.Enter || it.key == Key.NumPadEnter
            val kc = it.nativeKeyEvent.keyCode
            val digit = when (kc) {
                in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9 -> kc - android.view.KeyEvent.KEYCODE_0
                in android.view.KeyEvent.KEYCODE_NUMPAD_0..android.view.KeyEvent.KEYCODE_NUMPAD_9 -> kc - android.view.KeyEvent.KEYCODE_NUMPAD_0
                else -> -1
            }
            if (recentOpen) {
                // Panneau « Recent » : Haut / Bas pour choisir, OK pour y aller, Retour / Droite / Gauche pour fermer.
                val dn = it.type == KeyEventType.KeyDown
                recTick++
                when {
                    it.key == Key.DirectionUp -> { if (dn) recSel = (recSel - 1).coerceAtLeast(0) }
                    it.key == Key.DirectionDown -> { if (dn) recSel = (recSel + 1).coerceAtMost((recent.size - 1).coerceAtLeast(0)) }
                    isOk -> { if (it.type == KeyEventType.KeyUp) { val t = recent.getOrNull(recSel); recentOpen = false; if (t != null) onZap(t) } }
                    // Gauche / Droite ferment à l'appui (pas au relâché : le relâché du Gauche qui vient d'ouvrir la liste
                    // la refermait aussitôt) ; Retour ferme au relâché.
                    it.key == Key.DirectionRight || it.key == Key.DirectionLeft -> {
                        if (dn && it.nativeKeyEvent.repeatCount == 0) recentOpen = false
                    }
                    it.key == Key.Back || it.key == Key.Escape -> {
                        if (it.type == KeyEventType.KeyUp) recentOpen = false
                    }
                    else -> {}
                }
                true
            } else if (mini && !panel && !tracksOpen && editId == null && editCatP == null && infoKey(kc)) {
                // Info / ≡ (ou la touche réglée sur « Program info ») dans le mini lecteur : la barre d'info prend sa place,
                // sans transition, comme OK dans l'autre sens. Une pause du direct reste en pause.
                if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 0) {
                    barFromMini = true
                    miniSink = false
                    mini = false
                    keepMini = false
                    evIdx = -1
                    show = true
                    tick++
                }
                true
            } else if (panel || tracksOpen || editId != null || editCatP != null || mini) {
                false
            } else if (digit >= 0) {
                if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 0 && numBuf.length < 4) numBuf += digit.toString()
                true
            } else if (isOk && numBuf.isNotEmpty()) {
                if (it.type == KeyEventType.KeyUp) numGo()
                true
            } else if (isOk && pendZap != null) {
                if (it.type == KeyEventType.KeyUp) pendFire()
                true
            } else if (it.type == KeyEventType.KeyUp && pendZap != null &&
                (it.key == Key.DirectionUp || it.key == Key.DirectionDown || it.key == Key.ChannelUp || it.key == Key.ChannelDown)) {
                // Touche relâchée : on charge tout de suite la chaîne affichée.
                pendFire()
                true
            } else if (!show && evIdx < 0 && KeyMap.handle(lvCtx, it, { a, r -> keyAct(a, r) }, { mini = true; miniTick++ }, okFired) != null) {
                // Touche réglée dans Settings › Remote control (plein écran seulement).
                true
            } else if (isOk) {
                okLong(it, okFired, { mini = true; miniTick++ }, { panelFromMini = false; panel = true; focusId = c.id })
            } else if (it.type != KeyEventType.KeyDown) {
                false
            } else if (it.key == Key.Back || it.key == Key.Escape) {
                false
            } else if (it.key == Key.Menu || it.key == Key.Info) {
                // ≡ (bouton de la Shield attribué à l'app) ou Info : affiche / masque la barre d'info du programme en cours.
                if (it.nativeKeyEvent.repeatCount == 0) {
                    if (show) { show = false; evIdx = -1 } else { evIdx = -1; show = true; tick++ }
                }
                true
            } else if (it.key == Key.MediaPlayPause || it.key == Key.MediaPlay || it.key == Key.MediaPause) {
                // ⏯ : pause / reprise du direct (comme toutes les apps) ; le mini lecteur s'ouvre et montre la pause,
                // sélection sur son bouton ⏯ (OK pour reprendre).
                if (it.nativeKeyEvent.repeatCount == 0) {
                    val paused = tsPaused
                    val act = when (it.key) { Key.MediaPlay -> paused; Key.MediaPause -> !paused; else -> true }
                    if (act) tsPauseToggle()
                    MiniNav.sel = 2; mini = true; miniTick++
                }
                true
            } else if (it.key == Key.MediaRewind || it.key == Key.MediaFastForward) {
                // Plein écran : ⏪ ⏩ reculent / avancent tout de suite (1 min, maintenu 5 min), comme dans le mini lecteur,
                // qui s'ouvre sur ⏯ pour montrer la barre. Chaîne sans replay : message dans le mini lecteur.
                val rc = it.nativeKeyEvent.repeatCount
                if (canTs) tsKey(if (it.key == Key.MediaRewind) -1 else 1, rc) else if (rc == 0) MiniNav.noTs = true
                if (!mini) { MiniNav.sel = 2; mini = true }
                miniTick++
                true
            } else if (it.key == Key.DirectionRight) {
                // Programmes suivants seulement quand la barre d'info est affichée (sinon Droite ne fait rien).
                if (show) {
                    if (evIdx < ups.size - 1) {
                        dir = 1
                        evIdx++
                    }
                    tick++
                }
                true
            } else if (it.key == Key.DirectionLeft && evIdx >= 0) {
                dir = -1
                evIdx--
                show = true
                tick++
                true
            } else if (it.key == Key.DirectionLeft) {
                // Au programme en cours : Gauche ouvre les chaînes récentes (sélection sur la précédente : Gauche + OK = retour).
                // Seulement en plein écran (barre d'info cachée) : avec la barre affichée, Gauche ne fait rien.
                if (!show && it.nativeKeyEvent.repeatCount == 0 && recent.isNotEmpty()) { recSel = 0; evIdx = -1; recentOpen = true }
                true
            } else {
                show = true
                tick++
                val base = pendZap ?: c
                val i = channels.indexOf(base)
                val n = channels.size
                val held = it.nativeKeyEvent.repeatCount > 0 || pendZap != null
                if (n > 0 && (it.key == Key.DirectionUp || it.key == Key.ChannelUp || it.key == Key.DirectionDown || it.key == Key.ChannelDown)) {
                    val up = it.key == Key.DirectionUp || it.key == Key.ChannelUp
                    val t = channels[if (up) (i + 1) % n else (i - 1 + n) % n]
                    if (held) { pendZap = t; evIdx = -1 } else onZap(t)
                    true
                } else {
                    false
                }
            }
        }
    ) {
        // Numéro en cours de saisie (en haut à droite) avec la chaîne qu'il désigne.
        if (numBuf.isNotEmpty()) {
            val target = pa.getOrNull((numBuf.toIntOrNull() ?: 0) - 1)
            Column(
                // Sous la pastille du replay / de la pause quand elle est affichée (avant, les deux se superposaient).
                Modifier.align(Alignment.TopEnd).padding(top = if (tsOn || livePauseAt != 0L) 76.dp else 28.dp, end = 40.dp).clip(RoundedCornerShape(12.dp))
                    .background(Th.guideBg.copy(alpha = 0.92f)).softEdge(RoundedCornerShape(12.dp), Th.text.copy(alpha = 0.14f))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.End
            ) {
                Text(numBuf, color = Th.text, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                Text(target?.name ?: tr("No channel"), color = if (target != null) Th.sub else Th.sub.copy(alpha = 0.6f), fontSize = 13.sp, maxLines = 1)
            }
        }
        // Timeshift au bord du direct : pastille seulement quelques secondes au lancement (rien sur l'image ensuite).
        if ((tsOn && (!tsLocal || tsPaused || tsShow || tsCur() < nowMs - 30000L)) || livePauseAt != 0L) {
            val cur = tsCur()
            val bm = ((nowMs - cur) / 60000L).coerceAtLeast(0L)
            val bTxt = if (bm >= 60) "−${bm / 60} h ${bm % 60} min" else "−$bm min"
            // Repère permanent (pastille verre) : on n'est pas en direct.
            Row(
                Modifier.align(Alignment.TopEnd).padding(top = 28.dp, end = 40.dp).clip(RoundedCornerShape(18.dp))
                    .background(Th.guideBg.copy(alpha = 0.88f)).softEdge(RoundedCornerShape(18.dp), Th.text.copy(alpha = 0.14f))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (tsPaused) TsGlyph(1, Th.sel, Modifier.padding(end = 8.dp).size(12.dp))
                else ReplayIcon(Th.sel, 14.dp, Modifier.padding(end = 8.dp))
                Text(if (tsLocal && !tsPaused && cur >= nowMs - 30000L) tr("Timeshift on") else (if (tsPaused) tr("Paused") + " · " else "") + bTxt, color = Th.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
        // Bandeau -> mini lecteur (OK) : même mise en page, il "grandit" sur place, sans transition (comme Apple TV / Google TV).
        SlideIn(show && !panel && !mini, false, Modifier.align(Alignment.BottomCenter), instantOut = mini, instantIn = barFromMini) {
            val dz = pendZap
            BottomInfo(
                dz ?: c, if (dz != null) nums.indexOfFirst { it.id == dz.id } + 1 else num, if (dz != null) epg.now(dz.epgId) else p,
                if (dz != null) epg.upcoming(dz.epgId, 4) else ups, evIdx, dir, nowMs,
                if (dz != null) "" else res, weather, if (dz != null) "" else quality, if (dz != null) 0 else vFps, mbps,
                if (dz != null) "" else audioBadge(tracks),
                if (dz != null) 0 else tracks.groups.count { it.type == C.TRACK_TYPE_TEXT },
                vodTitle = if (vodHit != null && dz == null) p?.title else null,
                canTs = if (dz != null) Catchup.liveOk(dz) else canTs, tsPos = if (dz == null && (tsOn || livePauseAt != 0L)) tsCur() else 0L
            )
        }
        // Mini lecteur : pas de transition (il apparaît et disparaît d'un coup, d'où qu'on vienne).
        // Mini lecteur : apparaît d'un coup (le bandeau devient le mini lecteur, à la même place) ; il part en douceur :
        // Retour / fin du délai = il s'enfonce vers le bas en fondu ; liste des chaînes = il s'enfonce pendant que la rangée
        // monte à sa place ; guide = simple fondu (comme Sky Glass).
        // Réglages audio / sous-titres ouverts : le mini lecteur s'enfonce (comme Sky) et revient à la fermeture, sur Settings.
        // Bouton Versions : seulement si la chaîne a d'autres versions (calculé en arrière-plan à l'ouverture du mini lecteur).
        val miniHasVer by produceState(false, c.id, mini, cfg.ov, cfg.catCountry) {
            if (!mini) return@produceState
            value = withContext(Dispatchers.Default) {
                (cfg.ov[c.id]?.src ?: 0) != 0 || Versions.of(c, all, cfg).any { c.cat in cfg.footOnly || it.cat !in cfg.footOnly }
            }
        }
        MiniOut(mini && !panel && !tracksOpen && !verFromMini, miniSink, cut = show && barFromMini) {
            MiniPlayer(
                nums, c, epg, nowMs,
                { exo.playWhenReady && !tsPaused }, { tsPauseToggle() },
                // Guide : le mini lecteur s'efface en fondu (0,18 s), puis le guide s'ouvre.
                { if (!miniLeaving) { miniLeaving = true; miniSink = false; mini = false; miniScope.launch { delay(180); miniLeaving = false; onGuide() } } }, { miniTick++ },
                onList = { mini = false; focusId = c.id; panelFromMini = true; panel = true },
                onZapDir = { d ->
                    // Zapping normal : le mini lecteur se ferme, la barre de zapping s'affiche.
                    val i = channels.indexOf(c)
                    val n = channels.size
                    if (n > 0) {
                        barFromMini = true
                        mini = false
                        keepMini = false
                        show = true
                        tick++
                        onZap(channels[if (d > 0) (i + 1) % n else (i - 1 + n) % n])
                    }
                },
                onTracks = { MiniNav.sel = 4; miniSink = true; tracksOpen = true; miniTick++ },
                hasVersions = miniHasVer,
                onVersions = { MiniNav.sel = 3; miniSink = true; verFromMini = true; editId = c.id; miniTick++ },
                onClose = { mini = false },
                // Mêmes badges que le bandeau d'info.
                stats = listOf(
                    if (tracks.groups.count { it.type == C.TRACK_TYPE_TEXT } > 0) "SUB" else "",
                    quality, if (vFps > 0) "$vFps fps" else "", audioBadge(tracks)
                ).filter { it.isNotBlank() }.joinToString(" · "),
                // Replay : position regardée (0 = direct) et touches ⏪ ⏩.
                canTs = canTs, tsPos = if (tsOn || livePauseAt != 0L) tsCur() else 0L,
                onTsKey = { d, r -> tsKey(d, r); miniTick++ },
                vodTitle = if (vodHit != null) p?.title else null,
                onVod = { vodHit?.let { mini = false; LiveVod.epHint = LiveVod.hintOf(p); onVod(it) } }
            )
        }
        // Chaînes récentes : panneau étroit qui glisse depuis la gauche, voile léger sur la vidéo.
        // Glisse depuis le bord gauche (0,22 s) et repart de la même façon ; fond noir légèrement transparent.
        val recP = remember { Animatable(0f) }
        LaunchedEffect(recentOpen) {
            recP.animateTo(if (recentOpen) 1f else 0f, tween(220, easing = androidx.compose.animation.core.FastOutSlowInEasing))
        }
        if (recentOpen || recP.value > 0.01f) {
            val fc = if (Th.solidFocus) Th.focusBg else Th.sel
            Box(Modifier.fillMaxSize()) {
                // Fond en fondu comme la barre d'info : noir presque plein derrière la liste, qui s'efface vers la droite (pas de bord net).
                Box(
                    Modifier.width(560.dp).fillMaxHeight()
                        .graphicsLayer { translationX = -(1f - recP.value) * size.width; alpha = recP.value.coerceIn(0f, 1f) }
                        .background(Fade.left())
                )
                // La liste dans une carte arrondie (« pilule »), posée sur le fondu.
                Column(
                    // Centrée en hauteur : autant d'espace en haut qu'en bas.
                    Modifier.align(Alignment.CenterStart).padding(start = 24.dp)
                        .graphicsLayer { translationX = -(1f - recP.value) * 480.dp.toPx() }
                        .width(330.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(if (Th.deep) BIG_TILE else Th.night(240))
                        .softEdge(RoundedCornerShape(22.dp), Th.edge(0.10f)).neonEdge(RoundedCornerShape(22.dp))
                        .edgeLight(RoundedCornerShape(22.dp))
                        .padding(top = 14.dp, start = 12.dp, end = 12.dp, bottom = 10.dp)
                ) {
                    Row(Modifier.padding(start = 10.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ReplayIcon(fc, 18.dp, Modifier.padding(end = 10.dp))
                        Text(tr("Recent"), color = Th.w, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                    recent.forEachIndexed { i, ch ->
                        val sel = i == recSel
                        val pr = epg.now(ch.epgId)
                        val n = pa.indexOfFirst { it.id == ch.id } + 1
                        Box(
                            Modifier.padding(bottom = 4.dp).fillMaxWidth()
                                .drawBehind {
                                    // Légère lueur autour du cadre de sélection (couleur du thème).
                                    if (sel && !Th.atelier) for (k in 1..5) {
                                        val d = k * 1.3.dp.toPx()
                                        drawRoundRect(
                                            fc.copy(alpha = 0.16f * (1f - k / 6f)),
                                            topLeft = androidx.compose.ui.geometry.Offset(-d, -d),
                                            size = androidx.compose.ui.geometry.Size(size.width + 2 * d, size.height + 2 * d),
                                            cornerRadius = cornerR(12.dp.toPx() + d),
                                            style = androidx.compose.ui.graphics.drawscope.Stroke(1.3.dp.toPx())
                                        )
                                    }
                                }
                                .then(if (sel && Th.atelier) Modifier.artRow(RoundedCornerShape(12.dp, -2)) else Modifier.border(2.5.dp, if (sel) fc else Color.Transparent, RoundedCornerShape(12.dp))).padding(3.dp)
                                .clip(RoundedCornerShape(9.dp)).background(if (sel && !Th.atelier) Th.wash(fc, 0.14f) else Color.Transparent)
                                // Caravage : le cadre à la craie penche un peu, la barre d'avancement reste bien au-dessus.
                                .padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = if (Th.atelier) 10.dp else 4.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                // Petite vignette du programme, propre (le logo est à côté du nom) ; sinon le logo sur fond sombre.
                                Box(Modifier.size(68.dp, 38.dp).clip(RoundedCornerShape(6.dp)).background(Th.cell)) {
                                    if (pr != null && pr.icon.isNotBlank()) {
                                        ProgPic(pr.icon, Modifier.fillMaxSize()) { ArtBg(logo = ch.icon, cat = pr.cat, title = pr.title) }
                                    } else if (ch.icon.isNotBlank()) {
                                        EvenLogo(ch.icon, ch.invert, 52.dp, 22.dp, Modifier.align(Alignment.Center), ax = 0.5f, ay = 0.5f)
                                    }
                                }
                                Column(Modifier.padding(start = 10.dp).weight(1f)) {
                                    // Logo de la chaîne à la place du numéro (comme Sky / Apple TV) ; le numéro si la chaîne n'a pas de logo.
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (ch.icon.isNotBlank()) {
                                            SnugLogo(ch.icon, ch.invert, 48.dp, 22.dp, 8.dp)
                                        }
                                        Text(
                                            (if (ch.icon.isBlank() && n > 0) "%03d · ".format(n) else "") + niceName(ch.name), color = Th.w, fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(pr?.title ?: tr("No guide information"), color = Th.w.copy(alpha = if (sel) 0.8f else 0.6f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (pr != null) Bar(fracOf(pr, nowMs), Modifier.padding(top = 4.dp).fillMaxWidth(), 3.dp)
                                }
                            }
                        }
                    }
                }
            }
        }
        // Listes des chaînes : la liste verticale glisse depuis la gauche, les cartes montent du bas.
        Appear(panel && Th.strip, dy = 40.dp, modifier = Modifier.fillMaxSize()) {
            ChannelStrip(
                if (cfg.merge) pa.map { it.copy(src = "") } else pa,
                if (cfg.merge) c.copy(src = "") else c, epg, nowMs, cfg.showNums,
                cfg, cfg.country, editId != null || editCatP != null,
                recs, cfg.remOn, onDvr,
                { onZap(it); panel = false; panelFromMini = false; fromPanel = true }, { editId = it.id }, { editCatP = it },
                { co -> onCfg(cfg.copy(country = co)) },
                { closePanel() }
            )
        }
        Appear(panel && Th.page, dx = (-40).dp, modifier = Modifier.fillMaxSize()) {
            ChannelPage(
                if (cfg.merge) pa.map { it.copy(src = "") } else pa,
                if (cfg.merge) c.copy(src = "") else c, epg, nowMs, cfg.showNums,
                cfg, cfg.country, editId != null || editCatP != null,
                recs, cfg.remOn, onDvr,
                { onZap(it); panel = false; panelFromMini = false; fromPanel = true }, { editId = it.id }, { editCatP = it },
                { co -> onCfg(cfg.copy(country = co)) },
                { closePanel() }
            )
        }
        Appear(panel && !Th.strip && !Th.page, dx = (-40).dp, modifier = Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalThemed provides true) { ChannelPanel(
                if (cfg.merge) pa.map { it.copy(src = "") } else pa, sources,
                if (cfg.merge) c.copy(src = "") else c, epg, nowMs, focusId, refocus,
                cfg.showNums, { onZap(it); panel = false; panelFromMini = false; fromPanel = true }, { editId = it.id }, { editCatP = it },
                cfgG = cfg, country = cfg.country, onCountry = { onCfg(cfg.copy(country = it)) },
                recs = recs, remOn = cfg.remOn, onDvr = onDvr,
                onClose = { closePanel() }
            ) }
        }
        // Pastille de décalage : les commandes du lecteur se cachent (comme Kodi / VLC), seuls l'image et les sous-titres restent.
        LaunchedEffect(DelayPill.kind) { if (DelayPill.kind.isNotEmpty()) { show = false; mini = false } }
        DelayPillView(Modifier.align(Alignment.BottomCenter).padding(bottom = 170.dp))
        if (tracksOpen) {
            val pctx = LocalContext.current
            TracksDialog(tracks, exo, PicMode.main, { m -> PicMode.setMain(pctx, c.id, m) },
                // Chaîne avec replay : pas de section Timeshift (la pause et le retour en arrière y sont déjà).
                shift = if (Catchup.liveOk(c)) -1 else if (shiftOn) 1 else 0,
                onShift = { if (Tshift.active) shiftEnd() else shiftStart() }, startSec = tracksSec, live = true, progEnd = epg.now(c.epgId)?.stop ?: 0L) { tracksOpen = false; tracksSec = "" }
        }
        val ecp = editCatP
        if (ecp != null) LockGate({ editCatP = null; refocus++ }) { CategoryEditor(ecp, all, cfg, onCfg) { editCatP = null; refocus++ } }
        val ed = editId
        if (ed != null) {
            val vctx = LocalContext.current
            ChannelEditor(ed, all, cfg, epg.chans, onCfg, now = remember(ed) { all.firstOrNull { it.id == ed }?.let { epg.now(it.epgId) } },
                startPage = if (verFromMini) "ver" else "",
                onVersion = { v ->
                    // Autre version : devient le flux de cette chaîne (gardé) ; chaîne en cours = relancée tout de suite.
                    val ch = all.firstOrNull { it.id == ed }
                    if (ch != null) {
                        onCfg(cfg.copy(ov = setOvMany(cfg.ov, listOf(ch)) { it.copy(src = if (v.id == ch.id) 0 else v.id) }))
                        if (ch.id != c.id) onZap(ch)
                        Toast.makeText(vctx, tr(if (v.id == ch.id) "Original version" else "Now using: " + own(niceName(v.name))), Toast.LENGTH_SHORT).show()
                    }
                }) {
                editId = null
                // Depuis le mini lecteur : il revient, sur le bouton Versions.
                if (verFromMini) { verFromMini = false; mini = true; miniTick++ }
                else { focusId = ed; refocus++ }
            }
        }
    }
}


fun wmoText(code: Int): String = when (code) {
    0 -> "Clear"
    1, 2 -> "Partly cloudy"
    3 -> "Overcast"
    45, 48 -> "Fog"
    in 51..57 -> "Drizzle"
    in 61..67 -> "Rain"
    in 71..77 -> "Snow"
    in 80..82 -> "Showers"
    in 95..99 -> "Thunderstorm"
    else -> ""
}

// Ville -> coordonnées (Open-Meteo) -> température actuelle. Retourne "" en cas d'échec.
suspend fun fetchWeather(city: String): String = withContext(Dispatchers.IO) {
    try {
        val q = java.net.URLEncoder.encode(city, "UTF-8")
        val g = JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=1&language=en"))
        val r = g.optJSONArray("results") ?: return@withContext ""
        val o = r.getJSONObject(0)
        val lat = o.getDouble("latitude")
        val lon = o.getDouble("longitude")
        val label = o.optString("name") + (if (o.has("country")) ", " + o.optString("country") else "")
        val w = JSONObject(get("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,weather_code"))
        val cur = w.getJSONObject("current")
        val t = Math.round(cur.getDouble("temperature_2m")).toInt()
        val txt = wmoText(cur.getInt("weather_code"))
        label + "  ·  " + t + "°C" + (if (txt.isNotEmpty()) "  ·  " + (if (Lang.code == "en") txt else tr(if (txt == "Clear") "Clear sky" else txt)) else "")
    } catch (ex: Exception) {
        ""
    }
}

// Apparition / disparition animée : glissement + fondu.
@Composable
fun SlideIn(visible: Boolean, fromTop: Boolean, modifier: Modifier, instantOut: Boolean = false, instantIn: Boolean = false, content: @Composable () -> Unit) {
    // Comme Netflix / Google TV : court et discret (0,2 s, petite montée de 24 dp + fondu ; sortie 0,15 s).
    // instantOut : disparaît d'un coup (le bandeau devient le mini lecteur, à la même place).
    val p = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        if (!visible && instantOut) p.snapTo(0f)
        // instantIn : apparaît d'un coup, à sa place (le mini lecteur redevient le bandeau en zappant : pas de clignotement).
        else if (visible && instantIn) p.snapTo(1f)
        // Sortie : il s'enfonce vers le bas en fondu (0,22 s), comme Sky Glass.
        else p.animateTo(if (visible) 1f else 0f, tween(if (visible) 220 else 220, easing = if (visible) androidx.compose.animation.core.FastOutSlowInEasing else androidx.compose.animation.core.FastOutLinearInEasing))
    }
    if (visible || (p.value > 0.01f && !instantOut)) {
        Box(
            modifier.graphicsLayer {
                // instantIn : en place et opaque dès la 1re image.
                val v = if (visible && instantIn) 1f else p.value
                translationY = (1f - v) * (if (visible) 24.dp else 30.dp).toPx() * (if (fromTop) -1f else 1f)
                alpha = v
            }
        ) { content() }
    }
}

// Apparition des panneaux qui prennent la sélection (mini lecteur, listes des chaînes) : fondu + petit glissement
// depuis leur bord (dx / dy), 0,2 s ; sortie en fondu 0,15 s. Rouvert pendant sa sortie : il repart à neuf
// (sélection et état remis en place, comme à une première ouverture).
@Composable
fun Appear(
    visible: Boolean, dx: androidx.compose.ui.unit.Dp = 0.dp, dy: androidx.compose.ui.unit.Dp = 0.dp, modifier: Modifier = Modifier,
    instantIn: Boolean = false, content: @Composable () -> Unit
) {
    val p = remember { Animatable(0f) }
    val epoch = remember { intArrayOf(0) }
    val prev = remember { booleanArrayOf(false) }
    // instantIn : apparaît d'un coup, sans transition (ex. le bandeau d'info devient le mini lecteur).
    val inst = remember { booleanArrayOf(false) }
    if (visible && !prev[0]) { epoch[0]++; inst[0] = instantIn }
    if (!visible) inst[0] = false
    prev[0] = visible
    LaunchedEffect(visible) {
        if (visible && inst[0]) p.snapTo(1f)
        else p.animateTo(if (visible) 1f else 0f, tween(if (visible) 200 else 150, easing = androidx.compose.animation.core.FastOutSlowInEasing))
    }
    if (visible || p.value > 0.01f) {
        val k = if (visible && inst[0]) 1f else p.value
        Box(
            modifier.graphicsLayer {
                translationX = (1f - k) * dx.toPx()
                translationY = (1f - k) * dy.toPx()
                alpha = k
            }
        ) { androidx.compose.runtime.key(epoch[0]) { content() } }
    }
}

@Composable
fun Badge(t: String) {
    Text(
        // Compact (bandeau d'info et mini lecteur) : tient à côté du bouton « From the start ».
        t, color = Th.sub, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
        modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(4.dp))
            .then(if (Th.atelier) Modifier.artRest(RoundedCornerShape(4.dp)) else Modifier.background(if (Th.light) Color(0x14000000) else Color(0x22FFFFFF)))
            .padding(horizontal = 5.dp, vertical = 1.dp)
    )
}

// Petit chevron dessiné (haut / bas) pour le numéro de chaîne.
private fun Modifier.chevron(up: Boolean, col: Color): Modifier = this.drawBehind {
    val w = size.width
    val h = size.height
    val st = 2.5.dp.toPx()
    val y1 = if (up) h else 0f
    val y2 = if (up) 0f else h
    drawLine(col, androidx.compose.ui.geometry.Offset(0f, y1), androidx.compose.ui.geometry.Offset(w / 2f, y2), st, androidx.compose.ui.graphics.StrokeCap.Round)
    drawLine(col, androidx.compose.ui.geometry.Offset(w / 2f, y2), androidx.compose.ui.geometry.Offset(w, y1), st, androidx.compose.ui.graphics.StrokeCap.Round)
}

// Bandeau du bas (style "zapping" TV) : vignette à gauche, numéro + flèches, nom de chaîne,
// titre, heure + progression + badges. Droite = événements suivants, gauche = audio / sous-titres.
@Composable
fun BottomInfo(
    c: Channel, num: Int, p: Prog?, ups: List<Prog>, evIdx: Int, dir: Int, nowMs: Long, res: String,
    weather: String, quality: String, fps: Int, mbps: Float, audio: String, subN: Int,
    vodTitle: String? = null, canTs: Boolean = false, tsPos: Long = 0L
) {
    DarkZone()
    val slide = remember { Animatable(0f) }
    val first = remember { BooleanArray(1) { true } }
    // Glissement seulement en parcourant les programmes suivants (Droite / Gauche).
    // Changement de chaîne : rien ne glisse ; le texte change tout de suite, l'image passe en fondu.
    val lastCh = remember { intArrayOf(c.id) }
    LaunchedEffect(evIdx, c.id) {
        if (first[0]) {
            first[0] = false
        } else if (lastCh[0] != c.id) {
            lastCh[0] = c.id
            slide.snapTo(0f)
        } else {
            slide.snapTo(1f)
            slide.animateTo(0f, tween(380))
        }
    }
    val ev: Prog? = if (evIdx in ups.indices) ups[evIdx] else null
    val sp: Prog? = ev ?: p
    // Même barre que le mini lecteur (PlayBar) : seul le côté droit change — ici la carte « NEXT ».
    val liveNow = ev == null && sp != null && sp.start <= nowMs && nowMs < sp.stop && !(tsPos > 0L && tsPos < nowMs - 30000L)
    val badges = listOfNotNull(
        if (subN > 0) "SUB" else null,
        quality.ifBlank { null }, if (fps > 0) "$fps fps" else null, audio.ifBlank { null }
    )
    val nxt: Prog? = if (evIdx in ups.indices) ups.getOrNull(evIdx + 1) else ups.firstOrNull()
    PlayBar(
        c, num, sp, liveNow, nowMs, badges, vodTitle != null && sp?.title == vodTitle,
        canTs && ev == null, if (ev == null && sp != null && tsPos in sp.start until sp.stop) tsPos else 0L,
        textMod = Modifier.graphicsLayer {
            translationX = slide.value * dir * 90.dp.toPx()
            alpha = 1f - slide.value * 0.9f
        }
    ) { NextCard(nxt, c.icon) }
}

// Message d'erreur lisible pour l'écran du lecteur.
@OptIn(UnstableApi::class)
fun friendlyError(e: androidx.media3.common.PlaybackException): String {
    val http = e.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
    if (http != null) {
        return when (val c = http.responseCode) {
            401 -> "Login refused (401)\nWrong username or password, or account expired"
            403 -> "Access denied (403)\nAccount expired, too many connections, or channel blocked"
            404 -> "Channel not found (404)\nThe stream no longer exists on the server"
            407, 429 -> "Server busy ($c)\nToo many requests: try again in a moment"
            in 500..599 -> "Server error ($c)\nThe provider's server has a problem"
            else -> "Server answered with error $c"
        }
    }
    if (e.cause?.message == OneLine.BUSY) return "Recording in progress\nYour subscription allows one connection at a time"
    return when (e.errorCode) {
        androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
            "No response from the server\nThe stream is offline or too slow"
        androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ->
            "Cannot connect\nCheck your internet connection or the provider"
        androidx.media3.common.PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        androidx.media3.common.PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
            "Invalid stream\nThe channel sends data the player cannot read"
        androidx.media3.common.PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        androidx.media3.common.PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED ->
            "Audio problem\nThe TV could not start the sound of this channel (retrying)"
        androidx.media3.common.PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FAILED ->
            "Video format not supported by this TV"
        else -> "Playback error\n" + e.errorCodeName
    }
}

// Remis : utilisé par Lens.kt.
// Heure et date en haut à droite (son propre état, pour ne pas redessiner tout l'accueil chaque seconde).
@Composable
fun HeaderClock() {
    var t by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { t = System.currentTimeMillis(); delay(1000) } }
    Column(horizontalAlignment = Alignment.End) {
        Text(hm(t), color = Th.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        Text(SimpleDateFormat("EEE dd MMM", Lang.loc).format(Date(t)), color = Th.sub, fontSize = 12.sp, maxLines = 1, softWrap = false)
    }
}

// Petites icônes : 0 début, 1 pause, 4 direct, autre = lecture.
@Composable
fun TsGlyph(kind: Int, col: Color, modifier: Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.width; val h = size.height
        fun tri(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
            drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(x1 * w, y1 * h); lineTo(x2 * w, y2 * h); lineTo(x3 * w, y3 * h); close() }, col)
        }
        when (kind) {
            0 -> { drawRect(col, androidx.compose.ui.geometry.Offset(0.04f * w, 0.08f * h), androidx.compose.ui.geometry.Size(0.16f * w, 0.84f * h)); tri(0.96f, 0.08f, 0.96f, 0.92f, 0.26f, 0.5f) }
            1 -> { drawRect(col, androidx.compose.ui.geometry.Offset(0.12f * w, 0.06f * h), androidx.compose.ui.geometry.Size(0.28f * w, 0.88f * h)); drawRect(col, androidx.compose.ui.geometry.Offset(0.60f * w, 0.06f * h), androidx.compose.ui.geometry.Size(0.28f * w, 0.88f * h)) }
            4 -> { tri(0.04f, 0.08f, 0.04f, 0.92f, 0.74f, 0.5f); drawRect(col, androidx.compose.ui.geometry.Offset(0.80f * w, 0.08f * h), androidx.compose.ui.geometry.Size(0.16f * w, 0.84f * h)) }
            else -> tri(0.2f, 0.04f, 0.2f, 0.96f, 0.96f, 0.5f)
        }
    }
}

// Écrans principaux (avec le menu de gauche) d'où l'on peut ouvrir Recherche / Réglages / Multiview : on y revient avec Retour.
fun fromScreen(s: String): String = if (s in setOf("guide", "sports", "replay", "recs", "movies", "series", "vod")) s else ""

// Écrans pendant lesquels la chaîne en direct est arrêtée (elle reprend à la sortie).
fun liveOff(screen: String, bgSound: Boolean): Boolean =
    // Multiview aussi : en simple pause, la chaîne gardait la sortie Dolby et la connexion ; au retour elle restait muette.
    screen == "recs" || screen == "recplay" || screen == "catchplay" || screen == "multi" ||
    screen == "movies" || screen == "series" || screen == "vod"
