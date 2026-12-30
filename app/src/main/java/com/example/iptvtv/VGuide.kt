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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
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

// Les trois rangées : en cours, ensuite, première partie de soirée.
internal const val R_NOW = 0
internal const val R_NEXT = 1
internal const val R_PRIME = 2
internal const val V_ROWS = 3

// Soirée montrée par la troisième rangée. À partir de 21 h, celle de ce soir est déjà « en cours » ou « ensuite » : place à celle de demain.
internal fun primeMoment(now: Long, midnight: Long): Int = if (now < midnight + 21 * HOUR) M_TONIGHT else M_TOMORROW_NIGHT

// Programme d'une chaîne pour une rangée (index dans sa liste) ; -1 : rien dans le guide.
internal fun rowTop(progs: List<LongRange>, row: Int, now: Long, midnight: Long): Int = when (row) {
    R_NOW -> progs.indexOfFirst { it.first <= now && it.last > now }
    R_NEXT -> progs.indexOfFirst { it.first > now }
    else -> momentTop(progs, primeMoment(now, midnight), now, midnight)
}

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
private val V_LOGO = 34.dp        // hauteur des logos, en tête des colonnes
private val V_SIDE = 22.dp        // noms des rangées, écrits sur le côté
private val V_GAP = 6.dp
private const val V_DIM = 0.18f    // images des rangées « ensuite » et « soirée » : un peu moins de lumière que « en cours »
private const val Z_BAR = 0
private const val Z_GRID = 2

// Guide vertical : les chaînes côte à côte, et trois rangées d'images : en cours, ensuite, première partie de soirée.
// Haut / Bas : le long de la soirée, sur la même chaîne ; Gauche / Droite : la chaîne voisine, même rangée ; Haut depuis la première : catégories ;
// Gauche sur la première chaîne : menu ; OK : comme la grille ; ≡ / Info : détails.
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
    // Les trois programmes de chaque chaîne (gardés une minute aussi).
    val cells = remember(epg, minute) { HashMap<String, List<Prog?>>() }
    fun cellsOf(c: Channel): List<Prog?> = cells.getOrPut(c.epgId) {
        val l = progsOf(c); val t = l.map { it.start..it.stop }
        List(V_ROWS) { l.getOrNull(rowTop(t, it, nowMs, midnight)) }
    }

    // Chaîne choisie (par son id ; disparue : sa voisine) et rangée choisie.
    var selId by remember {
        val id = if (kept) GuideState.kCh else current?.id
        mutableStateOf(rows.firstOrNull { it.id == id }?.id ?: rows.firstOrNull { it.id == current?.id }?.id ?: rows.firstOrNull()?.id ?: Int.MIN_VALUE)
    }
    var row by remember { mutableStateOf(if (kept && !switched) VGuideKeep.row else R_NOW) }
    val prev = remember { arrayOf(rows) }
    var selIdx = rows.indexOfFirst { it.id == selId }
    if (selIdx < 0 && rows.isNotEmpty()) {
        val old = prev[0]; val pi = old.indexOfFirst { it.id == selId }
        val ids = rows.map { it.id }.toHashSet()
        val nb = if (pi >= 0) (old.drop(pi + 1).firstOrNull { it.id in ids } ?: old.take(pi).lastOrNull { it.id in ids }) else null
        selId = nb?.id ?: rows.first().id
        selIdx = rows.indexOfFirst { it.id == selId }.coerceAtLeast(0)
    }
    if (selIdx >= 0) prev[0] = rows
    val selCh = rows.getOrNull(selIdx)
    val selP = selCh?.let { cellsOf(it)[row] }

    DisposableEffect(Unit) {
        onDispose {
            if (!GuideSwitch.on) {
                GuideState.keep = !played[0]
                GuideState.kCat = cat; GuideState.kCh = selId; GuideState.kProg = 0L; GuideState.kH = 0
                GuideState.kIdx = (selIdx - 3).coerceAtLeast(0); GuideState.kOff = 0
                VGuideKeep.row = row
            }
        }
    }

    // ----- Barre du haut : bouton (-1), [pays], tout, catégories -----
    val chips = remember(cats, lockTags, countryName) { (if (countryName.isNotEmpty()) listOf("#co") else emptyList()) + listOf("") + cats + lockTags }
    var zone by remember { mutableStateOf(if (switched) Z_BAR else Z_GRID) }
    var chip by remember { mutableStateOf(if (switched) -1 else 0) }
    fun startOf(c: String): Int = listFor(c).let { l -> if (l.any { it.id == current?.id }) current!!.id else l.firstOrNull()?.id ?: Int.MIN_VALUE }
    fun openCat(c: String) { if (c != cat) { cat = c; selId = startOf(c) } }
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
    val placed = remember { arrayOf<List<Channel>?>(null) }     // liste déjà placée à l'écran
    LaunchedEffect(col0, rows, colPx) {
        if (colPx <= 0) return@LaunchedEffect
        fun left() = (col0 - ls.firstVisibleItemIndex) * colPx.toFloat() - ls.firstVisibleItemScrollOffset
        // Autre catégorie : posé directement sur la chaîne choisie, puis vérifié une fois la nouvelle liste affichée
        // (le glissement pouvait s'arrêter au premier essai : la sélection restait hors de l'écran et rien ne semblait répondre).
        if (placed[0] != rows || kotlin.math.abs(left()) > colPx * 4f) {
            for (k in 0 until 5) {
                ls.scrollToItem(col0)
                withFrameNanos { }
                if (kotlin.math.abs(left()) < colPx / 2f) break
            }
            placed[0] = rows
            return@LaunchedEffect
        }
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
        // Filet : arrêté avant la colonne voulue.
        if (kotlin.math.abs(left()) > colPx / 2f) ls.scrollToItem(col0)
    }
    // Images des trois rangées prêtes d'avance, un peu plus loin que l'écran : en cours d'abord.
    LaunchedEffect(col0, rows, minute / 10) {
        delay(120)
        val near = rows.drop(col0).take(V_COLS + 3) + rows.take(col0).takeLast(2)
        PicPrefetch.run(ctx, (0 until V_ROWS).flatMap { k -> near.mapNotNull { cellsOf(it)[k]?.icon } }.filter { it.isNotBlank() }.distinct())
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
    // Droite / Gauche : la chaîne voisine, sur la même rangée.
    fun side(d: Int) { rows.getOrNull(selIdx + d)?.let { selId = it.id } }
    // Haut / Bas : la rangée voisine, sur la même chaîne. Haut depuis la première : catégories (pas touche maintenue).
    fun vert(d: Int, first: Boolean) {
        if (d > 0) { if (row < V_ROWS - 1) row++ }
        else if (row > 0) row--
        else if (first) toBar()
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
                                else -> if (chip >= 0) chip-- else if (rc == 0) RailNav.focusMenu?.invoke()
                            }
                            true
                        }
                        k == Key.DirectionRight -> {
                            when (zone) {
                                Z_GRID -> side(1)
                                else -> if (chip < chips.lastIndex) chip++
                            }
                            true
                        }
                        k == Key.DirectionDown -> {
                            when (zone) {
                                Z_GRID -> vert(1, true)
                                else -> if (rc == 0) {
                                    val c = chips.getOrNull(chip)
                                    if (c != null && c != "#co" && !isLocked(c)) openCat(c)
                                    zone = Z_GRID
                                }
                            }
                            true
                        }
                        k == Key.DirectionUp -> {
                            when (zone) {
                                // Touche maintenue : on s'arrête à la première rangée.
                                Z_GRID -> vert(-1, rc == 0)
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
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 8.dp)) {
                val px = (constraints.maxWidth - with(density) { (V_SIDE + V_GAP).roundToPx() }) / V_COLS
                SideEffect { if (colPx != px) colPx = px }
                val w = with(density) { px.toDp() }
                val h = maxHeight
                if (rows.isEmpty()) Text(tr("Nothing here yet."), color = Th.sub, fontSize = 15.sp, modifier = Modifier.align(Alignment.Center))
                val cellH = (h - V_LOGO) / V_ROWS
                // Noms des rangées, sur le côté ; celle où l'on est s'allume.
                Column(Modifier.width(V_SIDE).fillMaxHeight().padding(top = V_LOGO)) {
                    val names = listOf(tr("NOW"), tr("NEXT"), tr(if (primeMoment(nowMs, midnight) == M_TONIGHT) "Prime time" else "Tomorrow"))
                    names.forEachIndexed { k, t -> RowName(t, rootF && zone == Z_GRID && k == row, k, cellH) }
                }
                LazyRow(state = ls, userScrollEnabled = false, modifier = Modifier.padding(start = V_SIDE + V_GAP).width(w * V_COLS).fillMaxHeight()) {
                    itemsIndexed(rows, key = { _, c -> c.id }) { i, c ->
                        VColumn(c, cellsOf(c), if (rootF && zone == Z_GRID && i == selIdx) row else -1, c.id == current?.id, recs, nowMs, w, cellH)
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

// Rangée gardée avec le reste quand on revient de Recherche / Réglages.
private object VGuideKeep { var row = R_NOW }

// Nom d'une rangée, écrit de bas en haut.
@Composable
private fun RowName(t: String, on: Boolean, k: Int, h: androidx.compose.ui.unit.Dp) {
    val sh = RoundedCornerShape(8.dp, k + 31)
    Box(
        Modifier.fillMaxWidth().height(h).padding(vertical = 1.5.dp).then(
            if (Th.atelier) Modifier.artTile(sh, false, on)
            else Modifier.clip(sh).background(if (on) pillFill() else if (k == R_NOW) Th.w(0x26) else Th.w(0x0D))
        ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            t.uppercase(Lang.loc), color = if (on) (if (Th.atelier) Th.text else pillInk()) else if (k == R_NOW) Th.text else Th.sub, fontSize = 12.sp, lineHeight = 14.sp, letterSpacing = 1.2.sp,
            fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.requiredWidth(h).rotate(-90f)
        )
    }
}

// Une chaîne : logo (rien derrière), puis ses trois programmes, chacun avec son image.
// sel : rangée choisie, -1 = la sélection est ailleurs.
@Composable
private fun VColumn(c: Channel, ps: List<Prog?>, sel: Int, playing: Boolean, recs: List<Rec>, nowMs: Long, w: androidx.compose.ui.unit.Dp, cellH: androidx.compose.ui.unit.Dp) {
    val picH = (w - 16.dp) * 9f / 16f + 4.dp
    Column(Modifier.width(w).fillMaxHeight().padding(horizontal = 4.dp)) {
        Row(Modifier.fillMaxWidth().height(V_LOGO), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            if (c.icon.isNotBlank()) EvenLogo(c.icon, c.invert, 76.dp, 31.dp, ax = 0.5f, ay = 0.5f)
            else Text(niceName(c.name), color = Th.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // Chaîne en cours de lecture : les 3 petites barres.
            if (playing) { Spacer(Modifier.width(8.dp)); EqBars() }
        }
        for (k in 0 until V_ROWS) VCell(c, ps.getOrNull(k), k, sel == k, recs, nowMs, picH, cellH)
    }
}

// Un programme : son image, le temps qu'il reste (ou son heure et sa durée), son titre.
@Composable
private fun VCell(c: Channel, p: Prog?, row: Int, on: Boolean, recs: List<Rec>, nowMs: Long, picH: androidx.compose.ui.unit.Dp, cellH: androidx.compose.ui.unit.Dp) {
    val ctx = LocalContext.current
    // Un programme remplace l'autre : en fondu.
    val fresh = remember { booleanArrayOf(true) }
    val fade = remember(p?.start, p?.title) { androidx.compose.animation.core.Animatable(if (fresh[0]) 1f else 0.15f).also { fresh[0] = false } }
    LaunchedEffect(fade) { fade.animateTo(1f, androidx.compose.animation.core.tween(240)) }
    // « En cours » est en pleine lumière, le reste un peu en retrait ; la sélection retrouve toute la sienne, où qu'elle soit.
    // Par la lumière et non par une couleur : un bloc coloré se lirait comme la sélection.
    val lit = androidx.compose.animation.core.animateFloatAsState(if (on || row == R_NOW) 1f else 0f, androidx.compose.animation.core.tween(140), label = "vcellLit")
    val full = on && Th.solidFocus
    val sh = RoundedCornerShape(10.dp, (c.id + row * 7) and 0xFFF)
    Box(
        Modifier.fillMaxWidth().height(cellH).padding(vertical = 1.5.dp).clip(sh)
            .background(if (full) Th.focusBg else if (Th.atelier) (if (on) Color(0xFF1B1713) else Color(0xF5000000)) else if (on) Th.w(0x2B) else if (row == R_NOW) Th.w(0x20) else Th.w(0x0D))
            .then(if (on) Modifier.glassFrame(sh, width = 2.5.dp) else if (Th.atelier) Modifier.pencilEdge(sh, if (row == R_NOW) 1f else 0.6f) else Modifier)
    ) {
        Column(Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }) {
            Box(Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp).fillMaxWidth().height(picH - 4.dp).clip(RoundedCornerShape(7.dp)).background(Th.cardBg)) {
                val alt: @Composable () -> Unit = { ArtBg(logo = c.icon, cat = p?.cat.orEmpty(), title = p?.title.orEmpty()) }
                val pic = p?.icon.orEmpty()
                if (pic.isBlank()) alt()
                else androidx.compose.runtime.key(pic) {
                    val rq = remember { coil.request.ImageRequest.Builder(ctx).data(pic).size(320, 180).precision(coil.size.Precision.INEXACT).build() }
                    ProgPic(rq, Modifier.fillMaxSize()) { alt() }
                }
                if (row != R_NOW) Box(Modifier.fillMaxSize().graphicsLayer { alpha = V_DIM * (1f - lit.value) }.background(Color.Black))
                if (p != null && p.start <= nowMs) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(if (full) 4.dp else 3.dp).background(if (full) Th.focusBg else Color(0x66000000)).background(if (full) Color(0x33000000) else Color.Transparent)) {
                    // Sélection en bloc plein (Neon, Noir et blanc) : barre noire dessus, comme sur les cartes.
                    Box(Modifier.fillMaxHeight().fillMaxWidth(fracOf(p, nowMs)).background(if (full) Th.focusText else Th.selPic))
                }
            }
            if (p == null) Text(tr("No guide information"), color = if (full) Th.focusSub else Th.sub, fontSize = 13.sp, maxLines = 2, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
            else Box(Modifier.graphicsLayer { alpha = 0.84f + 0.16f * lit.value }) { VText(c, p, row, full, recs, nowMs) }
        }
    }
}

// Durée courte : « 1 h 43 » (sans « min » au bout).
internal fun vDur(ms: Long): String { val m = (ms / 60000L).coerceAtLeast(0L); return if (m < 60) "$m min" else if (m % 60 == 0L) "${m / 60} h" else "${m / 60} h ${"%02d".format(m % 60)}" }

// En cours : le temps qu'il reste, seul (« commencé il y a… » et la durée ne tenaient pas ensemble) ; sinon l'heure et la durée. Puis le titre, deux lignes au plus.
@Composable
private fun VText(c: Channel, p: Prog, row: Int, full: Boolean, recs: List<Rec>, nowMs: Long) {
    Column(Modifier.fillMaxWidth().padding(start = 9.dp, end = 9.dp, top = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Ensuite, mais un autre jour (après la nuit) : le jour devant l'heure (la rangée du soir, elle, le dit sur le côté).
            val far = row == R_NEXT && p.start >= midnightOf(nowMs) + DAY + 5 * HOUR
            Text(
                if (p.start <= nowMs) leftTxt(p.stop) else if (far) "${dayLabel(p.start, nowMs)} ${hm(p.start)}" else hm(p.start),
                color = if (full) Th.focusText else Th.time, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false
            )
            Text(
                if (p.start <= nowMs) "" else "  " + vDur(p.stop - p.start), color = if (full) Th.focusSub else Th.sub, fontSize = 11.sp, lineHeight = 14.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
            )
            val id = "${c.id}_${p.start}"
            if (recs.any { it.id == id + "_rec" && (it.state == "scheduled" || it.state == "recording") }) RecMark(c.id, p, Modifier.padding(start = 6.dp), onLight = full)
            if (recs.any { it.id == id + "_rem" && it.state == "scheduled" }) UpMark(if (full) Th.focusText else Th.sel, Modifier.padding(start = 6.dp))
        }
        Text(
            p.title, color = if (full) Th.focusText else Th.text, fontSize = 13.sp, lineHeight = 15.sp,
            fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis
        )
    }
}
