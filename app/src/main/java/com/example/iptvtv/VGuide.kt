package com.example.iptvtv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

// ----- Moments de la soirée (purs, testés) -----
internal const val M_NOW = 0
internal const val M_TONIGHT = 1
internal const val M_TOMORROW_NIGHT = 2
private const val MIN = 60_000L
private const val HOUR = 60 * MIN
private const val DAY = 24 * HOUR

// Moments proposés, dans l'ordre du temps. midnight : minuit d'aujourd'hui (début du jour).
internal fun moments(now: Long, midnight: Long): List<Int> = listOfNotNull(
    M_NOW, M_TONIGHT.takeIf { now < midnight + 21 * HOUR + 30 * MIN }, M_TOMORROW_NIGHT
)

// Premier programme montré pour ce moment (index dans la liste, qui commence au programme en cours) ; -1 : rien dans le guide.
// Soir : le plus long qui commence entre 19:45 et 21:30 ; sinon celui qui passe à 20:45.
internal fun momentTop(progs: List<LongRange>, moment: Int, now: Long, midnight: Long): Int {
    fun evening(day: Long): Int {
        val a = day + 19 * HOUR + 45 * MIN; val b = day + 21 * HOUR + 30 * MIN; val t = day + 20 * HOUR + 45 * MIN
        val main = progs.indices.filter { progs[it].first in a..b && progs[it].last > now }.maxByOrNull { progs[it].last - progs[it].first }
        return main ?: progs.indexOfFirst { it.first <= t && it.last > t }.takeIf { it >= 0 } ?: progs.indexOfFirst { it.first in t..(day + DAY) }
    }
    return when (moment) {
        M_TONIGHT -> evening(midnight)
        M_TOMORROW_NIGHT -> evening(midnight + DAY)
        else -> if (progs.isEmpty()) -1 else 0
    }
}

// Les programmes sous l'image : ceux d'après, à partir de l'heure from (0 : tout de suite après l'image). Renvoie leurs index.
internal fun nextRows(starts: List<Long>, base: Int, from: Long, n: Int): List<Int> =
    if (base < 0) emptyList() else (base + 1 until starts.size).filter { starts[it] >= from }.take(n)

private fun midnightOf(t: Long): Long = Calendar.getInstance().run {
    timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0); timeInMillis
}

// Passage d'une présentation du guide à l'autre : la sélection reste sur le bouton, la chaîne et la catégorie sont gardées.
object GuideSwitch {
    var on = false
    fun go(ctx: android.content.Context, cat: String, ch: Int) {
        GuideState.kCat = cat; GuideState.kCh = ch; GuideState.kProg = 0L; GuideState.kH = 0
        on = true
        Th.setVguide(ctx, !Th.vguide)
    }
}

// Bouton rond à côté du titre : montre la présentation où il mène (colonnes ou lignes).
@Composable
fun GuideSwitchIcon(focused: Boolean, modifier: Modifier = Modifier) {
    val ink = if (focused) pillInk() else Th.text.copy(alpha = 0.85f)
    val toCols = !Th.vguide
    Box(
        modifier.size(32.dp).clip(Round)
            .then(if (focused) Modifier.background(pillFill()).cloth(true).glassFrame(Round, width = 2.dp) else Modifier.glass(Round, 0f)),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.size(15.dp).drawBehind {
            val sw = 1.5.dp.toPx()
            val a = size.width * 0.22f; val gap = (size.width - 3 * a) / 2f
            for (k in 0..2) {
                val o = k * (a + gap)
                drawRoundRect(
                    ink, if (toCols) Offset(o, 0f) else Offset(0f, o), if (toCols) Size(a, size.height) else Size(size.width, a),
                    cornerR(1.dp.toPx()), style = Stroke(sw)
                )
            }
        })
    }
}

private const val V_COLS = 5       // chaînes à l'écran
private const val V_ROWS = 4       // programmes sous l'image (cinq : les titres sur deux lignes touchaient les bords)
private const val Z_BAR = 0
private const val Z_MOM = 1
private const val Z_GRID = 2

// Guide vertical : les chaînes côte à côte, leurs programmes de haut en bas (le premier avec son image).
// La rangée d'images (en cours, ce soir ou demain soir) est l'essentiel et reste fixe ; dessous, la suite de chaque chaîne, indépendante.
// Haut : moments (en cours, ce soir, demain soir) puis catégories ; Gauche sur la première chaîne : menu ; OK : comme la grille ; ≡ / Info : détails.
@Composable
fun VGuide(
    chans: List<Channel>, epg: Epg, current: Channel?, recs: List<Rec>, remOn: Boolean,
    onPlay: (Channel) -> Unit, onDvr: (Channel, Prog, String) -> Unit, onEdit: (Channel) -> Unit, onEditCat: (String) -> Unit,
    editing: Boolean, country: String, countryName: String, onCountry: () -> Unit,
    backDirect: Boolean, onVod: (LiveHit) -> Unit, onBack: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30000); nowMs = System.currentTimeMillis() } }
    val minute = nowMs / MIN
    val midnight = midnightOf(nowMs)

    // Mêmes règles que la grille : retrouvé tel quel au retour de Recherche / Réglages / VOD, sinon sur la chaîne en cours.
    val switched = remember { GuideSwitch.on }
    val kept = remember {
        (switched || (GuideState.keep && (GuideState.fromVod || (RailNav.back.isNotEmpty() && RailNav.back != "guide"))))
            .also { GuideState.keep = false; GuideState.fromVod = false }
    }
    var cat by remember {
        mutableStateOf(
            if (kept) GuideState.kCat
            else GuideState.cat.takeIf { c -> c.isEmpty() || chans.any { Favs.isIn(it, c) && it.id == current?.id } } ?: ""
        )
    }
    val played = remember { booleanArrayOf(false) }
    val play: (Channel) -> Unit = { ch -> GuideState.cat = cat; played[0] = true; FavZap.on = cat == Favs.CAT; onPlay(ch) }
    val favIds = Favs.ids
    val cats = remember(chans, favIds) { Favs.cats(chans, chans.map { it.cat }.distinct()) }
    val lockTags = Lock.tags(country, cats)
    var want by remember { mutableStateOf("") }
    if (cat.isNotEmpty() && cat !in cats) cat = ""
    fun listFor(c: String) = if (c.isEmpty()) chans else Favs.inCat(chans, c)
    val rows = remember(chans, cat, favIds) { listFor(cat) }

    // Programmes de chaque chaîne à partir de maintenant (gardés une minute).
    val cache = remember(epg, minute) { HashMap<String, List<Prog>>() }
    fun progsOf(c: Channel): List<Prog> = cache.getOrPut(c.epgId) { mergeShorts((epg.progs[c.epgId] ?: emptyList()).filter { it.stop > nowMs }) }
    val moms = moments(nowMs, midnight)
    var moment by remember { mutableStateOf(if (kept && !switched) VGuideKeep.moment else M_NOW) }
    if (moment !in moms) moment = M_NOW
    // En haut, les images du moment choisi, alignées ; elles ne bougent que si on change de moment.
    // Dessous, chaque chaîne vit sa vie : seule la colonne où l'on est défile (skipAt : heure du premier programme montré sous l'image ; 0 = la suite).
    fun baseTop(c: Channel): Int = momentTop(progsOf(c).map { it.start..it.stop }, moment, nowMs, midnight)
    fun topOf(c: Channel): Prog? = progsOf(c).getOrNull(baseTop(c))
    fun restOf(c: Channel, from: Long): List<Prog> = progsOf(c).let { l -> nextRows(l.map { it.start }, baseTop(c), from, V_ROWS).map { l[it] } }

    // Chaîne choisie (par son id ; disparue : sa voisine) ; programme choisi : son heure de début (0 = l'image du haut).
    var selId by remember {
        val id = if (kept) GuideState.kCh else current?.id
        mutableStateOf(rows.firstOrNull { it.id == id }?.id ?: rows.firstOrNull { it.id == current?.id }?.id ?: rows.firstOrNull()?.id ?: Int.MIN_VALUE)
    }
    var selAt by remember { mutableStateOf(if (kept) GuideState.kProg else 0L) }
    var skipAt by remember { mutableStateOf(if (kept && !switched) VGuideKeep.skip else 0L) }
    val prev = remember { arrayOf(rows) }
    var selIdx = rows.indexOfFirst { it.id == selId }
    if (selIdx < 0 && rows.isNotEmpty()) {
        val old = prev[0]; val pi = old.indexOfFirst { it.id == selId }
        val ids = rows.map { it.id }.toHashSet()
        val nb = if (pi >= 0) (old.drop(pi + 1).firstOrNull { it.id in ids } ?: old.take(pi).lastOrNull { it.id in ids }) else null
        selId = nb?.id ?: rows.first().id
        selAt = 0L; skipAt = 0L
        selIdx = rows.indexOfFirst { it.id == selId }.coerceAtLeast(0)
    }
    if (selIdx >= 0) prev[0] = rows
    val selCh = rows.getOrNull(selIdx)
    val selRest = selCh?.let { restOf(it, skipAt) }.orEmpty()
    // 0 : l'image ; 1, 2… : les lignes dessous. Programme passé entre-temps : la ligne qui a pris sa place.
    val selRow = if (selAt == 0L) 0 else selRest.indexOfFirst { it.start >= selAt } + 1
    val selP = if (selRow == 0) selCh?.let { topOf(it) } else selRest[selRow - 1]

    DisposableEffect(Unit) {
        onDispose {
            if (!GuideSwitch.on) {
                GuideState.keep = !played[0]
                GuideState.kCat = cat; GuideState.kCh = selId; GuideState.kProg = if (selRow == 0) 0L else selAt; GuideState.kH = 0
                GuideState.kIdx = (selIdx - 3).coerceAtLeast(0); GuideState.kOff = 0
                VGuideKeep.moment = moment; VGuideKeep.skip = skipAt
            }
        }
    }

    // ----- Barre du haut : bouton (-1), [pays], tout, catégories -----
    val chips = remember(cats, lockTags, countryName) { (if (countryName.isNotEmpty()) listOf("#co") else emptyList()) + listOf("") + cats + lockTags }
    var zone by remember { mutableStateOf(if (switched) Z_BAR else Z_GRID) }
    var chip by remember { mutableStateOf(if (switched) -1 else 0) }
    fun startOf(c: String): Int = listFor(c).let { l -> if (l.any { it.id == current?.id }) current!!.id else l.firstOrNull()?.id ?: Int.MIN_VALUE }
    fun openCat(c: String) { if (c != cat) { cat = c; selId = startOf(c); selAt = 0L; skipAt = 0L } }
    LaunchedEffect(want, cats) { if (want.isNotEmpty() && want in cats) { openCat(want); chip = chips.indexOf(want).coerceAtLeast(0); want = "" } }
    LaunchedEffect(chip, zone) {
        if (zone != Z_BAR) return@LaunchedEffect
        val c = chips.getOrNull(chip) ?: return@LaunchedEffect
        if (c == "#co" || c == cat || isLocked(c)) return@LaunchedEffect
        delay(300)
        openCat(c)
    }
    val cs = rememberLazyListState()
    val chipBar = remember { BarGlide() }
    LaunchedEffect(chip, zone) {
        if (zone != Z_BAR || chip < 0) return@LaunchedEffect
        val li = cs.layoutInfo
        val it0 = li.visibleItemsInfo.firstOrNull { it.index == chip }
        if (chips.getOrNull(chip) == cat && it0 != null && it0.offset >= li.viewportStartOffset && it0.offset + it0.size <= li.viewportEndOffset) return@LaunchedEffect
        chipBar.run(this, cs, (chip - 2).coerceAtLeast(0))
    }
    var momAt by remember { mutableStateOf(moment) }     // moment sous la sélection (ouvert après la même petite pause)
    fun toMoments() { momAt = moment; zone = Z_MOM }
    fun openMoment(m: Int) { if (m != moment) { moment = m; selAt = 0L; skipAt = 0L } }
    LaunchedEffect(momAt, zone) { if (zone == Z_MOM && momAt != moment) { delay(300); openMoment(momAt) } }

    // ----- Colonnes : la chaîne choisie garde toujours une voisine visible de chaque côté -----
    var colPx by remember { mutableStateOf(0) }
    val firstCol = remember { intArrayOf((selIdx - 2).coerceIn(0, (rows.size - V_COLS).coerceAtLeast(0))) }
    val col0 = run {
        val max = (rows.size - V_COLS).coerceAtLeast(0)
        var f = firstCol[0]
        if (selIdx > f + V_COLS - 2) f = selIdx - V_COLS + 2
        if (selIdx < f + 1) f = selIdx - 1
        f.coerceIn(0, max).also { firstCol[0] = it }
    }
    val ls = rememberLazyListState(initialFirstVisibleItemIndex = col0)
    val clock = remember { longArrayOf(0L) }
    LaunchedEffect(col0, rows, colPx) {
        if (colPx <= 0) return@LaunchedEffect
        fun left() = (col0 - ls.firstVisibleItemIndex) * colPx.toFloat() - ls.firstVisibleItemScrollOffset
        if (kotlin.math.abs(left()) > colPx * 4f) { ls.scrollToItem(col0); return@LaunchedEffect }
        // Glissement continu, même touche maintenue (sans repartir de zéro à chaque chaîne).
        ls.scroll {
            while (true) {
                val t = withFrameNanos { it }
                val gap = (t - clock[0]) / 1_000_000f
                clock[0] = t
                val d = left()
                if (kotlin.math.abs(d) < 1f) break
                val c = scrollBy(rollStep(d, rollPart(gap)))
                if (c == 0f) break
            }
        }
    }
    // Images prêtes d'avance : la rangée du haut (un peu plus loin aussi), puis celles des autres moments pour les chaînes à l'écran.
    LaunchedEffect(col0, moment, rows) {
        delay(120)
        val near = rows.drop(col0).take(V_COLS + 3) + rows.take(col0).takeLast(2)
        val other = moms.filter { it != moment }.flatMap { m -> rows.drop(col0).take(V_COLS).mapNotNull { c -> progsOf(c).let { l -> l.getOrNull(momentTop(l.map { it.start..it.stop }, m, nowMs, midnight)) } } }
        PicPrefetch.run(ctx, (near.mapNotNull { topOf(it) } + other).map { it.icon }.filter { it.isNotBlank() }.distinct())
    }

    // ----- Menus, comme la grille -----
    var dvrFor by remember { mutableStateOf<Pair<Channel, Prog>?>(null) }
    var liveVodFor by remember { mutableStateOf<Triple<Channel, Prog, LiveHit>?>(null) }
    var toast by remember { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(toast) { if (toast != null) { delay(2200); toast = null } }
    var infoFor by remember { mutableStateOf<Pair<Channel, Prog>?>(null) }
    val infoSt = rememberScrollState()
    LaunchedEffect(infoFor) { if (infoFor != null) infoSt.scrollTo(0) }
    fun around(c: Channel): List<Prog>? = epg.progs[c.epgId]
    // Programme en cours aussi dans le VOD : recherche complète après un court arrêt (comme la grille).
    var hit by remember { mutableStateOf<Pair<Long, LiveHit>?>(null) }
    LaunchedEffect(selCh?.id, selP?.start, LiveVod.ready) {
        hit = null
        val c = selCh ?: return@LaunchedEffect
        val p = selP ?: return@LaunchedEffect
        if (p.start > System.currentTimeMillis() || p.title.isBlank()) return@LaunchedEffect
        delay(300)
        val h = try { LiveVod.find(ctx, p, around(c)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; null }
        if (h != null) hit = p.start to h
    }

    // ----- Sélection et touches -----
    val rootFr = remember { FocusRequester() }
    var rootF by remember { mutableStateOf(false) }
    val busy = editing || dvrFor != null || liveVodFor != null || Lock.ask != null
    val busyNow by rememberUpdatedState(busy)
    LaunchedEffect(busy) {
        if (busy) return@LaunchedEffect
        GuideSwitch.on = false
        // Retour de Recherche / Réglages : le menu s'ouvre sur leur icône, on ne lui prend pas la sélection.
        if (RailNav.back.isNotEmpty() && RailNav.back != "guide") return@LaunchedEffect
        delay(60)
        for (k in 0 until 12) {
            if (RailNav.hasFocus && k > 6) break
            try { rootFr.requestFocus() } catch (e: Exception) { }
            if (rootF) break
            delay(60)
        }
    }
    DisposableEffect(Unit) {
        val f = { try { rootFr.requestFocus(); true } catch (e: Exception) { false } }
        RailNav.returnFocus = f
        onDispose { if (RailNav.returnFocus === f) RailNav.returnFocus = null }
    }
    fun toBar() { chip = chips.indexOf(cat).coerceAtLeast(0); zone = Z_BAR }
    BackHandler(enabled = !busy) {
        if (infoFor != null) infoFor = null
        else if (zone != Z_BAR) toBar()
        else if (backDirect) onBack() else RailNav.focusMenu?.invoke() ?: onBack()
    }
    val okFired = remember { booleanArrayOf(true) }
    fun act(c: Channel, p: Prog?) {
        if (p == null) { play(c); return }
        val live = p.start <= nowMs && nowMs < p.stop
        if (p.start > nowMs) { dvrFor = Pair(c, p); return }
        val lh = if (live) hit?.takeIf { it.first == p.start }?.second ?: LiveVod.quick(p, around(c)) else null
        if (lh != null) liveVodFor = Triple(c, p, lh) else play(c)
    }
    // Droite / Gauche : la chaîne voisine, à la même hauteur (d'image en image, de ligne en ligne).
    fun side(d: Int) {
        val n = rows.getOrNull(selIdx + d) ?: return
        val to = if (selRow == 0) null else restOf(n, 0L).let { it.getOrNull(selRow - 1) ?: it.lastOrNull() }
        selId = n.id
        selAt = to?.start ?: 0L
        skipAt = 0L
    }
    // Bas / Haut : le long de la chaîne. Au bout, ses lignes défilent sous l'image, qui reste en place.
    fun vert(d: Int, first: Boolean) {
        val c = selCh ?: return
        val all = progsOf(c)
        val base = baseTop(c)
        if (d > 0) {
            if (selRow == 0) { selAt = (selRest.firstOrNull() ?: return).start; return }
            val next = all.drop(base + 1).firstOrNull { it.start > selP!!.start } ?: return
            if (selRow == V_ROWS) skipAt = selRest[1].start
            selAt = next.start
            return
        }
        if (selRow == 0) { if (first) toMoments(); return }
        val back = all.withIndex().lastOrNull { (i, p) -> i > base && p.start < selP!!.start }
        if (back == null) { selAt = 0L; skipAt = 0L; return }
        if (selRow == 1) skipAt = if (back.index == base + 1) 0L else back.value.start
        selAt = back.value.start
    }

    Box(Modifier.fillMaxSize().background(Th.night(0xE6))) {
        val railPush by androidx.compose.animation.core.animateDpAsState(if (RailNav.open.value) RAIL_OPEN - RAIL_W else 0.dp, label = "vguidePush")
        Column(
            Modifier.fillMaxSize().padding(start = RAIL_W).graphicsLayer { translationX = railPush.toPx() }
                .onPreviewKeyEvent { ev ->
                    if (busyNow) return@onPreviewKeyEvent false
                    val k = ev.key
                    val down = ev.type == KeyEventType.KeyDown
                    val rc = ev.nativeKeyEvent.repeatCount
                    val isOk = k == Key.DirectionCenter || k == Key.Enter || k == Key.NumPadEnter
                    val info = k == Key.Menu || k == Key.Info
                    if (infoFor != null) return@onPreviewKeyEvent when {
                        k == Key.Back || k == Key.Escape -> false
                        info -> { if (down && rc == 0) infoFor = null; true }
                        k == Key.DirectionUp || k == Key.DirectionDown -> {
                            if (down) {
                                val step = with(density) { 76.dp.roundToPx() } * (if (k == Key.DirectionDown) 1 else -1)
                                scope.launch { infoSt.animateScrollTo((infoSt.value + step).coerceIn(0, infoSt.maxValue)) }
                            }
                            true
                        }
                        isOk -> { if (!down) infoFor = null; true }
                        else -> true
                    }
                    when {
                        info -> { if (down && rc == 0 && zone == Z_GRID && selCh != null && selP != null) infoFor = selCh to selP; true }
                        isOk && zone == Z_GRID -> {
                            val c = selCh; val p = selP
                            if (c == null) true else okLong(ev, okFired, { act(c, p) }, { PicFind.forMenu = p?.title; onEdit(c) })
                        }
                        isOk && zone == Z_MOM -> okLong(ev, okFired, { openMoment(momAt); zone = Z_GRID }, { })
                        isOk -> {
                            val c = chips.getOrNull(chip)
                            if (chip < 0) okLong(ev, okFired, { GuideSwitch.go(ctx, cat, selId) }, { })
                            else if (c == null) true
                            else if (c == "#co") okLong(ev, okFired, { onCountry() }, { })
                            else if (isLocked(c)) okLong(ev, okFired, { Lock.gate(true) { want = c.drop(1) } }, { })
                            else okLong(ev, okFired, { openCat(c) }, { if (c.isNotEmpty() && c != Favs.CAT) onEditCat(c) })
                        }
                        !down -> false
                        k == Key.DirectionLeft -> {
                            when (zone) {
                                Z_GRID -> if (selIdx > 0) side(-1) else if (rc == 0) RailNav.focusMenu?.invoke()
                                Z_MOM -> { val i = moms.indexOf(momAt); if (i > 0) momAt = moms[i - 1] else if (rc == 0) RailNav.focusMenu?.invoke() }
                                else -> if (chip >= 0) chip-- else if (rc == 0) RailNav.focusMenu?.invoke()
                            }
                            true
                        }
                        k == Key.DirectionRight -> {
                            when (zone) {
                                Z_GRID -> side(1)
                                Z_MOM -> { val i = moms.indexOf(momAt); if (i in 0 until moms.lastIndex) momAt = moms[i + 1] }
                                else -> if (chip < chips.lastIndex) chip++
                            }
                            true
                        }
                        k == Key.DirectionDown -> {
                            when (zone) {
                                Z_GRID -> vert(1, true)
                                Z_MOM -> if (rc == 0) { openMoment(momAt); zone = Z_GRID }
                                else -> if (rc == 0) {
                                    val c = chips.getOrNull(chip)
                                    if (c != null && c != "#co" && !isLocked(c)) openCat(c)
                                    toMoments()
                                }
                            }
                            true
                        }
                        k == Key.DirectionUp -> {
                            when (zone) {
                                // Touche maintenue : on s'arrête en haut de la colonne.
                                Z_GRID -> vert(-1, rc == 0)
                                Z_MOM -> if (rc == 0) toBar()
                                else -> Unit
                            }
                            true
                        }
                        else -> false
                    }
                }
                .focusRequester(rootFr).onFocusChanged { rootF = it.isFocused }.focusable()
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                PillTitle("Guide", nowMs)
                Spacer(Modifier.width(16.dp))
                GuideSwitchIcon(rootF && zone == Z_BAR && chip < 0)
                Spacer(Modifier.width(10.dp))
                PillBar(Modifier.weight(1f), fadeStart = cs.canScrollBackward, fadeEnd = cs.canScrollForward) {
                    LazyRow(
                        state = cs, userScrollEnabled = false, modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(start = 4.dp, end = 30.dp), verticalAlignment = Alignment.CenterVertically
                    ) {
                        itemsIndexed(chips) { i, c ->
                            val f = rootF && zone == Z_BAR && i == chip
                            Row(Modifier.padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (c == "#co") { PillTab(countryName, false, f, globe = true); PillDivider() }
                                else PillTab(
                                    if (isLocked(c)) c.drop(1) else if (c.isEmpty()) tr("All") else catName(c), cat == c, f, active = zone == Z_BAR,
                                    leading = if (isLocked(c)) ({ LockIcon(if (f) pillInk() else Th.text.copy(alpha = 0.72f), Modifier.size(13.dp)) }) else null
                                )
                            }
                        }
                    }
                }
            }
            // Moments, au milieu.
            Row(Modifier.fillMaxWidth().height(28.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                for (m in moms) {
                    val f = rootF && zone == Z_MOM && m == momAt
                    val on = m == moment
                    Box(
                        Modifier.padding(horizontal = 3.dp).clip(RoundedCornerShape(12.dp))
                            .then(if (f) Modifier.background(pillFill()).cloth(true).glassFrame(RoundedCornerShape(12.dp), width = 2.dp) else Modifier)
                            .padding(horizontal = 13.dp, vertical = 2.dp)
                    ) {
                        Text(
                            tr(when (m) { M_TONIGHT -> "Tonight"; M_TOMORROW_NIGHT -> "Tomorrow evening"; else -> "Right now" }),
                            color = if (f) pillInk() else if (on) Th.time else Th.sub, fontSize = 14.sp, lineHeight = 17.sp,
                            fontWeight = if (on || f) FontWeight.Bold else FontWeight.Medium, maxLines = 1, softWrap = false
                        )
                    }
                }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 8.dp)) {
                val px = constraints.maxWidth / V_COLS
                SideEffect { if (colPx != px) colPx = px }
                val w = with(density) { px.toDp() }
                val h = maxHeight
                if (rows.isEmpty()) Text(tr("Nothing here yet."), color = Th.sub, fontSize = 15.sp, modifier = Modifier.align(Alignment.Center))
                LazyRow(state = ls, userScrollEnabled = false, modifier = Modifier.width(w * V_COLS).fillMaxHeight()) {
                    itemsIndexed(rows, key = { _, c -> c.id }) { i, c ->
                        VColumn(moment, (i - col0).coerceIn(0, V_COLS), c, topOf(c), if (i == selIdx) selRest else restOf(c, 0L), if (rootF && zone == Z_GRID && i == selIdx) selRow else -1, c.id == current?.id, recs, nowMs, w, h)
                    }
                }
            }
        }
        SideRail("guide")
        val last = remember { arrayOfNulls<Pair<Channel, Prog>>(1) }
        infoFor?.let { last[0] = it }
        androidx.compose.animation.AnimatedVisibility(
            visible = infoFor != null, modifier = Modifier.fillMaxSize(),
            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(150)),
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(150))
        ) { last[0]?.let { InfoCard(it.first, it.second, nowMs, infoSt) } }
    }
    toast?.let { tt ->
        androidx.compose.ui.window.Popup(alignment = Alignment.TopCenter, offset = androidx.compose.ui.unit.IntOffset(0, with(density) { 120.dp.roundToPx() })) {
            Column(Modifier.clip(RoundedCornerShape(6.dp)).background(Th.dusk(Color(0xE6262626))).padding(horizontal = 28.dp, vertical = 16.dp)) {
                Text(tt.first, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Medium)
                Text(tt.second, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
    liveVodFor?.let { lv ->
        PanelDialog(own(lv.second.title), { liveVodFor = null }) {
            item { PItem("Watch channel", "Live on ${niceName(lv.first.name)}", { liveVodFor = null; play(lv.first) }, autoFocus = true) }
            item { PItem("Watch in your VOD", "From the start", { liveVodFor = null; GuideState.cat = cat; LiveVod.epHint = LiveVod.hintOf(lv.second); onVod(lv.third) }) }
        }
    }
    dvrFor?.let { d ->
        val dHit by produceState<LiveHit?>(null, d.second.title, d.second.start, LiveVod.ready) {
            value = try { LiveVod.find(ctx, d.second, around(d.first)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; null }
        }
        DvrMenu(
            d.first, d.second, recs, remOn, nowMs, onDvr,
            onWatch = { dvrFor = null; play(d.first) }, onClose = { dvrFor = null },
            onDone = { msg -> toast = Pair(msg, d.second.title) },
            onVod = dHit?.let { h -> { LiveVod.epHint = LiveVod.hintOf(d.second); dvrFor = null; GuideState.cat = cat; onVod(h) } }
        )
    }
}

// Moment ouvert, gardé avec le reste quand on revient de Recherche / Réglages.
private object VGuideKeep { var moment = M_NOW; var skip = 0L }

// Une chaîne : logo (rien derrière), programme du moment avec son image, puis les suivants, chacun sur sa tuile.
// sel : 0 = l'image, 1, 2… = les lignes, -1 = la sélection est ailleurs.
@Composable
private fun VColumn(moment: Int, place: Int, c: Channel, pNow: Prog?, restNow: List<Prog>, sel: Int, playing: Boolean, recs: List<Rec>, nowMs: Long, w: androidx.compose.ui.unit.Dp, h: androidx.compose.ui.unit.Dp) {
    val ctx = LocalContext.current
    val picW = w - 16.dp
    val picH = picW * 9f / 16f + 4.dp
    val rowH = (h - 38.dp - picH) / (V_ROWS + 1)
    // Autre moment : l'image se retourne, une colonne après l'autre (Turn.kt), le nouveau moment est au dos ; les textes changent en fondu.
    val seen = remember { VSeen(moment, pNow, restNow) }
    val from = remember(moment) { if (seen.moment == moment) null else VSeen(seen.moment, seen.p, seen.rest) }
    val turn = remember(moment) { androidx.compose.animation.core.Animatable(if (from == null) 1f else 0f) }
    LaunchedEffect(turn) { if (from != null) turn.animateTo(1f, androidx.compose.animation.core.tween(TURN_MS, delayMillis = place * TURN_STEP, easing = androidx.compose.animation.core.LinearEasing)) }
    SideEffect { seen.moment = moment; seen.p = pNow; seen.rest = restNow }
    val half by remember(turn) { derivedStateOf { turn.value > 0.5f } }
    val turning by remember(turn) { derivedStateOf { turn.value < 1f } }
    val p = if (half || from == null) pNow else from.p
    val rest = if (half || from == null) restNow else from.rest
    // Programme suivant dans le même moment : le haut de la colonne arrive en fondu.
    val fresh = remember { booleanArrayOf(true) }
    val fade = remember(p?.start, p?.title) { androidx.compose.animation.core.Animatable(if (fresh[0]) 1f else 0.15f).also { fresh[0] = false } }
    LaunchedEffect(fade) { fade.animateTo(1f, androidx.compose.animation.core.tween(240)) }
    fun words() = if (turning) (kotlin.math.abs(turn.value - 0.5f) * 3f).coerceIn(0f, 1f) else fade.value
    // Lignes qui défilent sous l'image : elles glissent d'un cran (touche maintenue : sans glissement, il repartirait de zéro à chaque fois).
    val head = rest.firstOrNull()?.start ?: 0L
    val last = remember { longArrayOf(-1L, 0L, -1L) }
    val move = remember(head) {
        val t = System.currentTimeMillis()
        val v = if (last[0] < 0L || last[0] == head || last[2] != (p?.start ?: 0L) || sel < 1 || t - last[1] < 170L) 0f else if (head > last[0]) 1f else -1f
        last[0] = head; last[1] = t; last[2] = p?.start ?: 0L
        androidx.compose.animation.core.Animatable(v)
    }
    LaunchedEffect(move) { move.animateTo(0f, androidx.compose.animation.core.tween(150)) }
    Column(Modifier.width(w).fillMaxHeight().padding(horizontal = 4.dp)) {
        Row(Modifier.fillMaxWidth().height(38.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            if (c.icon.isNotBlank()) EvenLogo(c.icon, c.invert, 76.dp, 36.dp, ax = 0.5f, ay = 0.5f)
            else Text(niceName(c.name), color = Th.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // Chaîne en cours de lecture : les 3 petites barres.
            if (playing) { Spacer(Modifier.width(8.dp)); EqBars() }
        }
        // ----- L'image -----
        val on = sel == 0
        val full = on && Th.solidFocus
        val sh = RoundedCornerShape(10.dp, c.id and 0xFFF)
        Box(
            Modifier.fillMaxWidth().height(rowH + picH).padding(vertical = 1.5.dp).clip(sh)
                .background(if (full) Th.focusBg else if (Th.atelier) (if (on) Color(0xFF1B1713) else Color(0xF5000000)) else if (on) Th.w(0x26) else Th.w(0x12))
                .then(if (on) Modifier.glassFrame(sh, width = 2.5.dp) else if (Th.atelier) Modifier.pencilEdge(sh, 1f) else Modifier)
        ) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp).fillMaxWidth().height(picH - 4.dp)) {
                    if (turning && from != null) VPic(c, from.p, full, nowMs, Modifier.graphicsLayer { turnFace(turn.value, false) })
                    VPic(c, pNow, full, nowMs, Modifier.graphicsLayer { if (turning) turnFace(turn.value, true) else alpha = fade.value })
                }
                Box(Modifier.graphicsLayer { alpha = words() }) {
                    if (p == null) Text(tr("No guide information"), color = if (full) Th.focusSub else Th.sub, fontSize = 13.sp, maxLines = 2, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                    else VText(c, p, true, full, recs, nowMs)
                }
            }
        }
        // ----- La suite -----
        Column(Modifier.fillMaxWidth().weight(1f).clipToBounds().graphicsLayer { alpha = words() }) {
            Column(Modifier.graphicsLayer { translationY = move.value * rowH.toPx() }) {
                rest.forEachIndexed { k, q ->
                    val f = sel == k + 1
                    val fl = f && Th.solidFocus
                    val rs = RoundedCornerShape(8.dp, (q.start / 60000L % 997L).toInt())
                    Box(
                        Modifier.fillMaxWidth().height(rowH).padding(vertical = 1.5.dp).then(
                            if (Th.atelier) Modifier.artTile(rs, false, f)
                            else Modifier.clip(rs).background(if (fl) Th.focusBg else if (f) Th.w(0x26) else Th.w(0x12)).then(if (f) Modifier.glassFrame(rs, width = 2.dp) else Modifier)
                        )
                    ) { VText(c, q, false, fl, recs, nowMs) }
                }
            }
        }
    }
}

// Ce que la colonne montrait avant le changement de moment.
private class VSeen(var moment: Int, var p: Prog?, var rest: List<Prog>)

// L'image d'un programme et son avancement.
@Composable
private fun VPic(c: Channel, p: Prog?, full: Boolean, nowMs: Long, modifier: Modifier) {
    val ctx = LocalContext.current
    Box(modifier.fillMaxSize().clip(RoundedCornerShape(7.dp)).background(Th.cardBg)) {
        val alt: @Composable () -> Unit = { ArtBg(logo = c.icon, cat = p?.cat.orEmpty(), title = p?.title.orEmpty()) }
        val pic = p?.icon.orEmpty()
        if (pic.isBlank()) alt()
        else androidx.compose.runtime.key(pic) {
            val rq = remember { coil.request.ImageRequest.Builder(ctx).data(pic).size(320, 180).precision(coil.size.Precision.INEXACT).build() }
            ProgPic(rq, Modifier.fillMaxSize()) { alt() }
        }
        if (p != null && p.start <= nowMs) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(if (full) 4.dp else 3.dp).background(if (full) Th.focusBg else Color(0x66000000)).background(if (full) Color(0x33000000) else Color.Transparent)) {
            // Sélection en bloc plein (Neon, Noir et blanc) : barre noire dessus, comme sur les cartes.
            Box(Modifier.fillMaxHeight().fillMaxWidth(fracOf(p, nowMs)).background(if (full) Th.focusText else Th.selPic))
        }
    }
}

// Durée courte : « 1 h 43 » (avec « min » au bout, elle était coupée à côté de « Depuis 1 h 29 »).
internal fun vDur(ms: Long): String { val m = (ms / 60000L).coerceAtLeast(0L); return if (m < 60) "$m min" else if (m % 60 == 0L) "${m / 60} h" else "${m / 60} h ${"%02d".format(m % 60)}" }

// Heure et durée (le genre manque sur beaucoup de chaînes : il reste dans Info), puis le titre sur deux lignes au plus.
@Composable
private fun VText(c: Channel, p: Prog, top: Boolean, full: Boolean, recs: List<Rec>, nowMs: Long) {
    Column(Modifier.fillMaxWidth().padding(start = 9.dp, end = 9.dp, top = if (top) 5.dp else 7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Tout en haut, un autre jour (après la nuit) : le jour devant l'heure.
            val far = top && p.start >= midnightOf(nowMs) + DAY + 5 * HOUR
            Text(
                if (p.start <= nowMs) tr("Started " + own(vDur(nowMs - p.start)) + " ago") else if (far) "${dayLabel(p.start, nowMs)} ${hm(p.start)}" else hm(p.start),
                color = if (full) Th.focusText else Th.time, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false
            )
            Text(
                "  " + vDur(p.stop - p.start), color = if (full) Th.focusSub else Th.sub, fontSize = 11.sp, lineHeight = 14.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
            )
            val id = "${c.id}_${p.start}"
            if (recs.any { it.id == id + "_rec" && (it.state == "scheduled" || it.state == "recording") }) RecMark(c.id, p, Modifier.padding(start = 6.dp), onLight = full)
            if (recs.any { it.id == id + "_rem" && it.state == "scheduled" }) UpMark(if (full) Th.focusText else Th.sel, Modifier.padding(start = 6.dp))
        }
        Text(
            p.title, color = if (full) Th.focusText else Th.text, fontSize = 13.sp, lineHeight = 15.sp,
            fontWeight = if (top) FontWeight.Bold else FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis
        )
    }
}
