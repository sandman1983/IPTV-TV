package com.example.iptvtv

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val P_ROWS = 9        // logos à l'écran
private const val P_CATS = 10       // catégories à l'écran
private const val P_UPS = 4         // lignes de « À suivre »
private val P_LINE = 26.dp          // hauteur d'une ligne
private val P_FOOT = 22.dp          // sous la dernière ligne
private val P_COL = 150.dp
private val P_CATW = 214.dp

// Première ligne affichée : la sélection reste sur la même ligne (keep) et la liste défile ; elle ne va au bord qu'aux deux bouts.
internal fun pageTop(sel: Int, size: Int, rows: Int, keep: Int): Int = (sel - keep).coerceIn(0, (size - rows).coerceAtLeast(0))

// Ligne du dessous d'un programme : « T7 E23 » d'un côté, le nom de l'épisode de l'autre.
// Rien si c'est déjà la description (certains guides mettent leur résumé là : il reste à la place de la description).
internal fun pageEp(sub: String, desc: String): Pair<String, String> {
    val s = sub.trim()
    val m = EP_LINE_RX.find(s)
    val name = if (m == null) s else s.substring(m.range.last + 1).removePrefix(" · ").trim()
    return (m?.value ?: "") to (if (name == desc.trim() || (desc.isBlank() && name.length > 60)) "" else name)
}
// « 55 min », « 1h 30 » : comme dans la liste verticale.
internal fun pageDur(ms: Long): String {
    val m = (ms / 60000L).coerceAtLeast(0L)
    return if (m < 60) "$m min" else "${m / 60}h" + (if (m % 60 > 0) " ${m % 60}" else "")
}

// Liste des chaînes « La page » : à gauche les logos seuls avec leur petite barre d'avancement, à droite une page à lire
// (titre, horaire, description entière, image, suite de la soirée). La vidéo reste visible en bas à droite.
// Haut / bas : chaînes ; Droite : « À suivre » (la page suit le programme choisi, OK : rappel / enregistrement) ; Gauche : catégories ;
// Retour : revient aux logos, puis ferme.
@Composable
fun ChannelPage(
    all: List<Channel>, current: Channel, epg: Epg, nowMs: Long, showNums: Boolean,
    cfgG: Cfg, country: String, editing: Boolean,
    recs: List<Rec>, remOn: Boolean, onDvr: (Channel, Prog, String) -> Unit,
    onPick: (Channel) -> Unit, onEdit: (Channel) -> Unit, onEditCat: (String) -> Unit,
    onCountry: (String) -> Unit, onClose: () -> Unit
) {
    DarkZone()
    // Pays : appliqué en sortant (comme les autres listes).
    var selCo by remember { mutableStateOf(country) }
    val onCountryNow by rememberUpdatedState(onCountry)
    val selCoNow by rememberUpdatedState(selCo)
    DisposableEffect(Unit) { onDispose { if (selCoNow != country) onCountryNow(selCoNow) } }
    val coList = remember(all, cfgG.catCountry) { listOf("") + countriesPresent(all, cfgG) }
    val allC = remember(all, selCo, cfgG.catCountry) { filterCountry(all, selCo, cfgG) }
    val favIds = Favs.ids
    val cats = remember(allC, favIds) { Favs.cats(allC, allC.map { it.cat }.distinct()) }
    val lockTags = Lock.tags(selCo, cats)
    var want by remember { mutableStateOf("") }
    val numOf = remember(all) { all.withIndex().associate { it.value.id to it.index + 1 } }

    // Ouverture : catégorie mémorisée si la chaîne en cours en fait partie, sinon celle de la chaîne (même mémoire que les cartes).
    var cat by remember {
        mutableStateOf(
            StripState.cat.takeIf { c -> c.isEmpty() || allC.any { Favs.isIn(it, c) && it.id == current.id } }
                ?: (if (allC.any { it.id == current.id }) current.cat else "")
        )
    }
    if (cat.isNotEmpty() && cat !in cats) cat = ""
    fun listFor(c: String) = if (c.isEmpty()) allC else Favs.inCat(allC, c)
    val list = remember(allC, cat, favIds) { listFor(cat) }
    val counts = remember(allC, favIds) { allC.groupingBy { it.cat }.eachCount() + ("" to allC.size) + (Favs.CAT to Favs.inCat(allC, Favs.CAT).size) }

    // Chaîne sélectionnée (par son id). Si elle disparaît (masquée), on prend sa voisine.
    var selId by remember { mutableStateOf(if (list.any { it.id == current.id }) current.id else (list.firstOrNull()?.id ?: Int.MIN_VALUE)) }
    val prevList = remember { arrayOf(list) }
    var selIdx = list.indexOfFirst { it.id == selId }
    if (selIdx < 0 && list.isNotEmpty()) {
        val old = prevList[0]
        val pi = old.indexOfFirst { it.id == selId }
        val ids = list.map { it.id }.toHashSet()
        val nb = if (pi >= 0) (old.drop(pi + 1).firstOrNull { it.id in ids } ?: old.take(pi).lastOrNull { it.id in ids }) else null
        selId = nb?.id ?: list.first().id
        selIdx = list.indexOfFirst { it.id == selId }.coerceAtLeast(0)
    }
    if (selIdx >= 0) prevList[0] = list
    // La page suit le logo ; touche maintenue, elle attend qu'on s'arrête (0,3 s).
    var pageId by remember { mutableStateOf(selId) }
    val held = remember { booleanArrayOf(false) }
    LaunchedEffect(selId) { if (held[0]) delay(300); held[0] = false; pageId = selId }

    // 0 : logos ; 1 : « À suivre » ; 2 : catégories.
    var zone by remember { mutableStateOf(0) }
    val ch = (if (zone == 1) list.getOrNull(selIdx) else null) ?: list.firstOrNull { it.id == pageId } ?: list.getOrNull(selIdx)
    val ups = remember(ch?.epgId, epg, nowMs / 60_000L) { ch?.let { epg.upcoming(it.epgId, 60) }.orEmpty() }
    // Programme choisi dans « À suivre », retenu par son heure de début (la liste avance avec le temps).
    var upAt by remember { mutableStateOf(0L) }
    val upIdx = if (zone == 1) upIndex(ups.map { it.start }, upAt) else -1
    LaunchedEffect(zone, ups.isEmpty()) { if (zone == 1 && ups.isEmpty()) zone = 0 }
    val shownP = ups.getOrNull(upIdx) ?: ch?.let { epg.now(it.epgId) }
    var dvr by remember { mutableStateOf<Pair<Channel, Prog>?>(null) }
    val pfCtx = LocalContext.current
    LaunchedEffect(upIdx, pageId) {
        delay(200)
        warmPics(pfCtx, ups.drop(upIdx + 1).take(3).map { it.icon })
    }
    // Images des chaînes voisines prêtes d'avance, à leur vraie taille : Haut / Bas les montre tout de suite.
    LaunchedEffect(selId, list, nowMs / 60_000L) {
        delay(40)
        warmPics(pfCtx, listOf(1, -1, 2, -2, 3, -3).mapNotNull { d -> list.getOrNull(selIdx + d)?.let { epg.now(it.epgId)?.icon } })
    }

    // Catégories : [pays] (s'il y en a plusieurs), toutes les chaînes, catégories, verrouillées.
    val hasCo = coList.size > 1
    val chips = remember(cats, hasCo, lockTags) { (if (hasCo) listOf("#co") else emptyList()) + listOf("") + cats + lockTags }
    var chipIdx by remember { mutableStateOf(0) }
    // Catégorie ouverte : la chaîne en cours si elle en fait partie, sinon la première.
    fun startOf(c: String): Int = listFor(c).let { l -> if (l.any { it.id == current.id }) current.id else l.firstOrNull()?.id ?: Int.MIN_VALUE }
    LaunchedEffect(want, cats) { if (want.isNotEmpty() && want in cats) { cat = want; selId = startOf(want); want = "" } }
    // Comme les autres listes : la catégorie s'ouvre quand on s'y pose (0,3 s).
    LaunchedEffect(chipIdx, zone) {
        if (zone != 2) return@LaunchedEffect
        val c = chips.getOrNull(chipIdx) ?: return@LaunchedEffect
        if (c == "#co" || c == cat || isLocked(c)) return@LaunchedEffect
        delay(300)
        cat = c
        selId = startOf(c)
    }

    val top = pageTop(selIdx.coerceAtLeast(0), list.size, P_ROWS, 4)
    val ls = rememberLazyListState(initialFirstVisibleItemIndex = top)
    LaunchedEffect(top, list) { if (ls.firstVisibleItemIndex != top || ls.firstVisibleItemScrollOffset != 0) ls.scrollToItem(top) }
    val catTop = pageTop(chipIdx, chips.size, P_CATS, 4)
    val cs = rememberLazyListState()
    LaunchedEffect(catTop, zone) { if (zone == 2) cs.scrollToItem(catTop) }
    val us = rememberLazyListState()
    LaunchedEffect(upIdx, ch?.id) {
        if (upIdx <= 0) us.scrollToItem(0)
        else if (upIdx < us.firstVisibleItemIndex) us.scrollToItem(upIdx)
        else if (upIdx > us.firstVisibleItemIndex + P_UPS - 1) us.scrollToItem(upIdx - P_UPS + 1)
    }
    // Une ligne plus loin : la liste avance dans la même image que la sélection (le cadre reste en place, les logos passent dessous).
    fun go(to: Int) {
        val t = pageTop(to, list.size, P_ROWS, 4)
        val h = ls.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 0
        val d = t - ls.firstVisibleItemIndex
        if (h > 0 && d != 0 && kotlin.math.abs(d) <= 2) ls.dispatchRawDelta(d * h.toFloat() - ls.firstVisibleItemScrollOffset)
        selId = list[to].id
    }

    val rootFr = remember { FocusRequester() }
    LaunchedEffect(editing, dvr, Lock.ask) {
        if (!editing && dvr == null && Lock.ask == null) {
            delay(80)
            try { rootFr.requestFocus() } catch (e: Exception) { }
        }
    }
    val okFired = remember { booleanArrayOf(true) }

    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { ev ->
            if (editing || dvr != null) return@onPreviewKeyEvent false
            val k = ev.key
            val down = ev.type == KeyEventType.KeyDown
            val rc = ev.nativeKeyEvent.repeatCount
            val isOk = k == Key.DirectionCenter || k == Key.Enter || k == Key.NumPadEnter
            when {
                k == Key.Back || k == Key.Escape -> {
                    if (ev.type == KeyEventType.KeyUp) { if (zone != 0) zone = 0 else onClose() }
                    true
                }
                isOk && zone == 0 -> {
                    val c = list.getOrNull(selIdx)
                    if (c == null) true
                    else okLong(ev, okFired, { StripState.cat = cat; FavZap.on = cat == Favs.CAT; onPick(c) }, { onEdit(c) })
                }
                isOk && zone == 1 -> {
                    val p = ups.getOrNull(upIdx)
                    if (ch == null || p == null) true else okLong(ev, okFired, { dvr = Pair(ch, p) }, { dvr = Pair(ch, p) })
                }
                isOk -> {
                    val c = chips.getOrNull(chipIdx)
                    if (c == null) true
                    else if (isLocked(c)) okLong(ev, okFired, { Lock.gate(true) { want = c.drop(1); zone = 0 } }, { })
                    else if (c == "#co") okLong(ev, okFired, {
                        // Pays suivant : la liste repart sur toutes les chaînes.
                        val ci = coList.indexOf(selCo).coerceAtLeast(0)
                        selCo = coList[(ci + 1) % coList.size]
                        cat = ""
                        selId = filterCountry(all, selCo, cfgG).firstOrNull()?.id ?: Int.MIN_VALUE
                    }, { })
                    else okLong(ev, okFired, { if (c != cat) { cat = c; selId = startOf(c) }; zone = 0 }, { if (c.isNotEmpty() && c != Favs.CAT) onEditCat(c) })
                }
                !down -> false
                k == Key.DirectionUp || k == Key.DirectionDown -> {
                    val d = if (k == Key.DirectionDown) 1 else -1
                    when (zone) {
                        // Au bout : on repart de l'autre côté, comme les autres listes.
                        0 -> if (list.size > 1) { held[0] = rc > 0; go((selIdx + d + list.size) % list.size) }
                        1 -> ups.getOrNull(upIdx + d)?.let { upAt = it.start }
                        else -> if (chips.isNotEmpty()) chipIdx = (chipIdx + d + chips.size) % chips.size
                    }
                    true
                }
                k == Key.DirectionRight -> {
                    if (rc == 0) {
                        if (zone == 2) {
                            // Quitté avant la petite pause : la catégorie choisie s'ouvre quand même.
                            val c = chips.getOrNull(chipIdx)
                            if (c != null && c != "#co" && !isLocked(c) && c != cat) { cat = c; selId = startOf(c) }
                            zone = 0
                        } else if (zone == 0) {
                            pageId = selId
                            list.getOrNull(selIdx)?.let { c -> epg.upcoming(c.epgId, 1).firstOrNull()?.let { upAt = it.start; zone = 1 } }
                        }
                    }
                    true
                }
                k == Key.DirectionLeft -> {
                    if (rc == 0) {
                        if (zone == 1) zone = 0
                        else if (zone == 0) { chipIdx = chips.indexOf(cat).coerceAtLeast(0); zone = 2 }
                    }
                    true
                }
                else -> false
            }
        }.focusRequester(rootFr).focusable()
    ) {
        // Sombre à gauche pour lire, la vidéo apparaît à droite.
        val base = if (Th.deep) Th.veil else Th.bgBottom
        val vk = if (Th.deep) 0.86f else 1f
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
            0f to base.copy(alpha = 0.98f * vk), 0.45f to base.copy(alpha = 0.94f * vk), 0.60f to base.copy(alpha = 0.84f * vk),
            0.78f to base.copy(alpha = 0.45f * vk), 1f to base.copy(alpha = 0.18f * vk)
        )))
        Row(Modifier.fillMaxSize()) {
            if (zone == 2) CatColumn(chips, chipIdx, cat, selCo, counts, cs)
            // ----- Logos -----
            BoxWithConstraints(Modifier.width(P_COL).fillMaxHeight().padding(vertical = 14.dp)) {
                val rowPx = constraints.maxHeight / P_ROWS
                val rowH = with(LocalDensity.current) { rowPx.toDp() }
                LazyColumn(state = ls, userScrollEnabled = false, modifier = Modifier.fillMaxWidth().height(rowH * P_ROWS)) {
                    itemsIndexed(list) { i, c ->
                        LogoRow(c, epg.now(c.epgId), i == selIdx, zone == 0, c.id == current.id, nowMs, Modifier.fillMaxWidth().height(rowH))
                    }
                }
                // Un seul cadre, posé par-dessus : il ne bouge pas, ce sont les logos qui passent.
                if (selIdx >= 0) {
                    val sh = RoundedCornerShape(12.dp, -4)
                    val g by androidx.compose.animation.core.animateFloatAsState(if (zone == 0) 1f else 0.4f, androidx.compose.animation.core.tween(160), label = "pageFrame")
                    Box(
                        Modifier.offset { androidx.compose.ui.unit.IntOffset(0, (selIdx - top) * rowPx) }.padding(horizontal = 16.dp, vertical = 2.dp)
                            .fillMaxWidth().height(rowH - 4.dp).glassFrame(sh, g, width = 2.dp)
                    )
                }
            }
            Box(Modifier.width(1.dp).fillMaxHeight().padding(vertical = 26.dp).rule(Th.text.copy(alpha = 0.16f)))
            // ----- La page -----
            if (ch != null) Column(Modifier.padding(start = 26.dp, top = 30.dp, bottom = P_FOOT).width(410.dp).fillMaxHeight()) {
                PageText(ch, shownP, if (showNums) numOf[ch.id] ?: 0 else 0, ch.id == current.id && upIdx < 0, nowMs, Modifier.weight(1f))
                if (ups.isNotEmpty()) {
                    Text(tr("Up next"), color = Th.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
                    Spacer(Modifier.height(4.dp))
                    LazyColumn(state = us, userScrollEnabled = false, modifier = Modifier.fillMaxWidth().height(P_LINE * P_UPS)) {
                        itemsIndexed(ups) { i, p ->
                            // Même titre juste avant ou juste après (plusieurs épisodes à la suite) : l'épisode est écrit après le titre.
                            val before = if (i > 0) ups[i - 1].title else epg.now(ch.epgId)?.title
                            UpLine(ch, p, i == upIdx, recs, before == p.title || ups.getOrNull(i + 1)?.title == p.title)
                        }
                    }
                }
            }
        }
        // ----- Image du programme, en bas à droite : les visages et le logo de la chaîne, en haut, restent libres (cachée pendant le choix d'une catégorie : la page est décalée) -----
        if (ch != null && zone != 2) PagePic(ch, shownP, Modifier.align(Alignment.BottomEnd).padding(bottom = P_FOOT + 1.dp, end = P_FOOT + 1.dp))
        dvr?.let { d ->
            DvrMenu(
                d.first, d.second, recs, remOn, nowMs, onDvr,
                onWatch = { dvr = null; StripState.cat = cat; onPick(d.first) }, onClose = { dvr = null }
            )
        }
    }
}

// Un logo, rien derrière, et sa petite barre (même largeur pour tous ; pas de guide : pas de barre).
@Composable
private fun LogoRow(c: Channel, p: Prog?, sel: Boolean, active: Boolean, playing: Boolean, nowMs: Long, modifier: Modifier) {
    val s by androidx.compose.animation.core.animateFloatAsState(if (sel) 1.14f else 1f, androidx.compose.animation.core.tween(140), label = "logoGrow")
    Box(modifier.graphicsLayer { alpha = if (sel) 1f else if (active) 0.80f else 0.55f }) {
        // Un peu au-dessus du milieu : la barre reste loin du bas du cadre de sélection (elle le touchait presque).
        Column(Modifier.fillMaxSize().padding(bottom = 3.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            // Place assez haute : un logo carré n'est plus bien plus petit qu'un logo long.
            Box(Modifier.height(33.dp).graphicsLayer { scaleX = s; scaleY = s }, contentAlignment = Alignment.Center) {
                if (c.icon.isNotBlank()) EvenLogo(c.icon, c.invert, 72.dp, 34.dp, ax = 0.5f, ay = 0.5f)
                else Text(
                    niceName(c.name), color = Th.text, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.width(100.dp)
                )
            }
            Box(Modifier.padding(top = 3.dp).width(56.dp).height(2.dp).background(if (p != null) Th.text.copy(alpha = 0.22f) else Color.Transparent)) {
                if (p != null) Box(Modifier.fillMaxHeight().fillMaxWidth(fracOf(p, nowMs)).background(Th.bar))
            }
        }
        // Chaîne en cours de lecture : petit point à gauche.
        if (playing) Box(Modifier.align(Alignment.CenterStart).padding(start = 7.dp).size(4.dp).clip(Round).background(Th.sel))
    }
}

// Texte de la page : chaîne, titre (deux lignes au besoin), horaire, puis toute la place pour la description.
@Composable
private fun PageText(ch: Channel, p: Prog?, num: Int, playing: Boolean, nowMs: Long, modifier: Modifier) {
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text((if (num > 0) "$num   " else "") + niceName(ch.name), color = Th.sub, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (ch.arch > 0) ReplayIcon(Th.sel, 12.dp, Modifier.padding(start = 8.dp))
            if (playing) { Spacer(Modifier.width(10.dp)); EqBars() }
        }
        Text(
            p?.title?.ifBlank { null } ?: tr("No guide information"), color = if (p != null) Th.text else Th.sub, fontSize = 25.sp, lineHeight = 30.sp,
            fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)
        )
        if (p == null) return@Column
        if (p.start > nowMs) Text(
            "${dayLabel(p.start, nowMs)}  ·  ${hm(p.start)} – ${hm(p.stop)}" + (if (p.stop > p.start) "  ·  " + pageDur(p.stop - p.start) else ""), color = Th.time, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 4.dp)
        )
        else Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${hm(p.start)} – ${hm(p.stop)}", color = Th.time, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            Bar(fracOf(p, nowMs), Modifier.width(130.dp).padding(horizontal = 12.dp), 4.dp)
            Text("+" + barDur(p.stop - nowMs), color = Th.sub, fontSize = 14.sp, maxLines = 1, softWrap = false)
        }
        // Épisode, puis saison et catégorie : seulement s'ils existent (aucune ligne vide).
        val text = remember(p.desc) { dropCredits(p.desc) }
        val (tag, ep) = remember(p.sub, text) { pageEp(p.sub, text) }
        if (ep.isNotBlank()) Text(
            ep, color = Th.warm(Th.dark(Color(0xFFFFE9A8))), fontSize = 14.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 5.dp)
        )
        val kind = listOf(tag, p.cat).filter { it.isNotBlank() }.joinToString("  ·  ")
        if (kind.isNotBlank()) Text(kind, color = Th.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
        val d = text.ifBlank { if (ep.isBlank() && tag != p.sub.trim()) p.sub else "" }
        if (d.isNotBlank()) AutoScrollText(d, Modifier.padding(top = 12.dp).fillMaxWidth().weight(1f), 15.sp, 22.sp)
    }
}

// Une ligne de « À suivre ».
@Composable
private fun UpLine(ch: Channel, p: Prog, on: Boolean, recs: List<Rec>, withEp: Boolean) {
    val solid = on && Th.solidFocus
    val sh = RoundedCornerShape(7.dp)
    Row(
        Modifier.fillMaxWidth().height(P_LINE).padding(vertical = 1.dp).clip(sh)
            .background(if (!on) Color.Transparent else if (solid) Th.focusBg else Th.lift(0x22))
            .then(if (on) Modifier.glassFrame(sh, width = 2.dp) else Modifier)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Autre jour : dit en haut de la page dès qu'on est sur la ligne (ici, le mot flottait seul à droite).
        Text(hm(p.start), color = if (solid) Th.focusText else Th.time, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, modifier = Modifier.width(48.dp))
        val epTxt = remember(p, withEp) { if (withEp) pageEp(p.sub, p.desc).toList().filter { it.isNotBlank() }.joinToString(" · ") else "" }
        val soft = if (solid) Th.focusSub else Th.sub
        Text(androidx.compose.ui.text.buildAnnotatedString {
            append(p.title)
            if (epTxt.isNotEmpty()) { pushStyle(androidx.compose.ui.text.SpanStyle(color = soft)); append("  ·  $epTxt"); pop() }
        }, color = if (solid) Th.focusText else Th.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        val id = "${ch.id}_${p.start}"
        if (recs.any { it.id == id + "_rec" && (it.state == "scheduled" || it.state == "recording") }) RecMark(ch.id, p, Modifier.padding(start = 6.dp), onLight = solid)
        if (recs.any { it.id == id + "_rem" && it.state == "scheduled" }) UpMark(if (solid) Th.focusText else Th.sel, Modifier.padding(start = 6.dp))
        if (p.stop > p.start) Text(pageDur(p.stop - p.start), color = soft, fontSize = 12.sp, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 10.dp))
    }
}

private fun pageReq(ctx: android.content.Context, pic: String) =
    coil.request.ImageRequest.Builder(ctx).data(pic).size(640, 360).precision(coil.size.Precision.INEXACT)

// Téléchargées (en ménageant le serveur, comme partout), puis gardées en mémoire prêtes à afficher.
private suspend fun warmPics(ctx: android.content.Context, urls: List<String>) = kotlinx.coroutines.coroutineScope {
    for (u in urls.filter { it.isNotBlank() }.distinct()) launch {
        PicPrefetch.run(ctx, listOf(u))
        coil.Coil.imageLoader(ctx).execute(pageReq(ctx, u).networkCachePolicy(coil.request.CachePolicy.DISABLED).build())
    }
}

// Image du programme ; sans image : le fond dessiné, comme sur les cartes.
// La nouvelle ne remplace l'ancienne qu'une fois prête (avant : un cadre gris vide clignotait entre les deux). Après 0,4 s d'attente,
// le fond dessiné de la chaîne prend la place : l'image d'une autre chaîne ne reste pas.
@Composable
private fun PagePic(ch: Channel, p: Prog?, modifier: Modifier) {
    val sh = RoundedCornerShape(10.dp)
    val ctx = LocalContext.current
    if (p == null) return
    var ready by remember { mutableStateOf<Triple<Channel, Prog, Boolean>?>(null) }     // Boolean : image prête
    LaunchedEffect(ch.id, p.start, p.icon) {
        val ok = p.icon.isBlank() || kotlinx.coroutines.withTimeoutOrNull(400) { coil.Coil.imageLoader(ctx).execute(pageReq(ctx, p.icon).build()) } != null
        ready = Triple(ch, p, ok)
    }
    val (rc, rp, rok) = ready ?: return
    val pic = rp.icon
    // Exactement la hauteur des lignes de « À suivre », de la première à la dernière.
    Box(modifier.height(P_LINE * P_UPS - 2.dp).aspectRatio(16f / 9f, matchHeightConstraintsFirst = true).clip(sh).background(Th.cardBg).glassEdge(sh)) {
        val alt: @Composable () -> Unit = { ArtBg(logo = rc.icon, cat = rp.cat, title = rp.title) }
        if (pic.isBlank() || !rok) alt()
        if (pic.isNotBlank()) {
            val req = remember(pic) { pageReq(ctx, pic).crossfade(150).build() }
            ProgPic(req, Modifier.fillMaxSize()) { alt() }
        }
    }
}

// Catégories (Gauche) : même ordre que les autres listes, avec le nombre de chaînes.
@Composable
private fun CatColumn(chips: List<String>, at: Int, cat: String, country: String, counts: Map<String, Int>, cs: androidx.compose.foundation.lazy.LazyListState) {
    BoxWithConstraints(Modifier.width(P_CATW).fillMaxHeight().padding(start = 16.dp, top = 14.dp, bottom = 14.dp)) {
        val rowH = with(LocalDensity.current) { (constraints.maxHeight / P_CATS).toDp() }
        LazyColumn(state = cs, userScrollEnabled = false, modifier = Modifier.fillMaxSize()) {
            itemsIndexed(chips) { i, c ->
                val on = i == at
                val solid = on && Th.solidFocus
                val ink = if (solid) Th.focusText else Th.text
                val sh = RoundedCornerShape(9.dp)
                Row(
                    Modifier.fillMaxWidth().height(rowH).padding(vertical = 3.dp).clip(sh)
                        .background(if (solid) Th.focusBg else if (on) Th.lift(0x22) else Color.Transparent)
                        .then(if (on) Modifier.glassFrame(sh, width = 2.dp) else Modifier)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val locked = isLocked(c)
                    if (c == "#co") { GlobeIcon(ink, Modifier.size(15.dp)); Spacer(Modifier.width(8.dp)) }
                    if (locked) { LockIcon(ink, Modifier.size(13.dp)); Spacer(Modifier.width(8.dp)) }
                    Text(
                        if (c == "#co") countryLabel(country) else if (locked) c.drop(1) else if (c.isEmpty()) tr("All channels") else catName(c),
                        color = ink, fontSize = 15.sp, fontWeight = if (on || c == cat || c == "#co") FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                    )
                    if (c != "#co" && !locked) Text("${counts[c] ?: 0}", color = if (solid) Th.focusSub else Th.sub, fontSize = 12.sp, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}
