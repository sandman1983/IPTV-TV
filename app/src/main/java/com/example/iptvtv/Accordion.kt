package com.example.iptvtv

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

// Liste des chaînes "Maintenant & ensuite" (4e présentation) : liste compacte à gauche, seule la chaîne choisie
// s'ouvre (grande vignette, description, 3 programmes suivants en images).
// Haut / Bas : chaînes ; Gauche / Droite : catégories (le pays se change sur son onglet avec OK) ;
// OK : regarder ; appui long OK : éditer la chaîne (ou la catégorie, sur l'en-tête).
object AccordionState { var cat: String = "" }

@Composable
fun ChannelAccordion(
    all: List<Channel>, current: Channel, epg: Epg, nowMs: Long, showNums: Boolean,
    cfgG: Cfg, country: String, editing: Boolean,
    onPick: (Channel) -> Unit, onEdit: (Channel) -> Unit, onEditCat: (String) -> Unit,
    onCountry: (String) -> Unit, onClose: () -> Unit
) {
    // Pays : appliqué en sortant (comme les autres listes).
    var selCo by remember { mutableStateOf(country) }
    val onCountryNow by rememberUpdatedState(onCountry)
    val selCoNow by rememberUpdatedState(selCo)
    DisposableEffect(Unit) { onDispose { if (selCoNow != country) onCountryNow(selCoNow) } }
    val coList = remember(all, cfgG.catCountry) { listOf("") + countriesPresent(all, cfgG) }
    val allC = remember(all, selCo, cfgG.catCountry) { filterCountry(all, selCo, cfgG) }
    val cats = remember(allC) { allC.map { it.cat }.distinct() }
    val numOf = remember(all) { all.withIndex().associate { it.value.id to it.index + 1 } }

    var cat by remember {
        mutableStateOf(
            AccordionState.cat.takeIf { c -> c.isEmpty() || allC.any { it.cat == c && it.id == current.id } }
                ?: (if (allC.any { it.id == current.id }) current.cat else "")
        )
    }
    if (cat.isNotEmpty() && cat !in cats) cat = ""
    val list = remember(allC, cat) { if (cat.isEmpty()) allC else allC.filter { it.cat == cat } }

    // Onglets de l'en-tête : [pays], All, catégories. Gauche / Droite les parcourt et ouvre la catégorie aussitôt.
    val hasCo = coList.size > 1
    val tabs = remember(cats, hasCo) { (if (hasCo) listOf("#co") else emptyList()) + listOf("") + cats }
    var tabIdx by remember { mutableStateOf(tabs.indexOf(cat).coerceAtLeast(0)) }
    if (tabIdx >= tabs.size) tabIdx = tabs.size - 1

    var selId by remember { mutableStateOf(if (list.any { it.id == current.id }) current.id else (list.firstOrNull()?.id ?: Int.MIN_VALUE)) }
    var selIdx = list.indexOfFirst { it.id == selId }
    if (selIdx < 0 && list.isNotEmpty()) { selId = list.first().id; selIdx = 0 }

    val ls = rememberLazyListState(initialFirstVisibleItemIndex = (selIdx - 2).coerceAtLeast(0))
    // La chaîne ouverte reste en 3e position : on voit toujours les deux précédentes.
    LaunchedEffect(selIdx, cat) {
        if (selIdx >= 0) try { ls.animateScrollToItem((selIdx - 2).coerceAtLeast(0)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
    }
    val rootFr = remember { FocusRequester() }
    LaunchedEffect(editing) {
        if (!editing) { delay(80); try { rootFr.requestFocus() } catch (e: Exception) { } }
    }
    val okFired = remember { booleanArrayOf(true) }
    fun openTab(i: Int) {
        tabIdx = i
        val t = tabs.getOrNull(i) ?: return
        if (t == "#co") return
        cat = t
        val l = if (t.isEmpty()) allC else allC.filter { it.cat == t }
        if (l.none { it.id == selId }) selId = l.firstOrNull()?.id ?: Int.MIN_VALUE
    }

    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { ev ->
            if (editing) return@onPreviewKeyEvent false
            val k = ev.key
            val down = ev.type == KeyEventType.KeyDown
            val isOk = k == Key.DirectionCenter || k == Key.Enter || k == Key.NumPadEnter
            when {
                k == Key.Back || k == Key.Escape -> { if (ev.type == KeyEventType.KeyUp) onClose(); true }
                isOk && tabs.getOrNull(tabIdx) == "#co" -> okLong(ev, okFired, {
                    // Onglet pays : OK passe au pays suivant, la liste repart sur "All".
                    val ci = coList.indexOf(selCo).coerceAtLeast(0)
                    selCo = coList[(ci + 1) % coList.size]
                    cat = ""
                    selId = filterCountry(all, selCo, cfgG).firstOrNull()?.id ?: Int.MIN_VALUE
                }, { })
                isOk -> {
                    val ch = list.getOrNull(selIdx)
                    if (ch == null) true else okLong(ev, okFired, { AccordionState.cat = cat; onPick(ch) }, { onEdit(ch) })
                }
                !down -> false
                k == Key.DirectionUp -> { if (list.isNotEmpty()) selId = list[(selIdx - 1 + list.size) % list.size].id; true }
                k == Key.DirectionDown -> { if (list.isNotEmpty()) selId = list[(selIdx + 1) % list.size].id; true }
                k == Key.DirectionLeft -> { if (tabs.isNotEmpty()) openTab((tabIdx - 1 + tabs.size) % tabs.size); true }
                k == Key.DirectionRight -> { if (tabs.isNotEmpty()) openTab((tabIdx + 1) % tabs.size); true }
                k == Key.Menu -> { if (cat.isNotEmpty()) onEditCat(cat); true }
                else -> false
            }
        }.focusRequester(rootFr).focusable()
    ) {
        // Voile sur la gauche : la vidéo reste visible à droite.
        Box(
            Modifier.fillMaxHeight().width(900.dp)
                .background(Brush.horizontalGradient(0f to Th.ovEnd, 0.72f to Th.ovEnd.copy(alpha = 0.92f), 1f to Color.Transparent))
        )
        Column(Modifier.fillMaxHeight().width(780.dp).padding(start = 36.dp, top = 22.dp)) {
            // En-tête : catégorie en grand, onglet pays, aide
            val t = tabs.getOrNull(tabIdx)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    when (t) { "#co" -> countryLabel(selCo); "", null -> "All channels"; else -> t },
                    color = if (t == "#co") Th.sel else Th.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                )
                Text(
                    if (t == "#co") "   OK: next country" else "   ◀ ▶ category  ·  ${list.size} channels",
                    color = Th.sub, fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(bottom = 3.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
            LazyColumn(
                state = ls, modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(7.dp),
                contentPadding = PaddingValues(bottom = 30.dp)
            ) {
                itemsIndexed(list, key = { _, ch -> ch.id }) { i, ch ->
                    val now = epg.now(ch.epgId)
                    val nexts = epg.upcoming(ch.epgId, if (i == selIdx) 3 else 1)
                    if (i == selIdx) AccOpen(ch, now, nexts, numOf[ch.id] ?: 0, showNums, ch.id == current.id, nowMs)
                    else AccRow(ch, now, nexts.firstOrNull(), numOf[ch.id] ?: 0, showNums, ch.id == current.id, nowMs)
                }
            }
        }
    }
}

// Vignette du programme (sinon fond du thème avec le logo), avec la barre d'avancement en bas.
@Composable
private fun AccThumb(ch: Channel, p: Prog?, w: Dp, h: Dp, nowMs: Long, dim: Boolean = false, badge: String = "") {
    Box(Modifier.size(w, h).clip(RoundedCornerShape(8.dp))) {
        if (p != null && p.icon.isNotBlank()) {
            AsyncImage(model = p.icon, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            ArtBg()
            if (ch.icon.isNotBlank()) AsyncImage(
                model = ch.icon, contentDescription = null, colorFilter = invFilter(ch.invert),
                modifier = Modifier.align(Alignment.Center).fillMaxSize(0.5f), contentScale = ContentScale.Fit
            )
        }
        if (dim) Box(Modifier.fillMaxSize().background(Color(0x66000000)))
        if (badge.isNotEmpty()) {
            Text(
                badge, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(5.dp))
                    .background(Color(0xCC0B0F17)).padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        if (p != null && p.start <= nowMs && nowMs < p.stop) {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x66000000))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(fracOf(p, nowMs)).background(Th.sel))
            }
        }
    }
}

// Ligne fermée : numéro, logo, vignette de maintenant, titre, "ensuite …" et petite vignette du suivant.
@Composable
private fun AccRow(ch: Channel, now: Prog?, next: Prog?, num: Int, showNums: Boolean, playing: Boolean, nowMs: Long) {
    Row(
        Modifier.fillMaxWidth().height(62.dp).clip(RoundedCornerShape(12.dp)).background(Th.cell.copy(alpha = 0.55f))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showNums) Text("$num", color = Th.sub, fontSize = 13.sp, maxLines = 1, modifier = Modifier.width(30.dp))
        Box(Modifier.size(56.dp, 34.dp), contentAlignment = Alignment.Center) {
            if (ch.icon.isNotBlank()) AsyncImage(
                model = ch.icon, contentDescription = null, colorFilter = invFilter(ch.invert),
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit
            ) else Text(niceName(ch.name), color = Th.text, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 2)
        }
        Spacer(Modifier.width(12.dp))
        AccThumb(ch, now, 84.dp, 47.dp, nowMs)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                now?.title ?: niceName(ch.name), color = if (playing) Th.sel else Th.text, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(
                if (next != null) "then ${hm(next.start)}  ${next.title}" else niceName(ch.name),
                color = Th.sub, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        if (next != null) {
            Spacer(Modifier.width(10.dp))
            AccThumb(ch, next, 64.dp, 36.dp, nowMs, dim = true)
        }
    }
}

// Ligne ouverte : grande vignette, horaires, titre, description, puis les 3 programmes suivants en images.
@Composable
private fun AccOpen(ch: Channel, now: Prog?, nexts: List<Prog>, num: Int, showNums: Boolean, playing: Boolean, nowMs: Long) {
    Column(
        Modifier.fillMaxWidth().animateContentSize().clip(RoundedCornerShape(14.dp))
            .background(Th.cell.copy(alpha = 0.85f))
            .border(2.dp, Th.sel, RoundedCornerShape(14.dp))
            .padding(14.dp)
    ) {
        Row {
            AccThumb(ch, now, 232.dp, 130.dp, nowMs, badge = (if (showNums) "$num · " else "") + niceName(ch.name).uppercase())
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                if (now != null) {
                    val left = ((now.stop - nowMs) / 60000L).coerceAtLeast(0L)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${hm(now.start)} - ${hm(now.stop)}", color = Th.sel, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(
                            (if (now.cat.isNotBlank()) "  ·  " + now.cat else "") + "  ·  $left min left",
                            color = Th.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Text(
                    now?.title ?: niceName(ch.name), color = if (playing) Th.sel else Th.text, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)
                )
                if (now != null && now.sub.isNotBlank() && now.sub != now.desc) {
                    Text(now.sub, color = Th.text.copy(alpha = 0.85f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val d = remember(now?.desc) { dropCredits(now?.desc.orEmpty()) }
                if (d.isNotBlank()) Text(
                    d, color = Th.text.copy(alpha = 0.8f), fontSize = 13.sp, lineHeight = 18.sp,
                    maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
        if (nexts.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (n in nexts) {
                    Column(Modifier.width(150.dp)) {
                        AccThumb(ch, n, 150.dp, 84.dp, nowMs)
                        Text(hm(n.start), color = Th.sub, fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(top = 5.dp))
                        Text(n.title, color = Th.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
