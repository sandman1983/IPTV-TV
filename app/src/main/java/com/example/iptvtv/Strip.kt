package com.example.iptvtv

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.key.Key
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

// Catégorie choisie dans la barre horizontale : gardée pour la prochaine ouverture.
object StripState {
    var cat: String = ""
}

// Liste des chaînes horizontale (3e présentation) : rangée de cartes avec la vignette du programme,
// barre du bas avec pays, "All" et catégories.
// Gauche / droite : chaînes (ou catégories) ; Bas : catégories ; Haut : retour aux chaînes.
// OK sur une catégorie : elle s'ouvre sur sa première chaîne. Appui long OK : éditer la chaîne / la catégorie.
@Composable
fun ChannelStrip(
    all: List<Channel>, current: Channel, epg: Epg, nowMs: Long, showNums: Boolean,
    cfgG: Cfg, country: String, editing: Boolean,
    onPick: (Channel) -> Unit, onEdit: (Channel) -> Unit, onEditCat: (String) -> Unit,
    onCountry: (String) -> Unit, onClose: () -> Unit
) {
    DarkZone()
    // Pays : appliqué en sortant (comme la liste des chaînes).
    var selCo by remember { mutableStateOf(country) }
    val onCountryNow by rememberUpdatedState(onCountry)
    val selCoNow by rememberUpdatedState(selCo)
    DisposableEffect(Unit) { onDispose { if (selCoNow != country) onCountryNow(selCoNow) } }
    val coList = remember(all, cfgG.catCountry) { listOf("") + countriesPresent(all, cfgG) }
    val allC = remember(all, selCo, cfgG.catCountry) { filterCountry(all, selCo, cfgG) }
    val cats = remember(allC) { allC.map { it.cat }.distinct() }
    val numOf = remember(all) { all.withIndex().associate { it.value.id to it.index + 1 } }

    // Ouverture : catégorie mémorisée si la chaîne en cours en fait partie, sinon celle de la chaîne en cours.
    var cat by remember {
        mutableStateOf(
            StripState.cat.takeIf { c -> c.isEmpty() || allC.any { it.cat == c && it.id == current.id } }
                ?: (if (allC.any { it.id == current.id }) current.cat else "")
        )
    }
    if (cat.isNotEmpty() && cat !in cats) cat = ""
    val list = remember(allC, cat) { if (cat.isEmpty()) allC else allC.filter { it.cat == cat } }
    fun listFor(c: String) = if (c.isEmpty()) allC else allC.filter { it.cat == c }

    // Chaîne sélectionnée (par son id). Si elle disparaît (masquée / supprimée), on prend sa voisine.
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

    // Barre du bas : [pays] (s'il y en a plusieurs), All, catégories.
    val hasCo = coList.size > 1
    val chips = remember(cats, hasCo) { (if (hasCo) listOf("#co") else emptyList()) + listOf("") + cats }
    var inCats by remember { mutableStateOf(false) }
    var chipIdx by remember { mutableStateOf(0) }
    fun chipOfCat() = chips.indexOf(cat).coerceAtLeast(0)

    val ls = rememberLazyListState(initialFirstVisibleItemIndex = (selIdx - 2).coerceAtLeast(0))
    val cs = rememberLazyListState()
    // La carte choisie reste en 3e position ; la rangée défile.
    // Carte restée sélectionnée 2 s : elle s'élargit avec les détails ; tout mouvement la referme.
    var expandedId by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(selId, inCats, editing) {
        expandedId = null
        if (!inCats && !editing) {
            delay(2000)
            expandedId = selId
        }
    }
    LaunchedEffect(selIdx) {
        if (selIdx >= 0) try { ls.animateScrollToItem((selIdx - 2).coerceAtLeast(0)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
    }
    LaunchedEffect(chipIdx, inCats) {
        if (inCats) try { cs.animateScrollToItem((chipIdx - 2).coerceAtLeast(0)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
    }

    val rootFr = remember { FocusRequester() }
    LaunchedEffect(editing) {
        if (!editing) {
            delay(80)
            try { rootFr.requestFocus() } catch (e: Exception) { }
        }
    }
    val okFired = remember { booleanArrayOf(true) }

    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { ev ->
            if (editing) return@onPreviewKeyEvent false
            val k = ev.key
            val down = ev.type == KeyEventType.KeyDown
            val isOk = k == Key.DirectionCenter || k == Key.Enter || k == Key.NumPadEnter
            when {
                k == Key.Back || k == Key.Escape -> {
                    if (ev.type == KeyEventType.KeyUp) onClose()
                    true
                }
                isOk && !inCats -> {
                    val ch = list.getOrNull(selIdx)
                    if (ch == null) true
                    else okLong(ev, okFired, { StripState.cat = cat; onPick(ch) }, { onEdit(ch) })
                }
                isOk && inCats -> {
                    val c = chips.getOrNull(chipIdx)
                    if (c == null) true
                    else if (c == "#co") {
                        // Pays suivant : la liste repart sur "All".
                        okLong(ev, okFired, {
                            val ci = coList.indexOf(selCo).coerceAtLeast(0)
                            selCo = coList[(ci + 1) % coList.size]
                            cat = ""
                            selId = filterCountry(all, selCo, cfgG).firstOrNull()?.id ?: Int.MIN_VALUE
                        }, { })
                    } else {
                        // Une catégorie s'ouvre toujours sur sa première chaîne, sélection sur les chaînes.
                        okLong(ev, okFired, {
                            cat = c
                            selId = listFor(c).firstOrNull()?.id ?: Int.MIN_VALUE
                            inCats = false
                        }, { if (c.isNotEmpty()) onEditCat(c) })
                    }
                }
                !down -> false
                k == Key.DirectionLeft -> {
                    if (inCats) chipIdx = (chipIdx - 1).coerceAtLeast(0)
                    else if (list.isNotEmpty()) selId = list[(selIdx - 1 + list.size) % list.size].id
                    true
                }
                k == Key.DirectionRight -> {
                    if (inCats) chipIdx = (chipIdx + 1).coerceAtMost(chips.size - 1)
                    else if (list.isNotEmpty()) selId = list[(selIdx + 1) % list.size].id
                    true
                }
                k == Key.DirectionDown -> {
                    if (!inCats) { chipIdx = chipOfCat(); inCats = true }
                    true
                }
                k == Key.DirectionUp -> {
                    if (inCats) inCats = false
                    true
                }
                else -> false
            }
        }.focusRequester(rootFr).focusable()
    ) {
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Th.ovMid, Th.ovEnd)))
                .padding(top = 60.dp, bottom = 14.dp)
        ) {
            LazyRow(
                state = ls,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 8.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                itemsIndexed(list, key = { _, ch -> ch.id }) { i, ch ->
                    StripTile(ch, epg.now(ch.epgId), numOf[ch.id] ?: 0, showNums, i == selIdx && !inCats, i == selIdx, ch.id == current.id, nowMs, ch.id == expandedId)
                }
            }
            // Barre des catégories (comme le guide)
            LazyRow(
                state = cs,
                modifier = Modifier.padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(start = 24.dp, end = 24.dp)
            ) {
                itemsIndexed(chips) { i, c ->
                    val label = when (c) { "#co" -> "Country: " + countryLabel(selCo); "" -> "All"; else -> c }
                    StripChip(label, c != "#co" && c == cat, inCats && i == chipIdx, c == "#co")
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun StripTile(ch: Channel, p: Prog?, num: Int, showNums: Boolean, focused: Boolean, chosen: Boolean, playing: Boolean, nowMs: Long, expanded: Boolean = false) {
    val ctx = LocalContext.current
    val shape = RoundedCornerShape(10.dp)
    // Carte choisie : grandit légèrement, le cadre et le fond clair apparaissent en fondu.
    val g by androidx.compose.animation.core.animateFloatAsState(
        if (focused) 1f else 0f, androidx.compose.animation.core.tween(180), label = "stripGrow"
    )
    // Carte élargie : plus d'agrandissement (sinon elle déborde sur ses voisines).
    val e by androidx.compose.animation.core.animateFloatAsState(
        if (expanded) 1f else 0f, androidx.compose.animation.core.tween(200), label = "stripWide"
    )
    // Hauteur de la carte normale : le volet de détails prend exactement la même hauteur.
    var leftH by remember { mutableStateOf(0) }
    val dens = androidx.compose.ui.platform.LocalDensity.current
    Row(
        Modifier
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = 1f + 0.06f * g * (1f - e)
                scaleX = s
                scaleY = s
            }
            // La carte choisie est un peu plus haute (comme sur la capture) ; 5 cartes et demie à l'écran.
            .padding(top = if (chosen) 0.dp else 8.dp)
            .clip(shape)
            .background(androidx.compose.ui.graphics.lerp(Color(0xB0101010), Color(0x40FFFFFF), g))
            .then(if (g > 0.01f) Modifier.border(2.dp, Th.sel.copy(alpha = g), shape) else Modifier)
    ) {
    Column(Modifier.width(160.dp).onSizeChanged { leftH = it.height }.padding(bottom = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().height(20.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (showNums) Text("$num", color = if (focused) Th.sel else Th.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            if (playing) Text("PLAYING", color = Th.sel, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        }
        // Vignette du programme (sinon le logo)
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Th.cardBg)) {
            val pic = p?.icon.orEmpty()
            if (pic.isNotBlank()) {
                val req = remember(pic) {
                    coil.request.ImageRequest.Builder(ctx).data(pic).size(320, 180)
                        .precision(coil.size.Precision.INEXACT).build()
                }
                AsyncImage(model = req, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                if (ch.icon.isNotBlank()) {
                    CornerShade()
                    AsyncImage(
                        model = ch.icon, contentDescription = null, colorFilter = invFilter(ch.invert),
                        modifier = Modifier.align(Alignment.BottomStart).padding(start = 5.dp, bottom = 5.dp).size(36.dp, 20.dp),
                        contentScale = ContentScale.Fit, alignment = Alignment.BottomStart
                    )
                }
            } else if (ch.icon.isNotBlank()) {
                AsyncImage(
                    model = ch.icon, contentDescription = null, colorFilter = invFilter(ch.invert),
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp), contentScale = ContentScale.Fit
                )
            } else {
                Text(niceName(ch.name), color = Th.sub, fontSize = 12.sp, maxLines = 2, textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(8.dp))
            }
        }
        if (p != null) Bar(fracOf(p, nowMs), Modifier.fillMaxWidth(), 4.dp) else Spacer(Modifier.height(4.dp))
        Text(
            niceName(ch.name), color = Th.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 5.dp, start = 6.dp, end = 6.dp)
        )
        // Carte élargie : le titre passe à droite, ici on montre l'heure de début et de fin.
        Text(
            if (expanded && p != null) "${hm(p.start)} - ${hm(p.stop)}" else (p?.title ?: "No guide information"),
            color = if (p != null) Th.sel else Th.sub, fontSize = 13.sp, maxLines = 2,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, lineHeight = 15.sp,
            modifier = Modifier.fillMaxWidth().height(32.dp).padding(top = 2.dp, start = 6.dp, end = 6.dp)
        )
    }
    // Après 2,5 s sur la même carte : volet de détails (heures + courte description), qui s'ouvre vers la droite.
    androidx.compose.animation.AnimatedVisibility(
        visible = expanded,
        enter = androidx.compose.animation.expandHorizontally(androidx.compose.animation.core.tween(260)) + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(260)),
        exit = androidx.compose.animation.shrinkHorizontally(androidx.compose.animation.core.tween(160)) + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120))
    ) {
        val hDp = with(dens) { leftH.toDp() }
        // Nombre de lignes de description qui tiennent sous le titre.
        val lines = ((hDp.value - 10f - 8f - 24f) / 15f).toInt().coerceAtLeast(1)
        Column(Modifier.width(270.dp).height(hDp).padding(start = 6.dp, end = 12.dp, top = 10.dp, bottom = 8.dp)) {
            // Titre sur une ligne, qui défile s'il est trop long ; la description remplit le reste.
            Text(
                p?.title ?: niceName(ch.name), color = Th.text, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Clip, modifier = Modifier.fillMaxWidth().basicMarquee()
            )
            if (p != null) {
                val ds = p.desc.ifBlank { p.sub }
                if (ds.isNotBlank()) {
                    Text(
                        ds, color = Th.sub, fontSize = 12.sp, lineHeight = 15.sp, maxLines = lines, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            } else {
                Text("No guide information", color = Th.sub, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
    }
}

@Composable
private fun StripChip(label: String, selected: Boolean, focused: Boolean, country: Boolean) {
    val shape = RoundedCornerShape(9.dp)
    Column(
        Modifier.clip(shape)
            .background(if (focused) Th.selTint else Color.Transparent)
            .then(if (focused) Modifier.border(2.dp, Th.sel, shape) else Modifier)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            label, color = if (focused || selected || country) Th.sel else Th.sub, fontSize = 14.sp, maxLines = 1,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Normal
        )
        Box(Modifier.padding(top = 3.dp).width(22.dp).height(2.dp).background(if (selected && !focused) Th.sel else Color.Transparent))
    }
}
