@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.example.iptvtv

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Catégorie choisie dans la liste "Zapping" : gardée pour la prochaine ouverture.
object ZapState {
    var cat: String = ""
}

// 7 chaînes à l'écran (lisible depuis le canapé) : 3 au-dessus, la carte, 3 en dessous.
private val Z_ROW = 58.dp      // ligne compacte
private val Z_HEAD = 30.dp     // en-tête (catégorie) : fin, pour que la carte soit pile au milieu de l'écran
private val Z_CARD = 132.dp    // carte de la chaîne choisie
private const val Z_ABOVE = 3  // la carte reste toujours à la même hauteur : 3 lignes au-dessus
private const val Z_BELOW = 3
// Fondu courbe : sombre jusqu'à Z_MID dp au milieu (à la carte), jusqu'à Z_EDGE dp en haut et en bas (courbe douce),
// puis fondu progressif de Z_FADE dp. Une seule forme, un seul bord : aucune ligne visible.
private const val Z_MID = 270f
private const val Z_EDGE = 360f
private const val Z_FADE = 150f
// Pilule de verre (style des barres de pilules de l'app) : fond sombre teinté, reflet clair en haut à gauche, fin liseré.
// Pas de vrai flou sous Android 11 : verre teinté.
private fun androidx.compose.ui.graphics.drawscope.DrawScope.zGlassPill(l: Float, t: Float, w: Float, b: Float, fill: Color, edge: Color) {
    val h = size.height - t - b
    val cr = cornerR(26.dp.toPx())
    val o = androidx.compose.ui.geometry.Offset(l, t)
    val sz = androidx.compose.ui.geometry.Size(w, h)
    // Exactement comme les tuiles au repos des listes : fond TILE_DARK + fin liseré "verre" (glassEdge).
    drawRoundRect(fill, o, sz, cr)
    drawRoundRect(
        Brush.linearGradient(listOf(Th.edge(0.30f), edge.copy(alpha = 0.16f), Th.edge(0.04f)), start = o, end = androidx.compose.ui.geometry.Offset(l + w, t + h)),
        o, sz, cr, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx())
    )
    if (Th.tinted) drawRoundRect(Th.sel, o, sz, cr, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
    // Même éclat que la barre du match : coin haut gauche, et plus discret en bas à droite.
    inset(l, t, size.width - l - w, b) { drawEdgeLight(RoundedCornerShape(26.dp)) }
}

private fun zEdge(y: Float, h: Float): Float {
    val t = (kotlin.math.abs(y - h / 2f) / (h / 2f)).coerceIn(0f, 1f)
    return Z_MID + (Z_EDGE - Z_MID) * t * t
}

// 4e présentation de la liste des chaînes ("Zapping", style Norigin / Sky) : colonne compacte à gauche sur la TV en direct.
// La carte choisie reste à la même place (le 1er tiers de l'écran), la liste glisse à travers elle ; les autres lignes s'estompent.
// Droite : programmes suivants dans la même carte ; Gauche : retour au direct, puis colonne des catégories.
// Haut / Bas : chaînes (en boucle). OK : regarder (programme à venir : rappel / enregistrement). Appui long OK : éditer.
@Composable
fun ChannelZap(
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
    // Catégories verrouillées (cadenas), à la fin ; « want » : celle qu'on vient d'ouvrir avec le code.
    val lockTags = Lock.tags(selCo, cats)
    var want by remember { mutableStateOf("") }
    val numOf = remember(all) { all.withIndex().associate { it.value.id to it.index + 1 } }

    var cat by remember {
        mutableStateOf(
            ZapState.cat.takeIf { c -> c.isEmpty() || allC.any { Favs.isIn(it, c) && it.id == current.id } }
                ?: (if (allC.any { it.id == current.id }) current.cat else "")
        )
    }
    if (cat.isNotEmpty() && cat !in cats) cat = ""
    val list = remember(allC, cat, favIds) { if (cat.isEmpty()) allC else Favs.inCat(allC, cat) }
    fun listFor(c: String) = if (c.isEmpty()) allC else Favs.inCat(allC, c)
    // Catégorie choisie : la chaîne en cours si elle en fait partie, sinon la première.
    fun startOf(c: String): Int = listFor(c).let { l -> if (l.any { it.id == current.id }) current.id else l.firstOrNull()?.id ?: Int.MIN_VALUE }

    // Chaîne choisie (par son id) ; si elle disparaît (masquée), on prend sa voisine.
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
    val selCh = list.getOrNull(selIdx)

    // Programmes de la chaîne choisie : 0 = maintenant, puis les suivants (Droite).
    var ev by remember { mutableStateOf(0) }
    val evs = remember(selCh?.id, nowMs / 60000L) {
        if (selCh == null) emptyList() else listOfNotNull(epg.now(selCh.epgId)) + epg.upcoming(selCh.epgId, 6)
    }
    if (ev > 0 && ev >= evs.size) ev = (evs.size - 1).coerceAtLeast(0)

    // Colonne des catégories : [pays] (s'il y en a plusieurs), All, catégories.
    val hasCo = coList.size > 1
    val chips = remember(cats, hasCo, lockTags) { (if (hasCo) listOf("#co") else emptyList()) + listOf("") + cats + lockTags }
    var inCats by remember { mutableStateOf(false) }
    var catIdx by remember { mutableStateOf(0) }
    fun catOfIdx() = chips.indexOf(cat).coerceAtLeast(0)
    LaunchedEffect(want, cats) { if (want.isNotEmpty() && want in cats) { cat = want; selId = startOf(want); ev = 0; want = "" } }
    // Comme partout : la catégorie s'ouvre quand on s'y pose 0,3 s (le pays reste sur OK).
    LaunchedEffect(catIdx, inCats) {
        if (!inCats) return@LaunchedEffect
        val c = chips.getOrNull(catIdx) ?: return@LaunchedEffect
        if (c == "#co" || c == cat || isLocked(c)) return@LaunchedEffect
        delay(300)
        cat = c
        selId = startOf(c)
        ev = 0
    }
    val cs = rememberLazyListState()
    // La catégorie choisie reste en 4e ligne ; la colonne défile en douceur.
    LaunchedEffect(catIdx, inCats) {
        if (inCats) try { cs.animateScrollToItem((catIdx - 3).coerceAtLeast(0)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
    }

    // Glissement de la liste quand on change de chaîne (la carte reste en place, les lignes défilent).
    // Appui simple : glissement doux de 0,22 s. Bouton maintenu : pas plus courts (0,09 s) qui s'enchaînent ;
    // chaque pas repart de là où en est la liste (jamais de retour en arrière), au plus 2 lignes de retard.
    val slide = remember { Animatable(0f) }
    // Contenu de la carte : petit fondu à l'appui simple ; aucun fondu quand on maintient le bouton.
    val cardFade = remember { Animatable(0f) }
    val dirHolder = remember { intArrayOf(0) }
    val repHolder = remember { booleanArrayOf(false) }
    LaunchedEffect(selId) {
        val d = dirHolder[0]
        dirHolder[0] = 0
        val rep = repHolder[0]
        if (d != 0) {
            slide.snapTo((slide.value + d).coerceIn(-2f, 2f))
            if (rep) cardFade.snapTo(0f)
            else {
                cardFade.snapTo(d.toFloat())
                launch { cardFade.animateTo(0f, tween(220, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
            }
            slide.animateTo(
                0f,
                if (rep) tween(90, easing = androidx.compose.animation.core.LinearOutSlowInEasing)
                else tween(220, easing = androidx.compose.animation.core.FastOutSlowInEasing)
            )
        }
    }
    // Glissement dans la carte (Droite / Gauche sur les programmes).
    val evSlide = remember { Animatable(0f) }
    val evDir = remember { intArrayOf(0) }
    LaunchedEffect(ev, selId) {
        val d = evDir[0]
        evDir[0] = 0
        if (d != 0) {
            evSlide.snapTo(d.toFloat())
            evSlide.animateTo(0f, tween(180))
        }
    }

    // Préchargement des images : programmes en cours des chaînes autour de la carte, et le suivant de la chaîne choisie
    // (Droite) : l'image est déjà là quand la carte arrive dessus.
    val pfCtx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(selId, list) {
        delay(200)
        val n = list.size
        if (n == 0 || selIdx < 0) return@LaunchedEffect
        val urls = ArrayList<String>()
        for (d in listOf(1, -1, 2, -2, 3, -3, 4, -4)) {
            if (n <= kotlin.math.abs(d)) continue
            val ch = list[((selIdx + d) % n + n) % n]
            epg.now(ch.epgId)?.icon?.let { if (it.isNotBlank()) urls.add(it) }
        }
        evs.drop(1).take(2).forEach { if (it.icon.isNotBlank()) urls.add(it.icon) }
        PicPrefetch.run(pfCtx, urls)
    }
    var dvr by remember { mutableStateOf<Pair<Channel, Prog>?>(null) }
    // Rappel ou enregistrement déjà prévu pour ce programme : affiché sur la carte. Sinon : ce que fait OK (même ordre que le panneau).
    fun markOf(c: Channel, p: Prog?): String {
        if (p == null) return ""
        val k = "${c.id}_${p.start}"
        val rem = recs.any { it.id == k + "_rem" && it.state == "scheduled" }
        val rec = recs.any { it.id == k + "_rec" && (it.state == "scheduled" || it.state == "recording") }
        if (recs.any { it.id == k + "_rec" && it.state == "recording" }) return "Recording"
        return if (rem && rec) "Reminder \u00b7 Will record" else if (rem) "Reminder set" else if (rec) "Will record" else ""
    }
    val okHint = if (remOn) "OK: reminder / record" else "OK: record"
    val rootFr = remember { FocusRequester() }
    LaunchedEffect(editing, dvr, Lock.ask) {
        if (!editing && dvr == null && Lock.ask == null) {
            delay(80)
            try { rootFr.requestFocus() } catch (e: Exception) { }
        }
    }
    val okFired = remember { booleanArrayOf(true) }
    fun move(d: Int, rep: Boolean = false) {
        if (list.isEmpty()) return
        dirHolder[0] = d
        repHolder[0] = rep
        ev = 0
        selId = list[(selIdx + d + list.size) % list.size].id
    }

    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            if (editing || dvr != null) return@onPreviewKeyEvent false
            val k = e.key
            val down = e.type == KeyEventType.KeyDown
            val isOk = k == Key.DirectionCenter || k == Key.Enter || k == Key.NumPadEnter
            when {
                k == Key.Back || k == Key.Escape -> {
                    // Catégories ouvertes : Retour les referme ; sinon Retour ferme la liste.
                    if (e.type == KeyEventType.KeyUp) { if (inCats) inCats = false else onClose() }
                    true
                }
                isOk && inCats -> {
                    val c = chips.getOrNull(catIdx)
                    if (c == null) true
                    else if (isLocked(c)) okLong(e, okFired, { Lock.gate(true) { want = c.drop(1); inCats = false } }, { })
                    else if (c == "#co") {
                        okLong(e, okFired, {
                            val ci = coList.indexOf(selCo).coerceAtLeast(0)
                            selCo = coList[(ci + 1) % coList.size]
                            cat = ""
                            selId = filterCountry(all, selCo, cfgG).firstOrNull()?.id ?: Int.MIN_VALUE
                            ev = 0
                        }, { })
                    } else {
                        okLong(e, okFired, {
                            if (c != cat) { cat = c; selId = startOf(c); ev = 0 }
                            inCats = false
                        }, { if (c.isNotEmpty() && c != Favs.CAT) onEditCat(c) })
                    }
                }
                isOk -> {
                    val ch = selCh
                    val p = evs.getOrNull(ev)
                    if (ch == null) true
                    // Programme à venir : rappel / enregistrement (comme le guide). Sinon : regarder.
                    else if (ev > 0 && p != null && p.start > nowMs) okLong(e, okFired, { dvr = Pair(ch, p) }, { onEdit(ch) })
                    else okLong(e, okFired, { ZapState.cat = cat; FavZap.on = cat == Favs.CAT; onPick(ch) }, { onEdit(ch) })
                }
                !down -> false
                k == Key.DirectionUp || k == Key.ChannelUp -> {
                    if (inCats) catIdx = (catIdx - 1).coerceAtLeast(0) else move(-1, e.nativeKeyEvent.repeatCount > 0)
                    true
                }
                k == Key.DirectionDown || k == Key.ChannelDown -> {
                    if (inCats) catIdx = (catIdx + 1).coerceAtMost(chips.size - 1) else move(1, e.nativeKeyEvent.repeatCount > 0)
                    true
                }
                k == Key.DirectionRight -> {
                    if (inCats) inCats = false
                    else if (ev < evs.size - 1) { evDir[0] = 1; ev++ }
                    true
                }
                k == Key.DirectionLeft -> {
                    if (!inCats) {
                        if (ev > 0) { evDir[0] = -1; ev-- }
                        else { catIdx = catOfIdx(); inCats = true }
                    }
                    true
                }
                else -> false
            }
        }.focusRequester(rootFr).focusable()
    ) {
        // Même fond que la liste « Recent » : noir en fondu depuis le bord gauche, sans bord net sur la vidéo.
        Box(
            Modifier.width(560.dp).fillMaxHeight()
                .background(Fade.left())
        )
        val base = Th.bgBottom
        // Seule présentation "Zapping" : la liste dans une grande tuile flottante (l'ancien fondu courbe est supprimé).
        val glass = true
        val pillFill = BIG_TILE
        val pillEdge = Th.sel
        val headH = if (glass) 46.dp else Z_HEAD
        val catW by animateDpAsState(if (inCats) (if (glass) 202.dp else 220.dp) else 0.dp, tween(200), label = "zcat")
        val listA by animateFloatAsState(if (inCats) 0.75f else 1f, label = "zdim")
        Row(Modifier.fillMaxHeight()) {
            // Catégories (glissent depuis le bord gauche).
            Box(
                Modifier.fillMaxHeight().width(catW).clip(RoundedCornerShape(0.dp))
                    .then(if (glass) Modifier.drawBehind { if (size.width > 20.dp.toPx()) zGlassPill(12.dp.toPx(), 10.dp.toPx(), 182.dp.toPx(), 10.dp.toPx(), pillFill, pillEdge) } else Modifier.background(base.copy(alpha = 0.97f)))
            ) {
                if (catW > 4.dp) Column(Modifier.width(if (glass) 206.dp else 220.dp).fillMaxHeight()) {
                    // Titre sur la même ligne que celui de la liste des chaînes (même hauteur, même style).
                    if (glass) Box(Modifier.padding(start = 12.dp, top = 12.dp).width(182.dp).height(34.dp), contentAlignment = Alignment.Center) {
                        Text(tr("Categories"), color = Th.sel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    } else Box(Modifier.padding(start = 24.dp).height(Z_HEAD), contentAlignment = Alignment.CenterStart) {
                        Text(tr("CATEGORIES"), color = Th.sel, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp, maxLines = 1)
                    }
                    LazyColumn(state = cs, modifier = Modifier.padding(start = if (glass) 12.dp else 0.dp, bottom = if (glass) 16.dp else 0.dp).width(if (glass) 182.dp else 220.dp).fillMaxHeight()) {
                        itemsIndexed(chips) { i, c ->
                            val f = inCats && i == catIdx
                            // Comme les autres menus : seule la sélection est marquée (texte blanc, gras, trait),
                            // pour qu'elle suive tout de suite ; la catégorie ouverte n'a pas de marque à part qui traînerait 0,3 s.
                            val on = false
                            // High Contrast : catégorie choisie = bloc blanc plein, texte sombre (comme les menus des réglages).
                            val hcF = f && Th.solidFocus
                            Row(
                                Modifier.padding(horizontal = 8.dp, vertical = 2.dp).fillMaxWidth().height(40.dp)
                                    .clip(RoundedCornerShape(9.dp)).background(if (hcF) Th.focusBg else if (f) Th.w(0x22) else Color.Transparent)
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Marque dorée : suit la sélection (la catégorie ouverte garde un liseré plus discret).
                                Box(Modifier.width(4.dp).height(18.dp).clip(RoundedCornerShape(2.dp)).background(if (hcF) Th.focusText else if (f) Th.sel else if (on) Th.sel.copy(alpha = 0.35f) else Color.Transparent))
                                Spacer(Modifier.width(10.dp))
                                if (isLocked(c)) { LockIcon(if (hcF) Th.focusText else if (f) Th.text else Th.sub, Modifier.size(13.dp)); Spacer(Modifier.width(7.dp)) }
                                Text(
                                    if (isLocked(c)) c.drop(1) else if (c == "#co") "◍  " + countryLabel(selCo) else if (c.isEmpty()) tr("All") else catName(c),
                                    color = if (hcF) Th.focusText else if (f || on) Th.text else Th.sub, fontSize = 14.sp,
                                    fontWeight = if (f) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
            // Chaînes.
            Column(
                // Toute la colonne décalée de 8 dp vers la droite : la flèche ‹ de la carte reste entière à l'écran
                // (avant, elle sortait du bord gauche) et ne touche pas le logo.
                Modifier.padding(start = 8.dp).width(420.dp).fillMaxHeight().graphicsLayer { alpha = listA }
                    .then(if (glass) Modifier.drawBehind { zGlassPill(12.dp.toPx(), 10.dp.toPx(), 310.dp.toPx(), 10.dp.toPx(), pillFill, pillEdge) } else Modifier)
            ) {
                if (glass) {
                    // Pilule : catégorie centrée en haut de la pilule, flèches discrètes.
                    Row(Modifier.padding(start = 12.dp, top = 12.dp).width(310.dp).height(34.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Text("‹", color = Th.sub.copy(alpha = 0.6f), fontSize = 15.sp)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            if (cat.isEmpty()) tr("All") else catName(cat), color = Th.sel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(Modifier.width(12.dp))
                        Text("›", color = Th.sub.copy(alpha = 0.6f), fontSize = 15.sp)
                    }
                } else {
                // Catégorie centrée au-dessus des noms de chaînes (dans la partie sombre), pas sur toute la colonne.
                Row(Modifier.width(Z_MID.dp).height(Z_HEAD), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Text("‹", color = Th.sub, fontSize = 16.sp)
                    Spacer(Modifier.width(16.dp))
                    Text(
                        (if (cat.isEmpty()) tr("All") else catName(cat)).uppercase(), color = Th.sel, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        letterSpacing = 3.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(16.dp))
                    Text("›", color = Th.sub, fontSize = 16.sp)
                }
                }
                if (selCh != null) {
                    val density = LocalDensity.current
                    val rowPx = with(density) { Z_ROW.toPx() }
                    val n = list.size
                    // Plus de 7 chaînes : la liste tourne en boucle, la carte reste à sa place (jamais de vide au-dessus).
                    // 7 ou moins : toutes tiennent à l'écran, dans l'ordre depuis le haut ; la carte est sur la ligne de la chaîne.
                    val wrap = n > Z_ABOVE + Z_BELOW + 1
                    fun at(i: Int): Channel = list[((i % n) + n) % n]
                    // Largeur du texte d'une ligne selon sa hauteur à l'écran (le bord sombre est courbe).
                    val scrH = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.toFloat()
                    val rowPad = if (glass) 26.dp else 14.dp
                    val textStart = rowPad.value + (if (showNums) 30f else 0f) + 40f + 12f
                    // Pilule : le texte s'arrête avant le bord droit de la pilule (12 + 310 dp).
                    fun tw(yc: Float): Dp = ((if (glass) 322f else zEdge(yc, scrH)) - textStart - 14f).coerceAtLeast(60f).dp
                    val cardTop = headH.value + Z_ROW.value * Z_ABOVE
                    fun yOf(d: Int): Float =
                        if (d < 0) cardTop + (d + 0.5f) * Z_ROW.value
                        else if (d == 0) cardTop + Z_CARD.value / 2f
                        else cardTop + Z_CARD.value + (d - 0.5f) * Z_ROW.value
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        Column(Modifier.fillMaxWidth()) {
                            if (wrap) {
                                // La carte ne bouge jamais : seules les lignes au-dessus et en dessous glissent d'une ligne
                                // (même hauteur partout : mouvement net, sans chevauchement). Chaque zone a une ligne de plus
                                // de chaque côté, cachée, pour que rien n'apparaisse vide pendant le glissement.
                                val ty = slide.value * rowPx
                                Box(Modifier.fillMaxWidth().height(Z_ROW * Z_ABOVE).clipToBounds()) {
                                    Column(Modifier.fillMaxWidth().wrapContentHeight(align = Alignment.Top, unbounded = true).offset(y = -Z_ROW * 2).graphicsLayer { translationY = ty }) {
                                        for (d in -(Z_ABOVE + 2)..1) ZRowSlot(at(selIdx + d), epg, numOf, showNums, nowMs, current.id, if (d == 0) 1 else d, tw(yOf(d)), rowPad)
                                    }
                                }
                                ZCard(selCh, evs, ev, evSlide.value, numOf[selCh.id] ?: 0, showNums, nowMs, selCh.id == current.id, cardFade.value, glass, markOf(selCh, evs.getOrNull(ev)), okHint)
                                Box(Modifier.fillMaxWidth().height(Z_ROW * Z_BELOW).clipToBounds()) {
                                    Column(Modifier.fillMaxWidth().wrapContentHeight(align = Alignment.Top, unbounded = true).offset(y = -Z_ROW * 2).graphicsLayer { translationY = ty }) {
                                        for (d in -1..(Z_BELOW + 2)) ZRowSlot(at(selIdx + d), epg, numOf, showNums, nowMs, current.id, if (d == 0) 1 else d, tw(yOf(d)), rowPad)
                                    }
                                }
                            } else {
                                var yAcc = headH.value
                                for (i in list.indices) {
                                    if (i == selIdx) { ZCard(selCh, evs, ev, evSlide.value, numOf[selCh.id] ?: 0, showNums, nowMs, selCh.id == current.id, 0f, glass, markOf(selCh, evs.getOrNull(ev)), okHint); yAcc += Z_CARD.value }
                                    else { ZRowSlot(list[i], epg, numOf, showNums, nowMs, current.id, i - selIdx, tw(yAcc + Z_ROW.value / 2f), rowPad); yAcc += Z_ROW.value }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    val d = dvr
    if (d != null) {
        DvrMenu(
            d.first, d.second, recs, remOn, nowMs, onDvr,
            onWatch = { dvr = null; ZapState.cat = cat; onPick(d.first) }, onClose = { dvr = null }
        )
    }
}

// Ligne compacte : estompée selon la distance à la carte choisie.
@Composable
private fun ZRowSlot(ch: Channel?, epg: Epg, numOf: Map<Int, Int>, showNums: Boolean, nowMs: Long, curId: Int, dist: Int, textW: Dp = 200.dp, pad: Dp = 14.dp) {
    if (ch == null) { Spacer(Modifier.height(Z_ROW)); return }
    val a = when (kotlin.math.abs(dist)) { 1 -> 0.72f; 2 -> 0.56f; 3 -> 0.46f; else -> 0.38f }
    val p = epg.now(ch.epgId)
    Row(
        Modifier.fillMaxWidth().height(Z_ROW).graphicsLayer { alpha = a }.padding(start = pad, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showNums) {
            Text("${numOf[ch.id] ?: 0}", color = Th.sub, fontSize = 14.sp, maxLines = 1, modifier = Modifier.width(30.dp))
        }
        LogoCircle(ch, 40.dp)
        Spacer(Modifier.width(12.dp))
        // Nom et programme s'arrêtent avant le bord du fondu à la hauteur de la ligne, avec "…".
        Column(Modifier.widthIn(max = textW)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(niceName(ch.name), color = Th.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (ch.id in RecNow.ids) RecTag(Modifier.padding(start = 7.dp))
                if (ch.arch > 0) ReplayIcon(Th.sel, 12.dp, Modifier.padding(start = 6.dp))
                if (ch.id == curId) Text("  ▶", color = Th.sel, fontSize = 11.sp)
            }
            Text(p?.title ?: "", color = Th.sub, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // Barre courte (comme Sky / TiviMate), sous le titre du programme.
            Box(Modifier.padding(top = 3.dp).width(120.dp).height(2.dp).background(Th.w(0x24))) {
                if (p != null) Box(Modifier.fillMaxHeight().fillMaxWidth(fracOf(p, nowMs)).background(Th.sel))
            }
        }
    }
}

// Durée lisible : « 43 min », « 2 h 57 ».
private fun zDur(ms: Long): String {
    val m = (ms / 60000L).coerceAtLeast(0L)
    return if (m < 60) "$m min" else "${m / 60} h" + (if (m % 60 > 0) " %02d".format(m % 60) else "")
}

// Carte de la chaîne choisie : le logo dans un cercle à cheval sur le bord gauche de l'image du programme ;
// Droite / Gauche font défiler les programmes dans la même carte. Petites flèches rondes sur les bords :
// › s'il y a un programme suivant, ‹ quand on peut revenir vers "maintenant".
@Composable
private fun ZCard(ch: Channel, evs: List<Prog>, ev: Int, sl: Float, num: Int, showNums: Boolean, nowMs: Long, playing: Boolean, chg: Float, solid: Boolean = false, mark: String = "", hint: String = "") {
    val p = evs.getOrNull(ev)
    val next = evs.getOrNull(ev + 1)
    val live = p != null && p.start <= nowMs && nowMs < p.stop
    val shape = RoundedCornerShape(12.dp)
    // Même style de sélection que le reste de l'app : High Contrast = carte blanche pleine, texte sombre ;
    // autres thèmes = verre avec liseré de la couleur du thème.
    // Comme la liste « Recent » : carte sombre et texte clair dans tous les thèmes ; seule la couleur du cadre change
    // (blanc en High Contrast, couleur du thème sinon).
    // Neon : carte choisie en bloc plein (jaune), texte sombre.
    val ink = if (Th.tinted) Th.focusText else Th.text
    val inkSub = if (Th.tinted) Th.focusSub else Th.sub
    val acc = if (Th.tinted) Th.focusText else if (Th.solidFocus) Th.focusBg else Th.sel
    // Pilule : la carte dépasse un peu du bord gauche de la pilule ; à droite elle dépasse comme avant.
    // Sélection comme la liste « Recent » : cadre de la couleur du thème (blanc en High Contrast) détaché par un petit espace,
    // avec une légère lueur autour.
    val fc = if (Th.solidFocus) Th.focusBg else Th.sel
    Box(
        Modifier.padding(start = if (solid) 6.dp else 12.dp, end = 12.dp, top = 4.dp, bottom = 4.dp).fillMaxWidth().height(Z_CARD - 8.dp)
            .drawBehind {
                for (k in 1..5) {
                    val d = k * 1.3.dp.toPx()
                    drawRoundRect(
                        fc.copy(alpha = 0.16f * (1f - k / 6f)),
                        topLeft = androidx.compose.ui.geometry.Offset(-d, -d),
                        size = androidx.compose.ui.geometry.Size(size.width + 2 * d, size.height + 2 * d),
                        cornerRadius = cornerR(15.dp.toPx() + d),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(1.3.dp.toPx())
                    )
                }
                // Cadre dessiné sous le contenu : les ronds des flèches passent par-dessus (avant, le cadre les cachait).
                val sw = 2.5.dp.toPx()
                drawRoundRect(
                    fc, topLeft = androidx.compose.ui.geometry.Offset(sw / 2f, sw / 2f),
                    size = androidx.compose.ui.geometry.Size(size.width - sw, size.height - sw),
                    cornerRadius = cornerR(15.dp.toPx() - sw / 2f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(sw)
                )
            }
            .padding(3.dp)
    ) {
        // Fond sombre sous le verre (comme les cartes Netflix sur fond clair) : lisible même là où la carte dépasse sur la vidéo.
        Box(
            Modifier.fillMaxSize().clip(shape)
                // High Contrast : verre gris clair (88 %) comme la tuile choisie des listes, texte sombre ; cadre "verre" du thème.
                .background(Th.night(235))
                // Cadre : petit éclat de verre (réglage "Selection shine") ; sinon l'ancien cadre.
                // Cadre du thème (comme avant) ; le petit éclat est ajouté par-dessus si "Selection shine" est activé.
                // Neon : bloc plein à droite de l'image ; noir sous l'image et le logo.
                .then(if (Th.tinted) Modifier.drawBehind { val x = 165.dp.toPx(); drawRect(fc, topLeft = androidx.compose.ui.geometry.Offset(x, 0f), size = androidx.compose.ui.geometry.Size(size.width - x, size.height)) }
                    else Modifier.background(Th.wash(fc, 0.14f)))
        ) {
            Row(
                // Changement de chaîne (comme Sky / Google TV / Netflix) : rien ne bouge dans la carte ; le texte change
                // tout de suite, seule l'image passe de l'ancienne à la nouvelle en fondu enchaîné (0,2 s).
                // (Droite / Gauche sur les programmes : le contenu glisse, c'est voulu.)
                Modifier.fillMaxSize().padding(start = if (Th.tinted) 14.dp else 36.dp, end = 22.dp).graphicsLayer {
                    translationX = sl * 60.dp.toPx()
                    alpha = 1f - kotlin.math.abs(sl) * 0.8f
                },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.width(144.dp).height(81.dp)) {
                    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(Th.cardBg)) {
                        val picKey = if (p == null || p.icon.isBlank()) "art|${ch.id}|${p?.title}" else p.icon
                        androidx.compose.animation.Crossfade(targetState = picKey, animationSpec = tween(200), label = "zpic") { k ->
                            if (k.startsWith("art|")) ArtBg(logo = ch.icon, cat = p?.cat.orEmpty(), title = p?.title.orEmpty())
                            else ProgPic(k, Modifier.fillMaxSize()) { ArtBg(logo = ch.icon, cat = p?.cat.orEmpty(), title = p?.title.orEmpty()) }
                        }
                        // Neon : logo posé sur l'image, sans rond derrière (comme les cartes de l'accueil).
                        if (Th.tinted && ch.icon.isNotBlank()) {
                            CornerShade()
                            EvenLogo(ch.icon, ch.invert, 36.dp, 20.dp, Modifier.align(Alignment.BottomStart).padding(start = 5.dp, bottom = 5.dp))
                        }
                    }
                }
                Spacer(Modifier.width(14.dp))
                // Chaque ligne a sa place fixe, titre court ou long : nom, titre (toujours la place de deux lignes), heure,
                // puis la barre (en cours) ou l'aide OK (à venir), dans la même hauteur. Rien ne monte ni ne descend en changeant de chaîne.
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    // Nom de la chaîne discret : le logo le dit déjà, le titre du programme est l'essentiel.
                    Row(Modifier.height(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (showNums) Text("$num  ", color = acc, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold)
                        Text(niceName(ch.name), color = inkSub, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if ((live || p == null) && ch.id in RecNow.ids) RecTag(Modifier.padding(start = 7.dp))
                        if (ch.arch > 0) ReplayIcon(acc, 11.dp, Modifier.padding(start = 6.dp))
                        if (!live && p != null) Text(tr("NEXT"), color = acc, fontSize = 11.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 8.dp))
                    }
                    // Titre immobile (il défilait : on arrivait toujours au milieu d'un mot).
                    Text(
                        p?.title ?: tr("No guide information"), color = ink, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold,
                        minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        if (p == null) "" else "${hm(p.start)} – ${hm(p.stop)}  ·  " + (if (live) tr(zDur(p.stop - nowMs) + " left") else tr("in " + zDur(p.start - nowMs))),
                        color = if (Th.tinted) inkSub else Th.desc, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Box(Modifier.fillMaxWidth().height(18.dp), contentAlignment = Alignment.CenterStart) {
                        if (p != null && live) {
                            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(if (Th.tinted) Color(0x33000000) else Th.w(0x2E))) {
                                Box(Modifier.fillMaxHeight().fillMaxWidth(fracOf(p, nowMs)).background(acc))
                            }
                        } else if (p != null) {
                            // Rappel ou enregistrement déjà prévu : on le voit ici, à la place de l'aide.
                            Text(
                                tr(mark.ifEmpty { hint }), color = if (mark.isEmpty()) inkSub else ink, fontSize = 12.sp, lineHeight = 16.sp,
                                fontWeight = if (mark.isEmpty()) FontWeight.Normal else FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
        // Logo dans un cercle, à cheval sur le bord gauche de l'image : hors du fondu, il ne clignote pas ;
        // il change tout de suite de chaîne (comme le badge de chaîne de Sky / Apple TV).
        if (!Th.tinted) LogoCircle(ch, 48.dp, Modifier.align(Alignment.CenterStart).padding(start = 12.dp))
        // Flèches sur les bords de la carte.
        // Flèches : rond centré sur le trait du cadre, dessiné par-dessus (jamais caché).
        if (ev > 0) ZArrow("‹", Modifier.align(Alignment.CenterStart).offset(x = (-13).dp).zIndex(2f))
        if (next != null) ZArrow("›", Modifier.align(Alignment.CenterEnd).offset(x = 13.dp).zIndex(2f))
    }
}

// High Contrast : flèche inversée (rond sombre, liseré et flèche blancs) ; sinon rond de la couleur du thème.
@Composable
private fun ZArrow(t: String, modifier: Modifier) {
    // Rond plein de la couleur du cadre (blanc en High Contrast), chevron sombre dessiné au centre exact
    // (avant : caractère « ‹ » décalé, et le rond passait sous le cadre).
    val fc = if (Th.solidFocus) Th.focusBg else Th.sel
    val left = t == "‹"
    Box(
        modifier.size(22.dp).clip(CircleShape).background(if (Th.tinted) Th.focusText else fc)
            .drawBehind {
                val w = size.width; val h = size.height
                val path = androidx.compose.ui.graphics.Path()
                if (left) { path.moveTo(w * 0.58f, h * 0.30f); path.lineTo(w * 0.40f, h * 0.5f); path.lineTo(w * 0.58f, h * 0.70f) }
                else { path.moveTo(w * 0.42f, h * 0.30f); path.lineTo(w * 0.60f, h * 0.5f); path.lineTo(w * 0.42f, h * 0.70f) }
                drawPath(path, if (Th.white) Color.White else if (Th.tinted) fc else Color(0xFF111418), style = androidx.compose.ui.graphics.drawscope.Stroke(2.2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            }
    )
}

// Logo de chaîne dans un cercle sombre à fin liseré clair (même taille pour tous les logos).
@Composable
fun LogoCircle(ch: Channel, s: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(s).then(if (Th.tinted) Modifier else Modifier.clip(CircleShape).background(Color(0xFF14181F)).border(1.5.dp, Color(0x59FFFFFF), CircleShape)),
        contentAlignment = Alignment.Center
    ) {
        if (ch.icon.isNotBlank()) {
            // Même place qu'avant (64 % du rond), tous les logos de la même taille à l'œil.
            EvenLogo(ch.icon, ch.invert, s * 0.64f, s * 0.64f, ax = 0.5f, ay = 0.5f)
        } else {
            Text(niceName(ch.name).take(3), color = Th.text, fontSize = (s.value * 0.28f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}
